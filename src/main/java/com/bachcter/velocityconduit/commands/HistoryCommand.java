package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.util.Usefuls;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M20: {@code /velocityconduit history [trigger <name> | player <name> | clear]}. Shows the newest decisions of the
 * trigger runtime ({@link RunHistory}): which triggers ran, which were skipped and why, which actions failed and which
 * chains stopped, newest first, in the reader's language.
 */
public final class HistoryCommand {
   /** How many entries one answer shows. */
   public static final int PAGE = 15;

   private static final String ROOT = "/velocityconduit history";
   private static final String[] USAGE = {"chat.history.usage.all", "chat.history.usage.trigger", "chat.history.usage.player", "chat.history.usage.clear"};
   private static final Map<String, String> USAGE_SYNTAX = Map.of(
      "chat.history.usage.all", ROOT,
      "chat.history.usage.trigger", ROOT + " trigger <name>",
      "chat.history.usage.player", ROOT + " player <name|uuid>",
      "chat.history.usage.clear", ROOT + " clear"
   );
   private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
   private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");

   private final ProxyServer proxy;
   private final StateStore store;
   private final RunHistory history;
   private final Supplier<List<Trigger>> triggers;
   private final LongSupplier clock;
   private final ZoneId zone;

   public HistoryCommand(ProxyServer proxy, StateStore store, RunHistory history, Supplier<List<Trigger>> triggers) {
      this(proxy, store, history, triggers, System::currentTimeMillis, ZoneId.systemDefault());
   }

   /** @param clock and {@code zone} decide how times are written ("today" shows only the time of day) */
   public HistoryCommand(ProxyServer proxy, StateStore store, RunHistory history, Supplier<List<Trigger>> triggers, LongSupplier clock, ZoneId zone) {
      this.proxy = proxy;
      this.store = store;
      this.history = history;
      this.triggers = triggers;
      this.clock = clock;
      this.zone = zone;
   }

   /** The 'history' literal with its sub commands, to be attached under /velocityconduit. */
   public LiteralArgumentBuilder<CommandSource> build() {
      return LiteralArgumentBuilder.<CommandSource>literal("history")
         .executes(context -> this.show(context.getSource(), null, null))
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("trigger")
               .executes(context -> this.usage(context.getSource()))
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word())
                     .suggests((context, builder) -> {
                        this.triggers.get().forEach(trigger -> builder.suggest(trigger.name()));
                        return builder.buildFuture();
                     })
                     .executes(context -> this.show(context.getSource(), StringArgumentType.getString(context, "name"), null))
                     .then(this.extra())
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("player")
               .executes(context -> this.usage(context.getSource()))
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("name", StringArgumentType.word())
                     .suggests((context, builder) -> {
                        this.proxy.getAllPlayers().forEach(player -> builder.suggest(player.getUsername()));
                        return builder.buildFuture();
                     })
                     .executes(context -> this.show(context.getSource(), null, StringArgumentType.getString(context, "name")))
                     .then(this.extra())
               )
         )
         .then(LiteralArgumentBuilder.<CommandSource>literal("clear").executes(context -> this.clear(context.getSource())).then(this.extra()));
   }

   /** A catch-all for arguments past the end, so the sender gets the usage instead of Velocity's generic error. */
   private RequiredArgumentBuilder<CommandSource, String> extra() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("extra", StringArgumentType.greedyString())
         .executes(context -> {
            context.getSource().sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(context.getSource(), "chat.history.tooMany"), NamedTextColor.RED)));
            return this.usage(context.getSource());
         });
   }

   private int usage(CommandSource source) {
      Component message = Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.history.usage.title"), NamedTextColor.YELLOW));
      for (String line : USAGE) {
         message = message.append(Component.newline()).append(Component.text(Messages.tr(source, line, "command", USAGE_SYNTAX.get(line)), NamedTextColor.GRAY));
      }

      source.sendMessage(message);
      return 1;
   }

   /** Empties the history. */
   public int clear(CommandSource source) {
      int count = this.history.clear();
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.history.cleared", "count", count), NamedTextColor.GREEN)));
      return 1;
   }

   /**
    * Shows the newest entries: of every trigger, or of one trigger ({@code triggerName}), or of one player
    * ({@code playerName}: an online name, a UUID, or a name the triggers have seen before).
    *
    * @return 1, or 0 when the player is unknown
    */
   public int show(CommandSource source, String triggerName, String playerName) {
      Predicate<RunHistory.Entry> filter = RunHistory.all();
      String titleKey = "chat.history.title";
      String emptyKey = "chat.history.empty";
      Object[] subject = new Object[0];
      if (triggerName != null) {
         filter = RunHistory.forTrigger(triggerName);
         titleKey = "chat.history.titleTrigger";
         emptyKey = "chat.history.emptyTrigger";
         subject = new Object[] {"trigger", triggerName};
      } else if (playerName != null) {
         Predicate<RunHistory.Entry> who = this.playerFilter(playerName);
         if (who == null) {
            source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.history.unknownPlayer", "name", playerName), NamedTextColor.RED)));
            return 0;
         }

         filter = who;
         titleKey = "chat.history.titlePlayer";
         emptyKey = "chat.history.emptyPlayer";
         subject = new Object[] {"player", playerName};
      }

      String since = this.when(this.history.since());
      List<RunHistory.Entry> shown = this.history.newest(filter, PAGE);
      int total = this.history.count(filter);
      if (shown.isEmpty()) {
         Component message = Usefuls.PREFIX.append(Component.text(Messages.tr(source, emptyKey, with(subject, "since", since)), NamedTextColor.GRAY));
         if (triggerName != null) {
            message = message.append(Component.newline()).append(this.whyNothing(source, triggerName));
         }

         source.sendMessage(message);
         return 1;
      }

      Component message = Usefuls.PREFIX.append(Component.text(
         Messages.tr(source, titleKey, with(subject, "shown", shown.size(), "total", total, "since", since)), NamedTextColor.WHITE));
      for (RunHistory.Entry entry : shown) {
         message = message.append(Component.newline()).append(this.line(source, entry));
      }

      if (total > shown.size() && triggerName == null && playerName == null) {
         message = message.append(Component.newline())
            .append(Component.text(Messages.tr(source, "chat.history.more", "count", total - shown.size(),
               "command", ROOT + " trigger <name> | player <name>"), NamedTextColor.DARK_GRAY));
      }

      source.sendMessage(message);
      return 1;
   }

   /** Why a trigger may have no entries: it is not loaded, or its events have not happened yet. */
   private Component whyNothing(CommandSource source, String name) {
      Optional<Trigger> loaded = this.triggers.get().stream().filter(trigger -> trigger.name().equalsIgnoreCase(name)).findFirst();
      if (loaded.isEmpty()) {
         return Component.text(Messages.tr(source, "chat.history.notLoaded", "trigger", name), NamedTextColor.YELLOW);
      }

      String events = loaded.get().on().stream().map(type -> type.id).sorted().collect(Collectors.joining(", "));
      return Component.text(Messages.tr(source, "chat.history.listens", "trigger", loaded.get().name(), "events", events), NamedTextColor.GRAY);
   }

   /** One entry: time, outcome, trigger, player, event, reason, and ×N for merged entries. */
   private Component line(CommandSource source, RunHistory.Entry entry) {
      Component hover = Component.text(Messages.tr(source, "chat.history.hoverFirst", "time", this.full(entry.first())), NamedTextColor.GRAY)
         .append(Component.newline())
         .append(Component.text(Messages.tr(source, "chat.history.hoverLast", "time", this.full(entry.last())), NamedTextColor.GRAY));
      Component line = Component.text(this.when(entry.last()), NamedTextColor.DARK_GRAY).hoverEvent(HoverEvent.showText(hover))
         .append(Component.text(" "))
         .append(Component.text(Messages.tr(source, outcomeKey(entry.outcome())), color(entry.outcome())))
         .append(Component.text(" "))
         .append(Component.text(entry.trigger(), NamedTextColor.GOLD)
            .clickEvent(ClickEvent.suggestCommand(ROOT + " trigger " + entry.trigger())))
         .append(Component.text(" "))
         .append(entry.player() == null
            ? Component.text(Messages.tr(source, "chat.history.proxy"), NamedTextColor.GRAY)
            : Component.text(entry.player(), NamedTextColor.WHITE).clickEvent(ClickEvent.suggestCommand(ROOT + " player " + entry.player())))
         .append(Component.text(" (" + entry.event() + ")", NamedTextColor.DARK_GRAY));
      if (entry.detail() != null) {
         line = line.append(Component.text(" - " + Messages.render(source, entry.detail()), NamedTextColor.GRAY));
      }

      if (entry.count() > 1) {
         line = line.append(Component.text(" ×" + entry.count(), NamedTextColor.AQUA));
      }

      return line;
   }

   /** Named in full (not built from the outcome's id) so the language check can see every key is used. */
   private static String outcomeKey(RunHistory.Outcome outcome) {
      return switch (outcome) {
         case RAN -> "chat.history.outcome.ran";
         case SKIPPED -> "chat.history.outcome.skipped";
         case FAILED -> "chat.history.outcome.failed";
         case STOPPED -> "chat.history.outcome.stopped";
      };
   }

   private static NamedTextColor color(RunHistory.Outcome outcome) {
      return switch (outcome) {
         case RAN -> NamedTextColor.GREEN;
         case SKIPPED -> NamedTextColor.YELLOW;
         case FAILED, STOPPED -> NamedTextColor.RED;
      };
   }

   /** A UUID, an online player's name, or the last known name of a stored player; null when none of them. */
   private Predicate<RunHistory.Entry> playerFilter(String text) {
      try {
         return RunHistory.forPlayer(UUID.fromString(text));
      } catch (IllegalArgumentException notAUuid) {
         // a name, below
      }

      Optional<Player> online = this.proxy.getPlayer(text);
      if (online.isPresent()) {
         return RunHistory.forPlayer(online.get().getUniqueId());
      }

      List<UUID> known = this.store.findByName(text);
      if (!known.isEmpty()) {
         return RunHistory.forPlayer(known.get(0));
      }

      // a name only the history has seen (the state may have been pruned or forgotten since)
      String lower = text.toLowerCase(Locale.ROOT);
      Predicate<RunHistory.Entry> byName = entry -> entry.player() != null && entry.player().toLowerCase(Locale.ROOT).equals(lower);
      return this.history.count(byName) > 0 ? byName : null;
   }

   /** A time of today as 21:03:41, an older one as 11-20 21:03. */
   private String when(long millis) {
      ZonedDateTime at = Instant.ofEpochMilli(millis).atZone(this.zone);
      LocalDate today = Instant.ofEpochMilli(this.clock.getAsLong()).atZone(this.zone).toLocalDate();
      return at.toLocalDate().equals(today) ? TIME.format(at) : DAY_TIME.format(at);
   }

   private String full(long millis) {
      return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(Instant.ofEpochMilli(millis).atZone(this.zone));
   }

   private static Object[] with(Object[] first, Object... more) {
      Object[] all = new Object[first.length + more.length];
      System.arraycopy(first, 0, all, 0, first.length);
      System.arraycopy(more, 0, all, first.length, more.length);
      return all;
   }
}
