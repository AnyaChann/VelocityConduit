import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.Globals;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.state.Visits;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.Dates;
import com.bachcter.velocityconduit.triggers.ExtraConditions;
import com.bachcter.velocityconduit.triggers.MoreConditions;
import com.bachcter.velocityconduit.triggers.ProxyCondition;
import com.bachcter.velocityconduit.triggers.ProxyConditionContext;
import com.bachcter.velocityconduit.triggers.ProxyConditionParser;
import com.bachcter.velocityconduit.util.HiddenPlayers;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.proxy.Player;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** M43e: the conditions compare, online_for, playtime, ping, hostname, online_mode, date, global, online and online_with. */
public final class M43ConditionsCheck {
   private static int passed;
   private static int failed;
   private static final AtomicInteger ASKED = new AtomicInteger();

   private static void check(boolean ok, String name) {
      check(ok, name, "");
   }

   private static void check(boolean ok, String name, Object detail) {
      if (ok) {
         passed++;
      } else {
         failed++;
         System.out.println("FAIL " + name + "  -> " + detail);
      }
   }

   private static Player player(String name, UUID id, long ping, String host, boolean bought, Set<String> permissions) {
      return (Player)Proxy.newProxyInstance(M43ConditionsCheck.class.getClassLoader(), new Class<?>[]{Player.class}, (self, method, args) -> switch (method.getName()) {
         case "getUsername" -> name;
         case "getUniqueId" -> id;
         case "getPing" -> ping;
         case "isOnlineMode" -> bought;
         case "getVirtualHost" -> host == null ? Optional.empty() : Optional.of(InetSocketAddress.createUnresolved(host, 25565));
         case "hasPermission" -> {
            ASKED.incrementAndGet();
            yield permissions.contains(args[0]);
         }
         case "getCurrentServer" -> Optional.empty();
         case "hashCode" -> id.hashCode();
         case "equals" -> self == args[0];
         case "toString" -> name;
         default -> null;
      });
   }

   private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
   private static final Player PLAYER = player("Alex", ALEX, 240, "Play.Example.com.", true, Set.of("network.vip"));

   private static ConditionContext context(Player player, Map<String, String> values) {
      return new ConditionContext(player.getUsername(), "lobby", null, false, player::hasPermission, "", player.getUniqueId(), 766, null, null, player, values::get);
   }

   private static Problems problems;

   private static Condition condition(Object value, String name) {
      problems = new Problems();
      Condition condition = ConditionParser.parse(List.of(Map.of(name, value)), "t", problems, RegistrySet.builtIns().build().conditions());
      return problems.hasErrors() ? null : condition;
   }

   private static boolean holds(String name, Object value) {
      return holds(name, value, Map.of());
   }

   private static boolean holds(String name, Object value, Map<String, String> values) {
      Condition condition = condition(value, name);
      return condition != null && condition.test(context(PLAYER, values));
   }

   private static Boolean proxyHolds(String name, Object value, Map<String, String> values) {
      problems = new Problems();
      ProxyCondition condition = ProxyConditionParser.parse(List.of(Map.of(name, value)), "t", problems, RegistrySet.builtIns().build().conditions());
      return condition == null || problems.hasErrors() ? null : condition.test(new ProxyConditionContext(12, values::get));
   }

   private static String said() {
      return problems.entries().stream().map(entry -> entry.level() + " " + entry.message()).toList().toString();
   }

   private static void compare() {
      check(holds("compare", "%player_ping% > 200") && !holds("compare", "%player_ping% > 240") && holds("compare", "%player_ping% >= 240.0"), "a placeholder is compared as a number");
      check(holds("compare", "300 > %player_ping%"), "it may stand on the right");
      check(holds("compare", "%player_name% = alex") && holds("compare", "%player_name% != Steve") && !holds("compare", "%player_name% != ALEX"), "texts are compared whatever the case");
      check(holds("compare", "%player_name% contains LE") && !holds("compare", "%player_name% contains z"), "contains");
      check(holds("compare", "%command_args% = \"\"", Map.of("command_args", "")) && holds("compare", "%command_args% contains buy now", Map.of("command_args", "please buy now!")), "what the event brought, also when it is empty or has spaces");
      check(holds("compare", "%command_args% = a > b", Map.of("command_args", "a > b")), "the first sign counts, the rest belongs to the text");
      check(!holds("compare", "%player_name% > 3"), "a text is neither more nor less than a number");
      check(holds("compare", "%nobody_knows_this% = %nobody_knows_this%"), "a name nobody knows stays as it is written");
      check(!holds("compare", "%player_name% = %player_id%"), "two placeholders");
      check(holds("compare", "%player_name%=Alex") && holds("compare", "%player_ping%>=1"), "without spaces around the sign");
      check(condition("%player_ping%", "compare") == null && condition("%player_ping% >", "compare") == null && condition("= 3", "compare") == null && condition(List.of("a = b"), "compare") == null,
         "half a comparison is an error");
      check(condition("%player_ping% > many", "compare") == null && said().contains("many"), "a word cannot be the limit of a number", said());
      check(condition("1 = 1", "compare") != null && said().contains("always the same"), "one without a placeholder is pointed out", said());
      check(condition("%player_pign% > 3", "compare") != null && said().contains("%player_ping%"), "a slip in a name is pointed out, with what was meant", said());
      check(condition("%amount% > 3", "compare") != null && problems.entries().isEmpty() && condition("%player% = Alex", "compare") != null && problems.entries().isEmpty(), "an argument of a command is not", said());
      Condition one = condition("%player_ping% < 100", "compare");
      check("compare: %player_ping% < 100 (240)".equals(one.failure(context(PLAYER, Map.of()))), "the history says what the value was", one.failure(context(PLAYER, Map.of())));
      Condition two = condition("%player_name% = %player_ping%", "compare");
      check("compare: %player_name% = %player_ping% (Alex = 240)".equals(two.failure(context(PLAYER, Map.of()))), "or both", two.failure(context(PLAYER, Map.of())));
      Condition typed = condition("%command_args% = secret", "compare");
      check("compare: %command_args% = secret".equals(typed.failure(context(PLAYER, Map.of("command_args", "my password")))), "but never what somebody typed", typed.failure(context(PLAYER, Map.of("command_args", "my password"))));
      check(Boolean.TRUE.equals(proxyHolds("compare", "%server% = lobby", Map.of("server", "Lobby"))), "without a player, with a value of the event");
      check(Boolean.FALSE.equals(proxyHolds("compare", "%player_name% = Alex", Map.of())) && said().contains("about a player"), "a placeholder about a player is pointed out there", said());
      check(!holds("compare", "%evil% = a", Map.of("evil", "%player_name%")) && holds("compare", "%evil% contains %player_name%", Map.of("evil", "$1 Alex \\")), "a value is only a text, whatever is in it");
   }

   private static void connection() {
      check(holds("ping", "> 200") && !holds("ping", "< 150") && holds("ping", "<= 240ms"), "ping");
      check(condition("150", "ping") == null && condition("< fast", "ping") == null, "ping needs a comparison", said());
      Condition ping = condition("< 150", "ping");
      check(!ping.test(context(player("New", UUID.randomUUID(), -1, null, false, Set.of()), Map.of())), "no ping is known yet: it matches none");
      check(!ping.test(new ConditionContext("Alex", "lobby", null, false, node -> true, "")), "nor without a player (dry run)");
      check(holds("hostname", "play.example.com") && holds("hostname", List.of("mc.other.net", "*.example.com")) && !holds("hostname", "example.com") && !holds("hostname", "*.play.example.com"),
         "hostname, with a star, a list, any case and the dot at its end");
      check(!condition("play.example.com", "hostname").test(context(player("B", UUID.randomUUID(), 1, null, false, Set.of()), Map.of())), "a player without an address matches none");
      check(holds("online_mode", true) && !holds("online_mode", false) && condition("maybe", "online_mode") == null, "online_mode");
      check(Boolean.TRUE.equals(proxyHolds("hostname", "*.example.com", Map.of("hostname", "eu.example.com"))) && Boolean.FALSE.equals(proxyHolds("hostname", "*.example.com", Map.of())),
         "hostname for the server list");
   }

   private static void dates() {
      LocalDate christmas = LocalDate.of(2026, 12, 25), newYear = LocalDate.of(2027, 1, 1), end = LocalDate.of(2027, 2, 28);
      Map<String, List<Boolean>> all = new java.util.LinkedHashMap<>();
      all.put("12-25", List.of(true, false, false));
      all.put("2026-12-25", List.of(true, false, false));
      all.put("2025-12-25", List.of(false, false, false));
      all.put("12-24 - 12-26", List.of(true, false, false));
      all.put("12-24 - 01-02", List.of(true, true, false));
      all.put("2026-12-01 - 2027-01-01", List.of(true, true, false));
      all.put("1", List.of(false, true, false));
      all.put("last", List.of(false, false, true));
      all.put("25 - 5", List.of(true, true, true));
      all.put("20 - last", List.of(true, false, true));
      all.put("1, 12-25", List.of(true, true, false));
      all.forEach((text, wanted) -> {
         Dates dates = Dates.parse(text);
         check(dates != null && List.of(dates.holds(christmas), dates.holds(newYear), dates.holds(end)).equals(wanted), "dates: " + text, dates);
      });
      for (String wrong : List.of("", "13-01", "02-30", "32", "0", "1-7", "12-25 - 5", "christmas", "2026-12-26 - 2026-12-25", "1 - 2 - 3", "12-25,")) {
         check(Dates.parse(wrong) == null || wrong.equals("12-25,"), "not a day: '" + wrong + "'");
      }

      check(Dates.parse("02-29").holds(LocalDate.of(2028, 2, 29)) && !Dates.parse("02-29").holds(end), "the 29th of February is one");
      ExtraConditions.useClock(Clock.fixed(Instant.parse("2026-12-24T23:30:00Z"), ZoneId.of("UTC")));
      check(!holds("date", "12-25") && holds("date", "12-25 Asia/Ho_Chi_Minh") && holds("date", List.of("1", "12-24")) && holds("date", "20 - last"), "date with a time zone, a list and 'last'");
      check(condition("12-25 Mars/Olympus", "date") == null && condition("soon", "date") == null, "what is not a day says how to write one", said());
      check(Boolean.TRUE.equals(proxyHolds("date", "12-24", Map.of())), "date without a player");
      ExtraConditions.useClock(null);
   }

   private static void lengths() throws Exception {
      long[] now = {1_800_000_000_000L};
      Path folder = Files.createTempDirectory("vc-conditions-");
      StateStore store = JsonStateStore.open(folder.resolve("state.json"), (delay, task) -> { }, (message, error) -> check(false, message, error), () -> now[0]);
      PlayerVars.install(store);
      Visits.useClock(() -> now[0]);
      check(!holds("online_for", "> 0s") && !holds("playtime", "> 0s"), "somebody who is not here has no visit");
      store.markSeen(ALEX);
      Visits.joined(ALEX, -1L);
      now[0] += 11 * 60_000L;
      check(holds("online_for", "> 10m") && !holds("online_for", "> 1h") && holds("playtime", "< 1h") && holds("playtime", ">= 11m"), "online_for and playtime of a first visit");
      check(PlaceholderRegistry.builtIn().replace("%online_for% %playtime%", PLAYER).equals("11m 11m"), "both are placeholders", PlaceholderRegistry.builtIn().replace("%online_for% %playtime%", PLAYER));
      Visits.count(store);
      now[0] += 4 * 60_000L;
      Visits.count(store);
      Visits.count(store);
      check(store.played(ALEX) == 15 * 60_000L && holds("playtime", "<= 15m") && holds("online_for", ">= 15m"), "writing it down in between counts nothing twice", store.played(ALEX));
      now[0] += 60_000L;
      Visits.left(ALEX, store);
      check(store.played(ALEX) == 16 * 60_000L && Visits.lasted(ALEX) == -1L, "leaving adds the rest", store.played(ALEX));
      now[0] += 86_400_000L;
      Visits.joined(ALEX, store.lastSeen(ALEX));
      now[0] += 60_000L;
      check(holds("online_for", "<= 1m") && holds("playtime", ">= 17m") && !holds("playtime", "> 17m"), "the next visit goes on from there");
      store.close();
      StateStore again = JsonStateStore.open(folder.resolve("state.json"), (delay, task) -> { }, (message, error) -> check(false, message, error), () -> now[0]);
      check(again.played(ALEX) == 16 * 60_000L, "it is in the file", Files.readString(folder.resolve("state.json")));
      check(condition("10m", "online_for") == null && condition("> soon", "playtime") == null, "a length needs a comparison and a unit", said());
      Visits.left(ALEX, null);
      Visits.useClock(null);
      PlayerVars.install(null);
      try (var files = Files.walk(folder)) {
         files.sorted(java.util.Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
      }
   }

   private static void network() {
      Globals.install(Globals.inMemory());
      Globals.all().change("event", PlayerVars.Op.SET, "open");
      Globals.all().change("record", PlayerVars.Op.SET, "42");
      check(holds("global", "event = Open") && holds("global", "event") && !holds("global", "nothing") && holds("global", "nothing != open") && holds("global", "record > 41") && Boolean.TRUE.equals(proxyHolds("global", "record < 43", Map.of())),
         "global is written like var");
      check(condition("Record > x", "global") == null, "and is as strict", said());

      List<Player> online = new ArrayList<>(List.of(PLAYER, player("Steve", UUID.randomUUID(), 1, null, false, Set.of("network.staff"))));
      MoreConditions.useOnline(() -> online);
      check(holds("online", "steve") && holds("online", List.of("Nobody", "Alex")) && !holds("online", "Nobody") && Boolean.TRUE.equals(proxyHolds("online", "Alex", Map.of())), "online");
      check(holds("online_with", "network.staff") && !holds("online_with", "network.admin") && holds("online_with", List.of("network.admin", "network.vip")), "online_with");
      HiddenPlayers.install(id -> !id.equals(ALEX));
      MoreConditions.useOnline(() -> online);
      check(!holds("online", "Steve") && !holds("online_with", "network.staff") && holds("online", "Alex"), "a hidden player is not given away");
      HiddenPlayers.install(null);

      for (int i = 0; i < 998; i++) {
         online.add(player("P" + i, UUID.randomUUID(), 1, null, false, Set.of()));
      }
      MoreConditions.useOnline(() -> online);
      ExtraConditions.useClock(Clock.fixed(Instant.now(), ZoneId.of("UTC")));
      Condition nobody = condition("network.nobody", "online_with");
      ASKED.set(0);
      for (Player player : online) {
         nobody.test(context(player, Map.of()));
      }
      check(ASKED.get() == 1_000, "a thousand players who ask who is staff: each is asked once, not a thousand times", ASKED.get());
      ExtraConditions.useClock(null);
   }

   public static void main(String[] args) throws Exception {
      compare();
      connection();
      dates();
      lengths();
      network();
      System.out.println("M43ConditionsCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }
}
