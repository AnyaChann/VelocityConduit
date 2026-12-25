import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.CheckCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.CheckUp;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunInput;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandCooldowns;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.util.CommandRegisterer;
import com.bachcter.velocityconduit.util.Problems;
import com.mojang.brigadier.CommandDispatcher;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M38d checks: the cooldown of a command (what is accepted, who waits, what a wait is counted for, what the player is told,
 * the bypass permission, a clock that is moved) and the check-up (every kind of finding, what it must stay quiet about, its
 * chat command, and that it never runs by itself).
 */
public final class M38dCheck {
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      reading();
      waiting();
      words();
      dryRun();
      servers();
      others();
      chat();
      wiring();
      System.out.println("\nM38dCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- the field --------------------------------------------------------------------------------------------

   private static void reading() throws Exception {
      System.out.println("-- cooldown: the field");
      List<String> without = new ArrayList<>();
      for (String id : REGISTRIES.commands().ids()) {
         CommandTypeRegistry.Type type = REGISTRIES.commands().find(id);
         String name = type.example().substring(0, type.example().indexOf(':'));
         Problems problems = new Problems();
         List<BaseCommand> made = commands(type.example() + "\n  cooldown: 90s\n", problems).commands();
         if (made.size() != 1 || made.get(0).cooldownMillis() != 90_000L || !made.get(0).name.equals(name) || problems.hasErrors()) without.add(type.id() + " " + texts(problems));
      }
      check(REGISTRIES.commands().ids().size() >= 7 && without.isEmpty(), "every command type takes it " + without);
      check(one("cooldown: 1.5s").cooldownMillis() == 1500L && one("cooldown: 2h").cooldownMillis() == 7_200_000L && one("sound: ui.toast.in").cooldownMillis() == 0L, "a number with a unit; none means no wait");
      for (String bad : List.of("soon", "30", "0s", "-5s", "4000d")) {
         Problems problems = new Problems();
         boolean gone = commands("a:\n  type: message_self\n  command: /a\n  message: hi\n  cooldown: " + bad + "\n", problems).commands().isEmpty();
         check(gone && problems.errors() == 1 && texts(problems).contains("cooldown") && "cooldown".equals(problems.entries().get(0).diagnostic().fieldPath()),
            "'" + bad + "' is one error on the field, and the command is not loaded: " + texts(problems));
      }
      Problems off = new Problems();
      commands("a:\n  type: message_self\n  enabled: false\n  cooldown: soon\n", off);
      check(off.entries().isEmpty(), "a command that is switched off is not looked at");
   }

   // ---- waiting ----------------------------------------------------------------------------------------------

   private static void waiting() throws Exception {
      System.out.println("-- cooldown: who waits");
      AtomicLong clock = new AtomicLong(Long.MAX_VALUE - 5_000_000_000L); // nanoTime may be about to wrap around
      CommandCooldowns cooldowns = new CommandCooldowns(clock::get);
      String yaml = "spawn:\n  type: message_self\n  command: /spawn\n  aliases: [s]\n  message: moved\n  cooldown: 30s\n  subcommands:\n    far:\n      type: message_self\n"
         + "      command: /far\n      message: far away\n      cooldown: 10m\n    free:\n      type: message_self\n      command: /free\n      message: free\n"
         + "staff:\n  type: message_self\n  command: /staff\n  message: staff only\n  permission: my.staff\n  cooldown: 1m\n";
      CommandDispatcher<CommandSource> proxy = proxy(yaml, cooldowns);
      Heard alex = new Heard("Alex", Set.of()), sam = new Heard("Sam", Set.of()), boss = new Heard("Boss", Set.of(CommandCooldowns.BYPASS));
      List<String> used = new ArrayList<>();
      CommandRegisterer.onUse((command, reached, player, line) -> used.add(line));

      check(alex.types(proxy, "spawn").equals("moved"), "the first time it runs");
      clock.addAndGet(10_500_000_000L);
      String refused = alex.types(proxy, "spawn");
      check(refused.contains("20 seconds") && refused.contains("/spawn") && !refused.contains("moved"), "again too soon: it does not run, and the player reads how long is left: " + refused);
      check(used.equals(List.of("spawn")), "a refused run is not reported as a use");
      check(alex.types(proxy, "s").contains("Please wait"), "another name of the same command is the same wait");
      check(sam.types(proxy, "spawn").equals("moved"), "another player does not wait");
      check(alex.types(proxy, "spawn far").equals("far away") && alex.types(proxy, "spawn far").contains("10 minutes"), "a subcommand has its own cooldown");
      check(alex.types(proxy, "spawn free").equals("free") && alex.types(proxy, "spawn free").equals("free"), "and none when it has none, whatever its command has");
      check(boss.types(proxy, "spawn").equals("moved") && boss.types(proxy, "spawn").equals("moved"), CommandCooldowns.BYPASS + " never waits");
      clock.addAndGet(19_400_000_000L);
      check(alex.types(proxy, "spawn").contains("1 second "), "one second before the end it still waits");
      clock.addAndGet(200_000_000L);
      check(alex.types(proxy, "spawn").equals("moved"), "after 30 seconds it runs, counted from the last run and not from the last try");

      String denied = alex.types(proxy, "staff");
      alex.permissions = Set.of("my.staff");
      check(!denied.contains("staff only") && alex.types(proxy, "staff").equals("staff only"), "being refused for the permission starts no wait");

      CommandDispatcher<CommandSource> reloaded = proxy(yaml.replace("cooldown: 10m", "cooldown: 5m"), cooldowns);
      check(alex.types(reloaded, "spawn far").contains("4 minutes"), "a reload keeps the wait, and a shorter cooldown counts at once");
      clock.addAndGet(700_000_000_000L);
      sam.types(reloaded, "spawn");
      check(cooldowns.size() <= 2, "waits that are over are forgotten (" + cooldowns.size() + " left)");
      CommandRegisterer.onUse(null);
   }

   private static void words() {
      System.out.println("-- cooldown: the words");
      check(CommandCooldowns.words("en", 1L).equals("1 second") && CommandCooldowns.words("en", 90_000L).equals("1 minute 30 seconds")
         && CommandCooldowns.words("en", 3_600_000L).equals("1 hour") && CommandCooldowns.words("en", 3_601_000L).equals("1 hour 1 minute")
         && CommandCooldowns.words("en", 90_000_000L).equals("1 day 1 hour"), "two parts at most, and never less than what is left");
      check(CommandCooldowns.words("vi", 90_000L).equals("1 phút 30 giây"), "in the player's language: " + CommandCooldowns.words("vi", 90_000L));
   }

   private static void dryRun() throws Exception {
      System.out.println("-- cooldown: the dry run");
      String text = "commands:\n  spawn:\n    type: message_self\n    command: /spawn\n    message: moved\n    cooldown: 30s\n";
      DraftTarget target = new DraftTarget(DraftTarget.Kind.COMMAND, "spawn", Path.of("commands", "test.yml"));
      DryRun.Trace trace = DryRun.run(new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS, REGISTRIES), target, DraftDocuments.load(text), text, DryRunInput.parse("").context());
      check(trace.match() == DryRun.State.PASS && trace.lines().stream().anyMatch(line -> line.message().english().contains("cooldown: 30s")), "it says there is a cooldown, and does not guess whether the player waits");
   }

   // ---- the check-up -----------------------------------------------------------------------------------------

   private static void servers() throws Exception {
      System.out.println("-- check-up: servers");
      List<String> known = List.of("lobby", "survival");
      record Case(String where, String commands, String triggers) {
      }
      String head = "t:\n  on: join\n  actions: [{type: message, message: hi}]\n";
      for (Case one : List.of(
         new Case("a server command", "c:\n  type: server\n  command: /c\n  server: loby\n", ""),
         new Case("a subcommand", "c:\n  type: message_self\n  command: /c\n  message: hi\n  subcommands:\n    d:\n      type: server\n      command: /d\n      server: loby\n", ""),
         new Case("a connect action", "", "t:\n  on: join\n  actions: [{type: connect, server: loby}]\n"),
         new Case("a connect action in on_failure", "", head + "  on_failure: [{type: connect, server: loby}]\n"),
         new Case("from of a server change", "", "t:\n  on: server_switch\n  from: loby\n  actions: [{type: message, message: hi}]\n"),
         new Case("to of a server change, in a list", "", "t:\n  on: server_switch\n  to: [lobby, loby]\n  actions: [{type: message, message: hi}]\n"),
         new Case("the condition server", "", head + "  conditions: [{server: loby}]\n"),
         new Case("a condition in a group", "", head + "  conditions: [{any: [{not: [{server: [loby]}]}, {first_join: true}]}]\n"),
         new Case("the condition server_online", "", head + "  conditions: [{server_online: 'loby >= 5'}]\n"),
         new Case("the condition server_up", "", head + "  conditions: [{server_up: loby}]\n"),
         new Case("a placeholder", "c:\n  type: message_self\n  command: /c\n  message: '%proxy_server_online:loby% there'\n", ""))) {
         CheckUp.Result result = run(one.commands(), one.triggers(), known, null);
         boolean single = result.findings().size() == 1;
         CheckUp.Finding found = single ? result.findings().get(0) : null;
         check(single && found.level() == CheckUp.Level.FAULT && found.text().english().contains("'loby'") && found.text().english().contains("did you mean 'lobby'?")
            && found.name().equals(one.commands().isEmpty() ? "t" : "c") && found.file().equals(one.commands().isEmpty() ? "triggers/test.yml" : "commands/test.yml"), one.where() + " that names an unknown server is found " + list(result));
      }
      check(list(run("c:\n  type: server\n  command: /c\n  server: creative\n", "", known, null)).equals("[c: names the server 'creative', which this proxy does not have]"), "no name is offered when none is near");
      check(run("c:\n  type: server\n  command: /c [to:word]\n  server: '%to%'\nd:\n  type: server\n  command: /d\n  server: LOBBY\n", "", known, null).findings().isEmpty(), "a name filled in when it runs, and other capitals, are fine");
      check(run("c:\n  type: server\n  enabled: false\n  command: /c\n  server: loby\n", "", known, null).findings().isEmpty(), "what is switched off is not looked at");
      check(run("c:\n  type: server\n  command: /c\n  server: loby\n", "", List.of(), null).findings().isEmpty(), "nothing is said when the servers are not known");
   }

   private static void others() throws Exception {
      System.out.println("-- check-up: the rest");
      String greet = ":\n  on: first_join\n  actions: [{type: title, title: Hello}]\n";
      CheckUp.Result two = run("", "hello" + greet + "welcome" + greet + "count:\n  on: first_join\n  actions: [{type: set_var, name: joined, value: '1'}]\n", List.of("lobby"), null);
      check(two.findings().size() == 1 && two.findings().get(0).level() == CheckUp.Level.HINT && two.findings().get(0).name().equals("welcome") && list(two).contains("'hello'"),
         "two triggers that greet a new player are a suggestion; one that shows nothing does not count " + list(two));
      CheckUp.Result chain = run("", "a:\n  on: join\n  actions: [{type: message, message: hi}]\n  then: [b]\nb:\n  on: chain\n  enabled: false\n  actions: [{type: message, message: hi}]\n", List.of("lobby"), null);
      check(chain.count(CheckUp.Level.FAULT) == 1 && chain.findings().get(0).name().equals("a"), "a chain whose next trigger is off is a problem " + list(chain));
      IntegrationReport absent = new IntegrationReport("libertybans", "LibertyBans", Integration.Kind.PLUGIN, IntegrationState.ABSENT, "", "not installed", 0L, "");
      CheckUp.Result plugin = run("", "p:\n  on: libertybans_punished\n  actions: [{type: console_command, command: say hi}]\n", List.of("lobby"), id -> Optional.of(absent));
      check(plugin.count(CheckUp.Level.FAULT) == 1 && list(plugin).contains("LibertyBans is not installed"), "an event of a plugin that is not there is a problem " + list(plugin));
      CheckUp.Result order = run("z:\n  type: server\n  command: /z\n  server: loby\n", "hello" + greet + "welcome" + greet, List.of("lobby"), null);
      check(order.findings().size() == 2 && order.findings().get(0).level() == CheckUp.Level.FAULT && order.commands() == 1 && order.triggers() == 2, "problems come before suggestions, and what was looked at is counted " + list(order));

      String commands = Files.readString(Path.of("src/main/resources/default-commands.yaml"), StandardCharsets.UTF_8), triggers = Files.readString(Path.of("src/main/resources/default-triggers.yaml"), StandardCharsets.UTF_8);
      DraftValidator.Context fresh = new DraftValidator.Context(List.of(new ConfigManager.Source("commands/default.yaml", DraftDocuments.load(commands).getSection("commands"))),
         List.of(new ConfigManager.Source("triggers/default.yaml", DraftDocuments.load(triggers).getSection("triggers"))), ChainSettings.DEFAULTS, REGISTRIES);
      check(CheckUp.run(fresh, List.of("survival"), List.of(), 0L).findings().isEmpty(), "a new server has nothing to report");
   }

   private static void chat() throws Exception {
      System.out.println("-- check-up: /velocityconduit check");
      DraftValidator.Context context = context("c:\n  type: server\n  command: /c\n  server: loby\n", "", null);
      RunHistory runs = new RunHistory(System::currentTimeMillis);
      CommandDispatcher<CommandSource> root = new CommandDispatcher<>();
      root.register(new CheckCommand(() -> context, () -> List.of("lobby"), runs).build());
      Heard reader = new Heard("Alex", Set.of()), editor = new Heard("Sam", Set.of(EditorPermission.BROWSE));
      String said = reader.types(root, "check");
      check(said.contains("1 problem.") && said.contains("1 command and 0 triggers") && said.contains(" - c (commands/test.yml): names the server 'loby'"), "it counts, then lists each finding with its file: " + said.replace("\n", " | "));
      check(reader.last.clickEvent() == null, "a click opens nothing for someone who may not open the editor");
      editor.types(root, "check");
      check(editor.last.clickEvent() != null && editor.last.clickEvent().toString().contains("/velocityconduit editor show command c"), "for an editor, a click opens the definition");
      StringBuilder many = new StringBuilder();
      for (int i = 0; i < 40; i++) many.append("c").append(i).append(":\n  type: server\n  command: /c").append(i).append("\n  server: loby\n");
      DraftValidator.Context crowded = context(many.toString(), "", null);
      CommandDispatcher<CommandSource> full = new CommandDispatcher<>();
      full.register(new CheckCommand(() -> crowded, () -> List.of("lobby"), runs).build());
      String long40 = reader.types(full, "check");
      check(long40.split("\n").length == 17 && long40.contains("25 more"), "a long list stops, and says how many are left");
      CommandDispatcher<CommandSource> clean = new CommandDispatcher<>();
      clean.register(new CheckCommand(() -> context, () -> List.of("loby"), runs).build());
      check(reader.types(clean, "check").contains("nothing found in 1 command and 0 triggers"), "and it says so when there is nothing");

      // M40a: a run that failed is named as well
      DraftValidator.Context hello = context("", "hello:\n  on: join\n  actions: [{type: message, message: hi}]\n", null);
      CommandDispatcher<CommandSource> ran = new CommandDispatcher<>();
      ran.register(new CheckCommand(() -> hello, () -> List.of("lobby"), runs).build());
      runs.record("hello", null, null, "join", RunHistory.Outcome.RAN, null);
      check(reader.types(ran, "check").contains("nothing found in"), "a trigger that runs well is not mentioned");
      runs.record("hello", null, null, "join", RunHistory.Outcome.FAILED, com.bachcter.velocityconduit.i18n.Text.raw("the server is offline"));
      String broke = reader.types(ran, "check");
      check(broke.contains("1 problem.") && broke.contains(" - hello (triggers/test.yml): 1 of 1 run failed. The last one (") && broke.contains("): the server is offline"), "one whose run failed is a problem, with the time and the reason: " + broke.replace("\n", " | "));
   }

   private static void wiring() throws Exception {
      System.out.println("-- wiring");
      List<String> callers = new ArrayList<>();
      try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
         for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
            if (Files.readString(file, StandardCharsets.UTF_8).contains("CheckUp.run(")) callers.add(file.getFileName().toString());
         }
      }
      check(callers.size() == 2 && callers.containsAll(List.of("CheckCommand.java", "EditorBrowser.java")), "the check-up runs only when someone asks: the command and the page " + callers);
      String plugin = Files.readString(Path.of("src/main/java/com/bachcter/velocityconduit/VelocityConduit.java"), StandardCharsets.UTF_8);
      check(plugin.contains("commands.CheckCommand("), "/velocityconduit has the subcommand");
   }

   // ---- helpers ----------------------------------------------------------------------------------------------

   private static CheckUp.Result run(String commands, String triggers, List<String> servers, java.util.function.Function<String, Optional<IntegrationReport>> integrations) throws Exception {
      return CheckUp.run(context(commands, triggers, integrations), servers, List.of(), 0L);
   }

   private static DraftValidator.Context context(String commands, String triggers, java.util.function.Function<String, Optional<IntegrationReport>> integrations) throws Exception {
      return new DraftValidator.Context(source("commands", commands), source("triggers", triggers), ChainSettings.DEFAULTS, REGISTRIES, integrations);
   }

   private static List<ConfigManager.Source> source(String kind, String definitions) throws Exception {
      if (definitions.isEmpty()) return List.of();
      YamlDocument document = DraftDocuments.load(kind + ":\n" + definitions.indent(2));
      return List.of(new ConfigManager.Source(kind + "/test.yml", document.getSection(kind)));
   }

   private static String list(CheckUp.Result result) {
      return result.findings().stream().map(finding -> finding.name() + ": " + finding.text().english()).toList().toString();
   }

   private static CommandsManager.ParsedCommands commands(String definitions, Problems problems) throws Exception {
      return CommandsManager.parseCommands(source("commands", definitions), problems, REGISTRIES);
   }

   private static BaseCommand one(String field) throws Exception {
      return commands("a:\n  type: message_self\n  command: /a\n  message: hi\n  " + field + "\n", new Problems()).commands().get(0);
   }

   private static String texts(Problems problems) {
      return problems.entries().stream().map(Problems.Entry::message).toList().toString();
   }

   private static CommandDispatcher<CommandSource> proxy(String yaml, CommandCooldowns cooldowns) throws Exception {
      CommandsManager.ParsedCommands parsed = commands(yaml, new Problems());
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      for (BaseCommand command : parsed.commands()) {
         for (String label : Stream.concat(Stream.of(command.name), command.aliases.stream()).toList()) {
            dispatcher.register(CommandRegisterer.tree(label, command, parsed.subcommands().getOrDefault(command.name, List.of()), CommandRegisterer.proxyExecutor(command, cooldowns), false));
         }
      }
      return dispatcher;
   }

   /** A player who types lines and reads the answers. */
   private static final class Heard {
      final List<String> lines = new ArrayList<>();
      final Player player;
      Set<String> permissions;
      Component last;

      Heard(String name, Set<String> permissions) {
         this.permissions = permissions;
         UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
         this.player = (Player) Proxy.newProxyInstance(M38dCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> switch (method.getName()) {
            case "getUniqueId" -> id;
            case "getUsername" -> name;
            case "isActive" -> true;
            case "hasPermission" -> this.permissions.contains(String.valueOf(args[0]));
            case "getCurrentServer" -> Optional.empty();
            case "sendMessage" -> {
               if (args != null && args.length > 0 && args[0] instanceof Component component) {
                  this.last = component;
                  this.lines.add(PlainTextComponentSerializer.plainText().serialize(component));
               }
               yield null;
            }
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> name;
            default -> null;
         });
      }

      String types(CommandDispatcher<CommandSource> dispatcher, String line) throws Exception {
         this.lines.clear();
         dispatcher.execute(line, this.player);
         return String.join("\n", this.lines);
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok   " : "  FAIL ") + name);
      if (ok) passed++; else failed++;
   }
}
