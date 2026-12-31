package com.bachcter.velocityconduit.triggers;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M43e: days as an admin writes them, for the condition {@code date} and for {@code dates} of a schedule. One or several,
 * separated by commas:
 * <ul>
 *   <li>{@code 12-25}: that day of every year; {@code 2026-12-25}: that one day;</li>
 *   <li>{@code 15} or {@code last}: that day of every month;</li>
 *   <li>{@code 12-24 - 12-26}: from one to the other, both included. {@code 12-24 - 01-02} goes over the turn of the year,
 *       {@code 25 - 5} over the turn of the month.</li>
 * </ul>
 */
public final class Dates {
   private static final Pattern FULL = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");
   private static final Pattern YEARLY = Pattern.compile("(\\d{2})-(\\d{2})");
   private static final Pattern MONTHLY = Pattern.compile("\\d{1,2}|last");
   private static final Pattern SPAN = Pattern.compile("\\s+(?:-|–|to)\\s+");

   private interface Rule {
      boolean holds(LocalDate day);
   }

   private final List<Rule> rules;
   private final String text;

   private Dates(List<Rule> rules, String text) {
      this.rules = List.copyOf(rules);
      this.text = text;
   }

   /** As it was written. */
   @Override
   public String toString() {
      return this.text;
   }

   /** @return null when the text says something else */
   public static Dates parse(String text) {
      List<Rule> rules = new ArrayList<>();
      for (String part : text.toLowerCase(java.util.Locale.ROOT).split(",")) {
         Rule rule = rule(part.trim());
         if (rule == null) {
            return null;
         }

         rules.add(rule);
      }

      return new Dates(rules, text.trim());
   }

   public boolean holds(LocalDate day) {
      for (Rule rule : this.rules) {
         if (rule.holds(day)) {
            return true;
         }
      }

      return false;
   }

   private static Rule rule(String text) {
      String[] ends = SPAN.split(text);
      if (ends.length > 2) {
         return null;
      }

      String from = ends[0], to = ends[ends.length - 1];
      try {
         if (FULL.matcher(from).matches() && FULL.matcher(to).matches()) {
            LocalDate first = LocalDate.parse(from), last = LocalDate.parse(to);
            return last.isBefore(first) ? null : day -> !day.isBefore(first) && !day.isAfter(last);
         }

         Matcher one = YEARLY.matcher(from), two = YEARLY.matcher(to);
         if (one.matches() && two.matches()) {
            MonthDay first = MonthDay.of(Integer.parseInt(one.group(1)), Integer.parseInt(one.group(2)));
            MonthDay last = MonthDay.of(Integer.parseInt(two.group(1)), Integer.parseInt(two.group(2)));
            return day -> {
               MonthDay now = MonthDay.from(day);
               return last.isBefore(first) ? !now.isBefore(first) || !now.isAfter(last) : !now.isBefore(first) && !now.isAfter(last);
            };
         }
      } catch (DateTimeException impossible) {
         return null; // 02-30
      }

      if (!MONTHLY.matcher(from).matches() || !MONTHLY.matcher(to).matches()) {
         return null;
      }

      int first = dayOfMonth(from), last = dayOfMonth(to);
      if (first < 1 || first > LAST || last < 1 || last > LAST) {
         return null;
      }

      return day -> {
         int now = day.getDayOfMonth();
         int begin = first == LAST ? day.lengthOfMonth() : first, end = last == LAST ? day.lengthOfMonth() : last;
         return end < begin ? now >= begin || now <= end : now >= begin && now <= end;
      };
   }

   /** One more than the longest month has. */
   private static final int LAST = 32;

   private static int dayOfMonth(String text) {
      if (text.equals("last")) {
         return LAST;
      }

      int day = Integer.parseInt(text);
      return day > 31 ? 0 : day;
   }
}
