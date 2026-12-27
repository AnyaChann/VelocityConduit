package com.bachcter.velocityconduit.animation;

import com.bachcter.velocityconduit.animation.LineSettings.Look;
import com.bachcter.velocityconduit.animation.LineSettings.Place;
import com.bachcter.velocityconduit.animation.LineSettings.Way;
import java.util.ArrayList;
import java.util.List;

/** Lines that play at the same time, each at its own place, with the values of one run. */
final class AnimationScene {
   /** As long as anything may wait or stay ({@code ActionParser.MAX_DURATION_MILLIS}). */
   static final long LONGEST = 7L * 24 * 60 * 60 * 1000;

   private final List<AnimationLine> lines;
   private final long lasts;

   private AnimationScene(List<AnimationLine> lines) {
      this.lines = List.copyOf(lines);
      this.lasts = lines.stream().mapToLong(AnimationLine::until).max().orElse(0L);
   }

   /** @param widths of the frames of each line, or null; see {@link AnimationLine} */
   static AnimationScene of(List<LineSettings> settings, Words words, List<double[]> widths) {
      List<AnimationLine> lines = new ArrayList<>();
      for (int at = 0; at < settings.size(); at++) {
         lines.add(new AnimationLine(settings.get(at), words, widths == null ? null : widths.get(at), null));
      }
      for (AnimationLine line : lines) {
         soften(line, lines);
      }
      return new AnimationScene(lines);
   }

   /** The same lines with values that have changed. Their times stay, for something may wait for the end. */
   AnimationScene with(Words words) {
      List<AnimationLine> now = new ArrayList<>();
      for (AnimationLine line : this.lines) {
         now.add(line.with(words));
      }
      return new AnimationScene(now);
   }

   /**
    * Whether the game itself can let a line come or go, smoother than colours do. It fades a title and its subtitle together,
    * so only what they do together. An action bar fades by itself two seconds after it was last sent, so only one that
    * stands still can.
    */
   private static void soften(AnimationLine line, List<AnimationLine> lines) {
      if (line.firstSentence() == null || !line.steady()) {
         return;
      }

      LineSettings settings = line.settings();
      if (settings.show().big()) {
         AnimationLine pair = lines.stream().filter(one -> one != line && one.show().big()).findFirst().orElse(null);
         boolean in = pair == null || pair.firstSentence() != null && pair.steady() && pair.settings().comes() == Way.FADE && pair.from() == line.from() && pair.coming() == line.coming();
         boolean out = pair == null || pair.firstSentence() != null && pair.steady() && pair.settings().goes() == Way.FADE && pair.until() == line.until() && pair.going() == line.going();
         line.soft(in && settings.comes() == Way.FADE, out && settings.goes() == Way.FADE);
      } else if (settings.show() == Place.ACTIONBAR) {
         line.soft(false, settings.goes() == Way.FADE && settings.does() == Look.NONE && !line.counts() && settings.stay() >= 2_000L && line.going() == 1_000L && settings.cursor().isEmpty());
      }
   }

   List<AnimationLine> lines() {
      return this.lines;
   }

   long lasts() {
      return this.lasts;
   }

   boolean empty() {
      return this.lines.stream().allMatch(AnimationLine::empty);
   }
}
