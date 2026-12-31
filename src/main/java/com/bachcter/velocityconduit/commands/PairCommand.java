package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.actions.ServerCommandAction;
import com.bachcter.velocityconduit.backend.ProxySide;
import com.bachcter.velocityconduit.backend.ServerLines;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.state.Notes;
import com.bachcter.velocityconduit.util.Suggest;
import com.bachcter.velocityconduit.util.Usefuls;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M43d: {@code /velocityconduit pair [server] [key]}: whether the servers behind take commands from here ({@code server_command}),
 * and the secret for one that shares none with the proxy yet. The key goes through the console only: in a player's chat it
 * would stand in logs and be seen.
 */
public final class PairCommand {
   private final ProxyServer proxy;
   private final Supplier<Notes> notes;

   public PairCommand(ProxyServer proxy, Supplier<Notes> notes) {
      this.proxy = proxy;
      this.notes = notes;
   }

   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("pair")
         .executes(context -> this.look(context.getSource(), this.proxy.getAllServers()))
         .then(RequiredArgumentBuilder.<CommandSource, String>argument("server", StringArgumentType.word())
            .suggests((context, builder) -> Suggest.names(builder, this.proxy.getAllServers().stream().map(server -> server.getServerInfo().getName())))
            .executes(context -> this.withServer(context.getSource(), StringArgumentType.getString(context, "server"), null))
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word())
               .executes(context -> this.withServer(context.getSource(), StringArgumentType.getString(context, "server"), StringArgumentType.getString(context, "key")))));
   }

   private int withServer(CommandSource source, String name, String key) {
      RegisteredServer server = this.proxy.getServer(name).orElse(null);
      if (server == null) {
         return this.say(source, Messages.tr(source, "chat.pair.unknownServer", "server", name), NamedTextColor.RED, 0);
      }

      if (key != null) {
         if (!(source instanceof ConsoleCommandSource)) {
            return this.say(source, Messages.tr(source, "chat.pair.consoleOnly"), NamedTextColor.RED, 0);
         }

         try {
            ProxySide.pair(this.notes.get(), server.getServerInfo().getName(), key.equals("forget") ? null : key);
         } catch (IOException e) {
            return this.say(source, Messages.tr(source, "chat.pair.notKept", "error", String.valueOf(e.getMessage())), NamedTextColor.RED, 0);
         }
      }

      return this.look(source, List.of(server));
   }

   private int look(CommandSource source, Collection<RegisteredServer> servers) {
      ServerLines lines = ServerLines.all();
      if (lines == null) {
         return this.say(source, Messages.tr(source, "runtime.serverCommand.oldProxy"), NamedTextColor.RED, 0);
      }

      for (RegisteredServer server : servers) {
         String name = server.getServerInfo().getName();
         lines.look(name).thenAccept(answer -> {
            Text text = ServerCommandAction.reason(name, "", answer);
            this.say(source, Messages.render(source, text), answer.state() == ServerLines.State.RAN ? NamedTextColor.GREEN : NamedTextColor.YELLOW, 1);
         });
      }

      return 1;
   }

   private int say(CommandSource source, String text, NamedTextColor color, int result) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(text, color)));
      return result;
   }
}
