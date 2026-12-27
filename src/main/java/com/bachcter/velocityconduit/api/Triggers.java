package com.bachcter.velocityconduit.api;

import com.velocitypowered.api.proxy.Player;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Starting triggers the admin has handed to other plugins, from {@link ConduitApi#triggers(Object)}.
 *
 * <p>Only a trigger that another trigger can start ({@code on: chain}) and that the admin marked {@code external: true}
 * can be started from here:
 *
 * <pre>{@code
 * daily-reward:
 *   on: chain
 *   external: true
 *   cooldown: 20h
 *   actions:
 *     - type: message
 *       message: "<gold>Daily reward claimed!"
 * }</pre>
 *
 * @since 1.7.0
 */
public interface Triggers {
   /** How many triggers one plugin may start in any one second; more are {@link RunResult.Status#REFUSED}. */
   int MAX_RUNS_PER_SECOND = 5_000;

   /**
    * Starts a callable trigger for an online player. Its conditions, {@code once}, {@code max_times} and cooldown apply
    * as when an event starts it, and its run is recorded in the run history with your plugin's name. The work happens
    * on the proxy's scheduler, not on the calling thread; the future completes once the trigger has started (its
    * actions may still be running) or was not started.
    *
    * @param trigger the trigger's name, ignoring case
    * @throws IllegalStateException before VelocityConduit has loaded its definitions ({@link ConduitApi#isReady()})
    */
   CompletableFuture<RunResult> run(String trigger, Player player);

   /**
    * Forgets one player's {@code once}, {@code max_times} and cooldown of a callable trigger, as
    * {@code /velocityconduit state reset} does.
    *
    * @return true when something was forgotten; false when there was nothing to forget, or the trigger is not loaded or
    *         not callable (a trigger the admin did not mark {@code external: true} cannot be re-armed from here)
    */
   boolean resetCounters(UUID player, String trigger);
}
