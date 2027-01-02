package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.ProxyCondition;
import com.bachcter.velocityconduit.triggers.ProxyConditionContext;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.List;

/**
 * M9-F2 S1: evaluates a trigger's condition tree against a {@link DryRunContext} <b>without ever touching the
 * proxy</b>. It reuses the editor's own {@link ConditionTree} model (the same model M8d builds and the parser
 * validates), so the dry run understands exactly the conditions the editor can describe.
 *
 * <p>Unlike the runtime {@code Condition}, this evaluator is three-valued. A condition whose value is known is
 * {@link FlowPreview.Result#PASS} or {@link FlowPreview.Result#FAIL}. A condition that depends on a fact the admin did
 * not supply is {@link FlowPreview.Result#UNKNOWN}; a condition whose shape the dry run cannot model is
 * {@link FlowPreview.Result#NOT_SIMULATED}. It never guesses.
 *
 * <p>The group logic mirrors {@code ConditionParser}: {@code all}/{@code any}/{@code xor}/{@code not} over the children, with
 * {@code not} negating the AND of its children. A known {@code FAIL} inside an {@code all} still decides it (false AND
 * unknown is false); otherwise a {@code NOT_SIMULATED} child dominates an {@code UNKNOWN} one.
 */
public final class DryRunConditions {
   private DryRunConditions() {
   }

   /**
    * Evaluates the raw value of a {@code conditions} (or {@code proxy_conditions}) field.
    *
    * @param raw     the field value; null means the trigger has no conditions and always passes
    * @param context the hypothetical facts
    * @return an aggregate result; {@code NOT_SIMULATED} when the field shape is not one the editor can describe
    */
   public static FlowPreview.Result evaluate(Object raw, DryRunContext context) {
      return evaluate(raw, context, ConditionRegistry.builtIn());
   }

   /** Like {@link #evaluate(Object, DryRunContext)} with the plugin's own condition registry. */
   public static FlowPreview.Result evaluate(Object raw, DryRunContext context, ConditionRegistry registry) {
      if (raw == null) {
         return FlowPreview.Result.PASS;
      }

      return evaluate(ConditionTree.fromList(raw), context, registry);
   }

   /** Evaluates a flat, implicit-AND list of condition nodes. */
   public static FlowPreview.Result evaluate(List<ConditionTree> nodes, DryRunContext context) {
      return evaluate(nodes, context, ConditionRegistry.builtIn());
   }

   /** Like {@link #evaluate(List, DryRunContext)} with the plugin's own condition registry. */
   public static FlowPreview.Result evaluate(List<ConditionTree> nodes, DryRunContext context, ConditionRegistry registry) {
      if (nodes == null) {
         return FlowPreview.Result.NOT_SIMULATED;
      }

      List<FlowPreview.Result> parts = new ArrayList<>(nodes.size());
      for (ConditionTree node : nodes) {
         parts.add(evaluateNode(node, context, registry));
      }

      return and(parts);
   }

   /** Evaluates one condition node (a leaf or an {@code all}/{@code any}/{@code xor}/{@code not} group). */
   static FlowPreview.Result evaluateNode(ConditionTree node, DryRunContext context) {
      return evaluateNode(node, context, ConditionRegistry.builtIn());
   }

   static FlowPreview.Result evaluateNode(ConditionTree node, DryRunContext context, ConditionRegistry registry) {
      if (node instanceof ConditionTree.Group group) {
         List<FlowPreview.Result> parts = new ArrayList<>(group.children().size());
         for (ConditionTree child : group.children()) {
            parts.add(evaluateNode(child, context, registry));
         }

         return switch (ConditionRegistry.operatorOf(group.op())) {
            case "all" -> and(parts);
            case "any" -> or(parts);
            case "xor" -> xor(parts);
            case "not" -> not(and(parts));
            default -> FlowPreview.Result.NOT_SIMULATED;
         };
      }

      ConditionTree.Leaf leaf = (ConditionTree.Leaf)node;
      return evaluateLeaf(leaf.type(), leaf.value(), context, registry);
   }

   /**
    * One leaf, with the same runtime check the trigger uses (the leaf's handler in the registry): a value the check
    * rejects is NOT_SIMULATED, a fact the context lacks is UNKNOWN, otherwise PASS or FAIL. No leaf logic lives here.
    */
   private static FlowPreview.Result evaluateLeaf(String type, Object value, DryRunContext context, ConditionRegistry registry) {
      Boolean supposed = context.supposed().get(key(type, value));
      if (supposed != null) {
         return supposed ? FlowPreview.Result.PASS : FlowPreview.Result.FAIL;
      }

      ConditionRegistry.Leaf player = registry.find(ConditionRegistry.Scope.PLAYER, type);
      ConditionRegistry.Leaf proxy = registry.find(ConditionRegistry.Scope.PROXY, type);
      Problems ignored = new Problems();
      if (player != null && player.player() != null) {
         Condition check = player.player().parse(value, "dry run", ignored);
         if (check == null || ignored.hasErrors()) {
            return FlowPreview.Result.NOT_SIMULATED;
         }

         if (!context.knows(player.fact())) {
            return FlowPreview.Result.UNKNOWN;
         }

         return check.test(context.asConditionContext()) ? FlowPreview.Result.PASS : FlowPreview.Result.FAIL;
      }

      if (proxy != null && proxy.proxy() != null) {
         ProxyCondition check = proxy.proxy().parse(value, "dry run", ignored);
         if (check == null || ignored.hasErrors()) {
            return FlowPreview.Result.NOT_SIMULATED;
         }

         if (!context.knows(proxy.fact())) {
            return FlowPreview.Result.UNKNOWN;
         }

         return check.test(new ProxyConditionContext(context.onlinePlayers())) ? FlowPreview.Result.PASS : FlowPreview.Result.FAIL;
      }

      return FlowPreview.Result.NOT_SIMULATED;
   }

   /**
    * M44d: a single condition a dry run asks about.
    *
    * @param key       what names it in {@link DryRunContext#supposed}
    * @param condition the condition as it is written, in a list of its own
    * @param holds     the answer that was supposed, null as long as there is none
    */
   public record Ask(String key, Object condition, Boolean holds) {
   }

   /** M44d: names a single condition by what it says: two that say the same have the same answer. */
   public static String key(String type, Object value) {
      return type + ": " + value;
   }

   /** M44d: the conditions in the tree whose answer is not known or was supposed, each one once, in their order. */
   public static List<Ask> asks(Object raw, DryRunContext context) {
      List<ConditionTree> nodes = raw == null ? null : ConditionTree.fromList(raw);
      java.util.Map<String, Ask> found = new java.util.LinkedHashMap<>();
      if (nodes != null) {
         nodes.forEach(node -> collectAsks(node, context, found));
      }
      return List.copyOf(found.values());
   }

   private static void collectAsks(ConditionTree node, DryRunContext context, java.util.Map<String, Ask> found) {
      if (node instanceof ConditionTree.Group group) {
         group.children().forEach(child -> collectAsks(child, context, found));
         return;
      }

      ConditionTree.Leaf leaf = (ConditionTree.Leaf)node;
      String key = key(leaf.type(), leaf.value());
      Boolean holds = context.supposed().get(key);
      FlowPreview.Result result = evaluateNode(leaf, context);
      if (holds != null || result == FlowPreview.Result.UNKNOWN || result == FlowPreview.Result.NOT_SIMULATED) {
         found.putIfAbsent(key, new Ask(key, ConditionTree.toList(List.of(leaf)), holds));
      }
   }

   /**
    * M31: the facts the tree reads that the context does not supply, in the order of {@link ConditionRegistry.Fact}:
    * why a result is UNKNOWN, so the dry run can say what to fill in (or that it cannot be assumed at all).
    */
   public static java.util.Set<ConditionRegistry.Fact> missingFacts(Object raw, DryRunContext context) {
      java.util.Set<ConditionRegistry.Fact> missing = java.util.EnumSet.noneOf(ConditionRegistry.Fact.class);
      List<ConditionTree> nodes = raw == null ? null : ConditionTree.fromList(raw);
      if (nodes != null) {
         for (ConditionTree node : nodes) {
            collectMissing(node, context, ConditionRegistry.builtIn(), missing);
         }
      }
      missing.remove(ConditionRegistry.Fact.NONE);
      return missing;
   }

   private static void collectMissing(ConditionTree node, DryRunContext context, ConditionRegistry registry, java.util.Set<ConditionRegistry.Fact> missing) {
      if (node instanceof ConditionTree.Group group) {
         for (ConditionTree child : group.children()) {
            collectMissing(child, context, registry, missing);
         }
         return;
      }

      ConditionTree.Leaf leaf = (ConditionTree.Leaf)node;
      ConditionRegistry.Leaf found = registry.find(ConditionRegistry.Scope.PLAYER, leaf.type());
      if (found == null || found.player() == null) {
         found = registry.find(ConditionRegistry.Scope.PROXY, leaf.type());
      }
      if (found != null && !context.knows(found.fact()) && !context.supposed().containsKey(key(leaf.type(), leaf.value()))) {
         missing.add(found.fact());
      }
   }

   // ---- group combination ------------------------------------------------------------------------------

   static FlowPreview.Result and(List<FlowPreview.Result> parts) {
      boolean unknown = false;
      boolean notSimulated = false;
      for (FlowPreview.Result part : parts) {
         if (part == FlowPreview.Result.FAIL) {
            return FlowPreview.Result.FAIL;
         }

         if (part == FlowPreview.Result.NOT_SIMULATED) {
            notSimulated = true;
         } else if (part == FlowPreview.Result.UNKNOWN) {
            unknown = true;
         }
      }

      if (notSimulated) {
         return FlowPreview.Result.NOT_SIMULATED;
      }

      return unknown ? FlowPreview.Result.UNKNOWN : FlowPreview.Result.PASS;
   }

   static FlowPreview.Result or(List<FlowPreview.Result> parts) {
      boolean unknown = false;
      boolean notSimulated = false;
      for (FlowPreview.Result part : parts) {
         if (part == FlowPreview.Result.PASS) {
            return FlowPreview.Result.PASS;
         }

         if (part == FlowPreview.Result.NOT_SIMULATED) {
            notSimulated = true;
         } else if (part == FlowPreview.Result.UNKNOWN) {
            unknown = true;
         }
      }

      if (notSimulated) {
         return FlowPreview.Result.NOT_SIMULATED;
      }

      return unknown ? FlowPreview.Result.UNKNOWN : FlowPreview.Result.FAIL;
   }

   /** Exactly one: a second one that holds settles it, whatever the others would say. */
   static FlowPreview.Result xor(List<FlowPreview.Result> parts) {
      if (parts.stream().filter(part -> part == FlowPreview.Result.PASS).count() > 1) {
         return FlowPreview.Result.FAIL;
      }

      if (parts.contains(FlowPreview.Result.NOT_SIMULATED)) {
         return FlowPreview.Result.NOT_SIMULATED;
      }

      return parts.contains(FlowPreview.Result.UNKNOWN) ? FlowPreview.Result.UNKNOWN : or(parts);
   }

   static FlowPreview.Result not(FlowPreview.Result result) {
      return switch (result) {
         case PASS -> FlowPreview.Result.FAIL;
         case FAIL -> FlowPreview.Result.PASS;
         case UNKNOWN, NOT_SIMULATED -> result;
      };
   }

   // ---- value helpers (mirroring ConditionParser / ProxyConditionParser) --------------------------------

   /** One text or a list of texts; null when the value is not a set of names. */
}
