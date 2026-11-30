package com.bachcter.velocityconduit.api;

/**
 * One plugin's handle for adding to VelocityConduit's vocabulary, from {@link ConduitApi#registrar(Object)}.
 *
 * <p>Everything a plugin adds is named after it: {@link #namespace()}, an underscore, then the name it chooses (for a
 * plugin {@code quests-plus}, an event {@code quest_done} becomes {@code on: quests_plus_quest_done}). What can be
 * added comes in a later 1.7 revision of this interface.
 *
 * @since 1.7.0
 */
public interface ConduitRegistrar {
   /** The plugin's id, as Velocity knows it. */
   String pluginId();

   /** The prefix of everything this plugin adds: its id with every {@code -} turned into {@code _}. */
   String namespace();

   /** True while VelocityConduit accepts registrations, until its own {@code PostOrder.LAST} start-up handler. */
   boolean isOpen();
}
