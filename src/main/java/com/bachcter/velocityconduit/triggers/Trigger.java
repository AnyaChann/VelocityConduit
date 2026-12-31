package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.OneAtATime;
import java.util.Locale;
import java.util.List;
import java.util.Set;

/**
 * One validated trigger definition.
 *
 * @param name           the key in the config file
 * @param file           the file it was defined in (for log messages)
 * @param on             the events it listens to
 * @param from           server_switch only: allowed previous servers, lower case; empty means any
 * @param to             server_switch only: allowed new servers, lower case; empty means any
 * @param condition      must pass for the actions to run ({@link Condition#ALWAYS} when there are none)
 * @param cooldownMillis minimum time between two runs for the same player; 0 for none
 * @param maxTimes       how many times it may ever run for the same player; 0 for unlimited ('once' is 1)
 * @param actions        what to run
 * @param everyMillis    interval only: how often it runs for each online player; 0 for any other trigger
 * @param startOnJoin    interval only: true when the first run comes at once when the player joins, false when it
 *                       comes one 'every' after they join
 * @param proxyWide      true for a trigger that runs for the proxy and has no player ('schedule', or 'interval' with
 *                       'scope: proxy'); false for everything else
 * @param schedule       schedule only: the times, days and time zone; null for any other trigger
 * @param proxyCondition conditions for a trigger that runs for the proxy; always-pass for player triggers
 * @param onFailure      optional handler for a normal action failure
 * @param onError        optional handler for an action exception
 * @param whileRunning   what happens when it starts again for the same player before it is over
 * @param wants          M43e: what else it waits for in its events
 */
public record Trigger(
   String name,
   String file,
   Set<TriggerType> on,
   Set<String> from,
   Set<String> to,
   Condition condition,
   long cooldownMillis,
   int maxTimes,
   ActionSequence actions,
   long everyMillis,
   boolean startOnJoin,
   boolean proxyWide,
   TriggerSchedule schedule,
   ProxyCondition proxyCondition,
   ActionSequence onFailure,
   ActionSequence onError,
   List<String> commands,
   boolean cancel,
   boolean arguments,
   List<String> packStatuses,
   boolean external,
   OneAtATime.Mode whileRunning,
   Wants wants
) {
   /** Every field but M43e's {@code wants}. */
   public Trigger(
      String name, String file, Set<TriggerType> on, Set<String> from, Set<String> to, Condition condition, long cooldownMillis,
      int maxTimes, ActionSequence actions, long everyMillis, boolean startOnJoin, boolean proxyWide, TriggerSchedule schedule,
      ProxyCondition proxyCondition, ActionSequence onFailure, ActionSequence onError, List<String> commands, boolean cancel,
      boolean arguments, List<String> packStatuses, boolean external, OneAtATime.Mode whileRunning
   ) {
      this(name, file, on, from, to, condition, cooldownMillis, maxTimes, actions, everyMillis, startOnJoin, proxyWide, schedule,
         proxyCondition, onFailure, onError, commands, cancel, arguments, packStatuses, external, whileRunning, Wants.NOTHING);
   }

   /** Every field but M43b's {@code whileRunning} (what happens when it starts again before it is over). */
   public Trigger(
      String name, String file, Set<TriggerType> on, Set<String> from, Set<String> to, Condition condition, long cooldownMillis,
      int maxTimes, ActionSequence actions, long everyMillis, boolean startOnJoin, boolean proxyWide, TriggerSchedule schedule,
      ProxyCondition proxyCondition, ActionSequence onFailure, ActionSequence onError, List<String> commands, boolean cancel,
      boolean arguments, List<String> packStatuses, boolean external
   ) {
      this(name, file, on, from, to, condition, cooldownMillis, maxTimes, actions, everyMillis, startOnJoin, proxyWide, schedule,
         proxyCondition, onFailure, onError, commands, cancel, arguments, packStatuses, external, OneAtATime.Mode.TOGETHER);
   }

   /** Every field but M32b's {@code external} (another plugin may start this chain target through the API). */
   public Trigger(
      String name, String file, Set<TriggerType> on, Set<String> from, Set<String> to, Condition condition, long cooldownMillis,
      int maxTimes, ActionSequence actions, long everyMillis, boolean startOnJoin, boolean proxyWide, TriggerSchedule schedule,
      ProxyCondition proxyCondition, ActionSequence onFailure, ActionSequence onError, List<String> commands, boolean cancel,
      boolean arguments, List<String> packStatuses
   ) {
      this(name, file, on, from, to, condition, cooldownMillis, maxTimes, actions, everyMillis, startOnJoin, proxyWide, schedule,
         proxyCondition, onFailure, onError, commands, cancel, arguments, packStatuses, false);
   }

   /**
    * Every field but M17F.2's {@code arguments} (a {@code command} trigger passes the command's arguments as
    * {@code %command_args%}) and {@code packStatuses} (the answers a {@code resource_pack} trigger reacts to; empty: all).
    */
   public Trigger(
      String name, String file, Set<TriggerType> on, Set<String> from, Set<String> to, Condition condition, long cooldownMillis,
      int maxTimes, ActionSequence actions, long everyMillis, boolean startOnJoin, boolean proxyWide, TriggerSchedule schedule,
      ProxyCondition proxyCondition, ActionSequence onFailure, ActionSequence onError, List<String> commands, boolean cancel
   ) {
      this(name, file, on, from, to, condition, cooldownMillis, maxTimes, actions, everyMillis, startOnJoin, proxyWide, schedule,
         proxyCondition, onFailure, onError, commands, cancel, false, List.of(), false);
   }

   /**
    * Every field but M17F's {@code commands} (the patterns a {@code command} trigger reacts to; empty: every command) and
    * {@code cancel} (stop the command when the trigger runs).
    */
   public Trigger(
      String name, String file, Set<TriggerType> on, Set<String> from, Set<String> to, Condition condition, long cooldownMillis,
      int maxTimes, ActionSequence actions, long everyMillis, boolean startOnJoin, boolean proxyWide, TriggerSchedule schedule,
      ProxyCondition proxyCondition, ActionSequence onFailure, ActionSequence onError
   ) {
      this(name, file, on, from, to, condition, cooldownMillis, maxTimes, actions, everyMillis, startOnJoin, proxyWide, schedule,
         proxyCondition, onFailure, onError, List.of(), false, false, List.of(), false);
   }

   public Trigger {
      commands = commands == null ? List.of() : List.copyOf(commands);
      packStatuses = packStatuses == null ? List.of() : List.copyOf(packStatuses);
      whileRunning = whileRunning == null ? OneAtATime.Mode.TOGETHER : whileRunning;
      wants = wants == null ? Wants.NOTHING : wants;
   }

   /** M17F.2: whether a {@code resource_pack} trigger reacts to this answer (loaded, declined, failed, discarded). */
   public boolean matchesPackStatus(String status) {
      return this.packStatuses.isEmpty() || this.packStatuses.contains(status);
   }

   /**
    * M17F: whether this trigger reacts to a command line (without its leading '/'). A pattern without a space names the
    * command, whatever its arguments; a pattern with a space is matched against the whole line. '*' matches anything.
    */
   public boolean matchesCommand(String line) {
      return this.commands.isEmpty() || this.matchesTyped(typed(line));
   }

   /** M43b: a line as {@link #matchesTyped} wants it: without its '/', with single spaces, in lower case. */
   static String typed(String line) {
      return line == null ? "" : line.trim().replaceFirst("^/+", "").replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
   }

   /** The first word of a line from {@link #typed}. */
   static String firstWord(String typed) {
      int end = typed.indexOf(' ');
      return end < 0 ? typed : typed.substring(0, end);
   }

   /** M43b: the first words this trigger waits for, or null when it waits for any, or for one written with a '*'. */
   Set<String> typedNames() {
      Set<String> names = new java.util.HashSet<>();
      for (String pattern : this.commands) {
         String name = firstWord(pattern);
         if (name.indexOf('*') >= 0) {
            return null;
         }

         names.add(name);
      }

      return names.isEmpty() ? null : names;
   }

   /** As {@link #matchesCommand}, for a line that went through {@link #typed}. */
   boolean matchesTyped(String text) {
      if (this.commands.isEmpty()) {
         return true;
      }

      String name = firstWord(text);
      for (String pattern : this.commands) {
         String subject = pattern.contains(" ") ? text : name;
         if (fits(pattern, subject)) {
            return true;
         }
      }

      return false;
   }

   /** Whether the text is written like the pattern, in which '*' stands for any letters, or none. */
   static boolean fits(String pattern, String text) {
      int at = 0;
      int star = -1;
      int taken = 0;
      for (int i = 0; i < text.length(); ) {
         if (at < pattern.length() && pattern.charAt(at) == '*') {
            star = at++;
            taken = i;
         } else if (at < pattern.length() && pattern.charAt(at) == text.charAt(i)) {
            at++;
            i++;
         } else if (star >= 0) {
            at = star + 1; // the last star takes one letter more
            i = ++taken;
         } else {
            return false;
         }
      }

      while (at < pattern.length() && pattern.charAt(at) == '*') {
         at++;
      }

      return at == pattern.length();
   }

   /** A trigger that runs for players (not for the proxy). */
   public Trigger(
      String name,
      String file,
      Set<TriggerType> on,
      Set<String> from,
      Set<String> to,
      Condition condition,
      long cooldownMillis,
      int maxTimes,
      ActionSequence actions,
      long everyMillis,
      boolean startOnJoin
   ) {
      this(name, file, on, from, to, condition, cooldownMillis, maxTimes, actions, everyMillis, startOnJoin,
         false, null, ProxyCondition.ALWAYS, null, null);
   }

   public Trigger(
      String name,
      String file,
      Set<TriggerType> on,
      Set<String> from,
      Set<String> to,
      Condition condition,
      long cooldownMillis,
      int maxTimes,
      ActionSequence actions,
      long everyMillis,
      boolean startOnJoin,
      boolean proxyWide,
      TriggerSchedule schedule
   ) {
      this(name, file, on, from, to, condition, cooldownMillis, maxTimes, actions, everyMillis, startOnJoin,
         proxyWide, schedule, ProxyCondition.ALWAYS, null, null);
   }

   /** A trigger without an interval. */
   public Trigger(
      String name, String file, Set<TriggerType> on, Set<String> from, Set<String> to, Condition condition, long cooldownMillis, int maxTimes, ActionSequence actions
   ) {
      this(name, file, on, from, to, condition, cooldownMillis, maxTimes, actions, 0L, false);
   }

   /** A trigger without conditions or limits. */
   public Trigger(String name, String file, Set<TriggerType> on, Set<String> from, Set<String> to, ActionSequence actions) {
      this(name, file, on, from, to, Condition.ALWAYS, 0L, 0, actions);
   }

   /**
    * Runtime identity: whether another trigger can start this one ({@code then}, {@code run_trigger}). The registry
    * declares the same fact as {@code CHAIN_TARGET}; a check keeps the two in agreement.
    */
   public boolean listensToChain() {
      return this.on.contains(TriggerType.CHAIN);
   }

   /** Runtime identity: whether anything but another trigger can start it (the registry's {@code EVENT_SOURCE}). */
   public boolean startsFromEvent() {
      for (TriggerType type : this.on) {
         if (type != TriggerType.CHAIN) {
            return true;
         }
      }

      return false;
   }

   /** Runtime identity: whether the interval timers run it (the registry's {@code INTERVAL}). */
   public boolean listensToInterval() {
      return this.on.contains(TriggerType.INTERVAL);
   }

   /** Whether the trigger has a cooldown or a maximum number of runs, so every run has to be counted. */
   public boolean limited() {
      return this.cooldownMillis > 0 || this.maxTimes > 0;
   }

   /** M43f: its lists of actions, those that are there. */
   public List<ActionSequence> lists() {
      return java.util.stream.Stream.of(this.actions, this.onFailure, this.onError).filter(java.util.Objects::nonNull).toList();
   }

   /** The key under which the runs of this trigger are counted in the state store. */
   public String stateKey() {
      return this.name.toLowerCase(Locale.ROOT);
   }

   /** For server_switch: whether the move passes the from/to filters. Server names are compared case-insensitively. */
   public boolean matchesServers(String fromServer, String toServer) {
      return allows(this.from, fromServer) && allows(this.to, toServer);
   }

   private static boolean allows(Set<String> allowed, String server) {
      return allowed.isEmpty() || server != null && allowed.contains(server.toLowerCase(Locale.ROOT));
   }
}
