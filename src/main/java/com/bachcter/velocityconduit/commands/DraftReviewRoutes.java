package com.bachcter.velocityconduit.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunInput;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.FlowPreview;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * Routes carved out of the main chat dispatch for the M14 drafts/review views, M8-F1 diff/flow preview and
 * M9-F2 dry run.
 */
final class DraftReviewRoutes {
   private final EditorCommand owner;

   DraftReviewRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   /** The open draft's state word with its colour: a validated draft is green, anything else yellow. */
   private static NamedTextColor draftColour(String state) {
      return "VALIDATED".equalsIgnoreCase(state) ? NamedTextColor.GREEN : NamedTextColor.YELLOW;
   }

   /** The editor command that opens a definition: the command form or the trigger editor. */
   private static String editCommand(DraftTarget.Kind kind, String name) {
      return kind == DraftTarget.Kind.COMMAND ? EditorCommand.ROOT + " form command " + name : EditorCommand.ROOT + " trigger " + name;
   }

   /**
    * A player's draft screen: what is open and the next steps as buttons. Review checks the draft and offers Apply;
    * nothing is written by this screen.
    */
   private int draftScreen(CommandSource source, EditorActor actor, EditorBrowser.DraftView draft) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.drafts.heading"), NamedTextColor.GOLD)));
      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.editor.drafts.target", "kind", EditorCommand.kindWord(source, draft.kind()), "name", draft.name(), "file", draft.file()), NamedTextColor.WHITE)
      );
      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.editor.drafts.state", "revision", draft.revision(), "state", draft.state()), draftColour(draft.state()))
      );
      DraftSession session = this.owner.browser.service().sessions().find(actor.id()).orElse(null);
      String cancelToken = session == null ? "" : session.cancelToken().toString();
      String cancelCommand = cancelToken.isEmpty() ? EditorCommand.ROOT + " cancel" : EditorCommand.ROOT + " cancel " + cancelToken;
      Component first = Component.text("  ")
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.review") + "]", EditorCommand.ROOT + " review", EditorCommand.tr(source, "chat.editor.drafts.reviewHover")))
         .append(Component.text(" "))
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.keepEditing") + "]", editCommand(draft.kind(), draft.name()), EditorCommand.tr(source, "chat.editor.review.keepHover")))
         .append(Component.text(" "))
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.discard") + "]", cancelCommand, EditorCommand.tr(source, "chat.editor.op.cancelHover")).color(NamedTextColor.RED));
      source.sendMessage(first);
      source.sendMessage(
         Component.text("  ").append(this.draftViewButtons(source, draft.kind(), "drafts"))
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.menu") + "]", EditorCommand.ROOT, EditorCommand.tr(source, "chat.editor.menu.backHover")))
      );
      return 1;
   }

   /** Review, Keep editing and the other read-only views of the open draft, for the screens that show one of them. */
   private Component draftNav(CommandSource source, DraftTarget.Kind kind, String current) {
      DraftSession session = this.owner.browser.service().sessions().find(this.owner.actor(source).id()).orElse(null);
      Component row = Component.text("  ")
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.review") + "]", EditorCommand.ROOT + " review", EditorCommand.tr(source, "chat.editor.drafts.reviewHover")))
         .append(Component.text(" "));
      if (session != null) {
         row = row.append(this.owner.keepEditingButton(source, session)).append(Component.text(" "));
      }

      return row.append(this.draftViewButtons(source, kind, current));
   }

   /** The read-only views of the open draft (diff, flow, dry run) as buttons, leaving out {@code current}. */
   private Component draftViewButtons(CommandSource source, DraftTarget.Kind kind, String current) {
      Component row = Component.empty();
      String[][] views = {
         {"diff", "chat.button.diff", "chat.editor.review.diffHover"},
         {"preview", "chat.button.flow", "chat.editor.review.flowHover"},
         {"dryrun", "chat.button.dryRun", "chat.editor.drafts.dryRunHover"}
      };
      for (String[] view : views) {
         if (view[0].equals(current)) {
            continue;
         }

         row = row.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, view[1]) + "]", EditorCommand.ROOT + " " + view[0], EditorCommand.tr(source, view[2]))).append(Component.text(" "));
      }

      DraftSession open = this.owner.browser.service().sessions().find(this.owner.actor(source).id()).orElse(null);
      if (open != null && !(source instanceof ConsoleCommandSource)) {
         row = row.append(this.owner.playButton(source, open.target().kind(), open.target().name())).append(Component.text(" "));
      }

      return row;
   }

   /** {@code editor review}: re-validate the open draft and offer Apply / Discard, as after an edit. */
   int reviewDraft(CommandSource source) {
      EditorActor actor = this.owner.actor(source);
      var current = this.owner.browser.currentDraft(actor);
      if (current.isEmpty()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.draft.none"), NamedTextColor.GRAY)));
         return 1;
      }

      var draft = current.get();
      return this.owner.operate(source, actor, () -> this.owner.browser.reviewOpenDraft(actor), EditorCommand.tr(source, "chat.editor.op.reviewDraft", "kind", EditorCommand.kindWord(source, draft.kind()), "name", draft.name()));
   }

   int drafts(CommandSource source) {
      var actor = this.owner.actor(source);
      var current = this.owner.browser.currentDraft(actor);
      if (current.isEmpty()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.draft.none"), NamedTextColor.GRAY)));
         return 1;
      }

      var draft = current.get();
      if (!(source instanceof ConsoleCommandSource)) {
         return this.draftScreen(source, actor, draft);
      }

      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(EditorCommand.tr(source, "chat.editor.draft.open") + " ", NamedTextColor.GOLD))
            .append(Component.text(EditorCommand.tr(source, "chat.editor.draft.detail", "kind", EditorCommand.kindWord(source, draft.kind()), "name", draft.name(), "file", draft.file(), "revision", draft.revision(), "state", draft.state()), NamedTextColor.WHITE))
      );
      DraftSession session = this.owner.browser.service().sessions().find(actor.id()).orElse(null);
      String cancelToken = session == null ? "" : session.cancelToken().toString();
      String cancelCommand = cancelToken.isEmpty() ? EditorCommand.ROOT + " cancel" : EditorCommand.ROOT + " cancel " + cancelToken;
      source.sendMessage(Component.text("  ", NamedTextColor.WHITE).append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.cancel") + "]", cancelCommand, EditorCommand.tr(source, "chat.editor.op.cancelHover"))));
      return 1;
   }

   // ---- M8-F1: configuration diff and static flow preview --------------------------------------------

   /** The longest a diff line is printed in chat or console before it is cut. */
   static final int DIFF_LINE_WIDTH = 160;

   int diff(CommandSource source) {
      EditorBrowser.View view = this.owner.browser.diff(this.owner.actor(source));
      if (!(view instanceof EditorBrowser.DiffView diff)) {
         return this.owner.failure(source, view);
      }

      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(EditorCommand.tr(source, "chat.editor.diff.heading", "name", diff.name(), "file", diff.file(), "revision", diff.revision()), NamedTextColor.GOLD))
      );
      for (com.bachcter.velocityconduit.i18n.Text line : diff.lineTexts()) {
         String text = Messages.render(source, line);
         // M34b: a long message is one very long line; the chat and console show the start (Weditor's Review has the exact diff)
         if (text.length() > DIFF_LINE_WIDTH) {
            text = text.substring(0, DIFF_LINE_WIDTH - 3) + "...";
         }

         boolean coloured = !(source instanceof ConsoleCommandSource);
         NamedTextColor colour = coloured && text.startsWith("+") ? NamedTextColor.GREEN : coloured && text.startsWith("-") ? NamedTextColor.RED : NamedTextColor.GRAY;
         source.sendMessage(Component.text("  " + text, colour));
      }

      if (!(source instanceof ConsoleCommandSource)) {
         source.sendMessage(this.draftNav(source, diff.kind(), "diff"));
         return 1;
      }

      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.flowLink", "command", this.owner.commandRoot(source) + " preview") + "   " + this.owner.confirmationHint(source), NamedTextColor.DARK_GRAY));
      return 1;
   }

   int flow(CommandSource source) {
      EditorBrowser.View view = this.owner.browser.flow(this.owner.actor(source));
      if (!(view instanceof EditorBrowser.FlowView rendered)) {
         return this.owner.failure(source, view);
      }

      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(EditorCommand.tr(source, "chat.editor.flow.heading"), NamedTextColor.GOLD))
      );
      this.sendPreview(source, rendered.preview(), 30);
      if (!(source instanceof ConsoleCommandSource)) {
         source.sendMessage(this.draftNav(source, rendered.preview().kind(), "preview"));
         return 1;
      }

      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.diffLink", "command", this.owner.commandRoot(source) + " diff") + "   " + this.owner.confirmationHint(source), NamedTextColor.DARK_GRAY));
      return 1;
   }

   // ---- M9-F2 S3: contextual dry run ------------------------------------------------------------------

   /** The maximum trace lines shown; the rest is elided so a large draft cannot flood chat (M9-F2 S3 output limit). */
   private static final int DRY_RUN_LINE_LIMIT = 40;

   /**
    * {@code editor dryrun [<facts>]}: traces the open draft's path for hypothetical facts. The facts are typed in chat
    * and labelled HYPOTHETICAL; the trace is a prediction, rendered apart from any live value. Nothing is executed.
    */
   int dryRun(CommandSource source, String input) {
      DryRunInput.Result parsed = DryRunInput.parse(input);
      if (!parsed.ok()) {
         for (com.bachcter.velocityconduit.i18n.Text problem : parsed.problemTexts()) {
            this.owner.error(source, Messages.render(source, problem));
         }

         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.dryrun.facts", "command", this.owner.commandRoot(source) + " dryrun " + DryRunInput.USAGE), NamedTextColor.GRAY));
         return 1;
      }

      EditorBrowser.View view = this.owner.browser.dryRun(this.owner.actor(source), parsed.context());
      if (!(view instanceof EditorBrowser.DryRunView rendered)) {
         return this.owner.failure(source, view);
      }

      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(
            EditorCommand.tr(source, "chat.editor.dryrun.heading", "name", rendered.name()),
            NamedTextColor.GOLD
         ))
      );
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.dryrun.assumed"), NamedTextColor.AQUA));
      for (String line : rendered.context().describe()) {
         source.sendMessage(Component.text("    " + line, NamedTextColor.GRAY));
      }

      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.dryrun.trace"), NamedTextColor.AQUA));
      this.sendTrace(source, rendered.trace(), DRY_RUN_LINE_LIMIT);
      if (!(source instanceof ConsoleCommandSource)) {
         DraftSession open = this.owner.browser.service().sessions().find(this.owner.actor(source).id()).orElse(null);
         DraftTarget.Kind openKind = open == null ? DraftTarget.Kind.TRIGGER : open.target().kind();
         if (openKind != DraftTarget.Kind.TRIGGER) {
            // M31: a command is tried with the line a player types
            String line = "/" + (open == null ? rendered.name() : open.target().name());
            Component tries = Component.text("  " + EditorCommand.tr(source, "chat.editor.dryrun.tryLabel") + " ", NamedTextColor.GRAY)
               .append(EditorCommand.control(source, "[" + line + "]", EditorCommand.ROOT + " dryrun line " + line, EditorCommand.tr(source, "chat.editor.dryrun.lineHover", "line", line)))
               .append(Component.text(" "))
               .append(EditorCommand.promptButton("[" + EditorCommand.tr(source, "chat.editor.dryrun.moreFacts") + "]", EditorCommand.ROOT + " dryrun permission all line " + line + " ",
                  EditorCommand.tr(source, "chat.editor.dryrun.lineMoreHover", "syntax", DryRunInput.USAGE)));
            source.sendMessage(tries);
            source.sendMessage(this.draftNav(source, openKind, "dryrun"));
            return 1;
         }

         Component events = Component.text("  " + EditorCommand.tr(source, "chat.editor.dryrun.tryLabel") + " ", NamedTextColor.GRAY);
         for (String event : List.of("join", "first_join", "server_switch", "disconnect")) {
            events = events.append(EditorCommand.control(source, "[" + event + "]", EditorCommand.ROOT + " dryrun event " + event, EditorCommand.tr(source, "chat.editor.dryrun.eventHover", "event", event))).append(Component.text(" "));
         }

         events = events.append(EditorCommand.promptButton("[" + EditorCommand.tr(source, "chat.editor.dryrun.moreFacts") + "]", EditorCommand.ROOT + " dryrun event join", EditorCommand.tr(source, "chat.editor.dryrun.moreHover", "syntax", DryRunInput.USAGE)));
         source.sendMessage(events);
         source.sendMessage(this.draftNav(source, DraftTarget.Kind.TRIGGER, "dryrun"));
         return 1;
      }

      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.dryrun.other", "command", this.owner.commandRoot(source) + " dryrun " + DryRunInput.USAGE), NamedTextColor.DARK_GRAY));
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

   void sendPreview(CommandSource source, FlowPreview.Preview preview, int limit) {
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
