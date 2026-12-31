package com.bachcter.velocityconduit.types;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * M43c: the ways to type one command below its name: what stands directly under it, and each of its {@code usages}. A way is
 * a {@link BaseCommand} of its own, so everything that runs, checks or describes a command does it for a way as well.
 *
 * <p>The game and the proxy read a line with a tree of arguments. The tree alone cannot always say which way is meant, when
 * one word fits two of them, so the way is decided here, from the line itself: the most exact one that takes it all.
 */
public final class CommandWays {
   private static final Comparator<BaseCommand> MOST_EXACT = (a, b) -> {
      for (int i = 0; i < Math.min(a.parameters.size(), b.parameters.size()); i++) {
         int exact = kind(a, i).compareTo(kind(b, i));
         if (exact != 0) {
            return exact;
         }
      }

      return 0;
   };

   private CommandWays() {
   }

   private static ArgumentType.Kind kind(BaseCommand way, int index) {
      return way.parameters.get(index).argument().kind();
   }

   /** Every way to type the command, the most exact first; ways that are equally exact as they are written. */
   public static List<BaseCommand> of(BaseCommand command) {
      if (command.usages().isEmpty()) {
         return command.acts() ? List.of(command) : List.of(); // one that only holds subcommands does nothing by itself
      }

      List<BaseCommand> ways = new ArrayList<>();
      if (command.acts()) {
         ways.add(command);
      }

      ways.addAll(command.usages());
      ways.sort(MOST_EXACT);
      return ways;
   }

   /** How many arguments have to be typed at least. */
   public static int fewest(BaseCommand way) {
      int fewest = way.parameters.size();
      while (fewest > 0 && way.parameters.get(fewest - 1).isOptional()) {
         fewest--;
      }

      return fewest;
   }

   private static boolean isOpen(BaseCommand way) {
      return !way.parameters.isEmpty() && kind(way, way.parameters.size() - 1) == ArgumentType.Kind.GREEDY_STRING;
   }

   /** Whether a line of so many words can be this way. */
   private static boolean endsAt(BaseCommand way, int words) {
      return words >= fewest(way) && (words <= way.parameters.size() || isOpen(way));
   }

   private static ArgumentType at(BaseCommand way, int index) {
      return way.parameters.get(Math.min(index, way.parameters.size() - 1)).argument();
   }

   /** Whether a line can be typed that is both ways and nothing in it says which. */
   public static boolean clash(BaseCommand a, BaseCommand b) {
      int longest = Math.max(a.parameters.size(), b.parameters.size());
      for (int words = 0; words <= longest; words++) {
         if (endsAt(a, words) && endsAt(b, words) && all(a, b, words, ArgumentType::clashes)) {
            return true;
         }
      }

      return false;
   }

   /** Whether a line that has got through these arguments may end here, for one of the ways. */
   public static boolean mayEnd(List<BaseCommand> ways, List<CommandParameter> path) {
      for (BaseCommand way : ways) {
         if (endsAt(way, path.size())) {
            boolean meets = true;
            for (int i = 0; i < path.size() && meets; i++) {
               meets = at(way, i).mayMeet(path.get(i).argument());
            }

            if (meets) {
               return true;
            }
         }
      }

      return false;
   }

   private interface Asked {
      boolean of(ArgumentType a, ArgumentType b);
   }

   private static boolean all(BaseCommand a, BaseCommand b, int words, Asked asked) {
      for (int i = 0; i < words; i++) {
         if (!asked.of(at(a, i), at(b, i))) {
            return false;
         }
      }

      return true;
   }

   /**
    * Finds the way that takes the rest of a line.
    *
    * @param command the command, or the subcommand, whose name was just read
    * @param line    the whole line
    * @param from    where its name ends
    */
   public static Reached match(BaseCommand command, String line, int from, ArgumentType.Facts facts) {
      Reached nearest = null;
      List<ArgumentType> asked = new ArrayList<>();
      int farthest = -1;
      for (BaseCommand way : of(command)) {
         Reading reading = new Reading(way, line, from, facts);
         Reached reached = reading.read();
         if (reached.fits()) {
            return reached;
         }

         // what went wrong last says most: "/warp spawn 99" is about the 99
         int far = reading.taken * 2 + (reached.what() == Reached.What.EXTRA ? 0 : 1);
         if (far > farthest) {
            farthest = far;
            nearest = reached;
            asked.clear();
         }

         if (far == farthest && reached.at() != null && !asked.contains(reached.at().argument())) {
            asked.add(reached.at().argument());
         }
      }

      return nearest == null ? new Reached(Reached.What.MISSING, command, Map.of(), null, null, List.of())
         : new Reached(nearest.what(), nearest.command(), nearest.values(), nearest.at(), nearest.typed(), List.copyOf(asked));
   }

   /** What a line is to one of the ways: that it fits, or what is wrong with it. */
   public static Reached read(BaseCommand way, String line, int from, ArgumentType.Facts facts) {
      return new Reading(way, line, from, facts).read();
   }

   private static final class Reading {
      private final BaseCommand way;
      private final StringReader reader;
      private final ArgumentType.Facts facts;
      private final Map<String, String> values = new LinkedHashMap<>();
      private int taken;

      Reading(BaseCommand way, String line, int from, ArgumentType.Facts facts) {
         this.way = way;
         this.reader = new StringReader(line);
         this.reader.setCursor(Math.min(from, line.length()));
         this.facts = facts;
      }

      Reached read() {
         for (CommandParameter parameter : this.way.parameters) {
            if (!this.next()) {
               return this.taken >= fewest(this.way) ? this.is(Reached.What.FITS, null, null) : this.is(Reached.What.MISSING, parameter, null);
            }

            int began = this.reader.getCursor();
            String value = null;
            try {
               value = parameter.argument().take(this.reader, this.facts);
            } catch (CommandSyntaxException e) {
               // said below, with what was typed
            }

            if (value == null || this.reader.canRead() && this.reader.peek() != ' ') {
               return this.is(Reached.What.WRONG, parameter, word(this.reader.getString(), began));
            }

            this.values.put(parameter.name, value);
            this.taken++;
         }

         return this.next() ? this.is(Reached.What.EXTRA, null, this.reader.getRemaining()) : this.is(Reached.What.FITS, null, null);
      }

      private boolean next() {
         if (this.reader.canRead() && this.reader.peek() == ' ') {
            this.reader.skip();
         }

         return this.reader.canRead();
      }

      private Reached is(Reached.What what, CommandParameter at, String typed) {
         return new Reached(what, this.way, this.values, at, typed, List.of());
      }

      private static String word(String line, int from) {
         int end = line.indexOf(' ', from);
         return end < 0 ? line.substring(from) : line.substring(from, end);
      }
   }

   /** Every way of a command and its subcommands, whatever its depth: {@code /warp <place>}, {@code /warp set <place>}. */
   public static List<String> allLines(BaseCommand command, List<BaseCommand> children, String name) {
      return allLines(command, children, name, way -> true);
   }

   /** @param shown which of the ways and subcommands are named; what is below one that is not named is not either */
   public static List<String> allLines(BaseCommand command, List<BaseCommand> children, String name, Predicate<BaseCommand> shown) {
      List<String> lines = new ArrayList<>();
      if (command.acts()) {
         lines.add(line(command, name));
      }

      command.usages().stream().filter(shown).forEach(way -> lines.add(line(way, name)));
      for (BaseCommand child : children) {
         if (shown.test(child)) {
            lines.addAll(allLines(child, child.children(), name + " " + child.name, shown));
         }
      }

      return lines;
   }

   /** How each way is typed, as a player reads it: {@code /warp <place> [who]}. @param name what stands before the arguments, with the '/' */
   public static List<String> lines(BaseCommand command, String name) {
      List<BaseCommand> ways = new ArrayList<>();
      if (command.acts() || command.usages().isEmpty()) {
         ways.add(command);
      }

      ways.addAll(command.usages());
      return ways.stream().map(way -> line(way, name)).toList();
   }

   public static String line(BaseCommand way, String name) {
      return way.parameters.isEmpty() ? name : name + " " + String.join(" ", way.parameters.stream().map(CommandParameter::shown).toList());
   }
}
