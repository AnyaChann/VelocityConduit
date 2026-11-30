package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.api.CommandInfo;
import com.bachcter.velocityconduit.api.ConduitApi;
import com.bachcter.velocityconduit.api.ConduitRegistrar;
import com.bachcter.velocityconduit.api.Definitions;
import com.bachcter.velocityconduit.api.History;
import com.bachcter.velocityconduit.api.HistoryQuery;
import com.bachcter.velocityconduit.api.IntegrationInfo;
import com.bachcter.velocityconduit.api.RunRecord;
import com.bachcter.velocityconduit.api.TriggerInfo;
import com.bachcter.velocityconduit.api.event.ConduitReadyEvent;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.types.BaseCommand;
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

   /** Where the reads come from once the plugin has started. Each supplier reads the live value at the time of the call. */
   public record Live(
      Supplier<List<BaseCommand>> commands,
      Supplier<Map<String, List<BaseCommand>>> subcommands,
      Supplier<List<Trigger>> triggers,
      Supplier<List<IntegrationReport>> integrations,
      RunHistory history
   ) {
      public Live {
         Objects.requireNonNull(commands, "commands");
         Objects.requireNonNull(subcommands, "subcommands");
         Objects.requireNonNull(triggers, "triggers");
         Objects.requireNonNull(integrations, "integrations");
         Objects.requireNonNull(history, "history");
      }
   }

   private final String pluginVersion;
   private final AddonWindow window;
   private final Consumer<Object> events;
   private final Definitions definitions = new LiveDefinitions();
   private final History history = new LiveHistory();
   /** Null until {@link #ready}, and again after {@link #stop}. */
   private volatile Live live;

   /**
    * @param pluginVersion VelocityConduit's version
    * @param selfId        VelocityConduit's plugin id
    * @param pluginIdOf    the Velocity plugin id of a plugin's main instance ({@code PluginManager.fromInstance})
    * @param events        posts an event without waiting for it ({@code EventManager.fireAndForget})
    */
   public ApiService(String pluginVersion, String selfId, Function<Object, Optional<String>> pluginIdOf, Consumer<Object> events) {
      this.pluginVersion = Objects.requireNonNull(pluginVersion, "pluginVersion");
      this.window = new AddonWindow(pluginIdOf, selfId);
      this.events = Objects.requireNonNull(events, "events");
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
