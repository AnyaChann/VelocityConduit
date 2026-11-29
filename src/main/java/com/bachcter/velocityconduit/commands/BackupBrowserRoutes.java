package com.bachcter.velocityconduit.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.editor.BackupService;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.Page;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.Usefuls;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/** Routes carved out of the main chat dispatch for the M12b backup browser (chat twin of {@code WebServer.BackupRestoreRoutes}). */
final class BackupBrowserRoutes {
   private final EditorCommand owner;

   BackupBrowserRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   private static final DateTimeFormatter BACKUP_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

   private static final DateTimeFormatter BACKUP_TIME_SHORT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

   private static String backupTimeShort(CommandSource source, Instant instant) {
      return instant == null ? "(" + EditorCommand.tr(source, "chat.backups.unknownTime") + ")" : BACKUP_TIME_SHORT.format(instant);
   }

   private static String backupTime(CommandSource source, Instant instant) {
      return instant == null ? "(" + EditorCommand.tr(source, "chat.backups.unknownTime") + ")" : BACKUP_TIME.format(instant);
   }

   /** The shared M12a backup service, or null (with a visible message) when this editor context has no data directory. */
   private BackupService backupService(CommandSource source) {
      BackupService backups = this.owner.browser.service().backups();
      if (backups == null) {
         this.owner.error(source, EditorCommand.tr(source, "chat.backups.unavailable"));
      }

      return backups;
   }

   int backupUsage(CommandSource source) {
      String root = this.owner.commandRoot(source);
      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.backups.title"), NamedTextColor.GOLD))
            .append(Component.text(" (" + EditorCommand.tr(source, "chat.backups.subtitle") + ")", NamedTextColor.GRAY))
      );
      if (!(source instanceof ConsoleCommandSource)) {
         source.sendMessage(
            Component.text("  ")
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.editor.menu.commands") + "]", EditorCommand.ROOT + " backups commands", EditorCommand.tr(source, "chat.backups.usage.commands")))
               .append(Component.text(" "))
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.editor.menu.triggers") + "]", EditorCommand.ROOT + " backups triggers", EditorCommand.tr(source, "chat.backups.usage.triggers")))
               .append(Component.text(" "))
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.menu") + "]", EditorCommand.ROOT, EditorCommand.tr(source, "chat.editor.menu.backHover")))
         );
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.usage.note"), NamedTextColor.DARK_GRAY));
         return 1;
      }

      for (String line : List.of(
         root + " backups commands [page]  - " + EditorCommand.tr(source, "chat.backups.usage.commands"),
         root + " backups triggers [page]  - " + EditorCommand.tr(source, "chat.backups.usage.triggers"),
         root + " backups snapshots <command|trigger> <file> [page]  - " + EditorCommand.tr(source, "chat.backups.usage.snapshots"),
         root + " backups show <id>  - " + EditorCommand.tr(source, "chat.backups.usage.show"),
         root + " backups restore <id>  - " + EditorCommand.tr(source, "chat.backups.usage.restore"),
         root + " backups confirm <token> | cancel <token>  - " + EditorCommand.tr(source, "chat.backups.usage.confirm")
      )) {
         source.sendMessage(Component.text(line, NamedTextColor.GRAY));
      }

      source.sendMessage(
         Component.text(EditorCommand.tr(source, "chat.backups.usage.note"), NamedTextColor.DARK_GRAY)
      );
      return 1;
   }

   /** {@code editor backups commands|triggers [page]}: the backed-up files of one kind, paginated. */
   int backupGroups(CommandSource source, DraftTarget.Kind kind, int page) {
      if (kind == null) {
         return 1;
      }

      BackupService backups = this.backupService(source);
      if (backups == null) {
         return 1;
      }

      EditorBrowser.View view;
      try {
         view = this.owner.browser.backupGroups(this.owner.actor(source), kind, page, Page.DEFAULT_PAGE_SIZE);
      } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
         return this.owner.error(source, Messages.render(source, e));
      }

      if (!(view instanceof EditorBrowser.BackupGroups groups)) {
         return this.owner.failure(source, view);
      }

      Page<BackupService.Group> window = groups.page();
      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(
            EditorCommand.tr(source, "chat.backups.groups.heading", "kinds", EditorCommand.kindTitle(source, groups.kind()), "first", window.firstIndex(), "last", window.lastIndex(), "total", window.total()),
            NamedTextColor.GOLD
         ))
      );
      if (window.isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.list.none"), NamedTextColor.GRAY));
      }

      for (int i = 0; i < window.items().size(); i++) {
         BackupService.Group group = window.items().get(i);
         if (!(source instanceof ConsoleCommandSource)) {
            // One line: the file, how many snapshots, and the button. Newest time and file state are in the hover.
            Component name = Component.text(group.targetName(), group.targetExists() ? NamedTextColor.GOLD : NamedTextColor.YELLOW)
               .hoverEvent(HoverEvent.showText(Component.text(
                  EditorCommand.tr(source, "chat.backups.groups.newest", "time", backupTime(source, group.newest())) + "\n" + EditorCommand.tr(source, group.targetExists() ? "chat.backups.groups.present" : "chat.backups.groups.deleted"),
                  NamedTextColor.GRAY
               )));
            source.sendMessage(
               Component.text("  ", NamedTextColor.WHITE).append(name)
                  .append(Component.text(" " + EditorCommand.tr(source, "chat.backups.groups.count", "count", group.count()) + (group.targetExists() ? "" : " (" + EditorCommand.tr(source, "chat.backups.groups.deleted") + ")"), NamedTextColor.GRAY))
                  .append(Component.text(" "))
                  .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.snapshots") + "]", EditorCommand.ROOT + " backups snapshots " + EditorCommand.singular(groups.kind()) + " " + group.targetName(), EditorCommand.tr(source, "chat.backups.groups.snapshotsHover")))
            );
            continue;
         }

         source.sendMessage(
            Component.text("  " + (window.firstIndex() + i) + ". ", NamedTextColor.DARK_GRAY)
               .append(Component.text(group.targetName(), NamedTextColor.GOLD))
               .append(Component.text("  |  " + EditorCommand.tr(source, "chat.backups.groups.count", "count", group.count()) + "  |  " + EditorCommand.tr(source, "chat.backups.groups.newest", "time", backupTime(source, group.newest())), NamedTextColor.GRAY))
               .append(
                  Component.text(
                     "  |  " + EditorCommand.tr(source, group.targetExists() ? "chat.backups.groups.present" : "chat.backups.groups.deleted"),
                     group.targetExists() ? NamedTextColor.GREEN : NamedTextColor.YELLOW
                  )
               )
         );
         source.sendMessage(
            Component.text("      ", NamedTextColor.WHITE)
               .append(EditorCommand.control(
                  source, "[" + EditorCommand.tr(source, "chat.button.snapshots") + "]", EditorCommand.ROOT + " backups snapshots " + EditorCommand.singular(groups.kind()) + " " + group.targetName(), EditorCommand.tr(source, "chat.backups.groups.snapshotsHover")
               ))
         );
      }

      this.backupPager(source, () -> EditorCommand.ROOT + " backups " + EditorCommand.pluralPath(kind), window);
      if (!(source instanceof ConsoleCommandSource)) {
         source.sendMessage(Component.text("  ").append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.back") + "]", EditorCommand.ROOT + " backups", EditorCommand.tr(source, "chat.backups.backRootHover"))));
         return 1;
      }

      source.sendMessage(Component.text(EditorCommand.tr(source, "chat.backups.groups.hint"), NamedTextColor.DARK_GRAY));
      return 1;
   }

   /** {@code editor backups snapshots <kind> <file> [page]}: the retained snapshots of one file, newest first. */
   int backupSnapshots(CommandSource source, DraftTarget.Kind kind, String targetName, int page) {
      if (kind == null) {
         return 1;
      }

      BackupService backups = this.backupService(source);
      if (backups == null) {
         return 1;
      }

      EditorBrowser.View view;
      try {
         view = this.owner.browser.backupSnapshots(this.owner.actor(source), kind, targetName, page, Page.DEFAULT_PAGE_SIZE);
      } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
         return this.owner.error(source, Messages.render(source, e));
      }

      if (!(view instanceof EditorBrowser.BackupSnapshots snapshots)) {
         return this.owner.failure(source, view);
      }

      Page<BackupService.Backup> window = snapshots.page();
      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(
            EditorCommand.tr(source, "chat.backups.list.heading", "file", snapshots.targetName(), "first", window.firstIndex(), "last", window.lastIndex(), "total", window.total()),
            NamedTextColor.GOLD
         ))
      );
      if (window.isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.list.none"), NamedTextColor.GRAY));
      }

      for (int i = 0; i < window.items().size(); i++) {
         BackupService.Backup backup = window.items().get(i);
         String status = EditorCommand.tr(source, backup.targetExists() ? "chat.backups.list.overwrite" : "chat.backups.list.recreate");
         if (!(source instanceof ConsoleCommandSource)) {
            Component time = Component.text(backupTimeShort(source, backup.timestamp()), NamedTextColor.WHITE)
               .hoverEvent(HoverEvent.showText(Component.text(backupTime(source, backup.timestamp()) + "\n" + EditorCommand.tr(source, "chat.backups.bytes", "size", backup.sizeBytes()) + "\n" + status, NamedTextColor.GRAY)));
            Component row = Component.text("  ", NamedTextColor.WHITE).append(time)
               .append(backup.protectedSnapshot() ? Component.text(" ★", NamedTextColor.GOLD) : Component.empty())
               .append(Component.text(" "))
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.inspect") + "]", EditorCommand.ROOT + " backups show " + backup.id(), EditorCommand.tr(source, "chat.backups.inspectHover")));
            if (snapshots.canEdit() && backup.restorable()) {
               row = row.append(Component.text(" ")).append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.restore") + "]", EditorCommand.ROOT + " backups restore " + backup.id(), EditorCommand.tr(source, "chat.backups.restoreHover")));
            }
            if (snapshots.canEdit()) {
               row = row.append(Component.text(" ")).append(this.pinButton(source, backup));
            }

            source.sendMessage(row);
            if (!backup.restorable()) {
               source.sendMessage(Component.text("    " + EditorCommand.tr(source, "chat.backups.list.unavailable", "reason", Messages.render(source, backup.unavailableText())), NamedTextColor.YELLOW));
            }

            continue;
         }

         source.sendMessage(
            Component.text("  " + (window.firstIndex() + i) + ". ", NamedTextColor.DARK_GRAY)
               .append(Component.text(backupTime(source, backup.timestamp()), NamedTextColor.WHITE))
               .append(Component.text("  |  " + EditorCommand.tr(source, "chat.backups.bytes", "size", backup.sizeBytes()) + "  |  " + status
                  + (backup.protectedSnapshot() ? "  |  " + EditorCommand.tr(source, "chat.backups.pin.mark") : ""), NamedTextColor.GRAY))
         );
         if (!backup.restorable()) {
            source.sendMessage(Component.text("      " + EditorCommand.tr(source, "chat.backups.list.unavailable", "reason", Messages.render(source, backup.unavailableText())), NamedTextColor.YELLOW));
         }

         Component actions = Component.text("      ", NamedTextColor.WHITE)
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.inspect") + "]", EditorCommand.ROOT + " backups show " + backup.id(), EditorCommand.tr(source, "chat.backups.inspectHover")));
         if (snapshots.canEdit() && backup.restorable()) {
            actions = actions
               .append(Component.text("  ", NamedTextColor.WHITE))
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.restore") + "]", EditorCommand.ROOT + " backups restore " + backup.id(), EditorCommand.tr(source, "chat.backups.restoreHover")));
         }
         if (snapshots.canEdit()) {
            actions = actions.append(Component.text("  ", NamedTextColor.WHITE)).append(this.pinButton(source, backup));
         }

         source.sendMessage(actions);
      }

      this.backupPager(source, () -> EditorCommand.ROOT + " backups snapshots " + EditorCommand.singular(kind) + " " + targetName, window);
      if (!(source instanceof ConsoleCommandSource)) {
         source.sendMessage(Component.text("  ").append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.back") + "]", EditorCommand.ROOT + " backups " + EditorCommand.pluralPath(kind), EditorCommand.tr(source, "chat.backups.backFilesHover"))));
      }

      return 1;
   }

   /** {@code editor backups show <id>}: inspect one snapshot without writing anything. */
   int backupShow(CommandSource source, String id) {
      BackupService backups = this.backupService(source);
      if (backups == null) {
         return 1;
      }

      EditorBrowser.View view;
      try {
         view = this.owner.browser.backupInspect(this.owner.actor(source), id);
      } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
         return this.owner.error(source, Messages.render(source, e));
      }

      if (!(view instanceof EditorBrowser.BackupInspect inspect)) {
         return this.owner.failure(source, view);
      }

      BackupService.Preview preview = inspect.preview();
      BackupService.Backup backup = preview.backup();
      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.backups.show.heading", "id", backup.id()), NamedTextColor.GOLD))
            .append(Component.text("  (" + backup.snapshotName() + ")", NamedTextColor.GRAY))
      );
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.show.target", "path", backup.targetPath()), NamedTextColor.AQUA));
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.show.time", "time", backupTime(source, backup.timestamp()), "size", backup.sizeBytes()), NamedTextColor.AQUA));
      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.backups.effect") + " ", NamedTextColor.AQUA).append(Component.text(
            preview.operation() == BackupService.Operation.RECREATE
               ? EditorCommand.tr(source, "chat.backups.show.recreate", "path", backup.targetPath())
               : EditorCommand.tr(source, "chat.backups.show.overwrite"),
            NamedTextColor.WHITE
         ))
      );
      if (preview.privileged()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.privileged", "permission", EditorPermission.PRIVILEGED), NamedTextColor.YELLOW));
      }

      if (!backup.restorable()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.show.notRestorable", "reason", Messages.render(source, backup.unavailableText())), NamedTextColor.YELLOW));
      }

      source.sendMessage(Component.text(
         "  " + EditorCommand.tr(source, preview.wouldBeAccepted() ? "chat.backups.show.valid" : "chat.backups.show.invalid"),
         preview.wouldBeAccepted() ? NamedTextColor.GREEN : NamedTextColor.RED
      ));
      if (!preview.wouldBeAccepted()) {
         this.sendProblems(source, preview.validation());
      }

      this.sendBackupDiff(source, preview);
      Component actions = Component.text("  ", NamedTextColor.WHITE)
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.back") + "]", EditorCommand.ROOT + " backups snapshots " + EditorCommand.singular(backup.kind()) + " " + backup.targetName(), EditorCommand.tr(source, "chat.backups.backHover")));
      if (inspect.canEdit() && backup.restorable() && preview.wouldBeAccepted()) {
         actions = actions
            .append(Component.text("  ", NamedTextColor.WHITE))
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.restore") + "]", EditorCommand.ROOT + " backups restore " + backup.id(), EditorCommand.tr(source, "chat.backups.restoreHover")));
      }
      if (inspect.canEdit()) {
         actions = actions.append(Component.text("  ", NamedTextColor.WHITE)).append(this.pinButton(source, backup));
      }

      source.sendMessage(actions);
      return 1;
   }

   /** M30: [Pin] / [Unpin]: a pinned version is never removed by the automatic clean-up (editor.backups.max-per-file). */
   private Component pinButton(CommandSource source, BackupService.Backup backup) {
      boolean pinned = backup.protectedSnapshot();
      return EditorCommand.control(source,
         "[" + EditorCommand.tr(source, pinned ? "chat.backups.pin.unpinButton" : "chat.backups.pin.pinButton") + "]",
         EditorCommand.ROOT + " backups " + (pinned ? "unpin " : "pin ") + backup.id(),
         EditorCommand.tr(source, pinned ? "chat.backups.pin.unpinHover" : "chat.backups.pin.pinHover"));
   }

   /** M30: {@code editor backups pin|unpin <id>}: keeps a version from the automatic clean-up, or lets it go again. */
   int backupPin(CommandSource source, String id, boolean pin) {
      BackupService backups = this.backupService(source);
      if (backups == null) {
         return 1;
      }

      Optional<BackupService.Backup> updated;
      try {
         updated = backups.setProtected(this.owner.actor(source), id, pin);
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      } catch (java.io.IOException e) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.backups.pin.failed", "error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
      }
      if (updated.isEmpty()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.backups.pin.missing"));
      }

      BackupService.Backup backup = updated.get();
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         EditorCommand.tr(source, backup.protectedSnapshot() ? "chat.backups.pin.pinned" : "chat.backups.pin.unpinned",
            "file", backup.targetName(), "time", backupTime(source, backup.timestamp())),
         NamedTextColor.GREEN)));
      source.sendMessage(Component.text("  ").append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.back") + "]",
         EditorCommand.ROOT + " backups snapshots " + EditorCommand.singular(backup.kind()) + " " + backup.targetName(), EditorCommand.tr(source, "chat.backups.backHover"))));
      return 1;
   }

   /** {@code editor backups restore <id>}: deliberately start a restore and show the destructive review. */
   int backupRestore(CommandSource source, String id) {
      BackupService backups = this.backupService(source);
      if (backups == null) {
         return 1;
      }

      BackupService.TicketResult result;
      try {
         result = backups.beginRestore(this.owner.actor(source), id);
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      }

      if (result instanceof BackupService.Refused refused) {
         return this.owner.error(source, Messages.render(source, refused.text()));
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
   int backupConfirm(CommandSource source, String token) {
      BackupService backups = this.backupService(source);
      if (backups == null) {
         return 1;
      }

      EditorActor actor = this.owner.actor(source);
      boolean atConfirmStage = backups.pending(actor)
         .filter(pending -> pending.token().equals(token) && pending.stage() == BackupService.Stage.CONFIRM)
         .isPresent();
      if (atConfirmStage) {
         BackupService.RestoreResult result;
         try {
            result = backups.restore(actor, token);
         } catch (EditorService.EditorPermissionException e) {
            return this.owner.error(source, Messages.render(source, e));
         }

         return this.renderRestoreResult(source, result);
      }

      BackupService.TicketResult advanced;
      try {
         advanced = backups.advance(actor, token);
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      }

      if (advanced instanceof BackupService.Refused refused) {
         return this.owner.error(source, Messages.render(source, refused.text()));
      }

      BackupService.Ticket ticket = ((BackupService.Issued) advanced).ticket();
      Optional<BackupService.Preview> preview;
      try {
         preview = backups.preview(actor, ticket.backupId());
      } catch (Exception e) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.backups.reread", "reason", Messages.render(source, e)));
      }

      if (preview.isEmpty()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.backups.gone"));
      }

      this.sendRestoreReview(source, preview.get(), ticket, true);
      return 1;
   }

   /** {@code editor backups cancel <token>}: discard exactly the pending restore this token names. */
   int backupCancel(CommandSource source, String token) {
      BackupService backups = this.backupService(source);
      if (backups == null) {
         return 1;
      }

      boolean cancelled = backups.cancel(this.owner.actor(source), token);
      source.sendMessage(
         Usefuls.PREFIX.append(
            cancelled
               ? Component.text(EditorCommand.tr(source, "chat.backups.cancelled"), NamedTextColor.WHITE)
               : Component.text(EditorCommand.tr(source, "chat.backups.noPending"), NamedTextColor.GRAY)
         )
      );
      return 1;
   }

   private void sendRestoreReview(CommandSource source, BackupService.Preview preview, BackupService.Ticket ticket, boolean confirmed) {
      BackupService.Backup backup = preview.backup();
      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(
            EditorCommand.tr(source, confirmed ? "chat.backups.review.confirmHeading" : "chat.backups.review.heading", "path", backup.targetPath(), "time", backupTime(source, backup.timestamp())),
            confirmed ? NamedTextColor.YELLOW : NamedTextColor.GOLD
         ))
      );
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.review.snapshot", "name", backup.snapshotName(), "size", backup.sizeBytes(), "id", backup.id()), NamedTextColor.GRAY));
      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.backups.effect") + " " + (preview.operation() == BackupService.Operation.RECREATE
            ? EditorCommand.tr(source, "chat.backups.review.recreate", "path", backup.targetPath())
            : EditorCommand.tr(source, "chat.backups.review.overwrite")), NamedTextColor.GRAY)
      );
      if (preview.privileged()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.privileged", "permission", EditorPermission.PRIVILEGED), NamedTextColor.YELLOW));
      }

      if (!preview.wouldBeAccepted()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.review.revalidated"), NamedTextColor.RED));
         this.sendProblems(source, preview.validation());
      }

      this.sendBackupDiff(source, preview);
      Component controls = Component.text("  ", NamedTextColor.WHITE)
         .append(EditorCommand.control(
            source,
            "[" + EditorCommand.tr(source, confirmed ? "chat.button.confirmRestore" : "chat.button.review") + "]",
            EditorCommand.ROOT + " backups confirm " + ticket.token(),
            EditorCommand.tr(source, confirmed ? "chat.backups.review.confirmHover" : "chat.backups.review.reviewHover")
         ))
         .append(Component.text("  ", NamedTextColor.WHITE))
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.cancel") + "]", EditorCommand.ROOT + " backups cancel " + ticket.token(), EditorCommand.tr(source, "chat.backups.review.cancelHover")).color(source instanceof ConsoleCommandSource ? NamedTextColor.AQUA : NamedTextColor.RED));
      source.sendMessage(controls);
      if (!confirmed) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.review.second"), NamedTextColor.DARK_GRAY));
      }
   }

   private void sendBackupDiff(CommandSource source, BackupService.Preview preview) {
      if (preview.operation() == BackupService.Operation.RECREATE) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.diff.missing"), NamedTextColor.AQUA));
         return;
      }

      if (preview.diffUnavailable()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.diff.tooLarge"), NamedTextColor.AQUA));
         return;
      }

      if (preview.diff().isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.diff.none"), NamedTextColor.AQUA));
         return;
      }

      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.diff.heading", "added", preview.added(), "removed", preview.removed()), NamedTextColor.AQUA));
      for (BackupService.DiffLine line : preview.diff()) {
         NamedTextColor colour = line.op() == '+' ? NamedTextColor.GREEN : line.op() == '-' ? NamedTextColor.RED : NamedTextColor.GRAY;
         source.sendMessage(Component.text("    " + line.op() + " " + line.text(), colour));
      }

      if (preview.diffTruncated()) {
         source.sendMessage(Component.text("    ... (" + EditorCommand.tr(source, "chat.backups.diff.truncated") + ")", NamedTextColor.DARK_GRAY));
      }
   }

   private int renderRestoreResult(CommandSource source, BackupService.RestoreResult result) {
      if (result.restored()) {
         String recovery = result.recoveryBackup() == null ? EditorCommand.tr(source, "chat.backups.result.noPrevious") : EditorCommand.tr(source, "chat.backups.result.safety", "backup", result.recoveryBackup());
         source.sendMessage(
            Usefuls.PREFIX.append(Component.text(
               EditorCommand.tr(source, result.recreated() ? "chat.backups.result.recreated" : "chat.backups.result.restored", "path", result.targetPath(), "time", backupTime(source, result.snapshotTimestamp())),
               NamedTextColor.GREEN
            )).append(Component.text("  " + recovery + ".", NamedTextColor.GRAY))
         );
         this.backupNav(source);
         return 1;
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.backups.result.refused", "status", result.status(), "reason", Messages.render(source, result.text())), NamedTextColor.RED)));
      this.sendProblems(source, result.problems());
      if (!(source instanceof ConsoleCommandSource)) {
         this.backupNav(source);
         return 1;
      }

      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.backups.result.unchanged", "command", this.owner.commandRoot(source) + " backups commands | triggers"), NamedTextColor.DARK_GRAY));
      return 1;
   }

   /** Back to the backup list and to the menu, after a restore finished or was refused. */
   private void backupNav(CommandSource source) {
      if (source instanceof ConsoleCommandSource) {
         return;
      }

      source.sendMessage(
         Component.text("  ")
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.editor.menu.backups") + "]", EditorCommand.ROOT + " backups", EditorCommand.tr(source, "chat.backups.backRootHover")))
            .append(Component.text(" "))
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.menu") + "]", EditorCommand.ROOT, EditorCommand.tr(source, "chat.editor.menu.backHover")))
      );
   }

   private void sendProblems(CommandSource source, Problems problems) {
      if (problems == null) {
         return;
      }

      int shown = 0;
      for (var entry : problems.entries()) {
         if (shown++ >= 8) {
            source.sendMessage(Component.text("    " + EditorCommand.tr(source, "chat.editor.andMore"), NamedTextColor.GRAY));
            break;
         }

         boolean isError = entry.level() == Problems.Level.ERROR;
         source.sendMessage(Component.text("    " + (isError ? "ERROR " : "WARN ") + Messages.render(source, entry), isError ? NamedTextColor.RED : NamedTextColor.YELLOW));
      }
   }

   private void backupPager(CommandSource source, java.util.function.Supplier<String> base, Page<?> window) {
      Component footer = Component.text("");
      if (window.hasPrevious()) {
         footer = footer.append(EditorCommand.control(source, "[< " + EditorCommand.tr(source, "chat.editor.list.prev") + "]", base.get() + " " + (window.page() - 1), EditorCommand.tr(source, "chat.editor.list.prevHover")));
      }

      footer = footer.append(Component.text("  " + EditorCommand.tr(source, "chat.editor.list.page", "page", window.page(), "pages", window.pages()) + "  ", NamedTextColor.DARK_GRAY));
      if (window.hasNext()) {
         footer = footer.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.editor.list.next") + " >]", base.get() + " " + (window.page() + 1), EditorCommand.tr(source, "chat.editor.list.nextHover")));
      }

      source.sendMessage(footer);
   }
}
