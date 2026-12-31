package com.bachcter.velocityconduit.types;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.DurationParser;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M43c: what can be typed for one argument of a command, as {@code [name:type]} says: one of the four kinds of text there
 * always were, or something that is checked ({@code number(1-60)}, {@code choice(spawn,shop)}, {@code server} …).
 *
 * @param kind    which of them
 * @param min     the smallest number, or null
 * @param max     the largest number, or null
 * @param choices the words of a choice, in the order they are written; empty for every other kind
 */
public record ArgumentType(Kind kind, BigDecimal min, BigDecimal max, List<String> choices) {
   /** Where {@code number} without a range ends: what every game client since 1.13 knows as a whole number. */
   private static final BigDecimal INT_MIN = BigDecimal.valueOf(Integer.MIN_VALUE);
   private static final BigDecimal INT_MAX = BigDecimal.valueOf(Integer.MAX_VALUE);
   private static final BigDecimal LONG_MIN = BigDecimal.valueOf(Long.MIN_VALUE);
   private static final BigDecimal LONG_MAX = BigDecimal.valueOf(Long.MAX_VALUE);
   private static final Pattern RANGE = Pattern.compile("(-?\\d+(?:\\.\\d+)?)?\\s*(?:\\.\\.|-)\\s*(-?\\d+(?:\\.\\d+)?)?");
   private static final Pattern WRITTEN = Pattern.compile("([A-Za-z_]+)\\s*(?:\\((.*)\\))?", Pattern.DOTALL);

   /**
    * The kinds, the most exact first: when a word fits two ways to type a command, the first of these gets it.
    *
    * <p>{@code anything}: any word will do, so two arguments of such a kind cannot be told apart by what is typed.
    */
   public enum Kind {
      CHOICE("choice", false),
      YES_NO("yes_no", false),
      NUMBER("number", false),
      DECIMAL("decimal", false),
      DURATION("duration", false),
      SERVER("server", false),
      KNOWN_PLAYER("known_player", false),
      PLAYER("player", true),
      WORD("word", true),
      STRING("string", true),
      GREEDY_STRING("greedy_string", true);

      public final String id;
      public final boolean anything;

      Kind(String id, boolean anything) {
         this.id = id;
         this.anything = anything;
      }

      /** Whether it says something in brackets: a range, or the words to choose from. */
      public boolean takesMore() {
         return this == CHOICE || this == NUMBER || this == DECIMAL;
      }

      public static Kind of(String id) {
         String wanted = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
         for (Kind kind : values()) {
            if (kind.id.equals(wanted)) {
               return kind;
            }
         }

         return null;
      }
   }

   /** What only the proxy knows: which servers there are, and who has ever been on it. */
   public interface Facts {
      /** Nobody is asked: every word may be right. The dry run in an editor reads nothing from the proxy. */
      Facts ANY = new Facts() {
         @Override
         public String server(String typed) {
            return typed;
         }

         @Override
         public String player(String typed) {
            return typed;
         }
      };

      /** The server's name as it is written in velocity.toml, or null when there is none. */
      String server(String typed);

      /** The player's name, or null when nobody of that name has been here. */
      String player(String typed);
   }

   /** What came out of reading a type: the type, or what is wrong with it (null when there is no such type). */
   public record Read(ArgumentType type, Text wrong) {
   }

   private static final List<String> YES_NO = List.of("yes", "no");

   public ArgumentType {
      choices = List.copyOf(choices);
   }

   public static ArgumentType of(Kind kind) {
      return new ArgumentType(kind, null, null, kind == Kind.YES_NO ? YES_NO : List.of());
   }

   /** Reads {@code number(1-60)}, {@code choice(a,b)}, {@code word} …; never null. */
   public static Read read(String written) {
      Matcher matcher = WRITTEN.matcher(written == null ? "" : written.trim());
      Kind kind = matcher.matches() ? Kind.of(matcher.group(1)) : null;
      if (kind == null) {
         return new Read(null, null);
      }

      String more = matcher.group(2);
      if (more == null) {
         return kind == Kind.CHOICE ? new Read(null, Text.of("diag.argument.choiceEmpty")) : new Read(of(kind), null);
      }

      return switch (kind) {
         case CHOICE -> choice(more);
         case NUMBER, DECIMAL -> range(kind, more);
         default -> new Read(null, Text.of("diag.argument.takesNothing", "type", kind.id));
      };
   }

   private static Read choice(String more) {
      Set<String> words = new LinkedHashSet<>();
      for (String part : more.split(",")) {
         String word = part.trim();
         if (word.isEmpty()) {
            continue;
         }

         if (!word.chars().allMatch(letter -> StringReader.isAllowedInUnquotedString((char)letter))) {
            return new Read(null, Text.of("diag.argument.choiceWord", "word", word));
         }

         if (words.stream().anyMatch(word::equalsIgnoreCase)) {
            return new Read(null, Text.of("diag.argument.choiceTwice", "word", word));
         }

         words.add(word);
      }

      return words.isEmpty() ? new Read(null, Text.of("diag.argument.choiceEmpty")) : new Read(new ArgumentType(Kind.CHOICE, null, null, new ArrayList<>(words)), null);
   }

   private static Read range(Kind kind, String more) {
      Matcher matcher = RANGE.matcher(more.trim());
      if (!matcher.matches() || matcher.group(1) == null && matcher.group(2) == null) {
         return new Read(null, Text.of("diag.argument.range", "type", kind.id, "range", more.trim()));
      }

      BigDecimal min = matcher.group(1) == null ? null : new BigDecimal(matcher.group(1));
      BigDecimal max = matcher.group(2) == null ? null : new BigDecimal(matcher.group(2));
      if (min != null && max != null && min.compareTo(max) > 0) {
         return new Read(null, Text.of("diag.argument.rangeTurned", "min", min.toPlainString(), "max", max.toPlainString()));
      }

      if (kind == Kind.NUMBER && (notWhole(min) || notWhole(max))) {
         return new Read(null, Text.of("diag.argument.rangeWhole", "range", more.trim()));
      }

      return new Read(new ArgumentType(kind, min, max, List.of()), null);
   }

   private static boolean notWhole(BigDecimal number) {
      return number != null && (number.stripTrailingZeros().scale() > 0 || number.compareTo(LONG_MIN) < 0 || number.compareTo(LONG_MAX) > 0);
   }

   /** As it is written in a command: {@code number(1-60)}. */
   public String written() {
      return switch (this.kind) {
         case CHOICE -> "choice(" + String.join(",", this.choices) + ")";
         case NUMBER, DECIMAL -> this.min == null && this.max == null ? this.kind.id : this.kind.id + "(" + this.range() + ")";
         default -> this.kind.id;
      };
   }

   /** {@code 1-60}, {@code 1-} or {@code -60}…: the range as it is written; empty without one. */
   public String range() {
      if (this.min == null && this.max == null) {
         return "";
      }

      String dash = this.max != null && this.max.signum() < 0 || this.min == null ? ".." : "-";
      return (this.min == null ? "" : this.min.toPlainString()) + dash + (this.max == null ? "" : this.max.toPlainString());
   }

   /** The words it offers by itself, whatever the proxy looks like. */
   public List<String> offers() {
      return this.kind == Kind.DURATION ? List.of("30s", "10m", "1h", "1d") : this.choices;
   }

   private boolean isWide() {
      return this.min != null && this.min.compareTo(INT_MIN) < 0 || this.max != null && this.max.compareTo(INT_MAX) > 0;
   }

   /** What the game itself checks while somebody types; what it cannot check is a word to it. */
   com.mojang.brigadier.arguments.ArgumentType<?> inGame() {
      return switch (this.kind) {
         case NUMBER -> this.isWide()
            ? LongArgumentType.longArg(this.min == null ? Long.MIN_VALUE : this.min.longValue(), this.max == null ? Long.MAX_VALUE : this.max.longValue())
            : IntegerArgumentType.integer(this.min == null ? Integer.MIN_VALUE : this.min.intValue(), this.max == null ? Integer.MAX_VALUE : this.max.intValue());
         case DECIMAL -> DoubleArgumentType.doubleArg(this.min == null ? -Double.MAX_VALUE : this.min.doubleValue(), this.max == null ? Double.MAX_VALUE : this.max.doubleValue());
         case GREEDY_STRING -> StringArgumentType.greedyString();
         case STRING -> StringArgumentType.string();
         default -> StringArgumentType.word();
      };
   }

   /**
    * Reads one argument where the reader stands, by the very rules the proxy reads it with.
    *
    * @return the value the actions get, or null when what stands there is not of this type
    */
   public String take(StringReader reader, Facts facts) throws CommandSyntaxException {
      Object typed = this.inGame().parse(reader);
      String text = String.valueOf(typed);
      return switch (this.kind) {
         case CHOICE, YES_NO -> this.choices.stream().filter(text::equalsIgnoreCase).findFirst().orElse(null);
         case DECIMAL -> new BigDecimal(text).stripTrailingZeros().toPlainString();
         case DURATION -> DurationParser.parse(text) == null ? null : text.toLowerCase(Locale.ROOT);
         case SERVER -> facts.server(text);
         case KNOWN_PLAYER -> facts.player(text);
         default -> text;
      };
   }

   /** Whether this whole text would do, as a default value for instance. */
   public boolean fits(String text) {
      StringReader reader = new StringReader(text);
      try {
         return this.take(reader, Facts.ANY) != null && !reader.canRead();
      } catch (CommandSyntaxException e) {
         return false;
      }
   }

   /** Whether one word can be right for both. */
   public boolean mayMeet(ArgumentType other) {
      if (this.kind.anything || other.kind.anything) {
         return true;
      }

      if (!this.choices.isEmpty()) {
         return this.choices.stream().anyMatch(other::fits);
      }

      if (!other.choices.isEmpty()) {
         return other.mayMeet(this);
      }

      boolean number = this.isNumber();
      if (number && other.isNumber()) {
         return (this.min == null || other.max == null || this.min.compareTo(other.max) <= 0) && (other.min == null || this.max == null || other.min.compareTo(this.max) <= 0);
      }

      // a length of time has a unit, a number has none
      return !(number && other.kind == Kind.DURATION || this.kind == Kind.DURATION && other.isNumber());
   }

   private boolean isNumber() {
      return this.kind == Kind.NUMBER || this.kind == Kind.DECIMAL;
   }

   /** Whether nothing that is typed can say which of the two is meant. */
   public boolean clashes(ArgumentType other) {
      if (this.kind.anything && other.kind.anything) {
         return true;
      }

      if (this.kind == Kind.KNOWN_PLAYER && other.kind == Kind.PLAYER || this.kind == Kind.PLAYER && other.kind == Kind.KNOWN_PLAYER) {
         return true;
      }

      boolean chosen = !this.choices.isEmpty() && !other.choices.isEmpty();
      return (this.kind == other.kind || chosen) && this.mayMeet(other);
   }

   /** The kinds as they are written, for the message about one that does not exist. */
   public static List<String> ids() {
      return Arrays.stream(Kind.values()).map(kind -> kind.id).toList();
   }
}
