package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.MotdAction;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.proxy.ProxyPingEvent;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerPing;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** M43e: the server list, coming in, the chat and the messages of plugins. Every Velocity since 3.3.0 has these events. */
@SuppressWarnings("deprecation") // order(): the newer priority() is unknown to Velocity 3.3.0
public final class ComingInListener {
   private final TriggerManager manager;

   public ComingInListener(TriggerManager manager) {
      this.manager = manager;
   }

   /** Late, over a plugin that writes the list for every day (MiniMOTD), and before one that closes the network (Maintenance is last). */
   @Subscribe(order = PostOrder.LATE)
   public void onPing(ProxyPingEvent event) {
      ServerPing own = event.getPing();
      MotdAction.Answer answer = this.manager.serverList(
         event.getConnection().getVirtualHost().map(InetSocketAddress::getHostString).orElse(""), own.getPlayers().map(ServerPing.Players::getOnline).orElse(0));
      if (answer != null) {
         event.setPing(answer.over(own));
      }
   }

   /** Late, so that whoever is banned has been turned away by then. */
   @Subscribe(order = PostOrder.LATE)
   public void onLogin(LoginEvent event) {
      if (event.getResult().isAllowed()) {
         this.manager.login(event.getPlayer());
      }
   }

   /** Late, so that a trigger has the last word over the plugin that spreads players. It holds up nobody but this player. */
   @Subscribe(order = PostOrder.LATE)
   public EventTask onFirstServer(PlayerChooseInitialServerEvent event) {
      CompletableFuture<Optional<RegisteredServer>> server = this.manager.firstServer(event.getPlayer());
      return server == null ? null : EventTask.resumeWhenComplete(server.handle((chosen, error) -> {
         if (error == null) {
            chosen.ifPresent(event::setInitialServer);
         }
         return null;
      }));
   }

   /** Last, and only what everybody will read: a message that a chat plugin has stopped was never said. */
   @Subscribe(order = PostOrder.LAST)
   public void onChat(PlayerChatEvent event) {
      if (event.getResult().isAllowed()) {
         this.manager.chat(event.getPlayer(), event.getResult().getMessage().orElse(event.getMessage()));
      }
   }

   /** Only from a server: a player's game can send anything it likes on any channel. */
   @Subscribe
   public void onPluginMessage(PluginMessageEvent event) {
      if (event.getSource() instanceof ServerConnection server) {
         this.manager.pluginMessage(server.getPlayer(), event.getIdentifier().getId(), event.getData());
      }
   }
}
