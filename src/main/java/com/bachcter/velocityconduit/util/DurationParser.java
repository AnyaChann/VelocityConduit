package com.bachcter.velocityconduit.util;

import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads durations written as a number plus a unit: 500ms, 3s, 1.5s, 2m, 1h, 7d. The unit is required. */
public final class DurationParser {
   public static final String EXAMPLES = "e.g. 500ms, 3s, 1.5s, 2m, 1h, 7d";
   /** The longest cooldown a command or trigger may have: ten years. */
   public static final long MAX_COOLDOWN_MILLIS = 3650L * 24 * 60 * 60 * 1000;
   private static final Pattern PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(ms|s|m|h|d)", Pattern.CASE_INSENSITIVE);

   private DurationParser() {
   }

   /** Returns null if the text is not a valid duration (no unit, unknown unit, negative, absurdly large, ...). */
   public static Duration parse(String text) {
      if (text == null) {
         return null;
      }

      Matcher matcher = PATTERN.matcher(text.trim());
      if (!matcher.matches()) {
         return null;
      }

      double unit = switch (matcher.group(2).toLowerCase(Locale.ROOT)) {
         case "ms" -> 1.0;
         case "s" -> 1000.0;
         case "m" -> 60_000.0;
         case "h" -> 3_600_000.0;
         default -> 86_400_000.0;
      };
      double millis = Double.parseDouble(matcher.group(1)) * unit;
      return millis > 1.0E12 ? null : Duration.ofMillis(Math.round(millis));
   }

   /** The shortest way to write a length of time in the form {@link #parse} reads: 1500ms, 90s, 2m, 7d. */
   public static String write(long millis) {
      long seconds = millis / 1000L;
      if (millis % 1000L != 0L || seconds == 0L) {
         return millis + "ms";
      }

      if (seconds % 86_400L == 0L) {
         return seconds / 86_400L + "d";
      }

      if (seconds % 3_600L == 0L) {
         return seconds / 3_600L + "h";
      }

      return seconds % 60L == 0L ? seconds / 60L + "m" : seconds + "s";
   }
}
