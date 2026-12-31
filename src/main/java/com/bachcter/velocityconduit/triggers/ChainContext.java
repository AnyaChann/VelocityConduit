package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.ChainLink;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import java.util.List;

/**
 * One trigger run's place in a chain: the shared {@link ChainRun} plus the path of triggers that led here (the one
 * that started the event first, the running trigger last). The path is what lets a refused call tell whether it is
 * part of a loop, and how deep the chain is.
 *
 * <p>M43b: it also knows how long the way here has paused. A loop without an end needs a pause now and then, or it would
 * keep a processor busy for nothing: every run costs {@link #RUN_MILLIS} of it, and one that has none left waits for
 * {@link #BREATH_MILLIS} before it starts. So a loop that forgets its delay makes 20 turns a second, one that waits a tick in
 * every turn is never held up, and a story of a hundred triggers in a row begins at once.
 */
final class ChainContext implements ChainLink {
   static final long RUN_MILLIS = 5L;
   /** Enough for a hundred runs without any pause between them. */
   static final long MOST_REST_MILLIS = 500L;
   /** One tick of the game. */
   static final long BREATH_MILLIS = 50L;

   private final ChainRun run;
   private final TriggerManager manager;
   private final List<String> path;
   /** What is left of the pauses on the way here. One thread at a time works on the list of a trigger. */
   private volatile long rest;

   /** The first trigger of a chain. */
   ChainContext(ChainRun run, TriggerManager manager, String root) {
      this(run, manager, List.of(root), MOST_REST_MILLIS - RUN_MILLIS);
   }

   private ChainContext(ChainRun run, TriggerManager manager, List<String> path, long rest) {
      this.run = run;
      this.manager = manager;
      this.path = List.copyOf(path);
      this.rest = rest;
   }

   /** A trigger that this one starts. */
   ChainContext next(List<String> path) {
      return new ChainContext(this.run, this.manager, path, Math.max(0L, this.rest - RUN_MILLIS));
   }

   /** The same place after a pause that is not one of its list. */
   ChainContext after(long millis) {
      return new ChainContext(this.run, this.manager, this.path, Math.min(MOST_REST_MILLIS, this.rest + millis));
   }

   /** Whether what it starts has to wait first. */
   boolean isOutOfBreath() {
      return this.rest < RUN_MILLIS && this.run.settings().isEndless();
   }

   ChainRun run() {
      return this.run;
   }

   List<String> path() {
      return this.path;
   }

   @Override
   public boolean aborted() {
      return this.run.aborted();
   }

   @Override
   public void call(String target, ExecutionContext context) {
      this.manager.call(this, target, context);
   }

   @Override
   public List<String> triggers() {
      return this.path;
   }

   @Override
   public boolean waits(long millis) {
      this.rest = Math.min(MOST_REST_MILLIS, this.rest + millis);
      return this.manager.waits(this.run, this.path.get(this.path.size() - 1));
   }

   @Override
   public void goesOn() {
      this.run.goesOn();
   }
}
