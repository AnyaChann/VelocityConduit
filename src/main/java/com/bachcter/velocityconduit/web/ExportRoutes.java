package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.ExportService;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Routes carved out of the main HTTP dispatch for the M15a read-only export. */
final class ExportRoutes {
   private final WebServer owner;

   ExportRoutes(WebServer owner) {
      this.owner = owner;
   }

   /**
    * Builds an export of the STORED files (never the actor's draft) and returns it as an attachment, or as a JSON summary
    * for the plan route. Nothing is written on the server; every parameter is validated and none is used as a path.
    */
   void handleExport(HttpExchange exchange, EditorActor actor, boolean plan) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.owner.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      if (!this.owner.exportLimiter.allow(this.owner.rateLimitKey(exchange))) {
         this.owner.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
      ExportService.Scope scope = ExportService.Scope.parse(query.get("scope"));
      if (scope == null) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.export.unknownScope", "scope", String.valueOf(query.get("scope"))));
      }

      String kindText = query.get("kind");
      DraftTarget.Kind kind = EditorBrowser.parseKind(kindText);
      if (kind == null && scope != ExportService.Scope.CHAIN && scope != ExportService.Scope.ALL) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.export.unknownKind", "kind", String.valueOf(kindText)));
      }

      ExportService.Request request;
      switch (scope) {
         case FILE -> request = ExportService.Request.file(kind, query.get("file"));
         case DEFINITION -> request = ExportService.Request.definition(kind, query.get("name"));
         case CHAIN -> {
            Set<String> include = null;
            String list = query.get("include");
            if (list != null && !list.isBlank()) {
               include = new LinkedHashSet<>();
               for (String item : list.split(",")) {
                  if (!item.isBlank() && include.size() < ExportService.MAX_CHAIN_MEMBERS) include.add(item.trim());
               }
            }
            request = ExportService.Request.chain(query.get("name"), ExportService.Direction.parse(query.get("direction")), include);
         }
         default -> {
            String which = kindText == null ? "both" : kindText.trim().toLowerCase(Locale.ROOT);
            boolean commands = which.equals("both") || which.equals("commands") || which.equals("command");
            boolean triggers = which.equals("both") || which.equals("triggers") || which.equals("trigger");
            request = ExportService.Request.all(commands, triggers);
         }
      }

      ExportService.Export export = this.owner.browser.exports().export(request);
      ExportService.Summary summary = export.summary();
      if (plan) {
         this.owner.send(exchange, 200, this.exportPlan(summary, actor, request), null);
         return;
      }

      Headers headers = exchange.getResponseHeaders();
      headers.set("Content-Type", summary.contentType());
      headers.set("Content-Disposition", "attachment; filename=\"" + summary.filename().replaceAll("[^A-Za-z0-9._-]", "_") + "\"");
      headers.set("Cache-Control", "no-store, max-age=0");
      headers.set("Pragma", "no-cache");
      exchange.sendResponseHeaders(200, export.bytes().length);
      try (OutputStream out = exchange.getResponseBody()) {
         out.write(export.bytes());
      }
   }

   private Map<String, Object> exportPlan(ExportService.Summary summary, EditorActor actor, ExportService.Request request) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("scope", summary.scope().name().toLowerCase(Locale.ROOT));
      out.put("filename", summary.filename());
      out.put("contentType", summary.contentType());
      out.put("size", summary.size());
      out.put("definitions", summary.definitions());
      out.put("privileged", summary.privileged());
      out.put("commentsKept", summary.commentsKept());
      List<Map<String, Object>> members = new ArrayList<>();
      boolean draftOpen = false;
      var draft = this.owner.browser.currentDraft(actor).orElse(null);
      for (ExportService.Member member : summary.members()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("kind", member.kind() == DraftTarget.Kind.COMMAND ? "command" : "trigger");
         row.put("name", member.name());
         row.put("file", member.file());
         row.put("enabled", member.enabled());
         row.put("privileged", member.privileged());
         members.add(row);
         if (draft != null && draft.kind() == member.kind() && draft.name().equalsIgnoreCase(member.name())) draftOpen = true;
      }
      if (draft != null && request.scope() == ExportService.Scope.FILE && request.file() != null && draft.file() != null && draft.file().endsWith("/" + request.file())) {
         draftOpen = true;
      }
      out.put("members", members);
      out.put("dangling", summary.dangling());
      List<Map<String, Object>> notes = new ArrayList<>();
      for (com.bachcter.velocityconduit.i18n.Text note : summary.notes()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("message", note.english());
         row.put("text", note.toJson());
         notes.add(row);
      }
      out.put("notes", notes);
      out.put("draftOpen", draftOpen);
      return out;
   }
}
