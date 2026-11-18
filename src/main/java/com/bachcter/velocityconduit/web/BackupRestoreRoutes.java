package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.HttpExchange;
import com.bachcter.velocityconduit.editor.BackupService;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.web.WebServer.BackupRestoreResult;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Routes carved out of the main HTTP dispatch for the M12c backup browser and the restore confirmation handoff. */
final class BackupRestoreRoutes {
   private final WebServer owner;

   BackupRestoreRoutes(WebServer owner) {
      this.owner = owner;
   }

   /**
    * M12c: a browser-initiated restore waiting for its one-time console/chat confirmation. It binds the reviewed
    * selection (backup id, snapshot and target fingerprints) to the browser session, actor and proxy run, so the
    * confirm step re-checks the whole context instead of trusting a browser-supplied flag.
    */
   private record PendingRestore(
      String code, String instanceId, String sessionId, UUID actorId, String backupId, DraftTarget.Kind kind,
      String targetName, String targetPath, String snapshotFingerprint, String targetFingerprint, long snapshotTimestamp,
      long expiresAt
   ) {
   }

   /** The authoritative outcome of a confirmed restore, kept briefly so the browser can refresh from the result. */
   private record RestoreOutcome(
      boolean restored, String targetPath, com.bachcter.velocityconduit.i18n.Text text, String recoveryBackup, long snapshotTimestamp, long at
   ) {
   }

   /** M12c: browser-started restores awaiting console/chat confirmation, and their authoritative outcomes. */
   private final Map<String, PendingRestore> pendingRestores = new HashMap<>();
   private final Map<String, RestoreOutcome> restoreOutcomes = new HashMap<>();
   private final Object restoreLock = new Object();

   void clear() {
      synchronized (this.restoreLock) {
         this.pendingRestores.clear();
         this.restoreOutcomes.clear();
      }
   }

   private BackupService backupService() {
      return this.owner.browser.service().backups();
   }

   /** Routes the M12c backup API; every route re-resolves the actor and the backup service never trusts a client path. */
   void handleBackups(
      HttpExchange exchange, String method, String path, WebSessions.Session session, EditorActor actor
   ) throws IOException {
      if (path.equals("/api/backups")) {
         this.owner.requireMethod(exchange, method, "GET");
         this.handleBackupGroups(exchange, actor);
         return;
      }

      if (path.equals("/api/backups/history")) {
         this.owner.requireMethod(exchange, method, "GET");
         this.handleBackupHistory(exchange, actor);
         return;
      }

      if (path.equals("/api/backups/delete")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.handleBackupDelete(exchange, actor);
         return;
      }

      if (path.equals("/api/backups/protect")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.handleBackupProtection(exchange, actor);
         return;
      }

      if (path.equals("/api/backups/restore")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.handleBackupRestoreStart(exchange, session, actor);
         return;
      }

      if (path.startsWith("/api/backups/restore/")) {
         this.owner.requireMethod(exchange, method, "GET");
         this.handleBackupRestoreStatus(exchange, actor, WebServer.decodePathSegment(path.substring("/api/backups/restore/".length())));
         return;
      }

      if (path.startsWith("/api/backups/preview/")) {
         this.owner.requireMethod(exchange, method, "GET");
         this.handleBackupPreview(exchange, actor, WebServer.decodePathSegment(path.substring("/api/backups/preview/".length())));
         return;
      }

      String rest = path.substring("/api/backups/".length());
      int slash = rest.indexOf('/');
      if (slash < 0 || rest.indexOf('/', slash + 1) >= 0) {
         this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
         return;
      }

      this.owner.requireMethod(exchange, method, "GET");
      this.handleBackupList(exchange, actor, kindFromDirectory(rest.substring(0, slash)), WebServer.decodePathSegment(rest.substring(slash + 1)));
   }

   /** Deletes one selected retained snapshot. The service resolves the opaque ID and never accepts a client path. */
   private void handleBackupDelete(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canEdit(actor)) {
         this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionDelete", "edit", EditorPermission.EDIT));
         return;
      }
      if (!this.owner.applyLimiter.allow(this.owner.rateLimitKey(exchange))) {
         this.owner.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      Map<String, Object> body = this.owner.objectBody(exchange);
      String id = WebServer.string(body.get("id"));
      if (id == null || id.isBlank()) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupIdRequired"));
         return;
      }
      BackupService service = this.backupService();
      if (service == null) {
         this.owner.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
         return;
      }
      try {
         Optional<BackupService.Backup> deleted = service.delete(actor, id);
         if (deleted.isEmpty()) {
            this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupNoLongerExistsRefresh"));
            return;
         }
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("deleted", true);
         out.put("targetPath", deleted.get().targetPath());
         out.put("timestamp", deleted.get().timestamp() == null ? null : deleted.get().timestamp().toEpochMilli());
         this.owner.send(exchange, 200, out, null);
      } catch (EditorService.EditorPermissionException e) {
         this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of(e));
      } catch (IllegalStateException e) {
         this.owner.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of(e));
      } catch (IOException e) {
         this.owner.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupCouldDeleted"));
      }
   }

   /** Protect or unprotect a retained snapshot from automatic pruning. */
   private void handleBackupProtection(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canEdit(actor)) {
         this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionProtect", "edit", EditorPermission.EDIT));
         return;
      }
      if (!this.owner.applyLimiter.allow(this.owner.rateLimitKey(exchange))) {
         this.owner.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      Map<String, Object> body = this.owner.objectBody(exchange);
      String id = WebServer.string(body.get("id"));
      if (id == null || id.isBlank() || !(body.get("protected") instanceof Boolean protect)) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupIdProtectedBooleanRequired"));
         return;
      }
      BackupService service = this.backupService();
      if (service == null) {
         this.owner.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
         return;
      }
      try {
         Optional<BackupService.Backup> updated = service.setProtected(actor, id, protect);
         if (updated.isEmpty()) {
            this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupNoLongerExistsRefresh"));
            return;
         }
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("protected", updated.get().protectedSnapshot());
         out.put("targetPath", updated.get().targetPath());
         out.put("timestamp", updated.get().timestamp() == null ? null : updated.get().timestamp().toEpochMilli());
         this.owner.send(exchange, 200, out, null);
      } catch (EditorService.EditorPermissionException e) {
         this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of(e));
      } catch (IOException e) {
         this.owner.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupProtectionCouldChanged"));
      }
   }

   /** One page of backed-up sources for the global recovery view. Requires the browse permission (enforced by the service). */
   private void handleBackupGroups(HttpExchange exchange, EditorActor actor) throws IOException {
      Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
      DraftTarget.Kind kind = kindFromDirectory(query.get("kind"));
      if (kind == null) {
         kind = DraftTarget.Kind.COMMAND;
      }

      BackupService service = this.backupService();
      if (service == null) {
         this.owner.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
         return;
      }

      int page = WebServer.parseInt(query.get("page"), 1);
      int pageSize = WebServer.parseInt(query.get("pageSize"), WebServer.DEFAULT_PAGE_SIZE);
      this.owner.send(exchange, 200, WebViews.backupGroups(kind.directory(), service.groups(actor, kind, page, pageSize)), null);
   }

   /** One page of retained snapshots across all targets of a kind, newest first. */
   private void handleBackupHistory(HttpExchange exchange, EditorActor actor) throws IOException {
      Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
      DraftTarget.Kind kind = kindFromDirectory(query.get("kind"));
      if (kind == null) {
         kind = DraftTarget.Kind.COMMAND;
      }

      BackupService service = this.backupService();
      if (service == null) {
         this.owner.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
         return;
      }

      int page = WebServer.parseInt(query.get("page"), 1);
      int pageSize = WebServer.parseInt(query.get("pageSize"), WebServer.DEFAULT_PAGE_SIZE);
      this.owner.send(exchange, 200, WebViews.backupHistory(kind.directory(), service.history(actor, kind, page, pageSize)), null);
   }

   /** The retained snapshots of one source, newest first. */
   private void handleBackupList(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String targetName) throws IOException {
      if (kind == null || targetName.isEmpty() || targetName.contains("/")) {
         this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownBackupSource"));
         return;
      }

      BackupService service = this.backupService();
      if (service == null) {
         this.owner.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
         return;
      }

      Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
      int page = WebServer.parseInt(query.get("page"), 1);
      int pageSize = WebServer.parseInt(query.get("pageSize"), WebServer.DEFAULT_PAGE_SIZE);
      this.owner.send(exchange, 200, WebViews.backupPage(kind.directory(), targetName, service.backups(actor, kind, targetName, page, pageSize)), null);
   }

   /** The read-only preview (operation, fingerprints and bounded diff) of one snapshot. Selecting never writes. */
   private void handleBackupPreview(HttpExchange exchange, EditorActor actor, String id) throws IOException {
      BackupService service = this.backupService();
      if (service == null) {
         this.owner.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
         return;
      }

      Optional<BackupService.Preview> preview;
      try {
         preview = service.preview(actor, id);
      } catch (IOException e) {
         this.owner.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupCouldRead"));
         return;
      }

      if (preview.isEmpty()) {
         this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupNoLongerExistsRefresh"));
         return;
      }

      this.owner.send(exchange, 200, WebViews.backupPreview(preview.get()), null);
   }

   /**
    * Starts a restore: previews the selected snapshot and mints a one-time code for the console/chat confirmation gate.
    * Nothing is written here and the browser never supplies a target path or a {@code confirmed} flag.
    */
   private void handleBackupRestoreStart(HttpExchange exchange, WebSessions.Session session, EditorActor actor) throws IOException {
      if (!EditorPermission.canEdit(actor)) {
         this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionRestore", "edit", EditorPermission.EDIT));
         return;
      }

      if (!this.owner.applyLimiter.allow(this.owner.rateLimitKey(exchange))) {
         this.owner.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      Map<String, Object> body = this.owner.objectBody(exchange);
      String id = WebServer.string(body.get("id"));
      if (id == null || id.isBlank()) {
         this.owner.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupIdRequired"));
         return;
      }

      BackupService service = this.backupService();
      if (service == null) {
         this.owner.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
         return;
      }

      Optional<BackupService.Preview> preview;
      try {
         preview = service.preview(actor, id);
      } catch (IOException e) {
         this.owner.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupCouldRead"));
         return;
      }

      if (preview.isEmpty()) {
         this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupNoLongerExistsRefresh"));
         return;
      }

      BackupService.Preview reviewed = preview.get();
      if (!reviewed.backup().restorable()) {
         this.owner.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupCannotRestored", "unavailableReason", reviewed.backup().unavailableText()));
         return;
      }

      if (reviewed.privileged() && !EditorPermission.canUsePrivileged(actor)) {
         this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.snapshotContainsPrivilegedConsoleAction", "privileged", EditorPermission.PRIVILEGED));
         return;
      }

      String code = this.mintRestoreCode(session, actor, reviewed);
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("confirmationRequired", true);
      out.put("code", code);
      out.put("command", "/velocityconduit weditor restore " + code + " confirm");
      out.put("kind", reviewed.backup().kind().directory());
      out.put("targetName", reviewed.backup().targetName());
      out.put("targetPath", reviewed.backup().targetPath());
      out.put("operation", reviewed.operation() == null ? null : reviewed.operation().name().toLowerCase(Locale.ROOT));
      out.put("snapshotTimestamp", reviewed.backup().timestamp() == null ? null : reviewed.backup().timestamp().toEpochMilli());
      out.put("snapshotFingerprint", reviewed.snapshotFingerprint());
      out.put("targetFingerprint", reviewed.targetFingerprint());
      out.put("privileged", reviewed.privileged());
      out.put("expiresAt", this.owner.clock.getAsLong() + WebServer.RESTORE_CODE_TTL_MILLIS);
      com.bachcter.velocityconduit.i18n.Text restoreMessage = com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreConfirm", "path", reviewed.backup().targetPath());
      out.put("message", restoreMessage.english());
      out.put("text", restoreMessage.toJson());
      this.owner.send(exchange, 409, out, null);
   }

   /** Reports whether a browser-started restore is still waiting for confirmation or has an authoritative outcome. */
   private void handleBackupRestoreStatus(HttpExchange exchange, EditorActor actor, String code) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionBrowse", "browse", EditorPermission.BROWSE));
         return;
      }

      RestoreOutcome outcome;
      boolean waiting;
      synchronized (this.restoreLock) {
         long now = this.owner.clock.getAsLong();
         this.pendingRestores.values().removeIf(entry -> entry.expiresAt() <= now);
         outcome = this.restoreOutcomes.get(code);
         if (outcome != null && outcome.at() + WebServer.RESTORE_OUTCOME_TTL_MILLIS <= now) {
            this.restoreOutcomes.remove(code);
            outcome = null;
         }

         waiting = this.pendingRestores.containsKey(code);
      }

      Map<String, Object> out = new LinkedHashMap<>();
      if (outcome != null) {
         out.put("status", "confirmed");
         out.put("restored", outcome.restored());
         out.put("targetPath", outcome.targetPath());
         out.put("message", outcome.text() == null ? null : outcome.text().english());
         out.put("text", outcome.text() == null ? null : outcome.text().toJson());
         out.put("recoveryBackup", outcome.recoveryBackup());
         out.put("snapshotTimestamp", outcome.snapshotTimestamp());
      } else if (waiting) {
         out.put("status", "pending");
      } else {
         out.put("status", "unknown");
      }

      this.owner.send(exchange, 200, out, null);
   }

   private String mintRestoreCode(WebSessions.Session session, EditorActor actor, BackupService.Preview preview) {
      synchronized (this.restoreLock) {
         long now = this.owner.clock.getAsLong();
         this.pendingRestores.values().removeIf(entry -> entry.expiresAt() <= now);
         this.restoreOutcomes.values().removeIf(entry -> entry.at() + WebServer.RESTORE_OUTCOME_TTL_MILLIS <= now);
         String code;
         do {
            StringBuilder value = new StringBuilder(32);
            for (int i = 0; i < 32; i++) value.append(WebServer.DELETE_CODE_ALPHABET[this.owner.deleteCodeRandom.nextInt(WebServer.DELETE_CODE_ALPHABET.length)]);
            code = value.toString();
         } while (this.pendingRestores.containsKey(code) || this.restoreOutcomes.containsKey(code));

         this.pendingRestores.put(code, new PendingRestore(
            code, this.owner.instanceId, session.id(), actor.id(), preview.backup().id(), preview.backup().kind(),
            preview.backup().targetName(), preview.backup().targetPath(), preview.snapshotFingerprint(),
            preview.targetFingerprint(), preview.backup().timestamp() == null ? 0L : preview.backup().timestamp().toEpochMilli(),
            now + WebServer.RESTORE_CODE_TTL_MILLIS
         ));
         return code;
      }
   }

   /**
    * Confirms a browser-started restore from the proxy console (or from the admin who started it) and performs it
    * through the shared {@link BackupService}: re-check permission and the reviewed fingerprints, then restore via the
    * safe writer with recovery backup and rollback. The browser never supplies a {@code confirmed} flag.
    */
   BackupRestoreResult confirmBackupRestore(EditorActor actor, String code) {
      if (actor == null) {
         return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreConfirmedByProxyConsole"), null);
      }

      PendingRestore pending;
      synchronized (this.restoreLock) {
         pending = this.pendingRestores.get(code);
         if (pending == null) {
            return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreCodeInvalidExpiredAlready"), null);
         }

         if (pending.expiresAt() <= this.owner.clock.getAsLong()) {
            this.pendingRestores.remove(code);
            return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreCodeInvalidExpiredAlready"), null);
         }

         // Check who may consume the one-time code before removing it. A foreign admin must not be able to
         // invalidate the initiating admin's pending restore merely by submitting a copied/leaked code.
         boolean console = WebActors.CONSOLE_ID.equals(actor.id());
         if (!console && !actor.id().equals(pending.actorId())) {
            return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreCodeBelongsAnotherAdmin"), null);
         }

         // Claim the code atomically only after actor and expiry checks, so concurrent replay is still single-use.
         this.pendingRestores.remove(code);
      }

      if (!this.owner.instanceId.equals(pending.instanceId()) || this.owner.sessions.find(pending.sessionId()).isEmpty()) {
         return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.browserSessionProxyRunIssued"), null);
      }

      EditorActor initiating = this.owner.actors.resolve(pending.actorId());
      if (initiating == null || !EditorPermission.canEdit(initiating)) {
         return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.initiatingOperatorNoLongerHas"), null);
      }

      BackupService service = this.backupService();
      if (service == null) {
         return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.backupRecoveryUnavailable"), null);
      }

      BackupService.TicketResult started = service.beginRestore(initiating, pending.backupId());
      if (started instanceof BackupService.Refused refused) {
         return this.recordRestoreOutcome(pending, false, null, refused.text(), null);
      }

      BackupService.Issued issued = (BackupService.Issued) started;
      BackupService.Preview current = issued.preview();
      if (current == null
         || !Objects.equals(current.snapshotFingerprint(), pending.snapshotFingerprint())
         || !Objects.equals(current.targetFingerprint(), pending.targetFingerprint())) {
         service.cancel(initiating, issued.ticket().token());
         return this.recordRestoreOutcome(pending, false, pending.targetPath(),
            com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.backupTargetChangedSinceWas"), null);
      }

      BackupService.TicketResult advanced = service.advance(initiating, issued.ticket().token());
      if (advanced instanceof BackupService.Refused refused) {
         return this.recordRestoreOutcome(pending, false, pending.targetPath(), refused.text(), null);
      }

      BackupService.RestoreResult result = service.restore(initiating, ((BackupService.Issued) advanced).ticket().token());
      return this.recordRestoreOutcome(
         pending, result.restored(), result.targetPath() == null ? pending.targetPath() : result.targetPath(),
         result.text(), result.recoveryBackup()
      );
   }

   private BackupRestoreResult recordRestoreOutcome(PendingRestore pending, boolean restored, String targetPath, com.bachcter.velocityconduit.i18n.Text message, String recoveryBackup) {
      synchronized (this.restoreLock) {
         this.restoreOutcomes.put(pending.code(), new RestoreOutcome(
            restored, targetPath, message, recoveryBackup, pending.snapshotTimestamp(), this.owner.clock.getAsLong()
         ));
      }

      return new BackupRestoreResult(restored, targetPath, message, recoveryBackup);
   }

   private static DraftTarget.Kind kindFromDirectory(String value) {
      if (value == null) {
         return null;
      }

      if (DraftTarget.Kind.COMMAND.directory().equalsIgnoreCase(value)) {
         return DraftTarget.Kind.COMMAND;
      }

      return DraftTarget.Kind.TRIGGER.directory().equalsIgnoreCase(value) ? DraftTarget.Kind.TRIGGER : null;
   }
}
