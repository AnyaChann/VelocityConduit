import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M11a pure-logic checks: the structured {@link Diagnostic} a producer attaches to a {@link Problems.Entry}.
 *
 * <p>Covers the M11-T1 acceptance criteria: a problem whose message embeds a field key carries the same
 * {@code fieldPath} plus a stable {@code code}; an action-list problem carries the one-based {@code actionIndex}
 * and a dotted {@code actions.&lt;index&gt;.&lt;key&gt;} path; a problem that cannot be mapped to a field carries
 * {@code fieldPath == null}; and the original message/where strings are untouched (checked by requiring the exact
 * message text while the diagnostic is present). No proxy and no Velocity runtime are needed.
 */
public class M11aCheck {
   private static final String WHERE = "commands/x.yml > t";
   private static final String TRIGGER_WHERE = "triggers/t.yml > x";
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("CommandValidator.text carries fieldPath, code and kind", M11aCheck::commandValidator);
      section("regression: missing required field 'command' maps to command, never message", M11aCheck::commandRegression);
      section("CommandFactory.create maps actions, to-run and otherPlayer", M11aCheck::commandFactory);
      section("ActionParser carries the one-based per-action index and path", M11aCheck::actionParser);
      section("TriggerFactory maps on, every and scope", M11aCheck::triggerFactory);
      section("unmappable problems carry fieldPath == null", M11aCheck::unmappable);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- CommandValidator

   private static void commandValidator() throws Exception {
      Section section = yaml("""
         root:
           present: hi
           asList:
             - a
             - b
           asSection:
             x: y
           blank: "   "
         """).getSection("root");

      Problems problems = new Problems();
      CommandValidator.text(section, "missing", false, "f > c", problems);
      Diagnostic missing = diag(problems, "missing required field 'missing'");
      check(missing != null
         && "missing".equals(missing.fieldPath())
         && Diagnostic.Codes.FIELD_MISSING.equals(missing.code())
         && missing.kind() == Diagnostic.Kind.COMMAND
         && missing.severity() == Diagnostic.Severity.ERROR
         && "missing required field 'missing'".equals(missing.detail()),
         "a missing required field maps to its own key with code field.missing " + missing);

      problems = new Problems();
      CommandValidator.text(section, "asList", false, "f > c", problems);
      Diagnostic asList = diag(problems, "must be text, not a list");
      check(asList != null && "asList".equals(asList.fieldPath()) && Diagnostic.Codes.FIELD_NOT_LIST.equals(asList.code()),
         "a list where text is required maps to field.not_list " + asList);

      problems = new Problems();
      CommandValidator.text(section, "asSection", false, "f > c", problems);
      Diagnostic asSection = diag(problems, "must be text");
      check(asSection != null && "asSection".equals(asSection.fieldPath()) && Diagnostic.Codes.FIELD_NOT_TEXT.equals(asSection.code()),
         "a section where text is required maps to field.not_text " + asSection);

      problems = new Problems();
      CommandValidator.text(section, "blank", false, "f > c", problems);
      Diagnostic blank = diag(problems, "is empty");
      check(blank != null && "blank".equals(blank.fieldPath()) && Diagnostic.Codes.FIELD_EMPTY.equals(blank.code()),
         "a blank field maps to field.empty " + blank);
   }

   private static void commandRegression() throws Exception {
      Problems problems = new Problems();
      BaseCommand command = CommandFactory.create(
         "x",
         yaml("commands:\n  x:\n    type: broadcast\n    message: hi\n").getSection("commands.x"),
         "f > x",
         problems
      );
      Diagnostic diag = diag(problems, "missing required field 'command'");
      check(command == null, "a command without 'command' is rejected " + describe(problems));
      check(diag != null && "command".equals(diag.fieldPath()),
         "missing required field 'command' yields fieldPath 'command' " + diag);
      check(diag != null && !"message".equals(diag.fieldPath()),
         "missing required field 'command' never yields fieldPath 'message' " + diag);
   }

   // ---------------------------------------------------------------- CommandFactory

   private static void commandFactory() throws Exception {
      Problems problems = new Problems();
      CommandFactory.create("x", yaml("commands:\n  x:\n    type: sequence\n    command: /x\n").getSection("commands.x"), "f > x", problems);
      Diagnostic actions = diag(problems, "missing required field 'actions'");
      check(actions != null && "actions".equals(actions.fieldPath()) && Diagnostic.Codes.FIELD_MISSING.equals(actions.code()) && actions.kind() == Diagnostic.Kind.COMMAND,
         "a sequence without actions maps to actions " + actions);

      problems = new Problems();
      CommandFactory.create("x", yaml("commands:\n  x:\n    type: console_command\n    command: /x\n").getSection("commands.x"), "f > x", problems);
      Diagnostic toRun = diag(problems, "missing required field 'to-run'");
      check(toRun != null && "to-run".equals(toRun.fieldPath()) && Diagnostic.Codes.FIELD_MISSING.equals(toRun.code()),
         "a console_command without to-run maps to to-run " + toRun);

      problems = new Problems();
      CommandFactory.create(
         "x",
         yaml("commands:\n  x:\n    type: message_other_player\n    command: /x [message:greedy_string]\n    message: hi\n").getSection("commands.x"),
         "f > x",
         problems
      );
      Diagnostic otherPlayer = diag(problems, "needs a parameter named 'otherPlayer'");
      check(otherPlayer != null && "command".equals(otherPlayer.fieldPath()) && Diagnostic.Codes.COMMAND_MISSING_PARAMETER.equals(otherPlayer.code()),
         "message_other_player without the otherPlayer parameter maps to command " + otherPlayer);
   }

   // ---------------------------------------------------------------- ActionParser

   private static void actionParser() throws Exception {
      List<Object> entries = list(m("type", "message", "message", "ok"), m("type", "message"));
      Problems problems = new Problems();
      ActionSequence sequence = ActionParser.parse("t", entries, List.of(), WHERE, problems);
      Diagnostic second = diag(problems, "missing required field 'message'");
      check(sequence == null, "the bad second action rejects the list " + describe(problems));
      check(second != null
         && "actions.2.message".equals(second.fieldPath())
         && Integer.valueOf(2).equals(second.actionIndex())
         && Diagnostic.Codes.FIELD_MISSING.equals(second.code())
         && second.kind() == Diagnostic.Kind.COMMAND,
         "the second action maps to actions.2.message with actionIndex 2 " + second);

      problems = new Problems();
      ActionParser.parse("t", entries, List.of(), WHERE, problems, true, List.of());
      Diagnostic triggerSecond = diag(problems, "missing required field 'message'");
      check(triggerSecond != null && triggerSecond.kind() == Diagnostic.Kind.TRIGGER,
         "the trigger flavour of the parser marks the action as trigger-kind " + triggerSecond);

      problems = new Problems();
      ActionParser.parse("t", List.of(), List.of(), WHERE, problems);
      Diagnostic empty = diag(problems, "field 'actions' is empty");
      check(empty != null && "actions".equals(empty.fieldPath()) && empty.actionIndex() == null && Diagnostic.Codes.ACTIONS_EMPTY.equals(empty.code()),
         "an empty list carries the actions path with no action index " + empty);
   }

   // ---------------------------------------------------------------- TriggerFactory

   private static void triggerFactory() throws Exception {
      Problems problems = new Problems();
      load(problems, "triggers:\n  x:\n    actions:\n      - type: message\n        message: hi\n");
      Diagnostic on = diag(problems, "missing required field 'on'");
      check(on != null && "on".equals(on.fieldPath()) && Diagnostic.Codes.TRIGGER_MISSING_ON.equals(on.code()) && on.kind() == Diagnostic.Kind.TRIGGER,
         "a trigger without 'on' maps to on " + on);

      problems = new Problems();
      load(problems, "triggers:\n  x:\n    on: interval\n    every: soon\n    actions:\n      - type: message\n        message: hi\n");
      Diagnostic every = diag(problems, "invalid 'every'");
      check(every != null && "every".equals(every.fieldPath()) && Diagnostic.Codes.TRIGGER_INVALID_EVERY.equals(every.code()),
         "an invalid 'every' maps to every " + every);

      problems = new Problems();
      load(problems, "triggers:\n  x:\n    on: interval\n    every: 10m\n    scope: sometimes\n    actions:\n      - type: message\n        message: hi\n");
      Diagnostic scope = diag(problems, "invalid 'scope'");
      check(scope != null && "scope".equals(scope.fieldPath()) && Diagnostic.Codes.TRIGGER_INVALID_SCOPE.equals(scope.code()),
         "an invalid 'scope' maps to scope " + scope);

      problems = new Problems();
      load(problems, "triggers:\n  x:\n    on: made_up\n    actions:\n      - type: message\n        message: hi\n");
      Diagnostic badOn = diag(problems, "invalid trigger");
      check(badOn != null && "on".equals(badOn.fieldPath()) && Diagnostic.Codes.TRIGGER_INVALID_ON.equals(badOn.code()),
         "an unknown event maps to on " + badOn);
   }

   private static void unmappable() throws Exception {
      Problems problems = new Problems();
      load(
         problems,
         "triggers:\n  x:\n    on: join\n    actions:\n      - type: message\n        message: hi\n",
         "triggers:\n  x:\n    on: join\n    actions:\n      - type: message\n        message: hi\n"
      );
      Problems.Entry duplicate = entry(problems, "duplicate trigger name");
      check(
         duplicate != null && duplicate.diagnostic() == null,
         "a definition-level problem with no field carries fieldPath == null " + duplicate
      );
   }

   // ---------------------------------------------------------------- helpers

   private static TriggerSet load(Problems problems, String... files) throws Exception {
      List<ConfigManager.Source> sources = new ArrayList<>();
      for (int i = 0; i < files.length; i++) {
         YamlDocument document = YamlDocument.create(new ByteArrayInputStream(files[i].getBytes(StandardCharsets.UTF_8)));
         Section root = document.contains("triggers") ? document.getSection("triggers") : document;
         sources.add(new ConfigManager.Source("triggers/t" + (i + 1) + ".yml", root));
      }

      return TriggerFactory.parse(sources, problems);
   }

   private static Problems.Entry entry(Problems problems, String fragment) {
      return problems.entries().stream().filter(e -> e.message().contains(fragment)).findFirst().orElse(null);
   }

   private static Diagnostic diag(Problems problems, String fragment) {
      Problems.Entry entry = entry(problems, fragment);
      return entry == null ? null : entry.diagnostic();
   }

   private static Map<String, Object> m(Object... keyValues) {
      Map<String, Object> map = new LinkedHashMap<>();
      for (int i = 0; i < keyValues.length; i += 2) {
         map.put((String)keyValues[i], keyValues[i + 1]);
      }

      return map;
   }

   private static List<Object> list(Object... items) {
      return new ArrayList<>(List.of(items));
   }

   private static YamlDocument yaml(String text) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
   }

   private static String describe(Problems problems) {
      return problems.entries().isEmpty() ? "(no problems)" : problems.entries().toString();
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

   private static void check(boolean condition, String name) {
      if (condition) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }

   private interface Body {
      void run() throws Exception;
   }
}
