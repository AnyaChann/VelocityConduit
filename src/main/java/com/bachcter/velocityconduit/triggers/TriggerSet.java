package com.bachcter.velocityconduit.triggers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** All triggers of one load, indexed by event. Immutable, so a reload can swap it in with a single assignment. */
public final class TriggerSet {
   public static final TriggerSet EMPTY = new TriggerSet(List.of(), 0, 0);

   private final List<Trigger> all;
   private final Map<TriggerType, List<Trigger>> byType = new EnumMap<>(TriggerType.class);
   private final Map<String, Trigger> byName = new HashMap<>();
   private final ChainGraph graph;
   private final List<Trigger> proxyWide;
   private final List<Trigger> playerIntervals;
   private final Places conditionsMet;
   private final Places intervals;
   private final Typed typed;
   private final Typed typedAndDone;
   private final ChatWords chat;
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
      this.conditionsMet = new Places(this.get(TriggerType.CONDITIONS_MET).stream().filter(trigger -> !trigger.proxyWide()).toList());
      this.intervals = new Places(this.playerIntervals);
      this.typed = new Typed(this.get(TriggerType.COMMAND));
      this.typedAndDone = new Typed(this.get(TriggerType.COMMAND_DONE));
      this.chat = new ChatWords(this.get(TriggerType.CHAT).stream().map(trigger -> trigger.wants().words()).toList());
   }

   /** The triggers of an event of commands, by the first word they wait for. */
   private static final class Typed {
      private final List<Trigger> all;
      /** The places in {@code all} of the triggers that wait for a first word, by that word; and of those that wait for any. */
      private final Map<String, int[]> byName = new HashMap<>();
      private final int[] anything;

      Typed(List<Trigger> all) {
         this.all = all;
         Map<String, List<Integer>> words = new HashMap<>();
         List<Integer> anything = new ArrayList<>();
         for (int place = 0; place < all.size(); place++) {
            Set<String> names = all.get(place).typedNames();
            if (names == null) {
               anything.add(place);
            } else {
               for (String name : names) {
                  words.computeIfAbsent(name, word -> new ArrayList<>()).add(place);
               }
            }
         }

         this.anything = numbers(anything);
         words.forEach((word, places) -> this.byName.put(word, numbers(places)));
      }

      List<Trigger> of(String name) {
         int[] own = this.byName.get(name);
         if (own == null) {
            return this.anything.length == this.all.size() ? this.all : Arrays.stream(this.anything).mapToObj(this.all::get).toList();
         }

         return java.util.stream.IntStream.concat(Arrays.stream(own), Arrays.stream(this.anything)).sorted().mapToObj(this.all::get).toList();
      }
   }

   /**
    * M43b: a list of triggers in which each one has a number, its place. What the looks at everybody remember of a player is
    * kept by these numbers: a bit for each condition and a time for each interval, not a map with names.
    */
   static final class Places {
      private static final int[] NONE = {};

      final Trigger[] triggers;
      private final Map<String, Integer> places = new HashMap<>();
      /** Which triggers can hold on a server, for each server that a condition cannot do without; the others can hold anywhere. */
      private final Map<String, int[]> byServer = new HashMap<>();
      final int[] anywhere;

      Places(List<Trigger> triggers) {
         this.triggers = triggers.toArray(new Trigger[0]);
         Map<String, List<Integer>> named = new HashMap<>();
         List<Integer> free = new ArrayList<>();
         for (int place = 0; place < this.triggers.length; place++) {
            this.places.putIfAbsent(this.triggers[place].stateKey(), place);
            Set<String> servers = this.triggers[place].condition().servers();
            if (servers == null) {
               free.add(place);
            } else {
               for (String server : servers) {
                  named.computeIfAbsent(server, name -> new ArrayList<>()).add(place);
               }
            }
         }

         this.anywhere = numbers(free);
         named.forEach((server, own) -> this.byServer.put(server, numbers(own)));
      }

      /** Those that can hold for somebody on this server (lower case) and not on every other; in load order, as {@link #anywhere}. */
      int[] only(String server) {
         return this.byServer.getOrDefault(server, NONE);
      }

      /** Whether the trigger at this place can hold for somebody on this server. */
      boolean canHold(int place, String server) {
         return Arrays.binarySearch(this.anywhere, place) >= 0 || Arrays.binarySearch(this.only(server), place) >= 0;
      }

      /** The place of the trigger with this {@link Trigger#stateKey}, or -1. */
      int of(String stateKey) {
         return this.places.getOrDefault(stateKey, -1);
      }
   }

   private static int[] numbers(List<Integer> list) {
      return list.stream().mapToInt(Integer::intValue).toArray();
   }

   /** M43b: the conditions_met triggers by their places. */
   Places conditionsMet() {
      return this.conditionsMet;
   }

   /** M43b: {@link #playerIntervals} by their places. */
   Places intervals() {
      return this.intervals;
   }

   /** M43b: the command triggers that can match a line with this first word (lower case), in load order. */
   public List<Trigger> typed(String name) {
      return this.typed.of(name);
   }

   /** M43e: the same for the command_done triggers. */
   List<Trigger> typedAndDone(String name) {
      return this.typedAndDone.of(name);
   }

   /** M43e: the chat triggers one of whose words is in this message, or that wait for any, in load order. */
   List<Trigger> said(String message) {
      List<Trigger> all = this.get(TriggerType.CHAT);
      return this.chat.in(message).stream().mapToObj(all::get).toList();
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