package com.bachcter.velocityconduit.configs;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.Usefuls;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.StartupConsole;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebLook;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import dev.dejvokep.boostedyaml.settings.updater.UpdaterSettings;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * config.yaml holds the plugin settings; every commands/*.yml (or .yaml) file holds command definitions and every
 * triggers/*.yml (or .yaml) file holds trigger definitions. Each file is read as its own document. A file that cannot
 * be read is reported with its own name and never affects the others.
 */
public class ConfigManager {
   /** The definitions (commands or triggers) of one file; file is the name shown in error messages. */
   public record Source(String file, Section definitions) {
   }

   private static final String CONFIG_FILE = "config.yaml";
   public static final String KEEP_RUNS = "state.keep-runs";
   private static final String COMMANDS_DIRECTORY = "commands";
   private static final String DEFAULT_COMMANDS_FILE = "default.yaml";
   private static final String TRIGGERS_DIRECTORY = "triggers";
   private static final String DEFAULT_TRIGGERS_FILE = "default.yaml";
   /** Before config.yaml existed, settings and commands lived together in this file. */
   private static final String LEGACY_FILE = "commands.yml";

   private final VelocityConduit plugin;
   // The editor's filesystem-only scan must not silently hide malformed YAML. Warn once per distinct issue to avoid
   // flooding the proxy log while the browser refreshes the live catalog on each request.
   private final Set<String> reportedEditorScanProblems = ConcurrentHashMap.newKeySet();
   private YamlDocument config;
   private List<Source> sources = List.of();
   private int sourceFileCount;
   private List<Source> triggerSources = List.of();
   private int triggerFileCount;
   private List<Problems.Entry> unread = List.of();
   private Duration pruneAfter;
   private volatile Duration keepRuns = com.bachcter.velocityconduit.triggers.RunCounts.LONGEST;
   private ChainSettings chainSettings = ChainSettings.DEFAULTS;
   private int backupRetention = ManagedFileWriter.DEFAULT_KEEP_BACKUPS;
   private volatile boolean draftJournal;
   private volatile com.bachcter.velocityconduit.integration.IntegrationSettings integrationSettings = com.bachcter.velocityconduit.integration.IntegrationSettings.DEFAULTS;
   private WebConfig webConfig = WebConfig.defaults();
   private WebLook webLook = WebLook.DEFAULTS;
   /** True while config.yaml cannot be read: every setting is then its built-in default. */
   private volatile boolean configUnreadable;
   // Interface languages: bundled ones plus <data>/lang/*.yml. Read on every reload; a bad file is only a warning.
   private volatile com.bachcter.velocityconduit.i18n.LanguageCatalog languages = com.bachcter.velocityconduit.i18n.LanguageCatalog.bundled();
   private volatile com.bachcter.velocityconduit.i18n.Messages.Settings languageSettings = com.bachcter.velocityconduit.i18n.Messages.Settings.DEFAULTS;

   public ConfigManager(VelocityConduit plugin) {
      this.plugin = plugin;

      try {
         File dataDirectory = plugin.getDataDirectory().toFile();
         if (!dataDirectory.exists() && !dataDirectory.mkdirs()) {
            throw new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.couldCreatePluginDataDirectory", "dataDirectory", dataDirectory));
         }

         File configFile = new File(dataDirectory, CONFIG_FILE);
         File legacyFile = new File(dataDirectory, LEGACY_FILE);
         File commandsDirectory = new File(dataDirectory, COMMANDS_DIRECTORY);
         if (!created(commandsDirectory)) {
            throw new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.couldCreateCommandDirectory", "commandsDirectory", commandsDirectory));
         }

         if (legacyFile.exists()) {
            if (configFile.exists()) {
               StartupConsole.info(Messages.server("log.label.migration"), Messages.server("log.config.legacyIgnored", "legacy", LEGACY_FILE, "commands", COMMANDS_DIRECTORY));
            } else {
               this.migrateLegacy(legacyFile, configFile, commandsDirectory);
            }
         }

         this.ensureConfigExists(configFile);
         this.upgradeConfig(configFile, true);
         this.ensureDefaultWhenEmpty(commandsDirectory, DEFAULT_COMMANDS_FILE, "/default-commands.yaml");

         File triggersDirectory = new File(dataDirectory, TRIGGERS_DIRECTORY);
         if (!created(triggersDirectory)) {
            throw new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.couldCreateTriggerDirectory", "triggersDirectory", triggersDirectory));
         }
         this.ensureDefaultWhenEmpty(triggersDirectory, DEFAULT_TRIGGERS_FILE, "/default-triggers.yaml");

         // Leftover of the old merge-into-one-file approach.
         Files.deleteIfExists(new File(dataDirectory, ".commands-merged.yml").toPath());
      } catch (Exception e) {
         StartupConsole.error(Messages.server("log.config.prepareFailed"));
         StartupConsole.fail();
         throw new RuntimeException(e);
      }

      // The integrations are discovered before the first full load (CommandsManager), so read their section now:
      // integrations.<id>: off must apply from start-up. The full load reads it again and reports its warnings.
      this.integrationSettings = readIntegrationSettings(new File(plugin.getDataDirectory().toFile(), CONFIG_FILE));
      StartupConsole.info(Messages.server("log.label.settings"), CONFIG_FILE);
      StartupConsole.info(Messages.server("log.label.commands"), Messages.server("log.config.commandFiles", "commands", COMMANDS_DIRECTORY, "commands2", COMMANDS_DIRECTORY));
      StartupConsole.info(Messages.server("log.label.triggers"), Messages.server("log.config.triggerFiles", "triggers", TRIGGERS_DIRECTORY, "triggers2", TRIGGERS_DIRECTORY));
   }

   /** Moves the old combined commands.yml into commands/ and creates the current general config template. */
   private void migrateLegacy(File legacyFile, File configFile, File commandsDirectory) throws Exception {
      String template = readResource("/config.yaml");
      Files.writeString(configFile.toPath(), template, StandardCharsets.UTF_8);
      Path target = commandsDirectory.toPath().resolve(LEGACY_FILE);
      if (Files.exists(target)) {
         target = commandsDirectory.toPath().resolve("commands-migrated.yml");
      }

      Files.move(legacyFile.toPath(), target);
      StartupConsole.info(Messages.server("log.label.migration"), Messages.server("log.config.migrated", "legacy", LEGACY_FILE, "commands", COMMANDS_DIRECTORY, "fileName", target.getFileName(), "config", CONFIG_FILE));
   }

   /**
    * M27a: brings config.yaml up to date with the bundled one (new settings with their comments, renamed and retired
    * keys), backing the old file up first. Never throws and never blocks loading: on any problem the file is used as
    * it is and the console says why once.
    */
   private void upgradeConfig(File file, boolean startup) {
      try {
         Path path = file.toPath();
         try {
            createYamlDocument(file);
         } catch (Exception unreadable) {
            // A file that does not parse is reported once, by the load that reads it, with what happens next.
            return;
         }
         String current = Files.readString(path, StandardCharsets.UTF_8);
         ConfigMigrator.Result result = ConfigMigrator.migrate(current, readResource("/config.yaml"));
         if (result.refusal() != null) {
            this.upgradeNote(startup, Messages.server("log.config.upgradeRefused", "reason", result.refusal()));
            return;
         }
         if (!result.skipped().isEmpty()) {
            this.upgradeNote(startup, Messages.server("log.config.upgradeSkipped", "keys", String.join(", ", result.skipped())));
         }
         if (!result.changed()) {
            return;
         }
         String backup = new ManagedFileWriter(() -> null, this.backupRetention, java.time.Clock.systemDefaultZone()).snapshot(path);
         ManagedFileWriter.writeAtomically(path, result.text().getBytes(StandardCharsets.UTF_8));
         if (!result.added().isEmpty()) {
            this.upgradeNote(startup, Messages.server("log.config.upgraded", "version", result.toVersion(),
               "keys", String.join(", ", result.added()), "backup", backup == null ? "-" : backup));
         }
         if (!result.renamed().isEmpty()) {
            this.upgradeNote(startup, Messages.server("log.config.upgradeRenamed", "keys", String.join(", ", result.renamed())));
         }
         if (!result.marked().isEmpty()) {
            this.upgradeNote(startup, Messages.server("log.config.upgradeMarked", "keys", String.join(", ", result.marked())));
         }
      } catch (Exception e) {
         this.upgradeNote(startup, Messages.server("log.config.upgradeFailed", "reason", describe(e)));
      }
   }

   private void upgradeNote(boolean startup, String message) {
      if (startup) {
         StartupConsole.info(Messages.server("log.label.migration"), message);
      } else {
         Usefuls.log(message);
      }
   }

   private void ensureConfigExists(File file) throws Exception {
      if (!file.exists()) {
         Files.writeString(file.toPath(), readResource("/config.yaml"), StandardCharsets.UTF_8);
      }
   }

   /** Makes a folder of definitions when it is missing; one that was removed altogether starts over, with the examples. */
   private static boolean created(File directory) {
      if (directory.exists()) {
         return true;
      }

      EmptiedFolders.remove(directory.toPath());
      return directory.mkdirs();
   }

   /**
    * Re-seeds the bundled file only when the directory has no YAML source and its last file was not deleted on purpose.
    * This lets an administrator remove default.yaml while preserving other files,
    * without reload silently putting defaults back beside those files. Removing the entire folder still permits reseeding.
    */
   private void ensureDefaultWhenEmpty(File directory, String fileName, String resource) throws Exception {
      try (Stream<Path> listing = Files.list(directory.toPath())) {
         boolean hasYaml = listing.filter(path -> Files.isRegularFile(path)).map(path -> path.getFileName().toString())
            .map(name -> name.toLowerCase(java.util.Locale.ROOT))
            .anyMatch(name -> !name.startsWith(".") && (name.endsWith(".yml") || name.endsWith(".yaml")));
         if (hasYaml) {
            return;
         }
      }

      if (EmptiedFolders.contains(directory.toPath())) {
         return;
      }

      Path target = directory.toPath().resolve(fileName);
      try {
         Files.writeString(
            target, readResource(resource), StandardCharsets.UTF_8,
            java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE
         );
      } catch (java.nio.file.FileAlreadyExistsException ignored) {
         // Another operation created the canonical file after the empty-directory check; never overwrite it.
      }
   }

   private static String readResource(String name) throws Exception {
      try (InputStream stream = Objects.requireNonNull(VelocityConduit.class.getResourceAsStream(name), "Bundled " + name + " is missing")) {
         return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      }
   }

   /**
    * Reads the file into memory first and parses that copy. Passing the File itself to BoostedYAML leaves the file
    * handle open, which on Windows blocks deleting or renaming the config file while the proxy is running. We never
    * save through the document, so it does not need to know the file.
    */
   private static YamlDocument createYamlDocument(File file) throws Exception {
      byte[] content = Files.readAllBytes(file.toPath());
      return YamlDocument.create(
         new ByteArrayInputStream(content),
         GeneralSettings.builder().setUseDefaults(false).build(),
         LoaderSettings.builder().setAutoUpdate(false).build(),
         DumperSettings.DEFAULT,
         UpdaterSettings.DEFAULT
      );
   }
   /**
    * Re-reads every file from disk. Never throws; problems are added to the collector.
    *
    * @param initial true on startup: whatever could be read is used. When false, any error aborts: nothing is
    *                replaced and false is returned, so the caller keeps what is already loaded.
    */
   public boolean reload(Problems problems, boolean initial) {
      int errorsBefore = problems.errors();
      File dataDirectory = this.plugin.getDataDirectory().toFile();
      File configFile = new File(dataDirectory, CONFIG_FILE);
      File commandsDirectory = new File(dataDirectory, COMMANDS_DIRECTORY);
      File triggersDirectory = new File(dataDirectory, TRIGGERS_DIRECTORY);

      try {
         this.ensureConfigExists(configFile);
         this.upgradeConfig(configFile, false);

         for (File directory : new File[]{commandsDirectory, triggersDirectory}) {
            if (!created(directory)) {
               throw new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.couldCreate", "directory", directory));
            }
         }
         this.ensureDefaultWhenEmpty(commandsDirectory, DEFAULT_COMMANDS_FILE, "/default-commands.yaml");
         this.ensureDefaultWhenEmpty(triggersDirectory, DEFAULT_TRIGGERS_FILE, "/default-triggers.yaml");
      } catch (Exception e) {
         problems.error(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.couldPrepareConfigurationFiles", "reason", describe(e)));
      }

      YamlDocument newConfig = readDocument(configFile, CONFIG_FILE, problems);
      if (initial && newConfig != null && newConfig.contains("settings.useLegacyColours")) {
         problems.warn(CONFIG_FILE,
            com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.settingsUselegacycoloursDeprecatedIgnoredEach"));
      }
      Duration newPruneAfter = newConfig == null ? null : parsePruneAfter(newConfig.get("state.prune-after"), problems);
      Duration newKeepRuns = newConfig == null ? com.bachcter.velocityconduit.triggers.RunCounts.LONGEST : parseKeepRuns(newConfig.get(KEEP_RUNS), problems);
      ChainSettings newChain = newConfig == null ? ChainSettings.DEFAULTS : parseChain(newConfig, problems);
      int newBackupRetention = newConfig == null ? ManagedFileWriter.DEFAULT_KEEP_BACKUPS : parseBackupRetention(newConfig, problems);
      com.bachcter.velocityconduit.integration.IntegrationSettings newIntegrations = newConfig == null
         ? com.bachcter.velocityconduit.integration.IntegrationSettings.DEFAULTS
         : com.bachcter.velocityconduit.integration.IntegrationSettings.parse(newConfig, problems, com.bachcter.velocityconduit.integration.IntegrationManager.configurableIds());
      WebConfig newWebConfig = newConfig == null ? WebConfig.defaults() : WebConfig.parse(newConfig, problems);
      WebLook newWebLook = newConfig == null ? WebLook.DEFAULTS : WebLook.parse(newConfig, problems);
      File languageDirectory = new File(dataDirectory, com.bachcter.velocityconduit.i18n.LanguageCatalog.FOLDER);
      if (!languageDirectory.exists() && !languageDirectory.mkdirs()) {
         problems.warn(com.bachcter.velocityconduit.i18n.LanguageCatalog.FOLDER + "/", com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.couldCreateLanguageFolder"));
      } else {
         com.bachcter.velocityconduit.i18n.LanguageCatalog.installBundled(languageDirectory.toPath(), problems);
      }
      com.bachcter.velocityconduit.i18n.LanguageCatalog newLanguages =
         com.bachcter.velocityconduit.i18n.LanguageCatalog.load(languageDirectory.toPath(), problems);
      com.bachcter.velocityconduit.i18n.Messages.Settings newLanguageSettings = newConfig == null
         ? com.bachcter.velocityconduit.i18n.Messages.Settings.DEFAULTS : parseLanguageSettings(newConfig, newLanguages, problems);
      List<Source> newSources = new ArrayList<>();
      int problemsBefore = problems.size();
      int files = readSources(commandsDirectory, COMMANDS_DIRECTORY, "commands", newSources, problems);
      List<Source> newTriggerSources = new ArrayList<>();
      int triggerFiles = readSources(triggersDirectory, TRIGGERS_DIRECTORY, "triggers", newTriggerSources, problems);
      List<Problems.Entry> newUnread = List.copyOf(problems.entries().subList(problemsBefore, problems.size()));

      if (!initial && problems.errors() > errorsBefore) {
         return false;
      }

      this.config = newConfig;
      this.pruneAfter = newPruneAfter;
      this.keepRuns = newKeepRuns;
      this.chainSettings = newChain;
      this.backupRetention = newBackupRetention;
      this.draftJournal = newConfig != null && parseDraftJournal(newConfig);
      this.integrationSettings = newIntegrations;
      this.webConfig = newWebConfig;
      this.webLook = newWebLook;
      this.configUnreadable = newConfig == null;
      this.languages = newLanguages;
      this.languageSettings = newLanguageSettings;
      this.sources = List.copyOf(newSources);
      this.sourceFileCount = files;
      this.triggerSources = List.copyOf(newTriggerSources);
      this.triggerFileCount = triggerFiles;
      this.unread = newUnread;
      return true;
   }

   /**
    * Reads every .yml / .yaml file of a directory (sorted by name, dot-files skipped) and adds one Source per file
    * that could be read. A file may wrap its definitions in a top-level section called wrapperKey; without it the
    * whole file is the list of definitions. Returns the number of files that were read.
    */
   private static int readSources(File directory, String directoryName, String wrapperKey, List<Source> out, Problems problems) {
      List<Path> yamlFiles = new ArrayList<>();

      try (Stream<Path> listing = Files.list(directory.toPath())) {
         listing.filter(path -> Files.isRegularFile(path)).filter(path -> {
            String fileName = path.getFileName().toString().toLowerCase();
            return (fileName.endsWith(".yml") || fileName.endsWith(".yaml")) && !fileName.startsWith(".");
         }).sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase())).forEach(yamlFiles::add);
      } catch (Exception e) {
         problems.error(directoryName + "/", com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.couldListDirectory", "directoryName", directoryName, "reason", describe(e)));
      }

      int files = 0;

      for (Path path : yamlFiles) {
         String name = directoryName + "/" + path.getFileName();
         YamlDocument document = readDocument(path.toFile(), name, problems);
         if (document == null) {
            continue;
         }

         files++;
         if (document.contains(wrapperKey)) {
            if (document.isSection(wrapperKey)) {
               out.add(new Source(name, document.getSection(wrapperKey)));
            } else {
               problems.error(name, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.sectionDefinitions", "wrapperKey", wrapperKey));
            }
         } else {
            out.add(new Source(name, document));
         }
      }

      return files;
   }
   /**
    * The {@code integrations} section of config.yaml alone, for start-up: integrations are discovered before the first
    * full load. Problems are left to that load, which reports them once. Never throws.
    */
   public static com.bachcter.velocityconduit.integration.IntegrationSettings readIntegrationSettings(File configFile) {
      Problems ignored = new Problems();
      YamlDocument config = configFile.isFile() ? readDocument(configFile, CONFIG_FILE, ignored) : null;
      return config == null
         ? com.bachcter.velocityconduit.integration.IntegrationSettings.DEFAULTS
         : com.bachcter.velocityconduit.integration.IntegrationSettings.parse(config, ignored, com.bachcter.velocityconduit.integration.IntegrationManager.configurableIds());
   }

   private static YamlDocument readDocument(File file, String name, Problems problems) {
      try {
         return createYamlDocument(file);
      } catch (Exception | StackOverflowError e) {
         com.bachcter.velocityconduit.i18n.Text reason = tooLarge(e) ? com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.tooLarge", "limit", com.bachcter.velocityconduit.editor.FileSize.MAX_MB)
            : e instanceof Exception wrong ? com.bachcter.velocityconduit.i18n.Text.raw(describe(wrong))
            : com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.nestedTooDeep");
         problems.error(name, com.bachcter.velocityconduit.i18n.Text.of(
            CONFIG_FILE.equals(name) ? "diag.configManager.configUnreadable" : "diag.configManager.failedReadYamlSyntaxError", "reason", reason));
         return null;
      }
   }

   private static boolean tooLarge(Throwable e) {
      return e.getMessage() != null && e.getMessage().contains("exceeds the limit");
   }

   /** One line for a failed read: the parser's first line and where in the file it stopped. */
   public static String describe(Exception e) {
      String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
      int newline = message.indexOf('\n');
      String first = newline >= 0 ? message.substring(0, newline).trim() : message.trim();
      // the parser's text spreads over several lines; the place in the file is what the reader needs
      java.util.regex.Matcher place = java.util.regex.Pattern.compile("line (\\d+), column (\\d+)").matcher(message);
      return place.find() ? first + ", line " + place.group(1) + ", column " + place.group(2) : first;
   }

   /** The command definitions of each file that was read, in load order (commands/ sorted by file name). */
   public List<Source> getSources() {
      return this.sources;
   }

   /** The trigger definitions of each file that was read, in load order (triggers/ sorted by file name). */
   public List<Source> getTriggerSources() {
      return this.triggerSources;
   }

   /** Number of trigger files that were read successfully by the last load. */
   public int getTriggerFileCount() {
      return this.triggerFileCount;
   }

   /** M40a: why the last load could not read a file of definitions. Nothing in such a file runs, so the check-up says so. */
   public List<Problems.Entry> getUnread() {
      return this.unread;
   }

   /** Number of command files that were read successfully by the last load. */
   public int getSourceFileCount() {
      return this.sourceFileCount;
   }

   /**
    * Reads the current YAML files for the Web Editor without changing the active runtime snapshot.
    * The editor's file Explorer reads the filesystem directly, so its definition catalog must do the same; otherwise
    * a newly added or externally updated YAML file appears in the tree but incorrectly reports zero definitions until
    * another successful runtime reload. Invalid individual files are skipped, as in the normal source scan.
    */
   public List<Source> readSourcesForEditor(DraftTarget.Kind kind) {
      Problems problems = new Problems();
      List<Source> result = readSourcesForEditor(this.plugin.getDataDirectory(), kind, problems);
      for (Problems.Entry problem : problems.entries()) {
         String diagnostic = kind.directory() + "|" + problem;
         if (this.reportedEditorScanProblems.add(diagnostic)) {
            this.plugin.getLogger().warn(Messages.server("log.config.webReadFailed", "kind", kind.directory(), "problem", problem));
         }
      }
      return result;
   }

   /** Filesystem-only source scan shared by production wiring and the browser acceptance checks. */
   public static List<Source> readSourcesForEditor(Path dataDirectory, DraftTarget.Kind kind) {
      return readSourcesForEditor(dataDirectory, kind, new Problems());
   }

   private static List<Source> readSourcesForEditor(Path dataDirectory, DraftTarget.Kind kind, Problems problems) {
      String directoryName = kind == DraftTarget.Kind.COMMAND ? COMMANDS_DIRECTORY : TRIGGERS_DIRECTORY;
      String wrapperKey = kind == DraftTarget.Kind.COMMAND ? "commands" : "triggers";
      File directory = new File(Objects.requireNonNull(dataDirectory, "dataDirectory").toFile(), directoryName);
      List<Source> out = new ArrayList<>();
      readSources(directory, directoryName, wrapperKey, out, problems);
      return List.copyOf(out);
   }

   /** config.yaml. Null if it could not be read. */
   public YamlDocument getConfig() {
      return this.config;
   }

   /**
    * The chain limits read by the last load. Note this is what config.yaml says now; the limits that triggers really
    * run with are the ones applied together with the trigger set (see TriggerManager.apply), which a cancelled reload
    * leaves alone.
    */
   public ChainSettings getChainSettings() {
      return this.chainSettings == null ? ChainSettings.DEFAULTS : this.chainSettings;
   }

   /** How long a player may stay away before their stored state is deleted, or null when pruning is off (the default). */
   public Duration getPruneAfter() {
      return this.pruneAfter;
   }

   /** M44d: how long it is known how often the triggers ran; null when that ends with the proxy. */
   public Duration getKeepRuns() {
      return this.keepRuns;
   }

   /** The integrations: section (modes, call-timeout, failure-threshold); defaults when absent. */
   public com.bachcter.velocityconduit.integration.IntegrationSettings getIntegrationSettings() {
      return this.integrationSettings;
   }

   /** editor.drafts.journal (default false): whether open drafts are kept on disk so they survive a proxy restart (M15c.5). */
   public boolean isDraftJournalEnabled() {
      return this.draftJournal;
   }

   /** How many editor backups are retained per target file (editor.backups.max-per-file, 1-100, default 20). */
   public int getBackupRetention() {
      return this.backupRetention;
   }

   /** The editor.web settings (bind, port, public base URL, session/pairing TTLs); safe defaults when absent. */
   /** language.default / language.follow-client; an unknown language is a warning and English is used. */
   public static com.bachcter.velocityconduit.i18n.Messages.Settings parseLanguageSettings(
      YamlDocument config, com.bachcter.velocityconduit.i18n.LanguageCatalog languages, Problems problems
   ) {
      String language = com.bachcter.velocityconduit.i18n.LanguageCatalog.DEFAULT_LANGUAGE;
      Object raw = config.get("language.default");
      if (raw != null) {
         String requested = String.valueOf(raw).trim().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
         if (languages.language(requested).isPresent()) {
            language = requested;
         } else {
            problems.warn(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.languageDefaultAvailableLanguageEnglish", "raw", raw, "languages", languages.languages().stream().map(com.bachcter.velocityconduit.i18n.LanguageCatalog.Language::code).toList()));
         }
      }

      boolean followClient = true;
      Object follow = config.get("language.follow-client");
      if (follow instanceof Boolean value) {
         followClient = value;
      } else if (follow != null) {
         problems.warn(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.languageFollowClientTrueFalse"));
      }

      return new com.bachcter.velocityconduit.i18n.Messages.Settings(language, followClient);
   }

   public com.bachcter.velocityconduit.i18n.Messages.Settings getLanguageSettings() {
      return this.languageSettings;
   }

   /** The interface languages loaded by the last successful reload (bundled ones until the first). */
   public com.bachcter.velocityconduit.i18n.LanguageCatalog getLanguages() {
      return this.languages;
   }

   public boolean isConfigUnreadable() {
      return this.configUnreadable;
   }

   public WebConfig getWebConfig() {
      return this.webConfig;
   }

   /** M42: how Weditor looks here (editor.look). */
   public WebLook getWebLook() {
      return this.webLook;
   }

   /**
    * Reads 'state.prune-after': off (the default), or a duration of at least one day such as 365d. Anything else is
    * an error, because a typo here must not silently delete players or silently never delete them.
    */
   public static Duration parsePruneAfter(Object raw, Problems problems) {
      if (raw == null) {
         return null;
      }

      if (raw instanceof Boolean flag) {
         if (!flag) {
            return null;
         }

         problems.error(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.statePruneAfterDurationSuch"));
         return null;
      }

      String text = String.valueOf(raw).trim();
      if (text.isEmpty() || text.equalsIgnoreCase("off") || text.equalsIgnoreCase("false") || text.equalsIgnoreCase("none") || text.equalsIgnoreCase("never")) {
         return null;
      }

      Duration duration = DurationParser.parse(text);
      if (duration == null) {
         problems.error(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.invalidStatePruneAfterWrite", "raw", raw, "examples", DurationParser.EXAMPLES));
         return null;
      }

      if (duration.compareTo(Duration.ofDays(1)) < 0) {
         problems.error(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.statePruneAfterAtLeast", "raw", raw));
         return null;
      }

      return duration;
   }

   /** M44d: reads {@link #KEEP_RUNS}: 1d to 30d (the default), or off. Anything else is the default, with a warning: only numbers to look at depend on it. */
   public static Duration parseKeepRuns(Object raw, Problems problems) {
      if (raw == null) {
         return com.bachcter.velocityconduit.triggers.RunCounts.LONGEST;
      }

      if (isOff(raw)) {
         return null;
      }

      Duration duration = DurationParser.parse(String.valueOf(raw).trim());
      if (duration == null || duration.compareTo(Duration.ofDays(1)) < 0 || duration.compareTo(com.bachcter.velocityconduit.triggers.RunCounts.LONGEST) > 0) {
         problems.warn(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.keepRuns", "raw", raw));
         return com.bachcter.velocityconduit.triggers.RunCounts.LONGEST;
      }

      return duration;
   }

   private static boolean isOff(Object raw) {
      return raw instanceof Boolean flag ? !flag : java.util.Set.of("", "off", "false", "none", "never").contains(String.valueOf(raw).trim().toLowerCase(java.util.Locale.ROOT));
   }

   /**
    * Reads 'editor.drafts.journal'. Only an explicit {@code true} turns it on; anything else (absent, a typo, a number)
    * leaves it off, because the safe state of a feature that writes draft text to disk is "not writing".
    */
   public static boolean parseDraftJournal(Section config) {
      Object raw = config.get("editor.drafts.journal");
      return raw instanceof Boolean value ? value : raw instanceof String text && text.trim().equalsIgnoreCase("true");
   }

   /**
    * Reads 'editor.backups.max-per-file': the retained editor backups per target file. Absent keeps the default 20;
    * anything outside 1-100 or not a whole number falls back to the default with a warning, because a bad value must
    * never disable backups (the just-created backup may be needed to roll back) or leave the setting undefined.
    */
   public static int parseBackupRetention(Section config, Problems problems) {
      Object raw = config.get("editor.backups.max-per-file");
      if (raw == null) {
         return ManagedFileWriter.DEFAULT_KEEP_BACKUPS;
      }

      Integer value = null;
      if (raw instanceof Number number) {
         double d = number.doubleValue();
         value = d == Math.rint(d) && Math.abs(d) <= Integer.MAX_VALUE ? Integer.valueOf((int)d) : null;
      } else if (!(raw instanceof Boolean)) {
         try {
            value = Integer.parseInt(String.valueOf(raw).trim());
         } catch (NumberFormatException e) {
            value = null;
         }
      }

      if (value == null || value < ManagedFileWriter.MIN_KEEP_BACKUPS || value > ManagedFileWriter.MAX_KEEP_BACKUPS) {
         problems.warn(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.invalidEditorBackupsMaxPer", "raw", raw, "defaultKeepBackups", ManagedFileWriter.DEFAULT_KEEP_BACKUPS, "minKeepBackups", ManagedFileWriter.MIN_KEEP_BACKUPS, "maxKeepBackups", ManagedFileWriter.MAX_KEEP_BACKUPS));
         return ManagedFileWriter.DEFAULT_KEEP_BACKUPS;
      }

      return value;
   }

   /**
    * Reads the 'chain' section of config.yaml: max-depth, max-runs, retries and retry-delay, within the limits in
    * {@link ChainSettings}. Anything missing keeps its default; a value that is present but wrong is an error, and that
    * one setting then falls back to its default (the caller decides whether the load is cancelled).
    */
   public static ChainSettings parseChain(Section config, Problems problems) {
      ChainSettings defaults = ChainSettings.DEFAULTS;
      if (!config.contains("chain")) {
         return defaults;
      }

      if (!config.isSection("chain")) {
         problems.error(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.chainSectionMaxDepthMax"));
         return defaults;
      }

      Section section = config.getSection("chain");
      for (String key : section.getRoutesAsStrings(false)) {
         if (!List.of("max-depth", "max-runs", "retries", "retry-delay").contains(key)) {
            problems.warn(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.unknownSettingChainIgnored", "key", key));
         }
      }

      int maxDepth = chainNumber(section, "max-depth", 1, ChainSettings.MAX_DEPTH_LIMIT, defaults.maxDepth(), problems);
      int maxRuns = chainNumber(section, "max-runs", ChainSettings.NO_LIMIT, ChainSettings.MAX_RUNS_LIMIT, defaults.maxRuns(), problems);
      int retries = chainNumber(section, "retries", 0, ChainSettings.MAX_RETRIES_LIMIT, defaults.retries(), problems);
      long retryDelay = defaults.retryDelayMillis();
      Object rawDelay = section.get("retry-delay");
      if (rawDelay != null) {
         Duration parsed = rawDelay instanceof Boolean ? null : DurationParser.parse(String.valueOf(rawDelay));
         if (parsed == null) {
            problems.error(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.invalidChainRetryDelayWrite", "rawDelay", rawDelay, "examples", DurationParser.EXAMPLES));
         } else if (parsed.toMillis() < ChainSettings.MIN_RETRY_DELAY_MILLIS || parsed.toMillis() > ChainSettings.MAX_RETRY_DELAY_MILLIS) {
            problems.error(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.chainRetryDelayBetween",
               "min", DurationParser.write(ChainSettings.MIN_RETRY_DELAY_MILLIS), "max", DurationParser.write(ChainSettings.MAX_RETRY_DELAY_MILLIS), "rawDelay", rawDelay));
         } else {
            retryDelay = parsed.toMillis();
         }
      }

      return new ChainSettings(maxDepth, maxRuns, retries, retryDelay);
   }

   /** A whole number setting of the chain section within min..max; the default when absent or after reporting an error. */
   private static int chainNumber(Section section, String key, int min, int max, int fallback, Problems problems) {
      Object raw = section.get(key);
      if (raw == null) {
         return fallback;
      }

      Integer value = null;
      if (raw instanceof Number number) {
         double d = number.doubleValue();
         value = d == Math.rint(d) && Math.abs(d) <= Integer.MAX_VALUE ? Integer.valueOf((int)d) : null;
      } else if (!(raw instanceof Boolean)) {
         try {
            value = Integer.parseInt(String.valueOf(raw).trim());
         } catch (NumberFormatException e) {
            value = null;
         }
      }

      if (value == null || value < min || value > max) {
         problems.error(CONFIG_FILE, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.chainWholeNumberFromGot", "key", key, "min", min, "max", max, "raw", raw));
         return fallback;
      }

      return value;
   }

   /**
    * @deprecated Message formatting is detected per template; this retained accessor exists only for source compatibility.
    */
   @Deprecated(forRemoval = false)
   public boolean useLegacyColours() {
      return false;
   }
}
