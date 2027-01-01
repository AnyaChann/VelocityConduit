package com.bachcter.velocityconduit.game;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * M43f: what one version of the game calls the packets and items VelocityConduit writes itself. The numbers come from two
 * files made by {@code tools/game-table}; a version that is not in them is not guessed ({@link #of} says null).
 */
public final class GameTable {
   /** The packets, by the name they have in {@code packets.txt}. */
   public enum Packet {
      OPEN_WINDOW, SET_SLOT, CLOSE_WINDOW, CURSOR, OBJECTIVE, SCORE, RESET_SCORE, DISPLAY, TEAM, OPEN_BOOK, SHOW_DIALOG, CLEAR_DIALOG, HEALTH, GAME_EVENT, HELD_SHOWN,
      CLICK, CLOSED, MOVE, MOVE_LOOK, LOOK, ANSWER, HELD;

      /** Whether the game is told it; the others are what the game says. */
      boolean isTold() {
         return this.ordinal() < CLICK.ordinal();
      }
   }

   /** What an item can carry since 1.20.5. */
   public enum Part {
      CUSTOM_NAME, LORE, ENCHANTMENT_GLINT_OVERRIDE, PROFILE, CUSTOM_MODEL_DATA, ITEM_MODEL, ATTRIBUTE_MODIFIERS, HIDE_TOOLTIP, HIDE_ADDITIONAL_TOOLTIP, TOOLTIP_DISPLAY,
      WRITTEN_BOOK_CONTENT, MAX_STACK_SIZE
   }

   /** An item: its number, and before 1.13 a second one. */
   public record Item(int number, int damage) {
   }

   static final int V1_9 = 107, V1_13 = 393, V1_13_2 = 404, V1_14 = 477, V1_16 = 735, V1_17 = 755, V1_17_1 = 756, V1_20_2 = 764, V1_20_3 = 765, V1_20_5 = 766,
      V1_21_2 = 768, V1_21_4 = 769, V1_21_5 = 770, V1_21_6 = 771, V1_21_9 = 773, V26_4 = 778;
   private static final Map<Integer, GameTable> KNOWN = new ConcurrentHashMap<>();
   /** Items that got another name later: both names are understood in every version. */
   private static final String[][] RENAMED = {
      {"grass", "short_grass"}, {"grass_path", "dirt_path"}, {"scute", "turtle_scute"}, {"chain", "iron_chain"}, {"sign", "oak_sign"}, {"rose_red", "red_dye"},
      {"cactus_green", "green_dye"}, {"dandelion_yellow", "yellow_dye"}, {"zombie_pigman_spawn_egg", "zombified_piglin_spawn_egg"}, {"bone_meal", "white_dye"},
      {"lapis_lazuli", "blue_dye"}, {"ink_sac", "black_dye"}, {"cocoa_beans", "brown_dye"}
   };
   private static final String NAMES = "names ";
   private static volatile Map<Integer, String> packetLines;

   private final int protocol;
   private final int[] packets;
   private final int[] parts;
   private volatile Map<String, Item> items;

   private GameTable(int protocol, String line) {
      this.protocol = protocol;
      int bar = line.indexOf('|');
      this.packets = numbers(bar < 0 ? line : line.substring(0, bar), Packet.values().length);
      this.parts = numbers(bar < 0 ? "" : line.substring(bar + 1), Part.values().length);
   }

   private static int[] numbers(String text, int count) {
      String[] words = text.trim().split(" +");
      int[] numbers = new int[count];
      for (int index = 0; index < count; index++) {
         numbers[index] = index >= words.length || words[index].isEmpty() || words[index].equals("-") ? -1 : Integer.parseInt(words[index]);
      }
      return numbers;
   }

   /** The table of a version of the game; null when VelocityConduit does not know that version. */
   public static GameTable of(int protocol) {
      GameTable known = KNOWN.get(protocol);
      if (known == null) {
         String line = lines().get(protocol);
         if (line == null) {
            return null;
         }
         known = KNOWN.computeIfAbsent(protocol, number -> new GameTable(number, line));
      }
      return known;
   }

   /** Whether the packet of that number is one of those above. */
   boolean looksAt(int id, boolean told) {
      for (Packet packet : Packet.values()) {
         if (packet.isTold() == told && this.packets[packet.ordinal()] == id) {
            return true;
         }
      }
      return false;
   }

   /** The versions it knows, by their protocol number. */
   public static SortedSet<Integer> versions() {
      return new TreeSet<>(lines().keySet());
   }

   private static Map<Integer, String> lines() {
      Map<Integer, String> lines = packetLines;
      if (lines == null) {
         lines = new HashMap<>();
         for (String line : read("packets.txt")) {
            if (line.startsWith("version ")) {
               requireNames(line.substring(8));
            } else if (!line.startsWith("#") && !line.startsWith(NAMES) && !line.isBlank()) {
               int space = line.indexOf(' ');
               lines.put(Integer.parseInt(line.substring(0, space)), line.substring(space + 1));
            }
         }
         packetLines = lines;
      }
      return lines;
   }

   /** What the newest version in the table is called. */
   public static String newestName() {
      Map<Integer, String> names = versionNames();
      return names.get(java.util.Collections.max(names.keySet()));
   }

   /** What people call each version it knows: the first version of the game that speaks it ({@code 773}: 1.21.9). */
   public static Map<Integer, String> versionNames() {
      Map<Integer, String> names = new LinkedHashMap<>();
      for (String line : read("packets.txt")) {
         if (line.startsWith(NAMES)) {
            for (String one : line.substring(NAMES.length()).trim().split(" ")) {
               names.put(Integer.parseInt(one.substring(0, one.indexOf('='))), one.substring(one.indexOf('=') + 1));
            }
         }
      }
      return names;
   }

   /** @param from the first version that has it; until the last one, or 0 while it is still there */
   public record Span(int from, int until) {
   }

   /** Every item with the versions that have it, in the order of the newest game; those that are gone come last. Only the newest of several names. */
   public static Map<String, Span> itemSpans() {
      Map<String, Integer> first = new HashMap<>(), last = new HashMap<>();
      int newest = versions().last();
      for (int version : versions()) {
         for (String name : (version < V1_13 ? old(version) : flat(version)).keySet()) {
            first.putIfAbsent(name, version);
            last.put(name, version);
         }
      }
      for (String[] names : RENAMED) {
         Integer from = first.get(names[0]);
         if (from != null && first.containsKey(names[1]) && last.get(names[0]) < newest) { // the old name says since when, and is not offered
            first.merge(names[1], from, Math::min);
            first.remove(names[0]);
         }
      }

      Map<String, Span> spans = new LinkedHashMap<>();
      List<String> order = new ArrayList<>(flatList(Integer.MAX_VALUE));
      everyItem().stream().filter(name -> !order.contains(name)).forEach(order::add);
      for (String name : order) {
         if (!name.equals("air") && first.containsKey(name)) {
            spans.put(name, new Span(first.get(name), last.get(name) == newest ? 0 : last.get(name)));
         }
      }
      return spans;
   }

   /** The columns of the file have to be the names above, in their order. */
   private static void requireNames(String header) {
      List<String> names = new ArrayList<>();
      for (Packet packet : Packet.values()) {
         names.add(packet.name().toLowerCase(Locale.ROOT));
      }
      names.add("|");
      for (Part part : Part.values()) {
         names.add(part.name().toLowerCase(Locale.ROOT));
      }
      if (!String.join(" ", names).equals(header.trim())) {
         throw new IllegalStateException("packets.txt has other columns than GameTable");
      }
   }

   private static List<String> read(String file) {
      try (InputStream in = GameTable.class.getResourceAsStream("/game/" + file)) {
         if (in == null) {
            throw new IllegalStateException("/game/" + file + " is missing");
         }
         return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList();
      } catch (IOException e) {
         throw new UncheckedIOException(e);
      }
   }

   public int protocol() {
      return this.protocol;
   }

   boolean from(int version) {
      return this.protocol >= version;
   }

   /** The packet's number; -1 when this version has none. */
   public int id(Packet packet) {
      return this.packets[packet.ordinal()];
   }

   public boolean has(Packet packet) {
      return this.id(packet) >= 0;
   }

   /** The number of what an item can carry; -1 when this version has none. */
   public int id(Part part) {
      return this.parts[part.ordinal()];
   }

   // ---- items

   /** The item of that name ({@code diamond_sword}, {@code minecraft:diamond_sword}); null when this version has none. */
   public Item item(String name) {
      String plain = plainName(name);
      Map<String, Item> all = this.items();
      Item item = all.get(plain);
      for (int index = 0; item == null && index < RENAMED.length; index++) {
         item = RENAMED[index][0].equals(plain) ? all.get(RENAMED[index][1]) : RENAMED[index][1].equals(plain) ? all.get(RENAMED[index][0]) : null;
      }
      return item;
   }

   public static String plainName(String name) {
      String plain = name == null ? "" : name.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
      return plain.startsWith("minecraft:") ? plain.substring(10) : plain;
   }

   /** Every item of this version by its name. */
   Map<String, Item> items() {
      Map<String, Item> all = this.items;
      if (all == null) {
         all = this.protocol < V1_13 ? old(this.protocol) : flat(this.protocol);
         this.items = all;
      }
      return all;
   }

   /** Every name an item has in any version, those of the newest first. */
   public static Set<String> everyItem() {
      return Names.ALL;
   }

   private static final class Names {
      static final Set<String> ALL = all();

      private static Set<String> all() {
         Set<String> names = new LinkedHashSet<>(flatList(Integer.MAX_VALUE));
         for (String line : read("items.txt")) {
            if (line.startsWith("old ")) {
               for (String one : line.substring(4).split(" ")) {
                  names.add(one.substring(0, one.indexOf('=')));
               }
            } else if (!line.startsWith("#")) {
               for (String step : line.split(" ")) {
                  if (step.startsWith("+")) {
                     names.addAll(List.of(step.substring(1).split(",")));
                  }
               }
            }
         }
         names.remove("air");
         return Collections.unmodifiableSet(names);
      }
   }

   private static List<String> flatList(int protocol) {
      List<String> list = new ArrayList<>();
      for (String line : read("items.txt")) {
         if (line.startsWith("#") || line.startsWith("old ")) {
            continue;
         }

         String[] steps = line.split(" ");
         if (Integer.parseInt(steps[0]) > protocol) {
            break;
         }

         List<String> now = new ArrayList<>(list.size() + 64);
         int at = 0;
         for (int index = 1; index < steps.length; index++) {
            String rest = steps[index].substring(1);
            switch (steps[index].charAt(0)) {
               case '=' -> {
                  int count = Integer.parseInt(rest);
                  now.addAll(list.subList(at, at + count));
                  at += count;
               }
               case '-' -> at += Integer.parseInt(rest);
               default -> now.addAll(List.of(rest.split(",")));
            }
         }
         list = now;
      }
      return list;
   }

   private static Map<String, Item> flat(int protocol) {
      List<String> list = flatList(protocol);
      Map<String, Item> items = new HashMap<>(list.size() * 2);
      for (int number = 0; number < list.size(); number++) {
         items.put(list.get(number), new Item(number, 0));
      }
      return items;
   }

   /** Before 1.13: {@code old name=number:second@since …} */
   private static Map<String, Item> old(int protocol) {
      Map<String, Item> items = new HashMap<>();
      for (String line : read("items.txt")) {
         if (line.startsWith("old ")) {
            for (String one : line.substring(4).split(" ")) {
               int is = one.indexOf('='), since = one.indexOf('@');
               if (since < 0 || Integer.parseInt(one.substring(since + 1)) <= protocol) {
                  String[] numbers = one.substring(is + 1, since < 0 ? one.length() : since).split(":");
                  items.put(one.substring(0, is), new Item(Integer.parseInt(numbers[0]), numbers.length > 1 ? Integer.parseInt(numbers[1]) : 0));
               }
            }
         }
      }
      return items;
   }
}
