package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.LoadNow;
import com.bachcter.velocityconduit.editor.CheckUp;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.triggers.RunCounts;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * M40a: the Overview page. {@code GET /api/overview} answers with everything on it, the check-up included; the page asks
 * for it when it opens. While it is open it asks for {@code GET /api/overview/live} every few seconds, with {@code now} (as
 * {@code since}) and {@code state} of the last answer. It gets the numbers alone, and only those triggers that ran since;
 * or everything again when the definitions were loaded, the servers changed or the history was emptied. Read-only.
 *
 * <p>M44d: the runs are those of the last 24 hours, 7 days or 30 days ({@code span}). As some get too old with every hour,
 * the page then gets everything again.
 */
final class OverviewRoutes {
   static final String PAGE = "/api/overview";
   /** Asked for by the open page itself, so it is no sign that someone is there: it renews nothing (see {@link WebServer}). */
   static final String LIVE = "/api/overview/live";
   /** So many commands and triggers are named with the work they were; the rest is one number. What was slowed down
    * is named too, up to as many again. */
   private static final int LOAD_ROWS = 25;

   private final WebServer owner;
   private volatile OverviewFacts facts = OverviewFacts.NONE;

   OverviewRoutes(WebServer owner) {
      this.owner = owner;
   }

   void facts(OverviewFacts facts) {
      this.facts = facts == null ? OverviewFacts.NONE : facts;
   }

   void handle(HttpExchange exchange, String path, EditorActor actor) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.owner.error(exchange, 403, Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      long now = this.owner.clock.getAsLong();
      List<RunHistory.Tally> tallies = this.owner.tallies();
      List<LiveFacts.ServerPlayers> servers = this.owner.live().playersByServer();
      Map<String, String> query = WebServer.parseQuery(exchange.getRequestURI().getRawQuery());
      RunCounts.Span span = RunCounts.Span.of(query.get("span"));
      RunHistory history = this.owner.runHistory();
      RunCounts counts = history == null ? null : history.counts();
      String state = Integer.toHexString(Objects.hash(this.facts.loads(), this.owner.runsSince(), servers.stream().map(LiveFacts.ServerPlayers::name).toList(),
         span, counts == null ? 0L : counts.hour()));
      Map<String, Object> out = path.equals(LIVE) && state.equals(query.get("state"))
         ? this.live(now, since(query.get("since"), now), servers, tallies, span) : this.page(now, servers, tallies, span);
      out.put("state", state);
      this.owner.send(exchange, 200, out, null);
   }

   private Map<String, Object> page(long now, List<LiveFacts.ServerPlayers> servers, List<RunHistory.Tally> tallies, RunCounts.Span span) {
      Map<String, Object> out = this.numbers(now, 0L, servers, tallies, span);
      out.put("started", this.facts.started());
      out.put("version", VelocityConduit.VERSION);
      out.put("proxy", this.owner.proxy());
      out.put("fresh", this.owner.browser.fresh());
      out.put("next", this.facts.upcoming(now).stream().map(OverviewRoutes::next).toList());
      CheckUp.Result result = this.owner.browser.checkUp(this.owner.liveServers(), tallies, now);
      List<Map<String, Object>> findings = new ArrayList<>();
      for (CheckUp.Finding finding : result.findings()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("level", finding.level() == CheckUp.Level.FAULT ? "fault" : "hint");
         row.put("kind", finding.kind() == null ? null : finding.kind() == DraftTarget.Kind.COMMAND ? "commands" : "triggers");
         row.put("name", finding.name());
         row.put("file", finding.file());
         row.put("at", finding.at());
         row.putAll(WebViews.textRow(finding.text()));
         findings.add(row);
      }

      out.put("findings", findings);
      return out;
   }

   private Map<String, Object> live(long now, long since, List<LiveFacts.ServerPlayers> servers, List<RunHistory.Tally> tallies, RunCounts.Span span) {
      Map<String, Object> out = this.numbers(now, since, servers, tallies, span);
      // a schedule that ran since then runs at another time next; the others need no new line
      Map<String, Long> before = new HashMap<>();
      this.facts.upcoming(since).forEach(next -> before.put(next.trigger(), next.at()));
      out.put("next", this.facts.upcoming(now).stream().filter(next -> !Long.valueOf(next.at()).equals(before.get(next.trigger()))).map(OverviewRoutes::next).toList());
      return out;
   }

   /** What both answers hold. The triggers are those that are loaded and have run or failed since the given moment. */
   private Map<String, Object> numbers(long now, long since, List<LiveFacts.ServerPlayers> servers, List<RunHistory.Tally> tallies, RunCounts.Span span) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("now", now);
      out.put("players", this.owner.live().onlinePlayers());
      List<Map<String, Object>> rows = new ArrayList<>();
      for (LiveFacts.ServerPlayers server : servers) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("name", server.name());
         row.put("players", server.players());
         rows.add(row);
      }

      out.put("servers", rows);
      out.put("commands", count(this.facts.commands()));
      out.put("triggers", count(this.facts.triggers()));

      Map<String, String> loaded = new HashMap<>();
      for (Trigger trigger : this.owner.loadedTriggers()) {
         loaded.put(trigger.stateKey(), trigger.name());
      }

      long total = 0L, failed = 0L;
      List<Map<String, Object>> ran = new ArrayList<>();
      List<String> needsLook = new ArrayList<>();
      Map<String, RunHistory.Tally> lately = new HashMap<>();
      for (RunHistory.Tally tally : tallies) {
         String key = tally.trigger().toLowerCase(Locale.ROOT);
         lately.put(key, tally);
         if (tally.needsLook(now) && loaded.containsKey(key)) {
            needsLook.add(loaded.get(key));
         }
      }

      RunHistory history = this.owner.runHistory();
      List<Map<String, Object>> used = new ArrayList<>();
      for (Map.Entry<String, RunCounts.Sum> one : history == null ? List.<Map.Entry<String, RunCounts.Sum>>of() : sorted(history.counts().sums(span))) {
         RunCounts.Sum sum = one.getValue();
         if (one.getKey().startsWith(RunCounts.COMMAND)) {
            if (sum.last() / 1000L >= since / 1000L) { // it is known by the second
               used.add(this.used(one.getKey().substring(RunCounts.COMMAND.length()), sum));
            }
            continue;
         }

         total += sum.ran();
         failed += sum.failed();
         String name = loaded.get(one.getKey());
         if (name == null || sum.ran() + sum.failed() == 0L) {
            continue; // renamed, deleted or switched off since: it counts, but there is nothing to show
         }

         RunHistory.Tally tally = lately.get(one.getKey());
         // since the proxy started the moment is known exactly
         long last = tally == null ? sum.last() : Math.max(tally.last(), sum.last());
         if (since == 0L || tally != null && Math.max(tally.last(), tally.lastFailed()) >= since) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", name);
            row.put("runs", sum.ran());
            row.put("failed", sum.failed());
            row.put("last", last);
            ran.add(row);
         }
      }

      Map<String, Object> runs = new LinkedHashMap<>();
      runs.put("span", span.id());
      runs.put("since", history == null ? 0L : Math.max(now - span.millis(), history.counts().since()));
      runs.put("total", total);
      runs.put("failed", failed);
      runs.put("triggers", ran);
      runs.put("needsLook", needsLook);
      out.put("runs", runs);
      out.put("used", used);
      out.put("load", load(this.facts.load()));
      return out;
   }

   /** M44d: one command and how often it was used. A subcommand opens its command; what is gone opens nothing. */
   private Map<String, Object> used(String name, RunCounts.Sum sum) {
      int space = name.indexOf(' ');
      String command = space < 0 ? name : name.substring(0, space);
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("name", name);
      row.put("runs", sum.ran());
      row.put("last", sum.last());
      row.put("open", this.facts.hasCommand(command) ? command : null);
      return row;
   }

   /** What ran last comes first. */
   private static List<Map.Entry<String, RunCounts.Sum>> sorted(Map<String, RunCounts.Sum> sums) {
      List<Map.Entry<String, RunCounts.Sum>> list = new ArrayList<>(sums.entrySet());
      list.sort(Map.Entry.comparingByValue(Comparator.comparingLong(RunCounts.Sum::last).reversed()));
      return list;
   }

   /** M43b: what kept the plugin busy in the last hour. Times are microseconds. */
   private static Map<String, Object> load(LoadNow load) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("covered", load.covered());
      out.put("busy", load.nanos() / 1000L);
      out.put("waiting", load.waiting());
      out.put("behind", load.isHeldUp() ? load.clock().behind() : 0);
      out.put("slow", load.clock().slow());
      List<Map<String, Object>> rows = new ArrayList<>();
      long runs = 0L, busy = 0L, longest = 0L;
      for (int at = 0; at < load.lines().size(); at++) {
         LoadNow.Row one = load.lines().get(at);
         LoadBook.Line line = one.line();
         if (at >= LOAD_ROWS && (line.slowed() == 0L || rows.size() >= 2 * LOAD_ROWS)) {
            runs += line.runs();
            busy += line.nanos();
            longest = Math.max(longest, line.longest());
            continue;
         }

         Map<String, Object> row = numbers(line.runs(), line.nanos(), line.longest());
         row.put("kind", line.kind() == LoadBook.Kind.COMMAND ? "commands" : "triggers");
         row.put("name", line.name());
         row.put("open", one.loaded() ? one.definition() : null);
         row.put("waiting", line.waiting());
         row.put("slowed", line.slowed());
         rows.add(row);
      }

      out.put("rows", rows);
      Map<String, Object> rest = numbers(runs, busy, longest);
      rest.put("count", load.lines().size() - rows.size());
      out.put("rest", rest);
      out.put("look", load.look() == null ? null : numbers(load.look().runs(), load.look().nanos(), load.look().longest()));
      return out;
   }

   private static Map<String, Object> numbers(long runs, long nanos, long longest) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("runs", runs);
      out.put("busy", nanos / 1000L);
      out.put("longest", longest / 1000L);
      return out;
   }

   private static Map<String, Object> count(OverviewFacts.Count count) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("on", count.on());
      out.put("off", count.off());
      return out;
   }

   private static Map<String, Object> next(TriggerManager.Upcoming next) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("name", next.trigger());
      out.put("at", next.at());
      out.put("zone", next.zone());
      out.put("every", next.every());
      return out;
   }

   /** The moment the page names; anything else means "since ever", so it gets everything. */
   private static long since(String text, long now) {
      if (text == null || !text.matches("\\d{1,15}")) {
         return 0L;
      }

      long since = Long.parseLong(text);
      return since > now ? 0L : since;
   }
}
