package com.bachcter.velocityconduit.editor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * M44b: what a draft changes in one definition, told the way a person did it. {@link DraftDiff} compares two lists place by
 * place, so one action taken out at the top is a change of every action below it; here it is one that is gone. A page marks
 * the rows that differ from the file with it, and puts the changes into words before they are saved.
 */
public final class DraftChanges {
   /** What is not there on one side. */
   public static final Object NOTHING = new Object();

   /** What is kept as one value: nobody reads a condition by its inner lines. */
   private static final Set<String> WHOLE = Set.of("conditions", "proxy_conditions", "if", "while", "until", "matching");

   /**
    * One change.
    *
    * @param path   the way to it from the definition: the names of fields, and the places in lists counted from 0 as they are now
    *               (for what is gone, as they were)
    * @param before the value in the file, {@link #NOTHING} for what is new
    * @param after  the value in the draft, {@link #NOTHING} for what is gone
    * @param moved  whether only the order of a list is another
    */
   public record Change(List<Object> path, Object before, Object after, boolean moved) {
      public Change {
         path = List.copyOf(path);
      }

      public boolean added() {
         return this.before == NOTHING;
      }

      public boolean removed() {
         return this.after == NOTHING;
      }
   }

   private DraftChanges() {
   }

   /** The changes from one tree to the other; either may be null for a definition that is not there. */
   static List<Change> between(Object before, Object after) {
      List<Change> out = new ArrayList<>();
      compare(before == null ? NOTHING : EditOp.deepCopy(before), after == null ? NOTHING : EditOp.deepCopy(after), List.of(), out);
      return out;
   }

   private static void compare(Object before, Object after, List<Object> path, List<Change> out) {
      if (same(before, after)) {
         return;
      }

      boolean whole = !path.isEmpty() && path.get(path.size() - 1) instanceof String key && WHOLE.contains(key);
      if (!whole && before instanceof Map<?, ?> was && after instanceof Map<?, ?> now) {
         Set<Object> keys = new LinkedHashSet<>(was.keySet());
         keys.addAll(now.keySet());
         for (Object key : keys) {
            compare(was.containsKey(key) ? was.get(key) : NOTHING, now.containsKey(key) ? now.get(key) : NOTHING, with(path, String.valueOf(key)), out);
         }
      } else if (!whole && before instanceof List<?> was && after instanceof List<?> now && (hasMaps(was) || hasMaps(now))) {
         lists(was, now, path, out);
      } else {
         out.add(new Change(path, before, after, false));
      }
   }

   /** What is the same at both ends of the lists is left out; what is between is changed, and the rest of it new or gone. */
   private static void lists(List<?> was, List<?> now, List<Object> path, List<Change> out) {
      int start = 0;
      while (start < was.size() && start < now.size() && same(was.get(start), now.get(start))) {
         start++;
      }

      int end = 0;
      while (end < was.size() - start && end < now.size() - start && same(was.get(was.size() - 1 - end), now.get(now.size() - 1 - end))) {
         end++;
      }

      List<?> left = was.subList(start, was.size() - end);
      List<?> right = now.subList(start, now.size() - end);
      if (left.size() == right.size() && left.size() > 1 && sameInAnotherOrder(left, right)) {
         out.add(new Change(path, was, now, true));
         return;
      }

      // where one list is longer, what it has more is what finds no likeness in the other
      int both = Math.min(left.size(), right.size());
      int more = Math.abs(left.size() - right.size());
      List<?> longer = left.size() > right.size() ? left : right;
      List<?> shorter = left.size() > right.size() ? right : left;
      int gap = both;
      for (int at = 0; more > 0 && at < both; at++) {
         if (!alike(longer.get(at), shorter.get(at))) {
            gap = at;
            break;
         }
      }

      for (int at = 0; at < gap; at++) {
         compare(left.get(at), right.get(at), with(path, start + at), out);
      }
      for (int at = gap; at < gap + more; at++) {
         boolean gone = longer == left;
         out.add(new Change(with(path, start + at), gone ? left.get(at) : NOTHING, gone ? NOTHING : right.get(at), false));
      }
      for (int at = gap; at < both; at++) {
         int was_ = longer == left ? at + more : at;
         int now_ = longer == left ? at : at + more;
         compare(left.get(was_), right.get(now_), with(path, start + now_), out);
      }
   }

   /** Whether an entry of a list is likely the same one, changed: two actions of one type, two items of one slot. */
   private static boolean alike(Object one, Object other) {
      if (!(one instanceof Map<?, ?> a) || !(other instanceof Map<?, ?> b)) {
         return same(one, other);
      }

      if (!same(type(a), type(b)) || !same(a.get("slot"), b.get("slot"))) {
         return false;
      }

      return a.isEmpty() || a.keySet().stream().anyMatch(key -> !key.equals("type") && same(a.get(key), b.get(key))) || a.size() <= 2;
   }

   private static Object type(Map<?, ?> entry) {
      return entry.containsKey("delay") ? "delay" : entry.get("type");
   }

   private static boolean sameInAnotherOrder(List<?> left, List<?> right) {
      List<Object> rest = new ArrayList<>(right);
      for (Object one : left) {
         int found = -1;
         for (int at = 0; at < rest.size() && found < 0; at++) {
            found = same(one, rest.get(at)) ? at : -1;
         }
         if (found < 0) {
            return false;
         }
         rest.remove(found);
      }

      return true;
   }

   private static boolean hasMaps(List<?> list) {
      return list.stream().anyMatch(Map.class::isInstance);
   }

   private static boolean same(Object one, Object other) {
      return Objects.equals(one, other) || one != NOTHING && other != NOTHING && one != null && other != null && String.valueOf(one).equals(String.valueOf(other));
   }

   private static List<Object> with(List<Object> path, Object step) {
      List<Object> out = new ArrayList<>(path);
      out.add(step);
      return out;
   }

   /** Whether something at this place, or inside it, is not as in the file. The definition itself being new marks nothing in it. */
   public static boolean touches(List<Change> changes, List<?> place) {
      for (Change change : changes) {
         List<Object> path = change.path();
         if (!place.isEmpty() && path.size() >= place.size() && path.subList(0, place.size()).equals(place)) {
            return true;
         }
      }

      return false;
   }
}
