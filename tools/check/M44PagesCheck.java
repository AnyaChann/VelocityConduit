import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.animation.LetterWidths;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.LiveFacts;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * M44b, the chat editor as pages: everything a player can reach from the first page by clicking, in both languages, with the
 * default files. Each page has to fill the chat of the game exactly and say nothing raw, and each button has to do something.
 */
public class M44PagesCheck {
   private static final String EDITOR = "/velocityconduit editor";
   private static final TextColor REFUSED = TextColor.color(0xff7a7a);
   /** A key of a language file, or a gap nobody filled. */
   private static final Pattern RAW = Pattern.compile("\\b(?:chat|ui(?!\\.toast\\.)|diag|preview|runtime)\\.[a-zA-Z]+\\.[a-zA-Z.]+|\\{(?:name|count|number|what|why|text|type|field|fields|kind|conditions|weight|before|after|list|on)}");
   /** Commands that only show a page. */
   private static final Set<String> LOOKS = Set.of("commands", "triggers", "search", "find", "show", "more", "tools", "actions", "subcommands", "usages", "choose", "help", "presets", "new", "add", "if", "form");
   private static final int ALIKE = System.getenv("EVERY") != null ? Integer.MAX_VALUE : 1;
   /** Commands that answer in lines of text, as they always did. */
   private static final Set<String> ANSWERS = Set.of("play", "flow", "diff", "preview", "dryrun", "backups", "files", "file", "export", "import");
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      boolean show = System.getenv("SHOW") != null;
      for (String part : args.length > 0 ? List.of(args) : List.of("en", "presets-vi", "ways")) {
         String language = part.endsWith("vi") ? "vi" : "en";
         Messages.install(LanguageCatalog::bundled, () -> new Messages.Settings(language, true));
         if (part.equals("ways")) {
            fromNothing();
            kept();
            looking();
            many();
         } else {
            // the presets have the pages no default file has; what their buttons do is the same
            crawl(part, new Env(part.startsWith("presets")), part.startsWith("presets") && args.length == 0, show);
         }
      }
      System.out.println("\nM44PagesCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void check(boolean good, String what) {
      if (good) {
         passed++;
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }

   /** From the first page through every button. */
   private static void crawl(String language, Env env, boolean looksOnly, boolean show) throws Exception {
      Deque<List<String>> open = new ArrayDeque<>();
      open.add(List.of(EDITOR));
      Set<String> seen = new LinkedHashSet<>(Set.of(EDITOR));
      Map<String, List<String>> does = new LinkedHashMap<>();
      Map<String, Integer> faults = new TreeMap<>();
      int pages = 0;
      long began = System.currentTimeMillis();
      while (!open.isEmpty()) {
         List<String> way = open.poll();
         Sheet sheet = null;
         for (String step : way) {
            sheet = env.press(step);
         }
         pages++;
         String last = way.get(way.size() - 1);
         sheet.faults().forEach(one -> fault(faults, one, way));
         if (sheet.refused() != null) {
            fault(faults, "refused: " + sheet.refused(), way);
         }
         for (String typed : sheet.types) {
            String wrong = env.unknown(typed);
            if (wrong != null) {
               fault(faults, "puts an unknown line into the chat box: " + wrong, way);
            }
         }
         for (String run : sheet.runs) {
            if (!run.startsWith(EDITOR)) {
               continue;
            }
            String first = run.length() > EDITOR.length() ? run.substring(EDITOR.length() + 1).split(" ")[0] : "";
            boolean turns = first.equals("page");
            String key = turns ? last + " > " + run : run;
            if (first.isEmpty() || turns || looks(first, run)) {
               if (seen.add(key)) {
                  List<String> next = new ArrayList<>(turns ? way : List.of());
                  next.add(run);
                  open.add(next);
               }
            } else {
               does.putIfAbsent(run, way);
            }
         }
      }

      System.out.println(language + ": " + pages + " pages after " + (System.currentTimeMillis() - began) + " ms, " + does.size() + " buttons that change something");
      int pressed = 0;
      Map<String, Integer> alike = new LinkedHashMap<>();
      for (Map.Entry<String, List<String>> one : does.entrySet()) {
         // the same button stands on many pages: one of each sort is pressed, all of them with EVERY=1
         if (looksOnly || alike.merge(sort(one.getKey()), 1, Integer::sum) > ALIKE) {
            continue;
         }
         pressed++;
         env.before();
         for (String step : one.getValue()) {
            env.press(step);
         }
         Sheet sheet = env.press(one.getKey());
         List<String> way = new ArrayList<>(one.getValue());
         way.add(one.getKey());
         String first = one.getKey().substring(EDITOR.length() + 1).split(" ")[0];
         if (ANSWERS.contains(first) || one.getKey().contains(" presets use ")) {
            if (sheet.messages == 0) {
               fault(faults, "no answer", way);
            }
            continue;
         }
         sheet.faults().forEach(fault -> fault(faults, fault, way));
         if (sheet.refused() != null) {
            fault(faults, "refused: " + sheet.refused(), way);
         }
      }

      System.out.println(language + ": " + pages + " pages, " + pressed + " of these pressed, " + alike.size() + " sorts, " + (System.currentTimeMillis() - began) + " ms");
      if (show) {
         faults.forEach((what, times) -> System.out.println("   " + times + "x " + what));
      }
      check(pages > 300, language + ": the pages are all reached (" + pages + ")");
      check(faults.isEmpty(), language + ": every page fits, and no button leads to an error: " + faults.keySet().stream().limit(8).toList());
   }

   /** What a button does, without where it does it. */
   private static String sort(String run) {
      String[] words = run.substring(EDITOR.length()).strip().split(" ");
      StringBuilder out = new StringBuilder(words[0]);
      for (int at = 1; at < words.length; at++) {
         String word = words[at];
         boolean name = at >= 2 && (words[at - 1].matches("command|trigger|(command|trigger)[.].*") || words[0].equals("trigger") && at == 1);
         out.append(' ').append(name || words[0].equals("trigger") && at == 1 ? "*" : word.replaceAll("[0-9]+", "#").replaceAll("^(command|trigger)[.].*", "$1.*"));
      }
      return out.toString();
   }

   /** The first thing the page offers that begins like this; what is typed gets the rest of its line. */
   private static Sheet press(Env env, Sheet from, String start, String typed) {
      for (String one : typed == null ? from.runs : from.types) {
         if (one.startsWith(EDITOR + " " + start)) {
            return env.press(one + (typed == null ? "" : typed));
         }
      }
      check(false, "a button for \"" + start + "\" on: " + from.text() + "\n" + from.runs + from.types);
      return from;
   }

   private static void holds(Sheet sheet, String words, String what) {
      check(sheet.text().replaceAll(" +", " ").contains(words) && sheet.refused() == null, what + (sheet.text().replaceAll(" +", " ").contains(words) ? "" : ": " + sheet.text()));
   }

   /** A command and a trigger, from the first page to the file, only with what the pages offer. */
   private static void fromNothing() throws Exception {
      Env env = new Env();
      Sheet at = press(env, env.press(EDITOR), "new command", null);
      at = press(env, at, "new command ", "hello");
      holds(at, "Typed /hello", "a new command needs a name and nothing else");
      at = press(env, press(env, at, "add command hello", null), "action add command hello message ", "Hello <green>there</green>");
      holds(at, "1 Chat message Hello there", "what it does is chosen, and its text typed without quotes");
      at = press(env, at, "set command hello cooldown ", "10s");
      holds(at, "Cooldown 10s", "a limit is added from the last row");
      at = press(env, at, "undo command", null);
      check(!at.text().contains("10s") && at.text().contains("Hello there"), "Undo takes back one step");
      at = press(env, at, "redo command", null);
      holds(at, "Cooldown 10s", "and Redo brings it again");
      at = press(env, at, "enable command hello", null);
      holds(at, "on ●", "it is switched on");
      check(!env.file("commands/_editor.yml").contains("hello"), "nothing is written before it is saved");
      at = press(env, at, "review command", null);
      holds(at, "New command: hello", "the review says what is new");
      at = press(env, at, "confirm ", null);
      holds(at, "Saved.", "and saves it");
      String file = env.file("commands/_editor.yml");
      check(file.contains("hello:") && file.contains("command: /hello") && file.contains("Hello <green>there</green>") && file.contains("cooldown: 10s") && file.contains("enabled: true"), "with everything that was chosen: " + file);

      env = new Env();
      at = press(env, press(env, env.press(EDITOR), "new trigger", null), "new trigger ", "night");
      holds(at, "When still missing", "a new trigger says what it still needs");
      at = press(env, press(env, at, "choose trigger night on", null), "trigger night set on join", null);
      holds(at, "When Joins", "what starts it is chosen");
      at = press(env, press(env, press(env, at, "add trigger night", null), "add trigger night show", null), "action add trigger night broadcast ", "%player_name% is here");
      holds(at, "1 Broadcast %player_name% is here", "what it does is added");
      at = press(env, press(env, at, "if trigger night conditions", null), "if trigger night conditions pick", null);
      holds(at, "Add a condition", "a condition is chosen from a list");
      at = press(env, press(env, at, "if trigger night conditions add root permission ", "network.vip"), "show trigger night", null);
      holds(at, "Only when has permission network.vip", "and said in words on its page");
      at = press(env, press(env, at, "review trigger", null), "confirm ", null);
      holds(at, "Saved.", "the trigger is saved");
      check(env.file("triggers/_editor.yml").contains("network.vip"), "with its condition");
   }

   /** What is not saved stays until somebody saves or drops it. */
   private static void kept() throws Exception {
      Env env = new Env();
      env.press(EDITOR + " set command menu cooldown 30s");
      Sheet at = env.press(EDITOR + " set command train cooldown 5s");
      check(at.text().contains("The changes of menu are not saved yet."), "a change elsewhere does not take the place of one that is not saved: " + at.text());
      at = press(env, at, "show command menu", null);
      holds(at, "Cooldown 30s", "and there is a way to it");
      env.press(EDITOR + " rename command menu places");
      at = env.press(EDITOR + " show command menu");
      holds(at, "Cooldown 30s", "a rename that was not wanted leaves the other changes");
      at = env.press(EDITOR + " trigger welcome-show set cooldown 5s");
      check(at.refused() == null && env.press(EDITOR).text().contains("welcome-show"), "a trigger has a draft of its own");
      at = press(env, env.press(EDITOR + " show command menu"), "cancel ", null);
      check(at.text().contains("The changes are gone.") && !at.text().contains("30s"), "Drop goes back to what is saved");
   }

   /** Somebody who may look, and change nothing. */
   private static void looking() throws Exception {
      Env env = new Env();
      env.player.looksOnly = true;
      List<String> changes = new ArrayList<>();
      for (String page : List.of("", " commands", " triggers", " show command menu", " show trigger welcome-show", " action show command menu 0", " tools command menu", " more command menu", " if trigger lucky-evening conditions", " actions command menu")) {
         Sheet sheet = env.press(EDITOR + page);
         sheet.faults().forEach(one -> changes.add(page + ": " + one));
         for (String run : sheet.runs) {
            if (run.startsWith(EDITOR + " ") && !looks(run.substring(EDITOR.length() + 1).split(" ")[0], run) && !run.matches(".* (play|flow|page|backups|history)( .*)?") || run.contains(" new ") || run.contains(" add ")) {
               changes.add(page + " > " + run);
            }
         }
         sheet.types.stream().filter(one -> !one.matches(".* (find|search)( .*)?")).forEach(one -> changes.add(page + " > " + one));
      }
      check(changes.isEmpty(), "who may only look is offered nothing to change " + changes);
      check(env.press(EDITOR + " set command menu cooldown 5s").refused() != null, "and a typed change is refused");
   }

   /** A network with thousands of definitions. */
   private static void many() throws Exception {
      Env env = new Env();
      StringBuilder all = new StringBuilder("commands:\n");
      for (int at = 0; at < 3000; at++) {
         all.append("  area-").append(at).append(":\n    type: message_self\n    command: /area-").append(at).append("\n    message: Area ").append(at).append("\n");
      }
      env.commands = all.toString();
      env.fresh();
      long began = System.nanoTime();
      Sheet first = env.press(EDITOR + " commands");
      for (int turn = 0; turn < 20; turn++) {
         first = press(env, first, "page " + (turn + 2), null);
      }
      long each = (System.nanoTime() - began) / 21_000_000;
      check(first.text().contains("21/215") && first.faults().isEmpty(), "3000 commands turn page by page: " + first.rows.get(19));
      check(each < 1000, "without waiting (" + each + " ms a page)");
      Sheet found = env.press(EDITOR + " find area-2999");
      check(found.text().contains("area-2999") && found.faults().isEmpty(), "and one of them is found by its name");
   }

   private static boolean looks(String first, String run) {
      String rest = run.substring(EDITOR.length() + 1);
      if (first.equals("action")) {
         return rest.matches("action (show|part|choose|fields|if) .*") && !rest.matches("action if \\S+ \\S+ \\d+ \\S+ .*");
      }
      if (first.equals("if")) {
         return rest.split(" ").length <= 4;
      }
      if (first.equals("presets")) {
         return !rest.contains(" use ");
      }
      return LOOKS.contains(first);
   }

   private static void fault(Map<String, Integer> faults, String what, List<String> way) {
      faults.merge(what + "  @ " + String.join(" > ", way.stream().map(one -> one.replace(EDITOR, "").strip()).toList()), 1, Integer::sum);
   }

   // ---- what one sees ---------------------------------------------------------------------------------------

   /** A page as it came; M44WindowsCheck reads them too. */
   static final class Sheet {
      final List<String> rows = new ArrayList<>(List.of(""));
      final List<Double> wide = new ArrayList<>(List.of(0.0));
      final List<String> runs = new ArrayList<>();
      final List<String> types = new ArrayList<>();
      final StringBuilder red = new StringBuilder();
      int messages;

      void read(Component message) {
         this.messages++;
         this.read(message, false, null);
      }

      private void read(Component part, boolean bold, TextColor colour) {
         TextDecoration.State own = part.decoration(TextDecoration.BOLD);
         boolean thick = own == TextDecoration.State.NOT_SET ? bold : own == TextDecoration.State.TRUE;
         TextColor ink = part.color() == null ? colour : part.color();
         ClickEvent click = part.clickEvent();
         if (Clicks.is(click, Clicks.RUN_COMMAND)) {
            this.runs.add(Clicks.value(click));
         } else if (Clicks.is(click, Clicks.SUGGEST_COMMAND)) {
            this.types.add(Clicks.value(click));
         }
         if (part instanceof TextComponent letters) {
            if (REFUSED.equals(ink) && click == null) {
               this.red.append(letters.content());
            }
            letters.content().codePoints().forEach(letter -> {
               if (letter == '\n') {
                  this.rows.add("");
                  this.wide.add(0.0);
               } else {
                  int at = this.rows.size() - 1;
                  this.rows.set(at, this.rows.get(at) + Character.toString(letter));
                  this.wide.set(at, this.wide.get(at) + LetterWidths.of(letter, thick));
               }
            });
         }
         part.children().forEach(child -> this.read(child, thick, ink));
      }

      String text() {
         return String.join("\n", this.rows);
      }

      String refused() {
         return this.red.length() == 0 ? null : this.red.toString().strip();
      }

      List<String> faults() {
         List<String> all = new ArrayList<>();
         if (this.messages != 1) {
            all.add(this.messages + " messages");
         } else if (this.rows.size() != 20) {
            all.add(this.rows.size() + " rows");
         }
         for (int at = 0; at < this.rows.size(); at++) {
            if (this.wide.get(at) > 320) {
               all.add("too wide (" + this.wide.get(at) + "): " + this.rows.get(at).strip());
            }
         }
         var raw = RAW.matcher(this.text());
         if (raw.find()) {
            all.add("raw: " + raw.group());
         }
         return all;
      }
   }

   static final class Player implements CommandSource {
      Sheet sheet = new Sheet();
      boolean looksOnly;

      @Override
      public Tristate getPermissionValue(String permission) {
         return Tristate.fromBoolean(!this.looksOnly || permission.equals(com.bachcter.velocityconduit.editor.EditorPermission.BROWSE));
      }

      @Override
      public void sendMessage(Component message) {
         this.sheet.read(message);
      }
   }

   static final class Env {
      private CommandDispatcher<CommandSource> dispatcher;
      Player player;
      /** M44c: the editor itself, to put a screen before the player. */
      EditorCommand editor;
      private Path dir;
      private String commands = Files.readString(Path.of("src/main/resources/default-commands.yaml"));
      private String triggers = Files.readString(Path.of("src/main/resources/default-triggers.yaml"));
      EditorService service;
      EditorBrowser browser;

      Env(boolean presets) throws Exception {
         this.fresh();
         if (presets) {
            this.presets();
            this.fresh();
         }
      }

      /** Every preset that comes along, filled in, in place of the default files. */
      private void presets() throws Exception {
         YamlDocument first = DraftDocuments.load("commands: {}\n");
         YamlDocument second = DraftDocuments.load("triggers: {}\n");
         for (var preset : this.browser.presets().list("en")) {
            Map<String, String> answers = new LinkedHashMap<>();
            preset.file().inputs().stream().filter(one -> one.fallback().isEmpty()).forEach(one -> answers.put(one.id(), switch (one.type()) {
               case NUMBER -> "3";
               case DURATION -> "30s";
               case TIME -> "20:00";
               case SERVER, SERVERS -> "lobby";
               case PERMISSION -> "network.staff";
               default -> "words";
            }));
            for (var one : preset.file().fill(preset.file().answers(answers), preset.id())) {
               boolean command = one.kind() == com.bachcter.velocityconduit.editor.DraftTarget.Kind.COMMAND;
               (command ? first : second).set((command ? "commands." : "triggers.") + one.name(), one.body());
            }
         }
         this.commands = first.dump();
         this.triggers = second.dump();
      }

      Env() throws Exception {
         this.fresh();
      }

      void fresh() throws Exception {
         if (this.dir == null) {
            this.dir = Files.createTempDirectory("vc-pages-");
            Files.createDirectories(this.dir.resolve("commands"));
            Files.createDirectories(this.dir.resolve("triggers"));
         }
         Files.writeString(this.dir.resolve("commands/default.yaml"), this.commands);
         Files.writeString(this.dir.resolve("triggers/default.yaml"), this.triggers);
         YamlDocument first = DraftDocuments.load(this.commands);
         YamlDocument second = DraftDocuments.load(this.triggers);
         DraftValidator.Context context = new DraftValidator.Context(List.of(new ConfigManager.Source("commands/default.yaml", first.getSection("commands"))),
            List.of(new ConfigManager.Source("triggers/default.yaml", second.getSection("triggers"))), ChainSettings.DEFAULTS);
         this.service = new EditorService(this.dir, () -> context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         DefinitionCatalog all = new DefinitionCatalog(context.commandSources(), context.triggerSources(), this.service.sources());
         Supplier<DefinitionCatalog> catalog = () -> all;
         this.browser = new EditorBrowser(this.service, catalog);
         this.dispatcher = new CommandDispatcher<>();
         this.dispatcher.register(LiteralArgumentBuilder.<CommandSource>literal("velocityconduit").then((this.editor = new EditorCommand(this.browser, null).withLiveFacts(LiveFacts.NONE)).build()));
         this.player = new Player();
      }

      private boolean written;

      /** As it was before the last button: the files again when one of them was written, and no drafts. */
      void before() throws Exception {
         if (this.written) {
            this.fresh();
            this.written = false;
            return;
         }
         for (var kind : com.bachcter.velocityconduit.editor.DraftTarget.Kind.values()) {
            this.service.sessions().find(new java.util.UUID(0L, 0L), kind).ifPresent(session -> this.service.sessions().discard(new java.util.UUID(0L, 0L), session));
         }
      }

      Sheet press(String command) {
         this.written |= command.matches(".* (enable|disable|confirm|restore|import|export|file|presets use) .*");
         this.player.sheet = new Sheet();
         try {
            this.dispatcher.execute(command.substring(1), this.player);
         } catch (Exception e) {
            this.player.sheet.red.append("!! ").append(e.getMessage());
         }
         return this.player.sheet;
      }

      String file(String name) throws Exception {
         Path file = this.dir.resolve(name);
         return Files.exists(file) ? Files.readString(file) : "";
      }

      /** What the editor does not know in a line that is put into the chat box, or null. */
      String unknown(String line) {
         ParseResults<CommandSource> parsed = this.dispatcher.parse(line.substring(1).stripTrailing(), this.player);
         String rest = parsed.getReader().getRemaining();
         return rest.isBlank() ? null : line + " (" + rest.strip() + ")";
      }
   }
}
