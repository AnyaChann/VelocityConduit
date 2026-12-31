package com.bachcter.velocityconduit.game;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

/**
 * M43f: the one place that touches Velocity's inside. Its API has no menus, sidebars, dialogs or books, so what is needed for
 * them is looked for here by name, once; when a Velocity does not have it, {@link #reason} says what is missing and
 * everything that needs it stays off.
 */
final class Door {
   private static final String INSIDE = "com.velocitypowered.proxy.";
   /** What the connection's own handler is called: ours sits right before it. */
   static final String HANDLER = "handler";
   private static final Map<Integer, GsonComponentSerializer> WRITERS = new ConcurrentHashMap<>();
   private static final Door DOOR = open();
   private static final Listed LISTED = listed();

   private final String reason;
   private final MethodHandle connection;
   private final MethodHandle channel;
   private final MethodHandle state;
   private final MethodHandle writer;

   private Door(String reason, MethodHandle connection, MethodHandle channel, MethodHandle state, MethodHandle writer) {
      this.reason = reason;
      this.connection = connection;
      this.channel = channel;
      this.state = state;
      this.writer = writer;
   }

   private static Door open() {
      try {
         ClassLoader loader = Player.class.getClassLoader();
         MethodHandles.Lookup lookup = MethodHandles.publicLookup();
         Class<?> player = Class.forName(INSIDE + "connection.client.ConnectedPlayer", false, loader);
         Class<?> link = Class.forName(INSIDE + "connection.MinecraftConnection", false, loader);
         MethodHandle connection = lookup.unreflect(player.getMethod("getConnection"));
         MethodHandle channel = lookup.unreflect(link.getMethod("getChannel"));
         MethodHandle state = lookup.unreflect(link.getMethod("getState"));
         MethodHandle writer = null;
         try {
            Method method = Class.forName(INSIDE + "protocol.ProtocolUtils", false, loader).getMethod("getJsonChatSerializer", ProtocolVersion.class);
            writer = lookup.unreflect(method);
         } catch (ReflectiveOperationException e) {
            // texts are then written the same for every version
         }
         return new Door(null, connection, channel, state, writer);
      } catch (ReflectiveOperationException | LinkageError e) {
         return new Door(e.getClass().getSimpleName() + ": " + e.getMessage(), null, null, null, null);
      }
   }

   /** What is missing in this Velocity, or null when all is there. */
   static String reason() {
      return DOOR.reason;
   }

   /** The way to the player's game; null when there is none. */
   static Channel channel(Player player) {
      if (DOOR.reason != null) {
         return null;
      }

      try {
         return (Channel)DOOR.channel.invoke(DOOR.connection.invoke(player));
      } catch (Throwable e) {
         return null; // not a real player
      }
   }

   /** Whether the player's game is past signing in and setting up. */
   static boolean isPlaying(Player player) {
      try {
         return "PLAY".equals(String.valueOf(DOOR.state.invoke(DOOR.connection.invoke(player))));
      } catch (Throwable e) {
         return false;
      }
   }

   /** What writes a text the way that version of the game reads it. */
   static GsonComponentSerializer json(int protocol) {
      return WRITERS.computeIfAbsent(protocol, number -> {
         if (DOOR.writer != null) {
            try {
               return (GsonComponentSerializer)DOOR.writer.invoke(ProtocolVersion.getProtocolVersion(number));
            } catch (Throwable e) {
               // the usual one
            }
         }
         return number < GameTable.V1_16 ? GsonComponentSerializer.colorDownsamplingGson() : GsonComponentSerializer.gson();
      });
   }

   // ---- what Velocity reads itself, so that it does not come as bytes

   /** What one of Velocity's own packets means to us. */
   enum Kind { OTHER, JOIN, RESPAWN, SETUP, ANSWER }

   private static final ClassValue<Kind> KINDS = new ClassValue<>() {
      @Override
      protected Kind computeValue(Class<?> type) {
         return switch (type.getSimpleName()) {
            case "JoinGamePacket", "JoinGame" -> Kind.JOIN;
            case "RespawnPacket", "Respawn" -> Kind.RESPAWN;
            case "StartUpdatePacket" -> Kind.SETUP;
            case "ServerboundCustomClickActionPacket" -> Kind.ANSWER;
            default -> Kind.OTHER;
         };
      }
   };

   static Kind kind(Object packet) {
      return KINDS.get(packet.getClass());
   }

   // ---- what another plugin has Velocity read, so that it does not come as bytes either

   /**
    * Velocity's list of the packets it reads. A plugin can add its own classes to it, as the one TAB needs for its scoreboard
    * does; from then on those packets are objects, also those the server behind sends.
    */
   private record Listed(MethodHandle version, MethodHandle number, MethodHandle write, Object play, Object told, Object said) {
   }

   /** By class: the number of its packet for each version and way; -1 when it is none we look at. */
   private static final ClassValue<Map<Integer, Integer>> NUMBERS = new ClassValue<>() {
      @Override
      protected Map<Integer, Integer> computeValue(Class<?> type) {
         return new ConcurrentHashMap<>();
      }
   };

   private static Listed listed() {
      try {
         ClassLoader loader = Player.class.getClassLoader();
         MethodHandles.Lookup lookup = MethodHandles.publicLookup();
         Class<?> packet = Class.forName(INSIDE + "protocol.MinecraftPacket", false, loader), way = Class.forName(INSIDE + "protocol.ProtocolUtils$Direction", false, loader);
         Class<?> states = Class.forName(INSIDE + "protocol.StateRegistry", false, loader);
         Method version = states.getMethod("getProtocolRegistry", way, ProtocolVersion.class);
         return new Listed(lookup.unreflect(version), lookup.unreflect(version.getReturnType().getMethod("getPacketId", packet)),
            lookup.unreflect(packet.getMethod("encode", ByteBuf.class, way, ProtocolVersion.class)),
            states.getField("PLAY").get(null), way.getField("CLIENTBOUND").get(null), way.getField("SERVERBOUND").get(null));
      } catch (ReflectiveOperationException | LinkageError e) {
         return null; // such packets then pass unseen
      }
   }

   /**
    * A packet that is there as an object, as the bytes it stands for.
    *
    * @param told whether it goes to the player's game
    * @return null when it is none we look at
    */
   static ByteBuf bytes(Object packet, GameTable table, boolean told) {
      if (LISTED == null) {
         return null;
      }

      ProtocolVersion version = ProtocolVersion.getProtocolVersion(table.protocol());
      Object way = told ? LISTED.told : LISTED.said;
      int id = NUMBERS.get(packet.getClass()).computeIfAbsent(told ? table.protocol() : -table.protocol(), key -> {
         try {
            int number = (int)LISTED.number.invoke(LISTED.version.invoke(LISTED.play, way, version), packet);
            return table.looksAt(number, told) ? number : -1;
         } catch (Throwable e) {
            return -1; // no packet of playing
         }
      });
      if (id < 0) {
         return null;
      }

      try {
         ByteBuf bytes = new Out(table).number(id).bytes();
         LISTED.write.invoke(packet, bytes, way, version);
         return bytes;
      } catch (Throwable e) {
         return null;
      }
   }

   /** The number of the game mode in a join or respawn packet; -1 when it cannot be read. */
   static int gameMode(Object packet) {
      try {
         return ((Number)packet.getClass().getMethod("getGamemode").invoke(packet)).intValue();
      } catch (ReflectiveOperationException | RuntimeException e) {
         return -1;
      }
   }

   /** The world in a join or respawn packet, as the server names it ({@code minecraft:the_nether}); before 1.16 the kind of world. */
   static String world(Object packet, int protocol) {
      try {
         if (protocol >= GameTable.V1_16) {
            Field field = packet.getClass().getDeclaredField("dimensionInfo");
            field.setAccessible(true);
            Object info = field.get(packet);
            Object name = info == null ? null : info.getClass().getMethod("getLevelName").invoke(info);
            // from 1.16.2 to 1.18.2 Velocity reads the name into the place of the kind of world
            name = info == null || name != null ? name : info.getClass().getMethod("getRegistryIdentifier").invoke(info);
            return name == null ? null : String.valueOf(name);
         }

         return switch (((Number)packet.getClass().getMethod("getDimension").invoke(packet)).intValue()) {
            case -1 -> "minecraft:the_nether";
            case 1 -> "minecraft:the_end";
            default -> "minecraft:overworld";
         };
      } catch (ReflectiveOperationException | RuntimeException e) {
         return null;
      }
   }
}
