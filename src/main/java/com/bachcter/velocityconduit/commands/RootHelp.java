package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.DidYouMean;
import com.bachcter.velocityconduit.util.Usefuls;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import com.velocitypowered.api.command.CommandSource;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M34a: what {@code /velocityconduit} says when it is asked for help, or given a word that is not one of its
 * subcommands (before: Brigadier's "Incorrect argument for command at position 3"). The list of subcommands is read
 * from the command tree itself, so it cannot go stale when a subcommand is added, and a sender sees only the ones they
 * may use. The usage of a subcommand is Brigadier's own, from the same tree.
 *
 * <p>The fallback node catches only what the real subcommands did not take: a word that is no subcommand at all, or a
 * subcommand followed by something it does not accept.
 */
public final class RootHelp {
   /** The order help lists them in; a subcommand added later follows, alphabetically. */
   private static final List<String> ORDER = List.of(
      "info", "help", "commands", "triggers", "history", "check", "reload", "state", "auth", "integrations", "editor", "weditor", "debug");
   /** An old spelling of another subcommand: it works, but is not listed. */
   private static final Set<String> HIDDEN = Set.of("web");
   private static final int USAGE_LINES = 6;

   private final Supplier<CommandNode<CommandSource>> root;

   /** @param root the built {@code /velocityconduit} node, once it exists */
   public RootHelp(Supplier<CommandNode<CommandSource>> root) {
      this.root = root;
   }

   /** {@code /velocityconduit help [subcommand]}. */
   public LiteralArgumentBuilder<CommandSource> help() {
      return LiteralArgumentBuilder.<CommandSource>literal("help")
         .executes(context -> this.list(context.getSource()))
         .then(RequiredArgumentBuilder.<CommandSource, String>argument("subcommand", StringArgumentType.word())
            .suggests((context, builder) -> {
               this.usable(context.getSource()).stream()
                  .filter(name -> name.startsWith(builder.getRemaining().toLowerCase(Locale.ROOT)))
                  .forEach(builder::suggest);
               return builder.buildFuture();
            })
            .executes(context -> this.detail(context.getSource(), StringArgumentType.getString(context, "subcommand"))));
   }

   /** The node after every subcommand: it answers what they did not take. */
   public RequiredArgumentBuilder<CommandSource, String> fallback() {
      return RequiredArgumentBuilder.<CommandSource, String>argument("input", StringArgumentType.greedyString())
         .executes(context -> this.unknown(context.getSource(), StringArgumentType.getString(context, "input")));
   }

   /** The subcommands {@code source} may use, in listing order. */
   public List<String> usable(CommandSource source) {
      CommandNode<CommandSource> node = this.root.get();
      if (node == null) {
         return List.of();
      }

      Set<String> names = new LinkedHashSet<>();
      for (CommandNode<CommandSource> child : node.getChildren()) {
         if (child instanceof LiteralCommandNode && !HIDDEN.contains(child.getName()) && child.canUse(source)) {
            names.add(child.getName());
         }
      }

      List<String> ordered = new ArrayList<>();
      for (String name : ORDER) {
         if (names.remove(name)) {
            ordered.add(name);
         }
      }

      ordered.addAll(names.stream().sorted().toList());
      return ordered;
   }

   /** {@code /velocityconduit} alone, and the foot of an unknown-subcommand message: the names, with a pointer to help. */
   public String names(CommandSource source) {
      return String.join(" | ", this.usable(source));
   }

   private int list(CommandSource source) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.root.help.header"), NamedTextColor.WHITE)));
      for (String name : this.usable(source)) {
         source.sendMessage(Component.text("  /vc " + name, NamedTextColor.GOLD)
            .append(Component.text("  " + this.description(source, name), NamedTextColor.GRAY)));
      }
      return 1;
   }

   private int detail(CommandSource source, String requested) {
      List<String> usable = this.usable(source);
      String name = requested.toLowerCase(Locale.ROOT);
      if (!usable.contains(name)) {
         return this.unknown(source, requested);
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text("/vc " + name, NamedTextColor.GOLD))
         .append(Component.text("  " + this.description(source, name), NamedTextColor.GRAY)));
      for (String line : this.usage(source, name)) {
         source.sendMessage(Component.text("  " + line, NamedTextColor.WHITE));
      }
      return 1;
   }

   /**
    * What the fallback node got: a word that is not a subcommand ("Unknown subcommand", with the near match), or a
    * subcommand with a tail it does not take (its usage).
    */
   private int unknown(CommandSource source, String input) {
      String typed = input.trim();
      int space = typed.indexOf(' ');
      String first = (space < 0 ? typed : typed.substring(0, space)).toLowerCase(Locale.ROOT);
      List<String> usable = this.usable(source);
      if (usable.contains(first) || HIDDEN.contains(first)) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.root.badUsage", "input", typed), NamedTextColor.RED)));
         String name = HIDDEN.contains(first) ? "weditor" : first;
         for (String line : this.usage(source, name)) {
            source.sendMessage(Component.text("  " + line, NamedTextColor.WHITE));
         }
         return 0;
      }

      String near = DidYouMean.nearest(first, usable).orElse(null);
      String message = near == null
         ? Messages.tr(source, "chat.root.unknown", "word", first, "commands", String.join(", ", usable))
         : Messages.tr(source, "chat.root.unknownNear", "word", first, "near", near, "commands", String.join(", ", usable));
      source.sendMessage(Usefuls.PREFIX.append(Component.text(message, NamedTextColor.RED)));
      return 0;
   }

   private String description(CommandSource source, String name) {
      String key = "chat.root.help.desc." + name;
      String text = Messages.tr(source, key);
      return text.equals(key) ? "" : text;
   }

   /** Brigadier's usage lines for one subcommand, as {@code /vc name ...}, at most {@link #USAGE_LINES}. */
   private List<String> usage(CommandSource source, String name) {
      CommandNode<CommandSource> node = this.root.get();
      CommandNode<CommandSource> target = node == null ? null : node.getChild(name);
      if (target == null) {
         return List.of();
      }

      // a dispatcher of its own, only to ask for the usage: nothing is registered anywhere. The smart usage is
      // Brigadier's short form, one line per branch ("reset <player> [<trigger>]"), not every path to a command.
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>(new RootCommandNode<>());
      java.util.Map<CommandNode<CommandSource>, String> branches = dispatcher.getSmartUsage(target, source);
      List<String> lines = new ArrayList<>();
      if (branches.isEmpty()) {
         lines.add("/vc " + name);
      }
      for (String usage : branches.values()) {
         if (lines.size() == USAGE_LINES) {
            lines.add("...");
            break;
         }

         lines.add("/vc " + name + " " + usage);
      }

      return lines;
   }
}
