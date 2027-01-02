package com.bachcter.velocityconduit;

import com.google.inject.Inject;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.commands.IntegrationsCommand;
import com.bachcter.velocityconduit.commands.ReloadCommand;
import com.bachcter.velocityconduit.commands.StateCommand;
import com.bachcter.velocityconduit.commands.WebCommand;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.state.PruneTask;
import com.bachcter.velocityconduit.state.StateFiles;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerListener;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.util.StartupConsole;
import com.bachcter.velocityconduit.util.Usefuls;
import com.bachcter.velocityconduit.web.WebActors;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.slf4j.Logger;

@Plugin(
   id = VelocityConduit.ID,
   name = "VelocityConduit",
   version = VelocityConduit.VERSION,
   description = "Configurable commands and event-driven triggers for the Velocity proxy. Originally inspired by VelocityCommands by Daniel Banks (Dann).",
   url = VelocityConduit.URL,
   authors = {VelocityConduit.AUTHOR},
   // M33: every plugin a built-in integration reads, optional, so Velocity loads it first when it is there
   dependencies = {@Dependency(id = "veloauth", optional = true), @Dependency(id = "luckperms", optional = true),
      @Dependency(id = "floodgate", optional = true), @Dependency(id = "geyser", optional = true),
      @Dependency(id = "miniplaceholders", optional = true), @Dependency(id = "maintenance", optional = true),
      @Dependency(id = "limboauth", optional = true), @Dependency(id = "authmevelocity", optional = true),
      @Dependency(id = "libertybans", optional = true),
      @Dependency(id = "librelogin", optional = true), @Dependency(id = "nuvotifier", optional = true),
      @Dependency(id = "ajqueue", optional = true), @Dependency(id = "sayanvanish", optional = true),
      @Dependency(id = "tab", optional = true)}
)
public class VelocityConduit {
   /** The plugin version, also read by {@code @Plugin} above; release.yml checks it against the tag and pom.xml. */
   public static final String VERSION = "1.18.0";
   /** The plugin id, as Velocity and other plugins know it (their {@code @Dependency(id = "velocityconduit")}). */
   public static final String ID = "velocityconduit";
   /** The project page and the author, shared by @Plugin and the Weditor About tab. */
   public static final String URL = "https://github.com/AnyaChann/VelocityConduit";
   public static final String AUTHOR = "BachCter";
   public static VelocityConduit instance;
   ConfigManager configManager;
   /** The short alias of {@code /velocityconduit}. */
   static final String SHORT_ALIAS = "vc";
   CommandsManager commandsManager;
   TriggerManager triggerManager;
   StateStore stateStore;
   private boolean globalsFailed;
   private boolean countsFailed;
   EditorService editorService;
   private com.bachcter.velocityconduit.editor.DraftJournal draftJournal;
   EditorBrowser editorBrowser;
   private com.bachcter.velocityconduit.editor.ShowMe showMe;
   WebServer webServer;
   private com.bachcter.velocityconduit.pictures.GamePictures gamePictures;
   private EditorCommand editorCommand;
   /** M34a: the built /velocityconduit node, for /vc help and for the answer to an unknown subcommand. */
   private volatile com.mojang.brigadier.tree.CommandNode<CommandSource> rootNode;
   @Inject
   private Logger logger;
   /** /velocityconduit debug: created with the proxy's scheduler once the plugin starts. */
   private DebugMonitor debugMonitor;
   @Inject
   private ProxyServer proxy;
   @DataDirectory
   @Inject
   private Path dataDirectory;
   private RegistrySet registries;
   private IntegrationManager integrations;
   /** M32: the public API, published in {@link #openApi} and ready at the end of {@link #onProxyInitialization}. */
   private com.bachcter.velocityconduit.addon.ApiService api;

   /**
    * M32a, first phase of the start: publishes the API with its registration window open, before any other plugin's
    * {@code ProxyInitializeEvent} handler (Velocity runs FIRST before EARLY, NORMAL and LATE). Reads no file and prints
    * nothing; everything else waits for {@link #onProxyInitialization}.
    */
   @Subscribe(order = PostOrder.FIRST)
   @SuppressWarnings("deprecation") // order is deprecated for priority, which 3.3.0 reads only with order = CUSTOM; order works on every Velocity
   public void openApi(ProxyInitializeEvent event) {
      instance = this;
      this.publishApi();
   }

   private void publishApi() {
      if (this.api != null) {
         return;
      }

      this.api = new com.bachcter.velocityconduit.addon.ApiService(
         VERSION, ID,
         plugin -> this.proxy.getPluginManager().fromInstance(plugin).map(container -> container.getDescription().getId()),
         event -> this.proxy.getEventManager().fireAndForget(event)
      );
      // M32c: a plugin that registers is reported under its own name and version
      this.api.describePlugins(id -> this.proxy.getPluginManager().getPlugin(id)
         .map(container -> new com.bachcter.velocityconduit.addon.ApiService.PluginInfo(
            container.getDescription().getName().orElse(id), container.getDescription().getVersion().orElse("")))
         .orElse(new com.bachcter.velocityconduit.addon.ApiService.PluginInfo(id, "")));
      com.bachcter.velocityconduit.api.ConduitProvider.register(this.api);
   }

   /**
    * The start, second phase (M32a): after every other plugin's ordinary {@code ProxyInitializeEvent} handler, so their
    * registrations are in before the vocabulary is built. The proxy opens its port only after this event, so players
    * never see the difference.
    */
   @Subscribe(order = PostOrder.LAST)
   @SuppressWarnings("deprecation") // same reason as openApi above: order works on every Velocity
   public void onProxyInitialization(ProxyInitializeEvent event) {
      instance = this;
      this.publishApi();
      // M32a: no registration after this point; the vocabulary is built below
      this.api.closeRegistrations();
      // M32c: each plugin that registered is an integration of its own; config.yaml may switch it off by its id
      List<com.bachcter.velocityconduit.addon.AddonIntegration> addons = this.api.addons();
      IntegrationManager.acceptAddonIds(addons.stream().map(com.bachcter.velocityconduit.addon.AddonIntegration::id).toList());
      Messages.preload(this.dataDirectory);
      StartupConsole.begin(VERSION);
      StartupConsole.section(Messages.server("log.startup.configuration"));
      // before the configuration, which has notes in the same file: about the languages and the examples it installed
      this.stateStore = StateFiles.open(InternalFiles.resolve(this.dataDirectory, "state.json"), ActionSequence.proxyScheduler(), new StateFiles.Report() {
         @Override
         public void info(String message) {
            StartupConsole.info(Messages.server("log.label.players"), message);
         }

         @Override
         public void warning(String message) {
            StartupConsole.warning(Messages.server("log.label.players"), message);
         }

         @Override
         public void error(String message, Throwable cause) {
            VelocityConduit.this.logger.error(message, cause);
         }
      });
      com.bachcter.velocityconduit.state.PlayerVars.install(this.stateStore);
      com.bachcter.velocityconduit.state.Notes.install(this.dataDirectory, StateFiles.notes(this.stateStore, this.dataDirectory));
      // M43d: the network's variables, the files of 'log', and the consoles of the servers behind
      com.bachcter.velocityconduit.state.Notes notes = com.bachcter.velocityconduit.state.Notes.of(this.dataDirectory);
      try {
         com.bachcter.velocityconduit.state.Globals.install(com.bachcter.velocityconduit.state.Globals.read(notes));
      } catch (java.io.IOException | RuntimeException e) {
         this.logger.error("The variables of the network (set_global) could not be read; what is set now is lost at the next restart", e);
      }

      com.bachcter.velocityconduit.util.OwnLogs.install(new com.bachcter.velocityconduit.util.OwnLogs(
         this.dataDirectory.resolve("logs"), com.bachcter.velocityconduit.util.OwnLogs.LARGEST,
         (name, error) -> this.logger.error("logs/" + name + ".log could not be written; its lines are lost until it can", error)));
      com.bachcter.velocityconduit.actions.LogAction.console(line -> this.logger.info(line));
      if (com.bachcter.velocityconduit.backend.ProxySide.isPossible()) {
         com.bachcter.velocityconduit.backend.ServerLines.install(com.bachcter.velocityconduit.backend.ProxySide.open(
            this.proxy, notes, java.nio.file.Path.of(""), com.bachcter.velocityconduit.actions.ActionSequence.proxyScheduler()));
      }

      this.configManager = new ConfigManager(this);
      com.bachcter.velocityconduit.i18n.Messages.install(this.configManager::getLanguages, this.configManager::getLanguageSettings);
      // Gate A: one immutable RegistrySet, built here and handed to everything that needs a domain vocabulary.
      // M16a: integrations are discovered before the registries are built (so later parts can contribute vocabulary) and
      // started once the trigger runtime exists. Discovery never throws; a broken integration is reported and left unbound.
      StartupConsole.section(Messages.server("log.startup.integrations"));
      this.integrations = IntegrationManager.builtIns(new Integration.Context(this, this.proxy, this.logger), this.configManager::getIntegrationSettings, addons);
      this.integrations.discover();
      RegistrySet.Builder vocabulary = RegistrySet.coreBuilder();
      this.integrations.contribute(vocabulary);
      this.registries = vocabulary.build();
      // M32c: another plugin's examples must load (the Wiki shows them); one that does not is dropped and the set rebuilt
      if (com.bachcter.velocityconduit.addon.AddonExamples.dropInvalid(addons, this.registries,
            addon -> this.integrations.report(addon.id()).map(report -> report.state() != com.bachcter.velocityconduit.integration.IntegrationState.INCOMPATIBLE).orElse(false),
            (addon, text) -> StartupConsole.warning(addon.displayName(), text))) {
         RegistrySet.Builder again = RegistrySet.coreBuilder();
         this.integrations.contribute(again);
         this.registries = again.build();
      }

      // M32c: calls into another plugin are made only while its integration is ACTIVE
      addons.forEach(addon -> addon.activeWhen(() -> this.integrations.isActive(addon.id())));
      // M32d: every action another plugin added is privileged, like console_command
      com.bachcter.velocityconduit.editor.DraftInspector.pluginActions(
         com.bachcter.velocityconduit.integration.IntegrationView.pluginActionTypes(this.registries, ""));
      this.triggerManager = new TriggerManager(this.stateStore, (message, error) -> this.logger.warn(message, error), this.registries);
      com.bachcter.velocityconduit.actions.LoadBook.all().onCommand(this.triggerManager.history().counts()::used);
      try {
         this.triggerManager.history().counts().open(notes, this.configManager::getKeepRuns);
      } catch (java.io.IOException | RuntimeException e) {
         this.logger.warn("How often the triggers ran before could not be read; counting begins now", e);
      }

      // /velocityconduit debug: hears every trigger decision through the run history, and commands through active()
      this.debugMonitor = new DebugMonitor(
         message -> this.logger.info(message),
         id -> this.proxy.getPlayer(id),
         (delay, task) -> {
            com.velocitypowered.api.scheduler.ScheduledTask scheduled = this.proxy.getScheduler().buildTask(this, task).delay(delay, TimeUnit.MILLISECONDS).schedule();
            return scheduled::cancel;
         },
         System::currentTimeMillis);
      DebugMonitor.install(this.debugMonitor);
      // M32b: every decision also reaches other plugins as ConduitTriggerRunEvent
      this.triggerManager.history().setListener((trigger, playerId, player, runEvent, outcome, detail) -> {
         this.debugMonitor.trigger(trigger, playerId, player, runEvent, outcome, detail);
         this.api.triggerDecision(trigger, playerId, player, runEvent, outcome, detail);
      });
      com.bachcter.velocityconduit.registry.Clocks.markStarted();
      // M17i: integrations.online-mode-auth, read on every join so a reload applies it
      this.triggerManager.onlineModeAuth(() -> this.configManager.getIntegrationSettings().onlineModeAuth());
      this.proxy.getEventManager().register(this, com.bachcter.velocityconduit.util.BlockedCommands.all());
      this.proxy.getEventManager().register(this, new TriggerListener(this.triggerManager));
      try {
         this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.triggers.ServerEventsListener(this.triggerManager, this.proxy::getPlayerCount));
      } catch (LinkageError | RuntimeException old) {
         // M17F.2: a Velocity without ServerRegisteredEvent: server_registered / server_unregistered triggers never run
         Usefuls.log(Messages.server("log.trigger.serverEventsUnavailable"));
      }

      // M17i: newer events, each in a listener of its own so an older Velocity only loses that one
      try {
         this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.triggers.LifecycleListener(this.triggerManager, this.proxy::getPlayerCount));
      } catch (LinkageError | RuntimeException old) {
         Usefuls.log(Messages.server("log.trigger.eventUnavailable", "events", "proxy_reload"));
      }

      try {
         // ProxyPreShutdownEvent arrived in Velocity 3.4.0: on 3.3.0 only proxy_shutdown is lost
         this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.triggers.ShutdownListener(this.triggerManager, this.proxy::getPlayerCount));
      } catch (LinkageError | RuntimeException old) {
         Usefuls.log(Messages.server("log.trigger.eventUnavailable", "events", "proxy_shutdown"));
      }

      try {
         this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.triggers.BrandListener(this.triggerManager));
      } catch (LinkageError | RuntimeException old) {
         Usefuls.log(Messages.server("log.trigger.eventUnavailable", "events", "brand_received"));
      }

      // M43f
      this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.triggers.ScreensListener());

      // M43e
      this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.triggers.ComingInListener(this.triggerManager));
      try {
         this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.triggers.CommandDoneListener(this.triggerManager));
      } catch (LinkageError | RuntimeException old) {
         Usefuls.log(Messages.server("log.trigger.eventUnavailable", "events", "command_done"));
      }

      try {
         this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.triggers.CookieListener(this.triggerManager));
      } catch (LinkageError | RuntimeException old) {
         Usefuls.log(Messages.server("log.trigger.eventUnavailable", "events", "cookie"));
      }

      if (!TriggerManager.tellsTransfers()) {
         Usefuls.log(Messages.server("log.trigger.eventUnavailable", "events", "transferred"));
      }

      // the proxy only shows messages of plugins on channels it was told of; one that was told of stays, for another plugin may use it too
      this.triggerManager.channels(names -> names.forEach(name -> this.proxy.getChannelRegistrar().register(com.bachcter.velocityconduit.actions.PluginMessageAction.channel(name))));
      // Before the first load below, so triggers that listen to veloauth_auth_success only get the "VeloAuth missing" warning when it is true.
      this.triggerManager.integrations(this.integrations::report);
      this.integrations.start(new Integration.Services(
         (player, method, server) -> this.triggerManager.authenticated(player, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, method, server),
         // M33: the events of the built-in integrations run like any event, on the trigger scheduler
         new Integration.Events() {
            @Override
            public void player(com.bachcter.velocityconduit.triggers.TriggerType type, com.velocitypowered.api.proxy.Player player, java.util.Map<String, String> values) {
               VelocityConduit.this.triggerManager.pluginEvent(type, player, values);
            }

            @Override
            public void proxy(com.bachcter.velocityconduit.triggers.TriggerType type, java.util.Map<String, String> values) {
               VelocityConduit.this.triggerManager.pluginProxyEvent(type, VelocityConduit.this.proxy.getPlayerCount(), values);
            }

            @Override
            public void login(com.bachcter.velocityconduit.triggers.TriggerType source, com.velocitypowered.api.proxy.Player player, String method) {
               VelocityConduit.this.triggerManager.authenticated(player, source, method, null);
            }
         }));
      this.announceIntegrations();
      // M32b: a player's use of a command definition reaches other plugins as ConduitCommandUseEvent
      com.bachcter.velocityconduit.util.CommandRegisterer.onUse((command, reached, player, line) ->
         this.api.commandUsed(command.name, reached.place(), player, line));
      // M43c: what a command's conditions look at, and what only the proxy knows of an argument
      com.bachcter.velocityconduit.util.CommandRegisterer.connect(this.triggerManager::standing, com.bachcter.velocityconduit.util.ProxyFacts.of(this.proxy, this.stateStore));
      com.bachcter.velocityconduit.util.CommandRegisterer.chains(this.triggerManager::chainOf);
      this.commandsManager = new CommandsManager(this, this.registries);
      // M32b: and every reload as ConduitDefinitionsLoadEvent
      this.commandsManager.onReload((editor, report) -> this.api.definitionsLoaded(
         editor ? com.bachcter.velocityconduit.addon.ApiService.LoadCause.EDITOR : com.bachcter.velocityconduit.addon.ApiService.LoadCause.RELOAD,
         report.applied(), report.loaded(), report.triggers(), report.problems().errors(), report.problems().warnings()));
      // M8a-2 foundation: sessions, permissions, draft validation and the safe writer. The chat browser/CRUD (M8b)
      // drives it; nothing here registers commands or executes actions.
      this.editorService = new EditorService(
         this.dataDirectory,
         () -> new DraftValidator.Context(
            this.configManager.getSources(), this.configManager.getTriggerSources(), this.configManager.getChainSettings(), this.registries, this.integrations::report,
            this.configManager.getUnread()
         ),
         this.commandsManager::reloadForEditor,
         this.configManager::getBackupRetention
      );
      // M16f: Weditor's Configs page lists the integrations (read-only).
      this.editorService.integrationsView(() -> com.bachcter.velocityconduit.integration.IntegrationView.describeAll(
         this.integrations, this.registries, this.triggerManager.current().all()));
      // M15c.5: optional draft journal (editor.drafts.journal, off by default). Restores drafts left by the previous run,
      // then reconciles every few seconds; the setting is read on every pass, so a reload that turns it off deletes the files.
      this.draftJournal = new com.bachcter.velocityconduit.editor.DraftJournal(
         this.dataDirectory, this.editorService.sessions(), this.configManager::isDraftJournalEnabled, System::currentTimeMillis,
         text -> this.logger.warn(Messages.server(text))
      );
      int restoredDrafts = this.draftJournal.restoreAll();
      if (restoredDrafts > 0) {
         this.logger.info(Messages.server("log.draftJournal.restored", "count", restoredDrafts));
      }

      this.proxy.getScheduler().buildTask(this, this.draftJournal::tick).delay(5, TimeUnit.SECONDS).repeat(5, TimeUnit.SECONDS).schedule();
      // The web catalog re-reads YAML on disk for accurate Explorer counts; this is display-only and does not apply runtime config.
      this.editorBrowser = new EditorBrowser(
         this.editorService,
         () -> new DefinitionCatalog(
            this.configManager.readSourcesForEditor(DraftTarget.Kind.COMMAND),
            this.configManager.readSourcesForEditor(DraftTarget.Kind.TRIGGER),
            this.editorService.sources()
         ),
         this.registries
      );
      // M16: the event and condition pickers say when something needs an integration that is not active.
      this.editorBrowser.integrationView(this.integrations::report);
      // M10b: the web session and read-only visual browser. Off by default; a thin adapter over editorBrowser.
      this.webServer = new WebServer(
         this.editorBrowser,
         new WebSessions(
            this.configManager.getWebConfig().sessionTtlMillis(), this.configManager.getWebConfig().pairingTtlMillis(), System::currentTimeMillis
         ),
         this::resolveWebActor,
         this.configManager::getWebConfig,
         this.logger::info,
         this.logger::warn
      );
      this.webServer.setLook(this.configManager::getWebLook);
      this.gamePictures = new com.bachcter.velocityconduit.pictures.GamePictures(
         InternalFiles.directory(this.dataDirectory).resolve("game-pictures"), com.bachcter.velocityconduit.game.GameTable.newestName(),
         () -> com.bachcter.velocityconduit.game.GameTable.itemSpans().keySet().stream().toList(), this.logger::info, this.logger::warn);
      this.webServer.setPictures(this.gamePictures);
      this.wantGamePictures();
      this.webServer.setLiveFacts(new ProxyLiveFacts(this.proxy));
      // M40b: Show me, from Weditor and from chat
      this.showMe = new com.bachcter.velocityconduit.editor.ShowMe(
         this.proxy::getPlayer, this.proxy::getPlayer, com.bachcter.velocityconduit.actions.ActionSequence.proxyScheduler(),
         error -> this.logger.warn(Messages.server("log.show.failed"), error), System::currentTimeMillis);
      this.webServer.setShowMe(this.showMe);
      // the About tab names the proxy it runs on
      this.webServer.setProxyVersion(this.proxy.getVersion().getName(), this.proxy.getVersion().getVersion());
      // M40a: what the Overview page says about the plugin itself
      this.webServer.setOverview(new com.bachcter.velocityconduit.web.OverviewFacts() {
         @Override
         public long started() {
            return com.bachcter.velocityconduit.registry.Clocks.startedAt();
         }

         @Override
         public int loads() {
            return VelocityConduit.this.commandsManager.getLoads();
         }

         @Override
         public Count commands() {
            return new Count(VelocityConduit.this.commandsManager.getCommands().size(), VelocityConduit.this.commandsManager.getDisabledCommands());
         }

         @Override
         public Count triggers() {
            com.bachcter.velocityconduit.triggers.TriggerSet loaded = VelocityConduit.this.triggerManager.current();
            return new Count(loaded.all().size(), loaded.disabled());
         }

         @Override
         public java.util.List<TriggerManager.Upcoming> upcoming(long moment) {
            return VelocityConduit.this.triggerManager.upcoming(moment);
         }

         @Override
         public boolean hasCommand(String name) {
            return VelocityConduit.this.commandsManager.getCommands().stream().anyMatch(command -> command.name.equalsIgnoreCase(name));
         }

         @Override
         public com.bachcter.velocityconduit.actions.LoadNow load() {
            return VelocityConduit.this.load();
         }
      });
      // M20b: the "Recent runs" section beside a trigger
      this.webServer.setRunHistory(this.triggerManager.history(), () -> this.triggerManager.current().all());
      // M30: Recent runs can show one player's runs and clear their counters, as /velocityconduit history and state do
      this.webServer.setPlayerState(new com.bachcter.velocityconduit.web.PlayerState() {
         @Override
         public java.util.Optional<java.util.UUID> resolve(String nameOrId) {
            try {
               return java.util.Optional.of(java.util.UUID.fromString(nameOrId));
            } catch (IllegalArgumentException notAUuid) {
               // a name, below
            }
            java.util.Optional<com.velocitypowered.api.proxy.Player> online = VelocityConduit.this.proxy.getPlayer(nameOrId);
            if (online.isPresent()) {
               return java.util.Optional.of(online.get().getUniqueId());
            }
            java.util.List<java.util.UUID> known = VelocityConduit.this.stateStore.findByName(nameOrId);
            return known.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(known.get(0));
         }

         @Override
         public boolean resetTriggers(java.util.UUID player, String trigger) {
            return VelocityConduit.this.stateStore.resetTriggers(player, trigger);
         }
      });
      this.webServer.setLanguages(this.configManager::getLanguages);
      // Removes long-gone players from the trigger state when state.prune-after is set. The setting is read on every
      // run, so a reload that changes it needs no rescheduling; with the default (off) a run does nothing.
      PruneTask pruneTask = new PruneTask(
         this.stateStore,
         this.configManager::getPruneAfter,
         id -> this.proxy.getPlayer(id).isPresent(),
         System::currentTimeMillis,
         message -> this.logger.info(message),
         (message, error) -> this.logger.warn(message, error)
      );
      this.proxy.getScheduler().buildTask(this, () -> this.writeWaiting(false)).delay(1, TimeUnit.SECONDS).repeat(1, TimeUnit.SECONDS).schedule();
      this.proxy.getScheduler().buildTask(this, () -> com.bachcter.velocityconduit.state.Visits.count(this.stateStore)).delay(5, TimeUnit.MINUTES).repeat(5, TimeUnit.MINUTES).schedule();
      this.proxy.getScheduler().buildTask(this, pruneTask).delay(1, TimeUnit.MINUTES).repeat(6, TimeUnit.HOURS).schedule();
      // Drives the interval, schedule and conditions_met triggers: one look a second. The live trigger set is read each time, so a
      // reload needs no rescheduling; with no such trigger a look does nothing.
      this.proxy.getScheduler().buildTask(this, () -> this.triggerManager.look(this.proxy.getAllPlayers())).delay(1, TimeUnit.SECONDS).repeat(1, TimeUnit.SECONDS).schedule();
      this.proxy.getScheduler().buildTask(this, () -> this.triggerManager.away(this.proxy.getAllPlayers(), com.bachcter.velocityconduit.game.Screens.all()::idleMillis))
         .delay(1, TimeUnit.SECONDS).repeat(1, TimeUnit.SECONDS).schedule();
      // M17i: proxy_start, now that the triggers are loaded (the plugin starts inside the proxy's own start event)
      this.triggerManager.proxyEvent(com.bachcter.velocityconduit.triggers.TriggerType.PROXY_START, this.proxy.getPlayerCount(), java.util.Map.of());
      // Discards idle editor drafts. The sweep is thread-safe with command callbacks and disconnects, and any
      // confirm/cancel token bound to a swept draft is dropped with it (M8 hardening, issue #7 item 4).
      this.proxy.getScheduler().buildTask(this, () -> {
         for (UUID expired : this.editorService.sessions().sweep(this.editorService.sessions().now())) {
            if (this.editorCommand != null) {
               this.editorCommand.clearOperation(expired);
            }
         }
      }).delay(1, TimeUnit.MINUTES).repeat(1, TimeUnit.MINUTES).schedule();
      // M34a: help, and the answer to a word that is no subcommand, read from this very tree
      com.bachcter.velocityconduit.commands.RootHelp rootHelp = new com.bachcter.velocityconduit.commands.RootHelp(() -> this.rootNode);
      LiteralArgumentBuilder<CommandSource> baseCommands = BrigadierCommand.literalArgumentBuilder("velocityconduit")
         .requires(source -> source.hasPermission("velocityconduit.admin"))
         .executes(context -> {
            context.getSource().sendMessage(Usefuls.PREFIX.append(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.available", "commands", rootHelp.names(context.getSource())))));
            return 1;
         })
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("info")
               .executes(context -> {
                  context.getSource().sendMessage(
                     Usefuls.PREFIX
                        .append(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.version", "version", VERSION), NamedTextColor.GOLD))
                        .append(Component.newline())
                        .append(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.maintainer", "name", "BachCter"), NamedTextColor.AQUA))
                        .append(Component.newline())
                        .append(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.where"), NamedTextColor.GRAY))
                  );
                  // M30: report a bug, as from Weditor's About tab: a new issue with the versions filled in
                  String issue = this.bugReportUrl();
                  if (context.getSource() instanceof com.velocitypowered.api.proxy.ConsoleCommandSource) {
                     context.getSource().sendMessage(Component.text("  " + com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.bugConsole", "url", URL + "/issues/new?labels=bug"), NamedTextColor.GRAY));
                  } else {
                     context.getSource().sendMessage(Component.text("  ")
                        .append(Component.text("[" + com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.bug") + "]", NamedTextColor.GREEN)
                           .decorate(net.kyori.adventure.text.format.TextDecoration.UNDERLINED)
                           .clickEvent(net.kyori.adventure.text.event.ClickEvent.openUrl(issue))
                           .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.bugHover"))))));
                  }
                  return 1;
               })
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("commands")
               .executes(context -> {
                  List<TextComponent> commandOutput = this.commandsManager
                     .getCommands()
                     .stream()
                     .map(
                        cmd -> (TextComponent)Component.text(cmd.name, NamedTextColor.GOLD)
                           .hoverEvent(HoverEvent.showText(Component.text(cmd.command, NamedTextColor.GRAY)))
                     )
                     .toList();
                  if (commandOutput.isEmpty()) {
                     context.getSource().sendMessage(Usefuls.PREFIX.append(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.noCommands"), NamedTextColor.WHITE)));
                     return 1;
                  }
                  Component base = Usefuls.PREFIX
                     .append(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.loadedCommands", "count", this.commandsManager.getCommands().size()) + " ", NamedTextColor.WHITE));

                  for (int index = 0; index < commandOutput.size(); index++) {
                     base = base.append(commandOutput.get(index));
                     if (index < commandOutput.size() - 1) {
                        base = base.append(Component.text(", ", NamedTextColor.GRAY));
                     }
                  }

                  context.getSource().sendMessage(base);
                  return 1;
               })
         )
         .then(LiteralArgumentBuilder.<CommandSource>literal("reload").executes(new ReloadCommand()))
         .then(this.debugCommand())
         .then(LiteralArgumentBuilder.<CommandSource>literal("triggers").executes(context -> {
            List<Trigger> loadedTriggers = this.triggerManager.current().all();
            if (loadedTriggers.isEmpty()) {
               context.getSource().sendMessage(Usefuls.PREFIX.append(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.noTriggers"), NamedTextColor.WHITE)));
               return 1;
            }
            Component message = Usefuls.PREFIX.append(Component.text(com.bachcter.velocityconduit.i18n.Messages.tr(context.getSource(), "chat.root.loadedTriggers", "count", loadedTriggers.size()) + " ", NamedTextColor.WHITE));

            for (int index = 0; index < loadedTriggers.size(); index++) {
               Trigger trigger = loadedTriggers.get(index);
               String events = trigger.on().stream().map(type -> type.id).collect(java.util.stream.Collectors.joining(", "));
               message = message.append(Component.text(trigger.name(), NamedTextColor.GOLD).hoverEvent(HoverEvent.showText(Component.text("on: " + events, NamedTextColor.GRAY))));
               if (index < loadedTriggers.size() - 1) {
                  message = message.append(Component.text(", ", NamedTextColor.GRAY));
               }
            }

            context.getSource().sendMessage(message);
            return 1;
         }))
         .then(new IntegrationsCommand(this.integrations, () -> this.triggerManager.current().all(), () -> this.registries).build())
         .then(new StateCommand(this.proxy, this.stateStore, () -> this.triggerManager.current().all(), () -> this.commandsManager.getCommands()).build())
         // M20: what the triggers did recently, and why one did not run
         .then(new com.bachcter.velocityconduit.commands.HistoryCommand(
            this.proxy, this.stateStore, this.triggerManager.history(), () -> this.triggerManager.current().all()).build())
         // M38d: what is switched on but cannot work as written
         .then(new com.bachcter.velocityconduit.commands.CheckCommand(
            this.editorService::context, () -> new ProxyLiveFacts(this.proxy).servers(), this.triggerManager.history()).build())
         // M43b: what kept the plugin busy in the last hour
         .then(new com.bachcter.velocityconduit.commands.LoadCommand(this::load).build())
         .then(new com.bachcter.velocityconduit.commands.AuthCommand(this.proxy, this.triggerManager).build())
         .then(new com.bachcter.velocityconduit.commands.PairCommand(this.proxy, () -> com.bachcter.velocityconduit.state.Notes.of(this.dataDirectory)).build())
         .then((this.editorCommand = new EditorCommand(this.editorBrowser, this.proxy).withShowMe(this.showMe)).build())
         .then(new WebCommand(this.webServer).build())
         .then(new WebCommand(this.webServer).buildLegacy())
         .then(rootHelp.help())
         .then(rootHelp.fallback());
      // /vc is a short alias of the root command. Definitions of this plugin cannot use the names "velocityconduit" or
      // "vc" (CommandValidator.RESERVED_COMMAND_NAMES), but another plugin may already own "vc": it keeps it, the alias
      // is skipped and the root command still works.
      BrigadierCommand rootCommand = new BrigadierCommand(baseCommands);
      this.rootNode = rootCommand.getNode();
      CommandManager commandManager = this.proxy.getCommandManager();
      boolean aliasFree = !commandManager.hasCommand(SHORT_ALIAS);
      if (!aliasFree) {
         StartupConsole.warning(Messages.server("log.label.commands"), Messages.server("log.startup.aliasTaken", "alias", SHORT_ALIAS));
         commandManager.register(commandManager.metaBuilder(rootCommand).build(), rootCommand);
      } else {
         commandManager.register(commandManager.metaBuilder(rootCommand).aliases(SHORT_ALIAS).build(), rootCommand);
      }
      this.proxy.getEventManager().register(this, new com.bachcter.velocityconduit.commands.ConsoleSlash(
         aliasFree ? List.of("velocityconduit", SHORT_ALIAS) : List.of("velocityconduit")));
      StartupConsole.section(Messages.server("log.startup.webEditor"));
      if (this.configManager.getWebConfig().enabled()) {
         StartupConsole.success(Messages.server("log.startup.webEnabled"));
         StartupConsole.info(Messages.server("log.label.start"), Messages.server("log.startup.webStart"));
         StartupConsole.info(Messages.server("log.label.stop"), Messages.server("log.startup.webStop"));
      } else {
         StartupConsole.info(Messages.server("log.label.status"),
            Messages.server(this.configManager.isConfigUnreadable() ? "log.startup.webConfigUnreadable" : "log.startup.webDisabled"));
      }
      StartupConsole.finish();
      // M40a: on a server that has nothing of its own yet, the last line says where to start
      if (this.configManager.getWebConfig().enabled() && this.editorBrowser.fresh()) {
         StartupConsole.hint(Messages.server("log.startup.newHere", "command", "/" + (aliasFree ? SHORT_ALIAS : "velocityconduit") + " weditor"));
      }
      // M32a: the definitions are loaded; the API answers from the live objects and posts ConduitReadyEvent
      this.api.ready(new com.bachcter.velocityconduit.addon.ApiService.Live(
         () -> this.commandsManager.getCommands(),
         () -> this.commandsManager.getSubcommands(),
         () -> this.triggerManager.current().all(),
         this.integrations::reports,
         this.triggerManager.history(),
         this.triggerManager,
         this.stateStore,
         this.proxy::getPlayerCount
      ));
      LoadReport first = this.commandsManager.startupReport();
      if (first != null) {
         this.api.definitionsLoaded(com.bachcter.velocityconduit.addon.ApiService.LoadCause.STARTUP, first.applied(), first.loaded(), first.triggers(),
            first.problems().errors(), first.problems().warnings());
      }
   }

   /**
    * M34a: the proxy on a line of its own, then the plugins on at most three: Installed (with the version, and in
    * brackets how it is followed or what is wrong), Not installed, and Switched off in config.yaml. An installed plugin
    * that is not working also keeps a warning line with its reason. {@code /velocityconduit integrations} lists all.
    */
   private void announceIntegrations() {
      List<String> installed = new java.util.ArrayList<>();
      List<String> absent = new java.util.ArrayList<>();
      List<String> off = new java.util.ArrayList<>();
      for (com.bachcter.velocityconduit.integration.IntegrationReport report : this.integrations.reports()) {
         String name = report.displayName();
         if (report.kind() == Integration.Kind.PROXY) {
            if (report.state() == com.bachcter.velocityconduit.integration.IntegrationState.ACTIVE) {
               StartupConsole.success(Messages.server("log.integration.line.active", "name", name, "version", report.version().isEmpty() ? "-" : report.version()));
            } else {
               StartupConsole.warning(name, report.reason());
            }
            continue;
         }

         String entry = report.version().isEmpty() ? name : name + " " + report.version();
         switch (report.state()) {
            // M33a: an active integration's reason says how it is followed (VeloAuth: its event or its auth server)
            case ACTIVE -> installed.add(report.reason().isEmpty() ? entry : entry + " (" + report.reason() + ")");
            case ABSENT -> absent.add(name);
            case DISABLED -> off.add(name);
            default -> {
               installed.add(entry + " (" + Messages.server("log.integration.state." + (report.state() == com.bachcter.velocityconduit.integration.IntegrationState.FAILED ? "failed" : "incompatible")) + ")");
               StartupConsole.warning(name, report.reason());
            }
         }
      }

      if (!installed.isEmpty()) {
         StartupConsole.info(Messages.server("log.label.installed"), String.join(", ", installed));
      }
      if (!absent.isEmpty()) {
         StartupConsole.info(Messages.server("log.label.notInstalled"), String.join(", ", absent));
      }
      if (!off.isEmpty()) {
         StartupConsole.info(Messages.server("log.label.offInConfig"), String.join(", ", off));
      }
   }


   // /velocityconduit debug [on [player|trigger|command <name>] | off]: see DebugMonitor.
   private LiteralArgumentBuilder<CommandSource> debugCommand() {
      return LiteralArgumentBuilder.<CommandSource>literal("debug")
         .executes(context -> this.showDebugStatus(context.getSource()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("on")
            .executes(context -> this.enableDebug(context.getSource(), DebugMonitor.Scope.ALL, ""))
            .then(this.debugTarget("player", DebugMonitor.Scope.PLAYER,
               () -> this.proxy.getAllPlayers().stream().map(com.velocitypowered.api.proxy.Player::getUsername).toList()))
            .then(this.debugTarget("trigger", DebugMonitor.Scope.TRIGGER,
               () -> this.triggerManager.current().all().stream().map(com.bachcter.velocityconduit.triggers.Trigger::name).toList()))
            .then(this.debugTarget("command", DebugMonitor.Scope.COMMAND,
               () -> this.commandsManager.getCommands().stream().map(command -> command.name).toList())))
         .then(LiteralArgumentBuilder.<CommandSource>literal("off").executes(context -> this.disableDebug(context.getSource())));
   }

   private LiteralArgumentBuilder<CommandSource> debugTarget(String literal, DebugMonitor.Scope scope, java.util.function.Supplier<List<String>> names) {
      return LiteralArgumentBuilder.<CommandSource>literal(literal)
         .then(com.mojang.brigadier.builder.RequiredArgumentBuilder.<CommandSource, String>argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
            .suggests((context, builder) -> com.bachcter.velocityconduit.util.Suggest.names(builder, names.get().stream()))
            .executes(context -> this.enableDebug(context.getSource(), scope, com.mojang.brigadier.arguments.StringArgumentType.getString(context, "name"))));
   }

   private int showDebugStatus(CommandSource source) {
      DebugMonitor.Watch watch = this.debugMonitor.watch();
      String key;
      Object[] params;
      if (watch == null) {
         key = "chat.debug.statusOff";
         params = new Object[] {"command", "/velocityconduit debug on [player|trigger|command <name>]", "minutes", DebugMonitor.AUTO_OFF_MILLIS / 60_000L};
      } else {
         long minutes = Math.max(1L, (watch.until() - System.currentTimeMillis() + 59_999L) / 60_000L);
         key = watch.watcher() == null ? "chat.debug.statusOnConsole" : "chat.debug.statusOn";
         params = watch.watcher() == null
            ? new Object[] {"what", Messages.render(source, watch.what()), "minutes", minutes, "command", "/velocityconduit debug off"}
            : new Object[] {"what", Messages.render(source, watch.what()), "minutes", minutes, "who", watch.watcherName(), "command", "/velocityconduit debug off"};
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, key, params), NamedTextColor.GRAY)));
      return 1;
   }

   private int enableDebug(CommandSource source, DebugMonitor.Scope scope, String name) {
      com.velocitypowered.api.proxy.Player player = source instanceof com.velocitypowered.api.proxy.Player p ? p : null;
      DebugMonitor.Watch watch = this.debugMonitor.enable(scope, name, player == null ? null : player.getUniqueId(), player == null ? null : player.getUsername());
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, player == null ? "chat.debug.enabledConsole" : "chat.debug.enabled",
         "what", Messages.render(source, watch.what()), "minutes", DebugMonitor.AUTO_OFF_MILLIS / 60_000L, "command", "/velocityconduit debug off"), NamedTextColor.GREEN)));
      return 1;
   }

   private int disableDebug(CommandSource source) {
      boolean changed = this.debugMonitor.disable();
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, changed ? "chat.debug.disabled" : "chat.debug.alreadyDisabled"),
         changed ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
      return 1;
   }

   /** Emits diagnostics only when debug logging is enabled. Never pass confirmation tokens here. */
   public void debug(String message) {
      if (this.debugMonitor != null) {
         this.debugMonitor.editor(message);
      }
   }

   /** M43d: puts on the disk what {@code log} and {@code set_global} left in memory; M44d: and how often the triggers ran. */
   private void writeWaiting(boolean stopping) {
      try {
         if (this.triggerManager != null) {
            this.triggerManager.history().counts().flush(stopping);
         }
      } catch (java.io.IOException | RuntimeException e) {
         if (!this.countsFailed) {
            this.countsFailed = true;
            this.logger.warn("How often the triggers ran could not be written; this is tried again", e);
         }
      }

      com.bachcter.velocityconduit.util.OwnLogs.all().flush();
      try {
         com.bachcter.velocityconduit.state.Globals.all().flush();
      } catch (java.io.IOException | RuntimeException e) {
         if (!this.globalsFailed) {
            this.globalsFailed = true;
            this.logger.error("The variables of the network (set_global) could not be written; this is tried again every second", e);
         }

         return;
      }

      this.globalsFailed = false;
   }

   /** Saves the trigger state when the proxy stops. */
   @Subscribe
   public void onProxyShutdown(ProxyShutdownEvent event) {
      // First, before anything else can disconnect players: write the open drafts and stop the journal deleting anything.
      if (this.draftJournal != null) {
         this.draftJournal.flushAndFreeze();
      }

      if (this.webServer != null) {
         this.webServer.stop();
      }

      if (this.gamePictures != null) {
         this.gamePictures.stop();
      }

      com.bachcter.velocityconduit.animation.Animations.all().stop();
      com.bachcter.velocityconduit.actions.LiveScreens.all().stop();
      com.bachcter.velocityconduit.game.Screens.all().stop();
      if (this.integrations != null) {
         this.integrations.stop();
      }

      if (this.stateStore != null) {
         this.writeWaiting(true);
         com.bachcter.velocityconduit.state.Visits.count(this.stateStore);
         this.stateStore.close();
      }

      // M32a: last, so another plugin's shutdown work that runs before this can still read the API
      if (this.api != null) {
         this.api.stop();
         com.bachcter.velocityconduit.api.ConduitProvider.unregister(this.api);
      }
   }

   /**
    * Resolves the live actor behind a web session (M10a design D4): the console id always maps to an all-permission
    * console actor, a player id maps to the online player so a permission change or disconnect takes effect on the
    * next request, and an absent player resolves to null (the session is refused).
    */
   private EditorActor resolveWebActor(UUID actorId) {
      if (WebActors.CONSOLE_ID.equals(actorId)) {
         return new EditorActor() {
            @Override
            public UUID id() {
               return WebActors.CONSOLE_ID;
            }

            @Override
            public boolean hasPermission(String node) {
               return true;
            }
         };
      }

      return this.proxy.getPlayer(actorId).<EditorActor>map(player -> new EditorActor() {
         @Override
         public UUID id() {
            return actorId;
         }

         @Override
         public boolean hasPermission(String node) {
            return player.hasPermission(node);
         }
      }).orElse(null);
   }

   /**
    * Discards a player's open editor draft and any operation waiting confirmation when they disconnect. The session
    * manager and the operation registry are thread-safe, so this cannot race a save started from a command callback
    * (M8 hardening, issue #7 item 4).
    */
   @Subscribe
   public void onPlayerDisconnect(com.velocitypowered.api.event.connection.DisconnectEvent event) {
      if (this.editorService == null) {
         return;
      }

      UUID id = event.getPlayer().getUniqueId();
      this.editorService.sessions().disconnectAll(id);
      if (this.editorCommand != null) {
         this.editorCommand.clearOperation(id);
      }
      if (this.showMe != null) {
         this.showMe.stop(id);
      }
   }

   /** M43b: what the plugin did in the last hour, for {@code /velocityconduit load} and the Overview page. */
   private com.bachcter.velocityconduit.actions.LoadNow load() {
      java.util.Set<String> commands = new java.util.HashSet<>();
      this.commandsManager.getCommands().forEach(command -> commands.add(command.name.toLowerCase(java.util.Locale.ROOT)));
      java.util.Set<String> triggers = new java.util.HashSet<>();
      this.triggerManager.current().all().forEach(trigger -> triggers.add(trigger.name().toLowerCase(java.util.Locale.ROOT)));
      return com.bachcter.velocityconduit.actions.LoadNow.of(
         com.bachcter.velocityconduit.actions.LoadBook.all(), com.bachcter.velocityconduit.actions.Later.load(),
         (kind, name) -> (kind == com.bachcter.velocityconduit.actions.LoadBook.Kind.COMMAND ? commands : triggers).contains(name.toLowerCase(java.util.Locale.ROOT)));
   }

   public TriggerManager getTriggerManager() {
      return this.triggerManager;
   }

   public ConfigManager getConfigManager() {
      return this.configManager;
   }

   /** The integration manager; null before start-up has created it. */
   public IntegrationManager getIntegrations() {
      return this.integrations;
   }

   /** The frozen registries; null before start-up has built them. */
   public RegistrySet getRegistries() {
      return this.registries;
   }

   public CommandsManager getCommandsManager() {
      return this.commandsManager;
   }

   public EditorService getEditorService() {
      return this.editorService;
   }

   public EditorBrowser getEditorBrowser() {
      return this.editorBrowser;
   }

   /** Whether config.yaml wants the game's own pictures of its items: they are fetched when somebody enters Weditor, and taken away where it does not. */
   void wantGamePictures() {
      if (this.gamePictures != null) {
         this.gamePictures.want(this.configManager.getWebLook().gamePictures());
      }
   }

   /** The web editor listener, so a reload can reconcile it with the freshly parsed {@code editor.web} config. */
   public WebServer getWebServer() {
      return this.webServer;
   }

   public Logger getLogger() {
      return this.logger;
   }

   public ProxyServer getProxy() {
      return this.proxy;
   }

   /**
    * M30: a new issue from the project's bug template with the environment filled in (the same report Weditor's About
    * tab opens). English, the issue tracker's language. Nothing is sent: the reader's browser opens the page.
    */
   String bugReportUrl() {
      String proxyText = this.proxy == null ? "-" : this.proxy.getVersion().getName() + " " + this.proxy.getVersion().getVersion();
      String body = String.join("\n",
         "## Describe the bug", "", "<!-- What happened, and what did you expect instead? -->", "",
         "## Steps to reproduce", "", "1.", "2.", "3.", "",
         "## Environment", "",
         "- VelocityConduit version: " + VERSION,
         "- Velocity version: " + proxyText,
         "- Java version: " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")",
         "- Reported from: /velocityconduit info",
         "- Relevant `config.yaml` / command / trigger YAML (if applicable):", "",
         "## Logs", "", "<!-- Paste relevant proxy console output or `/velocityconduit debug` output. -->", "");
      return URL + "/issues/new?labels=bug&body=" + java.net.URLEncoder.encode(body, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
   }

   public Path getDataDirectory() {
      return this.dataDirectory;
   }
}
