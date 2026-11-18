package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.ExportService;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.Usefuls;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/** Routes carved out of the main chat dispatch for the M15a read-only export. */
final class ExportRoutes {
   private final EditorCommand owner;

   ExportRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   /**
    * {@code export definition|file|chain|all}: writes YAML into the one fixed exports folder under a generated name. It
    * writes a file on the server, so it needs the edit permission (the console has it). Nothing stored is changed.
    */
   LiteralArgumentBuilder<CommandSource> export() {
      return LiteralArgumentBuilder.<CommandSource>literal("export")
         .requires(source -> source.hasPermission(EditorPermission.EDIT))
         .executes(context -> this.exportUsage(context.getSource()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("definition").then(
            this.owner.kindArg().then(
               RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word()).suggests(this.exportNames())
                  .executes(context -> {
                     DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                     return kind == null ? 1 : this.runExport(context.getSource(), ExportService.Request.definition(kind, StringArgumentType.getString(context, "name")));
                  })
            )
         ))
         .then(LiteralArgumentBuilder.<CommandSource>literal("file").then(
            this.owner.kindArg().then(
               RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word()).suggests(this.exportFiles())
                  .executes(context -> {
                     DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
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
         if (kind != null) this.owner.browser.catalog().all(kind).stream().map(DefinitionEntry::name).distinct().limit(100).forEach(builder::suggest);
         return builder.buildFuture();
      };
   }

   private com.mojang.brigadier.suggestion.SuggestionProvider<CommandSource> exportTriggerNames() {
      return (context, builder) -> {
         this.owner.browser.catalog().all(DraftTarget.Kind.TRIGGER).stream().map(DefinitionEntry::name).distinct().limit(100).forEach(builder::suggest);
         return builder.buildFuture();
      };
   }

   private com.mojang.brigadier.suggestion.SuggestionProvider<CommandSource> exportFiles() {
      return (context, builder) -> {
         DraftTarget.Kind kind = EditorBrowser.parseKind(StringArgumentType.getString(context, "kind"));
         if (kind != null) {
            this.owner.browser.catalog().all(kind).stream().map(entry -> entry.file().substring(entry.file().lastIndexOf('/') + 1)).distinct().limit(100).forEach(builder::suggest);
         }
         return builder.buildFuture();
      };
   }

   private int exportUsage(CommandSource source) {
      String root = this.owner.commandRoot(source);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.export.usageTitle", "folder", EditorCommand.EXPORT_FOLDER + ExportService.EXPORT_DIRECTORY + "/"), NamedTextColor.GOLD)));
      source.sendMessage(Component.text(root + " export definition <command|trigger> <name>  - " + EditorCommand.tr(source, "chat.editor.export.usageDefinition"), NamedTextColor.GRAY));
      source.sendMessage(Component.text(root + " export file <command|trigger> <file>  - " + EditorCommand.tr(source, "chat.editor.export.usageFile"), NamedTextColor.GRAY));
      source.sendMessage(Component.text(root + " export chain <trigger> [up|both]  - " + EditorCommand.tr(source, "chat.editor.export.usageChain"), NamedTextColor.GRAY));
      source.sendMessage(Component.text(root + " export all [commands|triggers|both]  - " + EditorCommand.tr(source, "chat.editor.export.usageAll"), NamedTextColor.GRAY));
      return 1;
   }

   private int runExport(CommandSource source, ExportService.Request request) {
      if (!EditorPermission.canEdit(this.owner.actor(source))) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.export.noPermission", "permission", EditorPermission.EDIT));
      }

      ExportService service = this.owner.browser.exports();
      try {
         ExportService.Export export = service.export(request);
         String relative = service.writeExport(export);
         ExportService.Summary summary = export.summary();
         String full = EditorCommand.EXPORT_FOLDER + relative;
         Component done = Usefuls.PREFIX.append(Component.text(
            EditorCommand.tr(source, "chat.editor.export.done", "count", summary.definitions(), "path", full, "size", summary.size()), NamedTextColor.GREEN));
         if (!(source instanceof ConsoleCommandSource)) {
            done = done.append(Component.text(" ")).append(
               EditorCommand.buttonFace("[" + EditorCommand.tr(source, "chat.editor.export.copyPath") + "]")
                  .clickEvent(ClickEvent.copyToClipboard(full))
                  .hoverEvent(HoverEvent.showText(Component.text(EditorCommand.tr(source, "chat.editor.export.copyPathHover"), NamedTextColor.GRAY))));
         }
         source.sendMessage(done);
         if (summary.privileged() > 0) {
            source.sendMessage(Component.text(EditorCommand.tr(source, "chat.editor.export.privileged", "count", summary.privileged()), NamedTextColor.YELLOW));
         }
         if (!summary.dangling().isEmpty()) {
            source.sendMessage(Component.text(EditorCommand.tr(source, "chat.editor.export.dangling", "list", String.join(", ", summary.dangling())), NamedTextColor.YELLOW));
         }
         for (Text note : summary.notes()) {
            source.sendMessage(Component.text(EditorCommand.tr(source, "chat.editor.export.note", "text", Messages.render(source, note)), NamedTextColor.GRAY));
         }
         return 1;
      } catch (Text.Refusal refusal) {
         return this.owner.error(source, Messages.render(source, refusal.text()));
      }
   }
}
