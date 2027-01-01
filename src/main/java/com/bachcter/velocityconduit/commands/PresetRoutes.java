package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.velocitypowered.api.command.CommandSource;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.PresetFile;
import com.bachcter.velocityconduit.editor.PresetMaker;
import com.bachcter.velocityconduit.editor.PresetService;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.Suggest;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M38b: presets in chat and the console. {@code presets} lists them, {@code presets use <id> [input=value …]} makes the
 * plan that {@code import review} and {@code import confirm} save, and {@code presets save <id> from command|trigger <name>}
 * keeps one. {@code presets keep <file>} takes a preset file from the imports folder.
 */
final class PresetRoutes {
   /** {@code input=value}, the value in double quotes when it holds spaces. */
   private static final Pattern PAIR = Pattern.compile("\\G\\s*([A-Za-z0-9_]+)=(\"(?:[^\"\\\\]|\\\\.)*\"|\\S*)(?=\\s|$)");
   private final EditorCommand owner;

   PresetRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   LiteralArgumentBuilder<CommandSource> presets() {
      SuggestionProvider<CommandSource> ids = (context, builder) -> Suggest.names(builder,
         this.service().list(Messages.language(context.getSource())).stream().filter(preset -> preset.broken() == null).map(PresetService.Preset::id));
      LiteralArgumentBuilder<CommandSource> from = LiteralArgumentBuilder.literal("from");
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         from.then(LiteralArgumentBuilder.<CommandSource>literal(EditorCommand.singular(kind))
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word())
               .suggests((context, builder) -> Suggest.names(builder, this.owner.browser.catalog().all(kind).stream().map(entry -> entry.name())))
               .executes(context -> this.run(context.getSource(), () -> this.save(context.getSource(), StringArgumentType.getString(context, "id"), kind, StringArgumentType.getString(context, "name"))))));
      }
      return LiteralArgumentBuilder.<CommandSource>literal("presets")
         .requires(source -> source.hasPermission(EditorPermission.EDIT))
         .executes(context -> EditorCommand.pages(context.getSource()) ? this.owner.screens.open(context.getSource(), ChatScreens.Screen.of("presets", null))
            : this.run(context.getSource(), () -> this.list(context.getSource())))
         .then(LiteralArgumentBuilder.<CommandSource>literal("group").requires(EditorCommand::pages).then(RequiredArgumentBuilder.<CommandSource, String>argument("group", StringArgumentType.word())
            .executes(context -> this.owner.screens.open(context.getSource(), ChatScreens.Screen.of("presets", null).with(StringArgumentType.getString(context, "group"))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("use")
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("id", StringArgumentType.word()).suggests(ids)
               .executes(context -> this.run(context.getSource(), () -> this.use(context.getSource(), StringArgumentType.getString(context, "id"), "")))
               .then(RequiredArgumentBuilder.<CommandSource, String>argument("answers", StringArgumentType.greedyString())
                  .executes(context -> this.run(context.getSource(), () -> this.use(context.getSource(), StringArgumentType.getString(context, "id"), StringArgumentType.getString(context, "answers")))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("save")
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("id", StringArgumentType.word()).then(from)))
         .then(LiteralArgumentBuilder.<CommandSource>literal("keep")
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.word())
               .executes(context -> this.run(context.getSource(), () -> this.keep(context.getSource(), StringArgumentType.getString(context, "file"))))));
   }

   private PresetService service() {
      return this.owner.browser.presets();
   }

   private interface Step {
      int run();
   }

   private int run(CommandSource source, Step step) {
      try {
         return step.run();
      } catch (Text.Refusal refusal) {
         return this.owner.error(source, Messages.render(source, refusal.text()));
      } catch (EditorService.EditorPermissionException denied) {
         return this.owner.error(source, Messages.render(source, denied));
      }
   }

   private static String tr(CommandSource source, String key, Object... params) {
      return EditorCommand.tr(source, "chat.editor.presets." + key, params);
   }

   // ---- list ---------------------------------------------------------------------------------------------

   private int list(CommandSource source) {
      List<PresetService.Preset> all = this.service().list(Messages.language(source));
      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "title", "count", all.size()), NamedTextColor.GOLD)));
      String group = null;
      for (PresetService.Preset preset : all) {
         String heading = preset.own() ? tr(source, "own") : EditorCommand.tr(source, "preset.group." + preset.group());
         if (!heading.equals(group)) source.sendMessage(Component.text(" " + heading, NamedTextColor.YELLOW));
         group = heading;
         if (preset.broken() != null) {
            source.sendMessage(Component.text("  " + preset.id() + "  ! " + Messages.render(source, preset.broken()), NamedTextColor.RED));
            continue;
         }
         List<String> marks = new ArrayList<>();
         for (PresetService.Need need : preset.needs()) {
            if (!need.present()) marks.add(tr(source, "needs", "plugin", need.label()));
         }
         if (preset.privileged()) marks.add(tr(source, "console"));
         source.sendMessage(Component.text("  " + preset.id(), NamedTextColor.WHITE)
            .append(Component.text("  " + preset.name() + (marks.isEmpty() ? "" : " (" + String.join(", ", marks) + ")") + " ", NamedTextColor.GRAY))
            .append(EditorCommand.control(source, "[" + tr(source, "use") + "]", EditorCommand.ROOT + " presets use " + preset.id(), tr(source, "useHover"))));
      }
      source.sendMessage(Component.text(tr(source, "hint", "command", this.owner.commandRoot(source) + " presets use <id> [input=value …]"), NamedTextColor.GRAY));
      return 1;
   }

   // ---- use ----------------------------------------------------------------------------------------------

   private int use(CommandSource source, String id, String typed) {
      PresetService.Preset preset = this.service().find(id, null, Messages.language(source));
      if (preset.file() == null) throw new Text.Refusal(preset.broken());
      Map<String, String> given = new LinkedHashMap<>();
      Matcher pairs = PAIR.matcher(typed);
      int end = 0;
      while (pairs.find()) {
         given.put(pairs.group(1).toLowerCase(Locale.ROOT), unquoted(pairs.group(2)));
         end = pairs.end();
      }
      if (!typed.substring(end).isBlank()) return this.owner.error(source, tr(source, "badPair", "text", typed.substring(end).trim()));

      List<PresetFile.Input> inputs = preset.file().inputs();
      List<String> known = new ArrayList<>(List.of(PresetFile.NAME_MARK));
      inputs.forEach(input -> known.add(input.id()));
      for (String key : given.keySet()) {
         if (!known.contains(key) && !key.equals(PresetFile.ENABLED)) return this.owner.error(source, tr(source, "unknownInput", "input", key, "list", String.join(", ", known)));
      }

      String free = this.service().freeName(preset, given);
      String name = given.getOrDefault(PresetFile.NAME_MARK, free == null ? preset.base(given) : free);
      boolean enabled = !given.getOrDefault(PresetFile.ENABLED, "yes").matches("(?i)no|false|off");
      Map<String, String> answers = preset.file().answers(given);

      // The questions first, with the answers they have now, so a wrong one can be found and typed again.
      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "with", "name", preset.name()), NamedTextColor.GOLD)));
      StringBuilder again = new StringBuilder(EditorCommand.ROOT + " presets use " + preset.id());
      again.append(' ').append(PresetFile.NAME_MARK).append('=').append(name);
      source.sendMessage(answer(PresetFile.NAME_MARK, name, tr(source, "nameLabel")));
      for (PresetFile.Input input : inputs) {
         String value = answers.get(input.id());
         again.append(' ').append(input.id()).append('=').append(quoted(value));
         source.sendMessage(answer(input.id(), value, input.label()));
      }
      if (!enabled) again.append(' ').append(PresetFile.ENABLED).append("=no");
      String command = again.toString();
      source.sendMessage(Component.text("  ").append(source instanceof com.velocitypowered.api.proxy.ConsoleCommandSource
         ? EditorCommand.control(source, "[" + tr(source, "change") + "]", command, "")
         // M44a: answers that do not fit into the chat box would lose their end there
         : EditorCommand.prompt("[" + tr(source, "change") + "]", ChatBox.holds(command + " ") ? command : EditorCommand.ROOT + " presets use " + preset.id(), ChatBox.holds(command + " ") ? tr(source, "changeHover") : tr(source, "changeLongHover"))));
      for (PresetService.Need need : preset.needs()) {
         if (!need.present()) source.sendMessage(Component.text(" " + tr(source, "missing", "plugin", need.label()), NamedTextColor.YELLOW));
      }

      EditorActor actor = this.owner.actor(source);
      PresetService.Use use = new PresetService.Use(preset, name, answers, enabled);
      PresetService.Result result = this.service().plan(actor, use);
      if (!result.problems().none()) {
         if (result.problems().name() != null) {
            String problem = Messages.render(source, result.problems().name());
            this.owner.error(source, result.problems().free() == null ? problem : tr(source, "wrongName", "problem", problem, "free", result.problems().free()));
         }
         result.problems().answers().forEach((input, problem) -> this.owner.error(source, tr(source, "wrongAnswer", "input", input, "problem", Messages.render(source, problem))));
         return 1;
      }
      this.owner.importRoutes.printPlan(source, result.plan());
      return 1;
   }

   private static Component answer(String id, String value, String label) {
      return Component.text("  " + id + " = ", NamedTextColor.GRAY).append(Component.text(value, NamedTextColor.WHITE)).append(Component.text("  (" + label + ")", NamedTextColor.DARK_GRAY));
   }

   private static String quoted(String value) {
      return value.matches("[^\\s\"]+") ? value : "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
   }

   private static String unquoted(String value) {
      return value.length() > 1 && value.startsWith("\"") && value.endsWith("\"") ? value.substring(1, value.length() - 1).replaceAll("\\\\(.)", "$1") : value;
   }

   // ---- save and keep --------------------------------------------------------------------------------------

   /** The questions are chosen as the page's dialog ticks them at first: the servers and the permissions. */
   private int save(CommandSource source, String id, DraftTarget.Kind kind, String name) {
      EditorActor actor = this.owner.actor(source);
      PresetMaker.Source found = this.service().source(actor, kind, name, null);
      List<PresetMaker.Ask> asks = new ArrayList<>();
      for (PresetMaker.Candidate candidate : found.candidates()) {
         boolean asked = candidate.type() == PresetFile.InputType.SERVER || candidate.type() == PresetFile.InputType.SERVERS
            || candidate.type() == PresetFile.InputType.PERMISSION;
         if (asked && asks.size() < PresetFile.MAX_INPUTS) {
            asks.add(new PresetMaker.Ask(candidate.type(), candidate.value(), EditorCommand.tr(source, "ui.presets.ask." + candidate.type().name().toLowerCase(Locale.ROOT))));
         }
      }
      PresetService.Preset saved = this.service().save(actor, new PresetMaker.Request(kind, name, null, null, asks, id, "", null), Messages.language(source));
      return this.kept(source, saved);
   }

   private int keep(CommandSource source, String file) {
      byte[] bytes = this.owner.importRoutes.read(source, file);
      return bytes == null ? 1 : this.kept(source, this.service().keep(this.owner.actor(source), bytes, null, Messages.language(source)));
   }

   private int kept(CommandSource source, PresetService.Preset preset) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "saved", "name", preset.name(), "command", this.owner.commandRoot(source) + " presets use " + preset.id()), NamedTextColor.GREEN)));
      List<String> asked = preset.file().inputs().stream().map(input -> input.id() + " (" + input.fallback() + ")").toList();
      source.sendMessage(Component.text(" " + (asked.isEmpty() ? tr(source, "asksNothing") : tr(source, "asks", "list", String.join(", ", asked))), NamedTextColor.GRAY));
      return 1;
   }

   /** What {@code import <file>} says when the file is a preset. */
   int offer(CommandSource source, String file) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(tr(source, "isPreset", "file", file) + " ", NamedTextColor.GOLD))
         .append(EditorCommand.control(source, "[" + tr(source, "keep") + "]", EditorCommand.ROOT + " presets keep " + file, tr(source, "keepHover"))));
      return 1;
   }
}
