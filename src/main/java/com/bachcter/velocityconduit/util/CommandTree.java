package com.bachcter.velocityconduit.util;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandSource;
import com.bachcter.velocityconduit.types.ArgumentType;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.CommandWays;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * M43c: the tree of words the proxy and the game read a command with. Ways that begin with the same arguments share them;
 * the words of a {@code choice} are words of the tree, so the game marks any other while it is typed.
 */
final class CommandTree {
   /** So many words of choices, one below the other: 6 of 6 of 6. A choice that would make more is a plain word with suggestions, and checked when the line is sent: every player's client gets the whole tree. */
   private static final int MOST_WORDS = 256;

   private final CommandRegisterer.Executor executor;

   private final Supplier<ArgumentType.Facts> facts;

   /** @param facts what a typed server or player is compared with, asked anew for every line */
   CommandTree(CommandRegisterer.Executor executor, Supplier<ArgumentType.Facts> facts) {
      this.executor = executor;
      this.facts = facts;
   }

   /** An argument, with what may follow it. */
   private static final class Branch {
      final CommandParameter parameter;
      final Map<String, Branch> next = new LinkedHashMap<>();

      Branch(CommandParameter parameter) {
         this.parameter = parameter;
      }
   }

   /**
    * @param label    the word it begins with: its name, or one of its aliases
    * @param children its subcommands
    * @param depth    how many words stand before that one
    */
   LiteralArgumentBuilder<CommandSource> build(String label, BaseCommand command, List<BaseCommand> children, int depth) {
      List<BaseCommand> ways = CommandWays.of(command);
      Command<CommandSource> runs = context -> this.executor.execute(CommandWays.match(command, context.getInput(), end(context, depth), this.facts.get()), context);
      LiteralArgumentBuilder<CommandSource> root = BrigadierCommand.literalArgumentBuilder(label);
      Set<String> taken = new HashSet<>();
      if (children != null) {
         for (BaseCommand child : children) {
            taken.add(child.name);
            taken.addAll(child.aliases);
         }
      }

      Map<String, Branch> branches = new LinkedHashMap<>();
      for (BaseCommand way : ways) {
         Map<String, Branch> into = branches;
         for (CommandParameter parameter : way.parameters) {
            into = into.computeIfAbsent(parameter.argument().written(), key -> new Branch(parameter)).next;
         }
      }

      Growing growing = new Growing(ways, runs, command.rules().missing() != null || command.usages().stream().anyMatch(way -> way.rules().missing() != null));
      if (growing.endsAt(List.of())) {
         root.executes(runs);
      }

      growing.grow(root, branches, List.of(), 1, taken);
      if (children != null) {
         for (BaseCommand child : children) {
            root.then(this.build(child.name, child, child.children(), depth + 1));
            for (String alias : child.aliases) {
               root.then(this.build(alias, child, child.children(), depth + 1));
            }
         }
      }

      return root;
   }

   /** Where the command's own name ends in the line. */
   private static int end(CommandContext<CommandSource> context, int depth) {
      List<ParsedCommandNode<CommandSource>> nodes = context.getNodes();
      return nodes.get(Math.min(depth, nodes.size() - 1)).getRange().getEnd();
   }

   private record Growing(List<BaseCommand> ways, Command<CommandSource> runs, boolean speaks) {
      /** Whether a line that ends here is one of the ways, or the command has something to say about what is missing. */
      boolean endsAt(List<CommandParameter> path) {
         return this.speaks || CommandWays.mayEnd(this.ways, path);
      }

      void grow(ArgumentBuilder<CommandSource, ?> from, Map<String, Branch> branches, List<CommandParameter> path, int words, Set<String> taken) {
         Set<String> names = new HashSet<>(taken);
         for (Branch branch : branches.values()) {
            List<CommandParameter> here = new ArrayList<>(path);
            here.add(branch.parameter);
            ArgumentType type = branch.parameter.argument();
            int all = words * Math.max(1, type.choices().size());
            if (!type.choices().isEmpty() && all <= MOST_WORDS) {
               for (String choice : type.choices()) {
                  // a subcommand of that name has the word; loading says so
                  if (!taken.contains(choice)) {
                     from.then(this.with(BrigadierCommand.literalArgumentBuilder(choice), branch, here, all));
                  }
               }
            } else {
               String name = branch.parameter.name;
               for (int again = 2; !names.add(name); again++) {
                  name = branch.parameter.name + again;
               }

               from.then(this.with(branch.parameter.createArgumentBuilder(name), branch, here, words));
            }
         }
      }

      private <T extends ArgumentBuilder<CommandSource, ?>> T with(T node, Branch branch, List<CommandParameter> here, int words) {
         if (this.endsAt(here)) {
            node.executes(this.runs);
         }

         this.grow(node, branch.next, here, words, Set.of());
         return node;
      }
   }
}
