package com.bachcter.velocityconduit.integration;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.UUID;

/**
 * M33c: Bedrock players as Floodgate or Geyser sees them, read by reflection: both publish their API only as snapshots,
 * so there is no released jar to build against. Every method is taken from their public API interfaces (never from an
 * implementation class), and found once, when it is bound: a renamed method makes the integration incompatible at
 * start-up instead of failing later.
 */
final class BedrockAccess {
   private final String source;
   private final Object api;
   private final Method isBedrock;
   private final Method player;
   private final Method device;
   private final Method input;
   private final Method username;
   private final Method linked;

   private BedrockAccess(String source, Object api, Method isBedrock, Method player, Method device, Method input, Method username, Method linked) {
      this.source = source;
      this.api = api;
      this.isBedrock = isBedrock;
      this.player = player;
      this.device = device;
      this.input = input;
      this.username = username;
      this.linked = linked;
   }

   /** Which plugin answers: {@code Floodgate} or {@code Geyser}. */
   String source() {
      return this.source;
   }

   /**
    * Floodgate's API: {@code FloodgateApi.getInstance()}, {@code isFloodgatePlayer(UUID)}, {@code getPlayer(UUID)} and,
    * on the {@code FloodgatePlayer} it returns, {@code getDeviceOs()}, {@code getInputMode()}, {@code getUsername()},
    * {@code isLinked()}.
    */
   static BedrockAccess floodgate(ClassLoader loader) throws ReflectiveOperationException {
      Class<?> type = Class.forName("org.geysermc.floodgate.api.FloodgateApi", true, loader);
      Object api = type.getMethod("getInstance").invoke(null);
      if (api == null) {
         throw new IllegalStateException("FloodgateApi.getInstance() is null");
      }

      Method player = type.getMethod("getPlayer", UUID.class);
      Class<?> playerType = player.getReturnType();
      return new BedrockAccess("Floodgate", api, type.getMethod("isFloodgatePlayer", UUID.class), player,
         playerType.getMethod("getDeviceOs"), playerType.getMethod("getInputMode"), playerType.getMethod("getUsername"), playerType.getMethod("isLinked"));
   }

   /**
    * Geyser's API: {@code GeyserApi.api()}, {@code isBedrockPlayer(UUID)} and {@code connectionByUuid(UUID)}, read
    * through Geyser's base {@code Connection}: {@code platform()}, {@code inputMode()}, {@code bedrockUsername()},
    * {@code isLinked()}.
    */
   static BedrockAccess geyser(ClassLoader loader) throws ReflectiveOperationException {
      Class<?> type = Class.forName("org.geysermc.geyser.api.GeyserApi", true, loader);
      Object api = type.getMethod("api").invoke(null);
      if (api == null) {
         throw new IllegalStateException("GeyserApi.api() is null");
      }

      Class<?> base = Class.forName("org.geysermc.api.GeyserApiBase", true, loader);
      Class<?> connection = Class.forName("org.geysermc.api.connection.Connection", true, loader);
      return new BedrockAccess("Geyser", api, base.getMethod("isBedrockPlayer", UUID.class), base.getMethod("connectionByUuid", UUID.class),
         connection.getMethod("platform"), connection.getMethod("inputMode"), connection.getMethod("bedrockUsername"), connection.getMethod("isLinked"));
   }

   private Object call(Method method, Object target, Object... args) throws Exception {
      try {
         return method.invoke(target, args);
      } catch (InvocationTargetException e) {
         throw e.getCause() instanceof Exception cause ? cause : e;
      }
   }

   /** Whether the online player is a Bedrock player. */
   boolean isBedrock(UUID player) throws Exception {
      return player != null && Boolean.TRUE.equals(this.call(this.isBedrock, this.api, player));
   }

   private Object who(UUID player) throws Exception {
      return player == null ? null : this.call(this.player, this.api, player);
   }

   /** The device, as Floodgate or Geyser names it (Android, iOS, Windows …), or empty for a Java player. */
   String device(UUID player) throws Exception {
      Object who = this.who(player);
      Object value = who == null ? null : this.call(this.device, who);
      return value == null ? "" : value.toString();
   }

   /** How they play: keyboard_mouse, touch, controller or vr (lower case), or empty for a Java player. */
   String input(UUID player) throws Exception {
      Object who = this.who(player);
      Object value = who == null ? null : this.call(this.input, who);
      return value instanceof Enum<?> mode ? mode.name().toLowerCase(Locale.ROOT) : value == null ? "" : value.toString().toLowerCase(Locale.ROOT);
   }

   /** Their Bedrock (Xbox) name, without Floodgate's prefix, or empty for a Java player. */
   String username(UUID player) throws Exception {
      Object who = this.who(player);
      Object value = who == null ? null : this.call(this.username, who);
      return value == null ? "" : value.toString();
   }

   /** Whether their Bedrock account is linked to a Java account. */
   boolean linked(UUID player) throws Exception {
      Object who = this.who(player);
      return who != null && Boolean.TRUE.equals(this.call(this.linked, who));
   }
}
