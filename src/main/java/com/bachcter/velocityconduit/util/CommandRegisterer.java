package com.bachcter.velocityconduit.util;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.types.ArgumentType;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandCooldowns;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.Reached;
import java.util.List;
import java.util.function.Function;
import net.kyori.adventure.text.Component;

public class CommandRegisterer {
   /**
    * What a node of the tree does when the typed line ends there: the proxy checks the permission and runs the
    * command; the editor's dry run (M31) only records which command it was and what was typed.
    */
   @FunctionalInterface
   public interface Executor {
      int execute(Reached reached, CommandContext<CommandSource> context) throws CommandSyntaxException;
   }

   /** M32b: told when a player uses a command definition and holds its permission (the API posts ConduitCommandUseEvent). */
   @FunctionalInterface
   public interface UseListener {
      /**
       * @param command the command definition the line names
       * @param reached the definition that runs: {@code command} itself, or one of its subcommands
       */
      void used(BaseCommand command, BaseCommand reached, Player player, String line);
   }

   private static volatile UseListener useListener;

   /** M38d: who ran which command when, and what they are asked or wait for; one for the life of the proxy, so a reload does not end a wait. */
   private static final CommandUse.Memory MEMORY = new CommandUse.Memory(new CommandCooldowns(), new Confirmations(System::nanoTime), new Warmups(System::nanoTime, ActionSequence.proxyScheduler()));

   private static volatile ArgumentType.Facts facts = ArgumentType.Facts.ANY;
   private static volatile Function<String, com.bachcter.velocityconduit.actions.ChainLink> chains = typed -> null;

   /**
    * M43c: what the commands ask the rest of the plugin.
    *
    * @param where what a player's conditions can look at now
    * @param known the servers there are and who has been here
    */
   public static void connect(Function<Player, ConditionContext> where, ArgumentType.Facts known) {
      com.bachcter.velocityconduit.triggers.Facts.use(where);
      facts = known;
   }

   /** M43d: lets the actions of a command start triggers. @param links gives what they need for that, by what is typed */
   public static void chains(Function<String, com.bachcter.velocityconduit.actions.ChainLink> links) {
      chains = links;
   }

   static com.bachcter.velocityconduit.actions.ChainLink chainOf(String typed) {
      return chains.apply(typed);
   }

   private static ArgumentType.Facts facts() {
      return facts;
   }

   static ConditionContext standing(Player player) {
      return com.bachcter.velocityconduit.triggers.Facts.of(player);
   }

   /** M43c: a player has left the proxy: what they were asked is forgotten. */
   public static void left(Player player) {
      MEMORY.confirmations().left(player.getUniqueId());
      com.bachcter.velocityconduit.actions.PrivateMessages.left(player);
   }

   /** M32b: the one listener of command uses, or null for none. */
   public static void onUse(UseListener listener) {
      useListener = listener;
   }

   public static void registerCommand(BaseCommand command) {
      registerCommand(command, List.of());
   }

   public static void registerCommand(BaseCommand command, List<BaseCommand> children) {
      LiteralArgumentBuilder<CommandSource> root = tree(command.name, command, children, proxyExecutor(command), true);
      if (root == null) {
         return;
      }

      CommandManager manager = VelocityConduit.instance.getProxy().getCommandManager();
      String[] aliases = command.aliases == null ? new String[0] : command.aliases.toArray(new String[0]);
      BrigadierCommand brigadier = new BrigadierCommand(root);
      manager.register(manager.metaBuilder(brigadier).aliases(aliases).build(), brigadier);
   }

   /**
    * The Brigadier tree of one command under {@code label} (its name, or one of its aliases): its arguments in order, for
    * each way to type it ({@link CommandTree}), then its subcommands with theirs. The proxy registers this tree and the
    * dry run parses a typed line with the very same one, so both read a line alike. Null when the command's own
    * parameters cannot be registered (a greedy or optional parameter that is not the last one).
    *
    * @param log whether the proxy asks: then it is logged why a command or subcommand is skipped, and a typed server or player has to be one it knows; the dry run reports the first itself and knows nothing of the second
    */
   public static LiteralArgumentBuilder<CommandSource> tree(String label, BaseCommand command, List<BaseCommand> children, Executor executor, boolean log) {
      if (!validateParameters(command, log)) {
         return null;
      }

      List<BaseCommand> below = children == null ? List.of() : children.stream().filter(child -> validateParameters(child, log)).toList();
      if (command.children() != children) {
         command.adopt(below);
      }

      return new CommandTree(executor, log ? CommandRegisterer::facts : () -> ArgumentType.Facts.ANY).build(label, command, below, 0);
   }

   private static boolean validateParameters(BaseCommand command, boolean log) {
      List<CommandParameter> parameters = command.parameters == null ? List.of() : command.parameters;
      for (int index = 0; index < parameters.size() - 1; index++) {
         CommandParameter parameter = parameters.get(index);
         boolean greedy = parameter.argument().kind() == ArgumentType.Kind.GREEDY_STRING;
         if (greedy || parameter.isOptional() && !parameters.get(index + 1).isOptional()) {
            if (log) {
               Usefuls.log(Messages.server(greedy ? "log.register.greedyLast" : "log.register.optionalLast", "parameter", parameter.name));
               Usefuls.log(Messages.server("log.register.skipped", "command", command.name));
            }
            return false;
         }
      }

      return true;
   }

   private static boolean hasPermission(CommandSource source, String permission) {
      return permission == null || permission.isEmpty() || source.hasPermission(permission);
   }

   private static void sendNoPermission(CommandSource source) {
      source.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(source, "chat.command.noPermission"))));
   }

   /**
    * What the proxy's tree of {@code root} runs at each executable node: the permission check, then the command as
    * {@link CommandUse} lets it start. Public so a check can drive the very same executor.
    */
   public static Executor proxyExecutor(BaseCommand root) {
      return (reached, context) -> execute(root, reached, context, MEMORY);
   }

   /** The same with its own memory of the last runs, for a check that moves the clock. */
   public static Executor proxyExecutor(BaseCommand root, CommandCooldowns cooldowns) {
      return proxyExecutor(root, cooldowns, new Confirmations(System::nanoTime), new Warmups(System::nanoTime, ActionSequence.proxyScheduler()));
   }

   /** M43c: the same with all of its own memory. */
   public static Executor proxyExecutor(BaseCommand root, CommandCooldowns cooldowns, Confirmations confirmations, Warmups warmups) {
      CommandUse.Memory memory = new CommandUse.Memory(cooldowns, confirmations, warmups);
      return (reached, context) -> execute(root, reached, context, memory);
   }

   private static int execute(BaseCommand root, Reached reached, CommandContext<CommandSource> context, CommandUse.Memory memory) {
      CommandSource source = context.getSource();
      BaseCommand command = reached.command();
      for (BaseCommand one : CommandUse.both(command)) {
         if (!hasPermission(source, one.permission)) {
            sendNoPermission(source);
            return 1;
         }
      }

      if (!(source instanceof Player player)) {
         return command.run(context); // it says that only a player can use it
      }

      switch (reached.what()) {
         case FITS -> new CommandUse(root, reached, player, context.getInput(), memory, useListener).begin();
         case WRONG -> CommandUse.sayWrong(player, reached);
         default -> {
            if (command.rules().missing() == null) {
               return BrigadierCommand.FORWARD; // as always: the server behind says that it does not know the line
            }

            CommandUse.sayMissing(player, command.owner(), reached, command.rules().missing());
         }
      }

      return 1;
   }
}
