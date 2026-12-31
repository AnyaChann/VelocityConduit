package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.HttpExchange;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DefinitionFileManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.web.WebServer.ApplyCode;
import com.bachcter.velocityconduit.web.WebServer.FileDeleteResult;
import com.bachcter.velocityconduit.web.WebServer.PendingFileDelete;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The definition and file routes of the editor API, carved out of {@link WebServer}: listing, creating, renaming and deleting
 * files and definitions, the detail view, and every mutation of a definition (its form, actions, steps and subcommands).
 * It holds no state of its own; the server, the sessions and the editor stay in the owner.
 */
final class DefinitionRoutes {
   private final WebServer owner;

   DefinitionRoutes(WebServer owner) {
      this.owner = owner;
   }

   void handleListing(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind) throws IOException {
      Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
      int page = WebServer.parseInt(query.get("page"), 1);
      int pageSize = WebServer.parseInt(query.get("pageSize"), WebServer.DEFAULT_PAGE_SIZE);
      EditorBrowser.View view = this.owner.browser.listing(actor, kind, query.get("query"), typeIds(query.get("types")), page, pageSize);
      if (!(view instanceof EditorBrowser.Listing listing)) {
         this.owner.send(exchange, 200, WebViews.failure(WebServer.failureOf(view)), null);
         return;
      }

      Map<String, Object> out = WebViews.listing(listing);
      out.put("fresh", this.owner.browser.fresh());
      try {
         out.put("files", this.fileRows(kind));
      } catch (IOException e) {
         this.owner.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.couldListYamlFiles", "message", (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
         return;
      }
      this.owner.send(exchange, 200, out, null);
   }

   /** The type ids a search names besides its text ("types=first_join,interval"); at most 100 are read. */
   private static List<String> typeIds(String raw) {
      return raw == null || raw.isBlank()
         ? List.of()
         : java.util.Arrays.stream(raw.toLowerCase(Locale.ROOT).split(",")).map(String::trim).filter(id -> !id.isEmpty()).limit(100).toList();
   }

   void handleFileListing(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind) throws IOException {
      this.owner.browser.listing(actor, kind, "", 1, 1); // enforces the same browse permission as the definitions API
      try {
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("kind", kind == DraftTarget.Kind.COMMAND ? "command" : "trigger");
         out.put("files", this.fileRows(kind));
         this.owner.send(exchange, 200, out, null);
      } catch (IOException e) {
         this.owner.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.couldListYamlFiles", "message", (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
      }
   }

   private List<Map<String, Object>> fileRows(DraftTarget.Kind kind) throws IOException {
      List<DefinitionEntry> definitions = this.owner.browser.catalog().all(kind);
      List<Map<String, Object>> rows = new ArrayList<>();
      for (DefinitionFileManager.FileEntry file : this.owner.browser.service().files().list(kind, definitions)) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("name", file.name());
         row.put("path", file.path());
         row.put("origin", file.origin());
         row.put("definitions", file.definitions());
         row.put("sizeBytes", file.sizeBytes());
         row.put("fingerprint", file.fingerprint());
         rows.add(row);
      }
      return rows;
   }

   void handleFileDetail(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      this.owner.browser.listing(actor, kind, "", 1, 1);
      for (Map<String, Object> file : this.fileRows(kind)) {
         if (name.equals(file.get("name"))) {
            this.owner.send(exchange, 200, file, null);
            return;
         }
      }
      this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.yamlFileFound"));
   }

   void handleFileCreate(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      DefinitionFileManager.Mutation mutation = this.owner.browser.service().files().create(actor, kind, WebServer.string(body.get("name")));
      this.owner.send(exchange, mutation.status(), this.fileMutationBody(mutation), null);
   }

   void handleFileRename(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String oldName) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      String sourcePath = (kind == DraftTarget.Kind.COMMAND ? "commands/" : "triggers/") + oldName;
      if (this.actorHasDraftFor(actor, sourcePath)) {
         this.owner.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.discardApplyOpenDraftFile"));
         return;
      }
      DefinitionFileManager.Mutation mutation = this.owner.browser.service().files().rename(
         actor, kind, oldName, WebServer.string(body.get("name")), WebServer.string(body.get("fingerprint")),
         Boolean.TRUE.equals(body.get("confirmed"))
      );
      this.owner.send(exchange, mutation.status(), this.fileMutationBody(mutation), null);
   }

   void handleFileDelete(HttpExchange exchange, EditorActor actor, WebSessions.Session session, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      String sourcePath = (kind == DraftTarget.Kind.COMMAND ? "commands/" : "triggers/") + name;
      if (this.actorHasDraftFor(actor, sourcePath)) {
         this.owner.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.discardApplyOpenDraftFile2"));
         return;
      }

      String fingerprint = WebServer.string(body.get("fingerprint"));
      DefinitionFileManager.FileEntry file = this.owner.browser.service().files().list(kind, List.of()).stream()
         .filter(entry -> entry.name().equals(name)).findFirst().orElse(null);
      if (file != null && !"editor".equals(file.origin())) {
         if (!this.owner.applyLimiter.allow(this.owner.rateLimitKey(exchange))) {
            this.owner.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }
         if (fingerprint == null || !fingerprint.equals(file.fingerprint())) {
            this.owner.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.yamlFileChangedSinceWas"));
            return;
         }
         String code = this.mintFileDeleteCode(session, actor, kind, name, fingerprint);
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("changed", false);
         out.put("confirmationRequired", true);
         out.put("needsConsoleConfirmation", true);
         out.put("code", code);
         out.put("command", "/velocityconduit weditor delete " + code + " confirm");
         out.put("path", sourcePath);
         out.put("origin", file.origin());
         com.bachcter.velocityconduit.i18n.Text deleteMessage = com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.deleteConfirm", "origin", file.origin());
         out.put("message", deleteMessage.english());
         out.put("text", deleteMessage.toJson());
         this.owner.send(exchange, 409, out, null);
         return;
      }

      DefinitionFileManager.Mutation mutation = this.owner.browser.service().files().delete(
         actor, kind, name, fingerprint, Boolean.TRUE.equals(body.get("confirmed"))
      );
      this.owner.send(exchange, mutation.status(), this.fileMutationBody(mutation), null);
   }

   private String mintFileDeleteCode(WebSessions.Session session, EditorActor actor, DraftTarget.Kind kind, String name, String fingerprint) {
      synchronized (this.owner.pendingFileDeletes) {
         long now = this.owner.clock.getAsLong();
         this.owner.pendingFileDeletes.values().removeIf(entry -> entry.expiresAt() <= now);
         String code;
         do {
            StringBuilder value = new StringBuilder(32);
            for (int i = 0; i < 32; i++) value.append(WebServer.DELETE_CODE_ALPHABET[this.owner.deleteCodeRandom.nextInt(WebServer.DELETE_CODE_ALPHABET.length)]);
            code = value.toString();
         } while (this.owner.pendingFileDeletes.containsKey(code));
         this.owner.pendingFileDeletes.put(code, new PendingFileDelete(
            code, this.owner.instanceId, session.id(), actor.id(), kind, name, fingerprint, now + WebServer.DELETE_CODE_TTL_MILLIS
         ));
         return code;
      }
   }

   /** Confirms a whole-file delete only from the proxy console, consuming a one-time code bound to the file fingerprint. */
   public FileDeleteResult confirmFileDelete(EditorActor actor, String code) {
      if (actor == null || !WebActors.CONSOLE_ID.equals(actor.id()) || !EditorPermission.canEdit(actor)) {
         return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.wholeFileDeletionConfirmationRun"));
      }

      PendingFileDelete pending;
      synchronized (this.owner.pendingFileDeletes) {
         pending = this.owner.pendingFileDeletes.get(code);
         if (pending == null || pending.expiresAt() <= this.owner.clock.getAsLong()) {
            this.owner.pendingFileDeletes.remove(code);
            return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.deleteCodeInvalidExpiredAlready"));
         }
         this.owner.pendingFileDeletes.remove(code);
      }

      if (!this.owner.instanceId.equals(pending.instanceId()) || this.owner.sessions.find(pending.sessionId()).isEmpty()) {
         return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.browserSessionProxyRunIssued2"));
      }
      EditorActor initiatingActor = this.owner.actors.resolve(pending.actorId());
      if (initiatingActor == null || !EditorPermission.canEdit(initiatingActor)) {
         return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.initiatingOperatorNoLongerHas"));
      }

      try {
         DefinitionFileManager.FileEntry current = this.owner.browser.service().files().list(pending.kind(), List.of()).stream()
            .filter(entry -> entry.name().equals(pending.name())).findFirst().orElse(null);
         if (current == null || !pending.fingerprint().equals(current.fingerprint())) {
            return new FileDeleteResult(false, current == null ? null : current.path(), null,
               com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.yamlFileChangedWasRemoved"));
         }
         DefinitionFileManager.Mutation mutation = this.owner.browser.service().files().delete(
            actor, pending.kind(), pending.name(), pending.fingerprint(), true
         );
         return new FileDeleteResult(mutation.changed(), mutation.path(), mutation.backup(), mutation.text());
      } catch (Exception e) {
         return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.couldConfirmYamlDeletion", "message", (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
      }
   }

   private boolean actorHasDraftFor(EditorActor actor, String path) {
      return this.owner.browser.currentDraft(actor).map(draft -> draft.file().equals(path)).orElse(false);
   }

   private Map<String, Object> fileMutationBody(DefinitionFileManager.Mutation mutation) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("changed", mutation.changed());
      out.put("confirmationRequired", mutation.confirmationRequired());
      out.put("defaultRecreated", mutation.defaultRecreated());
      out.put("path", mutation.path());
      out.put("origin", mutation.origin());
      out.put("backup", mutation.backup());
      out.put("message", mutation.message());
      out.put("text", mutation.text() == null ? null : mutation.text().toJson());
      return out;
   }

   /**
    * M10 add: creates a new definition in the actor's detached draft. The web layer only collects the name and, for a
    * trigger, the starting event (plus an optional scope); every field is validated by the shared core. Nothing is
    * written and no reload happens: the new definition lives in the draft until the shared apply path runs. A bad or
    * duplicate name is refused by {@link EditorBrowser#create} before any draft is opened, so an existing draft is never
    * replaced or corrupted by a failed Add.
    */
   void handleCreate(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      String name = WebServer.string(body.get("name"));
      Map<String, Object> initial = new LinkedHashMap<>();
      if (kind == DraftTarget.Kind.TRIGGER) {
         String event = WebServer.string(body.get("event"));
         if (event == null || event.isBlank()) {
            this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.triggerNeedsEventStartFrom"));
            return;
         }

         String normalised = event.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
         if (this.owner.browser.triggerSchema().event(normalised) == null) {
            this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.knownEventValid", "event", event, "eventIds", String.join(", ", this.owner.browser.triggerSchema().eventIds())));
            return;
         }

         initial.put("on", List.of(normalised));
         String scope = WebServer.string(body.get("scope"));
         if (scope != null && !scope.isBlank()) {
            initial.put("scope", scope.trim().toLowerCase(Locale.ROOT));
         }
      } else {
         String type = WebServer.string(body.get("type"));
         if (type != null && !type.isBlank()) {
            initial.put("type", type.trim().toLowerCase(Locale.ROOT));
            if (this.owner.browser.registries().commands().has(type, CommandTypeRegistry.Capability.ACTION_LIST)) {
               initial.put("actions", List.of());
            }
         }
      }

      // The web Add form may select an existing YAML source. EditorBrowser re-resolves the basename against the
      // server-owned file list and rejects stale, unknown or out-of-directory targets.
      String targetFile = WebServer.string(body.get("targetFile"));
      EditorBrowser.Operation operation = this.owner.browser.create(actor, kind, name, initial, targetFile);
      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      out.put("name", name);
      out.put("kind", kind.name().toLowerCase(Locale.ROOT));
      this.owner.send(exchange, 200, out, null);
   }

   /**
    * M10 add: the trigger event/scope settings form. Every mutation goes through the shared trigger editor in the core
    * (via {@link EditorBrowser}), so the event vocabulary and field rules cannot drift from the parser; nothing is written.
    */
   /**
    * M13F F2 compare-and-set. A mutation body may carry the {@code revision} of the Draft the client last saw. A
    * mismatch answers {@code 409 REVISION_CONFLICT} with the current Draft summary and applies nothing; a body without
    * {@code revision} stays unconditional so existing clients keep working.
    *
    * @return {@code true} when the mutation may proceed; {@code false} after the conflict response was sent
    */
   private boolean revisionOk(
      HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, Map<String, Object> body
   ) throws IOException {
      Object raw = body.get("revision");
      Integer expected = null;
      if (raw != null) {
         if (!(raw instanceof Number number) || number.doubleValue() != Math.rint(number.doubleValue())) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.revisionWholeNumber"));
         }

         expected = number.intValue();
      }

      try {
         this.owner.browser.requireRevision(actor, kind, name, expected);
         return true;
      } catch (EditorBrowser.RevisionConflictException e) {
         Map<String, Object> out = WebViews.failure(com.bachcter.velocityconduit.i18n.Text.of(e));
         out.put("code", "REVISION_CONFLICT");
         out.put("expectedRevision", e.expectedRevision());
         out.put("revision", e.currentRevision());
         out.put("draft", this.owner.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
         this.owner.send(exchange, 409, out, null);
         return false;
      }
   }

   private void handleTriggerSettings(HttpExchange exchange, EditorActor actor, String name) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      if (!this.revisionOk(exchange, actor, DraftTarget.Kind.TRIGGER, name, body)) {
         return;
      }

      String op = WebServer.string(body.get("op"));
      EditorBrowser.Operation operation = switch (op == null ? "" : op) {
         case "event" -> this.owner.browser.setTriggerEvents(actor, name, List.of(WebServer.string(body.get("event"))));
         case "events" -> this.owner.browser.setTriggerEvents(actor, name, stringList(body.get("events")));
         case "scope" -> this.owner.browser.setTriggerScope(actor, name, WebServer.string(body.get("scope")));
         case "settings" -> this.owner.browser.setTriggerSettings(actor, name, stringList(body.get("events")), WebServer.string(body.get("scope")));
         case "field" -> this.owner.browser.setTriggerField(
            actor, name, WebServer.string(body.get("field")), body.get("value"), Boolean.TRUE.equals(body.get("clear"))
         );
         default -> null;
      };
      if (operation == null) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownTriggerSettingsOp", "op", op));
         return;
      }

      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      out.put("trigger", WebViews.triggerSettings(this.owner.browser.draftTriggerSettings(actor, name)));
      this.owner.send(exchange, 200, out, null);
   }

   void handleDetail(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      EditorBrowser.View view = this.owner.browser.detail(actor, kind, name);
      if (view instanceof EditorBrowser.Failure failure) {
         this.owner.send(exchange, 404, WebViews.failure(failure.text()), null);
         return;
      }

      EditorBrowser.Detail detail = (EditorBrowser.Detail)view;
      EditorBrowser.ActionList actions = null;
      EditorBrowser.CommandForm form = null;
      EditorBrowser.TriggerSettings trigger = null;
      if (kind == DraftTarget.Kind.COMMAND) {
         // Derive type from the actor's current draft form, not only the live catalog entry: the type may have changed
         // in the draft. Sequence commands need both their invocation fields and the action-block editor.
         form = commandFormOrNull(this.owner.browser.draftCommandForm(actor, kind, name));
         if (form != null && this.owner.browser.registries().commands().has(form.type(), CommandTypeRegistry.Capability.ACTION_LIST)) {
            actions = actionListOrNull(this.owner.browser.draftActionList(actor, kind, name));
         }
      } else {
         // M10 fix B: a trigger's action blocks are edited through the same block editor.
         actions = actionListOrNull(this.owner.browser.draftActionList(actor, kind, name));
         // M10 add: a trigger also exposes its event/scope settings so a new trigger can be made complete and valid.
         trigger = this.owner.browser.draftTriggerSettings(actor, name);
      }

      this.owner.send(exchange, 200, WebViews.detail(detail, actions, form, trigger), null);
   }

   /**
    * The switch of a definition with a privileged console/backend action. Nothing is written from the browser: the one
    * change (enabled true or false) becomes this person's draft, and the answer carries the one-time apply code for
    * {@code /velocityconduit weditor apply <code> confirm}, exactly as Review & apply would. The hot path has already
    * refused when a changed draft targets the same file, so the draft holds this change only; when it does not
    * validate, it is discarded and nothing changes.
    */
   private void handleConfirmedToggle(
      HttpExchange exchange, WebSessions.Session session, EditorActor actor, DraftTarget.Kind kind, String name, boolean enabled
   ) throws IOException {
      if (!this.owner.applyLimiter.allow(this.owner.rateLimitKey(exchange))) {
         this.owner.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      EditorBrowser.Operation operation = this.owner.browser.setEnabled(actor, kind, name, enabled);
      if (!operation.validation().ok()) {
         Map<String, Object> out = this.draftValidation(actor, operation.validation());
         this.owner.browser.cancel(actor);
         out.put("draft", null);
         com.bachcter.velocityconduit.i18n.Text failed = com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.toggleNotValid");
         out.put("message", failed.english());
         out.put("text", failed.toJson());
         this.owner.send(exchange, 422, out, null);
         return;
      }

      ApplyCode code = this.owner.prepareApply(actor, session);
      Map<String, Object> out = this.owner.confirmationRequired(code);
      out.put("enabled", enabled);
      out.put("draft", this.owner.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      this.owner.send(exchange, 200, out, null);
   }

   private static EditorBrowser.ActionList actionListOrNull(EditorBrowser.View view) {
      return view instanceof EditorBrowser.ActionList list ? list : null;
   }

   private static EditorBrowser.CommandForm commandFormOrNull(EditorBrowser.View view) {
      return view instanceof EditorBrowser.CommandForm form ? form : null;
   }

   /**
    * M10c definition sub-routes: {@code /actions}, {@code /form} and {@code /field} edit a detached draft.
    * The {@code /enabled} sub-route is the narrow hot-toggle exception: it writes only the enabled flag through the
    * shared backup, validation, atomic-write and reload/rollback path, without creating a draft. A definition with a
    * privileged console/backend action is the exception to the exception, in both directions: see
    * {@link #handleConfirmedToggle}.
    */
   void handleDefinitionAction(
      HttpExchange exchange, String method, WebSessions.Session session, EditorActor actor, DraftTarget.Kind kind, String name, String action
   ) throws IOException {
      // M30: a dry run of the trigger (M31: or of the command), and clearing one player's counters of a trigger
      if (action.equals("dryrun") || action.equals("reset")) {
         if (action.equals("reset") && kind != DraftTarget.Kind.TRIGGER) {
            this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
            return;
         }

         this.owner.requireMethod(exchange, method, "POST");
         if (action.equals("dryrun")) this.owner.handleDryRun(exchange, actor, kind, name);
         else this.owner.handleCounterReset(exchange, actor, name);
         return;
      }

      // M40b: play what can be seen of it for one player
      if (action.equals("show")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.owner.showRoutes().show(exchange, actor, kind, name);
         return;
      }

      // M40d: the definition as YAML, for the tab beside the form
      if (action.equals("yaml")) {
         if (method.equals("POST")) {
            this.handleSourceEdit(exchange, actor, kind, name);
            return;
         }

         this.owner.requireMethod(exchange, method, "GET");
         this.handleSource(exchange, actor, kind, name);
         return;
      }

      // M43d: a short form as the list of actions that does the same; it is put into the draft as typed YAML is
      if (action.equals("full") && kind == DraftTarget.Kind.COMMAND) {
         this.owner.requireMethod(exchange, method, "GET");
         this.handleFullForm(exchange, actor, name);
         return;
      }

      if (action.equals("enabled")) {
         this.owner.requireMethod(exchange, method, "POST");
         Map<String, Object> body = this.owner.objectBody(exchange);
         Object rawEnabled = body.get("enabled");
         if (!(rawEnabled instanceof Boolean enabled)) {
            this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.enabledBoolean"));
            return;
         }

         EditorService.ImmediateToggleResult toggle = this.owner.browser.setEnabledImmediately(actor, kind, name, enabled);
         if (toggle.needsConfirmation()) {
            this.handleConfirmedToggle(exchange, session, actor, kind, name, enabled);
            return;
         }
         ManagedFileWriter.Outcome outcome = toggle.outcome();
         if (!outcome.saved()) {
            int status = outcome.problems() != null && outcome.problems().hasErrors() ? 422 : 500;
            com.bachcter.velocityconduit.i18n.Text failure = outcome.error() == null || outcome.error().isBlank()
               ? com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.toggleFailed") : outcome.errorText();
            String normalisedFailure = failure.english().toLowerCase(Locale.ROOT);
            if (normalisedFailure.contains("changed on disk") || normalisedFailure.contains("changed while")
               || normalisedFailure.contains("already in progress")) {
               status = 409;
            }
            this.owner.error(exchange, status, failure);
            return;
         }

         Map<String, Object> out = new LinkedHashMap<>();
         out.put("enabled", toggle.enabled());
         out.put("changed", toggle.changed());
         out.put("backup", outcome.backup());
         out.put("warning", outcome.warning());
         out.put("warningText", outcome.warningText() == null ? null : outcome.warningText().toJson());
         com.bachcter.velocityconduit.i18n.Text toggled = toggle.changed()
            ? com.bachcter.velocityconduit.i18n.Text.of(enabled ? "diag.webServer.enabledNow" : "diag.webServer.disabledNow", "kind", kind.name().toLowerCase(Locale.ROOT), "name", name)
            : com.bachcter.velocityconduit.i18n.Text.of(enabled ? "diag.webServer.alreadyEnabled" : "diag.webServer.alreadyDisabled", "name", name);
         out.put("message", toggled.english());
         out.put("text", toggled.toJson());
         this.owner.send(exchange, 200, out, null);
         return;
      }

      if (action.equals("actions")) {
         if (method.equals("GET")) {
            this.handleActionList(exchange, actor, kind, name);
         } else if (method.equals("POST")) {
            this.handleActionMutation(exchange, actor, kind, name);
         } else {
            this.owner.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         }

         return;
      }

      if (action.equals("steps") || action.equals("subcommands")) {
         boolean steps = action.equals("steps");
         if (method.equals("GET")) {
            this.handleNestedList(exchange, actor, kind, name, steps);
         } else if (method.equals("POST")) {
            this.handleNestedMutation(exchange, actor, kind, name, steps);
         } else {
            this.owner.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         }

         return;
      }

      // M34d: rename or delete one definition of a YAML file. Like every edit it stages a draft; nothing is written
      // until the draft is applied, which validates the whole result and keeps a backup.
      if (action.equals("rename") || action.equals("delete")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.handleDefinitionRemoval(exchange, actor, kind, name, action.equals("rename"));
         return;
      }

      // M43c: the subcommands and usages of a command, and the form of one of them
      if (kind == DraftTarget.Kind.COMMAND && (action.equals("parts") || action.equals("form") && method.equals("GET"))) {
         this.owner.requireMethod(exchange, method, "GET");
         EditorBrowser.View view = action.equals("parts") ? this.owner.browser.partList(actor, name) : this.owner.browser.commandForm(actor, name, partAsked(exchange));
         if (view instanceof EditorBrowser.Failure failure) {
            this.owner.send(exchange, 404, WebViews.failure(failure.text()), null);
            return;
         }

         Map<String, Object> out = new LinkedHashMap<>();
         out.put(action, view instanceof EditorBrowser.PartList list ? WebViews.partList(list) : WebViews.commandForm((EditorBrowser.CommandForm)view));
         this.owner.send(exchange, 200, out, null);
         return;
      }

      if (kind == DraftTarget.Kind.COMMAND && action.equals("usages")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.handleUsages(exchange, actor, name);
         return;
      }

      if (action.equals("form")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.handleForm(exchange, actor, kind, name);
         return;
      }

      if (action.equals("field")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.handleField(exchange, actor, kind, name);
         return;
      }

      if (action.equals("trigger")) {
         if (kind != DraftTarget.Kind.TRIGGER) {
            this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
            return;
         }

         this.owner.requireMethod(exchange, method, "POST");
         this.handleTriggerSettings(exchange, actor, name);
         return;
      }

      this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
   }

   /** M40d: {@code GET /api/<kind>/<name>/yaml}: the person's open draft of it, else what is saved. */
   private void handleSource(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      EditorBrowser.Source source;
      try {
         source = this.owner.browser.source(actor, kind, name);
      } catch (EditorService.EditorPermissionException e) {
         this.owner.error(exchange, 403, e.text());
         return;
      } catch (EditorBrowser.EditorOperationException e) {
         this.owner.error(exchange, 404, e.text());
         return;
      } catch (Exception e) {
         this.owner.error(exchange, 422, com.bachcter.velocityconduit.i18n.Text.of("diag.export.cannotShow", "name", name));
         return;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("file", source.file());
      out.put("yaml", source.yaml());
      out.put("comments", source.comments());
      out.put("fromDraft", source.fromDraft());
      out.put("editable", source.editable());
      out.put("stamp", source.stamp());
      this.owner.send(exchange, 200, out, null);
   }

   /** M43d: {@code GET /api/commands/<name>/full?part=}: the {@code yaml} to send to {@code /yaml} with its {@code stamp}, its lines with what goes and comes, and what is different then. */
   private void handleFullForm(HttpExchange exchange, EditorActor actor, String name) throws IOException {
      EditorBrowser.FullFormView view;
      try {
         view = this.owner.browser.fullForm(actor, name, partAsked(exchange), name0 -> this.owner.live().knowsCommand(name0));
      } catch (EditorService.EditorPermissionException e) {
         this.owner.error(exchange, 403, e.text());
         return;
      } catch (EditorBrowser.EditorOperationException e) {
         this.owner.error(exchange, 404, e.text());
         return;
      } catch (Exception e) {
         this.owner.error(exchange, 422, com.bachcter.velocityconduit.i18n.Text.of("diag.export.cannotShow", "name", name));
         return;
      }

      if (view.turned() == null) {
         this.owner.error(exchange, 422, com.bachcter.velocityconduit.i18n.Text.of("diag.fullForm.notThis", "name", name));
         return;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("yaml", view.turned().yaml());
      out.put("stamp", view.source().stamp());
      out.put("lines", view.turned().lines().stream().map(line -> line.sign() + line.text()).toList());
      out.put("notes", view.turned().notes().stream().map(com.bachcter.velocityconduit.i18n.Text::english).toList());
      out.put("noteTexts", view.turned().notes().stream().map(com.bachcter.velocityconduit.i18n.Text::toJson).toList());
      this.owner.send(exchange, 200, out, null);
   }

   /**
    * M40d: {@code POST /api/<kind>/<name>/yaml} with {@code yaml} and the {@code stamp} of the text it was typed over: into
    * the person's draft. 422 with the {@code line} (0 when it is on none) for a text that cannot be taken, 409 when somebody
    * changed the definition in between.
    */
   private void handleSourceEdit(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      if (!(body.get("yaml") instanceof String yaml)) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.invalidRequestBody"));
         return;
      }

      EditorBrowser.Operation operation;
      try {
         operation = this.owner.browser.editSource(actor, kind, name, yaml, WebServer.string(body.get("stamp")));
      } catch (EditorBrowser.SourceChangedException e) {
         Map<String, Object> out = WebViews.failure(e.text());
         out.put("code", "SOURCE_CHANGED");
         this.owner.send(exchange, 409, out, null);
         return;
      } catch (EditorBrowser.DraftSwitchRequiredException e) {
         throw e;
      } catch (EditorBrowser.EditorOperationException e) {
         Map<String, Object> out = WebViews.failure(e.text());
         out.put("line", EditorBrowser.refusedLine(e));
         this.owner.send(exchange, 422, out, null);
         return;
      } catch (RuntimeException | IOException e) {
         throw e;
      } catch (Exception e) {
         this.owner.error(exchange, 422, com.bachcter.velocityconduit.i18n.Text.of("diag.export.cannotShow", "name", name));
         return;
      }

      this.owner.send(exchange, 200, this.draftValidation(actor, operation.validation()), null);
   }

   /** M34d: {@code POST /api/<kind>/<name>/rename} (body {@code to}) and {@code /delete}: a draft that moves or removes the definition. */
   private void handleDefinitionRemoval(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, boolean rename) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      String to = rename ? WebServer.string(body.get("to")) : null;
      if (rename && (to == null || to.isBlank())) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.newNameRequired"));
         return;
      }

      EditorBrowser.Operation operation = rename
         ? this.owner.browser.rename(actor, kind, name, to.trim())
         : this.owner.browser.delete(actor, kind, name);
      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      out.put("kind", kind.name().toLowerCase(Locale.ROOT));
      out.put("name", name);
      out.put("op", rename ? "rename" : "delete");
      if (rename) {
         out.put("to", to.trim());
      }

      this.owner.send(exchange, 200, out, null);
   }

   private void handleActionList(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      String slot = WebServer.parseQuery(exchange.getRequestURI().getRawQuery()).get("slot");
      EditorBrowser.View view = this.owner.browser.actionList(actor, kind, name, partAsked(exchange), slot);
      if (!(view instanceof EditorBrowser.ActionList list)) {
         this.owner.send(exchange, 404, WebViews.failure(WebServer.failureOf(view)), null);
         return;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("draft", this.owner.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      Map<String, Object> main = WebViews.actionList(list, this.owner.browser.registries().actions());
      out.put("actions", main);
      if (kind == DraftTarget.Kind.TRIGGER && (slot == null || slot.isBlank())) {
         out.put("handlers", this.handlers(actor, name, main));
      }

      this.owner.send(exchange, 200, out, null);
   }

   /** M43f: the lists of a trigger that follow a failure. What a list may hold is said again only where it is not as in the first. */
   private Map<String, Object> handlers(EditorActor actor, String name, Map<String, Object> main) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (ActionSlotRegistry.Slot slot : this.owner.browser.slotsOf(DraftTarget.Kind.TRIGGER)) {
         if (!slot.required() && this.owner.browser.actionList(actor, DraftTarget.Kind.TRIGGER, name, slot.key()) instanceof EditorBrowser.ActionList list) {
            Map<String, Object> own = WebViews.actionList(list, this.owner.browser.registries().actions());
            for (String same : List.of("schemas", "typeInfo")) {
               if (own.get(same).equals(main.get(same))) {
                  own.remove(same);
               }
            }
            out.put(slot.key(), own);
         }
      }

      return out;
   }

   /** M43c: which part of a command it is about ({@code home}, {@code #2}); empty for the command itself. */
   private static String partAsked(HttpExchange exchange) {
      String part = WebServer.parseQuery(exchange.getRequestURI().getRawQuery()).get("part");
      return part == null ? "" : part;
   }

   private static String part(Map<String, Object> body) {
      String part = WebServer.string(body.get("part"));
      return part == null ? "" : part;
   }

   private void handleActionMutation(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      if (!this.revisionOk(exchange, actor, kind, name, body)) {
         return;
      }

      String op = WebServer.string(body.get("op"));
      String slot = WebServer.string(body.get("slot"));
      String part = part(body);
      EditorBrowser.Operation operation = switch (op == null ? "" : op) {
         case "add" -> this.owner.browser.addAction(actor, kind, name, part, slot, WebServer.string(body.get("type")), fields(body.get("fields")));
         case "copy" -> this.owner.browser.duplicateAction(actor, kind, name, part, slot, intField(body, "index"));
         case "remove" -> this.owner.browser.deleteAction(actor, kind, name, part, slot, intField(body, "index"));
         case "move" -> this.owner.browser.moveAction(actor, kind, name, part, slot, intField(body, "index"), intField(body, "delta"));
         case "edit" -> this.owner.browser.editAction(
            actor, kind, name, part, slot, intField(body, "index"), WebServer.string(body.get("type")), fields(body.get("fields"))
         );
         case "clear" -> this.owner.browser.clearActions(actor, kind, name, part, slot);
         case "branch" -> this.owner.browser.changeBranch(actor, kind, name, part, slot, intField(body, "index"), branchChange(body));
         case "replace" -> this.owner.browser.replaceActions(actor, kind, name, part, slot, intField(body, "index"), intField(body, "count"), entries(body.get("list")));
         default -> null;
      };
      if (operation == null) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownActionOp", "op", op));
         return;
      }

      this.sendMutation(exchange, actor, operation.validation(), operation.session().target().kind(), operation.session().target().name(), part, slot);
   }

   static final String LOOSE = "/api/actions/loose";

   /**
    * M43f: {@code POST /api/actions/loose} (body {@code kind}, {@code list} and what {@code /actions} takes): the actions of an
    * item or a button in a creator that is still open. Without {@code op} they are only read. Nothing is saved.
    */
   void handleLooseActions(HttpExchange exchange, EditorActor actor) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      String op = WebServer.string(body.get("op")), slot = WebServer.string(body.get("slot")), type = WebServer.string(body.get("type"));
      EditorBrowser.LooseChange change = switch (op == null ? "" : op) {
         case "add" -> (registry, document, route, scope) -> ActionLists.add(registry, document, route, type, fields(body.get("fields")), scope);
         case "copy" -> (registry, document, route, scope) -> ActionLists.duplicate(document, route, intField(body, "index"));
         case "remove" -> (registry, document, route, scope) -> ActionLists.remove(document, route, intField(body, "index"));
         case "move" -> (registry, document, route, scope) -> ActionLists.move(document, route, intField(body, "index"), intField(body, "delta"));
         case "edit" -> (registry, document, route, scope) -> ActionLists.update(registry, document, route, intField(body, "index"), type, fields(body.get("fields")), scope);
         case "branch" -> (registry, document, route, scope) -> ActionLists.branch(registry, document, route, intField(body, "index"), branchChange(body));
         case "replace" -> (registry, document, route, scope) -> ActionLists.replace(registry, document, route, intField(body, "index"), intField(body, "count"), entries(body.get("list")), scope);
         default -> null;
      };
      if (op != null && change == null) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownActionOp", "op", op));
         return;
      }

      DraftTarget.Kind kind = "commands".equals(WebServer.string(body.get("kind"))) ? DraftTarget.Kind.COMMAND : DraftTarget.Kind.TRIGGER;
      EditorBrowser.Loose loose = this.owner.browser.looseActions(actor, kind, body.get("list"), slot, change);
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("list", loose.written());
      out.put("actions", WebViews.actionList(loose.list(), this.owner.browser.registries().actions()));
      this.owner.send(exchange, 200, out, null);
   }

   private static ActionLists.BranchChange branchChange(Map<String, Object> body) {
      return new ActionLists.BranchChange(
         String.valueOf(body.get("change")), body.get("branch") == null ? -1 : intField(body, "branch"), body.get("delta") == null ? 0 : intField(body, "delta"), fields(body.get("values"))
      );
   }

   /** M13F F4.2/F4.3: the console_command step list or the subcommand list of a command. */
   private void handleNestedList(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, boolean steps) throws IOException {
      EditorBrowser.View view = steps ? this.owner.browser.stepList(actor, kind, name, partAsked(exchange)) : this.owner.browser.subcommandList(actor, kind, name, partAsked(exchange));
      if (view instanceof EditorBrowser.Failure failure) {
         this.owner.send(exchange, 404, WebViews.failure(failure.text()), null);
         return;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("draft", this.owner.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      out.put(steps ? "steps" : "subcommands", nestedView(view));
      this.owner.send(exchange, 200, out, null);
   }

   private Map<String, Object> nestedView(EditorBrowser.View view) {
      if (view instanceof EditorBrowser.StepList list) {
         return WebViews.stepList(list);
      }

      return view instanceof EditorBrowser.SubcommandList list ? WebViews.subcommandList(list, this.owner.browser.registries().commands()) : null;
   }

   private void handleNestedMutation(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, boolean steps) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      if (!this.revisionOk(exchange, actor, kind, name, body)) {
         return;
      }

      String op = WebServer.string(body.get("op"));
      String op0 = op == null ? "" : op;
      String part = part(body);
      EditorBrowser.Operation operation = null;
      if (steps) {
         String key = WebServer.string(body.get("key"));
         operation = switch (op0) {
            case "add" -> this.owner.browser.addStep(actor, kind, name, part, fields(body.get("fields")));
            case "edit" -> this.owner.browser.editStep(actor, kind, name, part, key, fields(body.get("fields")));
            case "remove" -> this.owner.browser.deleteStep(actor, kind, name, part, key);
            case "copy" -> this.owner.browser.copyStep(actor, kind, name, part, key);
            case "move" -> this.owner.browser.moveStep(actor, kind, name, part, key, intField(body, "delta"));
            default -> null;
         };
      } else {
         String child = WebServer.string(body.get("child"));
         operation = switch (op0) {
            case "add" -> this.owner.browser.addSubcommand(actor, kind, name, part, child, WebServer.string(body.get("type")), fields(body.get("fields")));
            case "edit" -> this.owner.browser.editSubcommand(actor, kind, name, part, child, WebServer.string(body.get("type")), fields(body.get("fields")));
            case "remove" -> this.owner.browser.deleteSubcommand(actor, kind, name, part, child);
            case "rename" -> this.owner.browser.renameSubcommand(actor, kind, name, part, child, WebServer.string(body.get("to")));
            case "move" -> this.owner.browser.moveSubcommand(actor, kind, name, part, child, intField(body, "delta"));
            default -> null;
         };
      }

      if (operation == null) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownOp", "op", op));
         return;
      }

      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      EditorBrowser.View view = steps ? this.owner.browser.stepList(actor, kind, name, part) : this.owner.browser.subcommandList(actor, kind, name, part);
      out.put(steps ? "steps" : "subcommands", nestedView(view));
      this.putParts(out, actor, kind, name);
      this.owner.send(exchange, 200, out, null);
   }

   /** M43c: adds, removes, copies or moves one way to type a command. */
   private void handleUsages(HttpExchange exchange, EditorActor actor, String name) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      if (!this.revisionOk(exchange, actor, DraftTarget.Kind.COMMAND, name, body)) {
         return;
      }

      String op = WebServer.string(body.get("op"));
      String part = part(body);
      EditorBrowser.Operation operation = switch (op == null ? "" : op) {
         case "add" -> this.owner.browser.addUsage(actor, name, part, WebServer.string(body.get("arguments")));
         case "remove" -> this.owner.browser.deleteUsage(actor, name, part);
         case "copy" -> this.owner.browser.copyUsage(actor, name, part);
         case "move" -> this.owner.browser.moveUsage(actor, name, part, intField(body, "delta"));
         default -> null;
      };
      if (operation == null) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownOp", "op", op));
         return;
      }

      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      this.putParts(out, actor, DraftTarget.Kind.COMMAND, name);
      this.owner.send(exchange, 200, out, null);
   }

   /** M43c: with every change to a command comes what is below it now, so the page never draws an older tree. */
   private void putParts(Map<String, Object> out, EditorActor actor, DraftTarget.Kind kind, String name) {
      if (kind == DraftTarget.Kind.COMMAND) {
         out.put("parts", this.owner.browser.partList(actor, name) instanceof EditorBrowser.PartList list ? WebViews.partList(list) : null);
      }
   }

   private void handleForm(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      if (!this.revisionOk(exchange, actor, kind, name, body)) {
         return;
      }

      EditorBrowser.Operation operation = this.owner.browser.applyCommandForm(
         actor, kind, name, part(body), WebServer.string(body.get("type")), fields(body.get("fields"))
      );
      this.sendFormResult(exchange, actor, kind, name, part(body), operation.validation());
   }

   private void handleField(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = this.owner.objectBody(exchange);
      if (!this.revisionOk(exchange, actor, kind, name, body)) {
         return;
      }

      String field = WebServer.string(body.get("field"));
      EditorBrowser.Operation operation = Boolean.TRUE.equals(body.get("clear"))
         ? this.owner.browser.clearCommandField(actor, kind, name, part(body), field)
         : this.owner.browser.setCommandField(actor, kind, name, part(body), field, body.get("value"));
      this.sendFormResult(exchange, actor, kind, name, part(body), operation.validation());
   }

   /** The refreshed draft + validation + action blocks after a block mutation. */
   private void sendMutation(
      HttpExchange exchange, EditorActor actor, DraftValidator.Result validation, DraftTarget.Kind kind, String name, String part, String slot
   ) throws IOException {
      Map<String, Object> out = this.draftValidation(actor, validation);
      EditorBrowser.View view = this.owner.browser.actionList(actor, kind, name, part, slot);
      out.put("actions", view instanceof EditorBrowser.ActionList list ? WebViews.actionList(list, this.owner.browser.registries().actions()) : null);
      this.putParts(out, actor, kind, name);
      this.owner.send(exchange, 200, out, null);
   }

   /**
    * M10 fix B: the refreshed draft + validation + command form after a form/field edit, so the form editor always
    * re-renders from the server's response and cannot drift from the draft.
    */
   private void sendFormResult(
      HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, String part, DraftValidator.Result validation
   ) throws IOException {
      Map<String, Object> out = this.draftValidation(actor, validation);
      EditorBrowser.View view = part.isEmpty() ? this.owner.browser.draftCommandForm(actor, kind, name) : this.owner.browser.commandForm(actor, name, part);
      out.put("form", view instanceof EditorBrowser.CommandForm form ? WebViews.commandForm(form) : null);
      this.putParts(out, actor, kind, name);
      this.owner.send(exchange, 200, out, null);
   }

   private Map<String, Object> draftValidation(EditorActor actor, DraftValidator.Result validation) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("draft", this.owner.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      out.put("validation", WebViews.validation(validation));
      return out;
   }

   /** A JSON array of strings as a {@code List<String>}; a non-array or non-string item is refused (never coerced). */
   private static List<String> stringList(Object raw) {
      if (!(raw instanceof List<?> list)) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.eventsJsonArrayEventIds"));
      }

      List<String> out = new ArrayList<>();
      for (Object item : list) {
         if (!(item instanceof String text) || text.isBlank()) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.eventsContainOnlyNonEmpty"));
         }

         out.add(text);
      }

      return out;
   }

   @SuppressWarnings("unchecked") // a JSON or YAML value is a String-keyed map; a Map cast cannot be checked at run time
   private static Map<String, Object> fields(Object raw) {
      if (raw == null) {
         return Map.of();
      }

      if (!(raw instanceof Map<?, ?> map)) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.fieldsJsonObject"));
      }

      return (Map<String, Object>)map;
   }

   /** M41: a list of actions a person made: each with its {@code type} and {@code fields}, and {@code was}, its place before. */
   static List<ActionLists.Entry> entries(Object raw) {
      List<ActionLists.Entry> list = new ArrayList<>();
      if (raw instanceof List<?> items) {
         for (Object item : items) {
            Map<String, Object> one = fields(item);
            list.add(new ActionLists.Entry(WebServer.string(one.get("type")), fields(one.get("fields")), one.get("was") instanceof Number was ? was.intValue() : -1));
         }
      }
      return list;
   }

   private static int intField(Map<String, Object> body, String key) {
      Object value = body.get(key);
      if (value instanceof Number number) {
         return number.intValue();
      }

      throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.number", "key", key));
   }
}
