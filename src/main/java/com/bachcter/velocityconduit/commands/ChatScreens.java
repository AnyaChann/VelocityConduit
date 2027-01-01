package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.commands.ChatPage.Bit;
import com.bachcter.velocityconduit.commands.ChatPage.Row;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorFeedback;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.OperationRegistry;
import com.bachcter.velocityconduit.editor.Page;
import com.bachcter.velocityconduit.editor.PresetService;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.velocitypowered.api.command.CommandSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.format.TextColor;

/**
 * M44b: the chat editor as a player sees it. It knows which page each of them has in front of them, so that every change is
 * answered with that page as it is then. Changes stay in the draft until they are saved on the review page; the console has
 * its own, typed way.
 */
final class ChatScreens {
   /** Definitions on a page of a list. */
   private static final int LISTED = 14;
   private static final int RECENT = 4;
   private static final int PRESETS_SHOWN = 4;
   private static final int ASKS = 500;
   /** More than any network has, for a list that is made of two. */
   private static final int ALL = 1_000_000;

   /**
    * What is in front of somebody.
    *
    * @param slot  the list of actions, as the commands name it; null for the one a definition starts with
    * @param extra what the page is about within that: a field, a group, what is searched for
    * @param sub   what is being chosen on it
    * @param n     which page of a long one
    */
   record Screen(String page, DraftTarget.Kind kind, String name, String part, String slot, int index, String extra, String sub, int n) {
      static Screen of(String page, DraftTarget.Kind kind) {
         return new Screen(page, kind, "", "", null, -1, "", "", 1);
      }

      static Screen of(String page, DraftTarget.Kind kind, String name, String part) {
         return new Screen(page, kind, name, part == null ? "" : part, null, -1, "", "", 1);
      }

      Screen page(String other) {
         return of(other, this.kind, this.name, this.part);
      }

      Screen part(String other) {
         return new Screen(this.page, this.kind, this.name, other, this.slot, this.index, this.extra, this.sub, 1);
      }

      Screen in(String list, int at) {
         return new Screen(this.page, this.kind, this.name, this.part, "actions".equals(list) || "".equals(list) ? null : list, at, this.extra, this.sub, this.n);
      }

      Screen with(String about) {
         return new Screen(this.page, this.kind, this.name, this.part, this.slot, this.index, about, "", 1);
      }

      Screen choosing(String what) {
         return new Screen(this.page, this.kind, this.name, this.part, this.slot, this.index, this.extra, what, 1);
      }

      Screen turn(int page) {
         return new Screen(this.page, this.kind, this.name, this.part, this.slot, this.index, this.extra, this.sub, page);
      }

      boolean about(DraftTarget.Kind kind, String name) {
         return this.kind == kind && !this.name.isEmpty() && this.name.equalsIgnoreCase(name);
      }
   }

   /** What is said above the lower line of a page, once. */
   private record Note(String text, TextColor colour, List<Bit> buttons) {
      Note(String text, TextColor colour) {
         this(text, colour, List.of());
      }
   }

   /** Something that is done only when one says yes: a new name, or that a definition goes. @param steps what the draft had behind it before, -1 when there was none */
   private record Asked(DraftSession session, int steps, String what, String yes, String then) {
   }

   private static final class Seat {
      private Screen now = Screen.of("home", null);
      private Screen next;
      private Asked asked;
      /** Whether several can be chosen on the page to choose from, so that a choice stays on it. */
      private boolean several;
      private final Deque<Screen> recent = new ArrayDeque<>();
      private final Map<DraftTarget.Kind, Integer> listed = new EnumMap<>(DraftTarget.Kind.class);
      /** What could be written from the pages shown last, and on which of them: a page further up in the chat still works. */
      private final Map<String, Screen> asks = new java.util.LinkedHashMap<>();
      /** A window is waiting for the answer: what is refused is said there. */
      private boolean catching;
      private String caught;
      /** Something stands before the chat: pages are not written there, and what one would have said is kept for the next. */
      private boolean quiet;
      private Note kept;
   }

   private final EditorCommand owner;
   private final Map<UUID, Seat> seats = new ConcurrentHashMap<>();

   ChatScreens(EditorCommand owner) {
      this.owner = owner;
   }

   private Seat seat(CommandSource source) {
      return this.seats.computeIfAbsent(this.owner.actor(source).id(), id -> new Seat());
   }

   /** Whether somebody uses the pages, where a draft is kept until they say what becomes of it. */
   boolean holds(UUID actor) {
      return this.seats.containsKey(actor);
   }

   void forget(UUID actor) {
      this.seats.remove(actor);
   }

   // ---- going about ----------------------------------------------------------------------------------------

   /** What a part of a command stands below; empty for the command itself. */
   static String above(String part) {
      int hash = part.indexOf('#');
      int last = hash >= 0 ? hash : part.lastIndexOf('/');
      return last < 0 ? "" : part.substring(0, last);
   }

   /** The page one comes from. */
   private static Screen parent(Screen at) {
      boolean inside = at.slot() != null;
      return switch (at.page()) {
         case "home" -> null;
         case "list", "find", "new", "help", "presets" -> at.extra().isEmpty() || !List.of("help", "presets").contains(at.page()) ? Screen.of("home", null) : Screen.of(at.page(), null);
         case "def" -> at.part().isEmpty() ? Screen.of("list", at.kind()) : at.part(above(at.part()));
         case "act" -> actions(at);
         case "add" -> actions(at);
         case "acts" -> {
            ActionScreens.Around around = ActionScreens.around(at.slot());
            yield around == null ? at.page("def") : at.page("act").in(around.slot(), around.index());
         }
         case "fields", "piece" -> at.page("act").in(at.slot(), at.index());
         case "choose", "if" -> {
            PieceScreens.Named piece = PieceScreens.Named.of(at.extra());
            yield at.index() < 0 ? at.page("def") : piece == null ? at.page("act").in(at.slot(), at.index()) : at.page("piece").in(at.slot(), at.index()).with(piece.piece());
         }
         default -> inside ? at.page("acts").in(at.slot(), -1) : at.page("def");
      };
   }

   /** The page that shows a list of actions: that of the definition for what it does, else its own. */
   static Screen actions(Screen at) {
      return at.slot() == null ? at.page("def") : at.page("acts").in(at.slot(), -1);
   }

   int open(CommandSource source, Screen screen) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         if (!screen.page().equals("review")) {
            this.takeBack(source, seat);
         }
         Note kept = seat.kept;
         seat.kept = null;
         return this.draw(source, seat, screen, kept);
      }
   }

   /** The list one came from, on the page it was on. */
   int list(CommandSource source, DraftTarget.Kind kind) {
      Seat seat = this.seat(source);
      return this.open(source, Screen.of("list", kind).turn(seat.now.name().isEmpty() ? 1 : seat.listed.getOrDefault(kind, 1)));
   }

   int turn(CommandSource source, int page) {
      return this.open(source, this.seat(source).now.turn(page));
   }

   /** Something is told on the page that is open. */
   int said(CommandSource source, String what) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         return this.draw(source, seat, seat.now, new Note(what, ChatPage.GOOD));
      }
   }

   /** A page, and what to do next in the chat box. */
   int told(CommandSource source, Screen screen, String what, Bit button) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         return this.draw(source, seat, screen, new Note(what, ChatPage.QUIET, List.of(button)));
      }
   }

   /** Something does not go; it is said on the page that is open. */
   int refused(CommandSource source, String why) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         return this.draw(source, seat, seat.now, new Note(why, ChatPage.BAD));
      }
   }

   private int draw(CommandSource source, Seat seat, Screen screen, Note said) {
      if (seat.catching && said != null && said.colour() == ChatPage.BAD) {
         seat.caught = said.text();
         return 1;
      }

      Note note = said;
      for (Screen next = screen; next != null; next = parent(next)) {
         Screen at = next;
         try {
            if (at.kind() != null) {
               // M36: a person holds a draft of each kind; the chat editor works on the one of the kind last browsed
               this.owner.browser.service().sessions().focus(this.owner.actor(source).id(), at.kind());
            }

            ChatSheet sheet = new ChatSheet(this.owner, source, at);
            if (!at.name().isEmpty() && sheet.entry == null) {
               throw new ChatSheet.Gone(Text.of("diag.editorBrowser.noNamed2", "kind", EditorCommand.singular(at.kind()), "name", at.name()));
            }
            if (note != null) {
               sheet.page.say(note.text(), note.colour(), note.buttons());
            }

            this.page(sheet, seat);
            seat.now = at;
            sheet.asks.keySet().forEach(key -> {
               seat.asks.remove(key);
               seat.asks.put(key, at);
            });
            while (seat.asks.size() > ASKS) {
               seat.asks.remove(seat.asks.keySet().iterator().next());
            }
            if (at.page().equals("def") && at.part().isEmpty()) {
               seat.recent.removeIf(one -> one.about(at.kind(), at.name()));
               seat.recent.addFirst(at.turn(1));
               while (seat.recent.size() > RECENT) {
                  seat.recent.removeLast();
               }
            } else if (at.page().equals("list") && at.extra().isEmpty()) {
               seat.listed.put(at.kind(), at.n());
            }
            if (seat.quiet) {
               seat.kept = said;
               return 1;
            }
            sheet.page.turned(at.n(), page -> EditorCommand.ROOT + " page " + page, sheet.tr("chat.page.turnHover"));
            sheet.page.send(source);
            return 1;
         } catch (ChatSheet.Gone gone) {
            note = note != null || gone.text() == null ? note : new Note(Messages.render(source, gone.text()), ChatPage.BAD);
         } catch (EditorService.EditorPermissionException denied) {
            return this.owner.error(source, Messages.render(source, denied));
         }
      }
      return 1;
   }

   // ---- M44c: windows --------------------------------------------------------------------------------------

   /** A change that may be refused. */
   interface Attempt {
      void run() throws com.mojang.brigadier.exceptions.CommandSyntaxException;
   }

   /** Does it. @return why it is refused, which is then not said on the page; null when it is done */
   String attempt(CommandSource source, Attempt work) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
      Seat seat = this.seat(source);
      synchronized (seat) {
         boolean outer = seat.catching;
         seat.catching = true;
         seat.caught = null;
         try {
            work.run();
            return seat.caught;
         } finally {
            seat.catching = outer;
         }
      }
   }

   /** Does a change while a chest stands before the chat. @return why it is refused, or null */
   String quietly(CommandSource source, java.util.function.IntSupplier work) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         boolean outer = seat.quiet;
         seat.quiet = true;
         try {
            return this.attempt(source, work::getAsInt);
         } catch (com.mojang.brigadier.exceptions.CommandSyntaxException never) {
            return null;
         } finally {
            seat.quiet = outer;
         }
      }
   }

   /** Something on a page is to be written: the page is made again unseen, for what stands there now. */
   int write(CommandSource source, String line) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         String key = line.trim();
         Screen at = seat.asks.getOrDefault(key, seat.now);
         ChatSheet sheet = null;
         ChatWindows.Form form = null;
         try {
            sheet = new ChatSheet(this.owner, source, at);
            if (at.name().isEmpty() || sheet.entry != null) {
               this.page(sheet, seat);
               form = sheet.asks.containsKey(key) ? sheet.asks.get(key).get() : null;
            }
         } catch (ChatSheet.Gone gone) {
            // said below
         } catch (EditorService.EditorPermissionException denied) {
            return this.owner.error(source, Messages.render(source, denied));
         }
         if (form == null) {
            return this.draw(source, seat, seat.now, new Note(this.tr(source, "chat.window.gone"), ChatPage.WARN));
         }
         if (this.owner.windows.has(source)) {
            seat.now = at;
            this.owner.windows.open(source, at, form);
            return 1;
         }

         // the box cannot hold what stands there
         String box = EditorCommand.ROOT + " " + key;
         return this.draw(source, seat, at, new Note(this.tr(source, "chat.window.tooSmall"), ChatPage.WARN, List.of(
            ChatPage.button(this.tr(source, "chat.page.weditor"), ChatPage.ACT, sheet.weditorAt(), this.tr(source, "chat.window.inWeditor")),
            ChatPage.type("[" + this.tr(source, "chat.window.anew") + "]", ChatPage.ACT, key.endsWith("=") ? box : box + " ", this.tr(source, "chat.window.anewHover")))));
      }
   }

   private void page(ChatSheet sheet, Seat seat) {
      switch (sheet.at.page()) {
         case "list", "find" -> this.list(sheet);
         case "new" -> this.create(sheet);
         case "help" -> HelpScreens.help(sheet);
         case "presets" -> this.presets(sheet);
         case "def" -> DefinitionScreens.def(sheet);
         case "more" -> DefinitionScreens.more(sheet);
         case "tools" -> DefinitionScreens.tools(sheet);
         case "ways" -> DefinitionScreens.ways(sheet);
         case "step" -> DefinitionScreens.step(sheet);
         case "choose" -> seat.several = sheet.at.index() >= 0 ? ActionScreens.choose(sheet) : DefinitionScreens.choose(sheet);
         case "acts" -> ActionScreens.acts(sheet);
         case "act" -> ActionScreens.act(sheet);
         case "fields" -> ActionScreens.fields(sheet);
         case "piece" -> PieceScreens.piece(sheet);
         case "add" -> ActionScreens.add(sheet);
         case "if" -> ConditionScreens.conditions(sheet);
         case "review" -> this.review(sheet, seat);
         default -> this.home(sheet, seat);
      }
   }

   // ---- changes --------------------------------------------------------------------------------------------

   /** Where one is after the change that comes, when that is not the page one is on. */
   void next(CommandSource source, Screen screen) {
      this.seat(source).next = screen;
   }

   /** A change: it goes into the draft, and the page shows what it is like then. */
   int edited(CommandSource source, EditorCommand.OperationSupplier supplier) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         Screen next = seat.next;
         seat.next = null;
         this.takeBack(source, seat);
         EditorBrowser.Operation operation = this.run(source, seat, supplier);
         if (operation == null) {
            return 1;
         }

         DraftTarget target = operation.session().target();
         Screen now = next != null ? next : this.after(source, seat, target);
         return this.draw(source, seat, now, this.problem(source, operation));
      }
   }

   private EditorBrowser.Operation run(CommandSource source, Seat seat, EditorCommand.OperationSupplier supplier) {
      try {
         return supplier.get();
      } catch (EditorBrowser.DraftSwitchRequiredException other) {
         if (seat.catching) {
            seat.caught = this.tr(source, "chat.page.otherDraft", "name", other.currentName());
            return null;
         }
         String open = EditorCommand.ROOT + " show " + EditorCommand.singular(other.currentKind()) + " " + other.currentName();
         this.draw(source, seat, seat.now, new Note(this.tr(source, "chat.page.otherDraft", "name", other.currentName()), ChatPage.WARN,
            List.of(ChatPage.button(this.tr(source, "chat.page.openDraft"), ChatPage.ACT, open, this.tr(source, "chat.page.openDraftHover")))));
      } catch (EditorService.EditorPermissionException denied) {
         this.draw(source, seat, seat.now, new Note(Messages.render(source, denied), ChatPage.BAD));
      } catch (EditorBrowser.EditorOperationException refusal) {
         this.draw(source, seat, seat.now, new Note(Messages.render(source, refusal), ChatPage.BAD));
      }
      return null;
   }

   private Screen after(CommandSource source, Seat seat, DraftTarget target) {
      Screen now = seat.now;
      if (!now.about(target.kind(), target.name())) {
         return Screen.of("def", target.kind(), target.name(), "");
      }

      return switch (now.page()) {
         case "choose" -> {
            boolean events = now.index() < 0 && now.extra().startsWith("on");
            boolean stays = events && (now.extra().equals("on") || now.extra().startsWith("on.")) ? this.owner.browser.draftTriggerSettings(this.owner.actor(source), now.name()).events().size() > 1 : seat.several;
            yield stays ? now : parent(now);
         }
         case "add", "review" -> parent(now);
         case "if" -> now.choosing("");
         default -> now;
      };
   }

   /** What stops a draft from being saved as it is, in a line: one goes on, so it is no failure. */
   private Note problem(CommandSource source, EditorBrowser.Operation operation) {
      return operation.validation().feedback().stream().filter(EditorFeedback::isError).findFirst()
         .map(row -> new Note(this.tr(source, "chat.page.notReady", "why", EditorCommand.feedbackText(source, row)), ChatPage.WARN)).orElse(null);
   }

   /** A new name, or that a definition goes: shown as what it changes, and done when one says yes. */
   int ask(CommandSource source, DraftTarget.Kind kind, EditorCommand.OperationSupplier supplier, String what, String yes, String then) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         this.takeBack(source, seat);
         UUID actor = this.owner.actor(source).id();
         DraftSession before = this.owner.browser.service().sessions().find(actor, kind).filter(DraftSession::changed).orElse(null);
         int steps = before == null ? -1 : before.steps();
         EditorBrowser.Operation operation = this.run(source, seat, supplier);
         if (operation == null) {
            return 1;
         }

         DraftSession session = operation.session();
         seat.asked = new Asked(session, session == before ? steps : -1, what, yes, then);
         return this.draw(source, seat, Screen.of("review", kind, session.target().name(), ""), null);
      }
   }

   /** What was asked and not answered is not done: one went on to something else. */
   private void takeBack(CommandSource source, Seat seat) {
      Asked asked = seat.asked;
      seat.asked = null;
      if (asked == null || !List.of(DraftSession.State.EDITING, DraftSession.State.VALIDATED).contains(asked.session().state())) {
         return;
      }

      EditorActor actor = this.owner.actor(source);
      this.owner.operations.clear(actor.id());
      if (asked.steps() < 0) {
         this.owner.browser.discard(actor, asked.session());
         return;
      }
      while (asked.session().steps() > asked.steps()) {
         this.owner.browser.step(actor, asked.session().target().kind(), true);
      }
   }

   int step(CommandSource source, DraftTarget.Kind given, boolean back) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         EditorActor actor = this.owner.actor(source);
         DraftTarget.Kind kind = given != null ? given : seat.now.kind() != null ? seat.now.kind()
            : this.owner.drafts(actor).stream().filter(DraftSession::changed).map(one -> one.target().kind()).findFirst().orElse(DraftTarget.Kind.COMMAND);
         if (seat.asked != null) {
            this.takeBack(source, seat);
            return this.draw(source, seat, parent(seat.now), null);
         }

         EditorBrowser.Operation[] left = new EditorBrowser.Operation[1];
         String name = this.owner.browser.service().sessions().find(actor.id(), kind).map(one -> one.target().name()).orElse("");
         try {
            left[0] = this.owner.browser.step(actor, kind, back);
         } catch (EditorService.EditorPermissionException denied) {
            return this.draw(source, seat, seat.now, new Note(Messages.render(source, denied), ChatPage.BAD));
         } catch (EditorBrowser.EditorOperationException refusal) {
            return this.draw(source, seat, seat.now, new Note(Messages.render(source, refusal), ChatPage.WARN));
         }

         boolean again = back && left[0] != null && left[0].session().canRedo();
         List<Bit> buttons = again ? List.of(ChatPage.button(this.tr(source, "chat.page.redo"), ChatPage.ACT, EditorCommand.ROOT + " redo " + EditorCommand.singular(kind), this.tr(source, "chat.page.redoHover"))) : List.of();
         Screen now = seat.now.about(kind, name) ? seat.now.page().equals("review") ? parent(seat.now) : seat.now.choosing("") : Screen.of("def", kind, name, "");
         return this.draw(source, seat, now, new Note(this.tr(source, back ? "chat.page.undone" : "chat.page.redone"), ChatPage.QUIET, buttons));
      }
   }

   /** On or off at once; with changes that wait, or for something new, it waits with them. */
   int switched(CommandSource source, DraftTarget.Kind kind, String name, boolean enabled) {
      EditorActor actor = this.owner.actor(source);
      if (this.owner.browser.pending(actor, kind, name) != null || !this.owner.browser.saved(kind, name)) {
         return this.edited(source, () -> this.owner.browser.draftEnabled(actor, kind, name, enabled));
      }

      Seat seat = this.seat(source);
      synchronized (seat) {
         this.takeBack(source, seat);
         EditorService.ImmediateToggleResult result;
         try {
            result = this.owner.browser.setEnabledImmediately(actor, kind, name, enabled);
         } catch (EditorService.EditorPermissionException denied) {
            return this.draw(source, seat, seat.now, new Note(Messages.render(source, denied), ChatPage.BAD));
         } catch (EditorBrowser.EditorOperationException refusal) {
            return this.draw(source, seat, seat.now, new Note(Messages.render(source, refusal), ChatPage.BAD));
         }

         if (result.needsConfirmation()) { // it does something as the console: looked at once more, as every change of it
            return this.edited(source, () -> this.owner.browser.draftEnabled(actor, kind, name, enabled));
         }

         ManagedFileWriter.Outcome outcome = result.outcome();
         Screen now = seat.now.name().isEmpty() || seat.now.about(kind, name) ? seat.now : Screen.of("def", kind, name, "");
         if (!outcome.saved()) {
            String why = outcome.problems() != null && outcome.problems().hasErrors()
               ? EditorFeedback.from(outcome.problems()).stream().filter(EditorFeedback::isError).findFirst().map(row -> EditorCommand.feedbackText(source, row)).orElse("")
               : outcome.error() == null ? this.tr(source, "chat.editor.op.notApplied") : Messages.render(source, outcome.errorText());
            return this.draw(source, seat, now, new Note(this.tr(source, enabled ? "chat.page.notOn" : "chat.page.notOff", "name", name, "why", why), ChatPage.BAD));
         }

         boolean warned = outcome.warning() != null && !outcome.warning().isBlank();
         return this.draw(source, seat, now, warned ? new Note(Messages.render(source, outcome.warningText()), ChatPage.WARN)
            : new Note(this.tr(source, enabled ? "chat.editor.toggle.enabled" : "chat.editor.toggle.disabled", "kind", EditorCommand.kindWord(source, kind), "name", name), ChatPage.GOOD));
      }
   }

   // ---- saving -----------------------------------------------------------------------------------------------

   int review(CommandSource source, DraftTarget.Kind given) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         List<DraftSession> open = this.owner.drafts(this.owner.actor(source)).stream().filter(DraftSession::changed).toList();
         DraftTarget.Kind kind = given != null ? given : seat.now.kind();
         DraftSession session = open.stream().filter(one -> one.target().kind() == kind).findFirst().orElse(given == null && !open.isEmpty() ? open.get(0) : null);
         if (session == null) {
            return this.draw(source, seat, seat.now.page().equals("review") ? parent(seat.now) : seat.now, new Note(this.tr(source, "chat.editor.draft.none"), ChatPage.QUIET));
         }
         return this.draw(source, seat, Screen.of("review", session.target().kind(), session.target().name(), ""), null);
      }
   }

   private void review(ChatSheet sheet, Seat seat) {
      DraftSession session = this.owner.browser.service().sessions().find(sheet.actor.id(), sheet.at.kind()).filter(DraftSession::changed).orElse(null);
      if (session == null || !session.target().name().equalsIgnoreCase(sheet.at.name())) {
         throw new ChatSheet.Gone(Text.of("chat.editor.draft.none"));
      }

      Asked asked = seat.asked != null && seat.asked.session() == session ? seat.asked : null;
      DraftValidator.Result checked = this.owner.browser.service().validate(sheet.actor, session);
      OperationRegistry.Pending waiting = this.owner.operations.peek(sheet.actor.id()).filter(one -> one.session() == session && one.token().revision() == session.revision()).orElse(null);
      boolean second = waiting != null && waiting.token().stage() == OperationRegistry.Stage.SECOND;
      List<String> lines = sheet.pending == null ? List.of() : sheet.words.changes(sheet.at.kind(), sheet.at.name(), sheet.pending.changes());
      sheet.crumbs(asked != null ? asked.yes() : sheet.tr("chat.page.review"), sheet.self());
      sheet.page.head().right(ChatPage.run(asked != null ? sheet.tr("chat.page.asYaml") : sheet.count("chat.page.changes", sheet.pending == null ? 1 : sheet.pending.count()), asked != null ? ChatPage.ACT : ChatPage.WARN,
         EditorCommand.ROOT + " diff", sheet.tr("chat.editor.review.diffHover")));
      sheet.page.line();
      sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("chat.page.changesIn") + " ", ChatPage.DIM), ChatPage.giving(session.target().sourceName(), ChatPage.QUIET)));
      sheet.page.line();
      if (asked != null) {
         sheet.page.add(ChatPage.node(ChatPage.giving(asked.what(), ChatPage.VALUE)));
         if (asked.steps() >= 0) {
            sheet.page.add(ChatPage.node(ChatPage.text(sheet.count("chat.page.alsoChanges", asked.steps()), ChatPage.WARN)));
         }
      } else if (lines.isEmpty()) {
         sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("chat.page.commentsOnly"), ChatPage.VALUE)));
      } else {
         lines.forEach(line -> sheet.page.add(ChatPage.node(ChatPage.giving(line, ChatPage.VALUE))));
      }

      for (EditorFeedback row : checked.feedback()) {
         String file = row.definition() == null || row.definition().equalsIgnoreCase(sheet.at.name()) ? "" : row.definition() + ": ";
         boolean first = true;
         for (String line : ChatPage.wrap(file + EditorCommand.feedbackText(sheet.source, row), ChatPage.WIDE - 22, 3)) {
            Bit said = ChatPage.text(line, row.isError() ? ChatPage.BAD : ChatPage.WARN);
            sheet.page.add(first ? ChatPage.node(ChatPage.text(row.isError() ? "✕ " : "! ", row.isError() ? ChatPage.BAD : ChatPage.WARN)).add(said) : ChatPage.more(18, said));
            first = false;
         }
      }
      if (checked.ok() && asked == null) {
         EditorBrowser.unchecked(session).ifPresent(why -> {
            List<String> said = ChatPage.wrap(Messages.render(sheet.source, why), ChatPage.WIDE - 14, 2);
            sheet.page.add(ChatPage.node(ChatPage.text(said.get(0), ChatPage.DIM)));
            said.stream().skip(1).forEach(line -> sheet.page.add(ChatPage.more(10, ChatPage.text(line, ChatPage.DIM))));
         });
      }
      sheet.page.close();

      Row foot = sheet.page.foot();
      Bit gap = ChatPage.text(" ", ChatPage.QUIET);
      if (checked.ok()) {
         String action = asked != null ? asked.what() : sheet.at.name();
         if (!second && (waiting == null || !waiting.action().equals(action))) {
            // the same page of the same draft keeps its token: what was shown before it goes on working
            waiting = this.owner.operations.begin(sheet.actor.id(), session, session.newConfirmation(), action, EditorBrowser.needsSecondConfirmation(session, false));
         } else if (second) {
            sheet.page.say(sheet.tr("chat.page.asConsole"), ChatPage.WARN, List.of());
         }
         String confirm = EditorCommand.ROOT + " confirm " + waiting.token().value();
         foot.add(ChatPage.button(second ? sheet.tr("chat.page.saveReally") : asked != null ? asked.yes() : sheet.tr("chat.page.save"), asked != null && asked.then().isEmpty() ? ChatPage.BAD : ChatPage.GOOD, confirm, sheet.tr("chat.page.saveNowHover")), gap);
      }
      foot.add(sheet.button(asked != null ? "chat.page.decline" : "chat.page.goOn", sheet.home(), "chat.page.goOnHover"));
      if (asked == null) {
         foot.add(gap, ChatPage.button(sheet.tr("chat.page.dropAll"), ChatPage.BAD, EditorCommand.ROOT + " cancel " + session.cancelToken(), sheet.tr("chat.page.dropHover")));
      }
      if (checked.ok()) {
         foot.right(ChatPage.text(sheet.tr("chat.page.backedUp"), ChatPage.DIM));
      }
   }

   /** The second time one is asked, for what runs as the console. */
   int again(CommandSource source) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         return this.draw(source, seat, seat.now, null);
      }
   }

   int saved(CommandSource source, DraftSession session, ManagedFileWriter.Outcome outcome) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         Asked asked = seat.asked;
         seat.asked = null;
         DraftTarget target = session.target();
         String name = asked != null && asked.session() == session ? asked.then() : target.name();
         String warning = outcome.warning() == null || outcome.warning().isBlank() ? outcome.report() == null ? "" : outcome.report().problems().entries().stream()
            .filter(one -> one.where() != null && one.where().endsWith("> " + name)).findFirst().map(one -> Messages.render(source, one)).orElse("") : Messages.render(source, outcome.warningText());
         Note note = warning.isEmpty() ? new Note(this.tr(source, outcome.backup() == null ? "chat.page.savedNew" : "chat.page.saved"), ChatPage.GOOD) : new Note(this.tr(source, "chat.page.savedBut", "why", warning), ChatPage.WARN);
         return this.draw(source, seat, name.isEmpty() ? Screen.of("list", target.kind()) : Screen.of("def", target.kind(), name, ""), note);
      }
   }

   int dropped(CommandSource source, DraftTarget target, boolean done) {
      Seat seat = this.seat(source);
      synchronized (seat) {
         seat.asked = null;
         Note note = new Note(this.tr(source, done ? "chat.page.dropped" : "chat.editor.draft.nothingToDiscard"), ChatPage.QUIET);
         boolean there = this.owner.browser.saved(target.kind(), target.name());
         Screen now = seat.now.name().isEmpty() ? seat.now : there ? Screen.of("def", target.kind(), target.name(), "") : Screen.of("list", target.kind());
         return this.draw(source, seat, now, note);
      }
   }

   // ---- the pages that are about no definition ----------------------------------------------------------

   private void home(ChatSheet sheet, Seat seat) {
      String root = EditorCommand.ROOT;
      sheet.page.head().add(ChatPage.bold("VelocityConduit", ChatPage.VALUE));
      sheet.page.line();
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         if (!(sheet.browser.listing(sheet.actor, kind, "", 1, 1) instanceof EditorBrowser.Listing listing)) {
            continue;
         }
         long on = sheet.browser.catalog().all(kind).stream().filter(DefinitionEntry::enabled).count();
         Row row = ChatPage.node(ChatPage.run(EditorCommand.kindTitle(sheet.source, kind), ChatPage.VALUE, root + " " + EditorCommand.pluralPath(kind), sheet.tr(kind == DraftTarget.Kind.COMMAND ? "chat.editor.menu.commandsHover" : "chat.editor.menu.triggersHover")))
            .at(ChatPage.VALUES, ChatPage.text(sheet.tr("chat.page.total", "count", listing.page().total(), "on", on), ChatPage.QUIET));
         sheet.page.add(sheet.mayEdit ? row.at(200, ChatPage.run("+ " + sheet.tr("chat.page.newOne"), ChatPage.ACT, root + " new " + EditorCommand.singular(kind), sheet.tr("chat.page.newHover"))) : row);
      }
      if (sheet.mayEdit) {
         sheet.page.add(ChatPage.node(ChatPage.run(sheet.tr("chat.page.presets"), ChatPage.VALUE, root + " presets", sheet.tr("chat.usage.presets"))).at(ChatPage.VALUES, ChatPage.giving(sheet.tr("chat.page.presetsAbout"), ChatPage.DIM)));
      }
      sheet.page.add(ChatPage.node(ChatPage.run(sheet.tr("chat.editor.menu.backups"), ChatPage.VALUE, root + " backups", sheet.tr("chat.editor.menu.backupsHover"))).at(ChatPage.VALUES, ChatPage.giving(sheet.tr("chat.page.backupsAbout"), ChatPage.DIM)));
      if (this.owner.windows.glass.dialogs(sheet.source)) {
         boolean windows = this.owner.windows.has(sheet.source);
         sheet.page.add(ChatPage.node(ChatPage.run(sheet.tr("chat.window.windows"), ChatPage.VALUE, root + " windows " + (windows ? "off" : "on"), sheet.tr(windows ? "chat.window.offHover" : "chat.window.onHover")))
            .at(ChatPage.VALUES, ChatPage.giving(sheet.tr(windows ? "chat.window.about" : "chat.window.aboutOff"), ChatPage.DIM)).right(ChatPage.text(sheet.tr(windows ? "chat.page.on" : "chat.page.off"), windows ? ChatPage.GOOD : ChatPage.DIM)));
      }
      sheet.page.add(ChatPage.end(ChatPage.run(sheet.tr("chat.editor.menu.help"), ChatPage.VALUE, root + " help", sheet.tr("chat.editor.menu.helpHover"))).at(ChatPage.VALUES, ChatPage.giving(sheet.tr("chat.page.helpAbout"), ChatPage.DIM)));

      List<DraftSession> open = this.owner.drafts(sheet.actor).stream().filter(DraftSession::changed).toList();
      if (!open.isEmpty()) {
         sheet.page.empty();
         sheet.page.add(new Row().add(ChatPage.text(sheet.tr("chat.page.unsaved"), ChatPage.WARN)));
         for (DraftSession session : open) {
            String kind = EditorCommand.singular(session.target().kind());
            EditorBrowser.Pending pending = sheet.browser.pending(sheet.actor, session.target().kind(), session.target().name());
            sheet.page.add(new Row().add(ChatPage.text("  ", ChatPage.DIM), ChatPage.run(ChatPage.giving(session.target().name(), ChatPage.ACT), root + " show " + kind + " " + session.target().name(), sheet.tr("chat.page.openDraftHover")))
               .at(110, ChatPage.text(sheet.count("chat.page.changes", pending == null ? 1 : pending.count()), ChatPage.DIM))
               .right(ChatPage.button(sheet.tr("chat.page.save"), ChatPage.GOOD, root + " review " + kind, sheet.tr("chat.page.saveHover")), ChatPage.text(" ", ChatPage.QUIET),
                  ChatPage.button(sheet.tr("chat.page.drop"), ChatPage.BAD, root + " cancel " + session.cancelToken(), sheet.tr("chat.page.dropHover"))));
         }
      }

      List<Screen> recent = seat.recent.stream().filter(one -> sheet.browser.saved(one.kind(), one.name())).toList();
      if (!recent.isEmpty()) {
         sheet.page.empty();
         sheet.page.add(new Row().add(ChatPage.text(sheet.tr("chat.page.recent"), ChatPage.DIM)));
         for (Screen one : recent) {
            sheet.page.add(new Row().add(ChatPage.text("  ", ChatPage.DIM), ChatPage.run(ChatPage.cut(one.name(), 96), ChatPage.ACT, root + " show " + EditorCommand.singular(one.kind()) + " " + one.name(), sheet.tr("chat.page.open", "name", one.name())))
               .at(110, ChatPage.text(EditorCommand.kindWord(sheet.source, one.kind()), ChatPage.DIM)));
         }
      }
      sheet.page.foot().add(this.search(sheet, "find"), ChatPage.text(" ", ChatPage.QUIET), sheet.weditor()).right(ChatPage.text(sheet.tr(sheet.mayEdit ? "chat.page.onlySaved" : "chat.page.readOnly"), ChatPage.DIM));
   }

   private Bit search(ChatSheet sheet, String command) {
      return sheet.write(ChatPage.text("[" + sheet.tr("chat.page.search") + "]", ChatPage.ACT), EditorCommand.ROOT + " " + command + " ", sheet.tr("chat.page.search"), sheet.tr("chat.page.searchHover"), sheet.tr("chat.page.searchHover"));
   }

   private void list(ChatSheet sheet) {
      Screen at = sheet.at;
      String query = at.extra();
      Page<DefinitionEntry> shown;
      if (at.kind() == null) {
         List<DefinitionEntry> all = new ArrayList<>();
         for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
            if (sheet.browser.listing(sheet.actor, kind, query, 1, ALL) instanceof EditorBrowser.Listing listing) {
               all.addAll(listing.page().items());
            }
         }
         shown = Page.of(all, at.n(), LISTED);
      } else if (sheet.browser.listing(sheet.actor, at.kind(), query, at.n(), LISTED) instanceof EditorBrowser.Listing listing) {
         shown = listing.page();
      } else {
         throw new ChatSheet.Gone(null);
      }

      sheet.crumbs(query.isEmpty() ? EditorCommand.kindTitle(sheet.source, at.kind()) : sheet.tr("chat.page.found", "text", query), sheet.tr("chat.page.home"), EditorCommand.ROOT);
      sheet.page.head().right(ChatPage.text(String.valueOf(shown.total()), ChatPage.QUIET));
      sheet.page.empty();
      if (query.isEmpty() && at.n() == 1) { // what only stands in a draft is in no file yet
         this.owner.browser.service().sessions().find(sheet.actor.id(), at.kind()).filter(DraftSession::changed).map(one -> one.target().name()).filter(name -> !sheet.browser.saved(at.kind(), name))
            .ifPresent(name -> sheet.page.add(new Row().add(ChatPage.text("○", ChatPage.WARN)).at(14, ChatPage.run(ChatPage.cut(name, 88), ChatPage.VALUE, EditorCommand.ROOT + " show " + sheet.kind() + " " + name, sheet.tr("chat.page.openDraftHover"))).at(104, ChatPage.text(sheet.tr("chat.page.unsaved"), ChatPage.WARN))));
      }
      if (shown.isEmpty()) {
         sheet.page.add(new Row().add(ChatPage.giving(query.isEmpty() ? sheet.tr("chat.page.noneYet") : sheet.tr("chat.page.nothing", "text", query), ChatPage.QUIET)));
      }
      shown.items().forEach(entry -> sheet.page.add(this.listed(sheet, entry)));

      Row foot = sheet.page.foot();
      if (sheet.mayEdit && at.kind() != null) {
         foot.add(sheet.button("chat.page.newButton", EditorCommand.ROOT + " new " + sheet.kind(), "chat.page.newHover"), ChatPage.text(" ", ChatPage.QUIET));
      }
      foot.add(this.search(sheet, at.kind() == null ? "find" : "search " + sheet.kind()), ChatPage.text(" ", ChatPage.QUIET), sheet.weditor());
      if (shown.pages() > 1) {
         foot.right(ChatPage.pages(shown.page(), shown.pages(), page -> EditorCommand.ROOT + " page " + page, sheet.tr("chat.page.turnHover")));
      }
   }

   /** On or off, its name, what starts it, and the first thing it does. */
   private Row listed(ChatSheet sheet, DefinitionEntry entry) {
      String kind = EditorCommand.singular(entry.kind());
      boolean writable = sheet.mayEdit && com.bachcter.velocityconduit.editor.TargetPolicy.writable(entry);
      Bit state = ChatPage.text(entry.enabled() ? "●" : "○", entry.enabled() ? ChatPage.GOOD : ChatPage.DIM);
      Row row = new Row().add(writable ? ChatPage.run(state, DefinitionScreens.toggle(entry.kind(), entry.name(), entry.enabled()), sheet.tr(entry.enabled() ? "chat.page.onHover" : "chat.page.offHover")) : state)
         .at(14, ChatPage.run(ChatPage.cut(entry.name(), 88), entry.enabled() ? ChatPage.VALUE : ChatPage.QUIET, EditorCommand.ROOT + " show " + kind + " " + entry.name(), sheet.tr("chat.page.open", "name", entry.name()) + "\n" + entry.file()));
      Map<String, Object> written = sheet.browser.written(sheet.actor, entry.kind(), entry.name(), "");
      EditorBrowser.ActionRow first = written.get("actions") instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> map ? sheet.browser.actionRow(0, strings(map)) : null;
      String does = first == null ? "" : sheet.words.action(first.type());
      if (entry.kind() == DraftTarget.Kind.TRIGGER) {
         Object on = written.get("on");
         List<String> events = on instanceof List<?> list ? list.stream().map(String::valueOf).toList() : on == null ? List.of() : List.of(String.valueOf(on).split("[,\\s]+"));
         return row.at(104, ChatPage.text(ChatPage.cut(sheet.words.events(events), 96), ChatPage.QUIET)).at(204, ChatPage.giving(does, ChatPage.DIM));
      }
      if (first != null) {
         return row.at(104, ChatPage.text(ChatPage.cut(does, 96), ChatPage.QUIET)).at(204, ChatPage.giving(sheet.words.action(first), ChatPage.DIM));
      }
      var type = entry.type() == null ? null : sheet.browser.registries().commands().find(entry.type());
      String says = type == null ? "" : type.fields().stream().filter(field -> field.required() && (written.get(field.key()) instanceof String || written.get(field.key()) instanceof Number))
         .findFirst().map(field -> ChatBox.plain(written.get(field.key()))).orElse("");
      return row.at(104, ChatPage.text(ChatPage.cut(type == null ? "" : sheet.words.commandType(entry.type()), 96), ChatPage.QUIET)).at(204, ChatPage.giving(says, ChatPage.DIM));
   }

   private static Map<String, Object> strings(Map<?, ?> map) {
      Map<String, Object> out = new java.util.LinkedHashMap<>();
      map.forEach((key, value) -> out.put(String.valueOf(key), value));
      return out;
   }

   private List<PresetService.Preset> presetsFor(ChatSheet sheet, DraftTarget.Kind kind) {
      return sheet.browser.presets().list(Messages.language(sheet.source)).stream().filter(one -> one.broken() == null && (kind == null || one.file().count(kind) > 0)).toList();
   }

   private Row preset(ChatSheet sheet, PresetService.Preset preset) {
      return ChatPage.beside().at(ChatSheet.LIST, ChatPage.run(ChatPage.cut(preset.name(), 136), ChatPage.ACT, EditorCommand.ROOT + " presets use " + preset.id(), sheet.tr("chat.editor.presets.useHover")))
         .at(150, ChatPage.giving(preset.file().description(), ChatPage.DIM));
   }

   private void create(ChatSheet sheet) {
      if (!sheet.mayEdit) {
         throw new ChatSheet.Gone(Text.of("chat.editor.noEditPermission", "permission", EditorPermission.EDIT));
      }

      sheet.crumbs(sheet.tr("chat.page.create"), EditorCommand.kindTitle(sheet.source, sheet.at.kind()), EditorCommand.ROOT + " " + EditorCommand.pluralPath(sheet.at.kind()));
      sheet.page.line();
      sheet.page.add(ChatPage.node(sheet.write(ChatPage.text(sheet.tr("chat.page.scratch"), ChatPage.ACT), EditorCommand.ROOT + " new " + sheet.kind() + " ", sheet.tr("chat.page.create"), sheet.tr("chat.window.name"), sheet.tr(sheet.at.kind() == DraftTarget.Kind.COMMAND ? "chat.page.nameCommand" : "chat.page.nameTrigger")))
         .at(110, ChatPage.text(sheet.tr("chat.page.scratchAbout"), ChatPage.DIM)));
      sheet.page.line();
      sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("chat.page.fromPreset"), ChatPage.DIM)));
      List<PresetService.Preset> all = this.presetsFor(sheet, sheet.at.kind());
      all.stream().filter(one -> one.needs().stream().allMatch(PresetService.Need::present)).limit(PRESETS_SHOWN).forEach(one -> sheet.page.add(this.preset(sheet, one)));
      sheet.page.add(ChatPage.end(ChatPage.run(sheet.tr("chat.page.allPresets", "count", this.presetsFor(sheet, null).size()), ChatPage.ACT, EditorCommand.ROOT + " presets", sheet.tr("chat.usage.presets"))));
      sheet.page.foot().add(sheet.weditor());
   }

   private void presets(ChatSheet sheet) {
      sheet.crumbs(sheet.tr("chat.page.presets"), sheet.tr("chat.page.home"), EditorCommand.ROOT);
      sheet.page.line();
      Map<String, List<PresetService.Preset>> groups = new java.util.LinkedHashMap<>();
      this.presetsFor(sheet, null).forEach(one -> groups.computeIfAbsent(one.own() ? "own" : one.group(), group -> new ArrayList<>()).add(one));
      groups.forEach((group, list) -> {
         boolean shown = group.equals(sheet.at.extra());
         sheet.page.add(sheet.group(group.equals("own") ? sheet.tr("chat.editor.presets.own") : EditorCommand.tr(sheet.source, "preset.group." + group), sheet.count("chat.page.ready", list.size()), shown, EditorCommand.ROOT + " presets group " + (shown ? "-" : group)));
         if (shown) {
            list.forEach(one -> sheet.page.add(this.preset(sheet, one)));
         }
      });
      sheet.page.close();
      sheet.page.foot().add(sheet.weditor()).right(ChatPage.text(sheet.tr("chat.page.presetsHint"), ChatPage.DIM));
   }

   private String tr(CommandSource source, String key, Object... params) {
      return Messages.tr(source, key, params);
   }
}
