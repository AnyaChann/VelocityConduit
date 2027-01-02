package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebLook;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Ties the editor foundation together: opens a permission-checked, player-bound draft from a managed file, validates
 * it in context through the real loader, and saves it with backup/rollback. M8b builds the chat browser and CRUD on
 * top of this; nothing here renders or executes anything.
 */
public final class EditorService {
   private final Path dataDirectory;
   private final Supplier<DraftValidator.Context> context;
   private final DraftSessionManager sessions;
   private final ManagedFileWriter writer;
   private final DefinitionFileManager files;
   private final EditorSourceRegistry sources;
   private final BackupService backups;

   private static final Set<String> CONFIG_EDITABLE_KEYS = Set.of(
      "state.prune-after", ConfigManager.KEEP_RUNS, "chain.max-depth", "chain.max-runs", "chain.retries",
      "chain.retry-delay", "editor.backups.max-per-file", "language.default", "language.follow-client",
      WebLook.NORMAL, WebLook.WARNING, WebLook.CRITICAL, WebLook.GROW_TIME, WebLook.ANIMATIONS, WebLook.SLIDING, WebLook.GAME_PICTURES
   );
   private final Map<UUID, ConfigDraft> configDrafts = new HashMap<>();
   private volatile Supplier<List<Map<String, Object>>> integrationsView = List::of;

   private static final class ConfigDraft {
      final String fingerprint;
      final String candidateText;
      final List<Map<String, Object>> reviewChanges;
      final int revision;
      long lastTouch;
      UUID reviewToken;

      ConfigDraft(UUID owner, String fingerprint, String originalText, String candidateText,
         Map<String, Object> changes, List<Map<String, Object>> reviewChanges, int revision, long now) {
         this.fingerprint = fingerprint;
         this.candidateText = candidateText;
         this.reviewChanges = List.copyOf(reviewChanges);
         this.revision = revision;
         this.lastTouch = now;
      }
   }

   public static final class ConfigConflictException extends RuntimeException implements com.bachcter.velocityconduit.i18n.Text.Localized {
      private final transient com.bachcter.velocityconduit.i18n.Text text;
      public ConfigConflictException(String message) { super(message); this.text = com.bachcter.velocityconduit.i18n.Text.raw(message); }
      public ConfigConflictException(com.bachcter.velocityconduit.i18n.Text text) { super(text.english()); this.text = text; }
      @Override public com.bachcter.velocityconduit.i18n.Text text() { return this.text; }
   }

   /** Result of an immediate Enable/Disable operation. */
   /**
    * The hot switch's result. {@code needsConfirmation}: nothing was written because the definition contains a privileged
    * console/backend action, so turning it on or off goes through a reviewed draft and a console confirmation instead.
    */
   public record ImmediateToggleResult(boolean changed, boolean enabled, ManagedFileWriter.Outcome outcome, boolean needsConfirmation) {
      public ImmediateToggleResult(boolean changed, boolean enabled, ManagedFileWriter.Outcome outcome) {
         this(changed, enabled, outcome, false);
      }
   }


   /** Production wiring: the real reloader, the default session manager and writer. */
   /** Supplies the read-only integration rows shown in the Configs snapshot (M16f); empty by default. */
   public void integrationsView(Supplier<List<Map<String, Object>>> view) {
      this.integrationsView = view == null ? List::of : view;
   }

   public EditorService(Path dataDirectory, Supplier<DraftValidator.Context> context, ManagedFileWriter.Reloader reloader) {
      this(dataDirectory, context, reloader, () -> ManagedFileWriter.DEFAULT_KEEP_BACKUPS);
   }

   /**
    * Production wiring with a live backup-retention source ({@code editor.backups.max-per-file}), so a reload that
    * changes the limit takes effect without rebuilding the writer.
    */
   public EditorService(Path dataDirectory, Supplier<DraftValidator.Context> context, ManagedFileWriter.Reloader reloader, IntSupplier backupRetention) {
      this.dataDirectory = dataDirectory;
      this.context = context;
      this.sessions = new DraftSessionManager();
      this.writer = new ManagedFileWriter(reloader, backupRetention, Clock.systemDefaultZone());
      this.sources = new EditorSourceRegistry(dataDirectory);
      this.files = new DefinitionFileManager(dataDirectory, this.writer, this.sources);
      this.backups = dataDirectory == null || writer == null ? null : new BackupService(dataDirectory, this.writer, context, Clock.systemDefaultZone());
   }

   /** Wiring with explicit session manager and writer (tests, custom timeout, injected clock). */
   public EditorService(Path dataDirectory, Supplier<DraftValidator.Context> context, DraftSessionManager sessions, ManagedFileWriter writer) {
      this.dataDirectory = dataDirectory;
      this.context = context;
      this.sessions = sessions;
      this.writer = writer;
      this.sources = new EditorSourceRegistry(dataDirectory);
      this.files = new DefinitionFileManager(dataDirectory, this.writer, this.sources);
      this.backups = dataDirectory == null || writer == null ? null : new BackupService(dataDirectory, this.writer, context, Clock.systemDefaultZone());
   }

   /** The shared backup inventory and restore service used by Chat and Weditor; null in read-only fixtures that have no data directory or writer. */
   public BackupService backups() {
      return this.backups;
   }

   public DefinitionFileManager files() {
      return this.files;
   }

   /** The writer every editor save goes through (M15b imports use its batch method). */
   public ManagedFileWriter writer() {
      return this.writer;
   }

   public EditorSourceRegistry sources() {
      return this.sources;
   }

   public DraftSessionManager sessions() {
      return this.sessions;
   }

   /** The rest of the loaded configuration a draft is validated (and browsed) against; reads live on every call. */
   public DraftValidator.Context context() {
      return this.context.get();
   }

   /**
    * Opens the admin's draft for a target. Requires the edit permission. Reads the managed file into memory and
    * records its fingerprint; a brand-new managed file yields an empty draft.
    */
   public synchronized DraftSession open(EditorActor actor, DraftTarget target) throws Exception {
      this.expireConfigDraft(actor.id());
      if (this.configDrafts.containsKey(actor.id())) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.finishDiscardConfigsDraftBefore"));
      }
      requireEdit(actor);
      DraftTarget resolved = this.resolve(target);
      Path file = resolved.file();
      String fingerprint = ManagedFileWriter.fingerprint(file);
      byte[] sourceBytes = Files.exists(file) ? Files.readAllBytes(file) : new byte[0];
      String fingerprintAfterRead = ManagedFileWriter.fingerprint(file);
      if (!Objects.equals(fingerprint, fingerprintAfterRead)
         || (fingerprint != null && !fingerprint.startsWith(ManagedFileWriter.sha256(sourceBytes) + ":"))) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.yamlFileChangedWhileEditor"));
      }

      String originalSourceText = new String(sourceBytes, StandardCharsets.UTF_8);
      YamlDocument document = DraftDocuments.load(sourceBytes);
      return this.sessions.open(actor.id(), resolved, document, fingerprint, originalSourceText);
   }

   /** The whole file as a save of this draft writes it: what was not edited keeps its own lines and comments. */
   static String textToSave(DraftSession session) {
      return session.textToSave();
   }

   /** M30: a saved definition's file, read as it is on disk; nothing is opened or written. */
   public record SavedSource(DraftTarget target, YamlDocument document, String text) {
   }

   /** M30: reads the saved file of a definition for a dry run of what is saved (Weditor without a draft). */
   public SavedSource readSaved(EditorActor actor, DraftTarget target) throws Exception {
      if (!EditorPermission.canBrowse(actor)) {
         throw new EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.youDoHavePermissionBrowse"));
      }
      DraftTarget resolved = this.resolve(target);
      byte[] bytes = Files.exists(resolved.file()) ? Files.readAllBytes(resolved.file()) : new byte[0];
      return new SavedSource(resolved, DraftDocuments.load(bytes), new String(bytes, StandardCharsets.UTF_8));
   }

   /** Opens an Add-to-file draft with the explicit append-only policy carried by its server-validated target. */
   public DraftSession openForCreate(EditorActor actor, DraftTarget target) throws Exception {
      requireEdit(actor);
      if (target == null || !target.allowManualAppend()) {
         throw new EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.targetApprovedAppendFileDraft"));
      }
      return this.open(actor, target);
   }

   /** Read-only snapshot for the Weditor Configs tab. All writable paths are server-defined. */
   public synchronized Map<String, Object> configSnapshot(EditorActor actor) throws Exception {
      if (!EditorPermission.canBrowse(actor)) {
         throw new EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.youDoHavePermissionBrowse"));
      }
      this.expireConfigDraft(actor.id());
      Path file = this.configFile();
      String fingerprint = ManagedFileWriter.fingerprint(file);
      byte[] bytes = Files.readAllBytes(file);
      if (fingerprint == null || !Objects.equals(fingerprint, ManagedFileWriter.fingerprint(file))
         || !fingerprint.startsWith(ManagedFileWriter.sha256(bytes) + ":")) {
         throw new ConfigConflictException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configYamlChangedWhileWas"));
      }

      YamlDocument document = DraftDocuments.load(bytes);
      Problems problems = new Problems();
      ChainSettings chain = ConfigManager.parseChain(document, problems);
      int retention = ConfigManager.parseBackupRetention(document, problems);
      WebConfig web = WebConfig.parse(document, problems);
      WebLook look = WebLook.parse(document, problems);

      Map<String, Object> effective = new LinkedHashMap<>();
      java.time.Duration parsedPruneAfter = ConfigManager.parsePruneAfter(document.get("state.prune-after"), problems);
      effective.put("state.prune-after", parsedPruneAfter == null ? "off" : displayDuration(parsedPruneAfter.toMillis()));
      java.time.Duration keepRuns = ConfigManager.parseKeepRuns(document.get(ConfigManager.KEEP_RUNS), problems);
      effective.put(ConfigManager.KEEP_RUNS, keepRuns == null ? "off" : displayDuration(keepRuns.toMillis()));
      effective.put("chain.max-depth", chain.maxDepth());
      effective.put("chain.max-runs", chain.maxRuns());
      effective.put("chain.retries", chain.retries());
      effective.put("chain.retry-delay", displayDuration(chain.retryDelayMillis()));
      effective.put("editor.backups.max-per-file", retention);
      com.bachcter.velocityconduit.i18n.LanguageCatalog catalog = this.languageCatalog();
      com.bachcter.velocityconduit.i18n.Messages.Settings languageSettings = ConfigManager.parseLanguageSettings(document, catalog, new Problems());
      effective.put("language.default", languageSettings.defaultLanguage());
      effective.put("language.follow-client", languageSettings.followClient());
      putLook(effective, look);

      Map<String, Object> fields = new LinkedHashMap<>();
      Map<String, Object> explicit = new LinkedHashMap<>();
      Map<String, Object> editable = new LinkedHashMap<>();
      for (String key : CONFIG_EDITABLE_KEYS) {
         boolean present = document.contains(key);
         Object raw = document.get(key);
         boolean scalar = raw != null && !(raw instanceof Section) && !(raw instanceof Map<?, ?>) && !(raw instanceof List<?>);
         explicit.put(key, present);
         editable.put(key, present && scalar);
         if (!present || raw == null || !scalar) {
            fields.put(key, effective.get(key));
         } else if ((key.equals("state.prune-after") || key.equals(ConfigManager.KEEP_RUNS)) && Boolean.FALSE.equals(raw)) {
            fields.put(key, "off");
         } else {
            fields.put(key, displayConfigValue(raw));
         }
      }

      Map<String, Object> defaults = new LinkedHashMap<>();
      defaults.put("state.prune-after", "off");
      defaults.put(ConfigManager.KEEP_RUNS, "30d");
      defaults.put("chain.max-depth", ChainSettings.DEFAULTS.maxDepth());
      defaults.put("chain.max-runs", ChainSettings.DEFAULTS.maxRuns());
      defaults.put("chain.retries", ChainSettings.DEFAULTS.retries());
      defaults.put("chain.retry-delay", "1s");
      defaults.put("editor.backups.max-per-file", ManagedFileWriter.DEFAULT_KEEP_BACKUPS);
      defaults.put("language.default", com.bachcter.velocityconduit.i18n.LanguageCatalog.DEFAULT_LANGUAGE);
      defaults.put("language.follow-client", true);
      putLook(defaults, WebLook.DEFAULTS);

      Map<String, Object> webValues = new LinkedHashMap<>();
      webValues.put("enabled", web.enabled());
      webValues.put("bind", web.bind());
      webValues.put("port", web.port());
      webValues.put("public-base-url", web.publicBaseUrl());
      webValues.put("session-ttl", displayDuration(web.sessionTtlMillis()));
      webValues.put("pairing-ttl", displayDuration(web.pairingTtlMillis()));
      webValues.put("apply-ttl", displayDuration(web.applyTtlMillis()));
      webValues.put("idle-timeout", displayDuration(web.idleTimeoutMillis()));
      webValues.put("allow-lan-http", web.allowLanHttp());
      webValues.put("lan-hosts", web.lanHosts());
      webValues.put("allow-insecure-http", web.allowInsecureHttp());
      webValues.put("trusted-proxies", web.trustedProxies());
      webValues.put("short-code", web.shortCode());
      webValues.put("mode", web.mode());
      webValues.put("relay", web.relayConfigured() ? web.relayUrl() : "off");

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("fingerprint", fingerprint);
      out.put("languages", catalog.languages().stream().map(language -> {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("code", language.code());
         row.put("name", language.name());
         return row;
      }).toList());
      out.put("fields", fields); // Stored scalar values are editable; invalid stored values stay visible so operators can correct them.
      out.put("effective", effective);
      out.put("defaults", defaults);
      out.put("explicit", explicit);
      out.put("editable", editable);
      out.put("diagnostics", problems.entries().stream().map(Object::toString).toList());
      // The same diagnostics with their message keys, so Weditor can show them in the reader's language.
      out.put("diagnosticTexts", problems.entries().stream().map(entry -> {
         Map<String, Object> row = new java.util.LinkedHashMap<>();
         row.put("where", entry.where());
         row.put("text", (entry.text() == null ? com.bachcter.velocityconduit.i18n.Text.raw(entry.message()) : entry.text()).toJson());
         return row;
      }).toList());
      out.put("hasErrors", problems.hasErrors());
      out.put("web", webValues);
      out.put("look", look.toMap()); // as the page got it: after an apply it can put on the new one at once
      // M16f: a read-only description of the integrations (state, version, what each provides, who depends on it).
      List<Map<String, Object>> integrationRows = List.of();
      try {
         integrationRows = this.integrationsView.get();
      } catch (RuntimeException ignored) {
         // A faulty view must never break the Configs page.
      }

      out.put("integrations", integrationRows);
      boolean canEditPermission = EditorPermission.canEdit(actor);
      boolean hasDefinitionDraft = this.sessions.hasAny(actor.id());
      out.put("canEditPermission", canEditPermission);
      out.put("hasDefinitionDraft", hasDefinitionDraft);
      out.put("canEdit", canEditPermission && !hasDefinitionDraft);
      ConfigDraft draft = this.configDrafts.get(actor.id());
      out.put("draft", draft == null ? null : configDraftView(draft));
      out.put("formatPolicy", "Legacy, Raw and MiniMessage are detected per message");
      return out;
   }

   /** Creates a detached Configs draft by patching only server-allow-listed scalar fields. */
   public synchronized Map<String, Object> openConfigDraft(EditorActor actor, String expectedFingerprint,
      Map<String, Object> requestedChanges) throws Exception {
      requireEdit(actor);
      this.expireConfigDraft(actor.id());
      if (this.sessions.hasAny(actor.id())) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.finishDiscardCommandsTriggersDraft"));
      }
      if (expectedFingerprint == null || expectedFingerprint.isBlank()) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configFingerprintRequiredRefreshConfigs"));
      }
      if (requestedChanges == null || requestedChanges.isEmpty() || requestedChanges.size() > CONFIG_EDITABLE_KEYS.size()) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.chooseAtLeastOneSupported"));
      }

      Path file = this.configFile();
      String fingerprint = ManagedFileWriter.fingerprint(file);
      byte[] originalBytes = Files.readAllBytes(file);
      if (!Objects.equals(fingerprint, expectedFingerprint)
         || !Objects.equals(fingerprint, ManagedFileWriter.fingerprint(file))
         || !fingerprint.startsWith(ManagedFileWriter.sha256(originalBytes) + ":")) {
         throw new ConfigConflictException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configYamlChangedSinceWas"));
      }
      String originalText = new String(originalBytes, StandardCharsets.UTF_8);
      YamlDocument document = DraftDocuments.load(originalBytes);
      Map<String, Object> changes = normalizeConfigChanges(requestedChanges, this.languageCatalog());
      Map<String, Object> before = new LinkedHashMap<>();
      List<Map<String, Object>> reviewChanges = new ArrayList<>();
      for (Map.Entry<String, Object> change : changes.entrySet()) {
         String key = change.getKey();
         if (!document.contains(key) || document.get(key) == null) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.safeSourcePreservingEditRequires", "key", key));
         }
         Object prior = document.get(key);
         before.put(key, displayConfigValue(prior));
         document.set(key, change.getValue());
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("key", key);
         item.put("before", displayConfigValue(prior));
         item.put("after", displayConfigValue(change.getValue()));
         reviewChanges.add(item);
      }

      requireValidConfig(document.dump().getBytes(StandardCharsets.UTF_8));
      String serialized = document.dump();
      String candidateText = YamlSourcePatcher.preserveScalarEdits(originalText, serialized)
         .orElseThrow(() -> new com.bachcter.velocityconduit.i18n.Text.Refusal(
            com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configYamlStructureCannotPatched")));
      byte[] candidateBytes = candidateText.getBytes(StandardCharsets.UTF_8);
      requireValidConfig(candidateBytes);

      ConfigDraft previous = this.configDrafts.get(actor.id());
      int revision = previous == null ? 1 : previous.revision + 1;
      ConfigDraft draft = new ConfigDraft(actor.id(), fingerprint, originalText, candidateText,
         changes, reviewChanges, revision, System.currentTimeMillis());
      this.configDrafts.put(actor.id(), draft);
      return configDraftView(draft);
   }

   /** Issues a one-time review token bound to the actor, config fingerprint, and draft revision. */
   public synchronized Map<String, Object> reviewConfigDraft(EditorActor actor) throws Exception {
      requireEdit(actor);
      ConfigDraft draft = this.configDraft(actor);
      String current = ManagedFileWriter.fingerprint(this.configFile());
      if (!Objects.equals(current, draft.fingerprint)) {
         this.configDrafts.remove(actor.id());
         throw new ConfigConflictException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configYamlChangedSinceDraft"));
      }
      draft.reviewToken = UUID.randomUUID();
      draft.lastTouch = System.currentTimeMillis();
      Map<String, Object> out = configDraftView(draft);
      out.put("reviewToken", draft.reviewToken.toString());
      out.put("confirmed", false);
      out.put("warning", "Only the listed config fields will change. Web Editor Connection & Security settings are read-only.");
      return out;
   }

   /** Saves only the reviewed Configs draft via the shared backup/write/reload/rollback protocol. */
   public synchronized ManagedFileWriter.Outcome applyConfigDraft(EditorActor actor, int revision, String reviewToken,
      boolean confirmed) throws Exception {
      requireEdit(actor);
      if (!confirmed) throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.explicitConfirmationRequiredBeforeApplying"));
      ConfigDraft draft = this.configDraft(actor);
      if (draft.revision != revision || draft.reviewToken == null || reviewToken == null
         || !draft.reviewToken.toString().equals(reviewToken)) {
         throw new ConfigConflictException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configsReviewStaleAlreadyUsed"));
      }
      draft.reviewToken = null; // Single-use even when the writer later refuses a stale fingerprint.
      if (!Objects.equals(ManagedFileWriter.fingerprint(this.configFile()), draft.fingerprint)) {
         this.configDrafts.remove(actor.id());
         throw new ConfigConflictException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configYamlChangedSinceReview"));
      }
      byte[] bytes = draft.candidateText.getBytes(StandardCharsets.UTF_8);
      ManagedFileWriter.Outcome outcome = this.writer.save(this.configFile(), bytes, draft.fingerprint, EditorService::validateConfigBytes);
      if (outcome.saved()) {
         this.configDrafts.remove(actor.id());
      } else {
         draft.lastTouch = System.currentTimeMillis();
      }
      return outcome;
   }

   public synchronized boolean discardConfigDraft(EditorActor actor) {
      requireEdit(actor);
      return this.configDrafts.remove(actor.id()) != null;
   }

   private ConfigDraft configDraft(EditorActor actor) {
      this.expireConfigDraft(actor.id());
      ConfigDraft draft = this.configDrafts.get(actor.id());
      if (draft == null) throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.thereNoOpenConfigsDraft"));
      draft.lastTouch = System.currentTimeMillis();
      return draft;
   }

   private void expireConfigDraft(UUID owner) {
      ConfigDraft draft = this.configDrafts.get(owner);
      if (draft != null && System.currentTimeMillis() - draft.lastTouch > DraftSessionManager.DEFAULT_TIMEOUT_MILLIS) {
         this.configDrafts.remove(owner);
      }
   }

   private static Map<String, Object> configDraftView(ConfigDraft draft) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("revision", draft.revision);
      out.put("fingerprint", draft.fingerprint);
      out.put("changes", draft.reviewChanges);
      return out;
   }

   /** The languages the server can offer: the bundled ones and those in lang/. Never throws. */
   private com.bachcter.velocityconduit.i18n.LanguageCatalog languageCatalog() {
      try {
         if (this.dataDirectory != null) {
            return com.bachcter.velocityconduit.i18n.LanguageCatalog.load(this.dataDirectory.resolve(com.bachcter.velocityconduit.i18n.LanguageCatalog.FOLDER), new Problems());
         }
      } catch (RuntimeException ignored) {
         // Fall back to the bundled languages.
      }
      return com.bachcter.velocityconduit.i18n.LanguageCatalog.bundled();
   }

   private static Map<String, Object> normalizeConfigChanges(Map<String, Object> requested, com.bachcter.velocityconduit.i18n.LanguageCatalog catalog) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<String, Object> entry : requested.entrySet()) {
         String key = entry.getKey();
         Object raw = entry.getValue();
         if (!CONFIG_EDITABLE_KEYS.contains(key)) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configurationFieldReadOnlySupported", "key", key));
         }
         if (key.equals("language.follow-client") || key.equals(WebLook.ANIMATIONS) || key.equals(WebLook.SLIDING) || key.equals(WebLook.GAME_PICTURES)) {
            if (!(raw instanceof Boolean flag)) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configBoolean", "key", key));
            }
            out.put(key, flag);
         } else if (key.equals("language.default")) {
            String code = raw instanceof String text ? text.trim().toLowerCase(java.util.Locale.ROOT) : "";
            if (code.isEmpty() || catalog.language(code).isEmpty()) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configLanguage", "key", key));
            }
            out.put(key, code);
         } else if (key.equals(WebLook.NORMAL) || key.equals(WebLook.WARNING) || key.equals(WebLook.CRITICAL)) {
            String colour = raw instanceof String text ? WebLook.colour(text) : null;
            if (colour == null) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configColour", "key", key));
            }
            out.put(key, colour);
         } else if (key.equals(WebLook.GROW_TIME)) {
            if (!(raw instanceof String text) || WebLook.growTime(text) < 0L) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configGrowTime", "key", key));
            }
            out.put(key, text.trim());
         } else if (key.equals(ConfigManager.KEEP_RUNS)) {
            Problems found = new Problems();
            if (raw instanceof String text) {
               ConfigManager.parseKeepRuns(text, found);
            }

            if (!(raw instanceof String) || found.size() > 0) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configKeepRuns", "key", key));
            }
            out.put(key, ((String) raw).isBlank() ? "off" : ((String) raw).trim());
         } else if (key.equals("state.prune-after") || key.equals("chain.retry-delay")) {
            if (!(raw instanceof String text) || text.isBlank() || text.length() > 64 || text.contains("\n") || text.contains("\r")) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.singleLineDurationValue", "key", key));
            }
            out.put(key, text.trim());
         } else {
            if (!(raw instanceof Number number)) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.wholeNumber", "key", key));
            }
            double value = number.doubleValue();
            if (!Double.isFinite(value) || value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.wholeNumber", "key", key));
            }
            int integer = (int)value;
            int min = switch (key) {
               case "chain.max-depth" -> 1;
               case "chain.max-runs" -> ChainSettings.NO_LIMIT;
               case "chain.retries" -> 0;
               case "editor.backups.max-per-file" -> ManagedFileWriter.MIN_KEEP_BACKUPS;
               default -> Integer.MIN_VALUE;
            };
            int max = switch (key) {
               case "chain.max-depth" -> ChainSettings.MAX_DEPTH_LIMIT;
               case "chain.max-runs" -> ChainSettings.MAX_RUNS_LIMIT;
               case "chain.retries" -> ChainSettings.MAX_RETRIES_LIMIT;
               case "editor.backups.max-per-file" -> ManagedFileWriter.MAX_KEEP_BACKUPS;
               default -> Integer.MAX_VALUE;
            };
            if (integer < min || integer > max) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.between", "key", key, "min", min, "max", max));
            }
            out.put(key, integer);
         }
      }
      return out;
   }

   private static Problems validateConfigBytes(byte[] bytes) {
      Problems problems = new Problems();
      try {
         YamlDocument document = DraftDocuments.load(bytes);
         ConfigManager.parsePruneAfter(document.get("state.prune-after"), problems);
         ConfigManager.parseChain(document, problems);
         ConfigManager.parseBackupRetention(document, problems);
         Object rawRetention = document.get("editor.backups.max-per-file");
         if (rawRetention != null) {
            Integer retention = null;
            if (rawRetention instanceof Number number) {
               double value = number.doubleValue();
               if (Double.isFinite(value) && value == Math.rint(value) && value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
                  retention = (int)value;
               }
            } else if (!(rawRetention instanceof Boolean)) {
               try { retention = Integer.parseInt(String.valueOf(rawRetention).trim()); }
               catch (NumberFormatException ignored) { retention = null; }
            }
            if (retention == null || retention < ManagedFileWriter.MIN_KEEP_BACKUPS || retention > ManagedFileWriter.MAX_KEEP_BACKUPS) {
               problems.error("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.editorBackupsMaxPerFile", "minKeepBackups", ManagedFileWriter.MIN_KEEP_BACKUPS, "maxKeepBackups", ManagedFileWriter.MAX_KEEP_BACKUPS));
            }
         }
         WebConfig.parse(document, problems);
      } catch (Exception e) {
         problems.error("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.couldParsedSafely", "message", (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
      }
      return problems;
   }

   private static void requireValidConfig(byte[] bytes) {
      Problems problems = validateConfigBytes(bytes);
      if (problems.hasErrors()) {
         String message = problems.entries().stream().filter(entry -> entry.level() == Problems.Level.ERROR)
            .map(Problems.Entry::toString).limit(8).reduce((left, right) -> left + "; " + right).orElse("invalid config.yaml");
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configYamlValidationFailed", "message", message));
      }
   }

   private Path configFile() throws IOException {
      if (this.dataDirectory == null) throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configurationStorageUnavailableEditorFixture"));
      Path root = this.dataDirectory.toAbsolutePath().normalize();
      Path file = root.resolve("config.yaml").normalize();
      if (!file.startsWith(root) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.configYamlMissingRegularFile"));
      }
      return file;
   }

   private static void putLook(Map<String, Object> values, WebLook look) {
      values.put(WebLook.NORMAL, look.normal());
      values.put(WebLook.WARNING, look.warning());
      values.put(WebLook.CRITICAL, look.critical());
      values.put(WebLook.GROW_TIME, look.growTime());
      values.put(WebLook.ANIMATIONS, look.animations());
      values.put(WebLook.SLIDING, look.sliding());
      values.put(WebLook.GAME_PICTURES, look.gamePictures());
   }

   private static Object displayConfigValue(Object value) {
      if (value == null) return "(unset)";
      if (value instanceof String || value instanceof Number || value instanceof Boolean) return value;
      if (value instanceof List<?>) return value;
      return String.valueOf(value);
   }

   private static String displayDuration(long millis) {
      if (millis % 3_600_000L == 0) return (millis / 3_600_000L) + "h";
      if (millis % 60_000L == 0) return (millis / 60_000L) + "m";
      if (millis % 1_000L == 0) return (millis / 1_000L) + "s";
      return millis + "ms";
   }

   /** Validates the admin's own draft in context. Marks it VALIDATED when the parser reports no errors. */
   public DraftValidator.Result validate(EditorActor actor, DraftSession session) {
      this.requireOwner(actor, session);
      DraftValidator.Result result = DraftValidator.validate(session, this.context.get());
      if (result.ok()) {
         session.markValidated(this.sessions.now());
      }

      return result;
   }

   /**
    * Saves the admin's validated draft. Requires the edit permission, ownership, a VALIDATED state, the privileged
    * permission for privileged actions, and a fresh single-use confirmation for the current revision.
    */
   public ManagedFileWriter.Outcome save(EditorActor actor, DraftSession session, DraftSession.Confirmation confirmation) {
      this.requireOwner(actor, session);
      if (DraftInspector.hasPrivilegedActions(session) && !EditorPermission.canUsePrivileged(actor)) {
         return ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.draftContainsPrivilegedConsoleAction"));
      }

      // Atomic state check + confirmation consumption + SAVING transition: a concurrent cancel, timeout sweep or
      // second confirm can no longer interleave between the checks above and the disk write (issue #7 item 4).
      switch (session.beginSave(confirmation, this.sessions.now())) {
         case NOT_VALIDATED -> {
            return ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.draftValidatedBeforeCanSaved"));
         }

         case STALE -> {
            return ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.confirmationStaleAlreadyUsedRe"));
         }

         case OK -> {
         }
      }

      String outputText = textToSave(session);
      byte[] bytes = outputText.getBytes(StandardCharsets.UTF_8);
      DraftTarget target = session.target();
      String targetName = target.file().getFileName().toString();
      // Only explicit creation intent or an existing manifest record can retain editor provenance. For a record that
      // no longer matches disk, this save is reachable only through the normal confirmation flow; after the
      // confirmed write succeeds, refresh the record to the bytes and file identity that were actually committed.
      boolean sourceWasVerifiedBeforeSave =
         this.sources.classify(target.kind(), targetName) == TargetPolicy.Source.MANAGED;
      boolean refreshEditorOwnership = (target.editorManagedCreation() && session.baseFingerprint() == null)
         || this.sources.hasRecord(target.kind(), targetName);
      Supplier<DraftValidator.Context> current = this.context;
      ManagedFileWriter.Validator validator = serialised -> DraftValidator.validate(current.get(), target, serialised).problems();
      ManagedFileWriter.Outcome outcome = this.writer.save(target.file(), bytes, session.baseFingerprint(), validator);
      if (outcome.saved()) {
         if (refreshEditorOwnership) {
            try {
               this.sources.markEditor(target.kind(), targetName, sourceWasVerifiedBeforeSave);
            } catch (Exception provenanceError) {
               // The file is already committed. If provenance cannot be refreshed, policy fails closed: the file
               // counts as written by hand, and renaming or deleting it asks, rather than trusting a stale record.
               com.bachcter.velocityconduit.i18n.Text warning = com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.ownershipUnverified",
                  "error", provenanceError.getMessage() == null ? provenanceError.getClass().getSimpleName() : provenanceError.getMessage());
               outcome = new ManagedFileWriter.Outcome(
                  true, outcome.backup(), outcome.problems(), outcome.report(), outcome.error(), warning.english(), outcome.errorText(), warning
               );
            }
         }
         session.close();
         this.sessions.closed(session);
      } else {
         session.markFailed(this.sessions.now());
      }

      return outcome;
   }


   /**
    * Applies the single-field enabled switch directly to a live definition, without creating a draft.
    * This remains a normal safe write: it fingerprints the source, validates the exact output bytes, creates a backup,
    * atomically writes, reloads, and rolls back if the reload rejects the file.
    */
   public ImmediateToggleResult setEnabledImmediately(EditorActor actor, DraftTarget requestedTarget, boolean enabled) {
      this.requireEdit(actor);
      if (requestedTarget == null || requestedTarget.kind() == null || requestedTarget.name() == null) {
         return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.liveDefinitionTargetRequired")));
      }
      if (this.dataDirectory == null || this.writer == null) {
         return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.immediateEnableDisableUnavailableRead")));
      }

      try {
         DraftTarget target = this.resolve(requestedTarget);
         String filename = target.file().getFileName() == null ? "" : target.file().getFileName().toString();
         if (!filename.matches("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)")) {
            return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.definitionDoesResolveAllowedYaml")));
         }

         Path root = this.dataDirectory.toAbsolutePath().normalize();
         Path kindDirectory = root.resolve(target.kind().directory()).normalize();
         Path file = kindDirectory.resolve(filename).normalize();
         if (!target.file().toAbsolutePath().normalize().equals(file)
            || !file.getParent().equals(kindDirectory)
            || Files.isSymbolicLink(kindDirectory)
            || Files.isSymbolicLink(file)
            || !Files.isDirectory(kindDirectory, LinkOption.NOFOLLOW_LINKS)
            || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.liveYamlSourceMissingOutside")));
         }

         Path realRoot = root.toRealPath();
         if (!kindDirectory.toRealPath().equals(realRoot.resolve(target.kind().directory()))) {
            return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.yamlSourceDirectoryTrustedLocal")));
         }

         String fingerprint = ManagedFileWriter.fingerprint(file);
         byte[] originalBytes = Files.readAllBytes(file);
         String fingerprintAfterRead = ManagedFileWriter.fingerprint(file);
         if (fingerprint == null || !Objects.equals(fingerprint, fingerprintAfterRead)
            || !fingerprint.startsWith(ManagedFileWriter.sha256(originalBytes) + ":")) {
            return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.yamlSourceChangedWhileEnable")));
         }

         YamlDocument document = DraftDocuments.load(originalBytes);
         var section = DraftRoutes.section(document, target.kind(), target.name());
         if (section == null) {
            return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.liveDefinitionNoLongerExists")));
         }
         if (DefinitionCatalog.isEnabled(section) == enabled) {
            return new ImmediateToggleResult(false, enabled,
               new ManagedFileWriter.Outcome(true, null, new com.bachcter.velocityconduit.util.Problems(), null, null, null));
         }
         if (DraftInspector.hasPrivilegedActions(section)) {
            // Both directions: switching a definition with console/backend actions on or off is a privileged change, so
            // it is never written here. The caller opens the same one-field change as a draft and asks for the console
            // confirmation (Weditor: the one-time apply code; chat: the second confirmation).
            return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of(
               "diag.editorService.toggleNeedsConfirmation", "kind", com.bachcter.velocityconduit.i18n.Text.of(target.kind() == DraftTarget.Kind.COMMAND ? "chat.kind.command" : "chat.kind.trigger"))), true);
         }

         section.set("enabled", enabled);
         String originalText = new String(originalBytes, StandardCharsets.UTF_8);
         String serialized = document.dump();
         String outputText = YamlSourcePatcher.insertBooleanField(
            originalText, target.kind().directory(), target.name(), "enabled", enabled
         ).orElseGet(() -> YamlSourcePatcher.preserveScalarEdits(originalText, serialized).orElse(serialized));
         byte[] outputBytes = outputText.getBytes(StandardCharsets.UTF_8);
         Supplier<DraftValidator.Context> current = this.context;
         ManagedFileWriter.Validator validator = bytes -> DraftValidator.validate(current.get(), target, bytes).problems();
         boolean sourceWasVerifiedBeforeSave = this.sources.classify(target.kind(), filename) == TargetPolicy.Source.MANAGED;
         boolean refreshEditorOwnership = this.sources.hasRecord(target.kind(), filename);
         // A run of switches shares one backup: the state before the first of them (see ManagedFileWriter.saveToggle).
         ManagedFileWriter.Outcome outcome = this.writer.saveToggle(file, outputBytes, fingerprint, validator);
         if (outcome.saved() && refreshEditorOwnership) {
            try {
               this.sources.markEditor(target.kind(), filename, sourceWasVerifiedBeforeSave);
            } catch (Exception provenanceError) {
               com.bachcter.velocityconduit.i18n.Text warning = com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.ownershipUnverified",
                  "error", provenanceError.getMessage() == null ? provenanceError.getClass().getSimpleName() : provenanceError.getMessage());
               outcome = new ManagedFileWriter.Outcome(
                  true, outcome.backup(), outcome.problems(), outcome.report(), outcome.error(), warning.english(), outcome.errorText(), warning
               );
            }
         }
         return new ImmediateToggleResult(outcome.saved(), enabled, outcome);
      } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
         throw e;
      } catch (Exception e) {
         String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
         return new ImmediateToggleResult(false, enabled, ManagedFileWriter.Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.couldToggleLiveDefinition", "message", message)));
      }
   }

   /** Discards the admin's draft (cancel, disconnect, timeout), only if {@code session} is still the current one. */
   public boolean cancel(EditorActor actor, DraftSession session) {
      this.requireOwner(actor, session);
      return this.sessions.discard(actor.id(), session);
   }

   private DraftTarget resolve(DraftTarget target) {
      if (target.file().isAbsolute()) {
         return target;
      }

      return new DraftTarget(
         target.kind(), target.name(), this.dataDirectory.resolve(target.file()),
         target.allowManualAppend(), target.editorManagedCreation()
      );
   }

   private void requireEdit(EditorActor actor) {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.youDoHavePermissionEdit", "edit", EditorPermission.EDIT));
      }
   }

   private void requireOwner(EditorActor actor, DraftSession session) {
      this.requireEdit(actor);
      if (session == null || !session.admin().equals(actor.id())) {
         throw new EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.draftBelongsAnotherAdmin"));
      }

      if (session.state() == DraftSession.State.CLOSED) {
         throw new EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorService.draftNoLongerOpen"));
      }
   }

   /** Thrown when a callback is not allowed; the chat layer turns it into a message. */
   public static final class EditorPermissionException extends RuntimeException implements com.bachcter.velocityconduit.i18n.Text.Localized {
      private final transient com.bachcter.velocityconduit.i18n.Text text;

      public EditorPermissionException(String message) {
         super(message);
         this.text = com.bachcter.velocityconduit.i18n.Text.raw(message);
      }

      public EditorPermissionException(com.bachcter.velocityconduit.i18n.Text text) {
         super(text.english());
         this.text = text;
      }

      @Override
      public com.bachcter.velocityconduit.i18n.Text text() {
         return this.text;
      }
   }
}
