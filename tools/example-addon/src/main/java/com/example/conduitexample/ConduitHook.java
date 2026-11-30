package com.example.conduitexample;

import com.bachcter.velocityconduit.api.ActionResult;
import com.bachcter.velocityconduit.api.ConditionValue;
import com.bachcter.velocityconduit.api.ConduitApi;
import com.bachcter.velocityconduit.api.ConduitEvent;
import com.bachcter.velocityconduit.api.ConduitProvider;
import com.bachcter.velocityconduit.api.ConduitRegistrar;
import com.bachcter.velocityconduit.api.PlayerVariables;
import com.bachcter.velocityconduit.api.event.ConduitReadyEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.Map;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

/**
 * Everything ConduitExample does with VelocityConduit's API. Only {@link ConduitExample} calls it, and only when
 * VelocityConduit is installed, so a proxy without VelocityConduit never loads this class.
 *
 * <p>With the plugin installed, an admin can write:
 *
 * <pre>
 * triggers:
 *   welcome:
 *     on: join
 *     conditions:
 *       - conduit_example_greeted_before: false
 *     actions:
 *       - type: conduit_example_greet
 *         text: "Hello %player_name%"
 *   thank-them:
 *     on: conduit_example_greeted
 *     actions:
 *       - type: message
 *         message: "%conduit_example_greeting% (greeted %conduit_example_greetings% times)"
 * </pre>
 */
public final class ConduitHook {
   private final ConduitApi api;
   private final Logger logger;

   private ConduitHook(ConduitApi api, Logger logger) {
      this.api = api;
      this.logger = logger;
   }

   /** Declares the vocabulary. Called during the proxy's ProxyInitializeEvent, while the registration window is open. */
   static void install(Object plugin, ProxyServer proxy, Logger logger) {
      ConduitApi api = ConduitProvider.get();
      ConduitRegistrar registrar = api.registrar(plugin);
      // Player variables keep the count in VelocityConduit's state file; this plugin may write the ones named after it.
      PlayerVariables variables = api.variables(plugin);
      String counter = registrar.namespace() + "_greetings";

      // A trigger event: on: conduit_example_greeted. Its value is read as %conduit_example_greeting%.
      ConduitEvent greeted = registrar.event("greeted")
         .shown("A player was greeted", "After ConduitExample's greet action. %conduit_example_greeting% is what it said.")
         .values("greeting")
         .example(String.join("\n",
            "thank-them:",
            "  on: conduit_example_greeted",
            "  actions:",
            "    - type: message",
            "      message: \"<gray>Greeted %conduit_example_greetings% times\""))
         .register();

      // An action: - type: conduit_example_greet. Every action from another plugin is reviewed as privileged.
      registrar.action("greet", context -> {
            Player player = context.player().orElse(null);
            if (player == null) {
               return ActionResult.failure("there is no player to greet");
            }

            String text = context.field("text");
            player.sendMessage(Component.text(text));
            int count = Integer.parseInt(variables.get(player.getUniqueId(), counter).orElse("0")) + 1;
            variables.set(player.getUniqueId(), counter, String.valueOf(count));
            // the triggers that listen to the event run on VelocityConduit's scheduler, not here
            greeted.fire(player, Map.of("greeting", text));
            return ActionResult.success();
         })
         .field("text", "what to say to the player")
         .shown("Greet the player", "Says something to the player and counts the greetings.")
         .example("- type: conduit_example_greet\n  text: \"Hello %player_name%\"")
         .register();

      // A placeholder: %conduit_example_greetings%. It answers from the variable, which is already in memory.
      registrar.placeholder("greetings", (context, argument) -> context.playerId()
            .flatMap(id -> variables.get(id, counter))
            .orElse("0"))
         .shown("How many times ConduitExample has greeted the player.")
         .example("message: \"Greeted %conduit_example_greetings% times\"")
         .register();

      // A condition: - conduit_example_greeted_before: true | false
      registrar.condition("greeted_before", ConditionValue.BOOLEAN, (context, value) -> context.playerId()
            .flatMap(id -> variables.get(id, counter))
            .isPresent())
         .labels("was greeted before", "was never greeted")
         .shown("whether ConduitExample has greeted the player before")
         .example("conditions:\n  - conduit_example_greeted_before: false")
         .register();

      proxy.getEventManager().register(plugin, new ConduitHook(api, logger));
   }

   /** VelocityConduit has loaded its definitions: the whole API answers from here on. */
   @Subscribe
   public void onConduitReady(ConduitReadyEvent event) {
      this.logger.info("VelocityConduit {} is ready with {} triggers", this.api.pluginVersion(), this.api.definitions().triggers().size());
   }
}
