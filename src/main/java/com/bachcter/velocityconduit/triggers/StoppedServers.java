package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.bachcter.velocityconduit.actions.ActionCheck;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChooseAction;
import com.bachcter.velocityconduit.actions.ConnectAction;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.FlowAction;
import com.bachcter.velocityconduit.actions.ForEachAction;
import com.bachcter.velocityconduit.actions.ServerChoice;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * M40e: what becomes of the players of a backend server that stops. M43e: and of those who come in and have no server yet
 * ({@code first_server}), which is the same question.
 *
 * <p>Velocity asks where a player goes when their server closes the connection, and it does so for a kick as well. A kick
 * is left to Velocity: only when the server does not answer any more have its {@code server_stopped} triggers a say. The
 * first {@code connect} action of a trigger that may run names the servers (M43d: one whose conditions hold); those that do not answer are left out, and when
 * the chosen one refuses the player the next one is taken. When none is left Velocity does what it would have done anyway.
 * The trigger's actions run once the player has arrived somewhere, so what they send is seen there.
 *
 * <p>All players of the server ask at the same moment. Each server is therefore asked once and its answer holds for a
 * moment, and {@link ServerChoice} counts those on their way.
 */
final class StoppedServers {
   private static final long ANSWER_MILLIS = 2_000L;

   /** One player between two servers. */
   private static final class Fall {
      private final TriggerType event;
      private final String from;
      private final List<Trigger> triggers;
      private final ConditionContext conditions;
      private final ConnectAction connect;
      private final ExecutionContext context;
      private final Set<String> tried = new HashSet<>();
      private Runnable underWay = () -> {
      };

      private Fall(TriggerType event, String from, List<Trigger> triggers, ConditionContext conditions, ConnectAction connect, ExecutionContext context) {
         this.event = event;
         this.from = from;
         this.triggers = triggers;
         this.conditions = conditions;
         this.connect = connect;
         this.context = context;
         this.tried.add(key(from));
      }

      private synchronized void arrived() {
         this.underWay.run();
      }

      private synchronized List<RegisteredServer> left() {
         return this.connect == null ? List.of() : this.connect.targets(this.context).stream().filter(server -> !this.tried.contains(key(ServerChoice.nameOf(server)))).toList();
      }

      /** The first of these to try now; it counts as tried from here on. */
      private synchronized Optional<RegisteredServer> choose(List<RegisteredServer> among) {
         Optional<RegisteredServer> chosen = this.connect.choice().order(among).stream().findFirst();
         chosen.ifPresent(server -> {
            this.tried.add(key(ServerChoice.nameOf(server)));
            this.underWay = ServerChoice.underWay(server);
         });
         return chosen;
      }
   }

   /**
    * What a player's arrival leads to: the triggers that were let through when their server stopped, or when they came in.
    *
    * @param from the server that stopped; empty for somebody who came in
    */
   record Arrival(TriggerType event, String from, List<Trigger> triggers, ConditionContext conditions, ExecutionContext context) {
   }

   private record Asked(CompletableFuture<Boolean> answer, long at) {
      /** An answer serves everybody who asks meanwhile. "No" holds longer: a server that answered may stop the next moment. */
      private boolean holds(long now) {
         return !this.answer.isDone() || now - this.at < (Boolean.TRUE.equals(this.answer.getNow(false)) ? 250L : ANSWER_MILLIS);
      }
   }

   private final Map<UUID, Fall> falling = new ConcurrentHashMap<>();
   private final Map<String, Asked> asked = new ConcurrentHashMap<>();
   private final LongSupplier clock;
   private volatile Function<RegisteredServer, CompletableFuture<Boolean>> up = StoppedServers::ping;

   StoppedServers(LongSupplier clock) {
      this.clock = clock;
   }

   /** For checks: whether a server answers, instead of a ping. */
   void answering(Function<RegisteredServer, CompletableFuture<Boolean>> up) {
      this.up = up;
      this.asked.clear();
   }

   private static CompletableFuture<Boolean> ping(RegisteredServer server) {
      return server.ping().orTimeout(ANSWER_MILLIS, TimeUnit.MILLISECONDS).handle((answer, error) -> error == null && answer != null);
   }

   /** Whether a server answers. */
   private CompletableFuture<Boolean> isUp(RegisteredServer server) {
      long now = this.clock.getAsLong();
      return this.asked.compute(key(ServerChoice.nameOf(server)), (name, known) -> {
         if (known != null && known.holds(now)) {
            return known;
         }
         CompletableFuture<Boolean> answer;
         try {
            answer = this.up.apply(server);
         } catch (RuntimeException e) {
            answer = CompletableFuture.completedFuture(false);
         }
         return new Asked(answer, now);
      }).answer();
   }

   boolean isFalling(Player player) {
      return this.falling.containsKey(player.getUniqueId());
   }

   /** The server the player just lost did not take them either: the next one, or empty. */
   CompletableFuture<Optional<RegisteredServer>> next(Player player) {
      Fall fall = this.falling.get(player.getUniqueId());
      if (fall == null) {
         return CompletableFuture.completedFuture(Optional.empty());
      }
      fall.arrived();
      return this.choose(fall);
   }

   /** Whether {@code server} has stopped; {@code said} means that it said so itself. */
   CompletableFuture<Boolean> stopped(RegisteredServer server, boolean said) {
      return said ? CompletableFuture.completedFuture(true) : this.isUp(server).thenApply(up -> !up);
   }

   /**
    * The player falls: {@code triggers} have been let through. The server to send them to, or empty when Velocity decides.
    *
    * @param from the server they lost; empty when they had none yet
    */
   CompletableFuture<Optional<RegisteredServer>> fall(TriggerType event, Player player, String from, List<Trigger> triggers, ConditionContext conditions, ExecutionContext context) {
      ConnectAction connect = null;
      for (Trigger trigger : triggers) {
         connect = connect == null ? connect(trigger.actions(), context) : connect;
      }

      Fall fall = new Fall(event, from, triggers, conditions, connect, context);
      this.falling.put(player.getUniqueId(), fall);
      if (!player.isActive()) {
         this.falling.remove(player.getUniqueId(), fall); // they left meanwhile, and nobody would take this away
         return CompletableFuture.completedFuture(Optional.empty());
      }
      return this.choose(fall);
   }

   /** M43d: the first {@code connect} that would run for this player as things are now, also inside other actions; or null. */
   private static ConnectAction connect(ActionSequence list, ExecutionContext context) {
      for (ActionSequence.Step step : list.steps()) {
         if (step.to() != null || !holds(step.check(), context)) {
            continue; // for others, or left out
         }

         if (step.action() instanceof ConnectAction found) {
            return found;
         }

         if (step.action() instanceof FlowAction flow && !(flow instanceof ForEachAction)) {
            for (FlowAction.Part part : flow.parts()) {
               if (holds(part.check(), context)) {
                  ConnectAction found = connect(part.list(), context);
                  if (found != null) {
                     return found;
                  }

                  if (flow instanceof ChooseAction) {
                     break; // this is the branch that runs
                  }
               }
            }
         }
      }

      return null;
   }

   private static boolean holds(ActionCheck check, ExecutionContext context) {
      try {
         return check == null || check.holds(context);
      } catch (Exception e) {
         return false; // the run itself says what is wrong with it
      }
   }

   private CompletableFuture<Optional<RegisteredServer>> choose(Fall fall) {
      List<RegisteredServer> left = fall.left();
      if (left.isEmpty()) {
         return CompletableFuture.completedFuture(Optional.empty());
      }

      // all at once: one that hangs must not hold up the question to the next
      List<CompletableFuture<Boolean>> answers = left.stream().map(this::isUp).toList();
      return CompletableFuture.allOf(answers.toArray(new CompletableFuture<?>[0])).handle((done, error) -> {
         List<RegisteredServer> up = new ArrayList<>();
         for (int at = 0; at < left.size(); at++) {
            CompletableFuture<Boolean> answer = answers.get(at);
            if (!answer.isCompletedExceptionally() && Boolean.TRUE.equals(answer.join())) {
               up.add(left.get(at));
            }
         }
         return up.isEmpty() ? Optional.empty() : fall.choose(up);
      });
   }

   /** The player is on a server again, or gone. Null when they were not falling. */
   Arrival over(Player player) {
      Fall fall = this.falling.remove(player.getUniqueId());
      if (fall == null) {
         return null;
      }
      fall.arrived();
      return new Arrival(fall.event, fall.from, fall.triggers, fall.conditions, fall.context);
   }

   private static String key(String server) {
      return server.toLowerCase(Locale.ROOT);
   }
}
