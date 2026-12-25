package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.Player;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * M38c: ajQueue on the proxy. Where a waiting player stands ({@code %ajqueue_position%}, {@code %ajqueue_server%}, the
 * condition {@code ajqueue_queued}) and the event when ajQueue has sent them ({@code ajqueue_sent}). Its queues live in
 * the proxy's memory, so asking is quick. Read by reflection (as checked in 2.9.1).
 */
public final class AjQueueIntegration extends PluginApiIntegration {
   public static final String ID = "ajqueue";
   private static final String API = "us.ajg0702.queue.api.";

   private volatile Queues queues;

   private record Queues(Object api, ClassLoader loader, Method methods, Method player, Method manager, Method waiting, Method position, Method server, Method name,
                         Method listen, Class<?> receiver, Class<?> sent, Method sentPlayer, Method handle) {
      /** ajQueue's entry for the player in the queue it shows them, or null when they are in none. */
      Object entry(UUID id) throws ReflectiveOperationException {
         Object adapted = this.player.invoke(this.methods.invoke(this.api), id);
         return adapted == null ? null : this.waiting.invoke(this.manager.invoke(this.api), adapted);
      }
   }

   public AjQueueIntegration() {
      super(ID, "ajQueue", ID);
   }

   @Override
   protected String connect(Context context, PluginContainer container) throws ReflectiveOperationException {
      Object instance = container.getInstance().orElse(null);
      if (instance == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      ClassLoader loader = instance.getClass().getClassLoader();
      Class<?> type = Class.forName(API + "AjQueueAPI", true, loader);
      Object api = type.getMethod("getInstance").invoke(null);
      if (api == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      Class<?> adapted = Class.forName(API + "players.AdaptedPlayer", false, loader);
      Class<?> queued = Class.forName(API + "players.QueuePlayer", false, loader);
      Class<?> receiver = Class.forName(API + "events.utils.EventReceiver", false, loader);
      Class<?> sent = Class.forName(API + "events.SuccessfulSendEvent", false, loader);
      this.queues = new Queues(api, loader, type.getMethod("getPlatformMethods"),
         Class.forName(API + "PlatformMethods", false, loader).getMethod("getPlayer", UUID.class), type.getMethod("getQueueManager"),
         Class.forName(API + "QueueManager", false, loader).getMethod("getSingleQueuePlayer", adapted), queued.getMethod("getPosition"),
         queued.getMethod("getQueueServer"), Class.forName(API + "queues.QueueServer", false, loader).getMethod("getName"),
         type.getMethod("listen", Class.class, receiver), receiver, sent, sent.getMethod("getPlayer"), adapted.getMethod("getHandle"));
      return null;
   }

   @Override
   protected void listen(Context context, Services services) throws ReflectiveOperationException {
      Queues found = this.queues;
      if (found == null) {
         return;
      }

      // ajQueue has no way to remove a listener: it stays, and is quiet while this integration is not active
      Object receiver = Proxy.newProxyInstance(found.loader(), new Class<?>[] {found.receiver()}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "equals":
               return proxy == args[0];
            case "hashCode":
               return System.identityHashCode(proxy);
            case "toString":
               return "VelocityConduit ajQueue listener";
            default:
               break;
         }

         if (args != null && args.length == 1 && this.active()) {
            this.sent(found, args[0], services);
         }

         return null;
      });
      found.listen().invoke(found.api(), found.sent(), receiver);
   }

   private void sent(Queues found, Object event, Services services) {
      try {
         Object adapted = found.sentPlayer().invoke(event);
         if (adapted != null && found.handle().invoke(adapted) instanceof Player player) {
            services.events().player(TriggerType.AJQUEUE_SENT, player, Map.of());
         }
      } catch (InvocationTargetException e) {
         this.failed(e.getCause() == null ? e : e.getCause());
      } catch (Exception | LinkageError e) {
         this.failed(e);
      }
   }

   private boolean queued(UUID player) {
      Queues found = this.queues;
      return found != null && this.guarded(() -> found.entry(player) != null, false);
   }

   @Override
   public List<PlaceholderRegistry.Entry> placeholders() {
      return List.of(
         new PlaceholderRegistry.Entry("ajqueue_position", PlaceholderRegistry.Scope.PLAYER, "the player's place in the queue they wait in (ajQueue), 1 being next; empty when they are in none",
            player -> {
               Queues found = this.queues;
               return found == null || player == null ? "" : this.guarded(() -> {
                  Object entry = found.entry(player.getUniqueId());
                  return entry == null ? "" : String.valueOf(found.position().invoke(entry));
               }, "");
            })
            .withExample("message: \"You are number %ajqueue_position% in line\"").called("Their place in the queue", "4"),
         new PlaceholderRegistry.Entry("ajqueue_server", PlaceholderRegistry.Scope.PLAYER, "the server or group the player waits for (ajQueue); empty when they are in no queue",
            player -> {
               Queues found = this.queues;
               return found == null || player == null ? "" : this.guarded(() -> {
                  Object entry = found.entry(player.getUniqueId());
                  Object server = entry == null ? null : found.server().invoke(entry);
                  return server == null ? "" : String.valueOf(found.name().invoke(server));
               }, "");
            })
            .withExample("message: \"Waiting for %ajqueue_server%\"").called("The server they queue for", "survival"));
   }

   @Override
   public List<LabelledLeaf> conditions() {
      return List.of(new LabelledLeaf(new ConditionRegistry.Leaf("ajqueue_queued", ConditionRegistry.Scope.PLAYER, ConditionRegistry.ValueKind.BOOLEAN, Boolean.TRUE,
            "the player waits in a queue (ajQueue); false checks that they wait in none", List.of())
         .checkedBy((ConditionRegistry.PlayerHandler)(value, at, problems) -> {
            Boolean wanted = flag("ajqueue_queued", value, at, problems);
            return wanted == null ? null : (Condition)context -> context.playerId() != null && this.active() && this.queued(context.playerId()) == wanted;
         }, ConditionRegistry.Fact.PLUGIN)
         .needing(ID)
         .withExample("conditions:\n  - ajqueue_queued: true"), "waits in a queue", "waits in no queue"));
   }

   @Override
   public List<TriggerEventRegistry.Event> events() {
      return List.of(TriggerEventRegistry.Event.of("ajqueue_sent", TriggerType.AJQUEUE_SENT, TriggerEventRegistry.ExecutionContext.PLAYER,
            TriggerEventRegistry.Capability.EVENT_SOURCE)
         .shown("A player's wait in the queue ends",
            "When ajQueue has moved the player to the server they waited for. They are on that server by then. Needs ajQueue.", "While playing")
         .from("ajQueue")
         .needing(ID)
         .withExample("queue-done:\n  on: ajqueue_sent\n  actions:\n    - type: message\n      message: \"<green>Thanks for waiting. Welcome to %server_name%!\""));
   }
}
