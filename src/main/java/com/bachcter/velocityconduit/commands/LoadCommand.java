package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.LoadNow;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.types.CommandCooldowns;
import com.bachcter.velocityconduit.util.Usefuls;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M43b: {@code /velocityconduit load}: what kept the plugin busy in the last hour, what waits, and what was slowed down; the
 * twin of the part "Work in the last hour" on Weditor's Overview page. Read-only. Uses the root command's admin permission; a click on a
 * name opens the definition for a player who may browse the editor.
 */
public final class LoadCommand {
   private static final int SHOWN = 10;

   private final Supplier<LoadNow> load;

   public LoadCommand(Supplier<LoadNow> load) {
      this.load = load;
   }

   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("load").executes(context -> {
         this.show(context.getSource());
         return 1;
      });
   }

   private void show(CommandSource source) {
      LoadNow now = this.load.get();
      String language = Messages.language(source);
      if (now.lines().isEmpty() && now.look() == null) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.load.nothing", "time", span(language, now.covered())), NamedTextColor.GRAY)));
         return;
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.load.head", "time", span(language, now.covered()),
         "busy", took(language, now.nanos()), "share", share(language, now.share())), NamedTextColor.WHITE)));
      if (now.isHeldUp()) {
         source.sendMessage(Component.text(" " + Messages.tr(source, "chat.load.heldUp", "count", now.clock().behind(), "slow", now.clock().slow()), NamedTextColor.RED));
      }

      boolean opens = source instanceof Player && source.hasPermission(EditorPermission.BROWSE);
      List<LoadNow.Row> shown = new ArrayList<>(now.lines().stream().limit(SHOWN).toList());
      // what was slowed down deserves a look, however little work it was
      now.lines().stream().skip(SHOWN).filter(row -> row.line().slowed() > 0L).limit(SHOWN).forEach(shown::add);
      shown.forEach(row -> source.sendMessage(line(source, language, row, opens)));
      int more = now.lines().size() - shown.size();
      if (more > 0) {
         source.sendMessage(Component.text(" " + Messages.tr(source, "chat.load.more", "count", more), NamedTextColor.GRAY));
      }

      if (now.look() != null) {
         source.sendMessage(Component.text(" " + Messages.tr(source, "chat.load.look",
            "busy", took(language, now.look().nanos()), "longest", took(language, now.look().longest())), NamedTextColor.GRAY));
      }
   }

   /** " - vote-reward: 412 runs, 310 ms of work, 12 ms at the longest, 3 waiting"; yellow when it was slowed down. */
   private static Component line(CommandSource source, String language, LoadNow.Row row, boolean opens) {
      LoadBook.Line line = row.line();
      boolean command = line.kind() == LoadBook.Kind.COMMAND;
      List<String> parts = new ArrayList<>();
      parts.add(Messages.tr(source, "chat.load.runs", "count", line.runs()));
      parts.add(Messages.tr(source, "chat.load.busy", "busy", took(language, line.nanos()), "longest", took(language, line.longest())));
      if (line.waiting() > 0) {
         parts.add(Messages.tr(source, "chat.load.waiting", "count", line.waiting()));
      }

      Component name = Component.text((command ? "/" : "") + line.name(), NamedTextColor.GOLD);
      if (opens && row.loaded()) {
         name = name.clickEvent(ClickEvent.runCommand(EditorCommand.ROOT + " show " + (command ? "command" : "trigger") + " " + row.definition()))
            .hoverEvent(HoverEvent.showText(Component.text(Messages.tr(source, "chat.check.open", "name", row.definition()), NamedTextColor.GRAY)));
      }

      Component said = Component.text(" - ", NamedTextColor.GRAY).append(name).append(Component.text(": " + String.join(", ", parts), NamedTextColor.GRAY));
      return line.slowed() == 0L ? said : said.append(Component.text(". " + Messages.tr(source, "chat.load.slowed", "count", line.slowed()), NamedTextColor.YELLOW));
   }

   /** "1 hour", "12 minutes 30 seconds". */
   private static String span(String language, long millis) {
      return CommandCooldowns.words(language, millis);
   }

   /** "0.04 ms", "12 ms", "3.1 s", "2 minutes 5 seconds". */
   static String took(String language, long nanos) {
      double millis = nanos / 1e6;
      if (millis >= 59_950.0) {
         return CommandCooldowns.words(language, Math.round(millis));
      }

      return millis >= 999.5 ? number(language, millis / 1000.0, 1) + " s" : number(language, millis, millis >= 9.95 ? 0 : millis >= 0.095 ? 1 : 2) + " ms";
   }

   /** "less than 0.01 %", "0.4 %", "12 %". */
   private static String share(String language, double share) {
      double percent = share * 100.0;
      return percent < 0.01 ? Messages.format(language, "chat.load.nearlyNone", "share", number(language, 0.01, 2) + " %")
         : number(language, percent, percent >= 9.95 ? 0 : percent >= 0.95 ? 1 : 2) + " %";
   }

   private static String number(String language, double value, int digits) {
      NumberFormat format = NumberFormat.getInstance(Locale.forLanguageTag(language));
      format.setMaximumFractionDigits(digits);
      return format.format(value);
   }
}
