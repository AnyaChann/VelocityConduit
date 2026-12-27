package com.bachcter.velocityconduit.animation;

import com.bachcter.velocityconduit.animation.LineSettings.Look;
import com.bachcter.velocityconduit.animation.LineSettings.Way;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

/**
 * One sentence of a line: how it comes, what it does while it stays and how it goes. Nothing is kept frame by frame: every
 * moment is worked out from the time alone. So lines that play together stay together, and a moment nobody was sent is not
 * missed later. It is the same as {@code animSentence} in {@code web/js/animation.js}, sum by sum.
 */
final class Sentence implements AnimationLine.Part {
   /** A tick of the game: nothing on the screen changes faster than that. */
   static final long TICK = 50L;
   static final String COUNT = "<count>";
   static final String BAR = "<bar>";
   /** The game's default window, in pixels of its interface. */
   private static final int WINDOW = 427;
   private static final int BAR_LETTERS = 20;
   private static final int BAR_SIGN = 0xE0FF;
   private static final int BAR_GONE = 0x555555;
   /** What is shown when a countdown is over stays that long. */
   private static final long TAIL = 2_000L;
   /** How far apart the letters or words of a text that gathers begin; spaces can make each of these. */
   private static final int[] GAPS = {17, 16, 14, 13, 12, 10, 9, 8, 5, 4};
   private static final int TRACK = 0x6B7280;

   /** Letter {@code n} is there after {@code before[n]} of {@code of} steps. */
   private record Order(int[] before, int of) {
   }

   private record Apart(int[] gaps, boolean words) {
   }

   private final LineSettings s;
   private final String text;
   private final Words words;
   private final boolean counts;
   private final long stay;
   /** Until it is there, until it has stayed, until the end of a countdown was shown, and until it is gone. */
   private final long[] ends;
   private final List<Letter> first;
   private final List<Letter> last;
   private final boolean tail;
   private final List<Letter> cursor;
   private final double natural;
   private final double width;
   private final double base;
   private final boolean through;
   private final Order[] orders;
   private List<Letter> counted;
   private long countedFor = -1L;

   /** @param ends the times it began with, for a sentence whose values have changed since; otherwise null */
   Sentence(String text, LineSettings settings, Words words, long[] ends) {
      this.s = settings;
      this.text = text;
      this.words = words;
      this.counts = text.contains(COUNT) || text.contains(BAR);
      this.stay = this.counts ? Math.max(1_000L, Math.round(settings.stay() / 1_000.0) * 1_000L) : ticks(settings.stay());
      this.first = this.lettersAt(this.stay);
      this.tail = this.counts && !settings.end().isEmpty();
      this.last = this.tail ? Letters.of(words.read(settings.end())) : this.lettersAt(0L);
      boolean typed = settings.comes() == Way.TYPEWRITER || settings.goes() == Way.TYPEWRITER;
      this.cursor = typed ? Letters.put(settings.cursor().codePoints().mapToObj(sign -> Letter.plain(sign, 0.0, Letter.WHITE)).toList()) : List.of();
      // as wide as the text gets while it counts; what is shown after that stands in the middle by itself
      double counted = Math.max(Letters.length(this.first), Letters.length(this.tail ? this.lettersAt(0L) : this.last)) + Letters.length(this.cursor);
      this.natural = Math.max(counted, Letters.length(this.last));
      boolean slides = settings.comes() == Way.SLIDE || settings.goes() == Way.SLIDE;
      // a text that never stands still may be longer than its strip
      this.through = this.stay == 0L && settings.comes() == Way.SLIDE && settings.goes() == Way.SLIDE;
      int size = settings.show().size;
      int strip = (size == 1 ? 182 : 380) / size;
      this.width = this.through ? strip : slides || settings.track() ? Math.max(this.natural, strip) : this.natural;
      this.base = Math.floor((this.width - counted) / 2.0);
      this.orders = new Order[]{this.order(settings.comes(), this.first), this.order(settings.goes(), this.last)};
      if (ends != null) {
         this.ends = ends;
      } else {
         this.ends = new long[4];
         this.ends[0] = this.takes(settings.comes(), settings.inTime(), 0);
         this.ends[1] = this.ends[0] + this.stay;
         this.ends[2] = this.ends[1] + (this.tail ? TAIL : 0L);
         this.ends[3] = this.ends[2] + this.takes(settings.goes(), settings.outTime(), 1);
      }
   }

   static long ticks(long millis) {
      return Math.max(0L, Math.round(millis / (double)TICK) * TICK);
   }

   long[] ends() {
      return this.ends;
   }

   boolean counts() {
      return this.counts;
   }

   @Override
   public long lasts() {
      return this.ends[3];
   }

   @Override
   public boolean empty() {
      return this.first.isEmpty();
   }

   @Override
   public double width() {
      return this.width;
   }

   /** Its letters when so much of a countdown is left; the same all the time where nothing is counted. */
   private List<Letter> lettersAt(long left) {
      if (!this.counts) {
         return this.first != null ? this.first : Letters.of(this.words.read(this.text));
      }

      long seconds = (long)Math.ceil(left / 1_000.0);
      int full = (int)Math.ceil((double)left / this.stay * BAR_LETTERS);
      long key = seconds * (BAR_LETTERS + 1) + full;
      if (this.counted == null || this.countedFor != key) {
         String now = this.text.replace(COUNT, clock(seconds, this.stay / 1_000L)).replace(BAR, String.valueOf((char)BAR_SIGN).repeat(BAR_LETTERS));
         int[] at = {0};
         this.counted = Letters.put(Letters.each(Letters.of(this.words.read(now)), letter -> letter.sign() != BAR_SIGN ? letter
            : new Letter('|', 0.0, at[0]++ >= full ? BAR_GONE : letter.colour(), letter.style(), letter.hidden(), null)));
         this.countedFor = key;
      }
      return this.counted;
   }

   /** As long as it was at the start: 5, 1:05, 1:01:05. */
   static String clock(long seconds, long from) {
      if (from >= 3_600L) {
         return String.format(java.util.Locale.ROOT, "%d:%02d:%02d", seconds / 3_600L, seconds / 60L % 60L, seconds % 60L);
      }
      return from >= 60L ? String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L) : String.valueOf(seconds);
   }

   /** How long it comes or goes. A short word would be over before anybody sees it. */
   private long takes(Way way, long own, int going) {
      if (way == Way.NONE || this.first.isEmpty()) {
         return 0L;
      }

      int step = going == 1 ? way.goingStep : way.comingStep;
      double usual = step > 0 ? Math.max(going == 1 ? 200 : 300, step * this.orders[going].of())
         : way == Way.FADE ? going == 1 ? 1_000 : 500
         : this.through ? (this.width + this.natural) * 5.0
         : going == 1 ? 700 : 900;
      return Math.max(TICK, Math.max(0L, Math.round((own > 0L ? own : usual) / TICK) * TICK));
   }

   /** In which order the letters come. A space comes with what follows it. */
   private Order order(Way way, List<Letter> letters) {
      int n = letters.size();
      int[] before = new int[n];
      int of = 0;
      switch (way) {
         case TYPEWRITER -> { // a breath after a comma, a longer one after a sentence, as somebody would type it
            int rest = 0;
            for (int at = 0; at < n; at++) {
               int sign = letters.get(at).sign();
               if (sign == ' ') {
                  before[at] = of + rest;
                  continue;
               }
               of += rest;
               before[at] = of++;
               rest = sign == ',' || sign == ';' || sign == ':' || sign == '\u2014' ? 3 : sign == '.' || sign == '!' || sign == '?' || sign == '\u2026' ? 5 : 0;
            }
         }
         case WORDS -> {
            for (int at = 0; at < n; at++) {
               boolean space = letters.get(at).space();
               if (!space && (at == 0 || letters.get(at - 1).space())) {
                  of++;
               }
               before[at] = space ? of : of - 1;
            }
         }
         case SCATTER -> {
            List<Integer> order = new ArrayList<>(IntStream.range(0, n).filter(at -> !letters.get(at).space()).boxed().toList());
            order.sort((a, b) -> {
               int chance = Long.compare(Letters.chance(a, n), Letters.chance(b, n));
               return chance != 0 ? chance : a - b;
            });
            for (int place = 0; place < order.size(); place++) {
               before[order.get(place)] = place;
            }
            of = order.size();
         }
         case DECODE -> {
            int lead = Math.max(2, n >> 2);
            Arrays.setAll(before, at -> lead + at);
            of = n > 0 ? n + lead : 0;
         }
         case SWEEP -> {
            Arrays.setAll(before, at -> at);
            of = n > 0 ? n + 4 : 0; // the light has to leave the last letter too
         }
         case UNFOLD -> {
            Arrays.setAll(before, at -> Math.abs(2 * at - (n - 1)) >> 1);
            of = n + 1 >> 1;
         }
         case GATHER -> of = n > 0 ? this.apart(letters).gaps().length + 1 : 0;
         default -> {
         }
      }
      return new Order(before, of);
   }

   /** How far apart the letters begin, as the window lets them; in a long text only its words. */
   private Apart apart(List<Letter> letters) {
      double room = WINDOW / (double)this.s.show().size - 4.0 - Letters.length(letters);
      long words = letters.stream().filter(Letter::space).count();
      int[] far = Arrays.stream(GAPS).skip(5).filter(gap -> gap * (letters.size() - 1) <= room).toArray();
      if (far.length > 1 || words == 0L) {
         return new Apart(far, false);
      }

      int[] between = Arrays.stream(GAPS).filter(gap -> gap * words <= room).toArray();
      return new Apart(Arrays.copyOfRange(between, Math.max(0, between.length - 8), between.length), true);
   }

   /** The moments when something of it comes, for a sound each, in milliseconds since the sentence began. */
   List<Long> steps() {
      Order order = this.orders[0];
      if (order.of() == 0 || this.s.comes().oneSound()) {
         return List.of(0L);
      }

      List<Long> steps = new ArrayList<>();
      int[] sorted = IntStream.range(0, this.first.size()).filter(at -> !this.first.get(at).space()).map(at -> order.before()[at]).sorted().toArray();
      long before = -1L;
      for (int step : sorted) {
         long when = (long)Math.floor((double)(step * this.ends[0]) / order.of() / TICK) * TICK;
         if (when > before) {
            steps.add(when);
         }
         before = when;
      }
      return steps;
   }

   /** Which part of it plays then: 0 it comes, 1 it stays, 2 the end of a countdown, 3 it goes. */
   int phase(long time) {
      return time < this.ends[0] ? 0 : time < this.ends[1] ? 1 : time < this.ends[2] ? 2 : 3;
   }

   @Override
   public boolean rests(long before, long now) {
      int phase = this.phase(now);
      return phase == this.phase(before) && (phase == 2 && !this.s.does().alwaysMoves()
         || phase == 1 && !this.counts && this.s.does() == Look.NONE && (this.cursor.isEmpty() || (before - this.ends[0]) / 500L == (now - this.ends[0]) / 500L));
   }

   /** What is seen at that time. The game itself does a soft fade, smoother than colours can. */
   @Override
   public Frame at(long time, boolean softIn, boolean softOut) {
      long t = Math.floorDiv(time, TICK) * TICK;
      int phase = this.phase(t);
      long u = t - this.ends[0];
      double alpha = 1.0;
      long left = phase == 0 ? this.stay : phase == 1 ? this.stay - u : 0L;
      boolean going = phase == 3;
      Way way = phase == 0 ? this.s.comes() : going ? this.s.goes() : Way.NONE;
      List<Letter> letters = this.look(phase > 1 ? this.last : this.lettersAt(left), t, phase == 1 ? u : -1L, phase > 1);
      double shift = this.tail && phase > 1 ? Math.floor((this.width - Letters.length(this.last)) / 2.0) : this.base;

      if (way != Way.NONE) {
         long all = going ? this.ends[3] - this.ends[2] : this.ends[0];
         long gone = going ? t - this.ends[2] : t;
         Order order = this.orders[going ? 1 : 0];
         switch (way) {
            case SLIDE -> {
               double part = (double)gone / all;
               double out = going == this.s.fromLeft() ? this.width : -this.natural;
               if (!this.through) {
                  part = going ? part * part : 1.0 - (1.0 - part) * (1.0 - part); // it brakes, and it starts slowly
               }
               shift = Math.round(going ? shift + (out - shift) * part : out + (shift - out) * part);
            }
            case GATHER -> {
               Apart far = this.apart(letters);
               int n = far.gaps().length;
               int step = (int)Math.min(n, gone * (n + 1) / all);
               int place = going ? n - step : step;
               int gap = place < n ? far.gaps()[place] : 0;
               double lit = going ? (double)(all - gone) / all : (double)(gone + TICK) / all;
               List<Letter> spread = new ArrayList<>(letters.size());
               int before = 0;
               for (Letter letter : letters) {
                  spread.add(letter.at(letter.x() + gap * before).in(Letters.mix(0x000000, letter.colour(), Math.min(1.0, .15 + .85 * lit))));
                  if (!far.words() || letter.space()) {
                     before++;
                  }
               }
               letters = spread;
               shift -= Math.floor(gap * (far.words() ? before : before - 1) / 2.0);
            }
            case SWEEP -> { // a letter comes as light and cools down, or it is heated until it is gone
               double edge = (double)(gone * order.of()) / all;
               List<Letter> lit = new ArrayList<>(letters.size());
               for (int at = 0; at < letters.size(); at++) {
                  Letter letter = letters.get(at);
                  if (going ? edge - at < 4.0 : edge >= at) {
                     double hot = going ? (edge - at) / 4.0 : 1.0 - (edge - at) / 4.0;
                     lit.add(hot > 0.0 ? letter.in(Letters.mix(letter.colour(), Letters.alike(letter.colour(), Letter.WHITE) ? 0x67DCFF : Letter.WHITE, Math.min(1.0, hot))) : letter);
                  }
               }
               letters = lit;
            }
            case FADE -> {
               if (going ? softOut : softIn) {
                  alpha = going ? (double)(this.ends[3] - time) / all : (double)time / all;
               } else {
                  double level = (double)(going ? all - gone : gone + TICK) / (all + TICK);
                  letters = Letters.each(letters, letter -> letter.in(Letters.mix(0x000000, letter.colour(), level)));
               }
            }
            default -> {
               List<Letter> there = new ArrayList<>(letters.size());
               for (int at = 0; at < letters.size(); at++) {
                  Letter letter = letters.get(at);
                  boolean here = going ? order.before()[at] * all < (all - gone) * order.of() : order.before()[at] * all <= gone * order.of();
                  if (here || way == Way.DECODE && letter.space()) {
                     there.add(letter);
                  } else if (way == Way.DECODE) {
                     there.add(letter.hide());
                  }
               }
               letters = there;
            }
         }
      }

      if (!this.cursor.isEmpty() && (way == Way.TYPEWRITER || phase == 1 && u / 500L % 2L == 0L)) {
         double end = Letters.length(letters);
         int like = letters.isEmpty() ? Letter.WHITE : letters.get(letters.size() - 1).colour();
         List<Letter> typed = new ArrayList<>(letters);
         this.cursor.forEach(sign -> typed.add(sign.at(end + sign.x()).in(like)));
         letters = typed;
      }

      letters = Letters.moved(letters, shift);
      if (way == Way.SLIDE) {
         letters = letters.stream().filter(letter -> letter.x() >= 0.0 && letter.end() <= this.width).toList();
      }
      if (this.s.track()) {
         letters = this.tracked(letters);
      }
      return new Frame(letters, this.width, Math.max(0.0, Math.min(1.0, alpha)), phase == 0 ? 1.0 : phase == 1 ? (double)(this.stay - u) / this.stay : 0.0);
   }

   /** With the track a train runs on. */
   private List<Letter> tracked(List<Letter> letters) {
      double from = letters.isEmpty() ? this.width : letters.get(0).x();
      double to = letters.isEmpty() ? this.width : Letters.length(letters);
      List<Letter> all = new ArrayList<>(letters);
      for (int x = 0; x + 2 <= this.width; x += 2) {
         if (x + 2 <= from || x >= to) {
            all.add(Letter.plain('.', x, TRACK));
         }
      }
      all.sort(java.util.Comparator.comparingDouble(Letter::x));
      return all;
   }

   /**
    * What the letters do while the text stays: only their colours, and with {@link Look#GLITCH} their shapes.
    *
    * @param t    since the sentence began
    * @param u    since it is there whole; less than 0 before and after
    * @param over whether it has stayed
    */
   private List<Letter> look(List<Letter> plain, long t, long u, boolean over) {
      List<Letter> letters = plain;
      int n = letters.size();
      Look does = this.s.does();
      List<Integer> colours = this.s.colours();
      Integer first = colours.isEmpty() ? null : colours.get(0);
      int light = first == null ? Letter.WHITE : first;
      long turn = this.s.cycle();
      switch (does) {
         case NONE -> {
            return letters;
         }
         case COLORS -> {
            int[] ring = colours.isEmpty() ? null : IntStream.concat(colours.stream().mapToInt(Integer::intValue), colours.size() > 1 ? IntStream.of(first) : IntStream.of(Letter.WHITE, first)).toArray();
            long round = turn > 0L ? turn : 2_000L;
            return numbered(letters, (letter, at) -> {
               double phase = (((double)at / Math.max(12, n) - (double)t / round) % 1.0 + 1.0) % 1.0;
               return letter.in(ring == null ? Letters.rainbow(phase) : Letters.gradient(ring, phase));
            });
         }
         case LIGHTS -> {
            long swap = (long)Math.floor(t / ((turn > 0L ? turn : 800L) / 2.0));
            int[] seen = {0};
            return Letters.each(letters, letter -> letter.space() || (seen[0]++ + swap) % 2L != 0L ? letter
               : letter.in(first != null ? first : Letters.alike(letter.colour(), Letter.WHITE) ? 0x7D8794 : Letter.WHITE));
         }
         case WAVE -> { // waves of shade that walk through the letters, a triangle made round
            double span = Math.max(8.0, n * .7);
            return numbered(letters, (letter, at) -> {
               double x = ((at / span - (double)t / (turn > 0L ? turn : 1_600L)) % 1.0 + 1.0) % 1.0;
               double high = x < .5 ? x * 2.0 : 2.0 - x * 2.0;
               return letter.in(Letters.mix(letter.colour(), 0x000000, .62 * high * high * (3.0 - 2.0 * high)));
            });
         }
         case FILL -> { // from the first letter to the last, once while it stays unless it is told faster
            int ink = first == null ? 0x55FF55 : first;
            double done = over ? n : u < 0L ? 0.0 : (turn > 0L && turn < this.stay ? (double)(u % turn) / turn : (double)u / this.stay) * (n + .5);
            return numbered(letters, (letter, at) -> {
               double part = Math.max(0.0, Math.min(1.0, done - at));
               return part > 0.0 ? letter.in(Letters.mix(letter.colour(), ink, part)) : letter;
            });
         }
         default -> {
         }
      }

      if (does == Look.SHINE || does == Look.SPARKLE) {
         // a light over letters of its own colour would not be seen: they are darker then
         letters = Letters.each(letters, letter -> Letters.alike(letter.colour(), light) ? letter.in(Letters.mix(0x000000, letter.colour(), .6)) : letter);
      }
      if (does == Look.SHINE && u >= 0L) {
         double sweep = Math.min(Math.min((n + 6) * TICK, turn > 0L ? turn * .75 : Double.POSITIVE_INFINITY), this.stay);
         double round = turn > 0L ? turn : sweep + 900.0;
         double from = Math.floor(u / round) * round;
         if (from + sweep > this.stay || u - from >= sweep) {
            return letters;
         }
         double middle = -3.0 + (n + 5) * (u - from) / sweep;
         return numbered(letters, (letter, at) -> {
            double part = 1.0 - Math.abs(at - middle) / 3.0;
            return part > 0.0 ? letter.in(Letters.mix(letter.colour(), light, part)) : letter;
         });
      }
      if (does == Look.SPARKLE) {
         long slot = Math.floorDiv(t, 100L);
         long rare = Math.max(3L, Math.round((turn > 0L ? turn : 1_200L) / 100.0));
         return numbered(letters, (letter, at) -> {
            for (int ago = 0; ago < 3; ago++) {
               if (slot >= ago && Letters.chance(at, (int)(slot - ago)) % rare == 0L) {
                  return letter.in(Letters.mix(letter.colour(), light, ago == 0 ? 1.0 : ago == 1 ? .66 : .33));
               }
            }
            return letter;
         });
      }
      if (u < 0L) {
         return letters;
      }
      if (does == Look.PULSE) { // whole beats, so that it ends as bright as it began
         double beat = (double)(u * Math.max(1L, Math.round((double)this.stay / (turn > 0L ? turn : 1_400L)))) / this.stay % 1.0;
         double dark = (beat < .5 ? beat : 1.0 - beat) * 2.0 * .62;
         return Letters.each(letters, letter -> letter.in(Letters.mix(letter.colour(), 0x000000, dark)));
      }
      if (does == Look.BLINK && u % (turn > 0L ? turn : 800L) >= (turn > 0L ? turn : 800L) / 2.0) {
         return first == null ? Collections.emptyList() : Letters.each(letters, letter -> letter.in(first));
      }
      if (does == Look.GLITCH && u % (turn > 0L ? turn : 1_200L) < 200L) {
         return numbered(letters, (letter, at) -> {
            long luck = Letters.chance(at, (int)(u / TICK)) % 12L;
            return letter.space() || luck > 4L ? letter : luck < 3L ? letter.hide() : letter.in(luck == 3L ? 0x22D3EE : 0xEF4444);
         });
      }
      return letters;
   }

   private interface Numbered {
      Letter change(Letter letter, int at);
   }

   private static List<Letter> numbered(List<Letter> letters, Numbered change) {
      List<Letter> out = new ArrayList<>(letters.size());
      for (int at = 0; at < letters.size(); at++) {
         out.add(change.change(letters.get(at), at));
      }
      return out;
   }
}
