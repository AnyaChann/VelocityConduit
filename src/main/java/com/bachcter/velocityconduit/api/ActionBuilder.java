package com.bachcter.velocityconduit.api;

/**
 * Declares one action of your plugin, from {@link ConduitRegistrar#action(String, ActionRunner)}. Every action from
 * another plugin is reviewed as privileged: saving a definition that uses it needs the editor's privileged permission
 * and, from Weditor, the console's confirmation, as {@code console_command} does.
 *
 * <pre>{@code
 * registrar.action("give_points", context -> {
 *       UUID id = context.player().orElseThrow().getUniqueId();
 *       return points.add(id, Integer.parseInt(context.field("amount")))
 *          ? ActionResult.success() : ActionResult.failure("the player has no account");
 *    })
 *    .field("amount", "how many points to give")
 *    .shown("Give quest points", "Adds quest points to the player's account.")
 *    .example("- type: quests_plus_give_points\n  amount: \"10\"")
 *    .register();
 * }</pre>
 *
 * @since 1.7.0
 */
public interface ActionBuilder {
   /** A field the admin must write ({@code key: value} under the action). At most 8 fields; never {@code type}. */
   ActionBuilder field(String key, String help);

   /** A field the admin may leave out. */
   ActionBuilder optionalField(String key, String help);

   /**
    * It works without a player too, so a trigger that runs for the proxy may use it (by default it is offered in
    * {@code sequence} commands and player triggers only).
    */
   ActionBuilder withoutPlayer();

   /** How the editors list it: a short label and one sentence. Required. */
   ActionBuilder shown(String label, String description);

   /** One action entry that uses it ({@code - type: <namespace>_<name>} and its fields), for the Wiki. Required; it must load. */
   ActionBuilder example(String yaml);

   /**
    * Registers it.
    *
    * @throws IllegalArgumentException when a name is not valid or taken, a required part is missing, or a limit is
    *                                  reached (8 actions, 8 fields)
    * @throws IllegalStateException    after the registration window
    */
   void register();
}
