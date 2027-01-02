package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.i18n.Text;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * M20: what the trigger runtime decided, recently. Each entry says that a trigger ran, was skipped (and why), had an
 * action fail, or had its chain stopped, for which player (or for the proxy) and on which event.
 *
 * <p>Memory only and bounded: at most {@link #CAPACITY} entries. A decision identical to one already kept (same trigger,
 * player, event, outcome and detail) is merged into it: its count goes up, its time becomes now and it moves to the
 * newest position. So a trigger skipped for the same player and the same reason every minute takes one entry, not
 * hundreds.
 *
 * <p>M40f: when there is no room left, the trigger with the most entries gives up its oldest. So a reminder that runs for
 * a thousand players shortens its own past, and the restart warning that failed this morning is still there. Thread-safe;
 * recording is a map update.
 *
 * <p>M40a: beside the entries, each trigger has its {@link Tally}: how often it ran and failed. Nothing is dropped from it.
 *
 * <p>M44d: {@link #counts} has the numbers of the last 24 hours, 7 days and 30 days, also those from before the proxy started.
 */
public final class RunHistory {
   /** The most entries kept, for all triggers together: 5 to 10 MB when it is full. */
   public static final int CAPACITY = 20_000;

   /** What happened to a trigger. */
   public enum Outcome {
      /** It started: its actions are running or have run. */
      RAN,
      /** It did not start; the detail says why. */
      SKIPPED,
      /** It started, and an action failed or threw; the detail names the action and the reason. */
      FAILED,
      /** Its chain was stopped; the detail says why. */
      STOPPED;

      public String id() {
         return this.name().toLowerCase(Locale.ROOT);
      }
   }

   /**
    * One line of history.
    *
    * @param first    when this decision was first recorded (epoch milliseconds)
    * @param last     when it was last recorded; equal to {@code first} unless {@code count} is above 1
    * @param count    how many identical decisions were merged into this entry
    * @param trigger  the trigger's name
    * @param playerId the player's id, or null for a trigger that runs for the proxy
    * @param player   the player's name at the time, or null for the proxy
    * @param event    the event id that led here ({@code join}, {@code interval}, {@code chain} …)
    * @param outcome  what happened
    * @param detail   why (null for an ordinary run)
    */
   public record Entry(long first, long last, int count, String trigger, UUID playerId, String player, String event, Outcome outcome, Text detail) {
   }

   /**
    * M40a: what one trigger has done since {@link #since}, however many entries it has left.
    *
    * @param trigger    the trigger's name
    * @param runs       how often it ran
    * @param failed     in how many of those runs something failed
    * @param last       when it last ran (epoch milliseconds)
    * @param lastFailed when a run last failed; 0 when none has
    * @param why        what failed first in that run; null when none has
    * @param unchanged  whether the trigger is still written as it was when that run failed
    */
   public record Tally(String trigger, long runs, long failed, long last, long lastFailed, Text why, boolean unchanged) {
      /** How long a failure is worth a look, when the trigger has run well since. */
      static final long RECENT_MILLIS = 24L * 60 * 60 * 1000;

      /** Whether someone should look at it: its last run failed, or one did in the last 24 hours, and nobody has changed it since. */
      public boolean needsLook(long now) {
         return this.failed > 0L && this.unchanged && (this.lastFailed >= this.last || now - this.lastFailed < RECENT_MILLIS);
      }
   }

   /** The numbers behind a {@link Tally}. */
   private static final class Counter {
      private String trigger;
      private long runs;
      private long failed;
      private long last;
      private long lastFailed;
      private Text why;
      private boolean unchanged;

      Tally tally() {
         return new Tally(this.trigger, this.runs, this.failed, this.last, this.lastFailed, this.why, this.unchanged);
      }
   }

   /** What makes two decisions of one trigger the same. */
   private record Key(UUID playerId, String event, Outcome outcome, Text detail) {
   }

   /** An entry and its place among those of all triggers: the higher, the newer. */
   private record Kept(long place, Entry entry) {
   }

   /** The entries of one trigger, the oldest first. */
   private static final class Own {
      private final Map<Key, Kept> entries = new LinkedHashMap<>();
      /** As it stands in {@link #longest}: how many entries there are, and the place of the oldest. */
      private int size;
      private long oldest;
   }

   private final LongSupplier clock;
   /** Told of every decision as it is recorded (/velocityconduit debug); null when nobody listens. */
   private volatile Listener listener;

   /** Hears each decision, before identical ones are merged in the history. */
   @FunctionalInterface
   public interface Listener {
      void recorded(String trigger, UUID playerId, String player, String event, Outcome outcome, Text detail);
   }

   public void setListener(Listener listener) {
      this.listener = listener;
   }

   /** The entries of each trigger, by its name in lower case. */
   private final Map<String, Own> entries = new HashMap<>();
   /** Those that have entries, the one with the most first; between two with equally many, the one with the older entry. */
   private final TreeSet<Own> longest = new TreeSet<>(Comparator.<Own>comparingInt(own -> -own.size).thenComparingLong(own -> own.oldest));
   private int size;
   private long places;
   private long since;
   /** The numbers of each trigger that has run (by its name in lower case); one that is gone keeps its own, so the sum stays right. */
   private final Map<String, Counter> counters = new HashMap<>();
   private final RunCounts counts;

   public RunHistory(LongSupplier clock) {
      this.clock = Objects.requireNonNull(clock);
      this.counts = new RunCounts(clock);
      this.since = clock.getAsLong();
   }

   /**
    * Records one decision. Never throws.
    *
    * @param playerId null for the proxy
    * @param player   null for the proxy
    * @param detail   null for an ordinary run
    */
   public void record(String trigger, UUID playerId, String player, String event, Outcome outcome, Text detail) {
      this.record(trigger, playerId, player, event, outcome, detail, false);
   }

   /** @param again whether something failed in this run before, so that it is counted as one failed run */
   public void record(String trigger, UUID playerId, String player, String event, Outcome outcome, Text detail, boolean again) {
      if (trigger == null || outcome == null) {
         return;
      }

      Listener heard = this.listener;
      if (heard != null) {
         try {
            heard.recorded(trigger, playerId, player, event, outcome, detail);
         } catch (RuntimeException ignored) {
            // a listener never stops the history (or the trigger) from recording
         }
      }

      long now = this.clock.getAsLong();
      String on = event == null ? "" : event;
      Key key = new Key(playerId, on, outcome, detail);
      synchronized (this) {
         Own own = this.entries.computeIfAbsent(trigger.toLowerCase(Locale.ROOT), name -> new Own());
         Kept kept = own.entries.remove(key);
         Entry before = kept == null ? null : kept.entry();
         Entry entry = before == null
            ? new Entry(now, now, 1, trigger, playerId, player, on, outcome, detail)
            : new Entry(before.first(), now, before.count() + 1, trigger, playerId, player == null ? before.player() : player, on, outcome, detail);
         own.entries.put(key, new Kept(++this.places, entry));
         this.rank(own);
         if (before == null && ++this.size > CAPACITY) {
            this.dropOne();
         }

         if (outcome == Outcome.RAN || outcome == Outcome.FAILED && !again) {
            this.count(trigger, outcome, detail, now);
         } else if (outcome == Outcome.SKIPPED) {
            this.counts.skipped(trigger);
         } else if (outcome == Outcome.STOPPED) {
            this.counts.stopped(trigger);
         }
      }
   }

   private void count(String trigger, Outcome outcome, Text detail, long now) {
      Counter counter = this.counters.computeIfAbsent(trigger.toLowerCase(Locale.ROOT), name -> new Counter());
      counter.trigger = trigger;
      if (outcome == Outcome.RAN) {
         counter.runs++;
         counter.last = now;
         this.counts.ran(trigger);
         return;
      }

      counter.failed++;
      this.counts.failed(trigger);
      counter.lastFailed = now;
      counter.why = detail;
      counter.unchanged = true;
      if (counter.failed > counter.runs) {
         // it broke before it got to its actions: that was a run too
         counter.runs = counter.failed;
         counter.last = now;
         this.counts.ran(trigger);
      }
   }

   /** How often each trigger ran lately, also before the proxy started. */
   public RunCounts counts() {
      return this.counts;
   }

   /** The numbers of every trigger that has run, the one that ran last first. */
   public synchronized List<Tally> tallies() {
      return this.counters.values().stream().map(Counter::tally).sorted(Comparator.comparingLong(Tally::last).reversed()).toList();
   }

   /** The trigger is written differently now, or is new: what failed before says nothing about it any more. */
   public synchronized void changed(String trigger) {
      Counter counter = this.counters.get(trigger.toLowerCase(Locale.ROOT));
      if (counter != null) {
         counter.unchanged = false;
      }
   }

   /** The trigger with the most entries gives up its oldest. */
   private void dropOne() {
      Own most = this.longest.first();
      Iterator<Kept> first = most.entries.values().iterator();
      Kept oldest = first.next();
      first.remove();
      this.size--;
      this.rank(most);
      if (most.entries.isEmpty()) {
         this.entries.remove(oldest.entry().trigger().toLowerCase(Locale.ROOT));
      }
   }

   /** Puts a trigger in its new place after its entries changed. */
   private void rank(Own own) {
      if (own.size > 0) {
         this.longest.remove(own);
      }

      own.size = own.entries.size();
      if (own.size > 0) {
         own.oldest = own.entries.values().iterator().next().place();
         this.longest.add(own);
      }
   }

   /** The newest entries that match, newest first, at most {@code limit}. */
   public synchronized List<Entry> newest(Predicate<Entry> filter, int limit) {
      return this.entries.values().stream().flatMap(own -> own.entries.values().stream()).filter(kept -> filter.test(kept.entry()))
         .sorted(Comparator.comparingLong(Kept::place).reversed()).limit(limit).map(Kept::entry).toList();
   }

   /** How many entries match. */
   public synchronized int count(Predicate<Entry> filter) {
      return (int) this.entries.values().stream().flatMap(own -> own.entries.values().stream()).filter(kept -> filter.test(kept.entry())).count();
   }

   /** Empties the history and starts counting anew. @return how many entries there were */
   public synchronized int clear() {
      int before = this.size;
      this.entries.clear();
      this.longest.clear();
      this.counters.clear();
      this.counts.clear();
      this.size = 0;
      this.since = this.clock.getAsLong();
      return before;
   }

   /** When recording started: the proxy start, or the last {@link #clear}. */
   public synchronized long since() {
      return this.since;
   }

   /** Entries for one trigger (by name, ignoring case). */
   public static Predicate<Entry> forTrigger(String name) {
      String wanted = name.toLowerCase(Locale.ROOT);
      return entry -> entry.trigger().toLowerCase(Locale.ROOT).equals(wanted);
   }

   /** Entries for one player (by id). */
   public static Predicate<Entry> forPlayer(UUID id) {
      return entry -> id.equals(entry.playerId());
   }

   /** Every entry. */
   public static Predicate<Entry> all() {
      return entry -> true;
   }
}
