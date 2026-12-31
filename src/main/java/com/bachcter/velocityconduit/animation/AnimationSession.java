package com.bachcter.velocityconduit.animation;

import com.bachcter.velocityconduit.animation.Animation.Busy;
import com.bachcter.velocityconduit.util.Usefuls;
import com.velocitypowered.api.proxy.Player;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.TitlePart;

/**
 * One animation that plays, with everybody who sees it. A moment of it is worked out once. What each viewer was sent last is
 * known for each of them ({@link Seat}), so it does not matter who came later, who has changed the server, or who was not
 * served in the last tick because there are so many: whoever is served sees the present moment.
 *
 * <p>Everything here happens while {@link Animations} is locked.
 */
final class AnimationSession {
   private static final long TICK = Sentence.TICK;
   /** An action bar is sent again after this many ticks: the game shows it for 60 and lets it fade during the last 20. */
   private static final long BAR_AGAIN = 30L;
   private static final long BAR_FADES = 2_000L;
   /** A title is told to stay this many ticks and is sent again well before they are over. */
   private static final int TITLE_STAYS = 100;
   private static final long TITLE_AGAIN = 70L;
   /** Every second: who is there now, and the placeholders again. */
   private static final long SECOND = 20L;
   /** A boss bar is this many pixels long; less than one of them cannot be seen. */
   private static final double BAR_PIXELS = 182.0;
   private static final Title.Times WHOLE = times(0, TITLE_STAYS, 0);

   /** Something that is brought to the present moment, one after another while there is time for it in a tick. */
   interface Turn {
      void take(long now);

      /** How many games it is sent to at once. */
      int viewers();

      AnimationSession of();
   }

   private enum Fade { NONE, IN, OUT }

   private final Animations host;
   private final Animation animation;
   private final String id;
   private final Busy busy;
   private final RunWords words;
   private final AnimationScene scene;
   private final long start;
   /** Who else may come to see it later; null when it is only for those it began with. */
   private final Predicate<Player> audience;
   /** Only for those on the server where it began. */
   private final boolean here;
   private final Map<Player, Seat> seats = new IdentityHashMap<>();
   /** Those who saw it, or were to see it, and are shown something else now. */
   private final Set<Player> gone = Collections.newSetFromMap(new IdentityHashMap<>());
   private final AtomicBoolean reading = new AtomicBoolean();
   private volatile AnimationScene changed;
   private Seen title;
   private Seen subtitle;
   private Seen bar;
   private final List<Seen> lines = new ArrayList<>();
   private final List<Boss> bosses = new ArrayList<>();
   private long gathered;
   private boolean over;

   AnimationSession(Animations host, Animation animation, String id, Busy busy, RunWords words, AnimationScene scene, long start, Predicate<Player> audience, boolean here) {
      this.host = host;
      this.animation = animation;
      this.id = id;
      this.busy = busy;
      this.words = words;
      this.scene = scene;
      this.start = start;
      this.gathered = start;
      this.audience = audience;
      this.here = here;
      for (AnimationLine line : scene.lines()) {
         Seen seen = new Seen(line);
         this.lines.add(seen);
         switch (line.show()) {
            case TITLE -> this.title = seen;
            case SUBTITLE -> this.subtitle = seen;
            case ACTIONBAR -> this.bar = seen;
            case BOSSBAR -> this.bosses.add(new Boss(seen));
         }
      }
   }

   private static Title.Times times(long in, long stay, long out) {
      return Title.Times.times(Duration.ofMillis(in * TICK), Duration.ofMillis(stay * TICK), Duration.ofMillis(out * TICK));
   }

   String id() {
      return this.id;
   }

   long start() {
      return this.start;
   }

   boolean over() {
      return this.over;
   }

   boolean empty() {
      return this.seats.isEmpty();
   }

   RunWords words() {
      return this.words;
   }

   /** How many ticks after its start these places are free again. */
   long until(int places) {
      return this.scene.lines().stream().filter(line -> (Animation.place(line.show()) & places) != 0).mapToLong(AnimationLine::until).max().orElse(0L) / TICK;
   }

   // ---- who sees it

   /** Which places of the viewer's screen are its own. */
   int places(Player viewer) {
      Seat seat = this.seats.get(viewer);
      return seat == null ? 0 : seat.places;
   }

   void join(Player viewer) {
      this.seats.put(viewer, new Seat(viewer, this.animation.places()));
      this.host.screen(viewer).sessions.add(this);
   }

   /** This player is not to see it, now or later. */
   void passOver(Player viewer) {
      this.gone.add(viewer);
   }

   /** Something else has taken these places on the viewer's screen. */
   void lose(Player viewer, int places) {
      Seat seat = this.seats.get(viewer);
      int taken = seat == null ? 0 : seat.places & places;
      if (taken == 0) {
         return;
      }

      this.gone.add(viewer);
      seat.clear(taken);
      seat.places &= ~taken;
      if (seat.places == 0) {
         this.leave(viewer);
      }
   }

   /** The viewer leaves the server they are on. */
   void goes(Player viewer) {
      Seat seat = this.seats.get(viewer);
      if (seat != null && this.here) {
         seat.clear(seat.places);
         this.leave(viewer);
      }
   }

   /** The game has cleared the viewer's screen. */
   void cleared(Player viewer) {
      Seat seat = this.seats.get(viewer);
      if (seat != null) {
         seat.nothing();
      }
   }

   private void leave(Player viewer) {
      this.forget(viewer);
      this.host.leaves(viewer, this);
   }

   void forget(Player viewer) {
      this.seats.remove(viewer);
      if (this.seats.isEmpty() && this.audience == null) {
         this.over = true;
      }
   }

   /** Ends it before its time and takes it off every screen. */
   void stop() {
      for (Seat seat : List.copyOf(this.seats.values())) {
         seat.clear(seat.places);
         this.leave(seat.viewer);
      }
      this.over = true;
   }

   // ---- one tick

   /** Who and what is there now; before anybody is served. */
   void prepare(long now) {
      if (this.over || now < this.start) {
         return;
      }

      if (this.audience != null && now - this.gathered >= SECOND && now - this.start < this.scene.lasts() / TICK) {
         this.gathered = now;
         this.gather(now);
      }
      this.readAgain(now);
   }

   /** Everybody and everything that has a turn in this tick. */
   void turns(long now, Collection<Turn> turns) {
      if (!this.over && now >= this.start) {
         turns.addAll(this.bosses);
         turns.addAll(this.seats.values());
      }
   }

   /** When its time is over, nothing of it stays on any screen. */
   void finish(long now) {
      if (this.over || (now - this.start) * TICK < this.scene.lasts()) {
         return;
      }

      this.over = true;
      for (Seat seat : List.copyOf(this.seats.values())) {
         seat.take(now);
         seat.clear(seat.places);
         this.leave(seat.viewer);
      }
   }

   /** Who is there now: some have come, and some have gone where it is not shown. */
   private void gather(long now) {
      Set<Player> there = Collections.newSetFromMap(new IdentityHashMap<>());
      for (Player player : this.host.online()) {
         if (this.audience.test(player)) {
            there.add(player);
            if (!this.seats.containsKey(player) && !this.gone.contains(player)
               && (this.busy == Busy.REPLACE || this.host.free(player, this.animation.places(), this.id, now) <= now)) {
               this.host.takeOver(player, this.animation.places(), this.id);
               this.join(player);
            }
         }
      }
      for (Seat seat : List.copyOf(this.seats.values())) {
         if (!there.contains(seat.viewer)) {
            seat.clear(seat.places);
            this.leave(seat.viewer);
         }
      }
   }

   /** Reads the placeholders again, once a second. */
   private void readAgain(long now) {
      AnimationScene other = this.changed;
      if (other != null) {
         this.changed = null;
         for (int at = 0; at < this.lines.size(); at++) {
            this.lines.get(at).next = other.lines().get(at);
         }
      }
      if (!this.words.live() || (now - this.start) % SECOND != SECOND / 2L || this.seats.isEmpty() || !this.reading.compareAndSet(false, true)) {
         return;
      }

      try {
         this.host.aside(() -> {
            try {
               if (this.words.again()) {
                  this.changed = this.scene.with(this.words);
               }
            } catch (RuntimeException error) {
               this.host.report(error);
            } finally {
               this.reading.set(false);
            }
         });
      } catch (RuntimeException error) {
         this.reading.set(false);
         this.host.report(error);
      }
   }

   /** One line, and what it looks like at the moment that was looked at last. */
   private static final class Seen {
      private AnimationLine line;
      private AnimationLine next;
      private Frame frame;
      private Component text = Component.empty();
      /** Goes up with every change, so that each viewer's last one can be told from it. */
      private int version = 1;
      private long own = Long.MIN_VALUE;

      private Seen(AnimationLine line) {
         this.line = line;
      }

      private boolean plays(long time) {
         return time >= this.line.from() && time < this.line.until();
      }

      private void look(long time) {
         long own = time - this.line.from();
         if (own == this.own) {
            return;
         }

         boolean other = this.next != null && this.line.stays(own);
         if (other) { // values that have changed are not put in while a text comes or goes
            this.line = this.next;
            this.next = null;
         }
         boolean rests = !other && this.frame != null && this.line.rests(this.own, own);
         this.own = own;
         if (rests) {
            return;
         }

         Frame now = this.line.at(own);
         boolean same = now == null ? this.frame == null : now.same(this.frame);
         this.frame = now; // also when it reads the same: a countdown has less left
         if (same) {
            return;
         }

         this.text = now == null ? Component.empty() : Letters.text(now);
         this.version++;
      }
   }

   /** A line on a boss bar. All viewers share the bar, and the proxy tells each of them what changes about it. */
   private final class Boss implements Turn {
      private final Seen seen;
      private BossBar bar;
      private int version;
      private long pixels;

      private Boss(Seen seen) {
         this.seen = seen;
      }

      @Override
      public AnimationSession of() {
         return AnimationSession.this;
      }

      @Override
      public int viewers() {
         return AnimationSession.this.seats.size();
      }

      @Override
      public void take(long now) {
         long time = (now - AnimationSession.this.start) * TICK;
         if (!this.seen.plays(time)) {
            return;
         }

         this.seen.look(time);
         float progress = (float)Math.max(0.0, Math.min(1.0, this.seen.line.progress(time - this.seen.line.from(), this.seen.frame)));
         long pixels = Math.round(progress * BAR_PIXELS);
         if (this.bar == null) {
            this.bar = BossBar.bossBar(this.seen.text, progress, this.seen.line.settings().color(), this.seen.line.settings().overlay());
         } else {
            if (this.version != this.seen.version) {
               this.bar.name(this.seen.text);
            }
            if (this.pixels != pixels) {
               this.bar.progress(progress);
            }
         }
         this.version = this.seen.version;
         this.pixels = pixels;
      }
   }

   /** One viewer, and what was sent to them last. A place that something else has taken is no longer theirs. */
   private final class Seat implements Turn {
      private final Player viewer;
      private int places;
      private long time = -1L;
      private boolean barShown;
      private boolean barRests;
      private int barSeen;
      private long barSent;
      private boolean titleShown;
      private int titleSeen;
      private int subtitleSeen;
      private long titleSent;
      private Fade fade = Fade.NONE;
      private final Set<Boss> shown = Collections.newSetFromMap(new IdentityHashMap<>());

      private Seat(Player viewer, int places) {
         this.viewer = viewer;
         this.places = places;
      }

      @Override
      public AnimationSession of() {
         return AnimationSession.this;
      }

      private boolean has(int place) {
         return (this.places & place) != 0;
      }

      /** Nothing is on the screen any more. The proxy itself keeps the boss bars there. */
      private void nothing() {
         this.barShown = false;
         this.titleShown = false;
         this.fade = Fade.NONE;
      }

      /** Takes off the screen what stands there now. */
      private void clear(int places) {
         if ((places & Animation.ACTION_BAR) != 0 && this.barShown) {
            this.barShown = false;
            this.send(one -> one.sendActionBar(Component.empty()));
         }
         if ((places & Animation.TITLE) != 0 && this.titleShown) {
            this.titleShown = false;
            this.send(Player::resetTitle);
         }
         if ((places & Animation.BOSS_BAR) != 0) {
            this.shown.forEach(boss -> this.send(one -> com.bachcter.velocityconduit.actions.ShownBars.hide(one, boss.bar)));
            this.shown.clear();
         }
      }

      private void send(Consumer<Player> what) {
         try {
            if (this.viewer.isActive()) {
               what.accept(this.viewer);
            }
         } catch (RuntimeException error) {
            AnimationSession.this.host.report(error);
         }
      }

      @Override
      public int viewers() {
         return 1;
      }

      @Override
      public void take(long now) {
         long time = (now - AnimationSession.this.start) * TICK;
         if (time != this.time) {
            this.sounds(time);
            this.actionBar(now, time);
            this.titles(now, time);
            this.bosses(time);
            this.time = time;
         }
      }

      /** Every sound since the last turn, the same one only once; for somebody who has come later only the ones of now. */
      private void sounds(long time) {
         long before = this.time >= 0L ? this.time : time - 1L;
         Map<String, Float> heard = new LinkedHashMap<>();
         for (Seen seen : AnimationSession.this.lines) {
            if (this.has(Animation.place(seen.line.show()))) {
               seen.line.sounds(before - seen.line.from(), time - seen.line.from()).forEach(cue -> heard.put(cue.sound(), cue.pitch()));
            }
         }
         heard.forEach((sound, pitch) -> this.send(one -> Usefuls.playSound(one, sound, 1.0F, pitch)));
      }

      private void actionBar(long now, long time) {
         Seen bar = AnimationSession.this.bar;
         if (bar == null || !this.has(Animation.ACTION_BAR)) {
            return;
         }

         AnimationLine line = bar.line;
         if (!bar.plays(time)) {
            if (this.barShown && !line.softOut()) {
               this.send(one -> one.sendActionBar(Component.empty()));
            }
            this.barShown = false;
            return;
         }

         bar.look(time);
         // once it was sent for the last time, the game lets it fade at the right moment by itself
         boolean last = line.softOut() && time >= line.until() - line.going() - BAR_FADES;
         if (last && this.barRests && this.barShown || this.barShown && !last && this.barSeen == bar.version && now - this.barSent < BAR_AGAIN) {
            return;
         }

         this.barShown = true;
         this.barRests = last;
         this.barSeen = bar.version;
         this.barSent = now;
         Component text = bar.text;
         this.send(one -> one.sendActionBar(text));
      }

      private void titles(long now, long time) {
         Seen big = AnimationSession.this.title;
         Seen small = AnimationSession.this.subtitle;
         if (big == null && small == null || !this.has(Animation.TITLE)) {
            return;
         }

         if (!(big != null && big.plays(time)) && !(small != null && small.plays(time))) {
            if (this.titleShown) {
               // also after a fade: whatever shows a title next would else have the times of this one
               this.titleShown = false;
               this.fade = Fade.NONE;
               this.send(Player::resetTitle);
            }
            return;
         }

         if (big != null) {
            big.look(time);
         }
         if (small != null) {
            small.look(time);
         }
         boolean titled = big != null && this.titleSeen != big.version;
         boolean subtitled = small != null && this.subtitleSeen != small.version;
         Component title = big == null ? Component.empty() : big.text;
         Component subtitle = small == null ? Component.empty() : small.text;
         this.titleSeen = big == null ? 0 : big.version;
         this.subtitleSeen = small == null ? 0 : small.version;
         long comes = softly(big, small, time, false);
         long goes = softly(big, small, time, true);
         if (!this.titleShown) {
            this.titleShown = true;
            this.titleSent = now;
            this.fade = goes > 0L ? Fade.OUT : comes > 0L ? Fade.IN : Fade.NONE;
            Title.Times times = goes > 0L ? times(0, 0, goes) : comes > 0L ? times(comes, TITLE_STAYS, 0) : WHOLE;
            this.send(one -> {
               one.sendTitlePart(TitlePart.TIMES, times);
               one.sendTitlePart(TitlePart.SUBTITLE, subtitle);
               one.sendTitlePart(TitlePart.TITLE, title);
            });
            return;
         }

         if (goes > 0L) {
            if (this.fade == Fade.OUT) {
               return;
            }
            this.fade = Fade.OUT;
            Title.Times out = times(0, 0, goes);
            this.send(one -> {
               if (subtitled) {
                  one.sendTitlePart(TitlePart.SUBTITLE, subtitle);
               }
               one.sendTitlePart(TitlePart.TIMES, out);
               if (titled) {
                  one.sendTitlePart(TitlePart.TITLE, title);
               }
            });
            return;
         }

         if (titled || comes == 0L && now - this.titleSent >= TITLE_AGAIN) {
            // it begins its time anew with every title, and with it a fade that is not over yet
            boolean after = this.fade != Fade.NONE;
            this.fade = Fade.NONE;
            this.titleSent = now;
            this.send(one -> {
               if (subtitled) {
                  one.sendTitlePart(TitlePart.SUBTITLE, subtitle);
               }
               if (after) {
                  one.sendTitlePart(TitlePart.TIMES, WHOLE);
               }
               one.sendTitlePart(TitlePart.TITLE, title);
            });
         } else if (subtitled) {
            this.send(one -> one.sendTitlePart(TitlePart.SUBTITLE, subtitle));
         }
      }

      private void bosses(long time) {
         if (!this.has(Animation.BOSS_BAR)) {
            return;
         }

         for (Boss boss : AnimationSession.this.bosses) {
            boolean plays = boss.seen.plays(time) && boss.bar != null;
            if (plays && this.shown.add(boss)) {
               this.send(one -> com.bachcter.velocityconduit.actions.ShownBars.show(one, boss.bar));
            } else if (!plays && this.shown.remove(boss)) {
               this.send(one -> com.bachcter.velocityconduit.actions.ShownBars.hide(one, boss.bar));
            }
         }
      }
   }

   /** How many ticks the game still lets the title come (or go) by itself; 0 when it does not. */
   private static long softly(Seen big, Seen small, long time, boolean going) {
      for (Seen seen : new Seen[]{big, small}) {
         if (seen == null || !seen.plays(time)) {
            continue;
         }

         AnimationLine line = seen.line;
         long left = going ? line.softOut() && time >= line.until() - line.going() ? line.until() - time : 0L
            : line.softIn() && time < line.from() + line.coming() ? line.from() + line.coming() - time : 0L;
         if (left > 0L) {
            return left / TICK;
         }
      }
      return 0L;
   }
}
