package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.state.Notes;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * M44d: how often each trigger ran, failed, was skipped and was stopped in the last 24 hours, 7 days and 30 days. Unlike the
 * entries of {@link RunHistory} these numbers outlive the proxy, and they do not swell: of each trigger there is one row of
 * numbers for every hour of the last day and one for every 6 hours of the last 30 days, about 3 KB, whether it ran once or a
 * million times.
 *
 * <p>In the {@link Notes} each of these parts of time is one note with all its triggers. So only the two that are under way
 * are written again, every half minute, and what is too old goes away as a whole. config.yaml says how long they are kept
 * ({@code state.keep-runs}); with {@code off} nothing is written down.
 */
public final class RunCounts {
   private static final long HOUR = 3_600_000L;
   private static final String BEGINNING = "runs/";
   private static final String SINCE = BEGINNING + "since";
   /** How often what has changed is written; a proxy that is killed loses no more than this. */
   static final long WRITE_MILLIS = 30_000L;
   /** What the names of commands begin with in {@link #sums}. */
   public static final String COMMAND = "/";
   private static final int COLUMNS = 5;
   private static final int LAST = 4;

   /** The longest time there are numbers of. */
   public static final Duration LONGEST = Duration.ofDays(30);

   /** The times someone can look back. */
   public enum Span {
      DAY("24h", 24), WEEK("7d", 7 * 24), MONTH("30d", 30 * 24);

      private final String id;
      private final int hours;

      Span(String id, int hours) {
         this.id = id;
         this.hours = hours;
      }

      public String id() {
         return this.id;
      }

      public long millis() {
         return this.hours * HOUR;
      }

      /** The one with this name; the last 24 hours for any other word. */
      public static Span of(String id) {
         return Arrays.stream(values()).filter(span -> span.id.equals(id)).findFirst().orElse(DAY);
      }
   }

   /** @param last when it last ran within that time (epoch milliseconds), 0 when it did not */
   public record Sum(long ran, long failed, long skipped, long stopped, long last) {
      static final Sum NONE = new Sum(0L, 0L, 0L, 0L, 0L);
   }

   /** The two lengths a part of time has. */
   private enum Grid {
      HOURS("h/", HOUR, 24), QUARTERS("q/", 6 * HOUR, 120);

      private final String beginning;
      private final long millis;
      private final int length;

      Grid(String beginning, long millis, int length) {
         this.beginning = BEGINNING + beginning;
         this.millis = millis;
         this.length = length;
      }

      long part(long moment) {
         return Math.floorDiv(moment, this.millis);
      }
   }

   /** One trigger: for each grid a ring of parts, five numbers each ({@code last} is counted in seconds). */
   private static final class Row {
      private final int[][] numbers = {new int[Grid.HOURS.length * COLUMNS], new int[Grid.QUARTERS.length * COLUMNS]};

      int at(Grid grid, long part) {
         return Math.floorMod(part, grid.length) * COLUMNS;
      }
   }

   private final LongSupplier clock;
   private Supplier<Duration> keep = () -> LONGEST;
   private Notes notes;
   /** By the trigger's name in lower case. */
   private final Map<String, Row> rows = new HashMap<>();
   private final long[] newest = new long[Grid.values().length];
   private final List<Set<Long>> changed = List.of(new HashSet<>(), new HashSet<>());
   private long since;
   private boolean sinceChanged;
   private boolean emptied;
   private boolean moved;
   private long written;
   /** What {@link #keep} said when it was written last. */
   private Duration kept;
   private final Object writing = new Object();

   RunCounts(LongSupplier clock) {
      this.clock = clock;
      long now = clock.getAsLong();
      this.since = now;
      for (Grid grid : Grid.values()) {
         this.newest[grid.ordinal()] = grid.part(now);
      }
   }

   /**
    * Takes over what was written down before, and writes down from now on.
    *
    * @param keep how long the numbers are kept, asked for each time; null for "not beyond the proxy's own life"
    * @throws IOException when the notes cannot be read; the numbers then begin now, and are written all the same
    */
   public void open(Notes notes, Supplier<Duration> keep) throws IOException {
      synchronized (this) {
         this.notes = notes;
         this.keep = keep;
         this.sinceChanged = true;
         this.moved = true;
         this.kept = keep.get();
      }

      if (keep.get() == null) {
         return;
      }

      String began = notes.read(SINCE);
      Map<Grid, Map<Long, String>> found = new HashMap<>();
      for (Grid grid : Grid.values()) {
         Map<Long, String> parts = new HashMap<>();
         for (String name : notes.names(grid.beginning)) {
            Long part = number(name.substring(grid.beginning.length()));
            if (part != null) {
               parts.put(part, notes.read(name));
            }
         }

         found.put(grid, parts);
      }

      synchronized (this) {
         Long earlier = began == null ? null : number(began);
         if (earlier != null && earlier < this.since) {
            this.since = earlier;
            this.sinceChanged = false;
         }

         this.move();
         found.forEach((grid, parts) -> parts.forEach((part, text) -> this.add(grid, part, text)));
      }
   }

   /** Adds one note to the numbers. A damaged one is left out: these are numbers to look at, nothing depends on them. */
   private void add(Grid grid, long part, String text) {
      if (text == null || part > this.newest[grid.ordinal()] || part <= this.newest[grid.ordinal()] - grid.length) {
         return;
      }

      try {
         JsonObject all = JsonParser.parseString(text).getAsJsonObject();
         for (Map.Entry<String, JsonElement> one : all.entrySet()) {
            JsonArray numbers = one.getValue().getAsJsonArray();
            Row row = this.rows.computeIfAbsent(one.getKey(), name -> new Row());
            int[] into = row.numbers[grid.ordinal()];
            int at = row.at(grid, part);
            for (int column = 0; column < COLUMNS; column++) {
               int number = Math.max(0, numbers.get(column).getAsInt());
               into[at + column] = column == LAST ? Math.max(into[at + column], number) : into[at + column] + number;
            }
         }
      } catch (RuntimeException damaged) {
         // as if nothing had run then
      }
   }

   private static Long number(String text) {
      try {
         return Long.parseLong(text.trim());
      } catch (NumberFormatException e) {
         return null;
      }
   }

   /** A command was used: it is counted beside the triggers, with a slash before its name. */
   public void used(String command) {
      this.count(COMMAND + command, 0);
   }

   void ran(String trigger) {
      this.count(trigger, 0);
   }

   void failed(String trigger) {
      this.count(trigger, 1);
   }

   void skipped(String trigger) {
      this.count(trigger, 2);
   }

   void stopped(String trigger) {
      this.count(trigger, 3);
   }

   private synchronized void count(String trigger, int column) {
      long now = this.move();
      Row row = this.rows.computeIfAbsent(trigger.toLowerCase(Locale.ROOT), name -> new Row());
      for (Grid grid : Grid.values()) {
         long part = this.newest[grid.ordinal()];
         int[] numbers = row.numbers[grid.ordinal()];
         int at = row.at(grid, part);
         numbers[at + column]++;
         if (column == 0) {
            numbers[at + LAST] = (int) (now / 1000L);
         }

         this.changed.get(grid.ordinal()).add(part);
      }
   }

   /** Empties the parts that are now used again. A clock that is set back changes nothing: then it goes on in the newest part. */
   private long move() {
      long now = this.clock.getAsLong();
      boolean went = false;
      for (Grid grid : Grid.values()) {
         long part = grid.part(now), before = this.newest[grid.ordinal()];
         if (part <= before) {
            continue;
         }

         went = true;
         this.newest[grid.ordinal()] = part;
         for (long fresh = Math.max(before + 1L, part - grid.length + 1L); fresh <= part; fresh++) {
            for (Row row : this.rows.values()) {
               int at = row.at(grid, fresh);
               Arrays.fill(row.numbers[grid.ordinal()], at, at + COLUMNS, 0);
            }
         }
      }

      if (went) {
         this.moved = true;
         this.rows.values().removeIf(row -> Arrays.stream(row.numbers).allMatch(numbers -> Arrays.stream(numbers).allMatch(number -> number == 0)));
      }

      return now;
   }

   /** What each trigger has done in that time, by its name in lower case; those that did nothing are left out. */
   public synchronized Map<String, Sum> sums(Span span) {
      this.move();
      Map<String, Sum> out = new HashMap<>();
      this.rows.forEach((name, row) -> {
         Sum sum = this.sum(row, span);
         if (!sum.equals(Sum.NONE)) {
            out.put(name, sum);
         }
      });
      return out;
   }

   /** What one trigger has done in that time. */
   public synchronized Sum sum(String trigger, Span span) {
      this.move();
      Row row = this.rows.get(trigger.toLowerCase(Locale.ROOT));
      return row == null ? Sum.NONE : this.sum(row, span);
   }

   private Sum sum(Row row, Span span) {
      Grid grid = span == Span.DAY ? Grid.HOURS : Grid.QUARTERS;
      int[] numbers = row.numbers[grid.ordinal()];
      long[] sum = new long[COLUMNS];
      long newest = this.newest[grid.ordinal()];
      for (long part = newest - Math.min(this.parts(grid), span.millis() / grid.millis) + 1L; part <= newest; part++) {
         int at = row.at(grid, part);
         for (int column = 0; column < COLUMNS; column++) {
            sum[column] = column == LAST ? Math.max(sum[column], numbers[at + column]) : sum[column] + numbers[at + column];
         }
      }

      return new Sum(sum[0], sum[1], sum[2], sum[3], sum[LAST] * 1000L);
   }

   /** How many parts are kept. */
   private long parts(Grid grid) {
      Duration wanted = this.keep.get();
      return wanted == null ? grid.length : Math.max(1L, Math.min(grid.length, wanted.toMillis() / grid.millis));
   }

   /** How far back the numbers go: when counting began, or how long they are kept. */
   public synchronized long since() {
      Duration wanted = this.keep.get();
      return Math.max(this.since, this.clock.getAsLong() - (wanted == null ? LONGEST : wanted).toMillis());
   }

   /** The hour the newest numbers belong to: in the next one, others are too old. */
   public synchronized long hour() {
      this.move();
      return this.newest[Grid.HOURS.ordinal()];
   }

   synchronized void clear() {
      this.move();
      this.rows.clear();
      this.changed.forEach(Set::clear);
      this.since = this.clock.getAsLong();
      this.sinceChanged = true;
      this.emptied = true;
   }

   /** Writes what has changed, at most every half minute. What cannot be written now is tried again the next time. */
   public void flush() throws IOException {
      this.flush(false);
   }

   /** @param now whether it must not wait, because the proxy stops */
   public void flush(boolean now) throws IOException {
      synchronized (this.writing) {
         Map<String, String> texts = new HashMap<>();
         Set<String> gone = new TreeSet<>();
         boolean cleared, looked, began;
         synchronized (this) {
            long moment = this.move();
            if (this.notes == null || !now && Math.abs(moment - this.written) < WRITE_MILLIS) {
               return;
            }

            this.written = moment;
            Duration wanted = this.keep.get();
            if (!java.util.Objects.equals(wanted, this.kept)) {
               // the setting is another one: some are too old now, or all there are have to be written down
               this.moved = true;
               if (this.kept == null) {
                  this.sinceChanged = true;
                  for (Grid grid : Grid.values()) {
                     java.util.stream.LongStream.rangeClosed(this.newest[grid.ordinal()] - grid.length + 1L, this.newest[grid.ordinal()]).forEach(this.changed.get(grid.ordinal())::add);
                  }
               }

               this.kept = wanted;
            }

            cleared = this.emptied;
            looked = this.moved || cleared;
            began = this.sinceChanged;
            this.emptied = this.moved = this.sinceChanged = false;
            if (began && wanted != null) {
               texts.put(SINCE, Long.toString(this.since));
            }

            for (Grid grid : Grid.values()) {
               Set<Long> parts = this.changed.get(grid.ordinal());
               if (wanted != null) {
                  parts.stream().filter(part -> this.isKept(grid, part)).forEach(part -> texts.put(grid.beginning + part, this.text(grid, part)));
               }

               parts.clear();
            }
         }

         try {
            if (looked) {
               gone.addAll(this.tooOld(cleared));
               gone.removeAll(texts.keySet());
            }

            for (String name : gone) {
               this.notes.write(name, null);
            }

            for (Map.Entry<String, String> one : texts.entrySet()) {
               this.notes.write(one.getKey(), one.getValue());
            }
         } catch (IOException | RuntimeException e) {
            synchronized (this) {
               this.emptied |= cleared;
               this.moved |= looked;
               this.sinceChanged |= began;
               for (Grid grid : Grid.values()) {
                  texts.keySet().stream().filter(name -> name.startsWith(grid.beginning))
                     .forEach(name -> this.changed.get(grid.ordinal()).add(Long.valueOf(name.substring(grid.beginning.length()))));
               }
            }

            throw e;
         }
      }
   }

   private boolean isKept(Grid grid, long part) {
      long newest = this.newest[grid.ordinal()];
      return part <= newest && part > newest - this.parts(grid);
   }

   /** The notes that are no longer wanted; all of them when the history was emptied or nothing is to be written down. */
   private Set<String> tooOld(boolean all) throws IOException {
      List<String> names = this.notes.names(BEGINNING);
      Set<String> gone = new TreeSet<>();
      synchronized (this) {
         boolean every = all || this.keep.get() == null;
         for (String name : names) {
            if (every) {
               gone.add(name);
               continue;
            }

            for (Grid grid : Grid.values()) {
               if (name.startsWith(grid.beginning)) {
                  Long part = number(name.substring(grid.beginning.length()));
                  if (part == null || !this.isKept(grid, part)) {
                     gone.add(name);
                  }
               }
            }
         }
      }

      return gone;
   }

   /** One part of time as it is written down: {@code {"name":[ran,failed,skipped,stopped,last]}}. */
   private String text(Grid grid, long part) {
      JsonObject all = new JsonObject();
      this.rows.forEach((name, row) -> {
         int at = row.at(grid, part);
         int[] numbers = Arrays.copyOfRange(row.numbers[grid.ordinal()], at, at + COLUMNS);
         if (Arrays.stream(numbers).anyMatch(number -> number != 0)) {
            JsonArray array = new JsonArray();
            Arrays.stream(numbers).forEach(array::add);
            all.add(name, array);
         }
      });
      return all.toString();
   }
}
