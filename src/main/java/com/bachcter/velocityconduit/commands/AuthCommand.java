package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.Locale;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M17i: {@code /velocityconduit auth <player> [method] [server]}: tells the triggers that a player has logged in, so
 * any login plugin that can run a console command after a login (most can) starts {@code external_auth_success} triggers, not
 * only VeloAuth. Console only: a player could otherwise claim a login. Reported once per visit, like VeloAuth's event;
 * with a server the triggers wait until the player is there.
 */
public final class AuthCommand {
   /** What %auth_method% is when the command does not name a method. */
   public static final String DEFAULT_METHOD = "external";

   private final ProxyServer proxy;
   private final TriggerManager triggers;

   public AuthCommand(ProxyServer proxy, TriggerManager triggers) {
      this.proxy = proxy;
      this.triggers = triggers;
   }

   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("auth")
         .executes(context -> this.usage(context.getSource()))
         .then(RequiredArgumentBuilder.<CommandSource, String>argument("player", StringArgumentType.word())
            .executes(context -> this.run(context.getSource(), StringArgumentType.getString(context, "player"), DEFAULT_METHOD, null))
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("method", StringArgumentType.word())
               .executes(context -> this.run(context.getSource(), StringArgumentType.getString(context, "player"), StringArgumentType.getString(context, "method"), null))
               .then(RequiredArgumentBuilder.<CommandSource, String>argument("server", StringArgumentType.word())
                  .executes(context -> this.run(context.getSource(), StringArgumentType.getString(context, "player"),
                     StringArgumentType.getString(context, "method"), StringArgumentType.getString(context, "server"))))));
   }

   private int usage(CommandSource source) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.auth.usage", "command", "/velocityconduit auth <player> [method] [server]"), NamedTextColor.GRAY)));
      return 1;
   }

   /** Runs the command; public so checks can drive it without Brigadier. */
   public int run(CommandSource source, String name, String method, String server) {
      if (!(source instanceof ConsoleCommandSource)) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.auth.consoleOnly"), NamedTextColor.RED)));
         return 0;
      }

      String how = method == null ? DEFAULT_METHOD : method.trim().toLowerCase(Locale.ROOT);
      if (!how.matches("[a-z0-9_-]{1,32}")) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.auth.badMethod", "method", how), NamedTextColor.RED)));
         return 0;
      }

      Optional<Player> player = this.proxy.getPlayer(name);
      if (player.isEmpty()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.auth.notOnline", "player", name), NamedTextColor.RED)));
         return 0;
      }

      this.triggers.authenticated(player.get(), com.bachcter.velocityconduit.triggers.TriggerType.EXTERNAL_AUTH_SUCCESS, how, server);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.auth.done", "player", player.get().getUsername(), "method", how), NamedTextColor.GREEN)));
      return 1;
   }
}
