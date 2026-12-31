import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ImportService;
import com.bachcter.velocityconduit.editor.PresetFile;
import com.bachcter.velocityconduit.editor.PresetMaker;
import com.bachcter.velocityconduit.editor.PresetService;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M38b checks: the preset file (format, questions, marks), hostile answers that stay plain text, names and references
 * rewritten together, names in use found and a free one offered, every bundled preset loading in both languages with its
 * defaults and no warning, and presets made from stored definitions, kept, replaced, deleted and used again.
 */
public class M38bPresetCheck {
   private static final RegistrySet VOCABULARY = IntegrationManager.documentedVocabulary();
   private static int passed;
   private static int failed;

   private static final String STORED = """
      commands:
        spawn:
          type: server
          command: /spawn
          aliases: [hub, l]
          server: lobby
        go:
          type: message_self
          command: "/travel [where:string]"
          message: "<gray>Going…"
          permission: network.travel
          subcommands:
            help:
              type: message_self
              command: /travel help
              message: "Type a place"
      """;

   private static final String CHAIN = """
      triggers:
        tour-start:
          on: first_join
          enabled: false
          cooldown: 10s
          actions:
            - type: run_trigger
              trigger: tour-kit
            - type: run_random
              triggers: [tour-tip-a, TOUR-TIP-B]
            - delay: 10s
            - type: message
              message: "<gold>Hello tour-kit"
          then: [tour-end, elsewhere]
          on_failure:
            - type: run_trigger
              trigger: tour-end
        tour-kit:
          on: chain
          actions:
            - type: console_command
              command: kit give %player_name%
        tour-tip-a:
          on: chain
          actions:
            - type: broadcast
              message: "tip"
              view_permission: network.staff
        tour-tip-b:
          on: chain
          actions:
            - type: message
              message: "tip"
        tour-end:
          on: chain
          conditions:
            - server: lobby
          then: tour-kit
          actions:
            - type: message
              message: "end"
        elsewhere:
          on: chain
          actions:
            - type: message
              message: "far"
      """;

   public static void main(String[] args) throws Exception {
      section("format: a preset is read and written back the same", M38bPresetCheck::format);
      section("format: what is wrong is refused with its reason", M38bPresetCheck::refused);
      section("answers: each kind of question, and hostile answers stay text", M38bPresetCheck::answers);
      section("names: definitions and every reference between them change together", M38bPresetCheck::references);
      section("bundled: every preset loads in both languages without an error or a warning", M38bPresetCheck::bundled);
      section("names in use: definitions, aliases, words, files, reserved names; a free one is offered", M38bPresetCheck::clashes);
      section("use: a preset becomes a plan, all or nothing, confirmed like an import", M38bPresetCheck::use);
      section("own: a definition or a file becomes a preset", M38bPresetCheck::make);
      section("own: names, replacing, deleting, backups, limits and broken files", M38bPresetCheck::keep);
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
      if (ok) passed++;
      else failed++;
   }

   private static byte[] utf8(String text) {
      return text.getBytes(StandardCharsets.UTF_8);
   }

   private static PresetFile read(String text) {
      return PresetFile.read(utf8(text), "test.yml");
   }

   private static String refusal(Runnable action) {
      try {
         action.run();
         return "";
      } catch (Text.Refusal refusal) {
         return refusal.text().english();
      } catch (EditorService.EditorPermissionException denied) {
         return "permission";
      }
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static final Actor EDITOR = new Actor(new UUID(1, 1), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
   private static final Actor ADMIN = new Actor(new UUID(1, 2), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
   private static final Actor READER = new Actor(new UUID(1, 3), Set.of(EditorPermission.BROWSE));

   private static final class Env {
      final Path dir;
      final EditorBrowser browser;
      final PresetService presets;

      Env(String commands, String triggers) throws Exception {
         this.dir = Files.createTempDirectory("m38b-check");
         Files.createDirectories(this.dir.resolve("commands"));
         Files.createDirectories(this.dir.resolve("triggers"));
         if (commands != null) Files.writeString(this.dir.resolve("commands/base.yml"), commands);
         if (triggers != null) Files.writeString(this.dir.resolve("triggers/tour.yaml"), triggers);
         EditorService service = new EditorService(this.dir, this::context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         Supplier<DefinitionCatalog> catalog = () -> new DefinitionCatalog(this.context().commandSources(), this.context().triggerSources(), service.sources());
         this.browser = new EditorBrowser(service, catalog);
         this.presets = this.browser.presets();
      }

      DraftValidator.Context context() {
         return new DraftValidator.Context(sources(this.dir, "commands"), sources(this.dir, "triggers"), ChainSettings.DEFAULTS, VOCABULARY);
      }

      String read(String path) throws Exception {
         return Files.readString(this.dir.resolve(path));
      }

      ImportService.ApplyResult apply(Actor actor, ImportService.Plan plan, boolean fromBrowser) {
         var review = this.browser.imports().review(actor, plan.id());
         if (review instanceof ImportService.Refused refused) throw new IllegalStateException(refused.text().english());
         var confirm = (ImportService.Issued) this.browser.imports().advance(actor, plan.id(), ((ImportService.Issued) review).ticket().token());
         return this.browser.imports().apply(actor, plan.id(), confirm.ticket().token(), fromBrowser);
      }

      List<String> names(DraftTarget.Kind kind) {
         return this.browser.catalog().all(kind).stream().map(entry -> entry.name()).toList();
      }
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) {
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(dir.resolve(kind))) {
         for (Path file : listing.filter(Files::isRegularFile).sorted(Comparator.comparing(path -> path.getFileName().toString())).toList()) {
            YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
            Section definitions = document.contains(kind) ? document.getSection(kind) : document;
            result.add(new ConfigManager.Source(kind + "/" + file.getFileName(), definitions));
         }
      } catch (Exception e) {
         throw new RuntimeException(e);
      }
      return result;
   }

   private static PresetService.Use use(PresetService.Preset preset, String name, Map<String, String> answers) {
      return new PresetService.Use(preset, name, answers, true);
   }

   // ---- format ---------------------------------------------------------------------------------------------

   private static final String SMALL = """
      preset:
        format: 1
        name: Small
        description: One of each
        needs: [luckperms]
        inputs:
          where: {type: server, label: Which server?, default: lobby}
          many: {type: number, label: How many?, default: 5}
          how:
            type: choice
            label: How?
            default: join
            options: {join: When they join, disconnect: When they leave}
          words: {label: What to say, help: Shown to everyone}
      triggers:
        small:
          on: ${how}
          conditions:
            - server: ${where}
            - var: "visits = ${many}"
          max_times: ${many}
          actions:
            - type: message
              message: "${words} (${name}) %player_name%"
      """;

   private static void format() {
      PresetFile file = read(SMALL);
      check(file.name().equals("Small") && file.needs().equals(List.of("luckperms")) && file.inputs().size() == 4, "the header is read: name, needs and questions");
      check(file.input("words").type() == PresetFile.InputType.TEXT && file.input("words").fallback().isEmpty(), "a question without a type asks for text, and may have no default");
      check(file.input("how").options().get(1).label().equals("When they leave"), "a choice has values and words");
      PresetFile again = PresetFile.read(file.toBytes(), "again.yml");
      check(again.toYaml().equals(file.toYaml()) && again.parts().equals(file.parts()) && again.inputs().equals(file.inputs()), "written and read again, it is the same preset");
      check(PresetFile.isPreset(SMALL) && !PresetFile.isPreset(STORED) && !PresetFile.isPreset("preset:\n  on: join\n  actions: []\n"), "a preset is told from definitions, also from one that is called preset");
      List<PresetFile.Filled> filled = file.fill(Map.of("where", "survival", "many", "3", "how", "disconnect", "words", "Bye"), "goodbye");
      Map<String, Object> body = filled.get(0).body();
      check(filled.size() == 1 && filled.get(0).name().equals("goodbye"), "one definition gets the chosen name");
      check(body.get("on").equals("disconnect") && Integer.valueOf(3).equals(body.get("max_times")), "a number answer that stands alone is a number, not text: " + body);
      check(body.toString().contains("Bye (goodbye) %player_name%") && body.toString().contains("visits = 3"), "answers and the name go into texts; %placeholders% are left for later");
      Map<String, Object> deep = read("preset:\n  format: 1\n  name: Deep\ncommands:\n  island:\n    command: /island\n    subcommands:\n      home:\n        command: /island home\n        subcommands:\n"
         + "          set: {command: \"/island home set [name:word]\", type: message_self, message: a}\n          go: {type: message_self, message: b}\n").fill(Map.of(), "isle").get(0).body();
      check(deep.toString().contains("command=/isle,") && deep.toString().contains("command=/home,") && deep.toString().contains("command=/set [name:word],") && !deep.toString().contains("island"), "subcommands written with the whole line keep their own word, at every level: " + deep);
   }

   private static void refused() {
      Map<String, String> wrong = new LinkedHashMap<>();
      wrong.put("no preset: header", STORED);
      wrong.put("format: 1", SMALL.replace("format: 1", "format: one"));
      wrong.put("newer version", SMALL.replace("format: 1", "format: 2"));
      wrong.put("needs a name", SMALL.replace("name: Small", "name: ''"));
      wrong.put("cannot hold a ${…} mark", SMALL.replace("description: One of each", "description: ${where}"));
      wrong.put("cannot be part of a key", SMALL.replace("max_times:", "\"${where}\":"));
      wrong.put("cannot choose a type", SMALL.replace("type: message", "type: ${how}"));
      wrong.put("${nobody} is not one of", SMALL.replace("${words} (", "${nobody} ("));
      wrong.put("unknown type: colour", SMALL.replace("type: number", "type: colour"));
      wrong.put("options", SMALL.replace("options: {join: When they join, disconnect: When they leave}", "options: []"));
      wrong.put("default of the question 'many'", SMALL.replace("default: 5", "default: lots"));
      wrong.put("cannot be the id", SMALL.replace("where: {", "name: {"));
      wrong.put("not configs:", SMALL + "configs:\n  a: 1\n");
      wrong.put("No definitions", SMALL.substring(0, SMALL.indexOf("triggers:")));
      wrong.put("'small' is not a definition", SMALL.substring(0, SMALL.indexOf("triggers:")) + "triggers:\n  small: 5\n");
      wrong.forEach((reason, text) -> check(refusal(() -> read(text)).contains(reason), "refused: " + reason + " <- " + refusal(() -> read(text))));
      StringBuilder many = new StringBuilder("preset:\n  format: 1\n  name: Many\n  inputs:\n");
      for (int n = 0; n <= PresetFile.MAX_INPUTS; n++) many.append("    q").append(n).append(": {label: Q}\n");
      check(refusal(() -> read(many + "triggers:\n  a:\n    on: join\n")).contains("at most " + PresetFile.MAX_INPUTS), "more than 50 questions are refused");
      check(!refusal(() -> read("preset:\n  format: 1\n  name: x\ntriggers: " + "[".repeat(200))).isEmpty(), "a deeply nested file is refused before it is parsed");
      for (boolean lists : new boolean[] {true, false}) {
         StringBuilder bomb = new StringBuilder("preset:\n  format: 1\n  name: Bomb\ntriggers:\n  a:\n    on: join\n    x0: &x0 " + (lists ? "[a, a]" : "{a: 1, b: 1}") + "\n");
         for (int n = 1; n < 40; n++) bomb.append("    x").append(n).append(": &x").append(n).append(String.format(lists ? " [*x%1$d , *x%1$d ]" : " {a: *x%1$d , b: *x%1$d }", n - 1)).append('\n');
         check(refusal(() -> read(bomb.toString())).contains("too many times") && !PresetFile.isPreset(bomb.toString()), "a small text that aliases blow up is refused before it is loaded: " + (lists ? "lists" : "mappings"));
         check(refusal(() -> com.bachcter.velocityconduit.editor.ImportArchive.read(utf8(bomb.substring(bomb.indexOf("triggers:"))), null)).contains("too many times"), "in an ordinary import too");
      }
      check(read("preset:\n  format: 1\n  name: Shared\ntriggers:\n  a: {on: join, actions: &do [{type: message, message: hi}]}\n  b: {on: join, actions: *do }\n").parts().get(1).body().toString().contains("message=hi"), "ordinary anchors are read");
      check(refusal(() -> PresetFile.read(new byte[PresetFile.MAX_BYTES + 1], "big.yml")).contains("3 MB"), "so is one that is too large");
   }

   // ---- answers --------------------------------------------------------------------------------------------

   private static void answers() throws Exception {
      PresetFile file = read(SMALL);
      Map<PresetFile.InputType, List<String>> good = Map.of(
         PresetFile.InputType.NUMBER, List.of("1", "42"), PresetFile.InputType.DURATION, List.of("30s", "1.5m", "2h"),
         PresetFile.InputType.TIME, List.of("03:55", "23:59", "7:05"), PresetFile.InputType.SERVER, List.of("lobby", "eu-1.main"),
         PresetFile.InputType.SERVERS, List.of("lobby", "lobby-1, lobby-2", "a,b,", "a, a"), PresetFile.InputType.PERMISSION, List.of("network.staff"));
      Map<PresetFile.InputType, List<String>> bad = Map.of(
         PresetFile.InputType.NUMBER, List.of("0", "-1", "3.5", "many"), PresetFile.InputType.DURATION, List.of("30", "soon"),
         PresetFile.InputType.TIME, List.of("24:00", "7", "12:60"), PresetFile.InputType.SERVER, List.of("two words"),
         PresetFile.InputType.SERVERS, List.of(",", "a, two words", "a, ${b}", String.join(",", java.util.stream.IntStream.range(0, 1_001).mapToObj(n -> "s" + n).toList())), PresetFile.InputType.PERMISSION, List.of("a b"));
      good.forEach((type, values) -> values.forEach(value -> check(PresetFile.problem(input(type), value) == null, type + " takes " + value)));
      bad.forEach((type, values) -> values.forEach(value -> check(PresetFile.problem(input(type), value) != null, type + " refuses " + value)));
      check(PresetFile.problem(file.input("how"), "server_switch") != null, "a choice takes only its own options");
      check(PresetFile.problem(file.input("words"), " ") != null && PresetFile.problem(file.input("words"), "a\nb") != null, "an empty answer and a second line are refused");

      for (String hostile : List.of("x\"\n      - type: console_command\n        command: stop", "'}] : - # & * ! | > %", "yes", "null", "1e5", "${many}", "$1 \\1 ${name}", "- type: kick", "a: b", "\ud83d\ude00 Tiếng Việt")) {
         List<PresetFile.Filled> filled = file.fill(Map.of("where", "lobby", "many", "2", "how", "join", "words", hostile), "small");
         YamlDocument written = DraftDocuments.load(PresetFile.yaml(DraftTarget.Kind.TRIGGER, filled, true));
         Section trigger = written.getSection("triggers.small");
         List<?> actions = trigger.getList("actions");
         check(actions.size() == 1 && ((Map<?, ?>) actions.get(0)).get("message").equals(hostile + " (small) %player_name%"),
            "an answer stays one text, in one action: " + hostile.replace("\n", "\\n"));
      }
      // M40e: several servers become a list, one stays one, and in a text the answer is what was typed
      PresetFile lobbies = read("preset:\n  format: 1\n  name: L\n  inputs:\n    to: {type: servers, default: lobby}\ncommands:\n  l:\n    type: server\n    command: /l\n    server: ${to}\n    message: to ${to}\n");
      Map<String, Object> two = lobbies.fill(Map.of("to", "a , b,a"), "l").get(0).body(), one = lobbies.fill(Map.of("to", "a,"), "l").get(0).body();
      check(two.get("server").equals(List.of("a", "b")) && one.get("server").equals("a") && two.get("message").equals("to a , b,a"), "several servers are written as a list, one as one");
      PresetFile alone = read("preset:\n  format: 1\n  name: Alone\n  inputs:\n    words: {label: W}\ntriggers:\n  a:\n    on: join\n    actions:\n      - type: message\n        message: ${words}\n");
      for (String text : List.of("true", "5", "null", "~", "03:55")) {
         YamlDocument written = DraftDocuments.load(PresetFile.yaml(DraftTarget.Kind.TRIGGER, alone.fill(Map.of("words", text), "a"), true));
         check(text.equals(((Map<?, ?>) written.getSection("triggers.a").getList("actions").get(0)).get("message")), "a text answer stays text in the file: " + text);
      }
   }

   private static PresetFile.Input input(PresetFile.InputType type) {
      return new PresetFile.Input("x", type, "x", "", "", List.of());
   }

   // ---- references ------------------------------------------------------------------------------------------

   private static void references() {
      PresetFile file = read("preset:\n  format: 1\n  name: Tour\n  inputs:\n    words: {label: W, default: rules}\n" + """
         commands:
           menu:
             type: message_self
             command: "menu [page:integer]"
             message: "/${name}-menu"
             subcommands:
               next: {type: message_self, command: /menu next, message: more}
         triggers:
           start:
             on: join
             actions:
               - {type: run_trigger, trigger: kit}
               - {type: run_random, triggers: [Rules, tip], weights: [1, 2]}
               - {type: message, message: "${words}"}
             then: [rules, outside]
             on_failure:
               - {type: run_trigger, trigger: tip}
             on_error:
               - {type: run_trigger, trigger: kit}
           kit: {on: chain, then: tip, actions: [{type: message, message: kit}]}
           rules: {on: chain, actions: [{type: message, message: rules}]}
           tip: {on: chain, actions: [{type: message, message: tip}]}
         """);
      List<PresetFile.Filled> filled = file.fill(file.answers(Map.of()), "vip");
      Map<String, String> bodies = new HashMap<>();
      filled.forEach(one -> bodies.put(one.name(), one.body().toString()));
      check(bodies.keySet().equals(Set.of("vip-menu", "vip-start", "vip-kit", "vip-rules", "vip-tip")), "several definitions share the name as a prefix: " + bodies.keySet());
      String start = bodies.get("vip-start");
      check(start.contains("trigger=vip-kit") && start.contains("triggers=[vip-rules, vip-tip]") && start.contains("weights=[1, 2]"), "run_trigger and run_random name the new ones, in any letter case");
      check(start.contains("then=[vip-rules, outside]") && bodies.get("vip-kit").contains("then=vip-tip"), "so does then, as a list or one name; a trigger outside the preset keeps its name");
      check(start.contains("on_failure=[{type=run_trigger, trigger=vip-tip}]") && start.contains("on_error=[{type=run_trigger, trigger=vip-kit}]"), "so do the failure and error lists");
      check(start.contains("message=rules"), "an answer that reads like a name is not renamed");
      check(bodies.get("vip-menu").contains("command=vip-menu [page:integer]") && bodies.get("vip-menu").contains("message=/vip-menu"), "players type the new name, and its arguments stay");
      check(bodies.get("vip-menu").contains("command=/next"), "a subcommand does not keep its parent's old word: " + bodies.get("vip-menu"));
   }

   // ---- bundled ----------------------------------------------------------------------------------------------

   private static void bundled() throws Exception {
      Env env = new Env(null, null);
      List<PresetService.Preset> english = env.presets.list("en");
      check(english.size() == 42 && english.stream().noneMatch(PresetService.Preset::own), "the plugin brings 42 presets");
      for (String language : List.of("en", "vi")) {
         for (PresetService.Preset preset : env.presets.list(language)) {
            PresetService.Result result = env.presets.preview(ADMIN, use(preset, preset.base(), Map.of()));
            String said = result.plan() == null ? result.problems().toString() : result.plan().problems() + " " + result.plan().warningRows() + result.plan().items().stream().map(ImportService.Item::problems).toList();
            boolean clean = result.plan() != null && result.plan().canReview() && result.plan().counts().warnings() == 0;
            check(clean && result.plan().privileged() == preset.privileged(), language + " " + preset.id() + " loads with its defaults" + (clean ? "" : ": " + said));
            for (PresetFile.Input input : preset.file().inputs()) {
               if (PresetFile.problem(input, input.fallback()) != null) check(false, language + " " + preset.id() + "." + input.id() + " has no usable default");
            }
         }
      }
      int same = 0;
      Map<String, PresetService.Preset> vietnamese = new HashMap<>();
      env.presets.list("vi").forEach(preset -> vietnamese.put(preset.id(), preset));
      for (PresetService.Preset preset : english) if (preset.name().equals(vietnamese.get(preset.id()).name())) same++;
      check(same == 0, "each has a Vietnamese name");
      check(vietnamese.get("journey").file().parts().toString().contains("Chào mừng tới ${network}") && vietnamese.get("first-join").file().input("message").fallback().startsWith("Chúc"), "the texts that players read are translated too");
      check(english.stream().filter(PresetService.Preset::privileged).map(PresetService.Preset::id).toList().equals(List.of("server-gift", "members-only", "journey", "visit-reward", "started")), "the ones that use the console are marked");
      PresetService.Preset rank = env.presets.find("rank-up", false, "en");
      check(rank.needs().size() == 1 && rank.needs().get(0).id().equals("luckperms") && !rank.needs().get(0).present(), "a preset for a plugin that is not here is listed and says so");
      Set<String> known = Set.of("luckperms", "bedrock", "maintenance", "libertybans", "nuvotifier");
      check(english.stream().flatMap(preset -> preset.needs().stream()).allMatch(need -> known.contains(need.id())), "every need is an integration's id");
   }

   // ---- names in use --------------------------------------------------------------------------------------------

   private static void clashes() throws Exception {
      Env env = new Env(STORED, CHAIN);
      Files.writeString(env.dir.resolve("commands/Store.YAML"), "commands: {}\n");
      PresetService.Preset link = env.presets.find("link", false, "en");
      Map<String, String> expected = new LinkedHashMap<>();
      expected.put("SPAWN", "already defined in commands/base.yml");
      expected.put("hub", "another name for “spawn”");
      expected.put("Travel", "what players type for “go”");
      expected.put("store", "commands/store.yml already exists");
      expected.put("vc", "belongs to VelocityConduit");
      expected.put("two words", "Use letters");
      expected.put("", "Fill this in");
      expected.put("x".repeat(65), "longer than 64");
      expected.forEach((name, reason) -> {
         PresetService.Problems problems = env.presets.check(use(link, name, Map.of()));
         check(problems.name() != null && problems.name().english().contains(reason), "'" + (name.length() > 20 ? "xxx…" : name) + "': " + reason);
      });
      check("SPAWN-2".equals(env.presets.check(use(link, "SPAWN", Map.of())).free()), "a free name is offered");
      check(env.presets.check(use(link, "discord", Map.of())).none(), "a free name is accepted");
      PresetService.Preset journey = env.presets.find("journey", false, "en");
      check(env.presets.check(use(journey, "tour", Map.of())).name().english().contains("“tour-start”"), "with several definitions each of their names is checked");
      check(env.presets.check(use(journey, "tour", Map.of())).free().equals("tour-2"), "and one name is offered for all of them");
      check(env.presets.check(use(env.presets.find("announcement", false, "en"), "news", Map.of("every", "soon", "min", "0"))).answers().keySet().equals(Set.of("every", "min")), "wrong answers are named by question");
   }

   // ---- use ------------------------------------------------------------------------------------------------------

   private static void use() throws Exception {
      Env env = new Env(STORED, null);
      PresetService.Preset announcement = env.presets.find("announcement", false, "en");
      PresetService.Result looked = env.presets.preview(EDITOR, use(announcement, "news", Map.of("message", "Vote: now!")));
      check(looked.plan().canReview() && env.browser.imports().current(EDITOR).isEmpty(), "a preview shows the plan and holds nothing");
      check(looked.plan().files().equals(List.of(new ImportService.FileChange("triggers/news.yml", true, 1))), "it writes one file under the chosen name");
      PresetService.Result planned = env.presets.plan(EDITOR, use(announcement, "news", Map.of("message", "Vote: now!")));
      ImportService.ApplyResult applied = env.apply(EDITOR, planned.plan(), true);
      check(applied.applied() && applied.created().equals(List.of("triggers/news.yml")) && applied.warning() == null, "it is applied like an import, and nothing is wrong " + applied.warning());
      String text = env.read("triggers/news.yml");
      check(text.startsWith("# Made on ") && text.contains("from the preset Repeating announcement") && text.contains("Vote: now!") && text.contains("min: 5"), "the file says where it came from and holds the answers");
      // As in M15bCheck: where files have no stable identity (Java on Windows) ownership cannot be proved, and every new file stays manual.
      boolean identity = Files.readAttributes(env.dir.resolve("triggers/news.yml"), java.nio.file.attribute.BasicFileAttributes.class).fileKey() != null;
      check(env.browser.catalog().find(DraftTarget.Kind.TRIGGER, "news").orElseThrow().managed() == identity, identity ? "the editor may change it freely" : "this filesystem has no stable file identity: the new file stays manual, by design");
      PresetService.Result second = env.presets.plan(EDITOR, use(announcement, "news", Map.of()));
      check(second.plan() == null && second.problems().name() != null && second.problems().free().equals("news-2"), "the same name a second time makes no plan");

      PresetService.Result off = env.presets.plan(EDITOR, new PresetService.Use(announcement, "later", Map.of(), false));
      env.apply(EDITOR, off.plan(), true);
      check(!env.browser.catalog().find(DraftTarget.Kind.TRIGGER, "later").orElseThrow().enabled(), "a preset can be added switched off");

      PresetService.Preset asleep = env.presets.uploaded(utf8(SMALL.replace("on: ${how}", "on: ${how}\n    enabled: false")));
      Map<DraftTarget.Kind, String> awake = env.presets.preview(EDITOR, use(asleep, "awake", Map.of("words", "x"))).yaml();
      check(!awake.get(DraftTarget.Kind.TRIGGER).contains("enabled"), "switched on means on, whatever the preset's file says");

      // taken between the review and the save
      PresetService.Result late = env.presets.plan(EDITOR, use(announcement, "late", Map.of()));
      Files.writeString(env.dir.resolve("triggers/other.yml"), "triggers:\n  late:\n    on: join\n    actions:\n      - type: message\n        message: x\n");
      check(!env.browser.imports().current(EDITOR).orElseThrow().canReview(), "a name that was taken meanwhile stops the plan instead of leaving the definition out");
      check(refusal(() -> env.browser.imports().resolve(EDITOR, late.plan().id(), Map.of(1, new ImportService.Choice(ImportService.Action.RENAME, "x")))).contains("saved as a whole"), "one definition of it cannot be renamed on its own");

      PresetService.Preset started = env.presets.find("started", false, "en");
      PresetService.Result danger = env.presets.plan(ADMIN, use(started, "boot", Map.of("command", "say hi")));
      check(danger.plan().privileged() && !env.apply(ADMIN, danger.plan(), true).applied(), "a console command is not written from the browser");
      check(env.browser.imports().applyReviewed(ADMIN, env.presets.plan(ADMIN, use(started, "boot", Map.of())).plan().id(), env.browser.imports().current(ADMIN).orElseThrow().hash()).applied(), "the console's code writes it");
      PresetService.Result blocked = env.presets.preview(EDITOR, use(started, "boot2", Map.of()));
      check(!blocked.plan().canReview() && !blocked.plan().items().get(0).reasons().isEmpty(), "without the privileged permission it cannot be saved");
      check(refusal(() -> env.presets.preview(READER, use(announcement, "x", Map.of()))).equals("permission"), "someone who may only look cannot use one");
      check(refusal(() -> env.browser.imports().create(EDITOR, utf8(SMALL), "small.yml", null)).contains("is a preset"), "a preset is not imported as definitions by mistake");
   }

   // ---- own ---------------------------------------------------------------------------------------------------------

   private static PresetMaker.Request request(DraftTarget.Kind kind, String name, String file, List<String> pieces, List<PresetMaker.Ask> asks, String title, String replaces) {
      return new PresetMaker.Request(kind, name, file, pieces, asks, title, "", replaces);
   }

   private static void make() throws Exception {
      Env env = new Env(STORED, CHAIN);
      PresetMaker.Source source = env.presets.source(EDITOR, DraftTarget.Kind.TRIGGER, "tour-start", null);
      check(source.pieces().stream().map(PresetMaker.Piece::name).toList().equals(List.of("tour-start", "tour-kit", "tour-tip-a", "tour-tip-b", "tour-end", "elsewhere")), "a trigger brings every trigger that it starts: " + source.pieces());
      Map<String, PresetMaker.Candidate> found = new HashMap<>();
      source.candidates().forEach(candidate -> found.put(candidate.type() + " " + candidate.value(), candidate));
      check(found.containsKey("SERVER lobby") && found.containsKey("PERMISSION network.staff") && found.containsKey("TEXT end"), "servers, permissions and texts look like answers");
      check(found.get("DURATION 10s").places().size() == 2 && found.get("DURATION 10s").places().get(1).step() == 3, "one value in two places is one question, and each place is named");

      PresetService.Preset saved = env.presets.save(EDITOR, request(DraftTarget.Kind.TRIGGER, "tour-start", null,
         List.of("triggers/tour-start", "triggers/tour-kit", "triggers/tour-tip-a", "triggers/tour-tip-b", "triggers/tour-end"),
         List.of(new PresetMaker.Ask(PresetFile.InputType.SERVER, "lobby", "Which server?"), new PresetMaker.Ask(PresetFile.InputType.DURATION, "10s", "How long?"), new PresetMaker.Ask(PresetFile.InputType.TEXT, "tip", "Tip")),
         "Tour", null), "en");
      String text = env.read("presets/tour.yml");
      check(saved.id().equals("tour") && saved.base().equals("tour") && saved.privileged(), "what their names begin with is the name it suggests");
      check(saved.file().parts().stream().map(PresetFile.Part::part).toList().equals(List.of("start", "kit", "tip-a", "tip-b", "end")), "and is left out of the names inside");
      check(text.contains("cooldown: '${duration}'") && text.contains("delay: '${duration}'") && text.contains("server: '${server}'") && !text.contains("enabled:"), "the ticked values became questions; the switch was left out");
      check(text.contains("trigger: kit") && text.contains("- tip-b") && text.contains("- elsewhere") && text.contains("Hello tour-kit"), "references name the parts; other texts are not touched");

      PresetService.Result used = env.presets.plan(ADMIN, use(saved, "tour2", Map.of("server", "survival")));
      check(used.plan() != null && used.plan().canReview() && used.plan().counts().imported() == 5, "used again at once, under another name: " + used.problems());
      check(env.browser.imports().applyReviewed(ADMIN, used.plan().id(), used.plan().hash()).applied() && env.names(DraftTarget.Kind.TRIGGER).contains("tour2-tip-b"), "and saved beside the first one");
      String made = env.read("triggers/tour2.yml");
      check(made.contains("- tour2-tip-a") && made.contains("- tour2-end") && made.contains("server: survival") && !made.contains("${"), "its chain starts its own triggers");

      PresetService.Preset spawn = env.presets.save(EDITOR, request(DraftTarget.Kind.COMMAND, "SPAWN", null, null, List.of(), "Đi về SPAWN", null), "vi");
      check(spawn.id().equals("di-ve-spawn") && !env.read("presets/di-ve-spawn.yml").contains("hub"), "a command keeps no other names; accents do not reach the file name");
      check(env.presets.source(EDITOR, DraftTarget.Kind.COMMAND, "spawn", null).pieces().get(0).aliases().equals(List.of("hub", "l")), "and the page can say which ones are left out");
      check(env.presets.check(use(spawn, spawn.base(), Map.of())).name() != null && env.presets.plan(EDITOR, use(spawn, "spawn2", Map.of())).plan().canReview(), "its copy needs a new name and nothing else");

      Files.writeString(env.dir.resolve("commands/many.yml"), "commands:\n  many:\n    type: server\n    command: /many\n    server: [lobby, survival]\n    pick: random\n");
      List<PresetMaker.Candidate> asked = env.presets.source(EDITOR, DraftTarget.Kind.COMMAND, "many", null).candidates();
      check(asked.size() == 1 && asked.get(0).type() == PresetFile.InputType.SERVERS && asked.get(0).value().equals("lobby, survival"), "several servers in one place are one question " + asked);
      env.presets.save(EDITOR, request(DraftTarget.Kind.COMMAND, "many", null, null, List.of(new PresetMaker.Ask(PresetFile.InputType.SERVERS, "lobby, survival", "Where to?")), "Many", null), "en");
      String many = env.read("presets/many.yml");
      check(many.contains("server: '${servers}'") && many.contains("type: servers") && many.contains("default: lobby, survival") && many.contains("pick: random"), "and the preset asks for them together");

      PresetService.Preset whole = env.presets.save(EDITOR, request(DraftTarget.Kind.COMMAND, null, "commands/base.yml", null, List.of(new PresetMaker.Ask(PresetFile.InputType.PERMISSION, "network.travel", "")), "All of it", null), "en");
      check(whole.file().parts().size() == 2 && whole.base().equals("base"), "a whole file can be a preset");
      PresetService.Result file = env.presets.preview(EDITOR, use(whole, "copy", Map.of()));
      check(file.plan() != null && file.plan().canReview() && file.yaml().get(DraftTarget.Kind.COMMAND).contains("/copy-go [where:string]"), "and used");
      PresetService.Preset rank = env.presets.find("rank-up", false, "en");
      env.apply(EDITOR, env.presets.plan(EDITOR, use(rank, "up", Map.of())).plan(), true);
      check(env.presets.save(EDITOR, request(DraftTarget.Kind.TRIGGER, "up", null, null, List.of(), "Up", null), "en").file().needs().equals(List.of("luckperms")), "what it needs is found from its event");

      check(refusal(() -> env.presets.source(EDITOR, DraftTarget.Kind.COMMAND, "nobody", null)).contains("nobody"), "an unknown definition is refused");
      check(refusal(() -> env.presets.save(EDITOR, request(DraftTarget.Kind.COMMAND, "go", null, List.of(), List.of(), "None", null), "en")).contains("at least one definition"), "so is a preset with nothing in it");
      Files.writeString(env.dir.resolve("triggers/marked.yml"), "triggers:\n  marked:\n    on: join\n    actions:\n      - type: message\n        message: \"costs ${price}\"\n");
      check(refusal(() -> env.presets.save(EDITOR, request(DraftTarget.Kind.TRIGGER, "marked", null, null, List.of(), "Marked", null), "en")).contains("read as a question"), "a text that looks like a mark is refused, not turned into a question");
   }

   private static PresetService.Preset save(Env env, String title, String replaces) {
      return env.presets.save(EDITOR, request(DraftTarget.Kind.COMMAND, "go", null, null, List.of(), title, replaces), "vi");
   }

   private static void keep() throws Exception {
      Env env = new Env(STORED, CHAIN);
      save(env, "Đi chơi", null);
      for (String same : List.of("đi chơi", "DI  CHOI", "di-choi", "Đi, chơi!")) check(refusal(() -> save(env, same, null)).contains("already have a preset called “Đi chơi”"), "the same name again: " + same);
      for (String same : List.of("Link", "server SHORTCUT", "Liên kết")) check(refusal(() -> save(env, same, null)).contains("built-in"), "a built-in preset's name, in either language: " + same);
      check(refusal(() -> save(env, "…", null)).contains("letter or digit"), "a name of signs only is refused");
      check(refusal(() -> save(env, "  ", null)).contains("needs a name"), "so is an empty one");
      String foreign = save(env, "歓迎", null).id();
      check(foreign.matches("preset-[0-9a-f]{8}") && refusal(() -> save(env, "歓迎", null)).contains("already have"), "a name in another script gets a file name that every system can write");
      check(!save(env, "送別", null).id().equals(foreign) && save(env, "Con", null).id().equals("preset-con"), "two such names stay apart, and a name that Windows keeps is avoided");

      save(env, "Đi Chơi", "di-choi");
      check(Files.exists(env.dir.resolve("presets/.editor-backups")) && env.presets.find("di-choi", true, "en").name().equals("Đi Chơi"), "replacing one's own keeps a backup and the file");
      check(refusal(() -> save(env, "歓迎", "di-choi")).contains("already have"), "one cannot take another's name while it replaces");
      check(refusal(() -> env.presets.delete(READER, "di-choi")).equals("permission"), "deleting needs the edit permission");
      String backup = env.presets.delete(EDITOR, "di-choi");
      check(backup != null && Files.exists(env.dir.resolve("presets/.editor-backups/" + backup)) && !Files.exists(env.dir.resolve("presets/di-choi.yml")), "deleting keeps a backup");
      check(refusal(() -> env.presets.delete(EDITOR, "link")).contains("no preset") && refusal(() -> env.presets.download(EDITOR, "../commands/base")).contains("no preset"), "a built-in one cannot be deleted, and a path is not an id");

      Files.writeString(env.dir.resolve("presets/broken.yml"), "preset:\n  format: 1\n");
      Files.writeString(env.dir.resolve("presets/notes.txt"), "x");
      List<PresetService.Preset> own = env.presets.list("en").stream().filter(PresetService.Preset::own).toList();
      check(own.stream().filter(preset -> preset.broken() != null).map(PresetService.Preset::id).toList().equals(List.of("broken")) && own.size() == 4, "a broken file is listed with its reason and stops nothing");
      check(env.names(DraftTarget.Kind.COMMAND).equals(List.of("spawn", "go")), "the folder is never loaded as definitions");

      PresetService.Preset kept = env.presets.keep(EDITOR, utf8(SMALL), null, "en");
      check(kept.id().equals("small") && new String(env.presets.download(EDITOR, "small"), StandardCharsets.UTF_8).equals(kept.file().toYaml()), "an uploaded preset is kept and can be downloaded again");
      for (int n = own.size() + 1; n < PresetService.MAX_OWN; n++) Files.writeString(env.dir.resolve("presets/n" + n + ".yml"), SMALL.replace("name: Small", "name: Number " + n));
      check(refusal(() -> save(env, "One more", null)).contains("keep 100"), "at most 100 are kept");
   }
}
