package com.bachcter.velocityconduit.animation;

import com.bachcter.velocityconduit.animation.LineSettings.Look;
import com.bachcter.velocityconduit.animation.LineSettings.Place;
import java.util.ArrayList;
import java.util.List;

/** One line at one place: its sentences one after another, or the frames somebody drew. */
final class AnimationLine {
   /** A sentence, or one frame that somebody drew. */
   interface Part {
      long lasts();

      boolean empty();

      double width();

      Frame at(long time, boolean softIn, boolean softOut);

      /** Whether nothing changes between two moments of it. */
      boolean rests(long before, long now);
   }

   /** A sound, at so many milliseconds of a round. */
   record Cue(long at, String sound, float pitch) {
   }

   private record Found(int part, long time) {
   }

   private final LineSettings settings;
   private final double[] widths;
   private final List<Part> parts;
   private final long from;
   private final long round;
   private final long lasts;
   private final double width;
   private final boolean counts;
   private final List<Cue> cues;
   private boolean softIn;
   private boolean softOut;

   /**
    * @param widths how wide the frames of the line are, where that is known already, else null; NaN for one that is not
    * @param before the line with the values it had until now, whose times it keeps; null for a line that begins
    */
   AnimationLine(LineSettings settings, Words words, double[] widths, AnimationLine before) {
      this.settings = settings;
      this.widths = widths;
      this.from = Sentence.ticks(settings.after());
      this.parts = new ArrayList<>();
      if (settings.drawn()) {
         for (int at = 0; at < settings.frames().size(); at++) {
            this.parts.add(new Drawing(this, settings.frames().get(at), words, widths == null ? Double.NaN : widths[at]));
         }
      } else {
         for (String text : settings.text().split("\n")) {
            if (!text.isBlank()) {
               this.parts.add(new Sentence(text, settings, words, before == null ? null : ((Sentence)before.parts.get(this.parts.size())).ends()));
            }
         }
      }
      this.round = this.parts.stream().mapToLong(Part::lasts).sum();
      this.lasts = Math.min(this.round * settings.times(), AnimationScene.LONGEST);
      this.width = this.parts.stream().mapToDouble(Part::width).max().orElse(0.0);
      this.counts = this.parts.stream().anyMatch(part -> part instanceof Sentence sentence && sentence.counts());
      this.cues = this.cues();
      this.softIn = before != null && before.softIn;
      this.softOut = before != null && before.softOut;
   }

   /** The same line with values that have changed. */
   AnimationLine with(Words words) {
      return new AnimationLine(this.settings, words, this.widths, this);
   }

   private List<Cue> cues() {
      List<Cue> cues = new ArrayList<>();
      long begin = 0L;
      for (Part part : this.parts) {
         if (part instanceof Sentence sentence) {
            long there = sentence.ends()[0];
            if (this.settings.inSound() != null && there > 0L) {
               for (long step : sentence.steps()) {
                  cues.add(new Cue(begin + step, this.settings.inSound(), 1.0F));
               }
            }
            if (this.settings.countSound() != null && sentence.counts()) {
               long stays = sentence.ends()[1] - there;
               for (long second = 0L; second <= stays; second += 1_000L) {
                  cues.add(new Cue(begin + there + second, this.settings.countSound(), second == stays ? 2.0F : 1.0F));
               }
            }
         }
         begin += part.lasts();
      }
      return cues;
   }

   LineSettings settings() {
      return this.settings;
   }

   Place show() {
      return this.settings.show();
   }

   /** When it begins, after the animation has. */
   long from() {
      return this.from;
   }

   long round() {
      return this.round;
   }

   long lasts() {
      return this.lasts;
   }

   long until() {
      return this.from + this.lasts;
   }

   double width() {
      return this.width;
   }

   boolean empty() {
      return this.settings.drawn() ? this.width == 0.0 : this.parts.stream().allMatch(Part::empty);
   }

   boolean counts() {
      return this.counts;
   }

   /** Whether the game itself lets it come, or go, and nothing is sent while it does. */
   boolean softIn() {
      return this.softIn;
   }

   boolean softOut() {
      return this.softOut;
   }

   void soft(boolean in, boolean out) {
      this.softIn = in;
      this.softOut = out;
   }

   Sentence firstSentence() {
      return this.parts.isEmpty() || this.settings.drawn() ? null : (Sentence)this.parts.get(0);
   }

   Sentence lastSentence() {
      return this.parts.isEmpty() || this.settings.drawn() ? null : (Sentence)this.parts.get(this.parts.size() - 1);
   }

   /** How long its first sentence comes. */
   long coming() {
      Sentence first = this.firstSentence();
      return first == null ? 0L : first.ends()[0];
   }

   /** How long its last sentence goes. */
   long going() {
      Sentence last = this.lastSentence();
      return last == null ? 0L : last.ends()[3] - last.ends()[2];
   }

   /** Whether its look stands still while it comes and goes: the game cannot let a text fade that changes meanwhile. */
   boolean steady() {
      Look does = this.settings.does();
      return !does.alwaysMoves();
   }

   /** The part that is seen then and how long it has been there. {@code time} is within {@link #lasts}. */
   private Found find(long time) {
      long left = time % this.round;
      for (int at = 0; at < this.parts.size(); at++) {
         if (left < this.parts.get(at).lasts()) {
            return new Found(at, left);
         }
         left -= this.parts.get(at).lasts();
      }
      throw new IllegalStateException("no part of the line at " + time);
   }

   private boolean plays(long time) {
      return time >= 0L && time < this.lasts;
   }

   /** What is seen {@code time} after the line has begun; null when it has not begun or is over. */
   Frame at(long time) {
      if (!this.plays(time)) {
         return null;
      }

      Found found = this.find(time);
      long turn = time / this.round;
      return Letters.placed(this.parts.get(found.part()).at(found.time(),
         this.softIn && turn == 0L && found.part() == 0, this.softOut && turn == this.settings.times() - 1L && found.part() == this.parts.size() - 1));
   }

   /** Whether nothing changes between two moments. */
   boolean rests(long before, long now) {
      if (!this.plays(before) || !this.plays(now) || before / this.round != now / this.round) {
         return false;
      }

      Found then = this.find(before);
      Found found = this.find(now);
      return then.part() == found.part() && this.parts.get(found.part()).rests(then.time(), found.time());
   }

   /** Whether the text stands there whole at that time, so that its values may change. */
   boolean stays(long time) {
      if (!this.plays(time)) {
         return false;
      }

      Found found = this.find(time);
      return this.parts.get(found.part()) instanceof Sentence sentence ? sentence.phase(found.time()) == 1 : true;
   }

   /** How full a boss bar is, 0 to 1. */
   double progress(long time, Frame frame) {
      double left = this.counts ? frame.left() : 1.0 - (double)time / this.lasts;
      return switch (this.settings.progress().kind()) {
         case DRAIN -> left;
         case FILL -> 1.0 - left;
         case FIXED -> this.settings.progress().part();
         case USUAL -> this.counts ? left : 1.0;
      };
   }

   /** The sounds of the moments after {@code before} up to {@code now}; from the beginning when {@code before} is less than 0. */
   List<Cue> sounds(long before, long now) {
      if (this.cues.isEmpty() || this.round == 0L || now < 0L || before >= this.lasts) {
         return List.of();
      }

      List<Cue> due = new ArrayList<>();
      long last = Math.min(now, this.lasts);
      for (long begin = Math.max(0L, before) / this.round * this.round; begin <= last; begin += this.round) {
         for (Cue cue : this.cues) {
            long at = begin + cue.at();
            if (at > before && at <= last && (at < this.lasts || begin < this.lasts)) {
               due.add(cue);
            }
         }
      }
      return due;
   }

   /** One frame that somebody drew. It is read when it is seen, for there can be thousands. */
   private static final class Drawing implements Part {
      private final AnimationLine line;
      private final LineSettings.Drawn drawn;
      private final Words words;
      private final double width;

      private Drawing(AnimationLine line, LineSettings.Drawn drawn, Words words, double width) {
         this.line = line;
         this.drawn = drawn;
         this.words = words;
         this.width = Double.isNaN(width) ? Letters.length(Letters.of(words.read(drawn.text()))) : width;
      }

      @Override
      public long lasts() {
         return Math.max(Sentence.TICK, Sentence.ticks(this.drawn.millis()));
      }

      @Override
      public boolean empty() {
         return this.width == 0.0;
      }

      @Override
      public double width() {
         return this.width;
      }

      @Override
      public Frame at(long time, boolean softIn, boolean softOut) {
         return new Frame(Letters.of(this.words.read(this.drawn.text())), this.line.settings.still() ? this.line.width : this.width, 1.0, 1.0);
      }

      @Override
      public boolean rests(long before, long now) {
         return true;
      }
   }
}
