package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ShowMe;
import com.bachcter.velocityconduit.editor.ShowPlan;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.Suggest;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M40b: {@code editor play <command|trigger> <name>}: <i>Show me</i> without Weditor. A player sees it themselves and may
 * name a subcommand, also one below another ({@code home set}); the console names the player who sees it, then the subcommand.
 */
final class ShowChatRoutes {
   private final EditorCommand owner;

   ShowChatRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   RequiredArgumentBuilder<CommandSource, String> play() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("kind", StringArgumentType.word())
         .suggests((context, builder) -> {
            builder.suggest("command");
            builder.suggest("trigger");
            return builder.buildFuture();
         })
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word())
               .suggests((context, builder) -> {
                  DraftTarget.Kind kind = EditorBrowser.parseKind(StringArgumentType.getString(context, "kind"));
                  return kind == null ? builder.buildFuture() : Suggest.names(builder, this.owner.browser.catalog().all(kind).stream().map(entry -> entry.name()));
               })
               .executes(context -> this.play(context.getSource(), StringArgumentType.getString(context, "kind"), StringArgumentType.getString(context, "name"), ""))
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("more", StringArgumentType.greedyString())
                     .suggests((context, builder) -> context.getSource() instanceof ConsoleCommandSource
                        ? Suggest.names(builder, this.owner.liveFacts().players().stream()) : builder.buildFuture())
                     .executes(context -> this.play(context.getSource(), StringArgumentType.getString(context, "kind"), StringArgumentType.getString(context, "name"),
                        StringArgumentType.getString(context, "more")))
               )
         );
   }

   private int play(CommandSource source, String kindText, String name, String more) {
      DraftTarget.Kind kind = this.owner.parseKind(source, kindText);
      if (kind == null) {
         return 1;
      }

      ShowMe showMe = this.owner.showMe();
      String[] words = more.trim().split("\\s+", 2);
      boolean self = source instanceof Player;
      Optional<Player> viewer = self ? Optional.of((Player)source) : showMe == null ? Optional.empty() : showMe.player(words[0]);
      if (showMe == null || viewer.isEmpty()) {
         return this.owner.error(source, words[0].isEmpty()
            ? EditorCommand.tr(source, "chat.show.namePlayer", "command", this.owner.commandRoot(source) + " play " + kindText + " " + name + " <player>")
            : Messages.render(source, Text.of("diag.show.nobody")));
      }

      EditorActor actor = this.owner.actor(source);
      ShowPlan plan;
      try {
         plan = this.owner.browser.showing(actor, kind, name, part(self ? more : words.length > 1 ? words[1] : "")).plan();
      } catch (ShowPlan.NotShown error) {
         return this.owner.error(source, Messages.render(source, error.text()));
      } catch (EditorBrowser.EditorOperationException | EditorService.EditorPermissionException error) {
         return this.owner.error(source, Messages.render(source, error));
      } catch (Exception error) {
         return this.owner.error(source, Messages.render(source, Text.of("diag.show.faulty")));
      }

      if (!plan.steps().isEmpty() && !showMe.ready(actor.id())) {
         return this.owner.error(source, Messages.render(source, Text.of("diag.show.soon")));
      }

      // what there is to say comes first, so that the preview is the last thing in the chat
      String heading = plan.steps().isEmpty() ? EditorCommand.tr(source, "chat.show.nothing", "name", plan.name())
         : self ? EditorCommand.tr(source, "chat.show.you", "name", plan.name())
         : EditorCommand.tr(source, "chat.show.other", "name", plan.name(), "player", viewer.get().getUsername());
      source.sendMessage(Usefuls.PREFIX.append(Component.text(heading, NamedTextColor.GOLD)));
      if (!plan.leftOut().isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.show.leftOut"), NamedTextColor.GRAY));
         for (ShowPlan.LeftOut one : plan.leftOut()) {
            source.sendMessage(Component.text("    " + this.typeWords(source, one.type()) + (one.pressed() ? ": " + EditorCommand.tr(source, "chat.show.clicks") : one.line().isEmpty() ? "" : ": " + one.line()), NamedTextColor.DARK_GRAY));
         }
      }
      if (plan.steps().isEmpty()) {
         return 1;
      }

      if (!self) {
         viewer.get().sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(viewer.get(), "chat.show.forYou"), NamedTextColor.GRAY)));
      }
      showMe.start(viewer.get(), plan);
      return 1;
   }

   /** M43c: "home set" is the subcommand set of home. */
   private static String part(String words) {
      return String.join("/", words.trim().split("\\s+"));
   }

   private String typeWords(CommandSource source, String type) {
      ActionTypeRegistry.Type registered = this.owner.browser.registries().actions().find(type);
      return registered == null ? type : Messages.text(source, registered.label());
   }
}
