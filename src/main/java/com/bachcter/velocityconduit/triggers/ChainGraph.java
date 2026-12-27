package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Who calls whom: the graph of 'then' / 'run_trigger' between triggers. Pure and immutable.
 *
 * <p>Only calls that can really happen are edges: the caller and the called trigger both exist (the caller is in the
 * list, so it is enabled and valid) and the called one listens to 'chain'. A call to anything else stops the chain
 * at run time and is reported as a warning at load time; it never forms a loop or adds depth.
 *
 * <p>Loops are allowed (a trigger may come back to an earlier one). Triggers that call each other in a cycle form a
 * strongly connected group, and a whole group counts as <b>one level</b> of depth, however many triggers it has and
 * however often the loop turns.
 */
final class ChainGraph {
   static final ChainGraph EMPTY = new ChainGraph(List.of());

   /** lower-case trigger name -> group number */
   private final Map<String, Integer> groupOf = new HashMap<>();
   /** group number -> names of its triggers, as written in the config */
   private final List<List<String>> members = new ArrayList<>();
   private final Set<Integer> loops = new HashSet<>();
   /** group number -> the groups it calls (not itself) */
   private final List<Set<Integer>> next = new ArrayList<>();
   private final int[] depth;
   /** group number -> the called group that makes its chain longest, or -1 */
   private final int[] deepest;

   private final Map<String, Set<String>> called = new LinkedHashMap<>();
   private final Map<String, Trigger> byName = new LinkedHashMap<>();
   private int counter;
   private final Map<String, Integer> index = new HashMap<>();
   private final Map<String, Integer> low = new HashMap<>();
   private final Deque<String> stack = new ArrayDeque<>();
   private final Set<String> onStack = new HashSet<>();

   ChainGraph(Collection<Trigger> triggers) {
      for (Trigger trigger : triggers) {
         this.byName.put(key(trigger.name()), trigger);
      }

      for (Trigger trigger : this.byName.values()) {
         Set<String> targets = new LinkedHashSet<>();

         for (RunTriggerAction call : calls(trigger)) {
            Trigger callee = this.byName.get(key(call.target()));
            if (callee != null && callee.listensToChain()) {
               targets.add(key(callee.name()));
            }
         }

         this.called.put(key(trigger.name()), targets);
      }

      for (String name : this.called.keySet()) {
         if (!this.index.containsKey(name)) {
            this.connect(name);
         }
      }

      for (int group = 0; group < this.members.size(); group++) {
         this.next.add(new LinkedHashSet<>());
      }

      for (Map.Entry<String, Set<String>> entry : this.called.entrySet()) {
         int from = this.groupOf.get(entry.getKey());

         for (String target : entry.getValue()) {
            int to = this.groupOf.get(target);
            if (to != from) {
               this.next.get(from).add(to);
            }
         }
      }

      // Tarjan finishes a group only after every group it calls, so a called group always has the smaller number.
      this.depth = new int[this.members.size()];
      this.deepest = new int[this.members.size()];
      for (int group = 0; group < this.depth.length; group++) {
         int best = 0;
         int bestGroup = -1;

         for (int callee : this.next.get(group)) {
            if (this.depth[callee] > best) {
               best = this.depth[callee];
               bestGroup = callee;
            }
         }

         this.depth[group] = best + 1;
         this.deepest[group] = bestGroup;
      }
   }

   /** A trigger on the way down, with the calls of it that are still to be followed. */
   private record Visit(String name, Iterator<String> calls) {
   }

   /** Tarjan's strongly connected components, with its own way back: thousands of triggers may call one another in a row. */
   private void connect(String first) {
      Deque<Visit> way = new ArrayDeque<>();
      way.push(this.enter(first));

      while (!way.isEmpty()) {
         Visit at = way.peek();
         if (at.calls().hasNext()) {
            String target = at.calls().next();
            if (!this.index.containsKey(target)) {
               way.push(this.enter(target));
            } else if (this.onStack.contains(target)) {
               this.low.merge(at.name(), this.index.get(target), Math::min);
            }
            continue;
         }

         way.pop();
         if (this.low.get(at.name()).equals(this.index.get(at.name()))) {
            this.close(at.name());
         }

         if (!way.isEmpty()) {
            this.low.merge(way.peek().name(), this.low.get(at.name()), Math::min);
         }
      }
   }

   private Visit enter(String name) {
      this.index.put(name, this.counter);
      this.low.put(name, this.counter);
      this.counter++;
      this.stack.push(name);
      this.onStack.add(name);
      return new Visit(name, this.called.get(name).iterator());
   }

   /** Everything on the stack down to the trigger calls it and is called by it: one group. */
   private void close(String name) {
      int id = this.members.size();
      List<String> group = new ArrayList<>();
      String member;

      do {
         member = this.stack.pop();
         this.onStack.remove(member);
         this.groupOf.put(member, id);
         group.add(this.byName.get(member).name());
      } while (!member.equals(name));

      Collections.reverse(group);
      this.members.add(Collections.unmodifiableList(group));
      if (group.size() > 1 || this.called.get(name).contains(name)) {
         this.loops.add(id);
      }
   }

   /** Every run_trigger step of the trigger (a 'then' entry is one too), in order. */
   static List<RunTriggerAction> calls(Trigger trigger) {
      List<RunTriggerAction> result = new ArrayList<>();
      if (trigger.actions() != null) {
         for (ActionSequence.Step step : trigger.actions().steps()) {
            if (step.action() instanceof RunTriggerAction call) {
               result.add(call);
            } else if (step.action() instanceof com.bachcter.velocityconduit.actions.RunRandomAction random) {
               // M17F.3: every target it may draw is a possible call
               result.addAll(random.choices());
            }
         }
      }

      return result;
   }

   static String key(String name) {
      return name.toLowerCase(Locale.ROOT);
   }

   /** The group of the trigger, or -1 when the name is not in the graph. */
   int group(String name) {
      return this.groupOf.getOrDefault(key(name), -1);
   }

   /** Whether the trigger is part of a loop (it can reach itself again). */
   boolean inLoop(String name) {
      return this.loops.contains(this.group(name));
   }

   /** How many levels a chain that starts at this trigger has at most; a loop counts as one level. At least 1. */
   int depth(String name) {
      int group = this.group(name);
      return group < 0 ? 1 : this.depth[group];
   }

   /**
    * The levels of the longest chain starting at the trigger, one label per level: the trigger name, or
    * "loop(a, b)" for a group of triggers that call each other (a large one by its first few).
    */
   List<String> longestPath(String name) {
      List<String> labels = new ArrayList<>();
      int group = this.group(name);

      while (group >= 0) {
         List<String> names = this.members.get(group);
         labels.add(!this.loops.contains(group) ? names.get(0)
            : "loop(" + String.join(", ", names.subList(0, Math.min(names.size(), 8))) + (names.size() > 8 ? ", ..." : "") + ")");
         group = this.deepest[group];
      }

      return labels;
   }

   /** Levels used by a path of trigger names (as walked at run time): consecutive triggers of one loop count once. */
   int depthOf(List<String> path) {
      int levels = 0;
      int previous = -2;

      for (String name : path) {
         int group = this.group(name);
         if (group < 0 || group != previous) {
            levels++;
         }

         previous = group;
      }

      return levels;
   }
}
