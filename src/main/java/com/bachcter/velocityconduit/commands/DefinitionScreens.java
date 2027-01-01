package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.commands.ChatPage.Bit;
import com.bachcter.velocityconduit.commands.ChatPage.Row;
import com.bachcter.velocityconduit.commands.ChatSheet.Setting;
import com.bachcter.velocityconduit.commands.ChatSheet.Way;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.i18n.Text;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M44b: the pages of a command or a trigger, and of a part of a command: how it is typed or what starts it, what is set for
 * it, what it does, and what else there is. Nothing here writes: each click is a command of the editor.
 */
final class DefinitionScreens {
   /** In which order one would ask for them. */
   private static final List<String> ORDER = List.of("type", "on", "scope", "every", "at", "days", "dates", "timezone", "start", "from", "to", "commands", "words", "channel", "cookie", "after", "pack_status",
      "permission", "cooldown", "conditions", "proxy_conditions", "once", "max_times", "confirm", "warmup", "refused", "missing", "sound", "on_failure", "on_error", "while_running", "then",
      "cancel", "arguments", "external", "usages", "subcommands", "aliases");
   private static final List<String> HANDLERS = List.of("on_failure", "on_error");
   /** Where the words of a choice stand, behind its circle. */
   static final int CHOICE = 27;
   private static final List<String> DAYS = TriggerSchema.SCHEDULE_DAYS;
   private static final List<String> ANSWERS = List.of("loaded", "declined", "failed", "discarded");

   private DefinitionScreens() {
   }

   private static int order(Setting one) {
      int at = ORDER.indexOf(one.key().replace('-', '_'));
      return at < 0 ? 1 : at + 2;
   }

   private static EditorBrowser.CommandForm form(ChatSheet sheet) {
      EditorBrowser.View view = sheet.browser.commandForm(sheet.actor, sheet.at.name(), sheet.at.part());
      if (view instanceof EditorBrowser.CommandForm form) {
         return form;
      }
      throw new ChatSheet.Gone(view instanceof EditorBrowser.Failure failure ? failure.text() : null);
   }

   private static EditorBrowser.PartList parts(ChatSheet sheet) {
      return sheet.browser.partList(sheet.actor, sheet.at.name()) instanceof EditorBrowser.PartList list ? list : null;
   }

   /** The parts right below the one of the page. */
   private static List<EditorBrowser.PartRow> below(ChatSheet sheet, EditorBrowser.PartList all) {
      return all == null ? List.of() : all.parts().stream().filter(one -> ChatScreens.above(one.part()).equals(sheet.at.part())).toList();
   }

   /** Everything that can be set for the definition, in the order one would ask for it. */
   static List<Setting> settings(ChatSheet sheet) {
      List<Setting> all = sheet.at.kind() == DraftTarget.Kind.COMMAND ? ofCommand(sheet) : ofTrigger(sheet);
      all.sort(java.util.Comparator.comparingInt(DefinitionScreens::order));
      return all;
   }

   private static List<Setting> ofCommand(ChatSheet sheet) {
      EditorBrowser.CommandForm form = form(sheet);
      List<Object> place = sheet.place();
      Map<String, Object> written = sheet.browser.written(sheet.actor, sheet.at.kind(), sheet.at.name(), sheet.at.part());
      List<Setting> all = new ArrayList<>();
      for (EditorBrowser.FormField field : form.fields()) {
         String key = field.key();
         List<Object> here = ChatSheet.with(place, key);
         if (List.of("command", "arguments", "enabled", "actions", "to-run", "usages").contains(key)) {
            continue;
         } else if (HANDLERS.contains(key)) {
            all.add(handler(sheet, key, written.get(key)));
         } else if (field.kind() == FieldKind.CONDITION_TREE) {
            all.add(sheet.conditions(key, form.conditions(), field.required(), here));
         } else if (key.equals("type")) {
            all.add(new Setting(key, sheet.words.field(key), sheet.tr("chat.page.typeWhy"), field.kind(), field.offer(), form.type().isBlank() ? "" : sheet.words.commandType(form.type()), form.type(), false, null, here));
         } else {
            all.add(sheet.setting(key, field.help(), field.kind(), field.offer(), field.value(), field.value(), field.required(), here).looking(field.formatted()));
         }
      }

      if (!sheet.at.part().contains("#")) {
         String ways = ChatSheet.ROOT + " subcommands " + sheet.ref();
         all.add(sheet.opens("usages", "", ways, place));
         all.add(sheet.opens("subcommands", "", ways, place));
      }
      return all;
   }

   private static Setting handler(ChatSheet sheet, String key, Object written) {
      int count = written instanceof List<?> list ? list.size() : 0;
      return sheet.opens(key, count == 0 ? "" : sheet.count("chat.page.actions", count), count == 0 && !sheet.edit ? null : ChatSheet.ROOT + (count == 0 ? " add " : " actions ") + sheet.list(key), ChatSheet.with(sheet.place(), key));
   }

   private static List<Setting> ofTrigger(ChatSheet sheet) {
      EditorBrowser.TriggerSettings settings = triggerSettings(sheet);
      List<Setting> all = new ArrayList<>();
      all.add(new Setting("on", sheet.words.field("on"), sheet.tr("chat.page.eventWhy"), FieldKind.STRING_LIST, FieldOffer.NONE, sheet.words.events(settings.events()), String.join(", ", settings.events()), true, null, List.of("on")));
      if (settings.shownFields().contains("scope")) {
         FieldOffer scopes = FieldOffer.of("player", sheet.tr("chat.page.scopePlayer"), "proxy", sheet.tr("chat.page.scopeProxy"));
         String scope = settings.scope() == null ? "" : settings.scope();
         all.add(new Setting("scope", sheet.words.field("scope"), sheet.tr("chat.page.scopeWhy"), FieldKind.STRING, scopes, scope.isEmpty() ? "" : scopes.options().getOrDefault(scope, scope), scope, false, null, List.of("scope")));
      }

      for (TriggerSchema.FieldView view : settings.fieldSpecs()) {
         String key = view.key();
         if (!settings.shownFields().contains(key)) {
            continue;
         }

         Object value = settings.values().getOrDefault(key, settings.values().get(key.replace('_', '-')));
         List<Object> place = List.of(key);
         if (view.kind().equals("condition-tree")) {
            all.add(sheet.conditions(key, value, view.required(), place));
            continue;
         }

         String stored = value == null ? "" : value instanceof List<?> list ? String.join(", ", list.stream().map(String::valueOf).toList()) : String.valueOf(value);
         FieldOffer offer = List.of("from", "to").contains(key) ? FieldOffer.SERVERS : FieldOffer.NONE;
         if (!view.options().isEmpty()) {
            Map<String, String> options = new LinkedHashMap<>();
            view.options().stream().filter(option -> !option.value().isEmpty()).forEach(option -> options.put(option.value(), option.label()));
            offer = new FieldOffer("", options, "");
         }
         FieldKind kind = switch (view.kind()) {
            case "list" -> FieldKind.STRING_LIST;
            case "boolean" -> FieldKind.BOOLEAN;
            case "number" -> FieldKind.NUMBER;
            default -> FieldKind.STRING;
         };
         all.add(sheet.setting(key, view.help(), kind, offer, stored, stored, view.required(), place));
      }

      for (String key : HANDLERS) {
         all.add(handler(sheet, key, settings.values().get(key)));
      }
      return all;
   }

   private static EditorBrowser.TriggerSettings triggerSettings(ChatSheet sheet) {
      try {
         return sheet.browser.draftTriggerSettings(sheet.actor, sheet.at.name());
      } catch (EditorBrowser.EditorOperationException gone) {
         throw new ChatSheet.Gone(gone.text());
      }
   }

   static Setting find(ChatSheet sheet, String key) {
      return settings(sheet).stream().filter(one -> one.key().replace('-', '_').equals(key.replace('-', '_'))).findFirst().orElse(null);
   }

   // ---- the page of it -----------------------------------------------------------------------------------

   static void def(ChatSheet sheet) {
      boolean command = sheet.at.kind() == DraftTarget.Kind.COMMAND;
      boolean part = !sheet.at.part().isEmpty();
      List<Setting> settings = settings(sheet);
      Way way = sheet.way();
      head(sheet, part);
      sheet.page.line();
      EditorBrowser.CommandForm form = command ? form(sheet) : null;
      String type = form == null ? "" : form.type();
      boolean steps = form != null && form.capabilities().contains("step_list");
      boolean list = !command || type.isBlank() || form.capabilities().contains("action_list");
      if (command) {
         typed(sheet, form, way);
      }

      List<Setting> free = new ArrayList<>();
      for (Setting one : settings) {
         boolean plain = one.key().equals("type") && (list || type.isBlank());
         if (!plain && (one.set() || one.required() || one.key().equals("permission") && !part)) {
            sheet.page.add(sheet.row(one, way));
         } else if (!plain || type.isBlank()) {
            free.add(one);
         }
      }

      if (!sheet.edit) {
         sheet.page.add(ChatPage.node(ChatPage.giving(sheet.tr(sheet.mayEdit ? "chat.page.copyToEdit" : "chat.page.onlyLook"), ChatPage.QUIET)));
      }

      if (list || steps) {
         sheet.page.line();
         sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("chat.page.does"), ChatPage.DIM)));
         if (steps) {
            steps(sheet);
         } else if (sheet.browser.actionListAt(sheet.actor, sheet.at.kind(), sheet.at.name(), sheet.at.part(), null) instanceof EditorBrowser.ActionList actions) {
            sheet.actions(actions.entries(), null, sheet.edit);
            if (sheet.edit) {
               sheet.page.add(sheet.addAction(null));
            }
         }
      }

      if (sheet.edit) {
         sheet.page.line();
         sheet.page.add(sheet.adds(free, way, ChatSheet.ROOT + " more " + sheet.kind() + " " + sheet.ref()));
      }
      Bit play = ChatPage.button(sheet.tr("chat.page.play"), ChatPage.ACT, ChatSheet.ROOT + " play " + sheet.kind() + " " + sheet.at.name() + (part ? " " + sheet.at.part() : ""), sheet.tr("chat.page.playHover"));
      sheet.feet(play);
   }

   /** The pages a long one is turned with. */
   private static void head(ChatSheet sheet, boolean part) {
      sheet.crumbs(sheet.title(), sheet.above());
      DefinitionEntry entry = sheet.entry;
      Object written = sheet.browser.written(sheet.actor, sheet.at.kind(), sheet.at.name(), "").get("enabled");
      boolean on = written == null ? entry.enabled() : !"false".equalsIgnoreCase(String.valueOf(written));
      Bit state = ChatPage.text(sheet.tr(on ? "chat.page.on" : "chat.page.off") + " " + (on ? "●" : "○"), on ? ChatPage.GOOD : ChatPage.DIM);
      Bit tools = ChatPage.run("  ⋮", ChatPage.ACT, ChatSheet.ROOT + " tools " + sheet.kind() + " " + sheet.ref(), sheet.tr("chat.page.toolsHover"));
      if (part) {
         sheet.page.head().right(tools);
      } else {
         sheet.page.head().right(sheet.edit ? ChatPage.run(state, toggle(sheet.at.kind(), sheet.at.name(), on), sheet.tr(on ? "chat.page.onHover" : "chat.page.offHover")) : state, tools);
      }
   }

   static String toggle(DraftTarget.Kind kind, String name, boolean on) {
      return ChatSheet.ROOT + (on ? " disable " : " enable ") + EditorCommand.singular(kind) + " " + name;
   }

   /** How it is typed, and the ways below it. */
   private static void typed(ChatSheet sheet, EditorBrowser.CommandForm form, Way way) {
      EditorBrowser.PartList all = parts(sheet);
      EditorBrowser.PartRow own = all == null ? null : sheet.at.part().isEmpty() ? all.own() : all.parts().stream().filter(one -> one.part().equals(sheet.at.part())).findFirst().orElse(null);
      String line = own == null ? "/" + sheet.at.name() : own.line();
      String key = sheet.at.part().contains("#") ? "arguments" : "command";
      String typed = form.fields().stream().filter(one -> one.key().equals(key)).map(EditorBrowser.FormField::value).findFirst().orElse("");
      typed = typed.isEmpty() && key.equals("command") ? "/" + (own == null ? sheet.at.name() : own.name()) : typed;
      Setting setting = new Setting(key, sheet.tr("chat.page.typed"), sheet.tr("chat.page.typedWhy"), FieldKind.STRING, FieldOffer.NONE, line, typed, true, null, ChatSheet.with(sheet.place(), key));
      Bit value = ChatPage.giving(line, ChatPage.VALUE);
      Row row = ChatPage.node(ChatPage.tip(ChatPage.text(setting.label(), ChatPage.DIM), setting.why())).at(ChatPage.VALUES, sheet.edit ? sheet.typed(value, setting, way, setting.why() + "\n") : value);
      List<EditorBrowser.PartRow> below = below(sheet, all);
      double free = ChatPage.WIDE - ChatPage.VALUES - Math.min(150, ChatPage.wide(line, false)) - 30;
      int shown = 0;
      for (EditorBrowser.PartRow one : below) {
         String name = one.part().contains("#") ? null : one.name();
         double wide = name == null ? 0 : ChatPage.wide("  " + name, false);
         if (name == null || wide > free) {
            continue;
         }
         row.add(ChatPage.text("  ", ChatPage.QUIET), ChatPage.run(name, one.enabled() ? ChatPage.ACT : ChatPage.DIM, ChatSheet.ROOT + " show command " + EditorCommand.ref(sheet.at.name(), one.part()), one.line()));
         free -= wide;
         shown++;
      }
      if (shown < below.size()) {
         row.add(ChatPage.text("  ", ChatPage.QUIET), ChatPage.run("+" + (below.size() - shown), ChatPage.ACT, ChatSheet.ROOT + " subcommands " + sheet.ref(), sheet.tr("chat.page.waysHover")));
      }
      sheet.page.add(sheet.mark(row, setting.place()));
   }

   private static void steps(ChatSheet sheet) {
      if (!(sheet.browser.stepList(sheet.actor, DraftTarget.Kind.COMMAND, sheet.at.name(), sheet.at.part()) instanceof EditorBrowser.StepList list)) {
         return;
      }

      List<EditorBrowser.StepRow> rows = list.steps();
      for (int at = 0; at < rows.size(); at++) {
         EditorBrowser.StepRow step = rows.get(at);
         String base = ChatSheet.ROOT + " step ";
         String target = sheet.ref() + " " + step.key();
         String command = step.fields().getOrDefault("command", "");
         Row row = ChatPage.beside().at(ChatSheet.LIST, ChatPage.text(String.valueOf(at + 1), ChatPage.DIM))
            .at(ChatSheet.LIST + 14, ChatPage.run(ChatPage.giving(command.isBlank() ? sheet.tr("chat.page.missing") : command, command.isBlank() ? ChatPage.WARN : ChatPage.VALUE), base + "show " + target, sheet.tr("chat.page.openStep")))
            .add(ChatPage.text("  " + step.fields().getOrDefault("executes-on", "?") + " · " + step.fields().getOrDefault("runs-on", "?"), ChatPage.DIM));
         sheet.mark(row, ChatSheet.with(sheet.place(), "to-run", step.key()));
         sheet.page.add(sheet.edit ? sheet.arrows(row, at, rows.size(), base + "move " + target + " ", base + "delete " + target) : row);
      }
      if (sheet.edit) {
         sheet.page.add(ChatPage.beside().at(ChatSheet.LIST, sheet.write(ChatPage.text("+ " + sheet.tr("chat.page.addStep"), ChatPage.ACT), ChatSheet.ROOT + " step add " + sheet.ref() + " executes-on=console runs-on=velocity command=", "", sheet.tr("chat.editor.steps.addHover"), () -> newStep(sheet))));
      }
   }

   private static ChatWindows.Form newStep(ChatSheet sheet) {
      Map<String, net.kyori.adventure.text.Component> who = new LinkedHashMap<>(), where = new LinkedHashMap<>();
      List.of("console", "player").forEach(one -> who.put(one, ChatWindows.words(sheet.tr("chat.window.step." + one), ChatPage.VALUE)));
      List.of("velocity", "backend").forEach(one -> where.put(one, ChatWindows.words(sheet.tr("chat.window.step." + one), ChatPage.VALUE)));
      return new ChatWindows.Form(sheet.tr("chat.page.addStep"), List.of(), List.of(ChatWindows.field("command", sheet.tr("chat.editor.steps.fieldHelp.command"), "", false),
         new DialogLook.Choice("who", ChatWindows.words(sheet.words.field("executes-on"), ChatPage.VALUE), who, "console"),
         new DialogLook.Choice("where", ChatWindows.words(sheet.words.field("runs-on"), ChatPage.VALUE), where, "velocity")), null, values -> {
            String command = values.getOrDefault("command", "").strip();
            return command.isEmpty() ? sheet.tr("chat.window.needed") : sheet.owner.run(sheet.source, ChatSheet.ROOT + " step add " + sheet.ref() + " executes-on=" + values.get("who") + " runs-on=" + values.get("where")
               + " command=" + ChatBox.quoted(command.startsWith("/") ? command.substring(1) : command));
         });
   }

   /** One step of a console command: who runs it, where, and what. */
   static void step(ChatSheet sheet) {
      EditorBrowser.View view = sheet.browser.stepList(sheet.actor, DraftTarget.Kind.COMMAND, sheet.at.name(), sheet.at.part());
      if (!(view instanceof EditorBrowser.StepList list)) {
         throw new ChatSheet.Gone(view instanceof EditorBrowser.Failure failure ? failure.text() : null);
      }

      EditorBrowser.StepRow step = list.steps().stream().filter(one -> one.key().equals(sheet.at.extra())).findFirst()
         .orElseThrow(() -> new ChatSheet.Gone(Text.of("chat.editor.steps.noSuch", "name", sheet.at.name(), "key", sheet.at.extra())));
      String base = ChatSheet.ROOT + " step ";
      String target = sheet.ref() + " " + step.key();
      sheet.crumbs(sheet.tr("chat.page.stepNumber", "number", step.key()), sheet.self());
      if (sheet.edit) {
         sheet.page.head().right(ChatPage.run(sheet.tr("chat.page.copy"), ChatPage.ACT, base + "copy " + target, sheet.tr("chat.editor.items.copyHover")), ChatPage.text("   ", ChatPage.QUIET),
            ChatPage.run(sheet.tr("chat.page.delete"), ChatPage.BAD, base + "delete " + target, sheet.tr("chat.page.deleteHover")));
      }
      sheet.page.line();
      Way way = new Way(base + "edit " + target + " ", true, null, null, null);
      List<Object> place = ChatSheet.with(sheet.place(), "to-run", step.key());
      String[][] fields = {{"executes-on", "chat.editor.steps.fieldHelp.executesOn"}, {"runs-on", "chat.editor.steps.fieldHelp.runsOn"}, {"command", "chat.editor.steps.fieldHelp.command"}};
      for (String[] field : fields) {
         String value = step.fields().getOrDefault(field[0], "");
         sheet.page.add(sheet.row(new Setting(field[0], sheet.words.field(field[0]), sheet.tr(field[1]), FieldKind.STRING, FieldOffer.NONE, value, value, true, null, ChatSheet.with(place, field[0])), way));
      }
      sheet.page.close();
      sheet.feet(sheet.button("chat.page.done", sheet.home(), "chat.page.doneHover"));
   }

   // ---- what else there is ----------------------------------------------------------------------------

   static void more(ChatSheet sheet) {
      sheet.crumbs(sheet.tr("chat.page.more"), sheet.self());
      sheet.page.line();
      Way way = sheet.way();
      for (Setting one : settings(sheet)) {
         Bit name = sheet.act(ChatPage.text(ChatPage.cut(one.label(), 130), one.set() ? ChatPage.VALUE : ChatPage.ACT), one, way);
         Row row = ChatPage.node(name).at(130, one.set() ? ChatPage.giving(one.shown(), ChatPage.GOOD) : ChatPage.giving(one.why(), ChatPage.DIM));
         sheet.page.add(one.set() ? sheet.mark(row, one.place()) : row);
      }

      if (sheet.at.kind() == DraftTarget.Kind.COMMAND) {
         List<EditorBrowser.Field> kept = new ArrayList<>(form(sheet).inactiveFields());
         kept.addAll(form(sheet).extraFields().stream().filter(one -> !one.key().equals("subcommands")).toList());
         if (!kept.isEmpty()) {
            sheet.page.add(ChatPage.node(ChatPage.giving(sheet.tr("chat.page.kept", "fields", String.join(", ", kept.stream().map(EditorBrowser.Field::key).toList())), ChatPage.DIM)));
         }
      }
      sheet.page.close();
      sheet.feet(sheet.button("chat.page.done", sheet.home(), "chat.page.doneHover"));
   }

   static void tools(ChatSheet sheet) {
      String part = sheet.at.part();
      String kind = sheet.kind();
      String name = sheet.at.name();
      sheet.crumbs(sheet.tr("chat.page.tools"), sheet.self());
      sheet.page.line();
      List<Row> rows = new ArrayList<>();
      String root = ChatSheet.ROOT;
      if (part.isEmpty()) {
         if (sheet.edit) {
            rows.add(tool(sheet, naming(sheet, "chat.page.rename", root + " rename " + kind + " " + name + " ", name, "chat.editor.row.renameHover"), "chat.page.renameAbout"));
         }
         if (sheet.mayEdit) {
            rows.add(tool(sheet, naming(sheet, "chat.page.copyNew", root + " copy " + kind + " " + name + " ", "", "chat.editor.row.copyHover"), "chat.page.copyAbout"));
         }
         if (sheet.at.kind() == DraftTarget.Kind.TRIGGER) {
            rows.add(tool(sheet, ChatPage.run(sheet.tr("chat.page.runs"), ChatPage.ACT, "/velocityconduit history trigger " + name, sheet.tr("chat.page.runsAbout")), "chat.page.runsAbout"));
         }
         rows.add(tool(sheet, ChatPage.run(sheet.tr("chat.page.flow"), ChatPage.ACT, root + " flow " + kind + " " + name, sheet.tr("chat.editor.flowmap.buttonHover")), "chat.page.flowAbout"));
         if (sheet.edit) {
            rows.add(tool(sheet, ChatPage.run(sheet.tr("chat.page.delete"), ChatPage.BAD, root + " delete " + kind + " " + name, sheet.tr("chat.editor.row.deleteHover")), "chat.page.deleteAbout"));
         }
      } else if (sheet.edit) {
         boolean usage = part.contains("#");
         String up = EditorCommand.ref(name, ChatScreens.above(part));
         String own = usage ? root + " usage %s " + sheet.ref() : root + " sub %s " + up + " " + part.substring(part.lastIndexOf('/') + 1);
         if (usage) {
            rows.add(tool(sheet, ChatPage.run(sheet.tr("chat.page.copyWay"), ChatPage.ACT, own.replace("%s", "copy"), sheet.tr("chat.editor.items.copyHover")), "chat.page.copyWayAbout"));
         } else {
            rows.add(tool(sheet, naming(sheet, "chat.page.rename", own.replace("%s", "rename") + " ", part.substring(part.lastIndexOf('/') + 1), "chat.editor.row.renameHover"), "chat.page.renameSubAbout"));
         }
         rows.add(tool(sheet, ChatPage.run(sheet.tr("chat.page.delete"), ChatPage.BAD, own.replace("%s", "delete"), sheet.tr("chat.page.deleteHover")), "chat.page.deletePartAbout"));
      }
      sheet.page.add(rows);
      sheet.page.add(ChatPage.end(ChatPage.text(sheet.tr("chat.page.file") + " ", ChatPage.DIM), ChatPage.giving(sheet.entry.file(), ChatPage.QUIET)));
      sheet.feet(sheet.button("chat.page.done", sheet.home(), "chat.page.doneHover"));
   }

   /** A new name; in a window the one of now stands there to be changed. */
   private static Bit naming(ChatSheet sheet, String key, String line, String now, String hover) {
      return sheet.write(ChatPage.text(sheet.tr(key), ChatPage.ACT), line, "", sheet.tr(hover),
         () -> sheet.form(sheet.tr(key), List.of(), ChatWindows.field(ChatWindows.TEXT, sheet.tr("chat.window.name"), now, false), null, null, value -> line + value.strip()));
   }

   private static Row tool(ChatSheet sheet, Bit name, String about) {
      return ChatPage.node(name).at(120, ChatPage.giving(sheet.tr(about), ChatPage.DIM));
   }

   // ---- every way to type a command --------------------------------------------------------------------

   static void ways(ChatSheet sheet) {
      EditorBrowser.PartList all = parts(sheet);
      if (all == null) {
         throw new ChatSheet.Gone(Text.of("diag.editorBrowser.noCommandNamed", "name", sheet.at.name()));
      }

      sheet.crumbs(sheet.tr("chat.page.ways"), sheet.self());
      sheet.page.line();
      String own = sheet.at.part();
      List<EditorBrowser.PartRow> rows = all.parts().stream().filter(one -> own.isEmpty() || one.part().startsWith(own + "#") || one.part().startsWith(own + "/")).toList();
      for (EditorBrowser.PartRow one : rows) {
         boolean usage = one.part().contains("#");
         String ref = EditorCommand.ref(sheet.at.name(), one.part());
         Row row = ChatPage.node(ChatPage.run(ChatPage.giving(one.line(), one.enabled() ? ChatPage.VALUE : ChatPage.DIM), ChatSheet.ROOT + " show command " + ref, sheet.tr("chat.page.openWay")))
            .add(ChatPage.text("  " + (one.list() ? sheet.count("chat.page.actions", one.actions().size()) : sheet.words.commandType(one.type())), ChatPage.DIM));
         sheet.mark(row, new ChatSheet(sheet.owner, sheet.source, sheet.at.part(one.part())).place());
         if (sheet.edit) {
            row.right(ChatPage.run("✕", ChatPage.BAD, usage ? ChatSheet.ROOT + " usage delete " + ref
               : ChatSheet.ROOT + " sub delete " + EditorCommand.ref(sheet.at.name(), ChatScreens.above(one.part())) + " " + one.name(), sheet.tr("chat.page.deleteHover")));
         }
         sheet.page.add(row);
      }
      if (rows.isEmpty()) {
         sheet.page.add(ChatPage.node(ChatPage.giving(sheet.tr("chat.page.noWays"), ChatPage.QUIET)));
      }

      if (sheet.edit && !own.contains("#")) {
         sheet.page.line();
         sheet.page.add(ChatPage.node(sheet.write(ChatPage.text("+ " + sheet.tr("chat.page.addSub"), ChatPage.ACT), ChatSheet.ROOT + " sub add " + sheet.ref() + " ", sheet.tr("chat.page.addSub"), sheet.tr("chat.window.name"), sheet.tr("chat.page.addSubHover")))
            .at(130, ChatPage.giving(sheet.tr("chat.page.addSubAbout", "name", sheet.at.name()), ChatPage.DIM)));
         sheet.page.add(ChatPage.node(sheet.write(ChatPage.text("+ " + sheet.tr("chat.page.addWay"), ChatPage.ACT), ChatSheet.ROOT + " usage add " + sheet.ref() + " ", sheet.tr("chat.page.addWay"), sheet.words.field("arguments"), sheet.tr("chat.page.addWayHover")))
            .at(130, ChatPage.giving(sheet.tr("chat.page.addWayAbout", "name", sheet.at.name()), ChatPage.DIM)));
      }
      sheet.page.close();
      sheet.feet(sheet.button("chat.page.done", sheet.home(), "chat.page.doneHover"));
   }

   // ---- choosing ---------------------------------------------------------------------------------------

   /** A page to choose a value from, of a setting of the definition. */
   static boolean choose(ChatSheet sheet) {
      String field = sheet.at.extra();
      if (field.equals("on") || field.startsWith("on.")) {
         events(sheet, field);
         return true;
      }

      Setting one = find(sheet, field);
      if (one == null) {
         throw new ChatSheet.Gone(Text.of("chat.page.noField", "field", field));
      }
      sheet.crumbs(one.label(), sheet.self());
      return choose(sheet, one, sheet.way(), sheet.home());
   }

   /** @return whether several can be chosen, so that one stays on the page */
   static boolean choose(ChatSheet sheet, Setting one, Way way, String back) {
      boolean several = one.kind() == FieldKind.STRING_LIST;
      sheet.page.line();
      for (String line : ChatPage.wrap(one.why(), ChatPage.WIDE - 20, 2)) {
         if (!line.isBlank()) {
            sheet.page.add(ChatPage.beside().at(ChatSheet.LIST, ChatPage.text(line, ChatPage.DIM)));
         }
      }
      sheet.page.line();
      List<String> now = new ArrayList<>();
      for (String value : one.typed() == null ? new String[0] : several ? one.typed().split(",") : new String[] {one.typed()}) {
         if (!value.isBlank()) {
            now.add(value.trim());
         }
      }

      for (Map.Entry<String, String[]> offer : offers(sheet, one, now).entrySet()) {
         String value = offer.getKey();
         boolean on = now.stream().anyMatch(value::equalsIgnoreCase);
         List<String> then = new ArrayList<>(several ? now : List.of());
         then.removeIf(value::equalsIgnoreCase);
         if (!on || !several) {
            then.add(value);
         }
         String command = then.isEmpty() ? way.without(one.key()) : way.value(one.key(), String.join(", ", then));
         if (!on && elsewhere(sheet, one, value)) {
            sheet.page.add(ChatPage.node(ChatPage.text("○", ChatPage.OFF)).at(CHOICE, ChatPage.tip(ChatPage.text(offer.getValue()[0], ChatPage.OFF), sheet.tr(value.equals("proxy") ? "diag.triggerSchema.conditionsNeedPlayer" : "diag.triggerSchema.proxyConditionsOnly"))));
            continue;
         }
         String hover = sheet.tr(!several ? "chat.page.takeHover" : on ? "chat.page.takeOut" : "chat.page.putIn");
         Row row = ChatPage.node(ChatPage.text(on ? "●" : "○", on ? ChatPage.GOOD : ChatPage.DIM)).at(CHOICE, ChatPage.run(ChatPage.giving(offer.getValue()[0], on ? ChatPage.VALUE : ChatPage.ACT), command, hover));
         sheet.page.add(offer.getValue()[1].isEmpty() ? row : row.at(130, ChatPage.giving(offer.getValue()[1], ChatPage.DIM)));
      }

      Row last = ChatPage.end();
      boolean only = one.key().equals("scope") || one.key().equals("type");
      if (!only) {
         last.add(sheet.typed(ChatPage.text("✎ " + sheet.tr("chat.page.typeValue"), ChatPage.ACT), one, way, ""));
      }
      if (one.set() && !one.required() && !one.key().equals("type")) {
         last.add(ChatPage.text("   ", ChatPage.DIM), ChatPage.run(sheet.tr("chat.page.unset"), ChatPage.BAD, way.without(one.key()), sheet.tr("chat.page.unsetHover", "what", one.label())));
      }
      if (only && (!one.set() || one.required() || one.key().equals("type"))) {
         sheet.page.close();
      } else {
         sheet.page.add(last);
      }
      sheet.feet(sheet.button("chat.page.done", back, "chat.page.doneHover"));
      return several;
   }

   /** A trigger runs for a player or for the network, and its conditions only fit one of the two. */
   private static boolean elsewhere(ChatSheet sheet, Setting one, String value) {
      if (!one.key().equals("scope") || sheet.at.kind() != DraftTarget.Kind.TRIGGER) {
         return false;
      }
      Object there = triggerSettings(sheet).values().get(value.equals("proxy") ? "conditions" : "proxy_conditions");
      return there != null && !List.of().equals(there) && !String.valueOf(there).isBlank();
   }

   /** What can be chosen: each value, its words and what there is to say about it. */
   static Map<String, String[]> offers(ChatSheet sheet, Setting one, List<String> now) {
      Map<String, String[]> all = new LinkedHashMap<>();
      one.offer().options().forEach((value, words) -> all.put(value, new String[] {sheet.words.registered(words), ""}));
      List<String> servers = sheet.owner.liveFacts().servers();
      if (one.offer().live().equals("servers")) {
         servers.forEach(server -> all.put(server, new String[] {server, ""}));
      } else if (one.offer().live().equals("recipients")) {
         all.replaceAll((value, words) -> new String[] {ChatWords.upper(sheet.words.whom(value)), ""});
         servers.forEach(server -> all.put("server:" + server, new String[] {ChatWords.upper(sheet.words.whom("server:" + server)), ""}));
      }

      switch (one.key()) {
         case "type" -> sheet.browser.registries().commands().ids().forEach(type -> all.put(type, new String[] {sheet.words.commandType(type), sheet.words.commandTypeHelp(type)}));
         case "then", "trigger", "triggers" -> sheet.browser.catalog().all(DraftTarget.Kind.TRIGGER).stream().filter(entry -> sheet.at.kind() != DraftTarget.Kind.TRIGGER || !entry.name().equalsIgnoreCase(sheet.at.name()))
            .forEach(entry -> all.put(entry.name(), new String[] {entry.name(), entry.enabled() ? "" : sheet.tr("chat.page.off")}));
         case "days" -> DAYS.forEach(day -> all.put(day, new String[] {sheet.tr("chat.page.day." + day), ""}));
         case "pack_status" -> ANSWERS.forEach(answer -> all.put(answer, new String[] {sheet.tr("chat.page.pack." + answer), ""}));
         default -> {
         }
      }
      now.stream().filter(value -> all.keySet().stream().noneMatch(value::equalsIgnoreCase)).forEach(value -> all.put(value, new String[] {value, ""}));
      return all;
   }

   /** What starts a trigger, by group as in Weditor; the group of the one chosen stands open. */
   private static void events(ChatSheet sheet, String field) {
      EditorBrowser.TriggerSettings settings = triggerSettings(sheet);
      List<String> now = settings.events();
      Map<String, List<String>> groups = new LinkedHashMap<>();
      sheet.browser.registries().events().presentations().forEach((id, view) -> groups.computeIfAbsent(view.get("group"), group -> new ArrayList<>()).add(id));
      Object chain = settings.values().get("then");
      boolean chained = chain != null && !String.valueOf(chain).isBlank() && !List.of().equals(chain);
      List<String> names = new ArrayList<>(groups.keySet());
      int open = field.startsWith("on.") ? parsed(field.substring(3)) : 0;
      for (int at = 0; at < names.size() && !field.startsWith("on."); at++) {
         if (!now.isEmpty() && groups.get(names.get(at)).contains(now.get(0))) {
            open = at;
         }
      }

      sheet.crumbs(sheet.words.field("on"), sheet.self());
      sheet.page.line();
      String base = ChatSheet.ROOT + " choose trigger " + sheet.at.name() + " on.";
      String set = ChatSheet.ROOT + " trigger " + sheet.at.name() + " set on ";
      for (int at = 0; at < names.size(); at++) {
         List<String> ids = groups.get(names.get(at));
         sheet.page.add(sheet.group(sheet.words.registered(names.get(at)), ids.size(), at == open, base + (at == open ? "99" : at)));
         for (String id : at == open ? ids : List.<String>of()) {
            boolean on = now.contains(id);
            Row row = ChatPage.beside().at(ChatSheet.LIST, ChatPage.text(on ? "●" : "○", on ? ChatPage.GOOD : ChatPage.DIM))
               .at(ChatSheet.LIST + 14, chained && sheet.browser.registries().events().isProxyWide(java.util.Set.of(id), "")
                  ? ChatPage.tip(ChatPage.text(ChatPage.cut(sheet.words.event(id), 104), ChatPage.OFF), sheet.tr("diag.triggerSchema.thenNeedsPlayer"))
                  : ChatPage.run(ChatPage.cut(sheet.words.event(id), 104), on ? ChatPage.VALUE : ChatPage.ACT, set + id, sheet.tr("chat.page.onlyEvent")))
               .at(130, ChatPage.giving(sheet.words.registered(sheet.browser.registries().events().presentations().get(id).get("description")), ChatPage.DIM));
            List<String> both = new ArrayList<>(now);
            if (on && now.size() > 1) {
               both.remove(id);
               row.right(ChatPage.run("✕", ChatPage.BAD, set + String.join(",", both), sheet.tr("chat.page.takeOut")));
            } else if (!on && !now.isEmpty()) {
               both.add(id);
               if (!sheet.browser.registries().events().together(new java.util.LinkedHashSet<>(both), settings.scope())) {
                  sheet.page.add(row);
                  continue;
               }
               row.right(ChatPage.run("+", ChatPage.ACT, set + String.join(",", both), sheet.tr("chat.page.alsoEvent")));
            }
            sheet.page.add(row);
         }
      }
      sheet.page.close();
      sheet.feet(sheet.button("chat.page.done", sheet.home(), "chat.page.doneHover"));
   }

   static int parsed(String number) {
      return number.matches("\\d{1,4}") ? Integer.parseInt(number) : 0;
   }
}
