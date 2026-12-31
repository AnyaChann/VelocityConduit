package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.plugin.PluginContainer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * M38c: hidden staff, from SayanVanish. The condition {@code vanished}, and the events {@code vanish_started} and
 * {@code vanish_ended}. Named after what it tells, like {@code bedrock}, so another vanish plugin can serve it later.
 * Read by reflection (as checked in 1.7.2).
 *
 * <p>{@code vanished: false} is written on a "left the network" message, so it must hold on a proxy with no vanish plugin,
 * where nobody can be hidden. When the plugin is there but cannot be read, nobody knows, and neither value holds: a
 * message that stays away is better than one that gives hidden staff away.
 */
public final class VanishIntegration extends PluginApiIntegration {
   public static final String ID = "vanish";
   public static final String CONDITION = "vanished";
   private static final String ROOT = "org.sayandev.sayanvanish.";

   private volatile Bound bound;
   /** A vanish plugin was found this run, whether or not it could be read. */
   private volatile boolean installed;
   /** What each online player was last reported as: SayanVanish repeats its events on every server change. */
   private final Map<UUID, Boolean> known = new ConcurrentHashMap<>();

   private record Bound(Object api, Method isVanished, Class<?> vanished, Class<?> shown, Method vanishedUser, Method shownUser, Method id) {
   }

   public VanishIntegration() {
      super(ID, "Vanish (SayanVanish)", "sayanvanish");
   }

   @Override
   protected String connect(Context context, PluginContainer container) throws ReflectiveOperationException {
      this.installed = true;
      com.bachcter.velocityconduit.util.HiddenPlayers.install(this::hidden);
      Object instance = container.getInstance().orElse(null);
      if (instance == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      ClassLoader loader = instance.getClass().getClassLoader();
      Object api = Class.forName(ROOT + "velocity.api.SayanVanishVelocityAPI", true, loader).getMethod("getInstance").invoke(null);
      if (api == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      Class<?> vanished = Class.forName(ROOT + "velocity.event.VelocityUserVanishEvent", false, loader);
      Class<?> shown = Class.forName(ROOT + "velocity.event.VelocityUserUnVanishEvent", false, loader);
      Method user = vanished.getMethod("getUser");
      this.bound = new Bound(api, Class.forName(ROOT + "api.SayanVanishAPI", false, loader).getMethod("isVanished", UUID.class, boolean.class),
         vanished, shown, user, shown.getMethod("getUser"), user.getReturnType().getMethod("getUniqueId"));
      return null;
   }

   @Override
   protected void listen(Context context, Services services) {
      Bound found = this.bound;
      if (found == null) {
         return;
      }

      this.follow(context, services, found.vanished(), found.vanishedUser(), true);
      this.follow(context, services, found.shown(), found.shownUser(), false);
      context.proxy().getEventManager().register(context.plugin(), DisconnectEvent.class, left -> this.known.remove(left.getPlayer().getUniqueId()));
   }

   @SuppressWarnings({"unchecked", "rawtypes"}) // the optional plugin's event class is found by name at run time, so the handler is registered with a raw type
   private void follow(Context context, Services services, Class<?> type, Method user, boolean hidden) {
      EventHandler<Object> handler = fired -> {
         if (type.isInstance(fired)) {
            this.reported(context, services, user, fired, hidden);
         }
      };
      context.proxy().getEventManager().register(context.plugin(), (Class)type, handler);
   }

   /**
    * SayanVanish says a player is hidden, or is not. It says so for every player each time they reach a server, so only a
    * change counts; the first report of a visit is how the player came in, not a change.
    */
   private void reported(Context context, Services services, Method user, Object fired, boolean hidden) {
      try {
         Object who = user.invoke(fired);
         if (who == null || !(this.bound.id().invoke(who) instanceof UUID id)) {
            return;
         }

         // SayanVanish also knows players who are offline, or on another proxy
         context.proxy().getPlayer(id).ifPresent(player -> {
            Boolean before = this.known.put(id, hidden);
            if (before != null && before != hidden && this.active()) {
               services.events().player(hidden ? TriggerType.VANISH_STARTED : TriggerType.VANISH_ENDED, player, Map.of());
            }
         });
      } catch (InvocationTargetException e) {
         this.failed(e.getCause() == null ? e : e.getCause());
      } catch (Exception | LinkageError e) {
         this.failed(e);
      }
   }

   /** Whether the player is hidden; null when a vanish plugin is there and cannot say. */
   public Boolean hidden(UUID player) {
      if (!this.installed) {
         return Boolean.FALSE;
      }

      Bound found = this.bound;
      // true: from SayanVanish's memory, never its database
      return found == null ? null : this.guarded(() -> (Boolean)found.isVanished().invoke(found.api(), player, true), null);
   }

   @Override
   public List<LabelledLeaf> conditions() {
      return List.of(new LabelledLeaf(new ConditionRegistry.Leaf(CONDITION, ConditionRegistry.Scope.PLAYER, ConditionRegistry.ValueKind.BOOLEAN, Boolean.FALSE,
            "the player is hidden by a vanish plugin (SayanVanish); false checks that they are not, which is true of everyone without such a plugin", List.of())
         .checkedBy((ConditionRegistry.PlayerHandler)(value, at, problems) -> {
            Boolean wanted = flag(CONDITION, value, at, problems);
            return wanted == null ? null : (Condition)context -> context.playerId() != null && wanted.equals(this.hidden(context.playerId()));
         }, ConditionRegistry.Fact.PLUGIN)
         .needing(ID)
         .withExample("conditions:\n  - vanished: false"), "is vanished", "is not vanished"));
   }

   /** Whether a condition says something true even with no vanish plugin on the proxy: that the player is not hidden. */
   static boolean worksWithout(String condition, Object value, IntegrationState state) {
      return CONDITION.equals(condition) && "false".equalsIgnoreCase(String.valueOf(value))
         && (state == IntegrationState.ABSENT || state == IntegrationState.DISABLED);
   }

   @Override
   public List<TriggerEventRegistry.Event> events() {
      return List.of(
         TriggerEventRegistry.Event.of("vanish_started", TriggerType.VANISH_STARTED, TriggerEventRegistry.ExecutionContext.PLAYER,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown("A player vanishes", "When a player who is online becomes hidden. Joining while hidden is not a change. Needs SayanVanish on the proxy and the servers.", "While playing")
            .from("SayanVanish")
            .needing(ID)
            .withExample("vanish-on:\n  on: vanish_started\n  actions:\n    - type: message\n      message: \"<gray>You are hidden now\""),
         TriggerEventRegistry.Event.of("vanish_ended", TriggerType.VANISH_ENDED, TriggerEventRegistry.ExecutionContext.PLAYER,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown("A player is visible again", "When a hidden player who is online shows themselves again. Needs SayanVanish on the proxy and the servers.", "While playing")
            .from("SayanVanish")
            .needing(ID)
            .withExample("vanish-off:\n  on: vanish_ended\n  actions:\n    - type: message\n      message: \"<gray>Everyone can see you again\""));
   }
}
