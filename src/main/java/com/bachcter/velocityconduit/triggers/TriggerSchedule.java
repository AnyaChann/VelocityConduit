package com.bachcter.velocityconduit.triggers;

import java.time.DayOfWeek;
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

   /** Whether the minute that contains the given moment is one the schedule names. */
   public boolean matches(ZonedDateTime moment) {
      ZonedDateTime local = moment.withZoneSameInstant(this.zone);
      if (!this.days.isEmpty() && !this.days.contains(local.getDayOfWeek())) {
         return false;
      }

      return this.times.contains(local.toLocalTime().truncatedTo(ChronoUnit.MINUTES));
   }
}
