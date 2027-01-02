import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.state.Notes;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebServer;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * M13a/M13b and the shared language catalog. Pure file/classpath checks; no proxy and no network.
 *
 * <ul>
 *   <li>Languages are discovered, not listed in code: every bundled {@code lang/<code>.yml} is found, and a file in the
 *       server's {@code lang/} folder adds or overrides a language with the documented merge rules.</li>
 *   <li>Every bundled language has exactly the English keys and the same {placeholders} per key, and no value carries
 *       markup.</li>
 *   <li>Every key the Weditor uses (t()/tn()/gateT() calls, the Configs field table, index.html data-i18n attributes,
 *       the Wiki index) exists in English, and no English key is unused.</li>
 *   <li>The Wiki index is well formed, every ready Markdown page exists for every bundled language, in-Wiki links point at
 *       known pages, and pages carry no raw active markup.</li>
 *   <li>WebServer serves only the allow-listed language/Wiki shapes, and the build packages them.</li>
 * </ul>
 */
public final class M13I18nWikiCheck {
   private static int passed;
   private static int failed;

   private static final Path WEB = Path.of("src/main/resources/web");
   private static final Path WIKI = Path.of("docs/wiki");
   private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)(?::[^{}|]*\\|[^{}]*)?\\}");
   private static final Pattern PAGE_ID = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+){0,7}");

   public static void main(String[] args) throws Exception {
      section("languages: bundled languages are discovered and compatible with English", M13I18nWikiCheck::bundledParity);
      section("languages: a file in the server's lang/ folder adds or overrides a language", M13I18nWikiCheck::serverFolder);
      section("registry: event, condition, action and field text is translatable by id-derived keys", M13I18nWikiCheck::registryText);
      section("i18n: every used key exists and no key is unused", M13I18nWikiCheck::keyCoverage);
      section("i18n: the language list comes from the server, with fallback", M13I18nWikiCheck::selectorAndFallback);
      section("chat: the chat editor and console speak the reader's language", M13I18nWikiCheck::chatLanguage);
      section("chat: no chat or console sentence is hard-coded", M13I18nWikiCheck::noHardCodedChatText);
      section("config: language.default and language.follow-client", M13I18nWikiCheck::languageSettings);
      section("core: problems, editor refusals and web API errors carry message keys", M13I18nWikiCheck::coreMessages);
      section("web: Weditor's screens hold no hard-coded sentence", M13I18nWikiCheck::noHardCodedWebText);
      section("rest: previews, logs, failure reasons and loader warnings are translatable", M13I18nWikiCheck::restTranslated);
      section("wiki: index and pages are complete, local and inert", M13I18nWikiCheck::wikiContent);
      section("web: only allow-listed language and Wiki paths are served", M13I18nWikiCheck::staticRoutes);
      section("build: language files and Wiki pages are packaged", M13I18nWikiCheck::packaged);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void bundledParity() {
      LanguageCatalog catalog = LanguageCatalog.bundled();
      Set<String> codes = catalog.languages().stream().map(LanguageCatalog.Language::code).collect(Collectors.toCollection(LinkedHashSet::new));
      check(codes.contains("en") && codes.contains("vi"), "the bundled languages are found by listing lang/ " + codes);
      check(catalog.languages().get(0).code().equals("en"), "English is listed first");
      Map<String, String> en = catalog.language("en").orElseThrow().messages();
      check(en.size() > 100, "the English catalog loads (" + en.size() + " messages)");
      for (LanguageCatalog.Language language : catalog.languages()) {
         String code = language.code();
         check(!language.name().equals(code) && language.bundled(), code + ": names itself (" + language.name() + ")");
         Set<String> missing = new TreeSet<>(en.keySet());
         missing.removeAll(language.messages().keySet());
         Set<String> extra = new TreeSet<>(language.messages().keySet());
         extra.removeAll(en.keySet());
         check(missing.isEmpty(), code + ": no message is missing" + (missing.isEmpty() ? "" : " " + missing));
         check(extra.isEmpty(), code + ": no key is unknown to English" + (extra.isEmpty() ? "" : " " + extra));
         Set<String> mismatched = new TreeSet<>();
         Set<String> markup = new TreeSet<>();
         Set<String> blank = new TreeSet<>();
         for (Map.Entry<String, String> entry : language.messages().entrySet()) {
            String english = en.get(entry.getKey());
            if (english != null && !placeholders(english).equals(placeholders(entry.getValue()))) {
               mismatched.add(entry.getKey());
            }

            // M38b: what a preset says to players is MiniMessage, as in any definition: its suggested answers and its texts (t1, t2…).
            // M41: so is what an example of the animation creator says, and a new line of it
            boolean forPlayers = entry.getKey().matches("preset\\.[a-z0-9-]+\\.([a-z0-9_]+\\.default|t\\d+)|animation\\.(fresh\\.[a-z]+|[a-z]+\\.(t\\d+|end))");
            if (!forPlayers && Pattern.compile("<[A-Za-z/!]").matcher(entry.getValue()).find()) {
               markup.add(entry.getKey());
            }

            if (entry.getValue().isBlank()) {
               blank.add(entry.getKey());
            }
         }

         check(mismatched.isEmpty(), code + ": every message uses the same {placeholders} as English" + (mismatched.isEmpty() ? "" : " " + mismatched));
         check(markup.isEmpty(), code + ": no message contains HTML-like markup" + (markup.isEmpty() ? "" : " " + markup));
         check(blank.isEmpty(), code + ": no message is blank" + (blank.isEmpty() ? "" : " " + blank));
      }

      check("Commands".equals(catalog.message("de", "nav.commands").orElse(null)), "an unknown language falls back to English");
      check(catalog.resolve("vi-VN").equals("vi") && catalog.resolve("VI_vn").equals("vi") && catalog.resolve("fr").equals("en"),
         "a regional or unknown request resolves to the base language or English");
   }

   /**
    * Step 3: registry display text is translatable without being copied into en.yml. Its keys derive from the ids,
    * its English stays in the registrations, and the English catalog is completed from them.
    */
   private static void registryText() throws Exception {
      Map<String, String> defaults = com.bachcter.velocityconduit.i18n.RegistryText.defaults(com.bachcter.velocityconduit.registry.RegistrySet.builtIns().build());
      LanguageCatalog catalog = LanguageCatalog.bundled();
      Map<String, String> en = catalog.language("en").orElseThrow().messages();
      check(defaults.size() > 100, "every registry text gets a key (" + defaults.size() + ")");
      check(defaults.keySet().stream().allMatch(key -> key.startsWith("registry.") && en.containsKey(key) && en.get(key).equals(defaults.get(key))),
         "the English catalog holds each registry text under its key");
      check(defaults.containsKey("registry.event.join.label") && defaults.containsKey("registry.condition.server.negLabel")
            && defaults.containsKey("registry.action.sound.volume.help") && defaults.containsKey("registry.slot.trigger_on_failure.label")
            && defaults.containsKey("registry.triggerField.cooldown.label") && defaults.containsKey("registry.triggerGroup.timing.label")
            && defaults.containsKey("registry.commandField.permission.help"),
         "events, conditions, actions, action lists, trigger settings and command fields are covered");
      String bundledEn = read(Path.of("src/main/resources/lang/en.yml"));
      check(!bundledEn.contains("\nregistry:"), "en.yml does not copy registry text: it comes from the registrations");

      // The same English text under several keys must translate the same way, because the interfaces find the key by text.
      for (LanguageCatalog.Language language : catalog.languages()) {
         Map<String, String> seen = new java.util.HashMap<>();
         Set<String> conflicts = new TreeSet<>();
         defaults.forEach((key, english) -> {
            String translated = language.messages().getOrDefault(key, english);
            String previous = seen.putIfAbsent(english, translated);
            if (previous != null && !previous.equals(translated)) {
               conflicts.add(english);
            }
         });
         check(conflicts.isEmpty(), language.code() + ": identical registry texts translate identically" + (conflicts.isEmpty() ? "" : " " + conflicts));
      }

      check("Người chơi vào mạng".equals(catalog.message("vi", "registry.event.join.label").orElse(null)), "Vietnamese translates registry text by key");
      check(catalog.registryKey("A player joins").orElse("").equals("registry.event.join.label")
            && catalog.registryKey("not registry text").isEmpty(), "the key of a registry text is found from its English");
      com.bachcter.velocityconduit.i18n.Messages.install(LanguageCatalog::bundled, () -> new com.bachcter.velocityconduit.i18n.Messages.Settings("vi", true));
      try {
         com.velocitypowered.api.command.CommandSource console = (com.velocitypowered.api.command.CommandSource) java.lang.reflect.Proxy.newProxyInstance(
            M13I18nWikiCheck.class.getClassLoader(), new Class<?>[] {com.velocitypowered.api.command.CommandSource.class}, (proxy, method, args) -> null);
         check("quyền người chơi cần để chạy lệnh".equals(com.bachcter.velocityconduit.i18n.Messages.text(console, "permission a player needs to run the command"))
               && "some custom help".equals(com.bachcter.velocityconduit.i18n.Messages.text(console, "some custom help")),
            "chat shows registry text in the reader's language and other text unchanged");
      } finally {
         com.bachcter.velocityconduit.i18n.Messages.install(null, null);
      }

      // A new registration needs no language edit: its text is picked up and shows in English until translated.
      var extended = com.bachcter.velocityconduit.registry.RegistrySet.builtIns()
         .slot(new com.bachcter.velocityconduit.actions.ActionSlotRegistry.Slot("trigger_on_timeout", com.bachcter.velocityconduit.actions.ActionSlotRegistry.Owner.TRIGGER,
            "on_timeout", false, true, false, List.of(), List.of(), "On timeout", "runs when the trigger times out"))
         .build();
      Map<String, String> more = com.bachcter.velocityconduit.i18n.RegistryText.defaults(extended);
      check("On timeout".equals(more.get("registry.slot.trigger_on_timeout.label")), "a newly registered entry gets its key from its id");

      // The Node tools (dev mock, harnesses) mirror the generated English in a fixture; keep it in sync.
      Path fixture = Path.of("tools/check/fixtures/registry-en.json");
      String expected = new com.google.gson.GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create().toJson(defaults) + "\n";
      boolean same = Files.isRegularFile(fixture) && read(fixture).equals(expected);
      if (!same && "1".equals(System.getenv("VC_UPDATE_FIXTURES"))) {
         Files.writeString(fixture, expected, StandardCharsets.UTF_8);
         same = true;
      }

      check(same, "tools/check/fixtures/registry-en.json matches the registries (rerun with VC_UPDATE_FIXTURES=1 to refresh it)");
   }

   private static void serverFolder() throws Exception {
      Path dir = Files.createTempDirectory("vc-lang");
      try {
         // A new language: only two messages translated, one with broken placeholders, one misspelled key.
         Files.writeString(dir.resolve("de.yml"), String.join("\n",
            "meta:",
            "  name: \"Deutsch\"",
            "nav:",
            "  commands: \"Befehle\"",
            "configs:",
            "  default: \"Standard: {wert}\"",
            "  titel: \"Konfiguration\"",
            ""), StandardCharsets.UTF_8);
         // An override of a bundled language: only the keys it contains change.
         Files.writeString(dir.resolve("vi.yml"), "nav:\n  commands: \"Câu lệnh\"\n", StandardCharsets.UTF_8);
         Files.writeString(dir.resolve("broken.yml"), "nav: [\n", StandardCharsets.UTF_8);
         Files.writeString(dir.resolve("fr.yml"), "nav:\n  commands: [\n", StandardCharsets.UTF_8);
         Files.writeString(dir.resolve("Readme.txt"), "not a language", StandardCharsets.UTF_8);
         Files.writeString(dir.resolve("es.yaml"), "nav:\n  commands: \"Comandos\"\n", StandardCharsets.UTF_8);
         Files.createDirectories(dir.resolve("wiki/de"));
         Files.writeString(dir.resolve("wiki/de/overview.md"), "# Überblick\n", StandardCharsets.UTF_8);

         Problems problems = new Problems();
         LanguageCatalog catalog = LanguageCatalog.load(dir, problems);
         List<String> codes = catalog.languages().stream().map(LanguageCatalog.Language::code).toList();
         check(codes.contains("de") && !codes.contains("broken") && !codes.contains("fr") && !codes.contains("es"),
            "a valid <code>.yml adds a language; a broken file or a wrong file name does not " + codes);
         check(problems.errors() == 0 && problems.warnings() >= 4, "problems in language files are warnings, never errors (" + problems.warnings() + ")");
         LanguageCatalog.Language de = catalog.language("de").orElseThrow();
         check("Deutsch".equals(de.name()) && !de.bundled() && de.customized(), "the new language is named by its own meta.name");
         check("Befehle".equals(catalog.message("de", "nav.commands").orElse(null)), "its translated messages are used");
         check("Default: {value}".equals(catalog.message("de", "configs.default").orElse(null)),
            "a message whose {placeholders} differ from English is ignored and English is used");
         check(!de.messages().containsKey("configs.titel"), "a key English does not know is ignored");
         check("Refresh".equals(catalog.message("de", "configs.refresh").orElse(null)), "an untranslated message falls back to English");
         check("Câu lệnh".equals(catalog.message("vi", "nav.commands").orElse(null))
               && "Trigger".equals(catalog.message("vi", "nav.triggers").orElse(null))
               && catalog.language("vi").orElseThrow().customized(),
            "an override of a bundled language changes only the keys it contains");
         String index = new String(WebServer.languagePayload(catalog, "/i18n/index.json"), StandardCharsets.UTF_8);
         check(index.contains("\"code\":\"de\"") && index.contains("\"name\":\"Deutsch\""), "the page's language list includes the added language");
         byte[] dePayload = WebServer.languagePayload(catalog, "/i18n/de.json");
         check(dePayload != null && new String(dePayload, StandardCharsets.UTF_8).contains("Befehle"), "the added language's messages are served");
         check("# Überblick\n".equals(new String(WebServer.languagePayload(catalog, "/wiki/de/overview.md"), StandardCharsets.UTF_8)),
            "a Wiki page in lang/wiki/<code>/ is served");
         check(WebServer.languagePayload(catalog, "/wiki/de/editor.md") == null, "a page the server does not have falls through to the bundled one");
         check(catalog.serverWikiPage("de", "../de") .isEmpty() && catalog.serverWikiPage("../x", "overview").isEmpty(),
            "Wiki page lookups cannot leave the language folder");
      } finally {
         try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         }
      }

      // The bundled languages are installed as real <code>.yml files that upgrade safely.
      Path data = Files.createTempDirectory("vc-lang-templates");
      Path templates = Files.createDirectories(data.resolve("lang"));
      try {
         Problems exported = new Problems();
         LanguageCatalog.installBundled(templates, exported);
         Path enFile = templates.resolve("en.yml");
         byte[] bundledEn = LanguageCatalog.class.getResourceAsStream("/lang/en.yml").readAllBytes();
         check(Files.isRegularFile(enFile) && Files.isRegularFile(templates.resolve("vi.yml")) && exported.warnings() == 0,
            "every bundled language is written as a real <code>.yml");
         check(java.util.Arrays.equals(Files.readAllBytes(enFile), bundledEn), "the installed file is a copy of the bundled text");
         Problems loaded = new Problems();
         LanguageCatalog fromInstalled = LanguageCatalog.load(templates, loaded);
         check(fromInstalled.languages().size() == LanguageCatalog.bundled().languages().size() && loaded.warnings() == 0
               && fromInstalled.languages().stream().noneMatch(LanguageCatalog.Language::customized),
            "an installed, unedited file is not an override");
         // An unedited file that an older version installed is replaced; an edited one is kept and the new text offered beside it.
         Files.writeString(templates.resolve(".bundled-hashes"), "en=" + "0".repeat(64) + "\n", StandardCharsets.UTF_8);
         Files.writeString(enFile, "meta:\n  name: \"Mine\"\n", StandardCharsets.UTF_8);
         LanguageCatalog.installBundled(templates, new Problems());
         check("meta:\n  name: \"Mine\"\n".equals(Files.readString(enFile, StandardCharsets.UTF_8)), "an edited language file is never overwritten");
         check(java.util.Arrays.equals(Files.readAllBytes(templates.resolve("en.yml.new")), bundledEn), "the new bundled text is offered as <code>.yml.new");
         Files.writeString(templates.resolve("en.yml.example"), "old", StandardCharsets.UTF_8);
         LanguageCatalog.installBundled(templates, new Problems());
         check(!Files.exists(templates.resolve("en.yml.example")), "an obsolete .example copy is removed");
         Files.write(enFile, bundledEn);
         LanguageCatalog.installBundled(templates, new Problems());
         check(!Files.exists(templates.resolve("en.yml.new")), "the offer disappears once the file matches the bundled text");
         Files.writeString(enFile, "stale", StandardCharsets.UTF_8);
         Files.writeString(templates.resolve(".bundled-hashes"), "en=" + java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest("stale".getBytes(StandardCharsets.UTF_8))) + "\n", StandardCharsets.UTF_8);
         LanguageCatalog.installBundled(templates, new Problems());
         check(java.util.Arrays.equals(Files.readAllBytes(enFile), bundledEn), "a file an older version installed and nobody edited is refreshed");
         check(!Files.exists(templates.resolve(".bundled-hashes")), "the hidden file older versions kept the hashes in is gone");
         Notes notes = Notes.of(data);
         check(notes.names("installed-languages/").size() == LanguageCatalog.bundled().languages().size(), "what is installed is noted for every language");
         Files.writeString(enFile, "the text of some version", StandardCharsets.UTF_8);
         notes.write("installed-languages/en", java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(enFile))));
         LanguageCatalog.installBundled(templates, new Problems());
         check(java.util.Arrays.equals(Files.readAllBytes(enFile), bundledEn) && !Files.exists(templates.resolve("en.yml.new")), "from the note as well, an unedited file is refreshed");
         Files.writeString(enFile, "edited since", StandardCharsets.UTF_8);
         LanguageCatalog.installBundled(templates, new Problems());
         check("edited since".equals(Files.readString(enFile, StandardCharsets.UTF_8)) && notes.read("installed-languages/en") == null, "an edited one is kept, and no longer noted as installed");
      } finally {
         try (var walk = Files.walk(data)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         }
      }

      Problems none = new Problems();
      LanguageCatalog missingFolder = LanguageCatalog.load(Path.of("does-not-exist-" + System.nanoTime()), none);
      check(missingFolder.languages().size() == LanguageCatalog.bundled().languages().size() && none.warnings() == 0,
         "a missing lang/ folder is fine: the bundled languages are used");
   }

   private static void keyCoverage() throws Exception {
      Map<String, String> en = LanguageCatalog.bundled().language("en").orElseThrow().messages();
      String app = WebSources.app(); // M22: every web/js file in load order
      String html = read(WEB.resolve("index.html"));
      Set<String> used = new LinkedHashSet<>();
      Set<String> missing = new TreeSet<>();
      used.add("meta.name");

      Matcher calls = Pattern.compile("\\b(?:t|gateT)\\(\"([A-Za-z0-9_.]+)\"").matcher(app);
      while (calls.find()) {
         // A prefix such as t("wiki.page." + id + ".title") is a dynamic key; the Wiki index below covers it.
         if (!calls.group(1).endsWith(".")) {
            used.add(calls.group(1));
         }
      }

      Matcher plurals = Pattern.compile("\\btn\\(\"([A-Za-z0-9_.]+)\"").matcher(app);
      while (plurals.find()) {
         String base = plurals.group(1);
         if (!en.containsKey(base + ".other")) {
            missing.add(base + ".other");
         }

         en.keySet().stream().filter(key -> key.startsWith(base + ".")).forEach(used::add);
      }

      // Step 5: Weditor also names keys as plain strings (stage kickers, area names, t(cond ? "a" : "b")).
      Matcher uiLiteral = Pattern.compile("\"(ui\\.[A-Za-z0-9_.]+[A-Za-z0-9_])\"").matcher(app);
      while (uiLiteral.find()) {
         String key = uiLiteral.group(1);
         if (Set.of("ui.button.click", "ui.toast.challenge_complete").contains(key)) {
            continue; // sounds of the game
         }

         if (en.containsKey(key + ".other")) {
            en.keySet().stream().filter(other -> other.startsWith(key + ".")).forEach(used::add);
         } else {
            used.add(key);
         }
      }

      // M17c: the reference pages name their message keys as plain strings in one table (REFERENCE_TEXT).
      Matcher reference = Pattern.compile("\"(wiki\\.(?:ref|page)\\.[A-Za-z0-9_.-]+[A-Za-z0-9_])\"").matcher(app);
      while (reference.find()) {
         used.add(reference.group(1));
      }

      // The Configs field table and web-field list name their label/help keys as plain strings.
      Matcher table = Pattern.compile("\"(configs\\.(?:field|web)\\.[A-Za-z0-9_]+)\"").matcher(app);
      while (table.find()) {
         used.add(table.group(1));
      }

      Matcher text = Pattern.compile("data-i18n=\"([A-Za-z0-9_.]+)\"").matcher(html);
      while (text.find()) {
         used.add(text.group(1));
      }

      Matcher attrs = Pattern.compile("data-i18n-attr=\"([^\"]+)\"").matcher(html);
      while (attrs.find()) {
         for (String pair : attrs.group(1).split(";")) {
            int colon = pair.indexOf(':');
            if (colon > 0) {
               used.add(pair.substring(colon + 1).trim());
            }
         }
      }

      // The Wiki index names its groups and pages; their titles are messages.
      JsonObject index = JsonParser.parseString(read(WIKI.resolve("index.json"))).getAsJsonObject();
      for (JsonElement group : index.getAsJsonArray("groups")) {
         used.add("wiki.group." + group.getAsJsonObject().get("id").getAsString());
      }

      for (JsonElement page : index.getAsJsonArray("pages")) {
         String id = page.getAsJsonObject().get("id").getAsString();
         used.add("wiki.page." + id + ".title");
         used.add("wiki.page." + id + ".summary");
      }

      // Chat and console text: every message key named in the plugin's Java code (tr/Messages.tr/Messages.server calls,
      // ternaries and usage constants all name the key as a "chat." literal).
      int javaKeys = 0;
      try (var files = Files.walk(Path.of("src/main/java"))) {
         for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
            Matcher literal = Pattern.compile("\"((?:chat|diag|log|preview|runtime|help\\.api)\\.[A-Za-z0-9_.]+[A-Za-z0-9_])\"").matcher(read(file));
            while (literal.find()) {
               used.add(literal.group(1));
               javaKeys++;
            }
         }
      }

      // M38b: the preset command names its texts through its own tr(source, "<rest>"), "chat.editor.presets." + the rest
      String presetCommand = read(Path.of("src/main/java/com/bachcter/velocityconduit/commands/PresetRoutes.java"));
      Matcher presetText = Pattern.compile("(?<![.\\w])tr\\(source, \"([A-Za-z0-9]+)\"").matcher(presetCommand);
      while (presetText.find()) {
         used.add("chat.editor.presets." + presetText.group(1));
      }
      // ... and asks for a value as the save dialog does, "ui.presets.ask." + the kind of value that can become a question
      for (String type : List.of("server", "duration", "permission", "text", "time")) {
         used.add("ui.presets.ask." + type);
      }

      check(javaKeys > 250, "the chat and console code names its text by key (" + javaKeys + " references)");
      for (String key : used) {
         if (!en.containsKey(key)) {
            missing.add(key);
         }
      }

      // Registry text keys are generated from the registrations themselves (see registryText()).
      used.addAll(LanguageCatalog.registryDefaults().keySet());
      // The preview and dry-run state words are named as "preview.state." + the state's name.
      en.keySet().stream().filter(key -> key.startsWith("preview.state.")).forEach(used::add);
      // M34a: /vc help names each subcommand by "chat.root.help.desc." + its name; the log names an integration state by "log.integration.state." + it
      en.keySet().stream().filter(key -> key.startsWith("chat.root.help.desc.") || key.startsWith("log.integration.state.")).forEach(used::add);
      // M44b: the pages in chat name a field by "chat.page.field." + its key where they have a shorter word for it, a day and the answer to a resource pack
      en.keySet().stream().filter(key -> key.startsWith("chat.page.field.") || key.startsWith("chat.page.day.") || key.startsWith("chat.page.one.") || key.startsWith("chat.page.pack.")
         || key.startsWith("chat.page.piece.") || key.startsWith("chat.window.unit.") || key.startsWith("chat.window.step.") || key.startsWith("chat.chest.")).forEach(used::add);
      // M31: the facts a dry run names are "preview.fact." + the fact's name: one for every fact a condition reads
      List<String> factsWithoutText = new java.util.ArrayList<>();
      for (com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact fact : com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.values()) {
         if (fact == com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.NONE) {
            continue;
         }
         String key = "preview.fact." + fact.name();
         used.add(key);
         if (!en.containsKey(key)) {
            factsWithoutText.add(key);
         }
      }
      check(factsWithoutText.isEmpty(), "every condition fact has a name for the dry run" + (factsWithoutText.isEmpty() ? "" : " " + factsWithoutText));
      // M36e: Weditor's list names a type in a word or two, "ui.typeName." + its id: one for every built-in type and event
      List<String> typesWithoutName = new java.util.ArrayList<>();
      List<String> typeIds = new java.util.ArrayList<>(com.bachcter.velocityconduit.types.CommandTypeRegistry.builtIn().ids());
      typeIds.addAll(com.bachcter.velocityconduit.triggers.TriggerEventRegistry.builtIn().ids());
      for (String id : typeIds) {
         String key = "ui.typeName." + id;
         used.add(key);
         if (!en.containsKey(key)) {
            typesWithoutName.add(key);
         }
      }
      check(typesWithoutName.isEmpty(), "every command type and event has a short name for the list" + (typesWithoutName.isEmpty() ? "" : " " + typesWithoutName));
      // M36e: its forms name a field by "ui.fieldName." + its key (dashes as underscores): one for every field of a command,
      // an action and a console step, and for the settings of a trigger that are named away from their own form
      List<String> fieldKeys = new java.util.ArrayList<>(List.of("type", "command", "aliases", "permission", "cooldown", "enabled", "subcommands", "delay",
         "usages", "refused", "missing", "confirm", "warmup",
         "on", "scope", "on_failure", "on_error"));
      fieldKeys.addAll(com.bachcter.velocityconduit.editor.StepLists.FIELDS);
      var commandTypes = com.bachcter.velocityconduit.types.CommandTypeRegistry.builtIn();
      commandTypes.ids().forEach(id -> commandTypes.find(id).fields().forEach(field -> fieldKeys.add(field.key())));
      var actionTypes = com.bachcter.velocityconduit.actions.ActionTypeRegistry.builtIn();
      for (var scope : com.bachcter.velocityconduit.actions.ActionTypeRegistry.Scope.values()) {
         actionTypes.types(scope).forEach(id -> actionTypes.find(id).fields().forEach(field -> fieldKeys.add(field.key())));
      }
      Set<String> namesOfFields = fieldKeys.stream().map(key -> "ui.fieldName." + key.replace('-', '_')).collect(Collectors.toCollection(TreeSet::new));
      used.addAll(namesOfFields);
      namesOfFields.removeAll(en.keySet());
      check(namesOfFields.isEmpty(), "every field of a form has a name in words" + (namesOfFields.isEmpty() ? "" : " " + namesOfFields));
      // ... and says what a [name:type] of a command takes by "ui.paramType." + the type
      Set<String> parameterTypes = com.bachcter.velocityconduit.types.CommandParameter.TYPES.stream().map(id -> "ui.paramType." + id).collect(Collectors.toCollection(TreeSet::new));
      used.addAll(parameterTypes);
      parameterTypes.removeAll(en.keySet());
      check(parameterTypes.isEmpty(), "every parameter type of a command is said in words" + (parameterTypes.isEmpty() ? "" : " " + parameterTypes));
      // M40d: ... and says when an optional part is wanted by "ui.optionWhy." + its key; M40SimpleCheck knows which parts there are
      en.keySet().stream().filter(key -> key.startsWith("ui.optionWhy.")).forEach(used::add);
      // M43c: ... and the search for an action by "ui.pick.find." + the type and "ui.pick.group." + the group, and for whom by "ui.whom."; the same check knows them
      en.keySet().stream().filter(key -> key.startsWith("ui.pick.find.") || key.startsWith("ui.pick.group.") || key.startsWith("ui.whom.")).forEach(used::add);
      // M44d: ... and how far back is looked by "ui.span." and "ui.span.in." + the time (plenty.js)
      List.of("24h", "7d", "30d").forEach(id -> used.addAll(List.of("ui.span." + id, "ui.span.in." + id)));
      // ... an event or a condition by further words: "ui.pick.findEvent." and "ui.pick.findCondition." + its id, for those that are there
      com.bachcter.velocityconduit.triggers.TriggerEventRegistry.builtIn().ids().forEach(id -> used.add("ui.pick.findEvent." + id));
      com.bachcter.velocityconduit.triggers.ConditionParser.NAMES.forEach(id -> used.add("ui.pick.findCondition." + id));
      // M40c: ... and names a colour by "ui.text.colours." + its tag
      Set<String> colours = net.kyori.adventure.text.format.NamedTextColor.NAMES.keys().stream().map(id -> "ui.text.colours." + id).collect(Collectors.toCollection(TreeSet::new));
      used.addAll(colours);
      colours.removeAll(en.keySet());
      check(colours.isEmpty(), "every colour of the text tools has a name in words" + (colours.isEmpty() ? "" : " " + colours));
      // M41: the animation creator names its examples by "animation.<id>." and some things by a prefix + their id;
      // animation-runtime.cjs knows which ones there have to be
      Set<String> examples = new TreeSet<>(List.of("fresh"));
      Matcher example = Pattern.compile("(?m)^      ([a-z]+): \\[").matcher(read(WEB.resolve("js/animation-examples.js")));
      while (example.find()) {
         examples.add(example.group(1));
      }
      Matcher family = Pattern.compile("\\bt\\(\"((?:animation\\.group|ui\\.(?:animation|screen|text|menu\\.(?:title|part|range|line|example)))\\.[A-Za-z.]*)\" \\+").matcher(app);
      Set<String> families = new TreeSet<>();
      while (family.find()) {
         families.add(family.group(1));
      }
      en.keySet().stream().filter(key -> families.stream().anyMatch(key::startsWith) || key.startsWith("animation.") && examples.contains(key.split("\\.")[1])).forEach(used::add);
      // M38b: a bundled preset's words are "preset.<id>." + where they stand; each must be the English of its file, so a text that
      // the file no longer holds is found here
      used.addAll(presetTexts(en));
      Set<String> unused = new TreeSet<>(en.keySet());
      unused.removeAll(used);
      check(used.size() > 50, "the Weditor uses translation keys (" + used.size() + ")");
      check(missing.isEmpty(), "every used key exists in English" + (missing.isEmpty() ? "" : " " + missing));
      check(unused.isEmpty(), "no English key is unused" + (unused.isEmpty() ? "" : " " + unused));
   }

   /** The {@code preset.} keys whose English is what the bundled preset files say in that place. */
   private static Set<String> presetTexts(Map<String, String> en) throws Exception {
      Path folder = Path.of("src/main/resources/presets");
      Set<String> keys = new TreeSet<>();
      Map<String, Object> groups = yaml(folder.resolve("index.yml"));
      for (Map.Entry<String, Object> group : groups.entrySet()) {
         keys.add("preset.group." + group.getKey());
         for (Object id : (List<?>) group.getValue()) {
            Map<String, Object> file = yaml(folder.resolve(id + ".yml"));
            Map<?, ?> header = (Map<?, ?>) file.get("preset");
            Map<String, Object> said = new java.util.HashMap<>();
            said.put("name", header.get("name"));
            said.put("description", header.get("description"));
            if (header.get("inputs") instanceof Map<?, ?> inputs) {
               inputs.forEach((input, raw) -> {
                  Map<?, ?> row = (Map<?, ?>) raw;
                  for (String key : List.of("label", "help", "default")) {
                     said.put(input + "." + key, row.get(key));
                  }
                  if (row.get("options") instanceof Map<?, ?> options) {
                     options.forEach((value, words) -> said.put(input + "." + value, words));
                  }
               });
            }
            String start = "preset." + id + ".";
            said.forEach((key, words) -> {
               if (words != null && String.valueOf(words).equals(en.get(start + key))) {
                  keys.add(start + key);
               }
            });
            Set<String> texts = new java.util.HashSet<>();
            texts(file.get("commands"), texts);
            texts(file.get("triggers"), texts);
            for (int n = 1; en.containsKey(start + "t" + n); n++) {
               if (texts.contains(en.get(start + "t" + n))) {
                  keys.add(start + "t" + n);
               }
            }
         }
      }
      return keys;
   }

   @SuppressWarnings("unchecked") // the root of these files is a mapping
   private static Map<String, Object> yaml(Path file) throws Exception {
      var settings = dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.LoadSettings.builder().build();
      return (Map<String, Object>) new dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.Load(settings).loadFromString(read(file));
   }

   private static void texts(Object value, Set<String> out) {
      if (value instanceof Map<?, ?> nested) {
         nested.values().forEach(item -> texts(item, out));
      } else if (value instanceof List<?> list) {
         list.forEach(item -> texts(item, out));
      } else if (value instanceof String text) {
         out.add(text);
      }
   }

   /** Step 6: what step 4 left in English renders in another language and keeps its English exactly. */
   private static void restTranslated() throws Exception {
      com.bachcter.velocityconduit.i18n.Text events = com.bachcter.velocityconduit.i18n.Text.of("preview.flow.events", "list", "join");
      var flowLine = new com.bachcter.velocityconduit.editor.FlowPreview.Line(1, events, com.bachcter.velocityconduit.editor.FlowPreview.Result.UNKNOWN);
      check(flowLine.render().equals("  [UNKNOWN] events: join"), "a flow line keeps its English");
      check(flowLine.render("vi").equals("  [CHƯA RÕ] sự kiện: join"), "a flow line renders in Vietnamese, its state word included");

      var dryLine = new com.bachcter.velocityconduit.editor.DryRun.Line(0, com.bachcter.velocityconduit.editor.DryRun.State.WOULD_EXECUTE,
         com.bachcter.velocityconduit.i18n.Text.of("preview.dry.limits", "list", com.bachcter.velocityconduit.i18n.Text.join(", ",
            List.of("cooldown 5s", com.bachcter.velocityconduit.i18n.Text.of("preview.dry.maxTimesOnce")))));
      check(dryLine.text().equals("limits: cooldown 5s, max_times 1 (once) (not evaluated: the dry run reads no state)"),
         "a dry-run line keeps its English, a joined list included");
      check(dryLine.render("vi").contains("max_times 1 (một lần)") && dryLine.render("vi").startsWith("[SẼ CHẠY] giới hạn:"),
         "a dry-run line renders in Vietnamese, the parts of a joined list too");

      var diff = new com.bachcter.velocityconduit.editor.DraftDiff.Diff(List.of(new com.bachcter.velocityconduit.editor.DraftDiff.Change(
         com.bachcter.velocityconduit.editor.DraftDiff.Kind.REMOVED, "greet.actions[0]",
         com.bachcter.velocityconduit.i18n.Text.of("preview.diff.fields", "count", 2), com.bachcter.velocityconduit.i18n.Text.raw(""))));
      check(com.bachcter.velocityconduit.editor.DraftDiff.render(diff, 10).get(0).equals("- greet.actions[0] (was {2 fields})"),
         "a diff line keeps its English");
      check(com.bachcter.velocityconduit.editor.DraftDiff.texts(diff, 10).get(0).render("vi").equals("- greet.actions[0] (trước đây {2 trường})"),
         "a diff line renders in Vietnamese");

      var outcome = com.bachcter.velocityconduit.actions.ActionOutcome.failure(
         com.bachcter.velocityconduit.i18n.Text.of("runtime.commandFailed", "command", "/lobby"));
      check(outcome.message().equals("The command '/lobby' of a trigger failed"), "a failure reason keeps its English message");
      check(outcome.text().render("vi").equals("Lệnh '/lobby' của một trigger bị lỗi"), "%failure_reason% can be shown in Vietnamese");

      check(com.bachcter.velocityconduit.i18n.Messages.format("en", "log.startup.ready").equals("VelocityConduit is ready")
         && com.bachcter.velocityconduit.i18n.Messages.format("vi", "log.startup.ready").equals("VelocityConduit đã sẵn sàng"),
         "a server log line has English and Vietnamese text");

      Path folder = Files.createTempDirectory("vc-lang-rest");
      Files.writeString(folder.resolve("de.yml"), "meta:\n  name: \"Deutsch\"\nnot:\n  akey: \"x\"\nchat:\n  root:\n    version: \"Version\"\n");
      Files.writeString(folder.resolve("Bad.yml"), "meta:\n  name: \"x\"\n");
      Problems problems = new Problems();
      LanguageCatalog.load(folder, problems);
      check(problems.entries().size() >= 3, "the loader reports the bad file name, the unknown key and the placeholder mismatch");
      boolean same = true;
      boolean translated = true;
      for (Problems.Entry entry : problems.entries()) {
         same &= entry.text() != null && entry.message().equals(entry.text().english());
         translated &= entry.text() != null && !entry.text().render("vi").equals(entry.message());
      }
      check(same, "every loader warning keeps the English it was written with, equal to its key's English");
      check(translated, "every loader warning renders in Vietnamese");
   }

   /**
    * Step 2 guard: chat and console text is never written into the Java code again. A Component.text or error text
    * built from a literal sentence fails; names, YAML keys and key=value status fields are allowed.
    */
   private static void noHardCodedChatText() throws Exception {
      Set<String> allowed = Set.of("VelocityConduit", "VelocityConduit Fork", "Modrinth", "  conditions: ", "  proxy_conditions: ",
         "  bind=", "  url=", "  sessions=", "  listener=", "  relay=", "  mode=", "on: ");
      Pattern text = Pattern.compile("(?:Component\\.text|this\\.error\\(\\w+(?:\\.getSource\\(\\))?,)\\s*\\(?\\s*\"([^\"]*)\"");
      Set<String> offenders = new TreeSet<>();
      try (var files = Files.walk(Path.of("src/main/java"))) {
         for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
            String[] lines = read(file).split("\n");
            for (int i = 0; i < lines.length; i++) {
               Matcher matcher = text.matcher(lines[i]);
               while (matcher.find()) {
                  String literal = matcher.group(1);
                  if (Pattern.compile("[A-Za-z]{3,}").matcher(literal).find() && !allowed.contains(literal)) {
                     offenders.add(file.getFileName() + ":" + (i + 1) + " \"" + literal + "\"");
                  }
               }
            }
         }
      }

      check(offenders.isEmpty(), "no chat or console sentence is hard-coded in Java" + (offenders.isEmpty() ? "" : " " + offenders));

      // Step 4: core messages (problems, editor refusals, web API errors) are keys too. LanguageCatalog's own warnings
      // stay plain English on purpose: they are produced while the catalog itself is loading.
      Pattern core = Pattern.compile("(?:problems\\.(?:error|warn)\\([^,]+,|new (?:EditorBrowser\\.)?EditorOperationException\\(|new (?:EditorService\\.)?EditorPermissionException\\(|new ConfigConflictException\\(|new Failure\\(|this\\.error\\(exchange, \\d+,)\\s*\"([^\"]*)\"");
      Set<String> coreOffenders = new TreeSet<>();
      try (var files = Files.walk(Path.of("src/main/java"))) {
         for (Path file : files.filter(path -> path.toString().endsWith(".java") && !path.endsWith("LanguageCatalog.java")).toList()) {
            String[] lines = read(file).split("\n");
            for (int i = 0; i < lines.length; i++) {
               Matcher matcher = core.matcher(lines[i]);
               while (matcher.find()) {
                  if (Pattern.compile("[A-Za-z]{3,}").matcher(matcher.group(1)).find()) {
                     coreOffenders.add(file.getFileName() + ":" + (i + 1) + " \"" + matcher.group(1) + "\"");
                  }
               }
            }
         }
      }

      check(coreOffenders.isEmpty(), "no problem, editor refusal or web API error is a hard-coded sentence" + (coreOffenders.isEmpty() ? "" : " " + coreOffenders));
      String messages = read(Path.of("src/main/java/com/bachcter/velocityconduit/i18n/Messages.java"));
      check(messages.contains("source instanceof Player player") && messages.contains("getEffectiveLocale()"),
         "a player reads their Minecraft client language when it is available");
   }

   private static void chatLanguage() {
      com.bachcter.velocityconduit.i18n.Messages.install(LanguageCatalog::bundled,
         () -> new com.bachcter.velocityconduit.i18n.Messages.Settings("vi", true));
      try {
         check("Không có bản nháp nào đang mở.".equals(com.bachcter.velocityconduit.i18n.Messages.server("chat.editor.draft.none")),
            "language.default selects the console language");
         check("Đã tải lại thành công 3 lệnh và 2 trigger!".equals(com.bachcter.velocityconduit.i18n.Messages.format("vi", "chat.reload.ok", "commands", 3, "triggers", 2)),
            "named parameters are filled in");
         check("Commands".equals(com.bachcter.velocityconduit.i18n.Messages.format("xx", "chat.kind.commands")), "an unknown language reads English");
         check("{missing} stays".equals(com.bachcter.velocityconduit.i18n.Messages.format("en", "{missing} stays")) ,
            "an unknown key is shown as itself and an unknown {placeholder} is left alone");
      } finally {
         com.bachcter.velocityconduit.i18n.Messages.install(null, null);
      }

      check("No open draft.".equals(com.bachcter.velocityconduit.i18n.Messages.server("chat.editor.draft.none")),
         "without settings everything is English, so the regression harnesses see the original text");

      // A player reads their Minecraft client language; the console and unknown languages read language.default.
      java.util.function.Function<java.util.Locale, com.velocitypowered.api.proxy.Player> player = locale ->
         (com.velocitypowered.api.proxy.Player) java.lang.reflect.Proxy.newProxyInstance(
            M13I18nWikiCheck.class.getClassLoader(), new Class<?>[] {com.velocitypowered.api.proxy.Player.class},
            (proxy, method, args) -> method.getName().equals("getEffectiveLocale") ? locale
               : method.getName().equals("hashCode") ? 0 : method.getName().equals("equals") ? false : null);
      com.velocitypowered.api.command.CommandSource console = (com.velocitypowered.api.command.CommandSource) java.lang.reflect.Proxy.newProxyInstance(
         M13I18nWikiCheck.class.getClassLoader(), new Class<?>[] {com.velocitypowered.api.command.CommandSource.class}, (proxy, method, args) -> null);
      com.bachcter.velocityconduit.i18n.Messages.install(LanguageCatalog::bundled, () -> new com.bachcter.velocityconduit.i18n.Messages.Settings("en", true));
      try {
         check("vi".equals(com.bachcter.velocityconduit.i18n.Messages.language(player.apply(java.util.Locale.forLanguageTag("vi-VN")))),
            "a player whose client is in Vietnamese reads Vietnamese");
         check("en".equals(com.bachcter.velocityconduit.i18n.Messages.language(player.apply(java.util.Locale.forLanguageTag("fr-FR")))),
            "a client language the server does not have reads language.default");
         check("en".equals(com.bachcter.velocityconduit.i18n.Messages.language(console)), "the console reads language.default");
         check("Lệnh".equals(com.bachcter.velocityconduit.i18n.Messages.tr(player.apply(java.util.Locale.forLanguageTag("vi")), "chat.kind.commands")),
            "tr() renders in the reader's language");
         com.bachcter.velocityconduit.i18n.Messages.install(LanguageCatalog::bundled, () -> new com.bachcter.velocityconduit.i18n.Messages.Settings("vi", false));
         check("vi".equals(com.bachcter.velocityconduit.i18n.Messages.language(player.apply(java.util.Locale.ENGLISH))),
            "with follow-client off every player reads language.default");
         com.bachcter.velocityconduit.i18n.Messages.install(LanguageCatalog::bundled, () -> new com.bachcter.velocityconduit.i18n.Messages.Settings("vi", true));
         check("vi".equals(com.bachcter.velocityconduit.i18n.Messages.language(player.apply(java.util.Locale.forLanguageTag("de")))),
            "an unavailable client language falls back to language.default, not to English");
         check("en".equals(com.bachcter.velocityconduit.i18n.Messages.language(player.apply(java.util.Locale.forLanguageTag("en-GB")))),
            "a player who chose English keeps English even when the default is another language");
      } finally {
         com.bachcter.velocityconduit.i18n.Messages.install(null, null);
      }
   }

   /** Step 4: core messages carry a key and parameters; English stays exactly as before, other languages translate. */
   private static void coreMessages() throws Exception {
      Map<String, String> en = LanguageCatalog.bundled().language("en").orElseThrow().messages();
      long diagKeys = en.keySet().stream().filter(key -> key.startsWith("diag.")).count();
      check(diagKeys > 300, "core messages have keys (" + diagKeys + ")");
      Problems problems = new Problems();
      problems.error("commands/x.yml > greet", com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.missingRequiredField", "key", "message"));
      Problems.Entry entry = problems.entries().get(0);
      check("missing required field 'message'".equals(entry.message()), "a problem's English message is unchanged");
      check("thiếu trường bắt buộc 'message'".equals(entry.text().render("vi")), "the same problem renders in Vietnamese");
      check("commands/x.yml > greet: missing required field 'message'".equals(entry.toString()), "logs and reports keep the English line");

      var refusal = new com.bachcter.velocityconduit.editor.EditorBrowser.EditorOperationException(
         com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", com.bachcter.velocityconduit.i18n.Text.of("chat.kind.command"), "name", "greet"));
      check("no command named 'greet'".equals(refusal.getMessage()), "an editor refusal keeps its English message");
      check("không có lệnh nào tên 'greet'".equals(com.bachcter.velocityconduit.i18n.Text.of(refusal).render("vi")),
         "its text renders in Vietnamese, nested words included");
      check(com.bachcter.velocityconduit.i18n.Text.of(new IllegalStateException("library said no")).render("vi").equals("library said no"),
         "an exception without a key is shown as it is");
      var wrapped = com.bachcter.velocityconduit.editor.EditorBrowser.EditorOperationException.of(
         new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.trueFalse", "value", "maybe")));
      check("'maybe' không phải true hoặc false".equals(wrapped.text().render("vi")), "a wrapped parser refusal keeps its key");

      String json = com.bachcter.velocityconduit.web.Json.write(com.bachcter.velocityconduit.web.WebViews.failure(refusal.text()));
      check(json.contains("\"message\":\"no command named 'greet'\"") && json.contains("\"key\":\"diag.editorBrowser.noNamed2\"")
            && json.contains("\"key\":\"chat.kind.command\""), "a web API error carries the English message and the key with its parameters");

      // Every key used in a Text.of(...) call has as many {placeholders} as parameters it is given (spot check by compiling
      // each call's parameter names against the English template).
      Pattern call = Pattern.compile("Text\\.of\\(\"(diag\\.[A-Za-z0-9_.]+)\"((?:, \"[A-Za-z0-9_]+\", [^\"]*?)*)\\)");
      Set<String> mismatched = new TreeSet<>();
      try (var files = Files.walk(Path.of("src/main/java"))) {
         for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
            String source = read(file);
            Matcher matcher = Pattern.compile("(?:Text\\.of|Messages\\.server)\\(\"((?:diag|log|preview|runtime)\\.[A-Za-z0-9_.]+[A-Za-z0-9_])\"").matcher(source);
            while (matcher.find()) {
               String key = matcher.group(1);
               String template = en.get(key);
               if (template == null) {
                  continue;
               }

               int end = source.indexOf(";", matcher.end());
               String args = end < 0 ? "" : source.substring(matcher.end(), end);
               for (String name : placeholders(template)) {
                  if (!args.contains("\"" + name + "\", ")) {
                     mismatched.add(key + " {" + name + "}");
                  }
               }
            }
         }
      }

      check(mismatched.isEmpty(), "every {placeholder} of a core message is given by its caller" + (mismatched.isEmpty() ? "" : " " + mismatched));
   }

   private static void languageSettings() throws Exception {
      LanguageCatalog catalog = LanguageCatalog.bundled();
      Problems ok = new Problems();
      var vi = com.bachcter.velocityconduit.configs.ConfigManager.parseLanguageSettings(
         com.bachcter.velocityconduit.editor.DraftDocuments.load("language:\n  default: VI\n  follow-client: false\n"), catalog, ok);
      check("vi".equals(vi.defaultLanguage()) && !vi.followClient() && ok.warnings() == 0, "language.default and follow-client are read");
      Problems bad = new Problems();
      var unknown = com.bachcter.velocityconduit.configs.ConfigManager.parseLanguageSettings(
         com.bachcter.velocityconduit.editor.DraftDocuments.load("language:\n  default: klingon\n  follow-client: maybe\n"), catalog, bad);
      check("en".equals(unknown.defaultLanguage()) && unknown.followClient() && bad.warnings() == 2 && bad.errors() == 0,
         "an unknown language or a non-boolean is a warning and the defaults are used");
      Problems none = new Problems();
      var absent = com.bachcter.velocityconduit.configs.ConfigManager.parseLanguageSettings(
         com.bachcter.velocityconduit.editor.DraftDocuments.load("state:\n  prune-after: off\n"), catalog, none);
      check("en".equals(absent.defaultLanguage()) && absent.followClient() && none.warnings() == 0, "an older config.yaml without language: is fine");
      String template = read(Path.of("src/main/resources/config.yaml"));
      check(template.contains("language:\n") && template.contains("  default: en") && template.contains("  follow-client: true"),
         "the config template documents the language settings");
   }

   /** Step 5: Weditor's own sentences live in the language files; a display property never holds a literal sentence. */
   private static void noHardCodedWebText() throws Exception {
      String app = WebSources.app(); // M22: every web/js file in load order
      Pattern display = Pattern.compile("(?:\\b(?:text|title|placeholder|confirmLabel|cancelLabel|message|label|detail|hint|kicker)\\s*:|\"aria-label\"\\s*:|\\b(?:toast|errorBox|showAddError|renderDetailMessage)\\(|\\.(?:textContent|title|placeholder)\\s*=)\\s*\\(?\\s*\"([^\"]*)\"");
      Set<String> offenders = new TreeSet<>();
      String[] lines = app.split("\n");
      for (int i = 0; i < lines.length; i++) {
         String line = lines[i].trim();
         if (line.startsWith("//") || line.startsWith("*")) {
            continue;
         }

         Matcher matcher = display.matcher(lines[i]);
         while (matcher.find()) {
            String literal = matcher.group(1).replaceAll("</?[#a-z_0-9]+>|%[a-z_]+%", ""); // M41: tags and placeholders are not words
            // "off / 365d" is an example of config values (off is a value), not a sentence.
            if (Pattern.compile("[A-Za-z]{3,}").matcher(literal).find() && literal.contains(" ") && !literal.equals("off / 365d")) {
               offenders.add((i + 1) + " \"" + literal + "\"");
            }
         }
      }

      check(offenders.isEmpty(), "app.js shows no hard-coded sentence" + (offenders.isEmpty() ? "" : " " + offenders));
      check(app.contains("function i18nT(key, params)"), "functions with a local 't' still reach the translations");
   }

   private static void selectorAndFallback() throws Exception {
      String app = WebSources.app(); // M22: every web/js file in load order
      String html = read(WEB.resolve("index.html"));
      check(html.contains("id=\"locale-select\""), "the shell has a language selector");
      check(!app.contains("SUPPORTED_LOCALES") && app.contains("fetch(\"/i18n/index.json\"")
            && app.contains("function installLanguageList(raw)"),
         "the page takes its language list from the server, not from a list in code");
      check(!Pattern.compile("lang=\"(?!en\")").matcher(html).find(), "index.html lists no language besides the English default");
      check(app.contains("var DEFAULT_LOCALE = \"en\";") && app.contains("return DEFAULT_LOCALE;"), "unknown languages fall back to English");
      check(app.contains("function humanizeI18nKey(key)"), "a key missing everywhere is shown as words, never as the raw key");
      check(app.contains("window.localStorage.setItem(LOCALE_STORAGE_KEY, locale)")
            && !Pattern.compile("setItem\\(LOCALE_STORAGE_KEY,[^)]*(csrf|token|session)", Pattern.CASE_INSENSITIVE).matcher(app).find(),
         "only the language code is persisted");
      check(app.contains("navigator.languages"), "the first visit honours the browser language");
      check(app.contains("initI18n().then(boot, boot);"), "boot waits for the language and still boots if it fails");
      int setLocale = app.indexOf("function setLocale(locale)");
      int end = setLocale < 0 ? -1 : app.indexOf("\n}\n", setLocale);
      String body = setLocale < 0 || end < 0 ? "" : app.substring(setLocale, end);
      check(!body.isEmpty() && !body.contains("api(") && !body.contains("loadList(") && !body.contains("showConfigs(")
            && !body.contains("state.configValues =") && !body.contains("state.draft ="),
         "switching language re-renders from memory without an API call or draft change");
      int i18nStart = app.indexOf("// ---- M13a: internationalization");
      int i18nEnd = app.indexOf("// Free-text fields (chat messages", i18nStart);
      int wikiStart = app.indexOf("// ---- M13b: built-in offline Wiki");
      int wikiEnd = app.indexOf("function hideHelp() {", wikiStart);
      check(i18nStart >= 0 && i18nEnd > i18nStart && wikiStart >= 0 && wikiEnd > wikiStart, "the i18n and Wiki sections are found");
      String owned = i18nStart >= 0 && i18nEnd > i18nStart && wikiStart >= 0 && wikiEnd > wikiStart
         ? app.substring(i18nStart, i18nEnd) + app.substring(wikiStart, wikiEnd) : "innerHTML";
      check(!owned.contains("innerHTML") && !owned.contains("insertAdjacentHTML") && !owned.contains("outerHTML"),
         "translated text and Wiki pages are never assigned as HTML");
   }

   private static void wikiContent() throws Exception {
      JsonObject index = JsonParser.parseString(read(WIKI.resolve("index.json"))).getAsJsonObject();
      Set<String> locales = LanguageCatalog.bundled().languages().stream().map(LanguageCatalog.Language::code)
         .collect(Collectors.toCollection(LinkedHashSet::new));

      Set<String> groups = new LinkedHashSet<>();
      for (JsonElement group : index.getAsJsonArray("groups")) {
         String id = group.getAsJsonObject().get("id").getAsString();
         check(PAGE_ID.matcher(id).matches() && groups.add(id), "group id '" + id + "' is valid and unique");
      }

      Map<String, JsonObject> pages = new LinkedHashMap<>();
      int ready = 0;
      int planned = 0;
      for (JsonElement element : index.getAsJsonArray("pages")) {
         JsonObject page = element.getAsJsonObject();
         String id = page.get("id").getAsString();
         check(PAGE_ID.matcher(id).matches() && !pages.containsKey(id), "page id '" + id + "' is valid and unique");
         check(groups.contains(page.get("group").getAsString()), "page " + id + " belongs to a known group");
         check(!page.has("title") && !page.has("summary"), "page " + id + " keeps its title and summary in the language files");
         pages.put(id, page);
         if ("planned".equals(page.get("status").getAsString())) {
            planned++;
         } else {
            ready++;
         }
      }

      check(pages.containsKey("overview") && "ready".equals(pages.get("overview").get("status").getAsString()), "the default overview page is ready");
      // M17c: every page is written; five of them are generated from the registries (source "registry", with a kind).
      check(planned == 0 && ready == pages.size(), "no Wiki page is planned (" + ready + " ready, " + planned + " planned)");
      Set<String> kinds = Set.of("commandTypes", "actionTypes", "events", "conditions", "placeholders");
      for (String generated : new String[] {"command-types", "action-types", "trigger-events", "conditions", "placeholders"}) {
         JsonObject page = pages.get(generated);
         check(page != null && "registry".equals(page.get("source").getAsString()) && kinds.contains(page.get("kind").getAsString()),
            "the '" + generated + "' reference is generated from the registries and names a known kind");
      }

      for (Map.Entry<String, JsonObject> entry : pages.entrySet()) {
         JsonObject page = entry.getValue();
         if (page.has("source") && "registry".equals(page.get("source").getAsString())) {
            check(page.has("kind") && kinds.contains(page.get("kind").getAsString()), "registry page " + entry.getKey() + " names a known catalogue section");
         }
      }

      Pattern link = Pattern.compile("\\[([^\\]]+)\\]\\(([^)\\s]+)\\)");
      Pattern active = Pattern.compile("<\\s*(script|iframe|object|embed|style|img|a)\\b|javascript:|on[a-z]+\\s*=", Pattern.CASE_INSENSITIVE);
      Set<String> presetsNamed = new LinkedHashSet<>();
      for (Map.Entry<String, JsonObject> entry : pages.entrySet()) {
         JsonObject page = entry.getValue();
         boolean markdown = !page.has("source") || "markdown".equals(page.get("source").getAsString());
         if (!"ready".equals(page.get("status").getAsString()) || !markdown) {
            continue;
         }

         for (String locale : locales) {
            Path file = WIKI.resolve(locale).resolve(entry.getKey() + ".md");
            check(Files.isRegularFile(file), locale + "/" + entry.getKey() + ".md exists");
            if (!Files.isRegularFile(file)) {
               continue;
            }

            String text = read(file);
            check(text.startsWith("# ") && text.length() < 64 * 1024, locale + "/" + entry.getKey() + " starts with a title and stays small");
            check(!active.matcher(text).find(), locale + "/" + entry.getKey() + " carries no active markup");
            Matcher links = link.matcher(text);
            while (links.find()) {
               String target = links.group(2);
               if (target.startsWith("https://")) {
                  continue;
               }
               // M40e: a link that opens a preset names it as the list of presets does.
               if (target.startsWith("preset:")) {
                  String id = target.substring("preset:".length());
                  presetsNamed.add(locale + " " + id);
                  String name = LanguageCatalog.bundled().language(locale).orElseThrow().messages().get("preset." + id + ".name");
                  check(links.group(1).equals(name), locale + "/" + entry.getKey() + " calls the preset " + id + " by its name: " + links.group(1));
                  continue;
               }

               String pageId = target.contains("#") ? target.substring(0, target.indexOf('#')) : target;
               check(pageId.isEmpty() || pages.containsKey(pageId), locale + "/" + entry.getKey() + " links to a known page: " + target);
            }
         }
      }
      Matcher bundled = Pattern.compile("(?m)^  - ([a-z-]+)").matcher(read(Path.of("src/main/resources/presets/index.yml")));
      Set<String> missing = new LinkedHashSet<>();
      while (bundled.find()) {
         for (String locale : locales) if (!presetsNamed.contains(locale + " " + bundled.group(1))) missing.add(locale + " " + bundled.group(1));
      }
      check(missing.isEmpty() && !presetsNamed.isEmpty(), "every bundled preset answers a question of \"How do I…?\" " + missing);

      // The list on the page of the conditions comes from the registry; what is said about it in these sentences does not.
      List<String> operators = com.bachcter.velocityconduit.triggers.ConditionRegistry.OPERATORS;
      for (String locale : locales) {
         Map<String, String> messages = LanguageCatalog.bundled().language(locale).orElseThrow().messages();
         String lead = messages.get("wiki.page.conditions.lead");
         List<String> named = Pattern.compile("`([a-z_]+)`").matcher(lead).results().map(found -> found.group(1)).toList();
         check(named.equals(operators) && messages.get("wiki.page.conditions.summary").contains(String.join("/", operators)),
            locale + ": the page of the conditions names the groups that there are: " + named);
         String guide = read(WIKI.resolve(locale).resolve("triggers.md"));
         check(operators.stream().allMatch(operator -> guide.contains("\n| `" + operator + "` | ")), locale + "/triggers explains each of them");
      }
   }

   private static void staticRoutes() {
      LanguageCatalog catalog = LanguageCatalog.bundled();
      String index = new String(WebServer.languagePayload(catalog, "/i18n/index.json"), StandardCharsets.UTF_8);
      check(index.contains("\"default\":\"en\"") && index.contains("\"code\":\"vi\""), "the language list is served");
      byte[] vi = WebServer.languagePayload(catalog, "/i18n/vi.json");
      check(vi != null && new String(vi, StandardCharsets.UTF_8).contains("\"configs.title\""), "a language's messages are served as a flat map");
      check(WebServer.languagePayload(catalog, "/i18n/xx.json") == null && WebServer.localizedResource("/i18n/xx.json") == null,
         "an unknown language is a 404");
      check("/web/wiki/index.json".equals(WebServer.localizedResource("/wiki/index.json")), "the Wiki index resolves");
      check("/web/wiki/vi/text-formats.md".equals(WebServer.localizedResource("/wiki/vi/text-formats.md")), "a bundled Wiki page resolves");
      String[] refused = {
         "/i18n/../config.json", "/i18n/EN.json", "/i18n/en.js", "/i18n/en.yml", "/wiki/en/../../app.js", "/wiki/en/Overview.md",
         "/wiki/en/overview.txt", "/wiki/overview.md", "/wiki/en/sub/page.md", "/web/i18n/en.json", "/wiki/en/.md",
         "/wiki/index.json/x", "/i18n/en.json?x", "/lang/en.yml"
      };
      for (String path : refused) {
         check(WebServer.languagePayload(catalog, path) == null && WebServer.localizedResource(path) == null, "refused: " + path);
      }
   }

   private static void packaged() throws Exception {
      for (String resource : new String[] {"/lang/en.yml", "/lang/vi.yml", "/web/wiki/index.json", "/web/wiki/en/overview.md", "/web/wiki/vi/overview.md"}) {
         try (InputStream stream = WebServer.class.getResourceAsStream(resource)) {
            check(stream != null, "packaged: " + resource);
         }
      }
   }

   private static Set<String> placeholders(String value) {
      Set<String> out = new TreeSet<>();
      Matcher matcher = PLACEHOLDER.matcher(value);
      while (matcher.find()) {
         out.add(matcher.group(1));
      }

      return out;
   }

   private static String read(Path path) throws Exception {
      return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
   }

   private static void check(boolean ok, String name) {
      if (!ok) {
         System.out.println("  FAIL  " + name);
      }

      if (ok) passed++; else failed++;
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

   @FunctionalInterface
   private interface Body { void run() throws Exception; }
}
