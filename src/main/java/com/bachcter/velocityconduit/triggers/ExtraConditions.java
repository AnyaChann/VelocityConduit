package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M17F: the conditions {@code time}, {@code chance}, {@code client_version} and {@code run_count}.
 *
 * <p>{@code time} and {@code chance} read the clock and a random number, so they work with and without a player. The
 * clock and the random source can be replaced by checks. {@code client_version} reads the protocol the player's client
 * speaks; {@code run_count} reads how many times the player ran a trigger, from the state file (only triggers with
 * {@code max_times} or {@code cooldown} are counted).
 */
public final class ExtraConditions {
   private static volatile Clock clock = Clock.systemDefaultZone();
   private static volatile DoubleSupplier random = () -> ThreadLocalRandom.current().nextDouble();

   private ExtraConditions() {
   }

   /** For checks: the clock {@code time} reads. */
   public static void useClock(Clock replacement) {
      clock = replacement == null ? Clock.systemDefaultZone() : replacement;
   }

   /** For checks: the source of numbers in [0, 1) {@code chance} draws from. */
   public static void useRandom(DoubleSupplier replacement) {
      random = replacement == null ? () -> ThreadLocalRandom.current().nextDouble() : replacement;
   }

   // ---- time -----------------------------------------------------------------------------------------------------

   private static final Pattern RANGE = Pattern.compile("(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})");

   /**
    * {@code time: "08:00-22:00"}, optionally followed by days and a time zone: {@code "18:00-23:00 sat,sun Europe/Berlin"}.
    * The start is included and the end is not; a range that ends before it starts runs past midnight (and the days are
    * those of the start). Without a zone the proxy machine's zone is used.
    */
   static BooleanSupplier time(Object value, String at, Problems problems) {
      String text = scalar(value);
      if (text == null) {
         problems.error(at, Text.of("diag.conditions.timeFormat", "value", String.valueOf(value)));
         return null;
      }

      String[] parts = text.trim().split("\\s+");
      String range = parts[0];
      int next = 1;
      // "08:00 - 22:00" written with spaces
      if (parts.length >= 3 && parts[1].equals("-")) {
         range = parts[0] + "-" + parts[2];
         next = 3;
      }

      Matcher matcher = RANGE.matcher(range);
      LocalTime from = matcher.matches() ? clockTime(matcher.group(1), matcher.group(2)) : null;
      LocalTime to = matcher.matches() ? clockTime(matcher.group(3), matcher.group(4)) : null;
      if (from == null || to == null) {
         problems.error(at, Text.of("diag.conditions.timeFormat", "value", text));
         return null;
      }

      if (from.equals(to)) {
         problems.error(at, Text.of("diag.conditions.timeEmpty", "value", text));
         return null;
      }

      Set<DayOfWeek> days = EnumSet.allOf(DayOfWeek.class);
      ZoneId zone = null;
      boolean daysGiven = false;
      for (int i = next; i < parts.length; i++) {
         String token = parts[i];
         Set<DayOfWeek> named = days(token);
         if (named != null && !daysGiven) {
            days = named;
            daysGiven = true;
            continue;
         }

         if (zone == null && named == null) {
            try {
               zone = ZoneId.of(token);
               continue;
            } catch (DateTimeException e) {
               // not a zone either: reported below
            }
         }

         problems.error(at, Text.of("diag.conditions.timeExtra", "token", token, "value", text));
         return null;
      }

      ZoneId where = zone;
      Set<DayOfWeek> allowed = Set.copyOf(days);
      return oncePerSecond(now -> inRange(ZonedDateTime.now(where == null ? now : now.withZone(where)), from, to, allowed));
   }

   /** M43b: a thousand players ask the same thing in the same second; it is worked out once. */
   static BooleanSupplier oncePerSecond(java.util.function.Predicate<Clock> question) {
      return new BooleanSupplier() {
         private volatile Answer last;

         @Override
         public boolean getAsBoolean() {
            Clock now = clock;
            long second = Math.floorDiv(now.millis(), 1000L);
            Answer known = this.last;
            if (known == null || known.second() != second || known.clock() != now) {
               known = new Answer(now, second, question.test(now));
               this.last = known;
            }

            return known.holds();
         }
      };
   }

   /** What was answered in one second of a clock. */
   private record Answer(Clock clock, long second, boolean holds) {
   }

   /** Whether {@code now} falls in [from, to) on one of the days; a range past midnight belongs to its starting day. */
   static boolean inRange(ZonedDateTime now, LocalTime from, LocalTime to, Set<DayOfWeek> days) {
      LocalTime t = now.toLocalTime();
      if (from.isBefore(to)) {
         return !t.isBefore(from) && t.isBefore(to) && days.contains(now.getDayOfWeek());
      }

      if (!t.isBefore(from)) {
         return days.contains(now.getDayOfWeek());
      }

      return t.isBefore(to) && days.contains(now.getDayOfWeek().minus(1));
   }

   private static LocalTime clockTime(String hours, String minutes) {
      int h = Integer.parseInt(hours);
      int m = Integer.parseInt(minutes);
      if (h == 24 && m == 0) {
         return LocalTime.MAX;
      }

      return h > 23 || m > 59 ? null : LocalTime.of(h, m);
   }

   /** Day names separated by commas (mon,tue / weekdays / weekend); null when a part is not a day. */
   private static Set<DayOfWeek> days(String token) {
      Set<DayOfWeek> result = EnumSet.noneOf(DayOfWeek.class);
      for (String part : token.toLowerCase(Locale.ROOT).split(",")) {
         Set<DayOfWeek> named = part.isBlank() ? null : TriggerFactory.dayNames(part.trim());
         if (named == null) {
            return null;
         }

         result.addAll(named);
      }

      return result.isEmpty() ? null : result;
   }

   // ---- chance ---------------------------------------------------------------------------------------------------

   /** {@code chance: 25} or {@code "25%"}: true about that often, drawn anew each time the condition is checked. */
   static BooleanSupplier chance(Object value, String at, Problems problems) {
      Double percent = null;
      if (value instanceof Number number) {
         percent = number.doubleValue();
      } else {
         String text = scalar(value);
         if (text != null) {
            try {
               percent = Double.parseDouble(text.endsWith("%") ? text.substring(0, text.length() - 1).trim() : text);
            } catch (NumberFormatException e) {
               percent = null;
            }
         }
      }

      if (percent == null || percent.isNaN() || percent < 0 || percent > 100) {
         problems.error(at, Text.of("diag.conditions.chanceFormat", "value", String.valueOf(value)));
         return null;
      }

      if (percent == 0 || percent == 100) {
         problems.warn(at, Text.of("diag.conditions.chanceFixed", "value", String.valueOf(value)));
      }

      double share = percent / 100.0;
      return () -> random.getAsDouble() < share;
   }

   static Condition timeForPlayer(Object value, String at, Problems problems) {
      BooleanSupplier check = time(value, at, problems);
      return check == null ? null : context -> check.getAsBoolean();
   }

   static ProxyCondition timeForProxy(Object value, String at, Problems problems) {
      BooleanSupplier check = time(value, at, problems);
      return check == null ? null : context -> check.getAsBoolean();
   }

   static Condition chanceForPlayer(Object value, String at, Problems problems) {
      BooleanSupplier check = chance(value, at, problems);
      return check == null ? null : context -> check.getAsBoolean();
   }

   static ProxyCondition chanceForProxy(Object value, String at, Problems problems) {
      BooleanSupplier check = chance(value, at, problems);
      return check == null ? null : context -> check.getAsBoolean();
   }

   // ---- client_version -------------------------------------------------------------------------------------------

   private static final Pattern VERSION_COMPARE = Pattern.compile("(>=|<=|>|<|==|=)\\s*(\\d+\\.\\d+(?:\\.\\d+)?)");
   private static final Pattern VERSION_RANGE = Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)?)\\s*-\\s*(\\d+\\.\\d+(?:\\.\\d+)?)");

   /**
    * {@code client_version: ">= 1.20.5"} (also &gt; &lt; &lt;= =) or a range {@code "1.19 - 1.20.4"} (both ends
    * included). Versions are compared by the protocol the client speaks, so versions that share a protocol (1.20.3 and
    * 1.20.4) are equal. A version this Velocity does not know is an error.
    */
   static Condition clientVersion(Object value, String at, Problems problems) {
      String text = scalar(value);
      if (text == null) {
         problems.error(at, Text.of("diag.conditions.versionFormat", "value", String.valueOf(value)));
         return null;
      }

      Matcher compare = VERSION_COMPARE.matcher(text.trim());
      Matcher range = VERSION_RANGE.matcher(text.trim());
      int low;
      int high;
      if (compare.matches()) {
         int protocol = protocolOf(compare.group(2), at, problems);
         if (protocol < 0) {
            return null;
         }

         switch (compare.group(1)) {
            case ">=" -> { low = protocol; high = Integer.MAX_VALUE; }
            case ">" -> { low = protocol + 1; high = Integer.MAX_VALUE; }
            case "<=" -> { low = Integer.MIN_VALUE; high = protocol; }
            case "<" -> { low = Integer.MIN_VALUE; high = protocol - 1; }
            default -> { low = protocol; high = protocol; }
         }
      } else if (range.matches()) {
         low = protocolOf(range.group(1), at, problems);
         high = protocolOf(range.group(2), at, problems);
         if (low < 0 || high < 0) {
            return null;
         }

         if (low > high) {
            problems.error(at, Text.of("diag.conditions.versionBackwards", "value", text));
            return null;
         }
      } else {
         problems.error(at, Text.of("diag.conditions.versionFormat", "value", text));
         return null;
      }

      int min = low;
      int max = high;
      return context -> context.protocol() > 0 && context.protocol() >= min && context.protocol() <= max;
   }

   /** The protocol number of a Minecraft version as this Velocity names it, or -1 after reporting an error. */
   static int protocolOf(String version, String at, Problems problems) {
      try {
         for (com.velocitypowered.api.network.ProtocolVersion candidate : com.velocitypowered.api.network.ProtocolVersion.values()) {
            if (candidate.isUnknown() || candidate.isLegacy()) {
               continue;
            }

            if (candidate.getVersionsSupportedBy().contains(version)) {
               return candidate.getProtocol();
            }
         }
      } catch (LinkageError e) {
         // no Velocity API (a check without it): fall through to the error
      }

      problems.error(at, Text.of("diag.conditions.versionUnknown", "version", version));
      return -1;
   }

   // ---- locale, client_brand, server_online (M17F.2) -------------------------------------------------------------

   /**
    * {@code locale: vi_vn} or a list; a language alone ({@code vi}) matches every country of it. Case and '-' / '_' do
    * not matter. A player whose language is unknown matches none.
    */
   static Condition locale(Object value, String at, Problems problems) {
      List<String> wanted = texts(value, "locale", at, problems);
      if (wanted == null) {
         return null;
      }

      List<String> normalised = new java.util.ArrayList<>();
      for (String text : wanted) {
         String code = text.toLowerCase(Locale.ROOT).replace('-', '_');
         if (!code.matches("[a-z]{2,3}(_[a-z0-9]{2,8})?")) {
            problems.error(at, Text.of("diag.conditions.localeFormat", "value", text));
            return null;
         }

         normalised.add(code);
      }

      return context -> {
         String locale = context.locale();
         if (locale == null) {
            return false;
         }

         for (String code : normalised) {
            if (locale.equals(code) || (code.indexOf('_') < 0 && locale.startsWith(code + "_"))) {
               return true;
            }
         }

         return false;
      };
   }

   /**
    * {@code client_brand: fabric} or a list: the brand the client reports starts with one of them, ignoring case
    * ({@code lunarclient} matches "lunarclient:v2.18…"). A client that has not sent a brand matches none.
    */
   static Condition clientBrand(Object value, String at, Problems problems) {
      List<String> wanted = texts(value, "client_brand", at, problems);
      if (wanted == null) {
         return null;
      }

      List<String> prefixes = wanted.stream().map(text -> text.toLowerCase(Locale.ROOT)).toList();
      return context -> context.brand() != null && prefixes.stream().anyMatch(prefix -> context.brand().startsWith(prefix));
   }

   private static volatile java.util.function.ToIntFunction<String> serverPlayers = name -> {
      try {
         return com.bachcter.velocityconduit.VelocityConduit.instance.getProxy().getServer(name)
            .map(server -> server.getPlayersConnected().size()).orElse(-1);
      } catch (RuntimeException | LinkageError e) {
         return -1;
      }
   };

   /** For checks: how many players a server has; -1 for a server that does not exist. */
   public static void useServerPlayers(java.util.function.ToIntFunction<String> replacement) {
      serverPlayers = replacement;
   }

   private static final Pattern SERVER_COUNT = Pattern.compile("\\s*([A-Za-z0-9_.\\-]{1,64})\\s*(?:(==|=|!=|>=|<=|>|<)\\s*(\\d{1,6}))?\\s*");

   /**
    * {@code server_online: "lobby"} (somebody is on lobby) or {@code "lobby >= 5"}: the players the proxy counts on a
    * backend server right now. A server the proxy does not know never matches.
    */
   static java.util.function.BooleanSupplier serverOnline(Object value, String at, Problems problems) {
      String text = scalar(value);
      Matcher matcher = text == null ? null : SERVER_COUNT.matcher(text);
      if (matcher == null || !matcher.matches()) {
         problems.error(at, Text.of("diag.conditions.serverOnlineFormat", "value", String.valueOf(value)));
         return null;
      }

      String server = matcher.group(1);
      String op = matcher.group(2) == null ? ">=" : matcher.group(2);
      int expected = matcher.group(3) == null ? 1 : Integer.parseInt(matcher.group(3));
      return () -> {
         Map<String, Integer> counted = COUNTED.get();
         int players = counted == null ? serverPlayers.applyAsInt(server) : counted.computeIfAbsent(server, serverPlayers::applyAsInt);
         return players >= 0 && compare(players, op, expected);
      };
   }

   /** M43b: the players of each server as counted by the look this thread is at; Velocity makes a list of them each time. */
   private static final ThreadLocal<Map<String, Integer>> COUNTED = new ThreadLocal<>();

   /** M43b: from here on this thread counts the players of a server once, for all who ask, until {@link #countEachTime}. */
   static void countOnce() {
      COUNTED.set(new java.util.HashMap<>());
   }

   /** M43b: time has gone by: what was counted is old. */
   static void countAnew() {
      Map<String, Integer> counted = COUNTED.get();
      if (counted != null) {
         counted.clear();
      }
   }

   static void countEachTime() {
      COUNTED.remove();
   }

   static Condition serverOnlineForPlayer(Object value, String at, Problems problems) {
      java.util.function.BooleanSupplier check = serverOnline(value, at, problems);
      return check == null ? null : context -> check.getAsBoolean();
   }

   static ProxyCondition serverOnlineForProxy(Object value, String at, Problems problems) {
      java.util.function.BooleanSupplier check = serverOnline(value, at, problems);
      return check == null ? null : context -> check.getAsBoolean();
   }

   static boolean compare(long actual, String op, long expected) {
      return switch (op) {
         case "=", "==" -> actual == expected;
         case "!=" -> actual != expected;
         case ">" -> actual > expected;
         case ">=" -> actual >= expected;
         case "<" -> actual < expected;
         default -> actual <= expected;
      };
   }

   /** One text or a list of texts; null after reporting an error. */
   static List<String> texts(Object value, String name, String at, Problems problems) {
      List<?> items = value instanceof List<?> list ? list : value == null ? List.of() : List.of(value);
      List<String> result = new java.util.ArrayList<>();
      for (Object item : items) {
         String text = scalar(item);
         if (text == null) {
            problems.error(at, Text.of("diag.conditions.needsTexts", "name", name, "value", String.valueOf(value)));
            return null;
         }

         result.add(text);
      }

      if (result.isEmpty()) {
         problems.error(at, Text.of("diag.conditions.needsTexts", "name", name, "value", String.valueOf(value)));
         return null;
      }

      return result;
   }

   // ---- last_seen (M17F.3) ---------------------------------------------------------------------------------------

   private static final Pattern AWAY = Pattern.compile("\\s*(>=|<=|>|<)\\s*(\\S+)\\s*");

   /**
    * {@code last_seen: "> 7d"} (also &gt;= &lt; &lt;=): how long ago the player was last seen before this visit, which is
    * when they left last time. A first visit has no previous one and matches none (use {@code first_join} for it).
    */
   static Condition lastSeen(Object value, String at, Problems problems) {
      String text = scalar(value);
      Matcher matcher = text == null ? null : AWAY.matcher(text);
      java.time.Duration span = matcher != null && matcher.matches() ? com.bachcter.velocityconduit.util.DurationParser.parse(matcher.group(2)) : null;
      if (span == null) {
         problems.error(at, Text.of("diag.conditions.lastSeenFormat", "value", String.valueOf(value)));
         return null;
      }

      String op = matcher.group(1);
      long limit = span.toMillis();
      return context -> {
         long previous = com.bachcter.velocityconduit.state.Visits.previous(context.playerId());
         if (previous < 0) {
            return false;
         }

         long away = Math.max(0, clock.millis() - previous);
         return switch (op) {
            case ">" -> away > limit;
            case ">=" -> away >= limit;
            case "<" -> away < limit;
            default -> away <= limit;
         };
      };
   }

   // ---- run_count ------------------------------------------------------------------------------------------------

   private static final Pattern RUNS = Pattern.compile("\\s*([A-Za-z0-9_\\-]+)\\s*(?:(==|=|!=|>=|<=|>|<)\\s*(\\d{1,9}))?\\s*");

   /**
    * {@code run_count: "welcome"} (the player ran it at least once) or {@code "welcome >= 3"} (= != &gt; &gt;= &lt; &lt;=).
    * Only runs of triggers with {@code max_times} or {@code cooldown} are counted; a trigger reset forgets them.
    */
   static Condition runCount(Object value, String at, Problems problems) {
      String text = scalar(value);
      Matcher matcher = text == null ? null : RUNS.matcher(text);
      if (matcher == null || !matcher.matches() || !CommandValidator.isValidName(matcher.group(1))) {
         problems.error(at, Text.of("diag.conditions.runCountFormat", "value", String.valueOf(value)));
         return null;
      }

      String trigger = matcher.group(1).toLowerCase(Locale.ROOT);
      String op = matcher.group(2) == null ? ">=" : matcher.group(2);
      int expected = matcher.group(3) == null ? 1 : Integer.parseInt(matcher.group(3));
      return context -> {
         StateStore store = PlayerVars.store();
         UUID id = context.playerId();
         int runs = store == null || id == null ? 0 : store.runCount(id, trigger);
         return switch (op) {
            case "=", "==" -> runs == expected;
            case "!=" -> runs != expected;
            case ">" -> runs > expected;
            case ">=" -> runs >= expected;
            case "<" -> runs < expected;
            default -> runs <= expected;
         };
      };
   }

   static String scalar(Object raw) {
      if (raw == null || raw instanceof Map || raw instanceof List) {
         return null;
      }

      String text = String.valueOf(raw).trim();
      return text.isEmpty() ? null : text;
   }
}
