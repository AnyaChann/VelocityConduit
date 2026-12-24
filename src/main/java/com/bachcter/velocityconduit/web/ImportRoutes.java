package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.HttpExchange;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.ImportService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Routes carved out of the main HTTP dispatch for the M15b import flow. */
final class ImportRoutes {
   private final WebServer owner;

   ImportRoutes(WebServer owner) {
      this.owner = owner;
   }

   private record PendingImport(String code, String instanceId, String sessionId, UUID actorId, String planId, String hash, long expiresAt) {
   }

   private record ImportOutcome(boolean applied, com.bachcter.velocityconduit.i18n.Text text, List<String> created, List<String> replaced, long at) {
   }

   private final Object importLock = new Object();
   private final Map<String, PendingImport> pendingImports = new HashMap<>();
   private final Map<String, ImportOutcome> importOutcomes = new HashMap<>();

   void handleImport(HttpExchange exchange, String method, String path, WebSessions.Session session, EditorActor actor) throws IOException {
      ImportService service = this.owner.browser.imports();
      if (path.equals("/api/import/plan")) {
         if (method.equals("GET")) {
            Map<String, Object> out = new LinkedHashMap<>();
            Optional<ImportService.Plan> plan = service.current(actor);
            out.put("plan", plan.map(WebViews::importPlan).orElse(null));
            this.owner.send(exchange, 200, out, null);
            return;
         }
         this.owner.requireMethod(exchange, method, "POST");
         if (!this.owner.importLimiter.allow(this.owner.rateLimitKey(exchange))) {
            this.owner.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }
         Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
         DraftTarget.Kind forced = query.get("kind") == null || query.get("kind").isBlank() ? null : EditorBrowser.parseKind(query.get("kind"));
         if (query.get("kind") != null && !query.get("kind").isBlank() && forced == null) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.export.unknownKind", "kind", query.get("kind")));
         }
         byte[] body = this.readBytes(exchange, ImportService_MAX_BODY);
         String label = query.get("name") == null ? "upload" : query.get("name").replaceAll("[^A-Za-z0-9._ -]", "_");
         if (label.length() > 100) label = label.substring(0, 100);
         if (com.bachcter.velocityconduit.editor.PresetFile.isPreset(body)) {
            // A preset is not a file of definitions: the page asks whether to keep it or to use it now.
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("preset", this.owner.presetRoutes.hold(actor, body));
            this.owner.send(exchange, 200, out, null);
            return;
         }
         ImportService.Plan plan = service.create(actor, body, label, forced);
         this.owner.send(exchange, 200, WebViews.importPlan(plan), null);
         return;
      }

      if (path.equals("/api/import/resolve")) {
         this.owner.requireMethod(exchange, method, "POST");
         Map<String, Object> body = this.owner.objectBody(exchange);
         Map<Integer, ImportService.Choice> choices = new LinkedHashMap<>();
         if (body.get("items") instanceof List<?> list) {
            for (Object entry : list) {
               if (!(entry instanceof Map<?, ?> row) || !(row.get("id") instanceof Number id)) continue;
               String action = row.get("action") == null ? "" : String.valueOf(row.get("action")).trim().toUpperCase(Locale.ROOT);
               ImportService.Action parsed;
               try {
                  parsed = ImportService.Action.valueOf(action);
               } catch (IllegalArgumentException e) {
                  throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.import.badChoice", "item", id.intValue()));
               }
               choices.put(id.intValue(), new ImportService.Choice(parsed, row.get("name") == null ? null : String.valueOf(row.get("name"))));
            }
         }
         this.owner.send(exchange, 200, WebViews.importPlan(service.resolve(actor, WebServer.string(body.get("planId")), choices)), null);
         return;
      }

      if (path.equals("/api/import/diff")) {
         this.owner.requireMethod(exchange, method, "GET");
         Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
         int item = WebServer.parseInt(query.get("item"), -1);
         Optional<List<ImportService.DiffLine>> diff = service.diff(actor, query.get("planId"), item);
         Map<String, Object> out = new LinkedHashMap<>();
         List<Map<String, Object>> lines = new ArrayList<>();
         for (ImportService.DiffLine line : diff.orElse(List.of())) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("op", String.valueOf(line.op()));
            row.put("text", line.text());
            lines.add(row);
         }
         out.put("available", diff.isPresent());
         out.put("lines", lines);
         this.owner.send(exchange, 200, out, null);
         return;
      }

      if (path.equals("/api/import/cancel")) {
         this.owner.requireMethod(exchange, method, "POST");
         this.owner.objectBody(exchange);
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("cancelled", service.cancel(actor));
         this.owner.send(exchange, 200, out, null);
         return;
      }

      if (path.equals("/api/import/review")) {
         this.owner.requireMethod(exchange, method, "POST");
         Map<String, Object> body = this.owner.objectBody(exchange);
         ImportService.TicketResult result = service.review(actor, WebServer.string(body.get("planId")));
         if (result instanceof ImportService.Refused refused) {
            this.owner.error(exchange, refused.status(), refused.text());
            return;
         }
         ImportService.Issued issued = (ImportService.Issued) result;
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("token", issued.ticket().token());
         out.put("privileged", issued.plan().privileged());
         out.put("expiresInMs", Math.max(0L, issued.ticket().expiresAt() - this.owner.clock.getAsLong()));
         this.owner.send(exchange, 200, out, null);
         return;
      }

      if (path.equals("/api/import/apply")) {
         this.owner.requireMethod(exchange, method, "POST");
         Map<String, Object> body = this.owner.objectBody(exchange);
         String planId = WebServer.string(body.get("planId"));
         Optional<ImportService.Plan> current = service.current(actor);
         if (current.isPresent() && current.get().id().equals(planId) && current.get().privileged()) {
            // Privileged plans are never applied from the browser: the review token stays unspent and the page offers a code.
            Map<String, Object> out = WebViews.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.import.needsConsole"));
            out.put("code", "NEEDS_CONSOLE");
            this.owner.send(exchange, 409, out, null);
            return;
         }
         ImportService.TicketResult advanced = service.advance(actor, planId, WebServer.string(body.get("token")));
         if (advanced instanceof ImportService.Refused refused) {
            this.owner.error(exchange, refused.status(), refused.text());
            return;
         }
         ImportService.ApplyResult result = service.apply(actor, planId, ((ImportService.Issued) advanced).ticket().token(), true);
         this.owner.touchActivity();
         if (!result.applied()) {
            this.owner.error(exchange, result.status(), result.text());
            return;
         }
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("applied", true);
         out.put("message", result.text().english());
         out.put("text", result.text().toJson());
         out.put("created", result.created());
         out.put("replaced", result.replaced());
         out.put("backups", result.backups());
         out.put("warning", result.warning() == null ? null : result.warning().english());
         out.put("warningText", result.warning() == null ? null : result.warning().toJson());
         this.owner.send(exchange, 200, out, null);
         return;
      }

      if (path.equals("/api/import/apply-code")) {
         this.owner.requireMethod(exchange, method, "POST");
         if (!this.owner.applyLimiter.allow(this.owner.rateLimitKey(exchange))) {
            this.owner.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }
         Map<String, Object> body = this.owner.objectBody(exchange);
         String planId = WebServer.string(body.get("planId"));
         Optional<ImportService.Plan> current = service.current(actor);
         if (current.isEmpty() || !current.get().id().equals(planId)) {
            this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.import.noPlan"));
            return;
         }
         ImportService.Plan plan = current.get();
         if (!plan.canReview()) {
            this.owner.error(exchange, 409, plan.block() != null ? plan.block() : com.bachcter.velocityconduit.i18n.Text.of("diag.import.notReady"));
            return;
         }
         if (!plan.privileged()) {
            this.owner.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.import.notReady"));
            return;
         }
         if (!EditorPermission.canUsePrivileged(actor)) {
            this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.import.privilegedBlocked", "permission", EditorPermission.PRIVILEGED));
            return;
         }
         String code = this.mintImportCode(session, actor, plan);
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("code", code);
         out.put("command", "/velocityconduit weditor import " + code + " confirm");
         out.put("expiresAt", this.owner.clock.getAsLong() + WebServer.RESTORE_CODE_TTL_MILLIS);
         this.owner.send(exchange, 200, out, null);
         return;
      }

      if (path.startsWith("/api/import/apply-code/")) {
         this.owner.requireMethod(exchange, method, "GET");
         String code = WebServer.decodePathSegment(path.substring("/api/import/apply-code/".length()));
         ImportOutcome outcome;
         boolean waiting;
         synchronized (this.importLock) {
            long now = this.owner.clock.getAsLong();
            this.pendingImports.values().removeIf(entry -> entry.expiresAt() <= now);
            outcome = this.importOutcomes.get(code);
            if (outcome != null && outcome.at() + WebServer.RESTORE_OUTCOME_TTL_MILLIS <= now) {
               this.importOutcomes.remove(code);
               outcome = null;
            }
            waiting = this.pendingImports.containsKey(code);
         }
         Map<String, Object> out = new LinkedHashMap<>();
         if (outcome != null) {
            out.put("status", "confirmed");
            out.put("applied", outcome.applied());
            out.put("message", outcome.text().english());
            out.put("text", outcome.text().toJson());
            out.put("created", outcome.created());
            out.put("replaced", outcome.replaced());
         } else {
            out.put("status", waiting ? "waiting" : "expired");
         }
         this.owner.send(exchange, 200, out, null);
         return;
      }

      this.owner.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
   }

   private String mintImportCode(WebSessions.Session session, EditorActor actor, ImportService.Plan plan) {
      synchronized (this.importLock) {
         long now = this.owner.clock.getAsLong();
         this.pendingImports.values().removeIf(entry -> entry.expiresAt() <= now);
         this.importOutcomes.values().removeIf(entry -> entry.at() + WebServer.RESTORE_OUTCOME_TTL_MILLIS <= now);
         String code;
         do {
            StringBuilder value = new StringBuilder(32);
            for (int i = 0; i < 32; i++) value.append(WebServer.DELETE_CODE_ALPHABET[this.owner.deleteCodeRandom.nextInt(WebServer.DELETE_CODE_ALPHABET.length)]);
            code = value.toString();
         } while (this.pendingImports.containsKey(code) || this.importOutcomes.containsKey(code));
         this.pendingImports.put(code, new PendingImport(code, this.owner.instanceId, session.id(), actor.id(), plan.id(), plan.hash(), now + WebServer.RESTORE_CODE_TTL_MILLIS));
         return code;
      }
   }

   /**
    * Confirms a browser-started import of a privileged plan from the proxy console (or the admin who started it): the
    * plan must still be exactly the one the browser showed, the initiating admin must still hold the permissions, and the
    * write goes through the same two-stage service as every other import. The browser never applies it itself.
    */
   WebServer.ImportConfirmResult confirmImport(EditorActor actor, String code) {
      com.bachcter.velocityconduit.i18n.Text invalid = com.bachcter.velocityconduit.i18n.Text.of("diag.web.importCodeInvalid");
      if (actor == null) return new WebServer.ImportConfirmResult(false, invalid, List.of(), List.of());
      PendingImport pending;
      synchronized (this.importLock) {
         pending = this.pendingImports.get(code);
         if (pending == null || pending.expiresAt() <= this.owner.clock.getAsLong()) {
            this.pendingImports.remove(code);
            return new WebServer.ImportConfirmResult(false, invalid, List.of(), List.of());
         }
         boolean console = WebActors.CONSOLE_ID.equals(actor.id());
         if (!console && !actor.id().equals(pending.actorId())) {
            return new WebServer.ImportConfirmResult(false, com.bachcter.velocityconduit.i18n.Text.of("diag.web.importCodeOtherAdmin"), List.of(), List.of());
         }
         if (!EditorPermission.canUsePrivileged(actor)) {
            return new WebServer.ImportConfirmResult(false, com.bachcter.velocityconduit.i18n.Text.of("diag.import.privilegedBlocked", "permission", EditorPermission.PRIVILEGED), List.of(), List.of());
         }
         this.pendingImports.remove(code);
      }

      if (!this.owner.instanceId.equals(pending.instanceId()) || this.owner.sessions.find(pending.sessionId()).isEmpty()) {
         return this.recordImportOutcome(pending, false, com.bachcter.velocityconduit.i18n.Text.of("diag.web.importSessionGone"), List.of(), List.of());
      }

      EditorActor initiating = this.owner.actors.resolve(pending.actorId());
      if (initiating == null || !EditorPermission.canEdit(initiating) || !EditorPermission.canUsePrivileged(initiating)) {
         return this.recordImportOutcome(pending, false, com.bachcter.velocityconduit.i18n.Text.of("diag.web.importInitiatorLostPermission"), List.of(), List.of());
      }

      ImportService.ApplyResult result = this.owner.browser.imports().applyReviewed(initiating, pending.planId(), pending.hash());
      this.owner.touchActivity();
      return this.recordImportOutcome(pending, result.applied(), result.text(), result.created(), result.replaced());
   }

   private WebServer.ImportConfirmResult recordImportOutcome(PendingImport pending, boolean applied, com.bachcter.velocityconduit.i18n.Text text, List<String> created, List<String> replaced) {
      synchronized (this.importLock) {
         this.importOutcomes.put(pending.code(), new ImportOutcome(applied, text, created, replaced, this.owner.clock.getAsLong()));
      }
      return new WebServer.ImportConfirmResult(applied, text, created, replaced);
   }

   private static final int ImportService_MAX_BODY = com.bachcter.velocityconduit.editor.ImportArchive.MAX_ZIP_BYTES;

   /** A raw request body up to {@code limit} bytes (the import route's own limit; the global JSON limit stays 64 KiB). */
   private byte[] readBytes(HttpExchange exchange, int limit) throws IOException {
      String length = WebServer.firstHeader(exchange.getRequestHeaders(), "Content-Length");
      if (length != null) {
         try {
            if (Long.parseLong(length.trim()) > limit) {
               // Drain past this route's own limit (2 MiB for imports), not only the JSON routes' bound: a body just
               // over the limit must be read to the end, or the client is reset mid-upload and never sees the 413.
               this.owner.discardBody(exchange.getRequestBody(), (long) limit + WebServer.MAX_DRAIN_BYTES);
               throw new WebServer.BodyTooLargeException();
            }
         } catch (NumberFormatException ignored) {
         }
      }

      try (InputStream in = exchange.getRequestBody(); ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
         byte[] chunk = new byte[8192];
         int total = 0;
         int read;
         while ((read = in.read(chunk)) != -1) {
            total += read;
            if (total > limit) {
               this.owner.discardBody(in, (long) limit + WebServer.MAX_DRAIN_BYTES);
               throw new WebServer.BodyTooLargeException();
            }
            buffer.write(chunk, 0, read);
         }
         return buffer.toByteArray();
      }
   }

   void clear() {
      synchronized (this.importLock) {
         this.pendingImports.clear();
         this.importOutcomes.clear();
      }
   }
}
