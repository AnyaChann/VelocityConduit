package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.editor.BackupService;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftDiff;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorFeedback;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.OperationRegistry;
import com.bachcter.velocityconduit.editor.Page;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.Suggest;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
   static final String ROOT = "/velocityconduit editor";

   final EditorBrowser browser;
   private final ProxyServer proxy;

   /**
    * The operation tokens waiting to be confirmed. Every Confirm/Review/Cancel callback must carry the token that was
    * rendered on the button, and is refused unless it still matches the actor, draft, revision and stage
    * (issue #7 item 1). The registry serialises the read-modify-write transitions (issue #7 item 4).
    */
   final OperationRegistry operations = new OperationRegistry();

   /** M12b: the chat backup browser, carved out of the main dispatch (chat twin of {@code WebServer.BackupRestoreRoutes}). */
   private final BackupBrowserRoutes backupRoutes = new BackupBrowserRoutes(this);

   /** M15b: the chat import flow, carved out of the main dispatch (chat twin of {@code WebServer.ImportRoutes}). */
   final ImportRoutes importRoutes = new ImportRoutes(this);
   /** M38b: presets, the twin of Weditor's Add screen. */
   final PresetRoutes presetRoutes = new PresetRoutes(this);

   /** M15a: the chat export flow, carved out of the main dispatch (chat twin of {@code WebServer.ExportRoutes}). */
   private final ExportRoutes exportRoutes = new ExportRoutes(this);

   /** The M8c/M13F/M14 action, step and subcommand command tree and chat UI, carved out to {@code ActionStepRoutes}. */
   private final ActionStepRoutes actionStepRoutes = new ActionStepRoutes(this);

   /** M8d: the trigger editor; see the nested {@code TriggerRoutes}. */
   final TriggerRoutes triggerRoutes = new TriggerRoutes(this);

   /** M14: the visualised flow; see the nested {@code FlowRoutes}. */
   private final FlowRoutes flowRoutes = new FlowRoutes(this);

   /** M14 drafts/review views, M8-F1 diff/flow preview and M9-F2 dry run; see the nested {@code DraftReviewRoutes}. */
   private final DraftReviewRoutes draftReviewRoutes = new DraftReviewRoutes(this);
   /** M30: the YAML files themselves (create, rename, delete), the twin of Weditor's file actions. */
   private final FileRoutes fileRoutes = new FileRoutes(this);
   /** M40b: Show me. */
   private final ShowChatRoutes showRoutes = new ShowChatRoutes(this);
   /** M44b: the chat editor as a player sees it. */
   final ChatScreens screens = new ChatScreens(this);

   final ChatWindows windows = new ChatWindows(this);
   final ChestEditor chests = new ChestEditor(this);
   /** The commands below {@code editor}, for what is answered in a window. */
   private volatile CommandDispatcher<CommandSource> typed;
   static final String EXPORT_FOLDER = "plugins/velocityconduit/";

   public EditorCommand(EditorBrowser browser, ProxyServer proxy) {
      this.browser = browser;
      this.proxy = proxy;
      // M13F F2: a newer chat operation may supersede a chat operation whose Confirm/Cancel is still unanswered, but
      // never a Draft that holds other unsaved edits (for example ones made in Weditor).
      // M44b: a player's draft stays until they say what becomes of it, also while its page to save it is open.
      browser.replaceableDrafts((actor, session) -> !this.screens.holds(actor) && this.operations.isUnconfirmedAtCurrentRevision(actor, session));
   }

   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("editor")
         .requires(source -> source.hasPermission(EditorPermission.BROWSE))
         .executes(context -> this.menu(context.getSource()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("help").executes(context -> this.usage(context.getSource()))
            .then(word("topic").executes(context -> pages(context.getSource()) ? this.screens.open(context.getSource(), ChatScreens.Screen.of("help", null).with(typed(context, "topic"))) : this.usage(context.getSource()))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("review").executes(context -> this.draftReviewRoutes.reviewDraft(context.getSource()))
            .then(this.kindArg().executes(context -> this.reviewKind(context.getSource(), this.parseKind(context.getSource(), typed(context, "kind"))))))
         .then(this.stepped("undo", true))
         .then(this.stepped("redo", false))
         .then(LiteralArgumentBuilder.<CommandSource>literal("find").then(RequiredArgumentBuilder.<CommandSource, String>argument("text", StringArgumentType.greedyString())
            .executes(context -> this.find(context.getSource(), typed(context, "text")))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("page").requires(EditorCommand::pages).then(RequiredArgumentBuilder.<CommandSource, Integer>argument("number", IntegerArgumentType.integer(1))
            .executes(context -> this.screens.turn(context.getSource(), IntegerArgumentType.getInteger(context, "number")))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("write").requires(EditorCommand::pages).then(RequiredArgumentBuilder.<CommandSource, String>argument("line", StringArgumentType.greedyString())
            .executes(context -> this.screens.write(context.getSource(), typed(context, "line")))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("chest").requires(EditorCommand::pages).then(LiteralArgumentBuilder.<CommandSource>literal("find")
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("text", StringArgumentType.greedyString()).executes(context -> this.chests.find(context.getSource(), typed(context, "text"))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("windows").requires(EditorCommand::pages)
            .then(LiteralArgumentBuilder.<CommandSource>literal("on").executes(context -> this.windows(context.getSource(), true)))
            .then(LiteralArgumentBuilder.<CommandSource>literal("off").executes(context -> this.windows(context.getSource(), false))))
         .then(this.about("more"))
         .then(this.about("tools"))
         .then(this.choose())
         .then(this.adding())
         .then(this.conditions())
         .then(this.usages())
         .then(this.exportRoutes.export())
         .then(this.importRoutes.importCommand())
         .then(this.presetRoutes.presets())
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
               .executes(context -> pages(context.getSource()) ? this.screens.list(context.getSource(), DraftTarget.Kind.COMMAND) : this.list(context.getSource(), DraftTarget.Kind.COMMAND, "", 1))
               .then(
                  RequiredArgumentBuilder.<CommandSource, Integer>argument("page", IntegerArgumentType.integer(1))
                     .executes(context -> this.list(context.getSource(), DraftTarget.Kind.COMMAND, "", IntegerArgumentType.getInteger(context, "page")))
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("triggers")
               .executes(context -> pages(context.getSource()) ? this.screens.list(context.getSource(), DraftTarget.Kind.TRIGGER) : this.list(context.getSource(), DraftTarget.Kind.TRIGGER, "", 1))
               .then(
                  RequiredArgumentBuilder.<CommandSource, Integer>argument("page", IntegerArgumentType.integer(1))
                     .executes(context -> this.list(context.getSource(), DraftTarget.Kind.TRIGGER, "", IntegerArgumentType.getInteger(context, "page")))
               )
         )
         .then(LiteralArgumentBuilder.<CommandSource>literal("search").then(this.search()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("show").then(this.show()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("play").then(this.showRoutes.play()))
         .then(this.simple("new", "name", this::create))
         .then(this.newInFile())
         .then(this.files())
         .then(this.file())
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

   // ---- M44b: what only the pages of a player need, and what both can type ------------------------------

   private static RequiredArgumentBuilder<CommandSource, String> word(String name) {
      return RequiredArgumentBuilder.argument(name, StringArgumentType.word());
   }

   private static String typed(com.mojang.brigadier.context.CommandContext<CommandSource> context, String name) {
      return StringArgumentType.getString(context, name);
   }

   private int windows(CommandSource source, boolean on) {
      this.windows.off(source, !on);
      return this.screens.said(source, tr(source, on ? "chat.window.isOn" : "chat.window.isOff"));
   }

   /** Does what a line would do if they typed it. @return why it is refused, or null when it is done */
   String run(CommandSource source, String line) {
      CommandDispatcher<CommandSource> commands = this.typed;
      if (commands == null) {
         commands = new CommandDispatcher<>();
         commands.register(this.build());
         this.typed = commands;
      }

      try {
         CommandDispatcher<CommandSource> all = commands;
         return this.screens.attempt(source, () -> all.execute(line.substring(ROOT.length() - "editor".length()), source));
      } catch (com.mojang.brigadier.exceptions.CommandSyntaxException notThat) {
         return tr(source, "chat.window.notThat");
      }
   }

   /** Whether somebody reads pages with buttons; the console reads and types lines. */
   static boolean pages(CommandSource source) {
      return !(source instanceof ConsoleCommandSource);
   }

   /** A page about a definition or a part of it. */
   private interface Aim {
      int run(CommandSource source, ChatScreens.Screen screen);
   }

   /** Runs with the definition named as {@code kind} and {@code name}; a kind may say which list of it, as in {@code trigger.on_failure}. */
   private int aimed(com.mojang.brigadier.context.CommandContext<CommandSource> context, String page, Aim aim) {
      String kindText = typed(context, "kind");
      int dot = kindText.indexOf('.');
      DraftTarget.Kind kind = this.parseKind(context.getSource(), dot < 0 ? kindText : kindText.substring(0, dot));
      String ref = typed(context, "name");
      return kind == null ? 1 : aim.run(context.getSource(), ChatScreens.Screen.of(page, kind, refName(ref), refPart(ref)).in(dot < 0 ? null : kindText.substring(dot + 1), -1));
   }

   private LiteralArgumentBuilder<CommandSource> about(String page) {
      return LiteralArgumentBuilder.<CommandSource>literal(page).requires(EditorCommand::pages)
         .then(this.kindArg().then(this.nameArg().executes(context -> this.aimed(context, page, this.screens::open))));
   }

   private LiteralArgumentBuilder<CommandSource> choose() {
      return LiteralArgumentBuilder.<CommandSource>literal("choose").requires(EditorCommand::pages)
         .then(this.kindArg().then(this.nameArg().then(word("field").executes(context -> this.aimed(context, "choose", (source, screen) -> this.screens.open(source, screen.with(typed(context, "field"))))))));
   }

   private LiteralArgumentBuilder<CommandSource> adding() {
      return LiteralArgumentBuilder.<CommandSource>literal("add").requires(EditorCommand::pages)
         .then(this.kindArg().then(this.nameArg().executes(context -> this.aimed(context, "add", this.screens::open))
            .then(word("what").executes(context -> this.aimed(context, "add", (source, screen) -> this.screens.open(source, screen.with(typed(context, "what"))))))));
   }

   /** {@code if <kind> <name> <field> [change]}: the conditions of a definition, and one change of them. */
   private LiteralArgumentBuilder<CommandSource> conditions() {
      return LiteralArgumentBuilder.<CommandSource>literal("if").requires(EditorCommand::pages)
         .then(this.kindArg().then(this.nameArg().then(word("field").executes(context -> this.aimed(context, "if", (source, screen) -> this.screens.open(source, screen.with(typed(context, "field")))))
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("change", StringArgumentType.greedyString())
               .executes(context -> this.aimed(context, "if", (source, screen) -> ConditionScreens.change(this, source, screen.with(typed(context, "field")), typed(context, "change"))))))));
   }

   /** {@code usage add <name> <arguments>}, {@code usage copy|delete <name++2>}, {@code usage move <name++2> up|down}: other ways to type a command. */
   private LiteralArgumentBuilder<CommandSource> usages() {
      return LiteralArgumentBuilder.<CommandSource>literal("usage")
         .then(LiteralArgumentBuilder.<CommandSource>literal("add").then(this.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("arguments", StringArgumentType.greedyString())
            .executes(context -> this.usage(context, "ways", (actor, name, part) -> this.browser.addUsage(actor, name, part, typed(context, "arguments")))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("copy").then(this.nameArg().executes(context -> this.usage(context, "ways", this.browser::copyUsage))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("delete").then(this.nameArg().executes(context -> this.usage(context, "ways", this.browser::deleteUsage))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("move").then(this.nameArg()
            .then(LiteralArgumentBuilder.<CommandSource>literal("up").executes(context -> this.usage(context, "ways", (actor, name, part) -> this.browser.moveUsage(actor, name, part, -1))))
            .then(LiteralArgumentBuilder.<CommandSource>literal("down").executes(context -> this.usage(context, "ways", (actor, name, part) -> this.browser.moveUsage(actor, name, part, 1))))));
   }

   private interface UsageChange {
      EditorBrowser.Operation run(EditorActor actor, String name, String part);
   }

   private int usage(com.mojang.brigadier.context.CommandContext<CommandSource> context, String page, UsageChange change) {
      CommandSource source = context.getSource();
      String ref = typed(context, "name");
      String part = refPart(ref);
      EditorActor actor = this.actor(source);
      if (pages(source)) {
         this.screens.next(source, ChatScreens.Screen.of(page, DraftTarget.Kind.COMMAND, refName(ref), part.contains("#") ? ChatScreens.above(part) : part));
      }
      return this.operate(source, actor, () -> change.run(actor, refName(ref), part), tr(source, "chat.editor.op.changeUsage", "name", refName(ref)));
   }

   private LiteralArgumentBuilder<CommandSource> stepped(String literal, boolean back) {
      return LiteralArgumentBuilder.<CommandSource>literal(literal).executes(context -> this.step(context.getSource(), null, back))
         .then(this.kindArg().executes(context -> {
            DraftTarget.Kind kind = this.parseKind(context.getSource(), typed(context, "kind"));
            return kind == null ? 1 : this.step(context.getSource(), kind, back);
         }));
   }

   private int step(CommandSource source, DraftTarget.Kind given, boolean back) {
      if (pages(source)) {
         return this.screens.step(source, given, back);
      }

      EditorActor actor = this.actor(source);
      DraftTarget.Kind kind = given != null ? given : this.browser.service().sessions().find(actor.id()).map(one -> one.target().kind()).orElse(DraftTarget.Kind.COMMAND);
      try {
         this.browser.step(actor, kind, back);
      } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
         return this.error(source, Messages.render(source, e));
      }
      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, back ? "chat.page.undone" : "chat.page.redone"), NamedTextColor.GREEN)));
      return 1;
   }

   private int reviewKind(CommandSource source, DraftTarget.Kind kind) {
      if (kind == null) {
         return 1;
      }
      if (pages(source)) {
         return this.screens.review(source, kind);
      }
      this.browser.service().sessions().focus(this.actor(source).id(), kind);
      return this.draftReviewRoutes.reviewDraft(source);
   }

   private int find(CommandSource source, String text) {
      if (pages(source)) {
         return this.screens.open(source, ChatScreens.Screen.of("find", null).with(text));
      }
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         this.list(source, kind, text, 1);
      }
      return 1;
   }

   /** {@code new <kind>} without a name: what one can begin with. */
   private int start(CommandSource source, DraftTarget.Kind kind) {
      return kind == null ? 1 : pages(source) ? this.screens.open(source, ChatScreens.Screen.of("new", kind))
         : this.error(source, this.commandRoot(source) + " new " + singular(kind) + " <name> [file]");
   }

   /** A change that is refused: a player reads it on the page they are on. */
   int refused(CommandSource source, String why) {
      return pages(source) ? this.screens.refused(source, why) : this.error(source, why);
   }

   /** M30: {@code editor new <kind> <name> <file>}: a new definition inside one YAML file (merged with {@code new}). */
   private LiteralArgumentBuilder<CommandSource> newInFile() {
      return LiteralArgumentBuilder.<CommandSource>literal("new")
         .then(
            this.kindArg().executes(context -> this.start(context.getSource(), this.parseKind(context.getSource(), typed(context, "kind")))).then(
               RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word()).then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word())
                     .suggests(this.fileSuggestions())
                     .executes(context -> {
                        DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                        return kind == null ? 1 : this.fileRoutes.createIn(context.getSource(), kind,
                           StringArgumentType.getString(context, "name"), StringArgumentType.getString(context, "file"));
                     })
               )
            )
         );
   }

   /** M30: {@code editor files commands|triggers}: the YAML files of one kind. */
   private LiteralArgumentBuilder<CommandSource> files() {
      return LiteralArgumentBuilder.<CommandSource>literal("files")
         .executes(context -> this.fileRoutes.files(context.getSource(), DraftTarget.Kind.COMMAND))
         .then(LiteralArgumentBuilder.<CommandSource>literal("commands").executes(context -> this.fileRoutes.files(context.getSource(), DraftTarget.Kind.COMMAND)))
         .then(LiteralArgumentBuilder.<CommandSource>literal("triggers").executes(context -> this.fileRoutes.files(context.getSource(), DraftTarget.Kind.TRIGGER)));
   }

   /** M30: {@code editor file create|rename|delete <kind> <file> ...}. */
   private LiteralArgumentBuilder<CommandSource> file() {
      return LiteralArgumentBuilder.<CommandSource>literal("file")
         .then(LiteralArgumentBuilder.<CommandSource>literal("create").then(
            this.kindArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word())
               .executes(context -> {
                  DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                  return kind == null ? 1 : this.fileRoutes.create(context.getSource(), kind, StringArgumentType.getString(context, "file"));
               }))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("rename").then(
            this.kindArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word()).suggests(this.fileSuggestions())
               .then(RequiredArgumentBuilder.<CommandSource, String>argument("to", StringArgumentType.word())
                  .executes(context -> this.fileRename(context, null))
                  .then(LiteralArgumentBuilder.<CommandSource>literal("confirm").then(
                     RequiredArgumentBuilder.<CommandSource, String>argument("fingerprint", StringArgumentType.greedyString())
                        .executes(context -> this.fileRename(context, StringArgumentType.getString(context, "fingerprint")))))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("delete").then(
            this.kindArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word()).suggests(this.fileSuggestions())
               .executes(context -> this.fileDelete(context, null))
               .then(LiteralArgumentBuilder.<CommandSource>literal("confirm").then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("fingerprint", StringArgumentType.greedyString())
                     .executes(context -> this.fileDelete(context, StringArgumentType.getString(context, "fingerprint"))))))));
   }

   private int fileRename(com.mojang.brigadier.context.CommandContext<CommandSource> context, String fingerprint) {
      DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
      return kind == null ? 1 : this.fileRoutes.rename(context.getSource(), kind,
         StringArgumentType.getString(context, "file"), StringArgumentType.getString(context, "to"), fingerprint);
   }

   private int fileDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context, String fingerprint) {
      DraftTarget.Kind kind = parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
      return kind == null ? 1 : this.fileRoutes.delete(context.getSource(), kind, StringArgumentType.getString(context, "file"), fingerprint);
   }

   /** The YAML file names of the kind typed before, for tab completion. */
   private com.mojang.brigadier.suggestion.SuggestionProvider<CommandSource> fileSuggestions() {
      return (context, builder) -> {
         try {
            DraftTarget.Kind kind = EditorBrowser.parseKind(StringArgumentType.getString(context, "kind"));
            if (kind != null) {
               return Suggest.names(builder, this.browser.service().files().list(kind, List.of()).stream().map(file -> file.name()));
            }
         } catch (Exception ignored) {
            // no suggestions
         }
         return builder.buildFuture();
      };
   }

   /** M30: who is online for the chat condition test; set by the checks, else read from the proxy when asked. */
   private volatile com.bachcter.velocityconduit.web.LiveFacts liveFacts;

   public EditorCommand withLiveFacts(com.bachcter.velocityconduit.web.LiveFacts facts) {
      this.liveFacts = facts;
      return this;
   }

   /** M40b: plays a definition for one player; null without a proxy (some checks). */
   private com.bachcter.velocityconduit.editor.ShowMe showMe;

   public EditorCommand withShowMe(com.bachcter.velocityconduit.editor.ShowMe showMe) {
      this.showMe = showMe;
      return this;
   }

   com.bachcter.velocityconduit.editor.ShowMe showMe() {
      return this.showMe;
   }

   com.bachcter.velocityconduit.web.LiveFacts liveFacts() {
      if (this.liveFacts != null) {
         return this.liveFacts;
      }
      return this.proxy == null ? com.bachcter.velocityconduit.web.LiveFacts.NONE : new com.bachcter.velocityconduit.ProxyLiveFacts(this.proxy);
   }

   /** {@code editor trigger <name> ...}: the M8d guided trigger, condition, chain and handler editor. */
   private LiteralArgumentBuilder<CommandSource> trigger() {
      RequiredArgumentBuilder<CommandSource, String> name = RequiredArgumentBuilder
         .<CommandSource, String>argument("name", StringArgumentType.word())
         .suggests((context, builder) -> Suggest.names(builder, this.browser.catalog().all(DraftTarget.Kind.TRIGGER).stream().map(entry -> entry.name())))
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
      // M30: "test": the conditions against an online player (player conditions) or the online count (proxy ones)
      LiteralArgumentBuilder<CommandSource> test = LiteralArgumentBuilder.<CommandSource>literal("test")
         .executes(context -> this.triggerRoutes.conditionTest(context.getSource(), StringArgumentType.getString(context, "name"), proxy, null));
      if (!proxy) {
         test.then(RequiredArgumentBuilder.<CommandSource, String>argument("player", StringArgumentType.word())
            .suggests((context, builder) -> Suggest.names(builder, this.liveFacts().players().stream()))
            .executes(context -> this.triggerRoutes.conditionTest(context.getSource(), StringArgumentType.getString(context, "name"), false,
               StringArgumentType.getString(context, "player"))));
      }
      return LiteralArgumentBuilder.<CommandSource>literal(literal)
         .then(test)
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
         // M30: pin a version so the automatic clean-up keeps it, or unpin it
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("pin")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("id", StringArgumentType.word())
                     .executes(context -> this.backupRoutes.backupPin(context.getSource(), StringArgumentType.getString(context, "id"), true))
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("unpin")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("id", StringArgumentType.word())
                     .executes(context -> this.backupRoutes.backupPin(context.getSource(), StringArgumentType.getString(context, "id"), false))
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
                  return kind == null ? builder.buildFuture() : Suggest.names(builder, this.browser.catalog().all(kind).stream().map(entry -> entry.name()));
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
         .executes(context -> this.chooseCancel(context.getSource()))
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("token", StringArgumentType.word())
               .executes(context -> this.actionStepRoutes.cancel(context.getSource(), StringArgumentType.getString(context, "token")))
         );
   }

   /** M44a: {@code cancel} as a player types it: which of their drafts, with a button each. The console types the code it was given. */
   private int chooseCancel(CommandSource source) {
      if (source instanceof ConsoleCommandSource) {
         return this.error(source, tr(source, "chat.editor.cancel.needsToken", "command", this.commandRoot(source) + " drafts"));
      }

      // one draft: its page says what goes; two: the first page has both, each with its button
      return this.drafts(this.actor(source)).stream().filter(DraftSession::changed).count() == 2 ? this.screens.open(source, ChatScreens.Screen.of("home", null)) : this.screens.review(source, null);
   }

   /** The open drafts of a person: one command and one trigger at most. */
   List<DraftSession> drafts(EditorActor actor) {
      List<DraftSession> open = new java.util.ArrayList<>();
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         this.browser.service().sessions().find(actor.id(), kind).ifPresent(open::add);
      }
      return open;
   }

   com.mojang.brigadier.suggestion.SuggestionProvider<CommandSource> kindSuggestions() {
      return (context, builder) -> {
         builder.suggest("command");
         builder.suggest("trigger");
         return builder.buildFuture();
      };
   }


   // ---- M15b: import -----------------------------------------------------------------------------------



   // ---- M15a: export ---------------------------------------------------------------------------------



   private int list(CommandSource source, DraftTarget.Kind kind, String query, int page) {
      if (pages(source)) {
         return this.screens.open(source, ChatScreens.Screen.of("list", kind).with(query).turn(page));
      }

      // M36: a person holds a draft of each kind; the chat editor works on the one of the kind last browsed
      this.browser.service().sessions().focus(actor(source).id(), kind);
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
         // The console cannot click, so each control prints its command: keep that on its own line.
         source.sendMessage(head);
         source.sendMessage(Component.text("      ").append(controls));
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

   /** One definition of a list in the console, which has nothing under a mouse: all of it stands there. */
   private Component entryHeading(CommandSource source, DefinitionEntry entry) {
      return Component.text("  ", NamedTextColor.WHITE)
         .append(Component.text(entry.name(), TargetPolicy.writable(entry) ? NamedTextColor.GOLD : NamedTextColor.YELLOW))
         .append(Component.text(" " + entry.type(), NamedTextColor.GRAY))
         .append(Component.text("  |  " + stateWord(source, entry.enabled()).toUpperCase(Locale.ROOT) + "  | " + entry.origin(), NamedTextColor.DARK_GRAY));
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
      if (!full) {
         controls.add(control(source, "[" + tr(source, "chat.button.show") + "]", show, entry.file()));
      }

      controls.add(control(source, "[" + tr(source, "chat.button.edit") + "]", edit, tr(source, "chat.editor.row.editHover")));
      if (full) {
         controls.add(promptControl(source, "[" + tr(source, "chat.button.play") + "]", ROOT + " play " + kind + " " + entry.name(), tr(source, "chat.show.consoleHover")));
         controls.add(this.flowButton(source, entry));
      }

      if (TargetPolicy.writable(entry)) {
         // Rename and Copy open a prompt: the click suggests the command with the name still to be typed, so a
         // literal placeholder is never executed.
         controls.add(promptControl(source, "[" + tr(source, "chat.button.rename") + "]", ROOT + " rename " + kind + " " + entry.name(), tr(source, "chat.editor.row.renameHover")));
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
      for (int i = 0; i < controls.size(); i++) {
         line = line.append(controls.get(i));
         if (i + 1 < controls.size()) {
            line = line.append(Component.text("  "));
         }
      }

      return line;
   }

   /** M40b: shows the definition, or its open draft, to the player who presses it. */
   Component playButton(CommandSource source, DraftTarget.Kind kind, String name) {
      return control(source, "[" + tr(source, "chat.button.play") + "]", ROOT + " play " + singular(kind) + " " + name, tr(source, "chat.show.hover"));
   }


   private Component flowButton(CommandSource source, DefinitionEntry entry) {
      return control(source, "[" + tr(source, "chat.button.flow") + "]", ROOT + " flow " + singular(entry.kind()) + " " + entry.name(), tr(source, "chat.editor.flowmap.buttonHover"));
   }

   private int show(CommandSource source, DraftTarget.Kind kind, String typed) {
      String name = refName(typed);
      if (pages(source)) {
         return this.screens.open(source, ChatScreens.Screen.of("def", kind, name, refPart(typed)));
      }

      // M36: a person holds a draft of each kind; the chat editor works on the one of the kind last browsed
      this.browser.service().sessions().focus(actor(source).id(), kind);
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

   /** What a new definition starts with: a command is typed by its name until somebody says otherwise. */
   static java.util.Map<String, Object> fresh(DraftTarget.Kind kind, String name) {
      return kind == DraftTarget.Kind.COMMAND ? java.util.Map.of("command", "/" + name) : java.util.Map.of();
   }

   private int create(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name) {
      return this.operate(source, actor, () -> this.browser.create(actor, kind, name, fresh(kind, name)), tr(source, "chat.editor.op.create", "kind", kindWord(source, kind), "name", name));
   }

   private int copy(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String from, String to) {
      return this.operate(source, actor, () -> this.browser.copy(actor, kind, from, to), tr(source, "chat.editor.op.copy", "from", from, "to", to));
   }

   private int rename(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String from, String to) {
      if (pages(source)) {
         return this.screens.ask(source, kind, () -> this.browser.rename(actor, kind, from, to), tr(source, "chat.editor.op.rename", "from", from, "to", to), tr(source, "chat.page.rename"), to);
      }

      return this.operate(source, actor, () -> this.browser.rename(actor, kind, from, to), tr(source, "chat.editor.op.rename", "from", from, "to", to), true);
   }

   private int setEnabled(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name, boolean enabled) {
      if (pages(source)) {
         return this.screens.switched(source, kind, name, enabled);
      }

      String action = tr(source, enabled ? "chat.editor.op.enable" : "chat.editor.op.disable", "kind", kindWord(source, kind), "name", name);
      EditorService.ImmediateToggleResult result;
      try {
         result = this.browser.setEnabledImmediately(actor, kind, name, enabled);
      } catch (EditorService.EditorPermissionException e) {
         return this.error(source, Messages.render(source, e));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.error(source, Messages.render(source, e));
      }

      if (result.needsConfirmation()) {
         // Console/backend actions: the same change as a draft, with the diff and the second confirmation.
         return this.operate(source, actor, () -> this.browser.setEnabled(actor, kind, name, enabled), action);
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
      if (pages(source)) {
         return this.screens.ask(source, kind, () -> this.browser.delete(actor, kind, name), tr(source, "chat.editor.op.delete", "kind", kindWord(source, kind), "name", name), tr(source, "chat.page.delete"), "");
      }

      return this.operate(source, actor, () -> this.browser.delete(actor, kind, name), tr(source, "chat.editor.op.delete", "kind", kindWord(source, kind), "name", name), true);
   }

   interface OperationSupplier {
      EditorBrowser.Operation get();
   }

   int operate(CommandSource source, EditorActor actor, OperationSupplier supplier, String action) {
      return this.operate(source, actor, supplier, action, false);
   }

   int operate(CommandSource source, EditorActor actor, OperationSupplier supplier, String action, boolean destructive) {
      if (pages(source)) {
         return this.screens.edited(source, supplier); // it waits in the draft, and the page shows what it is like then
      }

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
      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(tr(source, "chat.editor.op.ready", "action", action), NamedTextColor.GREEN))
            .append(Component.text(" " + tr(source, "chat.editor.op.writesOnly", "file", session.target().sourceName()), NamedTextColor.GRAY))
      );
      if (operation.validation().warnings() > 0) {
         this.sendFeedback(source, operation.validation().feedback());
      } else {
         EditorBrowser.unchecked(session).ifPresent(why -> source.sendMessage(Component.text("  " + Messages.render(source, why), NamedTextColor.YELLOW)));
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

   void debug(String message) {
      VelocityConduit plugin = VelocityConduit.instance;
      if (plugin != null) {
         plugin.debug(message);
      }
   }

   RequiredArgumentBuilder<CommandSource, String> kindArg() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("kind", StringArgumentType.word()).suggests(this.kindSuggestions());
   }

   RequiredArgumentBuilder<CommandSource, String> nameArg() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word());
   }

   /** A button that fills the chat box with exactly {@code command} (no trailing space), for a key the admin completes. */
   static Component suggestButton(String label, String command, String hover) {
      return buttonFace(label)
         .clickEvent(ClickEvent.suggestCommand(command))
         .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
   }

   // ---- M14: drafts, and the read-only draft views ---------------------------------------------------------

   /** A button that fills the chat box with {@code command} for the admin to finish. */
   static Component promptButton(String label, String command, String hover) {
      return suggestButton(label, command + " ", hover);
   }

   /** The button that goes back to the open draft's definition, so more changes can be made before one Apply. */
   Component keepEditingButton(CommandSource source, DraftSession session) {
      DraftTarget target = session.target();
      String edit = target.kind() == DraftTarget.Kind.COMMAND ? ROOT + " form command " + target.name() : ROOT + " trigger " + target.name();
      return control(source, "[" + tr(source, "chat.button.keepEditing") + "]", edit, tr(source, "chat.editor.review.keepHover"));
   }


   void sendDiff(CommandSource source, DraftSession session) {
      DraftDiff.Diff diff = this.browser.diffOf(session);
      source.sendMessage(
         Component.text("  " + tr(source, "chat.editor.diff.inline", "summary", diff.summary(), "file", session.target().sourceName()), NamedTextColor.AQUA)
      );
      for (com.bachcter.velocityconduit.i18n.Text line : DraftDiff.texts(diff, 20)) {
         source.sendMessage(Component.text("    " + Messages.render(source, line), NamedTextColor.GRAY));
      }
   }

   /** The static flow preview shown before a save confirmation. */
   void sendFlow(CommandSource source, DraftSession session) {
      source.sendMessage(Component.text("  " + tr(source, "chat.editor.flow.inline"), NamedTextColor.AQUA));
      this.draftReviewRoutes.sendPreview(source, this.browser.previewOf(session), 20);
   }



   // ---- M12b: chat backup browser ---------------------------------------------------------------



   // ---- M8d trigger editor ----

   void sendFeedback(CommandSource source, List<EditorFeedback> feedback) {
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

   int failure(CommandSource source, EditorBrowser.View view) {
      if (view instanceof EditorBrowser.Failure failure) {
         return this.error(source, Messages.render(source, failure.text()));
      }

      return this.error(source, tr(source, "chat.editor.noView"));
   }

   int error(CommandSource source, String message) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(message, NamedTextColor.RED)));
      return 1;
   }



   // ---- M14: the simple visualised flow ----------------------------------------------------------------

   /** The longest a flow line is drawn before it is cut with an ellipsis (a chat line is about 53 characters wide). */
   static final int FLOW_TEXT_WIDTH = 38;

   static String flowCut(String text, boolean console) {
      if (text.length() <= FLOW_TEXT_WIDTH) {
         return text;
      }

      return text.substring(0, FLOW_TEXT_WIDTH - 1) + (console ? "..." : "\u2026");
   }



   /**
    * The editor's front screen: a row of buttons, not a syntax list. The full syntax is on {@code editor help}.
    */
   private int menu(CommandSource source) {
      if (pages(source)) {
         return this.screens.open(source, ChatScreens.Screen.of("home", null));
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.editor.menu.title"), NamedTextColor.GOLD)));
      source.sendMessage(Component.text("  " + tr(source, "chat.editor.menu.subtitle"), NamedTextColor.GRAY));
      String gap = "  ";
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
      if (pages(source)) {
         return this.screens.open(source, ChatScreens.Screen.of("help", null));
      }

      String root = this.commandRoot(source);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "chat.usage.title"), NamedTextColor.GOLD)));
      for (String line : List.of(
         root + " commands [page]  - " + tr(source, "chat.usage.commands"),
         root + " triggers [page]  - " + tr(source, "chat.usage.triggers"),
         root + " search <command|trigger> <text>  - " + tr(source, "chat.usage.search"),
         root + " find <text>  - " + tr(source, "chat.usage.find"),
         root + " show <command|trigger> <name>  - " + tr(source, "chat.usage.show"),
         root + " new <command|trigger> <name> [file]  - " + tr(source, "chat.usage.new"),
         root + " files commands|triggers  - " + tr(source, "chat.usage.files"),
         root + " file create|rename|delete <command|trigger> <file> ...  - " + tr(source, "chat.usage.file"),
         root + " copy <command|trigger> <source> <name>  - " + tr(source, "chat.usage.copy"),
         root + " rename <command|trigger> <from> <to>  - " + tr(source, "chat.usage.rename"),
         "  " + tr(source, "chat.usage.prompts"),
         root + " enable|disable <command|trigger> <name>  - " + tr(source, "chat.usage.enable"),
         root + " delete <command|trigger> <name>  - " + tr(source, "chat.usage.delete"),
         root + " trigger <name>  - " + tr(source, "chat.usage.trigger"),
         root + " trigger <name> condition test [player] | proxy test  - " + tr(source, "chat.usage.conditionTest"),
         root + " trigger <name> set <field> <value> | unset <field>",
         root + " trigger <name> condition|proxy add|remove|group|clear ...",
         root + " form command <name>  - " + tr(source, "chat.usage.form"),
         root + " set <command|trigger> <name> <field> <value>  - " + tr(source, "chat.usage.set"),
         root + " change command <name> [type] key=value ...  - " + tr(source, "chat.usage.change"),
         root + " usage add|copy|delete|move <name> ...  - " + tr(source, "chat.usage.usage"),
         root + " sub rename <name> <child> <to>  - " + tr(source, "chat.usage.subRename"),
         root + " unset <command|trigger> <name> <field>  - " + tr(source, "chat.usage.unset"),
         root + " actions command <name>  - " + tr(source, "chat.usage.actions"),
         root + " action add|edit|delete|move command <name> <index> ...  - " + tr(source, "chat.usage.action"),
         root + " steps <name>  - " + tr(source, "chat.usage.steps") + "; " + root + " step add|edit|delete|copy|move <name> ...",
         root + " subcommands <name>  - " + tr(source, "chat.usage.subcommands") + "; " + root + " sub add|edit|delete|move <name> <child> ...",
         root + " flow <command|trigger> <name>  - " + tr(source, "chat.usage.flow"),
         root + " export definition|file|chain|all ...  - " + tr(source, "chat.usage.export"),
         root + " import <file>|show|resolve|review|confirm|cancel  - " + tr(source, "chat.usage.import"),
         root + " presets [use <id> [input=value ...]]  - " + tr(source, "chat.usage.presets"),
         root + " presets save <id> from command|trigger <name>  - " + tr(source, "chat.usage.presetSave"),
         root + " review  - " + tr(source, "chat.usage.review"),
         root + " undo | redo  - " + tr(source, "chat.usage.undo"),
         root + " diff  - " + tr(source, "chat.usage.diff"),
         root + " preview  - " + tr(source, "chat.usage.preview"),
         root + " play <command|trigger> <name>  - " + tr(source, "chat.usage.play"),
         root + " dryrun [event <e>] [player <name>] [server <s>] [permission <node>] [auth <method>] [online <n>] [firstjoin <t|f>] [line </command ...>]",
         "  - " + tr(source, "chat.usage.dryrun"),
         root + " backups  - " + tr(source, "chat.usage.backups") + "; " + root + " backups pin|unpin <id>",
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

   DraftTarget.Kind parseKind(CommandSource source, String text) {
      DraftTarget.Kind kind = EditorBrowser.parseKind(text);
      if (kind == null) {
         this.error(source, tr(source, "chat.editor.unknownKind", "kind", text));
      }

      return kind;
   }

   EditorActor actor(CommandSource source) {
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
   static Component control(CommandSource source, String label, String command, String hover) {
      if (source instanceof ConsoleCommandSource) {
         return Component.text(label + "  " + consoleCommand(command), NamedTextColor.AQUA)
            .decoration(TextDecoration.ITALIC, false);
      }

      return button(label, command, hover);
   }

   /**
    * Renders a name-entry prompt. The console gets explicit syntax rather than an inert suggest-command click.
    */
   static Component promptControl(CommandSource source, String label, String command, String hover) {
      if (source instanceof ConsoleCommandSource) {
         return Component.text(label + "  " + consoleCommand(command) + " <new-name>", NamedTextColor.AQUA)
            .decoration(TextDecoration.ITALIC, false);
      }

      return prompt(label, command, hover);
   }

   static String consoleCommand(String command) {
      return command.startsWith("/") ? command.substring(1) : command;
   }

   String commandRoot(CommandSource source) {
      return source instanceof ConsoleCommandSource ? consoleCommand(ROOT) : ROOT;
   }

   String confirmationHint(CommandSource source) {
      return source instanceof ConsoleCommandSource
         ? tr(source, "chat.editor.hint.console")
         : tr(source, "chat.editor.hint.chat");
   }

   /**
    * The look of every clickable control, so a button is never mistaken for text: GREEN and underlined, inside dark-grey
    * brackets. The colour is set on the parent, so a caller can recolour a whole button (red for Delete, the ON/OFF
    * switch) with one {@code .color(...)}. AQUA stays the colour of plain labels and information.
    */
   static Component buttonFace(String label) {
      Component face = Component.text("", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.UNDERLINED, true);
      if (label.length() > 2 && label.startsWith("[") && label.endsWith("]")) {
         return face
            .append(Component.text("[", NamedTextColor.DARK_GRAY).decoration(TextDecoration.UNDERLINED, false))
            .append(Component.text(label.substring(1, label.length() - 1)))
            .append(Component.text("]", NamedTextColor.DARK_GRAY).decoration(TextDecoration.UNDERLINED, false));
      }

      return face.append(Component.text(label));
   }

   static Component button(String label, String command, String hover) {
      return buttonFace(label)
         .clickEvent(ClickEvent.runCommand(command))
         .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
   }

   /**
    * A prompt button: the click fills the chat box with {@code command} (plus a trailing space) so the admin types the
    * missing name and presses Enter themselves. No placeholder is ever executed, and the operation is only submitted
    * once the admin completes and runs the command.
    */
   static Component prompt(String label, String command, String hover) {
      return buttonFace(label)
         .clickEvent(ClickEvent.suggestCommand(command + " "))
         .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
   }

   /** The reader's language for {@code key}; see {@link Messages}. Command syntax and identifiers are never translated. */
   static String tr(CommandSource source, String key, Object... params) {
      return Messages.tr(source, key, params);
   }

   /** "command" / "trigger" as a word in a sentence (the command syntax keeps {@link #singular}). */
   static String kindWord(CommandSource source, DraftTarget.Kind kind) {
      return tr(source, kind == DraftTarget.Kind.COMMAND ? "chat.kind.command" : "chat.kind.trigger");
   }

   /** "Commands" / "Triggers" as a heading or button label. */
   static String kindTitle(CommandSource source, DraftTarget.Kind kind) {
      return tr(source, kind == DraftTarget.Kind.COMMAND ? "chat.kind.commands" : "chat.kind.triggers");
   }

   static String stateWord(CommandSource source, boolean enabled) {
      return tr(source, enabled ? "chat.state.enabled" : "chat.state.disabled");
   }

   /** A validation row in the reader's language; the route ("action 2") stays as the producer wrote it. */
   static String feedbackText(CommandSource source, EditorFeedback row) {
      if (row.text() == null) {
         return row.detail();
      }

      String message = Messages.render(source, row.text());
      return row.route() == null ? message : row.route() + ": " + message;
   }

   /**
    * M44b: a definition and a part of it in one word, as the commands of the editor take it: {@code warp+set} is the subcommand
    * set of /warp, {@code warp++2} the second other way to type it, {@code warp+set++1} one of the subcommand.
    */
   static String ref(String name, String part) {
      return part == null || part.isEmpty() ? name : name + (part.startsWith("#") ? "" : "+") + part.replace("/", "+").replace("#", "++");
   }

   static String refName(String typed) {
      int plus = typed.indexOf('+');
      return plus < 0 ? typed : typed.substring(0, plus);
   }

   static String refPart(String typed) {
      int plus = typed.indexOf('+');
      return plus < 0 ? "" : typed.substring(plus).replace("++", "#").replace('+', '/').replaceFirst("^/", "").replace("/#", "#");
   }

   static String pluralPath(DraftTarget.Kind kind) {
      return kind == DraftTarget.Kind.COMMAND ? "commands" : "triggers";
   }

   static String singular(DraftTarget.Kind kind) {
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
         this.screens.forget(actor);
         this.windows.forget(actor);
         this.chests.forget(actor);
      }
   }

   /** Locale used for case-insensitive comparisons in suggestions. */
   static String normalise(String text) {
      return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
   }
}
