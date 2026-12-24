package com.bachcter.velocityconduit.actions;

import java.util.List;

/**
 * M17h: what each value a run fills ({@code %name%} in a trigger's actions or handlers) means, for the Wiki's
 * Placeholders page. The names come from the action slots ({@link ActionSlotRegistry#TRIGGER_VARIABLES},
 * {@link ActionSlotRegistry#PROXY_TRIGGER_VARIABLES}, {@link ActionSlotRegistry#FAILURE_VARIABLES}); which event fills
 * an event value comes from the event registry. {@code M17ReferenceCheck} refuses a value without an entry here.
 */
public final class RunValues {
   /** Where a value comes from. */
   public enum Group {
      /** Every trigger run that has a player has it (empty when the event does not set it). */
      TRIGGER,
      /** Only the events that declare it fill it ({@code TriggerEventRegistry.Event#provides}). */
      EVENT,
      /** Only {@code on_failure} and {@code on_error} have it. */
      FAILURE
   }

   /**
    * @param name        the value's name, without the %
    * @param group       where it comes from
    * @param description one sentence for people; translated as {@code registry.value.<name>.description}
    * @param example     one message line that uses it (not translated)
    */
   public record Value(String name, Group group, String description, String example) {
   }

   public static final List<Value> ALL = List.of(
      new Value("trigger", Group.TRIGGER, "the event that started the run, for example join or server_switch; in a chain, the event that started the chain",
         "message: \"Started by %trigger%\""),
      new Value("first_join", Group.TRIGGER, "true on the player's first ever visit (first_join, and join on that visit), false otherwise",
         "message: \"First visit: %first_join%\""),
      new Value("previous_server", Group.TRIGGER, "the server the player came from on a server switch; empty for other events",
         "message: \"You came from %previous_server%\""),
      new Value("auth_method", Group.TRIGGER, "how the player logged in (login, register, totp, premium, session, offline, bedrock, or what the auth command named; external by default) on the login events (veloauth_auth_success, online_mode_auth_success, external_auth_success) and the chains they start; empty otherwise",
         "message: \"Logged in with %auth_method%\""),
      new Value("command", Group.EVENT, "the name of the command the player ran, without / and without its arguments",
         "message: \"/%command% is disabled here\""),
      new Value("command_args", Group.EVENT, "the arguments of the command, as plain text, only for a command trigger with arguments: true",
         "message: \"You asked for %command_args%\""),
      new Value("kicked_from", Group.EVENT, "the backend server that kicked or refused the player",
         "message: \"%kicked_from% sent you away\""),
      new Value("kick_reason", Group.EVENT, "the server's kick message, as plain text on one line",
         "message: \"Reason: %kick_reason%\""),
      new Value("pack_status", Group.EVENT, "the player's answer to a resource pack: loaded, declined, failed or discarded",
         "message: \"Resource pack: %pack_status%\""),
      new Value("previous_locale", Group.EVENT, "the language the player's client used before the change, for example en_us",
         "message: \"You switched from %previous_locale% to %player_locale%\""),
      new Value("target_server", Group.EVENT, "the server the player is about to move to (server_connect)",
         "message: \"%target_server% is closed right now\""),
      // M33b
      new Value("luckperms_changed_group", Group.EVENT, "the LuckPerms group that was added or removed (luckperms_group_added, luckperms_group_removed)",
         "message: \"You are now in %luckperms_changed_group%\""),
      // M33e
      new Value("maintenance_state", Group.EVENT, "on when maintenance was turned on, off when it was turned off (maintenance_changed, maintenance_server_changed)",
         "message: \"Maintenance is now %maintenance_state%\""),
      new Value("maintenance_server", Group.EVENT, "the backend server whose maintenance changed (maintenance_server_changed)",
         "message: \"%maintenance_server% maintenance changed\""),
      // M33g
      new Value("punish_type", Group.EVENT, "ban, mute, warn or kick (libertybans_punished, libertybans_pardoned)",
         "message: \"A %punish_type% was issued\""),
      new Value("punish_reason", Group.EVENT, "the reason staff gave, as plain text (libertybans_punished, libertybans_pardoned)",
         "message: \"Reason: %punish_reason%\""),
      new Value("punish_operator", Group.EVENT, "who issued the punishment, or who lifted it (libertybans_pardoned); console for the console",
         "message: \"By %punish_operator%\""),
      new Value("punish_duration", Group.EVENT, "how long it lasts (7d, 2h 30m) or permanent (libertybans_punished, libertybans_pardoned)",
         "message: \"For %punish_duration%\""),
      new Value("punished_name", Group.EVENT, "the punished player's name (libertybans_punished, libertybans_pardoned)",
         "message: \"%punished_name% was punished\""),
      // M38c
      new Value("vote_player", Group.EVENT, "the name the voter typed on the voting site (nuvotifier_vote)",
         "message: \"%vote_player% voted\""),
      new Value("vote_site", Group.EVENT, "the voting site, as it calls itself (nuvotifier_vote)",
         "message: \"A vote on %vote_site%\""),
      new Value("server", Group.EVENT, "the backend server that was added to or removed from the proxy",
         "message: \"%server% joined the network\""),
      new Value("failed_action", Group.FAILURE, "the action that failed or threw, for example connect or console_command",
         "message: \"%failed_action% did not work\""),
      new Value("failed_command", Group.FAILURE, "the command text of the failed action when it was a command; empty otherwise",
         "message: \"Could not run %failed_command%\""),
      new Value("failure_reason", Group.FAILURE, "why the action failed, in the reader's language",
         "message: \"<red>%failure_reason%\""),
      new Value("error", Group.FAILURE, "the error an action threw (on_error); empty for a normal failure",
         "message: \"<red>Error: %error%\"")
   );

   private RunValues() {
   }

   /** The entry of a value, or null. */
   public static Value find(String name) {
      return ALL.stream().filter(value -> value.name().equals(name)).findFirst().orElse(null);
   }
}
