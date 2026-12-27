package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.animation.Animations;
import java.util.Locale;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.PlayerResourcePackStatusEvent;
import com.velocitypowered.api.event.player.PlayerSettingsChangedEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;

/**
 * The only place that touches Velocity events; it just forwards to {@link TriggerManager}, which holds the logic.
 * No event delays the player: ServerPostConnectEvent fires after the connection, and the work is light. Only a player
 * whose server is gone waits, while the proxy asks which server they can go to.
 */
public final class TriggerListener {
   private final TriggerManager manager;

   public TriggerListener(TriggerManager manager) {
      this.manager = manager;
   }

   /** Velocity tells the player's game about the new server when everybody has heard this. */
   @Subscribe
   public void onServerConnected(ServerConnectedEvent event) {
      Animations.all().goes(event.getPlayer());
   }

   @Subscribe
   public void onServerPostConnect(ServerPostConnectEvent event) {
      // previous server == null means the player just joined the proxy; otherwise they switched servers
      RegisteredServer previous = event.getPreviousServer();
      Animations.all().arrived(event.getPlayer());
      this.manager.connected(event.getPlayer(), previous == null ? null : previous.getServerInfo().getName());
   }

   /**
    * M17F: a player's command. Triggers decide synchronously; the command is stopped only when a trigger asked for it
    * and Velocity can stop it without disconnecting the player: a command with signed arguments (/msg, /me …) cannot be
    * denied on 1.19.1+ clients, so it runs and the console says why, once per trigger. The plugin's own command is never
    * stopped, so a trigger cannot lock the administrators out.
    */
   @Subscribe
   public void onCommand(CommandExecuteEvent event) {
      if (!(event.getCommandSource() instanceof Player player) || !event.getResult().isAllowed()) {
         return;
      }

      String line = event.getCommand() == null ? "" : event.getCommand().trim();
      List<String> cancelling = this.manager.command(player, line);
      if (cancelling.isEmpty()) {
         return;
      }

      String name = (line.contains(" ") ? line.substring(0, line.indexOf(' ')) : line).replaceFirst("^/+", "").toLowerCase(Locale.ROOT);
      if (name.equals("velocityconduit") || name.equals("vc")) {
         this.manager.commandNotStopped(cancelling, name, "log.trigger.commandNotStoppedOwn");
         return;
      }

      String signed;
      try {
         // By name, never by enum constant (see onDisconnect); missing on Velocity builds without InvocationInfo.
         signed = event.getInvocationInfo().signedState().name();
      } catch (LinkageError | RuntimeException unknown) {
         signed = "UNKNOWN";
      }

      if (signed.equals("UNSIGNED") || signed.equals("SIGNED_WITHOUT_ARGS") || signed.equals("UNSUPPORTED")) {
         event.setResult(CommandExecuteEvent.CommandResult.denied());
      } else {
         this.manager.commandNotStopped(cancelling, name, signed.equals("SIGNED_WITH_ARGS") ? "log.trigger.commandNotStoppedSigned" : "log.trigger.commandNotStoppedUnknown");
      }
   }

   /**
    * M17i: a player is about to move to another server. Triggers decide synchronously; a trigger with cancel: true stops
    * the move (the player stays where they are). The first connection of a visit is never stopped.
    */
   @Subscribe
   public void onServerPreConnect(ServerPreConnectEvent event) {
      if (event.getResult() == null || !event.getResult().isAllowed() || event.getPreviousServer() == null) {
         return;
      }

      String target = event.getResult().getServer().map(server -> server.getServerInfo().getName())
         .orElse(event.getOriginalServer() == null ? null : event.getOriginalServer().getServerInfo().getName());
      List<String> cancelling = this.manager.serverConnecting(event.getPlayer(), target, event.getPreviousServer().getServerInfo().getName());
      if (!cancelling.isEmpty()) {
         event.setResult(ServerPreConnectEvent.ServerResult.denied());
      }
   }

   /**
    * M17F: a backend server kicked or refused the player. A {@code kicked} trigger only observes it. M40e: when the server
    * has stopped, a {@code server_stopped} trigger may say where the player goes; the event waits for that answer, which
    * holds up nobody but this player.
    */
   @Subscribe
   public EventTask onKicked(KickedFromServerEvent event) {
      String reason;
      try {
         reason = event.getServerKickReason()
            .map(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()::serialize).orElse("");
      } catch (LinkageError | RuntimeException unreadable) {
         reason = "";
      }

      String from = event.getServer().getServerInfo().getName();
      this.manager.kicked(event.getPlayer(), from, reason);

      boolean wasOn = !event.kickedDuringServerConnect()
         && event.getPlayer().getCurrentServer().map(on -> on.getServerInfo().getName().equalsIgnoreCase(from)).orElse(false);
      CompletableFuture<Optional<RegisteredServer>> next = this.manager.serverLost(event.getPlayer(), event.getServer(), saysItCloses(event, reason), wasOn);
      return next == null ? null : EventTask.resumeWhenComplete(next.handle((server, error) -> {
         // without a word of Velocity's: the trigger's own actions say what there is to say
         if (error == null && server.isPresent()) {
            event.setResult(KickedFromServerEvent.RedirectPlayer.create(server.get(), Component.empty()));
         }
         return null;
      }));
   }

   /** Whether a server says goodbye with the words Minecraft, Spigot and Paper have for a shutdown. A server may have its own; then it is asked. */
   private static boolean saysItCloses(KickedFromServerEvent event, String reason) {
      return event.getServerKickReason().filter(said -> said instanceof TranslatableComponent words && words.key().equals("multiplayer.disconnect.server_shutdown")).isPresent()
         || reason.equals("Server closed") || reason.equals("Server is restarting");
   }

   /** M17F.3: the client sent its settings; only a new language runs locale_change triggers. */
   @Subscribe
   public void onSettings(PlayerSettingsChangedEvent event) {
      java.util.Locale locale;
      try {
         locale = event.getPlayerSettings() == null ? null : event.getPlayerSettings().getLocale();
      } catch (LinkageError | RuntimeException unreadable) {
         return;
      }

      this.manager.localeChanged(event.getPlayer(), locale);
   }

   /** M17F.2: a player's final answer to a resource pack; accepting and downloading are steps on the way and run nothing. */
   @Subscribe
   public void onResourcePack(PlayerResourcePackStatusEvent event) {
      String status = packStatus(event.getStatus() == null ? "" : event.getStatus().name());
      if (status != null) {
         this.manager.resourcePack(event.getPlayer(), status);
      }
   }

   /** The answer as a trigger reads it, from Velocity's status name; null for an intermediate step. */
   public static String packStatus(String velocityStatus) {
      return switch (velocityStatus) {
         case "SUCCESSFUL" -> "loaded";
         case "DECLINED" -> "declined";
         case "FAILED_DOWNLOAD", "INVALID_URL", "FAILED_RELOAD" -> "failed";
         case "DISCARDED" -> "discarded";
         default -> null;
      };
   }

   @Subscribe
   public void onDisconnect(DisconnectEvent event) {
      // Compared by name on purpose: never reference an enum constant of the Velocity API directly (see work.md,
      // the ClickEvent.Action.OPEN_URL crash on 4.2.1). Only count players who actually got in.
      if ("SUCCESSFUL_LOGIN".equals(event.getLoginStatus().name())) {
         this.manager.disconnected(event.getPlayer());
      }
   }
}
