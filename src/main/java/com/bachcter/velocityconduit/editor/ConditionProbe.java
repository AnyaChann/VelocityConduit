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
import java.util.List;
import java.util.Map;

/**
 * Tests a condition tree against real facts with the runtime parsers, so "would this run for that player now?" gets
 * the same answer the trigger would. It reads nothing from disk and changes nothing.
 *
 * <p>Besides the overall answer it reports one result per row: the top-level conditions, or the children of a single
 * top-level {@code any}, which is how the editor lists them.
 */
public final class ConditionProbe {
   private ConditionProbe() {
   }

   /** The answer: whether the whole tree passes, one result per listed row, or why it could not be tested. */
   public record Result(boolean pass, List<Boolean> rows, com.bachcter.velocityconduit.i18n.Text errorText) {
      public Result {
         rows = rows == null ? List.of() : List.copyOf(rows);
      }

      /** Why the tree could not be tested, in English; null when it was tested. */
      public String error() {
         return this.errorText == null ? null : this.errorText.english();
      }

      static Result failed(com.bachcter.velocityconduit.i18n.Text error) {
         return new Result(false, List.of(), error);
      }
   }

   /** Player conditions against one player's facts. */
   public static Result player(ConditionRegistry registry, Object tree, ConditionContext context) {
      Problems problems = new Problems();
      Condition whole = ConditionParser.parse(tree, "conditions", problems, registry);
      if (problems.hasErrors() || whole == null) {
         return Result.failed(firstError(problems));
      }

      List<Boolean> rows = new ArrayList<>();
      for (Object row : rows(tree)) {
         Problems rowProblems = new Problems();
         Condition one = ConditionParser.parse(List.of(row), "conditions", rowProblems, registry);
         rows.add(one != null && !rowProblems.hasErrors() && one.test(context));
      }

      return new Result(whole.test(context), rows, null);
   }

   /** Proxy conditions against the current online player count. */
   public static Result proxy(ConditionRegistry registry, Object tree, int onlinePlayers) {
      Problems problems = new Problems();
      ProxyCondition whole = ProxyConditionParser.parse(tree, "proxy_conditions", problems, registry);
      if (problems.hasErrors() || whole == null) {
         return Result.failed(firstError(problems));
      }

      ProxyConditionContext context = new ProxyConditionContext(onlinePlayers);
      List<Boolean> rows = new ArrayList<>();
      for (Object row : rows(tree)) {
         Problems rowProblems = new Problems();
         ProxyCondition one = ProxyConditionParser.parse(List.of(row), "proxy_conditions", rowProblems, registry);
         rows.add(one != null && !rowProblems.hasErrors() && one.test(context));
      }

      return new Result(whole.test(context), rows, null);
   }

   /** The rows the editor shows: a single top-level 'any' lists its children, otherwise the top-level entries. */
   static List<?> rows(Object tree) {
      if (!(tree instanceof List<?> list)) {
         return List.of();
      }

      if (list.size() == 1 && list.get(0) instanceof Map<?, ?> only && only.size() == 1
         && "any".equals(String.valueOf(only.keySet().iterator().next())) && only.values().iterator().next() instanceof List<?> children) {
         return children;
      }

      return list;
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
