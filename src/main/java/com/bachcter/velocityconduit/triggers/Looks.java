package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.velocitypowered.api.proxy.Player;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The look at everybody, about once a second. It runs the triggers no event starts: {@code interval}, {@code schedule} and
 * {@code conditions_met}; {@link TriggerManager} says what each of them does. Never two looks at the same time (M40f): one
 * that comes while another is still busy leaves everything to the next.
 *
 * <p>M43b: with very many triggers and players this is the most work the plugin has, so
 * <ul>
 *   <li>a trigger whose conditions cannot hold on the server a player is on is not asked at all ({@link TriggerSet.Places});</li>
 *   <li>what is known of a player is put together once for all triggers, and what costs more is asked once in a look;</li>
 *   <li>what has to be remembered is a bit for each condition and a number for each interval;</li>
 *   <li>on a real proxy the work is spread over the second ({@link Pace}).</li>
 * </ul>
 */
final class Looks {
   /** M40f: how many minutes late a schedule trigger still runs, when the looks before were busy during its minute. */
   private static final long LATE_MINUTES = 5L;
   /** M40f: a trigger that has not come back for this long is left to itself, and the looks go on without it. */
   static final long STUCK_AFTER_MILLIS = 10_000L;

   private final TriggerManager manager;
   /** What is remembered about each player on the proxy, from the moment their join has been handled. */
   private final Map<UUID, Watched> watched = new ConcurrentHashMap<>();
   /** M37: the conditions_met triggers whose conditions threw at the last look; said once, not every second. */
   private final Set<String> broken = ConcurrentHashMap.newKeySet();
   /** Timers of the interval triggers that run for the proxy: trigger key to {next run, every}. */
   private final Map<String, long[]> proxyTimers = new ConcurrentHashMap<>();
   /** The last minute (epoch minutes) each schedule trigger has looked at; a run needs the minute to change. */
   private final Map<String, Long> scheduleMinutes = new ConcurrentHashMap<>();
   /** The local minute each schedule trigger last ran in, so the repeated hour when daylight saving time ends runs it once. */
   private final Map<String, LocalDateTime> scheduleFired = new ConcurrentHashMap<>();
   /** M43e: the conditions_met triggers of the proxy whose conditions held at the last look. */
   private final Set<String> proxyHeld = ConcurrentHashMap.newKeySet();
   /** M40f: the look under way, or null. */
   private final AtomicReference<Look> under = new AtomicReference<>();
   /** M40f: the triggers that hold up a look which was given up; left out until they come back, or a reload replaces them. */
   private final Set<Trigger> stuck = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
   /** Counts the looks. */
   private volatile int number;
   /** How long the last look was busy, in nanoseconds. */
   private volatile long lastWork;

   Looks(TriggerManager manager) {
      this.manager = manager;
   }

   /** What the looks remember about one player. The numbers in it go by the places in one trigger set. */
   private static final class Watched {
      private final Player player;
      /** The number of the look that was under way, or the last one, when this began. */
      private final int since;
      private TriggerSet.Places intervals;
      /** When each interval trigger runs next. */
      private long[] due;
      private long first;
      private TriggerSet.Places conditions;
      /** Which conditions held at the last look; null for somebody whose join has not been handled. Written last when they join. */
      private volatile BitSet held;
      private String server;

      private Watched(Player player, int since) {
         this.player = player;
         this.since = since;
      }

      /** The timers, each 'every' from now unless it is known already: a reload may have moved, changed or added triggers. */
      private void timersFor(TriggerSet.Places places, long now, boolean joining) {
         if (this.intervals == places) {
            return;
         }

         long[] times = new long[places.triggers.length];
         for (int place = 0; place < times.length; place++) {
            Trigger trigger = places.triggers[place];
            int before = this.intervals == null ? -1 : this.intervals.of(trigger.stateKey());
            times[place] = before >= 0 && this.intervals.triggers[before].everyMillis() == trigger.everyMillis() ? this.due[before]
               : joining && trigger.startOnJoin() ? now : now + trigger.everyMillis();
         }

         this.intervals = places;
         this.due = times;
         this.sumUp();
      }

      private void sumUp() {
         long earliest = Long.MAX_VALUE;
         for (long time : this.due) {
            earliest = Math.min(earliest, time);
         }

         this.first = earliest;
      }

      /** There are no conditions to look at now: one that comes back later starts anew. */
      private void forgetConditions(TriggerSet.Places none) {
         if (this.held != null && this.conditions != none) {
            this.conditions = none;
            this.held = new BitSet();
         }
      }

      /** What held, for the conditions of today and the server the player is on: what cannot hold there does not hold. */
      private BitSet heldFor(TriggerSet.Places places, String server) {
         BitSet held = this.held;
         if (this.conditions != places) {
            BitSet moved = new BitSet(places.triggers.length);
            for (int before = held.nextSetBit(0); before >= 0; before = held.nextSetBit(before + 1)) {
               int place = places.of(this.conditions.triggers[before].stateKey());
               if (place >= 0) {
                  moved.set(place);
               }
            }

            held = moved;
            this.conditions = places;
            this.held = moved;
            this.server = null;
         }

         if (!server.equals(this.server)) {
            for (int place = held.nextSetBit(0); place >= 0; place = held.nextSetBit(place + 1)) {
               if (!places.canHold(place, server)) {
                  held.clear(place);
               }
            }

            this.server = server;
         }

         return held;
      }
   }

   /**
    * M40f: one look, and what it is busy with. While it runs, the looks after it stand back, so nobody gets a message
    * twice; each of them also sees whether this one gets on. Without that, a single trigger that never returns (a
    * placeholder of another plugin, waiting for its database) would hold up all the others for good.
    */
   private static final class Look {
      final Thread thread = Thread.currentThread();
      final Pace pace;
      final LoadBook.Entry book;
      private long began;
      private boolean writing;
      /** Written by the look before every step; {@code step} last, so whoever reads it first sees the other two. */
      private Trigger trigger;
      private String player;
      private volatile int step;
      /** What the looks that stood back saw last, and since when. */
      private int seen = -1;
      private long seenSince;

      Look(Pace pace) {
         this.pace = pace;
         this.book = pace == Pace.NONE ? null : LoadBook.all().of(LoadBook.Kind.LOOK, "");
      }

      void on(Trigger trigger, Player player) {
         this.trigger = trigger;
         this.player = player == null ? null : player.getUsername();
         this.step++;
      }

      /** Whether it has been at the same step for {@link #STUCK_AFTER_MILLIS}, as seen by a look at {@code now}. */
      synchronized boolean isStuck(long now) {
         int step = this.step;
         if (step != this.seen) {
            this.seen = step;
            this.seenSince = now;
         }

         return step > 0 && now - this.seenSince >= STUCK_AFTER_MILLIS;
      }

      void write(boolean on) {
         if (this.book != null && this.writing != on) {
            this.writing = on;
            if (on) {
               this.began = this.book.begin();
            } else {
               this.book.end(this.began);
            }
         }
      }
   }

   // ---------------------------------------------------------------- who is there

   /** The player joined the proxy, before their first events: their timers start now, or run at once with 'start: join'. */
   void timersStart(Player player, long now) {
      TriggerSet.Places places = this.manager.current().intervals();
      Watched one = new Watched(player, this.number);
      one.timersFor(places, now, true);
      this.watched.put(player.getUniqueId(), one);
   }

   /** Their join has been handled: from now on their conditions are looked at. None of them has held before. */
   void conditionsStart(Player player) {
      Watched one = this.watched.computeIfAbsent(player.getUniqueId(), id -> new Watched(player, this.number));
      one.conditions = this.manager.current().conditionsMet();
      one.held = new BitSet(one.conditions.triggers.length);
   }

   /** The player left the proxy. Somebody with the same account who is here again by now is another one. */
   void left(Player player) {
      this.watched.computeIfPresent(player.getUniqueId(), (id, one) -> one.player == player ? null : one);
   }

   // ---------------------------------------------------------------- the look

   /** One look on a real proxy: spread over the time until the next one. */
   void spread(Collection<? extends Player> players, long now) {
      this.look(players, now, Pace.after(this.lastWork));
   }

   /** One look that is done when it returns. */
   void atOnce(Collection<? extends Player> players, long now) {
      this.look(players, now, Pace.NONE);
   }

   /**
    * Runs every schedule, every conditions_met trigger whose conditions became true, and every interval trigger that is due
    * for a player who is online and on a server. A player or trigger the timers do not know yet (a reload added the trigger)
    * starts counting from now. Does nothing while an earlier look is still under way; what is due then is still due at the
    * next one. Never throws.
    */
   private void look(Collection<? extends Player> players, long now, Pace pace) {
      Look mine = new Look(pace);
      Look busy = this.under.compareAndExchange(null, mine);
      if (busy != null && !this.goOnWithout(busy, mine, now)) {
         return;
      }

      this.number++;
      if (mine.book != null) {
         mine.book.ran();
      }

      mine.write(true);
      try {
         TriggerSet set = this.manager.current();
         List<Player> online = new ArrayList<>(players);
         this.proxyWide(mine, set, now, online.size());
         this.conditions(mine, set, online);
         this.intervals(mine, set, online, now);
      } finally {
         mine.write(false);
         this.lastWork = pace.worked();
         if (!this.under.compareAndSet(mine, null)) {
            // it was given up, and what held it up has come back after all: that trigger may run again
            this.stuck.remove(mine.trigger);
         }
      }
   }

   /** Whether this look takes the place of the one under way, because that one is stuck in a trigger. */
   private boolean goOnWithout(Look busy, Look mine, long now) {
      if (!busy.isStuck(now)) {
         return false;
      }

      Trigger trigger = busy.trigger;
      this.stuck.add(trigger);
      if (!this.under.compareAndSet(busy, mine)) {
         this.stuck.remove(trigger);
         return false;
      }

      Throwable where = new Throwable(trigger.name());
      where.setStackTrace(busy.thread.getStackTrace());
      this.manager.say(Messages.server("log.trigger.stuck", "trigger", trigger.name(), "file", trigger.file(),
         "player", busy.player == null ? Text.of("log.debug.proxy") : busy.player, "seconds", STUCK_AFTER_MILLIS / 1000L), where);
      return true;
   }

   /** Whether the look may take its next step: false once another has taken its place. */
   private boolean goesOn(Look mine, Trigger trigger, Player player) {
      if (this.under.get() != mine) {
         return false;
      }

      mine.on(trigger, player);
      return true;
   }

   /** Rests, for its share of this moment is used up. @return false when it may not go on after that */
   private boolean rests(Look mine) {
      mine.write(false);
      boolean goesOn = mine.pace.rest();
      mine.write(true);
      ExtraConditions.countAnew();
      return goesOn && this.under.get() == mine;
   }

   private static String serverOf(Player player) {
      return player.isActive() ? player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null) : null;
   }

   // ---------------------------------------------------------------- interval

   private void intervals(Look mine, TriggerSet set, List<Player> online, long now) {
      try {
         TriggerSet.Places places = set.intervals();
         if (places.triggers.length == 0) {
            this.watched.values().forEach(one -> one.intervals = null);
            return;
         }

         Set<UUID> ids = new HashSet<>();
         for (Player player : online) {
            if (mine.pace.isTired() && !this.rests(mine)) {
               return;
            }

            ids.add(player.getUniqueId());
            try {
               this.timers(mine, places, player, now);
            } catch (Exception e) {
               this.manager.say(Messages.server("log.trigger.intervalFailed", "username", player.getUsername()), e);
            }
         }

         // whoever is not here any more, but not those who came while this look was under way
         this.watched.forEach((id, one) -> {
            if (one.since != this.number && !ids.contains(id)) {
               one.intervals = null;
            }
         });
      } catch (Exception e) {
         this.manager.say(Messages.server("log.trigger.intervalClockFailed"), e);
      }
   }

   /**
    * When an interval that was due at {@code due} runs again. It goes on from when it was due, not from when the clock came
    * by, or an interval of a second would now and then miss one; only one that is far behind starts anew.
    */
   private static long next(long due, long every, long now) {
      return now - due < Math.max(every, 1500L) ? due + every : now + every;
   }

   private void timers(Look mine, TriggerSet.Places places, Player player, long now) {
      String server = serverOf(player);
      if (server == null) {
         return;
      }

      Watched one = this.watched.get(player.getUniqueId());
      if (one == null) {
         one = new Watched(player, this.number);
         this.watched.put(player.getUniqueId(), one);
         if (!player.isActive()) {
            this.left(player); // they left this very moment, and nobody would take it away
            return;
         }
      }

      one.timersFor(places, now, false);
      if (now < one.first) {
         return;
      }

      ConditionContext conditions = null;
      for (int place = 0; place < one.due.length; place++) {
         if (now < one.due[place]) {
            continue;
         }

         Trigger trigger = places.triggers[place];
         if (this.stuck.contains(trigger)) {
            continue;
         }

         if (!this.goesOn(mine, trigger, player)) {
            return;
         }

         one.due[place] = next(one.due[place], trigger.everyMillis(), now);
         if (conditions == null) {
            conditions = TriggerManager.onlineContext(player, server, false);
         }

         this.manager.interval(trigger, player, conditions);
         if (mine.pace.isTired()) {
            if (!this.rests(mine) || !server.equals(serverOf(player))) {
               return; // the rest is still due at the next look
            }

            conditions = null;
         }
      }

      one.sumUp();
   }

   // ---------------------------------------------------------------- conditions_met

   /** Looks at the conditions of every conditions_met trigger for every player who has joined. */
   private void conditions(Look mine, TriggerSet set, List<Player> online) {
      try {
         TriggerSet.Places places = set.conditionsMet();
         if (!this.broken.isEmpty()) {
            this.broken.removeIf(key -> places.of(key) < 0);
         }

         if (places.triggers.length == 0) {
            this.watched.values().forEach(one -> one.forgetConditions(places));
            return;
         }

         ExtraConditions.countOnce();
         boolean allGo = this.stuck.isEmpty();
         everybody:
         for (Player player : online) {
            if (mine.pace.isTired() && !this.rests(mine)) {
               return;
            }

            Watched one = this.watched.get(player.getUniqueId());
            String server = one == null || one.held == null ? null : serverOf(player);
            if (server == null) {
               continue;
            }

            boolean first = this.manager.isFirstVisit(player);
            ConditionContext conditions = TriggerManager.onlineContext(player, server, first);
            BitSet held = one.heldFor(places, conditions.server());
            int[] only = places.only(conditions.server());
            int[] anywhere = places.anywhere;
            for (int i = 0, j = 0; i < only.length || j < anywhere.length; ) {
               int place = j == anywhere.length || i < only.length && only[i] < anywhere[j] ? only[i++] : anywhere[j++];
               Trigger trigger = places.triggers[place];
               if (!allGo && this.stuck.contains(trigger)) {
                  continue;
               }

               if (!this.goesOn(mine, trigger, player)) {
                  return;
               }

               boolean met;
               try {
                  met = trigger.condition().test(conditions);
               } catch (Exception e) {
                  if (this.broken.add(trigger.stateKey())) {
                     this.manager.say(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
                  }
                  continue;
               }

               if (!this.broken.isEmpty()) {
                  this.broken.remove(trigger.stateKey());
               }

               if (!met) {
                  held.clear(place);
               } else if (!held.get(place)) {
                  held.set(place);
                  this.manager.conditionsMet(trigger, player, conditions, first);
                  if (mine.pace.isTired()) {
                     if (!this.rests(mine)) {
                        return;
                     }

                     if (!server.equals(serverOf(player))) {
                        continue everybody; // they moved on meanwhile: the next look sees them there
                     }
                  }
               }
            }
         }
      } catch (Exception e) {
         this.manager.say(Messages.server("log.trigger.conditionsClockFailed"), e);
      } finally {
         ExtraConditions.countEachTime();
      }
   }

   // ---------------------------------------------------------------- triggers without a player

   /** Runs the schedule triggers and the proxy-wide interval triggers that are due. */
   private void proxyWide(Look mine, TriggerSet set, long now, int onlinePlayers) {
      try {
         List<Trigger> list = set.proxyWide();
         Set<String> scheduleKeys = new HashSet<>();
         Set<String> intervalKeys = new HashSet<>();
         Set<String> conditionKeys = new HashSet<>();
         for (Trigger trigger : list) {
            if (trigger.schedule() != null) {
               scheduleKeys.add(trigger.stateKey());
            } else if (trigger.listensToInterval()) {
               intervalKeys.add(trigger.stateKey());
            } else if (trigger.on().contains(TriggerType.CONDITIONS_MET)) {
               conditionKeys.add(trigger.stateKey());
            }
         }

         // a trigger that was removed, or changed to the other kind, starts from scratch if it comes back
         this.scheduleMinutes.keySet().removeIf(key -> !scheduleKeys.contains(key));
         this.scheduleFired.keySet().removeIf(key -> !scheduleKeys.contains(key));
         this.proxyTimers.keySet().removeIf(key -> !intervalKeys.contains(key));
         this.proxyHeld.removeIf(key -> !conditionKeys.contains(key));

         long minute = Math.floorDiv(now, 60_000L);
         for (Trigger trigger : list) {
            if (this.stuck.contains(trigger)) {
               continue;
            }

            if (!this.goesOn(mine, trigger, null)) {
               return;
            }

            try {
               if (trigger.schedule() != null) {
                  this.schedule(trigger, minute, onlinePlayers);
               } else if (trigger.listensToInterval()) {
                  // M17F.2: proxy-wide event triggers (server_registered …) have no clock; their event runs them
                  this.proxyInterval(trigger, now, onlinePlayers);
               } else if (trigger.on().contains(TriggerType.CONDITIONS_MET)) {
                  this.proxyConditions(trigger, onlinePlayers);
               }
            } catch (Exception e) {
               this.manager.say(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
            }
         }
      } catch (Exception e) {
         this.manager.say(Messages.server("log.trigger.proxyClockFailed"), e);
      }
   }

   private void schedule(Trigger trigger, long minute, int onlinePlayers) {
      Long last = this.scheduleMinutes.put(trigger.stateKey(), minute);
      // the first look only notes the minute: a trigger loaded during 21:30 does not run for that minute
      if (last == null || last == minute) {
         return;
      }

      // usually only this minute; when the looks before were busy for longer, also the ones nobody looked at (M40f)
      long first = last < minute ? Math.max(last + 1L, minute - LATE_MINUTES) : minute;
      for (long at = minute; at >= first; at--) {
         ZonedDateTime moment = Instant.ofEpochMilli(at * 60_000L).atZone(trigger.schedule().zone());
         if (!trigger.schedule().matches(moment)) {
            continue;
         }

         // a system clock that is set back brings the same minute again; it does not run twice
         LocalDateTime local = moment.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES);
         if (!local.equals(this.scheduleFired.put(trigger.stateKey(), local))) {
            this.manager.proxyWide(trigger, TriggerType.SCHEDULE, onlinePlayers, Map.of());
         }
         return;
      }
   }

   /** M43e: as for a player: what holds at the first look has become true, and what a reload keeps does not begin again. */
   private void proxyConditions(Trigger trigger, int onlinePlayers) {
      if (!trigger.proxyCondition().test(new ProxyConditionContext(onlinePlayers))) {
         this.proxyHeld.remove(trigger.stateKey());
      } else if (this.proxyHeld.add(trigger.stateKey())) {
         this.manager.proxyConditionsMet(trigger);
      }
   }

   private void proxyInterval(Trigger trigger, long now, int onlinePlayers) {
      long[] timer = this.proxyTimers.get(trigger.stateKey());
      if (timer == null || timer[1] != trigger.everyMillis()) {
         this.proxyTimers.put(trigger.stateKey(), new long[]{now + trigger.everyMillis(), trigger.everyMillis()});
         return;
      }

      if (now >= timer[0] && this.proxyTimers.replace(trigger.stateKey(), timer, new long[]{next(timer[0], trigger.everyMillis(), now), trigger.everyMillis()})) {
         this.manager.proxyWide(trigger, TriggerType.INTERVAL, onlinePlayers, Map.of());
      }
   }
}
