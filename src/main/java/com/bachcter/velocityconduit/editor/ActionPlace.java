package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.i18n.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M43d: where a list of actions stands: a slot of a definition, or a list inside one of its actions. It is written the way
 * a message names a field, counted from 1: {@code actions.2.branches.1.actions}.
 *
 * @param slot the YAML key of the slot, or null for the usual one
 * @param way  from the slot's list down to the list meant; empty for the slot itself
 */
public record ActionPlace(String slot, List<Turn> way) {
   private static final Pattern PLACE = Pattern.compile("([^.]*)((?:\\.\\d{1,9}\\.(?:(?:branches|items|parts)\\.\\d{1,9}\\.)?[a-z_-]+)*)");
   private static final Pattern TURN = Pattern.compile("\\.(\\d+)\\.(?:(branches|items|parts)\\.(\\d+)\\.)?([a-z_-]+)");
   /** Between the route of a slot and the way inside; no name of a definition can hold it. */
   private static final char INSIDE = '\u001f';

   /**
    * Into the action at {@code index}, there into {@code branch} of the field {@code group} (-1 and null for none), and to the
    * list {@code key}; counted from 0.
    *
    * @param group {@code branches}, or {@code items} of a menu, or {@code parts} of a dialog
    */
   public record Turn(int index, String group, int branch, String key) {
      /** How a message names it below the action, counted from 1: {@code branches.1.actions}. */
      String path() {
         return this.branch < 0 ? this.key : this.group + "." + (this.branch + 1) + "." + this.key;
      }
   }

   public ActionPlace {
      way = List.copyOf(way);
   }

   public static ActionPlace of(String text) {
      if (text == null || text.isBlank()) {
         return new ActionPlace(null, List.of());
      }

      Matcher whole = PLACE.matcher(text.trim());
      if (!whole.matches()) {
         throw gone();
      }

      return new ActionPlace(whole.group(1), turns(whole.group(2)));
   }

   private static List<Turn> turns(String text) {
      List<Turn> way = new ArrayList<>();
      Matcher turn = TURN.matcher(text);
      while (turn.find()) {
         way.add(new Turn(Integer.parseInt(turn.group(1)) - 1, turn.group(2), turn.group(2) == null ? -1 : Integer.parseInt(turn.group(3)) - 1, turn.group(4)));
      }
      return way;
   }

   public boolean isInside() {
      return !this.way.isEmpty();
   }

   /** The route {@link ActionLists} works on: that of the slot, with the way inside. */
   String on(String slotRoute) {
      StringBuilder route = new StringBuilder(slotRoute);
      if (this.isInside()) {
         route.append(INSIDE);
         for (Turn turn : this.way) {
            route.append('.').append(turn.index() + 1).append('.').append(turn.path());
         }
      }
      return route.toString();
   }

   static String slotRoute(String route) {
      int inside = route.indexOf(INSIDE);
      return inside < 0 ? route : route.substring(0, inside);
   }

   static List<Turn> way(String route) {
      int inside = route.indexOf(INSIDE);
      return inside < 0 ? List.of() : turns(route.substring(inside + 1));
   }

   /** What may stand in the list, once it is certain that there is one: below a {@code for_each} there is a player, also where a trigger has none. */
   ActionTypeRegistry.Scope scope(ActionTypeRegistry registry, ActionTypeRegistry.Scope around, List<Map<String, Object>> outer) {
      ActionTypeRegistry.Scope scope = around;
      List<Map<String, Object>> list = outer;
      for (Turn turn : this.way) {
         String type = ActionLists.typeOf(entry(list, turn));
         requireList(registry, type, turn);
         if (scope == ActionTypeRegistry.Scope.PROXY_TRIGGER && type.equals("for_each")) {
            scope = ActionTypeRegistry.Scope.TRIGGER;
         }
         list = into(list, turn);
      }
      return scope;
   }

   /** The list one turn further down; an absent one reads as empty. */
   static List<Map<String, Object>> into(List<Map<String, Object>> list, Turn turn) {
      return ActionLists.listOf(holder(list, turn).get(turn.key()));
   }

   /** Puts {@code inner} there; a list the action can do without goes away with its last entry. */
   static void put(List<Map<String, Object>> list, Turn turn, List<Map<String, Object>> inner) {
      Map<String, Object> holder = holder(list, turn);
      if (inner.isEmpty() && !turn.key().equals("actions")) {
         holder.remove(turn.key());
      } else {
         holder.put(turn.key(), inner);
      }
   }

   private static Map<String, Object> holder(List<Map<String, Object>> list, Turn turn) {
      Map<String, Object> entry = entry(list, turn);
      if (turn.branch() < 0) {
         return entry;
      }

      List<Map<String, Object>> branches = ActionLists.listOf(entry.get(turn.group()));
      if (turn.branch() >= branches.size()) {
         throw gone();
      }
      entry.put(turn.group(), branches);
      return branches.get(turn.branch());
   }

   private static Map<String, Object> entry(List<Map<String, Object>> list, Turn turn) {
      if (turn.index() < 0 || turn.index() >= list.size()) {
         throw gone();
      }
      return list.get(turn.index());
   }

   private static void requireList(ActionTypeRegistry registry, String type, Turn turn) {
      boolean there = turn.branch() >= 0
         ? turn.key().equals("actions") && ActionSchema.holds(registry, type, turn.group(), turn.group().equals("branches") ? FieldKind.BRANCHES : FieldKind.PIECES)
         : ActionSchema.holds(registry, type, turn.key(), FieldKind.ACTIONS);
      if (!there) {
         throw gone();
      }
   }

   static EditorBrowser.EditorOperationException gone() {
      return new EditorBrowser.EditorOperationException(Text.of("diag.actionLists.listGone"));
   }
}
