package com.bachcter.velocityconduit.editor;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.Block;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One editor mutation, recorded so a session can be rebased, undone and summarised without diffing YAML text.
 * Routes are dotted BoostedYAML routes (for example {@code triggers.welcome.actions}). The operation is applied to
 * the draft's detached document only; the active configuration is never a target.
 *
 * @param kind  what to do at the route
 * @param route the dotted route
 * @param value for {@link Kind#SET} the new value, for {@link Kind#CREATE} the section's fields (a map or a section),
 *              for {@link Kind#MOVE} the destination route; ignored for {@link Kind#REMOVE}
 */
public record EditOp(Kind kind, String route, Object value) {
   public enum Kind {
      SET,
      REMOVE,
      /** Creates (or replaces) a section at {@code route} from a map/section value. Used by create/copy. */
      CREATE,
      /**
       * Replaces the section at {@code route} with exactly the fields in {@code value}: anything the old section held
       * and the new fields do not is gone, and the new key order is the stored order. {@link #CREATE} merges into an
       * existing section instead, so it cannot remove or reorder entries.
       */
      REPLACE,
      /** Moves the section at {@code route} to the route in {@code value}. Used by rename. */
      MOVE
   }

   public static EditOp set(String route, Object value) {
      return new EditOp(Kind.SET, route, value);
   }

   public static EditOp remove(String route) {
      return new EditOp(Kind.REMOVE, route, null);
   }

   public static EditOp create(String route, Object fields) {
      return new EditOp(Kind.CREATE, route, fields);
   }

   public static EditOp replace(String route, Object fields) {
      return new EditOp(Kind.REPLACE, route, fields);
   }

   public static EditOp move(String fromRoute, String toRoute) {
      return new EditOp(Kind.MOVE, fromRoute, toRoute);
   }

   /** Applies this op to a document and returns whether it changed anything. */
   public boolean apply(YamlDocument document) {
      return switch (this.kind) {
         case SET -> {
            document.set(this.route, this.value);
            yield true;
         }
         case REMOVE -> document.remove(this.route);
         case CREATE -> {
            Section section = document.createSection(this.route);
            writeFields(section, this.value);
            yield true;
         }
         case REPLACE -> {
            document.remove(this.route);
            Section section = document.createSection(this.route);
            writeFields(section, this.value);
            yield true;
         }
         case MOVE -> {
            if (!document.isSection(this.route)) {
               yield false;
            }

            // A rename keeps the definition where it was in its file: the new key takes the old key's place among its
            // siblings instead of being appended after them (M36: a renamed definition moved to the end of the file).
            String destination = String.valueOf(this.value);
            String parent = parentRoute(this.route);
            int position = parent.equals(parentRoute(destination)) ? keyIndex(document, parent, lastKey(this.route)) : -1;
            Section source = document.getSection(this.route);
            Section target = document.createSection(destination);
            copyInto(source, target);
            document.remove(this.route);
            if (position >= 0) placeKey(document, parent, lastKey(destination), position);
            yield true;
         }
      };
   }

   private static String parentRoute(String route) {
      int dot = route.lastIndexOf('.');
      return dot < 0 ? "" : route.substring(0, dot);
   }

   private static String lastKey(String route) {
      return route.substring(route.lastIndexOf('.') + 1);
   }

   private static Section parentSection(YamlDocument document, String parent) {
      return parent.isEmpty() ? document : document.getSection(parent);
   }

   /** Where a key sits among its siblings, or -1. */
   private static int keyIndex(YamlDocument document, String parent, String key) {
      Section section = parentSection(document, parent);
      if (section == null) {
         return -1;
      }

      int index = 0;
      for (Object candidate : section.getStoredValue().keySet()) {
         if (String.valueOf(candidate).equals(key)) {
            return index;
         }

         index++;
      }

      return -1;
   }

   /** Moves a key to a position among its siblings, keeping every other key in its order. */
   private static void placeKey(YamlDocument document, String parent, String key, int position) {
      Section section = parentSection(document, parent);
      if (section == null) {
         return;
      }

      Map<Object, Block<?>> stored = section.getStoredValue();
      Object found = null;
      for (Object candidate : stored.keySet()) {
         if (String.valueOf(candidate).equals(key)) {
            found = candidate;
            break;
         }
      }

      if (found == null) {
         return;
      }

      List<Object> order = new ArrayList<>(stored.keySet());
      order.remove(found);
      order.add(Math.min(position, order.size()), found);
      Map<Object, Block<?>> copy = new LinkedHashMap<>(stored);
      stored.clear();
      for (Object candidate : order) {
         stored.put(candidate, copy.get(candidate));
      }
   }

   /** Writes a map/section of fields into a freshly created section, copying nested values deeply. */
   private static void writeFields(Section target, Object fields) {
      if (fields instanceof Section section) {
         for (Object key : section.getKeys()) {
            writeField(target, String.valueOf(key), section.get(String.valueOf(key)));
         }
      } else if (fields instanceof Map<?, ?> map) {
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            writeField(target, String.valueOf(entry.getKey()), entry.getValue());
         }
      }
   }

   private static void writeField(Section target, String key, Object value) {
      if (value instanceof Section section) {
         copyInto(section, target.createSection(key));
      } else if (value instanceof Map<?, ?> map) {
         Section child = target.createSection(key);
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            writeField(child, String.valueOf(entry.getKey()), entry.getValue());
         }
      } else if (value instanceof List<?> list) {
         target.set(key, deepCopy(list));
      } else {
         target.set(key, value);
      }
   }

   private static void copyInto(Section source, Section target) {
      for (Object key : source.getKeys()) {
         String name = String.valueOf(key);
         Object value = source.get(name);
         if (source.isSection(name)) {
            copyInto(source.getSection(name), target.createSection(name));
         } else {
            target.set(name, deepCopy(value));
         }
      }
   }

   /** A detached copy of a value: lists and maps are rebuilt recursively so the copy shares nothing with the source. */
   static Object deepCopy(Object value) {
      if (value instanceof Section section) {
         Map<String, Object> map = new LinkedHashMap<>();
         for (Object key : section.getKeys()) {
            String name = String.valueOf(key);
            map.put(name, section.isSection(name) ? deepCopy(section.getSection(name)) : deepCopy(section.get(name)));
         }

         return map;
      }

      if (value instanceof Map<?, ?> map) {
         Map<String, Object> copy = new LinkedHashMap<>();
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            copy.put(String.valueOf(entry.getKey()), deepCopy(entry.getValue()));
         }

         return copy;
      }

      if (value instanceof List<?> list) {
         List<Object> copy = new ArrayList<>(list.size());
         for (Object item : list) {
            copy.add(deepCopy(item));
         }

         return copy;
      }

      return value;
   }
}
