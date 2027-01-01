package com.bachcter.velocityconduit.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.editor.DefinitionFileManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M30: the YAML files of commands and triggers from chat and the console, the twin of Weditor's file actions
 * ({@code /api/commands/files}, {@code /api/triggers/files}). Both call the same {@link DefinitionFileManager}, so the
 * rules are the same: renaming or deleting a file the editor did not create (default or hand-written) needs a
 * confirmation, and deleting one is confirmed only from the console, as Weditor asks for a console code. The
 * confirmation carries the file's fingerprint, so a file changed meanwhile is refused instead of replaced. A file with
 * an open draft of the same person is never renamed or deleted under it.
 *
 * <pre>
 *   editor files commands|triggers
 *   editor file create &lt;kind&gt; &lt;file&gt;
 *   editor file rename &lt;kind&gt; &lt;file&gt; &lt;new&gt; [confirm &lt;fingerprint&gt;]
 *   editor file delete &lt;kind&gt; &lt;file&gt; [confirm &lt;fingerprint&gt;]
 *   editor new &lt;kind&gt; &lt;name&gt; &lt;file&gt;      a new definition inside that file
 * </pre>
 */
final class FileRoutes {
   private final EditorCommand owner;

   FileRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   /** The YAML files of one kind, with their origin and how many definitions each holds. */
   int files(CommandSource source, DraftTarget.Kind kind) {
      EditorActor actor = this.owner.actor(source);
      List<DefinitionFileManager.FileEntry> files;
      try {
         this.owner.browser.listing(actor, kind, "", 1, 1); // the browse permission, as the definitions list asks for it
         files = this.owner.browser.service().files().list(kind, this.owner.browser.catalog().all(kind));
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      } catch (Exception e) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.files.listFailed", "error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
      }

      String plural = EditorCommand.pluralPath(kind);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.files.heading", "kind", plural, "count", files.size()), NamedTextColor.GOLD)));
      if (files.isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.list.none"), NamedTextColor.GRAY));
      }

      String singular = EditorCommand.singular(kind);
      for (DefinitionFileManager.FileEntry file : files) {
         Component row = Component.text("  " + file.name(), NamedTextColor.WHITE)
            .append(Component.text("  " + EditorCommand.tr(source, "chat.files.row", "origin", file.origin(), "count", file.definitions()), NamedTextColor.GRAY));
         if (!(source instanceof ConsoleCommandSource)) {
            row = row.append(Component.text(" "))
               .append(EditorCommand.suggestButton("[" + EditorCommand.tr(source, "chat.button.add") + "]",
                  EditorCommand.ROOT + " new " + singular + " <name> " + file.name(), EditorCommand.tr(source, "chat.files.addHover", "file", file.name())))
               .append(Component.text(" "))
               .append(EditorCommand.suggestButton("[" + EditorCommand.tr(source, "chat.button.rename") + "]",
                  EditorCommand.ROOT + " file rename " + singular + " " + file.name() + " ", EditorCommand.tr(source, "chat.files.renameHover", "file", file.name())))
               .append(Component.text(" "))
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.delete") + "]",
                  EditorCommand.ROOT + " file delete " + singular + " " + file.name(), EditorCommand.tr(source, "chat.files.deleteHover", "file", file.name())).color(NamedTextColor.RED));
         }
         source.sendMessage(row);
      }

      if (source instanceof ConsoleCommandSource) {
         source.sendMessage(Component.text("  " + EditorCommand.ROOT.substring(1) + " file create|rename|delete " + singular + " <file> ...", NamedTextColor.DARK_GRAY));
      } else {
         source.sendMessage(Component.text("  ").append(EditorCommand.suggestButton("[" + EditorCommand.tr(source, "chat.files.create") + "]",
            EditorCommand.ROOT + " file create " + singular + " ", EditorCommand.tr(source, "chat.files.createHover"))));
      }
      return 1;
   }

   int create(CommandSource source, DraftTarget.Kind kind, String name) {
      EditorActor actor = this.owner.actor(source);
      try {
         return this.report(source, kind, this.owner.browser.service().files().create(actor, kind, name));
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      }
   }

   /** Renames a YAML file; a default or hand-written one asks first (fingerprint is null on the first call). */
   int rename(CommandSource source, DraftTarget.Kind kind, String from, String to, String fingerprint) {
      EditorActor actor = this.owner.actor(source);
      if (this.hasOwnDraftIn(actor, kind, from)) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.files.openDraft", "file", from));
      }
      try {
         Optional<DefinitionFileManager.FileEntry> file = this.find(kind, from);
         String expected = fingerprint != null ? fingerprint : file.map(DefinitionFileManager.FileEntry::fingerprint).orElse(null);
         DefinitionFileManager.Mutation mutation = this.owner.browser.service().files().rename(actor, kind, from, to, expected, fingerprint != null);
         if (mutation.confirmationRequired()) {
            source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, mutation.text()), NamedTextColor.YELLOW)));
            this.confirmLine(source, kind, EditorCommand.ROOT + " file rename " + EditorCommand.singular(kind) + " " + from + " " + to + " confirm " + expected,
               EditorCommand.tr(source, "chat.files.confirmRenameHover", "file", from, "to", to));
            return 1;
         }
         return this.report(source, kind, mutation);
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      } catch (Exception e) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.files.listFailed", "error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
      }
   }

   /**
    * Deletes a YAML file and every definition in it. The first call only says what would go and asks; the confirmation
    * carries the fingerprint. A default or hand-written file is confirmed only from the console.
    */
   int delete(CommandSource source, DraftTarget.Kind kind, String name, String fingerprint) {
      EditorActor actor = this.owner.actor(source);
      if (this.hasOwnDraftIn(actor, kind, name)) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.files.openDraft", "file", name));
      }
      Optional<DefinitionFileManager.FileEntry> found;
      try {
         this.owner.browser.listing(actor, kind, "", 1, 1);
         found = this.find(kind, name);
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      } catch (Exception e) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.files.listFailed", "error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
      }
      if (found.isEmpty()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.files.notFound", "file", name));
      }

      DefinitionFileManager.FileEntry file = found.get();
      boolean editorOwned = "editor".equals(file.origin());
      boolean console = source instanceof ConsoleCommandSource;
      String confirm = EditorCommand.ROOT + " file delete " + EditorCommand.singular(kind) + " " + file.name() + " confirm " + file.fingerprint();
      if (fingerprint == null) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            EditorCommand.tr(source, "chat.files.deleteAsk", "file", file.name(), "count", file.definitions(), "origin", file.origin()), NamedTextColor.YELLOW)));
         if (!editorOwned && !console) {
            // Weditor asks for a console code here too: a default or hand-written file is not deleted from a game client.
            source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.files.consoleOnly", "origin", file.origin()), NamedTextColor.GRAY));
            source.sendMessage(Component.text("  " + confirm.substring(1), NamedTextColor.AQUA));
            return 1;
         }
         this.confirmLine(source, kind, confirm, EditorCommand.tr(source, "chat.files.confirmDeleteHover", "file", file.name()));
         return 1;
      }

      if (!editorOwned && !console) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.files.consoleOnly", "origin", file.origin()));
      }
      try {
         return this.report(source, kind, this.owner.browser.service().files().delete(actor, kind, file.name(), fingerprint, true));
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      }
   }

   /** A new definition inside the given YAML file, like Weditor's Add beside a file. */
   int createIn(CommandSource source, DraftTarget.Kind kind, String name, String file) {
      EditorActor actor = this.owner.actor(source);
      return this.owner.operate(source, actor, () -> this.owner.browser.create(actor, kind, name, EditorCommand.fresh(kind, name), file),
         EditorCommand.tr(source, "chat.editor.op.create", "kind", EditorCommand.kindWord(source, kind), "name", name));
   }

   private Optional<DefinitionFileManager.FileEntry> find(DraftTarget.Kind kind, String name) throws Exception {
      return this.owner.browser.service().files().list(kind, this.owner.browser.catalog().all(kind)).stream()
         .filter(entry -> entry.name().equalsIgnoreCase(name)).findFirst();
   }

   private boolean hasOwnDraftIn(EditorActor actor, DraftTarget.Kind kind, String name) {
      String path = (kind == DraftTarget.Kind.COMMAND ? "commands/" : "triggers/") + name;
      return this.owner.browser.currentDraft(actor).map(draft -> draft.file().equalsIgnoreCase(path)).orElse(false);
   }

   private void confirmLine(CommandSource source, DraftTarget.Kind kind, String command, String hover) {
      if (source instanceof ConsoleCommandSource) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.files.confirmConsole", "command", command.substring(1)), NamedTextColor.GRAY));
         return;
      }
      source.sendMessage(Component.text("  ")
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.confirm") + "]", command, hover).color(NamedTextColor.RED))
         .append(Component.text(" "))
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.files.backToFiles") + "]",
            EditorCommand.ROOT + " files " + EditorCommand.pluralPath(kind), EditorCommand.tr(source, "chat.files.backHover"))));
   }

   /** The result of a file action, then the file list again. */
   private int report(CommandSource source, DraftTarget.Kind kind, DefinitionFileManager.Mutation mutation) {
      String message = mutation.text() == null ? "" : Messages.render(source, mutation.text());
      if (mutation.status() >= 400 || !mutation.changed()) {
         return this.owner.error(source, message.isEmpty() ? EditorCommand.tr(source, "chat.files.failed") : message);
      }
      source.sendMessage(Usefuls.PREFIX.append(Component.text(message, NamedTextColor.GREEN))
         .append(mutation.path() == null ? Component.empty() : Component.text(" " + mutation.path(), NamedTextColor.WHITE)));
      if (mutation.backup() != null) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.files.backup", "backup", mutation.backup()), NamedTextColor.DARK_GRAY));
      }
      return this.files(source, kind);
   }
}
