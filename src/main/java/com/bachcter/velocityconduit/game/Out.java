package com.bachcter.velocityconduit.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/** M43f: writes one packet for one version of the game. */
final class Out {
   private static final int BYTE = 1, SHORT = 2, INT = 3, LONG = 4, DOUBLE = 6, STRING = 8, LIST = 9, COMPOUND = 10, INTS = 11;
   /** The one name in what we write whose list of numbers the game wants as one block: who a head belongs to. */
   private static final String BLOCK = "Id";
   private final GameTable table;
   private final ByteBuf bytes;

   Out(GameTable table, GameTable.Packet packet) {
      this(table);
      int id = table.id(packet);
      if (id < 0) {
         throw new IllegalStateException("version " + table.protocol() + " of the game has no " + packet);
      }
      this.number(id);
   }

   Out(GameTable table) {
      this.table = table;
      this.bytes = Unpooled.buffer(64);
   }

   ByteBuf bytes() {
      return this.bytes;
   }

   GameTable table() {
      return this.table;
   }

   /** A number in as few bytes as it takes (the game's VarInt). */
   Out number(int value) {
      int rest = value;
      while ((rest & ~0x7f) != 0) {
         this.bytes.writeByte(rest & 0x7f | 0x80);
         rest >>>= 7;
      }
      this.bytes.writeByte(rest);
      return this;
   }

   Out one(int value) {
      this.bytes.writeByte(value);
      return this;
   }

   Out yes(boolean value) {
      return this.one(value ? 1 : 0);
   }

   Out two(int value) {
      this.bytes.writeShort(value);
      return this;
   }

   Out four(int value) {
      this.bytes.writeInt(value);
      return this;
   }

   Out eight(long value) {
      this.bytes.writeLong(value);
      return this;
   }

   Out decimal(float value) {
      this.bytes.writeFloat(value);
      return this;
   }

   Out words(String text) {
      byte[] utf = text.getBytes(StandardCharsets.UTF_8);
      this.number(utf.length);
      this.bytes.writeBytes(utf);
      return this;
   }

   // ---- texts

   /** A text as a packet of this version holds one: as JSON, or since 1.20.3 as the game's own tree. */
   Out text(Component text) {
      return this.table.from(GameTable.V1_20_3) ? this.tree(Door.json(this.table.protocol()).serializeToTree(text)) : this.words(this.json(text));
   }

   String json(Component text) {
      return Door.json(this.table.protocol()).serialize(text);
   }

   /** With the codes of old ({@code §a}). */
   static String coded(Component text) {
      return LegacyComponentSerializer.legacySection().serialize(text);
   }

   // ---- the game's own tree (NBT)

   /** A tree as packets hold it: before 1.20.2 with an empty name in front. */
   Out tree(JsonElement value) {
      int kind = kind(value);
      this.one(kind);
      if (!this.table.from(GameTable.V1_20_2)) {
         this.two(0);
      }
      return this.value(kind, value);
   }

   private Out name(String name) {
      byte[] utf = modified(name);
      this.two(utf.length);
      this.bytes.writeBytes(utf);
      return this;
   }

   private static int kind(JsonElement value) {
      if (value.isJsonObject()) {
         return COMPOUND;
      }
      if (value.isJsonArray()) {
         return LIST;
      }

      JsonPrimitive one = value.getAsJsonPrimitive();
      if (one.isBoolean()) {
         return BYTE;
      }
      if (one.isNumber()) {
         double number = one.getAsDouble();
         return one.getAsNumber() instanceof Short ? SHORT : number == (int)number ? INT : number == (long)number ? LONG : DOUBLE;
      }
      return STRING;
   }

   private Out value(int kind, JsonElement value) {
      switch (kind) {
         case BYTE -> this.yes(value.getAsBoolean());
         case SHORT -> this.two(value.getAsShort());
         case INT -> this.four(value.getAsInt());
         case LONG -> this.eight(value.getAsLong());
         case DOUBLE -> this.bytes.writeDouble(value.getAsDouble());
         case STRING -> this.name(value.getAsString());
         case LIST -> this.list(value.getAsJsonArray());
         case INTS -> {
            this.four(value.getAsJsonArray().size());
            value.getAsJsonArray().forEach(one -> this.four(one.getAsInt()));
         }
         default -> {
            for (Map.Entry<String, JsonElement> part : value.getAsJsonObject().entrySet()) {
               if (!part.getValue().isJsonNull()) {
                  int inner = part.getKey().equals(BLOCK) && part.getValue().isJsonArray() ? INTS : kind(part.getValue());
                  this.one(inner).name(part.getKey()).value(inner, part.getValue());
               }
            }
            this.one(0);
         }
      }
      return this;
   }

   /** All in one list have to be of one kind; where they are not, they are texts, and each can be written as one. */
   private void list(JsonArray list) {
      if (list.isEmpty()) {
         this.one(0).four(0);
         return;
      }

      int kind = kind(list.get(0));
      for (JsonElement one : list) {
         kind = kind(one) == kind ? kind : COMPOUND;
      }
      this.one(kind).four(list.size());
      for (JsonElement one : list) {
         if (kind == COMPOUND && !one.isJsonObject()) {
            JsonObject text = new JsonObject();
            text.addProperty("text", one.isJsonArray() ? "" : one.getAsString());
            if (one.isJsonArray()) {
               text.add("extra", one);
            }
            this.value(COMPOUND, text);
         } else {
            this.value(kind, one);
         }
      }
   }

   /** Words as the game's tree holds them: Java's own way of writing UTF-8, at most 65,535 bytes. */
   private static byte[] modified(String text) {
      java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(text.length() + 2);
      for (int index = 0; index < text.length() && out.size() < 65_532; index++) {
         char letter = text.charAt(index);
         if (letter >= 1 && letter <= 0x7f) {
            out.write(letter);
         } else if (letter <= 0x7ff) {
            out.write(0xc0 | letter >> 6);
            out.write(0x80 | letter & 0x3f);
         } else {
            out.write(0xe0 | letter >> 12);
            out.write(0x80 | letter >> 6 & 0x3f);
            out.write(0x80 | letter & 0x3f);
         }
      }
      return out.toByteArray();
   }
}
