package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Messages;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * M43b: the one clock for everything that waits: a delay in a list of actions, a boss bar that ends, a call that is tried
 * again. What is due stands in line, and a few lanes work it off on the threads Velocity keeps for this plugin.
 *
 * <p>So a thousand delays that end in the same moment do not start hundreds of threads at once. And what is slow, such as a
 * placeholder that waits for another plugin's database, holds up only itself: a lane that has been busy with one thing for
 * {@link #SLOW_MILLIS} no longer counts as one, and another opens in its place.
 */
public final class Later {
   /** So many lanes work side by side; nearly everything that waits is done in far less than a millisecond. */
   static final int FEW = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors()));
   /** So many lanes there are at most, the slow ones included: each may cost the proxy 100 KB. */
   static final int MANY = 256;
   /** A lane that is busy with one thing for so long is slow. */
   static final long SLOW_MILLIS = 20L;
   private static final long SAY_AGAIN_MILLIS = 60_000L;

   private static volatile ActionSequence.Scheduler instead;
   private static volatile java.util.function.LongSupplier insteadOfTime;
   private static final Later ALL = new Later(
      lane -> VelocityConduit.instance.getProxy().getScheduler().buildTask(VelocityConduit.instance, lane).schedule(),
      error -> VelocityConduit.instance.getLogger().error(Messages.server("log.action.laterFailed"), error),
      behind -> VelocityConduit.instance.getLogger().warn(Messages.server("log.action.allLanesSlow", "count", MANY, "behind", behind))
   );

   private final Executor threads;
   private final Consumer<Throwable> onError;
   private final Consumer<Integer> onFull;
   private final ScheduledThreadPoolExecutor clock;
   /** What is due, the oldest first. */
   private final ArrayDeque<Runnable> due = new ArrayDeque<>();
   private final List<Lane> lanes = new ArrayList<>();
   /** How many of the lanes are slow. */
   private int slow;
   /** Whether a look at how the lanes get on is on its way. */
   private boolean watching;
   private long said;

   /**
    * @param threads runs a lane; it needs a thread of its own for it
    * @param onError what a task threw
    * @param onFull  every lane there may be is slow, and so many tasks stand behind them; said once a minute
    */
   public Later(Executor threads, Consumer<Throwable> onError, Consumer<Integer> onFull) {
      this.threads = threads;
      this.onError = onError;
      this.onFull = onFull;
      this.clock = new ScheduledThreadPoolExecutor(1, run -> {
         Thread thread = new Thread(run, "VelocityConduit - Clock");
         thread.setDaemon(true);
         return thread;
      });
      this.clock.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
   }

   /** Runs the task after the delay, on a thread of the plugin. */
   public static void run(long delayMillis, Runnable task) {
      ActionSequence.Scheduler replacement = instead;
      if (replacement == null) {
         ALL.schedule(delayMillis, task);
      } else {
         replacement.schedule(delayMillis, task);
      }
   }

   /** For checks: runs what waits instead, on a clock of their own; null for the real one again. */
   public static void use(ActionSequence.Scheduler scheduler, java.util.function.LongSupplier millis) {
      use(scheduler);
      insteadOfTime = millis;
   }

   /** M43d: how late it is in milliseconds, only to tell how much time has gone by. */
   static long millis() {
      java.util.function.LongSupplier other = insteadOfTime;
      return other != null ? other.getAsLong() : System.nanoTime() / 1_000_000L;
   }

   /** For checks: another scheduler; null for the usual one. */
   public static void use(ActionSequence.Scheduler scheduler) {
      instead = scheduler;
   }

   /** How the one clock of the plugin gets on now. */
   public static Load load() {
      return ALL.now();
   }

   /**
    * @param behind what is due and has no lane yet
    * @param lanes  how many work now
    * @param slow   how many of them have been busy with one thing for a while
    */
   public record Load(int behind, int lanes, int slow) {
   }

   public synchronized Load now() {
      return new Load(this.due.size(), this.lanes.size(), this.slow);
   }

   public void schedule(long delayMillis, Runnable task) {
      if (delayMillis <= 0L) {
         this.offer(task);
      } else {
         this.clock.schedule(() -> this.offer(task), delayMillis, TimeUnit.MILLISECONDS);
      }
   }

   /** For checks: nothing waits any more, and the clock's thread ends. */
   public void close() {
      this.clock.shutdownNow();
   }

   /** One of the threads that work off what is due. */
   private final class Lane implements Runnable {
      /** When it took what it is busy with. */
      private long since = System.nanoTime();
      private boolean slow;

      @Override
      public void run() {
         for (Runnable task = Later.this.next(this); task != null; task = Later.this.next(this)) {
            try {
               task.run();
            } catch (Throwable error) {
               Later.this.onError.accept(error);
            }
         }
      }
   }

   private void offer(Runnable task) {
      Lane lane = null;
      synchronized (this) {
         this.due.add(task);
         if (this.lanes.size() - this.slow < FEW && this.lanes.size() < MANY) {
            lane = this.open();
         } else {
            this.watchSoon();
         }
      }

      if (lane != null) {
         this.start(lane);
      }
   }

   private Lane open() {
      Lane lane = new Lane();
      this.lanes.add(lane);
      return lane;
   }

   private void start(Lane lane) {
      try {
         this.threads.execute(lane);
      } catch (RuntimeException refused) {
         // the proxy is stopping and takes no more work
         synchronized (this) {
            this.end(lane);
         }
      }
   }

   private void end(Lane lane) {
      if (this.lanes.remove(lane) && lane.slow) {
         this.slow--;
      }
   }

   /** What the lane does next; null when it is to end. */
   private synchronized Runnable next(Lane lane) {
      if (lane.slow) {
         lane.slow = false;
         this.slow--;
         if (this.lanes.size() - this.slow > Math.max(FEW, this.slow)) {
            this.end(lane); // others stood in for it, and they are enough
            return null;
         }
      }

      Runnable task = this.due.poll();
      if (task == null) {
         this.end(lane);
      } else {
         lane.since = System.nanoTime();
      }

      return task;
   }

   private void watchSoon() {
      if (!this.watching) {
         this.watching = true;
         this.clock.schedule(this::watch, SLOW_MILLIS, TimeUnit.MILLISECONDS);
      }
   }

   /** Something is due and all lanes are taken: opens more for those that are slow, twice as many each time. */
   private void watch() {
      List<Lane> more = new ArrayList<>();
      int behind = 0;
      synchronized (this) {
         this.watching = false;
         long now = System.nanoTime();
         for (Lane lane : this.lanes) {
            if (!lane.slow && now - lane.since >= TimeUnit.MILLISECONDS.toNanos(SLOW_MILLIS)) {
               lane.slow = true;
               this.slow++;
            }
         }

         while (more.size() < this.due.size() && this.lanes.size() < MANY && this.lanes.size() - this.slow < Math.max(FEW, this.slow)) {
            more.add(this.open());
         }

         if (!this.due.isEmpty()) {
            this.watchSoon();
            if (this.slow >= MANY && (this.said == 0L || now - this.said >= TimeUnit.MILLISECONDS.toNanos(SAY_AGAIN_MILLIS))) {
               this.said = now;
               behind = this.due.size();
            }
         }
      }

      more.forEach(this::start);
      if (behind > 0) {
         this.onFull.accept(behind);
      }
   }
}
