package com.bachcter.velocityconduit.api;

/**
 * Declares one placeholder of your plugin, from {@link ConduitRegistrar#placeholder(String, PlaceholderResolver)}.
 *
 * <pre>{@code
 * registrar.placeholder("level", (context, argument) -> String.valueOf(levels.cached(context.playerId().orElse(null))))
 *    .shown("The player's quest level.")
 *    .example("message: \"Level %quests_plus_level%\"")
 *    .register();
 * }</pre>
 *
 * @since 1.7.0
 */
public interface PlaceholderBuilder {
   /** It is written with an argument, {@code %<namespace>_<name>:argument%} (1 to 64 of A-Z a-z 0-9 _ . -). */
   PlaceholderBuilder withArgument();

   /** It has a value without a player too, so a trigger that runs for the proxy may use it. */
   PlaceholderBuilder withoutPlayer();

   /** One sentence saying what it holds. Required. */
   PlaceholderBuilder shown(String description);

   /** One {@code message: "…"} line that uses it, for the Wiki. Required; it must load without an error. */
   PlaceholderBuilder example(String yaml);

   /**
    * Registers it.
    *
    * @throws IllegalArgumentException when the name is not valid or taken, a required part is missing, or a limit is
    *                                  reached (32 placeholders)
    * @throws IllegalStateException    after the registration window
    */
   void register();
}
