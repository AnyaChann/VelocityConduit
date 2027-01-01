package com.bachcter.velocityconduit.triggers;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The single source of truth for trigger events (M13F F5): stable id, display order, execution context and the
 * capabilities that make settings such as {@code every}, {@code at} or {@code from} applicable.
 *
 * <p>The parser ({@code TriggerFactory}) and the editor ({@code TriggerSchema}) both ask this registry, so a capability
 * can never reveal a setting the parser ignores: they read the same data. {@link TriggerType} stays the runtime
 * identity (listeners and dispatch key on it) and every registered event names exactly one of its constants.
 *
 * <p>Gate A: an immutable instance, collected in a {@link Builder} and frozen by {@link Builder#build()}; duplicate
 * ids or runtime tags fail the build. Registration order is the display order.
 */
public final class TriggerEventRegistry {
   /** Which runtime context a trigger run has, independently of the event's other behaviour. */
   public enum ExecutionContext {
      PLAYER,
      PROXY,
      /** The context is selected by the trigger's {@code scope} setting. */
      SCOPE
   }

   /** Reusable behaviour contracts that make the corresponding settings applicable to an event. */
   public enum Capability {
      INTERVAL,
      SCHEDULE,
      SERVER_SWITCH,
      /** The event supports the configurable {@code scope} setting; implied by {@link ExecutionContext#SCOPE}. */
      SCOPE,
      /** A trigger listening to it can be started by another trigger ({@code then}, {@code run_trigger}). */
      CHAIN_TARGET,
      /** Something outside the trigger system starts it, so it is where a chain begins and its depth is checked. */
      EVENT_SOURCE,
      /** The {@code auth_method} placeholder and condition carry a value for runs started by this event. */
      AUTH_METHOD_VALUE,
      /** The player is already leaving, so permission and server conditions may not be answerable. */
      PLAYER_LEAVING,
      /** Fires at the same moment as another event with this capability, so listing both runs the actions twice. */
      SHARED_JOIN_MOMENT,
      /** M17F: a player's command; 'commands', 'cancel' and 'arguments' apply. */
      COMMAND,
      /** M17F.2: a player's answer to a resource pack; 'pack_status' applies. */
      RESOURCE_PACK,
      /** M17i: the event can be stopped by a trigger with 'cancel: true'. */
      CANCELLABLE,
      /** M37: no other event can be listed with it. */
      STANDALONE,
      /** M37: the trigger needs at least one entry in 'conditions' (M43e: in 'proxy_conditions' when it runs for the proxy). */
      NEEDS_CONDITIONS,
      /** M43e: the player's game cannot show anything yet. */
      NOT_YET_IN,
      /** M43e: a message in the chat; 'words' applies. */
      CHAT,
      /** M43e: a plugin's message; 'channel' applies. */
      PLUGIN_MESSAGE,
      /** M43e: a player's cookie; 'cookie' applies. */
      COOKIE,
      /** M43e: an entry of a game's server list; only the action 'motd' does something. */
      SERVER_LIST,
      /** M43f: a player who is away from the keyboard; 'after' applies. */
      AFK
   }

   /**
    * One registered event.
    *
    * @param id           the normalised id used in YAML ({@code first_join})
    * @param runtime      the runtime tag the listeners and the dispatcher use
    * @param context      the execution context
    * @param capabilities what the event enables; {@code SCOPE} is added for a selectable context
    * @param note         an optional event-specific help or availability note
    */
   /**
    * How the editor names an event to a person: a short label, one sentence on when it fires, and the group it is listed
    * under. Presentation only; the parser and runtime never read it.
    */
   public record Presentation(String label, String description, String group, String source) {
      public Presentation {
         label = label == null ? "" : label;
         description = description == null ? "" : description;
         group = group == null || group.isBlank() ? "Other" : group;
         source = source == null || source.isBlank() ? PROXY_SOURCE : source;
      }

      public Presentation(String label, String description, String group) {
         this(label, description, group, null);
      }
   }

   /**
    * Where an event comes from, as the editor's top-level heading: the proxy itself unless an integration (or another
    * source) says otherwise with {@link Event#from}. Each integration lists its own events under its own name, so two
    * plugins that both report a login never share an event.
    */
   public static final String PROXY_SOURCE = "Velocity proxy";

   /**
    * Events that used to exist under another id. The loader names the replacements when a trigger still lists one, so
    * an upgrade says what to change instead of only "unknown event".
    */
   private static final Map<String, List<String>> RENAMED = Map.of(
      "auth_success", List.of("veloauth_auth_success", "online_mode_auth_success", "external_auth_success"));

   /** The ids that replaced a removed event id, or an empty list when {@code id} was never an event. */
   public static List<String> replacedBy(String id) {
      return id == null ? List.of() : RENAMED.getOrDefault(normalise(id), List.of());
   }

   /**
    * @param requires the id of the integration (see {@code IntegrationManager}) this event needs in order to ever fire, or
    *                 empty when the proxy itself raises it. Used to warn about triggers whose integration is not active.
    * @param example  M17c: one whole trigger definition that listens to this event, for the Wiki (not translated)
    */
   public record Event(String id, TriggerType runtime, ExecutionContext context, Set<Capability> capabilities, String note,
                       Presentation presentation, String requires, String example, List<String> provides) {
      /** Every part but M17g's {@code provides}: the values ({@code %name%}) this event fills for its actions. */
      public Event(String id, TriggerType runtime, ExecutionContext context, Set<Capability> capabilities, String note,
                   Presentation presentation, String requires, String example) {
         this(id, runtime, context, capabilities, note, presentation, requires, example, List.of());
      }

      public Event(String id, TriggerType runtime, ExecutionContext context, Set<Capability> capabilities, String note,
                   Presentation presentation, String requires) {
         this(id, runtime, context, capabilities, note, presentation, requires, "");
      }

      public Event(String id, TriggerType runtime, ExecutionContext context, Set<Capability> capabilities, String note) {
         this(id, runtime, context, capabilities, note, null, "");
      }

      public Event(String id, TriggerType runtime, ExecutionContext context, Set<Capability> capabilities, String note,
                   Presentation presentation) {
         this(id, runtime, context, capabilities, note, presentation, "");
      }

      public Event {
         id = normalise(id);
         if (id.isEmpty()) {
            throw new IllegalArgumentException("a trigger event id is required");
         }

         if (runtime == null || context == null) {
            throw new IllegalArgumentException("trigger event '" + id + "' needs a runtime tag and an execution context");
         }

         EnumSet<Capability> declared = EnumSet.noneOf(Capability.class);
         if (capabilities != null) {
            declared.addAll(capabilities);
         }

         if (context == ExecutionContext.SCOPE) {
            declared.add(Capability.SCOPE);
         }

         capabilities = Collections.unmodifiableSet(declared);
         note = note == null ? "" : note;
         requires = requires == null ? "" : requires.trim().toLowerCase(java.util.Locale.ROOT);
         example = example == null ? "" : example.strip();
         provides = provides == null ? List.of() : List.copyOf(provides);
         if (presentation == null || presentation.label().isBlank()) {
            presentation = new Presentation(id, presentation == null ? "" : presentation.description(),
               presentation == null ? null : presentation.group(), presentation == null ? null : presentation.source());
         }
      }

      /** A copy with the editor's label, description and group. */
      public Event shown(String label, String description, String group) {
         return new Event(this.id, this.runtime, this.context, this.capabilities, this.note,
            new Presentation(label, description, group, this.presentation == null ? null : this.presentation.source()), this.requires, this.example, this.provides);
      }

      /** A copy listed under {@code source} (the integration or feature that raises it) instead of the proxy. */
      public Event from(String source) {
         Presentation now = this.presentation;
         return new Event(this.id, this.runtime, this.context, this.capabilities, this.note,
            new Presentation(now == null ? "" : now.label(), now == null ? "" : now.description(), now == null ? null : now.group(), source), this.requires, this.example, this.provides);
      }

      /** A copy that declares the integration it needs. */
      public Event needing(String integrationId) {
         return new Event(this.id, this.runtime, this.context, this.capabilities, this.note, this.presentation, integrationId, this.example, this.provides);
      }

      /** M17c: a copy with its documented example (a whole trigger definition). */
      public Event withExample(String yaml) {
         return new Event(this.id, this.runtime, this.context, this.capabilities, this.note, this.presentation, this.requires, yaml, this.provides);
      }

      /** M17g: a copy that declares the values ({@code %name%}, without the %) this event fills for its actions. */
      public Event providing(String... values) {
         return new Event(this.id, this.runtime, this.context, this.capabilities, this.note, this.presentation, this.requires, this.example, List.of(values));
      }

      public static Event of(String id, TriggerType runtime, ExecutionContext context, Capability... capabilities) {
         Set<Capability> set = EnumSet.noneOf(Capability.class);
         Collections.addAll(set, capabilities);
         return new Event(id, runtime, context, set, "");
      }
   }

   /**
    * An explicit execution context for a selected event set (design 8.6): either one resolved context or the list of
    * conflicts that stop it from resolving. The editor reports conflicts and never guesses which event wins.
    */
   public record Resolution(boolean proxyWide, List<Conflict> conflicts) {
      public Resolution {
         conflicts = List.copyOf(conflicts);
      }

      public boolean resolved() {
         return this.conflicts.isEmpty();
      }
   }

   /** One reason a selected event set has no single execution context; {@code field} is the trigger field to blame. */
   public record Conflict(String field, com.bachcter.velocityconduit.i18n.Text text) {
      /** The conflict in English. */
      public String message() {
         return this.text.english();
      }

   }

   private final Map<String, Event> events;
   private final Map<TriggerType, Event> byRuntime;

   private TriggerEventRegistry(Map<String, Event> events) {
      this.events = Collections.unmodifiableMap(new LinkedHashMap<>(events));
      Map<TriggerType, Event> runtime = new LinkedHashMap<>();
      events.values().forEach(event -> runtime.put(event.runtime(), event));
      this.byRuntime = Collections.unmodifiableMap(runtime);
   }

   public static Builder builder() {
      return new Builder();
   }

   public static Builder builtInBuilder() {
      return new Builder().addBuiltIns();
   }

   public static TriggerEventRegistry builtIn() {
      return builtInBuilder().build();
   }

   public static final class Builder {
      private final List<Event> collected = new ArrayList<>();

      private Builder() {
      }

      public Builder add(Event event) {
         if (event == null) {
            throw new IllegalArgumentException("a trigger event is required");
         }

         this.collected.add(event);
         return this;
      }

      /**
       * Adds an event right after the one with id {@code anchor} (at the end when there is none), so an integration's
       * event keeps the position the editor has always shown it in.
       */
      public Builder addAfter(String anchor, Event event) {
         if (event == null) {
            throw new IllegalArgumentException("a trigger event is required");
         }

         String wanted = normalise(anchor);
         int at = this.collected.size();
         for (int i = 0; i < this.collected.size(); i++) {
            if (this.collected.get(i).id().equals(wanted)) {
               at = i + 1;
               break;
            }
         }

         this.collected.add(at, event);
         return this;
      }

      /** Every event the plugin ships: the core ones plus what the shipped integrations declare (VeloAuth's login event). */
      public Builder addBuiltIns() {
         this.addCore();
         com.bachcter.velocityconduit.integration.VeloAuthIntegration.declareEvents(this);
         // M33: the built-in plugin integrations' events, at the end, as production adds them
         com.bachcter.velocityconduit.integration.PluginApiIntegration.declareEvents(this);
         return this;
      }

      /** The events the proxy itself raises, in the order the editor offers them; no integration's events. */
      public Builder addCore() {
         ExecutionContext player = ExecutionContext.PLAYER;
         // M17g: the player events in two groups, so neither list grows long
         String players = "Joining and leaving";
         String playing = "While playing";
         String timer = "On a timer";
         String called = "Started by another trigger";
         this.add(Event.of("join", TriggerType.JOIN, player, Capability.EVENT_SOURCE, Capability.SHARED_JOIN_MOMENT)
            .shown("A player joins", "Every time a player connects to the network.", players)
            .withExample("welcome-back:\n  on: join\n  actions:\n    - type: message\n      message: \"<green>Welcome back, %player_name%!\""));
         this.add(Event.of("first_join", TriggerType.FIRST_JOIN, player, Capability.EVENT_SOURCE, Capability.SHARED_JOIN_MOMENT)
            .shown("A player joins for the first time", "Only the first time a player ever connects.", players)
            .withExample("first-welcome:\n  on: first_join\n  actions:\n    - type: title\n      title: \"<gold>Welcome to the network\""));
         this.add(Event.of("login", TriggerType.LOGIN, player, Capability.NOT_YET_IN, Capability.EVENT_SOURCE)
            .shown("A player wants to come in", "When the proxy knows who somebody is, before they are let in. A 'kick' action turns them away, and its message is what they read. Nothing else can be shown to them yet: for that there is 'A player joins'.", players)
            .withExample("members-only:\n  on: login\n  conditions:\n    - not:\n        - permission: network.member\n  actions:\n    - type: kick\n      message: \"<red>The network opens on Friday at 8 pm.\""));
         this.add(Event.of("first_server", TriggerType.FIRST_SERVER, player, Capability.EVENT_SOURCE)
            .shown("A player gets their first server", "When the proxy looks for the first server of somebody who comes in. The first 'connect' action says which one it is; one that does not answer is left out. The actions run once the player is there. Without a 'connect', Velocity decides.", players)
            .withExample("new-players-first:\n  on: first_server\n  conditions:\n    - first_join: true\n  actions:\n    - type: connect\n      server: [tutorial-1, tutorial-2]\n      pick: fewest"));
         this.add(Event.of("transferred", TriggerType.TRANSFERRED, player, Capability.EVENT_SOURCE)
            .shown("A player comes from another network", "When somebody joins through a transfer from another address (Minecraft 1.20.5 and newer). Runs right after 'A player joins'.", players)
            .withExample("from-afar:\n  on: transferred\n  actions:\n    - type: message\n      message: \"<green>Welcome over here, %player_name%!\""));
         this.add(Event.of("cookie", TriggerType.COOKIE, player, Capability.COOKIE, Capability.EVENT_SOURCE)
            .shown("A player's cookie is read", "As a player joins, their game is asked what the cookie named in 'cookie' holds: another network, or the action 'set_cookie', may have left one there. %cookie_value% is its text, empty when there is none or the game is older than 1.20.5.", players)
            .withExample("back-where-they-were:\n  on: cookie\n  cookie: \"mynetwork:origin\"\n  conditions:\n    - compare: \"%cookie_value% = survival\"\n  actions:\n    - type: connect\n      server: survival").providing("cookie_value"));
         this.add(Event.of("server_switch", TriggerType.SERVER_SWITCH, player, Capability.SERVER_SWITCH, Capability.EVENT_SOURCE)
            .shown("A player changes server", "When a player moves to another backend server.", playing)
            .withExample("switch-notice:\n  on: server_switch\n  from: lobby\n  to: [survival, creative]\n  actions:\n    - type: actionbar\n      message: \"<aqua>Now on %server_name%\""));
         this.add(Event.of("server_connect", TriggerType.SERVER_CONNECT, player, Capability.SERVER_SWITCH, Capability.CANCELLABLE, Capability.EVENT_SOURCE)
            .shown("A player is about to change server", "Before a player moves to another server, while they are still on the old one. With 'cancel: true' the trigger can stop the move. Not for the first server of a visit.", playing)
            .withExample("vip-only:\n  on: server_connect\n  to: vip\n  cancel: true\n  conditions:\n    - not:\n        - permission: network.vip\n  actions:\n    - type: message\n      message: \"<red>%target_server% is for VIP players.\"").providing("target_server"));
         this.add(Event.of("disconnect", TriggerType.DISCONNECT, player, Capability.EVENT_SOURCE, Capability.PLAYER_LEAVING)
            .shown("A player leaves", "When a player disconnects from the network.", players)
            .withExample("goodbye:\n  on: disconnect\n  actions:\n    - type: broadcast\n      message: \"<gray>%player_name% left the network\""));
         // One login event per source (the proxy's own online-mode check here, the console command's below, VeloAuth's in
         // VeloAuthIntegration), so a trigger names the source it trusts and a new login plugin adds an event of its own.
         this.add(Event.of("online_mode_auth_success", TriggerType.ONLINE_MODE_AUTH_SUCCESS, player, Capability.EVENT_SOURCE, Capability.AUTH_METHOD_VALUE)
            .shown("A player is verified by Mojang", "When the proxy runs in online mode and Mojang has verified the player's account, as the player joins. Needs integrations.online-mode-auth: true; %auth_method% is premium.", players)
            .withExample("premium-welcome:\n  on: online_mode_auth_success\n  actions:\n    - type: message\n      message: \"<green>Verified account, welcome %player_name%\""));
         this.add(Event.of("external_auth_success", TriggerType.EXTERNAL_AUTH_SUCCESS, player, Capability.EVENT_SOURCE, Capability.AUTH_METHOD_VALUE)
            .shown("A login plugin reports a login", "When any other login plugin runs the console command /velocityconduit auth after a player logs in, naming the player and optionally a method and a server. %auth_method% is what the command named (external by default).", "Logins")
            .from("Other login plugins")
            .withExample("login-welcome:\n  on: external_auth_success\n  actions:\n    - type: message\n      message: \"<green>Signed in with %auth_method%\""));
         this.add(Event.of("kicked", TriggerType.KICKED, player, Capability.EVENT_SOURCE)
            .shown("A server kicks a player", "When a backend server kicks a player or refuses them. Velocity may then send them to another server or disconnect them. %kicked_from% names the server, %kick_reason% is its message as plain text.", playing)
            .withExample("kicked-notice:\n  on: kicked\n  conditions:\n    - not:\n        - server: lobby\n  actions:\n    - type: message\n      message: \"<red>%kicked_from% sent you away: %kick_reason%\"").providing("kicked_from", "kick_reason"));
         this.add(Event.of("server_stopped", TriggerType.SERVER_STOPPED, player, Capability.EVENT_SOURCE)
            .shown("A player's server stops", "When the server a player is on stops or crashes; not when it kicks them. The first 'connect' action says where they go instead of being disconnected, and the actions run once they are there. Without one, Velocity decides. %stopped_server% names the server that stopped; the 'server' condition still sees it.", playing)
            .withExample("back-to-lobby:\n  on: server_stopped\n  actions:\n    - type: connect\n      server: [lobby-1, lobby-2]\n      pick: fewest\n    - type: message\n      message: \"<yellow>%stopped_server% is restarting. You are back in the lobby.\"").providing("stopped_server"));
         this.add(Event.of("command", TriggerType.COMMAND, player, Capability.COMMAND, Capability.CANCELLABLE, Capability.EVENT_SOURCE)
            .shown("A player runs a command", "When a player types a command, before it runs. With 'cancel: true' the trigger can stop it.", playing)
            .withExample("no-spawn-in-arena:\n  on: command\n  commands: [spawn]\n  cancel: true\n  conditions:\n    - server: arena\n  actions:\n    - type: message\n      message: \"<red>/spawn is disabled in the arena.\"").providing("command", "command_args"));
         this.add(Event.of("command_done", TriggerType.COMMAND_DONE, player, Capability.COMMAND, Capability.EVENT_SOURCE)
            .shown("A player's command is done", "When a command that a player typed has been carried out. %command_result% says how it went: done, wrong (typed in a way it does not know), failed, or server when a server behind the proxy takes care of it.", playing)
            .withExample("after-the-vote:\n  on: command_done\n  commands: [vote]\n  actions:\n    - type: message\n      message: \"<gray>Thank you for supporting us!\"").providing("command", "command_args", "command_result"));
         this.add(Event.of("chat", TriggerType.CHAT, player, Capability.CHAT, Capability.EVENT_SOURCE)
            .shown("A player writes in the chat", "When a player writes a message, no command. 'words' picks the messages with certain words. %chat_message% is what they wrote. The message itself goes on as it is: this event only listens.", playing)
            .withExample("how-to-join:\n  on: chat\n  words: [\"ip\", \"how do i join\"]\n  cooldown: 1m\n  actions:\n    - type: message\n      message: \"<aqua>The address is <white>play.example.com\"").providing("chat_message"));
         this.add(Event.of("resource_pack", TriggerType.RESOURCE_PACK, player, Capability.RESOURCE_PACK, Capability.EVENT_SOURCE)
            .shown("A player answers a resource pack", "When a player has loaded, declined or failed to load a resource pack, or it was discarded. %pack_status% says which; 'pack_status' picks the answers to react to.", playing)
            .withExample("pack-declined:\n  on: resource_pack\n  pack_status: [declined, failed]\n  actions:\n    - type: message\n      message: \"<yellow>Without the pack some items look wrong (%pack_status%).\"").providing("pack_status"));
         this.add(Event.of("locale_change", TriggerType.LOCALE_CHANGE, player, Capability.EVENT_SOURCE)
            .shown("A player changes language", "When a player switches their client to another language while online. %player_locale% is the new one, %previous_locale% the old one.", playing)
            .withExample("language-hint:\n  on: locale_change\n  conditions:\n    - locale: vi\n  actions:\n    - type: message\n      message: \"<green>Plugin messages now follow your language (%previous_locale% -> %player_locale%)\"").providing("previous_locale"));
         this.add(Event.of("brand_received", TriggerType.BRAND_RECEIVED, player, Capability.EVENT_SOURCE)
            .shown("A player's client says what it is", "When the player's client reports its brand (vanilla, fabric, forge …), usually just after the join. Use it with the client_brand condition, which may still be empty at join.", playing)
            .withExample("fabric-hint:\n  on: brand_received\n  conditions:\n    - client_brand: fabric\n  actions:\n    - type: message\n      message: \"<gray>Fabric detected: %proxy_client_brand%\""));
         this.add(Event.of("afk", TriggerType.AFK, player, Capability.AFK, Capability.EVENT_SOURCE)
            .shown("A player is away", "When a player has neither moved nor looked around for a time, nor clicked, written or typed a command. 'after' says for how long (5m unless it is set).", playing)
            .withExample("away:\n  on: afk\n  after: 10m\n  conditions:\n    - not:\n        - server: lobby\n  actions:\n    - type: message\n      message: \"<gray>You were away, so we took you to the lobby.\"\n    - type: connect\n      server: lobby").providing("afk_for"));
         this.add(Event.of("back", TriggerType.BACK, player, Capability.AFK, Capability.EVENT_SOURCE)
            .shown("A player is back", "When a player who had been away does something again. 'after' says for how long they must have been away (5m unless it is set), %afk_for% how long it was.", playing)
            .withExample("welcome-back:\n  on: back\n  after: 10m\n  actions:\n    - type: actionbar\n      message: \"<green>Welcome back! You were away for %afk_for%.\"").providing("afk_for"));
         this.add(Event.of("plugin_message", TriggerType.PLUGIN_MESSAGE, player, Capability.PLUGIN_MESSAGE, Capability.EVENT_SOURCE)
            .shown("A plugin on a server sends a message", "When a plugin on a server behind the proxy sends something on the channel named in 'channel', through one of its players. %plugin_data% is all of it as text, %plugin_data_1% to %plugin_data_5% are the first texts in it. What a player's own game sends does not count.", playing)
            .withExample("arena-won:\n  on: plugin_message\n  channel: \"myplugin:events\"\n  conditions:\n    - compare: \"%plugin_data_1% = arena_won\"\n  actions:\n    - type: broadcast\n      message: \"<gold>%player_name% has won on %plugin_data_2%!\"").providing("plugin_data", "plugin_data_1", "plugin_data_2", "plugin_data_3", "plugin_data_4", "plugin_data_5"));
         String network = "The network";
         this.add(Event.of("server_registered", TriggerType.SERVER_REGISTERED, ExecutionContext.PROXY, Capability.EVENT_SOURCE)
            .shown("A server is added", "When a backend server is added to the proxy while it runs (by a plugin or a reload). Runs once for the whole proxy; %server% names it.", network)
            .withExample("server-added:\n  on: server_registered\n  actions:\n    - type: console_command\n      command: \"alert New server online: %server%\"").providing("server"));
         this.add(Event.of("server_unregistered", TriggerType.SERVER_UNREGISTERED, ExecutionContext.PROXY, Capability.EVENT_SOURCE)
            .shown("A server is removed", "When a backend server is removed from the proxy. Runs once for the whole proxy; %server% names it.", network)
            .withExample("server-removed:\n  on: server_unregistered\n  actions:\n    - type: broadcast\n      message: \"<gray>%server% is no longer part of the network\"").providing("server"));
         this.add(Event.of("server_started", TriggerType.SERVER_STARTED, ExecutionContext.PROXY, Capability.EVENT_SOURCE)
            .shown("A server comes up", "When a server that did not answer answers again. Runs once for the whole proxy; %server% names it. With such a trigger the servers are asked every 10 seconds, or as often as integrations.server-status says.", network)
            .withExample("survival-is-back:\n  on: server_started\n  proxy_conditions:\n    - compare: \"%server% = survival\"\n  actions:\n    - type: broadcast\n      message: \"<green>Survival is back! <click:run_command:'/server survival'><aqua>[Join]</aqua></click>\"").providing("server"));
         this.add(Event.of("server_down", TriggerType.SERVER_DOWN, ExecutionContext.PROXY, Capability.EVENT_SOURCE)
            .shown("A server goes down", "When a server has not answered twice in a row. Runs once for the whole proxy; %server% names it. For what becomes of the players who are on it, use 'A player's server stops'.", network)
            .withExample("tell-staff:\n  on: server_down\n  actions:\n    - type: message\n      to: permission:network.staff\n      message: \"<red>%server% does not answer any more.\"").providing("server"));
         this.add(Event.of("server_list", TriggerType.SERVER_LIST, ExecutionContext.PROXY, Capability.STANDALONE, Capability.SERVER_LIST, Capability.EVENT_SOURCE)
            .shown("Somebody looks at the server list", "When a game shows the network in its server list. The first trigger whose conditions hold answers with its 'motd' action; other actions do nothing here. The answer is made once a second at most, however many ask. %hostname% is the address that was typed.", network)
            .withExample("our-line:\n  on: server_list\n  actions:\n    - type: motd\n      text:\n        - \"<gradient:#4CAF87:#8BD8BD><bold>My Network</bold></gradient> <gray>1.8 - 1.21\"\n        - \"<white>%proxy_total_players% are playing right now\"").providing("hostname"));
         this.add(Event.of("proxy_start", TriggerType.PROXY_START, ExecutionContext.PROXY, Capability.EVENT_SOURCE)
            .shown("The proxy starts", "Once, when the proxy has started and this plugin is ready. Runs once for the whole proxy.", network)
            .withExample("started:\n  on: proxy_start\n  actions:\n    - type: console_command\n      command: \"alert The network is up\""));
         this.add(Event.of("proxy_reload", TriggerType.PROXY_RELOAD, ExecutionContext.PROXY, Capability.EVENT_SOURCE)
            .shown("The proxy reloads", "When the proxy reloads its own configuration (velocity reload). Runs once for the whole proxy.", network)
            .withExample("reloaded:\n  on: proxy_reload\n  actions:\n    - type: broadcast\n      message: \"<gray>The proxy configuration was reloaded\"\n      view_permission: network.staff"));
         this.add(Event.of("proxy_shutdown", TriggerType.PROXY_SHUTDOWN, ExecutionContext.PROXY, Capability.EVENT_SOURCE)
            .shown("The proxy is shutting down", "Just before the proxy stops, while players are still online. Runs once for the whole proxy; delays after it may not finish. Needs Velocity 3.4.0 or newer.", network)
            .withExample("goodbye-all:\n  on: proxy_shutdown\n  actions:\n    - type: broadcast\n      message: \"<red>The network is restarting, see you in a minute!\""));
         this.add(Event.of("interval", TriggerType.INTERVAL, ExecutionContext.SCOPE, Capability.INTERVAL, Capability.EVENT_SOURCE)
            .shown("Repeatedly", "Again and again after a fixed time, for each player or once for the whole proxy.", timer)
            .withExample("reminder:\n  on: interval\n  every: 10m\n  actions:\n    - type: actionbar\n      message: \"<aqua>Type /rules to read the rules\""));
         this.add(Event.of("schedule", TriggerType.SCHEDULE, ExecutionContext.PROXY, Capability.SCHEDULE, Capability.EVENT_SOURCE)
            .shown("At set times", "At chosen times of day, optionally only on some days. Runs once for the whole proxy.", timer)
            .withExample("restart-warning:\n  on: schedule\n  at: \"03:55\"\n  days: [mon, thu]\n  actions:\n    - type: broadcast\n      message: \"<red>The network restarts in 5 minutes.\""));
         this.add(Event.of("conditions_met", TriggerType.CONDITIONS_MET, ExecutionContext.SCOPE, Capability.STANDALONE, Capability.NEEDS_CONDITIONS, Capability.EVENT_SOURCE)
            .shown("Its conditions become true", "Each time all its conditions become true for an online player, or when they join with them already true. A blank event: nothing else starts the trigger, so it needs 'conditions' and no other event can be listed with it. Looked at about once a second; it runs again only after a condition was false in between. With 'scope: proxy' and 'proxy_conditions' it looks at the network instead, and runs once for all of it.", "No event of its own")
            .withExample("arena-rules:\n  on: conditions_met\n  cooldown: 10m\n  conditions:\n    - server: arena\n    - not:\n        - permission: network.rules.read\n  actions:\n    - type: actionbar\n      message: \"<aqua>Type /rules to read the arena rules\""));
         this.add(Event.of("chain", TriggerType.CHAIN, player, Capability.CHAIN_TARGET, Capability.AUTH_METHOD_VALUE)
            .shown("Only when another trigger starts it", "Never fires by itself; another trigger starts it with 'After it runs' or a run_trigger action.", called)
            .withExample("welcome:\n  on: first_join\n  actions:\n    - type: title\n      title: \"<gold>Welcome\"\n  then: [show-rules]\nshow-rules:\n  on: chain\n  actions:\n    - type: message\n      message: \"<white>Please read the rules with /rules.\""));
         return this;
      }

      public TriggerEventRegistry build() {
         Map<String, Event> map = new LinkedHashMap<>();
         Set<TriggerType> runtime = EnumSet.noneOf(TriggerType.class);
         for (Event event : this.collected) {
            if (map.putIfAbsent(event.id(), event) != null) {
               throw new IllegalStateException("duplicate trigger event id '" + event.id() + "'");
            }

            if (!runtime.add(event.runtime())) {
               throw new IllegalStateException("trigger runtime tag " + event.runtime() + " is registered twice");
            }
         }

         return new TriggerEventRegistry(map);
      }
   }

   public Event find(String id) {
      return id == null ? null : this.events.get(normalise(id));
   }

   public Event of(TriggerType runtime) {
      return this.byRuntime.get(runtime);
   }

   /** The runtime tag of an id, or null when the id is not registered. */
   public TriggerType parse(String id) {
      Event event = this.find(id);
      return event == null ? null : event.runtime();
   }

   public boolean isKnown(String id) {
      return this.find(id) != null;
   }

   /** The ids in display order. */
   public List<String> ids() {
      return List.copyOf(this.events.keySet());
   }

   /** The ids as the parser's "valid triggers" text lists them. */
   public String validText() {
      return String.join(", ", this.events.keySet());
   }

   public Collection<Event> all() {
      return this.events.values();
   }

   // ---- queries by id (editor) and by runtime tag (parser), both answered from the same data ------------

   public boolean hasCapability(Set<String> ids, Capability capability) {
      for (String id : ids) {
         Event event = this.find(id);
         if (event != null && event.capabilities().contains(capability)) {
            return true;
         }
      }

      return false;
   }

   public boolean hasCapabilityOf(Set<TriggerType> types, Capability capability) {
      for (TriggerType type : types) {
         Event event = this.byRuntime.get(type);
         if (event != null && event.capabilities().contains(capability)) {
            return true;
         }
      }

      return false;
   }

   /** The ids among {@code ids} that have the capability, in display order. */
   public List<String> withCapability(Set<String> ids, Capability capability) {
      List<String> found = new ArrayList<>();
      for (Event event : this.events.values()) {
         if (event.capabilities().contains(capability) && ids.contains(event.id())) {
            found.add(event.id());
         }
      }

      return found;
   }

   /** Like {@link #withCapability} for runtime tags. */
   public List<String> withCapabilityOf(Set<TriggerType> types, Capability capability) {
      Set<String> ids = new LinkedHashSet<>();
      types.forEach(type -> ids.add(type.id));
      return this.withCapability(ids, capability);
   }

   /** Whether any selected event has a fixed proxy context (rather than a selectable one). */
   public boolean hasFixedProxyContext(Set<String> ids) {
      for (String id : ids) {
         Event event = this.find(id);
         if (event != null && event.context() == ExecutionContext.PROXY) {
            return true;
         }
      }

      return false;
   }

   public boolean hasFixedProxyContextOf(Set<TriggerType> types) {
      for (TriggerType type : types) {
         Event event = this.byRuntime.get(type);
         if (event != null && event.context() == ExecutionContext.PROXY) {
            return true;
         }
      }

      return false;
   }

   /** Whether the selected events (and scope) run without a player. */
   public boolean isProxyWide(Set<String> ids, String scope) {
      boolean proxyScope = "proxy".equalsIgnoreCase(String.valueOf(scope).trim());
      for (String id : ids) {
         Event event = this.find(id);
         if (event == null) {
            continue;
         }

         if (event.context() == ExecutionContext.PROXY || (event.context() == ExecutionContext.SCOPE && proxyScope)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Resolves a selected event set into one explicit context, or names what contradicts: a proxy-wide trigger listens
    * to exactly one event, a standalone event has no other beside it, and an event with a fixed proxy context cannot be
    * forced to {@code scope: player}.
    */
   public Resolution resolve(Set<String> ids, String scope) {
      List<Conflict> conflicts = new ArrayList<>();
      boolean proxyWide = this.isProxyWide(ids, scope);
      if (proxyWide && ids.size() > 1) {
         conflicts.add(new Conflict("on", com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEvents.proxyOneEvent", "events", String.join(", ", new LinkedHashSet<>(ids)))));
      }

      if (!proxyWide && ids.size() > 1) {
         List<String> alone = this.withCapability(ids, Capability.STANDALONE);
         if (!alone.isEmpty()) {
            conflicts.add(new Conflict("on", com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEvents.standaloneEvent", "event", alone.get(0))));
         }
      }

      if (this.hasFixedProxyContext(ids) && "player".equalsIgnoreCase(String.valueOf(scope).trim())) {
         conflicts.add(new Conflict("scope", com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEvents.alwaysProxy")));
      }

      return new Resolution(proxyWide, conflicts);
   }

   /** Whether one trigger can listen to all of these. */
   public boolean together(Set<String> ids, String scope) {
      return this.resolve(ids, scope).conflicts().isEmpty();
   }

   /** Execution-context metadata for the browser, keyed by event id in display order. */
   public Map<String, String> contexts() {
      Map<String, String> contexts = new LinkedHashMap<>();
      this.events.values().forEach(event -> contexts.put(event.id(), event.context().name().toLowerCase(Locale.ROOT)));
      return Collections.unmodifiableMap(contexts);
   }

   /** Label, description and group per event id, in display order, for the editor. */
   public Map<String, Map<String, String>> presentations() {
      Map<String, Map<String, String>> out = new LinkedHashMap<>();
      this.events.values().forEach(event -> {
         Map<String, String> one = new LinkedHashMap<>();
         one.put("label", event.presentation().label());
         one.put("description", event.presentation().description());
         one.put("group", event.presentation().group());
         one.put("source", event.presentation().source());
         one.put("note", event.note());
         one.put("requires", event.requires());
         one.put("provides", String.join(",", event.provides()));
         out.put(event.id(), Collections.unmodifiableMap(one));
      });
      return Collections.unmodifiableMap(out);
   }

   /** M17g: every value some event provides; the older shared values (trigger, first_join, …) are not among them. */
   public Set<String> eventValues() {
      Set<String> values = new java.util.LinkedHashSet<>();
      this.events.values().forEach(event -> values.addAll(event.provides()));
      return values;
   }

   /** M17g: the values the events of a trigger provide. */
   public Set<String> valuesOf(Set<TriggerType> types) {
      Set<String> values = new java.util.LinkedHashSet<>();
      this.events.values().stream().filter(event -> types.contains(event.runtime())).forEach(event -> values.addAll(event.provides()));
      return values;
   }

   /** M17g: the id of an event that provides the value, for messages; null when none does. */
   public String providerOf(String value) {
      return this.events.values().stream().filter(event -> event.provides().contains(value)).map(Event::id).findFirst().orElse(null);
   }

   /** Capability metadata for the browser, keyed by event id in display order. */
   public Map<String, List<String>> capabilities() {
      Map<String, List<String>> capabilities = new LinkedHashMap<>();
      this.events.values().forEach(event -> capabilities.put(
         event.id(), event.capabilities().stream().map(c -> c.name().toLowerCase(Locale.ROOT)).toList()
      ));
      return Collections.unmodifiableMap(capabilities);
   }

   public static String normalise(String id) {
      return id == null ? "" : id.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
   }
}
