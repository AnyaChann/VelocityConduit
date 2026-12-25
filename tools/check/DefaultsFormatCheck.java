import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The shipped examples (default-commands.yaml, default-triggers.yaml, copied to commands/default.yaml and
 * triggers/default.yaml on a first start) are written in the editor's own format: exactly what the editor writes when it
 * serialises a document, {@code DraftDocuments.load(text).dump()}. Written by hand, the first change made in Weditor or
 * the chat editor rewrote the whole file (flow lists became block lists, quotes and list indentation changed), so Review
 * & apply and the backups showed a diff of every line. Now an edit changes only its own lines, and so does the first
 * definition of a file that has none ({@code triggers: {}}).
 *
 * <p>The hand-written copies kept in tools/check/fixtures (flow lists, double quotes, number keys) still load with no
 * errors or warnings and hold the same data as the longer example files that shipped up to 1.9.1, so YAML written by hand in that style keeps working. Needs no proxy.
 *
 * <p>To put an edited example file back in the editor's format, run this check: when a file is not, it writes the
 * editor's version to a temporary file and prints where.
 */
public final class DefaultsFormatCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      for (String kind : List.of("commands", "triggers")) {
         editorFormat(kind);
      }

      firstDefinition("default-triggers.yaml", shipped("triggers"), "triggers");
      editOnlyChangesItsLines("example-commands.yaml", examples("commands"), "commands.welcomedemo.actions");
      editOnlyChangesItsLines("example-triggers.yaml", examples("triggers"), "triggers.leave-broadcast.actions");
      handWrittenCommands();
      handWrittenTriggers();
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void editorFormat(String kind) throws Exception {
      String shipped = shipped(kind);
      String dumped = DraftDocuments.load(shipped).dump();
      String where = "";
      if (!shipped.equals(dumped)) {
         Path expected = Files.createTempFile("default-" + kind + "-editor-format", ".yaml");
         Files.writeString(expected, dumped, StandardCharsets.UTF_8);
         where = " -- " + firstDifference(shipped, dumped) + "; the editor's version is in " + expected;
      }

      check(shipped.equals(dumped), "default-" + kind + ".yaml is in the editor's own format: serialising it changes nothing" + where);
   }

   // What the editor does for a structural edit (ActionLists: the list set again with one entry more, then a dump):
   // only the new entry's lines appear, nothing else in the file moves.
   private static void editOnlyChangesItsLines(String file, String shipped, String route) throws Exception {
      YamlDocument document = DraftDocuments.load(shipped);
      List<Object> actions = new ArrayList<>(document.getList(route));
      Map<String, Object> added = new LinkedHashMap<>();
      added.put("type", "message");
      added.put("message", "<white>One more line.");
      actions.add(added);
      document.set(route, actions);
      int[] changed = lineDiff(lines(shipped), lines(document.dump()));
      check(changed[0] == 0 && changed[1] == 2,
         file + ": adding an action in the editor changes only its own 2 lines (removed " + changed[0] + ", added " + changed[1] + ")");
   }

   // The first definition of a file that holds none: "triggers: {}" becomes "triggers:" with it below, and the comments stay.
   private static void firstDefinition(String file, String shipped, String kind) throws Exception {
      YamlDocument document = DraftDocuments.load(shipped);
      document.set(kind + ".first.on", "join");
      document.set(kind + ".first.actions", new ArrayList<>(List.of(new LinkedHashMap<>(Map.of("type", "message")))));
      String after = document.dump(), empty = kind + ": {}\n", comments = shipped.substring(0, shipped.length() - empty.length());
      check(shipped.endsWith(empty) && after.equals(comments + kind + ":\n  first:\n    on: join\n    actions:\n    - type: message\n"), file + ": the first definition goes where the empty list was, and no comment moves");
   }

   private static void handWrittenCommands() throws Exception {
      String text = fixture("commands");
      Section commands = YamlDocument.create(stream(text)).getSection("commands");
      int clean = 0;
      for (Object key : commands.getKeys()) {
         Section copy = YamlDocument.create(stream(text)).getSection("commands." + key);
         copy.set("enabled", true);
         Problems problems = new Problems();
         BaseCommand command = CommandFactory.create(String.valueOf(key), copy, "hand-written > " + key, problems);
         CommandFactory.createSubcommands(copy, "hand-written > " + key, problems);
         if (command != null && problems.size() == 0) {
            clean++;
         } else {
            System.out.println("        " + key + ": " + problems.entries());
         }
      }

      check(commands.getKeys().size() >= 7 && clean == commands.getKeys().size(),
         "the hand-written commands (flow lists, double quotes, number keys) all load with no errors or warnings (" + clean + " of " + commands.getKeys().size() + ")");
      check(sameData(text, examples("commands")), "the hand-written commands hold the same data as the example file in the editor's format");
   }

   private static void handWrittenTriggers() throws Exception {
      String text = fixture("triggers");
      Section triggers = YamlDocument.create(stream(text)).getSection("triggers");
      int count = 0;
      for (Object key : triggers.getKeys()) {
         triggers.getSection(String.valueOf(key)).set("enabled", true);
         count++;
      }

      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/default.yaml", triggers)), problems);
      check(count >= 10 && set.all().size() == count && problems.size() == 0,
         "the hand-written triggers (flow lists, double quotes, a quoted time) all load with no errors or warnings (" + set.all().size() + " of " + count + ")" + (problems.size() == 0 ? "" : " " + problems.entries()));
      check(sameData(text, examples("triggers")), "the hand-written triggers hold the same data as the example file in the editor's format");
   }

   // The same data: the editor's serialisation of both, comments and blank lines aside (the shipped comments were
   // reworded where the editor's format made them wrong).
   private static boolean sameData(String handWritten, String shipped) throws Exception {
      return withoutComments(DraftDocuments.load(handWritten).dump()).equals(withoutComments(shipped));
   }

   private static String withoutComments(String text) {
      StringBuilder out = new StringBuilder();
      for (String line : lines(text)) {
         if (!line.isBlank() && !line.stripLeading().startsWith("#")) {
            out.append(line).append('\n');
         }
      }

      return out.toString();
   }

   /** {removed, added} lines between two texts, by their longest common subsequence. */
   private static int[] lineDiff(List<String> before, List<String> after) {
      int[][] common = new int[before.size() + 1][after.size() + 1];
      for (int i = before.size() - 1; i >= 0; i--) {
         for (int j = after.size() - 1; j >= 0; j--) {
            common[i][j] = before.get(i).equals(after.get(j)) ? common[i + 1][j + 1] + 1 : Math.max(common[i + 1][j], common[i][j + 1]);
         }
      }

      int kept = common[0][0];
      return new int[] {before.size() - kept, after.size() - kept};
   }

   private static String firstDifference(String expected, String actual) {
      List<String> a = lines(expected);
      List<String> b = lines(actual);
      for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
         String left = i < a.size() ? a.get(i) : "(end of file)";
         String right = i < b.size() ? b.get(i) : "(end of file)";
         if (!left.equals(right)) {
            return "line " + (i + 1) + " is '" + left + "', the editor writes '" + right + "'";
         }
      }

      return "the files differ";
   }

   private static List<String> lines(String text) {
      return List.of(text.split("\n", -1));
   }

   // Line endings depend on the checkout (Windows turns LF into CRLF); the editor writes LF.
   private static String shipped(String kind) throws Exception {
      try (InputStream in = DefaultsFormatCheck.class.getResourceAsStream("/default-" + kind + ".yaml")) {
         if (in == null) {
            throw new IllegalStateException("default-" + kind + ".yaml is not on the classpath");
         }

         return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
      }
   }

   // The longer example files that shipped up to 1.9.1 (M38a): servers installed before still have them.
   private static String examples(String kind) throws Exception {
      return Files.readString(Path.of("tools/check/fixtures/example-" + kind + ".yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n");
   }

   private static String fixture(String kind) throws Exception {
      return Files.readString(Path.of("tools/check/fixtures/handwritten-default-" + kind + ".yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n");
   }

   private static InputStream stream(String text) {
      return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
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
}
