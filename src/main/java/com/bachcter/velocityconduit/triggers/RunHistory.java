package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.i18n.Text;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * M20: what the trigger runtime decided, recently. Each entry says that a trigger ran, was skipped (and why), had an
 * action fail, or had its chain stopped, for which player (or for the proxy) and on which event.
 *
 * <p>Memory only and bounded: at most {@link #CAPACITY} entries, the oldest dropped first. A decision identical to one
 * already kept (same trigger, player, event, outcome and detail) is merged into it: its count goes up, its time becomes
 * now and it moves to the newest position. So a trigger skipped for the same player and the same reason every minute
 * takes one entry, not hundreds, and cannot push everything else out. Thread-safe; recording is a map update.
 */
public final class RunHistory {
   /** The most entries kept. */
   public static final int CAPACITY = 500;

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

   private record Key(String trigger, UUID playerId, String event, Outcome outcome, Text detail) {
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
   private final LinkedHashMap<Key, Entry> entries = new LinkedHashMap<>();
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
      Key key = new Key(trigger.toLowerCase(Locale.ROOT), playerId, on, outcome, detail);
      synchronized (this) {
         Entry before = this.entries.remove(key);
         Entry entry = before == null
            ? new Entry(now, now, 1, trigger, playerId, player, on, outcome, detail)
            : new Entry(before.first(), now, before.count() + 1, trigger, playerId, player == null ? before.player() : player, on, outcome, detail);
         this.entries.put(key, entry);
         if (this.entries.size() > CAPACITY) {
            Iterator<Key> oldest = this.entries.keySet().iterator();
            oldest.next();
            oldest.remove();
         }
      }
   }

   /** The newest entries that match, newest first, at most {@code limit}. */
   public synchronized List<Entry> newest(Predicate<Entry> filter, int limit) {
      List<Entry> all = new ArrayList<>(this.entries.values());
      List<Entry> out = new ArrayList<>();
      for (int index = all.size() - 1; index >= 0 && out.size() < limit; index--) {
         Entry entry = all.get(index);
         if (filter.test(entry)) {
            out.add(entry);
         }
      }

      return out;
   }

   /** How many entries match. */
   public synchronized int count(Predicate<Entry> filter) {
      int matching = 0;
      for (Entry entry : this.entries.values()) {
         if (filter.test(entry)) {
            matching++;
         }
      }

      return matching;
   }

   /** Empties the history. @return how many entries there were */
   public synchronized int clear() {
      int size = this.entries.size();
      this.entries.clear();
      this.since = this.clock.getAsLong();
      return size;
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
