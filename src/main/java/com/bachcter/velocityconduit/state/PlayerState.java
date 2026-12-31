package com.bachcter.velocityconduit.state;

import java.util.HashMap;
import java.util.Map;

/**
 * What is kept about one player. Immutable, so a save can read it while a change replaces it. Every change returns the
 * same object when it changes nothing.
 *
 * @param first when the player was first seen (epoch millis)
 * @param last  when they last joined or left
 * @param name  their last known user name, or null
 * @param runs  how often each trigger ran for them, by the trigger's name
 * @param vars  M17F: their variables, by name
 * @param played M43e: how long all their visits have lasted together (milliseconds), since the plugin counts it
 */
record PlayerState(long first, long last, String name, Map<String, Run> runs, Map<String, String> vars, long played) {
   /** How often a trigger ran for one player, and when it last did. */
   record Run(int count, long last) {
   }

   static PlayerState metAt(long now) {
      return new PlayerState(now, now, null, Map.of(), Map.of(), 0L);
   }

   PlayerState activeAt(long now) {
      return new PlayerState(this.first, now, this.name, this.runs, this.vars, this.played);
   }

   PlayerState named(String name) {
      return name.equals(this.name) ? this : new PlayerState(this.first, this.last, name, this.runs, this.vars, this.played);
   }

   PlayerState withVars(Map<String, String> vars) {
      return vars.equals(this.vars) ? this : new PlayerState(this.first, this.last, this.name, this.runs, vars, this.played);
   }

   PlayerState playedFor(long millis) {
      return millis <= 0L ? this : new PlayerState(this.first, this.last, this.name, this.runs, this.vars, this.played + millis);
   }

   /** Whether a trigger's limits let it run for the player now (0 means no limit). */
   boolean mayRun(String trigger, long now, long cooldownMillis, int maxTimes) {
      Run previous = this.runs.get(trigger);
      if (previous == null) {
         return true;
      }

      return (maxTimes <= 0 || previous.count() < maxTimes) && (cooldownMillis <= 0 || now - previous.last() >= cooldownMillis);
   }

   PlayerState ran(String trigger, long now) {
      Map<String, Run> runs = new HashMap<>(this.runs);
      runs.merge(trigger, new Run(1, now), (previous, one) -> new Run(previous.count() + 1, now));
      return this.withRuns(runs);
   }

   /** Without the counters of one trigger, or of every trigger when {@code trigger} is null. */
   PlayerState withoutRuns(String trigger) {
      if (trigger == null ? this.runs.isEmpty() : !this.runs.containsKey(trigger)) {
         return this;
      }

      Map<String, Run> runs = trigger == null ? new HashMap<>() : new HashMap<>(this.runs);
      runs.remove(trigger);
      return this.withRuns(runs);
   }

   private PlayerState withRuns(Map<String, Run> runs) {
      return new PlayerState(this.first, this.last, this.name, Map.copyOf(runs), this.vars, this.played);
   }

   /** About how much memory this takes: a player with 200 variables takes sixty times that of one with none. */
   int bytes() {
      int bytes = 500 + 120 * this.runs.size();
      for (Map.Entry<String, String> variable : this.vars.entrySet()) {
         bytes += 120 + variable.getKey().length() + variable.getValue().length();
      }

      return bytes;
   }

   /** The latest moment that anything here speaks of. */
   private long latest() {
      long latest = this.last;
      for (Run run : this.runs.values()) {
         latest = Math.max(latest, run.last());
      }

      return latest;
   }

   /**
    * One player out of two files that went apart: a copy of ours was written at {@code copiedAt}, and an older version
    * of the plugin then went on from that copy.
    *
    * @param here  what this version's file says; it may hold runs from after the copy (the proxy was killed later)
    * @param there what the older version made of the copy
    */
   static PlayerState merge(PlayerState here, PlayerState there, long copiedAt) {
      if (there.latest() <= copiedAt) {
         return here; // the older version never saw this player
      }

      if (here.latest() <= copiedAt) {
         return there.played >= here.played ? there : there.playedFor(here.played - there.played); // all else that is known here was in the copy; a version before 1.15 does not write the playtime
      }

      Map<String, Run> runs = new HashMap<>(there.runs);
      here.runs.forEach((trigger, run) -> {
         if (run.last() > copiedAt) {
            runs.merge(trigger, run, (theirs, ours) -> new Run(Math.max(theirs.count(), ours.count()), Math.max(theirs.last(), ours.last())));
         }
      });
      PlayerState newer = there.last >= here.last ? there : here;
      return new PlayerState(Math.min(here.first, there.first), newer.last, newer.name == null ? here.name : newer.name, Map.copyOf(runs), newer.vars,
         Math.max(here.played, there.played));
   }
}
