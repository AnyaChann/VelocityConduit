package com.bachcter.velocityconduit.animation;

import java.util.List;
import java.util.Locale;
import net.kyori.adventure.bossbar.BossBar;

/**
 * What is written for one line of an animation. Times are in milliseconds.
 *
 * @param text       its sentences, a line each, which come one after another
 * @param frames     drawn by hand instead of a text; empty when there are none
 * @param inTime     how long the text takes to come; 0 for the usual time of {@code comes}
 * @param inSound    a sound for every letter or word that comes, or null
 * @param fromLeft   whether a text that slides comes from the left
 * @param cursor     stands after a text that is typed; "" for none
 * @param track      whether dots mark the way of a text that slides
 * @param cycle      how long one round of {@code does} takes; 0 for the usual time
 * @param colours    the colours of {@code does}; none for the usual ones
 * @param end        shown when a countdown is over, or ""
 * @param countSound a sound for every second of a countdown, or null
 * @param still      whether hand-drawn frames of different width begin at the same place
 * @param times      how often the line plays
 * @param progress   how full a boss bar is
 * @param after      how long the line waits after the animation has begun
 */
public record LineSettings(
   Place show, String text, List<Drawn> frames, Way comes, long inTime, String inSound, boolean fromLeft, String cursor, boolean track, Look does, long cycle, List<Integer> colours,
   long stay, String end, String countSound, Way goes, long outTime, boolean still, int times, BossBar.Color color, BossBar.Overlay overlay, Progress progress, long after
) {
   /** One of a line's own frames and how long it is seen. */
   public record Drawn(String text, long millis) {
   }

   /** How full a boss bar is: it empties or fills up while the line plays, or it stands at {@code part}. */
   public record Progress(Kind kind, double part) {
      public enum Kind { USUAL, DRAIN, FILL, FIXED }

      public static final Progress USUAL = new Progress(Kind.USUAL, 1.0);
   }

   /** Where the text stands, and how much the game enlarges it there. */
   public enum Place {
      TITLE(4), SUBTITLE(2), ACTIONBAR(1), BOSSBAR(1);

      final int size;

      Place(int size) {
         this.size = size;
      }

      public boolean big() {
         return this == TITLE || this == SUBTITLE;
      }
   }

   /** How a text comes, and how it goes: the time of one step in milliseconds, or 0 for one that has no steps. */
   public enum Way {
      NONE(0, 0), TYPEWRITER(60, 30), WORDS(250, 120), SWEEP(45, 35), SCATTER(45, 25), DECODE(55, 35), UNFOLD(55, 40), GATHER(110, 90), SLIDE(0, 0), FADE(0, 0);

      final int comingStep;
      final int goingStep;

      Way(int comingStep, int goingStep) {
         this.comingStep = comingStep;
         this.goingStep = goingStep;
      }

      /** Whether it makes one sound, and not one for each letter or word. */
      boolean oneSound() {
         return this == SWEEP || this == GATHER || this == SLIDE || this == FADE;
      }
   }

   /** What a text does while it stays. */
   public enum Look {
      NONE, SHINE, COLORS, WAVE, SPARKLE, PULSE, BLINK, LIGHTS, FILL, GLITCH;

      /** Whether its colours also move while the text comes and goes. */
      boolean alwaysMoves() {
         return this == COLORS || this == WAVE || this == SPARKLE || this == LIGHTS;
      }
   }

   public boolean drawn() {
      return !this.frames.isEmpty();
   }

   /** The word for it in the file. */
   public static String id(Enum<?> value) {
      return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
   }
}
