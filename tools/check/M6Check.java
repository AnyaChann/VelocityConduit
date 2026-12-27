import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.CommandAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-logic checks for M6: the 'interval' trigger type and its 'every' / 'start' fields, the 'console_command' and
 * 'player_command' actions (syntax, errors, warnings), that typed commands do not accept them, and the shipped
 * examples. How they run is in M6Runtime. Needs no proxy. Prints one line per check, exit code 1 on failure.
 */
public class M6Check {
   private static int passed;
   private static int failed;
   private static final String MSG = "    actions:\n      - type: message\n        message: hi\n";

   public static void main(String[] args) {
      try {
         section("trigger type", M6Check::triggerType);
         section("commands: syntax", M6Check::commandSyntax);
         section("commands: errors and warnings", M6Check::commandProblems);
         section("commands: not in typed commands", M6Check::typedCommands);
         section("interval: syntax", M6Check::intervalSyntax);
         section("interval: errors and warnings", M6Check::intervalProblems);
         section("shipped files", M6Check::shipped);
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }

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

   private static TriggerSet load(Problems problems, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", document.getSection("triggers"))), problems);
   }

   private static String trigger(String body) {
      return "triggers:\n  a:\n" + body;
   }

   /** A join trigger whose only action has the given lines (already indented by six spaces for the fields). */
   private static String action(String... lines) {
      StringBuilder yaml = new StringBuilder("    on: join\n    actions:\n");
      for (int i = 0; i < lines.length; i++) {
         yaml.append(i == 0 ? "      - " : "        ").append(lines[i]).append('\n');
      }

      return trigger(yaml.toString());
   }

   private static CommandAction firstCommand(TriggerSet set) {
      Trigger trigger = set.find("a");
      if (trigger == null) {
         return null;
      }

      ActionSequence.Step step = trigger.actions().steps().get(0);
      return step.action() instanceof CommandAction command ? command : null;
   }

   // ---------------------------------------------------------------- trigger type

   private static void triggerType() {
      check(TriggerType.parse("interval") == TriggerType.INTERVAL, "interval is a trigger type");
      check(TriggerType.parse(" Interval ") == TriggerType.INTERVAL, "case and spaces are forgiven");
      check(TriggerType.INTERVAL.id.equals("interval"), "its id is interval");
      check(TriggerType.validValues().contains("interval"), "validValues lists it (" + TriggerType.validValues() + ")");
      check(TriggerType.parse("every") == null && TriggerType.parse("schedules") == null, "near misses are not accepted");
   }

   // ---------------------------------------------------------------- the commands

   private static void commandSyntax() throws Exception {
      Problems problems = new Problems();
      CommandAction console = firstCommand(load(problems, action("type: console_command", "command: \"send %player_name% lobby\"")));
      check(console != null && console.mode() == CommandAction.Mode.CONSOLE && console.command().equals("send %player_name% lobby") && problems.size() == 0,
         "console_command is valid and clean " + describe(problems));

      Problems plain = new Problems();
      CommandAction proxy = firstCommand(load(plain, action("type: player_command", "command: server lobby")));
      check(proxy != null && proxy.mode() == CommandAction.Mode.PLAYER_PROXY && plain.size() == 0, "player_command runs on the proxy by default " + describe(plain));

      Problems velocity = new Problems();
      CommandAction shouting = firstCommand(load(velocity, action("type: Player-Command", "command: server lobby", "runs-on: VELOCITY")));
      check(shouting != null && shouting.mode() == CommandAction.Mode.PLAYER_PROXY && velocity.size() == 0, "type and runs-on ignore case, runs-on: velocity is the default " + describe(velocity));

      Problems backend = new Problems();
      CommandAction chat = firstCommand(load(backend, action("type: player_command", "command: \"/spawn\"", "runs-on: backend")));
      check(chat != null && chat.mode() == CommandAction.Mode.PLAYER_BACKEND && backend.size() == 0, "runs-on: backend with a leading '/' is valid and clean " + describe(backend));

      Problems known = new Problems();
      load(known, action("type: console_command", "command: \"log %player_name% %server_name% %trigger% %first_join% %previous_server% %auth_method%\""));
      check(known.size() == 0, "the trigger placeholders are known in a command " + describe(known));
   }

   private static void commandProblems() throws Exception {
      Problems slash = new Problems();
      CommandAction withSlash = firstCommand(load(slash, action("type: console_command", "command: \"/say hi\"")));
      check(withSlash != null && slash.errors() == 0 && has(slash, Problems.Level.WARN, "starts with '/'"), "a leading '/' on a proxy command warns (it is removed) " + describe(slash));

      Problems playerSlash = new Problems();
      load(playerSlash, action("type: player_command", "command: \"/server lobby\""));
      check(playerSlash.errors() == 0 && has(playerSlash, Problems.Level.WARN, "starts with '/'"), "the same for player_command on the proxy " + describe(playerSlash));

      Problems noSlash = new Problems();
      CommandAction bare = firstCommand(load(noSlash, action("type: player_command", "command: spawn", "runs-on: backend")));
      check(bare != null && noSlash.errors() == 0 && has(noSlash, Problems.Level.WARN, "chat line"), "a backend line without '/' warns (it is chat) " + describe(noSlash));

      Problems badRunsOn = new Problems();
      check(firstCommand(load(badRunsOn, action("type: player_command", "command: x", "runs-on: nowhere"))) == null && has(badRunsOn, Problems.Level.ERROR, "invalid runs-on 'nowhere'"),
         "an unknown runs-on is an error " + describe(badRunsOn));

      Problems missing = new Problems();
      load(missing, action("type: console_command"));
      check(has(missing, Problems.Level.ERROR, "missing required field 'command'"), "a command is required " + describe(missing));

      Problems blank = new Problems();
      load(blank, action("type: console_command", "command: \"  \""));
      check(has(blank, Problems.Level.ERROR, "empty"), "a blank command is an error " + describe(blank));

      Problems list = new Problems();
      load(list, action("type: console_command", "command: [a, b]"));
      check(has(list, Problems.Level.ERROR, "single line"), "a list is not a command " + describe(list));

      Problems section = new Problems();
      load(section, action("type: console_command", "command:", "  x: y"));
      check(has(section, Problems.Level.ERROR, "must be text"), "a section is not a command " + describe(section));

      Problems consoleRunsOn = new Problems();
      CommandAction ignored = firstCommand(load(consoleRunsOn, action("type: console_command", "command: log", "runs-on: backend")));
      check(ignored != null && ignored.mode() == CommandAction.Mode.CONSOLE && has(consoleRunsOn, Problems.Level.WARN, "runs-on"), "console_command has no runs-on, it is ignored with a warning " + describe(consoleRunsOn));

      Problems placeholder = new Problems();
      load(placeholder, action("type: console_command", "command: \"give %nope% x\""));
      check(placeholder.errors() == 0 && has(placeholder, Problems.Level.WARN, "%nope%"), "an unknown placeholder in a command warns " + describe(placeholder));

      Problems unknownField = new Problems();
      load(unknownField, action("type: console_command", "command: log", "extra: 1"));
      check(unknownField.errors() == 0 && has(unknownField, Problems.Level.WARN, "extra"), "an unknown field warns " + describe(unknownField));

      Problems bogus = new Problems();
      load(bogus, action("type: teleport", "command: x"));
      check(has(bogus, Problems.Level.ERROR, "console_command, player_command"), "the list of valid types in a trigger names the two commands " + describe(bogus));
   }

   private static void typedCommands() {
      // A typed command's sequence takes console_command and player_command too (before, only triggers did).
      List<Object> consoleEntry = List.of(Map.of("type", "console_command", "command", "say hi"));
      Problems console = new Problems();
      check(ActionParser.parse("c", consoleEntry, List.of(), "commands/x", console) != null && !console.hasErrors(),
         "a typed command's sequence accepts console_command " + describe(console));

      Problems player = new Problems();
      check(ActionParser.parse("c", List.of(Map.of("type", "player_command", "command", "spawn")), List.of(), "commands/x", player) != null
         && !player.hasErrors(), "and player_command " + describe(player));

      Problems unknown = new Problems();
      check(ActionParser.parse("c", List.of(Map.of("type", "teleport", "command", "x")), List.of(), "commands/x", unknown) == null
         && has(unknown, Problems.Level.ERROR, "valid action types: message, broadcast, title, actionbar, bossbar, animation, sound, set_var, connect, tablist, clear_title, kick, resource_pack, transfer, console_command, player_command)"),
         "the list it offers is the registry's (M17F added set_var … transfer; console_command and player_command now too) " + describe(unknown));
      Problems runTrigger = new Problems();
      check(ActionParser.parse("c", List.of(Map.of("type", "run_trigger", "trigger", "t")), List.of(), "commands/x", runTrigger) == null
         && has(runTrigger, Problems.Level.ERROR, "run_trigger is only available in triggers"), "run_trigger stays trigger-only (it needs a chain) " + describe(runTrigger));
   }

   // ---------------------------------------------------------------- interval

   private static Trigger interval(Problems problems, String... fields) throws Exception {
      StringBuilder yaml = new StringBuilder("    on: interval\n");
      for (String field : fields) {
         yaml.append("    ").append(field).append('\n');
      }

      return load(problems, trigger(yaml + MSG)).find("a");
   }

   private static void intervalSyntax() throws Exception {
      Problems problems = new Problems();
      Trigger ten = interval(problems, "every: 10m");
      check(ten != null && ten.everyMillis() == 600_000L && !ten.startOnJoin() && ten.on().equals(java.util.EnumSet.of(TriggerType.INTERVAL)) && problems.size() == 0,
         "every: 10m is valid, starts after one interval " + describe(problems));

      Problems shortest = new Problems();
      Trigger five = interval(shortest, "every: 5s");
      check(five != null && five.everyMillis() == 5_000L && shortest.size() == 0, "5s is the shortest allowed " + describe(shortest));

      Problems longest = new Problems();
      Trigger week = interval(longest, "every: 7d");
      check(week != null && week.everyMillis() == 604_800_000L && longest.size() == 0, "7d is the longest allowed " + describe(longest));

      Problems join = new Problems();
      Trigger onJoin = interval(join, "every: 1m", "start: join");
      check(onJoin != null && onJoin.startOnJoin() && join.size() == 0, "start: join " + describe(join));

      Problems shouting = new Problems();
      Trigger after = interval(shouting, "every: 1m", "start: AFTER");
      Trigger caps = interval(new Problems(), "every: 1m", "start: Join");
      check(after != null && !after.startOnJoin() && caps != null && caps.startOnJoin() && shouting.size() == 0, "start ignores case " + describe(shouting));

      Problems limits = new Problems();
      Trigger limited = interval(limits, "every: 30s", "max_times: 3", "cooldown: 1m", "conditions:", "  - server: lobby");
      check(limited != null && limited.maxTimes() == 3 && limited.cooldownMillis() == 60_000L && limits.size() == 0, "conditions and limits go with it " + describe(limits));

      Problems both = new Problems();
      Trigger mixed = load(both, trigger("    on: [join, interval]\n    every: 10m\n" + MSG)).find("a");
      check(mixed != null && mixed.on().contains(TriggerType.JOIN) && mixed.on().contains(TriggerType.INTERVAL) && mixed.everyMillis() == 600_000L && both.size() == 0,
         "interval can be combined with other events " + describe(both));

      Problems chained = new Problems();
      TriggerSet set = load(chained, "triggers:\n  a:\n    on: interval\n    every: 1m\n    then: [b]\n" + MSG + "  b:\n    on: chain\n" + MSG);
      check(set.find("a") != null && set.find("b") != null && chained.size() == 0, "an interval trigger can start a chain " + describe(chained));

      Problems other = new Problems();
      Trigger plain = load(other, trigger("    on: join\n" + MSG)).find("a");
      check(plain != null && plain.everyMillis() == 0L && !plain.startOnJoin(), "any other trigger has no interval");
   }

   private static void intervalProblems() throws Exception {
      Problems missing = new Problems();
      check(interval(missing) == null && has(missing, Problems.Level.ERROR, "needs 'every'"), "an interval trigger needs 'every' " + describe(missing));

      Problems tooShort = new Problems();
      check(interval(tooShort, "every: 999ms") == null && has(tooShort, Problems.Level.ERROR, "between 1s and 7d"), "999ms is too short " + describe(tooShort));

      Problems tooLong = new Problems();
      check(interval(tooLong, "every: 8d") == null && has(tooLong, Problems.Level.ERROR, "between 1s and 7d"), "8d is too long " + describe(tooLong));

      Problems noUnit = new Problems();
      check(interval(noUnit, "every: 10") == null && has(noUnit, Problems.Level.ERROR, "with a unit"), "a bare number has no unit " + describe(noUnit));

      Problems words = new Problems();
      check(interval(words, "every: soon") == null && has(words, Problems.Level.ERROR, "invalid 'every' 'soon'"), "words are not a duration " + describe(words));

      Problems zero = new Problems();
      check(interval(zero, "every: 0s") == null && zero.errors() >= 1, "0s is not allowed " + describe(zero));

      Problems list = new Problems();
      check(interval(list, "every: [1m, 2m]") == null && has(list, Problems.Level.ERROR, "invalid 'every'"), "a list is not a duration " + describe(list));

      Problems badStart = new Problems();
      check(interval(badStart, "every: 1m", "start: later") == null && has(badStart, Problems.Level.ERROR, "valid values: after, join"), "an unknown start is an error " + describe(badStart));

      Problems ignoredEvery = new Problems();
      Trigger join = load(ignoredEvery, trigger("    on: join\n    every: 10m\n" + MSG)).find("a");
      check(join != null && join.everyMillis() == 0L && ignoredEvery.errors() == 0 && has(ignoredEvery, Problems.Level.WARN, "'every' only applies to interval"),
         "'every' on another trigger is ignored with a warning " + describe(ignoredEvery));

      Problems ignoredStart = new Problems();
      Trigger startJoin = load(ignoredStart, trigger("    on: join\n    start: join\n" + MSG)).find("a");
      check(startJoin != null && !startJoin.startOnJoin() && ignoredStart.errors() == 0 && has(ignoredStart, Problems.Level.WARN, "'start' only applies to interval"),
         "'start' on another trigger is ignored with a warning " + describe(ignoredStart));

      Problems unknown = new Problems();
      interval(unknown, "every: 1m", "evry: 2m");
      check(has(unknown, Problems.Level.WARN, "evry"), "a typo still gets the unknown-field warning " + describe(unknown));
   }

   // ---------------------------------------------------------------- the example files of the releases up to 1.9.1

   private static void shipped() throws Exception {
      try (InputStream stream = new java.io.FileInputStream("tools/check/fixtures/example-triggers.yaml")) {
         YamlDocument document = YamlDocument.create(stream);
         var triggers = document.getSection("triggers");
         check(triggers.contains("reminder") && triggers.contains("welcome-kit"), "the examples of the releases up to 1.9.1 have the interval and the command examples");
         check(!triggers.getSection("reminder").getBoolean("enabled", true) && !triggers.getSection("welcome-kit").getBoolean("enabled", true), "and they are switched off");
         triggers.getSection("reminder").set("enabled", true);
         triggers.getSection("welcome-kit").set("enabled", true);

         Problems problems = new Problems();
         TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/default.yaml", triggers)), problems);
         Trigger reminder = set.find("reminder");
         check(reminder != null && reminder.on().equals(java.util.EnumSet.of(TriggerType.INTERVAL)) && reminder.everyMillis() == 600_000L && !reminder.startOnJoin(),
            "the interval example is valid when enabled, every 10m " + describe(problems));
         Trigger kit = set.find("welcome-kit");
         ActionSequence.Step first = kit == null ? null : kit.actions().steps().get(0);
         check(first != null && first.action() instanceof CommandAction command && command.mode() == CommandAction.Mode.CONSOLE && problems.size() == 0,
            "the command example is valid when enabled and starts with a console_command " + describe(problems));
      }
   }

   private static String describe(Problems problems) {
      return problems.entries().isEmpty() ? "(no problems)" : problems.entries().toString();
   }

   private static boolean has(Problems problems, Problems.Level level, String fragment) {
      return problems.entries().stream().anyMatch(e -> e.level() == level && e.toString().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)));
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
