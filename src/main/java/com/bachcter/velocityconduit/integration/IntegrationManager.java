package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Owns the life cycle of every {@link Integration}: discover, start, report, stop. Every call into an integration is
 * guarded, so a broken or incompatible one is reported and left unbound without affecting the others or the proxy.
 *
 * <p>Isolation (M16b): data an integration delivers passes a gate that drops it once the integration is no longer
 * ACTIVE and turns a throwing listener into a counted error; more than {@code failure-threshold} errors inside one
 * minute switch that integration to FAILED until {@link #check()}. Logging is limited to one line per integration per
 * minute. {@link #call} runs a possibly blocking read on a small daemon pool and abandons it after
 * {@code call-timeout}; the event path itself is never abandoned (it cannot be) and is only guarded.
 *
 * <p>Call order (see {@code VelocityConduit.onProxyInitialization}): {@link #discover()} before the registries are
 * built, {@link #start} once the trigger runtime exists, {@link #stop()} on shutdown. {@link #reports()} is safe from
 * any thread.
 */
public final class IntegrationManager {
   /** The ids that may appear under {@code integrations:} in the configuration (the proxy is always on). */
   /** The built-in integrations that config.yaml may switch off: VeloAuth's and (M33) the other plugins'. */
   public static final Set<String> CONFIGURABLE_IDS = configurable();

   private static Set<String> configurable() {
      Set<String> ids = new java.util.LinkedHashSet<>();
      ids.add(VeloAuthIntegration.ID);
      pluginIntegrations().forEach(integration -> ids.add(integration.id()));
      return java.util.Collections.unmodifiableSet(ids);
   }
   static final long WINDOW_MILLIS = 60_000L;
   static final long LOG_INTERVAL_MILLIS = 60_000L;
   private static final int MAX_CALL_THREADS = 4;

   private static final class Entry {
      final Integration integration;
      volatile IntegrationState state = IntegrationState.ABSENT;
      volatile IntegrationState found = IntegrationState.ABSENT;
      volatile String version = "";
      volatile String foundVersion = "";
      volatile Text words = Text.raw("");
      /** M33a: what discovery said (for an active one, how it is followed), restored when the error limit re-admits it. */
      volatile Text foundWords = Text.raw("");
      volatile String lastError = "";
      volatile boolean tripped;
      volatile long lastLogged = Long.MIN_VALUE;
      final AtomicLong errors = new AtomicLong();
      final Deque<Long> window = new ArrayDeque<>();

      Entry(Integration integration) {
         this.integration = integration;
      }

      IntegrationReport report() {
         return new IntegrationReport(
            this.integration.id(), this.integration.displayName(), this.integration.kind(), this.state, this.version, this.words,
            this.errors.get(), this.lastError
         );
      }
   }

   /** What {@link #check()} found. */
   public record CheckResult(List<Change> changes, List<String> modeChanges, List<String> rearmed) {
      public CheckResult {
         changes = List.copyOf(changes);
         modeChanges = List.copyOf(modeChanges);
         rearmed = List.copyOf(rearmed);
      }

      /** True when the vocabulary or the bindings differ from start-up, which only a restart can apply. */
      public boolean restartNeeded() {
         return !this.changes.isEmpty() || !this.modeChanges.isEmpty();
      }
   }

   /** An integration that now looks different from how it was found at start-up. */
   public record Change(String id, String displayName, IntegrationState from, IntegrationState to, String version) {
   }

   private final Integration.Context context;
   private final Supplier<IntegrationSettings> settings;
   private final LongSupplier clock;
   private final Map<String, Entry> entries = new LinkedHashMap<>();
   private volatile Set<String> startupOff = Set.of();
   private ThreadPoolExecutor pool;

   public IntegrationManager(Integration.Context context, List<Integration> integrations, Supplier<IntegrationSettings> settings, LongSupplier clock) {
      this.context = context;
      this.settings = settings;
      this.clock = clock;
      for (Integration integration : integrations) {
         if (this.entries.putIfAbsent(integration.id(), new Entry(integration)) != null) {
            throw new IllegalArgumentException("duplicate integration id " + integration.id());
         }

         // M33: a built-in plugin integration asks this manager whether it may call the plugin
         if (integration instanceof PluginApiIntegration plugin) {
            plugin.activeWhen(() -> this.isActive(plugin.id()));
         }
      }
   }

   /** M33: the built-in integrations with other plugins' published APIs, in the order they are listed. */
   public static List<Integration> pluginIntegrations() {
      return List.of(new LuckPermsIntegration(), new BedrockIntegration(), new MiniPlaceholdersIntegration(), new MaintenanceIntegration(),
         LoginPluginIntegration.limboAuth(), LoginPluginIntegration.authMeVelocity(), new LibertyBansIntegration(),
         // M38c
         new LibreLoginIntegration(), new NuVotifierIntegration(), new AjQueueIntegration(), new VanishIntegration(), new TabIntegration());
   }

   /** @param disabled ids switched off for the whole run; the proxy integration can never be disabled */
   public IntegrationManager(Integration.Context context, List<Integration> integrations, Set<String> disabled) {
      this(context, integrations, () -> IntegrationSettings.disabling(disabled), System::currentTimeMillis);
   }

   /** M32c: the ids of the plugins that use the API this run; {@code integrations.<id>} accepts them beside VeloAuth's. */
   private static volatile Set<String> addonIds = Set.of();

   /** M32c: records the plugins that use the API, before {@code config.yaml} is read. */
   public static void acceptAddonIds(java.util.Collection<String> ids) {
      addonIds = Set.copyOf(ids);
   }

   /** The ids {@code integrations.<id>: auto | off} accepts: VeloAuth's and (M32c) the plugins that use the API. */
   public static Set<String> configurableIds() {
      Set<String> ids = new java.util.HashSet<>(CONFIGURABLE_IDS);
      ids.addAll(addonIds);
      return Set.copyOf(ids);
   }

   /** M32c: the built-in integrations and, after them, the plugins that use the API. */
   public static IntegrationManager builtIns(Integration.Context context, Supplier<IntegrationSettings> settings, List<? extends Integration> addons) {
      List<Integration> all = new ArrayList<>(builtIns(context, settings).integrationList());
      all.addAll(addons);
      return new IntegrationManager(context, all, settings, System::currentTimeMillis);
   }

   private List<Integration> integrationList() {
      List<Integration> list = new ArrayList<>();
      this.entries.values().forEach(entry -> list.add(entry.integration));
      return list;
   }

   /** The integrations this plugin ships, proxy first. Settings are read live (reload changes thresholds at once). */
   public static IntegrationManager builtIns(Integration.Context context, Supplier<IntegrationSettings> settings) {
      List<Integration> all = new ArrayList<>(List.of(new ProxyIntegration(() -> settings.get().serverStatusMillis()), new VeloAuthIntegration()));
      all.addAll(pluginIntegrations());
      return new IntegrationManager(context, all, settings, System::currentTimeMillis);
   }

   /**
    * M17c: everything the shipped plugin can name: the core vocabulary plus what every shipped integration declares,
    * whatever its state on this proxy (as {@link #contribute} registers it). For documentation and the language files,
    * which must not depend on which plugins happen to be installed; the running plugin builds its own set at start-up.
    */
   public static com.bachcter.velocityconduit.registry.RegistrySet documentedVocabulary() {
      IntegrationManager manager = new IntegrationManager(new Integration.Context(new Object(), null, null),
         documented(), Set.of());
      com.bachcter.velocityconduit.registry.RegistrySet.Builder builder = com.bachcter.velocityconduit.registry.RegistrySet.coreBuilder();
      manager.contribute(builder);
      return builder.build();
   }

   /** Detects every integration. Never throws. */
   public void discover() {
      this.startupOff = this.settings.get().off();
      for (Entry entry : this.entries.values()) {
         if (this.isOff(entry, this.startupOff)) {
            entry.state = IntegrationState.DISABLED;
            entry.found = IntegrationState.DISABLED;
            continue;
         }

         try {
            Integration.Discovery found = entry.integration.discover(this.context);
            entry.state = found.state();
            entry.found = found.state();
            entry.version = found.version();
            entry.foundVersion = found.version();
            entry.words = found.words();
            entry.foundWords = found.words();
         } catch (Exception | LinkageError e) {
            this.fail(entry, "discover", e);
         }
      }
   }

   private boolean isOff(Entry entry, Set<String> off) {
      return off.contains(entry.integration.id()) && entry.integration.kind() != Integration.Kind.PROXY;
   }

   /**
    * Adds what the integrations declare (placeholders, and whatever {@link Integration#contribute} adds) to the registries
    * being built, which must start from {@code RegistrySet.coreBuilder()} (a full {@code builtIns()} already holds VeloAuth's
    * vocabulary and would reject it as a duplicate). Run after {@link #discover()} and before {@code build()}. Vocabulary is registered whatever the
    * integration's state, so a definition that uses it stays valid when the plugin is missing. A contribution is tried
    * in a throw-away build first; one that is rejected (a bad or duplicate name, an exception) is skipped and that
    * integration is marked INCOMPATIBLE, so it can never stop the plugin from starting. Never throws.
    */
   public void contribute(com.bachcter.velocityconduit.registry.RegistrySet.Builder real) {
      List<Entry> accepted = new ArrayList<>();
      for (Entry entry : this.entries.values()) {
         try {
            com.bachcter.velocityconduit.registry.RegistrySet.Builder trial = com.bachcter.velocityconduit.registry.RegistrySet.coreBuilder();
            for (Entry earlier : accepted) {
               this.apply(earlier, trial);
            }

            this.apply(entry, trial);
            trial.build();
         } catch (Exception | LinkageError e) {
            entry.state = IntegrationState.INCOMPATIBLE;
            entry.words = why(e);
            this.recordError(entry, Messages.server("log.integration.rejected", "name", entry.integration.displayName()), e);
            continue;
         }

         accepted.add(entry);
         this.apply(entry, real);
      }
   }

   private void apply(Entry entry, com.bachcter.velocityconduit.registry.RegistrySet.Builder builder) {
      String id = entry.integration.id();
      entry.integration.contribute(builder);
      for (com.bachcter.velocityconduit.registry.PlaceholderRegistry.Entry placeholder : entry.integration.placeholders()) {
         if (!placeholder.name().startsWith(id + "_")) {
            throw new IllegalArgumentException("placeholder '" + placeholder.name() + "' of " + id + " must start with '" + id + "_'");
         }

         builder.placeholder(placeholder.requiring(id).around(original -> (player, argument) -> {
            if (entry.state != IntegrationState.ACTIVE) {
               return "";
            }

            try {
               return original.resolve(player, argument);
            } catch (Exception | LinkageError e) {
               this.recordError(entry, Messages.server("log.integration.callFailed", "name", entry.integration.displayName()), e);
               return "";
            }
         }));
      }
   }

   /** Starts every ACTIVE integration. Never throws; one that throws becomes FAILED and the rest still start. */
   public void start(Integration.Services services) {
      for (Entry entry : this.entries.values()) {
         if (entry.state != IntegrationState.ACTIVE) {
            continue;
         }

         BiConsumer<String, Throwable> errors = (message, error) -> this.recordError(entry, message, error);
         Integration.Services gated = services.withAuthenticated(this.gate(entry, services.authenticated(), errors))
            .withEvents(this.gate(entry, services.events(), errors));
         try {
            entry.integration.start(this.context, gated, errors);
         } catch (Exception | LinkageError e) {
            this.fail(entry, "start", e);
         }
      }
   }

   /** M33: an integration's events reach the triggers only while it is ACTIVE; a failure to hand one over is counted. */
   private Integration.Events gate(Entry entry, Integration.Events target, BiConsumer<String, Throwable> errors) {
      return new Integration.Events() {
         @Override
         public void player(com.bachcter.velocityconduit.triggers.TriggerType type, com.velocitypowered.api.proxy.Player player, java.util.Map<String, String> values) {
            if (entry.state != IntegrationState.ACTIVE) {
               return;
            }

            try {
               target.player(type, player, values);
            } catch (Exception | LinkageError e) {
               errors.accept(Messages.server("log.integration.deliveryFailed", "name", entry.integration.displayName()), e);
            }
         }

         @Override
         public void proxy(com.bachcter.velocityconduit.triggers.TriggerType type, java.util.Map<String, String> values) {
            if (entry.state != IntegrationState.ACTIVE) {
               return;
            }

            try {
               target.proxy(type, values);
            } catch (Exception | LinkageError e) {
               errors.accept(Messages.server("log.integration.deliveryFailed", "name", entry.integration.displayName()), e);
            }
         }

         @Override
         public void login(com.bachcter.velocityconduit.triggers.TriggerType source, com.velocitypowered.api.proxy.Player player, String method) {
            if (entry.state != IntegrationState.ACTIVE) {
               return;
            }

            try {
               target.login(source, player, method);
            } catch (Exception | LinkageError e) {
               errors.accept(Messages.server("log.integration.deliveryFailed", "name", entry.integration.displayName()), e);
            }
         }
      };
   }

   /** What the Wiki documents: every built-in integration's vocabulary, installed or not. */
   private static List<Integration> documented() {
      List<Integration> all = new ArrayList<>(List.of(new ProxyIntegration(), new VeloAuthIntegration()));
      all.addAll(pluginIntegrations());
      return all;
   }

   private VeloAuthBridge.Listener gate(Entry entry, VeloAuthBridge.Listener target, BiConsumer<String, Throwable> errors) {
      return (player, method, server) -> {
         if (entry.state != IntegrationState.ACTIVE) {
            return;
         }

         try {
            target.authenticated(player, method, server);
         } catch (Exception | LinkageError e) {
            errors.accept(Messages.server("log.integration.deliveryFailed", "name", entry.integration.displayName()), e);
         }
      };
   }

   /** Stops every integration that was started and the call pool. Never throws. */
   public void stop() {
      for (Entry entry : this.entries.values()) {
         if (entry.state != IntegrationState.ACTIVE) {
            continue;
         }

         try {
            entry.integration.stop();
         } catch (Exception | LinkageError e) {
            this.recordError(entry, Messages.server("log.integration.stopFailed", "name", entry.integration.displayName()), e);
         }
      }

      synchronized (this) {
         if (this.pool != null) {
            this.pool.shutdownNow();
            this.pool = null;
         }
      }
   }

   public List<IntegrationReport> reports() {
      List<IntegrationReport> list = new ArrayList<>(this.entries.size());
      for (Entry entry : this.entries.values()) {
         list.add(entry.report());
      }

      return Collections.unmodifiableList(list);
   }

   public Optional<IntegrationReport> report(String id) {
      Entry entry = this.entries.get(id);
      return entry == null ? Optional.empty() : Optional.of(entry.report());
   }

   public boolean isActive(String id) {
      Entry entry = this.entries.get(id);
      return entry != null && entry.state == IntegrationState.ACTIVE;
   }

   /**
    * Runs a read that may block (a foreign API call) with the configured {@code call-timeout}. Returns {@code fallback}
    * when the integration is not ACTIVE, the call throws, times out, or the pool is busy; the problem is counted as an
    * error of that integration. Never call this on a path that must not wait: it waits up to the timeout.
    */
   public <T> T call(String id, Callable<T> read, T fallback) {
      Entry entry = this.entries.get(id);
      if (entry == null || entry.state != IntegrationState.ACTIVE) {
         return fallback;
      }

      String name = entry.integration.displayName();
      Future<T> future;
      try {
         future = this.pool().submit(read);
      } catch (RejectedExecutionException e) {
         this.recordError(entry, Messages.server("log.integration.busy", "name", name), e);
         return fallback;
      }

      try {
         return future.get(this.settings.get().callTimeoutMillis(), TimeUnit.MILLISECONDS);
      } catch (TimeoutException e) {
         future.cancel(true);
         this.recordError(entry, Messages.server("log.integration.timeout", "name", name, "millis", this.settings.get().callTimeoutMillis()), e);
      } catch (ExecutionException e) {
         this.recordError(entry, Messages.server("log.integration.callFailed", "name", name), e.getCause() == null ? e : e.getCause());
      } catch (InterruptedException e) {
         Thread.currentThread().interrupt();
      }

      return fallback;
   }

   private synchronized ThreadPoolExecutor pool() {
      if (this.pool == null) {
         this.pool = new ThreadPoolExecutor(0, MAX_CALL_THREADS, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), task -> {
            Thread thread = new Thread(task, "VelocityConduit-integration");
            thread.setDaemon(true);
            return thread;
         });
      }

      return this.pool;
   }

   /**
    * Re-detects every integration without changing what is bound, re-arms integrations the error limit switched off,
    * and compares the configuration with what start-up used. Vocabulary and bindings only change on restart, so a
    * difference is reported as such. Never throws.
    */
   public CheckResult check() {
      List<Change> changes = new ArrayList<>();
      List<String> rearmed = new ArrayList<>();
      for (Entry entry : this.entries.values()) {
         if (entry.state == IntegrationState.DISABLED || this.isOff(entry, this.startupOff)) {
            continue;
         }

         if (entry.tripped) {
            synchronized (entry.window) {
               entry.window.clear();
            }

            entry.tripped = false;
            entry.state = IntegrationState.ACTIVE;
            entry.words = entry.foundWords;
            rearmed.add(entry.integration.id());
         }

         try {
            Integration.Discovery now = entry.integration.probe(this.context);
            if (now.state() != entry.found || !now.version().equals(entry.foundVersion)) {
               changes.add(new Change(entry.integration.id(), entry.integration.displayName(), entry.found, now.state(), now.version()));
            }
         } catch (Exception | LinkageError e) {
            this.recordError(entry, Messages.server("log.integration.failed", "name", entry.integration.displayName(), "phase", "check"), e);
         }
      }

      Set<String> offNow = this.settings.get().off();
      List<String> modeChanges = new ArrayList<>();
      for (Entry entry : this.entries.values()) {
         String id = entry.integration.id();
         if (entry.integration.kind() != Integration.Kind.PROXY && offNow.contains(id) != this.startupOff.contains(id)) {
            modeChanges.add(id);
         }
      }

      return new CheckResult(changes, modeChanges, rearmed);
   }

   private static Text why(Throwable error) {
      return error.getMessage() == null ? Text.raw(error.getClass().getSimpleName()) : Text.of(error);
   }

   private void fail(Entry entry, String phase, Throwable error) {
      entry.state = IntegrationState.FAILED;
      entry.words = why(error);
      this.recordError(entry, Messages.server("log.integration.failed", "name", entry.integration.displayName(), "phase", phase), error);
   }

   private void recordError(Entry entry, String message, Throwable error) {
      long now = this.clock.getAsLong();
      entry.errors.incrementAndGet();
      entry.lastError = message;
      boolean log;
      synchronized (entry.window) {
         log = entry.lastLogged == Long.MIN_VALUE || now - entry.lastLogged >= LOG_INTERVAL_MILLIS;
         if (log) {
            entry.lastLogged = now;
         }

         entry.window.addLast(now);
         while (!entry.window.isEmpty() && now - entry.window.peekFirst() >= WINDOW_MILLIS) {
            entry.window.removeFirst();
         }

         int threshold = this.settings.get().failureThreshold();
         if (threshold > 0 && entry.window.size() >= threshold && entry.state == IntegrationState.ACTIVE) {
            entry.state = IntegrationState.FAILED;
            entry.tripped = true;
            entry.words = Text.of("log.integration.tripped", "name", entry.integration.displayName(), "count", entry.window.size());
            this.safeLog(Messages.server(entry.words), null);
         }
      }

      if (log) {
         this.safeLog(message, error);
      }
   }

   private void safeLog(String message, Throwable error) {
      try {
         if (error == null) {
            this.context.logger().warn(message);
         } else {
            this.context.logger().warn(message, error);
         }
      } catch (RuntimeException ignored) {
         // A logger that throws must not break the integration guard.
      }
   }
}
