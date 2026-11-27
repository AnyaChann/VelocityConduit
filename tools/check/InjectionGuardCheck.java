import com.bachcter.velocityconduit.actions.ActionOutcome;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.CommandAction;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.Player;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * M27b and M27c (docs/M27_UPGRADES_AND_HARDENING_SCOPE.md): what a player types, or their client sends, is put into a
 * line as it is, never expanded again; and in a line the proxy console runs, such a value may not hold whitespace
 * (it would add arguments to the console's command), except a greedy_string parameter, or a command trigger's
 * %command_args%, that ends the line. Loading warns about a template that would refuse.
 */
public final class InjectionGuardCheck {
   private static int passed;
   private static int failed;
   private static final ActionSequence.Scheduler NOW = (delay, task) -> task.run();

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("injection-check");
      JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), NOW, (message, error) -> { });
      PlayerVars.install(store);
      UUID id = UUID.randomUUID();
      Player steve = player(id, "Steve");
      store.markSeen(id);
      store.changeVar(id, "note", PlayerVars.Op.SET, "two words");
      store.changeVar(id, "tag", PlayerVars.Op.SET, "%player_name%");
      try {
         section("values are inserted, never expanded (M27b)", () -> inserted(steve));
         section("console lines refuse a player's value with a space (M27c)", () -> console(steve));
         section("the action fails with the reason", () -> action(steve));
         section("loading warns about such a template", InjectionGuardCheck::warnings);
         section("a sequence that runs a console command is privileged", InjectionGuardCheck::privileged);
      } finally {
         PlayerVars.install(null);
         store.close();
      }
      System.out.println();
      System.out.println("InjectionGuardCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void inserted(Player steve) {
      List<CommandParameter> params = List.of(new CommandParameter("msg", "greedy_string"));
      ExecutionContext typed = context(steve, Map.of("msg", "%player_name% and %player_id%"));
      check(typed.fill("say %msg%", params).equals("say %player_name% and %player_id%"), "a placeholder a player types stays as typed");
      check(typed.fill("say %player_name%: %msg%", params).equals("say Steve: %player_name% and %player_id%"), "the template's own placeholders are still filled");
      check(context(steve, Map.of()).fill("tag %var:tag%", List.of()).equals("tag %player_name%"), "a variable that holds a placeholder is not expanded either");
      ExecutionContext again = context(steve, Map.of("msg", "%msg%"));
      check(again.fill("say %msg%!", params).equals("say %msg%!"), "a value that names its own parameter is put in once");
      ExecutionContext control = context(steve, Map.of("msg", "a\nb\r\tc‮d\u0000e"));
      check(control.fill("say %msg%", params).equals("say abcde"), "control and direction characters are dropped from a value");
      check(context(steve, Map.of("msg", "x")).fill("100% sure %unknown% %msg%", params).equals("100% sure %unknown% x"), "an unknown token and a lone % stay as written");
      List<CommandParameter> dashed = List.of(new CommandParameter("first-name", "word"));
      check(context(steve, Map.of("first-name", "Ann")).fill("hi %first-name%", dashed).equals("hi Ann"), "a parameter name outside the placeholder alphabet is still filled");
   }

   private static void console(Player steve) {
      List<CommandParameter> name = List.of(new CommandParameter("name", "string"));
      ExecutionContext.Filled refused = context(steve, Map.of("name", "Steve parent add admin")).fillConsole("lp user %name% parent add vip", name);
      check("%name%".equals(refused.refused()), "a quoted string with spaces in the middle of a console line is refused: " + refused.refused());
      check(context(steve, Map.of("name", "Steve")).fillConsole("lp user %name% parent add vip", name).refused() == null, "the same parameter without a space is accepted");
      List<CommandParameter> greedy = List.of(new CommandParameter("msg", "greedy_string"));
      ExecutionContext.Filled end = context(steve, Map.of("msg", "hello there")).fillConsole("say %msg%", greedy);
      check(end.refused() == null && end.text().equals("say hello there"), "a greedy_string at the end takes free text");
      check(context(steve, Map.of("msg", "hello there")).fillConsole("say %msg%  ", greedy).refused() == null, "trailing spaces after it do not matter");
      check("%msg%".equals(context(steve, Map.of("msg", "a b")).fillConsole("broadcast %msg% now", greedy).refused()), "a greedy_string in the middle is refused");
      List<CommandParameter> optional = List.of(new CommandParameter("msg", "greedy_string?"));
      check(context(steve, Map.of("msg", "a b")).fillConsole("say %msg%", optional).refused() == null, "an optional greedy_string at the end too");
      List<CommandParameter> triggerValues = List.of(new CommandParameter("command_args", "string"), new CommandParameter("kick_reason", "string"));
      check(context(steve, Map.of("command_args", "a b")).fillConsole("log %command_args%", triggerValues).refused() == null, "a command trigger's %command_args% at the end takes free text");
      check("%command_args%".equals(context(steve, Map.of("command_args", "a b")).fillConsole("log %command_args% x", triggerValues).refused()), "but not in the middle");
      check(context(steve, Map.of("kick_reason", "Server closed")).fillConsole("log %kick_reason% at %time%", triggerValues).refused() == null,
         "the proxy's own values (a kick reason, the time) may hold spaces");
      check("%var:note%".equals(context(steve, Map.of()).fillConsole("tag %var:note% done", List.of()).refused()), "a player variable with a space is refused in a console line");
      check(context(steve, Map.of()).fill("tag %var:note% done", List.of()).equals("tag two words done"), "but a message or a player's own command takes it");
   }

   private static void action(Player steve) throws Exception {
      List<CommandParameter> name = List.of(new CommandParameter("name", "string"));
      CommandAction console = new CommandAction(CommandAction.Mode.CONSOLE, "lp user %name% parent add vip", name);
      ActionOutcome outcome = console.runWithOutcome(context(steve, Map.of("name", "Steve parent add admin"))).toCompletableFuture().get();
      check(outcome.kind() == ActionOutcome.Kind.FAILURE && String.valueOf(outcome.message()).contains("%name%"),
         "the console command does not run: a failure that names the value, so on_failure can react: " + outcome.message());
   }

   private static void warnings() throws Exception {
      String step = "  to-run:\n    1:\n      executes-on: %s\n      runs-on: velocity\n      command: \"%s\"\n";
      check(warned(command("/promote [name:string]") + String.format(step, "console", "lp user %name% parent add vip"), DraftTarget.Kind.COMMAND),
         "a string parameter in a step the console runs warns");
      check(!warned(command("/promote [name:word]") + String.format(step, "console", "lp user %name% parent add vip"), DraftTarget.Kind.COMMAND),
         "a word parameter (no spaces possible) does not");
      check(!warned(command("/shout [msg:greedy_string]") + String.format(step, "console", "say %msg%"), DraftTarget.Kind.COMMAND),
         "a greedy_string at the end does not");
      check(warned(command("/shout [msg:greedy_string]") + String.format(step, "console", "broadcast %msg% now"), DraftTarget.Kind.COMMAND),
         "a greedy_string in the middle does");
      check(!warned(command("/tell [msg:string]") + String.format(step, "player", "msg Bob %msg% please"), DraftTarget.Kind.COMMAND),
         "a step the player runs is not a console line: no warning");
      String sequence = "promote:\n  type: sequence\n  command: /promote [name:%s]\n  actions:\n    - type: %s\n      command: \"%s\"\n";
      check(warned(String.format(sequence, "string", "console_command", "lp user %name% parent add vip"), DraftTarget.Kind.COMMAND),
         "a sequence's console_command with a string parameter in the middle warns");
      check(!warned(String.format(sequence, "word", "console_command", "lp user %name% parent add vip"), DraftTarget.Kind.COMMAND),
         "with a word parameter it does not");
      check(!warned(String.format(sequence, "string", "player_command", "msg Bob %name% hi"), DraftTarget.Kind.COMMAND),
         "a sequence's player_command is the player's own command: no warning");
      String trigger = "t:\n  on: command\n  commands: [promote]\n  actions:\n    - type: console_command\n      command: \"%s\"\n";
      check(warned(String.format(trigger, "lp user %command_args% parent add vip"), DraftTarget.Kind.TRIGGER), "a trigger's %command_args% in the middle of a console command warns");
      check(!warned(String.format(trigger, "log %command_args%"), DraftTarget.Kind.TRIGGER), "at the end it does not");
      check(warned(String.format(trigger, "tag %var:note% done"), DraftTarget.Kind.TRIGGER), "a player variable in a console command warns");
      check(!warned(String.format(trigger, "say %player_name% joined at %time%"), DraftTarget.Kind.TRIGGER), "the player's name and the proxy's values do not");
   }

   private static void privileged() throws Exception {
      String sequence = "promote:\n  type: sequence\n  command: /promote\n  actions:\n    - type: message\n      message: hi\n    - type: %s\n      command: \"%s\"%s\n";
      check(com.bachcter.velocityconduit.editor.DraftInspector.hasPrivilegedActions(yaml(String.format(sequence, "console_command", "say hi", ""))),
         "saving a sequence with a console_command needs the console confirmation, like a trigger with one");
      check(com.bachcter.velocityconduit.editor.DraftInspector.hasPrivilegedActions(yaml(String.format(sequence, "player_command", "spawn", "\n      runs-on: backend"))),
         "so does a player_command sent to the backend");
      check(!com.bachcter.velocityconduit.editor.DraftInspector.hasPrivilegedActions(yaml(String.format(sequence, "player_command", "spawn", "\n      runs-on: velocity"))),
         "a player_command on the proxy does not (the player could type it); without runs-on it is treated as privileged, to be safe");
   }

   private static YamlDocument yaml(String text) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
   }

   private static String command(String usage) {
      String name = usage.substring(1, usage.indexOf(' '));
      return name + ":\n  type: console_command\n  command: " + usage + "\n";
   }

   // ---- plumbing -------------------------------------------------------------------------------------

   private static boolean warned(String yaml, DraftTarget.Kind kind) throws Exception {
      YamlDocument draft = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      DraftValidator.Context context = new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS, RegistrySet.builtIns().build());
      var result = DraftValidator.validateAll(context, List.of(new DraftValidator.SourceChange(kind, kind == DraftTarget.Kind.COMMAND ? "commands/t.yml" : "triggers/t.yml", draft)));
      String all = result.problems().entries().stream().map(Object::toString).collect(Collectors.joining(" | "));
      if (!result.ok()) {
         System.out.println("    (not ok: " + all + ")");
      }
      return all.contains("comes from the player");
   }

   private static ExecutionContext context(Player player, Map<String, String> values) {
      Map<String, String> copy = new HashMap<>(values);
      return new ExecutionContext(player, copy::get);
   }

   private static Player player(UUID id, String name) {
      return (Player) Proxy.newProxyInstance(InjectionGuardCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getUniqueId": return id;
            case "getUsername": return name;
            case "getCurrentServer": return Optional.empty();
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == args[0];
            case "toString": return "FakePlayer[" + name + "]";
            default:
               Class<?> type = method.getReturnType();
               if (type == boolean.class) return false;
               if (type == int.class || type == long.class) return 0;
               if (type == Optional.class) return Optional.empty();
               return null;
         }
      });
   }

   private interface Body {
      void run() throws Exception;
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }
}
