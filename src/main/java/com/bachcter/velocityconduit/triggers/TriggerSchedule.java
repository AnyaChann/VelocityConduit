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
 * When a 'schedule' trigger runs: at these times of day (minute precision), on these weekdays, in this time zone.
 * Immutable and free of the proxy, so it can be tested with plain dates.
 *
 * @param times the times of day, sorted, without duplicates, at least one
 * @param days  the weekdays it runs on; empty means every day
 * @param zone  the time zone the times and days are read in
 */
public record TriggerSchedule(List<LocalTime> times, Set<DayOfWeek> days, ZoneId zone) {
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
      if (!this.days.isEmpty() && !this.days.contains(local.getDayOfWeek())) {
         return false;
      }

      return this.times.contains(local.toLocalTime().truncatedTo(ChronoUnit.MINUTES)) && local.equals(local.withEarlierOffsetAtOverlap());
   }

   /**
    * M40a: when it runs next, after the minute that contains the given moment; null when that is more than two weeks away.
    * A time that daylight saving time skips does not come on that day.
    */
   public ZonedDateTime next(ZonedDateTime moment) {
      ZonedDateTime now = moment.withZoneSameInstant(this.zone).truncatedTo(ChronoUnit.MINUTES);
      for (int day = 0; day <= 14; day++) {
         LocalDate date = now.toLocalDate().plusDays(day);
         if (!this.days.isEmpty() && !this.days.contains(date.getDayOfWeek())) {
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
