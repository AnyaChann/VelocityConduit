package com.bachcter.velocityconduit.animation;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * What the ways and looks of an animation do with letters: their places, their colours, and how they become a text again.
 * The same sums are in {@code web/js/animation.js}; {@code M41AnimationCheck} compares what comes out of both.
 */
final class Letters {
   private Letters() {
   }

   // ---- a text, letter by letter

   /** The letters of one line of text beside each other; a line break in it is a space. */
   static List<Letter> of(Component text) {
      List<Letter> letters = new ArrayList<>();
      add(text, Style.empty(), letters);
      return put(letters);
   }

   private static void add(Component text, Style around, List<Letter> letters) {
      Style style = text.style().merge(around, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
      int colour = style.color() == null ? Letter.WHITE : style.color().value();
      Style look = style.color(null).clickEvent(null).hoverEvent(null).insertion(null);
      boolean hidden = look.hasDecoration(TextDecoration.OBFUSCATED);
      if (text instanceof TextComponent words) {
         words.content().codePoints().forEach(sign -> letters.add(new Letter(sign == '\n' ? ' ' : sign, 0.0, colour, look, hidden, null)));
      } else {
         letters.add(new Letter(Letter.PIECE, 0.0, colour, look, hidden, text.children(List.of()).style(look)));
      }
      for (Component child : text.children()) {
         add(child, style, letters);
      }
   }

   /** The letters one after another, from the left edge. */
   static List<Letter> put(List<Letter> letters) {
      List<Letter> out = new ArrayList<>(letters.size());
      double at = 0.0;
      for (Letter letter : letters) {
         out.add(letter.at(at));
         at += letter.wide();
      }
      return out;
   }

   /** Where the last letter ends. */
   static double length(List<Letter> letters) {
      return letters.isEmpty() ? 0.0 : letters.get(letters.size() - 1).end();
   }

   static List<Letter> moved(List<Letter> letters, double by) {
      return by == 0.0 ? letters : each(letters, letter -> letter.at(letter.x() + by));
   }

   static List<Letter> each(List<Letter> letters, UnaryOperator<Letter> change) {
      List<Letter> out = new ArrayList<>(letters.size());
      for (Letter letter : letters) {
         out.add(change.apply(letter));
      }
      return out;
   }

   // ---- colours

   /** {@code part} of the way from one colour to another. */
   static int mix(int from, int to, double part) {
      return shade(tone(from, 16) + (tone(to, 16) - tone(from, 16)) * part, tone(from, 8) + (tone(to, 8) - tone(from, 8)) * part, tone(from, 0) + (tone(to, 0) - tone(from, 0)) * part);
   }

   /** Whether two colours are so much alike that one would hardly be seen on the other. */
   static boolean alike(int one, int other) {
      return Math.max(Math.abs(tone(one, 16) - tone(other, 16)), Math.max(Math.abs(tone(one, 8) - tone(other, 8)), Math.abs(tone(one, 0) - tone(other, 0)))) < 90;
   }

   /** The colour at {@code part} (0 to 1) of a row of colours that run into each other. */
   static int gradient(int[] stops, double part) {
      double at = Math.max(0.0, Math.min(1.0, part)) * (stops.length - 1);
      int stop = (int)Math.min(Math.floor(at), stops.length - 2);
      return mix(stops[stop], stops[stop + 1], at - stop);
   }

   /** The colour at {@code part} (0 to 1) of the rainbow. */
   static int rainbow(double part) {
      double at = (part % 1.0 + 1.0) % 1.0 * 6.0;
      double f = at - Math.floor(at);
      double q = 1.0 - f;
      return switch ((int)Math.floor(at) % 6) {
         case 0 -> shade(255.0, f * 255.0, 0.0);
         case 1 -> shade(q * 255.0, 255.0, 0.0);
         case 2 -> shade(0.0, 255.0, f * 255.0);
         case 3 -> shade(0.0, q * 255.0, 255.0);
         case 4 -> shade(f * 255.0, 0.0, 255.0);
         default -> shade(255.0, 0.0, q * 255.0);
      };
   }

   private static int tone(int colour, int shift) {
      return colour >> shift & 255;
   }

   private static int shade(double red, double green, double blue) {
      return whole(red) << 16 | whole(green) << 8 | whole(blue);
   }

   private static int whole(double tone) {
      return (int)Math.max(0L, Math.min(255L, Math.round(tone)));
   }

   /** The same number for the same two numbers, here and on the page: nothing is by chance. */
   static long chance(int a, int b) {
      int h = (a + 1) * 374761393 + (b + 1) * 668265263;
      h = (h ^ h >>> 13) * 1274126177;
      return Integer.toUnsignedLong(h ^ h >>> 16);
   }

   // ---- on their places, with spaces

   /**
    * Only spaces can hold a place free, 4 pixels each or 5 in bold: 1, 2, 3, 6, 7 and 11 pixels cannot be made. So a letter
    * stands a pixel beside its place for a moment while others are missing.
    */
   static int gap(double pixels) {
      int gap = (int)Math.floor(pixels);
      return gap < 3 ? 0 : gap == 3 ? 4 : gap == 6 ? 5 : gap == 7 ? 8 : gap == 11 ? 10 : gap;
   }

   /** The letters where spaces can really put them, and how wide the text then is with what is free at both ends. */
   static Frame placed(Frame frame) {
      double low = frame.letters().isEmpty() ? 0.0 : Math.min(0.0, frame.letters().get(0).x());
      double at = low;
      List<Letter> out = new ArrayList<>(frame.letters().size());
      for (Letter letter : frame.letters()) {
         double x = at + gap(letter.x() - at);
         at = x + letter.wide();
         out.add(letter.at(x - low));
      }
      return new Frame(out, Math.ceil(at - low + gap(Math.max(at, frame.width() - low) - at)), frame.alpha(), frame.left());
   }

   /** What the game is sent for a {@link #placed} frame: neighbours that look the same in one piece, and spaces for what is free. */
   static Component text(Frame frame) {
      Writer writer = new Writer();
      double at = 0.0;
      for (Letter letter : frame.letters()) {
         writer.free(gap(letter.x() - at));
         writer.letter(letter);
         at = letter.end();
      }
      writer.free(gap(frame.width() - at));
      return writer.done();
   }

   private static final class Writer {
      private static final Style BOLD = Style.style(TextDecoration.BOLD);
      private final List<Component> pieces = new ArrayList<>();
      private final StringBuilder words = new StringBuilder();
      private Style style = Style.empty();
      private Style look;
      private int colour;
      private boolean hidden;

      private void letter(Letter letter) {
         if (letter.piece() != null) {
            this.flush();
            this.look = null;
            Component piece = letter.piece().color(letter.colour() == Letter.WHITE ? null : TextColor.color(letter.colour()));
            this.pieces.add(letter.hidden() ? piece.decorate(TextDecoration.OBFUSCATED) : piece);
            return;
         }

         // the colour of a space is not seen, unless there is a line under it or through it
         boolean joins = this.look != null && this.words.length() > 0 && this.hidden == letter.hidden() && (this.look == letter.style() || this.look.equals(letter.style()))
            && (this.colour == letter.colour() || letter.space() && !lined(letter.style()));
         if (!joins) {
            // spaces that stand before a letter go into its piece where they are as wide there
            if (this.look != null || letter.style().font() != null || lined(letter.style()) || letter.bold() != this.style.hasDecoration(TextDecoration.BOLD)) {
               this.flush();
            }
            this.look = letter.style();
            this.colour = letter.colour();
            this.hidden = letter.hidden();
            Style style = this.colour == Letter.WHITE ? this.look : this.look.color(TextColor.color(this.colour));
            this.style = this.hidden ? style.decorate(TextDecoration.OBFUSCATED) : style;
         }
         this.words.appendCodePoint(letter.sign());
      }

      private void free(int pixels) {
         if (pixels <= 0) {
            return;
         }

         int bold = 0;
         while (bold < 3 && (pixels - 5 * bold) % 4 != 0) {
            bold++;
         }
         this.spaces(bold, true);
         this.spaces((pixels - 5 * bold) / 4, false);
      }

      private void spaces(int count, boolean bold) {
         if (count <= 0) {
            return;
         }

         // in the piece before them where they are as wide there
         boolean joins = this.words.length() > 0 && this.style.hasDecoration(TextDecoration.BOLD) == bold && this.style.font() == null && !lined(this.style);
         if (!joins) {
            this.flush();
            this.style = bold ? BOLD : Style.empty();
            this.look = null;
         }
         this.words.append(" ".repeat(count));
      }

      private static boolean lined(Style style) {
         return style.hasDecoration(TextDecoration.UNDERLINED) || style.hasDecoration(TextDecoration.STRIKETHROUGH);
      }

      private void flush() {
         if (this.words.length() > 0) {
            this.pieces.add(Component.text(this.words.toString(), this.style));
            this.words.setLength(0);
         }
      }

      private Component done() {
         this.flush();
         return this.pieces.isEmpty() ? Component.empty() : this.pieces.size() == 1 ? this.pieces.get(0) : Component.text().append(this.pieces).build();
      }
   }
}
