package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.ConnectionRequestBuilder;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M17F: sends the player to a backend server. A server name may hold placeholders, filled when the action runs.
 *
 * <p>Outcome: success when the player arrives or is already there; failure when there is no such server, the server
 * is down, refuses the player or another plugin cancels the move ({@code %failure_reason%} says which). Velocity's own
 * "connecting…" messages are not shown, so {@code on_failure} decides what the player reads.
 *
 * <p>M40e: with several servers the next one is tried when one fails, and a player who is on any of them stays there.
 */
public final class ConnectAction implements OutcomeAction {
   private final ServerChoice choice;
   private final List<CommandParameter> parameters;
   private final Function<String, Optional<RegisteredServer>> lookup;

   public ConnectAction(String server, List<CommandParameter> parameters) {
      this(ServerChoice.of(server), parameters);
   }

   public ConnectAction(ServerChoice choice, List<CommandParameter> parameters) {
      this(choice, parameters, name -> VelocityConduit.instance.getProxy().getServer(name));
   }

   /** For checks: the server lookup instead of the proxy's. */
   public ConnectAction(String server, List<CommandParameter> parameters, Function<String, Optional<RegisteredServer>> lookup) {
      this(ServerChoice.of(server), parameters, lookup);
   }

   /** For checks: the server lookup instead of the proxy's. */
   public ConnectAction(ServerChoice choice, List<CommandParameter> parameters, Function<String, Optional<RegisteredServer>> lookup) {
      this.choice = choice;
      this.parameters = List.copyOf(parameters);
      this.lookup = lookup;
   }

   /** The server, or the servers one after another, as written. */
   public String server() {
      return this.choice.text();
   }

   public ServerChoice choice() {
      return this.choice;
   }

   /** The names with their placeholders filled in, for a person to read. */
   List<String> names(ExecutionContext context) {
      return this.choice.servers().stream().map(server -> context.fill(server, this.parameters).trim()).toList();
   }

   /** The servers of this action that the proxy knows, in the order written. */
   public List<RegisteredServer> targets(ExecutionContext context) {
      List<RegisteredServer> out = new ArrayList<>();
      for (String name : this.names(context)) {
         RegisteredServer server = name.isEmpty() ? null : this.lookup.apply(name).orElse(null);
         if (server != null && !out.contains(server)) {
            out.add(server);
         }
      }
      return out;
   }

   /** The name of the one of its servers that the player is on, or null. */
   String here(ExecutionContext context) {
      String current = context.receiver() == null ? null : context.receiver().getCurrentServer().map(on -> on.getServerInfo().getName()).orElse(null);
      return current != null && this.names(context).stream().anyMatch(current::equalsIgnoreCase) ? current : null;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.receiver();
      if (player == null || !player.isActive()) {
         return done(ActionOutcome.failure(Text.of("runtime.connect.noPlayer")));
      }

      String names = String.join(", ", this.names(context));
      List<RegisteredServer> order;
      try {
         if (this.here(context) != null) {
            return done(ActionOutcome.success());
         }
         order = this.choice.order(this.targets(context));
      } catch (RuntimeException e) {
         return done(ActionOutcome.error(Text.of("runtime.connect.failed", "server", names), e));
      }

      if (order.isEmpty()) {
         return done(ActionOutcome.failure(Text.of("runtime.connect.unknownServer", "server", names)));
      }

      return order.size() == 1 ? attempt(player, order.get(0)).thenApply(Attempt::outcome) : this.next(player, order, 0);
   }

   @Override
   public boolean isHeavy() {
      return true;
   }

   /** One after another until one takes the player. */
   private CompletionStage<ActionOutcome> next(Player player, List<RegisteredServer> order, int at) {
      return attempt(player, order.get(at)).thenCompose(attempt -> {
         if (attempt.outcome().kind() == ActionOutcome.Kind.SUCCESS || attempt.last() || !player.isActive()) {
            return done(attempt.outcome());
         }
         if (at + 1 < order.size()) {
            return this.next(player, order, at + 1);
         }
         return done(ActionOutcome.failure(Text.of("runtime.connect.noneTook", "servers", String.join(", ", order.stream().map(ServerChoice::nameOf).toList()))));
      });
   }

   /** @param last whether trying another server is of no use: the player is already on their way somewhere */
   private record Attempt(ActionOutcome outcome, boolean last) {
   }

   private static CompletionStage<Attempt> attempt(Player player, RegisteredServer server) {
      String name = ServerChoice.nameOf(server);
      CompletableFuture<ConnectionRequestBuilder.Result> request;
      Runnable arrived = ServerChoice.underWay(server);
      try {
         request = player.createConnectionRequest(server).connect();
      } catch (RuntimeException e) {
         arrived.run();
         return CompletableFuture.completedFuture(new Attempt(ActionOutcome.error(Text.of("runtime.connect.failed", "server", name), e), false));
      }

      if (request == null) {
         arrived.run();
         return CompletableFuture.completedFuture(new Attempt(ActionOutcome.error(Text.of("runtime.connect.failed", "server", name), null), false));
      }

      return request.handle((result, error) -> {
         arrived.run();
         boolean moving = error == null && result != null && result.getStatus() != null && result.getStatus().name().equals("CONNECTION_IN_PROGRESS");
         return new Attempt(outcome(name, result, error), moving);
      });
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

      String reason = PlaceholderRegistry.cut(result.getReasonComponent().map(PlainTextComponentSerializer.plainText()::serialize).orElse("").trim());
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
