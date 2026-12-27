package com.bachcter.velocityconduit.animation;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;

/** For {@code M41AnimationCheck}: what a moment of an animation looks like, as {@code animation-runtime.cjs} writes it down. */
public final class AnimationPeek {
   private static final long LONGEST = 40_000L;
   private final AnimationScene scene;

   public AnimationPeek(Animation animation, Words words) {
      this.scene = animation.scene(words);
   }

   public long lasts() {
      return this.scene.lasts();
   }

   /** Every line at one moment. */
   public String moment(long time) {
      StringBuilder out = new StringBuilder().append(time).append(':');
      for (int at = 0; at < this.scene.lines().size(); at++) {
         out.append(at == 0 ? "" : "|").append(drawn(this.scene.lines().get(at), time));
      }
      return out.toString();
   }

   private static String drawn(AnimationLine line, long time) {
      Frame frame = line.at(time - line.from());
      if (frame == null) {
         return "-";
      }

      StringBuilder out = new StringBuilder(number(frame.width())).append(',').append(Math.round(frame.alpha() * 1_000_000.0)).append(',').append(Math.round(line.progress(time - line.from(), frame) * 1_000_000.0));
      for (Letter letter : frame.letters()) {
         out.append(';').append(letter.sign()).append(',').append(number(letter.x() * 2.0)).append(',').append(letter.colour()).append(',')
            .append((letter.bold() ? 1 : 0) + has(letter, "ITALIC", 2) + has(letter, "UNDERLINED", 4) + has(letter, "STRIKETHROUGH", 8) + (letter.hidden() ? 16 : 0));
      }
      return out.toString();
   }

   private static int has(Letter letter, String decoration, int bit) {
      return letter.style().hasDecoration(TextDecoration.valueOf(decoration)) ? bit : 0;
   }

   /** As JavaScript writes it: no ".0" after a whole number. */
   private static String number(double value) {
      return value == Math.rint(value) ? String.valueOf((long)value) : String.valueOf(value);
   }

   public int lines() {
      return this.scene.lines().size();
   }

   public LineSettings.Place show(int line) {
      return this.scene.lines().get(line).show();
   }

   /** How bright the game itself lets it be then; -1 when the line is not seen. */
   public double alpha(int line, long time) {
      Frame frame = this.scene.lines().get(line).at(time - this.scene.lines().get(line).from());
      return frame == null ? -1.0 : frame.alpha();
   }

   /** How full its boss bar is. */
   public double progress(int line, long time) {
      AnimationLine one = this.scene.lines().get(line);
      return one.progress(time - one.from(), one.at(time - one.from()));
   }

   /** When which sound is heard, a line each. */
   public String sounds() {
      record Heard(long at, String text) {
      }
      List<Heard> heard = new ArrayList<>();
      for (AnimationLine line : this.scene.lines()) {
         for (long time = 0L; time <= Math.min(this.scene.lasts(), LONGEST); time += Sentence.TICK) {
            for (AnimationLine.Cue cue : line.sounds(time == 0L ? -1L : time - Sentence.TICK, time)) {
               heard.add(new Heard(time + line.from(), (time + line.from()) + " " + cue.sound() + " " + number(cue.pitch())));
            }
         }
      }
      heard.sort(java.util.Comparator.comparingLong(Heard::at));
      return String.join("\n", heard.stream().filter(one -> one.at() <= LONGEST).map(Heard::text).toList());
   }

   /** What the game is sent for each line at one moment; null for a line that is not seen then. */
   public List<Component> sent(long time) {
      List<Component> texts = new ArrayList<>();
      for (AnimationLine line : this.scene.lines()) {
         Frame frame = line.at(time - line.from());
         texts.add(frame == null ? null : Letters.text(frame));
      }
      return texts;
   }

   /** The letters of a text without its spaces, where the game draws them from its left edge, and how wide it is. */
   public static String read(Component text) {
      return written(Letters.of(text), Math.ceil(Letters.length(Letters.of(text))));
   }

   /** The same for what a moment is made of. */
   public String made(int line, long time) {
      Frame frame = this.scene.lines().get(line).at(time - this.scene.lines().get(line).from());
      return written(frame.letters(), frame.width());
   }

   private static String written(List<Letter> letters, double width) {
      StringBuilder out = new StringBuilder();
      for (Letter letter : letters) {
         if (!letter.space()) {
            out.append(Character.toString(letter.sign())).append(' ').append(number(letter.x())).append(' ').append(Integer.toHexString(letter.colour())).append(' ')
               .append(letter.style().decoration(TextDecoration.OBFUSCATED, TextDecoration.State.NOT_SET)).append(letter.hidden()).append('\n');
         }
      }
      return out.append(number(width)).toString();
   }
}
