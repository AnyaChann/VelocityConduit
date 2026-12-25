package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * {@code /velocityconduit state reset|forget}: lets an admin clear trigger counters, or make a player count as new,
 * without editing the plugin's own files by hand (which a running proxy would overwrite anyway).
 *
 * <p>The player can be given as a UUID, as the name of an online player, or as the last known name of a player the
 * triggers have seen before, so it also works from the console and for players who have already left.
 */
public final class StateCommand {
   // Usage lines are message keys; the command syntax is filled in as {command} so a translation cannot change it.
   private static final String RESET_USAGE = "chat.state.usage.reset";
   private static final String FORGET_USAGE = "chat.state.usage.forget";
   private static final java.util.Map<String, String> USAGE_SYNTAX = java.util.Map.of(
      RESET_USAGE, "/velocityconduit state reset <player|uuid> [trigger]",
      FORGET_USAGE, "/velocityconduit state forget <player|uuid>"
   );

   private final ProxyServer proxy;
   private final StateStore store;
   private final Supplier<List<Trigger>> triggers;

   public StateCommand(ProxyServer proxy, StateStore store, Supplier<List<Trigger>> triggers) {
      this.proxy = proxy;
      this.store = store;
      this.triggers = triggers;
   }

   /** The 'state' literal with its sub commands, to be attached under /velocityconduit. */
   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("state")
         .executes(context -> this.usage(context.getSource(), RESET_USAGE, FORGET_USAGE))
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("reset")
               .executes(context -> this.usage(context.getSource(), RESET_USAGE))
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("player", StringArgumentType.word())
                     .suggests((context, builder) -> {
                        this.proxy.getAllPlayers().forEach(player -> builder.suggest(player.getUsername()));
                        return builder.buildFuture();
                     })
                     .executes(context -> this.reset(context.getSource(), StringArgumentType.getString(context, "player"), null))
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("trigger", StringArgumentType.word())
                           .suggests((context, builder) -> {
                              this.triggers.get().forEach(trigger -> builder.suggest(trigger.name()));
                              return builder.buildFuture();
                           })
                           .executes(
                              context -> this.reset(context.getSource(), StringArgumentType.getString(context, "player"), StringArgumentType.getString(context, "trigger"))
                           )
                           .then(this.extra("extra", RESET_USAGE))
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("forget")
               .executes(context -> this.usage(context.getSource(), FORGET_USAGE))
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("player", StringArgumentType.word())
                     .suggests((context, builder) -> {
                        this.proxy.getAllPlayers().forEach(player -> builder.suggest(player.getUsername()));
                        return builder.buildFuture();
                     })
                     .executes(context -> this.forget(context.getSource(), StringArgumentType.getString(context, "player")))
                     .then(this.extra("extra", FORGET_USAGE))
               )
         );
   }

   /** A catch-all for arguments past the end of a command, so the sender gets the usage instead of Velocity's generic error. */
   private RequiredArgumentBuilder<CommandSource, String> extra(String name, String... lines) {
      return RequiredArgumentBuilder.<CommandSource, String>argument(name, StringArgumentType.greedyString())
         .executes(context -> this.rejected(context.getSource(), Messages.tr(context.getSource(), "chat.state.tooMany"), lines));
   }

   /** Like {@link #usage}, but says first what was wrong with the input. */
   private int rejected(CommandSource source, String problem, String... lines) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(problem, NamedTextColor.RED)));
      return this.usage(source, lines);
   }
   /** Tells the sender how to use the command; used when the arguments are incomplete. */
   private int usage(CommandSource source, String... lines) {
      Component message = Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.state.usage.title"), NamedTextColor.YELLOW));
      for (String line : lines) {
         message = message.append(Component.newline()).append(Component.text(Messages.tr(source, line, "command", USAGE_SYNTAX.getOrDefault(line, "")), NamedTextColor.GRAY));
      }

      source.sendMessage(message);
      return 1;
   }

   private record Target(UUID id, String label) {
   }

   /** A UUID, an online player's name, or the last known name of a stored player. Null (after telling the sender) if none. */
   private Target resolve(CommandSource source, String text) {
      try {
         UUID id = UUID.fromString(text);
         Optional<Player> online = this.proxy.getPlayer(id);
         return new Target(id, online.map(Player::getUsername).orElse(text));
      } catch (IllegalArgumentException notAUuid) {
         // a name, handled below
      }

      Optional<Player> online = this.proxy.getPlayer(text);
      if (online.isPresent()) {
         return new Target(online.get().getUniqueId(), online.get().getUsername());
      }

      List<UUID> known = this.store.findByName(text);
      if (known.isEmpty() && !this.store.available()) {
         this.unavailable(source);
         return null;
      }

      if (known.isEmpty()) {
         source.sendMessage(
            Usefuls.PREFIX.append(
               Component.text(Messages.tr(source, "chat.state.unknownPlayer", "name", text), NamedTextColor.RED)
            )
         );
         return null;
      }

      if (known.size() > 1) {
         source.sendMessage(
            Usefuls.PREFIX.append(
               Component.text(Messages.tr(source, "chat.state.ambiguous", "count", known.size(), "name", text, "id", known.get(0)), NamedTextColor.YELLOW)
            )
         );
      }

      return new Target(known.get(0), text);
   }

   /** The stored players cannot be read: neither "unknown" nor "nothing to reset" would be true. */
   private int unavailable(CommandSource source) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.state.unavailable"), NamedTextColor.RED)));
      return 1;
   }

   private int reset(CommandSource source, String player, String trigger) {
      Target target = this.resolve(source, player);
      if (target == null) {
         return 1;
      }

      String key = trigger == null ? null : trigger.toLowerCase(Locale.ROOT);
      boolean changed = this.store.resetTriggers(target.id(), key);
      if (!changed && !this.store.available()) {
         return this.unavailable(source);
      }

      String what = key == null ? Messages.tr(source, "chat.state.anyTrigger") : Messages.tr(source, "chat.state.oneTrigger", "trigger", key);
      source.sendMessage(
         Usefuls.PREFIX.append(
            Component.text(
               changed ? Messages.tr(source, "chat.state.reset", "what", what, "player", target.label()) : Messages.tr(source, "chat.state.nothingToReset", "what", what, "player", target.label()),
               changed ? NamedTextColor.WHITE : NamedTextColor.YELLOW
            )
         )
      );
      return 1;
   }

   private int forget(CommandSource source, String player) {
      Target target = this.resolve(source, player);
      if (target == null) {
         return 1;
      }

      boolean removed = this.store.forget(target.id());
      if (!removed && !this.store.available()) {
         return this.unavailable(source);
      }

      source.sendMessage(
         Usefuls.PREFIX.append(
            Component.text(
               removed
                  ? Messages.tr(source, this.proxy.getPlayer(target.id()).isPresent() ? "chat.state.forgotOnline" : "chat.state.forgot", "player", target.label())
                  : Messages.tr(source, "chat.state.notStored", "player", target.label()),
               removed ? NamedTextColor.WHITE : NamedTextColor.YELLOW
            )
         )
      );
      return 1;
   }
}
