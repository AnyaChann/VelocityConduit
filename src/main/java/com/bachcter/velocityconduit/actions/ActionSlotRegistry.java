package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The single source of truth for Action List Slots (M13F F7): the places in a definition that hold a list of actions,
 * with the YAML key, who owns it, whether it is required, which action types it may offer, and the placeholder context
 * its actions run in.
 *
 * <p>A slot does not make an action valid everywhere: it names the {@link ActionTypeRegistry.Scope} the real parser
 * uses for it (a trigger slot resolves to the player or the proxy scope from the trigger's events), the
 * {@code run_trigger} permission that follows from the scope, and the extra variables. {@code ActionParser} is bound to
 * a slot when it parses its list, so the editor and the parser cannot disagree about what a slot accepts. All slots
 * share one list-mutation engine; sharing it does not make {@code on_failure} the same as {@code actions}.
 *
 * <p>Gate A: an immutable instance built through a {@link Builder}; a duplicate id or YAML key per owner fails the build.
 */
public final class ActionSlotRegistry {
   /** The ids of the four built-in slots. */
   public static final String COMMAND_ACTIONS = "command_actions";
   /** M43c: as a trigger has them. */
   public static final String COMMAND_ON_FAILURE = "command_on_failure";
   public static final String COMMAND_ON_ERROR = "command_on_error";
   public static final String TRIGGER_ACTIONS = "trigger_actions";
   public static final String TRIGGER_ON_FAILURE = "trigger_on_failure";
   public static final String TRIGGER_ON_ERROR = "trigger_on_error";

   /** Placeholders every trigger action can use besides the built-in ones; {@code TriggerManager} supplies the values. */
   public static final List<CommandParameter> TRIGGER_VARIABLES = List.of(
      new CommandParameter("previous_server", "string"), new CommandParameter("trigger", "string"), new CommandParameter("first_join", "string"),
      new CommandParameter("auth_method", "string"), new CommandParameter("command", "string"),
      new CommandParameter("kicked_from", "string"), new CommandParameter("kick_reason", "string"),
      new CommandParameter("command_args", "string"), new CommandParameter("pack_status", "string"),
      new CommandParameter("previous_locale", "string"), new CommandParameter("target_server", "string"),
      // M40e
      new CommandParameter("stopped_server", "string"),
      // M33b
      new CommandParameter("luckperms_changed_group", "string"),
      // M43f
      new CommandParameter("afk_for", "string"),
      // M43e
      new CommandParameter("cookie_value", "string"), new CommandParameter("command_result", "string"), new CommandParameter("chat_message", "string"),
      new CommandParameter("plugin_data", "string"), new CommandParameter("plugin_data_1", "string"), new CommandParameter("plugin_data_2", "string"),
      new CommandParameter("plugin_data_3", "string"), new CommandParameter("plugin_data_4", "string"), new CommandParameter("plugin_data_5", "string")
   );
   /** The only placeholder a trigger that runs for the proxy can use besides the built-in ones: it has no player. */
   public static final List<CommandParameter> PROXY_TRIGGER_VARIABLES = List.of(new CommandParameter("trigger", "string"), new CommandParameter("server", "string"),
      // M33e: Maintenance's events
      new CommandParameter("maintenance_state", "string"), new CommandParameter("maintenance_server", "string"),
      // M33g: LibertyBans' events
      new CommandParameter("punish_type", "string"), new CommandParameter("punish_reason", "string"), new CommandParameter("punish_operator", "string"),
      new CommandParameter("punish_duration", "string"), new CommandParameter("punished_name", "string"),
      // M38c: NuVotifier's event
      new CommandParameter("vote_player", "string"), new CommandParameter("vote_site", "string"),
      // M43e: server_list
      new CommandParameter("hostname", "string"));
   /** What a failure or error handler can additionally read. */
   public static final List<CommandParameter> FAILURE_VARIABLES = List.of(
      new CommandParameter("failed_action", "string"),
      new CommandParameter("failed_command", "string"),
      new CommandParameter("failure_reason", "string"),
      new CommandParameter("error", "string")
   );

   /** Whether {@code name} is one of the values a trigger supplies (as opposed to a command's own parameter). */
   public static boolean isTriggerValue(String name) {
      for (List<CommandParameter> list : List.of(TRIGGER_VARIABLES, PROXY_TRIGGER_VARIABLES, FAILURE_VARIABLES)) {
         for (CommandParameter parameter : list) {
            if (parameter.name.equals(name)) {
               return true;
            }
         }
      }
      return false;
   }

   /** What owns the list. */
   public enum Owner {
      /** A command; only a {@code sequence} command has the list. */
      COMMAND,
      /** A trigger. */
      TRIGGER
   }

   /**
    * One slot.
    *
    * @param id              the stable id
    * @param owner           the definition kind that holds it
    * @param key             the YAML key of the list inside the definition
    * @param required        whether the parser requires the list
    * @param allowRunTrigger whether {@code run_trigger} may appear (a trigger can start another trigger)
    * @param withThen        whether the trigger's {@code then} calls are appended as trailing steps
    * @param playerVariables the placeholders of the list for a per-player run; empty for a command (its own parameters)
    * @param proxyVariables  the placeholders for a run without a player
    * @param label           a short display name
    * @param help            a one-line explanation
    */
   public record Slot(
      String id,
      Owner owner,
      String key,
      boolean required,
      boolean allowRunTrigger,
      boolean withThen,
      List<CommandParameter> playerVariables,
      List<CommandParameter> proxyVariables,
      String label,
      String help
   ) {
      public Slot {
         id = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
         if (id.isEmpty() || owner == null || key == null || key.isBlank()) {
            throw new IllegalArgumentException("an action slot needs an id, an owner and a YAML key");
         }

         playerVariables = List.copyOf(playerVariables == null ? List.of() : playerVariables);
         proxyVariables = List.copyOf(proxyVariables == null ? List.of() : proxyVariables);
         label = label == null ? id : label;
         help = help == null ? "" : help;
      }

      /** The action scope the parser (and so the editor) uses for this slot. */
      public ActionTypeRegistry.Scope scope(boolean proxyWide) {
         if (this.owner == Owner.COMMAND) {
            return ActionTypeRegistry.Scope.COMMAND;
         }

         return proxyWide ? ActionTypeRegistry.Scope.PROXY_TRIGGER : ActionTypeRegistry.Scope.TRIGGER;
      }

      /** The extra placeholders of the list; empty for a command slot, whose placeholders are its own parameters. */
      public List<CommandParameter> variables(boolean proxyWide) {
         return proxyWide ? this.proxyVariables : this.playerVariables;
      }
   }

   private final Map<String, Slot> slots;

   private ActionSlotRegistry(Map<String, Slot> slots) {
      this.slots = Collections.unmodifiableMap(new LinkedHashMap<>(slots));
   }

   public static Builder builder() {
      return new Builder();
   }

   public static Builder builtInBuilder() {
      return new Builder().addBuiltIns();
   }

   public static ActionSlotRegistry builtIn() {
      return builtInBuilder().build();
   }

   public static final class Builder {
      private final List<Slot> collected = new ArrayList<>();

      private Builder() {
      }

      public Builder add(Slot slot) {
         if (slot == null) {
            throw new IllegalArgumentException("an action slot is required");
         }

         this.collected.add(slot);
         return this;
      }

      public Builder addBuiltIns() {
         this.add(new Slot(COMMAND_ACTIONS, Owner.COMMAND, "actions", true, false, false, List.of(), List.of(),
            "Actions", "what the command does"));
         this.add(new Slot(COMMAND_ON_FAILURE, Owner.COMMAND, "on_failure", false, false, false, FAILURE_VARIABLES, List.of(),
            "On failure", "optional: runs when an action could not do its work, for example because a server is down; its texts can use the failure placeholders"));
         this.add(new Slot(COMMAND_ON_ERROR, Owner.COMMAND, "on_error", false, false, false, FAILURE_VARIABLES, List.of(),
            "On error", "optional: runs when an action breaks with an error; its texts can use the failure placeholders"));
         this.add(new Slot(TRIGGER_ACTIONS, Owner.TRIGGER, "actions", true, true, true, TRIGGER_VARIABLES, PROXY_TRIGGER_VARIABLES,
            "Actions", "what the trigger does"));
         this.add(new Slot(TRIGGER_ON_FAILURE, Owner.TRIGGER, "on_failure", false, true, false, withFailure(TRIGGER_VARIABLES), withFailure(PROXY_TRIGGER_VARIABLES),
            "On failure", "optional: runs when an action could not do its work, for example because a server is down; its texts can use the failure placeholders"));
         this.add(new Slot(TRIGGER_ON_ERROR, Owner.TRIGGER, "on_error", false, true, false, withFailure(TRIGGER_VARIABLES), withFailure(PROXY_TRIGGER_VARIABLES),
            "On error", "optional: runs when an action breaks with an error; its texts can use the failure placeholders"));
         return this;
      }

      public ActionSlotRegistry build() {
         Map<String, Slot> map = new LinkedHashMap<>();
         Map<String, Slot> byKey = new LinkedHashMap<>();
         for (Slot slot : this.collected) {
            if (map.putIfAbsent(slot.id(), slot) != null) {
               throw new IllegalStateException("duplicate action slot id '" + slot.id() + "'");
            }

            if (byKey.putIfAbsent(slot.owner() + ":" + slot.key(), slot) != null) {
               throw new IllegalStateException("two action slots use the key '" + slot.key() + "' of a " + slot.owner().name().toLowerCase(Locale.ROOT));
            }
         }

         return new ActionSlotRegistry(map);
      }
   }

   private static List<CommandParameter> withFailure(List<CommandParameter> base) {
      List<CommandParameter> all = new ArrayList<>(base);
      all.addAll(FAILURE_VARIABLES);
      return List.copyOf(all);
   }

   public Slot find(String id) {
      return id == null ? null : this.slots.get(id.trim().toLowerCase(Locale.ROOT));
   }

   /** The slot of an owner by its YAML key ({@code actions}, {@code on_failure}, …), or null. */
   public Slot ofKey(Owner owner, String key) {
      for (Slot slot : this.slots.values()) {
         if (slot.owner() == owner && slot.key().equals(key)) {
            return slot;
         }
      }

      return null;
   }

   /** The slots of an owner in display order. */
   public List<Slot> of(Owner owner) {
      return this.slots.values().stream().filter(slot -> slot.owner() == owner).toList();
   }

   public List<Slot> all() {
      return List.copyOf(this.slots.values());
   }
}
