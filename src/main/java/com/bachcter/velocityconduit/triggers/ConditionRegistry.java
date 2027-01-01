package com.bachcter.velocityconduit.triggers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The single source of truth for trigger conditions (M13F F6): which leaf conditions exist in the PLAYER and PROXY
 * scopes, how their values are shaped, which group operators exist, and how deep a tree may nest.
 *
 * <p>The two runtime parsers stay separate (a player is a real semantic difference) and keep their typed handlers;
 * they ask this registry which names are valid, so a leaf cannot be offered by the editor without the parser
 * knowing it, and the other way round. The editor builds its trees, chat parsing and browser controls from the same
 * metadata. A kind is a value <em>shape</em>, not a validator: the parsers still decide whether a value is valid.
 *
 * <p>Gate A: an immutable instance, collected in a {@link Builder} and frozen by {@link Builder#build()}; a duplicate
 * (scope, id) or a leaf that collides with a group operator fails the build.
 */
public final class ConditionRegistry {
   /** Where a condition is evaluated: with a player, or for the proxy without one. */
   public enum Scope {
      PLAYER,
      PROXY
   }

   /** The shape of a leaf's value, which decides the control and the chat grammar. */
   public enum ValueKind {
      /** {@code true} / {@code false}. */
      BOOLEAN,
      /** One text or a list of texts; the stored shape (scalar or list) is preserved on edit. */
      TEXT_OR_LIST,
      /** One free text such as a regular expression. */
      TEXT,
      /** A whole number for an exact match, or a map with {@code min} and/or {@code max}. */
      COUNT_OR_RANGE
   }

   /**
    * One leaf condition.
    *
    * @param id           the YAML key
    * @param scope        the scope the leaf is valid in
    * @param kind         the value shape
    * @param defaultValue the value a new leaf starts with in an editor
    * @param help         a short explanation
    * @param options      known values for a text leaf (informational: the parser only warns about unknown ones)
    */
   /** Builds the runtime check of a player condition from its YAML value, reporting problems. */
   @FunctionalInterface
   public interface PlayerHandler {
      Condition parse(Object value, String at, com.bachcter.velocityconduit.util.Problems problems);
   }

   /** Builds the runtime check of a proxy condition from its YAML value, reporting problems. */
   @FunctionalInterface
   public interface ProxyHandler {
      ProxyCondition parse(Object value, String at, com.bachcter.velocityconduit.util.Problems problems);
   }

   /**
    * The one fact about the event a condition reads. A preview that does not know that fact answers "unknown" instead
    * of guessing; adding a condition that reads an existing fact needs no preview code.
    */
   public enum Fact {
      PLAYER_NAME(2),
      SERVER(0),
      PERMISSIONS(4),
      FIRST_JOIN(0),
      AUTH_METHOD(0),
      ONLINE_PLAYERS(0),
      /** M17F: the player's variables (state file) */
      PLAYER_VARS(3),
      /** M17F: the proxy's clock (time) */
      CLOCK(1),
      /** M17F: a random draw (chance) */
      RANDOM(1),
      /** M17F: the protocol of the player's client */
      CLIENT_VERSION(0),
      /** M17F: how often the player ran a trigger (state file) */
      TRIGGER_RUNS(3),
      /** M17F.2: the client's language */
      LOCALE(1),
      /** M17F.2: the client's brand */
      CLIENT_BRAND(1),
      /** M17F.2: the players on a backend server now */
      SERVER_PLAYERS(2),
      /** M17F.3: when the player was last seen before this visit */
      LAST_SEEN(2),
      /** M43e: any placeholder, those of other plugins too (compare) */
      VALUES(6),
      /** M43e: how long the player has been here */
      VISIT(1),
      /** M43e: how long they have played in all (state file) */
      PLAYTIME(3),
      /** M43e: their ping, the address they typed, a bought account */
      CONNECTION(1),
      /** M43e: the variables of the network */
      GLOBALS(1),
      /** M43e: who else is online */
      OTHERS(2),
      /** M43f: what goes on in their game: whether they do something, the world, the game mode, their health */
      GAME(1),
      /** M32c: what another plugin answers through the API; a dry run never asks it */
      PLUGIN(9),
      /** No fact declared: a preview cannot evaluate it. */
      NONE(9);

      /** M43b: about what it costs to read it, see {@link Condition#cost}. */
      final int cost;

      Fact(int cost) {
         this.cost = cost;
      }
   }

   public record Leaf(String id, Scope scope, ValueKind kind, Object defaultValue, String help, List<String> options,
                      PlayerHandler player, ProxyHandler proxy, Fact fact, String requires, String example) {
      public Leaf(String id, Scope scope, ValueKind kind, Object defaultValue, String help, List<String> options,
                  PlayerHandler player, ProxyHandler proxy, Fact fact, String requires) {
         this(id, scope, kind, defaultValue, help, options, player, proxy, fact, requires, "");
      }

      /** @param requires the integration id this condition needs data from, or empty for a fact the proxy itself has */
      public Leaf {
         id = normalise(id);
         if (id.isEmpty() || scope == null || kind == null) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.conditionLeafNeedsIdScope"));
         }

         options = List.copyOf(options == null ? List.of() : options);
         help = help == null ? "" : help;
         fact = fact == null ? Fact.NONE : fact;
         requires = requires == null ? "" : requires.trim().toLowerCase(java.util.Locale.ROOT);
         example = example == null ? "" : example.strip();
         if ((scope == Scope.PLAYER && proxy != null) || (scope == Scope.PROXY && player != null)) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.conditionLeafHasHandlerOther", "id", id));
         }
      }

      /** A leaf with no runtime handler yet: the parsers report it as registered but unhandled. */
      public Leaf(String id, Scope scope, ValueKind kind, Object defaultValue, String help, List<String> options) {
         this(id, scope, kind, defaultValue, help, options, null, null, Fact.NONE, "");
      }

      /** This leaf marked as needing the named integration (it is valid without it, but never true of anyone). */
      public Leaf needing(String integrationId) {
         return new Leaf(this.id, this.scope, this.kind, this.defaultValue, this.help, this.options, this.player, this.proxy, this.fact, integrationId, this.example);
      }

      /** This player leaf with its runtime check and the fact it reads. */
      public Leaf checkedBy(PlayerHandler handler, Fact reads) {
         return new Leaf(this.id, this.scope, this.kind, this.defaultValue, this.help, this.options, handler, null, reads, this.requires, this.example);
      }

      /** This proxy leaf with its runtime check and the fact it reads. */
      public Leaf checkedBy(ProxyHandler handler, Fact reads) {
         return new Leaf(this.id, this.scope, this.kind, this.defaultValue, this.help, this.options, null, handler, reads, this.requires, this.example);
      }

      /** M17c: a copy with its documented example (the conditions list of a trigger that uses it). */
      public Leaf withExample(String yaml) {
         return new Leaf(this.id, this.scope, this.kind, this.defaultValue, this.help, this.options, this.player, this.proxy, this.fact, this.requires, yaml);
      }
   }

   /** What puts conditions together, in display order: every one of them, at least one, exactly one, and not all of them. */
   public static final List<String> OPERATORS = List.of("all", "any", "xor", "not");

   private final Map<Scope, Map<String, Leaf>> leaves;
   private final List<String> groups;
   private final Map<String, List<String>> groupLabels;
   private final Map<String, List<String>> leafLabels;
   private final Map<String, String> leafSuggestions;
   private final Map<Scope, Integer> maxDepth;

   private ConditionRegistry(Map<Scope, Map<String, Leaf>> leaves, List<String> groups, Map<String, List<String>> groupLabels,
                             Map<String, List<String>> leafLabels, Map<String, String> leafSuggestions, Map<Scope, Integer> maxDepth) {
      Map<Scope, Map<String, Leaf>> copy = new LinkedHashMap<>();
      leaves.forEach((scope, map) -> copy.put(scope, Collections.unmodifiableMap(new LinkedHashMap<>(map))));
      this.leaves = Collections.unmodifiableMap(copy);
      this.groups = List.copyOf(groups);
      Map<String, List<String>> labels = new LinkedHashMap<>();
      for (String group : this.groups) {
         labels.put(group, List.copyOf(groupLabels.getOrDefault(group, List.of(group, ""))));
      }
      this.groupLabels = Collections.unmodifiableMap(labels);
      this.leafLabels = Collections.unmodifiableMap(new LinkedHashMap<>(leafLabels));
      this.leafSuggestions = Collections.unmodifiableMap(new LinkedHashMap<>(leafSuggestions));
      this.maxDepth = Map.copyOf(maxDepth);
   }

   public static Builder builder() {
      return new Builder();
   }

   public static Builder builtInBuilder() {
      return new Builder().addBuiltIns();
   }

   public static ConditionRegistry builtIn() {
      return builtInBuilder().build();
   }

   public static final class Builder {
      private final List<Leaf> collected = new ArrayList<>();
      private List<String> groups = List.of();
      private final Map<String, List<String>> groupLabels = new LinkedHashMap<>();
      private final Map<String, List<String>> leafLabels = new LinkedHashMap<>();
      private final Map<String, String> leafSuggestions = new LinkedHashMap<>();
      private final Map<Scope, Integer> maxDepth = new LinkedHashMap<>();

      private Builder() {
      }

      public Builder add(Leaf leaf) {
         if (leaf == null) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.conditionLeafRequired"));
         }

         this.collected.add(leaf);
         return this;
      }

      /** Adds a leaf right after the one with id {@code anchor} in the same scope (at the end when there is none). */
      public Builder addAfter(String anchor, Leaf leaf) {
         if (leaf == null) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.conditionLeafRequired"));
         }

         String wanted = normalise(anchor);
         int at = this.collected.size();
         for (int i = 0; i < this.collected.size(); i++) {
            if (this.collected.get(i).id().equals(wanted) && this.collected.get(i).scope() == leaf.scope()) {
               at = i + 1;
               break;
            }
         }

         this.collected.add(at, leaf);
         return this;
      }

      /** The group operators shared by both scopes, in display order. */
      public Builder groups(List<String> operators) {
         this.groups = operators.stream().map(ConditionRegistry::operatorOf).toList();
         return this;
      }

      /** How the editor names a group operator to a person, and one sentence on what it means. Presentation only. */
      public Builder groupLabel(String operator, String label, String help) {
         this.groupLabels.put(operatorOf(operator), List.of(label == null ? operator : label, help == null ? "" : help));
         return this;
      }

      /**
       * How the editor reads a condition as part of a sentence, for the case where it must be true and where it must
       * not be (for example "is on server" / "is not on server"). Presentation only.
       */
      public Builder leafLabel(String id, String label, String negatedLabel) {
         String key = normalise(id);
         this.leafLabels.put(key, List.of(label == null ? key : label, negatedLabel == null ? "not " + label : negatedLabel));
         return this;
      }

      /** Which live list the editor may offer as values for a condition ("servers" or "players"). Presentation only. */
      public Builder leafSuggestions(String id, String source) {
         this.leafSuggestions.put(normalise(id), source);
         return this;
      }

      public Builder maxDepth(Scope scope, int depth) {
         this.maxDepth.put(scope, depth);
         return this;
      }

      /** Every condition the plugin ships: the core ones plus what the shipped integrations declare (VeloAuth's login method). */
      public Builder addBuiltIns() {
         this.addCore();
         com.bachcter.velocityconduit.integration.ProxyIntegration.declareConditions(this);
         // M33: the built-in plugin integrations' conditions, at the end, as production adds them
         com.bachcter.velocityconduit.integration.PluginApiIntegration.declareConditions(this);
         return this;
      }

      /** The conditions that read facts the proxy has; no integration's conditions. */
      public Builder addCore() {
         this.groups(OPERATORS);
         this.groupLabel("all", "All of these", "Every condition inside must be true.");
         this.groupLabel("any", "Any of these", "At least one condition inside must be true.");
         this.groupLabel("xor", "Exactly one of these", "Exactly one condition inside must be true, not more.");
         // 'not' negates the AND of its children: with one child it means "this is false".
         this.groupLabel("not", "Not all of these", "True unless every condition inside is true. With one condition inside: that condition must be false.");
         this.maxDepth(Scope.PLAYER, ConditionParser.MAX_DEPTH);
         this.maxDepth(Scope.PROXY, ProxyConditionParser.MAX_DEPTH);
         this.add(new Leaf("server", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "the player's current server (one name or a list)", List.of())
            .checkedBy((PlayerHandler)ConditionParser::server, Fact.SERVER)
            .withExample("conditions:\n  - server: [lobby, hub]"));
         this.add(new Leaf("permission", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "a permission node the player has (one or a list)", List.of())
            .checkedBy((PlayerHandler)ConditionParser::permission, Fact.PERMISSIONS)
            .withExample("conditions:\n  - permission: network.vip"));
         this.add(new Leaf("first_join", Scope.PLAYER, ValueKind.BOOLEAN, Boolean.TRUE, "whether this is the player's first ever join", List.of())
            .checkedBy((PlayerHandler)ConditionParser::firstJoin, Fact.FIRST_JOIN)
            .withExample("conditions:\n  - first_join: true"));
         // M17i: core, like the login events it reads
         this.add(new Leaf("auth_method", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "",
            "how the player logged in: login, register, totp, premium, session, offline, bedrock, or what the auth command named", ConditionParser.AUTH_METHODS)
            .checkedBy((PlayerHandler)ConditionParser::authMethod, Fact.AUTH_METHOD)
            .withExample("conditions:\n  - auth_method: [login, premium]"));
         this.add(new Leaf("username", Scope.PLAYER, ValueKind.TEXT, "", "a regular expression the player's name matches", List.of())
            .checkedBy((PlayerHandler)ConditionParser::username, Fact.PLAYER_NAME)
            .withExample("conditions:\n  - username: \"^Admin_.*\""));
         this.add(new Leaf("var", Scope.PLAYER, ValueKind.TEXT, "", "a player variable: its name (it is set), or name = value, name > 5, …", List.of())
            .checkedBy((PlayerHandler)ConditionParser::var, Fact.PLAYER_VARS)
            .withExample("conditions:\n  - var: \"visits >= 3\""));
         this.add(new Leaf("time", Scope.PLAYER, ValueKind.TEXT, "08:00-22:00", "a time of day: 08:00-22:00, optionally days and a time zone (18:00-23:00 sat,sun Europe/Berlin)", List.of())
            .checkedBy((PlayerHandler)ExtraConditions::timeForPlayer, Fact.CLOCK)
            .withExample("conditions:\n  - time: \"18:00-23:00 sat,sun\""));
         this.add(new Leaf("chance", Scope.PLAYER, ValueKind.TEXT, "50%", "a percentage: true about that often (25 or 25%)", List.of())
            .checkedBy((PlayerHandler)ExtraConditions::chanceForPlayer, Fact.RANDOM)
            .withExample("conditions:\n  - chance: 10%"));
         this.add(new Leaf("client_version", Scope.PLAYER, ValueKind.TEXT, ">= 1.20.5", "the player's Minecraft version: >= 1.20.5, < 1.19, or a range 1.19 - 1.20.4", List.of())
            .checkedBy((PlayerHandler)ExtraConditions::clientVersion, Fact.CLIENT_VERSION)
            .withExample("conditions:\n  - client_version: \">= 1.20.5\""));
         this.add(new Leaf("run_count", Scope.PLAYER, ValueKind.TEXT, "", "how often the player ran a trigger with max_times or cooldown: welcome, or welcome >= 3", List.of())
            .checkedBy((PlayerHandler)ExtraConditions::runCount, Fact.TRIGGER_RUNS)
            .withExample("conditions:\n  - run_count: \"daily-reward < 7\""));
         this.add(new Leaf("locale", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "the client's language: vi_vn, or a language alone (vi) for every country of it; one or a list", List.of())
            .checkedBy((PlayerHandler)ExtraConditions::locale, Fact.LOCALE)
            .withExample("conditions:\n  - locale: [vi, vi_vn]"));
         this.add(new Leaf("client_brand", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "the client's brand starts with: vanilla, fabric, forge, lunarclient …; one or a list", List.of())
            .checkedBy((PlayerHandler)ExtraConditions::clientBrand, Fact.CLIENT_BRAND)
            .withExample("conditions:\n  - client_brand: [fabric, forge]"));
         this.add(new Leaf("server_online", Scope.PLAYER, ValueKind.TEXT, "", "players on a server now: lobby (somebody is there), or lobby >= 5", List.of())
            .checkedBy((PlayerHandler)ExtraConditions::serverOnlineForPlayer, Fact.SERVER_PLAYERS)
            .withExample("conditions:\n  - server_online: \"minigames >= 2\""));
         this.add(new Leaf("last_seen", Scope.PLAYER, ValueKind.TEXT, "> 7d", "time since the player's previous visit: > 7d, < 1h (>= and <= too); a first visit matches none", List.of())
            .checkedBy((PlayerHandler)ExtraConditions::lastSeen, Fact.LAST_SEEN)
            .withExample("conditions:\n  - last_seen: \"> 7d\""));
         // M43e
         this.add(new Leaf("compare", Scope.PLAYER, ValueKind.TEXT, "", "two values, each a text, a number or any placeholder: %proxy_total_players% >= 50 (= != > < <= and contains too)", List.of())
            .checkedBy((PlayerHandler)MoreConditions::compare, Fact.VALUES)
            .withExample("conditions:\n  - compare: \"%player_ping% > 200\""));
         this.add(new Leaf("online_for", Scope.PLAYER, ValueKind.TEXT, "> 10m", "how long this visit has lasted: > 10m, < 1h (>= and <= too)", List.of())
            .checkedBy((PlayerHandler)MoreConditions::onlineFor, Fact.VISIT)
            .withExample("conditions:\n  - online_for: \"> 10m\""));
         this.add(new Leaf("playtime", Scope.PLAYER, ValueKind.TEXT, "> 10h", "how long all visits of the player have lasted together: > 10h, < 1d (>= and <= too)", List.of())
            .checkedBy((PlayerHandler)MoreConditions::playtime, Fact.PLAYTIME)
            .withExample("conditions:\n  - playtime: \"> 10h\""));
         this.add(new Leaf("ping", Scope.PLAYER, ValueKind.TEXT, "< 150", "the player's ping in milliseconds: < 150, > 300 (>= and <= too)", List.of())
            .checkedBy((PlayerHandler)MoreConditions::ping, Fact.CONNECTION)
            .withExample("conditions:\n  - ping: \"> 300\""));
         this.add(new Leaf("hostname", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "the address typed to join: play.example.com, or *.example.com for all that end like this; one or a list", List.of())
            .checkedBy((PlayerHandler)MoreConditions::hostname, Fact.CONNECTION)
            .withExample("conditions:\n  - hostname: play.example.com"));
         this.add(new Leaf("online_mode", Scope.PLAYER, ValueKind.BOOLEAN, Boolean.TRUE, "whether the player signed in with a bought Minecraft account", List.of())
            .checkedBy((PlayerHandler)MoreConditions::onlineMode, Fact.CONNECTION)
            .withExample("conditions:\n  - online_mode: true"));
         this.add(new Leaf("date", Scope.PLAYER, ValueKind.TEXT, "12-24 - 12-26", "days: 12-25 every year, 2026-12-25 once, 15 or last every month, or from one to another: 12-24 - 12-26", List.of())
            .checkedBy((PlayerHandler)MoreConditions::dateForPlayer, Fact.CLOCK)
            .withExample("conditions:\n  - date: \"12-24 - 12-26\""));
         this.add(new Leaf("global", Scope.PLAYER, ValueKind.TEXT, "", "a variable of the network: its name (it is set), or name = value, name > 5, …", List.of())
            .checkedBy((PlayerHandler)MoreConditions::globalForPlayer, Fact.GLOBALS)
            .withExample("conditions:\n  - global: \"event = open\""));
         this.add(new Leaf("online", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "this player is on the network now, or one of a list; a hidden player does not count", List.of())
            .checkedBy((PlayerHandler)MoreConditions::onlineForPlayer, Fact.OTHERS)
            .withExample("conditions:\n  - online: Alex"));
         this.add(new Leaf("online_with", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "somebody with this permission is on the network now, or with one of a list; hidden players do not count", List.of())
            .checkedBy((PlayerHandler)MoreConditions::onlineWithForPlayer, Fact.OTHERS)
            .withExample("conditions:\n  - online_with: network.staff"));
         // M43f
         this.add(new Leaf("afk", Scope.PLAYER, ValueKind.TEXT, "> 5m", "for how long the player has done nothing at all: > 5m, < 1m (>= and <= too), or true for longer than 5m", List.of())
            .checkedBy((PlayerHandler)MoreConditions::afk, Fact.GAME)
            .withExample("conditions:\n  - afk: \"> 10m\""));
         this.add(new Leaf("world", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "the world the player is in, as their server calls it: overworld, the_nether, the_end, or the name of another; one or a list", List.of())
            .checkedBy((PlayerHandler)MoreConditions::world, Fact.GAME)
            .withExample("conditions:\n  - world: the_nether"));
         this.add(new Leaf("game_mode", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "how the player plays: survival, creative, adventure or spectator; one or a list", com.bachcter.velocityconduit.game.Screens.MODES)
            .checkedBy((PlayerHandler)MoreConditions::gameMode, Fact.GAME)
            .withExample("conditions:\n  - game_mode: [survival, adventure]"));
         this.add(new Leaf("health", Scope.PLAYER, ValueKind.TEXT, "< 6", "the player's health, two for each heart, so 20 is full: < 6, >= 20 (> and <= too)", List.of())
            .checkedBy((PlayerHandler)MoreConditions::health, Fact.GAME)
            .withExample("conditions:\n  - health: \"< 6\""));
         this.add(new Leaf("online_players", Scope.PROXY, ValueKind.COUNT_OR_RANGE, 0, "players online: an exact number, or min and/or max", List.of())
            .checkedBy((ProxyHandler)ProxyConditionParser::onlinePlayers, Fact.ONLINE_PLAYERS)
            .withExample("proxy_conditions:\n  - online_players:\n      min: 5"));
         this.add(new Leaf("time", Scope.PROXY, ValueKind.TEXT, "08:00-22:00", "a time of day: 08:00-22:00, optionally days and a time zone (18:00-23:00 sat,sun Europe/Berlin)", List.of())
            .checkedBy((ProxyHandler)ExtraConditions::timeForProxy, Fact.CLOCK)
            .withExample("proxy_conditions:\n  - time: \"08:00-22:00 weekdays\""));
         this.add(new Leaf("chance", Scope.PROXY, ValueKind.TEXT, "50%", "a percentage: true about that often (25 or 25%)", List.of())
            .checkedBy((ProxyHandler)ExtraConditions::chanceForProxy, Fact.RANDOM)
            .withExample("proxy_conditions:\n  - chance: 25"));
         this.add(new Leaf("server_online", Scope.PROXY, ValueKind.TEXT, "", "players on a server now: lobby (somebody is there), or lobby >= 5", List.of())
            .checkedBy((ProxyHandler)ExtraConditions::serverOnlineForProxy, Fact.SERVER_PLAYERS)
            .withExample("proxy_conditions:\n  - server_online: \"lobby < 3\""));
         this.add(new Leaf("compare", Scope.PROXY, ValueKind.TEXT, "", "two values, each a text, a number or any placeholder: %proxy_total_players% >= 50 (= != > < <= and contains too)", List.of())
            .checkedBy((ProxyHandler)MoreConditions::compareForProxy, Fact.VALUES)
            .withExample("proxy_conditions:\n  - compare: \"%proxy_total_players% >= 50\""));
         this.add(new Leaf("hostname", Scope.PROXY, ValueKind.TEXT_OR_LIST, "", "the address typed to join: play.example.com, or *.example.com for all that end like this; one or a list", List.of())
            .checkedBy((ProxyHandler)MoreConditions::hostnameForProxy, Fact.CONNECTION)
            .withExample("proxy_conditions:\n  - hostname: \"*.example.com\""));
         this.add(new Leaf("date", Scope.PROXY, ValueKind.TEXT, "12-24 - 12-26", "days: 12-25 every year, 2026-12-25 once, 15 or last every month, or from one to another: 12-24 - 12-26", List.of())
            .checkedBy((ProxyHandler)MoreConditions::dateForProxy, Fact.CLOCK)
            .withExample("proxy_conditions:\n  - date: \"12-24 - 12-26\""));
         this.add(new Leaf("global", Scope.PROXY, ValueKind.TEXT, "", "a variable of the network: its name (it is set), or name = value, name > 5, …", List.of())
            .checkedBy((ProxyHandler)MoreConditions::globalForProxy, Fact.GLOBALS)
            .withExample("proxy_conditions:\n  - global: \"event = open\""));
         this.add(new Leaf("online", Scope.PROXY, ValueKind.TEXT_OR_LIST, "", "this player is on the network now, or one of a list; a hidden player does not count", List.of())
            .checkedBy((ProxyHandler)MoreConditions::onlineForProxy, Fact.OTHERS)
            .withExample("proxy_conditions:\n  - online: [Alex, Steve]"));
         this.add(new Leaf("online_with", Scope.PROXY, ValueKind.TEXT_OR_LIST, "", "somebody with this permission is on the network now, or with one of a list; hidden players do not count", List.of())
            .checkedBy((ProxyHandler)MoreConditions::onlineWithForProxy, Fact.OTHERS)
            .withExample("proxy_conditions:\n  - online_with: network.staff"));
         this.leafLabel("server", "is on server", "is not on server");
         this.leafSuggestions("server", "servers");
         this.leafLabel("permission", "has permission", "does not have permission");
         this.leafLabel("first_join", "is joining for the first time", "is not joining for the first time");
         this.leafLabel("auth_method", "logged in with", "did not log in with");
         this.leafLabel("username", "has a name matching", "has a name not matching");
         this.leafLabel("online_players", "online players are", "online players are not");
         this.leafLabel("var", "has the variable", "does not have the variable");
         this.leafLabel("time", "it is between", "it is not between");
         this.leafLabel("chance", "wins a draw of", "does not win a draw of");
         this.leafLabel("client_version", "plays on version", "does not play on version");
         this.leafLabel("run_count", "ran a trigger", "did not run a trigger");
         this.leafLabel("locale", "plays in language", "does not play in language");
         this.leafLabel("client_brand", "uses the client", "does not use the client");
         this.leafLabel("server_online", "players are on server", "players are not on server");
         this.leafLabel("last_seen", "was last here", "was not last here");
         this.leafLabel("compare", "it is true that", "it is not true that");
         this.leafLabel("online_for", "has been online for", "has not been online for");
         this.leafLabel("playtime", "has played for", "has not played for");
         this.leafLabel("afk", "has done nothing for", "has not done nothing for");
         this.leafLabel("world", "is in the world", "is not in the world");
         this.leafLabel("game_mode", "plays in the mode", "does not play in the mode");
         this.leafLabel("health", "has a health", "does not have a health");
         this.leafLabel("ping", "has a ping", "does not have a ping");
         this.leafLabel("hostname", "uses the address", "does not use the address");
         this.leafLabel("online_mode", "has a bought account", "does not have a bought account");
         this.leafLabel("date", "it is the day", "it is not the day");
         this.leafLabel("global", "the network has the variable", "the network does not have the variable");
         this.leafLabel("online", "somebody is online called", "nobody is online called");
         this.leafSuggestions("online", "players");
         this.leafLabel("online_with", "somebody is online with the permission", "nobody is online with the permission");
         return this;
      }

      public ConditionRegistry build() {
         Map<Scope, Map<String, Leaf>> map = new LinkedHashMap<>();
         for (Scope scope : Scope.values()) {
            map.put(scope, new LinkedHashMap<>());
         }

         for (Leaf leaf : this.collected) {
            if (this.groups.contains(operatorOf(leaf.id()))) {
               throw new IllegalStateException("condition leaf '" + leaf.id() + "' collides with a group operator");
            }

            if (map.get(leaf.scope()).putIfAbsent(leaf.id(), leaf) != null) {
               throw new IllegalStateException("duplicate " + leaf.scope().name().toLowerCase(Locale.ROOT) + " condition '" + leaf.id() + "'");
            }
         }

         Map<Scope, Integer> depth = new LinkedHashMap<>();
         for (Scope scope : Scope.values()) {
            int limit = this.maxDepth.getOrDefault(scope, 8);
            if (limit < 1) {
               throw new IllegalStateException("the " + scope + " nesting limit must be at least 1");
            }

            depth.put(scope, limit);
         }

         return new ConditionRegistry(map, this.groups, this.groupLabels, this.leafLabels, this.leafSuggestions, depth);
      }
   }

   public Leaf find(Scope scope, String id) {
      return id == null ? null : this.leaves.get(scope).get(normalise(id));
   }

   public boolean isGroup(String id) {
      return id != null && this.groups.contains(operatorOf(id));
   }

   /** Whether {@code id} is a valid condition name in the scope: one of its leaves, or a group operator. */
   public boolean isKnown(Scope scope, String id) {
      return this.find(scope, id) != null || this.isGroup(id);
   }

   public List<String> leafIds(Scope scope) {
      return List.copyOf(this.leaves.get(scope).keySet());
   }

   public List<Leaf> leaves(Scope scope) {
      return List.copyOf(this.leaves.get(scope).values());
   }

   /** The editor phrase of a condition, positive or negated; built from the id when none was given. */
   public String leafLabel(String id, boolean negated) {
      String key = normalise(id);
      List<String> words = this.leafLabels.get(key);
      if (words == null) {
         String plain = key.replace('_', ' ');
         return negated ? "not " + plain : plain;
      }

      return words.get(negated ? 1 : 0);
   }

   /** The editor label of a group operator; the id itself when none was given. */
   public String groupLabel(String operator) {
      List<String> pair = this.groupLabels.get(operatorOf(operator));
      return pair == null ? operator : pair.get(0);
   }

   public List<String> groups() {
      return this.groups;
   }

   /** The names the parser lists as valid: the scope's leaves, then the group operators. */
   public List<String> names(Scope scope) {
      List<String> names = new ArrayList<>(this.leafIds(scope));
      names.addAll(this.groups);
      return List.copyOf(names);
   }

   public int maxDepth(Scope scope) {
      return this.maxDepth.get(scope);
   }

   // ---- the chat value grammar, per value kind ---------------------------------------------------------

   /**
    * Turns the text a chat or form user typed for a leaf into the value to store. This is a grammar only: the parser
    * still validates the stored value. Throws {@link IllegalArgumentException} with a plain message for text that fits
    * no form of the kind.
    */
   public Object decode(Scope scope, String id, String text) {
      Leaf leaf = this.find(scope, id);
      if (leaf == null) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.conditionValidUseGroup", "id", id, "scope", scope.name().toLowerCase(Locale.ROOT), "valid", String.join(", ", this.leafIds(scope)), "groups", String.join("/", this.groups)));
      }

      String value = text == null ? "" : text;
      return switch (leaf.kind()) {
         case BOOLEAN -> decodeBoolean(value);
         case COUNT_OR_RANGE -> decodeCount(value);
         case TEXT_OR_LIST -> {
            List<String> parts = new ArrayList<>();
            for (String part : value.split("[,\\s]+")) {
               if (!part.isBlank()) {
                  parts.add(part.trim());
               }
            }

            yield parts.size() == 1 ? parts.get(0) : parts;
         }
         case TEXT -> value.trim();
      };
   }

   private static Object decodeBoolean(String value) {
      String text = value.trim().toLowerCase(Locale.ROOT);
      if (text.equals("true") || text.equals("yes") || text.equals("on")) {
         return true;
      }

      if (text.equals("false") || text.equals("no") || text.equals("off")) {
         return false;
      }

      throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.trueFalse", "value", value));
   }

   private static Object decodeCount(String value) {
      String text = value.trim();
      if (text.matches("\\d+")) {
         return Integer.parseInt(text);
      }

      Map<String, Object> bounds = new LinkedHashMap<>();
      for (String part : text.split("[, ]+")) {
         String[] pair = part.split("[=:]", 2);
         if (pair.length != 2 || (!pair[0].trim().equals("min") && !pair[0].trim().equals("max"))) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.onlinePlayersNeedsNumberMin", "value", value));
         }

         try {
            bounds.put(pair[0].trim(), Integer.parseInt(pair[1].trim()));
         } catch (NumberFormatException e) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.onlinePlayersBoundWholeNumber", "part", part));
         }
      }

      if (bounds.isEmpty()) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.conditionRegistry.onlinePlayersNeedsNumberMin", "value", value));
      }

      return bounds;
   }

   /** M43e: conditions whose words are a sentence without "the player": they are about the clock, the network or somebody else. */
   private static final Set<String> SPEAK_FOR_THEMSELVES = Set.of("time", "date", "compare", "global", "online", "online_with", "online_players", "server_online", "server_up", "maintenance", "maintenance_server");

   /** The browser's view of the vocabulary: per scope its leaves with their shape, the groups and the depth limit. */
   public Map<String, Object> describe() {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Scope scope : Scope.values()) {
         Map<String, Object> entry = new LinkedHashMap<>();
         List<Map<String, Object>> list = new ArrayList<>();
         for (Leaf leaf : this.leaves(scope)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", leaf.id());
            item.put("kind", leaf.kind().name().toLowerCase(Locale.ROOT));
            item.put("default", leaf.defaultValue());
            item.put("help", leaf.help());
            item.put("options", leaf.options());
            List<String> words = this.leafLabels.getOrDefault(leaf.id(), List.of(leaf.id().replace('_', ' '), "not " + leaf.id().replace('_', ' ')));
            item.put("label", words.get(0));
            item.put("negLabel", words.get(1));
            item.put("suggest", this.leafSuggestions.getOrDefault(leaf.id(), ""));
            item.put("requires", leaf.requires());
            if (SPEAK_FOR_THEMSELVES.contains(leaf.id())) {
               item.put("alone", true);
            }

            list.add(item);
         }

         entry.put("leaves", list);
         entry.put("groups", this.groups);
         Map<String, Object> groupInfo = new LinkedHashMap<>();
         this.groupLabels.forEach((id, pair) -> groupInfo.put(id, Map.of("label", pair.get(0), "help", pair.get(1))));
         entry.put("groupInfo", groupInfo);
         // Who the sentence is about: player conditions read "The player is on server …"; proxy ones name their subject.
         entry.put("subject", scope == Scope.PLAYER ? "the player" : "");
         entry.put("maxDepth", this.maxDepth(scope));
         entry.put("limits", ConditionLimits.asMap());
         out.put(scope.name().toLowerCase(Locale.ROOT), entry);
      }

      return out;
   }

   /**
    * The operator a word of the file stands for, or the word itself. {@code one} is {@code xor} as well: 1.16.0 knew no other word
    * for it, so it is read for good. Whoever writes a tree back keeps the word that stood there.
    */
   public static String operatorOf(String word) {
      String id = normalise(word);
      return id.equals("one") ? "xor" : id;
   }

   public static String normalise(String id) {
      return id == null ? "" : id.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
   }
}
