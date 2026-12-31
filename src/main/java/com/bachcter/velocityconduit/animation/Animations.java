package com.bachcter.velocityconduit.animation;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.animation.Animation.Audience;
import com.bachcter.velocityconduit.animation.Animation.Busy;
import com.bachcter.velocityconduit.animation.LineSettings.Place;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Plays animations. One clock, which runs only while something plays, looks 20 times a second at every animation and sends
 * what has changed; a moment is worked out once, however many players see it. What stands where on a player's screen is
 * known here, so that two animations never fight for the same place.
 *
 * <p>What the game does by itself: a title is gone when its time is up, so it is sent again before that; an action bar
 * stays for three seconds, the last of which it fades. While the game lets a text fade, nothing can be changed about it.
 */
public final class Animations {
   private static final long TICK = Sentence.TICK;
   /** How long the game shows an action bar. */
   public static final long BAR_SHOWN = 3_000L;
   /**
    * How long the clock may send in each tick, in nanoseconds: so much for every core of the machine, up to {@link #SHARE}. The
    * threads of the network need about eight times as long again for the same messages (measured for M41, with 1,000 players),
    * so all of it is a fifth of the processor at most, and less of a large one. When more would have to be sent, everybody sees
    * fewer moments, and the proxy keeps its time for the players' own traffic. The time itself is looked at, because the same
    * message costs one machine several times what it costs another.
    */
   private static final long CORE_SHARE = 1_000_000L;
   private static final long SHARE = 20_000_000L;
   /** So few games a tick are always served, however long that takes: nobody has to miss something because of one slow moment. */
   private static final int FEW = 50;
   /** So many ticks at most are left out after something that took long, such as a boss bar that a thousand games see. */
   private static final int LONGEST_REST = 10;
   /**
    * An animation that waits for its turn is not shown when that would be later than this. Something that comes faster than it
    * can be shown, such as chat lines as titles, would else be further behind with every one.
    */
   private static final long LONGEST_WAIT = 60_000L / TICK;

   private static volatile Animations all;

   /** Calls something every 50 milliseconds, and returns how to end that. */
   @FunctionalInterface
   public interface Ticker {
      Runnable start(Runnable tick);
   }

   private final LongSupplier clock;
   private final Ticker ticker;
   private final Executor aside;
   private final Supplier<? extends Collection<Player>> online;
   private final Consumer<Throwable> onError;
   private final LongSupplier nanos;
   private final long share;
   private final List<AnimationSession> sessions = new ArrayList<>();
   /** By the connection, not by the name: someone who joins again is another player. */
   private final Map<Player, Screen> screens = new IdentityHashMap<>();
   private final AtomicBoolean ticking = new AtomicBoolean();
   private Runnable stopTicker;
   private long base;
   private long said;
   /** The time that may still be spent; less than 0 after something that took longer than was left. */
   private long credit;
   /** Whose turn it is first in the next tick, counted through all who have one. */
   private int next;

   /**
    * @param clock  milliseconds that only go forward
    * @param aside  where placeholders are read again while something plays: other plugins may answer slowly
    * @param online everybody on the network
    */
   public Animations(LongSupplier clock, Ticker ticker, Executor aside, Supplier<? extends Collection<Player>> online, Consumer<Throwable> onError) {
      this(clock, ticker, aside, online, onError, System::nanoTime, Runtime.getRuntime().availableProcessors());
   }

   /**
    * @param nanos what the clock's own work is measured with
    * @param cores how many the machine has for this proxy
    */
   public Animations(
      LongSupplier clock, Ticker ticker, Executor aside, Supplier<? extends Collection<Player>> online, Consumer<Throwable> onError, LongSupplier nanos, int cores
   ) {
      this.clock = clock;
      this.ticker = ticker;
      this.aside = aside;
      this.online = online;
      this.onError = onError;
      this.nanos = nanos;
      this.share = Math.min(SHARE, CORE_SHARE * cores);
   }

   /** The one of this proxy. */
   public static Animations all() {
      Animations one = all;
      if (one == null) {
         synchronized (Animations.class) {
            one = all;
            if (one == null) {
               one = new Animations(() -> System.nanoTime() / 1_000_000L,
                  tick -> plugin().getProxy().getScheduler().buildTask(plugin(), tick).delay(TICK, TimeUnit.MILLISECONDS).repeat(TICK, TimeUnit.MILLISECONDS).schedule()::cancel,
                  work -> plugin().getProxy().getScheduler().buildTask(plugin(), work).schedule(),
                  () -> plugin().getProxy().getAllPlayers(),
                  error -> plugin().getLogger().warn(Messages.server("log.animation.failed"), error));
               all = one;
            }
         }
      }
      return one;
   }

   private static VelocityConduit plugin() {
      return VelocityConduit.instance;
   }

   /** For checks: another clock and another ticker; null for the usual ones. */
   public static void use(Animations animations) {
      all = animations;
   }

   /** What stands on one player's screen, and until when. */
   static final class Screen {
      final List<AnimationSession> sessions = new ArrayList<>(2);
      /** Until when a plain action bar or title of ours is there, by the clock. */
      private long barUntil;
      private long titleUntil;
   }

   /**
    * An animation that has begun, or that waits for its turn.
    *
    * @param millis from now until it is over; 0 when it is not shown
    */
   public record Run(long millis, Runnable stop) {
      private static final Run NONE = new Run(0L, () -> {
      });
   }

   // ---- beginning

   /** Plays it for everybody it is meant for. */
   public Run start(Animation animation, ExecutionContext context, List<CommandParameter> parameters) {
      Player player = context.player();
      Predicate<Player> allowed = animation.permission() == null ? any -> true : one -> one.hasPermission(animation.permission());
      Predicate<Player> audience = null;
      if (animation.to() == Audience.EVERYONE) {
         audience = allowed;
      } else if (animation.to() == Audience.SERVER && server(player) != null) {
         String server = server(player);
         audience = one -> server.equals(server(one)) && allowed.test(one);
      } else if (animation.to() == Audience.CHOSEN) {
         audience = animation.chosen().meant(context).and(allowed);
      }
      List<Player> viewers = audience != null ? this.online.get().stream().filter(audience).toList() : player != null && player.isActive() && allowed.test(player) ? List.of(player) : List.of();
      return this.begin(animation, animation.id(), animation.busy(), new RunWords(context, parameters, animation.texts()), audience, viewers);
   }

   /** Shows it to {@code context.player()} alone, in the place of whatever is there. */
   public Run show(Animation animation, ExecutionContext context, List<CommandParameter> parameters) {
      return this.begin(animation, "show " + animation.id(), Busy.REPLACE, new RunWords(context, parameters, animation.texts()), null, List.of(context.player()));
   }

   private static String server(Player player) {
      return player == null ? null : player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
   }

   private Run begin(Animation animation, String id, Busy busy, RunWords words, Predicate<Player> audience, List<Player> viewers) {
      AnimationScene scene = animation.scene(words);
      if (scene.lasts() == 0L || scene.empty() || audience == null && viewers.isEmpty()) {
         return Run.NONE;
      }

      synchronized (this) {
         if (this.stopTicker == null) {
            this.base = this.clock.getAsLong();
            this.credit = this.share;
            this.stopTicker = this.ticker.start(this::tick);
         }

         long now = this.now();
         int places = animation.places();
         boolean here = audience != null && (animation.to() == Audience.SERVER || animation.to() == Audience.CHOSEN && animation.chosen().who() == com.bachcter.velocityconduit.actions.Recipients.Who.SERVER);
         AnimationSession main = new AnimationSession(this, animation, id, busy, words, scene, now, audience, here);
         Map<Long, AnimationSession> later = new TreeMap<>();
         for (Player viewer : viewers) {
            long free = busy == Busy.REPLACE ? now : this.free(viewer, places, id, now);
            if (free <= now) {
               this.takeOver(viewer, places, id);
               main.join(viewer);
               continue;
            }

            main.passOver(viewer);
            if (busy == Busy.WAIT && free - now <= LONGEST_WAIT && !this.waits(viewer, id, words, now)) {
               later.computeIfAbsent(free, start -> {
                  RunWords own = words.copy();
                  return new AnimationSession(this, animation, id, busy, own, scene.with(own), start, null, here);
               }).join(viewer);
            }
         }

         List<AnimationSession> begun = new ArrayList<>(later.values());
         if (audience != null || !main.empty()) {
            begun.add(0, main);
         }
         if (begun.isEmpty()) {
            this.rest();
            return Run.NONE;
         }

         this.sessions.addAll(begun);
         if (begun.get(0) == main) {
            long began = this.nanos.getAsLong();
            List<AnimationSession.Turn> first = new ArrayList<>();
            main.turns(now, first);
            first.forEach(turn -> turn.take(now));
            this.spent(began);
         }
         // a list of actions waits as long for a whole network as if nobody had something else on their screen
         return new Run((begun.get(0).start() - now) * TICK + scene.lasts(), () -> {
            synchronized (this) {
               begun.forEach(AnimationSession::stop);
            }
         });
      }
   }

   /** The tick in which these places of a player's screen are free, and that same animation is over for them. */
   long free(Player viewer, int places, String id, long now) {
      Screen screen = this.screens.get(viewer);
      if (screen == null) {
         return now;
      }

      long free = now;
      for (AnimationSession session : screen.sessions) {
         int shared = session.places(viewer) & (session.id().equals(id) ? places : places & ~Animation.BOSS_BAR);
         if (shared != 0) {
            free = Math.max(free, session.start() + session.until(shared));
         }
      }
      long plain = Math.max((places & Animation.ACTION_BAR) != 0 ? screen.barUntil : 0L, (places & Animation.TITLE) != 0 ? screen.titleUntil : 0L);
      return Math.max(free, now + (Math.max(0L, plain - this.clock.getAsLong()) + TICK - 1L) / TICK);
   }

   /** Whether the same animation with the same words waits for its turn at this player already; it does not wait twice. */
   private boolean waits(Player viewer, String id, RunWords words, long now) {
      Screen screen = this.screens.get(viewer);
      return screen != null && screen.sessions.stream().anyMatch(session -> session.start() > now && session.id().equals(id) && session.words().same(words));
   }

   /** Nothing else is shown to the player at these places any more, and nothing waits for them. */
   void takeOver(Player viewer, int places, String id) {
      Screen screen = this.screens.get(viewer);
      if (screen == null) {
         return;
      }

      if ((places & Animation.ACTION_BAR) != 0) {
         screen.barUntil = 0L;
      }
      if ((places & Animation.TITLE) != 0) {
         screen.titleUntil = 0L;
      }
      for (AnimationSession session : List.copyOf(screen.sessions)) {
         session.lose(viewer, session.id().equals(id) ? places : places & ~Animation.BOSS_BAR);
      }
   }

   // ---- what else happens to a screen

   Screen screen(Player viewer) {
      return this.screens.computeIfAbsent(viewer, any -> new Screen());
   }

   /** The viewer does not see that animation any more. */
   void leaves(Player viewer, AnimationSession session) {
      Screen screen = this.screens.get(viewer);
      if (screen != null) {
         screen.sessions.remove(session);
      }
   }

   /** The player is shown a plain title or action bar: it takes the place of an animation there. */
   public synchronized void plain(Player player, Place place, long millis) {
      if (!player.isActive()) {
         return;
      }

      this.takeOver(player, Animation.place(place), null);
      Screen screen = this.screen(player);
      if (place == Place.ACTIONBAR) {
         screen.barUntil = this.clock.getAsLong() + millis;
      } else {
         screen.titleUntil = this.clock.getAsLong() + millis;
      }
   }

   public void plainBar(Player player) {
      this.plain(player, Place.ACTIONBAR, BAR_SHOWN);
   }

   /**
    * The player goes to another server, and their game has heard nothing from it yet. What is for the server they leave ends
    * now: a moment later it would take away what the new one shows to those who come.
    */
   public synchronized void goes(Player player) {
      Screen screen = this.screens.get(player);
      if (screen != null) {
         List.copyOf(screen.sessions).forEach(session -> session.goes(player));
      }
   }

   /** The player has come to another server, where the game has cleared the screen. */
   public synchronized void arrived(Player player) {
      Screen screen = this.screens.get(player);
      if (screen != null) {
         screen.sessions.forEach(session -> session.cleared(player));
      }
   }

   /** The player has left the proxy. */
   public synchronized void left(Player player) {
      Screen screen = this.screens.remove(player);
      if (screen != null) {
         screen.sessions.forEach(session -> session.forget(player));
      }
   }

   /** Ends everything and takes it off every screen. */
   public synchronized void stop() {
      List.copyOf(this.sessions).forEach(AnimationSession::stop);
      this.sessions.clear();
      this.rest();
   }

   /** For checks: how many animations play or wait. */
   public synchronized int size() {
      return this.sessions.size();
   }

   // ---- the clock

   private long now() {
      return Math.round((this.clock.getAsLong() - this.base) / (double)TICK);
   }

   private void rest() {
      if (this.sessions.isEmpty() && this.stopTicker != null) {
         this.stopTicker.run();
         this.stopTicker = null;
      }
   }

   private void tick() {
      if (!this.ticking.compareAndSet(false, true)) {
         return; // the last one takes longer than a tick: the next one shows where everything is then
      }
      try {
         synchronized (this) {
            long began = this.nanos.getAsLong();
            long now = this.now();
            List<AnimationSession.Turn> turns = new ArrayList<>();
            for (AnimationSession session : List.copyOf(this.sessions)) {
               try {
                  session.finish(now);
                  session.prepare(now);
                  session.turns(now, turns);
               } catch (RuntimeException error) {
                  this.report(error);
                  session.stop();
               }
            }
            this.serve(turns, now, began);
            this.sessions.removeIf(AnimationSession::over);
            this.rest();
         }
      } finally {
         this.ticking.set(false);
      }
   }

   /** One after another, as long as there is time for it; the next tick goes on where this one ends. */
   private void serve(List<AnimationSession.Turn> turns, long now, long began) {
      this.credit = Math.min(this.share, this.credit + this.share);
      int first = turns.isEmpty() ? 0 : this.next % turns.size();
      int served = 0;
      for (int at = 0; at < turns.size(); at++) {
         AnimationSession.Turn turn = turns.get((first + at) % turns.size());
         served += turn.viewers();
         if (served > FEW && this.nanos.getAsLong() - began >= this.credit) {
            this.next = (first + at) % turns.size();
            break;
         }
         try {
            if (!turn.of().over()) {
               turn.take(now);
            }
         } catch (RuntimeException error) {
            this.report(error);
            turn.of().stop();
         }
      }
      this.spent(began);
   }

   /** The time since then is gone. */
   private void spent(long began) {
      this.credit = Math.max(this.credit - (this.nanos.getAsLong() - began), -LONGEST_REST * this.share);
   }

   Collection<Player> online() {
      return List.copyOf(this.online.get());
   }

   void aside(Runnable work) {
      this.aside.execute(work);
   }

   /** Once a minute at most: what fails, fails 20 times a second. */
   void report(Throwable error) {
      long now = this.clock.getAsLong();
      if (this.said == 0L || now - this.said >= 60_000L) {
         this.said = now;
         this.onError.accept(error);
      }
   }
}
