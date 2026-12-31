import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.schema.CommandSchema;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.CommandType;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.types.commands.MessageSelfCommand;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.Arrays;
import java.util.List;

/**
 * M13F F4.1: the {@link CommandTypeRegistry} is the single source for Command Type ids, form order, fields and
 * handlers, and the factory, {@code BaseCommand.from} and {@code CommandSchema} agree with it. Error text and the
 * disabled-command behaviour are unchanged.
 */
public class M13F4Check {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("built-in registry: ids, form order, error order", M13F4Check::builtIn);
      section("factory, BaseCommand and CommandSchema agree with the registry", M13F4Check::agreement);
      section("a synthetic Type lives only in its own set", M13F4Check::synthetic);
      section("Gate A for the command registry", M13F4Check::gateA);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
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

   private static void builtIn() {
      CommandTypeRegistry registry = CommandTypeRegistry.builtIn();
      check(registry.ids().equals(List.of("broadcast", "message_self", "message_other_player", "sequence", "console_command", "server", "alias", "list", "find", "reply", "toggle", "block")),
         "the form order is broadcast, message_self, message_other_player, sequence, console_command, then M17F's server and alias and M43c's five");
      check(registry.validTypesText().equals("message_self, message_other_player, broadcast, console_command, sequence, server, alias, list, find, reply, toggle, block"),
         "the 'valid types' text keeps its historical order byte for byte; M17F's and M43c's follow");
      check(Arrays.stream(CommandType.values()).allMatch(t -> registry.ids().stream().anyMatch(id -> registry.find(id).runtime() == t)),
         "every CommandType runtime tag is registered exactly through a Type");
      check(registry.ids().size() == CommandType.values().length, "no registered Type lacks a runtime tag");
      check(registry.find(" Message-Other Player ").runtime() == CommandType.MESSAGE_OTHER_PLAYER, "id lookup stays case/separator insensitive");
      check(registry.find("nope") == null && registry.find(null) == null, "an unknown or null id is not a type");
   }

   private static void agreement() throws Exception {
      RegistrySet set = RegistrySet.builtIns().build();
      CommandTypeRegistry registry = set.commands();
      check(CommandSchema.typeSpecific(registry, "sequence").get(0).kind() == FieldKind.ORDERED_LIST, "sequence keeps its ordered-list field");
      check(CommandSchema.typeSpecific(registry, "console_command").get(0).kind() == FieldKind.KEYED_STEP_MAP, "console_command keeps its step-map field");
      check(CommandSchema.typeSpecific(registry, "broadcast").stream().map(FieldSpec::key).toList().equals(List.of("message", "view_permission")),
         "broadcast fields are unchanged");
      check(CommandSchema.typeSpecific(registry, "bogus").isEmpty(), "an unknown type has no type-specific fields");
      check(CommandSchema.allKnownKeys(registry).containsAll(List.of("type", "command", "message", "view_permission", "actions", "to-run")),
         "the known key set still covers every field");
      check(!CommandSchema.typeSpecificKeys(registry, "message_self").contains("view_permission"), "view_permission is still broadcast-only");

      Problems bad = create(set, "alpha:\n  type: nope\n  command: /alpha\n");
      check(bad.entries().stream().anyMatch(e -> e.message().contains("invalid type 'nope' (valid command types: message_self, message_other_player, broadcast, console_command, sequence, server, alias, list, find, reply, toggle, block)")),
         "the invalid-type message is unchanged, with M17F's server and alias at the end");

      Problems disabled = create(set, "alpha:\n  enabled: false\n  type: nope\n");
      check(!disabled.hasErrors(), "a disabled command is not validated against the type");

      Problems seq = create(set, "alpha:\n  type: sequence\n  command: /alpha\n  actions:\n    - type: message\n      message: hi\n");
      check(!seq.hasErrors(), "a sequence command still builds through its handler");
      Problems noMessage = create(set, "alpha:\n  type: message_self\n  command: /alpha\n");
      check(noMessage.hasErrors(), "a missing required field is still an error");
      Problems other = create(set, "alpha:\n  type: message_other_player\n  command: /alpha\n  message: hi\n");
      check(other.entries().stream().anyMatch(e -> e.message().contains("needs a parameter named 'otherPlayer'")),
         "message_other_player still demands its parameter");
   }

   private static CommandTypeRegistry.Type syntheticType() {
      return new CommandTypeRegistry.Type("echo", CommandType.MESSAGE_SELF,
         List.of(FieldSpec.required("message", "echoed text")),
         (name, section, base, actionTypes, where, problems) -> new MessageSelfCommand(base, "echo"));
   }

   private static void synthetic() throws Exception {
      RegistrySet mineSet = RegistrySet.builtIns().command(syntheticType()).build();
      CommandTypeRegistry mine = mineSet.commands();
      check(mine.isKnown("echo") && mine.ids().get(mine.ids().size() - 1).equals("echo"), "the set that registered the Type knows it, last");
      check(mine.ids().size() == 13, "the registered Type joins the registry (twelve built-ins with M17F's and M43c's)");
      check(!create(mineSet, "alpha:\n  type: echo\n  command: /alpha\n  message: x\n").hasErrors(), "the factory builds the synthetic Type");
      check(create(RegistrySet.builtIns().build(), "alpha:\n  type: echo\n  command: /alpha\n  message: x\n").hasErrors(),
         "the built-in registry does not know it");
      CommandTypeRegistry plain = RegistrySet.builtIns().build().commands();
      check(!CommandSchema.isKnownType(plain, "echo") && !plain.ids().contains("echo"), "another set's editor vocabulary does not offer it");
      check(CommandSchema.isKnownType(mine, "echo") && CommandSchema.form(mine, "echo").keys().contains("message"), "an editor built on that set does");
   }

   private static void gateA() {
      check(msg(() -> RegistrySet.builtIns().command(syntheticType()).command(syntheticType()).build()).contains("duplicate command type id 'echo'"),
         "a duplicate id fails the build");
      check(msg(() -> CommandTypeRegistry.builtInBuilder().add(new CommandTypeRegistry.Type("broadcast", CommandType.BROADCAST, List.of(),
         (n, s, b, r, w, p) -> null)).build()).contains("duplicate command type id 'broadcast'"), "a built-in id cannot be replaced");
      check(msg(() -> CommandTypeRegistry.builtInBuilder().messageOrder(List.of("ghost")).build()).contains("message order"),
         "a message order naming an unregistered Type fails the build");
      check(RegistrySet.builtIns().command(syntheticType()).build().commands().validTypesText()
            .equals("message_self, message_other_player, broadcast, console_command, sequence, server, alias, list, find, reply, toggle, block, echo"),
         "a later Type follows the historical order in the error text");
      check(Arrays.stream(CommandTypeRegistry.class.getMethods()).noneMatch(m -> List.of("register", "unregister", "reset").contains(m.getName())),
         "the registry has no register, unregister or reset");
      boolean immutable;
      try {
         CommandTypeRegistry.builtIn().ids().add("x");
         immutable = false;
      } catch (UnsupportedOperationException e) {
         immutable = true;
      }
      check(immutable, "the id list cannot be modified");
      check(CommandTypeRegistry.builtIn().ids().equals(CommandTypeRegistry.builtIn().ids()), "two builds have identical order");
   }

   private static Problems create(RegistrySet registry, String yaml) throws Exception {
      Problems problems = new Problems();
      YamlDocument document = DraftDocuments.load(yaml);
      BaseCommand ignored = CommandFactory.create(registry, "alpha", document.getSection("alpha"), "check > alpha", problems);
      return problems;
   }

   private static String msg(Runnable body) {
      try {
         body.run();
         return "";
      } catch (RuntimeException e) {
         return e.getMessage() == null ? "" : e.getMessage();
      }
   }
}
