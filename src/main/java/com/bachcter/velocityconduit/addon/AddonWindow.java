package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.api.ConduitRegistrar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * M32a: the registration window. Open from VelocityConduit's {@code PostOrder.FIRST} start-up handler until its
 * {@code PostOrder.LAST} one closes it, before the registries are built. Hands each plugin one {@link ConduitRegistrar}.
 * Thread-safe.
 */
final class AddonWindow {
   private final Function<Object, Optional<String>> pluginIdOf;
   private final String selfId;
   private final Map<String, Registrar> registrars = new LinkedHashMap<>();
   private boolean open = true;

   /**
    * @param pluginIdOf the Velocity plugin id of a plugin's main instance, or empty when Velocity does not know it
    * @param selfId     VelocityConduit's own id, which cannot register into itself
    */
   AddonWindow(Function<Object, Optional<String>> pluginIdOf, String selfId) {
      this.pluginIdOf = Objects.requireNonNull(pluginIdOf, "pluginIdOf");
      this.selfId = Objects.requireNonNull(selfId, "selfId");
   }

   synchronized ConduitRegistrar registrar(Object plugin) {
      Objects.requireNonNull(plugin, "plugin");
      if (!this.open) {
         throw new IllegalStateException(
            "VelocityConduit's registration window has closed: call registrar() during ProxyInitializeEvent, from a handler at any"
               + " order but PostOrder.LAST, or from your plugin's constructor"
         );
      }

      return this.registrars.computeIfAbsent(this.idOf(plugin), Registrar::new);
   }

   /**
    * The Velocity id of a plugin's main instance.
    *
    * @throws IllegalArgumentException when Velocity does not know it as a plugin, or it is VelocityConduit itself
    */
   String idOf(Object plugin) {
      Objects.requireNonNull(plugin, "plugin");
      Optional<String> found = this.pluginIdOf.apply(plugin);
      if (found.isEmpty()) {
         throw new IllegalArgumentException("not a plugin instance Velocity knows: pass your plugin's main instance (this), not "
            + plugin.getClass().getName());
      }

      String id = found.get();
      if (id.equals(this.selfId)) {
         throw new IllegalArgumentException("VelocityConduit does not use its own API");
      }

      return id;
   }

   synchronized void close() {
      this.open = false;
   }

   synchronized boolean isOpen() {
      return this.open;
   }

   /** The ids of the plugins that asked for a registrar, in the order they first asked. */
   synchronized List<String> plugins() {
      return List.copyOf(this.registrars.keySet());
   }

   /** One plugin's handle. */
   final class Registrar implements ConduitRegistrar {
      private final String pluginId;
      private final String namespace;

      private Registrar(String pluginId) {
         this.pluginId = pluginId;
         this.namespace = namespaceOf(pluginId);
      }

      @Override
      public String pluginId() {
         return this.pluginId;
      }

      @Override
      public String namespace() {
         return this.namespace;
      }

      @Override
      public boolean isOpen() {
         return AddonWindow.this.isOpen();
      }

      @Override
      public String toString() {
         return "ConduitRegistrar[" + this.pluginId + "]";
      }
   }

   /** A plugin id as a name prefix: Velocity ids are {@code [a-z][a-z0-9-_]*}, and a {@code -} cannot be part of a name. */
   static String namespaceOf(String pluginId) {
      return pluginId.replace('-', '_');
   }
}
