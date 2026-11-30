package com.example.conduitexample;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.proxy.ProxyServer;
import org.slf4j.Logger;

/**
 * A small plugin that adds to VelocityConduit through its public API: an action that greets a player, an event it fires
 * after each greeting, a placeholder and a condition. See docs/API.md.
 *
 * <p>It works without VelocityConduit too. This class never names the API: everything that does is in
 * {@link ConduitHook}, which the JVM only loads when VelocityConduit is installed.
 */
@Plugin(
   id = "conduit-example",
   name = "ConduitExample",
   version = "1.0.0",
   description = "An example of VelocityConduit's API",
   dependencies = {@Dependency(id = "velocityconduit", optional = true)}
)
public final class ConduitExample {
   private final ProxyServer proxy;
   private final Logger logger;

   @Inject
   public ConduitExample(ProxyServer proxy, Logger logger) {
      this.proxy = proxy;
      this.logger = logger;
   }

   /**
    * Registers with VelocityConduit. Any order but {@code PostOrder.LAST} works: VelocityConduit opens its registration
    * window first and builds its vocabulary in its own {@code LAST} handler.
    */
   @Subscribe
   public void onProxyInitialization(ProxyInitializeEvent event) {
      if (this.proxy.getPluginManager().isLoaded("velocityconduit")) {
         ConduitHook.install(this, this.proxy, this.logger);
      } else {
         this.logger.info("VelocityConduit is not installed; ConduitExample has nothing to add");
      }
   }
}
