package com.bachcter.velocityconduit.actions;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * M43b: what the definitions cost the proxy: how often each one ran in the last hour, how long the plugin was busy with it,
 * what was slowed down, and how many runs wait at a pause now. Kept in memory only, a few hundred bytes for each definition
 * that runs at all.
 */
public final class LoadBook {
   /** The last hour in parts; the oldest one falls out as a new one begins. */
   static final int PARTS = 12;
   static final long PART_MILLIS = 5 * 60_000L;
   /** So many definitions are kept while they do nothing; then those that did nothing for an hour are forgotten. */
   private static final int QUIET = 2_000;

   public enum Kind {
      COMMAND,
      TRIGGER,
      /** The look at everybody once a second, for {@code conditions_met}, {@code interval} and {@code schedule}. */
      LOOK
   }

   private static final LoadBook ALL = new LoadBook(System::currentTimeMillis, System::nanoTime);
   /** All time of this thread that is written down for some definition: so a trigger does not count the ones it starts. */
   private static final ThreadLocal<long[]> WRITTEN = ThreadLocal.withInitial(() -> new long[1]);

   private final LongSupplier millis;
   private final LongSupplier nanos;
   private final Map<String, Entry> entries = new ConcurrentHashMap<>();
   /** Told of every command that starts (M44d, for the numbers of longer than an hour). */
   private volatile java.util.function.Consumer<String> commands = name -> { };
   private final long began;

   public LoadBook(LongSupplier millis, LongSupplier nanos) {
      this.millis = millis;
      this.nanos = nanos;
      this.began = millis.getAsLong();
   }

   /** The one all commands and triggers are written into. */
   public static LoadBook all() {
      return ALL;
   }

   public void onCommand(java.util.function.Consumer<String> told) {
      this.commands = told;
   }

   public Entry of(Kind kind, String name) {
      Entry entry = this.entries.get(key(kind, name));
      if (entry != null) {
         return entry;
      }

      if (this.entries.size() >= QUIET) {
         this.forgetQuiet();
      }

      return this.entries.computeIfAbsent(key(kind, name), key -> new Entry(kind, name));
   }

   private static String key(Kind kind, String name) {
      return kind.ordinal() + name.toLowerCase(Locale.ROOT);
   }

   private void forgetQuiet() {
      long part = this.part();
      this.entries.values().removeIf(entry -> entry.isQuiet(part));
   }

   private long part() {
      return Math.floorDiv(this.millis.getAsLong(), PART_MILLIS);
   }

   /**
    * One definition in the last hour.
    *
    * @param runs    how often it started
    * @param nanos   how long the plugin was busy with it in all; what it started elsewhere is not in it
    * @param longest how long it was busy in one go at the most
    * @param slowed  how often it had to wait, because it called itself again and again without a pause
    * @param waiting how many of its runs are at a pause now
    */
   public record Line(Kind kind, String name, long runs, long nanos, long longest, long slowed, int waiting) {
   }

   /** Everything that ran in the last hour or is still under way, what kept the plugin busy the longest first. */
   public List<Line> lastHour() {
      long part = this.part();
      List<Line> lines = new ArrayList<>();
      this.entries.values().forEach(entry -> {
         Line line = entry.line(part);
         if (line.runs() > 0L || line.nanos() > 0L || line.waiting() > 0) {
            lines.add(line);
         }
      });
      lines.sort(java.util.Comparator.comparingLong(Line::nanos).reversed().thenComparing(Line::name));
      return lines;
   }

   /** How much time {@link #lastHour} is about, in milliseconds: nearly an hour, or less when the plugin started later. */
   public long covered() {
      long now = this.millis.getAsLong();
      return Math.max(1L, now - Math.max(this.began, (this.part() - PARTS + 1L) * PART_MILLIS));
   }

   public final class Entry {
      private final Kind kind;
      private final String name;
      private final long[] runs = new long[PARTS];
      private final long[] busy = new long[PARTS];
      private final long[] longest = new long[PARTS];
      private final long[] slowed = new long[PARTS];
      /** The part of time the newest numbers belong to. */
      private long newest;
      private int waiting;

      private Entry(Kind kind, String name) {
         this.kind = kind;
         this.name = name;
         this.newest = LoadBook.this.part();
      }

      /** It started. */
      public void ran() {
         synchronized (this) {
            this.runs[this.turn(LoadBook.this.part())]++;
         }

         if (this.kind == Kind.COMMAND) {
            LoadBook.this.commands.accept(this.name);
         }
      }

      /** It had to wait, because it called itself again and again without a pause. */
      public void slowed() {
         synchronized (this) {
            this.slowed[this.turn(LoadBook.this.part())]++;
         }
      }

      /** One of its runs has come to a pause. */
      public synchronized void waits() {
         this.waiting++;
      }

      /** That pause is over, one way or the other. */
      public synchronized void goesOn() {
         this.waiting--;
      }

      /** The plugin begins to work for it on this thread. @return what {@link #end} needs to know */
      public long begin() {
         return LoadBook.this.nanos.getAsLong() - WRITTEN.get()[0];
      }

      /** The work on this thread is done, for now. */
      public void end(long began) {
         long[] written = WRITTEN.get();
         long own = Math.max(0L, LoadBook.this.nanos.getAsLong() - written[0] - began);
         written[0] += own;
         synchronized (this) {
            int at = this.turn(LoadBook.this.part());
            this.busy[at] += own;
            this.longest[at] = Math.max(this.longest[at], own);
         }
      }

      /** Where the numbers of this part of time belong, with what is older than an hour gone. */
      private int turn(long part) {
         if (part > this.newest) {
            for (long at = Math.max(this.newest + 1L, part - PARTS + 1L); at <= part; at++) {
               int old = (int)Math.floorMod(at, (long)PARTS);
               this.runs[old] = 0L;
               this.busy[old] = 0L;
               this.longest[old] = 0L;
               this.slowed[old] = 0L;
            }

            this.newest = part;
         }

         return (int)Math.floorMod(this.newest, (long)PARTS);
      }

      private synchronized boolean isQuiet(long part) {
         return part - this.newest >= PARTS && this.waiting == 0;
      }

      private synchronized Line line(long part) {
         this.turn(part);
         long runs = 0L;
         long busy = 0L;
         long longest = 0L;
         long slowed = 0L;
         for (int at = 0; at < PARTS; at++) {
            runs += this.runs[at];
            busy += this.busy[at];
            longest = Math.max(longest, this.longest[at]);
            slowed += this.slowed[at];
         }

         return new Line(this.kind, this.name, runs, busy, longest, slowed, this.waiting);
      }
   }
}
