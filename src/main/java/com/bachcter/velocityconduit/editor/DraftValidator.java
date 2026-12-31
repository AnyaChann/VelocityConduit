package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Validates a draft in the context of the whole configuration, using the existing parser/validator as the only
 * authority (M8a design §4). The draft replaces its file's definitions; every other file is used as-is, so duplicate
 * names, {@code run_trigger} targets and chain depth are all checked exactly as a real reload would.
 *
 * <p>This is a pure dry run: no Velocity state is touched and nothing is applied. The result is discarded after the
 * feedback is shown.
 */
public final class DraftValidator {
   private DraftValidator() {
   }

   /**
    * The rest of the loaded configuration a draft is validated against.
    *
    * @param commandSources the live command sources (per file)
    * @param triggerSources the live trigger sources (per file)
    * @param chain          the chain limits of the current load
    * @param unread         why the current load could not read a file (its definitions are in neither list)
    */
   public record Context(
      List<ConfigManager.Source> commandSources, List<ConfigManager.Source> triggerSources, ChainSettings chain, RegistrySet registries,
      java.util.function.Function<String, java.util.Optional<com.bachcter.velocityconduit.integration.IntegrationReport>> integrations,
      List<Problems.Entry> unread
   ) {
      public Context(
         List<ConfigManager.Source> commandSources, List<ConfigManager.Source> triggerSources, ChainSettings chain, RegistrySet registries,
         java.util.function.Function<String, java.util.Optional<com.bachcter.velocityconduit.integration.IntegrationReport>> integrations
      ) {
         this(commandSources, triggerSources, chain, registries, integrations, List.of());
      }

      /** Without an integration view no integration warnings are added (tools and tests that do not care). */
      public Context(List<ConfigManager.Source> commandSources, List<ConfigManager.Source> triggerSources, ChainSettings chain, RegistrySet registries) {
         this(commandSources, triggerSources, chain, registries, null);
      }

      /** A context validated against a fresh built-in {@link RegistrySet}; production passes the plugin's own. */
      public Context(List<ConfigManager.Source> commandSources, List<ConfigManager.Source> triggerSources, ChainSettings chain) {
         this(commandSources, triggerSources, chain, RegistrySet.builtIns().build());
      }
   }

   /**
    * @param problems every error and warning the real parsers produced
    */
   public record Result(Problems problems, List<EditorFeedback> feedback) {
      public boolean ok() {
         return !this.problems.hasErrors();
      }

      public int errors() {
         return this.problems.errors();
      }

      /** Warning count matches the contextual feedback shown in the editor. */
      public int warnings() {
         return (int)this.feedback.stream().filter(row -> row.level() == Problems.Level.WARN).count();
      }
   }

   /** Validates the current state of the draft document by serialising it and parsing it in context. */
   public static Result validate(DraftSession draft, Context base) {
      return validate(base, draft.target(), draft.document());
   }

   /** Validates a document (already parsed) for the given target. */
   public static Result validate(Context base, DraftTarget target, YamlDocument document) {
      Parsed parsed = parse(base, target, document);
      return new Result(parsed.problems(), contextualFeedback(base, target, parsed.problems()));
   }

   /**
    * Keeps validation safe and global while avoiding a Review full of warnings that already existed in unrelated
    * definitions. Errors are always retained because they still block Apply. Warnings are retained when they belong
    * to the edited definition or when they are newly introduced by this draft (including a changed chain relationship
    * whose diagnostic points at a different trigger).
    */
   private static List<EditorFeedback> contextualFeedback(Context base, DraftTarget target, Problems current) {
      Problems baseline = new Problems();
      CommandsManager.ParsedCommands baselineCommands = CommandsManager.parseCommands(base.commandSources(), baseline, base.registries());
      TriggerSet baselineTriggers = TriggerFactory.parse(base.triggerSources(), baseline, base.chain(), base.registries(), baselineCommands.calls());
      integrationWarnings(base, base.commandSources(), base.triggerSources(), baselineTriggers, baseline);

      Set<ProblemKey> existingWarnings = new HashSet<>();
      for (Problems.Entry entry : baseline.entries()) {
         if (entry.level() == Problems.Level.WARN) {
            existingWarnings.add(ProblemKey.of(entry));
         }
      }

      List<EditorFeedback> feedback = new ArrayList<>();
      for (Problems.Entry entry : current.entries()) {
         if (entry.level() != Problems.Level.WARN) {
            feedback.add(EditorFeedback.from(entry));
            continue;
         }

         EditorFeedback row = EditorFeedback.from(entry);
         if (belongsToTarget(row, target) || !existingWarnings.contains(ProblemKey.of(entry))) {
            feedback.add(row);
         }
      }
      return List.copyOf(feedback);
   }

   private static boolean belongsToTarget(EditorFeedback row, DraftTarget target) {
      return row.file() != null
         && row.file().replace('\\', '/').equalsIgnoreCase(target.sourceName())
         // Backup previews validate a whole YAML source, so a null name means all definitions in that file.
         && (target.name() == null || (row.definition() != null && row.definition().equalsIgnoreCase(target.name())));
   }

   private record ProblemKey(Problems.Level level, String where, String message) {
      private static ProblemKey of(Problems.Entry entry) {
         return new ProblemKey(entry.level(), entry.where(), entry.message());
      }
   }

   /**
    * The parsed models a draft produces when it is loaded exactly as a real reload would, alongside the problems the
    * real parsers reported. The flow preview reads these models; validation only ever looks at the problems.
    *
    * @param commands the enabled, valid commands the draft (in context) produces
    * @param triggers the enabled, valid triggers the draft (in context) produces, linked into their chain graph
    */
   public record Parsed(Problems problems, List<BaseCommand> commands, java.util.Map<String, List<BaseCommand>> subcommands, TriggerSet triggers) {
      public boolean ok() {
         return !this.problems.hasErrors();
      }
   }

   /**
    * Parses a document in context with the real loader, returning both the problems and the models it built. This is a
    * pure dry run: no Velocity state is touched and nothing is applied.
    */
   public static Parsed parse(Context base, DraftTarget target, YamlDocument document) {
      Problems problems = new Problems();
      // The parser reads a file's definitions section, not the raw document: a shipped default wraps them under
      // commands:/triggers:, so unwrap exactly as ConfigManager#readSources does. Passing the wrapped document would
      // make the parser see a single definition named after the wrapper.
      ConfigManager.Source draftSource = new ConfigManager.Source(target.sourceName(), DraftRoutes.definitions(document, target.kind()));
      List<ConfigManager.Source> commands = target.kind() == DraftTarget.Kind.COMMAND
         ? replace(base.commandSources(), target.sourceName(), draftSource)
         : base.commandSources();
      List<ConfigManager.Source> triggers = target.kind() == DraftTarget.Kind.TRIGGER
         ? replace(base.triggerSources(), target.sourceName(), draftSource)
         : base.triggerSources();

      CommandsManager.ParsedCommands parsedCommands = CommandsManager.parseCommands(commands, problems, base.registries());
      TriggerSet triggerSet = TriggerFactory.parse(triggers, problems, base.chain(), base.registries(), parsedCommands.calls());
      integrationWarnings(base, commands, triggers, triggerSet, problems);
      return new Parsed(problems, parsedCommands.commands(), parsedCommands.subcommands(), triggerSet);
   }

   /** M38d: what is loaded, parsed once more as a reload would, with every problem it has: what the check-up looks at. */
   public static Parsed parseLoaded(Context base) {
      Problems problems = new Problems();
      CommandsManager.ParsedCommands commands = CommandsManager.parseCommands(base.commandSources(), problems, base.registries());
      TriggerSet triggers = TriggerFactory.parse(base.triggerSources(), problems, base.chain(), base.registries(), commands.calls());
      integrationWarnings(base, base.commandSources(), base.triggerSources(), triggers, problems);
      return new Parsed(problems, commands.commands(), commands.subcommands(), triggers);
   }

   /**
    * The same warnings a reload gives for definitions that use an event, condition or placeholder of an integration that is
    * not active (M16), so a draft says so while it is being edited, not only when it is loaded. Warnings only.
    */
   private static void integrationWarnings(
      Context base, List<ConfigManager.Source> commands, List<ConfigManager.Source> triggers, TriggerSet triggerSet, Problems problems
   ) {
      if (base.integrations() == null) {
         return;
      }

      com.bachcter.velocityconduit.integration.IntegrationDependencies.warnEvents(triggerSet, base.registries(), base.integrations(), problems);
      com.bachcter.velocityconduit.integration.IntegrationDependencies.warn(commands, base.registries(), base.integrations(), problems);
      com.bachcter.velocityconduit.integration.IntegrationDependencies.warn(triggers, base.registries(), base.integrations(), problems);
   }

   /** One source file a multi-file change leaves behind: its kind, its source name ({@code commands/x.yml}) and content. */
   public record SourceChange(DraftTarget.Kind kind, String sourceName, YamlDocument document) {
   }

   /**
    * M15b: validates several replaced or new sources at once (of one kind or both), parsing commands and triggers exactly
    * as a reload would. Errors are always kept; warnings are kept when they belong to a changed source or are new.
    */
   public static Result validateAll(Context base, List<SourceChange> changes) {
      Problems problems = new Problems();
      List<ConfigManager.Source> commands = base.commandSources();
      List<ConfigManager.Source> triggers = base.triggerSources();
      Set<String> changed = new HashSet<>();
      for (SourceChange change : changes) {
         ConfigManager.Source source = new ConfigManager.Source(change.sourceName(), DraftRoutes.definitions(change.document(), change.kind()));
         changed.add(change.sourceName().toLowerCase(java.util.Locale.ROOT));
         if (change.kind() == DraftTarget.Kind.COMMAND) {
            commands = replace(commands, change.sourceName(), source);
         } else {
            triggers = replace(triggers, change.sourceName(), source);
         }
      }

      CommandsManager.ParsedCommands changedCommands = CommandsManager.parseCommands(commands, problems, base.registries());
      TriggerSet changedTriggers = TriggerFactory.parse(triggers, problems, base.chain(), base.registries(), changedCommands.calls());
      integrationWarnings(base, commands, triggers, changedTriggers, problems);

      Problems baseline = new Problems();
      CommandsManager.ParsedCommands baselineCommands = CommandsManager.parseCommands(base.commandSources(), baseline, base.registries());
      TriggerSet baselineTriggers = TriggerFactory.parse(base.triggerSources(), baseline, base.chain(), base.registries(), baselineCommands.calls());
      integrationWarnings(base, base.commandSources(), base.triggerSources(), baselineTriggers, baseline);
      Set<ProblemKey> existingWarnings = new HashSet<>();
      for (Problems.Entry entry : baseline.entries()) {
         if (entry.level() == Problems.Level.WARN) existingWarnings.add(ProblemKey.of(entry));
      }

      List<EditorFeedback> feedback = new ArrayList<>();
      for (Problems.Entry entry : problems.entries()) {
         EditorFeedback row = EditorFeedback.from(entry);
         if (entry.level() != Problems.Level.WARN) {
            feedback.add(row);
         } else if ((row.file() != null && changed.contains(row.file().replace('\\', '/').toLowerCase(java.util.Locale.ROOT))) || !existingWarnings.contains(ProblemKey.of(entry))) {
            feedback.add(row);
         }
      }
      return new Result(problems, List.copyOf(feedback));
   }

   /** Validates raw serialised bytes (used by the writer, which re-validates the exact bytes it is about to persist). */
   public static Result validate(Context base, DraftTarget target, byte[] bytes) {
      try {
         YamlDocument document = DraftDocuments.load(new String(bytes, StandardCharsets.UTF_8));
         return validate(base, target, document);
      } catch (Exception e) {
         Problems problems = new Problems();
         problems.error(target.sourceName(), com.bachcter.velocityconduit.i18n.Text.of("diag.draftValidator.failedParseSerialisedDraftYaml", "message", e.getMessage()));
         return new Result(problems, EditorFeedback.from(problems));
      }
   }

   private static List<ConfigManager.Source> replace(List<ConfigManager.Source> current, String editedName, ConfigManager.Source replacement) {
      List<ConfigManager.Source> out = new ArrayList<>();
      boolean replaced = false;
      for (ConfigManager.Source source : current) {
         if (source.file().equalsIgnoreCase(editedName)) {
            replaced = true;
            out.add(replacement);
         } else {
            out.add(source);
         }
      }

      if (!replaced) {
         out.add(replacement);
      }

      return out;
   }
}
