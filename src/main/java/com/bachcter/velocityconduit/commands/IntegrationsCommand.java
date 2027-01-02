package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.IntegrationView;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.util.Suggest;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/**
 * {@code /velocityconduit integrations [info <id> | check]}: shows every integration, its state and why, and which
 * triggers depend on it. Read-only except {@code check}, which re-detects, re-arms an integration the error limit
 * switched off, and says whether a restart is needed. Uses the root command's admin permission; no new node.
 */
public final class IntegrationsCommand {
   private static final int MAX_DEPENDENTS_SHOWN = 10;

   private final IntegrationManager manager;
   private final Supplier<List<Trigger>> triggers;
   private final Supplier<com.bachcter.velocityconduit.registry.RegistrySet> registries;

   public IntegrationsCommand(IntegrationManager manager, Supplier<List<Trigger>> triggers, Supplier<com.bachcter.velocityconduit.registry.RegistrySet> registries) {
      this.manager = manager;
      this.triggers = triggers;
      this.registries = registries;
   }

   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("integrations")
         .executes(context -> this.list(context.getSource()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("check").executes(context -> this.check(context.getSource())))
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("info")
               .executes(context -> this.usage(context.getSource()))
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("id", StringArgumentType.word())
                     .suggests((context, builder) -> Suggest.names(builder, this.manager.reports().stream().map(report -> report.id())))
                     .executes(context -> this.info(context.getSource(), StringArgumentType.getString(context, "id")))
               )
         );
   }

   private int usage(CommandSource source) {
      send(source, Messages.tr(source, "chat.integrations.usage", "command", "/velocityconduit integrations [info <id>|check]"), NamedTextColor.GRAY);
      return 1;
   }

   private int list(CommandSource source) {
      List<IntegrationReport> reports = this.manager.reports();
      send(source, Messages.tr(source, "chat.integrations.header", "count", reports.size()), NamedTextColor.WHITE);
      for (IntegrationReport report : reports) {
         Component line = Component.text(" - " + report.displayName() + " ", NamedTextColor.GOLD)
            .append(Component.text("(" + report.id() + ") ", NamedTextColor.GRAY))
            .append(Component.text(stateLabel(source, report.state()), colour(report.state())));
         if (!report.version().isEmpty()) {
            line = line.append(Component.text(" " + report.version(), NamedTextColor.GRAY));
         }

         if (!report.reason().isEmpty() && !report.active()) {
            line = line.append(Component.text(" - " + Messages.render(source, report.words()), NamedTextColor.GRAY));
         }

         source.sendMessage(line);
      }

      send(source, Messages.tr(source, "chat.integrations.hint", "command", "/velocityconduit integrations info <id>"), NamedTextColor.GRAY);
      return 1;
   }

   private int info(CommandSource source, String requested) {
      Optional<IntegrationReport> found = this.manager.report(requested.toLowerCase(Locale.ROOT));
      if (found.isEmpty()) {
         send(source, Messages.tr(source, "chat.integrations.unknown", "id", requested,
            "known", String.join(", ", this.manager.reports().stream().map(IntegrationReport::id).toList())), NamedTextColor.RED);
         return 1;
      }

      IntegrationReport report = found.get();
      send(source, report.displayName() + " (" + report.id() + ")", NamedTextColor.GOLD);
      source.sendMessage(Component.text(" " + Messages.tr(source, "chat.integrations.stateTitle") + ": ", NamedTextColor.GRAY)
         .append(Component.text(stateLabel(source, report.state()), colour(report.state()))));
      send(source, " " + Messages.tr(source, "chat.integrations.kindTitle") + ": " + Messages.tr(source, switch (report.kind()) {
         case PROXY -> "chat.integrations.kindProxy";
         case PLUGIN -> "chat.integrations.kindPlugin";
         case ADDON -> "chat.integrations.kindAddon";
      }), NamedTextColor.GRAY);
      if (!report.version().isEmpty()) {
         send(source, " " + Messages.tr(source, "chat.integrations.version") + ": " + report.version(), NamedTextColor.GRAY);
      }

      if (!report.reason().isEmpty()) {
         send(source, " " + Messages.tr(source, "chat.integrations.reason") + ": " + Messages.render(source, report.words()), NamedTextColor.GRAY);
      }

      send(source, " " + Messages.tr(source, "chat.integrations.errors", "count", report.errors()), NamedTextColor.GRAY);
      if (!report.lastError().isEmpty()) {
         send(source, " " + Messages.tr(source, "chat.integrations.lastError") + ": " + report.lastError(), NamedTextColor.GRAY);
      }

      List<String> provides = this.provides(report.id());
      if (!provides.isEmpty()) {
         send(source, " " + Messages.tr(source, "chat.integrations.provides", "names", String.join(", ", provides)), NamedTextColor.GRAY);
      }

      List<String> dependents = this.dependents(report.id());
      if (dependents.isEmpty()) {
         send(source, " " + Messages.tr(source, "chat.integrations.noDependents"), NamedTextColor.GRAY);
      } else {
         String shown = String.join(", ", dependents.stream().limit(MAX_DEPENDENTS_SHOWN).toList());
         if (dependents.size() > MAX_DEPENDENTS_SHOWN) {
            shown += ", " + Messages.tr(source, "chat.integrations.more", "count", dependents.size() - MAX_DEPENDENTS_SHOWN);
         }

         send(source, " " + Messages.tr(source, "chat.integrations.dependents", "count", dependents.size(), "names", shown), NamedTextColor.GRAY);
      }

      return 1;
   }

   private int check(CommandSource source) {
      IntegrationManager.CheckResult result = this.manager.check();
      for (String id : result.rearmed()) {
         send(source, Messages.tr(source, "chat.integrations.rearmed", "id", id), NamedTextColor.YELLOW);
      }

      for (IntegrationManager.Change change : result.changes()) {
         send(source, Messages.tr(source, "chat.integrations.changed", "name", change.displayName(),
            "from", stateLabel(source, change.from()), "to", stateLabel(source, change.to())), NamedTextColor.YELLOW);
      }

      for (String id : result.modeChanges()) {
         send(source, Messages.tr(source, "chat.integrations.modeChanged", "id", id), NamedTextColor.YELLOW);
      }

      if (result.restartNeeded()) {
         send(source, Messages.tr(source, "chat.integrations.restartNeeded"), NamedTextColor.YELLOW);
      } else if (result.rearmed().isEmpty()) {
         send(source, Messages.tr(source, "chat.integrations.noChanges"), NamedTextColor.WHITE);
      }

      return 1;
   }

   private List<String> dependents(String id) {
      return IntegrationView.dependents(this.registries.get(), this.triggers.get(), id);
   }

   private List<String> provides(String id) {
      return IntegrationView.provides(this.registries.get(), id);
   }

   private static String stateLabel(CommandSource source, IntegrationState state) {
      return switch (state) {
         case ACTIVE -> Messages.tr(source, "chat.integrations.stateActive");
         case ABSENT -> Messages.tr(source, "chat.integrations.stateAbsent");
         case INCOMPATIBLE -> Messages.tr(source, "chat.integrations.stateIncompatible");
         case FAILED -> Messages.tr(source, "chat.integrations.stateFailed");
         case DISABLED -> Messages.tr(source, "chat.integrations.stateDisabled");
      };
   }

   private static TextColor colour(IntegrationState state) {
      return switch (state) {
         case ACTIVE -> NamedTextColor.GREEN;
         case INCOMPATIBLE, FAILED -> NamedTextColor.RED;
         default -> NamedTextColor.GRAY;
      };
   }

   private static void send(CommandSource source, String text, TextColor colour) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(text, colour)));
   }
}
