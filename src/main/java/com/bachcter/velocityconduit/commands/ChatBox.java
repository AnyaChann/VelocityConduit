package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.util.CommandValidator;
import com.velocitypowered.api.command.CommandSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * M44a: what a click puts into a player's chat box. To correct one letter nobody should have to type the whole text again, so
 * the text that is there now comes with the command. The game's box takes one line of 256 characters, drops some of them and
 * joins several spaces; a text it would change or cut is left out, and the hover says why.
 */
final class ChatBox {
   static final int LENGTH = 256;

   private ChatBox() {
   }

   /** Whether the game's chat box gives this line back as it is. */
   static boolean holds(String line) {
      return line.length() <= LENGTH && !line.contains("  ") && line.chars().noneMatch(c -> c < ' ' || c == 127 || c == '\u00a7');
   }

   /** The command to fill in: with the value of now, or without when there is none or the box cannot hold it. */
   static String with(String command, String typed) {
      return fits(command, typed) ? command + typed : command;
   }

   static boolean fits(String command, String typed) {
      return typed != null && !typed.isEmpty() && typed.equals(typed.strip()) && holds(command + typed);
   }

   /** What a click on a value does, and that it starts empty when the text is too long for the box. */
   static String hint(CommandSource source, String command, String typed, boolean unset) {
      return EditorCommand.tr(source, unset ? "chat.editor.form.fieldHover" : fits(command, typed) ? "chat.editor.form.changeHover" : "chat.editor.form.tooLongHover");
   }

   /** A value as {@code key=value} takes it: in quotes as soon as it is more than one plain word. */
   static String quoted(String value) {
      return value.isEmpty() || value.chars().noneMatch(c -> Character.isWhitespace(c) || c == '"' || c == '\'' || c == '\\' || c == '[') ? value
         : '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
   }

   /** Conditions as they are typed, one after another: {@code server: lobby, permission: some.permission}. */
   static List<Object> conditions(String typed) {
      List<Object> all = new ArrayList<>();
      for (String one : typed.split(",")) {
         String text = one.trim();
         int colon = text.indexOf(':');
         if (colon > 0) {
            Object value = text.substring(colon + 1).trim();
            Boolean flag = CommandValidator.toBoolean(value);
            all.add(new java.util.LinkedHashMap<>(Map.of(text.substring(0, colon).trim(), flag == null ? value : flag)));
         } else if (!text.isEmpty()) {
            all.add(text);
         }
      }

      return all;
   }

   /** The same the other way round; null when there is a group or a list in them, which cannot be typed in one line. */
   static String typedConditions(Object conditions) {
      if (!(conditions instanceof List<?> list)) {
         return null;
      }

      List<String> all = new ArrayList<>();
      for (Object one : list) {
         if (!(one instanceof Map<?, ?> map) || map.size() != 1) {
            return null;
         }

         Map.Entry<?, ?> only = map.entrySet().iterator().next();
         String value = String.valueOf(only.getValue());
         if (only.getValue() == null || only.getValue() instanceof List<?> || only.getValue() instanceof Map<?, ?> || value.contains(",")) {
            return null;
         }

         all.add(only.getKey() + ": " + value);
      }

      return String.join(", ", all);
   }

   /** One item of a menu or one part of a dialog in a few words: what it is called, or what it is. */
   static String piece(CommandSource source, String group, int number, Map<?, ?> piece) {
      if (group.equals("items")) {
         Object slot = piece.get("slot");
         String where = slot instanceof List<?> list ? String.join(", ", list.stream().map(String::valueOf).toList()) : String.valueOf(slot == null ? "?" : slot);
         String name = plain(piece.get("name"));
         return EditorCommand.tr(source, "chat.editor.piece.item", "slot", EditorCommand.flowCut(where, false), "what", name.isEmpty() ? plain(piece.get("item")).replace('_', ' ') : name);
      }

      String kind = kindOf(piece);
      String label = plain(piece.get("label"));
      return EditorCommand.tr(source, "chat.editor.piece.part", "number", number, "kind", switch (kind) {
         case "text" -> EditorCommand.tr(source, "chat.editor.piece.text");
         case "field" -> EditorCommand.tr(source, "chat.editor.piece.field");
         case "switch" -> EditorCommand.tr(source, "chat.editor.piece.switch");
         case "range" -> EditorCommand.tr(source, "chat.editor.piece.range");
         case "choice" -> EditorCommand.tr(source, "chat.editor.piece.choice");
         case "button" -> EditorCommand.tr(source, "chat.editor.piece.button");
         default -> "?";
      }, "what", EditorCommand.flowCut(label.isEmpty() ? plain(piece.get(kind)) : label, false));
   }

   /** Whether a player can press it, so that it can have actions. */
   static boolean pressed(String group, Map<?, ?> piece) {
      return group.equals("items") || piece.containsKey("button");
   }

   private static String kindOf(Map<?, ?> piece) {
      for (String kind : List.of("text", "field", "switch", "range", "choice", "button")) {
         if (piece.containsKey(kind)) {
            return kind;
         }
      }

      return "";
   }

   /** A text of a player's screen without its colours, its first line. */
   private static String plain(Object value) {
      if (value == null) {
         return "";
      }

      String text = value instanceof List<?> list ? list.isEmpty() ? "" : String.valueOf(list.get(0)) : String.valueOf(value);
      String first = text.strip().split("\n", 2)[0];
      try {
         return net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().stripTags(first).strip();
      } catch (RuntimeException unreadable) {
         return first;
      }
   }
}
