package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.CommandAction;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.WaitingRuns;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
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
 * </ul>
 *
 * <p><b>interval.</b> A trigger with 'on: interval' runs every 'every' for each player who is online and on a server.
 * {@link #tick} is called about once a second by a repeating task; it keeps one timer per player and trigger, in
 * memory only. A timer starts when the player joins (and is dropped when they leave), a late tick runs a trigger once
 * and does not make up for the missed runs, and a reload that changes or removes a trigger needs no rescheduling,
 * because the live set is read on every tick. Every run is the root of its own chain, like an event. Two ticks never
 * run at the same time (M40f, {@link Look}): one that comes while another is still busy leaves everything to the next.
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
 * a minute that passed while the tick before was busy ({@link #LATE_MINUTES} at most).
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
      MAX_TIMES(false, "log.trigger.refusedMaxTimes");

      /** Whether trying again later can help. */
      final boolean mayChange;
      /** The message key of the reason, shown in the server's language. */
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
   /** Interval timers per player: trigger key to {next run, every}. */
   private final Map<UUID, Map<String, long[]>> intervals = new ConcurrentHashMap<>();
   /**
    * M37: for each player on the proxy, whether the conditions of each conditions_met trigger held at the last look. The
    * player's entry is made once their join has been handled, so first_join and last_seen already have their answer.
    */
   private final Map<UUID, Map<String, Boolean>> conditionsHeld = new ConcurrentHashMap<>();
   /** M37: the conditions_met triggers whose conditions threw at the last look; said once, not every second. */
   private final Set<String> conditionsBroken = ConcurrentHashMap.newKeySet();
   /** Timers of the interval triggers that run for the proxy: trigger key to {next run, every}. */
   private final Map<String, long[]> proxyTimers = new ConcurrentHashMap<>();
   /** The last minute (epoch minutes) each schedule trigger has looked at; a run needs the minute to change. */
   private final Map<String, Long> scheduleMinutes = new ConcurrentHashMap<>();
   /** The local minute each schedule trigger last ran in, so the repeated hour when daylight saving time ends runs it once. */
   private final Map<String, LocalDateTime> scheduleFired = new ConcurrentHashMap<>();
   /** M40f: how many minutes late a schedule trigger still runs, when the ticks before were busy during its minute. */
   private static final long LATE_MINUTES = 5L;
   /** M40f: a trigger that has not come back for this long is left to itself, and the ticks go on without it. */
   static final long STUCK_AFTER_MILLIS = 10_000L;
   /** M40f: the tick under way, or null. */
   private final AtomicReference<Look> look = new AtomicReference<>();
   /** M40f: the triggers that hold up a tick which was given up; left out until they come back, or a reload replaces them. */
   private final Set<Trigger> stuck = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

   /**
    * M40f: one tick, and what it is busy with. While it runs, the ticks after it stand back, so nobody gets a message
    * twice; each of them also sees whether this one gets on. Without that, a single trigger that never returns (a
    * placeholder of another plugin, waiting for its database) would hold up all the others for good.
    */
   private static final class Look {
      final Thread thread = Thread.currentThread();
      /** Written by the tick before every step; {@code step} last, so whoever reads it first sees the other two. */
      private Trigger trigger;
      private String player;
      private volatile int step;
      /** What the ticks that stood back saw last, and since when. */
      private int seen = -1;
      private long seenSince;

      void on(Trigger trigger, Player player) {
         this.trigger = trigger;
         this.player = player == null ? null : player.getUsername();
         this.step++;
      }

      /** Whether it has been at the same step for {@link #STUCK_AFTER_MILLIS}, as seen by a tick at {@code now}. */
      synchronized boolean isStuck(long now) {
         int step = this.step;
         if (step != this.seen) {
            this.seen = step;
            this.seenSince = now;
         }

         return step > 0 && now - this.seenSince >= STUCK_AFTER_MILLIS;
      }
   }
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
      TriggerSet set = TriggerFactory.parse(sources, problems, chain, this.registries);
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
      this.live = new Live(set, this.live.chain());
   }

   /** Makes the given set and chain limits the live ones, together. */
   public void apply(TriggerSet set, ChainSettings chain) {
      this.live = new Live(set, chain);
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
         if (previousServer == null && arrival != null) {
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
            this.startIntervals(player);
            this.conditionsHeld.put(player.getUniqueId(), new ConcurrentHashMap<>());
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
         this.intervals.remove(player.getUniqueId());
         this.conditionsHeld.remove(player.getUniqueId());
         StoppedServers.Arrival lost = this.stopped.over(player);
         if (lost != null) {
            lost.triggers().forEach(trigger -> this.record(trigger.name(), player, TriggerType.SERVER_STOPPED.id, RunHistory.Outcome.SKIPPED, Text.of("runtime.history.skipped.nowhere", "server", lost.from())));
         }
         this.store.touch(player.getUniqueId());
         this.store.rememberName(player.getUniqueId(), player.getUsername());
         this.fire(TriggerType.DISCONNECT, player, null, false);
         com.bachcter.velocityconduit.actions.WaitingRuns.all().left(player);
         com.bachcter.velocityconduit.animation.Animations.all().left(player);
         com.bachcter.velocityconduit.state.Visits.left(player.getUniqueId());
         this.locales.remove(player.getUniqueId());
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.handlingFailed", "username", player.getUsername()), e);
      }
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
         List<Trigger> admitted = new ArrayList<>();
         ConditionContext conditions = new ConditionContext(player.getUsername(), lower(name), null, false, player::hasPermission, "",
            player.getUniqueId(), protocol(player), locale(player), brand(player));
         if (down && player.isActive()) {
            for (Trigger trigger : this.live.set().get(TriggerType.SERVER_STOPPED)) {
               if (this.admitted(trigger, player, conditions, TriggerType.SERVER_STOPPED.id)) {
                  admitted.add(trigger);
               }
            }
         }

         return admitted.isEmpty() ? java.util.concurrent.CompletableFuture.completedFuture(java.util.Optional.empty())
            : this.stopped.fall(player, name, admitted, conditions, new ExecutionContext(player, stoppedValues(name)::get));
      });
   }

   /** For checks: whether a server answers, instead of a ping. */
   public void serversAnswer(java.util.function.Function<com.velocitypowered.api.proxy.server.RegisteredServer, java.util.concurrent.CompletableFuture<Boolean>> up) {
      this.stopped.answering(up);
   }

   private static Map<String, String> stoppedValues(String server) {
      return Map.of("trigger", TriggerType.SERVER_STOPPED.id, "first_join", "false", "previous_server", server, "auth_method", "", "stopped_server", server);
   }

   /** The player whose server stopped has arrived: the actions of the triggers that were let through then. */
   private void arrived(Player player, StoppedServers.Arrival arrival) {
      Live current = this.live;
      ExecutionContext context = new ExecutionContext(player, stoppedValues(arrival.from())::get);
      for (Trigger trigger : arrival.triggers()) {
         this.start(current, trigger, player, context, arrival.conditions(), TriggerType.SERVER_STOPPED.id);
      }
   }

   /** Runs one trigger as the root of a chain of its own, and records how that went. */
   private void start(Live current, Trigger trigger, Player player, ExecutionContext context, ConditionContext conditions, String event) {
      ChainRun run = new ChainRun(current.chain(), trigger, conditions);
      try {
         run.takeRun();
         this.record(trigger.name(), player, event, RunHistory.Outcome.RAN, null);
         this.runActions(trigger, context.withChain(new ChainContext(run, this, List.of(trigger.name()))));
      } catch (StackOverflowError overflow) {
         this.outOfStack(run, trigger);
      } catch (Exception e) {
         this.record(trigger.name(), player, event, RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
         this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
      }
   }

   /** M17i: an event of the proxy itself (start, reload, shutdown): runs its proxy-wide triggers. */
   public void proxyEvent(TriggerType type, int onlinePlayers, Map<String, String> values) {
      try {
         for (Trigger trigger : this.live.set().get(type)) {
            try {
               this.runProxyWide(trigger, type, Math.max(0, onlinePlayers), values == null ? Map.of() : values);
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
      Live current = this.live;
      List<Trigger> listening = current.set().get(TriggerType.SERVER_CONNECT);
      if (listening.isEmpty() || player == null || previous == null || target == null) {
         return List.of();
      }

      Map<String, String> variables = Map.of("trigger", TriggerType.SERVER_CONNECT.id, "first_join", "false", "previous_server", previous,
         "auth_method", "", "target_server", target);
      ExecutionContext context = new ExecutionContext(player, variables::get);
      ConditionContext conditionContext = new ConditionContext(player.getUsername(), lower(previous), null, false, player::hasPermission, "",
         player.getUniqueId(), protocol(player), locale(player), brand(player));
      List<String> cancelling = new ArrayList<>();
      String event = TriggerType.SERVER_CONNECT.id;
      for (Trigger trigger : listening) {
         ChainRun run = null;
         try {
            if (!trigger.matchesServers(previous, target)) {
               this.record(trigger.name(), player, event, RunHistory.Outcome.SKIPPED, serversSkipped(previous, target));
               continue;
            }

            if (!this.admitted(trigger, player, conditionContext, event)) {
               continue;
            }

            if (trigger.cancel()) {
               cancelling.add(trigger.name());
            }

            run = new ChainRun(current.chain(), trigger, conditionContext);
            run.takeRun();
            this.record(trigger.name(), player, event, RunHistory.Outcome.RAN, null);
            this.runActions(trigger, context.withChain(new ChainContext(run, this, List.of(trigger.name()))));
         } catch (StackOverflowError overflow) {
            if (run != null) {
               this.outOfStack(run, trigger);
            }
         } catch (Exception e) {
            this.record(trigger.name(), player, event, RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
            this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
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
      Live current = this.live;
      List<Trigger> listening = current.set().get(type);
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
      ConditionContext conditionContext = new ConditionContext(
         player.getUsername(), lower(currentServer), lower(previousServer), firstJoin, player::hasPermission, authMethod,
         player.getUniqueId(), protocol(player), locale(player), brand(player)
      );

      for (Trigger trigger : listening) {
         ChainRun run = null;
         try {
            if (type == TriggerType.SERVER_SWITCH && !trigger.matchesServers(previousServer, currentServer)) {
               this.record(trigger.name(), player, type.id, RunHistory.Outcome.SKIPPED, serversSkipped(previousServer, currentServer));
               continue;
            }

            Text notForIt = unwanted.apply(trigger);
            if (notForIt != null) {
               this.record(trigger.name(), player, type.id, RunHistory.Outcome.SKIPPED, notForIt);
               continue;
            }

            if (!this.admitted(trigger, player, conditionContext, type.id)) {
               continue;
            }

            // each trigger an event starts is the root of its own chain, with its own run budget and stop flag
            run = new ChainRun(current.chain(), trigger, conditionContext);
            run.takeRun();
            this.record(trigger.name(), player, type.id, RunHistory.Outcome.RAN, null);
            this.runActions(trigger, context.withChain(new ChainContext(run, this, List.of(trigger.name()))));
         } catch (StackOverflowError overflow) {
            if (run != null) {
               this.outOfStack(run, trigger);
            }
         } catch (Exception e) {
            this.record(trigger.name(), player, type.id, RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
            this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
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
      Live current = this.live;
      List<Trigger> listening = current.set().get(TriggerType.COMMAND);
      if (listening.isEmpty() || player == null) {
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
      ConditionContext conditionContext = new ConditionContext(
         player.getUsername(), lower(currentServer), null, false, player::hasPermission, "", player.getUniqueId(), protocol(player), locale(player), brand(player)
      );
      // decision 4: the arguments reach the actions only for a trigger that asks for them, as plain text
      String args = text.contains(" ") ? PlaceholderRegistry.cut(text.substring(text.indexOf(' ') + 1).trim()) : "";
      ExecutionContext withArguments = context.withValues(Map.of("command_args", args));
      List<String> cancelling = new ArrayList<>();
      String event = TriggerType.COMMAND.id;
      for (Trigger trigger : listening) {
         ChainRun run = null;
         try {
            // M20: a command the trigger does not watch is not recorded: that would be every command every player types
            if (!trigger.matchesCommand(text) || !this.admitted(trigger, player, conditionContext, event)) {
               continue;
            }

            if (trigger.cancel()) {
               cancelling.add(trigger.name());
            }

            run = new ChainRun(current.chain(), trigger, conditionContext);
            run.takeRun();
            this.record(trigger.name(), player, event, RunHistory.Outcome.RAN, null);
            this.runActions(trigger, (trigger.arguments() ? withArguments : context).withChain(new ChainContext(run, this, List.of(trigger.name()))));
         } catch (StackOverflowError overflow) {
            if (run != null) {
               this.outOfStack(run, trigger);
            }
         } catch (Exception e) {
            this.record(trigger.name(), player, event, RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
            this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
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
    * @return null when it may start
    */
   private Decision evaluate(Trigger trigger, Player player, ConditionContext conditions) {
      String failed = trigger.condition().failure(conditions);
      if (failed != null) {
         return new Decision(Refusal.CONDITIONS, Text.of("runtime.history.skipped.conditions", "condition", failed));
      }

      return this.limits(trigger, player);
   }

   /** The second half of {@link #evaluate}: claims a run under the trigger's limits. @return null when it may start */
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

   /**
    * M20: the conditions and limits for an event, recorded when they refuse. @return true when the trigger may start
    */
   private boolean admitted(Trigger trigger, Player player, ConditionContext conditions, String event) {
      Decision decision = this.evaluate(trigger, player, conditions);
      if (decision == null) {
         return true;
      }

      this.record(trigger.name(), player, event, RunHistory.Outcome.SKIPPED, decision.detail());
      return false;
   }

   private void runActions(Trigger trigger, ExecutionContext context) {
      int[] nesting = NESTING.get();
      nesting[0]++;
      AtomicBoolean failed = new AtomicBoolean();
      try {
         trigger.actions().runWithHandlers(
            context,
            (issue, issueContext) -> this.handleIssue(trigger, issueContext, issue, trigger.onFailure(), failed),
            (issue, issueContext) -> this.handleIssue(trigger, issueContext, issue, trigger.onError(), failed)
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

      Map<String, String> values = Map.of(
         "failed_action", com.bachcter.velocityconduit.actions.ActionNames.typeOf(issue.action()),
         "failed_command", issue.action() instanceof CommandAction command ? command.command() : "",
         "failure_reason", failureReason(context, issue.outcome()),
         "error", formatError(context, issue.outcome().error())
      );
      try {
         handler.run(context.withValues(values));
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

   /** The failure reason in the language of the player the handler runs for (the server's language without one). */
   private static String failureReason(ExecutionContext context, com.bachcter.velocityconduit.actions.ActionOutcome outcome) {
      if (outcome.text() == null) {
         return outcome.message() == null ? "" : outcome.message();
      }

      Player player = context == null ? null : context.player();
      return player == null ? com.bachcter.velocityconduit.i18n.Messages.server(outcome.text())
         : com.bachcter.velocityconduit.i18n.Messages.render(player, outcome.text());
   }

   private static String formatError(ExecutionContext context, Throwable error) {
      if (error == null) {
         return "";
      }
      // A translatable runtime error is named by the standard exception it extends (IllegalStateException...).
      String type = error instanceof com.bachcter.velocityconduit.i18n.Text.Localized
         ? error.getClass().getSuperclass().getSimpleName() : error.getClass().getSimpleName();
      String message = error.getMessage();
      if (message != null && !message.isBlank() && error instanceof com.bachcter.velocityconduit.i18n.Text.Localized) {
         Player player = context == null ? null : context.player();
         com.bachcter.velocityconduit.i18n.Text text = com.bachcter.velocityconduit.i18n.Text.of(error);
         message = player == null ? com.bachcter.velocityconduit.i18n.Messages.server(text) : com.bachcter.velocityconduit.i18n.Messages.render(player, text);
      }
      return message == null || message.isBlank() ? type : type + ": " + message;
   }

   // ---------------------------------------------------------------- interval

   /** The player joined the proxy: starts their timers (one 'every' from now, or at once with 'start: join'). */
   private void startIntervals(Player player) {
      List<Trigger> list = this.live.set().playerIntervals();
      if (list.isEmpty()) {
         return;
      }

      long now = this.clock.getAsLong();
      Map<String, long[]> timers = new ConcurrentHashMap<>();
      for (Trigger trigger : list) {
         timers.put(trigger.stateKey(), new long[]{trigger.startOnJoin() ? now : now + trigger.everyMillis(), trigger.everyMillis()});
      }

      this.intervals.put(player.getUniqueId(), timers);
   }

   /** One tick of the interval clock, with the system clock. Call about once a second. */
   public void tick(Collection<? extends Player> players) {
      this.tick(players, this.clock.getAsLong());
   }

   /**
    * One tick of the interval clock: runs every schedule, every conditions_met trigger whose conditions became true, and
    * every interval trigger that is due for a player who is online and on a server. A player or trigger the timers do not know yet (a reload added the trigger) starts counting from now.
    * Does nothing while an earlier tick is still under way; what is due then is still due at the next one. Never throws.
    */
   public void tick(Collection<? extends Player> players, long now) {
      Look mine = new Look();
      Look busy = this.look.compareAndExchange(null, mine);
      if (busy != null && !this.goOnWithout(busy, mine, now)) {
         return;
      }

      try {
         Live current = this.live;
         List<Player> online = new ArrayList<>(players);
         this.tickProxyWide(mine, current, now, online.size());
         this.tickConditions(mine, current, online);
         this.tickIntervals(mine, current, online, now);
      } finally {
         if (!this.look.compareAndSet(mine, null)) {
            // it was given up, and what held it up has come back after all: that trigger may run again
            this.stuck.remove(mine.trigger);
         }
      }
   }

   /** Whether this tick takes the place of the one under way, because that one is stuck in a trigger. */
   private boolean goOnWithout(Look busy, Look mine, long now) {
      if (!busy.isStuck(now)) {
         return false;
      }

      Trigger trigger = busy.trigger;
      this.stuck.add(trigger);
      if (!this.look.compareAndSet(busy, mine)) {
         this.stuck.remove(trigger);
         return false;
      }

      Throwable where = new Throwable(trigger.name());
      where.setStackTrace(busy.thread.getStackTrace());
      this.onError.accept(Messages.server("log.trigger.stuck", "trigger", trigger.name(), "file", trigger.file(),
         "player", busy.player == null ? Text.of("log.debug.proxy") : busy.player, "seconds", STUCK_AFTER_MILLIS / 1000L), where);
      return true;
   }

   /** Whether the tick may take its next step: false once another has taken its place. */
   private boolean goesOn(Look mine, Trigger trigger, Player player) {
      if (this.look.get() != mine) {
         return false;
      }

      mine.on(trigger, player);
      return true;
   }

   private List<Trigger> notStuck(List<Trigger> list) {
      return this.stuck.isEmpty() ? list : list.stream().filter(trigger -> !this.stuck.contains(trigger)).toList();
   }

   private void tickIntervals(Look mine, Live current, List<Player> online, long now) {
      try {
         List<Trigger> list = current.set().playerIntervals();
         if (list.isEmpty()) {
            this.intervals.clear();
            return;
         }

         Set<UUID> ids = new java.util.HashSet<>();
         Set<String> keys = new java.util.HashSet<>();
         for (Trigger trigger : list) {
            keys.add(trigger.stateKey());
         }

         List<Trigger> running = this.notStuck(list);
         for (Player player : online) {
            ids.add(player.getUniqueId());
            try {
               this.tickPlayer(mine, current, running, keys, player, now);
            } catch (Exception e) {
               this.onError.accept(Messages.server("log.trigger.intervalFailed", "username", player.getUsername()), e);
            }
         }

         this.intervals.keySet().removeIf(id -> !ids.contains(id));
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.intervalClockFailed"), e);
      }
   }

   /**
    * When an interval that was due at {@code due} runs again. It goes on from when it was due, not from when the clock came
    * by, or an interval of a second would now and then miss one; only one that is far behind starts anew.
    */
   static long next(long due, long every, long now) {
      return now - due < Math.max(every, 1500L) ? due + every : now + every;
   }

   private void tickPlayer(Look mine, Live current, List<Trigger> list, Set<String> keys, Player player, long now) {
      if (!player.isActive()) {
         return;
      }

      String server = player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
      if (server == null) {
         return;
      }

      Map<String, long[]> timers = this.intervals.computeIfAbsent(player.getUniqueId(), id -> new ConcurrentHashMap<>());
      timers.keySet().removeIf(key -> !keys.contains(key));

      for (Trigger trigger : list) {
         long[] timer = timers.get(trigger.stateKey());
         if (timer == null || timer[1] != trigger.everyMillis()) {
            timers.put(trigger.stateKey(), new long[]{now + trigger.everyMillis(), trigger.everyMillis()});
            continue;
         }

         if (now < timer[0]) {
            continue;
         }

         if (!this.goesOn(mine, trigger, player)) {
            return;
         }

         // replaced only while it is still the same timer, so a tick that took over cannot run it a second time
         if (timers.replace(trigger.stateKey(), timer, new long[]{next(timer[0], trigger.everyMillis(), now), trigger.everyMillis()})) {
            this.runInterval(current, trigger, player, server);
         }
      }
   }

   private void runInterval(Live current, Trigger trigger, Player player, String server) {
      ChainRun run = null;
      try {
         Map<String, String> variables = Map.of("trigger", TriggerType.INTERVAL.id, "first_join", "false", "previous_server", "", "auth_method", "");
         ExecutionContext context = new ExecutionContext(player, variables::get);
         ConditionContext conditions = this.onlineContext(player, server, false);
         if (!this.admitted(trigger, player, conditions, TriggerType.INTERVAL.id)) {
            return;
         }

         run = new ChainRun(current.chain(), trigger, conditions);
         run.takeRun();
         this.record(trigger.name(), player, TriggerType.INTERVAL.id, RunHistory.Outcome.RAN, null);
         this.runActions(trigger, context.withChain(new ChainContext(run, this, List.of(trigger.name()))));
      } catch (StackOverflowError overflow) {
         if (run != null) {
            this.outOfStack(run, trigger);
         }
      } catch (Exception e) {
         this.record(trigger.name(), player, TriggerType.INTERVAL.id, RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
         this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
      }
   }

   // ---------------------------------------------------------------- triggers without a player

   /** What a player's conditions can look at between two events. */
   private ConditionContext onlineContext(Player player, String server, boolean firstJoin) {
      return new ConditionContext(player.getUsername(), lower(server), null, firstJoin, player::hasPermission, "", player.getUniqueId(), protocol(player), locale(player), brand(player));
   }

   // ---------------------------------------------------------------- conditions_met

   /** Looks at the conditions of every conditions_met trigger for every player who has joined. Never throws. */
   private void tickConditions(Look mine, Live current, List<Player> online) {
      try {
         List<Trigger> list = current.set().get(TriggerType.CONDITIONS_MET);
         Set<String> keys = new java.util.HashSet<>();
         for (Trigger trigger : list) {
            keys.add(trigger.stateKey());
         }

         // a trigger that is gone, disabled or no longer waits for its conditions is forgotten, so it starts anew later
         this.conditionsBroken.retainAll(keys);
         this.conditionsHeld.values().forEach(held -> held.keySet().retainAll(keys));
         List<Trigger> running = this.notStuck(list);
         if (running.isEmpty()) {
            return;
         }

         for (Player player : online) {
            Map<String, Boolean> held = this.conditionsHeld.get(player.getUniqueId());
            String server = held == null || !player.isActive() ? null
               : player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
            if (server == null) {
               continue;
            }

            for (Trigger trigger : running) {
               if (!this.goesOn(mine, trigger, player)) {
                  return;
               }

               this.lookAtConditions(current, trigger, player, server, held);
            }
         }
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.conditionsClockFailed"), e);
      }
   }

   private void lookAtConditions(Live current, Trigger trigger, Player player, String server, Map<String, Boolean> held) {
      boolean first = this.firstJoinConnections.contains(player.getUniqueId());
      ConditionContext conditions = this.onlineContext(player, server, first);
      boolean met;
      try {
         met = trigger.condition().test(conditions);
         this.conditionsBroken.remove(trigger.stateKey());
      } catch (Exception e) {
         if (this.conditionsBroken.add(trigger.stateKey())) {
            this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
         }
         return;
      }

      Boolean before = held.put(trigger.stateKey(), met);
      if (met && !Boolean.TRUE.equals(before)) {
         this.runConditionsMet(current, trigger, player, conditions, first);
      }
   }

   private void runConditionsMet(Live current, Trigger trigger, Player player, ConditionContext conditions, boolean first) {
      String event = TriggerType.CONDITIONS_MET.id;
      ChainRun run = null;
      try {
         // the conditions were just looked at (a chance would be drawn again), so only the limits are left to ask
         Decision refused = this.limits(trigger, player);
         if (refused != null) {
            this.record(trigger.name(), player, event, RunHistory.Outcome.SKIPPED, refused.detail());
            return;
         }

         Map<String, String> variables = Map.of("trigger", event, "first_join", String.valueOf(first), "previous_server", "", "auth_method", "");
         ExecutionContext context = new ExecutionContext(player, variables::get);
         run = new ChainRun(current.chain(), trigger, conditions);
         run.takeRun();
         this.record(trigger.name(), player, event, RunHistory.Outcome.RAN, null);
         this.runActions(trigger, context.withChain(new ChainContext(run, this, List.of(trigger.name()))));
      } catch (StackOverflowError overflow) {
         if (run != null) {
            this.outOfStack(run, trigger);
         }
      } catch (Exception e) {
         this.record(trigger.name(), player, event, RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.exception", "error", errorText(e)));
         this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
      }
   }

   /** Runs the schedule triggers and the proxy-wide interval triggers that are due. Never throws. */
   private void tickProxyWide(Look mine, Live current, long now, int onlinePlayers) {
      try {
         List<Trigger> list = current.set().proxyWide();
         Set<String> scheduleKeys = new java.util.HashSet<>();
         Set<String> intervalKeys = new java.util.HashSet<>();
         for (Trigger trigger : list) {
            if (trigger.schedule() != null) {
               scheduleKeys.add(trigger.stateKey());
            } else if (trigger.listensToInterval()) {
               intervalKeys.add(trigger.stateKey());
            }
         }

         // a trigger that was removed, or changed to the other kind, starts from scratch if it comes back
         this.scheduleMinutes.keySet().removeIf(key -> !scheduleKeys.contains(key));
         this.scheduleFired.keySet().removeIf(key -> !scheduleKeys.contains(key));
         this.proxyTimers.keySet().removeIf(key -> !intervalKeys.contains(key));

         long minute = Math.floorDiv(now, 60_000L);
         for (Trigger trigger : this.notStuck(list)) {
            if (!this.goesOn(mine, trigger, null)) {
               return;
            }

            try {
               if (trigger.schedule() != null) {
                  this.tickSchedule(trigger, minute, onlinePlayers);
               } else if (trigger.listensToInterval()) {
                  // M17F.2: proxy-wide event triggers (server_registered …) have no clock; their event runs them
                  this.tickProxyInterval(trigger, now, onlinePlayers);
               }
            } catch (Exception e) {
               this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
            }
         }
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.proxyClockFailed"), e);
      }
   }

   private void tickSchedule(Trigger trigger, long minute, int onlinePlayers) {
      Long last = this.scheduleMinutes.put(trigger.stateKey(), minute);
      // the first look only notes the minute: a trigger loaded during 21:30 does not run for that minute
      if (last == null || last == minute) {
         return;
      }

      // usually only this minute; when the ticks before were busy for longer, also the ones nobody looked at (M40f)
      long first = last < minute ? Math.max(last + 1L, minute - LATE_MINUTES) : minute;
      for (long at = minute; at >= first; at--) {
         ZonedDateTime moment = Instant.ofEpochMilli(at * 60_000L).atZone(trigger.schedule().zone());
         if (!trigger.schedule().matches(moment)) {
            continue;
         }

         // a system clock that is set back brings the same minute again; it does not run twice
         LocalDateTime local = moment.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES);
         if (!local.equals(this.scheduleFired.put(trigger.stateKey(), local))) {
            this.runProxyWide(trigger, TriggerType.SCHEDULE, onlinePlayers);
         }
         return;
      }
   }

   private void tickProxyInterval(Trigger trigger, long now, int onlinePlayers) {
      long[] timer = this.proxyTimers.get(trigger.stateKey());
      if (timer == null || timer[1] != trigger.everyMillis()) {
         this.proxyTimers.put(trigger.stateKey(), new long[]{now + trigger.everyMillis(), trigger.everyMillis()});
         return;
      }

      if (now >= timer[0] && this.proxyTimers.replace(trigger.stateKey(), timer, new long[]{next(timer[0], trigger.everyMillis(), now), trigger.everyMillis()})) {
         this.runProxyWide(trigger, TriggerType.INTERVAL, onlinePlayers);
      }
   }

   private void runProxyWide(Trigger trigger, TriggerType type, int onlinePlayers) {
      this.runProxyWide(trigger, type, onlinePlayers, Map.of());
   }

   private void runProxyWide(Trigger trigger, TriggerType type, int onlinePlayers, Map<String, String> extra) {
      if (!trigger.proxyCondition().test(new ProxyConditionContext(onlinePlayers))) {
         this.record(trigger.name(), null, type.id, RunHistory.Outcome.SKIPPED, Text.of("runtime.history.skipped.proxyConditions", "players", onlinePlayers));
         return;
      }

      Map<String, String> variables = new java.util.HashMap<>(extra);
      variables.put("trigger", type.id);
      this.record(trigger.name(), null, type.id, RunHistory.Outcome.RAN, null);
      try {
         this.runActions(trigger, ExecutionContext.forProxy(variables::get));
      } catch (RuntimeException e) {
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
      Live current = this.live;
      Trigger trigger = current.set().find(name);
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

      ChainRun run = null;
      boolean started = false;
      try {
         String server = player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
         Map<String, String> variables = Map.of("trigger", event, "first_join", "false", "previous_server", "", "auth_method", "");
         ExecutionContext context = new ExecutionContext(player, variables::get);
         ConditionContext conditions = new ConditionContext(player.getUsername(), lower(server), null, false, player::hasPermission, "",
            player.getUniqueId(), protocol(player), locale(player), brand(player));
         Decision decision = this.evaluate(trigger, player, conditions);
         if (decision != null) {
            this.record(trigger.name(), player, event, RunHistory.Outcome.SKIPPED,
               Text.of("runtime.history.skipped.external", "reason", decision.detail(), "plugin", plugin));
            return new ExternalRun(ExternalStatus.SKIPPED, decision.detail());
         }

         run = new ChainRun(current.chain(), trigger, conditions);
         run.takeRun();
         this.record(trigger.name(), player, event, RunHistory.Outcome.RAN, Text.of("runtime.history.ran.external", "plugin", plugin));
         started = true;
         this.runActions(trigger, context.withChain(new ChainContext(run, this, List.of(trigger.name()))));
         return new ExternalRun(ExternalStatus.RAN, null);
      } catch (StackOverflowError overflow) {
         if (run != null) {
            this.outOfStack(run, trigger);
         }

         return new ExternalRun(started ? ExternalStatus.RAN : ExternalStatus.REFUSED, Text.of("runtime.history.stopped.outOfStack"));
      } catch (Exception e) {
         Text reason = Text.of("runtime.history.failed.exception", "error", errorText(e));
         this.record(trigger.name(), player, event, RunHistory.Outcome.FAILED, reason);
         this.onError.accept(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
         return new ExternalRun(started ? ExternalStatus.RAN : ExternalStatus.REFUSED, reason);
      }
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
         this.attempt(from, targetName, context, 0);
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.trigger.chainCallFailed", "targetName", targetName), e);
      }
   }

   /**
    * One try to start the called trigger.
    *
    * @param tried 0 for the call itself, then 1, 2, ... for each retry; only the call counts against chain.max-runs
    */
   private void attempt(ChainContext from, String targetName, ExecutionContext context, int tried) {
      ChainRun run = from.run();
      if (run.aborted()) {
         return;
      }

      // waiting for a retry is like a delay: when the player left meanwhile, the rest is dropped
      if (tried > 0 && !context.player().isActive()) {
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

      if (tried == 0 && !run.takeRun()) {
         this.record(target.name(), context.player(), chain, RunHistory.Outcome.STOPPED,
            Text.of("runtime.history.stopped.limit", "limit", Text.of("log.trigger.limitRuns", "count", run.settings().maxRuns()), "caller", caller));
         this.limit(run, Messages.server("log.trigger.limitRuns", "count", run.settings().maxRuns()));
         return;
      }

      List<String> path = extend(from.path(), target.name());
      if (set.graph().depthOf(path) > run.settings().maxDepth()) {
         this.record(target.name(), context.player(), chain, RunHistory.Outcome.STOPPED,
            Text.of("runtime.history.stopped.limit", "limit", Text.of("log.trigger.limitDepth", "count", run.settings().maxDepth()), "caller", caller));
         this.limit(run, Messages.server("log.trigger.limitDepth", "count", run.settings().maxDepth()));
         return;
      }

      Decision decision = this.evaluate(target, context.player(), run.conditions());
      if (decision == null) {
         this.record(target.name(), context.player(), chain, RunHistory.Outcome.RAN, Text.of("runtime.history.ran.chain", "caller", caller));
         this.start(run, target, path, context);
      } else if (decision.refusal().mayChange && tried < run.settings().retries()) {
         this.record(target.name(), context.player(), chain, RunHistory.Outcome.SKIPPED,
            Text.of("runtime.history.skipped.retry", "reason", decision.detail(), "delay", DurationParser.write(run.settings().retryDelayMillis()), "caller", caller));
         boolean waits = WaitingRuns.all().start(target, context.player(), run.settings().retryDelayMillis(), this.scheduler, () -> {
            try {
               this.attempt(from, targetName, context, tried + 1);
            } catch (StackOverflowError overflow) {
               this.outOfStack(run, target);
            } catch (Exception e) {
               this.onError.accept(Messages.server("log.trigger.chainRetryFailed", "targetName", targetName), e);
            }
         });
         if (!waits && WaitingRuns.all().say(System.currentTimeMillis())) {
            this.onError.accept(Messages.server("log.trigger.noRoomToRetry", "target", target.name(), "file", target.file(), "count", WaitingRuns.all().size()), null);
         }
      } else {
         this.refused(from, target, context, decision);
      }
   }

   private void start(ChainRun run, Trigger target, List<String> path, ExecutionContext context) {
      ExecutionContext inner = context.withChain(new ChainContext(run, this, path));
      if (NESTING.get()[0] >= MAX_NESTING) {
         // many triggers started inside one another without a pause: go on with a fresh stack instead of a deeper one
         this.scheduler.schedule(0L, () -> {
            try {
               this.runActions(target, inner);
            } catch (StackOverflowError overflow) {
               this.outOfStack(run, target);
            } catch (Exception e) {
               this.chainFailed(target, context, e);
            }
         });
         return;
      }

      try {
         this.runActions(target, inner);
      } catch (StackOverflowError overflow) {
         this.outOfStack(run, target);
      } catch (Exception e) {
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
         this.abort(run, Messages.server("log.trigger.chainRefused", "target", target.name(), "caller", caller, "reason", Messages.server(refusal.reason)));
      } else if (!ChainGraph.key(head).equals(ChainGraph.key(target.name()))) {
         // a later trigger of the loop was refused: start over at the first one (a new call, so it counts and is checked)
         this.attempt(from, head, context, 0);
      }
      // else: the first trigger of the loop does not want to start again, which is how a loop ends
   }

   /** Stops the whole chain, once, with the reason in the log. */
   private void abort(ChainRun run, String reason) {
      if (run.abort()) {
         this.onError.accept(Messages.server("log.trigger.chainStopped", "rootLabel", run.rootLabel(), "reason", reason), null);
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

   /** A limit was reached; that branch ends and the log says so once per event. */
   private void limit(ChainRun run, String limit) {
      if (run.firstLimitReport()) {
         this.onError.accept(Messages.server("log.trigger.chainLimit", "rootLabel", run.rootLabel(), "limit", limit), null);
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
