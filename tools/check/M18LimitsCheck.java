import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.StepLists;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionLimits;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.ProxyConditionParser;
import com.bachcter.velocityconduit.types.ConsoleCommandType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Safe limits: conditions and groups, values per condition, value length, actions per list and console steps. */
public final class M18LimitsCheck {
   private static int checks;

   private static void check(boolean ok, String what) {
      checks++;
      if (!ok) {
         System.out.println("FAIL: " + what);
         System.exit(1);
      }
   }

   public static void main(String[] args) throws Exception {
      conditions();
      proxyConditions();
      actions();
      steps();
      System.out.println("M18LimitsCheck: " + checks + " checks passed");
   }

   private static List<Object> leaves(int count) {
      List<Object> list = new ArrayList<>();
      for (int i = 0; i < count; i++) {
         list.add(Map.of("first_join", true));
      }

      return list;
   }

   private static boolean accepts(List<?> raw) {
      Problems problems = new Problems();
      ConditionParser.parse(raw, "t", problems, RegistrySet.builtIns().build().conditions());
      return problems.errors() == 0;
   }

   private static void conditions() {
      check(ConditionLimits.MAX_NODES >= 10 && ConditionLimits.MAX_VALUES >= 10 && ConditionLimits.MAX_TEXT_LENGTH >= 64, "limits are not absurdly small");
      check(accepts(leaves(ConditionLimits.MAX_NODES)), "exactly the limit of conditions is accepted");
      check(!accepts(leaves(ConditionLimits.MAX_NODES + 1)), "one condition over the limit is refused");

      // Groups count as nodes, and so do the conditions inside them, at any level.
      List<Object> inside = leaves(ConditionLimits.MAX_NODES);
      check(!accepts(List.of(Map.of("all", inside))), "a group plus a full tree of conditions is over the limit");
      check(!accepts(List.of(Map.of("any", List.of(Map.of("not", leaves(ConditionLimits.MAX_NODES)))))), "nested groups are counted too");
      check(!accepts(List.of(Map.of("xor", leaves(ConditionLimits.MAX_NODES)))) && !accepts(List.of(Map.of("one", leaves(ConditionLimits.MAX_NODES)))), "and those of XOR, in both its words");
      List<Object> groups = new ArrayList<>();
      for (int i = 0; i < ConditionLimits.MAX_NODES + 1; i++) {
         groups.add(Map.of("all", List.of(Map.of("first_join", true))));
      }
      check(!accepts(groups), "many groups cannot get around the limit");

      // Values in one list and the length of one value.
      List<Object> many = new ArrayList<>();
      for (int i = 0; i <= ConditionLimits.MAX_VALUES; i++) {
         many.add("server" + i);
      }
      check(!accepts(List.of(Map.of("server", many))), "a list value over the limit is refused");
      check(accepts(List.of(Map.of("server", many.subList(0, ConditionLimits.MAX_VALUES)))), "a list value at the limit is accepted");
      check(accepts(List.of(Map.of("server", "a".repeat(ConditionLimits.MAX_TEXT_LENGTH)))), "a value at the length limit is accepted");
      check(!accepts(List.of(Map.of("server", "a".repeat(ConditionLimits.MAX_TEXT_LENGTH + 1)))), "a value over the length limit is refused");
      check(!accepts(List.of(Map.of("username", ".*".repeat(ConditionLimits.MAX_TEXT_LENGTH)))), "a huge regular expression is refused");

      // The limit message is a keyed, translatable text.
      check(ConditionLimits.violation(leaves(ConditionLimits.MAX_NODES + 1)).english().contains(String.valueOf(ConditionLimits.MAX_NODES)), "the message names the limit");
      check(ConditionLimits.violation(leaves(3)) == null, "a small tree has no violation");
      check(ConditionLimits.violation(null) == null, "an absent value has no violation");

      // A hostile, very deep document is walked safely and left for the depth rule.
      Object deep = Map.of("first_join", true);
      for (int i = 0; i < 5000; i++) {
         deep = Map.of("all", List.of(deep));
      }
      check(!accepts(List.of(deep)), "a very deep tree is refused without overflowing the stack");
   }

   private static void proxyConditions() {
      RegistrySet registries = RegistrySet.builtIns().build();
      List<Object> proxy = new ArrayList<>();
      for (int i = 0; i < ConditionLimits.MAX_NODES + 1; i++) {
         proxy.add(Map.of("online_players", 1));
      }
      Problems over = new Problems();
      ProxyConditionParser.parse(proxy, "t", over, registries.conditions());
      check(over.errors() > 0, "proxy conditions over the limit are refused");
      Problems fine = new Problems();
      ProxyConditionParser.parse(proxy.subList(0, ConditionLimits.MAX_NODES), "t", fine, registries.conditions());
      check(fine.errors() == 0, "proxy conditions at the limit are accepted");

      Object schema = registries.conditions().describe().get("player");
      check(schema instanceof Map<?, ?> map && map.get("limits") instanceof Map<?, ?> limits && limits.get("maxNodes").equals(ConditionLimits.MAX_NODES), "the web schema carries the limits");
   }

   private static List<Object> actionEntries(int count) {
      List<Object> list = new ArrayList<>();
      for (int i = 0; i < count; i++) {
         list.add(Map.of("type", "message", "message", "hello"));
      }

      return list;
   }

   private static void actions() throws Exception {
      Problems fine = new Problems();
      check(ActionParser.parse("t", actionEntries(ActionParser.MAX_ACTIONS), List.of(), "t", fine) != null && fine.errors() == 0, "a list at the action limit is accepted");
      Problems over = new Problems();
      check(ActionParser.parse("t", actionEntries(ActionParser.MAX_ACTIONS + 1), List.of(), "t", over) == null && over.errors() > 0, "a list over the action limit is refused");

      // The editor refuses to grow a full list, by add and by duplicate, and still lets a smaller list grow.
      RegistrySet registries = RegistrySet.builtIns().build();
      YamlDocument full = document(actionYaml(ActionParser.MAX_ACTIONS));
      refuses(() -> ActionLists.add(registries.actions(), full, "a.actions", "message", Map.of("message", "x"), com.bachcter.velocityconduit.actions.ActionTypeRegistry.Scope.COMMAND), "add to a full action list");
      refuses(() -> ActionLists.duplicate(full, "a.actions", 0), "duplicate in a full action list");
      YamlDocument room = document(actionYaml(ActionParser.MAX_ACTIONS - 1));
      check(ActionLists.add(registries.actions(), room, "a.actions", "message", Map.of("message", "x"), com.bachcter.velocityconduit.actions.ActionTypeRegistry.Scope.COMMAND) != null, "add still works below the limit");
      check(ActionLists.duplicate(room, "a.actions", 0) != null, "duplicate still works below the limit");
      ActionLists.remove(full, "a.actions", 0);
   }

   private static void steps() throws Exception {
      StringBuilder yaml = new StringBuilder("a:\n  to-run:\n");
      for (int i = 1; i <= ConsoleCommandType.MAX_STEPS + 1; i++) {
         yaml.append("    '").append(i).append("':\n      executes-on: console\n      runs-on: velocity\n      command: say hi\n");
      }
      YamlDocument over = document(yaml.toString());
      Problems problems = new Problems();
      check(ConsoleCommandType.parseSteps(over.getSection("a.to-run"), "t", problems) == null && problems.errors() > 0, "console steps over the limit are refused");

      YamlDocument full = document(yaml.toString().replaceFirst("    '" + (ConsoleCommandType.MAX_STEPS + 1) + "':\n      executes-on: console\n      runs-on: velocity\n      command: say hi\n", ""));
      Problems ok = new Problems();
      check(ConsoleCommandType.parseSteps(full.getSection("a.to-run"), "t", ok) != null && ok.errors() == 0, "console steps at the limit are accepted");
      refuses(() -> StepLists.add(full, "a.to-run", Map.of("executes-on", "console", "runs-on", "velocity", "command", "say hi")), "add to a full step list");
      refuses(() -> StepLists.duplicate(full, "a.to-run", "1"), "duplicate in a full step list");
   }

   private static String actionYaml(int count) {
      StringBuilder yaml = new StringBuilder("a:\n  actions:\n");
      for (int i = 0; i < count; i++) {
         yaml.append("    - type: message\n      message: hello\n");
      }

      return yaml.toString();
   }

   private static YamlDocument document(String yaml) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
   }

   private static void refuses(ThrowingRunnable action, String what) {
      boolean refused = false;
      try {
         action.run();
      } catch (EditorBrowser.EditorOperationException expected) {
         refused = expected.getMessage() != null && !expected.getMessage().isBlank();
      } catch (Exception other) {
         refused = false;
      }
      check(refused, what + " is refused with a message");
   }

   private interface ThrowingRunnable {
      void run() throws Exception;
   }
}
