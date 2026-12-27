package com.bachcter.velocityconduit.api;

/**
 * One plugin's handle for adding to VelocityConduit's vocabulary, from {@link ConduitApi#registrar(Object)}: trigger
 * events, placeholders, conditions and actions, which the admin then uses in YAML and finds in both editors and the
 * Wiki like VelocityConduit's own.
 *
 * <p>Everything a plugin adds is named after it: {@link #namespace()}, an underscore, then the name it chooses (for a
 * plugin {@code quests-plus}, an event {@code quest_done} becomes {@code on: quests_plus_quest_done}). Names are lower
 * case letters, digits and {@code _}, 64 characters at most with the namespace.
 *
 * <p>Register during the proxy's {@code ProxyInitializeEvent} (see {@link ConduitApi#registrar(Object)}). Your plugin
 * is then listed as an integration of VelocityConduit; an admin can switch it off with
 * {@code integrations.<namespace>: off}, and VelocityConduit stops calling it after too many errors.
 *
 * @since 1.7.0
 */
public interface ConduitRegistrar {
   /** How many events one plugin may declare. */
   int MAX_EVENTS = 100;
   /** How many values one event may fill. */
   int MAX_VALUES_PER_EVENT = 32;
   /** How many placeholders one plugin may declare. */
   int MAX_PLACEHOLDERS = 500;
   /** How many conditions one plugin may declare. */
   int MAX_CONDITIONS = 100;
   /** How many actions one plugin may declare. */
   int MAX_ACTIONS = 100;
   /** How many fields one action may have. */
   int MAX_FIELDS_PER_ACTION = 32;

   /** The plugin's id, as Velocity knows it. */
   String pluginId();

   /** The prefix of everything this plugin adds: its id with every {@code -} turned into {@code _}. */
   String namespace();

   /** True while VelocityConduit accepts registrations, until its own {@code PostOrder.LAST} start-up handler. */
   boolean isOpen();

   /** Starts declaring a trigger event, {@code on: <namespace>_<name>}. */
   EventBuilder event(String name);

   /** Starts declaring a placeholder, {@code %<namespace>_<name>%}. */
   PlaceholderBuilder placeholder(String name, PlaceholderResolver resolver);

   /** Starts declaring a condition, {@code - <namespace>_<name>: <value>}. */
   ConditionBuilder condition(String name, ConditionValue kind, ConditionCheck check);

   /** Starts declaring an action, {@code - type: <namespace>_<name>}; always reviewed as privileged. */
   ActionBuilder action(String name, ActionRunner runner);
}
