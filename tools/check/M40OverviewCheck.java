import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.CheckUp;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSchedule;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.LiveFacts;
import com.bachcter.velocityconduit.actions.Later;
import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.LoadNow;
import com.bachcter.velocityconduit.web.OverviewFacts;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * M40a: what the Overview page is told. How often each trigger ran and failed, however long the history is; when a failure
 * is worth a look and when it no longer is; when the clock starts a trigger next, also where it changes for summer time; and
 * the two routes: who may ask, what the numbers alone hold, when everything is sent again, and that a page left open keeps
 * nobody signed in. With 1,000 players on 40 servers and 100 triggers the answers stay small and quick.
 */
public final class M40OverviewCheck {
   private static final long START = 1_800_000_000_000L; // 2027-01-15 08:00 UTC
   private static final long MINUTE = 60_000L, HOUR = 60 * MINUTE, DAY = 24 * HOUR;
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   private static int passed;
   private static int failed;
   private static Path directory;

   private interface Body {
      void run() throws Exception;
   }

   public static void main(String[] args) throws Exception {
      directory = Files.createTempDirectory("m40overview");
      section("counting", M40OverviewCheck::counting);
      section("what is worth a look", M40OverviewCheck::worthALook);
      section("changed since", M40OverviewCheck::changed);
      section("what the clock starts next", M40OverviewCheck::next);
      section("summer time, against the real clock of the triggers", M40OverviewCheck::summerTime);
      section("the page", M40OverviewCheck::page);
      section("the numbers alone", M40OverviewCheck::numbers);
      section("M44d: a day, a week, a month", M40OverviewCheck::spans);
      section("M44d: commands that were used", M40OverviewCheck::used);
      section("M44d: recent runs", M40OverviewCheck::recent);
      section("M44d: all links at once", M40OverviewCheck::links);
      section("what kept the plugin busy", M40OverviewCheck::load);
      section("who may ask", M40OverviewCheck::permission);
      section("a page left open", M40OverviewCheck::leftOpen);
      section("a busy network", M40OverviewCheck::busy);
      try (Stream<Path> files = Files.walk(directory)) {
         for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
      }

      System.out.println("\nM40OverviewCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- the runs

   private static final String TRIGGERS = """
      hello:
        on: join
        actions:
          - {type: message, message: "Hello"}
      picky:
        on: join
        conditions:
          - server: [survival]
        actions:
          - {type: message, message: "Survival"}
      broken:
        on: join
        actions:
          - {type: set_var, name: label, op: set, value: word}
          - {type: set_var, name: label, op: add}
          - {type: set_var, name: label, op: add}
      handled:
        on: join
        actions:
          - {type: set_var, name: label, op: set, value: word}
          - {type: set_var, name: label, op: add}
        on_failure:
          - {type: message, message: "Sorry"}
      resting:
        on: join
        enabled: false
        actions:
          - {type: message, message: "Never"}
      """;

   private static void counting() throws Exception {
      World world = new World(TRIGGERS);
      check(world.manager.history().tallies().isEmpty(), "nothing has run, so nothing is counted");
      for (int i = 0; i < 3; i++) {
         world.now.addAndGet(1000L);
         world.manager.connected(player("Player_" + i, "lobby"), null);
      }

      check(said(world, "hello").equals("3 runs, 0 failed"), "a trigger that ran three times: " + said(world, "hello"));
      check(said(world, "picky").equals("not counted"), "one that was skipped did not run: " + said(world, "picky"));
      check(said(world, "broken").equals("3 runs, 3 failed"), "a run in which two actions fail is one failed run: " + said(world, "broken"));
      check(said(world, "handled").equals("3 runs, 3 failed"), "also when on_failure deals with it: " + said(world, "handled"));
      check(said(world, "resting").equals("not counted"), "one that is off did not run");
      check(tally(world, "broken").why() != null && tally(world, "broken").why().english().startsWith("action set_var failed: "), "with the reason of the first failure: " + tally(world, "broken").why().english());

      AtomicLong clock = new AtomicLong(START);
      RunHistory history = new RunHistory(clock::get);
      for (int i = 0; i < 24_000; i++) {
         history.record("reminder", id(i), "Player_" + i, "interval", RunHistory.Outcome.RAN, null);
      }

      clock.addAndGet(1000L);
      history.record("Morning", null, null, "schedule", RunHistory.Outcome.RAN, null);
      List<RunHistory.Tally> tallies = history.tallies();
      check(history.count(entry -> true) == RunHistory.CAPACITY && tallies.get(1).runs() == 24_000L, "24,000 runs are counted, though the history keeps " + RunHistory.CAPACITY + " of them");
      check(tallies.get(0).trigger().equals("Morning") && tallies.get(0).last() == START + 1000L, "the one that ran last comes first, under its own name");
      history.record("strange", null, null, "schedule", RunHistory.Outcome.FAILED, Text.raw("it broke at once"));
      check(history.tallies().stream().anyMatch(one -> one.trigger().equals("strange") && one.runs() == 1L && one.failed() == 1L && one.last() == clock.get()), "a run that broke before its first action was a run too");
      clock.addAndGet(1000L);
      history.clear();
      check(history.tallies().isEmpty() && history.since() == START + 2000L, "emptying the history starts the counting anew");
   }

   private static void worthALook() throws Exception {
      AtomicLong clock = new AtomicLong(START);
      RunHistory history = new RunHistory(clock::get);
      Text why = Text.raw("the server is offline");
      ran(history, "vote");
      check(!looks(history, clock), "a trigger that runs well is left alone");
      fails(history, "vote", why);
      check(looks(history, clock), "one whose run failed is worth a look");
      clock.addAndGet(MINUTE);
      ran(history, "vote");
      check(looks(history, clock), "still, when the next run went well");
      clock.addAndGet(DAY);
      check(!looks(history, clock), "no longer after a day, when it has run well since");
      fails(history, "vote", why);
      clock.addAndGet(30 * DAY);
      check(looks(history, clock), "but always when its last run failed, however long ago");
      history.changed("VOTE");
      check(!looks(history, clock) && history.tallies().get(0).failed() == 2L, "until somebody changes the trigger; what it did still counts");
      fails(history, "vote", why);
      check(looks(history, clock), "and again when it fails after the change");
      history.changed("another");
      check(looks(history, clock), "a change to another trigger does not matter");

      // the same, in the check-up
      String file = "a:\n  on: join\n  actions: [{type: message, message: hi}]\nb:\n  on: join\n  actions: [{type: message, message: hi}]\nc:\n  on: join\n  enabled: false\n  actions: [{type: message, message: hi}]\n"
         + "d:\n  on: server_switch\n  to: loby\n  actions: [{type: message, message: hi}]\n";
      DraftValidator.Context context = new DraftValidator.Context(List.of(), source(file), ChainSettings.DEFAULTS, REGISTRIES);
      clock.set(START);
      RunHistory runs = new RunHistory(clock::get);
      fails(runs, "b", why);
      clock.addAndGet(HOUR);
      ran(runs, "a");
      fails(runs, "A", why);
      fails(runs, "c", why);
      fails(runs, "gone", why);
      List<CheckUp.Finding> found = CheckUp.run(context, List.of("lobby"), runs.tallies(), clock.get()).findings();
      check(found.stream().map(CheckUp.Finding::name).toList().equals(List.of("a", "b", "d")), "the check-up lists what failed first, the latest at the top, then what cannot work: " + found.stream().map(CheckUp.Finding::name).toList());
      CheckUp.Finding first = found.get(0);
      check(first.level() == CheckUp.Level.FAULT && first.at() == START + HOUR && first.file().equals("triggers/test.yml") && first.text().english().matches("1 of 1 run failed\\. The last one \\((\\d\\d-\\d\\d )?\\d\\d:\\d\\d\\): the server is offline"),
         "with how often, when and why: " + first.text().english());
      check(found.get(2).at() == 0L, "what cannot work has no time");
      check(CheckUp.run(context, List.of("lobby"), runs.tallies(), clock.get() + 2 * DAY).findings().get(0).text().english().matches(".*\\(\\d\\d-\\d\\d \\d\\d:\\d\\d\\).*"), "on another day the date stands with the time");
   }

   private static void changed() throws Exception {
      Map<String, String> before = Map.of("t:hello", "1", "t:bye", "2", "c:hello", "3", "t:gone", "4");
      Map<String, String> after = Map.of("t:hello", "1", "t:bye", "other", "c:hello", "other", "t:new", "5");
      check(new TreeSet<>(LoadReport.Change.triggers(before, after)).equals(new TreeSet<>(List.of("bye", "new"))), "a load tells which triggers are new or say something else " + LoadReport.Change.triggers(before, after));
      check(LoadReport.Change.triggers(after, after).isEmpty(), "a reload that changes nothing leaves everything as it was");
      String manager = Files.readString(Path.of("src/main/java/com/bachcter/velocityconduit/CommandsManager.java"), StandardCharsets.UTF_8);
      check(manager.contains("LoadReport.Change.triggers(this.lastSignatures, now).forEach(triggerManager.history()::changed)") && manager.contains("this.loads++"), "and every load that is applied tells the history");
   }

   // ---------------------------------------------------------------- the clock

   private static void next() throws Exception {
      TriggerSchedule evening = new TriggerSchedule(List.of(LocalTime.of(9, 0), LocalTime.of(18, 30)), Set.of(), ZoneId.of("Asia/Ho_Chi_Minh"));
      check(at(evening, "2026-12-25T10:15+07:00").equals("2026-12-25T18:30+07:00"), "the next of its times");
      check(at(evening, "2026-12-25T18:29:59+07:00").equals("2026-12-25T18:30+07:00") && at(evening, "2026-12-25T18:30+07:00").equals("2026-12-26T09:00+07:00") && at(evening, "2026-12-25T18:30:59+07:00").equals("2026-12-26T09:00+07:00"),
         "the minute it runs in is over, the next one counts");
      check(at(evening, "2026-12-25T01:00Z").equals("2026-12-25T09:00+07:00"), "wherever the question comes from, the time is that of its own time zone");
      TriggerSchedule monday = new TriggerSchedule(List.of(LocalTime.of(8, 0)), Set.of(DayOfWeek.MONDAY), ZoneId.of("UTC"));
      check(at(monday, "2026-12-28T08:00Z").equals("2027-01-04T08:00Z"), "a week later, on the only day it has");

      // any schedule, any zone: the same as looking at every minute
      List<ZoneId> zones = Stream.of("UTC", "Asia/Ho_Chi_Minh", "Europe/Berlin", "America/New_York", "Australia/Lord_Howe", "America/Santiago", "Asia/Kathmandu", "Africa/Casablanca").map(ZoneId::of).toList();
      Random random = new Random(40);
      int wrong = 0;
      String example = "";
      for (int round = 0; round < 400; round++) {
         ZoneId zone = zones.get(random.nextInt(zones.size()));
         Set<LocalTime> times = new TreeSet<>();
         for (int i = random.nextInt(3); i >= 0; i--) times.add(LocalTime.of(random.nextInt(random.nextBoolean() ? 4 : 24), random.nextInt(60)));
         Set<DayOfWeek> days = new HashSet<>();
         if (random.nextBoolean()) for (int i = random.nextInt(3); i >= 0; i--) days.add(DayOfWeek.of(1 + random.nextInt(7)));
         TriggerSchedule schedule = new TriggerSchedule(List.copyOf(times), days, zone);
         // half of them within three days of a change of the clock
         long moment = START + random.nextInt(365 * 24 * 60) * MINUTE + random.nextInt(60_000);
         java.time.zone.ZoneOffsetTransition change = zone.getRules().nextTransition(Instant.ofEpochMilli(moment));
         if (change != null && random.nextBoolean()) moment = change.toEpochSecond() * 1000L - random.nextInt(3 * 24 * 60) * MINUTE;
         ZonedDateTime told = schedule.next(Instant.ofEpochMilli(moment).atZone(ZoneId.of("UTC")));
         ZonedDateTime found = null;
         for (long minute = Math.floorDiv(moment, MINUTE) + 1; found == null && minute < Math.floorDiv(moment, MINUTE) + 15 * 24 * 60; minute++) {
            ZonedDateTime local = Instant.ofEpochMilli(minute * MINUTE).atZone(zone);
            if (schedule.matches(local)) found = local;
         }

         if (told == null ? found != null : found == null || !told.toInstant().equals(found.toInstant())) {
            wrong++;
            example = schedule + " at " + Instant.ofEpochMilli(moment) + ": told " + told + ", found " + found;
         }
      }

      check(wrong == 0, "400 schedules in eight time zones agree with looking at every minute " + example);

      World world = new World("""
         tip: {on: interval, every: 10m, actions: [{type: message, message: tip}]}
         quick: {on: interval, every: 30s, scope: proxy, actions: [{type: broadcast, message: quick}]}
         off: {on: interval, every: 5s, enabled: false, actions: [{type: message, message: off}]}
         tomorrow: {on: schedule, at: "07:00", timezone: UTC, actions: [{type: broadcast, message: morning}]}
         soon: {on: schedule, at: ["23:00", "09:30"], timezone: UTC, actions: [{type: broadcast, message: soon}]}
         hello: {on: join, actions: [{type: message, message: hello}]}
         """);
      List<String> upcoming = world.manager.upcoming(START).stream().map(one -> one.trigger() + " " + (one.at() == 0L ? "every " + one.every() / 1000 + " s" + one.zone() : "in " + (one.at() - START) / MINUTE + " min " + one.zone() + one.every())).toList();
      check(upcoming.equals(List.of("soon in 90 min UTC0", "tomorrow in 1380 min UTC0", "quick every 30 s", "tip every 600 s")), "schedules by when they run, then intervals, the shortest first; not what is off or waits for a player: " + upcoming);
   }

   /** The real clock of the triggers, minute by minute over the days around a change; it has to run what was told, when it was told. */
   private static void summerTime() throws Exception {
      for (String zone : List.of("Europe/Berlin", "America/New_York", "Australia/Lord_Howe", "America/Santiago")) {
         ZoneId id = ZoneId.of(zone);
         Instant from = Instant.ofEpochMilli(START);
         for (int change = 0; change < 2; change++) {
            java.time.zone.ZoneOffsetTransition transition = id.getRules().nextTransition(from);
            from = transition.getInstant();
            // times just before, inside and just after the hour that is skipped or comes twice
            LocalTime hour = (transition.isGap() ? transition.getDateTimeBefore() : transition.getDateTimeAfter()).toLocalTime();
            String times = Stream.of(-30L, 0L, 15L, 45L, 90L).map(minutes -> '"' + hour.plusMinutes(minutes).toString() + '"').toList().toString();
            World world = new World("night: {on: schedule, at: " + times + ", timezone: " + zone + ", actions: [{type: broadcast, message: night}]}\n");
            long now = from.toEpochMilli() - 26 * HOUR, end = from.toEpochMilli() + 26 * HOUR;
            world.now.set(now);
            world.manager.tick(List.of(), now);
            List<String> wrong = new ArrayList<>();
            int runs = 0;
            long told = world.manager.upcoming(now).get(0).at();
            for (now += MINUTE; now < end; now += MINUTE) {
               world.now.set(now);
               world.manager.tick(List.of(), now);
               int before = runs;
               runs = (int) world.manager.history().tallies().stream().mapToLong(RunHistory.Tally::runs).sum();
               if (runs > before != (now == told)) wrong.add(Instant.ofEpochMilli(now).atZone(id).toLocalDateTime() + (runs > before ? " ran" : " was told"));
               if (now >= told) told = world.manager.upcoming(now).get(0).at();
            }

            check(wrong.isEmpty() && runs >= 8, zone + ", " + transition.getDateTimeBefore() + (transition.isGap() ? ", an hour is skipped" : ", an hour comes twice") + ": all " + runs + " runs came when they were told " + wrong);
         }
      }
   }

   // ---------------------------------------------------------------- the routes

   private static void page() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         JsonObject page = web.get("/api/overview");
         check(page.get("now").getAsLong() == web.now.get() && page.get("started").getAsLong() == START - DAY, "it says when it was made, and since when the plugin runs");
         check(page.get("version").getAsString().equals(com.bachcter.velocityconduit.VelocityConduit.VERSION) && page.getAsJsonObject("proxy").toString().equals("{\"name\":\"Velocity\",\"version\":\"3.5.1\"}"), "the version and the proxy " + page.get("proxy"));
         check(page.get("players").getAsInt() == 7 && page.get("servers").toString().equals("[{\"name\":\"lobby\",\"players\":5},{\"name\":\"survival\",\"players\":0}]"), "who is where, also on an empty server " + page.get("servers"));
         check(page.get("commands").toString().equals("{\"on\":3,\"off\":1}") && page.get("triggers").toString().equals("{\"on\":2,\"off\":4}"), "how many are on and off");
         check(web.runs(page).equals("since 0, 5 runs, 2 failed, [vote 2/1, hello 2/0], look at [vote]"), "what ran, the last one first; what is gone is in the sum only: " + web.runs(page));
         check(page.get("next").toString().equals("[{\"name\":\"evening\",\"at\":" + (START + HOUR) + ",\"zone\":\"Europe/Berlin\",\"every\":0},{\"name\":\"tip\",\"at\":0,\"zone\":\"\",\"every\":600000}]"), "what the clock starts next " + page.get("next"));
         JsonObject finding = page.getAsJsonArray("findings").get(0).getAsJsonObject();
         check(page.getAsJsonArray("findings").size() == 2 && finding.get("name").getAsString().equals("vote") && finding.get("kind").getAsString().equals("triggers") && finding.get("level").getAsString().equals("fault")
            && finding.get("file").getAsString().equals("triggers/network.yml") && finding.get("at").getAsLong() == START, "what needs attention: what failed, then what cannot work " + finding);
         JsonObject text = finding.getAsJsonObject("text");
         check(text.get("key").getAsString().equals("diag.checkUp.runsFailed") && text.getAsJsonObject("params").getAsJsonObject("why").get("key").getAsString().equals("raw"), "as a text the page can say in its own language " + text);
         check(web.send("GET", "/api/checkup").statusCode() == 404, "the old address of the check-up is gone");
         check(web.send("POST", "/api/overview").statusCode() >= 400 && web.send("POST", "/api/overview/live").statusCode() >= 400, "it can only be read");
      }

      try (Web alone = new Web(Set.of(EditorPermission.BROWSE), null, 0, List.of())) {
         JsonObject page = alone.get("/api/overview");
         check(page.get("players").getAsInt() == 0 && page.getAsJsonArray("servers").isEmpty() && page.getAsJsonArray("next").isEmpty() && page.getAsJsonArray("findings").isEmpty(), "without a proxy behind it, it is empty and not an error");
      }
   }

   private static void numbers() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         web.now.addAndGet(1000L);
         JsonObject page = web.get("/api/overview");
         web.now.addAndGet(5000L);
         JsonObject quiet = web.live(page);
         check(!quiet.has("findings") && !quiet.has("started") && web.runs(quiet).equals("since 0, 5 runs, 2 failed, [], look at [vote]") && quiet.getAsJsonArray("next").isEmpty(), "nothing happened: the sums, and no list " + quiet);
         check(quiet.get("state").equals(page.get("state")) && quiet.getAsJsonArray("servers").size() == 2, "the servers are always there");

         ran(web.history, "hello");
         web.lobby.set(6);
         JsonObject one = web.live(quiet);
         check(web.runs(one).equals("since 0, 6 runs, 2 failed, [hello 3/0], look at [vote]") && one.getAsJsonArray("servers").get(0).getAsJsonObject().get("players").getAsInt() == 6, "one trigger ran and somebody came: exactly that " + web.runs(one));
         check(web.runs(web.live(quiet)).contains("[hello 3/0]"), "an answer that got lost can be asked for again");
         web.now.addAndGet(5000L);
         fails(web.history, "hello", Text.raw("no"));
         check(web.runs(web.live(one)).equals("since 0, 6 runs, 3 failed, [hello 3/1], look at [hello, vote]"), "a failure is told at once " + web.runs(web.live(one)));

         for (int i = 0; i < 12; i++) { // an hour, with somebody there
            web.now.set(START + (i + 1) * 5 * MINUTE);
            web.get("/api/overview");
         }

         JsonObject later = web.live(one);
         check(later.has("findings") && !later.get("state").equals(one.get("state")), "M44d: with the next hour some runs are too old, so everything is sent again");
         JsonArray next = web.get("/api/overview/live?state=" + later.get("state").getAsString() + "&since=" + (START + HOUR - 1000L)).getAsJsonArray("next");
         check(next.size() == 1 && next.get(0).getAsJsonObject().get("at").getAsLong() == START + HOUR + DAY, "a schedule that ran has a new time, the interval needs none " + next);

         web.loads.incrementAndGet();
         JsonObject loaded = web.live(later);
         check(loaded.has("findings") && loaded.has("started") && !loaded.get("state").equals(later.get("state")) && web.runs(loaded).contains("vote 2/1"), "after a load everything is sent again");
         check(!web.live(loaded).has("findings"), "once");
         web.more.add("creative");
         JsonObject wider = web.live(loaded);
         check(wider.has("findings") && wider.getAsJsonArray("servers").size() == 3 && !web.live(wider).has("findings"), "the same when a server is added");
         web.history.clear();
         JsonObject empty = web.live(wider);
         check(empty.has("findings") && web.runs(empty).startsWith("since 3600000, 0 runs, 0 failed, []"), "and when somebody empties the history " + web.runs(empty));

         for (String query : List.of("", "?since=" + web.now.get(), "?state=x&since=1", "?state=%00")) {
            check(web.get("/api/overview/live" + query).has("findings"), "without the right state it is the whole page: '" + query + "'");
         }

         ran(web.history, "hello");
         String state = web.get("/api/overview").get("state").getAsString();
         for (String since : List.of("", "&since=", "&since=soon", "&since=-5", "&since=99999999999999999999", "&since=" + (web.now.get() + DAY), "&since=1&since=x")) {
            JsonObject answer = web.get("/api/overview/live?state=" + state + since);
            check(!answer.has("findings") && web.runs(answer).contains("hello 1/0"), "an impossible moment means everything so far: '" + since + "'");
         }
      }
   }

   private static void spans() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         web.now.set(START + 3 * DAY);
         ran(web.history, "hello");
         web.now.set(START + 12 * DAY);
         web.signIn();
         ran(web.history, "vote");
         check(web.runs(web.get("/api/overview")).contains("1 runs, 0 failed, [vote 1/0]"), "24 hours, when nobody says how long: " + web.runs(web.get("/api/overview")));
         String month = web.runs(web.get("/api/overview?span=30d"));
         check(web.runs(web.get("/api/overview?span=7d")).startsWith("since " + 5 * DAY + ", 1 runs") && month.startsWith("since 0, 7 runs, 2 failed, [vote 3/1, hello 3/0]"), "7 days and 30 days, which go back to the beginning: " + month);
         JsonObject page = web.get("/api/overview?span=30d");
         check(page.getAsJsonObject("runs").get("span").getAsString().equals("30d") && web.live(page).has("findings") && !web.get(web.livePath(page) + "&span=30d").has("findings"), "another time is another page; with its own it stays at the numbers");
      }
   }

   private static void used() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         web.book.onCommand(web.history.counts()::used);
         works(web, LoadBook.Kind.COMMAND, "shop buy", 10L);
         works(web, LoadBook.Kind.COMMAND, "shop buy", 10L);
         web.now.addAndGet(5_000L);
         works(web, LoadBook.Kind.COMMAND, "gone", 10L);
         works(web, LoadBook.Kind.TRIGGER, "hello", 10L);
         JsonObject page = web.get("/api/overview");
         check(page.get("used").toString().equals("[{\"name\":\"gone\",\"runs\":1,\"last\":" + (START + 5_000L) + ",\"open\":null},{\"name\":\"shop buy\",\"runs\":2,\"last\":" + START + ",\"open\":\"shop\"}]")
            && web.runs(page).startsWith("since 0, 5 runs"), "the commands that were used, apart from the runs of the triggers: " + page.get("used"));
         web.now.addAndGet(5_000L);
         works(web, LoadBook.Kind.COMMAND, "shop buy", 10L);
         JsonArray lately = web.live(page).getAsJsonArray("used");
         check(lately.toString().contains("\"shop buy\",\"runs\":3") && web.live(web.live(page)).getAsJsonArray("used").size() == 1, "and while the page is open only what was used since " + lately);
      }
   }

   private static void recent() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         for (int i = 0; i < 120; i++) web.history.record("hello", id(i), "Player_" + i, "join", i % 4 == 0 ? RunHistory.Outcome.SKIPPED : RunHistory.Outcome.RAN, i % 4 == 0 ? Text.raw("no") : null);
         JsonObject all = web.get("/api/history?trigger=hello");
         check(all.getAsJsonArray("entries").size() == 50 && all.get("total").getAsInt() == 121 && all.get("counts").toString().equals("{\"ran\":92,\"failed\":0,\"skipped\":30,\"stopped\":0}"), "50 lines, how many there are, and how often each outcome came " + all.get("counts"));
         JsonObject skipped = web.get("/api/history?trigger=hello&outcome=skipped&limit=20");
         check(skipped.getAsJsonArray("entries").size() == 20 && skipped.get("total").getAsInt() == 30 && skipped.get("counts").equals(all.get("counts")), "only one outcome, as many as are wanted, and the same counts");
         check(web.get("/api/history?trigger=hello&limit=99999").getAsJsonArray("entries").size() == 121 && web.get("/api/history?trigger=hello&limit=0").getAsJsonArray("entries").size() == 1 && web.get("/api/history?trigger=hello&limit=x").getAsJsonArray("entries").size() == 50, "a limit that is none");
         web.now.set(START + 2 * DAY);
         web.signIn();
         ran(web.history, "hello");
         JsonObject day = web.get("/api/history?trigger=hello&span=24h"), week = web.get("/api/history?trigger=hello&span=7d");
         check(day.get("total").getAsInt() == 1 && day.getAsJsonObject("counts").get("ran").getAsInt() == 1 && week.get("total").getAsInt() == 121 && week.getAsJsonObject("counts").get("ran").getAsInt() == 93, "and only those of a time: " + day.get("counts") + " " + week.get("counts"));
         JsonObject one = web.get("/api/history?player=Player_5&span=7d");
         check(one.get("total").getAsInt() == 1 && one.getAsJsonArray("entries").get(0).getAsJsonObject().get("trigger").getAsString().equals("hello") && one.getAsJsonObject("counts").get("ran").getAsInt() == 1 && !one.toString().contains(id(5).toString()), "of one player in the same way, without the id");
         check(web.send("GET", "/api/history").statusCode() == 400 && web.send("GET", "/api/history?player=" + "x".repeat(65)).statusCode() == 400, "a question without a name is refused");
      }
   }

   private static void links() throws Exception {
      String network = """
         first: {on: [join, chain], then: [second, Third], actions: [{type: message, message: hi}, {type: run_random, triggers: [second, gone]}]}
         second: {on: chain, enabled: false, actions: [{type: if, if: [{online: true}], actions: [{type: run_trigger, trigger: first}]}], on_failure: [{type: run-trigger, trigger: third}]}
         third: {on: chain, actions: [{type: message, message: third}]}
         """;
      try (Web web = new Web(Set.of(EditorPermission.BROWSE), network, 0, List.of())) {
         JsonObject links = web.get("/api/links");
         check(links.get("commands").toString().equals("[]") && links.getAsJsonArray("triggers").size() == 3, "every trigger, and no command that starts none");
         check(links.getAsJsonArray("triggers").get(0).toString().equals("{\"name\":\"first\",\"file\":\"triggers/network.yml\",\"enabled\":true,\"events\":[\"join\",\"chain\"],\"out\":[{\"name\":\"second\",\"relation\":\"run_random\",\"action\":2},"
            + "{\"name\":\"gone\",\"relation\":\"run_random\",\"action\":2},{\"name\":\"second\",\"relation\":\"then\"},{\"name\":\"Third\",\"relation\":\"then\"}]}"), "what it starts, as it is written, its actions first: " + links.getAsJsonArray("triggers").get(0));
         check(links.getAsJsonArray("triggers").get(1).toString().endsWith("\"enabled\":false,\"events\":[\"chain\"],\"out\":[{\"name\":\"first\",\"relation\":\"run_trigger\",\"action\":1},{\"name\":\"third\",\"relation\":\"run_trigger\",\"action\":1,\"slot\":\"on_failure\"}]}"),
            "also from inside a branch and from its other lists: " + links.getAsJsonArray("triggers").get(1));
         check(web.send("POST", "/api/links").statusCode() >= 400, "it can only be read");
      }

      StringBuilder many = new StringBuilder();
      for (int i = 0; i < 1_000; i++) many.append("network-trigger-").append(i).append(": {on: [chain], then: [network-trigger-").append((i + 1) % 1_000).append("], actions: [{type: run_trigger, trigger: network-trigger-").append(i * 7 % 1_000).append("}]}\n");
      try (Web web = new Web(Set.of(EditorPermission.BROWSE), many.toString(), 0, List.of())) {
         String body = web.send("GET", "/api/links").body();
         double took = median(web, "/api/links", 9);
         // about 15 ms here
         check(json(web.send("GET", "/api/links")).getAsJsonArray("triggers").size() == 1_000 && body.length() < 400_000 && took < 1000, String.format(java.util.Locale.ROOT, "1,000 triggers in one answer: %d kB in %.1f ms", body.length() / 1000, took));
      }

      try (Web web = new Web(Set.of())) {
         check(web.send("GET", "/api/links").statusCode() == 403 && web.send("GET", "/api/history?trigger=hello").statusCode() == 403, "not without the permission to look");
      }
   }

   /** M43b: a definition starts, and the plugin is busy with it for so many microseconds. */
   private static LoadBook.Entry works(Web web, LoadBook.Kind kind, String name, long micros) {
      LoadBook.Entry entry = web.book.of(kind, name);
      if (kind != LoadBook.Kind.LOOK) entry.ran();
      long began = entry.begin();
      web.nanos.addAndGet(micros * 1000L);
      entry.end(began);
      return entry;
   }

   private static void load() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         JsonObject none = web.get("/api/overview").getAsJsonObject("load");
         check(none.getAsJsonArray("rows").size() == 0 && none.get("look").isJsonNull() && none.getAsJsonObject("rest").get("count").getAsInt() == 0, "nothing ran, nothing to show");
         web.now.addAndGet(500_000L);
         works(web, LoadBook.Kind.TRIGGER, "hello", 2_000L);
         works(web, LoadBook.Kind.TRIGGER, "hello", 1_000L).waits();
         works(web, LoadBook.Kind.COMMAND, "shop buy", 5_000L);
         works(web, LoadBook.Kind.TRIGGER, "deleted", 10L).slowed();
         works(web, LoadBook.Kind.LOOK, "", 700L);
         JsonObject load = web.get("/api/overview").getAsJsonObject("load");
         check(load.get("covered").getAsLong() == 500_000L && load.get("busy").getAsLong() == 8_710L && load.get("waiting").getAsInt() == 1 && load.get("behind").getAsInt() == 0, "the time, the work and what waits " + load);
         check(load.getAsJsonArray("rows").toString().equals("[{\"runs\":1,\"busy\":5000,\"longest\":5000,\"kind\":\"commands\",\"name\":\"shop buy\",\"open\":\"shop\",\"waiting\":0,\"slowed\":0},"
            + "{\"runs\":2,\"busy\":3000,\"longest\":2000,\"kind\":\"triggers\",\"name\":\"hello\",\"open\":\"hello\",\"waiting\":1,\"slowed\":0},"
            + "{\"runs\":1,\"busy\":10,\"longest\":10,\"kind\":\"triggers\",\"name\":\"deleted\",\"open\":null,\"waiting\":0,\"slowed\":1}]"), "each with its own, a subcommand opens its command, what is gone opens nothing " + load.get("rows"));
         check(load.getAsJsonObject("look").get("busy").getAsLong() == 700L, "the look at all players apart");
         web.behind = 12;
         load = web.live(web.get("/api/overview")).getAsJsonObject("load");
         check(load.get("behind").getAsInt() == 12 && load.get("slow").getAsInt() == 3 && load.getAsJsonArray("rows").size() == 3, "what stands in line is told while the page is open");
      }
   }

   private static void permission() throws Exception {
      try (Web web = new Web(Set.of())) {
         check(web.send("GET", "/api/overview").statusCode() == 403 && web.send("GET", "/api/overview/live").statusCode() == 403, "whoever may not look into Weditor gets nothing");
         web.cookie = null;
         check(web.send("GET", "/api/overview").statusCode() == 401 && web.send("GET", "/api/overview/live").statusCode() == 401, "nor does anybody without a session");
      }
   }

   private static void leftOpen() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         JsonObject page = web.get("/api/overview");
         long idle = web.server.idleMillisRemaining();
         for (int i = 0; i < 24; i++) {
            web.now.addAndGet(10_000L);
            page = web.live(page);
         }

         check(web.server.idleMillisRemaining() == idle - 240_000L, "four minutes of numbers do not keep Weditor open (" + idle / 1000 + " s before, " + web.server.idleMillisRemaining() / 1000 + " s after)");
         web.loads.incrementAndGet();
         check(web.live(page).has("findings") && web.server.idleMillisRemaining() == idle - 240_000L, "nor does the whole page, when the page asked by itself");
         web.get("/api/overview");
         check(web.server.idleMillisRemaining() == idle, "somebody who opens it does");
         int asked = 0;
         while (asked < 200 && web.send("GET", "/api/overview/live?since=" + web.now.get()).statusCode() == 200) {
            web.now.addAndGet(5000L);
            asked++;
         }

         check(asked * 5L == Web.SESSION_MILLIS / 1000L, "and the session ends when its time is over, though the page asked every five seconds (after " + asked * 5 + " s)");
      }
   }

   private static void busy() throws Exception {
      StringBuilder triggers = new StringBuilder();
      for (int i = 0; i < 100; i++) {
         String on = i % 10 == 0 ? "schedule, at: \"" + String.format("%02d", i % 24) + ":30\"" : i % 10 == 1 ? "interval, every: " + (i + 5) + "m" : "server_switch, to: [survival-hardcore-1, survival-hardcore-2]";
         triggers.append("network-trigger-").append(i).append(": {on: ").append(on).append(", actions: [{type: broadcast, message: 'Number ").append(i).append("'}]}\n");
      }

      List<LiveFacts.ServerPlayers> servers = IntStream.range(0, 40).mapToObj(i -> new LiveFacts.ServerPlayers("survival-hardcore-" + i, 25)).toList();
      try (Web web = new Web(Set.of(EditorPermission.BROWSE), triggers.toString(), 1000, servers)) {
         for (int run = 0; run < 20_000; run++) {
            web.history.record("network-trigger-" + run % 100, id(run % 1000), "Player_" + run % 1000, "server_switch", RunHistory.Outcome.RAN, null);
         }

         for (int at = 0; at < 100; at++) works(web, LoadBook.Kind.TRIGGER, "network-trigger-" + at, 1_000_000L - at);
         web.book.of(LoadBook.Kind.TRIGGER, "network-trigger-99").slowed();
         web.now.addAndGet(1000L);
         HttpResponse<String> whole = web.send("GET", "/api/overview");
         JsonObject page = json(whole);
         check(page.getAsJsonObject("runs").getAsJsonArray("triggers").size() == 100 && page.get("servers").getAsJsonArray().size() == 40 && page.getAsJsonArray("next").size() == 20, "1,000 players, 40 servers, 100 triggers, 20,000 runs");
         JsonObject load = page.getAsJsonObject("load"), rest = load.getAsJsonObject("rest");
         check(load.getAsJsonArray("rows").size() == 26 && rest.get("count").getAsInt() == 74 && rest.get("runs").getAsInt() == 74, "the 25 that were the most work, the one that was slowed down, and the other 74 as one");
         check(whole.body().length() < 28_000, "the whole page is " + whole.body().length() / 1000 + " kB");
         web.now.addAndGet(5000L);
         for (int run = 0; run < 10; run++) ran(web.history, "network-trigger-" + run);
         HttpResponse<String> live = web.send("GET", web.livePath(page));
         check(json(live).getAsJsonObject("runs").getAsJsonArray("triggers").size() == 10 && live.body().length() < 8_000, "the numbers after five seconds are " + live.body().length() + " bytes");
         double all = median(web, "/api/overview", 15), few = median(web, web.livePath(page), 60);
         // on this machine about 20 ms and 1 ms; the limits only catch something that grows with the players
         check(all < 1000 && few < 200, String.format(java.util.Locale.ROOT, "answered in %.1f ms and %.1f ms (median)", all, few));
      }
   }

   private static double median(Web web, String path, int times) throws Exception {
      double[] took = new double[times];
      for (int i = 0; i < times; i++) {
         long before = System.nanoTime();
         web.send("GET", path);
         took[i] = (System.nanoTime() - before) / 1e6;
      }

      java.util.Arrays.sort(took);
      return took[times / 2];
   }

   // ---------------------------------------------------------------- helpers

   /** Weditor's server with a clock of its own, a small network behind it and one person signed in. */
   private static final class Web implements AutoCloseable {
      static final long SESSION_MILLIS = 600_000L;
      static final String NETWORK = """
         hello: {on: join, actions: [{type: message, message: hello}]}
         vote: {on: join, actions: [{type: message, message: vote}]}
         evening: {on: schedule, at: "10:00", timezone: Europe/Berlin, actions: [{type: broadcast, message: evening}]}
         tip: {on: interval, every: 10m, conditions: [{server: loby}], actions: [{type: message, message: tip}]}
         """;
      final AtomicLong now = new AtomicLong(START);
      final AtomicInteger loads = new AtomicInteger(1);
      final AtomicInteger lobby = new AtomicInteger(5);
      final List<String> more = new ArrayList<>();
      final RunHistory history = new RunHistory(this.now::get);
      final AtomicLong nanos = new AtomicLong();
      final LoadBook book = new LoadBook(this.now::get, this.nanos::get);
      int behind;
      final WebServer server;
      final HttpClient client = HttpClient.newHttpClient();
      String cookie;
      private WebSessions sessions;
      private UUID person;

      Web(Set<String> permissions) throws Exception {
         this(permissions, NETWORK, 7, null);
      }

      /** @param network the triggers; null for a server that nobody told anything about its proxy */
      Web(Set<String> permissions, String network, int players, List<LiveFacts.ServerPlayers> servers) throws Exception {
         Path folder = Files.createTempDirectory(directory, "web");
         DraftValidator.Context context = new DraftValidator.Context(List.of(), network == null ? List.of() : source("network", network), ChainSettings.DEFAULTS, REGISTRIES);
         EditorService service = new EditorService(folder, () -> context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         EditorBrowser browser = new EditorBrowser(service, () -> new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources()));
         WebSessions sessions = new WebSessions(SESSION_MILLIS, 300_000L, this.now::get);
         UUID person = UUID.randomUUID();
         EditorActor actor = new EditorActor() {
            @Override
            public UUID id() {
               return person;
            }

            @Override
            public boolean hasPermission(String node) {
               return permissions.contains(node);
            }
         };
         WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", SESSION_MILLIS, 300_000L, 900_000L);
         this.server = new WebServer(browser, sessions, id -> actor, () -> config, message -> { }, message -> { }, this.now::get);
         if (network != null) {
            World world = new World(network);
            this.server.setRunHistory(this.history, () -> world.manager.current().all());
            this.server.setProxyVersion("Velocity", "3.5.1");
            this.server.setLiveFacts(new Network(players, servers, this.lobby, this.more));
            this.server.setOverview(new OverviewFacts() {
               @Override
               public long started() {
                  return START - DAY;
               }

               @Override
               public int loads() {
                  return Web.this.loads.get();
               }

               @Override
               public Count commands() {
                  return new Count(3, 1);
               }

               @Override
               public Count triggers() {
                  return new Count(2, 4);
               }

               @Override
               public List<TriggerManager.Upcoming> upcoming(long moment) {
                  return world.manager.upcoming(moment);
               }

               @Override
               public boolean hasCommand(String name) {
                  return name.equals("shop");
               }

               @Override
               public LoadNow load() {
                  return LoadNow.of(Web.this.book, new Later.Load(Web.this.behind, 9, 3), (kind, name) -> !name.equals("deleted"));
               }
            });
            if (servers == null) {
               ran(this.history, "deleted");
               fails(this.history, "deleted", Text.raw("no"));
               ran(this.history, "vote");
               fails(this.history, "vote", Text.raw("the server is offline"));
               ran(this.history, "vote");
               ran(this.history, "hello");
               ran(this.history, "hello");
            }
         }

         if (!this.server.start()) throw new IllegalStateException("the web server did not start");
         this.sessions = sessions;
         this.person = person;
         this.signIn();
      }

      /** Also after so much time that the last session is over. */
      void signIn() throws Exception {
         HttpRequest redeem = HttpRequest.newBuilder(this.uri("/api/session/redeem")).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + this.sessions.startPairing(this.person) + "\"}")).build();
         this.cookie = this.client.send(redeem, HttpResponse.BodyHandlers.ofString()).headers().firstValue("set-cookie").orElse("").split(";")[0];
      }

      private URI uri(String path) {
         return URI.create("http://127.0.0.1:" + this.server.port() + path);
      }

      HttpResponse<String> send(String method, String path) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(this.uri(path)).method(method, HttpRequest.BodyPublishers.noBody());
         if (this.cookie != null) request.header("Cookie", this.cookie);
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      JsonObject get(String path) throws Exception {
         HttpResponse<String> answer = this.send("GET", path);
         if (answer.statusCode() != 200) throw new IllegalStateException(path + " " + answer.statusCode() + " " + answer.body());
         return json(answer);
      }

      String livePath(JsonObject last) {
         return "/api/overview/live?since=" + last.get("now").getAsLong() + "&state=" + last.get("state").getAsString();
      }

      JsonObject live(JsonObject last) throws Exception {
         return this.get(this.livePath(last));
      }

      /** The runs in one line, the times as distances from the start. */
      String runs(JsonObject answer) {
         JsonObject runs = answer.getAsJsonObject("runs");
         List<String> rows = new ArrayList<>(), look = new ArrayList<>();
         for (JsonElement row : runs.getAsJsonArray("triggers")) {
            JsonObject one = row.getAsJsonObject();
            rows.add(one.get("name").getAsString() + " " + one.get("runs").getAsLong() + "/" + one.get("failed").getAsLong());
         }

         JsonArray names = runs.getAsJsonArray("needsLook");
         names.forEach(name -> look.add(name.getAsString()));
         look.sort(null);
         rows.sort(Comparator.comparing((String row) -> row.startsWith("vote") ? 0 : 1)); // the two ran in the same millisecond
         return "since " + (runs.get("since").getAsLong() - START) + ", " + runs.get("total").getAsLong() + " runs, " + runs.get("failed").getAsLong() + " failed, " + rows + ", look at " + look;
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private record Network(int onlinePlayers, List<ServerPlayers> fixed, AtomicInteger lobby, List<String> more) implements LiveFacts {
      @Override
      public List<String> servers() {
         return this.playersByServer().stream().map(ServerPlayers::name).toList();
      }

      @Override
      public List<ServerPlayers> playersByServer() {
         if (this.fixed != null) return this.fixed;
         return Stream.concat(this.more.stream().map(name -> new ServerPlayers(name, 0)), Stream.of(new ServerPlayers("lobby", this.lobby.get()), new ServerPlayers("survival", 0))).toList();
      }

      @Override
      public List<String> players() {
         return List.of();
      }

      @Override
      public Optional<OnlinePlayer> player(String name) {
         return Optional.empty();
      }
   }

   /** The real trigger runtime, with a clock that is moved by hand. */
   private static final class World {
      final AtomicLong now = new AtomicLong(START);
      final TriggerManager manager;

      World(String triggers) throws Exception {
         ActionSequence.Scheduler at = (delay, task) -> task.run();
         JsonStateStore store = JsonStateStore.open(Files.createTempDirectory(directory, "world").resolve("state.json"), (delay, task) -> { }, (message, error) -> { });
         com.bachcter.velocityconduit.state.PlayerVars.install(store);
         this.manager = new TriggerManager(store, (message, error) -> { }, at, this.now::get, REGISTRIES);
         Problems problems = new Problems();
         TriggerSet set = TriggerFactory.parse(source(triggers), problems, ChainSettings.DEFAULTS);
         if (problems.hasErrors()) throw new IllegalStateException(problems.entries().toString());
         this.manager.apply(set, ChainSettings.DEFAULTS);
      }
   }

   private static List<ConfigManager.Source> source(String definitions) throws Exception {
      return source("test", definitions);
   }

   private static List<ConfigManager.Source> source(String file, String definitions) throws Exception {
      YamlDocument document = DraftDocuments.load("triggers:\n" + definitions.indent(2));
      return List.of(new ConfigManager.Source("triggers/" + file + ".yml", document.getSection("triggers")));
   }

   private static Player player(String name, String server) {
      UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
      ServerConnection on = (ServerConnection) Proxy.newProxyInstance(M40OverviewCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class},
         (proxy, method, args) -> method.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
      return (Player) Proxy.newProxyInstance(M40OverviewCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> switch (method.getName()) {
         case "getUniqueId" -> id;
         case "getUsername", "toString" -> name;
         case "isActive" -> true;
         case "getCurrentServer" -> Optional.of(on);
         case "hashCode" -> id.hashCode();
         case "equals" -> proxy == args[0];
         default -> method.getReturnType() == boolean.class ? (Object) false : method.getReturnType() == Optional.class ? Optional.empty()
            : method.getReturnType() == int.class ? (Object) 0 : method.getReturnType() == long.class ? (Object) 0L : null;
      });
   }

   private static UUID id(int number) {
      return new UUID(40L, number);
   }

   private static void ran(RunHistory history, String trigger) {
      history.record(trigger, null, null, "join", RunHistory.Outcome.RAN, null);
   }

   private static void fails(RunHistory history, String trigger, Text why) {
      history.record(trigger, null, null, "join", RunHistory.Outcome.FAILED, why);
   }

   private static boolean looks(RunHistory history, AtomicLong clock) {
      return history.tallies().stream().anyMatch(one -> one.needsLook(clock.get()));
   }

   private static RunHistory.Tally tally(World world, String trigger) {
      return world.manager.history().tallies().stream().filter(one -> one.trigger().equals(trigger)).findFirst().orElse(null);
   }

   private static String said(World world, String trigger) {
      RunHistory.Tally tally = tally(world, trigger);
      return tally == null ? "not counted" : tally.runs() + " runs, " + tally.failed() + " failed";
   }

   private static String at(TriggerSchedule schedule, String moment) {
      return schedule.next(ZonedDateTime.parse(moment)).toOffsetDateTime().toString();
   }

   private static JsonObject json(HttpResponse<String> answer) {
      return JsonParser.parseString(answer.body()).getAsJsonObject();
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable error) {
         error.printStackTrace(System.out);
         failed++;
         System.out.println("  FAIL stopped by " + error);
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok   " : "  FAIL ") + name);
      if (ok) passed++; else failed++;
   }
}
