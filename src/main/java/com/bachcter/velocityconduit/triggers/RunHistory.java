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
 */
public final class RunHistory {
   /** The most entries kept, for all triggers together: 1.5 to 3 MB when it is full. */
   public static final int CAPACITY = 5000;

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

   /** What makes two decisions of one trigger the same. */
   private record Key(UUID playerId, String event, Outcome outcome, Text detail) {
   }

   /** An entry and its place among those of all triggers: the higher, the newer. */
   private record Kept(long place, Entry entry) {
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

   /** The entries of each trigger (by its name in lower case), the oldest first. */
   private final Map<String, LinkedHashMap<Key, Kept>> entries = new HashMap<>();
   private int size;
   private long places;
   private long since;

   public RunHistory(LongSupplier clock) {
      this.clock = Objects.requireNonNull(clock);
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
         LinkedHashMap<Key, Kept> own = this.entries.computeIfAbsent(trigger.toLowerCase(Locale.ROOT), name -> new LinkedHashMap<>());
         Kept kept = own.remove(key);
         Entry before = kept == null ? null : kept.entry();
         Entry entry = before == null
            ? new Entry(now, now, 1, trigger, playerId, player, on, outcome, detail)
            : new Entry(before.first(), now, before.count() + 1, trigger, playerId, player == null ? before.player() : player, on, outcome, detail);
         own.put(key, new Kept(++this.places, entry));
         if (before == null && ++this.size > CAPACITY) {
            this.dropOne();
         }
      }
   }

   /** The trigger with the most entries gives up its oldest; between two with equally many, the one that is older. */
   private void dropOne() {
      LinkedHashMap<Key, Kept> most = null;
      for (LinkedHashMap<Key, Kept> own : this.entries.values()) {
         if (most == null || own.size() > most.size() || own.size() == most.size() && oldest(own) < oldest(most)) {
            most = own;
         }
      }

      Iterator<Kept> first = most.values().iterator();
      first.next();
      first.remove();
      this.size--;
      if (most.isEmpty()) {
         this.entries.values().removeIf(Map::isEmpty);
      }
   }

   private static long oldest(LinkedHashMap<Key, Kept> own) {
      return own.values().iterator().next().place();
   }

   /** The newest entries that match, newest first, at most {@code limit}. */
   public synchronized List<Entry> newest(Predicate<Entry> filter, int limit) {
      return this.entries.values().stream().flatMap(own -> own.values().stream()).filter(kept -> filter.test(kept.entry()))
         .sorted(Comparator.comparingLong(Kept::place).reversed()).limit(limit).map(Kept::entry).toList();
   }

   /** How many entries match. */
   public synchronized int count(Predicate<Entry> filter) {
      return (int) this.entries.values().stream().flatMap(own -> own.values().stream()).filter(kept -> filter.test(kept.entry())).count();
   }

   /** Empties the history. @return how many entries there were */
   public synchronized int clear() {
      int before = this.size;
      this.entries.clear();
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
