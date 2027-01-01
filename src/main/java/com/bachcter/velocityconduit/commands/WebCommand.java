package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.util.Usefuls;
import com.bachcter.velocityconduit.web.WebActors;
import com.bachcter.velocityconduit.web.WebServer;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * The {@code /velocityconduit weditor} command is the lifecycle entry point for the visual editor:
 * an authorized actor starts it, receives a one-time link, and redeems it once. The command prints the link; it never
 * logs the token and never opens a browser itself. The old {@code web} root remains as a compatibility alias.
 */
public final class WebCommand {
   private final WebServer server;

   public WebCommand(WebServer server) {
      this.server = server;
   }

   public LiteralArgumentBuilder<CommandSource> build() {
      return this.build("weditor");
   }

   /** Legacy root retained so existing server scripts and operator muscle memory do not break. */
   public LiteralArgumentBuilder<CommandSource> buildLegacy() {
      return this.build("web");
   }

   private LiteralArgumentBuilder<CommandSource> build(String root) {
      return LiteralArgumentBuilder.<CommandSource>literal(root)
         .executes(context -> this.open(context.getSource()))
         .then(LiteralArgumentBuilder.<CommandSource>literal("start").executes(context -> this.open(context.getSource())))
         // M44c: straight to a definition, for a text the chat box cannot hold
         .then(LiteralArgumentBuilder.<CommandSource>literal("at").then(RequiredArgumentBuilder.<CommandSource, String>argument("kind", StringArgumentType.word())
            .suggests((context, builder) -> {
               builder.suggest("command");
               builder.suggest("trigger");
               return builder.buildFuture();
            })
            .then(RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word())
               .executes(context -> this.open(context.getSource(), this.server.config().mode(), place(StringArgumentType.getString(context, "kind"), StringArgumentType.getString(context, "name")))))))
         // Kept from 1.4.0, where it was the only way to the relay: the same as "mode relay".
         .then(LiteralArgumentBuilder.<CommandSource>literal("relay").executes(context -> this.relay(context.getSource())))
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("mode")
               .executes(context -> this.showMode(context.getSource()))
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("mode", StringArgumentType.word())
                     .suggests((context, builder) -> {
                        for (String mode : com.bachcter.velocityconduit.web.WebConfig.MODES) {
                           if (mode.startsWith(builder.getRemainingLowerCase())) {
                              builder.suggest(mode);
                           }
                        }
                        return builder.buildFuture();
                     })
                     .executes(context -> this.open(context.getSource(), StringArgumentType.getString(context, "mode")))
               )
         )
         .then(LiteralArgumentBuilder.<CommandSource>literal("stop").executes(context -> this.stop(context.getSource())))
         .then(LiteralArgumentBuilder.<CommandSource>literal("off").executes(context -> this.stop(context.getSource())))
         .then(LiteralArgumentBuilder.<CommandSource>literal("status").executes(context -> this.status(context.getSource())))
         .then(LiteralArgumentBuilder.<CommandSource>literal("check").executes(context -> this.check(context.getSource())))
         .then(LiteralArgumentBuilder.<CommandSource>literal("code").executes(context -> this.code(context.getSource())))
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("apply")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("code", StringArgumentType.word())
                     .executes(context -> this.apply(context.getSource(), StringArgumentType.getString(context, "code"), false))
                     .then(
                        LiteralArgumentBuilder.<CommandSource>literal("confirm")
                           .executes(context -> this.apply(context.getSource(), StringArgumentType.getString(context, "code"), true))
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("delete")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("code", StringArgumentType.word())
                     .executes(context -> this.confirmDelete(context.getSource(), StringArgumentType.getString(context, "code"), false))
                     .then(
                        LiteralArgumentBuilder.<CommandSource>literal("confirm")
                           .executes(context -> this.confirmDelete(context.getSource(), StringArgumentType.getString(context, "code"), true))
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("import")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("code", StringArgumentType.word())
                     .executes(context -> this.confirmImport(context.getSource(), StringArgumentType.getString(context, "code"), false))
                     .then(
                        LiteralArgumentBuilder.<CommandSource>literal("confirm")
                           .executes(context -> this.confirmImport(context.getSource(), StringArgumentType.getString(context, "code"), true))
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("restore")
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("code", StringArgumentType.word())
                     .executes(context -> this.confirmRestore(context.getSource(), StringArgumentType.getString(context, "code"), false))
                     .then(
                        LiteralArgumentBuilder.<CommandSource>literal("confirm")
                           .executes(context -> this.confirmRestore(context.getSource(), StringArgumentType.getString(context, "code"), true))
                     )
               )
         );
   }

   /** Permission, config and listener checks shared by {@code start} and {@code code}; true when the listener is running. */
   private boolean openListener(CommandSource source, EditorActor actor) {
      // Check permission before opening the listener; an unauthorized command must never expose the web endpoint.
      // Opening the listener needs edit rights (or the console, which holds every node): browsing alone does not open a port.
      if (!this.server.canOpenListener(actor)) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.noPermission", "permission", EditorPermission.EDIT),
            NamedTextColor.RED
         )));
         return false;
      }

      // The config is a hard allow/deny switch. When allowed, only this authorized command opens the listener.
      if (!this.server.config().enabled()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.disabled"),
            NamedTextColor.YELLOW
         )));
         return false;
      }

      // M26: Weditor may already be open through a relay alone; the local link still needs the listener.
      if (!this.server.listening()) {
         this.server.start();
      }

      if (!this.server.listening()) {
         // M15d.3: say which of the usual causes it is and which setting to change, instead of one generic line.
         var reason = this.server.lastStartFailure();
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            reason == null
               ? Messages.tr(source, "chat.web.startFailed")
               : Messages.tr(source, "chat.web.startFailedReason", "reason", Messages.render(source, reason)),
            NamedTextColor.YELLOW
         )));
         return false;
      }

      return true;
   }

   /** {@code /velocityconduit weditor} and {@code weditor start}: the way {@code editor.web.mode} says (relay by default). */
   private int open(CommandSource source) {
      return this.open(source, this.server.config().mode());
   }

   /** {@code /velocityconduit weditor mode <relay|local>}: that way, this time. */
   private int open(CommandSource source, String mode) {
      return this.open(source, mode, "");
   }

   /** What a link ends with so that the page opens there: the address the page itself has with that definition open. */
   private static String place(String kind, String name) {
      String where = "{\"kind\":\"" + (kind.toLowerCase(java.util.Locale.ROOT).startsWith("trigger") ? "triggers" : "commands") + "\",\"selected\":" + new com.google.gson.JsonPrimitive(name) + "}";
      return "&vc-workspace=" + java.net.URLEncoder.encode(where, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
   }

   private int open(CommandSource source, String mode, String place) {
      String chosen = mode == null ? "" : mode.trim().toLowerCase(java.util.Locale.ROOT);
      if (chosen.equals(com.bachcter.velocityconduit.web.WebConfig.MODE_RELAY)) {
         return this.relay(source, place);
      }
      if (chosen.equals(com.bachcter.velocityconduit.web.WebConfig.MODE_LOCAL)) {
         return this.start(source, place);
      }
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.modeUnknown", "mode", mode, "modes", String.join(", ", com.bachcter.velocityconduit.web.WebConfig.MODES)),
         NamedTextColor.YELLOW)));
      return 0;
   }

   /** {@code /velocityconduit weditor mode}: which way {@code weditor} opens, and how to pick the other one. */
   private int showMode(CommandSource source) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.mode", "mode", this.server.config().mode(), "modes", String.join(", ", com.bachcter.velocityconduit.web.WebConfig.MODES)),
         NamedTextColor.WHITE)));
      return 1;
   }

   /** The local listener (what {@code weditor start} always did before the relay existed). */
   private int start(CommandSource source, String place) {
      EditorActor actor = actor(source);
      if (!this.openListener(source, actor)) {
         return 0;
      }

      String url = this.server.startPairing(actor) + place;
      Component line = Usefuls.PREFIX
         .append(Component.text(Messages.tr(source, "chat.web.link") + " ", NamedTextColor.WHITE))
         .append(this.link(source, url));
      if (!(source instanceof ConsoleCommandSource)) {
         // M15d.5: players can copy the link as well as click it (a click may not open a browser on the right machine).
         line = line.append(Component.text(" ")).append(
            Component.text("[" + Messages.tr(source, "chat.web.copyLink") + "]", NamedTextColor.GREEN)
               .decoration(net.kyori.adventure.text.format.TextDecoration.UNDERLINED, true)
               .clickEvent(ClickEvent.copyToClipboard(url))
               .hoverEvent(HoverEvent.showText(Component.text(Messages.tr(source, "chat.web.copyLinkHover"), NamedTextColor.GRAY))));
      }
      source.sendMessage(line);
      this.cleartextNote(source);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.linkValidity", "duration", formatDuration(this.server.config().pairingTtlMillis())),
         NamedTextColor.GRAY
      )));
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.autoStop", "duration", formatDuration(this.server.config().idleTimeoutMillis())),
         NamedTextColor.GRAY
      )));
      return 1;
   }

   /**
    * M26: opens Weditor through the relay, with no port open on this machine, and gives a one-time link. The link holds
    * the channel's key in its #fragment, so it is as private as a local link: shown once, to whoever asked.
    */
   private int relay(CommandSource source) {
      return this.relay(source, "");
   }

   private int relay(CommandSource source, String place) {
      EditorActor actor = actor(source);
      if (!this.server.canOpenListener(actor)) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.noPermission", "permission", EditorPermission.EDIT), NamedTextColor.RED)));
         return 0;
      }
      if (!this.server.config().enabled()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.web.disabled"), NamedTextColor.YELLOW)));
         return 0;
      }
      if (!this.server.relayOpen() && !this.server.startRelay()) {
         var reason = this.server.lastStartFailure();
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            reason == null
               ? Messages.tr(source, "chat.web.relayFailed")
               : Messages.tr(source, "chat.web.relayFailedReason", "reason", Messages.render(source, reason)),
            NamedTextColor.YELLOW
         )));
         // Never fall back to opening a port on its own: say how to, and let the owner choose.
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.relayFailedHint", "command", source instanceof ConsoleCommandSource
               ? "velocityconduit weditor mode local" : "/velocityconduit weditor mode local"),
            NamedTextColor.GRAY)));
         return 0;
      }

      String url = this.server.startRelayPairing(actor);
      if (url == null) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.web.relayFailed"), NamedTextColor.YELLOW)));
         return 0;
      }
      url += place;
      Component line = Usefuls.PREFIX
         .append(Component.text(Messages.tr(source, "chat.web.link") + " ", NamedTextColor.WHITE))
         .append(this.link(source, url));
      if (!(source instanceof ConsoleCommandSource)) {
         line = line.append(Component.text(" ")).append(
            Component.text("[" + Messages.tr(source, "chat.web.copyLink") + "]", NamedTextColor.GREEN)
               .decoration(net.kyori.adventure.text.format.TextDecoration.UNDERLINED, true)
               .clickEvent(ClickEvent.copyToClipboard(url))
               .hoverEvent(HoverEvent.showText(Component.text(Messages.tr(source, "chat.web.copyLinkHover"), NamedTextColor.GRAY))));
      }
      source.sendMessage(line);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.relayNote", "relay", this.server.config().relayUrl()), NamedTextColor.GRAY)));
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.linkValidity", "duration", formatDuration(this.server.config().pairingTtlMillis())),
         NamedTextColor.GRAY
      )));
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.autoStop", "duration", formatDuration(this.server.config().idleTimeoutMillis())),
         NamedTextColor.GRAY
      )));
      return 1;
   }

   /**
    * M15d.6: a short single-use sign-in code for the case "console on the server, browser on another device". Only when
    * the operator turned {@code editor.web.short-code} on; only for someone who may open the listener. The code is the
    * secret and is shown once, to whoever asked; the address it is entered at is not secret.
    */
   private int code(CommandSource source) {
      EditorActor actor = actor(source);
      if (!this.server.canOpenListener(actor)) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.noPermission", "permission", EditorPermission.EDIT), NamedTextColor.RED)));
         return 0;
      }

      if (this.server.config().enabled() && !this.server.config().shortCode()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.web.codeOff"), NamedTextColor.YELLOW)));
         return 0;
      }

      if (!this.openListener(source, actor)) {
         return 0;
      }

      var issued = this.server.startShortPairing(actor);
      if (issued == null) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.web.codeOff"), NamedTextColor.YELLOW)));
         return 0;
      }

      Component line = Usefuls.PREFIX
         .append(Component.text(Messages.tr(source, "chat.web.code") + " ", NamedTextColor.WHITE))
         .append(Component.text(issued.display(), NamedTextColor.GOLD));
      if (!(source instanceof ConsoleCommandSource)) {
         line = line.append(Component.text(" ")).append(
            Component.text("[" + Messages.tr(source, "chat.web.copyCode") + "]", NamedTextColor.GREEN)
               .decoration(net.kyori.adventure.text.format.TextDecoration.UNDERLINED, true)
               .clickEvent(ClickEvent.copyToClipboard(issued.code()))
               .hoverEvent(HoverEvent.showText(Component.text(Messages.tr(source, "chat.web.copyCodeHover"), NamedTextColor.GRAY))));
      }
      source.sendMessage(line);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.codeOpen", "url", this.server.config().baseUrl()), NamedTextColor.GRAY)));
      this.cleartextNote(source);
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, "chat.web.codeValidity",
            "duration", formatDuration(Math.max(1000L, issued.expiresAt() - System.currentTimeMillis())),
            "attempts", com.bachcter.velocityconduit.web.WebSessions.SHORT_MAX_FAILURES),
         NamedTextColor.GRAY)));
      return 1;
   }

   /** Plain http to another machine: the link and the session travel unencrypted, so say so where the link is shown. */
   private void cleartextNote(CommandSource source) {
      if (this.server.config().cleartextRemote()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.web.cleartext"), NamedTextColor.YELLOW)));
      }
   }

   private int status(CommandSource source) {
      var config = this.server.config();
      Component message = Usefuls.PREFIX
         .append(Component.text(Messages.tr(source, "chat.web.status") + " ", NamedTextColor.WHITE))
         .append(Component.text(Messages.tr(source, this.server.running() ? "chat.web.running" : (config.enabled() ? "chat.web.notStarted" : "chat.web.statusDisabled")), this.server.running() ? NamedTextColor.GREEN : NamedTextColor.YELLOW))
         .append(Component.text("  bind=" + config.bind() + ":" + config.port(), NamedTextColor.GRAY))
         // M26: Weditor may be open through the listener, a relay channel, or both
         .append(Component.text("  listener=" + (this.server.listening() ? "on" : "off"), NamedTextColor.GRAY))
         .append(Component.text("  relay=" + (this.server.relayOpen() ? config.relayUrl() : "off"), NamedTextColor.GRAY))
         .append(Component.text("  mode=" + config.mode(), NamedTextColor.GRAY))
         // M35a: the listener's address only while it listens; through the relay nothing answers there
         .append(Component.text(this.server.listening() ? "  url=" + config.baseUrl() : "", NamedTextColor.GRAY))
         .append(Component.text("  sessions=" + this.server.sessionCount(), NamedTextColor.GRAY))
         .append(Component.text(
            "  idleRemaining=" + (this.server.idleMillisRemaining() < 0 ? "n/a" : formatDuration(this.server.idleMillisRemaining())),
            NamedTextColor.GRAY
         ));
      source.sendMessage(message);
      Component hint = Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.web.checkHint", "command", checkCommand(source)), NamedTextColor.GRAY));
      if (!(source instanceof ConsoleCommandSource)) {
         hint = hint.append(Component.text(" ")).append(
            Component.text("[" + Messages.tr(source, "chat.web.checkButton") + "]", NamedTextColor.GREEN)
               .decoration(net.kyori.adventure.text.format.TextDecoration.UNDERLINED, true)
               .clickEvent(ClickEvent.runCommand("/velocityconduit weditor check"))
               .hoverEvent(HoverEvent.showText(Component.text(Messages.tr(source, "chat.web.checkHover"), NamedTextColor.GRAY))));
      }
      source.sendMessage(hint);
      return 1;
   }

   private static String checkCommand(CommandSource source) {
      return source instanceof ConsoleCommandSource ? "velocityconduit weditor check" : "/velocityconduit weditor check";
   }

   /**
    * M15d.4: a read-only checklist of the connection settings with one request to the listener's own health route. Only
    * for an actor who may open the listener, and it never prints a token.
    */
   private int check(CommandSource source) {
      EditorActor actor = actor(source);
      if (!this.server.canOpenListener(actor)) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.noPermission", "permission", EditorPermission.EDIT),
            NamedTextColor.RED
         )));
         return 0;
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.web.checkTitle"), NamedTextColor.GOLD)));
      for (WebServer.Check row : this.server.diagnose()) {
         NamedTextColor color = switch (row.level()) {
            case OK -> NamedTextColor.GREEN;
            case INFO -> NamedTextColor.GRAY;
            case WARN -> NamedTextColor.YELLOW;
            case FAIL -> NamedTextColor.RED;
         };
         source.sendMessage(Component.text(" " + row.level().name() + "  " + Messages.render(source, row.text()), color));
      }
      return 1;
   }

   private int stop(CommandSource source) {
      boolean wasRunning = this.server.running();
      this.server.stop();
      source.sendMessage(Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, wasRunning ? "chat.web.stopped" : "chat.web.wasNotRunning"),
         wasRunning ? NamedTextColor.GREEN : NamedTextColor.YELLOW
      )));
      return 1;
   }

   /**
    * M10d: consumes a one-time apply code and runs the shared save path (backup, atomic write, reload, rollback). The
    * only way a browser edit reaches disk. A draft containing privileged console/backend actions needs the {@code confirm} form first.
    */
   private int apply(CommandSource source, String code, boolean confirmed) {
      EditorActor actor = actor(source);
      var result = this.server.apply(actor, code, confirmed);
      if (result.applied()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.applied", "target", result.target()),
            NamedTextColor.GREEN
         )));
         return 1;
      }

      if (result.needsConfirmation()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.applyConfirm", "reason", Messages.render(source, result.text()), "command", "/velocityconduit weditor apply " + code + " confirm"),
            NamedTextColor.YELLOW
         )));
         return 0;
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, result.text()), NamedTextColor.RED)));
      return 0;
   }

   private int confirmDelete(CommandSource source, String code, boolean confirmed) {
      if (!(source instanceof ConsoleCommandSource)) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.deleteConsoleOnly"),
            NamedTextColor.RED
         )));
         return 0;
      }
      if (!confirmed) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.deleteReview", "command", "velocityconduit weditor delete " + code + " confirm"),
            NamedTextColor.YELLOW
         )));
         return 0;
      }

      WebServer.FileDeleteResult result = this.server.confirmFileDelete(actor(source), code);
      if (result.deleted()) {
         String message = Messages.tr(source, "chat.web.deleted", "path", result.path());
         if (result.backup() != null) message += " " + Messages.tr(source, "chat.editor.backup", "backup", result.backup());
         source.sendMessage(Usefuls.PREFIX.append(Component.text(message, NamedTextColor.GREEN)));
         return 1;
      }
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, result.text()), NamedTextColor.RED)));
      return 0;
   }

   /**
    * M12c: consumes a one-time restore code minted by the Weditor backup browser and restores the selected snapshot
    * through the shared BackupService (validation, recovery backup, atomic write, reload, rollback). The console or
    * the admin who started the restore must run the {@code confirm} form; the browser never applies a restore itself.
    */
   private int confirmRestore(CommandSource source, String code, boolean confirmed) {
      if (!confirmed) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.restoreReview", "command", "velocityconduit weditor restore " + code + " confirm"),
            NamedTextColor.YELLOW
         )));
         return 0;
      }

      WebServer.BackupRestoreResult result = this.server.confirmBackupRestore(actor(source), code);
      if (result.restored()) {
         String message = Messages.tr(source, "chat.web.restored", "path", result.targetPath());
         if (result.recoveryBackup() != null) message += " " + Messages.tr(source, "chat.web.recoveryBackup", "backup", result.recoveryBackup());
         source.sendMessage(Usefuls.PREFIX.append(Component.text(message, NamedTextColor.GREEN)));
         return 1;
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, result.text()), NamedTextColor.RED)));
      return 0;
   }

   /**
    * M15b: confirms an import plan that contains console or backend actions. Weditor never applies those itself: it shows a
    * one-time code, and running the {@code confirm} form here is the explicit second step.
    */
   private int confirmImport(CommandSource source, String code, boolean confirmed) {
      if (!confirmed) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(
            Messages.tr(source, "chat.web.importReview", "command", "velocityconduit weditor import " + code + " confirm"),
            NamedTextColor.YELLOW
         )));
         return 0;
      }

      WebServer.ImportConfirmResult result = this.server.confirmImport(actor(source), code);
      if (result.applied()) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, result.text()), NamedTextColor.GREEN)));
         for (String file : result.created()) {
            source.sendMessage(Component.text(" + " + file, NamedTextColor.GRAY));
         }
         for (String file : result.replaced()) {
            source.sendMessage(Component.text(" ~ " + file, NamedTextColor.GRAY));
         }
         return 1;
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(source, result.text()), NamedTextColor.RED)));
      return 0;
   }

   private static String formatDuration(long millis) {
      long seconds = Math.max(0L, (millis + 999L) / 1000L);
      long minutes = seconds / 60L;
      long remainder = seconds % 60L;
      return minutes > 0 ? minutes + "m " + remainder + "s" : remainder + "s";
   }

   private Component link(CommandSource source, String url) {
      if (source instanceof ConsoleCommandSource) {
         return Component.text(url, NamedTextColor.AQUA);
      }

      return Component.text(url, NamedTextColor.AQUA)
         .clickEvent(ClickEvent.openUrl(url))
         .hoverEvent(HoverEvent.showText(Component.text(Messages.tr(source, "chat.web.linkHover"), NamedTextColor.GRAY)));
   }

   private static EditorActor actor(CommandSource source) {
      UUID id = source instanceof Player player ? player.getUniqueId() : WebActors.CONSOLE_ID;
      return new EditorActor() {
         @Override
         public UUID id() {
            return id;
         }

         @Override
         public boolean hasPermission(String node) {
            return source.hasPermission(node);
         }
      };
   }
}
