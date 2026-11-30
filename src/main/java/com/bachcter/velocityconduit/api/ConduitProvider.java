package com.bachcter.velocityconduit.api;

import java.util.Objects;
import java.util.Optional;

/**
 * Where another plugin finds VelocityConduit's API.
 *
 * <pre>{@code
 * ConduitApi api = ConduitProvider.get();
 * }</pre>
 *
 * <p>The API exists from the start of the proxy's {@code ProxyInitializeEvent} until the proxy stops. Its
 * {@link ConduitApi#registrar(Object) registration window} closes during that event, and it answers in full once
 * {@link ConduitApi#isReady()} is true (a {@link com.bachcter.velocityconduit.api.event.ConduitReadyEvent} is posted
 * then).
 *
 * @since 1.7.0
 */
public final class ConduitProvider {
   private static volatile ConduitApi api;

   private ConduitProvider() {
   }

   /**
    * The running VelocityConduit's API.
    *
    * @throws IllegalStateException when VelocityConduit is not installed, has not started yet or has stopped, or when
    *                               your plugin shaded a copy of this API instead of depending on it as provided
    */
   public static ConduitApi get() {
      ConduitApi current = api;
      if (current == null) {
         throw new IllegalStateException(
            "VelocityConduit's API is not available: VelocityConduit is not installed, has not started yet or has stopped"
               + " (use it from ProxyInitializeEvent on, declare @Dependency(id = \"velocityconduit\"), and do not shade the API)"
         );
      }

      return current;
   }

   /** The running VelocityConduit's API, or empty when {@link #get()} would throw. */
   public static Optional<ConduitApi> find() {
      return Optional.ofNullable(api);
   }

   /**
    * Publishes the API. Called by VelocityConduit itself when it starts; any other caller is refused.
    *
    * @throws IllegalArgumentException when the implementation does not come from VelocityConduit
    * @throws IllegalStateException    when another implementation is already published
    */
   public static synchronized void register(ConduitApi implementation) {
      Objects.requireNonNull(implementation, "implementation");
      if (implementation.getClass().getClassLoader() != ConduitProvider.class.getClassLoader()) {
         throw new IllegalArgumentException("only VelocityConduit publishes its API");
      }

      if (api != null && api != implementation) {
         throw new IllegalStateException("VelocityConduit's API is already published");
      }

      api = implementation;
   }

   /** Withdraws the API when VelocityConduit stops. Does nothing unless {@code implementation} is the published one. */
   public static synchronized void unregister(ConduitApi implementation) {
      if (implementation != null && api == implementation) {
         api = null;
      }
   }
}
