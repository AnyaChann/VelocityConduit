import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ActionSequence.Step;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.CommandType;
import com.bachcter.velocityconduit.types.commands.SequenceCommand;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Pure-logic checks for M1: DurationParser, the ActionSequence runner (with a manual scheduler), ActionParser
 * validation and CommandFactory for type 'sequence'. Needs no proxy. Prints one line per check, exit code 1 on failure.
 */
public class M1Check {
   private static final List<CommandParameter> PARAMS = List.of(new CommandParameter("name", "string"));
   private static final String WHERE = "commands/x.yml > t";
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      try {
         durationParser();
         sequenceRunner();
         actionParserErrors();
         actionParserWarnings();
         actionParserValid();
         commandFactory();
         shippedDefaults();
         reservedNames();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- DurationParser

   private static void durationParser() {
      expectDuration("500ms", 500L);
      expectDuration("3s", 3000L);
      expectDuration("1.5s", 1500L);
      expectDuration("2m", 120_000L);
      expectDuration("1h", 3_600_000L);
      expectDuration(" 3S ", 3000L);
      expectDuration("0s", 0L);
      expectDuration("2 s", 2000L);
      for (String bad : new String[]{"3", "3x", "-1s", "", "  ", "abc", "s", "1.s", ".5s", "1e3s", "9999999999999h"}) {
         check(DurationParser.parse(bad) == null, "DurationParser rejects '" + bad + "'");
      }

      check(DurationParser.parse(null) == null, "DurationParser rejects null");
   }

   private static void expectDuration(String text, long millis) {
      var parsed = DurationParser.parse(text);
      check(parsed != null && parsed.toMillis() == millis, "DurationParser '" + text + "' = " + millis + "ms (got " + parsed + ")");
   }

   // ---------------------------------------------------------------- ActionSequence runner

   private static final class ManualScheduler implements ActionSequence.Scheduler {
      final List<Long> delays = new ArrayList<>();
      final Deque<Runnable> tasks = new ArrayDeque<>();

      @Override
      public void schedule(long delayMillis, Runnable task) {
         this.delays.add(delayMillis);
         this.tasks.add(task);
      }

      void fireNext() {
         Runnable task = this.tasks.poll();
         if (task == null) {
            throw new IllegalStateException("nothing scheduled");
         }

         task.run();
      }
   }

   private static final class Presence {
      volatile boolean active = true;
   }

   /** A Player that only knows isActive(); every other call returns a neutral default. */
   private static Player player(Presence presence) {
      return (Player)Proxy.newProxyInstance(M1Check.class.getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "isActive":
               return presence.active;
            case "hashCode":
               return System.identityHashCode(proxy);
            case "equals":
               return proxy == args[0];
            case "toString":
               return "FakePlayer";
            default:
               return neutral(method.getReturnType());
         }
      });
   }

   private static Object neutral(Class<?> type) {
      if (type == boolean.class) {
         return false;
      } else if (type == int.class) {
         return 0;
      } else if (type == long.class) {
         return 0L;
      } else if (type == double.class) {
         return 0.0;
      } else if (type == float.class) {
         return 0.0F;
      } else if (type == short.class) {
         return (short)0;
      } else if (type == byte.class) {
         return (byte)0;
      } else if (type == char.class) {
         return (char)0;
      } else {
         return type == Optional.class ? Optional.empty() : null;
      }
   }

   private static void sequenceRunner() {
      // A, 3s, B, 1s, C
      List<String> log = new ArrayList<>();
      List<String> errors = new ArrayList<>();
      ManualScheduler scheduler = new ManualScheduler();
      Presence presence = new Presence();
      ActionSequence sequence = new ActionSequence(
         "t",
         List.of(Step.of(c -> log.add("A")), Step.delay(3000), Step.of(c -> log.add("B")), Step.delay(1000), Step.of(c -> log.add("C"))),
         scheduler,
         (message, error) -> errors.add(message)
      );
      sequence.run(ExecutionContext.of(player(presence)));
      check(log.equals(List.of("A")), "runner: only the steps before the first delay run immediately " + log);
      check(scheduler.delays.equals(List.of(3000L)), "runner: schedules the first delay " + scheduler.delays);
      scheduler.fireNext();
      check(log.equals(List.of("A", "B")), "runner: continues after the delay " + log);
      check(scheduler.delays.equals(List.of(3000L, 1000L)), "runner: schedules the second delay " + scheduler.delays);
      scheduler.fireNext();
      check(log.equals(List.of("A", "B", "C")) && scheduler.tasks.isEmpty(), "runner: finishes with nothing left scheduled " + log);
      check(errors.isEmpty(), "runner: no errors reported");

      // the player leaves during a delay
      log.clear();
      scheduler = new ManualScheduler();
      presence = new Presence();
      sequence = new ActionSequence(
         "t", List.of(Step.of(c -> log.add("A")), Step.delay(1000), Step.of(c -> log.add("B")), Step.delay(1000), Step.of(c -> log.add("C"))), scheduler, (m, e) -> errors.add(m)
      );
      sequence.run(ExecutionContext.of(player(presence)));
      presence.active = false;
      scheduler.fireNext();
      check(log.equals(List.of("A")) && scheduler.tasks.isEmpty(), "runner: remaining steps dropped when the player left " + log);

      // inactive from the start (disconnect trigger): the first segment still runs
      log.clear();
      scheduler = new ManualScheduler();
      presence = new Presence();
      presence.active = false;
      sequence = new ActionSequence("t", List.of(Step.of(c -> log.add("A")), Step.delay(1000), Step.of(c -> log.add("B"))), scheduler, (m, e) -> errors.add(m));
      sequence.run(ExecutionContext.of(player(presence)));
      check(log.equals(List.of("A")), "runner: first segment runs even if the player is already gone " + log);
      scheduler.fireNext();
      check(log.equals(List.of("A")), "runner: ... and nothing after the delay " + log);

      // trailing delay schedules nothing
      log.clear();
      scheduler = new ManualScheduler();
      sequence = new ActionSequence("t", List.of(Step.of(c -> log.add("A")), Step.delay(1000)), scheduler, (m, e) -> errors.add(m));
      sequence.run(ExecutionContext.of(player(new Presence())));
      check(log.equals(List.of("A")) && scheduler.tasks.isEmpty(), "runner: a trailing delay schedules nothing");

      // a failing step is reported and the sequence carries on
      log.clear();
      errors.clear();
      scheduler = new ManualScheduler();
      Action broken = c -> {
         throw new IllegalStateException("boom");
      };
      sequence = new ActionSequence("t", List.of(Step.of(broken), Step.of(c -> log.add("A")), Step.delay(10), Step.of(broken), Step.of(c -> log.add("B"))), scheduler, (m, e) -> errors.add(m));
      sequence.run(ExecutionContext.of(player(new Presence())));
      scheduler.fireNext();
      check(log.equals(List.of("A", "B")), "runner: a failing step does not stop the sequence " + log);
      check(errors.size() == 2 && errors.get(0).contains("action 1") && errors.get(1).contains("action 4"), "runner: failures are reported with the step number " + errors);
   }

   // ---------------------------------------------------------------- ActionParser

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

   private static String describe(Problems problems) {
      return problems.entries().isEmpty() ? "(no problems)" : problems.entries().toString();
   }

   private static void expectError(String name, List<?> entries, String fragment) {
      Problems problems = new Problems();
      ActionSequence sequence = ActionParser.parse("t", entries, PARAMS, WHERE, problems);
      boolean found = problems.entries()
         .stream()
         .anyMatch(e -> e.level() == Problems.Level.ERROR && e.toString().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)));
      check(sequence == null && found, "parser error: " + name + (sequence == null && found ? "" : "  -> " + describe(problems)));
   }

   private static void expectWarning(String name, List<?> entries, String fragment) {
      Problems problems = new Problems();
      ActionSequence sequence = ActionParser.parse("t", entries, PARAMS, WHERE, problems);
      boolean found = problems.entries()
         .stream()
         .anyMatch(e -> e.level() == Problems.Level.WARN && e.toString().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)));
      boolean ok = sequence != null && !problems.hasErrors() && found;
      check(ok, "parser warning: " + name + (ok ? "" : "  -> " + describe(problems)));
   }

   private static void expectClean(String name, List<?> entries) {
      Problems problems = new Problems();
      ActionSequence sequence = ActionParser.parse("t", entries, PARAMS, WHERE, problems);
      boolean ok = sequence != null && problems.size() == 0;
      check(ok, "parser accepts: " + name + (ok ? "" : "  -> " + describe(problems)));
   }

   private static void actionParserErrors() {
      Map<String, Object> msg = m("type", "message", "message", "hi");
      expectError("empty list", list(), "empty");
      expectError("entry is not a section", list("hello"), "each entry must be a section");
      expectError("delay and type together", list(m("delay", "3s", "type", "message")), "not both");
      expectError("neither type nor delay", list(m("message", "hi")), "missing 'type'");
      expectError("unknown type", list(m("type", "teleport")), "invalid type");
      expectError("type is a list", list(m("type", list("message"))), "invalid type");
      expectError("delay without unit", list(msg, m("delay", "3"), msg), "invalid delay");
      expectError("delay as bare yaml number", list(msg, m("delay", 3), msg), "invalid delay");
      expectError("delay with wrong unit", list(msg, m("delay", "3x"), msg), "invalid delay");
      expectError("negative delay", list(msg, m("delay", "-1s"), msg), "invalid delay");
      expectError("zero delay", list(msg, m("delay", "0s"), msg), "above 0");
      expectError("delay above the maximum", list(msg, m("delay", "11m"), msg), "at most");
      expectError("only delays", list(m("delay", "3s")), "only contains delays");
      expectError("message without text", list(m("type", "message")), "missing required field 'message'");
      expectError("message is blank", list(m("type", "message", "message", "  ")), "is empty");
      expectError("message is a section", list(m("type", "message", "message", m("a", "b"))), "must be text");
      expectError("title without title or subtitle", list(m("type", "title")), "needs a 'title'");
      expectError("fade-in not a number", list(m("type", "title", "title", "T", "fade-in", "abc")), "fade-in");
      expectError("fade-in negative", list(m("type", "title", "title", "T", "fade-in", -1)), "fade-in");
      expectError("fade-in too large", list(m("type", "title", "title", "T", "stay", 72001)), "stay");
      expectError("fade-out fractional", list(m("type", "title", "title", "T", "fade-out", 1.5)), "fade-out");
      expectError("actionbar message is a list", list(m("type", "actionbar", "message", list("a", "b"))), "single line");
      expectError("actionbar without message", list(m("type", "actionbar")), "missing required field 'message'");
      expectError("bossbar without message", list(m("type", "bossbar")), "missing required field 'message'");
      expectError("bossbar invalid color", list(m("type", "bossbar", "message", "x", "color", "teal")), "invalid color");
      expectError("bossbar invalid overlay", list(m("type", "bossbar", "message", "x", "overlay", "fancy")), "invalid overlay");
      expectError("bossbar progress above 1", list(m("type", "bossbar", "message", "x", "progress", 2)), "progress");
      expectError("bossbar progress not a number", list(m("type", "bossbar", "message", "x", "progress", "abc")), "progress");
      expectError("bossbar invalid duration", list(m("type", "bossbar", "message", "x", "duration", "soon")), "invalid duration");
      expectError("bossbar duration above the maximum", list(m("type", "bossbar", "message", "x", "duration", "1h")), "at most");
      expectError("sound without id", list(m("type", "sound")), "missing required field 'sound'");
      expectError("sound with an invalid id", list(m("type", "sound", "sound", "Bad Sound!")), "invalid sound");
      expectError("sound volume too high", list(m("type", "sound", "sound", "ui.toast.in", "volume", 11)), "volume");
      expectError("sound pitch not a number", list(m("type", "sound", "sound", "ui.toast.in", "pitch", "high")), "pitch");
      expectError("broadcast without message", list(m("type", "broadcast")), "missing required field 'message'");

      // several problems at once are all reported, and point at the right entry
      Problems problems = new Problems();
      ActionParser.parse("t", list(msg, m("type", "bogus"), m("delay", "x")), PARAMS, WHERE, problems);
      boolean second = problems.entries().stream().anyMatch(e -> e.where().endsWith("action 2"));
      boolean third = problems.entries().stream().anyMatch(e -> e.where().endsWith("action 3"));
      check(problems.errors() == 2 && second && third, "parser reports every bad entry with its number " + describe(problems));
   }

   private static void actionParserWarnings() {
      Map<String, Object> msg = m("type", "message", "message", "hi");
      expectWarning("trailing delay", list(msg, m("delay", "3s")), "does nothing");
      expectWarning("unknown field", list(m("type", "message", "message", "hi", "colour", "red")), "unknown field 'colour'");
      expectWarning("unknown field on a delay", list(msg, m("delay", "1s", "note", "x"), msg), "unknown field 'note'");
      expectWarning("unknown placeholder", list(m("type", "message", "message", "hello %nope%")), "unknown placeholder %nope%");
      expectWarning("unknown placeholder in a title", list(m("type", "title", "title", "%nope%")), "unknown placeholder %nope%");
      expectWarning("Bukkit enum sound name", list(m("type", "sound", "sound", "UI_TOAST_IN")), "Bukkit enum");
      expectWarning("pitch outside 0.5 - 2.0", list(m("type", "sound", "sound", "ui.toast.in", "pitch", 3)), "outside");
   }

   private static void actionParserValid() {
      expectClean("message", list(m("type", "message", "message", "hi %name% %player_name%")));
      expectClean("message as list", list(m("type", "message", "message", list("a", "b"))));
      expectClean("broadcast with permission", list(m("type", "broadcast", "message", "hi", "view_permission", "x.y")));
      expectClean("title with all fields", list(m("type", "title", "title", "T", "subtitle", "S", "fade-in", 10, "stay", 70, "fade-out", 20)));
      expectClean("title with only a subtitle", list(m("type", "title", "subtitle", "S")));
      expectClean("fade as numeric string and whole double", list(m("type", "title", "title", "T", "fade-in", "5", "stay", 40.0)));
      expectClean("fade-in 0", list(m("type", "title", "title", "T", "fade-in", 0)));
      expectClean("actionbar", list(m("type", "actionbar", "message", "x")));
      expectClean("bossbar with defaults", list(m("type", "bossbar", "message", "x")));
      expectClean("bossbar with everything", list(m("type", "bossbar", "message", "x", "color", "RED", "overlay", "notched-10", "progress", 0.5, "duration", "500ms")));
      expectClean("sound with volume and pitch", list(m("type", "sound", "sound", "ui.toast.in", "volume", 0.5, "pitch", 1.5)));
      expectClean("sound with a namespace", list(m("type", "sound", "sound", "minecraft:entity.player.levelup")));
      expectClean("type is case-insensitive", list(m("type", "TITLE", "title", "T")));
      expectClean("delays between actions", list(msg(), m("delay", "1.5s"), msg(), m("delay", "500ms"), msg()));
   }

   private static Map<String, Object> msg() {
      return m("type", "message", "message", "x");
   }

   // ---------------------------------------------------------------- CommandFactory (type: sequence)

   private static YamlDocument yaml(String text) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
   }

   private static void commandFactory() throws Exception {
      var commandTypes = com.bachcter.velocityconduit.registry.RegistrySet.builtIns().build().commands();
      check(commandTypes.find("sequence").runtime() == CommandType.SEQUENCE && commandTypes.find("SEQUENCE").runtime() == CommandType.SEQUENCE, "the registry resolves 'sequence'");
      check(commandTypes.validTypesText().contains("sequence"), "the valid types list 'sequence' (" + commandTypes.validTypesText() + ")");

      String valid = """
         commands:
           hello:
             type: sequence
             command: /hello [who:string]
             actions:
               - type: message
                 message: "Hi %who%"
               - delay: 2s
               - type: title
                 title: "T"
                 stay: 40
         """;
      Problems problems = new Problems();
      BaseCommand command = CommandFactory.create("hello", ((YamlDocument)yaml(valid)).getSection("commands.hello"), "f > hello", problems);
      check(command instanceof SequenceCommand && problems.size() == 0, "factory builds a SequenceCommand from yaml " + describe(problems));

      problems = new Problems();
      command = CommandFactory.create("hello", ((YamlDocument)yaml(valid.replace("sequence", "SEQUENCE"))).getSection("commands.hello"), "f > hello", problems);
      check(command instanceof SequenceCommand && problems.size() == 0, "factory: type is case-insensitive " + describe(problems));

      expectFactoryError("missing actions", "type: sequence\n    command: /x", "missing required field 'actions'");
      expectFactoryError("actions is not a list", "type: sequence\n    command: /x\n    actions: oops", "must be a list");
      expectFactoryError("actions is empty", "type: sequence\n    command: /x\n    actions: []", "empty");
      expectFactoryError("bad action carries file, command and entry number", "type: sequence\n    command: /x\n    actions:\n      - type: message\n        message: ok\n      - type: nope", "f > x > action 2");

      problems = new Problems();
      command = CommandFactory.create("x", ((YamlDocument)yaml("commands:\n  x:\n    type: sequence\n    command: /x\n    enabled: false\n")).getSection("commands.x"), "f > x", problems);
      check(command != null && !command.isEnabled() && problems.size() == 0, "factory: a disabled sequence is not validated " + describe(problems));

      String withSub = """
         commands:
           parent:
             type: message_self
             command: /parent
             message: "p"
             subcommands:
               child:
                 type: sequence
                 command: /child
                 actions:
                   - type: actionbar
                     message: "c"
         """;
      problems = new Problems();
      List<BaseCommand> subs = CommandFactory.createSubcommands(((YamlDocument)yaml(withSub)).getSection("commands.parent"), "f > parent", problems);
      check(subs.size() == 1 && subs.get(0) instanceof SequenceCommand && problems.size() == 0, "factory: a sequence works as a subcommand " + describe(problems));
   }

   private static void expectFactoryError(String name, String body, String fragment) throws Exception {
      Problems problems = new Problems();
      BaseCommand command = CommandFactory.create("x", ((YamlDocument)yaml("commands:\n  x:\n    " + body + "\n")).getSection("commands.x"), "f > x", problems);
      boolean found = problems.entries().stream().anyMatch(e -> e.level() == Problems.Level.ERROR && e.toString().contains(fragment));
      check(command == null && found, "factory error: " + name + (command == null && found ? "" : "  -> " + describe(problems)));
   }

   // ---------------------------------------------------------------- names kept for the plugin's own command

   private static void reservedNames() throws Exception {
      check(CommandValidator.isReservedCommandName("vc") && CommandValidator.isReservedCommandName("VelocityConduit")
            && CommandValidator.isReservedCommandName("/vc") && !CommandValidator.isReservedCommandName("vcx")
            && !CommandValidator.isReservedCommandName(null),
         "reserved names: /velocityconduit and /vc, any letter case, with or without the slash");

      String text = """
         commands:
           vc:
             type: message_self
             command: /vc
             message: "a"
           VelocityConduit:
             type: message_self
             command: /x
             message: "b"
           aliased:
             type: message_self
             command: /aliased
             message: "c"
             aliases: [hi, VC]
           fine:
             type: message_self
             command: /fine
             message: "d"
             aliases: [hello]
         """;
      Problems problems = new Problems();
      CommandsManager.ParsedCommands parsed = CommandsManager.parseCommands(
         List.of(new com.bachcter.velocityconduit.configs.ConfigManager.Source("t.yml", yaml(text).getSection("commands"))), problems);
      List<String> names = parsed.commands().stream().map(command -> command.name).toList();
      long errors = problems.entries().stream().filter(e -> e.level() == Problems.Level.ERROR).count();
      check(names.equals(List.of("fine")) && parsed.skipped() == 3 && errors == 3,
         "a command named vc or velocityconduit, or aliased to vc, is refused; others still load " + names + " " + describe(problems));
   }

   // ---------------------------------------------------------------- the shipped default-commands.yaml

   private static void shippedDefaults() throws Exception {
      try (InputStream stream = M1Check.class.getResourceAsStream("/default-commands.yaml")) {
         check(stream != null, "default-commands.yaml is on the classpath");
         if (stream != null) {
            everyCommandLoads("default-commands.yaml", stream.readAllBytes());
         }
      }

      // The longer example file a server from 1.9.1 or before still has.
      byte[] examples = java.nio.file.Files.readAllBytes(java.nio.file.Path.of("tools/check/fixtures/example-commands.yaml"));
      everyCommandLoads("example-commands.yaml", examples);
      Section commands = YamlDocument.create(new java.io.ByteArrayInputStream(examples)).getSection("commands");
      check(commands.contains("info") && commands.getSection("info").contains("subcommands"), "example-commands.yaml has a subcommands example");

      check(commands.contains("welcomedemo"), "example-commands.yaml has the welcomedemo example");
      Section demo = commands.getSection("welcomedemo");
      demo.set("enabled", true);
      Problems problems = new Problems();
      BaseCommand command = CommandFactory.create("welcomedemo", demo, "default > welcomedemo", problems);
      check(command instanceof SequenceCommand && problems.size() == 0, "example-commands.yaml: welcomedemo is valid when enabled, with no warnings " + describe(problems));
   }

   private static void everyCommandLoads(String file, byte[] text) throws Exception {
      YamlDocument document = YamlDocument.create(new java.io.ByteArrayInputStream(text));
      Section commands = document.getSection("commands");
      for (Object key : commands.getKeys()) {
         Problems problems = new Problems();
         BaseCommand command = CommandFactory.create(String.valueOf(key), commands.getSection(String.valueOf(key)), "default > " + key, problems);
         check(command != null && !problems.hasErrors(), file + ": '" + key + "' loads without errors " + describe(problems));
      }

      // Shipped switched off is not enough: every example must also work once an admin switches it on.
      for (Object key : commands.getKeys()) {
         Section copy = YamlDocument.create(new java.io.ByteArrayInputStream(text)).getSection("commands." + key);
         copy.set("enabled", true);
         Problems enabled = new Problems();
         BaseCommand on = CommandFactory.create(String.valueOf(key), copy, "default > " + key, enabled);
         List<BaseCommand> children = CommandFactory.createSubcommands(copy, "default > " + key, enabled);
         check(on != null && enabled.size() == 0, file + ": '" + key + "' is valid when enabled, with no warnings " + describe(enabled));
         if (copy.contains("subcommands")) {
            check(children.size() == copy.getSection("subcommands").getKeys().size(), file + ": every subcommand of '" + key + "' loads");
         }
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
}
