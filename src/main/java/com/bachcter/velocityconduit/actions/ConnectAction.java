package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.ConnectionRequestBuilder;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M17F: sends the player to a backend server. The server name may hold placeholders, filled when the action runs.
 *
 * <p>Outcome: success when the player arrives or is already there; failure when there is no such server, the server
 * is down, refuses the player or another plugin cancels the move ({@code %failure_reason%} says which). Velocity's own
 * "connecting…" messages are not shown, so {@code on_failure} decides what the player reads.
 */
public final class ConnectAction implements OutcomeAction {
   private final String server;
   private final List<CommandParameter> parameters;
   private final Function<String, Optional<RegisteredServer>> lookup;

   public ConnectAction(String server, List<CommandParameter> parameters) {
      this(server, parameters, name -> VelocityConduit.instance.getProxy().getServer(name));
   }

   /** For checks: the server lookup instead of the proxy's. */
   public ConnectAction(String server, List<CommandParameter> parameters, Function<String, Optional<RegisteredServer>> lookup) {
      this.server = server;
      this.parameters = List.copyOf(parameters);
      this.lookup = lookup;
   }

   public String server() {
      return this.server;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.player();
      if (player == null || !player.isActive()) {
         return done(ActionOutcome.failure(Text.of("runtime.connect.noPlayer")));
      }

      String name = context.fill(this.server, this.parameters).trim();
      Optional<RegisteredServer> target;
      try {
         target = name.isEmpty() ? Optional.empty() : this.lookup.apply(name);
      } catch (RuntimeException e) {
         return done(ActionOutcome.error(Text.of("runtime.connect.failed", "server", name), e));
      }

      if (target.isEmpty()) {
         return done(ActionOutcome.failure(Text.of("runtime.connect.unknownServer", "server", name)));
      }

      RegisteredServer registered = target.get();
      if (player.getCurrentServer().map(current -> current.getServerInfo().getName().equalsIgnoreCase(registered.getServerInfo().getName())).orElse(false)) {
         return done(ActionOutcome.success());
      }

      String serverName = registered.getServerInfo().getName();
      CompletableFuture<ConnectionRequestBuilder.Result> request;
      try {
         request = player.createConnectionRequest(registered).connect();
      } catch (RuntimeException e) {
         return done(ActionOutcome.error(Text.of("runtime.connect.failed", "server", serverName), e));
      }

      if (request == null) {
         return done(ActionOutcome.error(Text.of("runtime.connect.failed", "server", serverName), null));
      }

      return request.handle((result, error) -> outcome(serverName, result, error));
   }

   /** The outcome of one connection attempt; public for checks. */
   public static ActionOutcome outcome(String server, ConnectionRequestBuilder.Result result, Throwable error) {
      if (error != null || result == null) {
         // Velocity completes the request exceptionally when it cannot reach the server.
         return ActionOutcome.failure(Text.of("runtime.connect.unreachable", "server", server));
      }

      String status = result.getStatus() == null ? "" : result.getStatus().name();
      if (result.isSuccessful() || status.equals("ALREADY_CONNECTED")) {
         return ActionOutcome.success();
      }

      String reason = result.getReasonComponent().map(PlainTextComponentSerializer.plainText()::serialize).orElse("").trim();
      if (reason.length() > 256) {
         reason = reason.substring(0, 256);
      }

      return switch (status) {
         case "CONNECTION_IN_PROGRESS" -> ActionOutcome.failure(Text.of("runtime.connect.inProgress", "server", server));
         case "CONNECTION_CANCELLED" -> ActionOutcome.failure(Text.of("runtime.connect.cancelled", "server", server));
         default -> reason.isEmpty()
            ? ActionOutcome.failure(Text.of("runtime.connect.refused", "server", server))
            : ActionOutcome.failure(Text.of("runtime.connect.refusedReason", "server", server, "reason", reason));
      };
   }

   private static CompletionStage<ActionOutcome> done(ActionOutcome outcome) {
      return CompletableFuture.completedFuture(outcome);
   }
}
