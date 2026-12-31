package com.bachcter.velocityconduit.game;

import com.bachcter.velocityconduit.game.GameTable.Packet;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.LegacyChannelIdentifier;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.util.List;
import net.kyori.adventure.text.Component;

/**
 * M43f: a book that opens on a player's screen. The game only opens a book that lies in a hand, so it is put there for that
 * moment and the server is asked for the real items right after. The game has read the pages by then.
 */
public record BookLook(List<Component> pages) {
   /** The game shows no more. */
   public static final int MAX_PAGES = 100;
   private static final String TITLE = "VelocityConduit";
   private static final int OTHER_HAND = 45, FIRST_HELD = 36;

   public BookLook {
      pages = List.copyOf(pages.size() > MAX_PAGES ? pages.subList(0, MAX_PAGES) : pages);
   }

   void open(Line line, Player player, int held) {
      GameTable table = line.table();
      boolean other = table.from(GameTable.V1_9); // 1.8 has one hand
      // where nobody knows which slot is in the hand, all nine hold it for a moment
      for (int place = other || held >= 0 ? held : 0; place <= (other || held >= 0 ? held : 8); place++) {
         Out slot = new Out(table, Packet.SET_SLOT).one(0);
         if (table.from(GameTable.V1_17_1)) {
            slot.number(0);
         }
         slot.two(other ? OTHER_HAND : FIRST_HELD + place);
         this.write(slot);
         line.send(slot);
      }

      if (table.has(Packet.OPEN_BOOK)) {
         line.send(new Out(table, Packet.OPEN_BOOK).number(1));
      } else {
         ChannelIdentifier channel = table.from(GameTable.V1_13) ? MinecraftChannelIdentifier.create("minecraft", "book_open") : new LegacyChannelIdentifier("MC|BOpen");
         player.sendPluginMessage(channel, other ? new byte[]{1} : new byte[0]);
      }
   }

   private void write(Out out) {
      GameTable table = out.table();
      GameTable.Item book = table.item("written_book");
      if (table.from(GameTable.V1_20_5)) {
         out.number(1).number(book.number()).number(1).number(0).number(table.id(GameTable.Part.WRITTEN_BOOK_CONTENT));
         out.words(TITLE).yes(false).words(TITLE).number(0).number(this.pages.size());
         this.pages.forEach(page -> out.text(page).yes(false));
         out.yes(true);
         return;
      }

      JsonObject tree = new JsonObject();
      JsonArray pages = new JsonArray();
      this.pages.forEach(page -> pages.add(out.json(page)));
      tree.addProperty("title", TITLE);
      tree.addProperty("author", TITLE);
      tree.add("pages", pages);
      tree.addProperty("resolved", true);
      if (table.from(GameTable.V1_13_2)) {
         out.yes(true).number(book.number()).one(1);
      } else {
         out.two(book.number()).one(1);
         if (!table.from(GameTable.V1_13)) {
            out.two(0);
         }
      }
      out.tree(tree);
   }
}
