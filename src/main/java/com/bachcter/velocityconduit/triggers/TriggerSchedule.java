package com.bachcter.velocityconduit.triggers;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * When a 'schedule' trigger runs: at these times of day (minute precision), on these weekdays and dates, in this time zone.
 * Immutable and free of the proxy, so it can be tested with plain dates.
 *
 * @param times the times of day, sorted, without duplicates, at least one
 * @param days  the weekdays it runs on; empty means every day
 * @param zone  the time zone the times and days are read in
 * @param dates M43e: the days it runs on; null means every day. With weekdays too, a day has to be one of both
 */
public record TriggerSchedule(List<LocalTime> times, Set<DayOfWeek> days, ZoneId zone, Dates dates) {
   /** Weekdays come back every week, but a February 29 can be eight years away. */
   private static final int NEAR_DAYS = 14;
   private static final int FAR_DAYS = 8 * 366;

   public TriggerSchedule(List<LocalTime> times, Set<DayOfWeek> days, ZoneId zone) {
      this(times, days, zone, null);
   }

   public TriggerSchedule {
      times = List.copyOf(times);
      days = Set.copyOf(days);
   }

   /**
    * Whether the minute that contains the given moment is one the schedule names. When daylight saving time ends, the
    * minutes of one hour come twice: only the first ones count.
    */
   public boolean matches(ZonedDateTime moment) {
      ZonedDateTime local = moment.withZoneSameInstant(this.zone);
      if (!this.isDay(local.toLocalDate())) {
         return false;
      }

      return this.times.contains(local.toLocalTime().truncatedTo(ChronoUnit.MINUTES)) && local.equals(local.withEarlierOffsetAtOverlap());
   }

   private boolean isDay(LocalDate day) {
      return (this.days.isEmpty() || this.days.contains(day.getDayOfWeek())) && (this.dates == null || this.dates.holds(day));
   }

   /**
    * M40a: when it runs next, after the minute that contains the given moment; null when it never does again.
    * A time that daylight saving time skips does not come on that day.
    */
   public ZonedDateTime next(ZonedDateTime moment) {
      ZonedDateTime now = moment.withZoneSameInstant(this.zone).truncatedTo(ChronoUnit.MINUTES);
      for (int day = 0; day <= (this.dates == null ? NEAR_DAYS : FAR_DAYS); day++) {
         LocalDate date = now.toLocalDate().plusDays(day);
         if (!this.isDay(date)) {
            continue;
         }

         for (LocalTime time : this.times) {
            ZonedDateTime at = ZonedDateTime.of(date, time, this.zone);
            if (at.toLocalTime().equals(time) && at.isAfter(now)) {
               return at;
            }
         }
      }

      return null;
   }
}
