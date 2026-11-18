import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.EditorFeedback;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.List;

/**
 * M13F F8: problems inside a nested part of a definition are addressed by where they are. A step of
 * {@code console_command.to-run} is {@code to-run.<key>[.<field>]} and a child of {@code subcommands} is
 * {@code subcommands.<name>[.<field>]}, so the editor can point at the step or child instead of showing a message with
 * no target. The messages themselves are unchanged, the top level keeps its bare keys, and a nested action list no
 * longer reports an action index that would name a block of the top-level list.
 */
public class M13F8Check {
   private static int passed;
   private static int failed;

   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();

   public static void main(String[] args) throws Exception {
      section("console steps are addressed by their stored key", M13F8Check::steps);
      section("subcommands are addressed by their name", M13F8Check::subcommands);
      section("the address scope ends with the nested part", M13F8Check::scopeEnds);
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

   private static Problems command(String yaml) throws Exception {
      YamlDocument document = DraftDocuments.load(yaml);
      Problems problems = new Problems();
      CommandFactory.create(REGISTRIES, "cc", document.getSection("cc"), "commands/c.yml > cc", problems);
      return problems;
   }

   private static Problems children(String yaml) throws Exception {
      YamlDocument document = DraftDocuments.load(yaml);
      Problems problems = new Problems();
      CommandFactory.createSubcommands(REGISTRIES, document.getSection("cc"), "commands/c.yml > cc", problems);
      return problems;
   }

   private static Problems.Entry find(Problems problems, String fragment) {
      return problems.entries().stream().filter(entry -> entry.message().contains(fragment)).findFirst().orElse(null);
   }

   private static String path(Problems.Entry entry) {
      return entry == null || entry.diagnostic() == null ? null : entry.diagnostic().fieldPath();
   }

   private static final String HEAD = "cc:\n  type: console_command\n  command: /cc\n  to-run:\n";

   private static void steps() throws Exception {
      Problems badEnum = command(HEAD + "    '3':\n      executes-on: nobody\n      runs-on: velocity\n      command: say x\n");
      Problems.Entry invalid = find(badEnum, "invalid executes-on");
      check(invalid != null && "to-run.3".equals(path(invalid)) && Diagnostic.Codes.NESTED_INVALID.equals(invalid.diagnostic().code())
            && invalid.diagnostic().actionIndex() == null,
         "a step problem with no identity of its own points at the step: to-run.3");
      check(invalid != null && invalid.message().equals("invalid executes-on 'nobody' (valid values: console, player)") && invalid.where().endsWith("to-run step 3"),
         "its message and route are unchanged");

      Problems missing = command(HEAD + "    first:\n      executes-on: console\n      runs-on: velocity\n");
      Problems.Entry noCommand = find(missing, "missing required field 'command'");
      check(noCommand != null && "to-run.first.command".equals(path(noCommand)) && Diagnostic.Codes.FIELD_MISSING.equals(noCommand.diagnostic().code()),
         "a field problem keeps its code and gets the step in front: to-run.first.command");
      check(EditorFeedback.from(noCommand).field().equals("to-run.first.command"), "and the web feedback carries that path");

      Problems notSection = command(HEAD + "    '4': just text\n");
      check("to-run.4".equals(path(find(notSection, "step must be a section"))), "a step that is not a section is addressed by its key");

      Problems noToRun = command("cc:\n  type: console_command\n  command: /cc\n");
      check("to-run".equals(path(find(noToRun, "missing required field 'to-run'"))), "the top-level to-run problem keeps its bare key");
      Problems empty = command("cc:\n  type: console_command\n  command: /cc\n  to-run: {}\n");
      Problems.Entry none = find(empty, "has no steps");
      check(none == null || none.diagnostic() == null || !String.valueOf(none.diagnostic().fieldPath()).startsWith("to-run."),
         "a problem about the step list as a whole is not addressed to a step");

      Problems twoBad = command(HEAD + "    '1':\n      executes-on: nobody\n      runs-on: velocity\n      command: x\n    '2':\n      executes-on: console\n      runs-on: moon\n      command: y\n");
      check("to-run.1".equals(path(find(twoBad, "invalid executes-on"))) && "to-run.2".equals(path(find(twoBad, "invalid runs-on"))),
         "two failing steps are told apart");
   }

   private static void subcommands() throws Exception {
      Problems badType = children("cc:\n  type: message_self\n  command: /cc\n  message: hi\n  subcommands:\n    bad:\n      type: nope\n      command: /cc bad\n");
      Problems.Entry invalid = find(badType, "invalid type 'nope'");
      check(invalid != null && "subcommands.bad".equals(path(invalid)), "a child problem with no identity points at the child: subcommands.bad");

      Problems noMessage = children("cc:\n  type: message_self\n  command: /cc\n  message: hi\n  subcommands:\n    quiet:\n      type: message_self\n      command: /cc quiet\n");
      Problems.Entry missing = find(noMessage, "missing required field 'message'");
      check(missing != null && "subcommands.quiet.message".equals(path(missing)) && Diagnostic.Codes.FIELD_MISSING.equals(missing.diagnostic().code()),
         "a field problem keeps its code: subcommands.quiet.message");

      Problems badAction = children("cc:\n  type: message_self\n  command: /cc\n  message: hi\n  subcommands:\n    flow:\n      type: sequence\n      command: /cc flow\n      actions:\n        - type: nope\n");
      Problems.Entry action = find(badAction, "invalid type 'nope'");
      check(action != null && "subcommands.flow.actions.1.type".equals(path(action)) && action.diagnostic().actionIndex() == null,
         "an action problem inside a child is addressed through the child and drops the index of the top-level list");

      Problems aliases = children("cc:\n  type: message_self\n  command: /cc\n  message: hi\n  subcommands:\n    help:\n      type: message_self\n      command: /cc help\n      message: m\n      aliases: [h]\n");
      Problems.Entry ignored = find(aliases, "aliases are not supported on subcommands");
      check(ignored != null && "subcommands.help.aliases".equals(path(ignored)) && Diagnostic.Codes.SUBCOMMAND_ALIASES_IGNORED.equals(ignored.diagnostic().code()),
         "the ignored-alias warning points at the child's aliases");
      check(ignored != null && ignored.message().equals("aliases are not supported on subcommands; ignored"), "with its text unchanged");

      Problems badName = children("cc:\n  type: message_self\n  command: /cc\n  message: hi\n  subcommands:\n    'bad name':\n      type: message_self\n      command: /cc x\n      message: m\n");
      check("subcommands.bad name".equals(path(find(badName, "invalid subcommand name"))), "an invalid child name is addressed by the stored key");

      Problems fine = children("cc:\n  type: message_self\n  command: /cc\n  message: hi\n  subcommands:\n    ok:\n      type: message_self\n      command: /ok\n      message: m\n");
      check(!fine.hasErrors() && fine.entries().isEmpty(), "a valid child (its command text matches its name) raises nothing: " + fine.entries());
   }

   private static void scopeEnds() throws Exception {
      YamlDocument document = DraftDocuments.load("cc:\n  type: message_self\n  command: /cc\n  message: hi\n  subcommands:\n    bad:\n      type: nope\n      command: /cc bad\n");
      Problems problems = new Problems();
      CommandFactory.createSubcommands(REGISTRIES, document.getSection("cc"), "w", problems);
      problems.error("x", "a later problem of the top level");
      Problems.Entry later = problems.entries().get(problems.entries().size() - 1);
      check(later.diagnostic() == null, "after the nested part the scope is closed: a plain problem has no address");
      problems.error("x", "another", Diagnostic.field("code", "message"));
      check("message".equals(problems.entries().get(problems.entries().size() - 1).diagnostic().fieldPath()), "and a top-level field keeps its bare key");

      Problems manual = new Problems();
      try (Problems.PathScope outer = manual.scope("a")) {
         try (Problems.PathScope inner = manual.scope("b")) {
            manual.error("w", "deep", Diagnostic.field("c", "k"));
         }

         manual.error("w", "outer", Diagnostic.field("c", "k"));
      }

      manual.error("w", "none", Diagnostic.field("c", "k"));
      check("a.b.k".equals(manual.entries().get(0).diagnostic().fieldPath()) && "a.k".equals(manual.entries().get(1).diagnostic().fieldPath())
            && "k".equals(manual.entries().get(2).diagnostic().fieldPath()), "scopes nest and unwind");
   }
}
