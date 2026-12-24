import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Messages;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * M34b: a reload says what it changed, or that it changed nothing. The comparison between two loads (by the content of
 * each definition, not its place in a file), the words of the messages in both languages, and the counts that
 * M34a made right and M34b carried into the editors' summaries.
 */
public final class M34bReloadCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what, Object detail) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what + " [" + detail + "]");
      }
   }

   private static ConfigManager.Source source(String file, String yaml) throws Exception {
      return new ConfigManager.Source(file, YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8))));
   }

   public static void main(String[] args) throws Exception {
      String commands = "hello:\n  type: sequence\n  command: hello\n  actions:\n  - type: message\n    message: hi\n"
         + "bye:\n  type: sequence\n  command: bye\n  actions:\n  - type: message\n    message: bye\n";
      String triggers = "welcome:\n  on: join\n  actions:\n  - type: message\n    message: hi\n";
      Map<String, String> first = CommandsManager.signatures(List.of(source("commands/a.yaml", commands)), List.of(source("triggers/a.yaml", triggers)));

      System.out.println("-- what two loads say about each definition");
      check(first.size() == 3 && first.containsKey("c:hello") && first.containsKey("t:welcome"), "a signature per command and per trigger, by kind and lower-case name", first.keySet());
      check(LoadReport.Change.between(first, first).isEmpty(), "the same files again: nothing changed", "");
      Map<String, String> moved = CommandsManager.signatures(
         List.of(source("commands/b.yaml", commands.replace("\n  command: hello", "\n  command: hello"))), List.of(source("triggers/zz.yaml", triggers)));
      check(LoadReport.Change.between(first, moved).isEmpty(), "the same definitions in other files: nothing changed (a move is not a change)", "");
      Map<String, String> comments = CommandsManager.signatures(
         List.of(source("commands/a.yaml", "# a note\n" + commands)), List.of(source("triggers/a.yaml", triggers)));
      check(LoadReport.Change.between(first, comments).isEmpty(), "a comment is not a change", "");

      Map<String, String> edited = CommandsManager.signatures(
         List.of(source("commands/a.yaml", commands.replace("message: hi", "message: hello there") + "extra:\n  type: sequence\n  command: extra\n  actions:\n  - type: message\n    message: x\n")),
         List.of(source("triggers/a.yaml", triggers.replace("on: join", "on: leave"))));
      LoadReport.Change change = LoadReport.Change.between(first, edited);
      check(change.commandsAdded() == 1 && change.commandsChanged() == 1 && change.commandsRemoved() == 0, "one command added, one changed", change);
      check(change.triggersChanged() == 1 && change.triggersAdded() == 0 && change.triggersRemoved() == 0, "one trigger changed", change);

      Map<String, String> gone = CommandsManager.signatures(List.of(source("commands/a.yaml", "hello:\n  type: sequence\n  command: hello\n  actions:\n  - type: message\n    message: hi\n")), List.of());
      LoadReport.Change removed = LoadReport.Change.between(first, gone);
      check(removed.commandsRemoved() == 1 && removed.triggersRemoved() == 1 && removed.commandsChanged() == 0, "a definition that is gone counts as removed, for each kind", removed);
      Map<String, String> switchedOff = CommandsManager.signatures(List.of(source("commands/a.yaml", commands.replace("hello:\n", "hello:\n  enabled: false\n"))), List.of(source("triggers/a.yaml", triggers)));
      check(LoadReport.Change.between(first, switchedOff).commandsChanged() == 1, "switching a definition off is a change", "");

      String nested = "info:\n  type: message_self\n  command: info\n  message: hi\n  subcommands:\n    rules:\n      command: rules\n      message: r\n"
         + "tour:\n  type: console_command\n  command: tour\n  to-run:\n    1:\n      command: say hi\n      runs-on: velocity\n";
      Map<String, String> n1 = CommandsManager.signatures(List.of(source("a.yaml", nested)), List.of());
      Map<String, String> n2 = CommandsManager.signatures(List.of(source("b.yaml", nested)), List.of());
      check(LoadReport.Change.between(n1, n2).isEmpty(), "a command with sections inside (subcommands, to-run) read twice is not a change", n1);
      Map<String, String> n3 = CommandsManager.signatures(List.of(source("a.yaml", nested.replace("message: r", "message: rules!"))), List.of());
      check(LoadReport.Change.between(n1, n3).commandsChanged() == 1, "and a change deep inside one is seen", "");

      System.out.println("-- the files the plugin ships: read twice, the same");
      for (String[] bundled : new String[][] {{"src/main/resources/default-commands.yaml", "c"}, {"src/main/resources/default-triggers.yaml", "t"},
         {"tools/check/fixtures/example-commands.yaml", "c"}, {"tools/check/fixtures/example-triggers.yaml", "t"}}) {
         String text = java.nio.file.Files.readString(java.nio.file.Path.of(bundled[0]), StandardCharsets.UTF_8);
         Map<String, String> one = "c".equals(bundled[1]) ? CommandsManager.signatures(List.of(source("a.yaml", text)), List.of()) : CommandsManager.signatures(List.of(), List.of(source("a.yaml", text)));
         Map<String, String> two = "c".equals(bundled[1]) ? CommandsManager.signatures(List.of(source("b.yaml", text)), List.of()) : CommandsManager.signatures(List.of(), List.of(source("b.yaml", text)));
         List<String> differing = new java.util.ArrayList<>();
         for (String key : one.keySet()) {
            if (!one.get(key).equals(two.get(key))) {
               differing.add(key + ": " + one.get(key) + " <> " + two.get(key));
            }
         }
         check(!one.isEmpty() && differing.isEmpty() && LoadReport.Change.between(one, two).isEmpty(), bundled[0] + ": the same text read twice is not a change (" + one.size() + " definitions)", differing);
      }

      System.out.println("-- the words of the reload message");
      check(Messages.format("en", "chat.reload.unchanged", "commands", 1, "triggers", 2).equals("Nothing changed: still 1 command and 2 triggers."),
         "English: nothing changed, still 1 command and 2 triggers", Messages.format("en", "chat.reload.unchanged", "commands", 1, "triggers", 2));
      check(Messages.format("en", "chat.reload.commandsAdded", "count", 1).equals("1 command added")
         && Messages.format("en", "chat.reload.triggersChanged", "count", 2).equals("2 triggers changed"), "English: each part has its own plural", "");
      check(Messages.format("en", "chat.reload.changed", "commands", 3, "triggers", 1, "summary", "1 command added, 1 trigger changed")
         .equals("Reloaded 3 commands and 1 trigger: 1 command added, 1 trigger changed."), "English: reloaded 3 commands and 1 trigger: ...", "");
      String vi = Messages.format("vi", "chat.reload.unchanged", "commands", 1, "triggers", 2);
      check(vi.contains("1 lệnh") && vi.contains("2 trigger") && !vi.contains("{"), "Vietnamese: the same, with its numbers", vi);
      check(Messages.format("vi", "chat.reload.triggersRemoved", "count", 2).equals("xoá 2 trigger"), "Vietnamese parts read as a list", Messages.format("vi", "chat.reload.triggersRemoved", "count", 2));

      System.out.println("-- counts in the editors' summaries (no \"(s)\")");
      check(Messages.format("en", "preview.count.fields", "count", 1).equals("1 field") && Messages.format("en", "preview.count.fields", "count", 3).equals("3 fields"), "1 field, 3 fields", "");
      check(Messages.format("en", "preview.count.actions", "count", 1).equals("1 action") && Messages.format("en", "preview.count.items", "count", 2).equals("2 items"), "1 action, 2 items", "");
      check(Messages.format("vi", "preview.count.actions", "count", 2).equals("2 hành động"), "Vietnamese has one form", Messages.format("vi", "preview.count.actions", "count", 2));

      System.out.println("\nM34bReloadCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
