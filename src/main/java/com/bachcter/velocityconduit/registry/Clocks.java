package com.bachcter.velocityconduit.registry;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongBinaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M17F: the values of {@code %time%}, {@code %date%}, {@code %datetime:<style>%} and {@code %random:<min>-<max>%}.
 * The styles are a fixed list, so a message cannot ask for an arbitrary pattern; the clock and the random source can be
 * replaced by checks.
 */
public final class Clocks {
   /** The styles {@code %datetime:<style>%} accepts. */
   public static final Map<String, DateTimeFormatter> STYLES = Map.of(
      "time", DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT),
      "seconds", DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT),
      "12h", DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH),
      "date", DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT),
      "dmy", DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT),
      "mdy", DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.ROOT),
      "full", DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
   );
   /** The widest range {@code %random%} draws from. */
   public static final long MAX_SPAN = 1_000_000_000L;

   private static final Pattern RANGE = Pattern.compile("(\\d{1,10})-(\\d{1,10})");
   private static volatile Clock clock = Clock.systemDefaultZone();
   private static volatile long started = System.currentTimeMillis();
   private static volatile LongBinaryOperator random = (min, max) -> ThreadLocalRandom.current().nextLong(min, max + 1);

   private Clocks() {
   }

   /** For checks: the clock the date and time placeholders read. */
   public static void useClock(Clock replacement) {
      clock = replacement == null ? Clock.systemDefaultZone() : replacement;
   }

   /** For checks: draws a number between min and max, both included. */
   public static void useRandom(LongBinaryOperator replacement) {
      random = replacement == null ? (min, max) -> ThreadLocalRandom.current().nextLong(min, max + 1) : replacement;
   }

   /** M17F.2: notes when the plugin started, for {@code %proxy_uptime%}. */
   public static void markStarted() {
      started = clock.millis();
   }

   /** M40a: when the plugin started (epoch milliseconds). */
   public static long startedAt() {
      return started;
   }

   /** M17F.2: how long the proxy has run, "2d 4h", "3h 12m", "12m" or "40s". */
   public static String uptime() {
      return span(clock.millis() - started);
   }

   /** M43e: a length of time for a person to read, "2d 4h", "3h 12m", "12m" or "40s". */
   public static String span(long millis) {
      long seconds = Math.max(0, millis / 1000);
      long days = seconds / 86_400;
      long hours = seconds % 86_400 / 3600;
      long minutes = seconds % 3600 / 60;
      if (days > 0) {
         return days + "d " + hours + "h";
      }

      if (hours > 0) {
         return hours + "h " + minutes + "m";
      }

      return minutes > 0 ? minutes + "m" : seconds + "s";
   }

   /** The proxy's date or time in a known style; empty for an unknown style. */
   public static String format(String style) {
      DateTimeFormatter formatter = style == null ? null : STYLES.get(style.toLowerCase(Locale.ROOT));
      return formatter == null ? "" : formatter.format(ZonedDateTime.now(clock));
   }

   /** A whole number in "min-max" (both included, min &lt;= max, at most {@link #MAX_SPAN} apart); empty when the range is not one. */
   public static String random(String range) {
      Matcher matcher = range == null ? null : RANGE.matcher(range);
      if (matcher == null || !matcher.matches()) {
         return "";
      }

      long min = Long.parseLong(matcher.group(1));
      long max = Long.parseLong(matcher.group(2));
      if (min > max || max - min > MAX_SPAN) {
         return "";
      }

      return String.valueOf(random.applyAsLong(min, max));
   }
}
