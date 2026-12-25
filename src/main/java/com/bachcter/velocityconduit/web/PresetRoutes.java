package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.ImportService;
import com.bachcter.velocityconduit.editor.PresetFile;
import com.bachcter.velocityconduit.editor.PresetMaker;
import com.bachcter.velocityconduit.editor.PresetService;
import com.bachcter.velocityconduit.editor.PresetTexts;
import com.bachcter.velocityconduit.i18n.Text;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * M38b: the preset screens' routes. A preview holds nothing; {@code plan} hands the result to the import, whose own routes
 * review, confirm and write it. Texts come in the language the page asks for, as presets hold texts of their own.
 */
final class PresetRoutes {
   private static final String OWN = "/api/presets/own/";
   private static final long UPLOAD_TTL_MILLIS = ImportService.PLAN_IDLE_MILLIS;

   /** A preset someone uploaded in the import dialog, kept until they say what to do with it. */
   private record Upload(byte[] bytes, long expiresAt) {
   }

   private final WebServer owner;
   private final Map<UUID, Upload> uploads = new HashMap<>();

   PresetRoutes(WebServer owner) {
      this.owner = owner;
   }

   /** Called by the import: holds the uploaded preset and says what it is. */
   Map<String, Object> hold(EditorActor actor, byte[] bytes) {
      this.requireEdit(actor);
      PresetService.Preset preset = this.service().uploaded(bytes);
      synchronized (this.uploads) {
         long now = this.owner.clock.getAsLong();
         this.uploads.values().removeIf(upload -> upload.expiresAt() <= now);
         this.uploads.put(actor.id(), new Upload(bytes.clone(), now + UPLOAD_TTL_MILLIS));
      }
      return this.view(preset);
   }

   void clear() {
      synchronized (this.uploads) {
         this.uploads.clear();
      }
   }

   private byte[] uploaded(EditorActor actor) {
      synchronized (this.uploads) {
         Upload upload = this.uploads.get(actor.id());
         if (upload != null && upload.expiresAt() > this.owner.clock.getAsLong()) return upload.bytes();
      }
      throw new Text.Refusal(Text.of("diag.import.noPlan"));
   }

   private PresetService service() {
      return this.owner.browser.presets();
   }

   void handle(HttpExchange exchange, String method, String path, EditorActor actor) throws IOException {
      this.requireEdit(actor);
      PresetService service = this.service();
      if (path.equals("/api/presets")) {
         this.owner.requireMethod(exchange, method, "GET");
         String language = language(WebServer.parseQuery(exchange.getRequestURI().getRawQuery()).get("lang"));
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("presets", service.list(language).stream().map(this::view).toList());
         out.put("servers", this.owner.liveServers());
         out.put("canPrivileged", EditorPermission.canUsePrivileged(actor));
         out.put("privilegedPermission", EditorPermission.PRIVILEGED);
         out.put("maxQuestions", PresetFile.MAX_INPUTS);
         out.put("conditionSchema", this.owner.browser.conditionSchema()); // the page words conditions with it
         this.owner.send(exchange, 200, out, null);
         return;
      }

      if (path.startsWith(OWN)) {
         String id = WebServer.decodePathSegment(path.substring(OWN.length()));
         if (method.equals("DELETE")) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("backup", service.delete(actor, id));
            this.owner.send(exchange, 200, out, null);
            return;
         }
         this.owner.requireMethod(exchange, method, "GET");
         byte[] bytes = service.download(actor, id);
         exchange.getResponseHeaders().set("Content-Type", "application/x-yaml; charset=utf-8");
         exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + id.replaceAll("[^A-Za-z0-9_-]", "_") + ".yml\"");
         exchange.getResponseHeaders().set("Cache-Control", "no-store");
         exchange.sendResponseHeaders(200, bytes.length);
         try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
         }
         return;
      }

      switch (path) {
         case "/api/presets/preview", "/api/presets/plan" -> {
            this.owner.requireMethod(exchange, method, "POST");
            Map<String, Object> body = this.owner.objectBody(exchange);
            PresetService.Use use = this.use(body, actor);
            PresetService.Result result = path.endsWith("/plan") ? service.plan(actor, use) : service.preview(actor, use);
            this.owner.send(exchange, 200, this.result(use, result, path.endsWith("/plan")), null);
         }
         case "/api/presets/source" -> {
            this.owner.requireMethod(exchange, method, "POST");
            Map<String, Object> body = this.owner.objectBody(exchange);
            this.owner.send(exchange, 200, source(service.source(actor, kind(body), text(body, "name"), text(body, "file"))), null);
         }
         case "/api/presets/save" -> {
            this.owner.requireMethod(exchange, method, "POST");
            Map<String, Object> body = this.owner.objectBody(exchange);
            this.owner.send(exchange, 200, view(service.save(actor, request(body), language(text(body, "lang")))), null);
         }
         case "/api/presets/keep" -> {
            this.owner.requireMethod(exchange, method, "POST");
            Map<String, Object> body = this.owner.objectBody(exchange);
            this.owner.send(exchange, 200, view(service.keep(actor, this.uploaded(actor), text(body, "replaces"), language(text(body, "lang")))), null);
         }
         default -> this.owner.error(exchange, 404, Text.of("diag.web.unknownRoute"));
      }
   }

   private void requireEdit(EditorActor actor) {
      if (!EditorPermission.canEdit(actor)) {
         throw new com.bachcter.velocityconduit.editor.EditorService.EditorPermissionException(Text.of("diag.import.noPermission", "edit", EditorPermission.EDIT));
      }
   }

   // ---- requests ---------------------------------------------------------------------------------------

   private static String text(Map<String, Object> body, String key) {
      return body.get(key) instanceof String value && !value.isBlank() ? value.trim() : null;
   }

   private static String language(String code) {
      return code == null ? "en" : code;
   }

   private static DraftTarget.Kind kind(Map<String, Object> body) {
      DraftTarget.Kind kind = EditorBrowser.parseKind(text(body, "kind"));
      if (kind == null) throw new Text.Refusal(Text.of("diag.export.unknownKind", "kind", String.valueOf(body.get("kind"))));
      return kind;
   }

   private PresetService.Use use(Map<String, Object> body, EditorActor actor) {
      PresetService.Preset preset = Boolean.TRUE.equals(body.get("upload")) ? this.service().uploaded(this.uploaded(actor))
         : this.service().find(text(body, "id"), Boolean.TRUE.equals(body.get("own")), language(text(body, "lang")));
      if (preset.file() == null) throw new Text.Refusal(preset.broken());
      Map<String, String> answers = new LinkedHashMap<>();
      if (body.get("answers") instanceof Map<?, ?> given) {
         given.forEach((id, value) -> answers.put(String.valueOf(id), value == null ? "" : String.valueOf(value)));
      }
      // Without a name yet, the page asks for one that is free and goes with the answers.
      String name = body.get("name") instanceof String given ? given.trim() : this.service().freeName(preset, answers);
      return new PresetService.Use(preset, name == null ? "" : name, answers, !Boolean.FALSE.equals(body.get("enabled")));
   }

   private static PresetMaker.Request request(Map<String, Object> body) {
      List<String> pieces = new ArrayList<>();
      if (body.get("pieces") instanceof List<?> list) list.forEach(item -> pieces.add(String.valueOf(item)));
      List<PresetMaker.Ask> asks = new ArrayList<>();
      if (body.get("asks") instanceof List<?> list) {
         for (Object item : list) {
            if (!(item instanceof Map<?, ?> row)) throw new Text.Refusal(Text.of("diag.preset.badRequest"));
            try {
               asks.add(new PresetMaker.Ask(PresetFile.InputType.valueOf(String.valueOf(row.get("type")).toUpperCase(Locale.ROOT)),
                  String.valueOf(row.get("value")), row.get("label") == null ? "" : String.valueOf(row.get("label"))));
            } catch (IllegalArgumentException e) {
               throw new Text.Refusal(Text.of("diag.preset.badRequest"));
            }
         }
      }
      return new PresetMaker.Request(kind(body), text(body, "name"), text(body, "file"), pieces, asks, text(body, "title"), text(body, "description"), text(body, "replaces"));
   }

   // ---- views ------------------------------------------------------------------------------------------

   private static Map<String, Object> row(Text text) {
      return text == null ? null : WebViews.textRow(text);
   }

   private Map<String, Object> view(PresetService.Preset preset) {
      PresetFile file = preset.file();
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("id", preset.id());
      out.put("own", preset.own());
      out.put("group", preset.group());
      out.put("name", preset.name());
      out.put("description", file == null ? "" : file.description());
      out.put("broken", row(preset.broken()));
      out.put("commands", file == null ? 0 : file.count(DraftTarget.Kind.COMMAND));
      out.put("triggers", file == null ? 0 : file.count(DraftTarget.Kind.TRIGGER));
      out.put("privileged", preset.privileged());
      List<Map<String, Object>> needs = new ArrayList<>();
      for (PresetService.Need need : preset.needs()) needs.add(Map.of("id", need.id(), "label", need.label(), "present", need.present()));
      out.put("needs", needs);
      List<Map<String, Object>> inputs = new ArrayList<>();
      StringBuilder words = new StringBuilder(preset.base());
      if (file != null) {
         Map<String, PresetTexts.Place> texts = PresetTexts.of(file, this.owner.browser.registries());
         for (PresetFile.Input input : file.inputs()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", input.id());
            item.put("type", input.type().name().toLowerCase(Locale.ROOT));
            item.put("label", input.label());
            item.put("help", input.help());
            item.put("default", input.fallback());
            item.put("options", input.options().stream().map(option -> Map.of("value", option.value(), "label", option.label())).toList());
            // M40c: an answer players will read gets the text tools, with what they can put into it
            PresetTexts.Place place = texts.get(input.id());
            if (place != null) {
               item.put("formatted", true);
               item.put("player", place.player());
               item.put("values", place.values());
            }
            inputs.add(item);
         }
         for (PresetFile.Part part : file.parts()) {
            words.append(' ').append(part.part());
            for (String key : List.of("command", "on", "type")) if (part.body().get(key) != null) words.append(' ').append(part.body().get(key));
         }
      }
      out.put("inputs", inputs);
      out.put("words", words.toString());
      return out;
   }

   private Map<String, Object> result(PresetService.Use use, PresetService.Result result, boolean held) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("name", use.name());
      out.put("nameProblem", row(result.problems().name()));
      out.put("free", result.problems().free());
      Map<String, Object> answers = new LinkedHashMap<>();
      result.problems().answers().forEach((id, text) -> answers.put(id, row(text)));
      out.put("answers", answers);

      ActionTypeRegistry registry = this.owner.browser.registries().actions();
      List<Map<String, Object>> definitions = new ArrayList<>();
      for (PresetFile.Filled definition : result.definitions()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("kind", definition.kind().directory());
         item.put("name", definition.name());
         item.put("command", definition.kind() == DraftTarget.Kind.COMMAND ? definition.body().getOrDefault("command", "/" + definition.name()) : null);
         item.put("permission", definition.body().get("permission"));
         item.put("events", definition.kind() == DraftTarget.Kind.TRIGGER ? list(definition.body().get("on")) : List.of());
         item.put("details", PresetService.details(definition));
         item.put("conditions", rawList(definition.body().get("conditions")));
         item.put("proxyConditions", rawList(definition.body().get("proxy_conditions")));
         List<EditorBrowser.ActionRow> rows = this.service().rows(definition);
         item.put("items", WebViews.actionRows(rows));
         item.put("typeInfo", WebViews.typeInfo(rows.stream().map(EditorBrowser.ActionRow::type).distinct().toList(), registry));
         definitions.add(item);
      }
      out.put("definitions", definitions);
      out.put("yaml", String.join("\n", result.yaml().values()));
      List<Map<String, Object>> files = new ArrayList<>();
      result.yaml().keySet().forEach(kind -> files.add(Map.of("path", kind.directory() + "/" + result.fileName() + ".yml", "created", true,
         "definitions", (int) result.definitions().stream().filter(definition -> definition.kind() == kind).count())));
      out.put("files", files);
      // The plan's ids and tokens belong to a plan that is held; a preview shows only what stands in its way.
      Map<String, Object> plan = result.plan() == null ? null : WebViews.importPlan(result.plan());
      if (plan != null && !held) plan.remove("planId");
      out.put("plan", plan);
      return out;
   }

   private static List<?> rawList(Object raw) {
      return raw instanceof List<?> many ? many : raw == null ? List.of() : List.of(raw);
   }

   private static List<String> list(Object raw) {
      return raw instanceof List<?> many ? many.stream().map(String::valueOf).toList() : raw == null ? List.of() : List.of(String.valueOf(raw));
   }

   private static Map<String, Object> source(PresetMaker.Source source) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("name", source.name());
      out.put("file", source.file());
      List<Map<String, Object>> pieces = new ArrayList<>();
      for (PresetMaker.Piece piece : source.pieces()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("key", piece.key());
         item.put("kind", piece.kind().directory());
         item.put("name", piece.name());
         item.put("words", piece.words());
         item.put("aliases", piece.aliases());
         pieces.add(item);
      }
      out.put("pieces", pieces);
      List<Map<String, Object>> candidates = new ArrayList<>();
      for (PresetMaker.Candidate candidate : source.candidates()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("type", candidate.type().name().toLowerCase(Locale.ROOT));
         item.put("value", candidate.value());
         item.put("places", candidate.places().stream().map(place -> Map.of("piece", place.piece(), "step", place.step())).toList());
         candidates.add(item);
      }
      out.put("candidates", candidates);
      return out;
   }
}
