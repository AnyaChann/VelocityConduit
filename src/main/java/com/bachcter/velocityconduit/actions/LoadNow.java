package com.bachcter.velocityconduit.actions;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

/**
 * M43b: what the plugin did in the last hour, in one look: for {@code /velocityconduit load} and the Overview page.
 *
 * @param covered how much time the numbers are about, in milliseconds: an hour, or less when the plugin started later
 * @param runs    how often a command or a trigger started
 * @param nanos   how long the plugin was busy in all, the look at all players included
 * @param waiting how many runs are at a pause now
 * @param clock   how what is due gets on now
 * @param lines   the commands and triggers, what kept the plugin busy the longest first
 * @param look    the look at all players once a second, or null when nothing needed one
 */
public record LoadNow(long covered, long runs, long nanos, long waiting, Later.Load clock, List<Row> lines, LoadBook.Line look) {
   public static final LoadNow NOTHING = new LoadNow(0L, 0L, 0L, 0L, new Later.Load(0, 0, 0), List.of(), null);

   /** @param loaded whether it is there now; it may have been deleted or switched off since it ran */
   public record Row(LoadBook.Line line, boolean loaded) {
      /** The definition it belongs to: a subcommand is part of its command. */
      public String definition() {
         return LoadNow.definition(this.line.kind(), this.line.name());
      }
   }

   private static String definition(LoadBook.Kind kind, String name) {
      int space = kind == LoadBook.Kind.COMMAND ? name.indexOf(' ') : -1;
      return space < 0 ? name : name.substring(0, space);
   }

   /** @param loaded whether a command or trigger of this name is there now */
   public static LoadNow of(LoadBook book, Later.Load clock, BiPredicate<LoadBook.Kind, String> loaded) {
      long runs = 0L;
      long nanos = 0L;
      long waiting = 0L;
      LoadBook.Line look = null;
      List<Row> rows = new ArrayList<>();
      for (LoadBook.Line line : book.lastHour()) {
         nanos += line.nanos();
         if (line.kind() == LoadBook.Kind.LOOK) {
            look = line;
         } else {
            runs += line.runs();
            waiting += line.waiting();
            rows.add(new Row(line, loaded.test(line.kind(), definition(line.kind(), line.name()))));
         }
      }

      return new LoadNow(book.covered(), runs, nanos, waiting, clock, List.copyOf(rows), look);
   }

   /** How much of one processor core that was, 1 for all of it; it can be more, for the work is done side by side. */
   public double share() {
      return this.covered <= 0L ? 0.0 : this.nanos / 1e6 / this.covered;
   }

   /** Whether work that is due has to stand in line because of what is slow. */
   public boolean isHeldUp() {
      return this.clock.behind() > 0 && this.clock.slow() > 0;
   }
}
