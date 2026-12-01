package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * M33g: LibertyBans. Proxy events when a punishment is issued ({@code libertybans_punished}) or lifted
 * ({@code libertybans_pardoned}), with its type, reason, operator, duration and target. Read-only: punishing stays
 * LibertyBans' own command.
 *
 * <p>LibertyBans' API reaches other plugins through its Omnibus event bus, and its API jar is not on a repository this
 * build can reach, so it is read by reflection, by class name in LibertyBans' own class loader (as checked in 1.1.4).
 */
public final class LibertyBansIntegration extends PluginApiIntegration {
   public static final String ID = "libertybans";
   static final String TYPE = "punish_type";
   static final String REASON = "punish_reason";
   static final String OPERATOR = "punish_operator";
   static final String DURATION = "punish_duration";
   static final String TARGET = "punished_name";

   private volatile Bus bus;
   private final List<Object> registered = new ArrayList<>();

   /** LibertyBans' Omnibus event bus and the methods read from its events, found once at start-up. */
   private record Bus(Object eventBus, Method register, Method unregister, Class<?> consumer, Class<?> punished, Class<?> pardoned,
                      Method punishment, Method pardonPunishment, Method pardonOperator, Method target, Method pardonTarget, Method type, Method victim, Method operator,
                      Method reason, Method permanent, Method start, Method end, byte normal, ClassLoader loader) {
   }

   public LibertyBansIntegration() {
      super(ID, "LibertyBans", "libertybans");
   }

   @Override
   protected String connect(Context context, PluginContainer container) throws ReflectiveOperationException {
      Object instance = container.getInstance().orElse(null);
      if (instance == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      ClassLoader loader = instance.getClass().getClassLoader();
      Class<?> provider = Class.forName("space.arim.omnibus.OmnibusProvider", true, loader);
      Object omnibus = provider.getMethod("getOmnibus").invoke(null);
      Class<?> omnibusType = Class.forName("space.arim.omnibus.Omnibus", false, loader);
      Object eventBus = omnibusType.getMethod("getEventBus").invoke(omnibus);
      Class<?> busType = Class.forName("space.arim.omnibus.events.EventBus", false, loader);
      Class<?> consumer = Class.forName("space.arim.omnibus.events.EventConsumer", false, loader);
      Class<?> registeredType = Class.forName("space.arim.omnibus.events.RegisteredListener", false, loader);
      Class<?> punished = Class.forName("space.arim.libertybans.api.event.PostPunishEvent", false, loader);
      Class<?> pardoned = Class.forName("space.arim.libertybans.api.event.PostPardonEvent", false, loader);
      Class<?> punishment = Class.forName("space.arim.libertybans.api.punish.Punishment", false, loader);
      this.bus = new Bus(eventBus, busType.getMethod("registerListener", Class.class, byte.class, consumer), busType.getMethod("unregisterListener", registeredType),
         consumer, punished, pardoned, punished.getMethod("getPunishment"), pardoned.getMethod("getPunishment"), pardoned.getMethod("getOperator"),
         punished.getMethod("getTarget"), pardoned.getMethod("getTarget"),
         punishment.getMethod("getType"), punishment.getMethod("getVictim"), punishment.getMethod("getOperator"), punishment.getMethod("getReason"),
         punishment.getMethod("isPermanent"), punishment.getMethod("getStartDate"), punishment.getMethod("getEndDate"),
         (byte)Class.forName("space.arim.omnibus.events.ListenerPriorities", false, loader).getField("NORMAL").getByte(null), loader);
      return null;
   }

   @Override
   protected void listen(Context context, Services services) throws ReflectiveOperationException {
      Bus found = this.bus;
      if (found == null) {
         return;
      }

      byte normal = found.normal();
      synchronized (this.registered) {
         this.registered.add(found.register().invoke(found.eventBus(), found.punished(), normal, this.consumer(found, event -> {
            Map<String, String> values = this.values(found, context.proxy(), found.punishment().invoke(event), found.operator(), event);
            services.events().proxy(TriggerType.LIBERTYBANS_PUNISHED, values);
         })));
         this.registered.add(found.register().invoke(found.eventBus(), found.pardoned(), normal, this.consumer(found, event -> {
            Map<String, String> values = this.values(found, context.proxy(), found.pardonPunishment().invoke(event), null, event);
            // who lifted it, not who issued it
            values.put(OPERATOR, operatorName(context.proxy(), found.pardonOperator().invoke(event)));
            services.events().proxy(TriggerType.LIBERTYBANS_PARDONED, values);
         })));
      }
   }

   @FunctionalInterface
   private interface Handler {
      void handle(Object event) throws Exception;
   }

   /** An Omnibus EventConsumer (an interface in LibertyBans' class loader) that hands each event on, never throwing back. */
   private Object consumer(Bus found, Handler handler) {
      return Proxy.newProxyInstance(found.loader(), new Class<?>[] {found.consumer()}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "equals":
               return proxy == args[0];
            case "hashCode":
               return System.identityHashCode(proxy);
            case "toString":
               return "VelocityConduit LibertyBans listener";
            default:
               break;
         }

         if (args != null && args.length == 1 && this.active()) {
            try {
               handler.handle(args[0]);
            } catch (InvocationTargetException e) {
               this.failed(e.getCause() == null ? e : e.getCause());
            } catch (Exception | LinkageError e) {
               this.failed(e);
            }
         }

         return null;
      });
   }

   /** The values of a punishment, for both events; {@code operatorGetter} null leaves the operator for the caller. */
   private Map<String, String> values(Bus found, ProxyServer proxy, Object punishment, Method operatorGetter, Object event) throws ReflectiveOperationException {
      Map<String, String> values = new LinkedHashMap<>();
      Object type = found.type().invoke(punishment);
      values.put(TYPE, type instanceof Enum<?> e ? e.name().toLowerCase(Locale.ROOT) : String.valueOf(type).toLowerCase(Locale.ROOT));
      Object reason = found.reason().invoke(punishment);
      values.put(REASON, reason == null ? "" : reason.toString());
      values.put(OPERATOR, operatorGetter == null ? "" : operatorName(proxy, operatorGetter.invoke(punishment)));
      boolean permanent = Boolean.TRUE.equals(found.permanent().invoke(punishment));
      values.put(DURATION, permanent ? "permanent" : duration(found.start().invoke(punishment), found.end().invoke(punishment)));
      values.put(TARGET, targetName(proxy, found, punishment, event));
      return values;
   }

   /** The punished player's name: online, or as the operator typed it, or the victim LibertyBans recorded. */
   private static String targetName(ProxyServer proxy, Bus found, Object punishment, Object event) throws ReflectiveOperationException {
      UUID victim = uuidOf(found.victim().invoke(punishment));
      Optional<Player> online = victim == null || proxy == null ? Optional.empty() : proxy.getPlayer(victim);
      if (online.isPresent()) {
         return online.get().getUsername();
      }

      for (Method target : List.of(found.target(), found.pardonTarget())) {
         if (target.getDeclaringClass().isInstance(event)) {
            Object typed = target.invoke(event);
            if (typed instanceof Optional<?> optional && optional.isPresent()) {
               return String.valueOf(optional.get());
            }
         }
      }

      return victim == null ? "" : victim.toString();
   }

   /** A player operator's name (online) or UUID; the console as {@code console}. */
   private static String operatorName(ProxyServer proxy, Object operator) throws ReflectiveOperationException {
      UUID id = uuidOf(operator);
      if (id == null) {
         return operator == null ? "" : "console";
      }

      return proxy == null ? id.toString() : proxy.getPlayer(id).map(Player::getUsername).orElse(id.toString());
   }

   /** A LibertyBans PlayerVictim's or PlayerOperator's getUUID(), or null for any other kind. */
   private static UUID uuidOf(Object who) throws ReflectiveOperationException {
      if (who == null) {
         return null;
      }

      try {
         Object id = who.getClass().getMethod("getUUID").invoke(who);
         return id instanceof UUID uuid ? uuid : null;
      } catch (NoSuchMethodException e) {
         return null;
      }
   }

   /** 7d, 2h 30m, 45m, 30s: how long it lasts. */
   static String duration(Object start, Object end) {
      if (!(start instanceof Instant from) || !(end instanceof Instant to) || !to.isAfter(from)) {
         return "";
      }

      Duration left = Duration.between(from, to);
      List<String> parts = new ArrayList<>();
      if (left.toDays() > 0) {
         parts.add(left.toDays() + "d");
      }
      if (left.toHoursPart() > 0) {
         parts.add(left.toHoursPart() + "h");
      }
      if (left.toMinutesPart() > 0) {
         parts.add(left.toMinutesPart() + "m");
      }
      if (parts.isEmpty()) {
         parts.add(Math.max(1, left.toSecondsPart()) + "s");
      }

      return String.join(" ", parts);
   }

   @Override
   public void stop() {
      Bus found = this.bus;
      if (found == null) {
         return;
      }

      synchronized (this.registered) {
         for (Object listener : this.registered) {
            try {
               found.unregister().invoke(found.eventBus(), listener);
            } catch (Exception | LinkageError e) {
               this.failed(e);
            }
         }
         this.registered.clear();
      }
   }

   @Override
   public List<TriggerEventRegistry.Event> events() {
      return List.of(
         TriggerEventRegistry.Event.of("libertybans_punished", TriggerType.LIBERTYBANS_PUNISHED, TriggerEventRegistry.ExecutionContext.PROXY,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown("A player is punished", "When LibertyBans issues a ban, mute, warn or kick. %punish_type%, %punish_reason%, %punish_operator%, %punish_duration% (or permanent) and %punished_name%. The player may be offline, so it runs once for the proxy. Needs LibertyBans.", "The network")
            .from("LibertyBans")
            .needing(ID)
            .withExample("ban-notice:\n  on: libertybans_punished\n  actions:\n    - type: broadcast\n      message: \"<red>%punished_name% got a %punish_type% (%punish_duration%): %punish_reason%\"")
            .providing(TYPE, REASON, OPERATOR, DURATION, TARGET),
         TriggerEventRegistry.Event.of("libertybans_pardoned", TriggerType.LIBERTYBANS_PARDONED, TriggerEventRegistry.ExecutionContext.PROXY,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown("A punishment is lifted", "When LibertyBans lifts a ban, mute or warn. The same values as libertybans_punished; %punish_operator% is who lifted it. Runs once for the proxy. Needs LibertyBans.", "The network")
            .from("LibertyBans")
            .needing(ID)
            .withExample("unban-notice:\n  on: libertybans_pardoned\n  actions:\n    - type: broadcast\n      message: \"<green>%punished_name%'s %punish_type% was lifted by %punish_operator%\"")
            .providing(TYPE, REASON, OPERATOR, DURATION, TARGET));
   }
}
