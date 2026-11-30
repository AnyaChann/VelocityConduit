package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.api.CommandInfo;
import com.bachcter.velocityconduit.api.ConduitApi;
import com.bachcter.velocityconduit.api.ConduitRegistrar;
import com.bachcter.velocityconduit.api.Definitions;
import com.bachcter.velocityconduit.api.History;
import com.bachcter.velocityconduit.api.HistoryQuery;
import com.bachcter.velocityconduit.api.IntegrationInfo;
import com.bachcter.velocityconduit.api.PlayerVariables;
import com.bachcter.velocityconduit.api.RunRecord;
import com.bachcter.velocityconduit.api.RunResult;
import com.bachcter.velocityconduit.api.TriggerInfo;
import com.bachcter.velocityconduit.api.Triggers;
import com.bachcter.velocityconduit.api.event.ConduitCommandUseEvent;
import com.bachcter.velocityconduit.api.event.ConduitDefinitionsLoadEvent;
import com.bachcter.velocityconduit.api.event.ConduitReadyEvent;
import com.bachcter.velocityconduit.api.event.ConduitTriggerRunEvent;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.velocitypowered.api.proxy.Player;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * M32a: the implementation of the public {@link ConduitApi}. Created and published in VelocityConduit's
 * {@code PostOrder.FIRST} start-up handler, with the registration window open; {@link #closeRegistrations()} and
 * {@link #ready(Live)} are called by the {@code PostOrder.LAST} one. Reads go to the live objects through {@link Live}
 * and return immutable copies, so every method is safe from any thread.
 */
public final class ApiService implements ConduitApi {
   /** The API's major version (see {@link ConduitApi#apiVersion()}). */
   public static final int API_VERSION = 1;

   /**
    * Where the API reads and acts once the plugin has started. Each supplier reads the live value at the time of the
    * call. {@code runtime} and {@code store} (M32b) may be null for a read-only use (a check of the reads alone).
    */
   public record Live(
      Supplier<List<BaseCommand>> commands,
      Supplier<Map<String, List<BaseCommand>>> subcommands,
      Supplier<List<Trigger>> triggers,
      Supplier<List<IntegrationReport>> integrations,
      RunHistory history,
      TriggerManager runtime,
      StateStore store,
      java.util.function.IntSupplier onlinePlayers
   ) {
      public Live {
         Objects.requireNonNull(commands, "commands");
         Objects.requireNonNull(subcommands, "subcommands");
         Objects.requireNonNull(triggers, "triggers");
         Objects.requireNonNull(integrations, "integrations");
         Objects.requireNonNull(history, "history");
         onlinePlayers = onlinePlayers == null ? () -> 0 : onlinePlayers;
      }

      /** Without the online count (a proxy event from another plugin then sees 0 players). */
      public Live(
         Supplier<List<BaseCommand>> commands, Supplier<Map<String, List<BaseCommand>>> subcommands, Supplier<List<Trigger>> triggers,
         Supplier<List<IntegrationReport>> integrations, RunHistory history, TriggerManager runtime, StateStore store
      ) {
         this(commands, subcommands, triggers, integrations, history, runtime, store, null);
      }

      /** The reads only. */
      public Live(
         Supplier<List<BaseCommand>> commands, Supplier<Map<String, List<BaseCommand>>> subcommands, Supplier<List<Trigger>> triggers,
         Supplier<List<IntegrationReport>> integrations, RunHistory history
      ) {
         this(commands, subcommands, triggers, integrations, history, null, null, null);
      }
   }

   /** M32c: a plugin's name and version, as Velocity describes it, for the integration reports. */
   public record PluginInfo(String name, String version) {
   }

   /** Why the definitions were loaded (M32b), as {@link ConduitDefinitionsLoadEvent.Cause}. */
   public enum LoadCause {
      STARTUP,
      RELOAD,
      EDITOR
   }

   private final String pluginVersion;
   private final AddonWindow window;
   private final Consumer<Object> events;
   private final Definitions definitions = new LiveDefinitions();
   private final History history = new LiveHistory();
   private final LongSupplier clock;
   private final RateLimit runs;
   /** M32c: the events each plugin fires. */
   private final RateLimit fired;
   /** Null until {@link #ready}, and again after {@link #stop}. */
   private volatile Live live;

   /**
    * @param pluginVersion VelocityConduit's version
    * @param selfId        VelocityConduit's plugin id
    * @param pluginIdOf    the Velocity plugin id of a plugin's main instance ({@code PluginManager.fromInstance})
    * @param events        posts an event without waiting for it ({@code EventManager.fireAndForget})
    */
   public ApiService(String pluginVersion, String selfId, Function<Object, Optional<String>> pluginIdOf, Consumer<Object> events) {
      this(pluginVersion, selfId, pluginIdOf, events, System::currentTimeMillis);
   }

   /** @param clock milliseconds, for the rate limit and the time of a decision posted as an event */
   public ApiService(String pluginVersion, String selfId, Function<Object, Optional<String>> pluginIdOf, Consumer<Object> events, LongSupplier clock) {
      this(pluginVersion, selfId, pluginIdOf, events, clock, System::nanoTime);
   }

   /** @param nanos nanoseconds, to time each call into another plugin (M32c) */
   public ApiService(String pluginVersion, String selfId, Function<Object, Optional<String>> pluginIdOf, Consumer<Object> events, LongSupplier clock,
                     LongSupplier nanos) {
      this.pluginVersion = Objects.requireNonNull(pluginVersion, "pluginVersion");
      this.window = new AddonWindow(pluginIdOf, selfId, nanos);
      this.events = Objects.requireNonNull(events, "events");
      this.clock = Objects.requireNonNull(clock, "clock");
      this.runs = new RateLimit(Triggers.MAX_RUNS_PER_SECOND, 1000L, clock);
      this.fired = new RateLimit(com.bachcter.velocityconduit.api.ConduitEvent.MAX_FIRES_PER_SECOND, 1000L, clock);
      this.window.fireWith(this::firePluginEvent);
   }

   /** M32c: how the plugins that register are named in the reports (their Velocity name and version). */
   public void describePlugins(Function<String, PluginInfo> describe) {
      this.window.describeWith(describe);
   }

   /** M32c: the plugins that asked for a registrar, as integrations, in the order they first asked. */
   public List<AddonIntegration> addons() {
      return this.window.addons();
   }

   /** M32c: a plugin fired one of its events. */
   private boolean firePluginEvent(AddonIntegration addon, AddonIntegration.EventDecl event, Player player, Map<String, String> values) {
      Live now = this.readyOrThrow();
      if (now.runtime() == null) {
         throw new IllegalStateException("VelocityConduit's trigger runtime is not available");
      }

      if (addon.isRejected(event.id()) || !addon.isActive() || (player != null && !player.isActive())) {
         return false;
      }

      if (!this.fired.tryTake(addon.id())) {
         return false;
      }

      if (player == null) {
         now.runtime().pluginProxyEvent(event.tag(), now.onlinePlayers().getAsInt(), values);
      } else {
         now.runtime().pluginEvent(event.tag(), player, values);
      }

      return true;
   }

   @Override
   public int apiVersion() {
      return API_VERSION;
   }

   @Override
   public String pluginVersion() {
      return this.pluginVersion;
   }

   @Override
   public boolean isReady() {
      return this.live != null;
   }

   @Override
   public Definitions definitions() {
      return this.definitions;
   }

   @Override
   public List<IntegrationInfo> integrations() {
      Live now = this.live;
      if (now == null) {
         return List.of();
      }

      List<IntegrationInfo> views = new ArrayList<>();
      for (IntegrationReport report : now.integrations().get()) {
         views.add(ApiViews.integration(report));
      }

      return List.copyOf(views);
   }

   @Override
   public History history() {
      return this.history;
   }

   @Override
   public ConduitRegistrar registrar(Object plugin) {
      return this.window.registrar(plugin);
   }

   @Override
   public Triggers triggers(Object plugin) {
      return new PluginTriggers(this.window.idOf(plugin));
   }

   @Override
   public PlayerVariables variables(Object plugin) {
      String id = this.window.idOf(plugin);
      String namespace = AddonWindow.namespaceOf(id);
      // from now on this plugin's variables have a pool of their own
      PlayerVars.claimNamespace(namespace);
      return new PluginVariables(namespace, id);
   }

   // ---------------------------------------------------------------- M32b: events out

   /** A decision the run history recorded (its listener calls this); posted as {@link ConduitTriggerRunEvent}. */
   public void triggerDecision(String trigger, UUID playerId, String player, String event, RunHistory.Outcome outcome, Text detail) {
      long now = this.clock.getAsLong();
      RunRecord record = ApiViews.run(new RunHistory.Entry(now, now, 1, trigger, playerId, player, event, outcome, detail));
      Object plugin = detail == null ? null : switch (detail.key() == null ? "" : detail.key()) {
         case "runtime.history.ran.external", "runtime.history.skipped.external", "runtime.history.skipped.notExternal" -> detail.params().get("plugin");
         default -> null;
      };
      this.events.accept(new ConduitTriggerRunEvent(record, plugin == null ? null : String.valueOf(plugin)));
   }

   /** A player used a command definition (the executor every registered command runs through calls this). */
   public void commandUsed(String command, String subcommand, Player player, String line) {
      String typed = line == null ? "" : line.startsWith("/") ? line.substring(1) : line;
      int space = typed.indexOf(' ');
      String label = space < 0 ? typed : typed.substring(0, space);
      this.events.accept(new ConduitCommandUseEvent(command, subcommand, player, label.isEmpty() ? command : label, typed));
   }

   /** The definitions were loaded; posted as {@link ConduitDefinitionsLoadEvent}. */
   public void definitionsLoaded(LoadCause cause, boolean applied, int commands, int triggers, int errors, int warnings) {
      this.events.accept(new ConduitDefinitionsLoadEvent(
         ConduitDefinitionsLoadEvent.Cause.valueOf(cause.name()), applied, commands, triggers, errors, warnings));
   }

   /** Closes the registration window. Called first in the {@code PostOrder.LAST} start-up handler, before the registries are built. */
   public void closeRegistrations() {
      this.window.close();
   }

   /** The ids of the plugins that asked for a registrar, in the order they first asked. */
   public List<String> registeredPlugins() {
      return this.window.plugins();
   }

   /**
    * Makes the API answer from the live objects and posts {@link ConduitReadyEvent}, once. Called at the end of the
    * {@code PostOrder.LAST} start-up handler, when the definitions are loaded.
    */
   public void ready(Live live) {
      Objects.requireNonNull(live, "live");
      this.window.close();
      boolean first;
      synchronized (this) {
         first = this.live == null;
         this.live = live;
      }

      if (first) {
         this.events.accept(new ConduitReadyEvent(this));
      }
   }

   /** The proxy is stopping: the reads answer empty again. */
   public void stop() {
      this.window.close();
      this.live = null;
   }

   /**
    * M32c/M32b: the integration of a plugin that registered something, while the admin switched it off
    * ({@code integrations.<id>: off}) or the breaker did (FAILED); empty when it is active, or when the plugin never
    * registered (then it is no integration the admin can switch off).
    */
   private Optional<AddonIntegration> switchedOff(String pluginId) {
      String namespace = AddonWindow.namespaceOf(pluginId);
      return this.window.addons().stream().filter(addon -> addon.id().equals(namespace) && !addon.isActive()).findFirst();
   }

   private Live readyOrThrow() {
      Live now = this.live;
      if (now == null) {
         throw new IllegalStateException("VelocityConduit has not loaded its definitions yet (wait for ConduitReadyEvent) or is stopping");
      }

      return now;
   }

   /** M32b: one plugin's handle for the triggers the admin marked external. */
   private final class PluginTriggers implements Triggers {
      private final String plugin;

      private PluginTriggers(String plugin) {
         this.plugin = plugin;
      }

      @Override
      public CompletableFuture<RunResult> run(String trigger, Player player) {
         Objects.requireNonNull(trigger, "trigger");
         Objects.requireNonNull(player, "player");
         Live now = ApiService.this.readyOrThrow();
         if (now.runtime() == null) {
            throw new IllegalStateException("VelocityConduit's trigger runtime is not available");
         }

         // a plugin the admin (or the breaker) switched off starts nothing, as its events fire nothing
         Optional<AddonIntegration> off = ApiService.this.switchedOff(this.plugin);
         if (off.isPresent()) {
            return CompletableFuture.completedFuture(
               ApiViews.result(TriggerManager.ExternalStatus.REFUSED, Text.of("runtime.addon.inactive", "name", off.get().displayName())));
         }

         if (!ApiService.this.runs.tryTake(this.plugin)) {
            // not recorded: the history would fill with them
            return CompletableFuture.completedFuture(
               ApiViews.result(TriggerManager.ExternalStatus.REFUSED, Text.of("runtime.api.rateLimit", "plugin", this.plugin, "max", MAX_RUNS_PER_SECOND)));
         }

         return now.runtime().runExternal(trigger, player, this.plugin).thenApply(run -> ApiViews.result(run.status(), run.reason()));
      }

      @Override
      public boolean resetCounters(UUID player, String trigger) {
         Objects.requireNonNull(player, "player");
         Objects.requireNonNull(trigger, "trigger");
         Live now = ApiService.this.live;
         return now != null && now.runtime() != null && ApiService.this.switchedOff(this.plugin).isEmpty()
            && now.runtime().resetExternal(player, trigger);
      }

      @Override
      public String toString() {
         return "Triggers[" + this.plugin + "]";
      }
   }

   /** M32b: one plugin's view of the player variables: reads any, writes its own namespace. */
   private final class PluginVariables implements PlayerVariables {
      private final String namespace;
      private final String plugin;

      private PluginVariables(String namespace, String plugin) {
         this.namespace = namespace;
         this.plugin = plugin;
      }

      @Override
      public String namespace() {
         return this.namespace;
      }

      @Override
      public Optional<String> get(UUID player, String name) {
         Objects.requireNonNull(player, "player");
         Objects.requireNonNull(name, "name");
         Live now = ApiService.this.live;
         return now == null || now.store() == null ? Optional.empty() : Optional.ofNullable(now.store().var(player, name));
      }

      @Override
      public Map<String, String> all(UUID player) {
         Objects.requireNonNull(player, "player");
         Live now = ApiService.this.live;
         return now == null || now.store() == null ? Map.of() : Map.copyOf(now.store().vars(player));
      }

      @Override
      public void set(UUID player, String name, String value) {
         Objects.requireNonNull(player, "player");
         Objects.requireNonNull(value, "value");
         this.checkName(name);
         if (value.length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("a variable's value is at most " + MAX_VALUE_LENGTH + " characters, not " + value.length());
         }

         this.checkActive();
         PlayerVars.Change change = this.store().changeVar(player, name, PlayerVars.Op.SET, value);
         if (!change.ok()) {
            throw new IllegalStateException(change.reason() == null ? "the variable was not set" : change.reason().english());
         }
      }

      @Override
      public boolean remove(UUID player, String name) {
         Objects.requireNonNull(player, "player");
         this.checkName(name);
         this.checkActive();
         StateStore store = this.store();
         boolean was = store.var(player, name) != null;
         PlayerVars.Change change = store.changeVar(player, name, PlayerVars.Op.REMOVE, null);
         return was && change.ok();
      }

      private StateStore store() {
         Live now = ApiService.this.readyOrThrow();
         if (now.store() == null) {
            throw new IllegalStateException("VelocityConduit's state store is not available");
         }

         return now.store();
      }

      /** A plugin the admin (or the breaker) switched off writes no variable; reading stays allowed. */
      private void checkActive() {
         Optional<AddonIntegration> off = ApiService.this.switchedOff(this.plugin);
         if (off.isPresent()) {
            throw new IllegalStateException(off.get().displayName() + " is switched off in VelocityConduit (integrations." + off.get().id()
               + " in config.yaml, or too many errors: /velocityconduit integrations): its variables are not written");
         }
      }

      private void checkName(String name) {
         Objects.requireNonNull(name, "name");
         if (!name.startsWith(this.namespace + "_")) {
            throw new IllegalArgumentException("'" + name + "' is not one of this plugin's variables: they start with " + this.namespace + "_");
         }

         if (!PlayerVars.validName(name)) {
            throw new IllegalArgumentException("'" + name + "' is not a variable name: lower case letters, digits and _, at most 32 characters");
         }
      }

      @Override
      public String toString() {
         return "PlayerVariables[" + this.namespace + "]";
      }
   }

   private final class LiveDefinitions implements Definitions {
      @Override
      public List<CommandInfo> commands() {
         Live now = ApiService.this.live;
         if (now == null) {
            return List.of();
         }

         Map<String, List<BaseCommand>> children = now.subcommands().get();
         List<CommandInfo> views = new ArrayList<>();
         for (BaseCommand command : now.commands().get()) {
            views.add(ApiViews.command(command, children.get(command.name)));
         }

         return List.copyOf(views);
      }

      @Override
      public List<TriggerInfo> triggers() {
         Live now = ApiService.this.live;
         if (now == null) {
            return List.of();
         }

         List<TriggerInfo> views = new ArrayList<>();
         for (Trigger trigger : now.triggers().get()) {
            views.add(ApiViews.trigger(trigger));
         }

         return List.copyOf(views);
      }

      @Override
      public Optional<CommandInfo> command(String name) {
         Objects.requireNonNull(name, "name");
         return this.commands().stream().filter(command -> command.name().equalsIgnoreCase(name)).findFirst();
      }

      @Override
      public Optional<TriggerInfo> trigger(String name) {
         Objects.requireNonNull(name, "name");
         return this.triggers().stream().filter(trigger -> trigger.name().equalsIgnoreCase(name)).findFirst();
      }
   }

   private final class LiveHistory implements History {
      @Override
      public List<RunRecord> recent(HistoryQuery query) {
         Objects.requireNonNull(query, "query");
         Live now = ApiService.this.live;
         if (now == null) {
            return List.of();
         }

         Predicate<RunHistory.Entry> filter = RunHistory.all();
         if (query.triggerName().isPresent()) {
            String name = query.triggerName().get().toLowerCase(Locale.ROOT);
            filter = filter.and(entry -> entry.trigger() != null && entry.trigger().toLowerCase(Locale.ROOT).equals(name));
         }

         if (query.playerId().isPresent()) {
            UUID id = query.playerId().get();
            filter = filter.and(entry -> id.equals(entry.playerId()));
         }

         List<RunRecord> views = new ArrayList<>();
         for (RunHistory.Entry entry : now.history().newest(filter, query.limit())) {
            views.add(ApiViews.run(entry));
         }

         return List.copyOf(views);
      }
   }
}
