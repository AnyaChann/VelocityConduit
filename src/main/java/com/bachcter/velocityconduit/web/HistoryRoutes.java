package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.triggers.RunCounts;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * {@code GET /api/history}: the Recent runs of one trigger ({@code ?trigger=}, M20b) or of one player across all triggers
 * ({@code ?player=}, M30: an id, a name online, a name the state knows, or one only the history has seen), the newest first.
 * Read-only. Each entry's detail is sent as its English text plus {@code {key, params}}, so the page shows it in the
 * reader's language; the player's id is never sent. The answer also says whether the trigger is loaded and which events it
 * listens to, so an empty history can say why.
 *
 * <p>M44d: {@code span} (24h, 7d, 30d) leaves out what is older, {@code outcome} all other outcomes, and {@code limit} says
 * how many lines are wanted. {@code counts} is how often each outcome came in that time: of a trigger also before the proxy
 * started, where there are no lines any more.
 */
final class HistoryRoutes {
   static final String PATH = "/api/history";
   /** So many lines when nobody says how many, and at most. 1,000 are about 200 KB and as much as a page can show without getting slow. */
   static final int LIMIT = 50;
   static final int MOST = 1_000;

   private final WebServer owner;

   HistoryRoutes(WebServer owner) {
      this.owner = owner;
   }

   void handle(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.owner.error(exchange, 403, Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
      String player = query.getOrDefault("player", "").trim();
      String trigger = query.getOrDefault("trigger", "").trim();
      if (player.length() > 64) {
         this.owner.error(exchange, 400, Text.of("diag.web.historyPlayer"));
         return;
      }

      if (player.isEmpty() && (trigger.isEmpty() || trigger.length() > 128)) {
         this.owner.error(exchange, 400, Text.of("diag.web.historyTrigger"));
         return;
      }

      RunHistory history = this.owner.runHistory();
      Map<String, Object> out = new LinkedHashMap<>();
      Predicate<RunHistory.Entry> filter;
      if (player.isEmpty()) {
         Trigger loaded = this.owner.loadedTriggers().stream().filter(one -> one.name().equalsIgnoreCase(trigger)).findFirst().orElse(null);
         out.put("trigger", trigger);
         out.put("loaded", loaded != null);
         out.put("events", loaded == null ? List.of() : loaded.on().stream().map(type -> type.id).sorted().toList());
         filter = RunHistory.forTrigger(trigger);
      } else {
         out.put("player", player);
         filter = this.of(player);
      }

      out.put("available", history != null);
      out.put("capacity", RunHistory.CAPACITY);
      RunCounts.Span span = query.containsKey("span") ? RunCounts.Span.of(query.get("span")) : null;
      if (span != null) {
         long from = this.owner.clock.getAsLong() - span.millis();
         filter = filter.and(entry -> entry.last() >= from);
         out.put("span", span.id());
      }

      List<Map<String, Object>> entries = new ArrayList<>();
      if (history == null) {
         out.put("since", 0L);
         out.put("total", 0);
      } else {
         out.put("since", history.since());
         out.put("counted", player.isEmpty() ? history.counts().since() : history.since());
         out.put("counts", player.isEmpty() ? counts(history.counts().sum(trigger, span == null ? RunCounts.Span.MONTH : span)) : counts(history, filter));
         String outcome = query.getOrDefault("outcome", "");
         if (!outcome.isEmpty()) {
            filter = filter.and(entry -> entry.outcome().id().equals(outcome));
         }

         out.put("total", history.count(filter));
         for (RunHistory.Entry entry : history.newest(filter, limit(query.get("limit")))) {
            entries.add(row(entry, !player.isEmpty()));
         }
      }

      out.put("entries", entries);
      this.owner.send(exchange, 200, out, null);
   }

   private Predicate<RunHistory.Entry> of(String player) {
      Optional<UUID> id = this.owner.playerState().resolve(player);
      String lower = player.toLowerCase(Locale.ROOT);
      return id.isPresent() ? RunHistory.forPlayer(id.get()) : entry -> entry.player() != null && entry.player().toLowerCase(Locale.ROOT).equals(lower);
   }

   private static Map<String, Object> row(RunHistory.Entry entry, boolean named) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("first", entry.first());
      row.put("last", entry.last());
      row.put("count", entry.count());
      row.put("outcome", entry.outcome().id());
      if (named) {
         row.put("trigger", entry.trigger());
      }

      row.put("event", entry.event());
      row.put("player", entry.player());
      row.put("message", entry.detail() == null ? null : entry.detail().english());
      row.put("text", entry.detail() == null ? null : entry.detail().toJson());
      return row;
   }

   private static Map<String, Object> counts(RunCounts.Sum sum) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("ran", sum.ran());
      out.put("failed", sum.failed());
      out.put("skipped", sum.skipped());
      out.put("stopped", sum.stopped());
      return out;
   }

   private static Map<String, Object> counts(RunHistory history, Predicate<RunHistory.Entry> filter) {
      Map<String, Object> out = counts(new RunCounts.Sum(0L, 0L, 0L, 0L, 0L));
      history.newest(filter, RunHistory.CAPACITY).forEach(entry -> out.merge(entry.outcome().id(), (long) entry.count(), (one, other) -> (Long) one + (Long) other));
      return out;
   }

   private static int limit(String text) {
      return text == null || !text.matches("\\d{1,6}") ? LIMIT : Math.max(1, Math.min(MOST, Integer.parseInt(text)));
   }
}
