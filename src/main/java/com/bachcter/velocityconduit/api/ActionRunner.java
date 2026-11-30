package com.bachcter.velocityconduit.api;

/**
 * Does one of your plugin's actions. It runs on the thread of the action list (a trigger's or a command's): answer at
 * once, and hand slow work (a database, the network) to your own executor. A call that throws is an error (the
 * trigger's {@code on_error} runs), and a call slower than 50 ms counts as an error against your plugin (too many and
 * VelocityConduit stops calling it).
 *
 * @since 1.7.0
 */
@FunctionalInterface
public interface ActionRunner {
   /** @return {@link ActionResult#success()} (or null), or {@link ActionResult#failure(String)} */
   ActionResult run(ActionContext context) throws Exception;
}
