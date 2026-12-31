package com.bachcter.velocityconduit.actions;

/**
 * The limits of trigger chains (a trigger calling other triggers with 'then' or 'run_trigger'), from the 'chain'
 * section of config.yaml.
 *
 * @param maxDepth         the longest chain of triggers allowed; a loop counts as one level. Checked when triggers load
 * @param maxRuns          how many trigger runs one chain may make, counting every call and every restart of a loop; {@link #NO_LIMIT} for any number
 * @param retries          how often a called trigger that was refused (conditions, cooldown, max_times) is tried again
 * @param retryDelayMillis the wait before each retry
 */
public record ChainSettings(int maxDepth, int maxRuns, int retries, long retryDelayMillis) {
   /** Room for a story of a hundred steps, and an end to a loop that nothing else stops. */
   public static final ChainSettings DEFAULTS = new ChainSettings(100, 100, 3, 1000L);
   public static final int MAX_DEPTH_LIMIT = 1_000;
   public static final int MAX_RUNS_LIMIT = 100_000;
   /** M43b: {@link #maxRuns} for a chain that goes on until something ends it: a condition, the player who leaves, or a change of its triggers. */
   public static final int NO_LIMIT = 0;
   public static final int MAX_RETRIES_LIMIT = 100;
   public static final long MIN_RETRY_DELAY_MILLIS = 100L;
   public static final long MAX_RETRY_DELAY_MILLIS = 60 * 60_000L;

   public boolean isEndless() {
      return this.maxRuns == NO_LIMIT;
   }
}
