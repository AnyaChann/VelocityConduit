package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.actions.OwnCommands;
import com.bachcter.velocityconduit.actions.WaitingRuns;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/**
 * Holds the live triggers and runs them when the listener reports an event. The trigger set (with the chain limits
 * that belong to it) is replaced as a whole (one volatile write), so a reload never leaves a half-updated state.
 * Nothing here throws into the event system.
 *
 * <p>For every trigger that listens to the event: the server filters (server_switch) come first, then the
 * conditions, then the limits (cooldown, max_times, once). A run is counted only when everything before it passed,
 * and it is counted when the trigger starts, not when its actions finish, so a player leaving during a delay does
 * not get a second chance.
 *
 * <p><b>Chains.</b> A trigger started by an event may start others ('then', 'run_trigger'); together they form one
 * chain with one {@link ChainRun}. A called trigger must listen to 'chain' and goes through the same checks as an
 * event-started one (conditions, then limits), against the facts of the original event:
 * <ul>
 *   <li>A call to a trigger that does not exist, is disabled or does not listen to 'chain' stops the whole chain.</li>
 *   <li>A call that is refused for a reason that can pass (conditions, cooldown) is tried again up to chain.retries
 *       times, chain.retry-delay apart. A refusal that can never pass (once / max_times used up) is final at once.</li>
 *   <li>A final refusal stops the whole chain, except inside a loop: the call to the loop's first trigger is then made
 *       again, and when that trigger itself refuses to start again, the loop simply ends.</li>
 *   <li>chain.max-runs (calls per event) and chain.max-depth (levels, a loop counts as one) stop a branch.</li>
 *   <li>With chain.max-runs 0 a loop goes on until something ends it (M43b): a condition, the player who leaves, or a
 *       change of its triggers. One without a pause is held to 20 turns a second ({@link ChainContext}), and a chain that
 *       doubles with every turn is stopped ({@link ChainRun#MOST_WAITING}).</li>
 * </ul>
 *
 * <p><b>interval.</b> A trigger with 'on: interval' runs every 'every' for each player who is online and on a server.
 * {@link #tick} is called about once a second by a repeating task; it keeps one timer per player and trigger, in
 * memory only. A timer starts when the player joins (and is dropped when they leave), a late tick runs a trigger once
 * and does not make up for the missed runs, and a reload that changes or removes a trigger needs no rescheduling,
 * because the live set is read on every tick. Every run is the root of its own chain, like an event. Two ticks never
 * run at the same time (M40f, {@link Looks}): one that comes while another is still busy leaves everything to the next.
 *
 * <p><b>conditions_met.</b> A trigger with 'on: conditions_met' has no event: {@link #tick} looks at its conditions for
 * each player who is online and on a server, and runs it when they became true since the last look. What was true is
 * remembered per player and trigger, in memory, from the moment they join: conditions that are true at the first look
 * count as having become true. A reload keeps what is remembered, so it does not run a trigger again; a trigger the
 * reload added is looked at for the first time. A run that the limits refuse is not made up for later.
 *
 * <p><b>Triggers without a player.</b> A trigger with 'on: schedule', or 'on: interval' with 'scope: proxy', runs for
 * the proxy: it has no player, so no conditions, no per-player limits and no chain, and only actions that need nothing
 * from a player (broadcast, console_command, delay). {@link #tick} also drives them. An interval of this kind runs once
 * every 'every' counted from when the trigger was loaded. A schedule runs when the clock enters a minute that its 'at',
 * 'days' and 'timezone' name, while the proxy is running and the trigger is loaded: a minute during which the proxy was
 * off, or the one in which the trigger was loaded, is not made up for. Like an interval, a late tick runs once, also for
 * a minute that passed while the tick before was busy (a few at most, {@link Looks}).
 *
 * <p><b>Login events.</b> Each source of a login has an event of its own ({@code veloauth_auth_success},
 * {@code online_mode_auth_success}, {@code external_auth_success}). A source reports that a player is authenticated
 * and which server they can play on ({@link #authenticated}); each source counts once per visit, independently of the others. That event can arrive before Velocity has finished moving the player there, and the
 * triggers' conditions and placeholders must see the server the player is really on, so the report waits until the
 * player is on that server (the next {@link #connected} call finishes it). It is dropped after 30 seconds.
 */
public final class TriggerManager {
   /** The trigger set and the chain limits that go with it. */
   private record Live(TriggerSet set, ChainSettings chain) {
   }

   /** Why a trigger was not allowed to start. */
   private enum Refusal {
      CONDITIONS(true, "log.trigger.refusedConditions"),
      COOLDOWN(true, "log.trigger.refusedCooldown"),
      MAX_TIMES(false, "log.trigger.refusedMaxTimes"),
      /** M43b: the run before is not over, and {@code while-running} says so; a chain goes on without it. */
      RUNNING(false, null);

      /** Whether trying again later can help. */
      final boolean mayChange;
      /** The message key of the reason, shown in the server's language when it stops a chain. */
      final String reason;

      Refusal(boolean mayChange, String reason) {
         this.mayChange = mayChange;
         this.reason = reason;
      }
   }

   /** M20: a refusal and what the run history says about it (the failing condition, the limit that was reached). */
   private record Decision(Refusal refusal, Text detail) {
   }

   /**
    * After this many triggers started inside one another on one thread, the next one continues on a fresh stack.
    *
    * <p>The value is deliberately far below the depth a small stack (a 160 KB worker, as the regression checks use)
    * can take: each nested trigger run also nests the action sequence and its handlers, and JIT-compiled frames are
    * larger than interpreted ones. Measured on JDK 21 a 160 KB stack survives around 24 nesting levels only
    * non-deterministically, so 12 leaves a wide margin and the fresh-stack handoff happens well before any overflow.
    */
   private static final int MAX_NESTING = 12;
   private static final ThreadLocal<int[]> NESTING = ThreadLocal.withInitial(() -> new int[1]);

   private final StateStore store;
   private final BiConsumer<String, Throwable> onError;
   private final ActionSequence.Scheduler scheduler;
   private final LongSupplier clock;
   /** M20: what was decided about each trigger recently (memory only, bounded). */
   private final RunHistory history;
   /** M43e: the answer for the server list. */
   private final ServerList serverList;
   /** M43e: the cookies players have been asked for and have not answered yet. */
   private final Map<UUID, Set<String>> askedCookies = new ConcurrentHashMap<>();
   /** M43e: told of the channels that triggers listen to, when something is loaded. */
   private volatile java.util.function.Consumer<Set<String>> channels = names -> {
   };
   /** M43b: the look at everybody once a second: intervals, schedules and conditions_met. */
   private final Looks looks = new Looks(this);
   private final AwayWatch away = new AwayWatch();
   /** How long an authentication report waits for the player to arrive on the server it names. */
   private static final long PENDING_AUTH_MILLIS = 30_000L;

   /** An authentication report waiting for its player. Compared by identity on purpose (see {@link #pendingAuth}). */
   private static final class PendingAuth {
      final String method;
      final String server;

      PendingAuth(String method, String server) {
         this.method = method;
         this.server = server;
      }
   }

   /** One source's login of one player: what is pending, and what has already run, is kept per source. */
   private record AuthKey(UUID player, TriggerType source) {
   }

   /** The login events, one per source. */
   private static final Set<TriggerType> LOGIN_EVENTS = java.util.EnumSet.of(
      TriggerType.VELOAUTH_AUTH_SUCCESS, TriggerType.ONLINE_MODE_AUTH_SUCCESS, TriggerType.EXTERNAL_AUTH_SUCCESS,
      // M33f
      TriggerType.LIMBOAUTH_AUTH_SUCCESS, TriggerType.AUTHMEVELOCITY_AUTH_SUCCESS,
      // M38c
      TriggerType.LIBRELOGIN_AUTH_SUCCESS);

   private volatile Live live = new Live(TriggerSet.EMPTY, ChainSettings.DEFAULTS);
   /** What was said about chains since the last reload and is said only once: it may be the same with every player who joins. */
   private final java.util.Set<String> saidOnce = java.util.concurrent.ConcurrentHashMap.newKeySet();
   /** Players whose current connection to the proxy was their first ever; lets a login event know about first_join. */
   private final Set<UUID> firstJoinConnections = ConcurrentHashMap.newKeySet();
   /** Authentication reports whose player has not reached the named server yet. */
   private final Map<AuthKey, PendingAuth> pendingAuth = new ConcurrentHashMap<>();
   /** M40e: the players whose server stopped, until they are on another one. */
   private final StoppedServers stopped;
   /** What the integrations look like right now; used to warn about triggers whose integration is not active. */
   private volatile java.util.function.Function<String, java.util.Optional<com.bachcter.velocityconduit.integration.IntegrationReport>> integrationView = viewOfVeloAuth(false);
   private final RegistrySet registries;

   public TriggerManager(StateStore store, BiConsumer<String, Throwable> onError) {
      this(store, onError, ActionSequence.proxyScheduler());
   }

   /** @param scheduler used for chain retries and to continue very long chains; the proxy scheduler in production */
   public TriggerManager(StateStore store, BiConsumer<String, Throwable> onError, ActionSequence.Scheduler scheduler) {
      this(store, onError, scheduler, System::currentTimeMillis);
   }

   /** @param clock milliseconds, for the interval timers; the system clock in production, a virtual one in tests */
   public TriggerManager(StateStore store, BiConsumer<String, Throwable> onError, ActionSequence.Scheduler scheduler, LongSupplier clock) {
      this(store, onError, scheduler, clock, RegistrySet.builtIns().build());
   }

   /** Production composition: the plugin's own registries decide which action types a trigger may use. */
   public TriggerManager(StateStore store, BiConsumer<String, Throwable> onError, RegistrySet registries) {
      this(store, onError, ActionSequence.proxyScheduler(), System::currentTimeMillis, registries);
   }

   public TriggerManager(
      StateStore store, BiConsumer<String, Throwable> onError, ActionSequence.Scheduler scheduler, LongSupplier clock, RegistrySet registries
   ) {
      this.registries = registries;
      this.store = store;
      this.onError = onError;
      this.scheduler = scheduler;
      this.clock = clock;
      this.stopped = new StoppedServers(clock);
      this.serverList = new ServerList(this, clock);
      this.history = new RunHistory(clock);
   }

   /** M20: the recent decisions about each trigger, for {@code /velocityconduit history} and Weditor. */
   public RunHistory history() {
      return this.history;
   }

   /** M20: records one decision; the history never throws into the trigger runtime. */
   private void record(String trigger, Player player, String event, RunHistory.Outcome outcome, Text detail) {
      try {
         this.history.record(trigger, player == null ? null : player.getUniqueId(), player == null ? null : player.getUsername(), event, outcome, detail);
      } catch (RuntimeException ignored) {
         // a diagnostic aid must never stop a trigger
      }
   }

   /** M20: an exception as the history shows it: its type, and its message in the reader's language when it has one. */
   private static Text errorText(Throwable error) {
      if (error == null) {
         return Text.raw("");
      }

      boolean localized = error instanceof Text.Localized;
      String type = localized ? error.getClass().getSuperclass().getSimpleName() : error.getClass().getSimpleName();
      String message = error.getMessage();
      if (message == null || message.isBlank()) {
         return Text.raw(type);
      }

      return localized ? Text.join(": ", List.of(type, Text.of(error))) : Text.raw(type + ": " + message);
   }

   /** Validates the trigger files of a load without applying anything, with the default chain limits. */
   public TriggerSet parse(List<ConfigManager.Source> sources, Problems problems) {
      return this.parse(sources, problems, ChainSettings.DEFAULTS);
   }

   /** Validates the trigger files of a load without applying anything. */
   public TriggerSet parse(List<ConfigManager.Source> sources, Problems problems, ChainSettings chain) {
      return this.parse(sources, problems, chain, List.of());
   }

   /** @param fromCommands M43d: what the commands of this load start */
   public TriggerSet parse(List<ConfigManager.Source> sources, Problems problems, ChainSettings chain, List<com.bachcter.velocityconduit.actions.RunTriggerAction> fromCommands) {
      TriggerSet set = TriggerFactory.parse(sources, problems, chain, this.registries, fromCommands);
      this.warnAboutInactiveIntegrations(set, problems);
      return set;
   }

   /**
    * Warns once per trigger and event whose integration (see {@code Event.requires}) is not ACTIVE. The trigger stays
    * valid and editable; it simply never fires.
    */
   private void warnAboutInactiveIntegrations(TriggerSet set, Problems problems) {
      com.bachcter.velocityconduit.integration.IntegrationDependencies.warnEvents(set, this.registries, this.integrationView, problems);
   }

   /** Lets load warnings see the integrations' current state (the manager's reports). */
   public void integrations(java.util.function.Function<String, java.util.Optional<com.bachcter.velocityconduit.integration.IntegrationReport>> view) {
      this.integrationView = view;
   }

   /**
    * Compatibility shortcut kept for tests and callers that only know "can VeloAuth's login event arrive": VeloAuth active or not.
    * Production code passes the manager's reports through {@link #integrations}.
    */
   public void authEvents(boolean available) {
      this.integrationView = viewOfVeloAuth(available);
   }

   private static java.util.function.Function<String, java.util.Optional<com.bachcter.velocityconduit.integration.IntegrationReport>> viewOfVeloAuth(boolean available) {
      com.bachcter.velocityconduit.integration.IntegrationState state = available
         ? com.bachcter.velocityconduit.integration.IntegrationState.ACTIVE : com.bachcter.velocityconduit.integration.IntegrationState.ABSENT;
      return id -> java.util.Optional.of(new com.bachcter.velocityconduit.integration.IntegrationReport(
         id, "VeloAuth", com.bachcter.velocityconduit.integration.Integration.Kind.PLUGIN, state, "", "", 0, ""));
   }

   /** Makes the given set the live one; the chain limits stay as they are. */
   public void apply(TriggerSet set) {
      this.apply(set, this.live.chain());
   }

   /** Makes the given set and chain limits the live ones, together. */
   public void apply(TriggerSet set, ChainSettings chain) {
      this.live = new Live(set, chain);
      this.saidOnce.clear();
      this.serverList.loaded();
      com.bachcter.velocityconduit.integration.ServerStatus.need(!set.get(TriggerType.SERVER_STARTED).isEmpty() || !set.get(TriggerType.SERVER_DOWN).isEmpty());
      this.tellChannels(this.channels);
   }

   /** M43e: who makes the proxy hear plugin messages on these channels; told now and after every load. */
   public void channels(java.util.function.Consumer<Set<String>> hears) {
      this.channels = hears;
      this.tellChannels(hears);
   }

   private void tellChannels(java.util.function.Consumer<Set<String>> hears) {
      Set<String> names = new java.util.TreeSet<>();
      this.live.set().get(TriggerType.PLUGIN_MESSAGE).forEach(trigger -> names.add(trigger.wants().channel()));
      hears.accept(names);
   }

   public TriggerSet current() {
      return this.live.set();
   }

   /**
    * M40a: a trigger that the clock starts.
    *
    * @param at    when a schedule runs next (epoch milliseconds); 0 for an interval
    * @param zone  the time zone a schedule is written in; empty for an interval
    * @param every how often an interval runs; 0 for a schedule
    */
   public record Upcoming(String trigger, long at, String zone, long every) {
   }

   /** The triggers that the clock starts, as seen at a moment: the schedules by when they run next, then the intervals, the shortest first. */
   public List<Upcoming> upcoming(long now) {
      ZonedDateTime moment = Instant.ofEpochMilli(now).atZone(java.time.ZoneOffset.UTC);
      List<Upcoming> out = new ArrayList<>();
      for (Trigger trigger : this.live.set().all()) {
         if (trigger.schedule() != null) {
            ZonedDateTime next = trigger.schedule().next(moment);
            if (next != null) {
               out.add(new Upcoming(trigger.name(), next.toInstant().toEpochMilli(), trigger.schedule().zone().getId(), 0L));
            }
         } else if (trigger.listensToInterval()) {
            out.add(new Upcoming(trigger.name(), 0L, "", trigger.everyMillis()));
         }
      }

      out.sort(java.util.Comparator.<Upcoming>comparingLong(next -> next.at() == 0L ? Long.MAX_VALUE : next.at()).thenComparingLong(Upcoming::every));
      return out;
   }

   /** The chain limits that apply to events arriving now. */
   public ChainSettings chainSettings() {
      return this.live.chain();
   }

   public StateStore store() {
      return this.store;
   }

   /**
    * The player is now connected to a server.
    *
    * @param previousServer name of the server they came from, or null when they just joined the proxy
    */
   public void connected(Player player, String previousServer) {
      try {
         StoppedServers.Arrival arrival = this.stopped.over(player);
         if (previousServer == null && arrival != null && !arrival.from().isEmpty()) {
            previousServer = arrival.from(); // they have been here all along
         }

         if (previousServer == null) {
            // M17F.3: last_seen compares with the visit before this one, which touch() is about to overwrite
            com.bachcter.velocityconduit.state.Visits.joined(player.getUniqueId(), this.store.lastSeen(player.getUniqueId()));
            // markSeen is atomic, so two joins racing for the same player cannot both count as the first one
            boolean first = this.store.markSeen(player.getUniqueId());
            if (!first) {
               this.store.touch(player.getUniqueId());
            }

            if (first) {
               this.firstJoinConnections.add(player.getUniqueId());
            } else {
               this.firstJoinConnections.remove(player.getUniqueId());
            }

            // lets an admin name an offline player in /velocityconduit state ...
            this.store.rememberName(player.getUniqueId(), player.getUsername());

            if (first) {
               this.fire(TriggerType.FIRST_JOIN, player, null, true);
            }

            this.fire(TriggerType.JOIN, player, null, first);
            if (!this.live.set().get(TriggerType.TRANSFERRED).isEmpty() && cameByTransfer(player)) {
               this.fire(TriggerType.TRANSFERRED, player, null, first);
            }

            this.askCookies(player);
            this.looks.timersStart(player, this.clock.getAsLong());
            this.looks.conditionsStart(player);
            // M17i: on an online-mode proxy Mojang has already checked the account; the option makes that the login
            if (this.onlineModeAuth.getAsBoolean() && onlineMode(player)) {
               this.authenticated(player, TriggerType.ONLINE_MODE_AUTH_SUCCESS, "premium", null);
            }
         } else {
            this.fire(TriggerType.SERVER_SWITCH, player, previousServer, false);
         }

         if (arrival != null) {
            this.arrived(player, arrival);
         }

         // after join / server_switch, so a welcome that waited for this server runs after them
         this.releasePendingAuth(player);
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   /** The player left the proxy. */
   public void disconnected(Player player) {
      try {
         this.firstJoinConnections.remove(player.getUniqueId());
         this.pendingAuth.keySet().removeIf(key -> key.player().equals(player.getUniqueId()));
         this.authenticatedVisits.removeIf(key -> key.player().equals(player.getUniqueId()));
         this.looks.left(player);
         this.away.left(player);
         this.nowhere(player);
         this.store.touch(player.getUniqueId());
         this.store.rememberName(player.getUniqueId(), player.getUsername());
         this.fire(TriggerType.DISCONNECT, player, null, false);
         WaitingRuns.all().left(player);
         com.bachcter.velocityconduit.actions.ShownBars.left(player);
         OneAtATime.all().left(player);
         com.bachcter.velocityconduit.util.CommandRegisterer.left(player);
         com.bachcter.velocityconduit.animation.Animations.all().left(player);
         com.bachcter.velocityconduit.actions.LiveScreens.all().left(player);
         com.bachcter.velocityconduit.game.Screens.all().left(player);
         com.bachcter.velocityconduit.state.Visits.left(player.getUniqueId(), this.store);
         this.locales.remove(player.getUniqueId());
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   /** M43e: somebody who was let in, or not even that, is gone before they were on any server: only {@code login} and {@code first_server} know of them. */
   public void turnedAway(Player player) {
      try {
         this.nowhere(player);
         WaitingRuns.all().left(player);
         OneAtATime.all().left(player);
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   private void nowhere(Player player) {
      this.askedCookies.remove(player.getUniqueId());
      StoppedServers.Arrival lost = this.stopped.over(player);
      if (lost != null) {
         Text why = lost.from().isEmpty() ? Text.of("runtime.history.skipped.neverIn") : Text.of("runtime.history.skipped.nowhere", "server", lost.from());
         lost.triggers().forEach(trigger -> this.record(trigger.name(), player, lost.event().id, RunHistory.Outcome.SKIPPED, why));
      }
   }

   // ---------------------------------------------------------------- M43e: coming in

   /** The proxy knows who the player is, and they are not in yet. What the triggers do is done when this returns, a kick too. */
   public void login(Player player) {
      try {
         if (!this.live.set().get(TriggerType.LOGIN).isEmpty()) {
            this.fire(TriggerType.LOGIN, player, null, !this.store.hasSeen(player.getUniqueId()));
         }
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   /**
    * The player's first server of this visit is looked for. Null when no trigger has a say; else the server, or empty to
    * leave it to Velocity. When that server does not take them, {@link #serverLost} has the next one.
    */
   public java.util.concurrent.CompletableFuture<java.util.Optional<com.velocitypowered.api.proxy.server.RegisteredServer>> firstServer(Player player) {
      List<Trigger> listening = this.live.set().get(TriggerType.FIRST_SERVER);
      if (listening.isEmpty()) {
         return null;
      }

      boolean first = !this.store.hasSeen(player.getUniqueId());
      Map<String, String> values = Map.of("trigger", TriggerType.FIRST_SERVER.id, "first_join", String.valueOf(first), "previous_server", "", "auth_method", "");
      ConditionContext conditions = ConditionContext.of(player, null, null, first, "", values::get);
      List<Trigger> admitted = this.admitted(TriggerType.FIRST_SERVER, player, conditions);
      return admitted.isEmpty() ? null : this.stopped.fall(TriggerType.FIRST_SERVER, player, "", admitted, conditions, new ExecutionContext(player, values::get));
   }

   /** The triggers of an event whose conditions and limits say yes; the others are recorded. */
   private List<Trigger> admitted(TriggerType type, Player player, ConditionContext conditions) {
      List<Trigger> admitted = new ArrayList<>();
      for (Trigger trigger : this.live.set().get(type)) {
         Decision decision = this.conditions(trigger, conditions);
         decision = decision == null ? this.limits(trigger, player) : decision;
         if (decision == null) {
            admitted.add(trigger);
         } else {
            this.record(trigger.name(), player, type.id, RunHistory.Outcome.SKIPPED, decision.detail());
         }
      }

      return admitted;
   }

   /** Whether this Velocity says who was sent here by another network; 3.3.0 does not. */
   public static boolean tellsTransfers() {
      try {
         Player.class.getMethod("getHandshakeIntent");
         return true;
      } catch (NoSuchMethodException | LinkageError old) {
         return false;
      }
   }

   /** Whether another network sent the player here. An old Velocity cannot tell. */
   private static boolean cameByTransfer(Player player) {
      try {
         return "TRANSFER".equals(player.getHandshakeIntent().name());
      } catch (LinkageError | RuntimeException unknown) {
         return false;
      }
   }

   private void askCookies(Player player) {
      Set<String> wanted = new java.util.TreeSet<>();
      this.live.set().get(TriggerType.COOKIE).forEach(trigger -> wanted.add(trigger.wants().cookie()));
      if (wanted.isEmpty()) {
         return;
      }

      // all of them before the first question: an answer may come at once
      this.askedCookies.computeIfAbsent(player.getUniqueId(), id -> ConcurrentHashMap.newKeySet()).addAll(wanted);
      for (String cookie : wanted) {
         try {
            player.requestCookie(net.kyori.adventure.key.Key.key(cookie));
         } catch (LinkageError | RuntimeException old) {
            this.cookie(player, cookie, null); // a game that knows no cookies has none
         }
      }
   }

   /** The player's game answers. @return false when this was asked by somebody else */
   public boolean cookie(Player player, String cookie, byte[] data) {
      Set<String> asked = this.askedCookies.get(player.getUniqueId());
      if (asked == null || !asked.remove(cookie)) {
         return false;
      }

      try {
         String text = data == null ? "" : oneLine(new String(data, java.nio.charset.StandardCharsets.UTF_8));
         List<Trigger> listening = this.live.set().get(TriggerType.COOKIE).stream().filter(trigger -> cookie.equals(trigger.wants().cookie())).toList();
         this.fire(TriggerType.COOKIE, listening, player, null, this.isFirstVisit(player), "", Map.of("cookie_value", text), trigger -> null);
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }

      return true;
   }

   private static String oneLine(String text) {
      return PlaceholderRegistry.cut(text.replaceAll("[\\r\\n]+", " ").trim());
   }

   // ---------------------------------------------------------------- M43e: while playing

   /** A player wrote in the chat. A message with none of the words is not recorded: that would be nearly every one. */
   public void chat(Player player, String message) {
      try {
         List<Trigger> listening = this.live.set().said(message);
         if (!listening.isEmpty()) {
            this.fire(TriggerType.CHAT, listening, player, null, false, "", Map.of("chat_message", oneLine(message)), trigger -> null);
         }
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   /** A player's command has been carried out. @param result done, wrong, failed or server */
   public void commandDone(Player player, String line, String result) {
      try {
         TriggerSet set = this.live.set();
         if (set.get(TriggerType.COMMAND_DONE).isEmpty()) {
            return;
         }

         String typed = Trigger.typed(line);
         List<Trigger> listening = set.typedAndDone(Trigger.firstWord(typed)).stream()
            .filter(trigger -> trigger.matchesTyped(typed) && !OwnCommands.ledTo(player.getUniqueId(), typed, trigger.name())).toList();
         if (listening.isEmpty()) {
            return;
         }

         String args = argumentsOf(line);
         // the arguments reach the actions only for a trigger that asks for them; conditions may look at them in any case
         for (boolean withArguments : new boolean[]{false, true}) {
            List<Trigger> some = listening.stream().filter(trigger -> trigger.arguments() == withArguments).toList();
            if (!some.isEmpty()) {
               this.fire(TriggerType.COMMAND_DONE, some, player, null, false, "",
                  Map.of("command", Trigger.firstWord(typed), "command_result", result, "command_args", withArguments ? args : ""), trigger -> null, args);
            }
         }
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   private static String argumentsOf(String line) {
      String text = line == null ? "" : line.trim().replaceFirst("^/+", "");
      return text.contains(" ") ? PlaceholderRegistry.cut(text.substring(text.indexOf(' ') + 1).trim()) : "";
   }

   /** A plugin on the server the player is on sent something on a channel. */
   public void pluginMessage(Player player, String channel, byte[] data) {
      try {
         List<Trigger> listening = this.live.set().get(TriggerType.PLUGIN_MESSAGE).stream().filter(trigger -> channel.equalsIgnoreCase(trigger.wants().channel())).toList();
         if (listening.isEmpty()) {
            return;
         }

         List<String> texts = textsIn(data);
         Map<String, String> values = new java.util.HashMap<>();
         values.put("plugin_data", oneLine(String.join(" ", texts)));
         for (int number = 1; number <= 5; number++) {
            values.put("plugin_data_" + number, number <= texts.size() ? oneLine(texts.get(number - 1)) : "");
         }

         this.fire(TriggerType.PLUGIN_MESSAGE, listening, player, null, false, "", values, trigger -> null);
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   /** The texts in a message, as {@code writeUTF} writes them one after another; the whole as one text when it is something else. */
   static List<String> textsIn(byte[] data) {
      List<String> texts = new ArrayList<>();
      java.io.DataInputStream in = new java.io.DataInputStream(new java.io.ByteArrayInputStream(data));
      try {
         while (in.available() > 0) {
            texts.add(in.readUTF());
         }

         return texts;
      } catch (java.io.IOException other) {
         return List.of(new String(data, java.nio.charset.StandardCharsets.UTF_8));
      }
   }

   // ---------------------------------------------------------------- M43e: the server list

   /**
    * What the network's entry in a server list says, or null to leave it as the proxy has it. Costs next to nothing, however
    * often it is asked.
    */
   public com.bachcter.velocityconduit.actions.MotdAction.Answer serverList(String host, int online) {
      return this.serverList.answer(this.live.set(), host, online);
   }

   /** A trigger answers the server list; said once a minute. */
   void answered(Trigger trigger) {
      this.record(trigger.name(), null, TriggerType.SERVER_LIST.id, RunHistory.Outcome.RAN, null);
   }

   /**
    * A login source reports that the player is authenticated and can play.
    *
    * @param source one of the login events ({@code veloauth_auth_success}, {@code online_mode_auth_success},
    *               {@code external_auth_success}); only that event's triggers run
    * @param method one of login, register, totp, premium, session (from VeloAuth's event), premium, offline, bedrock (seen through its auth server, M33a) (lower-cased here; unknown values pass through)
    * @param server the server the player can play on, or null/blank when the report does not say. When it names a
    *               server the player is not on yet, the triggers run once they arrive there; otherwise at once.
    */
   public void authenticated(Player player, TriggerType source, String method, String server) {
      try {
         if (!LOGIN_EVENTS.contains(source)) {
            throw new IllegalArgumentException(source + " is not a login event");
         }

         // One login per source per visit; a newer report from the same source may still replace one that waits for its server
         AuthKey key = new AuthKey(player.getUniqueId(), source);
         if (this.authenticatedVisits.contains(key)) {
            return;
         }

         String how = method == null ? "" : method.trim().toLowerCase(Locale.ROOT);
         String target = server == null ? "" : server.trim();
         if (target.isEmpty() || this.isOn(player, target)) {
            this.fireAuth(player, source, how);
            return;
         }

         PendingAuth pending = new PendingAuth(how, target);
         this.pendingAuth.put(key, pending);
         // the player may have arrived between the check above and the put; whoever removes the entry runs it, once
         if (this.isOn(player, pending.server) && this.pendingAuth.remove(key, pending)) {
            this.fireAuth(player, source, how);
            return;
         }

         this.scheduler.schedule(PENDING_AUTH_MILLIS, () -> this.pendingAuth.remove(key, pending));
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   private void releasePendingAuth(Player player) {
      for (TriggerType source : LOGIN_EVENTS) {
         AuthKey key = new AuthKey(player.getUniqueId(), source);
         PendingAuth pending = this.pendingAuth.get(key);
         if (pending != null && this.isOn(player, pending.server) && this.pendingAuth.remove(key, pending)) {
            this.fireAuth(player, source, pending.method);
         }
      }
   }

   private void fireAuth(Player player, TriggerType source, String method) {
      if (!this.authenticatedVisits.add(new AuthKey(player.getUniqueId(), source))) {
         return;
      }

      this.fire(source, player, null, this.firstJoinConnections.contains(player.getUniqueId()), method);
   }

   private boolean isOn(Player player, String server) {
      return player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).filter(server::equalsIgnoreCase).isPresent();
   }

   private void fire(TriggerType type, Player player, String previousServer, boolean firstJoin) {
      this.fire(type, player, previousServer, firstJoin, "");
   }

   private void fire(TriggerType type, Player player, String previousServer, boolean firstJoin, String authMethod) {
      this.fire(type, player, previousServer, firstJoin, authMethod, Map.of());
   }

   /**
    * M17F: a backend server kicked the player or refused them. {@code reason} is the server's message as plain text
    * (cut like the value of any placeholder); it exists only for this run.
    */
   public void kicked(Player player, String server, String reason) {
      try {
         String text = reason == null ? "" : PlaceholderRegistry.cut(reason.replaceAll("[\\r\\n]+", " ").trim());
         this.fire(TriggerType.KICKED, player, null, false, "", Map.of("kicked_from", server == null ? "" : server, "kick_reason", text));
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   /**
    * M17F.2: a player answered a resource pack offer. {@code status} is loaded, declined, failed or discarded; only the
    * triggers whose {@code pack_status} lists it (or that list none) run.
    */
   /** The logins already reported during this visit, per source (each login event runs once per visit). */
   private final Set<AuthKey> authenticatedVisits = java.util.concurrent.ConcurrentHashMap.newKeySet();
   /** M17i: integrations.online-mode-auth: an online-mode player counts as logged in on join. */
   private volatile java.util.function.BooleanSupplier onlineModeAuth = () -> false;

   /** M17i: where the online-mode-auth setting is read from (read on every join, so a reload applies a change). */
   public void onlineModeAuth(java.util.function.BooleanSupplier setting) {
      this.onlineModeAuth = setting == null ? () -> false : setting;
   }

   /** M17i: whether a player is online-mode as far as the proxy can tell; false when it cannot be read. */
   static boolean onlineMode(Player player) {
      try {
         return player.isOnlineMode();
      } catch (RuntimeException e) {
         return false;
      }
   }

   /** M17F.3: the language each online player's client last reported, to tell a real change from a repeat. */
   private final Map<UUID, String> locales = new java.util.concurrent.ConcurrentHashMap<>();

   /**
    * M17F.3: a player's client sent its settings. Runs {@code locale_change} triggers only when the language differs
    * from the one it reported before during this visit; the first report (on join) only notes it.
    */
   public void localeChanged(Player player, java.util.Locale locale) {
      try {
         String now = locale == null ? "" : locale.toString().toLowerCase(Locale.ROOT);
         String before = this.locales.put(player.getUniqueId(), now);
         // the client sends its settings on join and whenever any setting changes: only a new language counts
         if (before == null || before.equals(now) || now.isEmpty()) {
            return;
         }

         this.fire(TriggerType.LOCALE_CHANGE, player, null, false, "", Map.of("previous_locale", before));
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   public void resourcePack(Player player, String status) {
      try {
         this.fire(TriggerType.RESOURCE_PACK, player, null, false, "", Map.of("pack_status", status),
            trigger -> trigger.matchesPackStatus(status) ? null : Text.of("runtime.history.skipped.packStatus", "status", status));
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   /**
    * M17F.2: a backend server was added ({@code added}) or removed. Runs the proxy-wide triggers of that event with
    * {@code %server%}; their proxy conditions see {@code onlinePlayers}.
    */
   public void serverChanged(String server, boolean added, int onlinePlayers) {
      this.proxyEvent(added ? TriggerType.SERVER_REGISTERED : TriggerType.SERVER_UNREGISTERED, onlinePlayers, Map.of("server", server == null ? "" : server));
   }

   /**
    * M40e: a backend server let go of a player who was on it, or did not take one whose server has stopped. Returns null
    * when this is not for a {@code server_stopped} trigger; else the server to send them to, or empty to leave it to
    * Velocity.
    *
    * @param said   whether the server itself said that it is closing
    * @param wasOn  whether the player was on the server, as opposed to on the way to it
    */
   public java.util.concurrent.CompletableFuture<java.util.Optional<com.velocitypowered.api.proxy.server.RegisteredServer>> serverLost(
      Player player, com.velocitypowered.api.proxy.server.RegisteredServer server, boolean said, boolean wasOn
   ) {
      if (this.stopped.isFalling(player)) {
         return this.stopped.next(player);
      }

      if (!wasOn || this.live.set().get(TriggerType.SERVER_STOPPED).isEmpty()) {
         return null;
      }

      String name = server.getServerInfo().getName();
      return this.stopped.stopped(server, said).thenComposeAsync(down -> {
         ConditionContext conditions = ConditionContext.of(player, name, null, false, "", stoppedValues(name)::get);
         List<Trigger> admitted = down && player.isActive() ? this.admitted(TriggerType.SERVER_STOPPED, player, conditions) : List.of();
         return admitted.isEmpty() ? java.util.concurrent.CompletableFuture.completedFuture(java.util.Optional.empty())
            : this.stopped.fall(TriggerType.SERVER_STOPPED, player, name, admitted, conditions, new ExecutionContext(player, stoppedValues(name)::get));
      });
   }

   /** For checks: whether a server answers, instead of a ping. */
   public void serversAnswer(java.util.function.Function<com.velocitypowered.api.proxy.server.RegisteredServer, java.util.concurrent.CompletableFuture<Boolean>> up) {
      this.stopped.answering(up);
   }

   private static Map<String, String> stoppedValues(String server) {
      return Map.of("trigger", TriggerType.SERVER_STOPPED.id, "first_join", "false", "previous_server", server, "auth_method", "", "stopped_server", server);
   }

   /** The player whose server stopped, or who came in, has arrived: the actions of the triggers that were let through then. */
   private void arrived(Player player, StoppedServers.Arrival arrival) {
      for (Trigger trigger : arrival.triggers()) {
         // their conditions and limits said yes before
         Start start = new Start(trigger, player, arrival.context(), arrival.conditions(), arrival.event().id, null);
         Gate gate = this.whileRunning(trigger, player, ticket -> this.run(start, ticket));
         if (gate.isOpen()) {
            this.run(start, gate.ticket());
         } else if (gate.refusal() != null) {
            this.record(trigger.name(), player, start.event(), RunHistory.Outcome.SKIPPED, gate.refusal().detail());
         }
      }
   }

   // ---------------------------------------------------------------- starting a trigger

   /**
    * M43b: one start of a trigger by something other than a trigger; it is the root of a chain of its own.
    *
    * @param event what the history says started it
    * @param note  what the history says about the run, or null
    */
   private record Start(Trigger trigger, Player player, ExecutionContext context, ConditionContext conditions, String event, Text note) {
   }

   /**
    * M43b: the answer to whether a trigger may run now: no, with a decision; later, when its turn has come; or yes, and then
    * it may have a ticket to hold while it runs.
    */
   private record Gate(Decision refusal, boolean later, OneAtATime.Ticket ticket) {
      private static final Gate OPEN = new Gate(null, false, null);
      private static final Gate LATER = new Gate(null, true, null);

      private static Gate closed(Decision refusal) {
         return new Gate(refusal, false, null);
      }

      private boolean isOpen() {
         return this.refusal == null && !this.later;
      }
   }

   /**
    * The conditions, then {@code while-running} and the limits, then the actions; and the history hears how it went.
    *
    * @param asked whether the conditions have been asked already and held
    * @return whether the event is in its hands: it runs, now or when its turn has come, or it is running still and leaves this one out
    */
   private boolean begin(Start start, boolean asked) {
      Trigger trigger = start.trigger();
      try {
         Decision failed = asked ? null : this.conditions(trigger, start.conditions());
         Gate gate = failed != null ? Gate.closed(failed) : this.gate(trigger, start.player(), ticket -> this.itsTurn(start, ticket));
         if (gate.refusal() != null) {
            this.record(trigger.name(), start.player(), start.event(), RunHistory.Outcome.SKIPPED, gate.refusal().detail());
            return gate.refusal().refusal() == Refusal.RUNNING;
         }

         if (gate.isOpen()) {
            this.run(start, gate.ticket());
         }

         return true;
      } catch (Exception e) {
         this.failed(start, e);
         return false;
      } catch (StackOverflowError overflow) {
         return false; // its conditions found no room; the chain that got this deep says so
      }
   }

   /** The actions of a trigger that may run. Never throws. */
   private void run(Start start, OneAtATime.Ticket ticket) {
      Trigger trigger = start.trigger();
      ChainRun run = new ChainRun(this.live.chain(), trigger, start.conditions());
      try {
         run.takeRun(run.settings());
         this.record(trigger.name(), start.player(), start.event(), RunHistory.Outcome.RAN, start.note());
         this.runActions(trigger, start.context().withChain(new ChainContext(run, this, trigger.name())), ticket);
      } catch (StackOverflowError overflow) {
         giveBack(ticket);
         this.outOfStack(run, trigger);
      } catch (Exception e) {
         giveBack(ticket);
         this.failed(start, e);
      }
   }

   private static void giveBack(OneAtATime.Ticket ticket) {
      if (ticket != null) {
         ticket.giveBack();
      }
   }

   private void failed(Start start, Exception e) {
      Trigger trigger = start.trigger();
      this.record(trigger.name(), start.player(), start.event(), RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
      this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
   }

   /** {@code while-running: queue}: the run before is over. The trigger as it is now runs, if it is still there. */
   private void itsTurn(Start start, OneAtATime.Ticket ticket) {
      Trigger now = this.live.set().find(start.trigger().name());
      if (now == null || !start.player().isActive()) {
         ticket.giveBack();
         return;
      }

      try {
         Decision refused = this.limits(now, start.player());
         if (refused != null) {
            ticket.giveBack();
            this.record(now.name(), start.player(), start.event(), RunHistory.Outcome.SKIPPED, refused.detail());
            return;
         }
      } catch (Exception e) {
         ticket.giveBack();
         this.failed(start, e);
         return;
      }

      this.run(new Start(now, start.player(), start.context(), start.conditions(), start.event(), start.note()), ticket);
   }

   /** M17i: an event of the proxy itself (start, reload, shutdown): runs its proxy-wide triggers. */
   public void proxyEvent(TriggerType type, int onlinePlayers, Map<String, String> values) {
      try {
         for (Trigger trigger : this.live.set().get(type)) {
            try {
               this.proxyWide(trigger, type, Math.max(0, onlinePlayers), values == null ? Map.of() : values);
            } catch (Exception e) {
               this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
            }
         }
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.proxyClockFailed"), e);
      }
   }

   /** M17i: the player's client reported its brand. */
   public void brandReceived(Player player) {
      try {
         this.fire(TriggerType.BRAND_RECEIVED, player, null, false, "", Map.of());
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
   }

   /**
    * M17i: a player who is on {@code previous} is about to move to {@code target}. Every matching server_connect trigger
    * runs (its conditions see the server the player is still on); the names of those with {@code cancel: true} are
    * returned, and the caller stops the move. The first server of a visit is not a move and runs nothing.
    */
   public List<String> serverConnecting(Player player, String target, String previous) {
      List<Trigger> listening = this.live.set().get(TriggerType.SERVER_CONNECT);
      if (listening.isEmpty() || player == null || previous == null || target == null) {
         return List.of();
      }

      Map<String, String> variables = Map.of("trigger", TriggerType.SERVER_CONNECT.id, "first_join", "false", "previous_server", previous,
         "auth_method", "", "target_server", target);
      ExecutionContext context = new ExecutionContext(player, variables::get);
      ConditionContext conditionContext = ConditionContext.of(player, previous, null, false, "", variables::get);
      List<String> cancelling = new ArrayList<>();
      String event = TriggerType.SERVER_CONNECT.id;
      for (Trigger trigger : listening) {
         if (!trigger.matchesServers(previous, target)) {
            this.record(trigger.name(), player, event, RunHistory.Outcome.SKIPPED, serversSkipped(previous, target));
         } else if (this.begin(new Start(trigger, player, context, conditionContext, event, null), false) && trigger.cancel()) {
            cancelling.add(trigger.name());
         }
      }

      return cancelling;
   }

   private void fire(TriggerType type, Player player, String previousServer, boolean firstJoin, String authMethod, Map<String, String> extra) {
      this.fire(type, player, previousServer, firstJoin, authMethod, extra, trigger -> null);
   }

   /**
    * @param unwanted for each trigger, why this event does not concern it (recorded as a skip), or null when it does
    */
   private void fire(TriggerType type, Player player, String previousServer, boolean firstJoin, String authMethod, Map<String, String> extra,
                     java.util.function.Function<Trigger, Text> unwanted) {
      this.fire(type, this.live.set().get(type), player, previousServer, firstJoin, authMethod, extra, unwanted);
   }

   private void fire(TriggerType type, List<Trigger> listening, Player player, String previousServer, boolean firstJoin, String authMethod, Map<String, String> extra,
                     java.util.function.Function<Trigger, Text> unwanted) {
      this.fire(type, listening, player, previousServer, firstJoin, authMethod, extra, unwanted, null);
   }

   /** @param args M43e: the arguments of a command, which conditions may look at although the actions do not get them; or null */
   private void fire(TriggerType type, List<Trigger> listening, Player player, String previousServer, boolean firstJoin, String authMethod, Map<String, String> extra,
                     java.util.function.Function<Trigger, Text> unwanted, String args) {
      if (listening.isEmpty()) {
         return;
      }

      String currentServer = player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
      Map<String, String> variables = new java.util.HashMap<>(Map.of(
         "trigger", type.id, "first_join", String.valueOf(firstJoin), "previous_server", previousServer == null ? "" : previousServer,
         "auth_method", authMethod
      ));
      variables.putAll(extra);
      ExecutionContext context = new ExecutionContext(player, variables::get);
      ConditionContext conditionContext = ConditionContext.of(player, currentServer, previousServer, firstJoin, authMethod,
         args == null ? variables::get : key -> key.equals("command_args") ? args : variables.get(key));

      for (Trigger trigger : listening) {
         Text notForIt = type == TriggerType.SERVER_SWITCH && !trigger.matchesServers(previousServer, currentServer)
            ? serversSkipped(previousServer, currentServer) : unwanted.apply(trigger);
         if (notForIt != null) {
            this.record(trigger.name(), player, type.id, RunHistory.Outcome.SKIPPED, notForIt);
         } else {
            // each trigger an event starts is the root of its own chain, with its own run budget and stop flag
            this.begin(new Start(trigger, player, context, conditionContext, type.id, null), false);
         }
      }
   }

   /** M20: a move the trigger's from / to did not ask for. */
   private static Text serversSkipped(String from, String to) {
      return Text.of("runtime.history.skipped.servers", "from", from == null || from.isEmpty() ? "-" : from, "to", to == null || to.isEmpty() ? "-" : to);
   }

   /**
    * M17F: a player is about to run a command ({@code line} without its leading '/'). Every {@code on: command} trigger
    * whose patterns match and whose conditions and limits pass runs, as for any other event; the decision is made here,
    * synchronously, before the command runs.
    *
    * @return the names of the triggers that ran with {@code cancel: true}; the caller stops the command when it may
    */
   public List<String> command(Player player, String line) {
      TriggerSet set = this.live.set();
      if (set.get(TriggerType.COMMAND).isEmpty() || player == null) {
         return List.of();
      }

      // M43b: of a thousand watched commands only those are looked at that begin with this word.
      // M20: a command no trigger watches is not recorded: that would be every command every player types
      String typed = Trigger.typed(line);
      List<Trigger> listening = set.typed(Trigger.firstWord(typed)).stream()
         // M43e: a command that a trigger lets the player run does not start the same trigger again
         .filter(trigger -> trigger.matchesTyped(typed) && !OwnCommands.ledTo(player.getUniqueId(), typed, trigger.name())).toList();
      if (listening.isEmpty()) {
         return List.of();
      }

      String text = line == null ? "" : line.trim().replaceFirst("^/+", "");
      String name = (text.contains(" ") ? text.substring(0, text.indexOf(' ')) : text).toLowerCase(Locale.ROOT);
      String currentServer = player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
      // Only the command's name reaches the actions; its arguments are matched against and then forgotten.
      Map<String, String> variables = Map.of(
         "trigger", TriggerType.COMMAND.id, "first_join", "false", "previous_server", "", "auth_method", "", "command", name
      );
      ExecutionContext context = new ExecutionContext(player, variables::get);
      // decision 4: the arguments reach the actions only for a trigger that asks for them, as plain text
      String args = argumentsOf(line);
      // M43e: its conditions may look at them in any case: that shows them to nobody
      ConditionContext conditionContext = ConditionContext.of(player, currentServer, null, false, "", key -> key.equals("command_args") ? args : variables.get(key));
      ExecutionContext withArguments = context.withValues(Map.of("command_args", args));
      List<String> cancelling = new ArrayList<>();
      String event = TriggerType.COMMAND.id;
      for (Trigger trigger : listening) {
         if (this.begin(new Start(trigger, player, trigger.arguments() ? withArguments : context, conditionContext, event, null), false) && trigger.cancel()) {
            cancelling.add(trigger.name());
         }
      }

      return cancelling;
   }

   private final java.util.Set<String> warnedNotStopped = java.util.concurrent.ConcurrentHashMap.newKeySet();

   /**
    * M17F: a command that triggers asked to stop ran anyway. Said once per trigger and reason, so a busy command cannot
    * flood the console. {@code messageKey} names the reason (signed arguments, the plugin's own command, unknown).
    */
   public void commandNotStopped(List<String> triggers, String command, String messageKey) {
      for (String trigger : triggers) {
         if (this.warnedNotStopped.add(trigger + "\u0000" + messageKey)) {
            this.onError.accept(Messages.server(messageKey, "trigger", trigger, "command", command), null);
         }
      }
   }

   /**
    * The conditions first, then the limits, the same for an event and for a call. The conditions are evaluated once,
    * through {@link Condition#failure}, so the reason the history gives is the decision itself (a {@code chance} roll
    * is not rolled again to explain it).
    *
    * @return null when they hold
    */
   private Decision conditions(Trigger trigger, ConditionContext conditions) {
      String failed = trigger.condition().failure(conditions);
      return failed == null ? null : new Decision(Refusal.CONDITIONS, Text.of("runtime.history.skipped.conditions", "condition", failed));
   }

   /**
    * M43b: after the conditions: whether the run before is over ({@code while-running}), and whether the limits allow one
    * more, which is counted here.
    *
    * @param later runs it when its turn has come; the limits are asked then
    */
   private Gate gate(Trigger trigger, Player player, java.util.function.Consumer<OneAtATime.Ticket> later) {
      if (trigger.whileRunning() == OneAtATime.Mode.SKIP || trigger.whileRunning() == OneAtATime.Mode.QUEUE) {
         // what does not start now must not use up a run
         Gate gate = this.whileRunning(trigger, player, later);
         Decision refused = gate.isOpen() ? this.limits(trigger, player) : null;
         if (refused == null) {
            return gate;
         }

         gate.ticket().giveBack();
         return Gate.closed(refused);
      }

      // and the run before is only ended for one that may start
      Decision refused = this.limits(trigger, player);
      return refused == null ? this.whileRunning(trigger, player, later) : Gate.closed(refused);
   }

   /** M43b: {@code while-running} alone. */
   private Gate whileRunning(Trigger trigger, Player player, java.util.function.Consumer<OneAtATime.Ticket> later) {
      if (trigger.whileRunning() == OneAtATime.Mode.TOGETHER) {
         return Gate.OPEN;
      }

      OneAtATime.Turn turn = OneAtATime.all().ask(trigger.whileRunning(), "trigger " + trigger.stateKey(), player, this.scheduler, later);
      return switch (turn.answer()) {
         case START -> new Gate(null, false, turn.ticket());
         case LATER -> Gate.LATER;
         case NO -> Gate.closed(new Decision(Refusal.RUNNING, Text.of("runtime.history.skipped.running")));
         case FULL -> Gate.closed(new Decision(Refusal.RUNNING, Text.of("runtime.history.skipped.queueFull", "count", WaitingRuns.all().size())));
      };
   }

   /** Claims a run under the trigger's limits. @return null when it may start */
   private Decision limits(Trigger trigger, Player player) {
      if (trigger.limited() && !this.store.tryClaim(player.getUniqueId(), trigger.stateKey(), trigger.cooldownMillis(), trigger.maxTimes())) {
         if (!this.store.available()) {
            return new Decision(Refusal.COOLDOWN, Text.of("runtime.history.skipped.stateUnavailable"));
         }

         int runs = this.store.runCount(player.getUniqueId(), trigger.stateKey());
         if (trigger.maxTimes() > 0 && runs >= trigger.maxTimes()) {
            return new Decision(Refusal.MAX_TIMES, Text.of("runtime.history.skipped.maxTimes", "count", runs, "max", trigger.maxTimes()));
         }

         return new Decision(Refusal.COOLDOWN, Text.of("runtime.history.skipped.cooldown", "cooldown", DurationParser.write(trigger.cooldownMillis())));
      }

      return null;
   }

   /** @param ticket what the run holds until it is over ({@link #whileRunning}), or null */
   private void runActions(Trigger trigger, ExecutionContext context, OneAtATime.Ticket ticket) {
      LoadBook.Entry book = LoadBook.all().of(LoadBook.Kind.TRIGGER, trigger.name());
      book.ran();
      int[] nesting = NESTING.get();
      nesting[0]++;
      AtomicBoolean failed = new AtomicBoolean();
      try {
         trigger.actions().runWithHandlers(
            context.withOrigin(com.bachcter.velocityconduit.actions.LiveDefinitions.trigger(trigger.name())),
            (issue, issueContext) -> this.handleIssue(trigger, issueContext, issue, trigger.onFailure(), failed),
            (issue, issueContext) -> this.handleIssue(trigger, issueContext, issue, trigger.onError(), failed),
            book, ticket
         );
      } finally {
         nesting[0]--;
      }
   }

   /** @param failed whether something failed in this run before */
   private boolean handleIssue(Trigger trigger, ExecutionContext context, ActionSequence.Issue issue, ActionSequence handler, AtomicBoolean failed) {
      // M20: recorded whether or not the trigger has a handler for it
      this.recordIssue(trigger, context, issue, failed.getAndSet(true));
      if (handler == null) {
         // Keep the legacy ActionSequence fallback logging path when no trigger-local handler exists.
         return false;
      }

      try {
         handler.run(context.withValues(com.bachcter.velocityconduit.actions.IssueValues.of(context, issue)));
      } catch (Exception e) {
         this.onError.accept(
            Messages.server("log.trigger.handlerFailed", "trigger", trigger.name(), "file", trigger.file()),
            e
         );
      }
      return true;
   }

   /** M20: an action of a running trigger failed or threw. */
   private void recordIssue(Trigger trigger, ExecutionContext context, ActionSequence.Issue issue, boolean again) {
      try {
         Player player = context == null ? null : context.player();
         // a trigger another trigger started ran on 'chain', even though its context carries the first event's values
         boolean chained = context != null && context.chain() instanceof ChainContext link && link.path().size() > 1;
         String event = chained ? TriggerType.CHAIN.id : context == null ? "" : context.argument("trigger");
         com.bachcter.velocityconduit.actions.ActionOutcome outcome = issue.outcome();
         Text detail = outcome.error() != null
            ? Text.of("runtime.history.failed.error", "action", com.bachcter.velocityconduit.actions.ActionNames.typeOf(issue.action()), "error", errorText(outcome.error()))
            : Text.of("runtime.history.failed.action", "action", com.bachcter.velocityconduit.actions.ActionNames.typeOf(issue.action()),
               "reason", outcome.text() != null ? outcome.text() : Text.raw(outcome.message() == null ? "" : outcome.message()));
         this.history.record(trigger.name(), player == null ? null : player.getUniqueId(), player == null ? null : player.getUsername(), event,
            RunHistory.Outcome.FAILED, detail, again);
      } catch (RuntimeException ignored) {
         // never let the history stop the failure handlers
      }
   }

   // ---------------------------------------------------------------- the look at everybody

   /** M43b: one look on a real proxy, about once a second, spread over the time until the next one. Never throws. */
   public void look(Collection<? extends Player> players) {
      this.looks.spread(players, this.clock.getAsLong());
   }

   /** One look that is done when it returns, with the system clock. */
   public void tick(Collection<? extends Player> players) {
      this.tick(players, this.clock.getAsLong());
   }

   /**
    * One look that is done when it returns: runs every schedule, every conditions_met trigger whose conditions became true,
    * and every interval trigger that is due for a player who is online and on a server. Does nothing while an earlier one is
    * still under way; what is due then is still due at the next one. Never throws.
    */
   public void tick(Collection<? extends Player> players, long now) {
      this.looks.atOnce(players, now);
   }

   /** M43f: starts the triggers of those who have just gone away from the keyboard, or are back. Never throws. */
   public void away(Collection<? extends Player> players, java.util.function.ToLongFunction<Player> idle) {
      for (AwayWatch.Start start : this.away.look(this.live.set(), players, idle)) {
         try {
            // whole seconds: nobody wants to read of milliseconds
            this.fire(start.type(), List.of(start.trigger()), start.player(), null, false, "",
               Map.of("afk_for", com.bachcter.velocityconduit.registry.Clocks.span(start.idle() / 1000L * 1000L)), trigger -> null);
         } catch (Exception e) {
            this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", start.player().getUsername()), e);
         }
      }
   }

   void say(String message, Throwable error) {
      this.onError.accept(message, error);
   }

   /** Whether this visit is the first the proxy has ever seen of the player. */
   boolean isFirstVisit(Player player) {
      return this.firstJoinConnections.contains(player.getUniqueId());
   }

   /** M43c: what the conditions of a command look at. */
   public ConditionContext standing(Player player) {
      return onlineContext(player, player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null), this.isFirstVisit(player));
   }

   /** What a player's conditions can look at between two events. */
   static ConditionContext onlineContext(Player player, String server, boolean firstJoin) {
      return ConditionContext.of(player, server, null, firstJoin, "", null);
   }

   /** An interval trigger is due for a player. */
   void interval(Trigger trigger, Player player, ConditionContext conditions) {
      Map<String, String> variables = Map.of("trigger", TriggerType.INTERVAL.id, "first_join", "false", "previous_server", "", "auth_method", "");
      this.begin(new Start(trigger, player, new ExecutionContext(player, variables::get), conditions, TriggerType.INTERVAL.id, null), false);
   }

   /** The conditions of a conditions_met trigger have become true. They were just asked (a chance would be drawn again), so only the rest is left to ask. */
   void conditionsMet(Trigger trigger, Player player, ConditionContext conditions, boolean first) {
      String event = TriggerType.CONDITIONS_MET.id;
      Map<String, String> variables = Map.of("trigger", event, "first_join", String.valueOf(first), "previous_server", "", "auth_method", "");
      this.begin(new Start(trigger, player, new ExecutionContext(player, variables::get), conditions, event, null), true);
   }

   /** A trigger that runs for the proxy is due: by its clock, or by an event of the proxy. */
   void proxyWide(Trigger trigger, TriggerType type, int onlinePlayers, Map<String, String> extra) {
      if (!trigger.proxyCondition().test(new ProxyConditionContext(onlinePlayers, extra::get))) {
         this.record(trigger.name(), null, type.id, RunHistory.Outcome.SKIPPED, Text.of("runtime.history.skipped.proxyConditions", "players", onlinePlayers));
         return;
      }

      this.beginProxyWide(trigger, type, extra);
   }

   /** M43e: the conditions of a conditions_met trigger of the proxy have become true. They were just asked. */
   void proxyConditionsMet(Trigger trigger) {
      this.beginProxyWide(trigger, TriggerType.CONDITIONS_MET, Map.of());
   }

   private void beginProxyWide(Trigger trigger, TriggerType type, Map<String, String> extra) {
      Map<String, String> variables = new java.util.HashMap<>(extra);
      variables.put("trigger", type.id);
      Gate gate = this.whileRunning(trigger, null, ticket -> this.runProxyWide(trigger, type, variables, ticket));
      if (gate.refusal() != null) {
         this.record(trigger.name(), null, type.id, RunHistory.Outcome.SKIPPED, gate.refusal().detail());
      } else if (gate.isOpen()) {
         this.runProxyWide(trigger, type, variables, gate.ticket());
      }
   }

   /** M43d: what a command needs so that its actions can start triggers. @param typed as players type it, with its '/' */
   public com.bachcter.velocityconduit.actions.ChainLink chainOf(String typed) {
      return new ChainContext(new ChainRun(this.live.chain(), typed, null, null), this, typed);
   }

   private void runProxyWide(Trigger trigger, TriggerType type, Map<String, String> variables, OneAtATime.Ticket ticket) {
      this.record(trigger.name(), null, type.id, RunHistory.Outcome.RAN, null);
      try {
         // M43d: with for_each it can start triggers for players
         ChainContext chain = new ChainContext(new ChainRun(this.live.chain(), trigger.name(), trigger.file(), null), this, trigger.name());
         this.runActions(trigger, ExecutionContext.forProxy(variables::get).withChain(chain), ticket);
      } catch (RuntimeException e) {
         giveBack(ticket);
         this.record(trigger.name(), null, type.id, RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
         throw e;
      }
   }

   // ---------------------------------------------------------------- M32b: started by another plugin

   /** How a run another plugin asked for ended. */
   public enum ExternalStatus {
      /** It started. */
      RAN,
      /** Its conditions or limits said no; the reason says which. */
      SKIPPED,
      /** It was not started at all (not loaded, not callable, the player offline...). */
      REFUSED
   }

   /** What {@link #runExternal} decided, and why (null for an ordinary run). */
   public record ExternalRun(ExternalStatus status, Text reason) {
   }

   /**
    * M32b: another plugin starts a trigger for a player through the API. Only a loaded chain target with
    * {@code external: true} starts; its conditions and limits apply as for an event, it gets a chain of its own, and the
    * history records it on {@code chain}, naming the plugin. The work runs on the scheduler, never on the caller's
    * thread.
    *
    * @param plugin the id of the plugin that asked
    */
   public java.util.concurrent.CompletableFuture<ExternalRun> runExternal(String name, Player player, String plugin) {
      java.util.concurrent.CompletableFuture<ExternalRun> result = new java.util.concurrent.CompletableFuture<>();
      this.scheduler.schedule(0L, () -> {
         try {
            result.complete(this.startExternal(name, player, plugin));
         } catch (Throwable error) {
            result.completeExceptionally(error);
         }
      });
      return result;
   }

   private ExternalRun startExternal(String name, Player player, String plugin) {
      Trigger trigger = this.live.set().find(name);
      if (trigger == null) {
         // not recorded: a plugin could fill the history with names that do not exist
         return new ExternalRun(ExternalStatus.REFUSED, Text.of("runtime.api.unknownTrigger", "trigger", name));
      }

      String event = TriggerType.CHAIN.id;
      if (!trigger.listensToChain() || !trigger.external()) {
         // recorded, so the admin sees that a plugin wants it
         Text reason = Text.of("runtime.history.skipped.notExternal", "plugin", plugin);
         this.record(trigger.name(), player, event, RunHistory.Outcome.SKIPPED, reason);
         return new ExternalRun(ExternalStatus.REFUSED, reason);
      }

      if (!player.isActive()) {
         return new ExternalRun(ExternalStatus.REFUSED, Text.of("runtime.api.playerOffline", "player", player.getUsername()));
      }

      String server = player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
      Map<String, String> variables = Map.of("trigger", event, "first_join", "false", "previous_server", "", "auth_method", "");
      Start start = new Start(trigger, player, new ExecutionContext(player, variables::get), onlineContext(player, server, false), event,
         Text.of("runtime.history.ran.external", "plugin", plugin));
      Gate gate;
      try {
         Decision failed = this.conditions(trigger, start.conditions());
         gate = failed != null ? Gate.closed(failed) : this.gate(trigger, player, ticket -> this.itsTurn(start, ticket));
      } catch (Exception e) {
         this.failed(start, e);
         return new ExternalRun(ExternalStatus.REFUSED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
      }

      if (gate.refusal() != null) {
         this.record(trigger.name(), player, event, RunHistory.Outcome.SKIPPED,
            Text.of("runtime.history.skipped.external", "reason", gate.refusal().detail(), "plugin", plugin));
         return new ExternalRun(ExternalStatus.SKIPPED, gate.refusal().detail());
      }

      if (gate.isOpen()) {
         this.run(start, gate.ticket());
      }

      return new ExternalRun(ExternalStatus.RAN, null);
   }

   /**
    * M32c: another plugin's player event (a spare tag bound to its id) happened: its triggers run as for any event, with
    * the event's values. Handed to the scheduler, never run on the caller's thread.
    */
   public void pluginEvent(TriggerType tag, Player player, Map<String, String> values) {
      this.scheduler.schedule(0L, () -> {
         try {
            this.fire(tag, player, null, false, "", values);
         } catch (Exception e) {
            this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
         }
      });
   }

   /** M32c: another plugin's proxy event happened: its triggers run once for the proxy. */
   public void pluginProxyEvent(TriggerType tag, int onlinePlayers, Map<String, String> values) {
      this.scheduler.schedule(0L, () -> this.proxyEvent(tag, onlinePlayers, values));
   }

   /**
    * M32b: forgets one player's counters of a trigger another plugin may start ({@code external: true}), as
    * {@code /velocityconduit state reset} does. False when nothing was removed, or the trigger is not loaded or not
    * callable: a plugin cannot re-arm a trigger the admin did not hand it.
    */
   public boolean resetExternal(UUID player, String name) {
      Trigger trigger = this.live.set().find(name);
      if (trigger == null || !trigger.listensToChain() || !trigger.external() || player == null) {
         return false;
      }

      return this.store.resetTriggers(player, trigger.stateKey());
   }

   // ---------------------------------------------------------------- chains
   /** A 'run_trigger' step or a 'then' entry of the trigger whose link is given. */
   void call(ChainContext from, String targetName, ExecutionContext context) {
      try {
         this.attempt(from, targetName, context, 0, false);
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.chainCallFailed", "targetName", targetName), e);
      }
   }

   /**
    * One try to start the called trigger.
    *
    * @param tried   0 for the call itself, then 1, 2, ... for each retry
    * @param counted whether the call was counted against chain.max-runs before it had to wait
    */
   private void attempt(ChainContext from, String targetName, ExecutionContext context, int tried, boolean counted) {
      ChainRun run = from.run();
      if (run.aborted()) {
         return;
      }

      // waiting for a retry is like a delay: when the player left meanwhile, the rest is dropped
      if (counted && !context.player().isActive()) {
         return;
      }

      // looked up now, in the live set, so a reload between the call and a retry is honoured
      TriggerSet set = this.live.set();
      String caller = from.path().get(from.path().size() - 1);
      String chain = TriggerType.CHAIN.id;
      Trigger target = set.find(targetName);
      if (target == null) {
         this.record(targetName, context.player(), chain, RunHistory.Outcome.STOPPED, Text.of("log.trigger.chainMissing", "target", targetName, "caller", caller));
         this.abort(run, Messages.server("log.trigger.chainMissing", "target", targetName, "caller", caller));
         return;
      }

      if (!target.listensToChain()) {
         this.record(target.name(), context.player(), chain, RunHistory.Outcome.STOPPED, Text.of("log.trigger.chainNoEvent", "target", target.name(), "caller", caller));
         this.abort(run, Messages.server("log.trigger.chainNoEvent", "target", target.name(), "caller", caller));
         return;
      }

      if (!counted) {
         ChainSettings limits = run.settings().isEndless() ? this.live.chain() : run.settings();
         if (!run.takeRun(limits)) {
            this.record(target.name(), context.player(), chain, RunHistory.Outcome.STOPPED,
               Text.of("runtime.history.stopped.limit", "limit", Text.of("log.trigger.limitRuns", "count", limits.maxRuns()), "caller", caller));
            this.limit(run, "log.trigger.chainLimitRuns", limits.maxRuns());
            return;
         }

         if (from.isOutOfBreath()) {
            LoadBook.all().of(LoadBook.Kind.TRIGGER, target.name()).slowed();
            this.sayOnce(Messages.server("log.trigger.chainSlowed", "target", target.name(), "file", target.file(), "pause", DurationParser.write(ChainContext.BREATH_MILLIS)));
            this.later(run, target, context, ChainContext.BREATH_MILLIS, "log.trigger.chainCallFailed", () -> this.attempt(from, targetName, context, 0, true));
            return;
         }
      }

      List<String> path = extend(from.path(), target.name());
      if (set.graph().depthOf(path) > run.settings().maxDepth()) {
         this.record(target.name(), context.player(), chain, RunHistory.Outcome.STOPPED,
            Text.of("runtime.history.stopped.limit", "limit", Text.of("log.trigger.limitDepth", "count", run.settings().maxDepth()), "caller", caller));
         this.limit(run, "log.trigger.chainLimitDepth", run.settings().maxDepth());
         return;
      }

      Decision failed = this.conditions(target, run.conditions(context.player()));
      Gate gate = failed != null ? Gate.closed(failed)
         : this.gate(target, context.player(), ticket -> this.itsTurn(from, targetName, path, context, tried, ticket));
      if (gate.refusal() != null) {
         this.notNow(from, target, targetName, context, tried, gate.refusal());
      } else if (gate.isOpen()) {
         this.start(from, target, path, context, gate.ticket());
      }
   }

   /** The called trigger does not start: it is asked again, or that was it. */
   private void notNow(ChainContext from, Trigger target, String targetName, ExecutionContext context, int tried, Decision decision) {
      ChainRun run = from.run();
      String caller = from.path().get(from.path().size() - 1);
      if (decision.refusal() == Refusal.RUNNING) {
         // it is what the called trigger wants, not a fault: the chain goes on without it
         this.record(target.name(), context.player(), TriggerType.CHAIN.id, RunHistory.Outcome.SKIPPED, decision.detail());
      } else if (decision.refusal().mayChange && tried < run.settings().retries()) {
         this.record(target.name(), context.player(), TriggerType.CHAIN.id, RunHistory.Outcome.SKIPPED,
            Text.of("runtime.history.skipped.retry", "reason", decision.detail(), "delay", DurationParser.write(run.settings().retryDelayMillis()), "caller", caller));
         long delay = run.settings().retryDelayMillis();
         this.later(run, target, context, delay, "log.trigger.chainRetryFailed", () -> this.attempt(from.after(delay), targetName, context, tried + 1, true));
      } else {
         this.refused(from, target, context, decision);
      }
   }

   /**
    * A call that is made after a while, unless the player has left by then.
    *
    * @param failed what the console says when it throws
    */
   private void later(ChainRun run, Trigger target, ExecutionContext context, long millis, String failed, Runnable call) {
      Player player = context.player();
      if (!player.isActive()) {
         return;
      }

      WaitingRuns.Kept kept = WaitingRuns.all().keep(target, player, () -> {
         run.goesOn();
         try {
            call.run();
         } catch (StackOverflowError overflow) {
            this.outOfStack(run, target);
         } catch (Exception e) {
            this.onError.accept(Messages.server(failed, "targetName", target.name()), e);
         }
      }, run::goesOn);
      if (kept == null) {
         if (WaitingRuns.all().say(System.currentTimeMillis())) {
            this.onError.accept(Messages.server("log.trigger.noRoomToRetry", "target", target.name(), "file", target.file(), "count", WaitingRuns.all().size()), null);
         }
      } else if (this.waits(run, target.name())) {
         kept.after(millis, this.scheduler);
      } else {
         kept.drop();
      }
   }

   /**
    * M43b: one more list or call of the chain waits.
    *
    * @param trigger whose list it is, or who is called
    * @return false when it must not: the chain is stopped, for it grows without end
    */
   boolean waits(ChainRun run, String trigger) {
      if (run.waits()) {
         return true;
      }

      if (run.abort()) {
         ConditionContext who = run.conditions();
         this.history.record(trigger, who == null ? null : who.playerId(), who == null ? null : who.username(), TriggerType.CHAIN.id,
            RunHistory.Outcome.STOPPED, Text.of("log.trigger.chainGrows", "count", ChainRun.MOST_WAITING));
         this.sayOnce(Messages.server("log.trigger.chainStopped", "rootLabel", run.rootLabel(),
            "reason", Messages.server("log.trigger.chainGrows", "count", ChainRun.MOST_WAITING)));
      }

      return false;
   }

   /** {@code while-running: queue} of a called trigger: the run before is over. The trigger as it is now runs, if it is still there. */
   private void itsTurn(ChainContext from, String targetName, List<String> path, ExecutionContext context, int tried, OneAtATime.Ticket ticket) {
      Trigger now = this.live.set().find(targetName);
      if (now == null || !now.listensToChain() || from.run().aborted() || !context.player().isActive()) {
         ticket.giveBack();
         return;
      }

      try {
         Decision refused = this.limits(now, context.player());
         if (refused != null) {
            ticket.giveBack();
            this.notNow(from, now, targetName, context, tried, refused);
            return;
         }
      } catch (Exception e) {
         ticket.giveBack();
         this.onError.accept(Messages.server("log.trigger.chainCallFailed", "targetName", targetName), e);
         return;
      }

      this.start(from, now, path, context, ticket);
   }

   /** The called trigger runs. @param ticket what it holds until it is over ({@link #whileRunning}), or null */
   private void start(ChainContext from, Trigger target, List<String> path, ExecutionContext context, OneAtATime.Ticket ticket) {
      ChainRun run = from.run();
      this.record(target.name(), context.player(), TriggerType.CHAIN.id, RunHistory.Outcome.RAN,
         Text.of("runtime.history.ran.chain", "caller", from.path().get(from.path().size() - 1)));
      ExecutionContext inner = context.withChain(from.next(path));
      if (NESTING.get()[0] >= MAX_NESTING) {
         // many triggers started inside one another without a pause: go on with a fresh stack instead of a deeper one
         if (this.waits(run, target.name())) {
            this.scheduler.schedule(0L, () -> {
               run.goesOn();
               this.runCalled(run, target, context, inner, ticket);
            });
         } else {
            giveBack(ticket);
         }
      } else {
         this.runCalled(run, target, context, inner, ticket);
      }
   }

   private void runCalled(ChainRun run, Trigger target, ExecutionContext context, ExecutionContext inner, OneAtATime.Ticket ticket) {
      try {
         this.runActions(target, inner, ticket);
      } catch (StackOverflowError overflow) {
         giveBack(ticket);
         this.outOfStack(run, target);
      } catch (Exception e) {
         giveBack(ticket);
         this.chainFailed(target, context, e);
      }
   }

   private void chainFailed(Trigger target, ExecutionContext context, Exception e) {
      this.record(target.name(), context.player(), TriggerType.CHAIN.id, RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
      this.onError.accept(Messages.server("log.trigger.failedTarget", "target", target.name(), "file", target.file()), e);
   }

   /** The call was refused for good (no retry left, or one that cannot help). */
   private void refused(ChainContext from, Trigger target, ExecutionContext context, Decision decision) {
      Refusal refusal = decision.refusal();
      ChainRun run = from.run();
      ChainGraph graph = this.live.set().graph();
      String head = null;

      // inside a loop, the first trigger of that loop on the way here is where the loop starts over
      if (graph.inLoop(target.name())) {
         for (String name : from.path()) {
            if (graph.group(name) == graph.group(target.name())) {
               head = name;
               break;
            }
         }
      }

      String caller = from.path().get(from.path().size() - 1);
      // M20: the target did not start; outside a loop that also stops the chain, and the history says so
      this.record(target.name(), context.player(), TriggerType.CHAIN.id, RunHistory.Outcome.SKIPPED,
         Text.of(head == null ? "runtime.history.skipped.chainStopped" : "runtime.history.skipped.chainLoop", "reason", decision.detail(), "caller", caller));
      if (head == null) {
         // a trigger that does not want to start is no fault: the console hears it once, and the history has every time
         if (run.abort()) {
            this.sayOnce(Messages.server("log.trigger.chainStopped", "rootLabel", run.rootLabel(),
               "reason", Messages.server("log.trigger.chainRefused", "target", target.name(), "caller", caller, "reason", Messages.server(refusal.reason))));
         }
      } else if (!ChainGraph.key(head).equals(ChainGraph.key(target.name()))) {
         // a later trigger of the loop was refused: start over at the first one (a new call, so it counts and is checked)
         this.attempt(from, head, context, 0, false);
      }
      // else: the first trigger of the loop does not want to start again, which is how a loop ends
   }

   /** Stops the whole chain, once, with the reason in the log. */
   private void abort(ChainRun run, String reason) {
      if (run.abort()) {
         this.tell(run, Messages.server("log.trigger.chainStopped", "rootLabel", run.rootLabel(), "reason", reason));
      }
   }

   /** Something about a chain. Loops without a limit all end at once when their trigger is switched off: one line is enough for that. */
   private void tell(ChainRun run, String message) {
      if (run.settings().isEndless()) {
         this.sayOnce(message);
      } else {
         this.onError.accept(message, null);
      }
   }

   private void sayOnce(String message) {
      if (this.saidOnce.add(message)) {
         this.onError.accept(message, null);
      }
   }

   /**
    * A chain used up the Java stack instead of reaching one of its own limits. It is reported as a stopped chain
    * (once) so a chain is never truncated silently, and the caller continues; the message is built before the stop
    * flag is set, so when the stack is still too tight to build it the overflow reaches a shallower handler that
    * reports it there.
    */
   private void outOfStack(ChainRun run, Trigger trigger) {
      String message = Messages.server("log.trigger.outOfStack", "rootLabel", run.rootLabel(), "target", trigger.name(), "file", trigger.file());
      if (run.abort()) {
         this.onError.accept(message, null);
         try {
            ConditionContext who = run.conditions();
            this.history.record(trigger.name(), who == null ? null : who.playerId(), who == null ? null : who.username(),
               TriggerType.CHAIN.id, RunHistory.Outcome.STOPPED, Text.of("runtime.history.stopped.outOfStack"));
         } catch (StackOverflowError | RuntimeException ignored) {
            // the stack is still too tight to record it: the console line above already says it
         }
      }
   }

   /** A limit was reached; that branch ends and the log says so once per event, and how to raise it. */
   private void limit(ChainRun run, String message, int limit) {
      if (run.firstLimitReport()) {
         this.tell(run, Messages.server(message, "rootLabel", run.rootLabel(), "count", limit));
      }
   }

   /** The path with the trigger added; when it is already on the path (a loop turning), the path goes back to it. */
   private static List<String> extend(List<String> path, String name) {
      String key = ChainGraph.key(name);

      for (int index = 0; index < path.size(); index++) {
         if (ChainGraph.key(path.get(index)).equals(key)) {
            return new ArrayList<>(path.subList(0, index + 1));
         }
      }

      List<String> longer = new ArrayList<>(path);
      longer.add(name);
      return longer;
   }

   /** M17F.2: the client's language as conditions read it ({@code vi_vn}), or null. */
   public static String locale(Player player) {
      try {
         java.util.Locale locale = player.getEffectiveLocale();
         return locale == null ? null : locale.toString().toLowerCase(Locale.ROOT);
      } catch (RuntimeException e) {
         return null;
      }
   }

   /** M17F.2: the client's brand, lower case, or null before the client has sent it. */
   public static String brand(Player player) {
      try {
         String brand = player.getClientBrand();
         return brand == null ? null : brand.trim().toLowerCase(Locale.ROOT);
      } catch (RuntimeException e) {
         return null;
      }
   }

   /** M17F: the protocol number of the player's client, or -1 when it cannot be read. */
   public static int protocol(Player player) {
      try {
         return player.getProtocolVersion() == null ? -1 : player.getProtocolVersion().getProtocol();
      } catch (RuntimeException e) {
         return -1;
      }
   }

   private static String lower(String text) {
      return text == null ? null : text.toLowerCase(Locale.ROOT);
   }
}
