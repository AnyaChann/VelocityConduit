package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.actions.LoadNow;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import java.util.List;

/** M40a: what the plugin knows about itself, for the Overview page. Read when a page asks; without a plugin nothing is known. */
public interface OverviewFacts {
   /** How many are loaded and switched on, and how many are switched off. */
   record Count(int on, int off) {
   }

   /** When the plugin started (epoch milliseconds). */
   long started();

   /** How many times the definitions were loaded; another number says that they may be different ones now. */
   int loads();

   Count commands();

   Count triggers();

   /** The triggers that the clock starts, as seen at a moment ({@link TriggerManager#upcoming}). */
   List<TriggerManager.Upcoming> upcoming(long moment);

   /** M44d: whether a command of this name is there now. */
   default boolean hasCommand(String name) {
      return false;
   }

   /** M43b: what the plugin did in the last hour. */
   default LoadNow load() {
      return LoadNow.NOTHING;
   }

   OverviewFacts NONE = new OverviewFacts() {
      @Override
      public long started() {
         return 0L;
      }

      @Override
      public int loads() {
         return 0;
      }

      @Override
      public Count commands() {
         return new Count(0, 0);
      }

      @Override
      public Count triggers() {
         return new Count(0, 0);
      }

      @Override
      public List<TriggerManager.Upcoming> upcoming(long moment) {
         return List.of();
      }
   };
}
