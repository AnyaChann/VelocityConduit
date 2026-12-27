package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorFeedback;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ImportService;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.Suggest;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/** Routes carved out of the main chat dispatch for the M15b import flow. */
final class ImportRoutes {
   private static final String IMPORT_FOLDER = "imports";

   private final EditorCommand owner;

   ImportRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   /**
    * {@code import <file>}: reads {@code imports/<file>} (a basename, never a path) into a plan; {@code show}, {@code resolve},
    * {@code review}, {@code confirm} and {@code cancel} carry it through the same two-stage protocol Weditor uses. It needs
    * the edit permission, and a plan holding privileged content also the privileged permission. Items count from 1.
    */
   LiteralArgumentBuilder<CommandSource> importCommand() {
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
               java.nio.file.Path folder = this.owner.browser.service().files().dataDirectory().resolve(IMPORT_FOLDER);
               try (java.util.stream.Stream<java.nio.file.Path> listing = java.nio.file.Files.isDirectory(folder) ? java.nio.file.Files.list(folder) : java.util.stream.Stream.<java.nio.file.Path>empty()) {
                  return Suggest.names(builder, listing.map(path -> path.getFileName().toString()).filter(name -> name.matches("[A-Za-z0-9._-]{1,100}\\.(?i:yml|yaml|zip)")));
               } catch (java.io.IOException ignored) {
                  // no suggestions without a readable folder
               }
               return builder.buildFuture();
            })
            .executes(context -> this.importFile(context.getSource(), StringArgumentType.getString(context, "file"))));
   }

   private int importUsage(CommandSource source) {
      String root = this.owner.commandRoot(source);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.import.usageTitle", "folder", EditorCommand.EXPORT_FOLDER + IMPORT_FOLDER + "/"), NamedTextColor.GOLD)));
      for (String line : List.of(
         root + " import <file>  - " + EditorCommand.tr(source, "chat.editor.import.usageFile"),
         root + " import show [n]  - " + EditorCommand.tr(source, "chat.editor.import.usageShow"),
         root + " import resolve <n> skip|import|replace|rename [name]  - " + EditorCommand.tr(source, "chat.editor.import.usageResolve"),
         root + " import review  - " + EditorCommand.tr(source, "chat.editor.import.usageReview"),
         root + " import confirm <token>  - " + EditorCommand.tr(source, "chat.editor.import.usageConfirm"),
         root + " import cancel  - " + EditorCommand.tr(source, "chat.editor.import.usageCancel"))) {
         source.sendMessage(Component.text(line, NamedTextColor.GRAY));
      }
      return 1;
   }

   private int importFile(CommandSource source, String file) {
      try {
         byte[] bytes = this.read(source, file);
         if (bytes == null) return 1;
         if (com.bachcter.velocityconduit.editor.PresetFile.isPreset(bytes)) return this.owner.presetRoutes.offer(source, file);
         this.printPlan(source, this.owner.browser.imports().create(this.owner.actor(source), bytes, file, null));
         return 1;
      } catch (Text.Refusal refusal) {
         return this.owner.error(source, Messages.render(source, refusal.text()));
      } catch (EditorService.EditorPermissionException denied) {
         return this.owner.error(source, denied.getMessage());
      }
   }

   /** The bytes of {@code imports/<file>} after every safety check, or null once the reason has been said. */
   byte[] read(CommandSource source, String file) {
      if (!EditorPermission.canEdit(this.owner.actor(source))) {
         this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.noPermission", "permission", EditorPermission.EDIT));
         return null;
      }

      if (!file.matches("[A-Za-z0-9._-]{1,100}") || file.startsWith(".")) {
         this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.badFile", "file", file));
         return null;
      }

      java.nio.file.Path folder = this.owner.browser.service().files().dataDirectory().resolve(IMPORT_FOLDER).normalize();
      java.nio.file.Path path = folder.resolve(file).normalize();
      try {
         if (folder.equals(path.getParent()) && !java.nio.file.Files.isSymbolicLink(folder)
            && java.nio.file.Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            if (java.nio.file.Files.size(path) <= com.bachcter.velocityconduit.editor.ImportArchive.MAX_ZIP_BYTES) {
               return java.nio.file.Files.readAllBytes(path);
            }

            this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.fileTooLarge", "file", file, "limit", com.bachcter.velocityconduit.editor.ImportArchive.MAX_ZIP_BYTES / com.bachcter.velocityconduit.editor.FileSize.MB));
            return null;
         }
      } catch (java.io.IOException ignored) {
         // said below, like a file that is not there
      }
      this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.noFile", "file", file, "folder", EditorCommand.EXPORT_FOLDER + IMPORT_FOLDER + "/"));
      return null;
   }

   private int importShow(CommandSource source, int n) {
      Optional<ImportService.Plan> plan = this.owner.browser.imports().current(this.owner.actor(source));
      if (plan.isEmpty()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.noPlan"));
      }

      if (n == 0) {
         this.printPlan(source, plan.get());
         return 1;
      }

      ImportService.Item item = plan.get().item(n);
      if (item == null) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.noItem", "n", n));
      }

      this.printItem(source, item, true);
      var diff = this.owner.browser.imports().diff(this.owner.actor(source), plan.get().id(), n);
      if (diff.isPresent() && !diff.get().isEmpty()) {
         for (ImportService.DiffLine line : diff.get()) {
            source.sendMessage(Component.text("   " + line.op() + " " + line.text(), line.op() == '+' ? NamedTextColor.GREEN : NamedTextColor.RED));
         }
      }
      return 1;
   }

   private int importResolve(CommandSource source, int n, String actionText, String name) {
      EditorActor actor = this.owner.actor(source);
      Optional<ImportService.Plan> plan = this.owner.browser.imports().current(actor);
      if (plan.isEmpty()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.noPlan"));
      }

      ImportService.Action action;
      try {
         action = ImportService.Action.valueOf(actionText.toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException e) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.badAction", "action", actionText));
      }

      try {
         ImportService.Plan next = this.owner.browser.imports().resolve(actor, plan.get().id(), Map.of(n, new ImportService.Choice(action, name)));
         this.printPlan(source, next);
         return 1;
      } catch (Text.Refusal refusal) {
         return this.owner.error(source, Messages.render(source, refusal.text()));
      }
   }

   private int importReview(CommandSource source) {
      EditorActor actor = this.owner.actor(source);
      Optional<ImportService.Plan> plan = this.owner.browser.imports().current(actor);
      if (plan.isEmpty()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.noPlan"));
      }

      ImportService.TicketResult result = this.owner.browser.imports().review(actor, plan.get().id());
      if (result instanceof ImportService.Refused refused) {
         return this.owner.error(source, Messages.render(source, refused.text()));
      }

      ImportService.Issued issued = (ImportService.Issued) result;
      ImportService.Plan current = issued.plan();
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.import.totals",
         "imported", current.counts().imported(), "replaced", current.counts().replaced(), "skipped", current.counts().skipped(),
         "privileged", current.counts().privileged(), "warnings", current.counts().warnings()), NamedTextColor.WHITE)));
      for (ImportService.FileChange file : current.files()) {
         source.sendMessage(Component.text(" " + (file.created() ? "+ " : "~ ") + file.path() + " (" + file.definitions() + ")", NamedTextColor.GRAY));
      }
      if (current.privileged()) {
         source.sendMessage(Component.text(EditorCommand.tr(source, "chat.editor.import.privilegedNote"), NamedTextColor.YELLOW));
      }
      String command = EditorCommand.ROOT + " import confirm " + issued.ticket().token();
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.import.reviewed"), NamedTextColor.GREEN)).append(Component.text(" "))
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.editor.import.apply") + "]", command, EditorCommand.tr(source, "chat.editor.import.applyHover")))
         .append(Component.text(" ")).append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.editor.import.cancel") + "]", EditorCommand.ROOT + " import cancel", EditorCommand.tr(source, "chat.editor.import.cancelHover"))));
      return 1;
   }

   private int importConfirm(CommandSource source, String token) {
      EditorActor actor = this.owner.actor(source);
      Optional<ImportService.Plan> plan = this.owner.browser.imports().current(actor);
      if (plan.isEmpty()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.import.noPlan"));
      }

      ImportService.TicketResult advanced = this.owner.browser.imports().advance(actor, plan.get().id(), token);
      if (advanced instanceof ImportService.Refused refused) {
         return this.owner.error(source, Messages.render(source, refused.text()));
      }

      ImportService.ApplyResult result = this.owner.browser.imports().apply(actor, plan.get().id(), ((ImportService.Issued) advanced).ticket().token(), false);
      if (!result.applied()) {
         return this.owner.error(source, Messages.render(source, result.text()));
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, result.text()), NamedTextColor.GREEN)));
      for (String file : result.created()) {
         source.sendMessage(Component.text(" + " + file, NamedTextColor.GRAY));
      }
      for (String file : result.replaced()) {
         source.sendMessage(Component.text(" ~ " + file + (result.backups().containsKey(file) ? "  (" + EditorCommand.tr(source, "chat.editor.backup", "backup", result.backups().get(file)).trim() + ")" : ""), NamedTextColor.GRAY));
      }
      if (result.warning() != null) {
         source.sendMessage(Component.text(Messages.render(source, result.warning()), NamedTextColor.YELLOW));
      }
      return 1;
   }

   private int importCancel(CommandSource source) {
      boolean had = this.owner.browser.imports().cancel(this.owner.actor(source));
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, had ? "chat.editor.import.cancelled" : "chat.editor.import.nothingToCancel"), had ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
      return 1;
   }

   void printPlan(CommandSource source, ImportService.Plan plan) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.import.title", "count", plan.items().size()), NamedTextColor.GOLD)));
      for (Text note : plan.fileNotes()) {
         source.sendMessage(Component.text(" " + Messages.render(source, note), NamedTextColor.GRAY));
      }
      for (ImportService.Item item : plan.items()) {
         this.printItem(source, item, false);
      }
      for (EditorFeedback row : plan.problems()) {
         source.sendMessage(Component.text(" " + (row.isError() ? "! " : "~ ") + EditorCommand.feedbackText(source, row), row.isError() ? NamedTextColor.RED : NamedTextColor.YELLOW));
      }
      if (plan.block() != null) {
         source.sendMessage(Component.text(" ! " + Messages.render(source, plan.block()), NamedTextColor.RED));
      }
      source.sendMessage(Component.text(EditorCommand.tr(source, "chat.editor.import.totals", "imported", plan.counts().imported(), "replaced", plan.counts().replaced(),
         "skipped", plan.counts().skipped(), "privileged", plan.counts().privileged(), "warnings", plan.counts().warnings()), NamedTextColor.WHITE));
      for (ImportService.FileChange file : plan.files()) {
         source.sendMessage(Component.text(" " + (file.created() ? "+ " : "~ ") + file.path() + " (" + file.definitions() + ")", NamedTextColor.GRAY));
      }
      if (plan.canReview()) {
         source.sendMessage(Component.text("  ").append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.editor.import.review") + "]", EditorCommand.ROOT + " import review", EditorCommand.tr(source, "chat.editor.import.reviewHover"))));
      } else {
         source.sendMessage(Component.text(EditorCommand.tr(source, "chat.editor.import.notReady", "command", this.owner.commandRoot(source) + " import resolve <n> skip"), NamedTextColor.YELLOW));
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
         case RENAME -> EditorCommand.tr(source, "chat.editor.import.action.rename", "name", item.targetName());
         case REPLACE -> EditorCommand.tr(source, "chat.editor.import.action.replace");
         case IMPORT -> EditorCommand.tr(source, "chat.editor.import.action.import");
         default -> EditorCommand.tr(source, "chat.editor.import.action.skip");
      };
      Component line = Component.text(" " + item.id() + ". [" + item.status().name().toLowerCase(Locale.ROOT) + "] " + EditorCommand.singular(item.kind()) + " " + item.name()
         + " -> " + action + (item.privileged() ? " (!)" : ""), color);
      if (!(source instanceof ConsoleCommandSource)) {
         String base = EditorCommand.ROOT + " import resolve " + item.id() + " ";
         if (item.status() == ImportService.Status.NEW || item.status() == ImportService.Status.CONFLICT) {
            line = line.append(Component.text(" "))
               .append(EditorCommand.button("[" + EditorCommand.tr(source, "chat.editor.import.action.skip") + "]", base + "skip", EditorCommand.tr(source, "chat.editor.import.skipHover")));
            line = line.append(Component.text(" ")).append(item.status() == ImportService.Status.NEW
               ? EditorCommand.button("[" + EditorCommand.tr(source, "chat.editor.import.action.import") + "]", base + "import", EditorCommand.tr(source, "chat.editor.import.importHover"))
               : EditorCommand.button("[" + EditorCommand.tr(source, "chat.editor.import.action.replace") + "]", base + "replace", EditorCommand.tr(source, "chat.editor.import.replaceHover")));
         }
         if (item.status() == ImportService.Status.NEW || item.status() == ImportService.Status.CONFLICT
            || item.status() == ImportService.Status.RESERVED || item.status() == ImportService.Status.BADNAME) {
            line = line.append(Component.text(" ")).append(EditorCommand.prompt("[" + EditorCommand.tr(source, "chat.editor.import.rename") + "]", base + "rename", EditorCommand.tr(source, "chat.editor.import.renameHover")));
         }
         if (item.status() == ImportService.Status.CONFLICT) {
            line = line.append(Component.text(" ")).append(EditorCommand.button("[" + EditorCommand.tr(source, "chat.editor.import.diff") + "]", EditorCommand.ROOT + " import show " + item.id(), EditorCommand.tr(source, "chat.editor.import.diffHover")));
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
         source.sendMessage(Component.text("    " + (row.isError() ? "! " : "~ ") + EditorCommand.feedbackText(source, row), row.isError() ? NamedTextColor.RED : NamedTextColor.YELLOW));
      }
      if (detail && item.type() != null) {
         String what = item.command() != null ? item.command() : item.actions() == null ? "" : EditorCommand.tr(source, "preview.count.actions", "count", item.actions());
         source.sendMessage(Component.text("    " + item.type() + (what.isEmpty() ? "" : " · " + what), NamedTextColor.GRAY));
      }
   }
}
