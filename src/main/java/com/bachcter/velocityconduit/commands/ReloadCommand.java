package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.Usefuls;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

public class ReloadCommand implements Command<CommandSource> {
   /** How many problems are echoed to the sender; the full list always goes to the log; the console is not told twice. */
   private static final int MAX_SHOWN = 5;

   public int run(CommandContext<CommandSource> commandContext) {
      CommandSource source = commandContext.getSource();

      try {
         CommandsManager manager = VelocityConduit.instance.getCommandsManager();
         LoadReport report = manager.reload();
         manager.logReport(report);

         if (!report.applied()) {
            Problems problems = report.problems();
            source.sendMessage(
               Usefuls.PREFIX.append(
                  Component.text(
                     Messages.tr(source, "chat.reload.aborted", "errors", problems.errors(), "commands", report.loaded(), "triggers", report.triggers()),
                     NamedTextColor.RED
                  )
               )
            );
            this.sendProblems(source, problems, true);
         } else if (report.hasProblems()) {
            source.sendMessage(
               Usefuls.PREFIX.append(
                  Component.text(
                     Messages.tr(source, "chat.reload.warnings", "commands", report.loaded(), "triggers", report.triggers(), "warnings", report.problems().warnings()), NamedTextColor.YELLOW
                  )
               )
            );
            this.sendProblems(source, report.problems(), false);
         } else {
            source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.reload.ok", "commands", report.loaded(), "triggers", report.triggers()), NamedTextColor.WHITE)));
         }

         return 1;
      } catch (Exception e) {
         VelocityConduit.instance.getLogger().error(Messages.server("log.reload.failed"), e);
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.reload.failed"), NamedTextColor.RED)));
         return 1;
      }
   }

   private void sendProblems(CommandSource source, Problems problems, boolean errorsOnly) {
      // The console already has every problem in the log, printed by logReport just above; saying it again would double the output.
      if (source instanceof ConsoleCommandSource) {
         return;
      }

      int shown = 0;
      int total = 0;

      for (Problems.Entry entry : problems.entries()) {
         if (errorsOnly && entry.level() != Problems.Level.ERROR) {
            continue;
         }

         total++;
         if (shown < MAX_SHOWN) {
            shown++;
            source.sendMessage(
               Component.text(" - " + Messages.render(source, entry), entry.level() == Problems.Level.ERROR ? NamedTextColor.RED : NamedTextColor.YELLOW)
            );
         }
      }

      if (total > shown) {
         source.sendMessage(Component.text(" " + Messages.tr(source, "chat.reload.more", "count", total - shown), NamedTextColor.GRAY));
      }
   }
}
