import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.EditOp;
import com.bachcter.velocityconduit.editor.SubcommandForms;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M13F F4.3: the one-level subcommand builder. Children are normal command definitions edited through the command
 * form rules; aliases on a child are inactive and preserved, never written or removed; nesting is refused; unknown
 * keys, siblings and order survive; the result still parses.
 */
public class M13F4SubCheck {
   private static int passed;
   private static int failed;

   private static final String PARENT = "alpha";
   private static final com.bachcter.velocityconduit.types.CommandTypeRegistry COMMANDS =
      com.bachcter.velocityconduit.registry.RegistrySet.builtIns().build().commands();
   private static final String YAML = """
      alpha:
        type: message_self
        command: /alpha
        message: top
        subcommands:
          Help:
            type: message_self
            command: /alpha help
            message: help text
            aliases: [h, hp]
            x-owner: ops
          reload:
            type: broadcast
            command: /alpha reload
            message: reloading
            view_permission: vc.view
      """;

   public static void main(String[] args) throws Exception {
      section("reading", M13F4SubCheck::reading);
      section("add, update, remove, move", M13F4SubCheck::operations);
      section("refusals", M13F4SubCheck::refusals);
      section("the result still parses", M13F4SubCheck::parses);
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

   private static YamlDocument doc() throws Exception {
      return DraftDocuments.load(YAML);
   }

   private static void apply(YamlDocument document, List<EditOp> ops) {
      ops.forEach(op -> op.apply(document));
   }

   private static String message(Runnable body) {
      try {
         body.run();
         return "";
      } catch (RuntimeException e) {
         return String.valueOf(e.getMessage());
      }
   }

   private static Map<String, Object> fields(Object... pairs) {
      Map<String, Object> map = new LinkedHashMap<>();
      for (int i = 0; i < pairs.length; i += 2) {
         map.put((String)pairs[i], pairs[i + 1]);
      }

      return map;
   }

   private static void reading() throws Exception {
      YamlDocument document = doc();
      check(SubcommandForms.names(document, PARENT).equals(List.of("Help", "reload")), "children are listed in config order");
      check(SubcommandForms.inactiveKeys(document, PARENT, "Help").equals(List.of("aliases")), "aliases on a child are reported as inactive");
      check(SubcommandForms.inactiveKeys(document, PARENT, "reload").isEmpty(), "a child without aliases reports nothing");
      check(SubcommandForms.names(DraftDocuments.load("beta:\n  type: message_self\n  command: /b\n  message: x\n"), "beta").isEmpty(),
         "a command without subcommands has none");
   }

   private static void operations() throws Exception {
      YamlDocument document = doc();

      apply(document, SubcommandForms.add(COMMANDS, document, PARENT, "info", "message_self", fields("command", "/alpha info", "message", "info text")));
      check(SubcommandForms.names(document, PARENT).equals(List.of("Help", "reload", "info")), "a new child goes last");
      check("info text".equals(document.getString("alpha.subcommands.info.message")), "the new child carries its fields");

      apply(document, SubcommandForms.update(COMMANDS, document, PARENT, "Help", null, fields("message", "new help")));
      check("new help".equals(document.getString("alpha.subcommands.Help.message")), "an update changes the field");
      check("ops".equals(document.getString("alpha.subcommands.Help.x-owner")), "an update keeps unknown keys");
      check(document.get("alpha.subcommands.Help.aliases") instanceof List<?> l && l.size() == 2, "an update keeps the child's aliases");
      check(SubcommandForms.inactiveKeys(document, PARENT, "Help").equals(List.of("aliases")), "the aliases stay reported as inactive");

      apply(document, SubcommandForms.update(COMMANDS, document, PARENT, "reload", "message_self", Map.of()));
      check("vc.view".equals(document.getString("alpha.subcommands.reload.view_permission")), "changing type keeps the old type's field as inactive");
      check("reloading".equals(document.getString("alpha.subcommands.reload.message")), "the shared message field is kept");

      apply(document, SubcommandForms.add(COMMANDS, document, PARENT, "seq", "sequence", fields("command", "/alpha seq")));
      check(document.get("alpha.subcommands.seq.actions") instanceof List<?> actions && actions.isEmpty(), "a sequence child gets an actions list");

      apply(document, SubcommandForms.move(document, PARENT, "info", -2));
      check(SubcommandForms.names(document, PARENT).equals(List.of("info", "Help", "reload", "seq")), "a move reorders children");
      check("ops".equals(document.getString("alpha.subcommands.Help.x-owner")), "a move keeps each child's contents");

      apply(document, SubcommandForms.remove(document, PARENT, "info"));
      check(SubcommandForms.names(document, PARENT).equals(List.of("Help", "reload", "seq")), "a removal leaves the siblings");
      check("top".equals(document.getString("alpha.message")), "the parent is untouched");
   }

   private static void refusals() throws Exception {
      YamlDocument document = doc();
      check(message(() -> SubcommandForms.add(COMMANDS, document, PARENT, "bad name", "message_self", fields("command", "/x"))).contains("invalid subcommand name"),
         "an invalid name is refused");
      check(message(() -> SubcommandForms.add(COMMANDS, document, PARENT, "HELP", "message_self", fields("command", "/x"))).contains("already exists"),
         "a name that differs only by case is refused, as the parser ignores duplicates");
      check(message(() -> SubcommandForms.add(COMMANDS, document, PARENT, "x", "message_self", fields("message", "m"))).contains("needs a 'command'"),
         "a child needs a command line");
      check(message(() -> SubcommandForms.add(COMMANDS, document, PARENT, "x", "message_self", fields("command", "/x", "aliases", "a"))).contains("aliases are not supported"),
         "aliases cannot be written to a child");
      check(message(() -> SubcommandForms.update(COMMANDS, document, PARENT, "reload", null, fields("subcommands", "x"))).contains("only one level"),
         "a child cannot get its own subcommands");
      check(message(() -> SubcommandForms.add(COMMANDS, document, "alpha.subcommands.reload", "x", "message_self", fields("command", "/x"))).contains("only one level"),
         "a parent that is itself a child is refused");
      check(message(() -> SubcommandForms.remove(document, PARENT, "missing")).contains("no subcommand"), "an unknown child is refused");
      check(message(() -> SubcommandForms.move(document, PARENT, "Help", -1)).contains("already at the top"), "moving past the top is refused");
      YamlDocument scalar = DraftDocuments.load("alpha:\n  type: message_self\n  command: /a\n  message: m\n  subcommands: nope\n");
      check(message(() -> SubcommandForms.add(COMMANDS, scalar, PARENT, "x", "message_self", fields("command", "/x"))).contains("not a mapping"),
         "a non-mapping 'subcommands' is not overwritten");
      check(SubcommandForms.names(document, PARENT).equals(List.of("Help", "reload")), "refused operations changed nothing");
   }

   private static void parses() throws Exception {
      YamlDocument document = doc();
      apply(document, SubcommandForms.add(COMMANDS, document, PARENT, "info", "message_self", fields("command", "/alpha info", "message", "info text")));
      apply(document, SubcommandForms.update(COMMANDS, document, PARENT, "reload", "message_self", Map.of()));
      Problems problems = new Problems();
      List<BaseCommand> children = CommandFactory.createSubcommands(document.getSection(PARENT), "check > alpha", problems);
      check(children.size() == 3, "all three children parse");
      check(problems.entries().stream().anyMatch(e -> e.message().contains("aliases are not supported on subcommands")),
         "the preserved aliases still produce the parser's own warning");
      check(!problems.hasErrors(), "no errors");
   }
}
