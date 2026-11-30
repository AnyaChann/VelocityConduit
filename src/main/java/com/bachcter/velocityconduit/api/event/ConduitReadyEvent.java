package com.bachcter.velocityconduit.api.event;

import com.bachcter.velocityconduit.api.ConduitApi;
import java.util.Objects;

/**
 * Posted once, through the proxy's event manager, when VelocityConduit has loaded its definitions: from then on
 * {@link ConduitApi#isReady()} is true and the API answers in full. VelocityConduit does not wait for listeners.
 *
 * <pre>{@code
 * @Subscribe
 * public void onConduitReady(ConduitReadyEvent event) {
 *    int triggers = event.api().definitions().triggers().size();
 * }
 * }</pre>
 *
 * @since 1.7.0
 */
public final class ConduitReadyEvent {
   private final ConduitApi api;

   public ConduitReadyEvent(ConduitApi api) {
      this.api = Objects.requireNonNull(api, "api");
   }

   /** The API, ready. */
   public ConduitApi api() {
      return this.api;
   }

   @Override
   public String toString() {
      return "ConduitReadyEvent";
   }
}
