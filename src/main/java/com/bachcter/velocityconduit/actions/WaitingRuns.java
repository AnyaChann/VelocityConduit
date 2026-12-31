package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What waits at a delay for its time to go on: lists of actions, triggers to be tried again, and boss bars to be taken away. A list may wait for hours
 * and there is no limit on how many do, but each one holds its player and all it knows, about 1 KB. So what waits for a
 * player who has left is let go at once, and when lists pile up faster than their delays end, they stop at their delay before
 * the proxy runs out of memory: first the ones that wait many times over for the same player.
 */
public final class WaitingRuns {
   /** Room for all lists together, by the memory the proxy may use: 131,072 with 512 MB. */
   private static final int MOST = (int)Math.max(50_000L, Math.min(1_000_000L, Runtime.getRuntime().maxMemory() / 4096L));
   /** When half of the room is taken, a list that waits this often for one player waits no more for that player. */
   private static final int SAME = 10;
   private static final long SAY_AGAIN_MILLIS = 60_000L;
   private static final WaitingRuns ALL = new WaitingRuns(MOST);

   private final int most;
   /** By the connection, not by the name: someone who joins again is another player. The runs without a player are under null. */
   private final Map<Player, Set<Kept>> byPlayer = new IdentityHashMap<>();
   private int size;
   private long said;

   public WaitingRuns(int most) {
      this.most = most;
   }

   /** The one all lists of actions use. */
   public static WaitingRuns all() {
      return ALL;
   }

   /** One that waits, for a time ({@link #after}) or for somebody to say that it is its turn ({@link #run}). */
   public final class Kept implements Runnable {
      private final Object list;
      private final Player player;
      private Runnable task;
      private Runnable dropped;

      Kept(Object list, Player player, Runnable task, Runnable dropped) {
         this.list = list;
         this.player = player;
         this.task = task;
         this.dropped = dropped;
      }

      /** Its time comes after the delay. */
      public void after(long delayMillis, ActionSequence.Scheduler scheduler) {
         try {
            scheduler.schedule(delayMillis, this);
         } catch (RuntimeException e) {
            this.drop();
            throw e;
         }
      }

      /** Its time has come. The scheduler may keep this object long after the player left; by then it holds nothing. */
      @Override
      public void run() {
         Runnable next = WaitingRuns.this.take(this);
         if (next != null) {
            next.run();
         }
      }

      /** It is not wanted any more: its task will not run. */
      public void drop() {
         Runnable told = WaitingRuns.this.letGo(this);
         if (told != null) {
            told.run();
         }
      }
   }

   /**
    * Keeps something that waits.
    *
    * @param list    what waits; it is compared to tell how often the same one waits for a player
    * @param player  null for a run without a player
    * @param task    what to do when its time has come
    * @param dropped told when that will not happen, because the player has left for instance; may be null
    * @return null when there is no room for it
    */
   public synchronized Kept keep(Object list, Player player, Runnable task, Runnable dropped) {
      Set<Kept> own = this.byPlayer.get(player);
      if (this.size >= this.most || this.size >= this.most / 2 && own != null && own.stream().filter(one -> one.list == list).limit(SAME).count() == SAME) {
         return null;
      }

      if (own == null) {
         own = new HashSet<>(4);
         this.byPlayer.put(player, own);
      }

      Kept kept = new Kept(list, player, task, dropped);
      own.add(kept);
      this.size++;
      return kept;
   }

   /**
    * Runs the task after the delay, unless the player has left by then or has left already.
    *
    * @param list   what waits; it is compared to tell how often the same one waits for a player
    * @param player null for a run without a player
    * @return false when there is no room for it: the task will not run
    */
   public boolean start(Object list, Player player, long delayMillis, ActionSequence.Scheduler scheduler, Runnable task) {
      if (player != null && !player.isActive()) {
         return true;
      }

      Kept kept = this.keep(list, player, task, null);
      if (kept == null) {
         return false;
      }

      kept.after(delayMillis, scheduler);
      return true;
   }

   private synchronized Runnable take(Kept kept) {
      Runnable task = kept.task;
      this.forget(kept);
      return task;
   }

   private synchronized Runnable letGo(Kept kept) {
      Runnable dropped = kept.task == null ? null : kept.dropped;
      this.forget(kept);
      return dropped;
   }

   private void forget(Kept kept) {
      kept.task = null;
      kept.dropped = null;
      Set<Kept> own = this.byPlayer.get(kept.player);
      if (own != null && own.remove(kept)) {
         this.size--;
         if (own.isEmpty()) {
            this.byPlayer.remove(kept.player);
         }
      }
   }

   /** The player has left the proxy: nothing waits for them any more. */
   public void left(Player player) {
      List<Runnable> told = new ArrayList<>();
      synchronized (this) {
         Set<Kept> own = this.byPlayer.remove(player);
         if (own != null) {
            this.size -= own.size();
            for (Kept kept : own) {
               if (kept.dropped != null) {
                  told.add(kept.dropped);
               }

               kept.task = null;
               kept.dropped = null;
            }
         }
      }

      told.forEach(Runnable::run);
   }

   /** How many wait now. */
   public synchronized int size() {
      return this.size;
   }

   /** Whether to say that there is no room: once a minute, for it can be true thousands of times a second. */
   public synchronized boolean say(long now) {
      if (this.said != 0L && now - this.said < SAY_AGAIN_MILLIS) {
         return false;
      }

      this.said = now;
      return true;
   }
}
