package com.bachcter.velocityconduit.triggers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** All triggers of one load, indexed by event. Immutable, so a reload can swap it in with a single assignment. */
public final class TriggerSet {
   public static final TriggerSet EMPTY = new TriggerSet(List.of(), 0, 0);

   private final List<Trigger> all;
   private final Map<TriggerType, List<Trigger>> byType = new EnumMap<>(TriggerType.class);
   private final Map<String, Trigger> byName = new HashMap<>();
   private final ChainGraph graph;
   private final List<Trigger> proxyWide;
   private final List<Trigger> playerIntervals;
   private final int disabled;
   private final int skipped;

   /**
    * @param disabled triggers left out because they are disabled
    * @param skipped  triggers left out because of errors
    */
   public TriggerSet(List<Trigger> all, int disabled, int skipped) {
      this.all = List.copyOf(all);
      this.disabled = disabled;
      this.skipped = skipped;
      Map<TriggerType, List<Trigger>> building = new EnumMap<>(TriggerType.class);

      for (Trigger trigger : this.all) {
         for (TriggerType type : trigger.on()) {
            building.computeIfAbsent(type, key -> new ArrayList<>()).add(trigger);
         }
      }

      building.forEach((type, list) -> this.byType.put(type, Collections.unmodifiableList(list)));
      for (Trigger trigger : this.all) {
         this.byName.put(ChainGraph.key(trigger.name()), trigger);
      }

      this.graph = new ChainGraph(this.all);

      List<Trigger> proxy = new ArrayList<>();
      List<Trigger> intervals = new ArrayList<>();
      for (Trigger trigger : this.all) {
         if (trigger.proxyWide()) {
            proxy.add(trigger);
         } else if (trigger.listensToInterval()) {
            intervals.add(trigger);
         }
      }

      this.proxyWide = Collections.unmodifiableList(proxy);
      this.playerIntervals = Collections.unmodifiableList(intervals);
   }

   /** The trigger with this name (case-insensitive), or null when there is none in this set. */
   public Trigger find(String name) {
      return name == null ? null : this.byName.get(ChainGraph.key(name));
   }

   /** The chain calls between the triggers of this set. */
   ChainGraph graph() {
      return this.graph;
   }

   /** Triggers listening to the event, in load order. */
   public List<Trigger> get(TriggerType type) {
      return this.byType.getOrDefault(type, List.of());
   }

   /** The triggers that run for the proxy and have no player: every schedule, and every interval with scope proxy. */
   public List<Trigger> proxyWide() {
      return this.proxyWide;
   }

   /** The interval triggers that run once for each online player (scope player, the default). */
   public List<Trigger> playerIntervals() {
      return this.playerIntervals;
   }

   public List<Trigger> all() {
      return this.all;
   }

   public int disabled() {
      return this.disabled;
   }

   public int skipped() {
      return this.skipped;
   }
}