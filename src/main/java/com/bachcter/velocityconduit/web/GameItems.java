package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.game.GameTable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M43f: {@code GET /api/game/items}, every item a menu can show, for the creator in the page. It is the table the plugin itself
 * writes menus with, so a new version of the game brings its items to both at once.
 */
public final class GameItems {
   static final String PATH = "/api/game/items";
   static final String PICTURES = "/api/game/pictures";
   private static volatile Map<String, Object> page;

   private GameItems() {
   }

   /**
    * {@code versions}: what each protocol number is called; {@code items}: {@code stone} when every version has it, {@code name@773}
    * from that one on, {@code name@47-775} when a later one took it out.
    */
   public static Map<String, Object> page() {
      Map<String, Object> made = page;
      if (made == null) {
         int first = GameTable.versions().first();
         List<String> items = new ArrayList<>();
         GameTable.itemSpans().forEach((name, span) -> items.add(name + (span.until() > 0 ? "@" + span.from() + "-" + span.until() : span.from() > first ? "@" + span.from() : "")));
         made = new LinkedHashMap<>();
         Map<String, String> versions = new LinkedHashMap<>();
         GameTable.versionNames().forEach((protocol, name) -> versions.put(String.valueOf(protocol), name));
         made.put("versions", versions);
         made.put("items", items);
         page = made;
      }
      return made;
   }
}
