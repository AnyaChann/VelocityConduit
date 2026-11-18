package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.editor.ActionFields;
import com.bachcter.velocityconduit.editor.BackupService;
import com.bachcter.velocityconduit.editor.ConditionTree;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftDiff;
import com.bachcter.velocityconduit.editor.DraftInspector;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunInput;
import com.bachcter.velocityconduit.editor.FlowMap;
import com.bachcter.velocityconduit.editor.FlowPreview;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorFeedback;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ExportService;
import com.bachcter.velocityconduit.editor.ImportService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.OperationRegistry;
import com.bachcter.velocityconduit.editor.Page;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.editor.TriggerEditor;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.Usefuls;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * {@code /velocityconduit editor ...}: the permission-gated, paginated chat browser and basic CRUD of M8b. This class
 * only renders what {@link EditorBrowser} returns and turns button clicks into the matching command, so the browsing
 * and CRUD logic stays testable without a proxy. Every callback re-resolves the acting player and re-checks the
 * permission; a chat button is never authorization.
 */
public final class EditorCommand {
   private static final UUID CONSOLE = new UUID(0L, 0L);
   private static final String ROOT = "/velocityconduit editor";

   private final EditorBrowser browser;
   private final ProxyServer proxy;

   /**
    * The operation tokens waiting to be confirmed. Every Confirm/Review/Cancel callback must carry the token that was
    * rendered on the button, and is refused unless it still matches the actor, draft, revision and stage
    * (issue #7 item 1). The registry serialises the read-modify-write transitions (issue #7 item 4).
    */
   private final OperationRegistry operations = new OperationRegistry();

   /** M12b: the chat backup browser, carved out of the main dispatch (chat twin of {@code WebServer.BackupRestoreRoutes}). */
   private final BackupBrowserRoutes backupRoutes = new BackupBrowserRoutes();

   /** M15b: the chat import flow, carved out of the main dispatch (chat twin of {@code WebServer.ImportRoutes}). */
   private final ImportRoutes importRoutes = new ImportRoutes();

   /** M15a: the chat export flow, carved out of the main dispatch (chat twin of {@code WebServer.ExportRoutes}). */
   private final ExportRoutes exportRoutes = new ExportRoutes();

   /** The M8c/M13F/M14 action, step and subcommand command tree and chat UI; see the nested {@code ActionStepRoutes}. */
   private final ActionStepRoutes actionStepRoutes = new ActionStepRoutes();

   /** M8d: the trigger editor; see the nested {@code TriggerRoutes}. */
   private final TriggerRoutes triggerRoutes = new TriggerRoutes();

   /** M14: the visualised flow; see the nested {@code FlowRoutes}. */
   private final FlowRoutes flowRoutes = new FlowRoutes();

   /** M14 drafts/review views, M8-F1 diff/flow preview and M9-F2 dry run; see the nested {@code DraftReviewRoutes}. */
   private final DraftReviewRoutes draftReviewRoutes = new DraftReviewRoutes();
   private static final String EXPORT_FOLDER = "plugins/velocityconduit/";

   public EditorCommand(EditorBrowser browser, ProxyServer proxy) {
      this.browser = browser;
      this.proxy = proxy;
      // M13F F2: a newer chat operation may supersede a chat operation whose Confirm/Cancel is still unanswered, but
      // never a Draft that holds other unsaved edits (for example ones made in Weditor).
      browser.replaceableDrafts(this.operations::isUnconfirmedAtCurrentRevision);
   }

   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("editor")
         .requires(source -> source.hasPermission(EditorPermission.BROWSE))
         .executes(context -> this.menu(context.getSource()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("help").executes(context -> this.usage(context.getSource())))
         .then(LiteralArgumentBuilder.<CommandSource>literal("review").executes(context -> this.draftReviewRoutes.reviewDraft(context.getSource())))
         .then(this.exportRoutes.export())
         .then(this.importRoutes.importCommand())
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("flow")
               .then(
                  this.kindArg().then(
                     this.nameArg().executes(context -> {
                        DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                        return kind == null ? 1 : this.flowRoutes.flowMap(context.getSource(), kind, StringArgumentType.getString(context, "name"));
                     })
                  )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("commands")
               .executes(context -> this.list(context.getSource(), DraftTarget.Kind.COMMAND, "", 1))
               .then(
                  RequiredArgumentBuilder.<CommandSource, Integer>argument("page", IntegerArgumentType.integer(1))
                     .executes(context -> this.list(context.getSource(), DraftTarget.Kind.COMMAND, "", IntegerArgumentType.getInteger(context, "page")))
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("triggers")
               .executes(context -> this.list(context.getSource(), DraftTarget.Kind.TRIGGER, "", 1))
               .then(
                  RequiredArgumentBuilder.<CommandSource, Integer>argument("page", IntegerArgumentType.integer(1))
                     .executes(context -> this.list(context.getSource(), DraftTarget.Kind.TRIGGER, "", IntegerArgumentType.getInteger(context, "page")))
               )
         )
         .then(LiteralArgumentBuilder.<CommandSource>literal("search").then(this.search()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("show").then(this.show()))
         .then(this.simple("new", "name", this::create))
         .then(this.two("copy", "source", "name", this::copy))
         .then(this.two("rename", "from", "to", this::rename))
         .then(this.simple("enable", "name", (source, actor, kind, name) -> this.setEnabled(source, actor, kind, name, true)))
         .then(this.simple("disable", "name", (source, actor, kind, name) -> this.setEnabled(source, actor, kind, name, false)))
         .then(this.simple("delete", "name", this::delete))
         .then(this.actionStepRoutes.form())
         .then(this.actionStepRoutes.change())
         .then(this.actionStepRoutes.field())
         .then(this.actionStepRoutes.unset())
         .then(this.actionStepRoutes.actions())
         .then(this.actionStepRoutes.action())
         .then(this.actionStepRoutes.steps())
         .then(this.actionStepRoutes.step())
         .then(this.actionStepRoutes.subcommands())
         .then(this.actionStepRoutes.subcommand())
         .then(this.confirm())
         .then(this.cancel())
           .then(
              LiteralArgumentBuilder.<CommandSource>literal("drafts").executes(context -> this.draftReviewRoutes.drafts(context.getSource()))
           )
           .then(
              LiteralArgumentBuilder.<CommandSource>literal("diff").executes(context -> this.draftReviewRoutes.diff(context.getSource()))
           )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("preview").executes(context -> this.draftReviewRoutes.flow(context.getSource()))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("dryrun")
                  .executes(context -> this.draftReviewRoutes.dryRun(context.getSource(), ""))
                  .then(
                     RequiredArgumentBuilder.<CommandSource, String>argument("context", StringArgumentType.greedyString())
                        .executes(context -> this.draftReviewRoutes.dryRun(context.getSource(), StringArgumentType.getString(context, "context")))
                  )
            )
            .then(this.trigger())
            .then(this.backups());
   }

   /** {@code editor trigger <name> ...}: the M8d guided trigger, condition, chain and handler editor. */
   private LiteralArgumentBuilder<CommandSource> trigger() {
      RequiredArgumentBuilder<CommandSource, String> name = RequiredArgumentBuilder
         .<CommandSource, String>argument("name", StringArgumentType.word())
         .suggests((context, builder) -> {
            this.browser.catalog().all(DraftTarget.Kind.TRIGGER).forEach(entry -> builder.suggest(entry.name()));
            return builder.buildFuture();
         })
         .executes(context -> this.triggerRoutes.triggerForm(context.getSource(), StringArgumentType.getString(context, "name")));

      name.then(
         LiteralArgumentBuilder.<CommandSource>literal("set")
            .then(
               RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word())
                  .then(
                     RequiredArgumentBuilder.<CommandSource, String>argument("value", StringArgumentType.greedyString())
                        .executes(context -> this.triggerRoutes.triggerSet(
                           context.getSource(),
                           StringArgumentType.getString(context, "name"),
                           StringArgumentType.getString(context, "field"),
                           StringArgumentType.getString(context, "value")
                        ))
                  )
            )
      );
      name.then(
         LiteralArgumentBuilder.<CommandSource>literal("unset")
            .then(
               RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word())
                  .executes(context -> this.triggerRoutes.triggerUnset(
                     context.getSource(), StringArgumentType.getString(context, "name"), StringArgumentType.getString(context, "field")
                  ))
            )
      );
      name.then(this.conditionBranch("condition", false));
      name.then(this.conditionBranch("proxy", true));
      return LiteralArgumentBuilder.<CommandSource>literal("trigger").then(name);
   }

   /** {@code ... condition ...} / {@code ... proxy ...}: add, remove, group or clear a condition tree. */
   private LiteralArgumentBuilder<CommandSource> conditionBranch(String literal, boolean proxy) {
      return LiteralArgumentBuilder.<CommandSource>literal(literal)
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("clear")
               .executes(context -> this.triggerRoutes.conditionMutate(
                  context.getSource(), StringArgumentType.getString(context, "name"), proxy, "clear", "root", null, null
               ))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("remove")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("path", StringArgumentType.word())
                     .executes(context -> this.triggerRoutes.conditionMutate(
                        context.getSource(),
                        StringArgumentType.getString(context, "name"),
                        proxy,
                        "remove",
                        StringArgumentType.getString(context, "path"),
                        null,
                        null
                     ))
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("group")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("path", StringArgumentType.word())
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("op", StringArgumentType.word())
                           .executes(context -> this.triggerRoutes.conditionMutate(
                              context.getSource(),
                              StringArgumentType.getString(context, "name"),
                              proxy,
                              "group",
                              StringArgumentType.getString(context, "path"),
                              StringArgumentType.getString(context, "op"),
                              null
                           ))
                     )
               )
         )
         .then(this.triggerRoutes.conditionLeafBranch("set", proxy))
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("add")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("path", StringArgumentType.word())
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("type", StringArgumentType.word())
                           .then(
                              RequiredArgumentBuilder.<CommandSource, String>argument("value", StringArgumentType.greedyString())
                                  .executes(context -> this.triggerRoutes.conditionMutate(
                                     context.getSource(),
                                     StringArgumentType.getString(context, "name"),
                                     proxy,
                                     "add",
                                     StringArgumentType.getString(context, "path"),
                                     StringArgumentType.getString(context, "type"),
                                     StringArgumentType.getString(context, "value")
                                  ))
                           )
                     )
               )
         );
   }

   /**
    * {@code editor backups ...}: the M12b chat backup browser. It only renders the shared {@link BackupService}
    * inventory; every control is a command carrying an opaque server-issued backup ID or a one-time restore token, so
    * the console and chat reach the same service and no path is ever typed. Selecting a snapshot never mutates disk.
    */
   private LiteralArgumentBuilder<CommandSource> backups() {
      LiteralArgumentBuilder<CommandSource> snapshots = LiteralArgumentBuilder.<CommandSource>literal("snapshots")
         .then(
            this.kindArg()
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word())
                     .executes(context -> this.backupRoutes.backupSnapshots(
                        context.getSource(),
                        parseKind(context.getSource(), StringArgumentType.getString(context, "kind")),
                        StringArgumentType.getString(context, "file"),
                        1
                     ))
                     .then(
                        RequiredArgumentBuilder.<CommandSource, Integer>argument("page", IntegerArgumentType.integer(1))
                           .executes(context -> this.backupRoutes.backupSnapshots(
                              context.getSource(),
                              parseKind(context.getSource(), StringArgumentType.getString(context, "kind")),
                              StringArgumentType.getString(context, "file"),
                              IntegerArgumentType.getInteger(context, "page")
                           ))
                     )
               )
         );

      return LiteralArgumentBuilder.<CommandSource>literal("backups")
         .executes(context -> this.backupRoutes.backupUsage(context.getSource()))
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("commands")
               .executes(context -> this.backupRoutes.backupGroups(context.getSource(), DraftTarget.Kind.COMMAND, 1))
               .then(
                  RequiredArgumentBuilder.<CommandSource, Integer>argument("page", IntegerArgumentType.integer(1))
                     .executes(context -> this.backupRoutes.backupGroups(context.getSource(), DraftTarget.Kind.COMMAND, IntegerArgumentType.getInteger(context, "page")))
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("triggers")
               .executes(context -> this.backupRoutes.backupGroups(context.getSource(), DraftTarget.Kind.TRIGGER, 1))
               .then(
                  RequiredArgumentBuilder.<CommandSource, Integer>argument("page", IntegerArgumentType.integer(1))
                     .executes(context -> this.backupRoutes.backupGroups(context.getSource(), DraftTarget.Kind.TRIGGER, IntegerArgumentType.getInteger(context, "page")))
               )
         )
         .then(snapshots)
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("show")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("id", StringArgumentType.word())
                     .executes(context -> this.backupRoutes.backupShow(context.getSource(), StringArgumentType.getString(context, "id")))
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("restore")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("id", StringArgumentType.word())
                      .executes(context -> this.backupRoutes.backupRestore(context.getSource(), StringArgumentType.getString(context, "id")))
                )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("confirm")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("token", StringArgumentType.word())
                     .executes(context -> this.backupRoutes.backupConfirm(context.getSource(), StringArgumentType.getString(context, "token")))
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("cancel")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("token", StringArgumentType.word())
                     .executes(context -> this.backupRoutes.backupCancel(context.getSource(), StringArgumentType.getString(context, "token")))
               )
         );
   }

   private RequiredArgumentBuilder<CommandSource, String> search() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("kind", StringArgumentType.word())
         .suggests((context, builder) -> {
            builder.suggest("command");
            builder.suggest("trigger");
            return builder.buildFuture();
         })
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("query", StringArgumentType.greedyString())
               .executes(context -> {
                  DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                  return kind == null ? 1 : this.list(context.getSource(), kind, StringArgumentType.getString(context, "query"), 1);
               })
         );
   }

   private RequiredArgumentBuilder<CommandSource, String> show() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("kind", StringArgumentType.word())
         .suggests((context, builder) -> {
            builder.suggest("command");
            builder.suggest("trigger");
            return builder.buildFuture();
         })
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word())
               .suggests((context, builder) -> {
                  DraftTarget.Kind kind = EditorBrowser.parseKind(context.getInput().split(" ").length > 3 ? context.getInput().split(" ")[3] : "");
                  if (kind != null) {
                     this.browser.catalog().all(kind).forEach(entry -> builder.suggest(entry.name()));
                  }

                  return builder.buildFuture();
               })
               .executes(context -> {
                  DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                  return kind == null ? 1 : this.show(context.getSource(), kind, StringArgumentType.getString(context, "name"));
               })
         );
   }

   private interface OneName {
      int run(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name);
   }

   private interface TwoNames {
      int run(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String first, String second);
   }

   private LiteralArgumentBuilder<CommandSource> simple(String literal, String argument, OneName action) {
      return LiteralArgumentBuilder.<CommandSource>literal(literal)
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("kind", StringArgumentType.word())
               .suggests(this.kindSuggestions())
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument(argument, StringArgumentType.word())
                     .executes(context -> {
                        DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                        return kind == null
                           ? 1
                           : action.run(context.getSource(), actor(context.getSource()), kind, StringArgumentType.getString(context, argument));
                     })
               )
         );
   }

   private LiteralArgumentBuilder<CommandSource> two(String literal, String first, String second, TwoNames action) {
      return LiteralArgumentBuilder.<CommandSource>literal(literal)
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("kind", StringArgumentType.word())
               .suggests(this.kindSuggestions())
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument(first, StringArgumentType.word())
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument(second, StringArgumentType.word())
                           .executes(context -> {
                              DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                              return kind == null
                                 ? 1
                                 : action.run(
                                    context.getSource(),
                                    actor(context.getSource()),
                                    kind,
                                    StringArgumentType.getString(context, first),
                                    StringArgumentType.getString(context, second)
                                 );
                           })
                     )
               )
         );
   }

   /**
    * {@code editor confirm <token>}: the token comes from the rendered [Confirm]/[Review] chat control or the
    * executable command printed for the Velocity console. Without it a generic confirm is refused (issue #7 item 1).
    */
   private LiteralArgumentBuilder<CommandSource> confirm() {
      return LiteralArgumentBuilder.<CommandSource>literal("confirm")
         .executes(context -> this.error(
            context.getSource(),
            tr(context.getSource(), "chat.editor.confirm.needsToken")
         ))
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("token", StringArgumentType.word())
               .executes(context -> this.actionStepRoutes.confirm(context.getSource(), StringArgumentType.getString(context, "token")))
         );
   }

   /** {@code editor cancel <token>}: the token binds the cancel to exactly the operation (or draft) it was shown for. */
   private LiteralArgumentBuilder<CommandSource> cancel() {
      return LiteralArgumentBuilder.<CommandSource>literal("cancel")
         .executes(context -> this.error(
            context.getSource(),
            tr(context.getSource(), "chat.editor.cancel.needsToken", "command", this.commandRoot(context.getSource()) + " drafts")
         ))
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("token", StringArgumentType.word())
               .executes(context -> this.actionStepRoutes.cancel(context.getSource(), StringArgumentType.getString(context, "token")))
         );
   }

   private com.mojang.brigadier.suggestion.SuggestionProvider<CommandSource> kindSuggestions() {
      return (context, builder) -> {
         builder.suggest("command");
         builder.suggest("trigger");
         return builder.buildFuture();
      };
   }


   // ---- M15b: import -----------------------------------------------------------------------------------

   /** Routes carved out of the main chat dispatch for the M15b import flow. */
   private final class ImportRoutes {
      private static final String IMPORT_FOLDER = "imports";

      /**
       * {@code import <file>}: reads {@code imports/<file>} (a basename, never a path) into a plan; {@code show}, {@code resolve},
       * {@code review}, {@code confirm} and {@code cancel} carry it through the same two-stage protocol Weditor uses. It needs
       * the edit permission, and a plan holding privileged content also the privileged permission. Items count from 1.
       */
      private LiteralArgumentBuilder<CommandSource> importCommand() {
         return LiteralArgumentBuilder.<CommandSource>literal("import")
            .requires(source -> source.hasPermission(EditorPermission.EDIT))
            .executes(context -> this.importUsage(context.getSource()))
            .then(LiteralArgumentBuilder.<CommandSource>literal("show")
               .executes(context -> this.importShow(context.getSource(), 0))
               .then(RequiredArgumentBuilder.<CommandSource, Integer>argument("n", IntegerArgumentType.integer(1))
                  .executes(context -> this.importShow(context.getSource(), IntegerArgumentType.getInteger(context, "n")))))
            .then(LiteralArgumentBuilder.<CommandSource>literal("resolve")
               .then(RequiredArgumentBuilder.<CommandSource, Integer>argument("n", IntegerArgumentType.integer(1))
                  .then(RequiredArgumentBuilder.<CommandSource, String>argument("action", StringArgumentType.word())
                     .suggests((context, builder) -> {
                        for (String action : List.of("skip", "import", "replace", "rename")) builder.suggest(action);
                        return builder.buildFuture();
                     })
                     .executes(context -> this.importResolve(context.getSource(), IntegerArgumentType.getInteger(context, "n"), StringArgumentType.getString(context, "action"), null))
                     .then(RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word())
                        .executes(context -> this.importResolve(context.getSource(), IntegerArgumentType.getInteger(context, "n"),
                           StringArgumentType.getString(context, "action"), StringArgumentType.getString(context, "name")))))))
            .then(LiteralArgumentBuilder.<CommandSource>literal("review").executes(context -> this.importReview(context.getSource())))
            .then(LiteralArgumentBuilder.<CommandSource>literal("confirm")
               .then(RequiredArgumentBuilder.<CommandSource, String>argument("token", StringArgumentType.word())
                  .executes(context -> this.importConfirm(context.getSource(), StringArgumentType.getString(context, "token")))))
            .then(LiteralArgumentBuilder.<CommandSource>literal("cancel").executes(context -> this.importCancel(context.getSource())))
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word())
               .suggests((context, builder) -> {
                  java.nio.file.Path folder = EditorCommand.this.browser.service().files().dataDirectory().resolve(IMPORT_FOLDER);
                  try (java.util.stream.Stream<java.nio.file.Path> listing = java.nio.file.Files.isDirectory(folder) ? java.nio.file.Files.list(folder) : java.util.stream.Stream.<java.nio.file.Path>empty()) {
                     listing.map(path -> path.getFileName().toString()).filter(name -> name.matches("[A-Za-z0-9._-]{1,100}\\.(?i:yml|yaml|zip)")).sorted().limit(100).forEach(builder::suggest);
                  } catch (java.io.IOException ignored) {
                     // no suggestions without a readable folder
                  }
                  return builder.buildFuture();
               })
               .executes(context -> this.importFile(context.getSource(), StringArgumentType.getString(context, "file"))));
      }

      private int importUsage(CommandSource source) {
         String root = EditorCommand.this.commandRoot(source);
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.import.usageTitle", "folder", EXPORT_FOLDER + IMPORT_FOLDER + "/"), NamedTextColor.GOLD)));
         for (String line : List.of(
            root + " import <file>  - " + tr(source, "chat.editor.import.usageFile"),
            root + " import show [n]  - " + tr(source, "chat.editor.import.usageShow"),
            root + " import resolve <n> skip|import|replace|rename [name]  - " + tr(source, "chat.editor.import.usageResolve"),
            root + " import review  - " + tr(source, "chat.editor.import.usageReview"),
            root + " import confirm <token>  - " + tr(source, "chat.editor.import.usageConfirm"),
            root + " import cancel  - " + tr(source, "chat.editor.import.usageCancel"))) {
            source.sendMessage(Component.text(line, NamedTextColor.GRAY));
         }
         return 1;
      }

      private int importFile(CommandSource source, String file) {
         EditorActor actor = EditorCommand.this.actor(source);
         if (!EditorPermission.canEdit(actor)) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.noPermission", "permission", EditorPermission.EDIT));
         }

         if (!file.matches("[A-Za-z0-9._-]{1,100}") || file.startsWith(".")) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.badFile", "file", file));
         }

         java.nio.file.Path folder = EditorCommand.this.browser.service().files().dataDirectory().resolve(IMPORT_FOLDER).normalize();
         java.nio.file.Path path = folder.resolve(file).normalize();
         try {
            if (!folder.equals(path.getParent()) || java.nio.file.Files.isSymbolicLink(folder)
               || !java.nio.file.Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
               return EditorCommand.this.error(source, tr(source, "chat.editor.import.noFile", "file", file, "folder", EXPORT_FOLDER + IMPORT_FOLDER + "/"));
            }

            if (java.nio.file.Files.size(path) > com.bachcter.velocityconduit.editor.ImportArchive.MAX_ZIP_BYTES) {
               return EditorCommand.this.error(source, tr(source, "chat.editor.import.fileTooLarge", "file", file, "limit", com.bachcter.velocityconduit.editor.ImportArchive.MAX_ZIP_BYTES));
            }

            byte[] bytes = java.nio.file.Files.readAllBytes(path);
            ImportService.Plan plan = EditorCommand.this.browser.imports().create(actor, bytes, file, null);
            this.printPlan(source, plan);
            return 1;
         } catch (Text.Refusal refusal) {
            return EditorCommand.this.error(source, Messages.render(source, refusal.text()));
         } catch (EditorService.EditorPermissionException denied) {
            return EditorCommand.this.error(source, denied.getMessage());
         } catch (java.io.IOException e) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.noFile", "file", file, "folder", EXPORT_FOLDER + IMPORT_FOLDER + "/"));
         }
      }

      private int importShow(CommandSource source, int n) {
         Optional<ImportService.Plan> plan = EditorCommand.this.browser.imports().current(EditorCommand.this.actor(source));
         if (plan.isEmpty()) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.noPlan"));
         }

         if (n == 0) {
            this.printPlan(source, plan.get());
            return 1;
         }

         ImportService.Item item = plan.get().item(n);
         if (item == null) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.noItem", "n", n));
         }

         this.printItem(source, item, true);
         var diff = EditorCommand.this.browser.imports().diff(EditorCommand.this.actor(source), plan.get().id(), n);
         if (diff.isPresent() && !diff.get().isEmpty()) {
            for (ImportService.DiffLine line : diff.get()) {
               source.sendMessage(Component.text("   " + line.op() + " " + line.text(), line.op() == '+' ? NamedTextColor.GREEN : NamedTextColor.RED));
            }
         }
         return 1;
      }

      private int importResolve(CommandSource source, int n, String actionText, String name) {
         EditorActor actor = EditorCommand.this.actor(source);
         Optional<ImportService.Plan> plan = EditorCommand.this.browser.imports().current(actor);
         if (plan.isEmpty()) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.noPlan"));
         }

         ImportService.Action action;
         try {
            action = ImportService.Action.valueOf(actionText.toUpperCase(Locale.ROOT));
         } catch (IllegalArgumentException e) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.badAction", "action", actionText));
         }

         try {
            ImportService.Plan next = EditorCommand.this.browser.imports().resolve(actor, plan.get().id(), Map.of(n, new ImportService.Choice(action, name)));
            this.printPlan(source, next);
            return 1;
         } catch (Text.Refusal refusal) {
            return EditorCommand.this.error(source, Messages.render(source, refusal.text()));
         }
      }

      private int importReview(CommandSource source) {
         EditorActor actor = EditorCommand.this.actor(source);
         Optional<ImportService.Plan> plan = EditorCommand.this.browser.imports().current(actor);
         if (plan.isEmpty()) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.noPlan"));
         }

         ImportService.TicketResult result = EditorCommand.this.browser.imports().review(actor, plan.get().id());
         if (result instanceof ImportService.Refused refused) {
            return EditorCommand.this.error(source, Messages.render(source, refused.text()));
         }

         ImportService.Issued issued = (ImportService.Issued) result;
         ImportService.Plan current = issued.plan();
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.import.totals",
            "imported", current.counts().imported(), "replaced", current.counts().replaced(), "skipped", current.counts().skipped(),
            "privileged", current.counts().privileged(), "warnings", current.counts().warnings()), NamedTextColor.WHITE)));
         for (ImportService.FileChange file : current.files()) {
            source.sendMessage(Component.text(" " + (file.created() ? "+ " : "~ ") + file.path() + " (" + file.definitions() + ")", NamedTextColor.GRAY));
         }
         if (current.privileged()) {
            source.sendMessage(Component.text(tr(source, "chat.editor.import.privilegedNote"), NamedTextColor.YELLOW));
         }
         String command = ROOT + " import confirm " + issued.ticket().token();
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.import.reviewed"), NamedTextColor.GREEN)).append(Component.text(" "))
            .append(control(source, "[" + tr(source, "chat.editor.import.apply") + "]", command, tr(source, "chat.editor.import.applyHover")))
            .append(Component.text(" ")).append(control(source, "[" + tr(source, "chat.editor.import.cancel") + "]", ROOT + " import cancel", tr(source, "chat.editor.import.cancelHover"))));
         return 1;
      }

      private int importConfirm(CommandSource source, String token) {
         EditorActor actor = EditorCommand.this.actor(source);
         Optional<ImportService.Plan> plan = EditorCommand.this.browser.imports().current(actor);
         if (plan.isEmpty()) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.import.noPlan"));
         }

         ImportService.TicketResult advanced = EditorCommand.this.browser.imports().advance(actor, plan.get().id(), token);
         if (advanced instanceof ImportService.Refused refused) {
            return EditorCommand.this.error(source, Messages.render(source, refused.text()));
         }

         ImportService.ApplyResult result = EditorCommand.this.browser.imports().apply(actor, plan.get().id(), ((ImportService.Issued) advanced).ticket().token(), false);
         if (!result.applied()) {
            return EditorCommand.this.error(source, Messages.render(source, result.text()));
         }

         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, result.text()), NamedTextColor.GREEN)));
         for (String file : result.created()) {
            source.sendMessage(Component.text(" + " + file, NamedTextColor.GRAY));
         }
         for (String file : result.replaced()) {
            source.sendMessage(Component.text(" ~ " + file + (result.backups().containsKey(file) ? "  (" + tr(source, "chat.editor.backup", "backup", result.backups().get(file)).trim() + ")" : ""), NamedTextColor.GRAY));
         }
         if (result.warning() != null) {
            source.sendMessage(Component.text(Messages.render(source, result.warning()), NamedTextColor.YELLOW));
         }
         return 1;
      }

      private int importCancel(CommandSource source) {
         boolean had = EditorCommand.this.browser.imports().cancel(EditorCommand.this.actor(source));
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, had ? "chat.editor.import.cancelled" : "chat.editor.import.nothingToCancel"), had ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
         return 1;
      }

      private void printPlan(CommandSource source, ImportService.Plan plan) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.import.title", "count", plan.items().size()), NamedTextColor.GOLD)));
         for (Text note : plan.fileNotes()) {
            source.sendMessage(Component.text(" " + Messages.render(source, note), NamedTextColor.GRAY));
         }
         for (ImportService.Item item : plan.items()) {
            this.printItem(source, item, false);
         }
         for (EditorFeedback row : plan.problems()) {
            source.sendMessage(Component.text(" " + (row.isError() ? "! " : "~ ") + row.detail(), row.isError() ? NamedTextColor.RED : NamedTextColor.YELLOW));
         }
         if (plan.block() != null) {
            source.sendMessage(Component.text(" ! " + Messages.render(source, plan.block()), NamedTextColor.RED));
         }
         source.sendMessage(Component.text(tr(source, "chat.editor.import.totals", "imported", plan.counts().imported(), "replaced", plan.counts().replaced(),
            "skipped", plan.counts().skipped(), "privileged", plan.counts().privileged(), "warnings", plan.counts().warnings()), NamedTextColor.WHITE));
         for (ImportService.FileChange file : plan.files()) {
            source.sendMessage(Component.text(" " + (file.created() ? "+ " : "~ ") + file.path() + " (" + file.definitions() + ")", NamedTextColor.GRAY));
         }
         if (plan.canReview()) {
            source.sendMessage(Component.text("  ").append(control(source, "[" + tr(source, "chat.editor.import.review") + "]", ROOT + " import review", tr(source, "chat.editor.import.reviewHover"))));
         } else {
            source.sendMessage(Component.text(tr(source, "chat.editor.import.notReady", "command", EditorCommand.this.commandRoot(source) + " import resolve <n> skip"), NamedTextColor.YELLOW));
         }
      }

      private void printItem(CommandSource source, ImportService.Item item, boolean detail) {
         NamedTextColor color = switch (item.status()) {
            case NEW -> NamedTextColor.GREEN;
            case IDENTICAL -> NamedTextColor.GRAY;
            case CONFLICT -> NamedTextColor.YELLOW;
            default -> NamedTextColor.RED;
         };
         String action = switch (item.action()) {
            case RENAME -> tr(source, "chat.editor.import.action.rename", "name", item.targetName());
            case REPLACE -> tr(source, "chat.editor.import.action.replace");
            case IMPORT -> tr(source, "chat.editor.import.action.import");
            default -> tr(source, "chat.editor.import.action.skip");
         };
         Component line = Component.text(" " + item.id() + ". [" + item.status().name().toLowerCase(Locale.ROOT) + "] " + singular(item.kind()) + " " + item.name()
            + " -> " + action + (item.privileged() ? " (!)" : ""), color);
         if (!(source instanceof ConsoleCommandSource)) {
            String base = ROOT + " import resolve " + item.id() + " ";
            if (item.status() == ImportService.Status.NEW || item.status() == ImportService.Status.CONFLICT) {
               line = line.append(Component.text(" "))
                  .append(button("[" + tr(source, "chat.editor.import.action.skip") + "]", base + "skip", tr(source, "chat.editor.import.skipHover")));
               line = line.append(Component.text(" ")).append(item.status() == ImportService.Status.NEW
                  ? button("[" + tr(source, "chat.editor.import.action.import") + "]", base + "import", tr(source, "chat.editor.import.importHover"))
                  : button("[" + tr(source, "chat.editor.import.action.replace") + "]", base + "replace", tr(source, "chat.editor.import.replaceHover")));
            }
            if (item.status() == ImportService.Status.NEW || item.status() == ImportService.Status.CONFLICT
               || item.status() == ImportService.Status.RESERVED || item.status() == ImportService.Status.BADNAME) {
               line = line.append(Component.text(" ")).append(prompt("[" + tr(source, "chat.editor.import.rename") + "]", base + "rename", tr(source, "chat.editor.import.renameHover")));
            }
            if (item.status() == ImportService.Status.CONFLICT) {
               line = line.append(Component.text(" ")).append(button("[" + tr(source, "chat.editor.import.diff") + "]", ROOT + " import show " + item.id(), tr(source, "chat.editor.import.diffHover")));
            }
         }
         source.sendMessage(line);
         if (detail || item.status() != ImportService.Status.NEW) {
            for (Text reason : item.reasons()) {
               source.sendMessage(Component.text("    " + Messages.render(source, reason), NamedTextColor.GRAY));
            }
         }
         for (Text error : item.errors()) {
            source.sendMessage(Component.text("    ! " + Messages.render(source, error), NamedTextColor.RED));
         }
         for (EditorFeedback row : item.problems()) {
            source.sendMessage(Component.text("    " + (row.isError() ? "! " : "~ ") + row.detail(), row.isError() ? NamedTextColor.RED : NamedTextColor.YELLOW));
         }
         if (detail && !item.summary().isEmpty()) {
            source.sendMessage(Component.text("    " + item.summary(), NamedTextColor.GRAY));
         }
      }

   }


   // ---- M15a: export ---------------------------------------------------------------------------------

   /** Routes carved out of the main chat dispatch for the M15a read-only export. */
   private final class ExportRoutes {

      /**
       * {@code export definition|file|chain|all}: writes YAML into the one fixed exports folder under a generated name. It
       * writes a file on the server, so it needs the edit permission (the console has it). Nothing stored is changed.
       */
      private LiteralArgumentBuilder<CommandSource> export() {
         return LiteralArgumentBuilder.<CommandSource>literal("export")
            .requires(source -> source.hasPermission(EditorPermission.EDIT))
            .executes(context -> this.exportUsage(context.getSource()))
            .then(LiteralArgumentBuilder.<CommandSource>literal("definition").then(
               EditorCommand.this.kindArg().then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word()).suggests(this.exportNames())
                     .executes(context -> {
                        DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                        return kind == null ? 1 : this.runExport(context.getSource(), ExportService.Request.definition(kind, StringArgumentType.getString(context, "name")));
                     })
               )
            ))
            .then(LiteralArgumentBuilder.<CommandSource>literal("file").then(
               EditorCommand.this.kindArg().then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word()).suggests(this.exportFiles())
                     .executes(context -> {
                        DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                        return kind == null ? 1 : this.runExport(context.getSource(), ExportService.Request.file(kind, StringArgumentType.getString(context, "file")));
                     })
               )
            ))
            .then(LiteralArgumentBuilder.<CommandSource>literal("chain").then(
               RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word()).suggests(this.exportTriggerNames())
                  .executes(context -> this.runExport(context.getSource(), ExportService.Request.chain(StringArgumentType.getString(context, "name"), ExportService.Direction.DOWN, null)))
                  .then(LiteralArgumentBuilder.<CommandSource>literal("up")
                     .executes(context -> this.runExport(context.getSource(), ExportService.Request.chain(StringArgumentType.getString(context, "name"), ExportService.Direction.UP, null))))
                  .then(LiteralArgumentBuilder.<CommandSource>literal("both")
                     .executes(context -> this.runExport(context.getSource(), ExportService.Request.chain(StringArgumentType.getString(context, "name"), ExportService.Direction.BOTH, null))))
            ))
            .then(LiteralArgumentBuilder.<CommandSource>literal("all")
               .executes(context -> this.runExport(context.getSource(), ExportService.Request.all(true, true)))
               .then(LiteralArgumentBuilder.<CommandSource>literal("both").executes(context -> this.runExport(context.getSource(), ExportService.Request.all(true, true))))
               .then(LiteralArgumentBuilder.<CommandSource>literal("commands").executes(context -> this.runExport(context.getSource(), ExportService.Request.all(true, false))))
               .then(LiteralArgumentBuilder.<CommandSource>literal("triggers").executes(context -> this.runExport(context.getSource(), ExportService.Request.all(false, true)))));
      }

      private com.mojang.brigadier.suggestion.SuggestionProvider<CommandSource> exportNames() {
         return (context, builder) -> {
            DraftTarget.Kind kind = EditorBrowser.parseKind(StringArgumentType.getString(context, "kind"));
            if (kind != null) EditorCommand.this.browser.catalog().all(kind).stream().map(DefinitionEntry::name).distinct().limit(100).forEach(builder::suggest);
            return builder.buildFuture();
         };
      }

      private com.mojang.brigadier.suggestion.SuggestionProvider<CommandSource> exportTriggerNames() {
         return (context, builder) -> {
            EditorCommand.this.browser.catalog().all(DraftTarget.Kind.TRIGGER).stream().map(DefinitionEntry::name).distinct().limit(100).forEach(builder::suggest);
            return builder.buildFuture();
         };
      }

      private com.mojang.brigadier.suggestion.SuggestionProvider<CommandSource> exportFiles() {
         return (context, builder) -> {
            DraftTarget.Kind kind = EditorBrowser.parseKind(StringArgumentType.getString(context, "kind"));
            if (kind != null) {
               EditorCommand.this.browser.catalog().all(kind).stream().map(entry -> entry.file().substring(entry.file().lastIndexOf('/') + 1)).distinct().limit(100).forEach(builder::suggest);
            }
            return builder.buildFuture();
         };
      }

      private int exportUsage(CommandSource source) {
         String root = EditorCommand.this.commandRoot(source);
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.export.usageTitle", "folder", EXPORT_FOLDER + ExportService.EXPORT_DIRECTORY + "/"), NamedTextColor.GOLD)));
         source.sendMessage(Component.text(root + " export definition <command|trigger> <name>  - " + tr(source, "chat.editor.export.usageDefinition"), NamedTextColor.GRAY));
         source.sendMessage(Component.text(root + " export file <command|trigger> <file>  - " + tr(source, "chat.editor.export.usageFile"), NamedTextColor.GRAY));
         source.sendMessage(Component.text(root + " export chain <trigger> [up|both]  - " + tr(source, "chat.editor.export.usageChain"), NamedTextColor.GRAY));
         source.sendMessage(Component.text(root + " export all [commands|triggers|both]  - " + tr(source, "chat.editor.export.usageAll"), NamedTextColor.GRAY));
         return 1;
      }

      private int runExport(CommandSource source, ExportService.Request request) {
         if (!EditorPermission.canEdit(EditorCommand.this.actor(source))) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.export.noPermission", "permission", EditorPermission.EDIT));
         }

         ExportService service = EditorCommand.this.browser.exports();
         try {
            ExportService.Export export = service.export(request);
            String relative = service.writeExport(export);
            ExportService.Summary summary = export.summary();
            String full = EXPORT_FOLDER + relative;
            Component done = Usefuls.PREFIX.append(Component.text(
               tr(source, "chat.editor.export.done", "count", summary.definitions(), "path", full, "size", summary.size()), NamedTextColor.GREEN));
            if (!(source instanceof ConsoleCommandSource)) {
               done = done.append(Component.text(" ")).append(
                  buttonFace("[" + tr(source, "chat.editor.export.copyPath") + "]")
                     .clickEvent(ClickEvent.copyToClipboard(full))
                     .hoverEvent(HoverEvent.showText(Component.text(tr(source, "chat.editor.export.copyPathHover"), NamedTextColor.GRAY))));
            }
            source.sendMessage(done);
            if (summary.privileged() > 0) {
               source.sendMessage(Component.text(tr(source, "chat.editor.export.privileged", "count", summary.privileged()), NamedTextColor.YELLOW));
            }
            if (!summary.dangling().isEmpty()) {
               source.sendMessage(Component.text(tr(source, "chat.editor.export.dangling", "list", String.join(", ", summary.dangling())), NamedTextColor.YELLOW));
            }
            for (Text note : summary.notes()) {
               source.sendMessage(Component.text(tr(source, "chat.editor.export.note", "text", Messages.render(source, note)), NamedTextColor.GRAY));
            }
            return 1;
         } catch (Text.Refusal refusal) {
            return EditorCommand.this.error(source, Messages.render(source, refusal.text()));
         }
      }

   }


   private int list(CommandSource source, DraftTarget.Kind kind, String query, int page) {
      EditorBrowser.View view = this.browser.listing(actor(source), kind, query, page, Page.DEFAULT_PAGE_SIZE);
      if (!(view instanceof EditorBrowser.Listing listing)) {
         return this.failure(source, view);
      }

      Page<DefinitionEntry> window = listing.page();
      String heading = listing.query().isBlank()
         ? kindTitle(source, listing.kind())
         : tr(source, "chat.editor.list.matching", "kinds", kindTitle(source, listing.kind()), "query", listing.query());
      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(tr(source, "chat.editor.list.heading", "heading", heading, "first", window.firstIndex(), "last", window.lastIndex(), "total", window.total()), NamedTextColor.GOLD))
      );

      if (window.isEmpty()) {
         source.sendMessage(Component.text("  " + tr(source, "chat.editor.list.none"), NamedTextColor.GRAY));
      }

      for (DefinitionEntry entry : window.items()) {
         Component head = this.entryHeading(source, entry);
         Component controls = this.entryActions(source, entry, listing.canEdit(), false);
         if (source instanceof ConsoleCommandSource) {
            // The console cannot click, so each control prints its command: keep that on its own line.
            source.sendMessage(head);
            source.sendMessage(Component.text("      ").append(controls));
         } else {
            source.sendMessage(head.append(Component.text(" ")).append(controls));
         }
      }

      Component footer = Component.text("");
      if (window.hasPrevious()) {
         footer = footer.append(control(source, "[< " + tr(source, "chat.editor.list.prev") + "]", ROOT + " " + pluralPath(listing.kind()) + " " + (window.page() - 1), tr(source, "chat.editor.list.prevHover")));
      }

      footer = footer.append(Component.text("  " + tr(source, "chat.editor.list.page", "page", window.page(), "pages", window.pages()) + "  ", NamedTextColor.DARK_GRAY));
      if (window.hasNext()) {
         footer = footer.append(control(source, "[" + tr(source, "chat.editor.list.next") + " >]", ROOT + " " + pluralPath(listing.kind()) + " " + (window.page() + 1), tr(source, "chat.editor.list.nextHover")));
      }

      footer = footer.append(Component.text("  ")).append(control(source, "[" + tr(source, "chat.button.menu") + "]", ROOT, tr(source, "chat.editor.menu.backHover")));
      source.sendMessage(footer);
      return 1;
   }

   /**
    * One compact row per definition (LuckPerms-style): the name (click to view it), the muted type, and the controls on
    * the same line. File and origin are in the hover; the state is the ON/OFF switch button.
    */
   private Component entryHeading(CommandSource source, DefinitionEntry entry) {
      NamedTextColor nameColour = TargetPolicy.writable(entry) ? NamedTextColor.GOLD : NamedTextColor.YELLOW;
      Component name = Component.text(entry.name(), nameColour)
         .hoverEvent(HoverEvent.showText(Component.text(
            tr(source, "chat.editor.row.detail", "state", stateWord(source, entry.enabled()), "origin", entry.origin(), "file", entry.file(), "type", entry.type()),
            NamedTextColor.GRAY
         )));
      if (!(source instanceof ConsoleCommandSource)) {
         name = name.decoration(TextDecoration.UNDERLINED, true).clickEvent(ClickEvent.runCommand(ROOT + " show " + singular(entry.kind()) + " " + entry.name()));
      }

      Component row = Component.text("  ", NamedTextColor.WHITE)
         .append(name)
         .append(Component.text(" " + entry.type(), NamedTextColor.GRAY));
      if (source instanceof ConsoleCommandSource) {
         // No hover in the console: print what the hover would say.
         row = row.append(Component.text("  |  " + stateWord(source, entry.enabled()).toUpperCase(Locale.ROOT) + "  | " + entry.origin(), NamedTextColor.DARK_GRAY));
      }

      return row;
   }

   /**
    * The controls of one definition. {@code full} (the detail screen) adds Rename; the list row keeps to
    * Edit/Copy/toggle/Delete so it fits one chat line, and its name is the click target for Show.
    */
   private Component entryActions(CommandSource source, DefinitionEntry entry, boolean canEdit, boolean full) {
      String kind = singular(entry.kind());
      String show = ROOT + " show " + kind + " " + entry.name();
      if (!canEdit) {
         return full ? this.flowButton(source, entry) : control(source, "[" + tr(source, "chat.button.show") + "]", show, entry.file());
      }

      String edit = entry.kind() == DraftTarget.Kind.COMMAND ? ROOT + " form command " + entry.name() : ROOT + " trigger " + entry.name();
      List<Component> controls = new ArrayList<>();
      if (!(source instanceof ConsoleCommandSource)) {
         return this.playerControls(source, entry, edit, full);
      }

      if (!full && source instanceof ConsoleCommandSource) {
         // A player clicks the name to view; the console has no click, so it needs the command printed.
         controls.add(control(source, "[" + tr(source, "chat.button.show") + "]", show, entry.file()));
      }

      controls.add(control(source, "[" + tr(source, "chat.button.edit") + "]", edit, tr(source, "chat.editor.row.editHover")));
      if (full) {
         controls.add(this.flowButton(source, entry));
      }

      if (TargetPolicy.writable(entry)) {
         // Rename and Copy open a prompt: the click suggests the command with the name still to be typed, so a
         // literal placeholder is never executed.
         if (full || source instanceof ConsoleCommandSource) {
            controls.add(promptControl(source, "[" + tr(source, "chat.button.rename") + "]", ROOT + " rename " + kind + " " + entry.name(), tr(source, "chat.editor.row.renameHover")));
         }

         controls.add(promptControl(source, "[" + tr(source, "chat.button.copy") + "]", ROOT + " copy " + kind + " " + entry.name(), tr(source, "chat.editor.row.copyHover")));
         controls.add(
            control(source,
               "[" + tr(source, entry.enabled() ? "chat.button.off" : "chat.button.on") + "]",
               ROOT + " " + (entry.enabled() ? "disable" : "enable") + " " + kind + " " + entry.name(),
               tr(source, entry.enabled() ? "chat.editor.row.disableHover" : "chat.editor.row.enableHover")
            )
         );
         controls.add(control(source, "[" + tr(source, "chat.button.delete") + "]", ROOT + " delete " + kind + " " + entry.name(), tr(source, "chat.editor.row.deleteHover")).color(NamedTextColor.RED));
      } else {
         // A source the central policy does not write directly: copying it into an editor file is the way to change it.
         controls.add(promptControl(source, "[" + tr(source, "chat.button.copy") + "]", ROOT + " copy " + kind + " " + entry.name(), tr(source, "chat.editor.row.copyToEditorHover")));
      }

      Component line = Component.empty();
      String gap = source instanceof ConsoleCommandSource ? "  " : " ";
      for (int i = 0; i < controls.size(); i++) {
         line = line.append(controls.get(i));
         if (i + 1 < controls.size()) {
            line = line.append(Component.text(gap));
         }
      }

      return line;
   }

   /**
    * A player's controls. The list row stays short: [Edit] and the ON/OFF switch. The detail screen adds Rename, Copy
    * and Delete, so the destructive buttons are not repeated on every row.
    */
   private Component playerControls(CommandSource source, DefinitionEntry entry, String edit, boolean full) {
      String kind = singular(entry.kind());
      List<Component> controls = new ArrayList<>();
      controls.add(control(source, "[" + tr(source, "chat.button.edit") + "]", edit, tr(source, "chat.editor.row.editHover")));
      boolean writable = TargetPolicy.writable(entry);
      if (full) {
         controls.add(this.flowButton(source, entry));
         if (writable) {
            controls.add(promptControl(source, "[" + tr(source, "chat.button.rename") + "]", ROOT + " rename " + kind + " " + entry.name(), tr(source, "chat.editor.row.renameHover")));
         }

         controls.add(promptControl(source, "[" + tr(source, "chat.button.copy") + "]", ROOT + " copy " + kind + " " + entry.name(), tr(source, writable ? "chat.editor.row.copyHover" : "chat.editor.row.copyToEditorHover")));
      }

      NamedTextColor stateColour = entry.enabled() ? NamedTextColor.GREEN : NamedTextColor.RED;
      String stateLabel = "[" + tr(source, entry.enabled() ? "chat.button.stateOn" : "chat.button.stateOff") + "]";
      if (writable) {
         controls.add(
            control(source, stateLabel,
               ROOT + " " + (entry.enabled() ? "disable" : "enable") + " " + kind + " " + entry.name(),
               tr(source, entry.enabled() ? "chat.editor.row.toggleOnHover" : "chat.editor.row.toggleOffHover")
            ).color(stateColour)
         );
      } else {
         // Not switchable from here (see TargetPolicy): show the state without offering a click.
         controls.add(Component.text(stateLabel, stateColour).hoverEvent(HoverEvent.showText(Component.text(tr(source, "chat.editor.row.fixedState"), NamedTextColor.GRAY))));
      }

      if (full && writable) {
         controls.add(control(source, "[" + tr(source, "chat.button.delete") + "]", ROOT + " delete " + kind + " " + entry.name(), tr(source, "chat.editor.row.deleteHover")).color(NamedTextColor.RED));
      }

      Component line = Component.empty();
      for (int i = 0; i < controls.size(); i++) {
         line = line.append(controls.get(i));
         if (i + 1 < controls.size()) {
            line = line.append(Component.text(" "));
         }
      }

      return line;
   }

   private Component flowButton(CommandSource source, DefinitionEntry entry) {
      return control(source, "[" + tr(source, "chat.button.flow") + "]", ROOT + " flow " + singular(entry.kind()) + " " + entry.name(), tr(source, "chat.editor.flowmap.buttonHover"));
   }

   private int show(CommandSource source, DraftTarget.Kind kind, String name) {
      EditorBrowser.View view = this.browser.detail(actor(source), kind, name);
      if (!(view instanceof EditorBrowser.Detail detail)) {
         return this.failure(source, view);
      }

      DefinitionEntry entry = detail.entry();
      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(entry.name(), NamedTextColor.GOLD))
            .append(Component.text(" (" + kindWord(source, kind) + ", " + entry.origin() + ", " + stateWord(source, entry.enabled()) + ")", NamedTextColor.GRAY))
      );
      source.sendMessage(Component.text("  " + tr(source, "chat.editor.show.file", "file", entry.file()), NamedTextColor.DARK_GRAY));
      for (EditorBrowser.Field field : detail.fields()) {
         source.sendMessage(Component.text("  " + field.key() + ": ", NamedTextColor.AQUA).append(Component.text(field.value(), NamedTextColor.WHITE)));
      }

      for (EditorBrowser.Field field : detail.extraFields()) {
         source.sendMessage(
            Component.text("  " + field.key() + ": ", NamedTextColor.DARK_GRAY)
               .append(Component.text(field.value(), NamedTextColor.GRAY))
               .append(Component.text(" (" + tr(source, "chat.editor.extraKept") + ")", NamedTextColor.DARK_GRAY))
         );
      }

      if (!detail.canEditHere()) {
         source.sendMessage(
            Component.text("  " + tr(source, "chat.editor.readOnlyDefinition"), NamedTextColor.YELLOW)
         );
      }

      source.sendMessage(Component.text("  ").append(this.entryActions(source, entry, EditorPermission.canEdit(actor(source)), true)));
      source.sendMessage(
         Component.text("  " + tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY).append(control(source, "[" + kindTitle(source, kind) + "]", ROOT + " " + pluralPath(kind), tr(source, "chat.editor.backHover")))
      );
      return 1;
   }

   private int create(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.operate(source, actor, () -> this.browser.create(actor, kind, name), tr(source, "chat.editor.op.create", "kind", kindWord(source, kind), "name", name));
   }

   private int copy(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String from, String to) {
      return this.operate(source, actor, () -> this.browser.copy(actor, kind, from, to), tr(source, "chat.editor.op.copy", "from", from, "to", to));
   }

   private int rename(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String from, String to) {
      return this.operate(source, actor, () -> this.browser.rename(actor, kind, from, to), tr(source, "chat.editor.op.rename", "from", from, "to", to), true);
   }

   private int setEnabled(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name, boolean enabled) {
      String action = tr(source, enabled ? "chat.editor.op.enable" : "chat.editor.op.disable", "kind", kindWord(source, kind), "name", name);
      EditorService.ImmediateToggleResult result;
      try {
         result = this.browser.setEnabledImmediately(actor, kind, name, enabled);
      } catch (EditorService.EditorPermissionException e) {
         return this.error(source, Messages.render(source, e));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.error(source, Messages.render(source, e));
      }

      ManagedFileWriter.Outcome outcome = result.outcome();
      if (!outcome.saved()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            tr(source, "chat.editor.op.failed", "action", action, "reason", outcome.error() == null ? tr(source, "chat.editor.op.notApplied") : Messages.render(source, outcome.errorText())),
            NamedTextColor.RED
         )));
         if (outcome.problems() != null && outcome.problems().hasErrors()) {
            this.sendFeedback(source, EditorFeedback.from(outcome.problems()));
         }
         return 1;
      }

      String message = result.changed()
         ? tr(source, enabled ? "chat.editor.toggle.enabled" : "chat.editor.toggle.disabled", "kind", kindWord(source, kind), "name", name)
         : tr(source, enabled ? "chat.editor.toggle.alreadyEnabled" : "chat.editor.toggle.alreadyDisabled", "kind", kindWord(source, kind), "name", name);
      if (outcome.backup() != null) message += " " + tr(source, "chat.editor.backup", "backup", outcome.backup());
      source.sendMessage(Usefuls.PREFIX.append(Component.text(message, NamedTextColor.GREEN)));
      if (outcome.warning() != null && !outcome.warning().isBlank()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, outcome.warningText()), NamedTextColor.YELLOW)));
      }
      return 1;
   }

   private int delete(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.operate(source, actor, () -> this.browser.delete(actor, kind, name), tr(source, "chat.editor.op.delete", "kind", kindWord(source, kind), "name", name), true);
   }

   private interface OperationSupplier {
      EditorBrowser.Operation get();
   }

   private int operate(CommandSource source, EditorActor actor, OperationSupplier supplier, String action) {
      return this.operate(source, actor, supplier, action, false);
   }

   private int operate(CommandSource source, EditorActor actor, OperationSupplier supplier, String action, boolean destructive) {
      EditorBrowser.Operation operation;
      try {
         operation = supplier.get();
      } catch (EditorService.EditorPermissionException e) {
         return this.error(source, Messages.render(source, e));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.error(source, Messages.render(source, e));
      }

      if (!operation.validation().ok()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.op.invalid", "action", action), NamedTextColor.RED)));
         this.sendFeedback(source, operation.validation().feedback());
         if (!(source instanceof ConsoleCommandSource)) {
            // Nothing is pending, so there is no token: offer the way back to the open draft instead of a typed hint.
            source.sendMessage(
               Component.text("  ")
                  .append(this.keepEditingButton(source, operation.session()))
                  .append(Component.text(" "))
                  .append(control(source, "[" + tr(source, "chat.editor.menu.drafts") + "]", ROOT + " drafts", tr(source, "chat.editor.menu.draftsHover")))
            );
            return 1;
         }

         source.sendMessage(
            Component.text(tr(source, "chat.editor.op.invalidHint", "drafts", this.commandRoot(source) + " drafts", "show", this.commandRoot(source) + " show"), NamedTextColor.GRAY)
         );
         return 1;
      }

      DraftSession session = operation.session();
      DraftSession.Confirmation confirmation = session.newConfirmation();
      boolean needsSecond = EditorBrowser.needsSecondConfirmation(session, destructive);
      OperationRegistry.Pending waiting = this.operations.begin(actor.id(), session, confirmation, action, needsSecond);
      this.debug("editor operation queued: action=" + action + ", secondConfirmation=" + needsSecond);
      String token = waiting.token().value();
      if (!(source instanceof ConsoleCommandSource)) {
         this.reviewScreen(source, session, action, token, needsSecond ? 1 : 0, operation.validation());
         return 1;
      }

      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(tr(source, "chat.editor.op.ready", "action", action), NamedTextColor.GREEN))
            .append(Component.text(" " + tr(source, "chat.editor.op.writesOnly", "file", session.target().sourceName()), NamedTextColor.GRAY))
      );
      if (operation.validation().warnings() > 0) {
         this.sendFeedback(source, operation.validation().feedback());
      }

      // Always offer the two read-only views before confirming.
      this.sendDiff(source, session);
      this.sendFlow(source, session);

      if (needsSecond) {
         source.sendMessage(
            Component.text("  " + tr(source, "chat.editor.op.secondConfirmation"), NamedTextColor.YELLOW)
         );
         source.sendMessage(
            Component.text("  " + tr(source, "chat.editor.op.confirmStep1") + " ", NamedTextColor.WHITE)
               .append(control(source, "[" + tr(source, "chat.button.review") + "]", ROOT + " confirm " + token, tr(source, "chat.editor.op.reviewHover")))
               .append(Component.text("  ", NamedTextColor.WHITE))
               .append(control(source, "[" + tr(source, "chat.button.cancel") + "]", ROOT + " cancel " + token, tr(source, "chat.editor.op.cancelHover")))
         );
         return 1;
      }

      source.sendMessage(
         Component.text("  " + tr(source, "chat.editor.op.confirm") + " ", NamedTextColor.WHITE)
            .append(control(source, "[" + tr(source, "chat.button.confirm") + "]", ROOT + " confirm " + token, tr(source, "chat.editor.op.confirmHover")))
            .append(Component.text("  ", NamedTextColor.WHITE))
            .append(control(source, "[" + tr(source, "chat.button.cancel") + "]", ROOT + " cancel " + token, tr(source, "chat.editor.op.cancelHover")))
      );
      return 1;
   }

   // ---- M8c/M13F/M14: the action, step and subcommand command tree and its chat UI --------------------

   private void debug(String message) {
      VelocityConduit plugin = VelocityConduit.instance;
      if (plugin != null) {
         plugin.debug(message);
      }
   }

   private RequiredArgumentBuilder<CommandSource, String> kindArg() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("kind", StringArgumentType.word()).suggests(this.kindSuggestions());
   }

   private RequiredArgumentBuilder<CommandSource, String> nameArg() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word());
   }

   /** A button that fills the chat box with exactly {@code command} (no trailing space), for a key the admin completes. */
   private static Component suggestButton(String label, String command, String hover) {
      return buttonFace(label)
         .clickEvent(ClickEvent.suggestCommand(command))
         .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
   }

   /** The M8c command tree plus the M13F/M14 action, step and subcommand chat UI, carved out together: the tree's
    *  own leaves (action, step, subcommand and friends) call straight into these handlers. */
   private final class ActionStepRoutes {
      private LiteralArgumentBuilder<CommandSource> form() {
         return LiteralArgumentBuilder.<CommandSource>literal("form")
            .then(
               EditorCommand.this.kindArg()
                  .then(
                     EditorCommand.this.nameArg()
                        .executes(context -> {
                           DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                           return kind == null ? 1 : this.form(context.getSource(), kind, StringArgumentType.getString(context, "name"));
                        })
                  )
            );
      }

      /**
       * {@code change <kind> <name> [type] key=value ...}: several fields (and optionally the type) in ONE draft revision.
       * {@code set} stays the single-field form; the web command form saves its fields the same way.
       */
      private LiteralArgumentBuilder<CommandSource> change() {
         return LiteralArgumentBuilder.<CommandSource>literal("change")
            .then(
               EditorCommand.this.kindArg()
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("changes", StringArgumentType.greedyString())
                              .executes(this::changeFields)
                        )
                  )
            );
      }

      private int changeFields(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
         if (kind == null) {
            return 1;
         }

         ActionFields.Parsed parsed;
         try {
            parsed = ActionFields.parseEdit(StringArgumentType.getString(context, "changes"));
         } catch (EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(context.getSource(), Messages.render(context.getSource(), e));
         }

         String name = StringArgumentType.getString(context, "name");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.applyCommandForm(actor, kind, name, parsed.type(), coerceAll(parsed.fields())),
            tr(context.getSource(), "chat.editor.op.changeFields", "count", parsed.fields().size(), "name", name)
         );
      }

      /** The chat typing rules for single-field {@code set}, applied to every value of a multi-field change. */
      private static Map<String, Object> coerceAll(Map<String, Object> fields) {
         Map<String, Object> out = new LinkedHashMap<>();
         for (Map.Entry<String, Object> entry : fields.entrySet()) {
            Object value = entry.getValue();
            out.put(entry.getKey(), value instanceof String text ? coerce(entry.getKey(), text) : value);
         }

         return out;
      }

      private LiteralArgumentBuilder<CommandSource> field() {
         return LiteralArgumentBuilder.<CommandSource>literal("set")
            .then(
               EditorCommand.this.kindArg()
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word())
                              .then(
                                 RequiredArgumentBuilder.<CommandSource, String>argument("value", StringArgumentType.greedyString())
                                    .executes(context -> this.fieldEdit(context, false))
                              )
                        )
                  )
            );
      }

      private LiteralArgumentBuilder<CommandSource> unset() {
         return LiteralArgumentBuilder.<CommandSource>literal("unset")
            .then(
               EditorCommand.this.kindArg()
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word())
                              .executes(context -> this.fieldEdit(context, true))
                        )
                  )
            );
      }

      private int fieldEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context, boolean clear) {
         DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
         if (kind == null) {
            return 1;
         }

         return this.setField(
            context.getSource(),
            EditorCommand.this.actor(context.getSource()),
            kind,
            StringArgumentType.getString(context, "name"),
            StringArgumentType.getString(context, "field"),
            clear ? null : StringArgumentType.getString(context, "value"),
            clear
         );
      }

      private LiteralArgumentBuilder<CommandSource> actions() {
         return LiteralArgumentBuilder.<CommandSource>literal("actions")
            .then(
               EditorCommand.this.kindArg()
                  .then(
                     EditorCommand.this.nameArg()
                        .executes(context -> {
                           String rawKind = StringArgumentType.getString(context, "kind");
                           DraftTarget.Kind kind = parseKind(context.getSource(), kindPart(rawKind));
                           return kind == null ? 1 : this.actions(context.getSource(), kind, StringArgumentType.getString(context, "name"), slotPart(rawKind));
                        })
                  )
            );
      }

      private LiteralArgumentBuilder<CommandSource> action() {
         return LiteralArgumentBuilder.<CommandSource>literal("action")
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("show")
                  .then(EditorCommand.this.kindArg().then(EditorCommand.this.nameArg().then(this.indexArg(this::actionShow))))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("add")
                  .then(
                     EditorCommand.this.kindArg()
                        .then(
                           EditorCommand.this.nameArg()
                              .then(
                                 RequiredArgumentBuilder.<CommandSource, String>argument("type", StringArgumentType.word())
                                    .executes(context -> this.actionAdd(context, ""))
                                    .then(
                                       RequiredArgumentBuilder.<CommandSource, String>argument("fields", StringArgumentType.greedyString())
                                          .executes(context -> this.actionAdd(context, StringArgumentType.getString(context, "fields")))
                                    )
                              )
                        )
                  )
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("edit")
                  .then(
                     EditorCommand.this.kindArg()
                        .then(
                           EditorCommand.this.nameArg()
                              .then(
                                 RequiredArgumentBuilder.<CommandSource, Integer>argument("index", IntegerArgumentType.integer(0))
                                    .then(
                                       RequiredArgumentBuilder.<CommandSource, String>argument("changes", StringArgumentType.greedyString())
                                          .executes(this::actionEdit)
                                    )
                              )
                        )
                  )
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("delete")
                  .then(EditorCommand.this.kindArg().then(EditorCommand.this.nameArg().then(this.indexArg(this::actionDelete))))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("copy")
                  .then(EditorCommand.this.kindArg().then(EditorCommand.this.nameArg().then(this.indexArg(this::actionCopy))))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("move")
                  .then(
                     EditorCommand.this.kindArg()
                        .then(
                           EditorCommand.this.nameArg()
                              .then(
                                 this.indexArg(null)
                                    .then(LiteralArgumentBuilder.<CommandSource>literal("up").executes(context -> this.actionMove(context, -1)))
                                    .then(LiteralArgumentBuilder.<CommandSource>literal("down").executes(context -> this.actionMove(context, 1)))
                              )
                        )
                  )
            );
      }

      // ---- M13F F4.2 / F4.3: console_command steps and one-level subcommands -----------------------------

      private LiteralArgumentBuilder<CommandSource> steps() {
         return LiteralArgumentBuilder.<CommandSource>literal("steps")
            .then(EditorCommand.this.nameArg().executes(context -> this.steps(context.getSource(), StringArgumentType.getString(context, "name"))));
      }

      private LiteralArgumentBuilder<CommandSource> step() {
         return LiteralArgumentBuilder.<CommandSource>literal("step")
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("show")
                  .then(EditorCommand.this.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word()).executes(this::stepShow)))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("add")
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("fields", StringArgumentType.greedyString())
                              .executes(this::stepAdd)
                        )
                  )
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("edit")
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word())
                              .then(
                                 RequiredArgumentBuilder.<CommandSource, String>argument("changes", StringArgumentType.greedyString())
                                    .executes(this::stepEdit)
                              )
                        )
                  )
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("delete")
                  .then(EditorCommand.this.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word()).executes(this::stepDelete)))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("copy")
                  .then(EditorCommand.this.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word()).executes(this::stepCopy)))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("move")
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word())
                              .then(LiteralArgumentBuilder.<CommandSource>literal("up").executes(context -> this.stepMove(context, -1)))
                              .then(LiteralArgumentBuilder.<CommandSource>literal("down").executes(context -> this.stepMove(context, 1)))
                        )
                  )
            );
      }

      private int steps(CommandSource source, String name) {
         EditorBrowser.View view = EditorCommand.this.browser.stepList(EditorCommand.this.actor(source), DraftTarget.Kind.COMMAND, name);
         if (!(view instanceof EditorBrowser.StepList list)) {
            return EditorCommand.this.failure(source, view);
         }

         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.steps.heading", "name", list.entry().name(), "count", list.steps().size()), NamedTextColor.GOLD))
         );
         if (!(source instanceof ConsoleCommandSource)) {
            return this.stepScreen(source, list);
         }

         for (EditorBrowser.StepRow row : list.steps()) {
            String keeps = row.foreignFields().isEmpty() ? "" : " (" + tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())) + ")";
            source.sendMessage(
               Component.text("  [" + row.key() + "] ", NamedTextColor.AQUA)
                  .append(Component.text(row.fields().getOrDefault("executes-on", "?") + " / " + row.fields().getOrDefault("runs-on", "?") + ": " + row.fields().getOrDefault("command", ""), NamedTextColor.WHITE))
                  .append(Component.text(keeps, NamedTextColor.DARK_GRAY))
            );
         }

         if (list.canEditHere()) {
            String root = EditorCommand.this.commandRoot(source);
            source.sendMessage(Component.text("  " + root + " step add " + list.entry().name() + " executes-on=console runs-on=velocity command=\"say hi\"", NamedTextColor.DARK_GRAY));
            source.sendMessage(Component.text("  " + root + " step edit|delete|copy|move " + list.entry().name() + " <key> ...  (" + tr(source, "chat.editor.steps.keysHint") + ")", NamedTextColor.DARK_GRAY));
         } else {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         }

         return 1;
      }

      // ---- M14: steps and subcommands as buttons ----------------------------------------------------------

      /** Edit, move-up and move-down buttons for one row of a list the admin can change. */
      private Component rowButtons(CommandSource source, String showCommand, String moveBase, boolean canEdit, boolean first, boolean last) {
         Component line = Component.text(" ")
            .append(control(source, "[" + tr(source, "chat.button.edit") + "]", showCommand, tr(source, "chat.editor.items.editHover")));
         if (canEdit && !first) {
            line = line.append(Component.text(" ")).append(control(source, "[\u2191]", moveBase + " up", tr(source, "chat.editor.items.upHover")));
         }

         if (canEdit && !last) {
            line = line.append(Component.text(" ")).append(control(source, "[\u2193]", moveBase + " down", tr(source, "chat.editor.items.downHover")));
         }

         return line;
      }

      /** Copy, Delete and move buttons for one entry's own screen. */
      private Component itemButtons(CommandSource source, String copyCommand, String deleteCommand, String moveBase, boolean first, boolean last) {
         Component line = Component.text("  ");
         if (copyCommand != null) {
            line = line.append(control(source, "[" + tr(source, "chat.button.copy") + "]", copyCommand, tr(source, "chat.editor.items.copyHover"))).append(Component.text(" "));
         }

         line = line.append(control(source, "[" + tr(source, "chat.button.delete") + "]", deleteCommand, tr(source, "chat.editor.items.deleteHover")).color(NamedTextColor.RED));
         if (!first) {
            line = line.append(Component.text(" ")).append(control(source, "[\u2191]", moveBase + " up", tr(source, "chat.editor.items.upHover")));
         }

         if (!last) {
            line = line.append(Component.text(" ")).append(control(source, "[\u2193]", moveBase + " down", tr(source, "chat.editor.items.downHover")));
         }

         return line;
      }

      private int stepScreen(CommandSource source, EditorBrowser.StepList list) {
         String name = list.entry().name();
         String base = ROOT + " step ";
         List<EditorBrowser.StepRow> rows = list.steps();
         if (rows.isEmpty()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.flowmap.noAction"), NamedTextColor.GRAY));
         }

         for (int i = 0; i < rows.size(); i++) {
            EditorBrowser.StepRow row = rows.get(i);
            String command = row.fields().getOrDefault("command", "");
            Component text = Component.text(flowCut(command.isBlank() ? "-" : command, false), NamedTextColor.WHITE)
               .hoverEvent(HoverEvent.showText(Component.text(
                  tr(source, "chat.editor.steps.rowHover", "executes", row.fields().getOrDefault("executes-on", "?"), "runs", row.fields().getOrDefault("runs-on", "?")), NamedTextColor.GRAY
               )));
            source.sendMessage(
               Component.text("  " + row.key() + "  ", NamedTextColor.DARK_GRAY).append(text)
                  .append(this.rowButtons(source, base + "show " + name + " " + row.key(), base + "move " + name + " " + row.key(), list.canEditHere(), i == 0, i == rows.size() - 1))
            );
         }

         if (list.canEditHere()) {
            source.sendMessage(
               Component.text("  ").append(
                  suggestButton("[" + tr(source, "chat.button.addStep") + "]", base + "add " + name + " executes-on=console runs-on=velocity command=", tr(source, "chat.editor.steps.addHover"))
               )
            );
         } else {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         }

         source.sendMessage(this.backToDefinition(source, DraftTarget.Kind.COMMAND, name));
         return 1;
      }

      /** {@code step show <name> <key>}: one step as key: value lines with its own buttons. */
      private int stepShow(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         CommandSource source = context.getSource();
         String name = StringArgumentType.getString(context, "name");
         String key = StringArgumentType.getString(context, "key");
         EditorBrowser.View view = EditorCommand.this.browser.stepList(EditorCommand.this.actor(source), DraftTarget.Kind.COMMAND, name);
         if (!(view instanceof EditorBrowser.StepList list)) {
            return EditorCommand.this.failure(source, view);
         }

         int position = -1;
         for (int i = 0; i < list.steps().size(); i++) {
            if (list.steps().get(i).key().equals(key)) {
               position = i;
            }
         }

         if (position < 0) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.steps.noSuch", "name", name, "key", key));
         }

         EditorBrowser.StepRow row = list.steps().get(position);
         String base = ROOT + " step ";
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.steps.itemHeading", "key", key, "name", name), NamedTextColor.GOLD)));
         for (String field : List.of("executes-on", "runs-on", "command")) {
            source.sendMessage(this.actionField(source, field, row.fields().getOrDefault(field, ""), tr(source, switch (field) {
               case "executes-on" -> "chat.editor.steps.fieldHelp.executesOn";
               case "runs-on" -> "chat.editor.steps.fieldHelp.runsOn";
               default -> "chat.editor.steps.fieldHelp.command";
            }), base + "edit " + name + " " + key + " " + field + "=", false, list.canEditHere()));
         }

         for (String foreign : row.foreignFields()) {
            source.sendMessage(Component.text("  " + foreign + " (" + tr(source, "chat.editor.extraKept") + ")", NamedTextColor.DARK_GRAY));
         }

         if (!list.canEditHere()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         } else if (source instanceof ConsoleCommandSource) {
            source.sendMessage(Component.text("  " + EditorCommand.this.commandRoot(source) + " step edit|copy|delete|move " + name + " " + key + " ...", NamedTextColor.DARK_GRAY));
         } else {
            source.sendMessage(this.itemButtons(source, base + "copy " + name + " " + key, base + "delete " + name + " " + key, base + "move " + name + " " + key, position == 0, position == list.steps().size() - 1));
         }

         source.sendMessage(
            Component.text("  " + tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
               .append(control(source, "[" + tr(source, "chat.button.list") + "]", ROOT + " steps " + name, tr(source, "chat.editor.actions.backListHover")))
         );
         return 1;
      }

      private int subScreen(CommandSource source, EditorBrowser.SubcommandList list) {
         String name = list.entry().name();
         String base = ROOT + " sub ";
         List<EditorBrowser.SubcommandRow> rows = list.children();
         if (rows.isEmpty()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.flowmap.noAction"), NamedTextColor.GRAY));
         }

         for (int i = 0; i < rows.size(); i++) {
            EditorBrowser.SubcommandRow row = rows.get(i);
            Component line = Component.text("  ", NamedTextColor.WHITE)
               .append(Component.text(row.name(), NamedTextColor.GOLD))
               .append(Component.text(" " + (row.type().isBlank() ? "(" + tr(source, "chat.editor.noType") + ")" : row.type()), NamedTextColor.GRAY))
               .append(this.rowButtons(source, base + "show " + name + " " + row.name(), base + "move " + name + " " + row.name(), list.canEditHere(), i == 0, i == rows.size() - 1));
            source.sendMessage(line);
         }

         if (list.canEditHere()) {
            source.sendMessage(
               Component.text("  ").append(
                  suggestButton("[" + tr(source, "chat.button.addSub") + "]", base + "add " + name + " ", tr(source, "chat.editor.subs.addHover", "name", name, "types", String.join(", ", list.types())))
               )
            );
         } else {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         }

         source.sendMessage(this.backToDefinition(source, DraftTarget.Kind.COMMAND, name));
         return 1;
      }

      /** {@code sub show <name> <child>}: one subcommand, its fields as key: value lines and its own buttons. */
      private int subShow(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         CommandSource source = context.getSource();
         String name = StringArgumentType.getString(context, "name");
         String child = StringArgumentType.getString(context, "child");
         EditorBrowser.View view = EditorCommand.this.browser.subcommandList(EditorCommand.this.actor(source), DraftTarget.Kind.COMMAND, name);
         if (!(view instanceof EditorBrowser.SubcommandList list)) {
            return EditorCommand.this.failure(source, view);
         }

         int position = -1;
         for (int i = 0; i < list.children().size(); i++) {
            if (list.children().get(i).name().equals(child)) {
               position = i;
            }
         }

         if (position < 0) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.subs.noSuch", "name", name, "child", child));
         }

         EditorBrowser.SubcommandRow row = list.children().get(position);
         String base = ROOT + " sub ";
         String editPrefix = base + "edit " + name + " " + child + " ";
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.subs.itemHeading", "child", child, "name", name), NamedTextColor.GOLD)));
         source.sendMessage(this.actionField(source, "type", row.type(), tr(source, "chat.editor.actions.typeHover"), editPrefix, true, list.canEditHere()));
         for (var field : row.fields().entrySet()) {
            source.sendMessage(this.actionField(source, field.getKey(), field.getValue(), tr(source, "chat.editor.subs.fieldHelp"), editPrefix + field.getKey() + "=", false, list.canEditHere()));
         }

         if (!row.inactive().isEmpty()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.subs.inactive", "fields", String.join(", ", row.inactive())), NamedTextColor.DARK_GRAY));
         }

         if (!row.foreignFields().isEmpty()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())), NamedTextColor.DARK_GRAY));
         }

         if (!list.canEditHere()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         } else if (source instanceof ConsoleCommandSource) {
            source.sendMessage(Component.text("  " + EditorCommand.this.commandRoot(source) + " sub edit|rename|delete|move " + name + " " + child + " ...", NamedTextColor.DARK_GRAY));
         } else {
            Component buttons = Component.text("  ")
               .append(promptButton("[" + tr(source, "chat.button.rename") + "]", base + "rename " + name + " " + child, tr(source, "chat.editor.row.renameHover")))
               .append(Component.text(" "))
               .append(promptButton("[" + tr(source, "chat.button.setField") + "]", editPrefix.trim(), tr(source, "chat.editor.subs.setFieldHover")));
            source.sendMessage(buttons);
            source.sendMessage(this.itemButtons(source, null, base + "delete " + name + " " + child, base + "move " + name + " " + child, position == 0, position == list.children().size() - 1));
         }

         source.sendMessage(
            Component.text("  " + tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
               .append(control(source, "[" + tr(source, "chat.button.list") + "]", ROOT + " subcommands " + name, tr(source, "chat.editor.actions.backListHover")))
         );
         return 1;
      }

      private int stepAdd(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         Map<String, Object> fields;
         try {
            fields = ActionFields.parse(StringArgumentType.getString(context, "fields"));
         } catch (EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(context.getSource(), Messages.render(context.getSource(), e));
         }

         String name = StringArgumentType.getString(context, "name");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(context.getSource(), actor, () -> EditorCommand.this.browser.addStep(actor, DraftTarget.Kind.COMMAND, name, fields), tr(context.getSource(), "chat.editor.op.addStep", "name", name));
      }

      private int stepEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         Map<String, Object> fields;
         try {
            fields = ActionFields.parse(StringArgumentType.getString(context, "changes"));
         } catch (EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(context.getSource(), Messages.render(context.getSource(), e));
         }

         String name = StringArgumentType.getString(context, "name");
         String key = StringArgumentType.getString(context, "key");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.editStep(actor, DraftTarget.Kind.COMMAND, name, key, fields), tr(context.getSource(), "chat.editor.op.editStep", "key", key, "name", name)
         );
      }

      private int stepDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         String name = StringArgumentType.getString(context, "name");
         String key = StringArgumentType.getString(context, "key");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.deleteStep(actor, DraftTarget.Kind.COMMAND, name, key), tr(context.getSource(), "chat.editor.op.deleteStep", "key", key, "name", name), true
         );
      }

      private int stepCopy(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         String name = StringArgumentType.getString(context, "name");
         String key = StringArgumentType.getString(context, "key");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.copyStep(actor, DraftTarget.Kind.COMMAND, name, key), tr(context.getSource(), "chat.editor.op.copyStep", "key", key, "name", name)
         );
      }

      private int stepMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
         String name = StringArgumentType.getString(context, "name");
         String key = StringArgumentType.getString(context, "key");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.moveStep(actor, DraftTarget.Kind.COMMAND, name, key, delta),
            tr(context.getSource(), delta < 0 ? "chat.editor.op.moveStepUp" : "chat.editor.op.moveStepDown", "key", key, "name", name)
         );
      }

      private LiteralArgumentBuilder<CommandSource> subcommands() {
         return LiteralArgumentBuilder.<CommandSource>literal("subcommands")
            .then(EditorCommand.this.nameArg().executes(context -> this.subcommands(context.getSource(), StringArgumentType.getString(context, "name"))));
      }

      private LiteralArgumentBuilder<CommandSource> subcommand() {
         return LiteralArgumentBuilder.<CommandSource>literal("sub")
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("show")
                  .then(EditorCommand.this.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word()).executes(this::subShow)))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("add")
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word())
                              .then(
                                 RequiredArgumentBuilder.<CommandSource, String>argument("type", StringArgumentType.word())
                                    .then(
                                       RequiredArgumentBuilder.<CommandSource, String>argument("fields", StringArgumentType.greedyString())
                                          .executes(this::subAdd)
                                    )
                              )
                        )
                  )
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("edit")
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word())
                              .then(
                                 RequiredArgumentBuilder.<CommandSource, String>argument("changes", StringArgumentType.greedyString())
                                    .executes(this::subEdit)
                              )
                        )
                  )
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("delete")
                  .then(EditorCommand.this.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word()).executes(this::subDelete)))
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("rename")
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word())
                              .then(RequiredArgumentBuilder.<CommandSource, String>argument("to", StringArgumentType.word()).executes(this::subRename))
                        )
                  )
            )
            .then(
               LiteralArgumentBuilder.<CommandSource>literal("move")
                  .then(
                     EditorCommand.this.nameArg()
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word())
                              .then(LiteralArgumentBuilder.<CommandSource>literal("up").executes(context -> this.subMove(context, -1)))
                              .then(LiteralArgumentBuilder.<CommandSource>literal("down").executes(context -> this.subMove(context, 1)))
                        )
                  )
            );
      }

      private int subcommands(CommandSource source, String name) {
         EditorBrowser.View view = EditorCommand.this.browser.subcommandList(EditorCommand.this.actor(source), DraftTarget.Kind.COMMAND, name);
         if (!(view instanceof EditorBrowser.SubcommandList list)) {
            return EditorCommand.this.failure(source, view);
         }

         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.subs.heading", "name", list.entry().name(), "count", list.children().size()), NamedTextColor.GOLD))
         );
         if (list.malformed()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.subs.notMapping"), NamedTextColor.YELLOW));
            return 1;
         }

         if (!(source instanceof ConsoleCommandSource)) {
            return this.subScreen(source, list);
         }

         for (EditorBrowser.SubcommandRow row : list.children()) {
            source.sendMessage(
               Component.text("  [" + row.name() + "] " + (row.type().isBlank() ? "(" + tr(source, "chat.editor.noType") + ")" : row.type()) + ": ", NamedTextColor.AQUA)
                  .append(Component.text(row.fields().getOrDefault("command", ""), NamedTextColor.WHITE))
            );
            if (!row.inactive().isEmpty()) {
               source.sendMessage(Component.text("      " + tr(source, "chat.editor.subs.inactive", "fields", String.join(", ", row.inactive())), NamedTextColor.DARK_GRAY));
            }

            if (!row.foreignFields().isEmpty()) {
               source.sendMessage(Component.text("      " + tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())), NamedTextColor.DARK_GRAY));
            }
         }

         if (list.canEditHere()) {
            String root = EditorCommand.this.commandRoot(source);
            source.sendMessage(Component.text("  " + root + " sub add " + list.entry().name() + " <child> <type> command=\"/" + list.entry().name() + " <child>\" [key=value ...]", NamedTextColor.DARK_GRAY));
            source.sendMessage(Component.text("  " + root + " sub edit|rename|delete|move " + list.entry().name() + " <child> ...  (" + tr(source, "chat.editor.subs.noAliases") + ")", NamedTextColor.DARK_GRAY));
         } else {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         }

         return 1;
      }

      private int subAdd(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         Map<String, Object> fields;
         try {
            fields = ActionFields.parse(StringArgumentType.getString(context, "fields"));
         } catch (EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(context.getSource(), Messages.render(context.getSource(), e));
         }

         String name = StringArgumentType.getString(context, "name");
         String child = StringArgumentType.getString(context, "child");
         String type = StringArgumentType.getString(context, "type");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.addSubcommand(actor, DraftTarget.Kind.COMMAND, name, child, type, fields),
            tr(context.getSource(), "chat.editor.op.addSub", "child", child, "name", name)
         );
      }

      private int subEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         ActionFields.Parsed parsed;
         try {
            parsed = ActionFields.parseEdit(StringArgumentType.getString(context, "changes"));
         } catch (EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(context.getSource(), Messages.render(context.getSource(), e));
         }

         String name = StringArgumentType.getString(context, "name");
         String child = StringArgumentType.getString(context, "child");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.editSubcommand(actor, DraftTarget.Kind.COMMAND, name, child, parsed.type(), parsed.fields()),
            tr(context.getSource(), "chat.editor.op.editSub", "child", child, "name", name)
         );
      }

      private int subRename(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         String name = StringArgumentType.getString(context, "name");
         String child = StringArgumentType.getString(context, "child");
         String to = StringArgumentType.getString(context, "to");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.renameSubcommand(actor, DraftTarget.Kind.COMMAND, name, child, to),
            tr(context.getSource(), "chat.editor.op.renameSub", "child", child, "name", name, "to", to)
         );
      }

      private int subDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         String name = StringArgumentType.getString(context, "name");
         String child = StringArgumentType.getString(context, "child");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.deleteSubcommand(actor, DraftTarget.Kind.COMMAND, name, child),
            tr(context.getSource(), "chat.editor.op.deleteSub", "child", child, "name", name), true
         );
      }

      private int subMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
         String name = StringArgumentType.getString(context, "name");
         String child = StringArgumentType.getString(context, "child");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.moveSubcommand(actor, DraftTarget.Kind.COMMAND, name, child, delta),
            tr(context.getSource(), delta < 0 ? "chat.editor.op.moveSubUp" : "chat.editor.op.moveSubDown", "child", child, "name", name)
         );
      }

      private RequiredArgumentBuilder<CommandSource, Integer> indexArg(
         com.mojang.brigadier.Command<CommandSource> then
      ) {
         RequiredArgumentBuilder<CommandSource, Integer> index = RequiredArgumentBuilder.argument("index", IntegerArgumentType.integer(0));
         if (then != null) {
            index.executes(then);
         }

         return index;
      }

      private int form(CommandSource source, DraftTarget.Kind kind, String name) {
         EditorBrowser.View view = EditorCommand.this.browser.commandForm(EditorCommand.this.actor(source), kind, name);
         if (!(view instanceof EditorBrowser.CommandForm form)) {
            return EditorCommand.this.failure(source, view);
         }

         source.sendMessage(
            Usefuls.PREFIX.append(
               Component.text(
                  tr(source, "chat.editor.form.heading", "name", form.entry().name()) + (form.type().isBlank() ? " (" + tr(source, "chat.editor.form.noTypeYet") + ")" : " [" + form.type() + "]"), NamedTextColor.GOLD
               )
            )
         );
         boolean console = source instanceof ConsoleCommandSource;
         if (console) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.types", "types", String.join(", ", form.types())), NamedTextColor.GRAY));
         }

         for (EditorBrowser.FormField field : form.fields()) {
            String value = field.value().isBlank() ? "(" + tr(source, "chat.editor.unset") + ")" : field.value();
            if (!console) {
               // The help is the hover and the field name is the click target, so the screen stays key: value.
               String hover = Messages.text(source, field.help()) + (form.canEditHere() ? "\n" + tr(source, "chat.editor.form.fieldHover") : "");
               Component line = Component.text("  " + field.key() + (field.required() ? " *" : "") + ": ", NamedTextColor.AQUA)
                  .append(Component.text(value, field.value().isBlank() ? NamedTextColor.DARK_GRAY : NamedTextColor.WHITE))
                  .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
               if (form.canEditHere()) {
                  line = line.clickEvent(ClickEvent.suggestCommand(ROOT + " set command " + form.entry().name() + " " + field.key() + " "));
               }

               source.sendMessage(line);
               continue;
            }

            source.sendMessage(
               Component.text("  " + field.key() + (field.required() ? " *" : "") + ": ", NamedTextColor.AQUA)
                  .append(Component.text(value, NamedTextColor.WHITE))
                  .append(Component.text("  " + Messages.text(source, field.help()), NamedTextColor.DARK_GRAY))
            );
         }

         if (form.capabilities().contains("step_list") && console) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.form.steps", "command", EditorCommand.this.commandRoot(source) + " steps " + form.entry().name()), NamedTextColor.GRAY));
         }

         for (EditorBrowser.Field field : form.extraFields()) {
            source.sendMessage(
               Component.text("  " + field.key() + ": ", NamedTextColor.DARK_GRAY)
                  .append(Component.text(field.value(), NamedTextColor.GRAY))
                  .append(Component.text(" (" + tr(source, "chat.editor.extraKept") + ")", NamedTextColor.DARK_GRAY))
            );
         }

         if (!form.parameters().isEmpty()) {
            String shown = form.parameters().stream()
               .map(parameter -> parameter.name() + ":" + parameter.type() + (parameter.optional() ? "?" : ""))
               .collect(java.util.stream.Collectors.joining(", "));
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.form.parameters", "parameters", shown), NamedTextColor.GRAY));
         }

         for (EditorBrowser.Field field : form.inactiveFields()) {
            source.sendMessage(
               Component.text("  " + field.key() + ": ", NamedTextColor.DARK_GRAY)
                  .append(Component.text(field.value(), NamedTextColor.GRAY))
                  .append(Component.text(" (" + tr(source, "chat.editor.form.inactive", "command", "unset command " + form.entry().name() + " " + field.key()) + ")", NamedTextColor.DARK_GRAY))
            );
         }

         if (!form.canEditHere()) {
            source.sendMessage(
               Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW)
            );
         } else if (!console) {
            Component buttons = Component.text("  ");
            if (form.capabilities().contains("action_list")) {
               buttons = buttons.append(control(source, "[" + tr(source, "chat.button.actions") + "]", ROOT + " actions command " + form.entry().name(), tr(source, "chat.editor.form.actionsHover"))).append(Component.text(" "));
            }

            if (form.capabilities().contains("step_list")) {
               buttons = buttons.append(control(source, "[" + tr(source, "chat.button.steps") + "]", ROOT + " steps " + form.entry().name(), tr(source, "chat.editor.form.stepsHover"))).append(Component.text(" "));
            }

            buttons = buttons.append(control(source, "[" + tr(source, "chat.button.flow") + "]", ROOT + " flow command " + form.entry().name(), tr(source, "chat.editor.flowmap.buttonHover"))).append(Component.text(" "));
            source.sendMessage(buttons.append(control(source, "[" + tr(source, "chat.button.show") + "]", ROOT + " show command " + form.entry().name(), tr(source, "chat.editor.form.showHover"))));
         } else {
            source.sendMessage(
               Component.text("  " + tr(source, "chat.editor.form.edit") + " " + EditorCommand.this.commandRoot(source) + " set command " + form.entry().name() + " <field> <value>  |  " + EditorCommand.this.commandRoot(source) + " actions command " + form.entry().name(), NamedTextColor.DARK_GRAY)
            );
         }

         return 1;
      }

      private int setField(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name, String field, String raw, boolean clear) {
         if (clear) {
            return EditorCommand.this.operate(source, actor, () -> EditorCommand.this.browser.clearCommandField(actor, kind, name, field), tr(source, "chat.editor.op.clearField", "field", field, "name", name));
         }

         Object value = coerce(field, raw);
         return EditorCommand.this.operate(source, actor, () -> EditorCommand.this.browser.setCommandField(actor, kind, name, field, value), tr(source, "chat.editor.op.setField", "field", field, "name", name));
      }

      /** {@code trigger.on_failure} names the on_failure list of a trigger; a plain kind is the primary {@code actions} list. */
      private static String kindPart(String raw) {
         int dot = raw.indexOf('.');
         return dot < 0 ? raw : raw.substring(0, dot);
      }

      private static String slotPart(String raw) {
         int dot = raw.indexOf('.');
         return dot < 0 ? null : raw.substring(dot + 1);
      }

      private int actions(CommandSource source, DraftTarget.Kind kind, String name, String slot) {
         EditorBrowser.View view = EditorCommand.this.browser.actionList(EditorCommand.this.actor(source), kind, name, slot);
         if (!(view instanceof EditorBrowser.ActionList list)) {
            return EditorCommand.this.failure(source, view);
         }

         if (!(source instanceof ConsoleCommandSource)) {
            return this.actionScreen(source, kind, list);
         }

         source.sendMessage(
            Usefuls.PREFIX.append(
               Component.text(tr(source, "chat.editor.actions.heading", "name", list.entry().name(), "count", list.entries().size()), NamedTextColor.GOLD)
            )
         );
         if (kind == DraftTarget.Kind.COMMAND && !EditorCommand.this.browser.registries().commands().has(list.commandType(), CommandTypeRegistry.Capability.ACTION_LIST)) {
            source.sendMessage(
               Component.text("  " + tr(source, "chat.editor.actions.wrongType",
                  "type", list.commandType().isBlank() ? tr(source, "chat.editor.untyped") : list.commandType(),
                  "listType", EditorCommand.this.browser.registries().commands().withCapability(CommandTypeRegistry.Capability.ACTION_LIST).stream().findFirst().orElse("sequence")), NamedTextColor.YELLOW)
            );
         }

         for (EditorBrowser.ActionRow row : list.entries()) {
            source.sendMessage(
               Component.text("  [" + row.index() + "] " + row.type() + ": ", NamedTextColor.AQUA)
                  .append(Component.text(row.summary(), NamedTextColor.WHITE))
                  .append(
                     Component.text(row.foreignFields().isEmpty() ? "" : " (" + tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())) + ")", NamedTextColor.DARK_GRAY)
                  )
            );
         }

         source.sendMessage(Component.text("  " + tr(source, "chat.editor.types", "types", String.join(", ", list.types())), NamedTextColor.GRAY));
         List<ActionSlotRegistry.Slot> slots = EditorCommand.this.browser.slotsOf(kind);
         if (slots.size() > 1) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.actions.lists",
               "lists", slots.stream().map(entry -> entry.key().equals("actions") ? "trigger" : "trigger." + entry.key()).collect(java.util.stream.Collectors.joining(", ")),
               "example", EditorCommand.this.commandRoot(source) + " actions trigger.on_failure " + list.entry().name()), NamedTextColor.GRAY));
         }

         String kindText = slot == null || slot.equals("actions") ? kind.name().toLowerCase(Locale.ROOT) : kind.name().toLowerCase(Locale.ROOT) + "." + slot;
         if (list.canEditHere()) {
            source.sendMessage(Component.text("  " + EditorCommand.this.commandRoot(source) + " action add " + kindText + " " + list.entry().name() + " <type> [key=value ...]", NamedTextColor.DARK_GRAY));
            source.sendMessage(Component.text("  " + EditorCommand.this.commandRoot(source) + " action edit|copy|delete|move " + kindText + " " + list.entry().name() + " <index> ...", NamedTextColor.DARK_GRAY));
            source.sendMessage(
               Component.text(
                  "  " + tr(source, "chat.editor.actions.fieldsHint"),
                  NamedTextColor.DARK_GRAY
               )
            );
         } else {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         }

         return 1;
      }

      // ---- M14: the action list as buttons ---------------------------------------------------------------

      /** {@code type: summary}, or just the summary when it already starts with the type ("delay 2s"). */
      private static String actionRowText(EditorBrowser.ActionRow row) {
         String summary = row.summary() == null ? "" : row.summary().replaceAll("\\s+", " ").trim();
         if (summary.isEmpty()) {
            return row.type();
         }

         return summary.regionMatches(true, 0, row.type(), 0, row.type().length()) ? summary : row.type() + ": " + summary;
      }

      /** The fields of an action type; a {@code delay} has its own single field, which the registry does not list. */
      private List<ActionTypeRegistry.Field> actionFields(String type) {
         List<ActionTypeRegistry.Field> fields = EditorCommand.this.browser.registries().actions().fieldsOf(type);
         return fields.isEmpty() && type.equals("delay") ? List.of(ActionTypeRegistry.DELAY_FIELD) : fields;
      }

      /** The YAML key of a slot ({@code actions}, {@code on_failure}) from its id, which is what an action list carries. */
      private String slotKey(DraftTarget.Kind kind, String slotId) {
         return EditorCommand.this.browser.slotsOf(kind).stream().filter(slot -> slot.id().equals(slotId)).map(ActionSlotRegistry.Slot::key).findFirst().orElse("actions");
      }

      /** The kind part of the typed action commands: {@code trigger}, {@code trigger.on_failure}, {@code command}. */
      private static String actionKindText(DraftTarget.Kind kind, String slot) {
         String base = kind.name().toLowerCase(Locale.ROOT);
         return slot == null || slot.equals("actions") ? base : base + "." + slot;
      }

      private Component backToDefinition(CommandSource source, DraftTarget.Kind kind, String name) {
         String edit = kind == DraftTarget.Kind.COMMAND ? ROOT + " form command " + name : ROOT + " trigger " + name;
         return Component.text("  " + tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
            .append(control(source, "[" + tr(source, "chat.button.edit") + "]", edit, tr(source, "chat.editor.actions.backHover")));
      }

      /**
       * A player's action list: one short row per action with Edit and move buttons, a button per action type to add one,
       * and a switch between the trigger's lists. Each button runs the same typed command as before.
       */
      private int actionScreen(CommandSource source, DraftTarget.Kind kind, EditorBrowser.ActionList list) {
         String name = list.entry().name();
         String currentKey = this.slotKey(kind, list.slot());
         String kindText = actionKindText(kind, currentKey);
         String base = ROOT + " action ";
         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.actions.heading", "name", name, "count", list.entries().size()), NamedTextColor.GOLD))
         );
         if (kind == DraftTarget.Kind.COMMAND && !EditorCommand.this.browser.registries().commands().has(list.commandType(), CommandTypeRegistry.Capability.ACTION_LIST)) {
            source.sendMessage(
               Component.text("  " + tr(source, "chat.editor.actions.wrongType",
                  "type", list.commandType().isBlank() ? tr(source, "chat.editor.untyped") : list.commandType(),
                  "listType", EditorCommand.this.browser.registries().commands().withCapability(CommandTypeRegistry.Capability.ACTION_LIST).stream().findFirst().orElse("sequence")), NamedTextColor.YELLOW)
            );
            source.sendMessage(this.backToDefinition(source, kind, name));
            return 1;
         }

         List<ActionSlotRegistry.Slot> slots = EditorCommand.this.browser.slotsOf(kind);
         if (slots.size() > 1) {
            Component row = Component.text("  " + tr(source, "chat.editor.actions.listsLabel") + " ", NamedTextColor.GRAY);
            for (ActionSlotRegistry.Slot slot : slots) {
               String label = switch (slot.key()) {
                  case "actions" -> tr(source, "chat.button.actions");
                  case "on_failure" -> tr(source, "chat.button.onFail");
                  case "on_error" -> tr(source, "chat.button.onError");
                  default -> slot.key();
               };
               boolean current = slot.key().equals(currentKey);
               row = row.append(current
                  ? Component.text(label, NamedTextColor.WHITE, TextDecoration.BOLD)
                  : control(source, "[" + label + "]", ROOT + " actions " + actionKindText(kind, slot.key()) + " " + name, tr(source, "chat.editor.actions.openListHover")))
                  .append(Component.text(" "));
            }

            source.sendMessage(row);
         }

         List<EditorBrowser.ActionRow> rows = list.entries();
         if (rows.isEmpty()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.flowmap.noAction"), NamedTextColor.GRAY));
         }

         for (EditorBrowser.ActionRow row : rows) {
            int index = row.index();
            Component line = Component.text("  " + (index + 1) + "  ", NamedTextColor.DARK_GRAY)
               .append(Component.text(flowCut(actionRowText(row), false), NamedTextColor.WHITE))
               .append(Component.text(" "))
               .append(control(source, "[" + tr(source, "chat.button.edit") + "]", base + "show " + kindText + " " + name + " " + index, tr(source, "chat.editor.actions.editHover")));
            if (list.canEditHere()) {
               if (index > 0) {
                  line = line.append(Component.text(" ")).append(control(source, "[\u2191]", base + "move " + kindText + " " + name + " " + index + " up", tr(source, "chat.editor.actions.upHover")));
               }

               if (index + 1 < rows.size()) {
                  line = line.append(Component.text(" ")).append(control(source, "[\u2193]", base + "move " + kindText + " " + name + " " + index + " down", tr(source, "chat.editor.actions.downHover")));
               }
            }

            source.sendMessage(line);
         }

         if (list.canEditHere()) {
            Component add = Component.text("  " + tr(source, "chat.editor.actions.addLabel") + " ", NamedTextColor.GRAY);
            for (String type : list.types()) {
               List<ActionTypeRegistry.Field> fields = this.actionFields(type);
               String firstRequired = fields.stream().filter(ActionTypeRegistry.Field::required).map(ActionTypeRegistry.Field::key).findFirst().orElse(null);
               String described = fields.stream().map(field -> field.key() + (field.required() ? "*" : "")).collect(java.util.stream.Collectors.joining(", "));
               add = add
                  .append(suggestButton("[" + type + "]", base + "add " + kindText + " " + name + " " + type + (firstRequired == null ? " " : " " + firstRequired + "="), tr(source, "chat.editor.actions.addHover", "type", type, "fields", described.isEmpty() ? "-" : described)))
                  .append(Component.text(" "));
            }

            source.sendMessage(add);
         } else {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         }

         source.sendMessage(this.backToDefinition(source, kind, name));
         return 1;
      }

      /** {@code action show <kind> <name> <index>}: one action, its fields as key: value lines and its own buttons. */
      private int actionShow(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         CommandSource source = context.getSource();
         String rawKind = StringArgumentType.getString(context, "kind");
         String slot = slotPart(rawKind);
         DraftTarget.Kind kind = parseKind(source, kindPart(rawKind));
         if (kind == null) {
            return 1;
         }

         String name = StringArgumentType.getString(context, "name");
         int index = IntegerArgumentType.getInteger(context, "index");
         EditorBrowser.View view = EditorCommand.this.browser.actionList(EditorCommand.this.actor(source), kind, name, slot);
         if (!(view instanceof EditorBrowser.ActionList list)) {
            return EditorCommand.this.failure(source, view);
         }

         EditorBrowser.ActionRow row = list.entries().stream().filter(entry -> entry.index() == index).findFirst().orElse(null);
         if (row == null) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.actions.noSuch", "name", name, "number", index + 1));
         }

         boolean console = source instanceof ConsoleCommandSource;
         String kindText = actionKindText(kind, this.slotKey(kind, list.slot()));
         String base = ROOT + " action ";
         String target = kindText + " " + name + " " + index;
         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.actions.itemHeading", "number", index + 1, "name", name, "type", row.type()), NamedTextColor.GOLD))
         );

         List<ActionTypeRegistry.Field> fields = this.actionFields(row.type());
         List<String> shown = new ArrayList<>();
         String editPrefix = base + "edit " + target + " ";
         source.sendMessage(this.actionField(source, "type", row.type(), tr(source, "chat.editor.actions.typeHover"), editPrefix, true, list.canEditHere()));
         for (ActionTypeRegistry.Field field : fields) {
            shown.add(field.key());
            String value = row.fields().getOrDefault(field.key(), "");
            source.sendMessage(this.actionField(source, field.key() + (field.required() ? " *" : ""), value, field.help(), editPrefix + field.key() + "=", false, list.canEditHere()));
         }

         for (var extra : row.fields().entrySet()) {
            if (!shown.contains(extra.getKey()) && !extra.getKey().equals("type")) {
               source.sendMessage(
                  Component.text("  " + extra.getKey() + ": ", NamedTextColor.DARK_GRAY)
                     .append(Component.text(extra.getValue(), NamedTextColor.GRAY))
                     .append(Component.text(" (" + tr(source, "chat.editor.extraKept") + ")", NamedTextColor.DARK_GRAY))
               );
            }
         }

         if (!list.canEditHere()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
         } else if (console) {
            source.sendMessage(Component.text("  " + EditorCommand.this.commandRoot(source) + " action edit|copy|delete|move " + target + " ...", NamedTextColor.DARK_GRAY));
         } else {
            Component buttons = Component.text("  ")
               .append(control(source, "[" + tr(source, "chat.button.copy") + "]", base + "copy " + target, tr(source, "chat.editor.actions.copyHover")))
               .append(Component.text(" "))
               .append(control(source, "[" + tr(source, "chat.button.delete") + "]", base + "delete " + target, tr(source, "chat.editor.actions.deleteHover")).color(NamedTextColor.RED));
            if (index > 0) {
               buttons = buttons.append(Component.text(" ")).append(control(source, "[\u2191]", base + "move " + target + " up", tr(source, "chat.editor.actions.upHover")));
            }

            if (index + 1 < list.entries().size()) {
               buttons = buttons.append(Component.text(" ")).append(control(source, "[\u2193]", base + "move " + target + " down", tr(source, "chat.editor.actions.downHover")));
            }

            source.sendMessage(buttons);
         }

         source.sendMessage(
            Component.text("  " + tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
               .append(control(source, "[" + tr(source, "chat.button.list") + "]", ROOT + " actions " + kindText + " " + name, tr(source, "chat.editor.actions.backListHover")))
         );
         return 1;
      }

      /** One {@code key: value} line of an action: the help is the hover, the line is the click target for the edit. */
      private Component actionField(CommandSource source, String label, String value, String help, String prefill, boolean typeLine, boolean canEdit) {
         boolean unset = value.isBlank();
         Component line = Component.text("  " + label + ": ", NamedTextColor.AQUA)
            .append(Component.text(unset ? "(" + tr(source, "chat.editor.unset") + ")" : value, unset ? NamedTextColor.DARK_GRAY : NamedTextColor.WHITE));
         if (source instanceof ConsoleCommandSource || !canEdit) {
            return line;
         }

         return line
            .hoverEvent(HoverEvent.showText(Component.text(help + "\n" + tr(source, "chat.editor.form.fieldHover"), NamedTextColor.GRAY)))
            .clickEvent(ClickEvent.suggestCommand(prefill));
      }

      private int actionAdd(com.mojang.brigadier.context.CommandContext<CommandSource> context, String pairs) {
         String rawKind = StringArgumentType.getString(context, "kind");
         String slot = slotPart(rawKind);
         DraftTarget.Kind kind = parseKind(context.getSource(), kindPart(rawKind));
         if (kind == null) {
            return 1;
         }

         Map<String, Object> fields;
         try {
            fields = ActionFields.parse(pairs);
         } catch (EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(context.getSource(), Messages.render(context.getSource(), e));
         }

         String name = StringArgumentType.getString(context, "name");
         String type = StringArgumentType.getString(context, "type");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(context.getSource(), actor, () -> EditorCommand.this.browser.addAction(actor, kind, name, slot, type, fields), tr(context.getSource(), "chat.editor.op.addAction", "type", type, "name", name));
      }

      private int actionEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         String rawKind = StringArgumentType.getString(context, "kind");
         String slot = slotPart(rawKind);
         DraftTarget.Kind kind = parseKind(context.getSource(), kindPart(rawKind));
         if (kind == null) {
            return 1;
         }

         String name = StringArgumentType.getString(context, "name");
         int index = IntegerArgumentType.getInteger(context, "index");
         ActionFields.Parsed parsed;
         try {
            parsed = ActionFields.parseEdit(StringArgumentType.getString(context, "changes"));
         } catch (EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(context.getSource(), Messages.render(context.getSource(), e));
         }

         Map<String, Object> fields = parsed.fields();
         String resolvedType = parsed.type();
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.editAction(actor, kind, name, slot, index, resolvedType, fields), tr(context.getSource(), "chat.editor.op.editAction", "index", index, "name", name)
         );
      }

      private int actionCopy(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         String rawKind = StringArgumentType.getString(context, "kind");
         String slot = slotPart(rawKind);
         DraftTarget.Kind kind = parseKind(context.getSource(), kindPart(rawKind));
         if (kind == null) {
            return 1;
         }

         String name = StringArgumentType.getString(context, "name");
         int index = IntegerArgumentType.getInteger(context, "index");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.duplicateAction(actor, kind, name, slot, index), tr(context.getSource(), "chat.editor.op.copyAction", "index", index, "name", name)
         );
      }

      private int actionDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
         String rawKind = StringArgumentType.getString(context, "kind");
         String slot = slotPart(rawKind);
         DraftTarget.Kind kind = parseKind(context.getSource(), kindPart(rawKind));
         if (kind == null) {
            return 1;
         }

         String name = StringArgumentType.getString(context, "name");
         int index = IntegerArgumentType.getInteger(context, "index");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(context.getSource(), actor, () -> EditorCommand.this.browser.deleteAction(actor, kind, name, slot, index), tr(context.getSource(), "chat.editor.op.deleteAction", "index", index, "name", name), true);
      }

      private int actionMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
         String rawKind = StringArgumentType.getString(context, "kind");
         String slot = slotPart(rawKind);
         DraftTarget.Kind kind = parseKind(context.getSource(), kindPart(rawKind));
         if (kind == null) {
            return 1;
         }

         String name = StringArgumentType.getString(context, "name");
         int index = IntegerArgumentType.getInteger(context, "index");
         EditorActor actor = EditorCommand.this.actor(context.getSource());
         return EditorCommand.this.operate(
            context.getSource(), actor, () -> EditorCommand.this.browser.moveAction(actor, kind, name, slot, index, delta), tr(context.getSource(), delta < 0 ? "chat.editor.op.moveActionUp" : "chat.editor.op.moveActionDown", "index", index, "name", name)
         );
      }

      /** Normalises a typed chat value: booleans for {@code enabled}, a list for {@code aliases}, text otherwise. */
      private static Object coerce(String field, String raw) {
         String key = field == null ? "" : field.trim().toLowerCase(Locale.ROOT);
         if (key.equals("enabled")) {
            Boolean flag = CommandValidator.toBoolean(raw);
            return flag == null ? raw : flag;
         }

         if (key.equals("aliases")) {
            if (raw == null || raw.isBlank()) {
               return List.of();
            }

            return Arrays.asList(raw.split("\\s*,\\s*"));
         }

         return raw;
      }

      private int confirm(CommandSource source, String tokenValue) {
         EditorActor actor = actor(source);
         if (!EditorPermission.canBrowse(actor)) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.noBrowsePermission", "permission", EditorPermission.BROWSE));
         }

         if (!EditorPermission.canEdit(actor)) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.noEditPermission", "permission", EditorPermission.EDIT));
         }

         OperationRegistry.Decision decision = EditorCommand.this.operations.confirm(actor.id(), tokenValue);
         if (decision instanceof OperationRegistry.Rejected rejected) {
            EditorCommand.this.debug("editor confirm rejected: " + rejected.message());
            return EditorCommand.this.error(source, Messages.render(source, rejected.text()));
         }

         // A privileged/destructive change is confirmed twice: the first press re-shows the diff and flow with a NEW
         // token and asks again, so the step-one token can never be replayed as the second confirmation.
         if (decision instanceof OperationRegistry.Advanced advanced) {
            OperationRegistry.Pending waiting = advanced.pending();
            EditorCommand.this.debug("editor confirmation advanced to step 2: action=" + waiting.action());
            if (!(source instanceof ConsoleCommandSource)) {
               EditorCommand.this.reviewScreen(source, waiting.session(), waiting.action(), waiting.token().value(), 2, null);
               return 1;
            }

            source.sendMessage(
               Usefuls.PREFIX
                  .append(Component.text(tr(source, "chat.editor.op.secondRequired", "action", waiting.action()), NamedTextColor.YELLOW))
            );
            EditorCommand.this.sendDiff(source, waiting.session());
            EditorCommand.this.sendFlow(source, waiting.session());
            source.sendMessage(
               Component.text("  " + tr(source, "chat.editor.op.confirmStep2") + " ", NamedTextColor.WHITE)
                  .append(control(source, "[" + tr(source, "chat.button.confirmSave") + "]", ROOT + " confirm " + waiting.token().value(), tr(source, "chat.editor.op.confirmHover")))
                  .append(Component.text("  ", NamedTextColor.WHITE))
                  .append(control(source, "[" + tr(source, "chat.button.cancel") + "]", ROOT + " cancel " + waiting.token().value(), tr(source, "chat.editor.op.cancelHover")))
            );
            return 1;
         }

         OperationRegistry.Pending waiting = ((OperationRegistry.Confirmed) decision).pending();
         DraftSession session = waiting.session();
         if (DraftInspector.hasPrivilegedActions(session.document()) && !EditorPermission.canUsePrivileged(actor)) {
            return EditorCommand.this.error(
               source,
               tr(source, "chat.editor.op.needsPrivileged", "permission", EditorPermission.PRIVILEGED)
            );
         }

         ManagedFileWriter.Outcome outcome;
         try {
            outcome = EditorCommand.this.browser.service().save(actor, session, waiting.confirmation());
         } catch (EditorService.EditorPermissionException e) {
            return EditorCommand.this.error(source, Messages.render(source, e));
         }

         if (!outcome.saved()) {
            EditorCommand.this.debug("editor operation save failed: action=" + waiting.action());
            return EditorCommand.this.error(source, tr(source, "chat.editor.op.notSaved", "action", waiting.action(), "reason", Messages.render(source, outcome.errorText())));
         }

         EditorCommand.this.debug("editor operation saved: action=" + waiting.action());
         String backup = outcome.backup() == null ? tr(source, "chat.editor.op.noBackupNewFile") : outcome.backup();
         String counts = outcome.report() == null ? "" : " " + tr(source, "chat.editor.op.loaded", "commands", outcome.report().loaded(), "triggers", outcome.report().triggers());
         Component savedMessage = Usefuls.PREFIX
            .append(Component.text(tr(source, "chat.editor.op.saved", "action", waiting.action()), NamedTextColor.GREEN))
            .append(Component.text(" " + tr(source, "chat.editor.backup", "backup", backup) + counts, NamedTextColor.GRAY));
         if (outcome.warning() != null) {
            savedMessage = savedMessage.append(Component.text(" " + tr(source, "chat.editor.warning", "warning", Messages.render(source, outcome.warningText())), NamedTextColor.YELLOW));
         }
         source.sendMessage(savedMessage);

         if (outcome.report() != null && !outcome.report().problems().entries().isEmpty()) {
            for (var entry : outcome.report().problems().entries()) {
               source.sendMessage(Component.text("  " + (entry.level() == com.bachcter.velocityconduit.util.Problems.Level.ERROR ? "ERROR " : "WARN ") + Messages.render(source, entry), entry.level() == com.bachcter.velocityconduit.util.Problems.Level.ERROR ? NamedTextColor.RED : NamedTextColor.YELLOW));
            }
         }

         if (!(source instanceof ConsoleCommandSource)) {
            DraftTarget.Kind savedKind = session.target().kind();
            source.sendMessage(
               Component.text("  ")
                  .append(control(source, "[" + kindTitle(source, savedKind) + "]", ROOT + " " + pluralPath(savedKind), tr(source, "chat.editor.backHover")))
                  .append(Component.text(" "))
                  .append(control(source, "[" + tr(source, "chat.button.menu") + "]", ROOT, tr(source, "chat.editor.menu.backHover")))
            );
         }

         return 1;
      }

      private int cancel(CommandSource source, String tokenValue) {
         EditorActor actor = actor(source);
         if (!EditorPermission.canBrowse(actor)) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.noBrowsePermission", "permission", EditorPermission.BROWSE));
         }

         if (!EditorPermission.canEdit(actor)) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.noEditPermission", "permission", EditorPermission.EDIT));
         }

         OperationRegistry.Decision decision = EditorCommand.this.operations.cancel(actor.id(), tokenValue);
         if (decision instanceof OperationRegistry.Cancelled cancelled) {
            boolean discarded = this.discard(actor, cancelled.pending().session());
            EditorCommand.this.debug("editor cancel accepted: action=" + cancelled.pending().action() + ", draftDiscarded=" + discarded);
            source.sendMessage(
               Usefuls.PREFIX.append(
                  Component.text(tr(source, discarded ? "chat.editor.draft.discarded" : "chat.editor.draft.nothingToDiscard"), discarded ? NamedTextColor.WHITE : NamedTextColor.GRAY)
               )
            );
            return 1;
         }

         // No matching operation token: a draft with no pending operation can still be cancelled by the [Cancel] button
         // in the drafts view, whose token is the draft's own (revision-bound) cancel token.
         DraftSession session = EditorCommand.this.browser.service().sessions().find(actor.id()).orElse(null);
         UUID draftToken = parseUuid(tokenValue);
         if (session != null && draftToken != null && session.acceptsCancel(draftToken)) {
            boolean discarded = this.discard(actor, session);
            source.sendMessage(
               Usefuls.PREFIX.append(
                  Component.text(tr(source, discarded ? "chat.editor.draft.discarded" : "chat.editor.draft.nothingToDiscard"), discarded ? NamedTextColor.WHITE : NamedTextColor.GRAY)
               )
            );
            return 1;
         }

         if (decision instanceof OperationRegistry.Rejected rejected) {
            EditorCommand.this.debug("editor cancel rejected: " + rejected.message());
            return EditorCommand.this.error(source, Messages.render(source, rejected.text()));
         }

         EditorCommand.this.debug("editor cancel rejected: no operation matched the supplied cancel value");
         return EditorCommand.this.error(source, tr(source, "chat.editor.nothingToCancel"));
      }

      private boolean discard(EditorActor actor, DraftSession session) {
         try {
            return EditorCommand.this.browser.discard(actor, session);
         } catch (EditorService.EditorPermissionException e) {
            return false;
         }
      }

      private static UUID parseUuid(String text) {
         try {
            return UUID.fromString(text);
         } catch (IllegalArgumentException | NullPointerException e) {
            return null;
         }
      }

   }


   // ---- M14: drafts, and the read-only draft views ---------------------------------------------------------

   /** A button that fills the chat box with {@code command} for the admin to finish. */
   private static Component promptButton(String label, String command, String hover) {
      return suggestButton(label, command + " ", hover);
   }

   /** How many changed lines the review screen shows before it points at the full diff. */
   private static final int REVIEW_DIFF_LINES = 6;

   /** The button that goes back to the open draft's definition, so more changes can be made before one Apply. */
   private Component keepEditingButton(CommandSource source, DraftSession session) {
      DraftTarget target = session.target();
      String edit = target.kind() == DraftTarget.Kind.COMMAND ? ROOT + " form command " + target.name() : ROOT + " trigger " + target.name();
      return control(source, "[" + tr(source, "chat.button.keepEditing") + "]", edit, tr(source, "chat.editor.review.keepHover"));
   }

   /**
    * What a player sees after any edit: what changes (a few coloured lines), whether it is valid, and Apply / Discard.
    * Everything else (the full diff, the flow) is a button. {@code stage}: 0 = one confirmation, 1 = the first of two
    * (destructive or privileged), 2 = the second of two. The token is the operation token, unchanged.
    */
   private void reviewScreen(CommandSource source, DraftSession session, String action, String token, int stage, com.bachcter.velocityconduit.editor.DraftValidator.Result validation) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(action, NamedTextColor.GOLD)));
      DraftDiff.Diff diff = this.browser.diffOf(session);
      source.sendMessage(
         Component.text("  " + tr(source, "chat.editor.diff.inline", "summary", diff.summary(), "file", session.target().sourceName()), NamedTextColor.AQUA)
      );
      List<com.bachcter.velocityconduit.i18n.Text> lines = DraftDiff.texts(diff, REVIEW_DIFF_LINES);
      if (!diff.empty() && !lines.isEmpty()) {
         lines = lines.subList(0, lines.size() - 1);
      }

      for (com.bachcter.velocityconduit.i18n.Text line : lines) {
         String text = Messages.render(source, line);
         NamedTextColor colour = text.startsWith("+") ? NamedTextColor.GREEN : text.startsWith("-") ? NamedTextColor.RED : NamedTextColor.GRAY;
         source.sendMessage(Component.text("    " + flowCut(text, false), colour));
      }

      boolean more = diff.changes().size() > REVIEW_DIFF_LINES;
      if (more) {
         source.sendMessage(Component.text("    " + tr(source, "chat.editor.review.more", "count", diff.changes().size() - REVIEW_DIFF_LINES), NamedTextColor.DARK_GRAY));
      }

      if (validation != null && validation.warnings() > 0) {
         this.sendFeedback(source, validation.feedback());
      } else if (validation != null) {
         source.sendMessage(Component.text("  " + tr(source, "chat.editor.review.valid"), NamedTextColor.GREEN));
      }

      if (stage == 1) {
         source.sendMessage(Component.text("  " + tr(source, "chat.editor.op.secondConfirmation"), NamedTextColor.YELLOW));
      } else if (stage == 2) {
         source.sendMessage(Component.text("  " + tr(source, "chat.editor.op.secondRequired", "action", action), NamedTextColor.YELLOW));
      }

      String confirmLabel = stage == 1 ? tr(source, "chat.button.review") : tr(source, "chat.button.apply");
      String confirmHover = stage == 1 ? tr(source, "chat.editor.op.reviewHover") : tr(source, "chat.editor.op.confirmHover");
      source.sendMessage(
         Component.text("  ")
            .append(control(source, "[" + confirmLabel + "]", ROOT + " confirm " + token, confirmHover))
            .append(Component.text(" "))
            .append(control(source, "[" + tr(source, "chat.button.discard") + "]", ROOT + " cancel " + token, tr(source, "chat.editor.op.cancelHover")).color(NamedTextColor.RED))
      );
      Component more2 = Component.text("  ").append(this.keepEditingButton(source, session));
      if (more) {
         more2 = more2.append(Component.text(" ")).append(control(source, "[" + tr(source, "chat.button.diff") + "]", ROOT + " diff", tr(source, "chat.editor.review.diffHover")));
      }

      source.sendMessage(more2.append(Component.text(" ")).append(control(source, "[" + tr(source, "chat.button.flow") + "]", ROOT + " preview", tr(source, "chat.editor.review.flowHover"))));
   }

   private void sendDiff(CommandSource source, DraftSession session) {
      DraftDiff.Diff diff = this.browser.diffOf(session);
      source.sendMessage(
         Component.text("  " + tr(source, "chat.editor.diff.inline", "summary", diff.summary(), "file", session.target().sourceName()), NamedTextColor.AQUA)
      );
      for (com.bachcter.velocityconduit.i18n.Text line : DraftDiff.texts(diff, 20)) {
         source.sendMessage(Component.text("    " + Messages.render(source, line), NamedTextColor.GRAY));
      }
   }

   /** The static flow preview shown before a save confirmation. */
   private void sendFlow(CommandSource source, DraftSession session) {
      source.sendMessage(Component.text("  " + tr(source, "chat.editor.flow.inline"), NamedTextColor.AQUA));
      this.draftReviewRoutes.sendPreview(source, this.browser.previewOf(session), 20);
   }

   /** Routes carved out of the main chat dispatch for the M14 drafts/review views, M8-F1 diff/flow preview and the
    *  M9-F2 dry run. keepEditingButton/reviewScreen/sendDiff/sendFlow/REVIEW_DIFF_LINES stay on EditorCommand
    *  itself since the general operate() confirmation flow also calls them. */
   private final class DraftReviewRoutes {
      /** The open draft's state word with its colour: a validated draft is green, anything else yellow. */
      private static NamedTextColor draftColour(String state) {
         return "VALIDATED".equalsIgnoreCase(state) ? NamedTextColor.GREEN : NamedTextColor.YELLOW;
      }

      /** The editor command that opens a definition: the command form or the trigger editor. */
      private static String editCommand(DraftTarget.Kind kind, String name) {
         return kind == DraftTarget.Kind.COMMAND ? ROOT + " form command " + name : ROOT + " trigger " + name;
      }

      /**
       * A player's draft screen: what is open and the next steps as buttons. Review checks the draft and offers Apply;
       * nothing is written by this screen.
       */
      private int draftScreen(CommandSource source, EditorActor actor, EditorBrowser.DraftView draft) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.drafts.heading"), NamedTextColor.GOLD)));
         source.sendMessage(
            Component.text("  " + tr(source, "chat.editor.drafts.target", "kind", kindWord(source, draft.kind()), "name", draft.name(), "file", draft.file()), NamedTextColor.WHITE)
         );
         source.sendMessage(
            Component.text("  " + tr(source, "chat.editor.drafts.state", "revision", draft.revision(), "state", draft.state()), draftColour(draft.state()))
         );
         DraftSession session = EditorCommand.this.browser.service().sessions().find(actor.id()).orElse(null);
         String cancelToken = session == null ? "" : session.cancelToken().toString();
         String cancelCommand = cancelToken.isEmpty() ? ROOT + " cancel" : ROOT + " cancel " + cancelToken;
         Component first = Component.text("  ")
            .append(control(source, "[" + tr(source, "chat.button.review") + "]", ROOT + " review", tr(source, "chat.editor.drafts.reviewHover")))
            .append(Component.text(" "))
            .append(control(source, "[" + tr(source, "chat.button.keepEditing") + "]", editCommand(draft.kind(), draft.name()), tr(source, "chat.editor.review.keepHover")))
            .append(Component.text(" "))
            .append(control(source, "[" + tr(source, "chat.button.discard") + "]", cancelCommand, tr(source, "chat.editor.op.cancelHover")).color(NamedTextColor.RED));
         source.sendMessage(first);
         source.sendMessage(
            Component.text("  ").append(this.draftViewButtons(source, draft.kind(), "drafts"))
               .append(control(source, "[" + tr(source, "chat.button.menu") + "]", ROOT, tr(source, "chat.editor.menu.backHover")))
         );
         return 1;
      }

      /** Review, Keep editing and the other read-only views of the open draft, for the screens that show one of them. */
      private Component draftNav(CommandSource source, DraftTarget.Kind kind, String current) {
         DraftSession session = EditorCommand.this.browser.service().sessions().find(EditorCommand.this.actor(source).id()).orElse(null);
         Component row = Component.text("  ")
            .append(control(source, "[" + tr(source, "chat.button.review") + "]", ROOT + " review", tr(source, "chat.editor.drafts.reviewHover")))
            .append(Component.text(" "));
         if (session != null) {
            row = row.append(EditorCommand.this.keepEditingButton(source, session)).append(Component.text(" "));
         }

         return row.append(this.draftViewButtons(source, kind, current));
      }

      /** The read-only views of the open draft (diff, flow, dry run for a trigger) as buttons, leaving out {@code current}. */
      private Component draftViewButtons(CommandSource source, DraftTarget.Kind kind, String current) {
         Component row = Component.empty();
         String[][] views = {
            {"diff", "chat.button.diff", "chat.editor.review.diffHover"},
            {"preview", "chat.button.flow", "chat.editor.review.flowHover"},
            {"dryrun", "chat.button.dryRun", "chat.editor.drafts.dryRunHover"}
         };
         for (String[] view : views) {
            if (view[0].equals(current) || view[0].equals("dryrun") && kind != DraftTarget.Kind.TRIGGER) {
               continue;
            }

            row = row.append(control(source, "[" + tr(source, view[1]) + "]", ROOT + " " + view[0], tr(source, view[2]))).append(Component.text(" "));
         }

         return row;
      }

      /** {@code editor review}: re-validate the open draft and offer Apply / Discard, as after an edit. */
      private int reviewDraft(CommandSource source) {
         EditorActor actor = actor(source);
         var current = EditorCommand.this.browser.currentDraft(actor);
         if (current.isEmpty()) {
            source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.draft.none"), NamedTextColor.GRAY)));
            return 1;
         }

         var draft = current.get();
         return EditorCommand.this.operate(source, actor, () -> EditorCommand.this.browser.reviewOpenDraft(actor), tr(source, "chat.editor.op.reviewDraft", "kind", kindWord(source, draft.kind()), "name", draft.name()));
      }

      private int drafts(CommandSource source) {
         var actor = actor(source);
         var current = EditorCommand.this.browser.currentDraft(actor);
         if (current.isEmpty()) {
            source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.draft.none"), NamedTextColor.GRAY)));
            return 1;
         }

         var draft = current.get();
         if (!(source instanceof ConsoleCommandSource)) {
            return this.draftScreen(source, actor, draft);
         }

         source.sendMessage(
            Usefuls.PREFIX
               .append(Component.text(tr(source, "chat.editor.draft.open") + " ", NamedTextColor.GOLD))
               .append(Component.text(tr(source, "chat.editor.draft.detail", "kind", kindWord(source, draft.kind()), "name", draft.name(), "file", draft.file(), "revision", draft.revision(), "state", draft.state()), NamedTextColor.WHITE))
         );
         DraftSession session = EditorCommand.this.browser.service().sessions().find(actor.id()).orElse(null);
         String cancelToken = session == null ? "" : session.cancelToken().toString();
         String cancelCommand = cancelToken.isEmpty() ? ROOT + " cancel" : ROOT + " cancel " + cancelToken;
         source.sendMessage(Component.text("  ", NamedTextColor.WHITE).append(control(source, "[" + tr(source, "chat.button.cancel") + "]", cancelCommand, tr(source, "chat.editor.op.cancelHover"))));
         return 1;
      }

      // ---- M8-F1: configuration diff and static flow preview --------------------------------------------

      private int diff(CommandSource source) {
         EditorBrowser.View view = EditorCommand.this.browser.diff(actor(source));
         if (!(view instanceof EditorBrowser.DiffView diff)) {
            return EditorCommand.this.failure(source, view);
         }

         source.sendMessage(
            Usefuls.PREFIX
               .append(Component.text(tr(source, "chat.editor.diff.heading", "name", diff.name(), "file", diff.file(), "revision", diff.revision()), NamedTextColor.GOLD))
         );
         for (com.bachcter.velocityconduit.i18n.Text line : diff.lineTexts()) {
            String text = Messages.render(source, line);
            boolean coloured = !(source instanceof ConsoleCommandSource);
            NamedTextColor colour = coloured && text.startsWith("+") ? NamedTextColor.GREEN : coloured && text.startsWith("-") ? NamedTextColor.RED : NamedTextColor.GRAY;
            source.sendMessage(Component.text("  " + text, colour));
         }

         if (!(source instanceof ConsoleCommandSource)) {
            source.sendMessage(this.draftNav(source, diff.kind(), "diff"));
            return 1;
         }

         source.sendMessage(Component.text("  " + tr(source, "chat.editor.flowLink", "command", EditorCommand.this.commandRoot(source) + " preview") + "   " + EditorCommand.this.confirmationHint(source), NamedTextColor.DARK_GRAY));
         return 1;
      }

      private int flow(CommandSource source) {
         EditorBrowser.View view = EditorCommand.this.browser.flow(actor(source));
         if (!(view instanceof EditorBrowser.FlowView rendered)) {
            return EditorCommand.this.failure(source, view);
         }

         source.sendMessage(
            Usefuls.PREFIX
               .append(Component.text(tr(source, "chat.editor.flow.heading"), NamedTextColor.GOLD))
         );
         this.sendPreview(source, rendered.preview(), 30);
         if (!(source instanceof ConsoleCommandSource)) {
            source.sendMessage(this.draftNav(source, rendered.preview().kind(), "preview"));
            return 1;
         }

         source.sendMessage(Component.text("  " + tr(source, "chat.editor.diffLink", "command", EditorCommand.this.commandRoot(source) + " diff") + "   " + EditorCommand.this.confirmationHint(source), NamedTextColor.DARK_GRAY));
         return 1;
      }

      // ---- M9-F2 S3: contextual dry run ------------------------------------------------------------------

      /** The maximum trace lines shown; the rest is elided so a large draft cannot flood chat (M9-F2 S3 output limit). */
      private static final int DRY_RUN_LINE_LIMIT = 40;

      /**
       * {@code editor dryrun [<facts>]}: traces the open draft's path for hypothetical facts. The facts are typed in chat
       * and labelled HYPOTHETICAL; the trace is a prediction, rendered apart from any live value. Nothing is executed.
       */
      private int dryRun(CommandSource source, String input) {
         DryRunInput.Result parsed = DryRunInput.parse(input);
         if (!parsed.ok()) {
            for (com.bachcter.velocityconduit.i18n.Text problem : parsed.problemTexts()) {
               EditorCommand.this.error(source, Messages.render(source, problem));
            }

            source.sendMessage(Component.text("  " + tr(source, "chat.editor.dryrun.facts", "command", EditorCommand.this.commandRoot(source) + " dryrun " + DryRunInput.USAGE), NamedTextColor.GRAY));
            return 1;
         }

         EditorBrowser.View view = EditorCommand.this.browser.dryRun(actor(source), parsed.context());
         if (!(view instanceof EditorBrowser.DryRunView rendered)) {
            return EditorCommand.this.failure(source, view);
         }

         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(
               tr(source, "chat.editor.dryrun.heading", "name", rendered.name()),
               NamedTextColor.GOLD
            ))
         );
         source.sendMessage(Component.text("  " + tr(source, "chat.editor.dryrun.assumed"), NamedTextColor.AQUA));
         for (String line : rendered.context().describe()) {
            source.sendMessage(Component.text("    " + line, NamedTextColor.GRAY));
         }

         source.sendMessage(Component.text("  " + tr(source, "chat.editor.dryrun.trace"), NamedTextColor.AQUA));
         this.sendTrace(source, rendered.trace(), DRY_RUN_LINE_LIMIT);
         if (!(source instanceof ConsoleCommandSource)) {
            DraftSession open = EditorCommand.this.browser.service().sessions().find(EditorCommand.this.actor(source).id()).orElse(null);
            DraftTarget.Kind openKind = open == null ? DraftTarget.Kind.TRIGGER : open.target().kind();
            if (openKind != DraftTarget.Kind.TRIGGER) {
               source.sendMessage(this.draftNav(source, openKind, "dryrun"));
               return 1;
            }

            Component events = Component.text("  " + tr(source, "chat.editor.dryrun.tryLabel") + " ", NamedTextColor.GRAY);
            for (String event : List.of("join", "first_join", "server_switch", "disconnect")) {
               events = events.append(control(source, "[" + event + "]", ROOT + " dryrun event " + event, tr(source, "chat.editor.dryrun.eventHover", "event", event))).append(Component.text(" "));
            }

            events = events.append(promptButton("[" + tr(source, "chat.editor.dryrun.moreFacts") + "]", ROOT + " dryrun event join", tr(source, "chat.editor.dryrun.moreHover", "syntax", DryRunInput.USAGE)));
            source.sendMessage(events);
            source.sendMessage(this.draftNav(source, DraftTarget.Kind.TRIGGER, "dryrun"));
            return 1;
         }

         source.sendMessage(Component.text("  " + tr(source, "chat.editor.dryrun.other", "command", EditorCommand.this.commandRoot(source) + " dryrun " + DryRunInput.USAGE), NamedTextColor.DARK_GRAY));
         return 1;
      }

      /** Renders a dry-run trace, colouring each state and eliding everything past {@code limit}. */
      private void sendTrace(CommandSource source, DryRun.Trace trace, int limit) {
         int shown = 0;
         List<String> english = trace.render();
         List<String> local = trace.render(Messages.language(source));
         for (int index = 0; index < english.size(); index++) {
            String line = english.get(index);
            if (shown++ >= limit) {
               source.sendMessage(Component.text("    ...", NamedTextColor.DARK_GRAY));
               break;
            }

            NamedTextColor colour = line.contains("[FAIL]") ? NamedTextColor.RED
               : line.contains("[NOT_SIMULATED]") ? NamedTextColor.YELLOW
               : line.contains("[UNDETERMINED]") ? NamedTextColor.GOLD
               : line.contains("[UNKNOWN]") ? NamedTextColor.GOLD
               : line.contains("[PASS]") ? NamedTextColor.GREEN
               : NamedTextColor.WHITE;
            source.sendMessage(Component.text("    " + local.get(index), colour));
         }
      }

      /** The diff summary + lines shown before a save confirmation. */
      // ---- M14: the review and apply screen ----------------------------------------------------------------


      private void sendPreview(CommandSource source, FlowPreview.Preview preview, int limit) {
         int shown = 0;
         List<String> english = preview.render();
         List<String> local = preview.render(Messages.language(source));
         for (int index = 0; index < english.size(); index++) {
            String line = english.get(index);
            if (shown++ >= limit) {
               source.sendMessage(Component.text("    ...", NamedTextColor.DARK_GRAY));
               break;
            }

            NamedTextColor colour = line.contains("[FAIL]") ? NamedTextColor.RED
               : line.contains("[NOT_SIMULATED]") ? NamedTextColor.YELLOW
               : line.contains("[UNKNOWN]") ? NamedTextColor.GOLD
               : NamedTextColor.WHITE;
            source.sendMessage(Component.text("    " + local.get(index), colour));
         }
      }

   }


   // ---- M12b: chat backup browser ---------------------------------------------------------------

   /** Routes carved out of the main chat dispatch for the M12b backup browser (chat twin of {@code WebServer.BackupRestoreRoutes}). */
   private final class BackupBrowserRoutes {

      private static final DateTimeFormatter BACKUP_TIME =
         DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

      private static final DateTimeFormatter BACKUP_TIME_SHORT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

      private static String backupTimeShort(CommandSource source, Instant instant) {
         return instant == null ? "(" + tr(source, "chat.backups.unknownTime") + ")" : BACKUP_TIME_SHORT.format(instant);
      }

      private static String backupTime(CommandSource source, Instant instant) {
         return instant == null ? "(" + tr(source, "chat.backups.unknownTime") + ")" : BACKUP_TIME.format(instant);
      }

      /** The shared M12a backup service, or null (with a visible message) when this editor context has no data directory. */
      private BackupService backupService(CommandSource source) {
         BackupService backups = EditorCommand.this.browser.service().backups();
         if (backups == null) {
            EditorCommand.this.error(source, tr(source, "chat.backups.unavailable"));
         }

         return backups;
      }

      private int backupUsage(CommandSource source) {
         String root = EditorCommand.this.commandRoot(source);
         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(tr(source, "chat.backups.title"), NamedTextColor.GOLD))
               .append(Component.text(" (" + tr(source, "chat.backups.subtitle") + ")", NamedTextColor.GRAY))
         );
         if (!(source instanceof ConsoleCommandSource)) {
            source.sendMessage(
               Component.text("  ")
                  .append(control(source, "[" + tr(source, "chat.editor.menu.commands") + "]", ROOT + " backups commands", tr(source, "chat.backups.usage.commands")))
                  .append(Component.text(" "))
                  .append(control(source, "[" + tr(source, "chat.editor.menu.triggers") + "]", ROOT + " backups triggers", tr(source, "chat.backups.usage.triggers")))
                  .append(Component.text(" "))
                  .append(control(source, "[" + tr(source, "chat.button.menu") + "]", ROOT, tr(source, "chat.editor.menu.backHover")))
            );
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.usage.note"), NamedTextColor.DARK_GRAY));
            return 1;
         }

         for (String line : List.of(
            root + " backups commands [page]  - " + tr(source, "chat.backups.usage.commands"),
            root + " backups triggers [page]  - " + tr(source, "chat.backups.usage.triggers"),
            root + " backups snapshots <command|trigger> <file> [page]  - " + tr(source, "chat.backups.usage.snapshots"),
            root + " backups show <id>  - " + tr(source, "chat.backups.usage.show"),
            root + " backups restore <id>  - " + tr(source, "chat.backups.usage.restore"),
            root + " backups confirm <token> | cancel <token>  - " + tr(source, "chat.backups.usage.confirm")
         )) {
            source.sendMessage(Component.text(line, NamedTextColor.GRAY));
         }

         source.sendMessage(
            Component.text(tr(source, "chat.backups.usage.note"), NamedTextColor.DARK_GRAY)
         );
         return 1;
      }

      /** {@code editor backups commands|triggers [page]}: the backed-up files of one kind, paginated. */
      private int backupGroups(CommandSource source, DraftTarget.Kind kind, int page) {
         if (kind == null) {
            return 1;
         }

         BackupService backups = this.backupService(source);
         if (backups == null) {
            return 1;
         }

         EditorBrowser.View view;
         try {
            view = EditorCommand.this.browser.backupGroups(actor(source), kind, page, Page.DEFAULT_PAGE_SIZE);
         } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(source, Messages.render(source, e));
         }

         if (!(view instanceof EditorBrowser.BackupGroups groups)) {
            return EditorCommand.this.failure(source, view);
         }

         Page<BackupService.Group> window = groups.page();
         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(
               tr(source, "chat.backups.groups.heading", "kinds", kindTitle(source, groups.kind()), "first", window.firstIndex(), "last", window.lastIndex(), "total", window.total()),
               NamedTextColor.GOLD
            ))
         );
         if (window.isEmpty()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.list.none"), NamedTextColor.GRAY));
         }

         for (int i = 0; i < window.items().size(); i++) {
            BackupService.Group group = window.items().get(i);
            if (!(source instanceof ConsoleCommandSource)) {
               // One line: the file, how many snapshots, and the button. Newest time and file state are in the hover.
               Component name = Component.text(group.targetName(), group.targetExists() ? NamedTextColor.GOLD : NamedTextColor.YELLOW)
                  .hoverEvent(HoverEvent.showText(Component.text(
                     tr(source, "chat.backups.groups.newest", "time", backupTime(source, group.newest())) + "\n" + tr(source, group.targetExists() ? "chat.backups.groups.present" : "chat.backups.groups.deleted"),
                     NamedTextColor.GRAY
                  )));
               source.sendMessage(
                  Component.text("  ", NamedTextColor.WHITE).append(name)
                     .append(Component.text(" " + tr(source, "chat.backups.groups.count", "count", group.count()) + (group.targetExists() ? "" : " (" + tr(source, "chat.backups.groups.deleted") + ")"), NamedTextColor.GRAY))
                     .append(Component.text(" "))
                     .append(control(source, "[" + tr(source, "chat.button.snapshots") + "]", ROOT + " backups snapshots " + singular(groups.kind()) + " " + group.targetName(), tr(source, "chat.backups.groups.snapshotsHover")))
               );
               continue;
            }

            source.sendMessage(
               Component.text("  " + (window.firstIndex() + i) + ". ", NamedTextColor.DARK_GRAY)
                  .append(Component.text(group.targetName(), NamedTextColor.GOLD))
                  .append(Component.text("  |  " + tr(source, "chat.backups.groups.count", "count", group.count()) + "  |  " + tr(source, "chat.backups.groups.newest", "time", backupTime(source, group.newest())), NamedTextColor.GRAY))
                  .append(
                     Component.text(
                        "  |  " + tr(source, group.targetExists() ? "chat.backups.groups.present" : "chat.backups.groups.deleted"),
                        group.targetExists() ? NamedTextColor.GREEN : NamedTextColor.YELLOW
                     )
                  )
            );
            source.sendMessage(
               Component.text("      ", NamedTextColor.WHITE)
                  .append(control(
                     source, "[" + tr(source, "chat.button.snapshots") + "]", ROOT + " backups snapshots " + singular(groups.kind()) + " " + group.targetName(), tr(source, "chat.backups.groups.snapshotsHover")
                  ))
            );
         }

         this.backupPager(source, () -> ROOT + " backups " + pluralPath(kind), window);
         if (!(source instanceof ConsoleCommandSource)) {
            source.sendMessage(Component.text("  ").append(control(source, "[" + tr(source, "chat.button.back") + "]", ROOT + " backups", tr(source, "chat.backups.backRootHover"))));
            return 1;
         }

         source.sendMessage(Component.text(tr(source, "chat.backups.groups.hint"), NamedTextColor.DARK_GRAY));
         return 1;
      }

      /** {@code editor backups snapshots <kind> <file> [page]}: the retained snapshots of one file, newest first. */
      private int backupSnapshots(CommandSource source, DraftTarget.Kind kind, String targetName, int page) {
         if (kind == null) {
            return 1;
         }

         BackupService backups = this.backupService(source);
         if (backups == null) {
            return 1;
         }

         EditorBrowser.View view;
         try {
            view = EditorCommand.this.browser.backupSnapshots(actor(source), kind, targetName, page, Page.DEFAULT_PAGE_SIZE);
         } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(source, Messages.render(source, e));
         }

         if (!(view instanceof EditorBrowser.BackupSnapshots snapshots)) {
            return EditorCommand.this.failure(source, view);
         }

         Page<BackupService.Backup> window = snapshots.page();
         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(
               tr(source, "chat.backups.list.heading", "file", snapshots.targetName(), "first", window.firstIndex(), "last", window.lastIndex(), "total", window.total()),
               NamedTextColor.GOLD
            ))
         );
         if (window.isEmpty()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.list.none"), NamedTextColor.GRAY));
         }

         for (int i = 0; i < window.items().size(); i++) {
            BackupService.Backup backup = window.items().get(i);
            String status = tr(source, backup.targetExists() ? "chat.backups.list.overwrite" : "chat.backups.list.recreate");
            if (!(source instanceof ConsoleCommandSource)) {
               Component time = Component.text(backupTimeShort(source, backup.timestamp()), NamedTextColor.WHITE)
                  .hoverEvent(HoverEvent.showText(Component.text(backupTime(source, backup.timestamp()) + "\n" + tr(source, "chat.backups.bytes", "size", backup.sizeBytes()) + "\n" + status, NamedTextColor.GRAY)));
               Component row = Component.text("  ", NamedTextColor.WHITE).append(time).append(Component.text(" "))
                  .append(control(source, "[" + tr(source, "chat.button.inspect") + "]", ROOT + " backups show " + backup.id(), tr(source, "chat.backups.inspectHover")));
               if (snapshots.canEdit() && backup.restorable()) {
                  row = row.append(Component.text(" ")).append(control(source, "[" + tr(source, "chat.button.restore") + "]", ROOT + " backups restore " + backup.id(), tr(source, "chat.backups.restoreHover")));
               }

               source.sendMessage(row);
               if (!backup.restorable()) {
                  source.sendMessage(Component.text("    " + tr(source, "chat.backups.list.unavailable", "reason", Messages.render(source, backup.unavailableText())), NamedTextColor.YELLOW));
               }

               continue;
            }

            source.sendMessage(
               Component.text("  " + (window.firstIndex() + i) + ". ", NamedTextColor.DARK_GRAY)
                  .append(Component.text(backupTime(source, backup.timestamp()), NamedTextColor.WHITE))
                  .append(Component.text("  |  " + tr(source, "chat.backups.bytes", "size", backup.sizeBytes()) + "  |  " + status, NamedTextColor.GRAY))
            );
            if (!backup.restorable()) {
               source.sendMessage(Component.text("      " + tr(source, "chat.backups.list.unavailable", "reason", Messages.render(source, backup.unavailableText())), NamedTextColor.YELLOW));
            }

            Component actions = Component.text("      ", NamedTextColor.WHITE)
               .append(control(source, "[" + tr(source, "chat.button.inspect") + "]", ROOT + " backups show " + backup.id(), tr(source, "chat.backups.inspectHover")));
            if (snapshots.canEdit() && backup.restorable()) {
               actions = actions
                  .append(Component.text("  ", NamedTextColor.WHITE))
                  .append(control(source, "[" + tr(source, "chat.button.restore") + "]", ROOT + " backups restore " + backup.id(), tr(source, "chat.backups.restoreHover")));
            }

            source.sendMessage(actions);
         }

         this.backupPager(source, () -> ROOT + " backups snapshots " + singular(kind) + " " + targetName, window);
         if (!(source instanceof ConsoleCommandSource)) {
            source.sendMessage(Component.text("  ").append(control(source, "[" + tr(source, "chat.button.back") + "]", ROOT + " backups " + pluralPath(kind), tr(source, "chat.backups.backFilesHover"))));
         }

         return 1;
      }

      /** {@code editor backups show <id>}: inspect one snapshot without writing anything. */
      private int backupShow(CommandSource source, String id) {
         BackupService backups = this.backupService(source);
         if (backups == null) {
            return 1;
         }

         EditorBrowser.View view;
         try {
            view = EditorCommand.this.browser.backupInspect(actor(source), id);
         } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(source, Messages.render(source, e));
         }

         if (!(view instanceof EditorBrowser.BackupInspect inspect)) {
            return EditorCommand.this.failure(source, view);
         }

         BackupService.Preview preview = inspect.preview();
         BackupService.Backup backup = preview.backup();
         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(tr(source, "chat.backups.show.heading", "id", backup.id()), NamedTextColor.GOLD))
               .append(Component.text("  (" + backup.snapshotName() + ")", NamedTextColor.GRAY))
         );
         source.sendMessage(Component.text("  " + tr(source, "chat.backups.show.target", "path", backup.targetPath()), NamedTextColor.AQUA));
         source.sendMessage(Component.text("  " + tr(source, "chat.backups.show.time", "time", backupTime(source, backup.timestamp()), "size", backup.sizeBytes()), NamedTextColor.AQUA));
         source.sendMessage(
            Component.text("  " + tr(source, "chat.backups.effect") + " ", NamedTextColor.AQUA).append(Component.text(
               preview.operation() == BackupService.Operation.RECREATE
                  ? tr(source, "chat.backups.show.recreate", "path", backup.targetPath())
                  : tr(source, "chat.backups.show.overwrite"),
               NamedTextColor.WHITE
            ))
         );
         if (preview.privileged()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.privileged", "permission", EditorPermission.PRIVILEGED), NamedTextColor.YELLOW));
         }

         if (!backup.restorable()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.show.notRestorable", "reason", Messages.render(source, backup.unavailableText())), NamedTextColor.YELLOW));
         }

         source.sendMessage(Component.text(
            "  " + tr(source, preview.wouldBeAccepted() ? "chat.backups.show.valid" : "chat.backups.show.invalid"),
            preview.wouldBeAccepted() ? NamedTextColor.GREEN : NamedTextColor.RED
         ));
         if (!preview.wouldBeAccepted()) {
            this.sendProblems(source, preview.validation());
         }

         this.sendBackupDiff(source, preview);
         Component actions = Component.text("  ", NamedTextColor.WHITE)
            .append(control(source, "[" + tr(source, "chat.button.back") + "]", ROOT + " backups snapshots " + singular(backup.kind()) + " " + backup.targetName(), tr(source, "chat.backups.backHover")));
         if (inspect.canEdit() && backup.restorable() && preview.wouldBeAccepted()) {
            actions = actions
               .append(Component.text("  ", NamedTextColor.WHITE))
               .append(control(source, "[" + tr(source, "chat.button.restore") + "]", ROOT + " backups restore " + backup.id(), tr(source, "chat.backups.restoreHover")));
         }

         source.sendMessage(actions);
         return 1;
      }

      /** {@code editor backups restore <id>}: deliberately start a restore and show the destructive review. */
      private int backupRestore(CommandSource source, String id) {
         BackupService backups = this.backupService(source);
         if (backups == null) {
            return 1;
         }

         BackupService.TicketResult result;
         try {
            result = backups.beginRestore(actor(source), id);
         } catch (EditorService.EditorPermissionException e) {
            return EditorCommand.this.error(source, Messages.render(source, e));
         }

         if (result instanceof BackupService.Refused refused) {
            return EditorCommand.this.error(source, Messages.render(source, refused.text()));
         }

         BackupService.Issued issued = (BackupService.Issued) result;
         this.sendRestoreReview(source, issued.preview(), issued.ticket(), false);
         return 1;
      }

      /**
       * {@code editor backups confirm <token>}: the first press advances the review token to the confirmation stage and
       * re-shows the destructive summary; the confirmation token then performs the restore. A replayed, expired,
       * cross-admin or wrong-stage token is refused by the shared service.
       */
      private int backupConfirm(CommandSource source, String token) {
         BackupService backups = this.backupService(source);
         if (backups == null) {
            return 1;
         }

         EditorActor actor = actor(source);
         boolean atConfirmStage = backups.pending(actor)
            .filter(pending -> pending.token().equals(token) && pending.stage() == BackupService.Stage.CONFIRM)
            .isPresent();
         if (atConfirmStage) {
            BackupService.RestoreResult result;
            try {
               result = backups.restore(actor, token);
            } catch (EditorService.EditorPermissionException e) {
               return EditorCommand.this.error(source, Messages.render(source, e));
            }

            return this.renderRestoreResult(source, result);
         }

         BackupService.TicketResult advanced;
         try {
            advanced = backups.advance(actor, token);
         } catch (EditorService.EditorPermissionException e) {
            return EditorCommand.this.error(source, Messages.render(source, e));
         }

         if (advanced instanceof BackupService.Refused refused) {
            return EditorCommand.this.error(source, Messages.render(source, refused.text()));
         }

         BackupService.Ticket ticket = ((BackupService.Issued) advanced).ticket();
         Optional<BackupService.Preview> preview;
         try {
            preview = backups.preview(actor, ticket.backupId());
         } catch (Exception e) {
            return EditorCommand.this.error(source, tr(source, "chat.backups.reread", "reason", Messages.render(source, e)));
         }

         if (preview.isEmpty()) {
            return EditorCommand.this.error(source, tr(source, "chat.backups.gone"));
         }

         this.sendRestoreReview(source, preview.get(), ticket, true);
         return 1;
      }

      /** {@code editor backups cancel <token>}: discard exactly the pending restore this token names. */
      private int backupCancel(CommandSource source, String token) {
         BackupService backups = this.backupService(source);
         if (backups == null) {
            return 1;
         }

         boolean cancelled = backups.cancel(actor(source), token);
         source.sendMessage(
            Usefuls.PREFIX.append(
               cancelled
                  ? Component.text(tr(source, "chat.backups.cancelled"), NamedTextColor.WHITE)
                  : Component.text(tr(source, "chat.backups.noPending"), NamedTextColor.GRAY)
            )
         );
         return 1;
      }

      private void sendRestoreReview(CommandSource source, BackupService.Preview preview, BackupService.Ticket ticket, boolean confirmed) {
         BackupService.Backup backup = preview.backup();
         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(
               tr(source, confirmed ? "chat.backups.review.confirmHeading" : "chat.backups.review.heading", "path", backup.targetPath(), "time", backupTime(source, backup.timestamp())),
               confirmed ? NamedTextColor.YELLOW : NamedTextColor.GOLD
            ))
         );
         source.sendMessage(Component.text("  " + tr(source, "chat.backups.review.snapshot", "name", backup.snapshotName(), "size", backup.sizeBytes(), "id", backup.id()), NamedTextColor.GRAY));
         source.sendMessage(
            Component.text("  " + tr(source, "chat.backups.effect") + " " + (preview.operation() == BackupService.Operation.RECREATE
               ? tr(source, "chat.backups.review.recreate", "path", backup.targetPath())
               : tr(source, "chat.backups.review.overwrite")), NamedTextColor.GRAY)
         );
         if (preview.privileged()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.privileged", "permission", EditorPermission.PRIVILEGED), NamedTextColor.YELLOW));
         }

         if (!preview.wouldBeAccepted()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.review.revalidated"), NamedTextColor.RED));
            this.sendProblems(source, preview.validation());
         }

         this.sendBackupDiff(source, preview);
         Component controls = Component.text("  ", NamedTextColor.WHITE)
            .append(control(
               source,
               "[" + tr(source, confirmed ? "chat.button.confirmRestore" : "chat.button.review") + "]",
               ROOT + " backups confirm " + ticket.token(),
               tr(source, confirmed ? "chat.backups.review.confirmHover" : "chat.backups.review.reviewHover")
            ))
            .append(Component.text("  ", NamedTextColor.WHITE))
            .append(control(source, "[" + tr(source, "chat.button.cancel") + "]", ROOT + " backups cancel " + ticket.token(), tr(source, "chat.backups.review.cancelHover")).color(source instanceof ConsoleCommandSource ? NamedTextColor.AQUA : NamedTextColor.RED));
         source.sendMessage(controls);
         if (!confirmed) {
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.review.second"), NamedTextColor.DARK_GRAY));
         }
      }

      private void sendBackupDiff(CommandSource source, BackupService.Preview preview) {
         if (preview.operation() == BackupService.Operation.RECREATE) {
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.diff.missing"), NamedTextColor.AQUA));
            return;
         }

         if (preview.diffUnavailable()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.diff.tooLarge"), NamedTextColor.AQUA));
            return;
         }

         if (preview.diff().isEmpty()) {
            source.sendMessage(Component.text("  " + tr(source, "chat.backups.diff.none"), NamedTextColor.AQUA));
            return;
         }

         source.sendMessage(Component.text("  " + tr(source, "chat.backups.diff.heading", "added", preview.added(), "removed", preview.removed()), NamedTextColor.AQUA));
         for (BackupService.DiffLine line : preview.diff()) {
            NamedTextColor colour = line.op() == '+' ? NamedTextColor.GREEN : line.op() == '-' ? NamedTextColor.RED : NamedTextColor.GRAY;
            source.sendMessage(Component.text("    " + line.op() + " " + line.text(), colour));
         }

         if (preview.diffTruncated()) {
            source.sendMessage(Component.text("    ... (" + tr(source, "chat.backups.diff.truncated") + ")", NamedTextColor.DARK_GRAY));
         }
      }

      private int renderRestoreResult(CommandSource source, BackupService.RestoreResult result) {
         if (result.restored()) {
            String recovery = result.recoveryBackup() == null ? tr(source, "chat.backups.result.noPrevious") : tr(source, "chat.backups.result.safety", "backup", result.recoveryBackup());
            source.sendMessage(
               Usefuls.PREFIX.append(Component.text(
                  tr(source, result.recreated() ? "chat.backups.result.recreated" : "chat.backups.result.restored", "path", result.targetPath(), "time", backupTime(source, result.snapshotTimestamp())),
                  NamedTextColor.GREEN
               )).append(Component.text("  " + recovery + ".", NamedTextColor.GRAY))
            );
            this.backupNav(source);
            return 1;
         }

         source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.backups.result.refused", "status", result.status(), "reason", Messages.render(source, result.text())), NamedTextColor.RED)));
         this.sendProblems(source, result.problems());
         if (!(source instanceof ConsoleCommandSource)) {
            this.backupNav(source);
            return 1;
         }

         source.sendMessage(Component.text("  " + tr(source, "chat.backups.result.unchanged", "command", EditorCommand.this.commandRoot(source) + " backups commands | triggers"), NamedTextColor.DARK_GRAY));
         return 1;
      }

      /** Back to the backup list and to the menu, after a restore finished or was refused. */
      private void backupNav(CommandSource source) {
         if (source instanceof ConsoleCommandSource) {
            return;
         }

         source.sendMessage(
            Component.text("  ")
               .append(control(source, "[" + tr(source, "chat.editor.menu.backups") + "]", ROOT + " backups", tr(source, "chat.backups.backRootHover")))
               .append(Component.text(" "))
               .append(control(source, "[" + tr(source, "chat.button.menu") + "]", ROOT, tr(source, "chat.editor.menu.backHover")))
         );
      }

      private void sendProblems(CommandSource source, Problems problems) {
         if (problems == null) {
            return;
         }

         int shown = 0;
         for (var entry : problems.entries()) {
            if (shown++ >= 8) {
               source.sendMessage(Component.text("    " + tr(source, "chat.editor.andMore"), NamedTextColor.GRAY));
               break;
            }

            boolean isError = entry.level() == Problems.Level.ERROR;
            source.sendMessage(Component.text("    " + (isError ? "ERROR " : "WARN ") + Messages.render(source, entry), isError ? NamedTextColor.RED : NamedTextColor.YELLOW));
         }
      }

      private void backupPager(CommandSource source, java.util.function.Supplier<String> base, Page<?> window) {
         Component footer = Component.text("");
         if (window.hasPrevious()) {
            footer = footer.append(control(source, "[< " + tr(source, "chat.editor.list.prev") + "]", base.get() + " " + (window.page() - 1), tr(source, "chat.editor.list.prevHover")));
         }

         footer = footer.append(Component.text("  " + tr(source, "chat.editor.list.page", "page", window.page(), "pages", window.pages()) + "  ", NamedTextColor.DARK_GRAY));
         if (window.hasNext()) {
            footer = footer.append(control(source, "[" + tr(source, "chat.editor.list.next") + " >]", base.get() + " " + (window.page() + 1), tr(source, "chat.editor.list.nextHover")));
         }

         source.sendMessage(footer);
      }

   }


   // ---- M8d trigger editor ----

   private void sendFeedback(CommandSource source, List<EditorFeedback> feedback) {
      int shown = 0;
      for (EditorFeedback row : feedback) {
         if (shown++ >= 8) {
            source.sendMessage(Component.text("  " + tr(source, "chat.editor.andMoreCount", "count", feedback.size() - 8), NamedTextColor.GRAY));
            break;
         }

         source.sendMessage(
            Component.text("  " + (row.isError() ? "ERROR" : "WARN") + " ", row.isError() ? NamedTextColor.RED : NamedTextColor.YELLOW)
               .append(Component.text((row.file() == null ? "" : row.file() + " > ") + (row.definition() == null ? "" : row.definition() + ": "), NamedTextColor.DARK_GRAY))
               .append(Component.text(feedbackText(source, row), NamedTextColor.WHITE))
         );
      }
   }

   private int failure(CommandSource source, EditorBrowser.View view) {
      if (view instanceof EditorBrowser.Failure failure) {
         return this.error(source, Messages.render(source, failure.text()));
      }

      return this.error(source, tr(source, "chat.editor.noView"));
   }

   private int error(CommandSource source, String message) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(message, NamedTextColor.RED)));
      return 1;
   }

   /** Routes carved out of the main chat dispatch for the M8d trigger editor. error/failure/sendFeedback stay on
    *  EditorCommand itself since the general operate()/setEnabled() flow uses them too. */
   private final class TriggerRoutes {
      private int triggerForm(CommandSource source, String name) {
         EditorActor actor = actor(source);
         TriggerEditor editor;
         try {
            editor = EditorCommand.this.browser.trigger(actor, name);
         } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
            return EditorCommand.this.error(source, Messages.render(source, e));
         }

         TriggerEditor.Form form = editor.form();
         if (!(source instanceof ConsoleCommandSource)) {
            return this.triggerScreen(source, name, form);
         }

         source.sendMessage(
            Usefuls.PREFIX
               .append(Component.text(tr(source, "chat.trigger.heading", "name", name), NamedTextColor.GOLD))
               .append(Component.text("  " + tr(source, "chat.trigger.events", "events", form.events().isEmpty() ? "(" + tr(source, "chat.editor.list.none") + ")" : String.join(", ", form.events())), NamedTextColor.AQUA))
               .append(Component.text("  " + tr(source, "chat.trigger.scope", "scope", form.proxyWide() ? "proxy" : "player"), NamedTextColor.GRAY))
         );

         for (var entry : form.values().entrySet()) {
            source.sendMessage(Component.text("  " + entry.getKey() + ": ", NamedTextColor.AQUA).append(Component.text(entry.getValue(), NamedTextColor.WHITE)));
         }

         if (form.conditions() != null) {
            source.sendMessage(Component.text("  conditions: ", NamedTextColor.AQUA).append(Component.text(ConditionTree.describe(form.conditions()), NamedTextColor.WHITE)));
         }

         if (form.proxyConditions() != null) {
            source.sendMessage(Component.text("  proxy_conditions: ", NamedTextColor.AQUA).append(Component.text(ConditionTree.describe(form.proxyConditions()), NamedTextColor.WHITE)));
         }

         if (!form.hiddenFields().isEmpty()) {
            List<String> hidden = new ArrayList<>();
            for (TriggerSchema.Field field : form.hiddenFields()) {
               hidden.add(field.name().toLowerCase(Locale.ROOT));
            }

            source.sendMessage(Component.text("  " + tr(source, "chat.trigger.notApplicable", "fields", String.join(", ", hidden)), NamedTextColor.DARK_GRAY));
         }

         source.sendMessage(Component.text("  " + tr(source, "chat.trigger.editField") + " " + EditorCommand.this.commandRoot(source) + " trigger " + name + " set <field> <value>", NamedTextColor.GRAY));
         source.sendMessage(Component.text("  " + tr(source, "chat.trigger.conditions") + " " + EditorCommand.this.commandRoot(source) + " trigger " + name + " condition add <path> <type> <value> | remove <path> | group <path> <all|any|not> | clear", NamedTextColor.GRAY));
         source.sendMessage(Component.text("  " + tr(source, "chat.trigger.proxyConditions") + " " + EditorCommand.this.commandRoot(source) + " trigger " + name + " proxy add <path> online_players <value> | remove <path> | group <path> <all|any|not> | clear", NamedTextColor.GRAY));
         source.sendMessage(Component.text("  ").append(control(source, "[" + tr(source, "chat.button.flow") + "]", ROOT + " flow trigger " + name, tr(source, "chat.editor.flowmap.buttonHover"))));
         source.sendMessage(Component.text("  " + tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY).append(control(source, "[" + kindTitle(source, DraftTarget.Kind.TRIGGER) + "]", ROOT + " triggers", tr(source, "chat.editor.backHover"))));
         return 1;
      }

      /**
       * M14: a player's trigger editor. Every setting is one {@code key: value} line (help in the hover, click to type a
       * new value), conditions are a numbered list with Remove buttons, and the action lists are buttons, so no syntax has
       * to be remembered. The console keeps the typed form above.
       */
      private int triggerScreen(CommandSource source, String name, TriggerEditor.Form form) {
         String base = ROOT + " trigger " + name;
         source.sendMessage(
            Usefuls.PREFIX
               .append(Component.text(tr(source, "chat.trigger.heading", "name", name), NamedTextColor.GOLD))
               .append(Component.text("  " + tr(source, "chat.trigger.scope", "scope", form.proxyWide() ? "proxy" : "player"), NamedTextColor.GRAY))
         );

         for (TriggerSchema.Field field : form.shownFields()) {
            if (field == TriggerSchema.Field.CONDITIONS || field == TriggerSchema.Field.PROXY_CONDITIONS) {
               continue;
            }

            String key = field.name().toLowerCase(Locale.ROOT);
            String stored = field == TriggerSchema.Field.ON ? String.join(", ", form.events())
               : field == TriggerSchema.Field.SCOPE ? form.scope() == null ? "" : form.scope()
               : form.values().getOrDefault(key, "");
            boolean unset = stored.isBlank();
            String hover = TriggerSchema.help(field) + "\n" + tr(source, "chat.editor.form.fieldHover");
            Component line = Component.text("  " + key + ": ", NamedTextColor.AQUA)
               .append(Component.text(unset ? "(" + tr(source, "chat.editor.unset") + ")" : stored, unset ? NamedTextColor.DARK_GRAY : NamedTextColor.WHITE))
               .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)))
               .clickEvent(ClickEvent.suggestCommand(base + " set " + key + " "));
            if (field == TriggerSchema.Field.ONCE) {
               boolean on = stored.equalsIgnoreCase("true");
               line = line.append(Component.text(" ")).append(control(source, "[" + tr(source, "chat.button.toggle") + "]", base + " set once " + !on, tr(source, "chat.trigger.toggleHover")));
            } else if (field == TriggerSchema.Field.SCOPE && !form.events().isEmpty()) {
               String other = form.proxyWide() ? "player" : "proxy";
               line = line.append(Component.text(" ")).append(control(source, "[" + other + "]", base + " set scope " + other, tr(source, "chat.trigger.scopeHover", "scope", other)));
            }

            source.sendMessage(line);
         }

         boolean showPlayer = form.shownFields().contains(TriggerSchema.Field.CONDITIONS);
         boolean showProxy = form.shownFields().contains(TriggerSchema.Field.PROXY_CONDITIONS);
         if (showPlayer) {
            this.conditionBlock(source, base, "condition", false, form.conditions());
         }

         if (showProxy) {
            this.conditionBlock(source, base, "proxy", true, form.proxyConditions());
         }

         if (!form.hiddenFields().isEmpty()) {
            List<String> hidden = new ArrayList<>();
            for (TriggerSchema.Field field : form.hiddenFields()) {
               hidden.add(field.name().toLowerCase(Locale.ROOT));
            }

            // Which settings do not apply is a detail: a count on the line, the names in the hover.
            source.sendMessage(
               Component.text("  " + tr(source, "chat.trigger.notApplicableCount", "count", hidden.size()), NamedTextColor.DARK_GRAY)
                  .hoverEvent(HoverEvent.showText(Component.text(tr(source, "chat.trigger.notApplicable", "fields", String.join(", ", hidden)), NamedTextColor.GRAY)))
            );
         }

         source.sendMessage(
            Component.text("  ")
               .append(control(source, "[" + tr(source, "chat.button.actions") + "]", ROOT + " actions trigger " + name, tr(source, "chat.trigger.actionsHover")))
               .append(Component.text(" "))
               .append(control(source, "[" + tr(source, "chat.button.onFail") + "]", ROOT + " actions trigger.on_failure " + name, tr(source, "chat.trigger.onFailHover")))
               .append(Component.text(" "))
               .append(control(source, "[" + tr(source, "chat.button.onError") + "]", ROOT + " actions trigger.on_error " + name, tr(source, "chat.trigger.onErrorHover")))
         );
         source.sendMessage(
            Component.text("  ")
               .append(control(source, "[" + tr(source, "chat.button.flow") + "]", ROOT + " flow trigger " + name, tr(source, "chat.editor.flowmap.buttonHover")))
               .append(Component.text(" "))
               .append(control(source, "[" + tr(source, "chat.button.show") + "]", ROOT + " show trigger " + name, tr(source, "chat.editor.form.showHover")))
               .append(Component.text("   " + tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY))
               .append(control(source, "[" + kindTitle(source, DraftTarget.Kind.TRIGGER) + "]", ROOT + " triggers", tr(source, "chat.editor.backHover")))
         );
         return 1;
      }

      /** One condition tree: a numbered line per top-level condition with Remove, then Add and Clear. */
      private void conditionBlock(CommandSource source, String base, String branch, boolean proxy, List<ConditionTree> nodes) {
         source.sendMessage(Component.text("  " + tr(source, proxy ? "chat.trigger.proxyConditions" : "chat.trigger.conditions"), NamedTextColor.AQUA));
         if (nodes == null) {
            source.sendMessage(Component.text("    (" + tr(source, "chat.trigger.notSet") + ")", NamedTextColor.DARK_GRAY));
         } else if (nodes.isEmpty()) {
            source.sendMessage(Component.text("    " + tr(source, "chat.editor.flowmap.always"), NamedTextColor.GRAY));
         } else {
            for (int i = 0; i < nodes.size(); i++) {
               source.sendMessage(
                  Component.text("    " + i + "  ", NamedTextColor.DARK_GRAY)
                     .append(Component.text(flowCut(ConditionTree.describe(List.of(nodes.get(i))), false), NamedTextColor.WHITE))
                     .append(Component.text(" "))
                     .append(control(source, "[" + tr(source, "chat.button.remove") + "]", base + " " + branch + " remove " + i, tr(source, "chat.trigger.removeHover")).color(NamedTextColor.RED))
               );
            }
         }

         ConditionRegistry.Scope scope = proxy ? ConditionRegistry.Scope.PROXY : ConditionRegistry.Scope.PLAYER;
         String types = String.join(", ", EditorCommand.this.browser.registries().conditions().leafIds(scope));
         Component row = Component.text("    ")
            .append(promptControl(source, "[" + tr(source, "chat.button.add") + "]", base + " " + branch + " add root", tr(source, "chat.trigger.addHover", "types", types)));
         if (nodes != null && !nodes.isEmpty()) {
            row = row.append(Component.text(" ")).append(control(source, "[" + tr(source, "chat.button.clear") + "]", base + " " + branch + " clear", tr(source, "chat.trigger.clearHover")).color(NamedTextColor.RED));
         }

         source.sendMessage(row);
      }

      private int triggerSet(CommandSource source, String name, String field, String value) {
         return EditorCommand.this.operate(source, actor(source), () -> applyField(source, EditorCommand.this.browser.trigger(actor(source), name), field, value), tr(source, "chat.editor.op.updateTrigger", "name", name));
      }

      private int triggerUnset(CommandSource source, String name, String field) {
         return EditorCommand.this.operate(source, actor(source), () -> EditorCommand.this.browser.trigger(actor(source), name).removeField(normaliseField(field)), tr(source, "chat.editor.op.updateTrigger", "name", name));
      }

      private EditorBrowser.Operation applyField(CommandSource source, TriggerEditor editor, String rawField, String value) {
         String field = normaliseField(rawField);
         return switch (field) {
            case "on", "event" -> editor.setEvents(split(value));
            case "scope" -> editor.setScope(value.equalsIgnoreCase("clear") ? null : value);
            case "from" -> editor.setFrom(split(value));
            case "to" -> editor.setTo(split(value));
            case "commands" -> editor.setCommands(split(value));
            case "cancel" -> editor.setCancel(parseBoolean(source, value));
            case "arguments" -> editor.setArguments(parseBoolean(source, value));
            case "pack_status" -> editor.setPackStatus(split(value));
            case "once" -> editor.setOnce(parseBoolean(source, value));
            case "max_times" -> editor.setMaxTimes(parseInt(source, value, "max_times"));
            case "cooldown" -> editor.setCooldown(value);
            case "every" -> editor.setEvery(value);
            case "start" -> editor.setStart(value);
            case "at" -> editor.setScheduleTimes(split(value));
            case "days" -> editor.setScheduleDays(split(value));
            case "timezone" -> editor.setTimezone(value);
            case "then" -> editor.setThen(value.equalsIgnoreCase("clear") ? List.of() : split(value));
            default -> throw new EditorBrowser.EditorOperationException(
               tr(source, "chat.trigger.unknownField", "field", field, "fields", "on, scope, from, to, commands, cancel, arguments, pack_status, once, max_times, cooldown, every, start, at, days, timezone, then")
            );
         };
      }

      /** {@code set <path> <type> <value>}: replaces the condition at an existing path in place. */
      private LiteralArgumentBuilder<CommandSource> conditionLeafBranch(String literal, boolean proxy) {
         return LiteralArgumentBuilder.<CommandSource>literal(literal)
            .then(
               RequiredArgumentBuilder.<CommandSource, String>argument("path", StringArgumentType.word())
                  .then(
                     RequiredArgumentBuilder.<CommandSource, String>argument("type", StringArgumentType.word())
                        .then(
                           RequiredArgumentBuilder.<CommandSource, String>argument("value", StringArgumentType.greedyString())
                              .executes(context -> this.conditionMutate(
                                 context.getSource(),
                                 StringArgumentType.getString(context, "name"),
                                 proxy,
                                 literal,
                                 StringArgumentType.getString(context, "path"),
                                 StringArgumentType.getString(context, "type"),
                                 StringArgumentType.getString(context, "value")
                              ))
                        )
                  )
            );
      }

      private int conditionMutate(CommandSource source, String name, boolean proxy, String action, String path, String type, String value) {
         EditorActor actor = actor(source);
         return EditorCommand.this.operate(source, actor, () -> {
            TriggerEditor editor = EditorCommand.this.browser.trigger(actor, name);
            List<Integer> indices = ConditionTree.parsePath(path);
            if (indices == null) {
               throw new EditorBrowser.EditorOperationException(tr(source, "chat.trigger.badPath", "path", path));
            }

            List<ConditionTree> tree = proxy ? editor.proxyConditions() : editor.conditions();
            return switch (action) {
               case "clear" -> proxy ? editor.clearProxyConditions() : editor.clearConditions();
               case "remove" -> proxy ? editor.removeProxyCondition(tree, indices) : editor.removeCondition(tree, indices);
               case "group" -> proxy ? editor.addProxyConditionGroup(tree, indices, type) : editor.addConditionGroup(tree, indices, type);
               case "add" -> {
                  ConditionTree leaf = conditionLeaf(type, value, proxy);
                  yield proxy ? editor.addProxyCondition(tree, indices, leaf) : editor.addCondition(tree, indices, leaf);
               }
               case "set" -> {
                  ConditionTree leaf = conditionLeaf(type, value, proxy);
                  yield proxy ? editor.setProxyCondition(tree, indices, leaf) : editor.setCondition(tree, indices, leaf);
               }
               default -> throw new EditorBrowser.EditorOperationException(tr(source, "chat.trigger.unknownAction", "action", action));
            };
         }, tr(source, proxy ? "chat.editor.op.updateProxyConditions" : "chat.editor.op.updateConditions", "name", name));
      }

      /** Builds a leaf condition from a chat value with the registry's grammar; the parser still validates the result. */
      private ConditionTree conditionLeaf(String rawType, String value, boolean proxy) {
         String type = normaliseField(rawType);
         ConditionRegistry.Scope scope = proxy ? ConditionRegistry.Scope.PROXY : ConditionRegistry.Scope.PLAYER;
         try {
            return ConditionTree.leaf(type, EditorCommand.this.browser.registries().conditions().decode(scope, type, value));
         } catch (IllegalArgumentException e) {
            throw EditorBrowser.EditorOperationException.of(e);
         }
      }

      private List<String> split(String value) {
         List<String> parts = new ArrayList<>();
         for (String part : value.split("[,\\s]+")) {
            if (!part.isBlank()) {
               parts.add(part.trim());
            }
         }

         return parts;
      }

      private boolean parseBoolean(CommandSource source, String value) {
         String text = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
         if (text.equals("true") || text.equals("yes") || text.equals("on")) {
            return true;
         }

         if (text.equals("false") || text.equals("no") || text.equals("off")) {
            return false;
         }

         throw new EditorBrowser.EditorOperationException(tr(source, "chat.trigger.notBoolean", "value", value));
      }

      private int parseInt(CommandSource source, String value, String field) {
         try {
            return Integer.parseInt(value.trim());
         } catch (NumberFormatException e) {
            throw new EditorBrowser.EditorOperationException(tr(source, "chat.trigger.notWhole", "value", value, "field", field));
         }
      }

      private static String normaliseField(String field) {
         return field == null ? "" : field.trim().toLowerCase(Locale.ROOT).replace('-', '_');
      }
   }


   // ---- M14: the simple visualised flow ----------------------------------------------------------------

   /** The longest a flow line is drawn before it is cut with an ellipsis (a chat line is about 53 characters wide). */
   private static final int FLOW_TEXT_WIDTH = 38;

   private static String flowCut(String text, boolean console) {
      if (text.length() <= FLOW_TEXT_WIDTH) {
         return text;
      }

      return text.substring(0, FLOW_TEXT_WIDTH - 1) + (console ? "..." : "\u2026");
   }

   /** Routes carved out of the main chat dispatch for the M14 visualised flow. */
   private final class FlowRoutes {
      /**
       * {@code editor flow <kind> <name>}: the stages of one saved definition and the triggers it is chained to. Read-only:
       * it opens no draft and runs nothing. A player gets arrows and clickable names; the console gets plain ASCII.
       */
      private int flowMap(CommandSource source, DraftTarget.Kind kind, String name) {
         EditorBrowser.View view = EditorCommand.this.browser.flowMap(EditorCommand.this.actor(source), kind, name);
         if (!(view instanceof EditorBrowser.FlowMapView map)) {
            return EditorCommand.this.failure(source, view);
         }

         FlowMap.Flow flow = map.flow();
         boolean console = source instanceof ConsoleCommandSource;
         if (!flow.readable()) {
            return EditorCommand.this.error(source, tr(source, "chat.editor.flowmap.unreadable"));
         }

         source.sendMessage(
            Usefuls.PREFIX
               .append(Component.text(tr(source, "chat.editor.flowmap.title", "name", flow.name()), NamedTextColor.GOLD))
               .append(Component.text(" " + kindWord(source, kind), NamedTextColor.GRAY))
               .append(Component.text(" " + (flow.enabled() ? tr(source, "chat.button.stateOn") : tr(source, "chat.button.stateOff")), flow.enabled() ? NamedTextColor.GREEN : NamedTextColor.RED))
         );

         String down = console ? "    |" : "    \u25BC";
         boolean first = true;
         if (!flow.startedBy().isEmpty()) {
            source.sendMessage(this.flowHeader(source, console ? "<-" : "\u2190", "chat.editor.flowmap.from", "chat.editor.flowmap.fromHover", NamedTextColor.AQUA));
            for (FlowMap.Link link : flow.startedBy()) {
               source.sendMessage(this.flowLink(source, link, false));
            }

            source.sendMessage(Component.text(down, NamedTextColor.DARK_GRAY));
         }

         List<FlowMap.Stage> stages = flow.stages();
         for (int i = 0; i < stages.size(); i++) {
            FlowMap.Stage stage = stages.get(i);
            if (!first) {
               source.sendMessage(Component.text(down, NamedTextColor.DARK_GRAY));
            }

            first = false;
            this.flowStage(source, stage, console);
         }

         if (!flow.starts().isEmpty()) {
            source.sendMessage(Component.text(down, NamedTextColor.DARK_GRAY));
            source.sendMessage(this.flowHeader(source, console ? "->" : "\u2192", "chat.editor.flowmap.next", "chat.editor.flowmap.nextHover", NamedTextColor.AQUA));
            for (FlowMap.Link link : flow.starts()) {
               source.sendMessage(this.flowLink(source, link, true));
            }
         }

         Component buttons = Component.text("  ");
         if (map.canEdit()) {
            String edit = kind == DraftTarget.Kind.COMMAND ? ROOT + " form command " + flow.name() : ROOT + " trigger " + flow.name();
            buttons = buttons.append(control(source, "[" + tr(source, "chat.button.edit") + "]", edit, tr(source, "chat.editor.row.editHover"))).append(Component.text(" "));
         }

         source.sendMessage(buttons.append(control(source, "[" + tr(source, "chat.button.back") + "]", ROOT + " show " + singular(kind) + " " + flow.name(), tr(source, "chat.editor.backHover"))));
         return 1;
      }

      private Component flowHeader(CommandSource source, String glyph, String labelKey, String hoverKey, NamedTextColor colour) {
         Component line = Component.text("  " + glyph + " " + tr(source, labelKey), colour);
         return source instanceof ConsoleCommandSource ? line : line.hoverEvent(HoverEvent.showText(Component.text(tr(source, hoverKey), NamedTextColor.GRAY)));
      }

      private void flowStage(CommandSource source, FlowMap.Stage stage, boolean console) {
         String glyph = console ? ">" : "\u25B6";
         String label;
         String hover;
         switch (stage.kind()) {
            case PLAYER -> { label = "chat.editor.flowmap.stage.player"; hover = "chat.editor.flowmap.hover.player"; }
            case WHEN -> { label = "chat.editor.flowmap.stage.when"; hover = "chat.editor.flowmap.hover.when"; }
            case CHECK -> { glyph = console ? "?" : "\u25C6"; label = "chat.editor.flowmap.stage.check"; hover = "chat.editor.flowmap.hover.check"; }
            case RUN -> { glyph = console ? "#" : "\u25A0"; label = "chat.editor.flowmap.stage.run"; hover = "chat.editor.flowmap.hover.run"; }
            case FAILURE -> { glyph = "!"; label = "chat.editor.flowmap.stage.failure"; hover = "chat.editor.flowmap.hover.failure"; }
            default -> { glyph = "!"; label = "chat.editor.flowmap.stage.error"; hover = "chat.editor.flowmap.hover.error"; }
         }

         boolean problem = stage.kind() == FlowMap.StageKind.FAILURE || stage.kind() == FlowMap.StageKind.ERROR;
         Component head = this.flowHeader(source, glyph, label, hover, problem ? NamedTextColor.YELLOW : NamedTextColor.AQUA);
         List<String> items = stage.items();
         if (items.isEmpty()) {
            String emptyKey = switch (stage.kind()) {
               case CHECK -> "chat.editor.flowmap.always";
               case WHEN, PLAYER -> "chat.editor.flowmap.noEvent";
               default -> "chat.editor.flowmap.noAction";
            };
            boolean fine = stage.kind() == FlowMap.StageKind.CHECK;
            source.sendMessage(head.append(Component.text("  " + tr(source, emptyKey), fine ? NamedTextColor.GRAY : NamedTextColor.YELLOW)));
            return;
         }

         // What fits on one line stays beside its label (events and checks read as one phrase); otherwise the items are
         // listed underneath so the chat line does not wrap.
         boolean phrase = stage.kind() == FlowMap.StageKind.WHEN || stage.kind() == FlowMap.StageKind.CHECK;
         String joined = String.join(phrase ? " \u00B7 " : "; ", items);
         if (stage.more() == 0 && (items.size() == 1 || phrase && joined.length() <= FLOW_TEXT_WIDTH)) {
            source.sendMessage(head.append(Component.text("  " + flowCut(console ? joined.replace(" \u00B7 ", ", ") : joined, console), NamedTextColor.WHITE)));
            return;
         }

         source.sendMessage(head);
         for (String item : items) {
            source.sendMessage(Component.text("      " + flowCut(item, console), NamedTextColor.WHITE));
         }

         if (stage.more() > 0) {
            source.sendMessage(Component.text("      " + tr(source, "chat.editor.flowmap.more", "count", stage.more()), NamedTextColor.DARK_GRAY));
         }
      }
      /** One chained trigger: its name opens that trigger's own flow; a link that would not carry a run says why. */
      private Component flowLink(CommandSource source, FlowMap.Link link, boolean outgoing) {
         String command = ROOT + " flow trigger " + link.name();
         Component name = Component.text(link.name(), NamedTextColor.GOLD);
         if (!(source instanceof ConsoleCommandSource)) {
            name = name.decoration(TextDecoration.UNDERLINED, true).clickEvent(ClickEvent.runCommand(command)).hoverEvent(HoverEvent.showText(Component.text(tr(source, "chat.editor.flowmap.openHover", "name", link.name()), NamedTextColor.GRAY)));
         }

         String relation = "then".equals(link.relation())
            ? tr(source, "chat.editor.flowmap.relation.then")
            : tr(source, "chat.editor.flowmap.relation.action", "index", link.actionIndex());
         Component line = Component.text("      ").append(name).append(Component.text(" (" + relation + ")", NamedTextColor.GRAY));
         if (outgoing && link.block() != FlowMap.Block.NONE) {
            line = line.append(Component.text("  ! " + tr(source, switch (link.block()) {
               case MISSING -> "chat.editor.flowmap.block.missing";
               case DISABLED -> "chat.editor.flowmap.block.disabled";
               default -> "chat.editor.flowmap.block.not_chain";
            }), NamedTextColor.YELLOW));
         }

         if (source instanceof ConsoleCommandSource) {
            line = line.append(Component.text("  " + consoleCommand(command), NamedTextColor.DARK_GRAY));
         }

         return line;
      }

   }


   /**
    * The editor's front screen: a row of buttons, not a syntax list. The full syntax is on {@code editor help}.
    */
   private int menu(CommandSource source) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.menu.title"), NamedTextColor.GOLD)));
      source.sendMessage(Component.text("  " + tr(source, "chat.editor.menu.subtitle"), NamedTextColor.GRAY));
      String gap = source instanceof ConsoleCommandSource ? "  " : " ";
      source.sendMessage(
         Component.text("  ")
            .append(control(source, "[" + tr(source, "chat.editor.menu.commands") + "]", ROOT + " commands", tr(source, "chat.editor.menu.commandsHover")))
            .append(Component.text(gap))
            .append(control(source, "[" + tr(source, "chat.editor.menu.triggers") + "]", ROOT + " triggers", tr(source, "chat.editor.menu.triggersHover")))
            .append(Component.text(gap))
            .append(control(source, "[" + tr(source, "chat.editor.menu.backups") + "]", ROOT + " backups", tr(source, "chat.editor.menu.backupsHover")))
            .append(Component.text(gap))
            .append(control(source, "[" + tr(source, "chat.editor.menu.drafts") + "]", ROOT + " drafts", tr(source, "chat.editor.menu.draftsHover")))
            .append(Component.text(gap))
            .append(control(source, "[" + tr(source, "chat.editor.menu.help") + "]", ROOT + " help", tr(source, "chat.editor.menu.helpHover")))
      );
      source.sendMessage(Component.text("  " + tr(source, "chat.editor.menu.tip", "command", this.commandRoot(source) + " help"), NamedTextColor.DARK_GRAY));
      return 1;
   }

   private int usage(CommandSource source) {
      String root = this.commandRoot(source);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.usage.title"), NamedTextColor.GOLD)));
      for (String line : List.of(
         root + " commands [page]  - " + tr(source, "chat.usage.commands"),
         root + " triggers [page]  - " + tr(source, "chat.usage.triggers"),
         root + " search <command|trigger> <text>  - " + tr(source, "chat.usage.search"),
         root + " show <command|trigger> <name>  - " + tr(source, "chat.usage.show"),
         root + " new <command|trigger> <name>  - " + tr(source, "chat.usage.new"),
         root + " copy <command|trigger> <source> <name>  - " + tr(source, "chat.usage.copy"),
         root + " rename <command|trigger> <from> <to>  - " + tr(source, "chat.usage.rename"),
         "  " + tr(source, "chat.usage.prompts"),
         root + " enable|disable <command|trigger> <name>  - " + tr(source, "chat.usage.enable"),
         root + " delete <command|trigger> <name>  - " + tr(source, "chat.usage.delete"),
         root + " trigger <name>  - " + tr(source, "chat.usage.trigger"),
         root + " trigger <name> set <field> <value> | unset <field>",
         root + " trigger <name> condition|proxy add|remove|group|clear ...",
         root + " form command <name>  - " + tr(source, "chat.usage.form"),
         root + " set <command|trigger> <name> <field> <value>  - " + tr(source, "chat.usage.set"),
         root + " change command <name> [type] key=value ...  - " + tr(source, "chat.usage.change"),
         root + " sub rename <name> <child> <to>  - " + tr(source, "chat.usage.subRename"),
         root + " unset <command|trigger> <name> <field>  - " + tr(source, "chat.usage.unset"),
         root + " actions command <name>  - " + tr(source, "chat.usage.actions"),
         root + " action add|edit|delete|move command <name> <index> ...  - " + tr(source, "chat.usage.action"),
         root + " steps <name>  - " + tr(source, "chat.usage.steps") + "; " + root + " step add|edit|delete|copy|move <name> ...",
         root + " subcommands <name>  - " + tr(source, "chat.usage.subcommands") + "; " + root + " sub add|edit|delete|move <name> <child> ...",
         root + " flow <command|trigger> <name>  - " + tr(source, "chat.usage.flow"),
         root + " export definition|file|chain|all ...  - " + tr(source, "chat.usage.export"),
         root + " import <file>|show|resolve|review|confirm|cancel  - " + tr(source, "chat.usage.import"),
         root + " review  - " + tr(source, "chat.usage.review"),
         root + " diff  - " + tr(source, "chat.usage.diff"),
         root + " preview  - " + tr(source, "chat.usage.preview"),
         root + " dryrun [event <e>] [player <name>] [server <s>] [permission <node>] [auth <method>] [online <n>] [firstjoin <t|f>]",
         "  - " + tr(source, "chat.usage.dryrun"),
         root + " backups  - " + tr(source, "chat.usage.backups"),
         root + " confirm <token> | cancel <token> | drafts  - " + tr(source, "chat.usage.confirm")
      )) {
         source.sendMessage(Component.text(line, NamedTextColor.GRAY));
      }

      source.sendMessage(Component.text(tr(source, "chat.usage.note1"), NamedTextColor.DARK_GRAY));
      source.sendMessage(Component.text(tr(source, "chat.usage.permissions", "browse", EditorPermission.BROWSE, "edit", EditorPermission.EDIT, "privileged", EditorPermission.PRIVILEGED), NamedTextColor.DARK_GRAY));
      source.sendMessage(Component.text(tr(source, "chat.usage.note2"), NamedTextColor.DARK_GRAY));
      source.sendMessage(Component.text("  ").append(control(source, "[" + tr(source, "chat.button.menu") + "]", ROOT, tr(source, "chat.editor.menu.backHover"))));
      return 1;
   }

   private DraftTarget.Kind parseKind(CommandSource source, String text) {
      DraftTarget.Kind kind = EditorBrowser.parseKind(text);
      if (kind == null) {
         this.error(source, tr(source, "chat.editor.unknownKind", "kind", text));
      }

      return kind;
   }

   private EditorActor actor(CommandSource source) {
      UUID id = source instanceof Player player ? player.getUniqueId() : CONSOLE;
      return new EditorActor() {
         @Override
         public UUID id() {
            return id;
         }

         @Override
         public boolean hasPermission(String node) {
            return source.hasPermission(node);
         }
      };
   }

   /**
    * Renders a control that remains usable from both an in-game chat and the Velocity console.
    * The console cannot activate Adventure click events, so show the executable command inline there.
    */
   private static Component control(CommandSource source, String label, String command, String hover) {
      if (source instanceof ConsoleCommandSource) {
         return Component.text(label + "  " + consoleCommand(command), NamedTextColor.AQUA)
            .decoration(TextDecoration.ITALIC, false);
      }

      return button(label, command, hover);
   }

   /**
    * Renders a name-entry prompt. The console gets explicit syntax rather than an inert suggest-command click.
    */
   private static Component promptControl(CommandSource source, String label, String command, String hover) {
      if (source instanceof ConsoleCommandSource) {
         return Component.text(label + "  " + consoleCommand(command) + " <new-name>", NamedTextColor.AQUA)
            .decoration(TextDecoration.ITALIC, false);
      }

      return prompt(label, command, hover);
   }

   private static String consoleCommand(String command) {
      return command.startsWith("/") ? command.substring(1) : command;
   }

   private String commandRoot(CommandSource source) {
      return source instanceof ConsoleCommandSource ? consoleCommand(ROOT) : ROOT;
   }

   private String confirmationHint(CommandSource source) {
      return source instanceof ConsoleCommandSource
         ? tr(source, "chat.editor.hint.console")
         : tr(source, "chat.editor.hint.chat");
   }

   /**
    * The look of every clickable control, so a button is never mistaken for text: GREEN and underlined, inside dark-grey
    * brackets. The colour is set on the parent, so a caller can recolour a whole button (red for Delete, the ON/OFF
    * switch) with one {@code .color(...)}. AQUA stays the colour of plain labels and information.
    */
   private static Component buttonFace(String label) {
      Component face = Component.text("", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.UNDERLINED, true);
      if (label.length() > 2 && label.startsWith("[") && label.endsWith("]")) {
         return face
            .append(Component.text("[", NamedTextColor.DARK_GRAY).decoration(TextDecoration.UNDERLINED, false))
            .append(Component.text(label.substring(1, label.length() - 1)))
            .append(Component.text("]", NamedTextColor.DARK_GRAY).decoration(TextDecoration.UNDERLINED, false));
      }

      return face.append(Component.text(label));
   }

   private static Component button(String label, String command, String hover) {
      return buttonFace(label)
         .clickEvent(ClickEvent.runCommand(command))
         .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
   }

   /**
    * A prompt button: the click fills the chat box with {@code command} (plus a trailing space) so the admin types the
    * missing name and presses Enter themselves. No placeholder is ever executed, and the operation is only submitted
    * once the admin completes and runs the command.
    */
   private static Component prompt(String label, String command, String hover) {
      return buttonFace(label)
         .clickEvent(ClickEvent.suggestCommand(command + " "))
         .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
   }

   /** The reader's language for {@code key}; see {@link Messages}. Command syntax and identifiers are never translated. */
   private static String tr(CommandSource source, String key, Object... params) {
      return Messages.tr(source, key, params);
   }

   /** "command" / "trigger" as a word in a sentence (the command syntax keeps {@link #singular}). */
   private static String kindWord(CommandSource source, DraftTarget.Kind kind) {
      return tr(source, kind == DraftTarget.Kind.COMMAND ? "chat.kind.command" : "chat.kind.trigger");
   }

   /** "Commands" / "Triggers" as a heading or button label. */
   private static String kindTitle(CommandSource source, DraftTarget.Kind kind) {
      return tr(source, kind == DraftTarget.Kind.COMMAND ? "chat.kind.commands" : "chat.kind.triggers");
   }

   private static String stateWord(CommandSource source, boolean enabled) {
      return tr(source, enabled ? "chat.state.enabled" : "chat.state.disabled");
   }

   /** A validation row in the reader's language; the route ("action 2") stays as the producer wrote it. */
   private static String feedbackText(CommandSource source, EditorFeedback row) {
      if (row.text() == null) {
         return row.detail();
      }

      String message = Messages.render(source, row.text());
      return row.route() == null ? message : row.route() + ": " + message;
   }

   private static String pluralPath(DraftTarget.Kind kind) {
      return kind == DraftTarget.Kind.COMMAND ? "commands" : "triggers";
   }

   private static String singular(DraftTarget.Kind kind) {
      return kind == DraftTarget.Kind.COMMAND ? "command" : "trigger";
   }

   /** Exposes the proxy for tests and the plugin; unused by the logic above but keeps the dependency explicit. */
   public ProxyServer proxy() {
      return this.proxy;
   }

   /**
    * Drops any operation waiting for confirmation for the actor. Called on disconnect and on an idle-timeout sweep so
    * a token cannot outlive the session it was bound to (issue #7 item 1: expiry/replacement invalidation).
    */
   public void clearOperation(UUID actor) {
      if (actor != null) {
         this.operations.clear(actor);
      }
   }

   /** Locale used for case-insensitive comparisons in suggestions. */
   static String normalise(String text) {
      return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
   }
}
