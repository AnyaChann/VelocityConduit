package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.i18n.Text;
import java.util.List;
import java.util.Map;

/**
 * Safe size limits for a 'conditions' / 'proxy_conditions' value, shared by the two parsers (the authority at load
 * time), the editor operations that build a tree and the web editor (which reads the numbers from the server so it
 * never invents a second set).
 *
 * <p>The nesting depth is limited separately ({@link ConditionParser#MAX_DEPTH}); these limits bound the breadth, so a
 * tree cannot grow without limit by adding conditions or groups side by side.
 */
public final class ConditionLimits {
   /** Leaves and groups in one whole tree, at every level. This many are looked at in less than 0.1 ms. */
   public static final int MAX_NODES = 1_000;
   /** Values in one list-valued condition such as {@code server: [a, b, ...]}. */
   public static final int MAX_VALUES = 1_000;
   /** Characters in one text value of a condition (a server name, a permission, a regular expression...). */
   public static final int MAX_TEXT_LENGTH = 1_000;

   /** The walk never goes deeper than this, so a hostile document cannot exhaust the stack; the depth rule reports it. */
   private static final int WALK_DEPTH = 32;

   private ConditionLimits() {
   }

   /** The shape of the limits for the web editor. */
   public static Map<String, Object> asMap() {
      return Map.of("maxNodes", MAX_NODES, "maxValues", MAX_VALUES, "maxTextLength", MAX_TEXT_LENGTH);
   }

   /**
    * The first limit the raw value breaks, or null when it is within all of them. Only counts and lengths are looked
    * at here: whether each node is a valid condition stays the parser's job.
    */
   public static Text violation(Object raw) {
      int[] nodes = {0};
      return walk(raw, nodes, 0);
   }

   /** Whether a tree of {@code count} nodes may take {@code extra} more nodes. */
   public static boolean fits(int count, int extra) {
      return count + extra <= MAX_NODES;
   }

   private static Text walk(Object raw, int[] nodes, int depth) {
      List<?> entries = raw instanceof List<?> list ? list : raw instanceof Map<?, ?> ? List.of(raw) : List.of();
      for (Object entry : entries) {
         if (!(entry instanceof Map<?, ?> map) || map.size() != 1) {
            continue;
         }

         if (++nodes[0] > MAX_NODES) {
            return Text.of("diag.conditionLimits.tooManyConditions", "max", MAX_NODES);
         }

         Object value = map.values().iterator().next();
         String key = String.valueOf(map.keySet().iterator().next()).trim().toLowerCase(java.util.Locale.ROOT);
         if (key.equals("all") || key.equals("any") || key.equals("one") || key.equals("not")) {
            if (depth < WALK_DEPTH) {
               Text inner = walk(value, nodes, depth + 1);
               if (inner != null) {
                  return inner;
               }
            }

            continue;
         }

         Text leaf = leaf(key, value);
         if (leaf != null) {
            return leaf;
         }
      }

      return null;
   }

   private static Text leaf(String key, Object value) {
      if (value instanceof List<?> list) {
         if (list.size() > MAX_VALUES) {
            return Text.of("diag.conditionLimits.tooManyValues", "name", key, "max", MAX_VALUES);
         }

         for (Object item : list) {
            Text text = text(key, item);
            if (text != null) {
               return text;
            }
         }

         return null;
      }

      return text(key, value);
   }

   private static Text text(String key, Object value) {
      if (value != null && !(value instanceof Map) && !(value instanceof List) && String.valueOf(value).length() > MAX_TEXT_LENGTH) {
         return Text.of("diag.conditionLimits.valueTooLong", "name", key, "max", MAX_TEXT_LENGTH);
      }

      return null;
   }
}
