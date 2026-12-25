package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.editor.CheckUp;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.util.Usefuls;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M38d: {@code /velocityconduit check}: what is switched on but cannot work as written, or deserves a second look (see
 * {@link CheckUp}); the twin of what Weditor's Overview page says needs attention. Read-only. Uses the root command's admin permission; a click on
 * a finding opens the definition for a player who may browse the editor.
 */
public final class CheckCommand {
   private static final int SHOWN = 15;

   private final Supplier<DraftValidator.Context> loaded;
   private final Supplier<Collection<String>> servers;
   private final RunHistory history;

   public CheckCommand(Supplier<DraftValidator.Context> loaded, Supplier<Collection<String>> servers, RunHistory history) {
      this.loaded = loaded;
      this.servers = servers;
      this.history = history;
   }

   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("check").executes(context -> this.check(context.getSource()));
   }

   private int check(CommandSource source) {
      CheckUp.Result result = CheckUp.run(this.loaded.get(), this.servers.get(), this.history.tallies(), System.currentTimeMillis());
      if (result.findings().isEmpty()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.check.clean",
            "commands", result.commands(), "triggers", result.triggers()), NamedTextColor.GREEN)));
         return 1;
      }

      List<String> counts = new ArrayList<>();
      count(source, counts, "chat.check.faults", result.count(CheckUp.Level.FAULT));
      count(source, counts, "chat.check.hints", result.count(CheckUp.Level.HINT));
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.check.found",
         "commands", result.commands(), "triggers", result.triggers(), "list", String.join(", ", counts)), NamedTextColor.WHITE)));

      boolean opens = source instanceof Player && source.hasPermission(EditorPermission.BROWSE);
      for (CheckUp.Finding finding : result.findings().stream().limit(SHOWN).toList()) {
         source.sendMessage(line(source, finding, opens));
      }

      int more = result.findings().size() - SHOWN;
      if (more > 0) {
         source.sendMessage(Component.text(" " + Messages.tr(source, "chat.check.more", "count", more), NamedTextColor.GRAY));
      }

      return 1;
   }

   private static void count(CommandSource source, List<String> counts, String key, long count) {
      if (count > 0L) {
         counts.add(Messages.tr(source, key, "count", count));
      }
   }

   /** " - lobby-welcome (triggers/default.yaml): what is wrong"; red for what cannot work, yellow for a suggestion. */
   private static Component line(CommandSource source, CheckUp.Finding finding, boolean opens) {
      boolean fault = finding.level() == CheckUp.Level.FAULT;
      Component line = Component.text(" - ", fault ? NamedTextColor.RED : NamedTextColor.YELLOW);
      boolean named = finding.kind() != null && !finding.name().isEmpty();
      if (named) {
         line = line.append(Component.text(finding.name(), NamedTextColor.GOLD)).append(Component.text(" (" + finding.file() + ")", NamedTextColor.GRAY));
      } else {
         line = line.append(Component.text(finding.file(), NamedTextColor.GOLD));
      }

      line = line.append(Component.text(": " + Messages.render(source, finding.text()), fault ? NamedTextColor.RED : NamedTextColor.YELLOW));
      if (!opens || !named) {
         return line;
      }

      String kind = finding.kind() == DraftTarget.Kind.COMMAND ? "command" : "trigger";
      return line.clickEvent(ClickEvent.runCommand(EditorCommand.ROOT + " show " + kind + " " + finding.name()))
         .hoverEvent(HoverEvent.showText(Component.text(Messages.tr(source, "chat.check.open", "name", finding.name()), NamedTextColor.GRAY)));
   }
}
