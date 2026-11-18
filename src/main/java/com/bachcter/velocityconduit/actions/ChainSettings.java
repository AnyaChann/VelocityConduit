package com.bachcter.velocityconduit.actions;

/**
 * The limits of trigger chains (a trigger calling other triggers with 'then' or 'run_trigger'), from the 'chain'
 * section of config.yaml.
 *
 * @param maxDepth         the longest chain of triggers allowed; a loop counts as one level. Checked when triggers load
 * @param maxRuns          how many trigger runs one chain may make, counting every call and every restart of a loop
 * @param retries          how often a called trigger that was refused (conditions, cooldown, max_times) is tried again
 * @param retryDelayMillis the wait before each retry
 */
public record ChainSettings(int maxDepth, int maxRuns, int retries, long retryDelayMillis) {
   public static final ChainSettings DEFAULTS = new ChainSettings(8, 32, 3, 1000L);
   public static final int MAX_DEPTH_LIMIT = 32;
   public static final int MAX_RUNS_LIMIT = 500;
   public static final int MAX_RETRIES_LIMIT = 10;
   public static final long MIN_RETRY_DELAY_MILLIS = 100L;
   public static final long MAX_RETRY_DELAY_MILLIS = 5 * 60_000L;
}
