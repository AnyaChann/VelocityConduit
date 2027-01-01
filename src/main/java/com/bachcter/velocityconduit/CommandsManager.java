package com.bachcter.velocityconduit;

import com.velocitypowered.api.command.CommandManager;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.commands.BlockCommand;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.CommandType;
import com.bachcter.velocityconduit.util.BlockedCommands;
import com.bachcter.velocityconduit.util.CommandRegisterer;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.StartupConsole;
import com.bachcter.velocityconduit.util.Usefuls;
import com.bachcter.velocityconduit.web.WebServer;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class CommandsManager {
   VelocityConduit plugin;
   /** Swapped as a whole on each load (M32a: the API reads it from any thread). */
   volatile List<BaseCommand> commands;
   /** The subcommands of each command, by its name; swapped as a whole with {@link #commands}. */
   private volatile Map<String, List<BaseCommand>> subcommands = Map.of();
   /** M40a: how many commands are written down but switched off, at the last applied load. */
   private volatile int disabledCommands;
   /** M40a: how many loads were applied, so that whoever shows what is loaded can tell that it changed. */
   private volatile int loads;

   private final RegistrySet registries;
   /** M32b: what the first load found, for the API's start-up ConduitDefinitionsLoadEvent. */
   private final LoadReport startupReport;
   /** M32b: told after every reload, with whether it came from {@code /velocityconduit reload} or an editor. */
   private volatile java.util.function.BiConsumer<Boolean, LoadReport> reloadListener;

   public CommandsManager(VelocityConduit plugin, RegistrySet registries) {
      this.registries = registries;
      this.commands = List.of();
      this.plugin = plugin;
      Problems problems = new Problems();
      plugin.getConfigManager().reload(problems, true);
      LoadReport report = this.load(true, problems);
      this.register(true);
      this.logStartupReport(report);
      this.startupReport = report;
   }

   /** M32b: what the first load found. */
   public LoadReport startupReport() {
      return this.startupReport;
   }

   /** M32b: the one listener of reloads; its Boolean is true for a reload an editor made, false for the reload command. */
   public void onReload(java.util.function.BiConsumer<Boolean, LoadReport> listener) {
      this.reloadListener = listener;
   }

   /** M32b: a reload an editor makes (apply, restore, import, the rollback of a failed write). */
   public LoadReport reloadForEditor() {
      return this.told(true, this.reloadNow());
   }

   private LoadReport told(boolean editor, LoadReport report) {
      java.util.function.BiConsumer<Boolean, LoadReport> listener = this.reloadListener;
      if (listener != null) {
         try {
            listener.accept(editor, report);
         } catch (RuntimeException ignored) {
            // telling other plugins must never break a reload
         }
      }

      return report;
   }

   /**
    * Validates the command and trigger definitions of every config file that was read. Nothing is registered here.
    * When the result is applied it replaces the current commands and triggers; otherwise both are left untouched.
    *
    * @param initial true on startup: valid commands are used even if others have errors. On a reload any error
    *                aborts the whole reload, so a typo never removes commands that were working.
    */
   private LoadReport load(boolean initial, Problems problems) {
      ConfigManager configManager = this.plugin.getConfigManager();
      ParsedCommands parsed = parseCommands(configManager.getSources(), problems, this.registries);
      int disabled = parsed.disabled();
      int skipped = parsed.skipped();

      // Triggers are validated in the same pass so an error in either kind cancels the whole reload.
      TriggerManager triggerManager = this.plugin.getTriggerManager();
      // The chain limits just read are used for this load's depth check, but only go live together with the triggers.
      ChainSettings chain = configManager.getChainSettings();
      TriggerSet triggerSet = triggerManager.parse(configManager.getTriggerSources(), problems, chain, parsed.calls());
      // M16: conditions and placeholders that need an integration which is not active are valid, but say so.
      if (this.plugin.getIntegrations() != null) {
         com.bachcter.velocityconduit.integration.IntegrationDependencies.warn(configManager.getSources(), this.registries, this.plugin.getIntegrations()::report, problems);
         com.bachcter.velocityconduit.integration.IntegrationDependencies.warn(configManager.getTriggerSources(), this.registries, this.plugin.getIntegrations()::report, problems);
      }

      boolean applied = initial || !problems.hasErrors();
      if (applied && problems.usesGame() && com.bachcter.velocityconduit.game.Screens.missing() != null) {
         problems.warn("Velocity", com.bachcter.velocityconduit.i18n.Text.of("runtime.screens.velocity", "missing", com.bachcter.velocityconduit.game.Screens.missing()));
      }
      LoadReport.Change change = null;
      if (applied) {
         this.commands = parsed.commands();
         this.subcommands = parsed.subcommands();
         this.disabledCommands = parsed.disabled();
         triggerManager.apply(triggerSet, chain);
         Map<String, String> now = signatures(configManager.getSources(), configManager.getTriggerSources());
         change = this.lastSignatures == null ? null : LoadReport.Change.between(this.lastSignatures, now);
         if (this.lastSignatures != null) {
            LoadReport.Change.triggers(this.lastSignatures, now).forEach(triggerManager.history()::changed);
         }
         this.lastSignatures = now;
         com.bachcter.velocityconduit.actions.LiveDefinitions.are(now);
         com.bachcter.velocityconduit.game.Screens.all().want(problems.readsGame(), this.plugin.getProxy().getAllPlayers());
         com.bachcter.velocityconduit.actions.LiveScreens.all().reloaded(java.util.stream.Stream.concat(
            parsed.sequences().stream(), triggerManager.current().all().stream().flatMap(trigger -> trigger.lists().stream())).toList());
         this.loads++;
      }

      return new LoadReport(
         applied,
         this.commands.size(),
         triggerManager.current().all().size(),
         disabled + triggerSet.disabled(),
         skipped + triggerSet.skipped(),
         configManager.getSourceFileCount() + configManager.getTriggerFileCount(),
         problems,
         change
      );
   }

   /** What each definition said at the last applied load, by kind and name, to tell the next reload what changed. */
   private Map<String, String> lastSignatures;

   public static Map<String, String> signatures(List<ConfigManager.Source> commandSources, List<ConfigManager.Source> triggerSources) {
      Map<String, String> out = new HashMap<>();
      addSignatures(out, "c:", commandSources);
      addSignatures(out, "t:", triggerSources);
      return out;
   }

   /**
    * The content of a value as text that is the same every time it is read: sections and maps by sorted key, lists in
    * order. (A Section's own toString holds its identity, so it cannot stand for its content.)
    */
   private static String canonical(Object value) {
      if (value instanceof Section section) {
         return canonical(section.getStringRouteMappedValues(false));
      }

      if (value instanceof Map<?, ?> map) {
         java.util.TreeMap<String, String> sorted = new java.util.TreeMap<>();
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            sorted.put(String.valueOf(entry.getKey()), canonical(entry.getValue()));
         }

         return sorted.toString();
      }

      if (value instanceof List<?> list) {
         StringBuilder out = new StringBuilder("[");
         for (Object item : list) {
            out.append(canonical(item)).append(", ");
         }

         return out.append(']').toString();
      }

      return String.valueOf(value);
   }

   private static void addSignatures(Map<String, String> out, String prefix, List<ConfigManager.Source> sources) {
      for (ConfigManager.Source source : sources) {
         Section root = source.definitions();
         if (root == null) {
            continue;
         }

         for (String key : root.getRoutesAsStrings(false)) {
            if (root.isSection(key)) {
               out.put(prefix + key.toLowerCase(Locale.ROOT), canonical(root.getSection(key)));
            }
         }
      }
   }

   /**
    * Parses and validates every command definition of the given sources without registering or applying anything.
    * Pure: it touches no Velocity state, so the editor can validate a draft through the very same code the loader
    * uses. This is the extracted body of {@link #load}, kept here so both callers stay in step.
    */
   public static ParsedCommands parseCommands(List<ConfigManager.Source> sources, Problems problems) {
      return parseCommands(sources, problems, RegistrySet.builtIns().build());
   }

   /** Like {@link #parseCommands(List, Problems)} against the given registries (production passes the plugin's own). */
   public static ParsedCommands parseCommands(List<ConfigManager.Source> sources, Problems problems, RegistrySet registries) {
      List<BaseCommand> loaded = new ArrayList<>();
      Map<String, List<BaseCommand>> loadedSubcommands = new LinkedHashMap<>();
      Map<String, String> definedIn = new HashMap<>();
      int disabled = 0;
      int skipped = 0;

      for (ConfigManager.Source source : sources) {
         Section root = source.definitions();

         for (String key : root.getRoutesAsStrings(false)) {
            String where = source.file() + " > " + key;
            if (!CommandValidator.isValidName(key)) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandsManager.invalidCommandNameUseLetters"));
               skipped++;
               continue;
            }

            if (CommandValidator.isReservedCommandName(key)) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandsManager.reservedCommandName", "name", key));
               skipped++;
               continue;
            }

            if (!root.isSection(key)) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandsManager.commandDefinitionExpectedSection"));
               skipped++;
               continue;
            }

            String previousFile = definedIn.putIfAbsent(key.toLowerCase(Locale.ROOT), source.file());
            if (previousFile != null) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandsManager.duplicateCommandNameAlreadyDefined", "previousFile", previousFile));
               skipped++;
               continue;
            }

            Section section = root.getSection(key);
            BaseCommand command = null;
            boolean usesGame = problems.usesGame(), readsGame = problems.readsGame();
            try {
               command = CommandFactory.create(registries, key, section, where, problems);
            } catch (StackOverflowError e) {
               // this one is left out, the others load
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.configManager.nestedTooDeep"));
            }

            if (command == null) {
               skipped++;
            } else if (!command.isEnabled()) {
               problems.neverRuns(usesGame, readsGame);
               disabled++;
            } else {
               command.loadedFrom(source.file());
               boolean aliasConflict = false;
               for (String alias : command instanceof BlockCommand block ? block.blocked() : command.aliases) {
                  if (CommandValidator.isReservedCommandName(alias)) {
                     problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandsManager.reservedAlias", "alias", alias));
                     aliasConflict = true;
                     continue;
                  }

                  if (command.type == CommandType.BLOCK) {
                     continue; // it takes no name: several may keep back the same one, each from others
                  }

                  String aliasKey = alias.toLowerCase(Locale.ROOT);
                  String conflict = definedIn.putIfAbsent(aliasKey, source.file());
                  if (conflict != null) {
                     problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandsManager.duplicateAliasAlreadyUsedBy", "alias", alias, "conflict", conflict));
                     aliasConflict = true;
                  }
               }
               if (aliasConflict) {
                  skipped++;
                  continue;
               }

               loaded.add(command);
               List<BaseCommand> children = CommandFactory.createSubcommands(registries, section, where, problems);
               CommandFactory.join(command, children, where, problems);
               if (!children.isEmpty()) {
                  loadedSubcommands.put(key, children);
               }
            }
         }
      }

      return new ParsedCommands(List.copyOf(loaded), Map.copyOf(loadedSubcommands), disabled, skipped);
   }

   /** Result of parsing the command definitions of a load. */
   public record ParsedCommands(List<BaseCommand> commands, Map<String, List<BaseCommand>> subcommands, int disabled, int skipped) {
      /** M43d: every trigger a command may start, for the check that it is there. */
      public List<com.bachcter.velocityconduit.actions.RunTriggerAction> calls() {
         List<com.bachcter.velocityconduit.actions.RunTriggerAction> calls = new ArrayList<>();
         this.commands.forEach(command -> collect(command, calls));
         return calls;
      }

      private static void collect(BaseCommand command, List<com.bachcter.velocityconduit.actions.RunTriggerAction> calls) {
         List<com.bachcter.velocityconduit.actions.ActionSequence> lists = new ArrayList<>();
         sequences(command, lists);
         lists.forEach(list -> calls.addAll(list.calls()));
      }

      /** M43f: the list of every command, of its usages and of its subcommands. */
      public List<com.bachcter.velocityconduit.actions.ActionSequence> sequences() {
         List<com.bachcter.velocityconduit.actions.ActionSequence> lists = new ArrayList<>();
         this.commands.forEach(command -> sequences(command, lists));
         return lists;
      }

      private static void sequences(BaseCommand command, List<com.bachcter.velocityconduit.actions.ActionSequence> lists) {
         if (command.action() instanceof com.bachcter.velocityconduit.actions.ActionSequence sequence) {
            lists.add(sequence);
         }

         command.usages().forEach(usage -> sequences(usage, lists));
         command.children().forEach(child -> sequences(child, lists));
      }
   }

   /** The names (and aliases) this plugin has registered, so a reload can tell its own from another plugin's. */
   private final Set<String> registeredNames = new HashSet<>();

   public void register() {
      this.register(false);
   }

   private void register(boolean startup) {
      BlockedCommands.all().replace(this.commands);
      // M34a: a registration that went well prints nothing (the report says what was loaded); M35a: on a reload too,
      // where it printed "Registering commands..." and "Successfully registered N commands!" before the same report
      if (!this.commands.isEmpty()) {

         CommandManager taken = this.plugin.getProxy().getCommandManager();
         for (BaseCommand command : this.commands) {
            if (command.type == CommandType.BLOCK) {
               continue; // M43c: a command of somebody else, which it only keeps back
            }

            try {
               // M34c: a name Velocity or another plugin already answers to is replaced; say so, once, at load
               List<String> names = new ArrayList<>(List.of(command.name));
               if (command.aliases != null) {
                  names.addAll(command.aliases);
               }
               for (String name : names) {
                  if (taken.hasCommand(name) && !this.registeredNames.contains(name)) {
                     String message = Messages.server("log.load.nameTaken", "command", name);
                     if (startup) {
                        StartupConsole.warning(Messages.server("log.label.registration"), message);
                     } else {
                        Usefuls.log("\u001b[93m--> " + message);
                     }
                  }
               }

               List<BaseCommand> children = this.subcommands.getOrDefault(command.name, List.of());
               if (children.isEmpty()) {
                  CommandRegisterer.registerCommand(command);
               } else {
                  CommandRegisterer.registerCommand(command, children);
               }

               this.registeredNames.addAll(names);
            } catch (Exception e) {
               if (startup) {
                  StartupConsole.warning(Messages.server("log.label.registration"), Messages.server("log.load.failedRegister", "command", command.name, "message", e.getMessage()));
               } else {
                  Usefuls.log("\u001b[91m--> " + Messages.server("log.load.failedRegister", "command", command.name, "message", e.getMessage()));
               }
            }
         }
      }
   }

   /**
    * Re-reads the config files and swaps in the new commands. If anything is wrong the reload is aborted and the
    * commands that are currently registered stay exactly as they were.
    */
   public LoadReport reload() {
      return this.told(false, this.reloadNow());
   }

   private LoadReport reloadNow() {
      Problems problems = new Problems();
      ConfigManager configManager = this.plugin.getConfigManager();
      if (!configManager.reload(problems, false)) {
         return new LoadReport(
            false,
            this.commands.size(),
            this.plugin.getTriggerManager().current().all().size(),
            0,
            0,
            configManager.getSourceFileCount() + configManager.getTriggerFileCount(),
            problems
         );
      }

      // The config is now swapped in. A disabled feature stops and revokes the listener; an enabled but idle listener
      // stays stopped, while a listener that was already active is reconciled with updated bind/port settings.
      this.reconcileWeb();

      LoadReport report = this.load(false, problems);
      if (report.applied()) {
         CommandManager commandManager = this.plugin.getProxy().getCommandManager();

         // M34c: only a name that the new set no longer has is unregistered. The others are registered over
         // the old ones, so a command a player types during a reload is never unknown for a moment.
         Set<String> remaining = new HashSet<>();
         for (BaseCommand command : this.commands) {
            if (command.type == CommandType.BLOCK) {
               continue;
            }

            remaining.add(command.name);
            if (command.aliases != null) {
               remaining.addAll(command.aliases);
            }
         }
         for (String name : new ArrayList<>(this.registeredNames)) {
            if (!remaining.contains(name)) {
               commandManager.unregister(name);
               this.registeredNames.remove(name);
            }
         }

         this.register();
      }

      return report;
   }

   /** Reconciles the web listener after a successful config reload; a no-op before the listener exists. */
   private void reconcileWeb() {
      WebServer web = this.plugin.getWebServer();
      if (web != null) {
         web.reconcile();
      }
      this.plugin.wantGamePictures();
   }

   /** Startup-only report; reloads keep the concise existing diagnostic format. */
   private void logStartupReport(LoadReport report) {
      StartupConsole.section(Messages.server("log.load.configurationReport"));
      for (Problems.Entry entry : report.problems().entries()) {
         StartupConsole.issue(entry.level() == Problems.Level.ERROR, entry.where(), entry.text() == null ? entry.message() : Messages.server(entry.text()));
      }

      if (report.applied()) {
         StartupConsole.success(
            Messages.server("log.load.loaded", "loaded", report.loaded(), "triggers", report.triggers(), "files", report.files()));
         if (report.disabled() > 0) {
            StartupConsole.info(Messages.server("log.label.off"), Messages.server("log.load.off", "disabled", report.disabled()));
         }
         if (report.skipped() > 0) {
            StartupConsole.warning(null, Messages.server("log.load.leftOut", "skipped", report.skipped()));
         }
      } else {
         StartupConsole.error(
            Messages.server("log.load.notApplied", "loaded", report.loaded(), "triggers", report.triggers()));
      }
   }

   /** Prints every problem and a one-line summary for an ordinary config reload. */
   public void logReport(LoadReport report) {
      for (Problems.Entry entry : report.problems().entries()) {
         Usefuls.log((entry.level() == Problems.Level.ERROR ? "\u001b[91m--> ERROR " : "\u001b[93m--> WARN ") + Messages.server(Messages.text(entry)));
      }

      if (report.applied()) {
         Usefuls.log(
            "\u001b[93m--> " + Messages.server("log.load.loadedLegacy", "loaded", report.loaded(), "triggers", report.triggers(), "files", report.files(), "disabled", report.disabled(), "skipped", report.skipped()));
      } else {
         Usefuls.log("\u001b[91m--> " + Messages.server("log.load.notAppliedLegacy", "loaded", report.loaded(), "triggers", report.triggers()));
      }
   }

   /** M40a: how many commands are switched off. */
   public int getDisabledCommands() {
      return this.disabledCommands;
   }

   /** M40a: how many loads were applied since the start. */
   public int getLoads() {
      return this.loads;
   }

   public List<BaseCommand> getCommands() {
      return this.commands;
   }

   /** The subcommands of each loaded command, by the command's name. Immutable. */
   public Map<String, List<BaseCommand>> getSubcommands() {
      return this.subcommands;
   }
}
