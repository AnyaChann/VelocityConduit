package com.bachcter.velocityconduit.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M43f: one item as a player sees it. It is only shown: nobody owns it.
 *
 * @param names  what it is; the first name the player's game knows counts
 * @param amount the number at its corner, 1 to 99
 * @param name   what stands on it; null for the game's own name, blank for nothing at all
 * @param lines  what stands below the name
 * @param glint  whether it shines like an enchanted one
 * @param head   for a player's head: whose it is; null for a plain one
 * @param model  the number a resource pack knows it by; 0 for none
 */
public record ItemLook(List<String> names, int amount, Component name, List<Component> lines, boolean glint, Head head, int model) {
   /** Shown when the player's game knows none of the names. */
   private static final String UNKNOWN = "paper";

   /** Whose head it is: a player's skin as the proxy knows it, or a skin by itself. Any part can be null. */
   public record Head(String name, UUID id, String skin, String signature) {
      /** A skin by its address, by the last part of its address, or as the coded text many sites give. */
      public static Head skin(String text) {
         String given = text.trim();
         if (!given.startsWith("ey")) {
            String address = given.startsWith("http") ? given.replace("https://", "http://") : "http://textures.minecraft.net/texture/" + given;
            given = Base64.getEncoder().encodeToString(("{\"textures\":{\"SKIN\":{\"url\":\"" + address + "\"}}}").getBytes(StandardCharsets.UTF_8));
         }
         return new Head(null, UUID.nameUUIDFromBytes(given.getBytes(StandardCharsets.UTF_8)), given, null);
      }
   }

   public ItemLook {
      names = List.copyOf(names);
      amount = Math.max(1, Math.min(99, amount));
      name = name == null ? null : plain(name, NamedTextColor.WHITE);
      lines = lines.stream().map(line -> plain(line, NamedTextColor.GRAY)).toList();
   }

   /** The game writes these slanted and in a colour of its own, unless the text says otherwise. */
   private static Component plain(Component text, NamedTextColor colour) {
      return text.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE).colorIfAbsent(colour);
   }

   private boolean isBlank() {
      return this.name != null && this.lines.isEmpty() && PlainTextComponentSerializer.plainText().serialize(this.name).isBlank();
   }

   private GameTable.Item in(GameTable table) {
      for (String name : this.names) {
         GameTable.Item item = table.item(name);
         if (item != null) {
            return item;
         }
      }
      return table.item(UNKNOWN);
   }

   /** An empty slot. */
   static void nothing(Out out) {
      if (out.table().from(GameTable.V1_13_2)) {
         out.one(0); // "not there", and since 1.20.5 "none of it"
      } else {
         out.two(-1);
      }
   }

   /** An item nobody has: what the server compares with it does not fit. */
   static void odd(Out out) {
      GameTable.Item item = out.table().item("barrier");
      if (out.table().from(GameTable.V1_13_2)) {
         out.yes(true).number(item.number()).one(1).one(0);
      } else {
         out.two(item.number()).one(1);
         if (!out.table().from(GameTable.V1_13)) {
            out.two(0);
         }
         out.one(0);
      }
   }

   void write(Out out) {
      GameTable table = out.table();
      GameTable.Item item = this.in(table);
      if (table.from(GameTable.V1_20_5)) {
         out.number(this.amount).number(item.number());
         this.parts(out);
         return;
      }

      if (table.from(GameTable.V1_13_2)) {
         out.yes(true).number(item.number()).one(this.amount);
      } else {
         out.two(item.number()).one(this.amount);
         if (!table.from(GameTable.V1_13)) {
            out.two(item.damage());
         }
      }
      out.tree(this.tree(table));
   }

   // ---- since 1.20.5: a list of parts

   private void parts(Out out) {
      GameTable table = out.table();
      Out parts = new Out(table);
      int count = 0;
      if (this.name != null) {
         parts.number(table.id(GameTable.Part.CUSTOM_NAME)).text(this.name);
         count++;
      }
      if (!this.lines.isEmpty()) {
         parts.number(table.id(GameTable.Part.LORE)).number(this.lines.size());
         this.lines.forEach(parts::text);
         count++;
      }
      if (this.glint) {
         parts.number(table.id(GameTable.Part.ENCHANTMENT_GLINT_OVERRIDE)).yes(true);
         count++;
      }
      if (this.model != 0) {
         parts.number(table.id(GameTable.Part.CUSTOM_MODEL_DATA));
         if (table.from(GameTable.V1_21_4)) {
            parts.number(1).decimal(this.model).number(0).number(0).number(0); // numbers, switches, words, colours
         } else {
            parts.number(this.model);
         }
         count++;
      }
      if (this.head != null) {
         parts.number(table.id(GameTable.Part.PROFILE));
         this.head(parts);
         count++;
      }

      // away with what the game would add by itself: the damage of a sword, the effects of a potion
      parts.number(table.id(GameTable.Part.ATTRIBUTE_MODIFIERS)).number(0);
      count++;
      if (table.from(GameTable.V1_21_5)) {
         parts.number(table.id(GameTable.Part.TOOLTIP_DISPLAY));
         if (table.from(GameTable.V26_4)) {
            parts.yes(true); // long lines are broken, as the game does by itself
         }
         parts.yes(this.isBlank()).number(0);
      } else {
         parts.yes(false).number(table.id(this.isBlank() ? GameTable.Part.HIDE_TOOLTIP : GameTable.Part.HIDE_ADDITIONAL_TOOLTIP));
      }
      count++;
      out.number(count).number(0);
      out.bytes().writeBytes(parts.bytes());
   }

   private void head(Out out) {
      boolean since = out.table().from(GameTable.V1_21_9), whole = since && this.head.id != null && this.head.name != null;
      if (since) {
         out.yes(whole); // a whole profile, or only what is known of one
      }
      if (whole) {
         out.eight(this.head.id.getMostSignificantBits()).eight(this.head.id.getLeastSignificantBits()).words(this.head.name);
      } else {
         out.yes(this.head.name != null);
         if (this.head.name != null) {
            out.words(this.head.name);
         }
         out.yes(this.head.id != null);
         if (this.head.id != null) {
            out.eight(this.head.id.getMostSignificantBits()).eight(this.head.id.getLeastSignificantBits());
         }
      }

      if (this.head.skin == null) {
         out.number(0);
      } else {
         out.number(1).words("textures").words(this.head.skin).yes(this.head.signature != null);
         if (this.head.signature != null) {
            out.words(this.head.signature);
         }
      }
      if (since) {
         out.yes(false).yes(false).yes(false).yes(false); // no other skin, cape, wings or shape
      }
   }

   // ---- before: a tree

   private JsonObject tree(GameTable table) {
      JsonObject tree = new JsonObject(), display = new JsonObject();
      Out writer = new Out(table);
      if (this.name != null) {
         display.addProperty("Name", table.from(GameTable.V1_13) ? writer.json(this.name) : Out.coded(this.name));
      }
      if (!this.lines.isEmpty()) {
         JsonArray lore = new JsonArray();
         this.lines.forEach(line -> lore.add(table.from(GameTable.V1_14) ? writer.json(line) : Out.coded(line)));
         display.add("Lore", lore);
      }
      if (display.size() > 0) {
         tree.add("display", display);
      }
      if (this.model != 0 && table.from(GameTable.V1_14)) {
         tree.addProperty("CustomModelData", this.model);
      }
      if (this.glint) {
         JsonObject one = new JsonObject();
         JsonArray list = new JsonArray();
         if (table.from(GameTable.V1_13)) {
            one.addProperty("id", "minecraft:unbreaking");
         } else {
            one.add("id", new JsonPrimitive((short)34));
         }
         one.add("lvl", new JsonPrimitive((short)1));
         list.add(one);
         tree.add(table.from(GameTable.V1_13) ? "Enchantments" : "ench", list);
      }
      tree.addProperty("HideFlags", table.from(GameTable.V1_16) ? 127 : 63);
      if (this.head != null) {
         if (this.head.skin == null) {
            tree.addProperty("SkullOwner", this.head.name == null ? "" : this.head.name);
         } else {
            tree.add("SkullOwner", this.owner(table));
         }
      }
      return tree;
   }

   private JsonObject owner(GameTable table) {
      JsonObject owner = new JsonObject(), properties = new JsonObject(), texture = new JsonObject();
      JsonArray textures = new JsonArray();
      UUID id = this.head.id == null ? UUID.nameUUIDFromBytes(this.head.skin.getBytes(StandardCharsets.UTF_8)) : this.head.id;
      if (table.from(GameTable.V1_16)) {
         JsonArray numbers = new JsonArray();
         for (long half : new long[]{id.getMostSignificantBits(), id.getLeastSignificantBits()}) {
            numbers.add((int)(half >> 32));
            numbers.add((int)half);
         }
         owner.add("Id", numbers);
      } else {
         owner.addProperty("Id", id.toString());
      }
      if (this.head.name != null) {
         owner.addProperty("Name", this.head.name);
      }
      texture.addProperty("Value", this.head.skin);
      if (this.head.signature != null) {
         texture.addProperty("Signature", this.head.signature);
      }
      textures.add(texture);
      properties.add("textures", textures);
      owner.add("Properties", properties);
      return owner;
   }
}
