package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.ProxyCondition;
import com.bachcter.velocityconduit.triggers.ProxyConditionContext;
import com.bachcter.velocityconduit.triggers.ProxyConditionParser;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Tests a condition tree against real facts with the runtime parsers, so "would this run for that player now?" gets
 * the same answer the trigger would. It reads nothing from disk and changes nothing.
 *
 * <p>Besides the overall answer it reports one result per row: the top-level conditions, or the children of a single
 * top-level {@code any}, which is how the editor lists them. And one per condition and group at any depth, by its place
 * ({@code "1-0"}: the first in the second row), which lights the wires of the editor's circuit.
 */
public final class ConditionProbe {
   private ConditionProbe() {
   }

   /** The answer: whether the whole tree passes, one result per listed row, one per place at any depth, or why it could not be tested. */
   public record Result(boolean pass, List<Boolean> rows, Map<String, Boolean> held, com.bachcter.velocityconduit.i18n.Text errorText) {
      public Result {
         rows = rows == null ? List.of() : List.copyOf(rows);
         held = held == null ? Map.of() : Map.copyOf(held);
      }

      /** Why the tree could not be tested, in English; null when it was tested. */
      public String error() {
         return this.errorText == null ? null : this.errorText.english();
      }

      static Result failed(com.bachcter.velocityconduit.i18n.Text error) {
         return new Result(false, List.of(), Map.of(), error);
      }
   }

   /** Player conditions against one player's facts. */
   public static Result player(ConditionRegistry registry, Object tree, ConditionContext context) {
      Problems problems = new Problems();
      Condition whole = ConditionParser.parse(tree, "conditions", problems, registry);
      if (problems.hasErrors() || whole == null) {
         return Result.failed(firstError(problems));
      }

      return tried(tree, whole.test(context), node -> {
         Problems rowProblems = new Problems();
         Condition one = ConditionParser.parse(List.of(node), "conditions", rowProblems, registry);
         return one != null && !rowProblems.hasErrors() && one.test(context);
      });
   }

   /** Proxy conditions against the current online player count. */
   public static Result proxy(ConditionRegistry registry, Object tree, int onlinePlayers) {
      Problems problems = new Problems();
      ProxyCondition whole = ProxyConditionParser.parse(tree, "proxy_conditions", problems, registry);
      if (problems.hasErrors() || whole == null) {
         return Result.failed(firstError(problems));
      }

      ProxyConditionContext context = new ProxyConditionContext(onlinePlayers);
      return tried(tree, whole.test(context), node -> {
         Problems rowProblems = new Problems();
         ProxyCondition one = ProxyConditionParser.parse(List.of(node), "proxy_conditions", rowProblems, registry);
         return one != null && !rowProblems.hasErrors() && one.test(context);
      });
   }

   private static Result tried(Object tree, boolean pass, Predicate<Object> holds) {
      Map<String, Boolean> held = new LinkedHashMap<>();
      List<?> rows = rows(tree);
      look(rows, "", holds, held);
      List<Boolean> found = new ArrayList<>();
      for (int index = 0; index < rows.size(); index++) {
         found.add(held.get(String.valueOf(index)));
      }

      return new Result(pass, found, held, null);
   }

   /** Every condition on its own, and every group; the parser has refused what is nested too deep before. */
   private static void look(List<?> list, String above, Predicate<Object> holds, Map<String, Boolean> held) {
      for (int index = 0; index < list.size(); index++) {
         Object node = list.get(index);
         held.put(above + index, holds.test(node));
         if (node instanceof Map<?, ?> map && map.size() == 1 && map.values().iterator().next() instanceof List<?> inner
            && inner.stream().allMatch(one -> one instanceof Map<?, ?>)) {
            look(inner, above + index + "-", holds, held);
         }
      }
   }

   /**
    * The rows the editor shows: where the whole list is one group with a gate of its own (any, xor, or one that is turned round) its children,
    * otherwise the top-level entries. The page reads them the same way (rootLevel, trigger-settings.js).
    */
   static List<?> rows(Object tree) {
      if (!(tree instanceof List<?> list)) {
         return List.of();
      }

      if (list.size() != 1) {
         return list;
      }

      String kind = kind(list.get(0));
      List<?> inside = inside(list.get(0));
      if (kind.equals("not") && inside.size() == 1 && List.of("all", "any", "xor").contains(kind(inside.get(0)))) {
         inside = inside(inside.get(0));
      }

      return kind.equals("any") && !inside.isEmpty() || List.of("xor", "not").contains(kind) && inside.size() > 1 ? inside : list;
   }

   private static String kind(Object node) {
      return node instanceof Map<?, ?> map && map.size() == 1 ? ConditionRegistry.operatorOf(String.valueOf(map.keySet().iterator().next())) : "";
   }

   private static List<?> inside(Object node) {
      return node instanceof Map<?, ?> map && map.size() == 1 && map.values().iterator().next() instanceof List<?> list ? list : List.of();
   }

   private static com.bachcter.velocityconduit.i18n.Text firstError(Problems problems) {
      for (Problems.Entry entry : problems.entries()) {
         if (entry.level() == Problems.Level.ERROR) {
            return entry.text() == null ? com.bachcter.velocityconduit.i18n.Text.raw(entry.message()) : entry.text();
         }
      }

      return com.bachcter.velocityconduit.i18n.Text.of("diag.conditionProbe.untestable");
   }
}
