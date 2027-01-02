package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.schema.CommandSchema;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.route.Route;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * The chat browser and basic CRUD of M8b, layered on the M8a foundation. It is deliberately free of any Velocity or
 * Adventure type so the whole browsing/CRUD logic is testable on its own; the {@code EditorCommand} in the commands
 * package only renders what this returns and turns clicks into calls.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>every entry point checks the browse permission, every state-changing operation the edit permission;</li>
 *   <li>any server-resolved YAML source within the commands/triggers allow-list can be edited; default and manual
 *       sources retain their origin labels and require the web apply-token confirmation policy;</li>
 *   <li>a new or copied definition starts disabled, so a half-filled draft can never take effect accidentally;</li>
 *   <li>name conflicts are detected before any file is touched, with a pointer at the file already using the name.</li>
 * </ul>
 *
 * <p>Each operation produces a {@link DraftSession} that has already been validated through the real parsers. Nothing
 * is written until {@link EditorService#save} runs with a fresh confirmation token, so cancel and timeout simply
 * discard the draft.
 */
public final class EditorBrowser {
   /** Presentation-only sets used to tell "fields" from "extra fields (kept)" in the detail view. */
   private static final Set<String> KNOWN_COMMAND_FIELDS = Set.of(
      "type", "command", "aliases", "enabled", "permission", "cooldown", "sound", "message", "view_permission", "to-run", "actions", "subcommands", "while-running"
   );
   private static final Set<String> KNOWN_TRIGGER_FIELDS = Set.of(
      "on", "enabled", "actions", "from", "to", "conditions", "proxy_conditions", "once", "cooldown", "max_times",
      "then", "every", "start", "scope", "at", "days", "dates", "timezone", "words", "channel", "cookie", "after", "on_failure", "on_error", "commands", "cancel", "arguments", "pack_status", "external", "while-running"
   );

   /**
    * The longest accepted definition name (M10 add). The parser only fixes the allowed characters, so the editor adds a
    * sane upper bound of its own: a name becomes a YAML key and an apply-code target, so an unbounded value is refused
    * before any draft or file is touched.
    */
   public static final int MAX_NAME_LENGTH = 64;

   private final EditorService service;
   private final Supplier<DefinitionCatalog> catalog;

   private volatile java.util.function.BiPredicate<java.util.UUID, DraftSession> replaceableDraft = (actor, session) -> false;

   private final RegistrySet registries;
   private final TriggerSchema triggerSchema;

   /** Uses a fresh built-in {@link RegistrySet}; the plugin composes its own and passes it to the constructor below. */
   public EditorBrowser(EditorService service, Supplier<DefinitionCatalog> catalog) {
      this(service, catalog, RegistrySet.builtIns().build());
   }

   public EditorBrowser(EditorService service, Supplier<DefinitionCatalog> catalog, RegistrySet registries) {
      this.service = service;
      this.catalog = catalog;
      this.registries = registries;
      this.triggerSchema = new TriggerSchema(registries);
   }

   /** The trigger schema over this browser's registries, for adapters that offer event vocabulary. */
   public TriggerSchema triggerSchema() {
      return this.triggerSchema;
   }

   /** The registries this browser offers its vocabulary from; adapters render with the same set. */
   public RegistrySet registries() {
      return this.registries;
   }

   /**
    * M13F F2: declares which Drafts an adapter itself is waiting on and may therefore be superseded by opening another
    * target (for example a chat operation whose Confirm/Cancel buttons are still unanswered). Every other Draft with
    * unsaved edits is protected by {@link DraftSwitchRequiredException}.
    */
   public void replaceableDrafts(java.util.function.BiPredicate<java.util.UUID, DraftSession> policy) {
      this.replaceableDraft = policy == null ? (actor, session) -> false : policy;
   }

   /** A view the chat layer can render. */
   public sealed interface View permits Listing, Detail, DraftView, CommandForm, ActionList, StepList, SubcommandList, PartList, DiffView, FlowView, FlowMapView, DryRunView, BackupGroups, BackupSnapshots, BackupInspect, Failure {
   }

   /** A page of definitions of one kind, already filtered by the query. */
   public record Listing(DraftTarget.Kind kind, String query, Page<DefinitionEntry> page, boolean canEdit) implements View {
   }

   /** One definition's readable detail, with the fields the editor knows and the extra fields it keeps untouched. */
   public record Detail(
      DefinitionEntry entry, List<Field> fields, List<Field> extraFields, boolean canEdit, boolean canEditHere
   ) implements View {
   }

   public record Field(String key, String value) {
   }

   /** The admin's own live draft, for the Drafts section. */
   public record DraftView(DraftTarget.Kind kind, String name, String file, int revision, String state, boolean enabled, boolean enabledChanged, boolean restored, boolean changed, boolean undo, boolean redo) implements View {
   }

   /**
    * A type-specific command form (M8c): only the fields valid for the selected type are offered. Foreign fields are
    * listed separately so the admin can see they are kept.
    *
    * @param conditions      M43c: the conditions as they are written, for the editor that a trigger's have
    * @param conditionSchema what such conditions can be
    */
   public record CommandForm(
      DefinitionEntry entry,
      String type,
      List<String> types,
      List<FormField> fields,
      List<Field> extraFields,
      List<Field> inactiveFields,
      List<ParameterRow> parameters,
      boolean canEditHere,
      List<String> capabilities,
      Object conditions,
      Map<String, Object> conditionSchema,
      List<ActionSlotRegistry.Slot> actionSlots
   ) implements View {
      public CommandForm(
         DefinitionEntry entry, String type, List<String> types, List<FormField> fields, List<Field> extraFields,
         List<Field> inactiveFields, List<ParameterRow> parameters, boolean canEditHere
      ) {
         this(entry, type, types, fields, extraFields, inactiveFields, parameters, canEditHere, List.of(), null, Map.of(), List.of());
      }
   }

   /** M13F F4.4: one parameter parsed from the {@code command} text, for display only; the text stays canonical. */
   public record ParameterRow(String name, String type, boolean optional) {
   }

   /** One form input: its schema, and the definition's current value as text (empty when unset). */
   public record FormField(String key, boolean required, String help, String value, FieldKind kind, boolean formatted, com.bachcter.velocityconduit.editor.schema.FieldOffer offer, boolean common) {
   }

   /**
    * The ordered action list of a sequence command (M8c), with the entry types valid for a command sequence.
    *
    * @param typesInside M43d: the types for a list below a {@code for_each}, where they are others; else empty
    */
   public record ActionList(
      DefinitionEntry entry, String commandType, String listRoute, List<ActionRow> entries, List<String> types, boolean canEditHere, String slot, List<String> typesInside
   ) implements View {
      public ActionList(
         DefinitionEntry entry, String commandType, String listRoute, List<ActionRow> entries, List<String> types, boolean canEditHere
      ) {
         this(entry, commandType, listRoute, entries, types, canEditHere, ActionSlotRegistry.COMMAND_ACTIONS, List.of());
      }
   }

   /**
    * One action entry: its position, type, a one-line summary for the chat, its values, any foreign keys it keeps and
    * what it is set to in one line for the web page ({@link ActionLists#line}).
    */
   public record ActionRow(
      int index, String type, String summary, Map<String, String> fields, List<String> foreignFields, String effect, boolean renderable,
      List<String> textFields, String line, Map<String, Object> conditions, List<RowPart> parts, Map<String, Object> pieces
   ) {
      public ActionRow {
         conditions = conditions == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(conditions));
         parts = parts == null ? List.of() : List.copyOf(parts);
         pieces = pieces == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(pieces));
         textFields = textFields == null ? List.of() : List.copyOf(textFields);
         line = line == null ? "" : line;
      }

      /** M43d: a row without conditions, and no list of actions inside it. */
      public ActionRow(int index, String type, String summary, Map<String, String> fields, List<String> foreignFields, String effect, boolean renderable, List<String> textFields, String line) {
         this(index, type, summary, fields, foreignFields, effect, renderable, textFields, line, Map.of(), List.of(), Map.of());
      }

      /** A row with preview metadata but no player-visible text fields named. */
      public ActionRow(int index, String type, String summary, Map<String, String> fields, List<String> foreignFields, String effect, boolean renderable) {
         this(index, type, summary, fields, foreignFields, effect, renderable, List.of(), summary);
      }

      /** A row without preview metadata: described, never rendered. */
      public ActionRow(int index, String type, String summary, Map<String, String> fields, List<String> foreignFields) {
         this(index, type, summary, fields, foreignFields, ActionTypeRegistry.Preview.OTHER.effect(), false);
      }
   }

   /**
    * M43d: a list of actions inside an action.
    *
    * @param key        the field it belongs to: branches, items, parts, else, otherwise, on_close or actions
    * @param number     which branch, item or part it is, counted from 1; 0 when it is none
    * @param path       where it stands below the action, as {@link ActionPlace} reads it: {@code branches.1.actions}
    * @param conditions what a branch needs to run, as the form for conditions reads it; null when it has none of its own
    * @param weight     how often a branch is drawn; empty when it is not
    * @param there      whether the list stands in the file; a list an action can do without may be missing
    */
   public record RowPart(String key, int number, String path, Object conditions, String weight, boolean there, List<ActionRow> rows) {
   }

   /** M13F F4.2: the numbered steps of a console_command, in the order the parser runs them. Keys are the stored keys. */
   public record StepList(DefinitionEntry entry, List<StepRow> steps, boolean canEditHere) implements View {
   }

   /** One step: its stored key, its three fields as text, and any unknown keys it keeps untouched. */
   public record StepRow(String key, Map<String, String> fields, List<String> foreignFields) {
   }

   /**
    * M13F F4.3: the children of a command's {@code subcommands} mapping, one level deep. {@code malformed} is true when
    * the key exists but is not a mapping; the builder then refuses to write it.
    */
   public record SubcommandList(
      DefinitionEntry entry, List<String> types, List<SubcommandRow> children, boolean malformed, boolean canEditHere
   ) implements View {
   }

   /**
    * One child. {@code inactive} lists keys the parser ignores on a child (its aliases); they are shown as
    * preserved and are never written or removed by the builder.
    */
   public record SubcommandRow(
      String name, String type, Map<String, String> fields, List<String> inactive, List<String> foreignFields
   ) {
   }

   public record Failure(String message, com.bachcter.velocityconduit.i18n.Text text) implements View {
      public Failure(String message) {
         this(message, com.bachcter.velocityconduit.i18n.Text.raw(message));
      }

      public Failure(com.bachcter.velocityconduit.i18n.Text text) {
         this(text.english(), text);
      }

   }

   /** M8-F1: the configuration diff of an open draft against the file it was opened from. */
   public record DiffView(
      DraftTarget.Kind kind, String name, String file, int revision, DraftDiff.Diff diff, List<com.bachcter.velocityconduit.i18n.Text> lineTexts
   ) implements View {
      /** The diff lines in English. */
      public List<String> lines() {
         return this.lineTexts.stream().map(com.bachcter.velocityconduit.i18n.Text::english).toList();
      }
   }

   /** M14: the simple stage-and-chain map of one definition, for the Chat editor. */
   public record FlowMapView(FlowMap.Flow flow, boolean canEdit) implements View {
   }

   /** M8-F1: the static, non-executing execution-flow preview of an open draft. */
   public record FlowView(FlowPreview.Preview preview) implements View {
   }

   /**
    * M9-F2 S3: the contextual dry-run trace of an open draft for the hypothetical facts of a {@link DryRunContext}.
    * Every fact in {@link #context()} is imagined, never read live; {@link #trace()} is a prediction, so it is rendered
    * apart from live state. Building this view never executes an action, writes a file, mutates a draft or a state.
    */
   public record DryRunView(
      DraftTarget.Kind kind, String name, String file, int revision, DryRunContext context, DryRun.Trace trace
   ) implements View {
   }

   /**
    * M12b: a page of backed-up YAML sources of one kind, each grouped by its original target with the snapshot count
    * and newest activity. {@code canEdit} only controls whether the chat layer offers Restore controls; browsing
    * itself is a read-only, browse-permission operation. Fixtures with no backup service never build this record —
    * the chat layer renders {@link Failure} instead.
    */
   public record BackupGroups(DraftTarget.Kind kind, Page<BackupService.Group> page, boolean canEdit) implements View {
   }

   /** M12b: a page of retained snapshots for one backed-up source file, newest first. */
   public record BackupSnapshots(
      DraftTarget.Kind kind, String targetName, Page<BackupService.Backup> page, boolean canEdit
   ) implements View {
   }

   /** M12b: the read-only inspection of one snapshot — target, timestamp, fingerprints and a bounded diff. */
   public record BackupInspect(BackupService.Preview preview, boolean canEdit) implements View {
   }

   /**
    * M10 add: the trigger event/scope settings a web form renders for a new or existing trigger. The event vocabulary and
    * the shown/hidden field rules come straight from {@link TriggerSchema}, so the form offers exactly what the parser
    * accepts. Read-only: it never mutates the draft.
    */
   public record TriggerSettings(
      DefinitionEntry entry,
      List<String> events,
      String scope,
      boolean proxyWide,
      List<String> options,
      List<String> shownFields,
      List<String> hiddenFields,
      Map<String, Object> values,
      List<String> thenTargets,
      String scopeWhen,
      Map<String, String> eventContexts,
      Map<String, List<String>> eventCapabilities,
      List<TriggerSchema.FieldView> fieldSpecs,
      Map<String, Object> conditionSchema,
      List<ActionSlotRegistry.Slot> actionSlots,
      List<String> dedicatedFields,
      Map<String, Map<String, String>> eventInfo
   ) {
   }

   /** A user-facing refusal (bad name, conflict, permission or source validation); the chat layer shows the message. */
   public static class EditorOperationException extends RuntimeException implements com.bachcter.velocityconduit.i18n.Text.Localized {
      private final transient com.bachcter.velocityconduit.i18n.Text text;

      public EditorOperationException(String message) {
         super(message);
         this.text = com.bachcter.velocityconduit.i18n.Text.raw(message);
      }

      public EditorOperationException(com.bachcter.velocityconduit.i18n.Text text) {
         super(text.english());
         this.text = text;
      }

      /** Keeps the translatable text of {@code cause} (a parser refusal, for example) when it has one. */
      public static EditorOperationException of(Throwable cause) {
         return new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of(cause));
      }

      @Override
      public com.bachcter.velocityconduit.i18n.Text text() {
         return this.text;
      }
   }

   /**
    * M13F F2: the revision the caller last saw is not the Draft's current revision, so its mutation was NOT applied.
    * Adapters must not replay a stale operation; they refresh from the current Draft and let the user decide.
    */
   public static final class RevisionConflictException extends EditorOperationException {
      private final int expectedRevision;
      private final int currentRevision;

      public RevisionConflictException(int expectedRevision, int currentRevision) {
         super(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.draftChangedYouSawRevision", "expectedRevision", expectedRevision, "currentRevision", currentRevision));
         this.expectedRevision = expectedRevision;
         this.currentRevision = currentRevision;
      }

      public int expectedRevision() {
         return this.expectedRevision;
      }

      public int currentRevision() {
         return this.currentRevision;
      }
   }

   /**
    * M13F F2: the actor holds a Draft with unsaved edits on another target. Opening the requested target would
    * silently discard that work, so nothing was opened; the adapter offers Apply, Discard or Stay.
    */
   public static final class DraftSwitchRequiredException extends EditorOperationException {
      private final DraftTarget.Kind currentKind;
      private final String currentName;
      private final DraftTarget.Kind requestedKind;
      private final String requestedName;

      public DraftSwitchRequiredException(
         DraftTarget.Kind currentKind, String currentName, DraftTarget.Kind requestedKind, String requestedName
      ) {
         super(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.youHaveUnsavedChangesApply", "currentKind", kindText(currentKind), "currentName", currentName, "requestedKind", kindText(requestedKind), "requestedName", requestedName));
         this.currentKind = currentKind;
         this.currentName = currentName;
         this.requestedKind = requestedKind;
         this.requestedName = requestedName;
      }

      public DraftTarget.Kind currentKind() {
         return this.currentKind;
      }

      public String currentName() {
         return this.currentName;
      }

      public DraftTarget.Kind requestedKind() {
         return this.requestedKind;
      }

      public String requestedName() {
         return this.requestedName;
      }
   }

   /**
    * An operation that has produced a validated draft.
    *
    * @param session    the open draft; validate again before save, then confirm
    * @param validation the result of validating it through the real parsers; {@code ok()} false means show errors
    * @param entry      the affected definition's pre-operation entry, or null for a brand-new name
    */
   public record Operation(DraftSession session, DraftValidator.Result validation, DefinitionEntry entry) {
   }

   public EditorService service() {
      return this.service;
   }

   private ImportService imports;

   /** M15b: the plan-based import of YAML, shared by Weditor and the Chat/console command. */
   public synchronized ImportService imports() {
      if (this.imports == null) {
         this.imports = new ImportService(this.service.files().dataDirectory(), this.catalog, this.service::context, this.service.writer(),
            this.service.sessions(), this.service.sources(), java.time.Clock.systemDefaultZone());
      }
      return this.imports;
   }

   private PresetService presets;

   /** M38b: the bundled presets and the server's own, shared by Weditor and the Chat/console command. */
   public synchronized PresetService presets() {
      if (this.presets == null) {
         this.presets = new PresetService(this.service.files().dataDirectory(), this.service::context, this.service.writer(), this::imports,
            id -> this.integrationView.apply(id), this::actionRow);
      }
      return this.presets;
   }

   private ExportService exports;

   /** M15a: the read-only export of stored definitions, shared by Weditor and the Chat/console command. */
   public synchronized ExportService exports() {
      if (this.exports == null) {
         this.exports = new ExportService(this.service.files().dataDirectory(), this.catalog, com.bachcter.velocityconduit.VelocityConduit.VERSION);
      }
      return this.exports;
   }

   public DefinitionCatalog catalog() {
      return this.catalog.get();
   }

   /**
    * M40a: whether the server has nothing of its own yet, going by what is loaded: every definition is in a default file, and
    * none is switched on but {@code showcase}. Weditor asks such a server what it wants to do, and the console says where to
    * start.
    */
   public boolean fresh() {
      DraftValidator.Context loaded = this.service.context();
      return loaded.unread().isEmpty() && new DefinitionCatalog(loaded.commandSources(), loaded.triggerSources()).fresh();
   }

   public static DraftTarget.Kind parseKind(String text) {
      if (text == null) {
         return null;
      }

      String normalised = text.trim().toLowerCase(Locale.ROOT);
      return switch (normalised) {
         case "command", "commands", "cmd" -> DraftTarget.Kind.COMMAND;
         case "trigger", "triggers", "trg" -> DraftTarget.Kind.TRIGGER;
         default -> null;
      };
   }

   public View listing(EditorActor actor, DraftTarget.Kind kind, String query, int page, int pageSize) {
      return this.listing(actor, kind, query, List.of(), page, pageSize);
   }

   /** The same listing, whose search also finds every definition of the given types or events. */
   public View listing(EditorActor actor, DraftTarget.Kind kind, String query, Collection<String> types, int page, int pageSize) {
      this.requireBrowse(actor);
      Page<DefinitionEntry> window = Page.of(this.catalog.get().search(kind, query, types), page, pageSize);
      return new Listing(kind, query == null ? "" : query, window, EditorPermission.canEdit(actor));
   }

   /**
    * M14: the flow map of one definition. It reads the stored YAML (the actor's own draft of that definition when it has
    * one), never opens a draft and never executes anything.
    */
   public View flowMap(EditorActor actor, DraftTarget.Kind kind, String name) {
      this.requireBrowse(actor);
      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", kindText(kind), "name", name));
      }

      DefinitionEntry entry = found.get();
      FlowMap.Definitions definitions = new FlowMap.Definitions() {
         @Override
         public List<String> names(DraftTarget.Kind of) {
            return catalog.get().all(of).stream().map(DefinitionEntry::name).distinct().toList();
         }

         @Override
         public Section section(DraftTarget.Kind of, String named) {
            Optional<Section> draft = of == kind && named.equalsIgnoreCase(entry.name()) ? draftSection(actor, of, named) : Optional.empty();
            if (draft.isPresent()) {
               return draft.get();
            }

            return catalog.get().find(of, named).flatMap(match -> EditorBrowser.this.section(match)).orElse(null);
         }
      };
      return new FlowMapView(FlowMap.build(kind, entry.name(), definitions), EditorPermission.canEdit(actor));
   }

   public View detail(EditorActor actor, DraftTarget.Kind kind, String name) {
      this.requireBrowse(actor);
      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", kindText(kind), "name", name));
      }

      DefinitionEntry entry = found.get();
      // Prefer the actor's own draft section when it targets this definition, so a brand-new definition that exists
      // only in the open draft is visible here and a pending edit is shown before it is applied.
      Section section = this.draftSection(actor, kind, name).orElseGet(() -> this.section(entry).orElse(null));
      List<Field> fields = new ArrayList<>();
      List<Field> extra = new ArrayList<>();
      if (section != null) {
         Set<String> known = kind == DraftTarget.Kind.COMMAND ? KNOWN_COMMAND_FIELDS : KNOWN_TRIGGER_FIELDS;
         for (String key : section.getRoutesAsStrings(false)) {
            String value = describe(section.get(key));
            Field field = new Field(key, value);
            if (known.contains(key)) {
               fields.add(field);
            } else {
               extra.add(field);
            }
         }
      }

      return new Detail(entry, fields, extra, EditorPermission.canEdit(actor), editorWritable(entry, actor));
   }

   // ---- M8-F1: diff and static flow preview ---------------------------------------------------------

   /** The configuration diff of the admin's open draft, or a Failure view when there is no draft. */
   public View diff(EditorActor actor) {
      this.requireBrowse(actor);
      DraftSession session = this.service.sessions().find(actor.id()).orElse(null);
      if (session == null) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noOpenDraftStartEdit"));
      }

      DraftDiff.Diff diff = this.diffOf(session);
      return new DiffView(session.target().kind(), session.target().name(), session.target().sourceName(), session.revision(), diff, DraftDiff.texts(diff, 40));
   }

   /** The static flow preview of the admin's open draft, or a Failure view when there is no draft. */
   public View flow(EditorActor actor) {
      this.requireBrowse(actor);
      DraftSession session = this.service.sessions().find(actor.id()).orElse(null);
      if (session == null) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noOpenDraftStartEdit2"));
      }

      return new FlowView(this.previewOf(session));
   }

   /**
    * M9-F2 S3: the contextual dry run of the admin's open draft for hypothetical facts, or a Failure view when there
    * is no draft. This is a read-only trace: it parses the draft in context exactly as a reload would and then
    * describes the path, never running an action, writing a file, mutating the draft or reading live proxy state.
    */
   public View dryRun(EditorActor actor, DryRunContext context) {
      this.requireBrowse(actor);
      DraftSession session = this.service.sessions().find(actor.id()).orElse(null);
      if (session == null) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noOpenDraftStartEdit3"));
      }

      DryRunContext facts = context == null ? DryRunContext.empty() : context;
      DryRun.Trace trace = DryRun.run(this.service.context(), session.target(), session.document(), session.baseText(), facts);
      return new DryRunView(session.target().kind(), session.target().name(), session.target().sourceName(), session.revision(), facts, trace);
   }

   /**
    * M30: dry-runs a trigger as it is saved, without opening a draft: the same trace as {@link #dryRun} gives for a
    * draft (the file is parsed as a reload would, then the trigger is traced). Nothing is opened, run or written.
    */
   public View dryRunSaved(EditorActor actor, String name, DryRunContext context) {
      return this.dryRunSaved(actor, DraftTarget.Kind.TRIGGER, name, context);
   }

   /** M31: the same for a command, traced from the line a player types ({@link DryRunContext#line()}). */
   public View dryRunSaved(EditorActor actor, DraftTarget.Kind kind, String name, DryRunContext context) {
      this.requireBrowse(actor);
      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", kindText(kind), "name", name));
      }

      DefinitionEntry entry = found.get();
      EditorService.SavedSource saved;
      try {
         saved = this.service.readSaved(actor, new DraftTarget(kind, entry.name(), Path.of(entry.file())));
      } catch (EditorService.EditorPermissionException e) {
         throw e;
      } catch (Exception e) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.dryRunRead", "error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
      }

      DryRunContext facts = context == null ? DryRunContext.empty() : context;
      DryRun.Trace trace = DryRun.run(this.service.context(), saved.target(), saved.document(), saved.text(), facts);
      return new DryRunView(kind, entry.name(), entry.file(), 0, facts, trace);
   }

   /** M40b: what <i>Show me</i> plays of a definition, and whether that came from the person's own open draft. */
   public record Showing(ShowPlan plan, boolean fromDraft) {
   }

   /**
    * M40b: from the person's open draft of the definition when there is one, else as saved. Nothing is opened, played or
    * written here; {@link ShowMe} plays it.
    *
    * @param part the subcommand to show, or "" for the definition itself
    */
   public Showing showing(EditorActor actor, DraftTarget.Kind kind, String name, String part) throws Exception {
      return this.showing(actor, kind, name, part, Map.of());
   }

   /** @param taken which branch to play, by the place of its action; see {@link ShowPlan.Choice} */
   public Showing showing(EditorActor actor, DraftTarget.Kind kind, String name, String part, Map<String, Integer> taken) throws Exception {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
      }

      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", kindText(kind), "name", name));
      }

      DefinitionEntry entry = found.get();
      DraftSession session = this.service.sessions().find(actor.id(), kind).orElse(null);
      if (session != null && session.target().name().equalsIgnoreCase(entry.name()) && session.target().sourceName().equalsIgnoreCase(entry.file())) {
         return new Showing(ShowPlan.of(this.service.context(), session.target(), session.document(), session.baseText(), part, taken, this::written), true);
      }

      EditorService.SavedSource saved = this.service.readSaved(actor, new DraftTarget(kind, entry.name(), Path.of(entry.file())));
      return new Showing(ShowPlan.of(this.service.context(), saved.target(), saved.document(), saved.text(), part, taken, this::written), false);
   }

   /** M41: what <i>Show me</i> plays of actions somebody is still making, as they would be in a list. */
   public ShowPlan showing(EditorActor actor, List<ActionLists.Entry> list) throws ShowPlan.NotShown {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
      }

      List<Map<String, Object>> entries = list.stream()
         .map(one -> ActionLists.buildEntry(this.registries.actions(), one.type(), one.fields(), null, ActionTypeRegistry.Scope.COMMAND, true)).toList();
      return ShowPlan.of(this.service.context(), entries, this::written);
   }

   private ShowPlan.Written written(Map<String, Object> item) {
      ActionRow row = this.actionRow(0, item);
      Map<String, String> fields = new LinkedHashMap<>(row.fields());
      fields.remove("type");
      return new ShowPlan.Written(row.line(), fields, row.pieces());
   }

   /**
    * M40d: one definition as YAML, under its {@code commands:} or {@code triggers:}.
    *
    * @param file      the file it is in, such as {@code triggers/on-join.yml}
    * @param comments  false when its comments had to be left out (an anchor, or a definition written on one line)
    * @param fromDraft whether this is the person's open draft: what the file holds once it is saved
    * @param editable  whether this person can type it anew here
    */
   public record Source(String file, String yaml, boolean comments, boolean fromDraft, boolean editable) {
      /** Says which text somebody read, so that typing over a newer one is refused. */
      public String stamp() {
         return ManagedFileWriter.sha256(this.yaml.getBytes(java.nio.charset.StandardCharsets.UTF_8)).substring(0, 16);
      }
   }

   /** M40d: the line of the typed text a refusal of {@link #editSource} is about, from 1; 0 when it is about none. */
   public static int refusedLine(EditorOperationException refusal) {
      return refusal instanceof TypedSource.Refused typed ? typed.line() : 0;
   }

   /** M40d: the text that was typed over is not the text that is there now. Nothing was taken. */
   public static final class SourceChangedException extends EditorOperationException {
      SourceChangedException() {
         super(com.bachcter.velocityconduit.i18n.Text.of("diag.yamlEdit.changed"));
      }
   }

   /** M40d: a definition as YAML: from the person's open draft of it when there is one, else as saved. Nothing is opened. */
   public Source source(EditorActor actor, DraftTarget.Kind kind, String name) throws Exception {
      this.requireBrowse(actor);
      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", kindText(kind), "name", name));
      }

      DefinitionEntry entry = found.get();
      DraftSession session = this.service.sessions().find(actor.id(), kind).orElse(null);
      boolean draft = session != null && session.target().name().equalsIgnoreCase(entry.name()) && session.target().sourceName().equalsIgnoreCase(entry.file());
      String text = draft ? EditorService.textToSave(session)
         : this.service.readSaved(actor, new DraftTarget(kind, entry.name(), Path.of(entry.file()))).text();
      ExportService.Body body = ExportService.bodyOf(kind, draft ? session.target().name() : entry.name(), text);
      String yaml = kind.directory() + ":\n" + body.text().replace("\r\n", "\n");
      return new Source(entry.file(), yaml, body.commentsKept(), draft, body.commentsKept() && this.editorWritable(entry, actor));
   }

   /** @param turned null when it cannot be turned line by line; {@code source} is what it was made of */
   public record FullFormView(Source source, FullForm.Turned turned) {
   }

   /** M43d: a command, or one of its subcommands, with a list of actions in place of its short form. Nothing is changed: see {@link #editSource}. */
   public FullFormView fullForm(EditorActor actor, String name, String part, java.util.function.Predicate<String> proxyKnows) throws Exception {
      Source source = this.source(actor, DraftTarget.Kind.COMMAND, name);
      String known = this.resolveEntry(actor, DraftTarget.Kind.COMMAND, name).map(DefinitionEntry::name).orElse(name);
      Section command = DraftRoutes.section(DraftDocuments.load(source.yaml()), DraftTarget.Kind.COMMAND, known);
      Section shown = command == null || CommandParts.usage(part) != 0 ? null : CommandParts.section(command, part);
      java.util.Set<String> own = new java.util.HashSet<>();
      if (shown != null) {
         this.registries.commands().fieldsOf(CommandFactory.typeOf(shown)).forEach(field -> own.add(field.key()));
      }
      return new FullFormView(source, !source.editable() || shown == null ? null : FullForm.turn(source.yaml(), known, part, shown, own, proxyKnows));
   }

   /**
    * M40d: takes a definition as a person typed it as YAML in Weditor, as one edit of their draft. Only its own lines change;
    * the rest of the file stays as it is. What cannot be read is refused with its line and the draft stays as it was.
    *
    * @param stamp {@link Source#stamp} of the text it was typed over
    */
   public Operation editSource(EditorActor actor, DraftTarget.Kind kind, String name, String typed, String stamp) throws Exception {
      this.requireEdit(actor);
      Source shown = this.source(actor, kind, name);
      if (!shown.editable()) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.yamlEdit.notHere", "name", name));
      }

      String known = this.resolveEntry(actor, kind, name).map(DefinitionEntry::name).orElse(name);
      String body = TypedSource.body(kind, known, typed);
      DraftSession session = this.writableDraft(actor, kind, known);
      try {
         if (stamp != null && !stamp.equals(this.source(actor, kind, known).stamp())) {
            throw new SourceChangedException();
         }

         String text = YamlSourcePatcher.replaceDefinition(session.textToSave(), kind.directory(), session.target().name(), body)
            .orElseThrow(() -> new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.yamlEdit.notHere", "name", known)));
         dev.dejvokep.boostedyaml.YamlDocument document;
         try {
            document = DraftDocuments.load(text);
         } catch (Exception e) {
            throw new TypedSource.Refused(0, com.bachcter.velocityconduit.i18n.Text.of("diag.yamlEdit.unreadable", "detail", ""));
         }

         this.requireLists(kind, DraftRoutes.section(document, kind, session.target().name()), typed);
         session.retype(text, document, this.service.sessions().now());
      } catch (EditorOperationException e) {
         this.service.sessions().releaseIfDone(actor.id()); // a draft that was opened only for this
         throw e;
      }

      return this.validated(actor, session, this.entryOf(kind, known));
   }

   /** An action list that is no list cannot be shown as a form, so it is refused here, where it can still be corrected. */
   private void requireLists(DraftTarget.Kind kind, Section definition, String typed) {
      ActionSlotRegistry.Owner owner = kind == DraftTarget.Kind.COMMAND ? ActionSlotRegistry.Owner.COMMAND : ActionSlotRegistry.Owner.TRIGGER;
      for (ActionSlotRegistry.Slot slot : this.registries.slots().all()) {
         if (slot.owner() != owner || !definition.getKeys().contains(slot.key())) continue;
         try {
            ActionLists.readList(definition.get(Route.from(slot.key())));
         } catch (EditorOperationException e) {
            throw new TypedSource.Refused(TypedSource.lineOf(typed, slot.key()), e.text());
         }
      }
   }

   /**
    * M30: a trigger's player or proxy conditions as stored (the raw list a condition test reads): from the person's open
    * draft of that trigger when there is one, else as saved. Nothing is opened. Null when the trigger has none.
    */
   public Object conditionsOf(EditorActor actor, String name, boolean proxy) throws Exception {
      this.requireBrowse(actor);
      Optional<DefinitionEntry> found = this.resolveEntry(actor, DraftTarget.Kind.TRIGGER, name);
      if (found.isEmpty()) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", kindText(DraftTarget.Kind.TRIGGER), "name", name));
      }

      DefinitionEntry entry = found.get();
      dev.dejvokep.boostedyaml.YamlDocument document = null;
      DraftSession session = this.service.sessions().find(actor.id(), DraftTarget.Kind.TRIGGER).orElse(null);
      if (session != null && session.target().kind() == DraftTarget.Kind.TRIGGER
         && session.target().name().equalsIgnoreCase(entry.name())
         && session.target().sourceName().equalsIgnoreCase(entry.file())) {
         document = session.document();
      }
      if (document == null) {
         document = this.service.readSaved(actor, new DraftTarget(DraftTarget.Kind.TRIGGER, entry.name(), Path.of(entry.file()))).document();
      }

      dev.dejvokep.boostedyaml.block.implementation.Section section = DraftRoutes.section(document, DraftTarget.Kind.TRIGGER, entry.name());
      return section == null ? null : section.get(proxy ? "proxy_conditions" : "conditions");
   }

   // ---- M12b: backup browser (read-only; restore happens through the shared BackupService) -------------

   /**
    * M12b: the backed-up sources of one kind, paginated. Delegates to the shared {@link BackupService} so the chat and
    * web browsers see the same inventory; this never touches disk and never mutates the configuration.
    */
   public View backupGroups(EditorActor actor, DraftTarget.Kind kind, int page, int pageSize) {
      BackupService backups = this.backupService();
      return new BackupGroups(kind, backups.groups(actor, kind, page, pageSize), EditorPermission.canEdit(actor));
   }

   /** M12b: the retained snapshots of one backed-up source, newest first, paginated. */
   public View backupSnapshots(EditorActor actor, DraftTarget.Kind kind, String targetName, int page, int pageSize) {
      BackupService backups = this.backupService();
      return new BackupSnapshots(kind, targetName, backups.backups(actor, kind, targetName, page, pageSize), EditorPermission.canEdit(actor));
   }

   /** M12b: the read-only inspection of one snapshot by opaque ID, or a Failure when it no longer exists. */
   public View backupInspect(EditorActor actor, String id) {
      BackupService backups = this.backupService();
      Optional<BackupService.Preview> preview;
      try {
         preview = backups.preview(actor, id);
      } catch (IOException e) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.backupCouldRead", "error", message(e)));
      }

      return preview.<View>map(value -> new BackupInspect(value, EditorPermission.canEdit(actor)))
         .orElseGet(() -> new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noBackupMatchesIdRefresh")));
   }

   private BackupService backupService() {
      BackupService backups = this.service.backups();
      if (backups == null) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.backupBrowsingUnavailableEditorContext"));
      }

      return backups;
   }

   /** The semantic diff of a draft against the file text captured when it was opened. */
   public DraftDiff.Diff diffOf(DraftSession session) {
      DraftDiff.Diff diff = DraftDiff.between(session.baseText(), session.document());
      return diff.empty() && session.typed() && session.changed() ? DraftDiff.layoutOnly(session.target().name()) : diff;
   }

   /** The static execution-flow preview of a draft; never executes an action. */
   public FlowPreview.Preview previewOf(DraftSession session) {
      return FlowPreview.preview(this.service.context(), session.target(), session.document(), session.revision(), session.baseText());
   }

   /**
    * Whether saving this draft needs a second, explicit confirmation: it touches a privileged console action or the
    * caller flagged the operation as destructive. The editor never treats a single click as enough for these.
    */
   public static boolean needsSecondConfirmation(DraftSession session, boolean destructive) {
      return destructive || DraftInspector.hasPrivilegedActions(session);
   }

   /** M15c.4: the draft's remaining idle time in milliseconds, empty when there is no live draft. Read-only. */
   public java.util.OptionalLong draftRemainingMillis(EditorActor actor) {
      this.requireBrowse(actor);
      return this.service.sessions().remainingMillis(actor.id());
   }

   /**
    * M15c.4: a person is actively using the page, so their own draft is kept alive. Called only from the page's activity
    * heartbeat (bounded to a visible tab with recent input), never for an idle or hidden tab.
    */
   public java.util.OptionalLong keepDraftAlive(EditorActor actor) {
      this.requireBrowse(actor);
      this.service.sessions().touchAll(actor.id());
      return this.service.sessions().remainingMillis(actor.id());
   }

   public Optional<DraftView> currentDraft(EditorActor actor) {
      this.requireBrowse(actor);
      // A draft that changes nothing is not pending: it is released here, so no banner, review or apply is offered. What was
      // taken back can still be put back (M44d).
      this.service.sessions().releaseIfDone(actor.id());
      return this.service.sessions().find(actor.id()).map(session -> {
         DraftTarget target = session.target();
         DefinitionEntry live = this.catalog.get().find(target.kind(), target.name())
            .filter(entry -> entry.file().equals(target.sourceName()))
            .orElse(null);
         boolean enabled = live != null && live.enabled();
         boolean enabledChanged = false;
         if (live != null) {
            Section section = DraftRoutes.section(session.document(), target.kind(), target.name());
            if (section != null) {
               Object rawEnabled = section.get("enabled");
               if (rawEnabled instanceof Boolean value) {
                  enabled = value;
               } else if (rawEnabled != null) {
                  String enabledText = String.valueOf(rawEnabled).trim();
                  if ("true".equalsIgnoreCase(enabledText)) enabled = true;
                  else if ("false".equalsIgnoreCase(enabledText)) enabled = false;
               }
               enabledChanged = enabled != live.enabled();
            }
         }

         return new DraftView(target.kind(), target.name(), target.sourceName(), session.revision(), session.state().name(), enabled, enabledChanged, session.restored(),
            session.changed(), session.canUndo(), session.canRedo());
      });
   }

   /** Discards the admin's draft (cancel, disconnect, timeout), saving nothing. */
   public boolean cancel(EditorActor actor) {
      this.requireBrowse(actor);
      return this.service.sessions().disconnect(actor.id());
   }

   /**
    * Discards exactly {@code session}, and only while it is still the admin's current draft. Used by the
    * token-bound Cancel callback so a stale cancel can never discard a newer draft (issue #7 item 1).
    */
   public boolean discard(EditorActor actor, DraftSession session) {
      this.requireBrowse(actor);
      return this.service.cancel(actor, session);
   }

   /** Opens a disabled placeholder definition in the managed file; M8c fills in the type-specific fields. */
   public Operation create(EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.create(actor, kind, name, Map.of());
   }

   /**
    * M10 add: opens a disabled placeholder definition in the managed or selected YAML file and seeds it with
    * {@code initial} (for example a trigger's {@code on} event or a command's {@code type}). The name is validated and
    * checked against every loaded source before anything is opened, so an invalid or duplicate name never replaces an
    * existing draft or touches a file. Nothing is written until the shared apply path.
    */
   public Operation create(EditorActor actor, DraftTarget.Kind kind, String name, Map<String, Object> initial) {
      return this.create(actor, kind, name, initial, null);
   }

   /**
    * Creates a definition inside a selected YAML source. The filename is resolved against the server's current
    * allow-listed directory listing; clients cannot supply a path. The new definition is kept in a detached draft
    * bound to that source. Manual-origin drafts still require the confirmation token before they can be applied.
    */
   public Operation create(EditorActor actor, DraftTarget.Kind kind, String name, Map<String, Object> initial, String targetFileName) {
      this.requireEdit(actor);
      this.requireValidName(kind, name);
      this.requireNameFree(kind, name, null);

      Path targetFile;
      boolean allowManualAppend = false;
      boolean editorManagedCreation = targetFileName == null || targetFileName.isBlank();
      if (editorManagedCreation) {
         targetFile = managedFile(kind);
      } else {
         try {
            String filename = targetFileName.trim();
            DefinitionFileManager.FileEntry source = this.service.files().list(kind, this.catalog.get().all(kind)).stream()
               .filter(file -> file.name().equals(filename))
               .findFirst()
               .orElseThrow(() -> new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.selectedYamlFileNoLonger")));
            targetFile = Path.of(source.path());
            allowManualAppend = "manual".equals(source.origin());
         } catch (EditorOperationException e) {
            throw e;
         } catch (Exception e) {
            throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.couldResolveSelectedYamlFile", "error", message(e)));
         }
      }

      Map<String, Object> skeleton = new LinkedHashMap<>();
      skeleton.put("enabled", false);
      if (initial != null) {
         for (Map.Entry<String, Object> field : initial.entrySet()) {
            if (field.getKey() != null && field.getValue() != null) {
               skeleton.put(field.getKey(), field.getValue());
            }
         }
      }

      DraftTarget target = new DraftTarget(kind, name, targetFile, allowManualAppend, editorManagedCreation);
      DraftSession session = this.openIn(actor, target);
      session.edit(EditOp.create(definitionRoute(session, kind, name), skeleton), this.service.sessions().now());
      return this.validated(actor, session, null);
   }

   /** Copies any definition (manual or managed) into the managed file, disabled, preserving every field. */
   public Operation copy(EditorActor actor, DraftTarget.Kind kind, String source, String newName) {
      this.requireEdit(actor);
      this.requireValidName(kind, newName);
      DefinitionEntry from = this.catalog.get().find(kind, source)
         .orElseThrow(() -> new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed", "kind", kindText(kind), "source", source)));
      this.requireNameFree(kind, newName, null);

      Section section = this.section(from)
         .orElseThrow(() -> new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.couldReadCopy", "source", source)));
      @SuppressWarnings("unchecked") // the parsed YAML tree holds String keys; a Map cast cannot be checked at run time
      Map<String, Object> fields = (Map<String, Object>)EditOp.deepCopy(section);
      fields.put("enabled", false);

      DraftSession session = this.open(actor, kind, newName);
      session.edit(EditOp.create(definitionRoute(session, kind, newName), fields), this.service.sessions().now());
      return this.validated(actor, session, from);
   }

   /** Renames a managed definition. The copy keeps every field the editor does not understand. */
   public Operation rename(EditorActor actor, DraftTarget.Kind kind, String from, String to) {
      this.requireEdit(actor);
      this.requireValidName(kind, to);
      DefinitionEntry entry = this.requireWritable(kind, from);
      this.requireNameFree(kind, to, from);

      DraftSession session = this.writableDraft(actor, kind, from); // M44b: with what was changed in it before
      session.edit(EditOp.move(definitionRoute(session, kind, from), definitionRoute(session, kind, to)), this.service.sessions().now());
      // M34d: a command's text starts with the name players type ("/old [x:word]"); it follows the key, or the file
      // would say one thing and register another (the loader warns about exactly that)
      if (kind == DraftTarget.Kind.COMMAND) {
         Section renamed = DraftRoutes.section(session.document(), kind, to);
         String text = renamed == null ? null : scalar(renamed.get("command"));
         if (text != null) {
            String trimmed = text.stripLeading();
            String slash = trimmed.startsWith("/") ? "/" : "";
            String rest = trimmed.substring(slash.length());
            int space = rest.indexOf(' ');
            String word = space < 0 ? rest : rest.substring(0, space);
            if (word.equalsIgnoreCase(from)) {
               session.edit(EditOp.set(definitionRoute(session, kind, to) + ".command", slash + to + (space < 0 ? "" : rest.substring(space))), this.service.sessions().now());
            }
         }
      }

      return this.validated(actor, session, entry);
   }

   /**
    * Hot Enable/Disable for an already-loaded definition. The operation writes through the shared safe-save path and
    * deliberately refuses to run when this actor has a draft open against the same YAML source, which would become stale.
    */
   public EditorService.ImmediateToggleResult setEnabledImmediately(EditorActor actor, DraftTarget.Kind kind, String name, boolean enabled) {
      this.requireEdit(actor);
      DefinitionEntry entry = this.requireWritable(kind, name);
      this.service.sessions().releaseIfUnchanged(actor.id());
      if (this.service.sessions().findBySource(kind, entry.file()).filter(DraftSession::changed).isPresent()) {
         throw new EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.thereUnappliedDraftYamlFile"));
      }

      return this.service.setEnabledImmediately(actor, new DraftTarget(kind, name, Path.of(entry.file())), enabled);
   }

   /** Enables or disables a managed definition. Enabling an incomplete one validates and reports the parser errors. */
   public Operation setEnabled(EditorActor actor, DraftTarget.Kind kind, String name, boolean enabled) {
      this.requireEdit(actor);
      DefinitionEntry entry = this.requireWritable(kind, name);
      DraftSession session = this.writableDraft(actor, kind, name);
      session.edit(EditOp.set(definitionRoute(session, kind, name) + ".enabled", enabled), this.service.sessions().now());
      return this.validated(actor, session, entry);
   }

   /** Deletes a managed definition. The chat layer must ask for confirmation before saving the returned draft. */
   public Operation delete(EditorActor actor, DraftTarget.Kind kind, String name) {
      this.requireEdit(actor);
      DefinitionEntry entry = this.requireWritable(kind, name);
      DraftSession session = this.writableDraft(actor, kind, name);
      session.edit(EditOp.remove(definitionRoute(session, kind, name)), this.service.sessions().now());
      return this.validated(actor, session, entry);
   }

   // ---- M8c: type-specific command forms -------------------------------------------------------------

   /**
    * The guided command form: the type choices, the fields valid for the current type, and the fields kept as extra.
    *
    * <p>M13F F-01: this is Draft-aware for every adapter. When the actor's open Draft targets this command the form is
    * read from that Draft, so an edit is visible before it is applied; with no matching Draft it is the live
    * configuration. No value is taken from the client.
    */
   public View commandForm(EditorActor actor, DraftTarget.Kind kind, String name) {
      this.requireBrowse(actor);
      if (kind != DraftTarget.Kind.COMMAND) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.commandFormsAvailableCommandsTrigger"));
      }

      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noCommandNamed", "name", name));
      }

      DefinitionEntry entry = found.get();
      Section section = this.draftSection(actor, kind, name).orElseGet(() -> this.section(entry).orElse(null));
      return this.commandFormView(entry, section, actor);
   }

   /** The same view as {@link #commandForm}; kept so existing Web callers read unchanged. */
   public View draftCommandForm(EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.commandForm(actor, kind, name);
   }

   private View commandFormView(DefinitionEntry entry, Section section, EditorActor actor) {
      return this.commandFormView(entry, section, "", actor);
   }

   private View commandFormView(DefinitionEntry entry, Section section, String part, EditorActor actor) {
      boolean usage = CommandParts.usage(part) > 0;
      String type = CommandFactory.typeOf(section);
      List<FormField> fields = new ArrayList<>();
      java.util.Set<String> common = CommandSchema.commonKeys(this.registries.commands());
      for (FieldSpec spec : CommandSchema.form(this.registries.commands(), type, usage).fields()) {
         Object value = section == null ? null : section.get(spec.key());
         fields.add(new FormField(spec.key(), spec.required(), spec.help(), FieldCodec.display(spec.kind(), value), spec.kind(), spec.formatted(), spec.offer(), common.contains(spec.key())));
      }

      List<Field> extra = new ArrayList<>();
      if (section != null) {
         for (String key : section.getRoutesAsStrings(false)) {
            if (!CommandSchema.allKnownKeys(this.registries.commands(), usage).contains(key)) {
               extra.add(new Field(key, describe(section.get(key))));
            }
         }
      }

      // Known fields the current type does not use: shown apart as inactive, kept in the file, removable explicitly.
      List<Field> inactive = new ArrayList<>();
      if (section != null && !type.isBlank() && CommandSchema.isKnownType(this.registries.commands(), type)) {
         for (String key : section.getRoutesAsStrings(false)) {
            if (CommandSchema.allKnownKeys(this.registries.commands(), usage).contains(key) && !CommandSchema.isAllowed(this.registries.commands(), type, key, usage)) {
               inactive.add(new Field(key, describe(section.get(key))));
            }
         }
      }

      // M13F F4.4: the parameter DSL lives in the command text; this is a read-only projection of what the parser reads.
      List<ParameterRow> parameters = new ArrayList<>();
      String commandText = section == null ? "" : scalar(section.get(usage ? CommandFactory.ARGUMENTS : "command"));
      if (!commandText.isBlank()) {
         List<CommandParameter> parsed = usage ? CommandValidator.parseArguments(commandText, CommandFactory.ARGUMENTS, "", new Problems())
            : CommandValidator.parseCommandLine(CommandParts.names(part).isEmpty() ? entry.name() : CommandParts.names(part).get(CommandParts.names(part).size() - 1), commandText, "", new Problems());
         if (parsed != null) {
            for (CommandParameter parameter : parsed) {
               parameters.add(new ParameterRow(parameter.name, parameter.baseType(), parameter.isOptional()));
            }
         }
      }

      List<String> capabilities = new ArrayList<>();
      for (CommandTypeRegistry.Capability capability : CommandTypeRegistry.Capability.values()) {
         if (this.registries.commands().has(type, capability)) {
            capabilities.add(capability.name().toLowerCase(Locale.ROOT));
         }
      }

      if (!usage && FullForm.can(section)) {
         capabilities.add("full_form"); // M43d: written in a short form that can be turned into a list of actions
      }

      return new CommandForm(entry, type, this.registries.commands().ids(), fields, extra, inactive, parameters, editorWritable(entry, actor), capabilities,
         section == null ? null : webValue(section.get("conditions")), this.conditionSchemaWithIntegrations(), this.slotsOf(DraftTarget.Kind.COMMAND));
   }

   /** M43c: the form of one part of a command, see {@link CommandParts}; that of a usage has {@code arguments} in place of {@code command}. */
   public View commandForm(EditorActor actor, String name, String part) {
      if (part == null || part.isEmpty()) {
         return this.commandForm(actor, DraftTarget.Kind.COMMAND, name);
      }

      this.requireBrowse(actor);
      Optional<DefinitionEntry> found = this.resolveEntry(actor, DraftTarget.Kind.COMMAND, name);
      Section section = found.map(entry -> this.draftSection(actor, DraftTarget.Kind.COMMAND, name).orElseGet(() -> this.section(entry).orElse(null))).orElse(null);
      Section shown = section == null ? null : CommandParts.section(section, part);
      return shown == null ? new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.commandParts.gone", "part", part)) : this.commandFormView(found.get(), shown, part, actor);
   }

   /** Changes a command or one part of it: the check that it can be edited, the change, the new validation. @param change makes the edits for the thing at a route */
   private Operation changed(EditorActor actor, DraftSession session, DraftTarget.Kind kind, String name, String part, BiFunction<YamlDocument, String, List<EditOp>> change) {
      this.applyOps(session, CommandParts.edit(session.document(), definitionRoute(session, kind, name), part, change));
      return this.validated(actor, session, this.entryOf(kind, name));
   }

   private Operation formChanged(EditorActor actor, DraftTarget.Kind kind, String name, String part, BiFunction<YamlDocument, String, List<EditOp>> change) {
      this.requireEdit(actor);
      this.requireCommandForm(kind);
      return this.changed(actor, this.writableDraft(actor, kind, name), kind, name, part, change);
   }

   /** Applies a whole-form edit (type plus any fields); the returned draft is validated through the real parsers. */
   public Operation applyCommandForm(
      EditorActor actor, DraftTarget.Kind kind, String name, String type, Map<String, Object> fields
   ) {
      return this.applyCommandForm(actor, kind, name, "", type, fields);
   }

   public Operation applyCommandForm(
      EditorActor actor, DraftTarget.Kind kind, String name, String part, String type, Map<String, Object> fields
   ) {
      // A null or blank type keeps the command's current type, so several fields can change in one batch (one revision).
      return this.formChanged(actor, kind, name, part, (document, route) -> CommandForms.apply(this.registries.commands(), document, route,
         type == null || type.isBlank() ? CommandForms.currentType(document, route) : type, fields, CommandParts.usage(part) > 0));
   }

   /** Sets one field on a command; a field not valid for its type is refused before the draft changes. */
   public Operation setCommandField(EditorActor actor, DraftTarget.Kind kind, String name, String field, Object value) {
      return this.setCommandField(actor, kind, name, "", field, value);
   }

   public Operation setCommandField(EditorActor actor, DraftTarget.Kind kind, String name, String part, String field, Object value) {
      return this.formChanged(actor, kind, name, part, (document, route) -> CommandForms.set(this.registries.commands(), document, route, field, value, CommandParts.usage(part) > 0));
   }

   /** Clears one known field; a foreign field is refused so it is never dropped implicitly. */
   public Operation clearCommandField(EditorActor actor, DraftTarget.Kind kind, String name, String field) {
      return this.clearCommandField(actor, kind, name, "", field);
   }

   public Operation clearCommandField(EditorActor actor, DraftTarget.Kind kind, String name, String part, String field) {
      return this.formChanged(actor, kind, name, part, (document, route) -> CommandForms.clear(this.registries.commands(), document, route, field));
   }

   // ---- M43c: the other ways to type a command ---------------------------------------------------------

   /** One more way to type a command, or the subcommand {@code part}. */
   public Operation addUsage(EditorActor actor, String name, String part, String arguments) {
      return this.usageChanged(actor, name, (document, route) -> CommandParts.addUsage(document, route, part, arguments));
   }

   public Operation deleteUsage(EditorActor actor, String name, String part) {
      return this.usageChanged(actor, name, (document, route) -> CommandParts.removeUsage(document, route, part));
   }

   public Operation copyUsage(EditorActor actor, String name, String part) {
      return this.usageChanged(actor, name, (document, route) -> CommandParts.copyUsage(document, route, part));
   }

   public Operation moveUsage(EditorActor actor, String name, String part, int delta) {
      return this.usageChanged(actor, name, (document, route) -> CommandParts.moveUsage(document, route, part, delta));
   }

   private Operation usageChanged(EditorActor actor, String name, BiFunction<YamlDocument, String, List<EditOp>> change) {
      return this.formChanged(actor, DraftTarget.Kind.COMMAND, name, "", change);
   }

   // ---- M8c: action-list builder ---------------------------------------------------------------------

   /**
    * The ordered action list of a command sequence or trigger.
    *
    * <p>M13F F-01: this is Draft-aware for every adapter. When the actor's open Draft targets this definition the list
    * is read from that Draft, so an edit is visible before it is applied; with no matching Draft it is the live
    * configuration. It never reads a client-supplied value.
    */
   public View actionList(EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.actionList(actor, kind, name, null);
   }

   /**
    * The action list of one slot of a definition: {@code actions}, or for a trigger also {@code on_failure} and
    * {@code on_error} (null or blank means {@code actions}). Each slot is parsed, offered and validated in its own
    * context but edited by the same engine.
    */
   public View actionList(EditorActor actor, DraftTarget.Kind kind, String name, String slotKey) {
      return this.actionList(actor, kind, name, "", slotKey);
   }

   /** M43c: the same for one part of a command, see {@link CommandParts}. */
   public View actionList(EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey) {
      this.requireBrowse(actor);
      ActionSlotRegistry.Slot slot;
      try {
         slot = this.slot(kind, ActionPlace.of(slotKey).slot());
      } catch (EditorOperationException e) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of(e));
      }

      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", kindText(kind), "name", name));
      }

      DefinitionEntry entry = found.get();
      Section section = this.draftSection(actor, kind, name).orElseGet(() -> this.section(entry).orElse(null));
      if (part != null && !part.isEmpty()) {
         section = section == null ? null : CommandParts.section(section, part);
         if (section == null) {
            return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.commandParts.gone", "part", part));
         }
      }

      return this.buildActionList(entry, section, actor, slot);
   }

   /** M43d: conditions as {@link ActionRow#conditions} has them, in one line; empty when there are none. */
   public static String conditionWords(Object conditions) {
      List<ConditionTree> tree = conditions instanceof List<?> list && list.isEmpty() ? List.of() : ConditionTree.fromList(conditions);
      return tree == null ? "?" : tree.isEmpty() ? "" : ConditionTree.describe(tree);
   }

   /** M43d: the list a place names, also one inside an action, as a list of its own. The page takes the whole list instead. */
   public View actionListAt(EditorActor actor, DraftTarget.Kind kind, String name, String place) {
      return this.actionListAt(actor, kind, name, "", place);
   }

   /** M44b: the same in one part of a command. */
   public View actionListAt(EditorActor actor, DraftTarget.Kind kind, String name, String part, String place) {
      View whole = this.actionList(actor, kind, name, part, place);
      try {
         return whole instanceof ActionList list ? inside(list, ActionPlace.of(place)) : whole;
      } catch (EditorOperationException e) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of(e));
      }
   }

   private static ActionList inside(ActionList whole, ActionPlace place) {
      List<ActionRow> rows = whole.entries();
      List<String> types = whole.types();
      for (ActionPlace.Turn turn : place.way()) {
         ActionRow row = turn.index() >= 0 && turn.index() < rows.size() ? rows.get(turn.index()) : null;
         String path = turn.path();
         RowPart part = row == null ? null : row.parts().stream().filter(one -> one.path().equals(path)).findFirst().orElse(null);
         if (part == null && !(row != null && turn.group() != null && turn.key().equals("actions") && row.pieces().get(turn.group()) instanceof List<?> pieces
            && turn.branch() < pieces.size() && pieces.get(turn.branch()) instanceof Map<?, ?> piece && (turn.group().equals("items") || piece.containsKey("button")))) {
            throw ActionPlace.gone();
         }

         rows = part == null ? List.of() : part.rows(); // M44a: an item that does nothing yet can be given something to do
         types = row.type().equals("for_each") && !whole.typesInside().isEmpty() ? whole.typesInside() : types;
      }

      return new ActionList(whole.entry(), whole.commandType(), whole.listRoute(), rows, types, whole.canEditHere(), whole.slot(), whole.typesInside());
   }

   /** The same view as {@link #actionList}; kept so existing Web callers read unchanged. */
   public View draftActionList(EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.actionList(actor, kind, name);
   }

   public View draftActionList(EditorActor actor, DraftTarget.Kind kind, String name, String slotKey) {
      return this.actionList(actor, kind, name, slotKey);
   }

   /** The slot of a definition kind by its YAML key; null or blank is {@code actions}. */
   private ActionSlotRegistry.Slot slot(DraftTarget.Kind kind, String key) {
      String wanted = key == null || key.isBlank() ? "actions" : key.trim().toLowerCase(Locale.ROOT);
      ActionSlotRegistry.Owner owner = kind == DraftTarget.Kind.COMMAND ? ActionSlotRegistry.Owner.COMMAND : ActionSlotRegistry.Owner.TRIGGER;
      ActionSlotRegistry.Slot slot = this.registries.slots().ofKey(owner, wanted);
      if (slot == null) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.hasNoActionListLists", "kind", kindText(kind), "wanted", wanted, "lists", this.registries.slots().of(owner).stream().map(ActionSlotRegistry.Slot::key).collect(java.util.stream.Collectors.joining(", "))));
      }

      return slot;
   }

   /** The action slots a definition kind offers, in display order. */
   public List<ActionSlotRegistry.Slot> slotsOf(DraftTarget.Kind kind) {
      return this.registries.slots().of(kind == DraftTarget.Kind.COMMAND ? ActionSlotRegistry.Owner.COMMAND : ActionSlotRegistry.Owner.TRIGGER);
   }

   /** One raw action entry as the views show it: its type, its values and what it is set to in one line. */
   public ActionRow actionRow(int index, Map<String, Object> item) {
      String type = ActionLists.typeOf(item);
      Map<String, String> values = new LinkedHashMap<>();
      Map<String, Object> conditions = new LinkedHashMap<>();
      Map<String, Object> pieces = new LinkedHashMap<>();
      List<RowPart> parts = new ArrayList<>();
      for (Map.Entry<String, Object> field : item.entrySet()) {
         FieldKind kind = ActionSchema.kindOf(this.registries.actions(), type, field.getKey());
         if (kind == FieldKind.CONDITION_TREE) {
            conditions.put(field.getKey(), webValue(field.getValue()));
         } else if (kind == FieldKind.PIECES) {
            pieces.put(field.getKey(), webValue(field.getValue()));
         } else if (kind != FieldKind.ACTIONS && kind != FieldKind.BRANCHES) {
            values.put(field.getKey(), FieldCodec.display(kind, field.getValue()));
         }
      }

      for (FieldSpec spec : ActionSchema.fieldsOf(this.registries.actions(), type)) {
         this.addParts(spec, type, item.get(spec.key()), parts);
      }
      ActionTypeRegistry.Preview preview = this.registries.actions().previewOf(type);
      return new ActionRow(index, type, ActionLists.describe(item, this.registries.actions()), values, ActionLists.foreignKeys(this.registries.actions(), item), preview.effect(), preview.renderable(), this.registries.actions().formattedKeys(type),
         ActionLists.line(this.registries.actions(), type, values), conditions, parts, pieces);
   }

   /** The lists of actions a field holds. What is no list at all is left to the messages of the check. */
   private void addParts(FieldSpec spec, String type, Object written, List<RowPart> parts) {
      if (spec.kind() == FieldKind.ACTIONS) {
         parts.add(new RowPart(spec.key(), 0, spec.key(), null, "", written != null, this.actionRowsOf(written)));
      } else if (spec.kind() == FieldKind.PIECES && written instanceof List<?> pieces) {
         int number = 0;
         for (Object one : pieces) {
            number++;
            if (EditOp.deepCopy(one) instanceof Map<?, ?> piece && piece.get("actions") != null) { // only what can be pressed has any
               parts.add(new RowPart(spec.key(), number, spec.key() + "." + number + ".actions", null, "", true, this.actionRowsOf(piece.get("actions"))));
            }
         }
      } else if (spec.kind() == FieldKind.BRANCHES && written instanceof List<?> branches) {
         int number = 0;
         for (Object one : branches) {
            number++;
            if (EditOp.deepCopy(one) instanceof Map<?, ?> branch) {
               Object weight = branch.get("weight");
               parts.add(new RowPart(spec.key(), number, spec.key() + "." + number + ".actions", type.equals("choose") ? webValue(branch.get("if") == null ? List.of() : branch.get("if")) : null,
                  type.equals("random") ? weight == null ? "1" : String.valueOf(weight) : "", branch.get("actions") != null, this.actionRowsOf(branch.get("actions"))));
            }
         }
      }
   }

   private ActionList buildActionList(DefinitionEntry entry, Section section, EditorActor actor, ActionSlotRegistry.Slot slot) {
      String type = CommandFactory.typeOf(section);
      String route = entry.name() + "." + slot.key();
      List<ActionRow> rows = new ArrayList<>();
      List<Map<String, Object>> entries = ActionLists.readList(section == null ? null : section.get(slot.key()));
      for (int index = 0; index < entries.size(); index++) {
         rows.add(this.actionRow(index, entries.get(index)));
      }

      ActionTypeRegistry.Scope scope = this.slotScope(slot, section);
      List<String> offered = slot.owner() == ActionSlotRegistry.Owner.TRIGGER ? this.typesFor(eventIds(section == null ? null : section.get("on")), scope) : ActionSchema.types(this.registries.actions(), scope);
      return new ActionList(
         entry, type, route, rows, offered, editorWritable(entry, actor), slot.id(),
         scope == ActionTypeRegistry.Scope.PROXY_TRIGGER ? ActionSchema.types(this.registries.actions(), ActionTypeRegistry.Scope.TRIGGER) : List.of()
      );
   }

   /** M43e: only {@code motd} answers a server list, chosen by a condition or by chance, and nothing else needs it. */
   private List<String> typesFor(Set<String> events, ActionTypeRegistry.Scope scope) {
      boolean list = this.registries.events().hasCapability(events, com.bachcter.velocityconduit.triggers.TriggerEventRegistry.Capability.SERVER_LIST);
      return ActionSchema.types(this.registries.actions(), scope).stream()
         .filter(type -> list ? Set.of("motd", "choose", "random").contains(type) : !type.equals("motd")).toList();
   }

   /**
    * The action vocabulary for a list, from where it lives: a typed command sequence offers the player-facing actions,
    * a trigger additionally the trigger/command actions, and a proxy-wide trigger only the player-less ones.
    */
   private ActionTypeRegistry.Scope slotScope(ActionSlotRegistry.Slot slot, Section section) {
      if (slot.owner() != ActionSlotRegistry.Owner.TRIGGER) {
         return slot.scope(false);
      }

      Set<String> events = eventIds(section == null ? null : section.get("on"));
      String scope = section == null ? null : scalar(section.get("scope"));
      return slot.scope(this.triggerSchema.isProxyWide(events, scope));
   }

   private static Set<String> eventIds(Object raw) {
      Set<String> ids = new LinkedHashSet<>();
      if (raw instanceof List<?> list) {
         for (Object item : list) {
            if (item != null) {
               ids.add(normaliseEvent(String.valueOf(item)));
            }
         }
      } else if (raw != null) {
         ids.add(normaliseEvent(String.valueOf(raw)));
      }

      return ids;
   }

   private static String normaliseEvent(String value) {
      return value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
   }

   /** The actor's open draft section for {@code name}, when the draft targets the same definition. */
   private Optional<Section> draftSection(EditorActor actor, DraftTarget.Kind kind, String name) {
      DraftSession session = this.service.sessions().find(actor.id(), kind).orElse(null);
      if (session == null) {
         return Optional.empty();
      }

      DraftTarget target = session.target();
      if (target.kind() != kind || !target.name().equalsIgnoreCase(name)) {
         return Optional.empty();
      }

      YamlDocument document = session.document();
      return Optional.ofNullable(DraftRoutes.section(document, kind, name));
   }

   /**
    * The definition's dotted route in the draft, resolved through the file's wrapper. A wrapped shipped default
    * ({@code commands/default.yaml}) puts its definitions under {@code commands:}, so the route is
    * {@code commands.<name>}; an editor-managed file keeps them at the root. See {@link DraftRoutes}.
    */
   private static String definitionRoute(DraftSession session, DraftTarget.Kind kind, String name) {
      return DraftRoutes.definition(session.document(), kind, name);
   }

   /** The draft route of a definition's action list, resolved through the file's wrapper. */
   private static String listRoute(DraftSession session, DraftTarget.Kind kind, String name, ActionSlotRegistry.Slot slot) {
      return definitionRoute(session, kind, name) + "." + slot.key();
   }

   /** A change of one action list, wherever it stands. @param change makes the edits for the list at a route */
   private Operation listChanged(EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey, ListChange change) {
      ActionPlace place = ActionPlace.of(slotKey);
      ActionSlotRegistry.Slot slot = this.slot(kind, place.slot());
      this.requireEdit(actor);
      DraftSession session = this.writableDraft(actor, kind, name);
      return this.changed(actor, session, kind, name, part, (document, route) -> {
         this.requireList(kind, name, CommandForms.currentType(document, route));
         String list = route + "." + slot.key();
         ActionTypeRegistry.Scope scope = this.slotScope(slot, document.isSection(route) ? document.getSection(route) : null);
         return change.ops(document, place.on(list), place.isInside() ? place.scope(this.registries.actions(), scope, ActionLists.read(document, list)) : scope, slot);
      });
   }

   private interface ListChange {
      List<EditOp> ops(YamlDocument document, String route, ActionTypeRegistry.Scope scope, ActionSlotRegistry.Slot slot);
   }

   /** Appends an action; only a valid type/field set for the list's scope is accepted. */
   public Operation addAction(EditorActor actor, DraftTarget.Kind kind, String name, String type, Map<String, Object> fields) {
      return this.addAction(actor, kind, name, null, type, fields);
   }

   public Operation addAction(EditorActor actor, DraftTarget.Kind kind, String name, String slotKey, String type, Map<String, Object> fields) {
      return this.addAction(actor, kind, name, "", slotKey, type, fields);
   }

   public Operation addAction(EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey, String type, Map<String, Object> fields) {
      return this.listChanged(actor, kind, name, part, slotKey, (document, route, scope, slot) -> List.of(ActionLists.add(this.registries.actions(), document, route, type, fields, scope)));
   }

   /** M10c: copies one action block, preserving every field including foreign ones, directly after the original. */
   public Operation duplicateAction(EditorActor actor, DraftTarget.Kind kind, String name, int index) {
      return this.duplicateAction(actor, kind, name, null, index);
   }

   public Operation duplicateAction(EditorActor actor, DraftTarget.Kind kind, String name, String slotKey, int index) {
      return this.duplicateAction(actor, kind, name, "", slotKey, index);
   }

   public Operation duplicateAction(EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey, int index) {
      return this.listChanged(actor, kind, name, part, slotKey, (document, route, scope, slot) -> List.of(ActionLists.duplicate(document, route, index)));
   }

   /** Edits one action, preserving its foreign fields; {@code type} null keeps the entry's type. */
   public Operation editAction(
      EditorActor actor, DraftTarget.Kind kind, String name, int index, String type, Map<String, Object> fields
   ) {
      return this.editAction(actor, kind, name, null, index, type, fields);
   }

   public Operation editAction(
      EditorActor actor, DraftTarget.Kind kind, String name, String slotKey, int index, String type, Map<String, Object> fields
   ) {
      return this.editAction(actor, kind, name, "", slotKey, index, type, fields);
   }

   public Operation editAction(
      EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey, int index, String type, Map<String, Object> fields
   ) {
      return this.listChanged(actor, kind, name, part, slotKey, (document, route, scope, slot) -> List.of(ActionLists.update(this.registries.actions(), document, route, index, type, fields, scope)));
   }

   /**
    * M41: puts actions in the place of {@code count} others in one edit, or adds them when {@code count} is 0: what plays
    * together is made together and is one thing to undo.
    */
   public Operation replaceActions(
      EditorActor actor, DraftTarget.Kind kind, String name, String slotKey, int index, int count, List<ActionLists.Entry> list
   ) {
      return this.replaceActions(actor, kind, name, "", slotKey, index, count, list);
   }

   public Operation replaceActions(
      EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey, int index, int count, List<ActionLists.Entry> list
   ) {
      return this.listChanged(actor, kind, name, part, slotKey, (document, route, scope, slot) -> List.of(ActionLists.replace(this.registries.actions(), document, route, index, count, list, scope)));
   }

   /** Deletes one action. The chat layer should confirm before saving (a delete is destructive). */
   public Operation deleteAction(EditorActor actor, DraftTarget.Kind kind, String name, int index) {
      return this.deleteAction(actor, kind, name, null, index);
   }

   public Operation deleteAction(EditorActor actor, DraftTarget.Kind kind, String name, String slotKey, int index) {
      return this.deleteAction(actor, kind, name, "", slotKey, index);
   }

   public Operation deleteAction(EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey, int index) {
      return this.listChanged(actor, kind, name, part, slotKey, (document, route, scope, slot) -> {
         EditOp without = ActionLists.remove(document, route, index);
         // An optional slot with no actions is simply absent: an empty 'on_failure: []' is a parser error, so removing
         // the last handler action removes the key instead of leaving an invalid empty list.
         return List.of(!ActionPlace.of(slotKey).isInside() && !slot.required() && ActionLists.read(document, route).size() == 1 ? EditOp.remove(route) : without);
      });
   }

   /** M43f: takes away a whole list that a definition may do without, as what follows a failure. */
   public Operation clearActions(EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey) {
      return this.listChanged(actor, kind, name, part, slotKey, (document, route, scope, slot) -> {
         if (slot.required() || ActionPlace.of(slotKey).isInside()) {
            throw ActionPlace.gone();
         }
         return ActionLists.read(document, route).isEmpty() ? List.of() : List.of(EditOp.remove(route));
      });
   }

   /** M43d: adds, removes, copies or moves a branch of an action, or sets what it needs to run. */
   public Operation changeBranch(EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey, int index, ActionLists.BranchChange change) {
      return this.listChanged(actor, kind, name, part, slotKey, (document, route, scope, slot) -> List.of(ActionLists.branch(this.registries.actions(), document, route, index, change)));
   }

   /** M43f: actions that stand in no definition yet, as they would be written and as the page shows them. */
   public record Loose(Object written, ActionList list) {
   }

   /** One change to them: the same edits a list in a file takes. */
   public interface LooseChange {
      EditOp on(ActionTypeRegistry registry, YamlDocument document, String route, ActionTypeRegistry.Scope scope);
   }

   /**
    * M43f: the actions of an item or a button while its creator is open. They are changed as those of a definition are, but
    * nothing is kept here: what comes back goes into the draft with the whole menu. Whoever clicks is a player, so whatever a
    * player can have done is offered, also in a trigger that runs for nobody.
    *
    * @param change what to do with the list {@code slot} names, or null to only read them
    */
   public Loose looseActions(EditorActor actor, DraftTarget.Kind kind, Object written, String slot, LooseChange change) {
      this.requireEdit(actor);
      ActionTypeRegistry.Scope scope = kind == DraftTarget.Kind.COMMAND ? ActionTypeRegistry.Scope.COMMAND : ActionTypeRegistry.Scope.TRIGGER;
      List<Map<String, Object>> entries = ActionLists.readList(written);
      if (change != null) {
         try {
            YamlDocument document = YamlDocument.create(new java.io.ByteArrayInputStream(new byte[0]));
            document.set("loose.actions", entries);
            ActionPlace place = ActionPlace.of(slot);
            change.on(this.registries.actions(), document, place.on("loose.actions"), place.scope(this.registries.actions(), scope, entries)).apply(document);
            entries = ActionLists.readList(document.get("loose.actions"));
         } catch (java.io.IOException impossible) {
            throw new java.io.UncheckedIOException(impossible); // it reads nothing
         }
      }

      List<ActionRow> rows = new ArrayList<>();
      for (int index = 0; index < entries.size(); index++) {
         rows.add(this.actionRow(index, entries.get(index)));
      }
      List<String> types = ActionSchema.types(this.registries.actions(), scope).stream().filter(type -> !type.equals("motd")).toList();
      return new Loose(webValue(entries), new ActionList(null, "", "", rows, types, true, "actions", List.of()));
   }

   /** Moves one action by {@code delta} (-1 up, +1 down). */
   public Operation moveAction(EditorActor actor, DraftTarget.Kind kind, String name, int index, int delta) {
      return this.moveAction(actor, kind, name, null, index, delta);
   }

   public Operation moveAction(EditorActor actor, DraftTarget.Kind kind, String name, String slotKey, int index, int delta) {
      return this.moveAction(actor, kind, name, "", slotKey, index, delta);
   }

   public Operation moveAction(EditorActor actor, DraftTarget.Kind kind, String name, String part, String slotKey, int index, int delta) {
      return this.listChanged(actor, kind, name, part, slotKey, (document, route, scope, slot) -> List.of(ActionLists.move(document, route, index, delta)));
   }

   // ---- M13F F4.2: console_command step list -----------------------------------------------------------

   /** The draft-aware step list of a console_command, or a Failure when the command has another type. */
   public View stepList(EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.stepList(actor, kind, name, "");
   }

   public View stepList(EditorActor actor, DraftTarget.Kind kind, String name, String part) {
      this.requireBrowse(actor);
      if (kind != DraftTarget.Kind.COMMAND) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.stepsBelongConsoleCommandCommands"));
      }

      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noCommandNamed", "name", name));
      }

      DefinitionEntry entry = found.get();
      Section whole = this.draftSection(actor, kind, name).orElseGet(() -> this.section(entry).orElse(null));
      Section section = whole == null ? null : CommandParts.section(whole, part);
      if (section == null || !this.registries.commands().has(CommandFactory.typeOf(section), CommandTypeRegistry.Capability.STEP_LIST)) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.hasTypeWithoutStepList2", "name", name));
      }

      List<StepRow> rows = new ArrayList<>();
      Map<String, Object> steps = section.isSection("to-run") ? StepLists.readMapping(section.get("to-run")) : Map.of();
      for (Map.Entry<String, Object> step : steps.entrySet()) {
         Map<String, String> values = new LinkedHashMap<>();
         List<String> foreign = new ArrayList<>();
         if (step.getValue() instanceof Map<?, ?> map) {
            for (String key : StepLists.FIELDS) {
               values.put(key, scalar(map.get(key)));
            }

            for (Object key : map.keySet()) {
               if (!StepLists.FIELDS.contains(String.valueOf(key))) {
                  foreign.add(String.valueOf(key));
               }
            }
         }

         rows.add(new StepRow(step.getKey(), values, foreign));
      }

      return new StepList(entry, rows, editorWritable(entry, actor));
   }

   public Operation addStep(EditorActor actor, DraftTarget.Kind kind, String name, Map<String, Object> fields) {
      return this.addStep(actor, kind, name, "", fields);
   }

   public Operation addStep(EditorActor actor, DraftTarget.Kind kind, String name, String part, Map<String, Object> fields) {
      return this.stepsChanged(actor, kind, name, part, (document, route) -> List.of(StepLists.add(document, route, fields)));
   }

   public Operation editStep(EditorActor actor, DraftTarget.Kind kind, String name, String key, Map<String, Object> fields) {
      return this.editStep(actor, kind, name, "", key, fields);
   }

   public Operation editStep(EditorActor actor, DraftTarget.Kind kind, String name, String part, String key, Map<String, Object> fields) {
      return this.stepsChanged(actor, kind, name, part, (document, route) -> List.of(StepLists.update(document, route, key, fields)));
   }

   public Operation deleteStep(EditorActor actor, DraftTarget.Kind kind, String name, String key) {
      return this.deleteStep(actor, kind, name, "", key);
   }

   public Operation deleteStep(EditorActor actor, DraftTarget.Kind kind, String name, String part, String key) {
      return this.stepsChanged(actor, kind, name, part, (document, route) -> List.of(StepLists.remove(document, route, key)));
   }

   public Operation copyStep(EditorActor actor, DraftTarget.Kind kind, String name, String key) {
      return this.copyStep(actor, kind, name, "", key);
   }

   public Operation copyStep(EditorActor actor, DraftTarget.Kind kind, String name, String part, String key) {
      return this.stepsChanged(actor, kind, name, part, (document, route) -> List.of(StepLists.duplicate(document, route, key)));
   }

   public Operation moveStep(EditorActor actor, DraftTarget.Kind kind, String name, String key, int delta) {
      return this.moveStep(actor, kind, name, "", key, delta);
   }

   public Operation moveStep(EditorActor actor, DraftTarget.Kind kind, String name, String part, String key, int delta) {
      return this.stepsChanged(actor, kind, name, part, (document, route) -> List.of(StepLists.move(document, route, key, delta)));
   }

   private Operation stepsChanged(EditorActor actor, DraftTarget.Kind kind, String name, String part, BiFunction<YamlDocument, String, List<EditOp>> change) {
      return this.formChanged(actor, kind, name, part, (document, route) -> {
         if (!this.registries.commands().has(CommandForms.currentType(document, route), CommandTypeRegistry.Capability.STEP_LIST)) {
            throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.hasTypeWithoutStepList", "name", name, "stepList", String.join(", ", this.registries.commands().withCapability(CommandTypeRegistry.Capability.STEP_LIST))));
         }

         return change.apply(document, route + ".to-run");
      });
   }

   /**
    * M43c: one part of a command, see {@link CommandParts}: a subcommand or another way to type one.
    *
    * @param line       how it is typed: {@code /warp set <place>}
    * @param parameters what it takes
    * @param arguments  the same as it is written: {@code [place:choice(shop,arena)]}
    * @param acts       whether something happens when it is typed; a subcommand may only hold others
    * @param list       whether it is one that has a list of actions
    * @param actions    its actions, when it is one that has a list of them
    */
   public record PartRow(String part, String name, String line, List<ParameterRow> parameters, String arguments, String type, String permission, List<String> aliases,
                         boolean enabled, boolean acts, boolean list, boolean conditions, List<ActionRow> actions, Map<String, List<ActionRow>> handlers, List<String> foreignFields) {
   }

   /**
    * @param line      how the command itself is typed
    * @param acts      whether something happens then
    * @param malformed the parts whose subcommands are written as something that holds none; "" is the command itself
    * @param own       the command itself, written as a part is; null when it cannot be read
    * @param ways      whether a command of this type may have others below it
    */
   public record PartList(DefinitionEntry entry, String line, boolean acts, List<PartRow> parts, boolean canEditHere, List<String> malformed, PartRow own, boolean ways) implements View {
   }

   /** Everything below a command, as it is written. */
   public View partList(EditorActor actor, String name) {
      this.requireBrowse(actor);
      Optional<DefinitionEntry> found = this.resolveEntry(actor, DraftTarget.Kind.COMMAND, name);
      if (found.isEmpty()) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noCommandNamed", "name", name));
      }

      DefinitionEntry entry = found.get();
      Section section = this.draftSection(actor, DraftTarget.Kind.COMMAND, name).orElseGet(() -> this.section(entry).orElse(null));
      List<PartRow> rows = new ArrayList<>();
      for (String part : section == null ? List.<String>of() : CommandParts.all(section)) {
         rows.add(this.partRow(entry.name(), section, part));
      }

      PartRow whole = section == null ? null : this.partRow(entry.name(), section, "");
      List<String> malformed = new ArrayList<>();
      for (String part : section == null ? List.<String>of() : java.util.stream.Stream.concat(java.util.stream.Stream.of(""), rows.stream().map(PartRow::part)).toList()) {
         Section one = CommandParts.section(section, part);
         if (CommandParts.usage(part) == 0 && one.contains(SubcommandForms.KEY) && !one.isSection(SubcommandForms.KEY)) {
            malformed.add(part);
         }
      }

      return new PartList(entry, whole == null ? "/" + entry.name() : whole.line(), whole != null && whole.acts(), rows, editorWritable(entry, actor), malformed, whole,
         whole == null || !whole.type().equalsIgnoreCase(com.bachcter.velocityconduit.types.CommandType.BLOCK.name()));
   }

   private PartRow partRow(String name, Section command, String part) {
      Section section = CommandParts.section(command, part);
      List<String> names = CommandParts.names(part);
      boolean usage = CommandParts.usage(part) > 0;
      String own = names.isEmpty() ? name : names.get(names.size() - 1);
      String text = scalar(section.get(usage ? CommandFactory.ARGUMENTS : "command"));
      List<CommandParameter> parameters = usage ? CommandValidator.parseArguments(text, CommandFactory.ARGUMENTS, "", new Problems())
         : text.isEmpty() ? List.of() : CommandValidator.parseCommandLine(own, text, "", new Problems());
      StringBuilder line = new StringBuilder("/" + name);
      names.forEach(one -> line.append(' ').append(one));
      List<ParameterRow> takes = new ArrayList<>();
      for (CommandParameter parameter : parameters == null ? List.<CommandParameter>of() : parameters) {
         line.append(' ').append(parameter.shown());
         takes.add(new ParameterRow(parameter.name, parameter.baseType(), parameter.isOptional()));
      }

      String type = CommandFactory.typeOf(section);
      type = type.isEmpty() && usage ? CommandFactory.WITH_ACTIONS : type;
      boolean list = this.registries.commands().has(type, CommandTypeRegistry.Capability.ACTION_LIST);
      Map<String, List<ActionRow>> handlers = new LinkedHashMap<>();
      for (ActionSlotRegistry.Slot slot : this.slotsOf(DraftTarget.Kind.COMMAND)) {
         if (!slot.required() && section.contains(slot.key())) {
            handlers.put(slot.key(), this.actionRowsOf(section.get(slot.key())));
         }
      }

      List<String> foreign = new ArrayList<>();
      for (String key : section.getRoutesAsStrings(false)) {
         if (!key.equals(SubcommandForms.KEY) && !CommandSchema.allKnownKeys(this.registries.commands(), usage).contains(key)) {
            foreign.add(key);
         }
      }

      List<String> aliases = new ArrayList<>();
      for (Object alias : section.get("aliases") instanceof List<?> many ? many : section.get("aliases") == null ? List.of() : List.of(section.get("aliases"))) {
         aliases.add(String.valueOf(alias));
      }

      return new PartRow(part, own, line.toString(), takes, usage ? text : text.indexOf('[') < 0 ? "" : text.substring(text.indexOf('[')), type, scalar(section.get("permission")), aliases,
         !Boolean.FALSE.equals(CommandValidator.toBoolean(section.get("enabled") == null ? Boolean.TRUE : section.get("enabled"))), !list || section.contains("actions"), list, section.contains("conditions"),
         list ? this.actionRowsOf(section.get("actions")) : List.of(), handlers, foreign);
   }

   private List<ActionRow> actionRowsOf(Object written) {
      List<ActionRow> rows = new ArrayList<>();
      List<Map<String, Object>> entries = ActionLists.readList(written);
      for (int index = 0; index < entries.size(); index++) {
         rows.add(this.actionRow(index, entries.get(index)));
      }

      return rows;
   }

   // ---- M13F F4.3, M43c: subcommands, at any level ---------------------------------------------------------------

   /** The draft-aware subcommand list of a command. */
   public View subcommandList(EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.subcommandList(actor, kind, name, "");
   }

   /** @param part whose subcommands, see {@link CommandParts} */
   public View subcommandList(EditorActor actor, DraftTarget.Kind kind, String name, String part) {
      this.requireBrowse(actor);
      if (kind != DraftTarget.Kind.COMMAND) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.subcommandsBelongCommands"));
      }

      Optional<DefinitionEntry> found = this.resolveEntry(actor, kind, name);
      if (found.isEmpty()) {
         return new Failure(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noCommandNamed", "name", name));
      }

      DefinitionEntry entry = found.get();
      Section whole = this.draftSection(actor, kind, name).orElseGet(() -> this.section(entry).orElse(null));
      Section section = whole == null ? null : CommandParts.section(whole, part);
      boolean malformed = section != null && section.contains(SubcommandForms.KEY) && !section.isSection(SubcommandForms.KEY);
      List<SubcommandRow> rows = new ArrayList<>();
      if (section != null && section.isSection(SubcommandForms.KEY)) {
         Section subs = section.getSection(SubcommandForms.KEY);
         for (String childName : subs.getRoutesAsStrings(false)) {
            if (!subs.isSection(childName)) {
               continue;
            }

            Section child = subs.getSection(childName);
            String type = CommandFactory.typeOf(child);
            Map<String, String> values = new LinkedHashMap<>();
            for (FieldSpec spec : CommandSchema.form(this.registries.commands(), type).fields()) {
               if (spec.key().equals(CommandSchema.TYPE)) {
                  continue;
               }

               values.put(spec.key(), FieldCodec.display(spec.kind(), child.get(spec.key())));
            }

            List<String> inactive = new ArrayList<>();
            List<String> foreign = new ArrayList<>();
            for (String key : child.getRoutesAsStrings(false)) {
               if (key.equals(SubcommandForms.KEY)) {
                  continue; // M43c: its own subcommands, which are parts of the command like it
               } else if (!CommandSchema.allKnownKeys(this.registries.commands()).contains(key)) {
                  foreign.add(key);
               } else if (!type.isBlank() && CommandSchema.isKnownType(this.registries.commands(), type)
                  && !CommandSchema.isAllowed(this.registries.commands(), type, key)) {
                  // Known, but the child's current type does not use it: inactive, kept.
                  inactive.add(key);
               }
            }

            rows.add(new SubcommandRow(childName, type, values, inactive, foreign));
         }
      }

      return new SubcommandList(entry, this.registries.commands().ids(), rows, malformed, editorWritable(entry, actor));
   }

   public Operation addSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String child, String type, Map<String, Object> fields) {
      return this.addSubcommand(actor, kind, name, "", child, type, fields);
   }

   /** @param part the command or subcommand it belongs to, see {@link CommandParts} */
   public Operation addSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String part, String child, String type, Map<String, Object> fields) {
      return this.formChanged(actor, kind, name, part, (document, route) -> SubcommandForms.add(this.registries.commands(), document, route, child, type, fields));
   }

   public Operation editSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String child, String type, Map<String, Object> fields) {
      return this.editSubcommand(actor, kind, name, "", child, type, fields);
   }

   /** @param part the command or subcommand it belongs to, see {@link CommandParts} */
   public Operation editSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String part, String child, String type, Map<String, Object> fields) {
      return this.formChanged(actor, kind, name, part, (document, route) -> SubcommandForms.update(this.registries.commands(), document, route, child, type, fields));
   }

   public Operation deleteSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String child) {
      return this.deleteSubcommand(actor, kind, name, "", child);
   }

   /** @param part the command or subcommand it belongs to, see {@link CommandParts} */
   public Operation deleteSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String part, String child) {
      return this.formChanged(actor, kind, name, part, (document, route) -> SubcommandForms.remove(document, route, child));
   }

   public Operation renameSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String child, String newName) {
      return this.renameSubcommand(actor, kind, name, "", child, newName);
   }

   /** @param part the command or subcommand it belongs to, see {@link CommandParts} */
   public Operation renameSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String part, String child, String newName) {
      return this.formChanged(actor, kind, name, part, (document, route) -> SubcommandForms.rename(document, route, child, newName));
   }

   public Operation moveSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String child, int delta) {
      return this.moveSubcommand(actor, kind, name, "", child, delta);
   }

   /** @param part the command or subcommand it belongs to, see {@link CommandParts} */
   public Operation moveSubcommand(EditorActor actor, DraftTarget.Kind kind, String name, String part, String child, int delta) {
      return this.formChanged(actor, kind, name, part, (document, route) -> SubcommandForms.move(document, route, child, delta));
   }

   /** The draft route of a command's action list. */
   public static String listRoute(String name) {
      return name + ".actions";
   }

   /** A command must be one that has a list of actions; a trigger always has one. */
   private void requireList(DraftTarget.Kind kind, String name, String type) {
      if (kind == DraftTarget.Kind.COMMAND && !type.isBlank() && !this.registries.commands().has(type, CommandTypeRegistry.Capability.ACTION_LIST)) {
         throw new EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.commandSetTypeBeforeEditing", "name", name, "type", type, "listType", this.registries.commands().withCapability(CommandTypeRegistry.Capability.ACTION_LIST).stream().findFirst().orElse("sequence")));
      }
   }

   private void requireCommandForm(DraftTarget.Kind kind) {
      if (kind != DraftTarget.Kind.COMMAND) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.commandFormsAvailableCommandsTrigger"));
      }
   }

   /**
    * The writable draft for a definition: the admin's live draft when it already targets the same writable definition
    * (so a builder session accumulates edits and saves once), otherwise a fresh draft opened from the resolved,
    * allow-listed source file. A brand-new definition that exists only in the open draft therefore keeps working.
    */
   private DraftSession writableDraft(EditorActor actor, DraftTarget.Kind kind, String name) {
      Optional<DraftSession> live = this.service.sessions().find(actor.id(), kind);
      if (live.isPresent()) {
         DraftSession session = live.get();
         DraftTarget target = session.target();
         if (target.kind() == kind && target.name().equalsIgnoreCase(name) && TargetPolicy.writable(target)) {
            session.touch(this.service.sessions().now());
            return session;
         }
      }

      DefinitionEntry entry = this.requireWritable(kind, name);
      return this.openIn(actor, kind, name, Path.of(entry.file()));
   }

   /** The catalog entry for a definition, or null for a brand-new name that lives only in the open draft. */
   private DefinitionEntry entryOf(DraftTarget.Kind kind, String name) {
      return this.catalog.get().find(kind, name).orElse(null);
   }

   private void applyOps(DraftSession session, List<EditOp> ops) {
      session.editBatch(ops, this.service.sessions().now());
   }

   private static String scalar(Object value) {
      if (value == null) {
         return "";
      }

      if (value instanceof Section || value instanceof Map || value instanceof List) {
         return "";
      }

      return String.valueOf(value).trim();
   }

   /**
    * M14: re-validates the actor's open draft and returns it as an operation, so a draft left open can be reviewed and
    * applied without making another edit. Fails when there is no draft with changes.
    */
   public Operation reviewOpenDraft(EditorActor actor) {
      this.requireEdit(actor);
      this.service.sessions().releaseIfUnchanged(actor.id());
      DraftSession session = this.service.sessions().find(actor.id()).orElse(null);
      if (session == null) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noOpenDraftStartEdit"));
      }

      return this.validated(actor, session, this.entryOf(session.target().kind(), session.target().name()));
   }

   /**
    * M44a: why the check has not looked at the definition in a draft, so that nobody reads "no problems" there: a command that
    * does nothing yet, or one that is switched off. Empty when it has been looked at.
    */
   public static Optional<com.bachcter.velocityconduit.i18n.Text> unchecked(DraftSession session) {
      DraftTarget target = session.target();
      Section section = DraftRoutes.section(session.document(), target.kind(), target.name());
      if (section == null) {
         return Optional.empty();
      }

      if (target.kind() == DraftTarget.Kind.COMMAND && CommandFactory.typeOf(section).isBlank()) {
         return Optional.of(com.bachcter.velocityconduit.i18n.Text.of("chat.editor.review.unchecked"));
      }

      return DefinitionCatalog.isEnabled(section) ? Optional.empty() : Optional.of(com.bachcter.velocityconduit.i18n.Text.of("chat.editor.review.off"));
   }

   // ---- M44b: what a page of the chat editor needs -----------------------------------------------------

   /** The open draft of a definition and what it changes there; null when there is none that changes anything. */
   public record Pending(DraftSession session, List<DraftChanges.Change> changes) {
      /** So many changes; typed text that differs in its comments only is one as well. */
      public int count() {
         return Math.max(1, this.changes.size());
      }
   }

   public Pending pending(EditorActor actor, DraftTarget.Kind kind, String name) {
      DraftSession session = this.service.sessions().find(actor.id(), kind).orElse(null);
      if (session == null || !session.target().name().equalsIgnoreCase(name) || !session.changed()) {
         return null;
      }

      YamlDocument base = session.base();
      return new Pending(session, DraftChanges.between(base == null ? null : DraftRoutes.section(base, kind, session.target().name()),
         DraftRoutes.section(session.document(), kind, session.target().name())));
   }

   /** The definition as it is known, also one that only stands in the person's draft. */
   public Optional<DefinitionEntry> entry(EditorActor actor, DraftTarget.Kind kind, String name) {
      this.requireBrowse(actor);
      return this.resolveEntry(actor, kind, name);
   }

   /** Whether the definition stands in a file, not only in somebody's draft. */
   public boolean saved(DraftTarget.Kind kind, String name) {
      return this.catalog.get().find(kind, name).isPresent();
   }

   /** Switches a definition on or off in its draft, with the other changes: a new one, or one that is being changed. */
   public Operation draftEnabled(EditorActor actor, DraftTarget.Kind kind, String name, boolean enabled) {
      this.requireEdit(actor);
      DraftSession session = this.writableDraft(actor, kind, name);
      session.edit(EditOp.set(definitionRoute(session, kind, name) + ".enabled", enabled), this.service.sessions().now());
      return this.validated(actor, session, this.entryOf(kind, name));
   }

   /** What is written for a definition, or for one part of it, as plain maps and lists; the open draft counts. Empty when it is not there. */
   public Map<String, Object> written(EditorActor actor, DraftTarget.Kind kind, String name, String part) {
      this.requireBrowse(actor);
      Section section = this.draftSection(actor, kind, name).orElseGet(() -> this.resolveEntry(actor, kind, name).flatMap(this::section).orElse(null));
      section = section == null || part == null || part.isEmpty() ? section : CommandParts.section(section, part);
      Map<String, Object> out = new LinkedHashMap<>();
      if (section != null && EditOp.deepCopy(section) instanceof Map<?, ?> map) {
         map.forEach((key, value) -> out.put(String.valueOf(key), value));
      }
      return out;
   }

   /**
    * Takes the last change of a draft back, or puts back what was taken. A draft that has nothing left to save is closed.
    *
    * @return the draft as it is then, or null when it is closed
    */
   public Operation step(EditorActor actor, DraftTarget.Kind kind, boolean back) {
      this.requireEdit(actor);
      DraftSession session = this.service.sessions().find(actor.id(), kind).orElse(null);
      boolean done;
      try {
         done = session != null && (back ? session.undo(this.service.sessions().now()) : session.redo(this.service.sessions().now()));
      } catch (Exception e) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.couldOpenDraft", "error", message(e)));
      }
      if (!done) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of(back ? "diag.editorBrowser.nothingToUndo" : "diag.editorBrowser.nothingToRedo"));
      }

      if (!session.changed() && !session.canRedo()) {
         this.service.sessions().focus(actor.id(), kind);
         this.service.sessions().releaseIfUnchanged(actor.id());
         return null;
      }

      return this.validated(actor, session, this.entryOf(kind, session.target().name()));
   }

   /** Re-validates the session and returns it; the writer validates the exact bytes again before touching the disk. */
   Operation validated(EditorActor actor, DraftSession session, DefinitionEntry entry) {
      DraftValidator.Result result = this.service.validate(actor, session);
      return new Operation(session, result, entry);
   }

   /**
    * Opens the M8d guided trigger editor for a managed trigger. Unlike the one-shot CRUD operations, this reuses the
    * admin's existing draft when it targets the same trigger, so an admin can fill in several fields across commands
    * before confirming.
    */
   public TriggerEditor trigger(EditorActor actor, String name) {
      this.requireEdit(actor);
      if (this.entryOf(DraftTarget.Kind.TRIGGER, name) == null) {
         return this.triggerDraft(actor, name); // M44a: a new one stands only in the draft
      }

      DefinitionEntry entry = this.requireWritable(DraftTarget.Kind.TRIGGER, name);
      return new TriggerEditor(this, actor, entry, this.openTrigger(actor, name, entry));
   }

   /**
    * M10 add: the read-only trigger event/scope settings for the web form. It works for a brand-new trigger that exists
    * only in the actor's open draft as well as for a loaded one, and never mutates the draft.
    */
   public TriggerSettings draftTriggerSettings(EditorActor actor, String name) {
      this.requireBrowse(actor);
      DefinitionEntry entry = this.resolveEntry(actor, DraftTarget.Kind.TRIGGER, name)
         .orElseThrow(() -> new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noTriggerNamed", "name", name)));
      Section section = this.draftSection(actor, DraftTarget.Kind.TRIGGER, name).orElseGet(() -> this.section(entry).orElse(null));
      Set<String> events = eventIds(section == null ? null : section.get("on"));
      Object rawScope = section == null ? null : section.get("scope");
      String scope = rawScope == null ? null : String.valueOf(rawScope).trim().toLowerCase(Locale.ROOT);
      boolean proxyWide = this.triggerSchema.isProxyWide(events, scope);

      List<String> shown = new ArrayList<>();
      List<String> hidden = new ArrayList<>();
      for (TriggerSchema.Field field : TriggerSchema.Field.values()) {
         if (field == TriggerSchema.Field.ACTIONS) {
            continue;
         }

         String key = field.key;
         (this.triggerSchema.rule(field, events, scope).shown() ? shown : hidden).add(key);
      }

      Map<String, Object> values = new LinkedHashMap<>();
      if (section != null) {
         for (String key : section.getRoutesAsStrings(false)) {
            values.put(key, webValue(section.get(key)));
         }
      }

      return new TriggerSettings(
         entry, new ArrayList<>(events), scope, proxyWide, this.triggerSchema.eventIds(), shown, hidden, values,
         referenceNames(section == null ? null : section.get("then")),
         this.triggerSchema.rule(TriggerSchema.Field.SCOPE, events, scope).when(),
         this.triggerSchema.eventContexts(),
         this.triggerSchema.eventCapabilities(),
         this.triggerSchema.fieldViews(events, scope),
         this.conditionSchemaWithIntegrations(),
         this.slotsOf(DraftTarget.Kind.TRIGGER),
         dedicatedFields(),
         this.eventInfoWithIntegrations()
      );
   }

   private volatile java.util.function.Function<String, java.util.Optional<com.bachcter.velocityconduit.integration.IntegrationReport>> integrationView = id -> java.util.Optional.empty();

   /**
    * Lets the pickers say when an event or condition needs an integration that is not active (M16). Without a view (the
    * default) nothing is marked.
    */
   public void integrationView(java.util.function.Function<String, java.util.Optional<com.bachcter.velocityconduit.integration.IntegrationReport>> view) {
      this.integrationView = view == null ? id -> java.util.Optional.empty() : view;
   }

   /** M17c: the Wiki reference, from these registries and the current integration states. Read-only. */
   public Map<String, Object> referenceCatalog() {
      return ReferenceCatalog.build(this.registries(), this.integrationView);
   }

   /** Adds {@code needsName} / {@code needsState} when {@code requires} names an integration that is not active. */
   private void markIfInactive(Map<String, ? super String> target, Object requires) {
      String id = requires == null ? "" : String.valueOf(requires);
      if (id.isEmpty()) {
         return;
      }

      com.bachcter.velocityconduit.integration.IntegrationReport report = this.integrationView.apply(id).orElse(null);
      if (report != null && !report.active()) {
         target.put("needsName", report.displayName());
         target.put("needsState", report.state().name().toLowerCase(Locale.ROOT));
      }
   }

   private Map<String, Map<String, String>> eventInfoWithIntegrations() {
      Map<String, Map<String, String>> out = new LinkedHashMap<>();
      this.triggerSchema.eventPresentation().forEach((id, info) -> {
         Map<String, String> copy = new LinkedHashMap<>(info);
         this.markIfInactive(copy, info.get("requires"));
         out.put(id, copy);
      });
      return out;
   }

   /** What the pages need to put a condition into words: the same as a trigger's settings carry. */
   public Map<String, Object> conditionSchema() {
      return this.conditionSchemaWithIntegrations();
   }

   @SuppressWarnings("unchecked") // the schema is a tree of String-keyed maps; a Map cast cannot be checked at run time
   private Map<String, Object> conditionSchemaWithIntegrations() {
      Map<String, Object> schema = this.triggerSchema.conditionSchema();
      for (Object scope : schema.values()) {
         Object leaves = ((Map<String, Object>)scope).get("leaves");
         if (leaves instanceof List<?> list) {
            for (Object leaf : list) {
               this.markIfInactive((Map<String, Object>)leaf, ((Map<String, Object>)leaf).get("requires"));
            }
         }
      }

      return schema;
   }

   /**
    * The trigger keys that have their own control (the events picker, the scope select, the hot enable switch and one
    * block editor per action list), so the page can leave them out of the plain field summary without a list of its own.
    */
   private List<String> dedicatedFields() {
      List<String> keys = new ArrayList<>(List.of("on", "scope", "enabled"));
      this.slotsOf(DraftTarget.Kind.TRIGGER).forEach(slot -> keys.add(slot.key()));
      return keys;
   }

   /** M10 add: sets a trigger's whole event list through the shared {@link TriggerEditor} (at least one event is required). */
   public Operation setTriggerEvents(EditorActor actor, String name, List<String> events) {
      this.requireEdit(actor);
      return this.triggerDraft(actor, name).setEvents(events);
   }

   /** M10 add: sets (or clears, with {@code null}) a trigger's scope through the shared {@link TriggerEditor}. */
   public Operation setTriggerScope(EditorActor actor, String name, String scope) {
      this.requireEdit(actor);
      String value = scope == null || scope.isBlank() ? null : scope.trim();
      return this.triggerDraft(actor, name).setScope(value);
   }

   /**
    * M10 add: applies a trigger's events and scope together in one validated edit, so a settings form saves atomically
    * through the shared trigger editor. At least one event is required.
    */
   public Operation setTriggerSettings(EditorActor actor, String name, List<String> events, String scope) {
      this.requireEdit(actor);
      TriggerEditor editor = this.triggerDraft(actor, name);
      // Event and scope must be validated as one final state. Applying them in two steps can partially mutate the draft
      // when the intermediate state is invalid, or reject a stale scope value from the previously displayed form.
      return editor.setSettings(events, scope);
   }

   /** Edits one typed trigger setting through the shared guided editor. */
   public Operation setTriggerField(EditorActor actor, String name, String field, Object value, boolean clear) {
      this.requireEdit(actor);
      TriggerEditor editor = this.triggerDraft(actor, name);
      return clear ? editor.removeField(field) : editor.setField(field, value);
   }

   /**
    * The writable trigger draft for an event/scope edit, resolved the same way as the action editor: the actor's own
    * draft when it already targets the trigger (including a brand-new trigger that lives only in the draft), otherwise a
    * fresh draft opened from the resolved allow-listed source.
    */
   private TriggerEditor triggerDraft(EditorActor actor, String name) {
      DraftSession session = this.writableDraft(actor, DraftTarget.Kind.TRIGGER, name);
      DefinitionEntry entry = this.resolveEntry(actor, DraftTarget.Kind.TRIGGER, name)
         .orElseThrow(() -> new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noTriggerNamed", "name", name)));
      return new TriggerEditor(this, actor, entry, session);
   }

   private DraftSession openTrigger(EditorActor actor, String name, DefinitionEntry entry) {
      var existing = this.service.sessions().find(actor.id(), DraftTarget.Kind.TRIGGER);
      if (existing.isPresent()) {
         DraftSession session = existing.get();
         if (session.target().kind() == DraftTarget.Kind.TRIGGER
            && session.target().name().equalsIgnoreCase(name)
            && session.target().sourceName().equalsIgnoreCase(entry.file())) {
            session.touch(this.service.sessions().now());
            return session;
         }
      }

      return this.openIn(actor, DraftTarget.Kind.TRIGGER, name, Path.of(entry.file()));
   }

   private DraftSession open(EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.openIn(actor, kind, name, managedFile(kind));
   }

   DraftSession openIn(EditorActor actor, DraftTarget.Kind kind, String name, Path file) {
      return this.openIn(actor, new DraftTarget(kind, name, file));
   }

   private DraftSession openIn(EditorActor actor, DraftTarget target) {
      this.requireNoUnsavedDraftElsewhere(actor, target);
      try {
         return target.allowManualAppend() ? this.service.openForCreate(actor, target) : this.service.open(actor, target);
      } catch (EditorService.EditorPermissionException e) {
         throw e;
      } catch (Exception e) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.couldOpenDraft", "error", message(e)));
      }
   }

   /**
    * M13F F2: opening a different target must never implicitly replace a Draft that holds unsaved edits. A Draft with
    * no recorded operation has nothing to lose and is replaced as before.
    */
   private void requireNoUnsavedDraftElsewhere(EditorActor actor, DraftTarget target) {
      // M36: only a draft of the same kind is in the way; the other kind's draft lives beside it
      Optional<DraftSession> existing = this.service.sessions().find(actor.id(), target.kind());
      if (existing.isEmpty() || !existing.get().changed()) {
         return;
      }

      if (this.replaceableDraft.test(actor.id(), existing.get())) {
         return;
      }

      DraftTarget held = existing.get().target();
      boolean same = held.kind() == target.kind()
         && held.name().equalsIgnoreCase(target.name())
         && held.sourceName().equalsIgnoreCase(target.sourceName());
      if (!same) {
         throw new DraftSwitchRequiredException(held.kind(), held.name(), target.kind(), target.name());
      }
   }

   /**
    * M13F F2 compare-and-set: the revision the caller last saw for this definition's Draft. A caller with no open
    * Draft for the target sees revision 0. {@code null} means "unconditional" (the interactive Chat flow, which always
    * reads the latest state). A mismatch throws {@link RevisionConflictException} and changes nothing.
    */
   public void requireRevision(EditorActor actor, DraftTarget.Kind kind, String name, Integer expectedRevision) {
      this.requireBrowse(actor);
      if (expectedRevision == null) {
         return;
      }

      int current = this.service.sessions().find(actor.id(), kind)
         .filter(session -> session.target().kind() == kind && session.target().name().equalsIgnoreCase(name))
         .map(DraftSession::revision)
         .orElse(0);
      if (current != expectedRevision) {
         throw new RevisionConflictException(expectedRevision, current);
      }
   }

   /** The editor-managed file for a kind; a definition named {@code name} lives under that key in it. */
   public static Path managedFile(DraftTarget.Kind kind) {
      return Path.of(kind.directory() + "/_editor.yml");
   }

   private void requireBrowse(EditorActor actor) {
      if (!EditorPermission.canBrowse(actor)) {
         throw new EditorService.EditorPermissionException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.youDoHavePermissionUse", "browse", EditorPermission.BROWSE));
      }
   }

   void requireEdit(EditorActor actor) {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.youDoHavePermissionEdit", "edit", EditorPermission.EDIT));
      }
   }

   private void requireValidName(DraftTarget.Kind kind, String name) {
      if (!CommandValidator.isValidName(name)) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.validNameUseLettersDigits", "name", name, "kind", kindText(kind)));
      }

      if (kind == DraftTarget.Kind.COMMAND && CommandValidator.isReservedCommandName(name)) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.reservedCommandName", "name", name));
      }

      if (name.length() > MAX_NAME_LENGTH) {
         throw new EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.nameTooLongCharactersMaximum", "kind", kindText(kind), "lengthCount", name.length(), "maxNameLength", MAX_NAME_LENGTH));
      }
   }

   private void requireNameFree(DraftTarget.Kind kind, String name, String except) {
      if (except != null && name.equalsIgnoreCase(except)) {
         return;
      }

      List<String> files = this.catalog.get().filesDefining(kind, name);
      if (!files.isEmpty()) {
         throw new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.namedAlreadyExists", "kind", kindText(kind), "name", name, "files", String.join(", ", files)));
      }
   }

   /**
    * The definition must resolve to a source the shared {@link TargetPolicy} allows to be written within the
    * server-owned commands/triggers directories. All supported source classes are writable; default/manual origin
    * determines confirmation policy rather than whether the editor can stage a draft.
    */
   DefinitionEntry requireWritable(DraftTarget.Kind kind, String name) {
      DefinitionEntry entry = this.catalog.get().find(kind, name)
         .orElseThrow(() -> new EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.noNamed2", "kind", kindText(kind), "name", name)));
      if (!TargetPolicy.writable(entry)) {
         throw new EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.editorBrowser.doesResolveWritableYamlSource", "name", name));
      }

      return entry;
   }

   private boolean editorWritable(DefinitionEntry entry, EditorActor actor) {
      if (!EditorPermission.canEdit(actor)) {
         return false;
      }
      if (TargetPolicy.writable(entry)) {
         return true;
      }

      // A manual-file Add draft carries a marker for its creation lifecycle; normal manual definitions are also
      // editable because the source policy now allows all server-resolved YAML files.
      DraftSession session = this.service.sessions().find(actor.id(), entry.kind()).orElse(null);
      return session != null
         && session.target().allowManualAppend()
         && session.target().kind() == entry.kind()
         && session.target().name().equalsIgnoreCase(entry.name())
         && session.target().sourceName().equalsIgnoreCase(entry.file());
   }

   /**
    * The definition's entry, from the live catalog when the loader knows it or, for a brand-new definition that exists
    * only in the actor's open draft, a synthetic entry built from that draft (M10 add). The synthetic entry inherits
    * the source classification of its server-resolved draft target: an implicit new editor source is MANAGED while it
    * remains a not-yet-existing target, whereas Add-to-file keeps the selected source's manual/default/managed origin.
    * No client-supplied path or filename convention establishes provenance.
    */
   private Optional<DefinitionEntry> resolveEntry(EditorActor actor, DraftTarget.Kind kind, String name) {
      Optional<DefinitionEntry> live = this.catalog.get().find(kind, name);
      if (live.isPresent()) {
         return live;
      }

      Optional<Section> draft = this.draftSection(actor, kind, name);
      if (draft.isEmpty()) {
         return Optional.empty();
      }

      DraftSession session = this.service.sessions().find(actor.id()).orElse(null);
      if (session == null) {
         return Optional.empty();
      }

      Section section = draft.get();
      boolean enabled = DefinitionCatalog.isEnabled(section);
      String type = kind == DraftTarget.Kind.COMMAND
         ? DefinitionCatalog.commandType(section)
         : DefinitionCatalog.triggerEvents(section);
      String summary = kind == DraftTarget.Kind.COMMAND
         ? DefinitionCatalog.commandSummary(section)
         : DefinitionCatalog.triggerSummary(section);
      TargetPolicy.Source provenance = TargetPolicy.classify(session.target());
      boolean managed = provenance == TargetPolicy.Source.MANAGED;
      return Optional.of(
         new DefinitionEntry(kind, name, session.target().sourceName(), managed, enabled, type, summary, provenance)
      );
   }

   private Optional<Section> section(DefinitionEntry entry) {
      for (var source : entry.kind() == DraftTarget.Kind.COMMAND ? this.commandSources() : this.triggerSources()) {
         if (!source.file().equals(entry.file())) {
            continue;
         }

         Section root = source.definitions();
         if (root != null && root.isSection(entry.name())) {
            return Optional.of(root.getSection(entry.name()));
         }
      }

      return Optional.empty();
   }

   private List<com.bachcter.velocityconduit.configs.ConfigManager.Source> commandSources() {
      return this.service.context().commandSources();
   }

   private List<com.bachcter.velocityconduit.configs.ConfigManager.Source> triggerSources() {
      return this.service.context().triggerSources();
   }

   /** M44d: which triggers start which others, with what the reader has changed and not saved yet. */
   public Map<String, Object> links(EditorActor actor) {
      this.requireBrowse(actor);
      DraftSession session = this.service.sessions().find(actor.id()).orElse(null);
      return TriggerLinks.of(this.commandSources(), this.triggerSources(), (kind, name) ->
         session != null && session.target().kind() == kind && name.equalsIgnoreCase(session.target().name()) ? this.draftSection(actor, kind, name) : Optional.empty());
   }

   /** M38d: what is loaded, looked through for what cannot work as written; M40a: and the runs that failed. */
   public CheckUp.Result checkUp(java.util.Collection<String> servers, List<com.bachcter.velocityconduit.triggers.RunHistory.Tally> runs, long now) {
      return CheckUp.run(this.service.context(), servers, runs, now);
   }

   /** Converts BoostedYAML sections and nested collections into JSON-safe values for the web form. */
   public static Object webValue(Object value) {
      if (value instanceof Section section) {
         Map<String, Object> out = new LinkedHashMap<>();
         for (Object rawKey : section.getKeys()) {
            String key = String.valueOf(rawKey);
            out.put(key, webValue(section.get(key)));
         }
         return out;
      }
      if (value instanceof Map<?, ?> map) {
         Map<String, Object> out = new LinkedHashMap<>();
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            out.put(String.valueOf(entry.getKey()), webValue(entry.getValue()));
         }
         return out;
      }
      if (value instanceof List<?> list) {
         List<Object> out = new ArrayList<>(list.size());
         for (Object item : list) {
            out.add(webValue(item));
         }
         return out;
      }
      return value;
   }

   private static String describe(Object value) {
      if (value instanceof Section section) {
         return Messages.server("preview.count.fields", "count", section.getKeys().size());
      }

      if (value instanceof List<?> list) {
         return Messages.server("preview.count.items", "count", list.size());
      }

      if (value instanceof Map<?, ?> map) {
         return Messages.server("preview.count.fields", "count", map.size());
      }

      return String.valueOf(value);
   }

   /** Returns the configured then targets as names, never as the display-only "N item(s)" summary. */
   private static List<String> referenceNames(Object value) {
      if (value == null || value instanceof Section || value instanceof Map<?, ?>) {
         return List.of();
      }

      List<String> names = new ArrayList<>();
      if (value instanceof List<?> list) {
         for (Object item : list) {
            if (item == null || item instanceof Section || item instanceof Map<?, ?>) {
               continue;
            }

            String name = String.valueOf(item).trim();
            if (!name.isEmpty()) {
               names.add(name);
            }
         }
      } else {
         String text = String.valueOf(value).trim();
         if (text.isEmpty()) {
            return List.of();
         }

         if (text.startsWith("[") && text.endsWith("]")) {
            text = text.substring(1, text.length() - 1);
         }

         for (String part : text.split(",")) {
            String name = part.trim();
            if (!name.isEmpty()) {
               names.add(name);
            }
         }
      }

      return List.copyOf(names);
   }

   /** "command" / "trigger" as a translatable word inside a message. */
   private static com.bachcter.velocityconduit.i18n.Text kindText(DraftTarget.Kind kind) {
      return com.bachcter.velocityconduit.i18n.Text.of(kind == DraftTarget.Kind.COMMAND ? "chat.kind.command" : "chat.kind.trigger");
   }

   private static String message(Exception e) {
      return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
   }
}
