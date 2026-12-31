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
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.util.Suggest;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * {@code /velocityconduit state reset|forget}: lets an admin clear the counters of a trigger or a command, or make a player count as new,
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
      RESET_USAGE, "/velocityconduit state reset <player|uuid> [trigger|/command]",
      FORGET_USAGE, "/velocityconduit state forget <player|uuid>"
   );

   private final ProxyServer proxy;
   private final StateStore store;
   private final Supplier<List<Trigger>> triggers;
   private final Supplier<List<BaseCommand>> commands;

   public StateCommand(ProxyServer proxy, StateStore store, Supplier<List<Trigger>> triggers) {
      this(proxy, store, triggers, List::of);
   }

   /** @param commands the loaded commands; those with {@code once} or {@code max_times} have a counter as well (M43c) */
   public StateCommand(ProxyServer proxy, StateStore store, Supplier<List<Trigger>> triggers, Supplier<List<BaseCommand>> commands) {
      this.commands = commands;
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
                     .suggests((context, builder) -> Suggest.players(builder, this.proxy))
                     .executes(context -> this.reset(context.getSource(), StringArgumentType.getString(context, "player"), null))
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("trigger", StringArgumentType.greedyString())
                           .suggests((context, builder) -> Suggest.names(builder,
                              java.util.stream.Stream.concat(this.triggers.get().stream().map(Trigger::name), this.counted().stream().map(command -> "/" + command.path()))))
                           .executes(
                              context -> this.reset(context.getSource(), StringArgumentType.getString(context, "player"), StringArgumentType.getString(context, "trigger"))
                           )
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("forget")
               .executes(context -> this.usage(context.getSource(), FORGET_USAGE))
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("player", StringArgumentType.word())
                     .suggests((context, builder) -> Suggest.players(builder, this.proxy))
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

   /** The commands and subcommands that count how often a player has used them, or one of the ways to type them. */
   private List<BaseCommand> counted() {
      return this.commands.get().stream().flatMap(StateCommand::withThoseBelow)
         .filter(command -> command.rules().maxTimes() > 0 || command.usages().stream().anyMatch(way -> way.rules().maxTimes() > 0)).toList();
   }

   private static java.util.stream.Stream<BaseCommand> withThoseBelow(BaseCommand command) {
      return java.util.stream.Stream.concat(java.util.stream.Stream.of(command), command.children().stream().flatMap(StateCommand::withThoseBelow));
   }

   /** What the counters of "/island home" are kept under: the command's own and those of the ways to type it. */
   private Set<String> keys(String path) {
      Set<String> keys = new LinkedHashSet<>();
      this.commands.get().stream().flatMap(StateCommand::withThoseBelow).filter(command -> command.path().equalsIgnoreCase(path)).forEach(command -> {
         keys.add(command.stateKey());
         command.usages().forEach(way -> keys.add(way.stateKey()));
      });
      if (keys.isEmpty()) {
         keys.add(BaseCommand.stateKey(path)); // one that is not there any more
      }

      return keys;
   }

   private int reset(CommandSource source, String player, String typed) {
      String trigger = typed == null ? null : typed.trim().replaceAll("\\s+", " ");
      boolean command = trigger != null && trigger.length() > 1 && trigger.startsWith("/");
      if (trigger != null && !command && trigger.contains(" ")) {
         return this.rejected(source, Messages.tr(source, "chat.state.tooMany"), RESET_USAGE);
      }

      Target target = this.resolve(source, player);
      if (target == null) {
         return 1;
      }

      boolean changed = false;
      if (command) {
         for (String key : this.keys(trigger.substring(1))) {
            changed |= this.store.resetTriggers(target.id(), key);
         }
      } else {
         changed = this.store.resetTriggers(target.id(), trigger == null ? null : trigger.toLowerCase(Locale.ROOT));
      }

      if (!changed && !this.store.available()) {
         return this.unavailable(source);
      }

      String what = trigger == null ? Messages.tr(source, "chat.state.anyTrigger")
         : command ? Messages.tr(source, "chat.state.oneCommand", "command", trigger) : Messages.tr(source, "chat.state.oneTrigger", "trigger", trigger.toLowerCase(Locale.ROOT));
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
