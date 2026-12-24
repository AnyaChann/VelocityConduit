package com.bachcter.velocityconduit.util;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandSource;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandCooldowns;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import net.kyori.adventure.text.Component;

public class CommandRegisterer {
   /**
    * What a node of the tree does when the typed line ends there: the proxy checks the permission and runs the
    * command; the editor's dry run (M31) only records which command it was and what was typed.
    */
   @FunctionalInterface
   public interface Executor {
      int execute(BaseCommand command, CommandContext<CommandSource> context) throws CommandSyntaxException;
   }

   /** M32b: told when a player uses a command definition and holds its permission (the API posts ConduitCommandUseEvent). */
   @FunctionalInterface
   public interface UseListener {
      /**
       * @param command the command definition the line names
       * @param reached the definition that runs: {@code command} itself, or one of its subcommands
       */
      void used(BaseCommand command, BaseCommand reached, com.velocitypowered.api.proxy.Player player, String line);
   }

   private static volatile UseListener useListener;

   /** M38d: who ran which command when; one for the life of the proxy, so a reload does not end a wait. */
   private static final CommandCooldowns COOLDOWNS = new CommandCooldowns();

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
    * The Brigadier tree of one command under {@code label} (its name, or one of its aliases): its parameters in order,
    * then one literal per subcommand with that subcommand's own parameters. The proxy registers this tree and the
    * dry run parses a typed line with the very same one, so both read a line alike. Null when the command's own
    * parameters cannot be registered (a greedy or optional parameter that is not the last one).
    *
    * @param log whether to log why a command or subcommand is skipped (the proxy does; the dry run reports it itself)
    */
   public static LiteralArgumentBuilder<CommandSource> tree(String label, BaseCommand command, List<BaseCommand> children, Executor executor, boolean log) {
      LiteralArgumentBuilder<CommandSource> root = BrigadierCommand.literalArgumentBuilder(label);
      boolean parameters = hasParameters(command);
      if (!parameters || firstParameterOptional(command)) {
         root.executes(context -> executor.execute(command, context));
      }

      if (parameters) {
         if (!validateParameters(command, log)) {
            return null;
         }

         root.then(buildParameterChain(command, 0, executor));
      }

      if (children != null) {
         for (BaseCommand child : children) {
            root.then(buildSubcommand(child, executor, log));
         }
      }

      return root;
   }

   private static LiteralArgumentBuilder<CommandSource> buildSubcommand(BaseCommand command, Executor executor, boolean log) {
      LiteralArgumentBuilder<CommandSource> node = BrigadierCommand.literalArgumentBuilder(command.name);
      boolean parameters = hasParameters(command);
      if (!parameters || firstParameterOptional(command)) {
         node.executes(context -> executor.execute(command, context));
      }

      if (parameters) {
         if (!validateParameters(command, log)) {
            return node;
         }

         node.then(buildParameterChain(command, 0, executor));
      }

      return node;
   }

   static RequiredArgumentBuilder<CommandSource, ?> buildParameterChain(BaseCommand command, int index, Executor executor) {
      CommandParameter parameter = command.parameters.get(index);
      RequiredArgumentBuilder<CommandSource, String> node = parameter.createArgumentBuilder();
      boolean last = index == command.parameters.size() - 1;
      // the line may end here when this is the last parameter, or when the next one (which is then the last) is
      // optional: "/warp lobby" for "/warp [target:word] [note:greedy_string?]"
      if (last || command.parameters.get(index + 1).isOptional()) {
         node.executes(context -> executor.execute(command, context));
      }

      if (!last) {
         node.then(buildParameterChain(command, index + 1, executor));
      }

      return node;
   }

   private static boolean hasParameters(BaseCommand command) {
      return command.parameters != null && !command.parameters.isEmpty();
   }

   private static boolean firstParameterOptional(BaseCommand command) {
      return hasParameters(command) && command.parameters.get(0).isOptional();
   }

   private static boolean validateParameters(BaseCommand command, boolean log) {
      List<CommandParameter> parameters = command.parameters;

      for (int index = 0; index < parameters.size(); index++) {
         CommandParameter parameter = parameters.get(index);
         String type = parameter.type == null ? "" : parameter.type.replace("?", "");
         if ("greedy_string".equalsIgnoreCase(type) && index != parameters.size() - 1) {
            if (log) {
               Usefuls.log(Messages.server("log.register.greedyLast", "parameter", parameter.name));
               Usefuls.log(Messages.server("log.register.skipped", "command", command.name));
            }
            return false;
         }

         if (parameter.isOptional() && index != parameters.size() - 1) {
            if (log) {
               Usefuls.log(Messages.server("log.register.optionalLast", "parameter", parameter.name));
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
    * What the proxy's tree of {@code root} runs at each executable node: the permission check, the cooldown (M38d), the
    * use reported to {@link #onUse} (M32b), then the command. Public so a check can drive the very same executor.
    */
   public static Executor proxyExecutor(BaseCommand root) {
      return proxyExecutor(root, COOLDOWNS);
   }

   /** The same with its own memory of the last runs, for a check that moves the clock. */
   public static Executor proxyExecutor(BaseCommand root, CommandCooldowns cooldowns) {
      return (reached, context) -> executeWithPermission(root, reached, context, cooldowns);
   }

   /** Whether the player has to wait; they are told how long. A subcommand has its own cooldown and its own wait. */
   private static boolean mustWait(BaseCommand root, BaseCommand command, com.velocitypowered.api.proxy.Player player, CommandCooldowns cooldowns) {
      if (command.cooldownMillis() <= 0L || player.hasPermission(CommandCooldowns.BYPASS)) {
         return false;
      }

      String name = command == root ? root.name : root.name + " " + command.name;
      long left = cooldowns.tryRun(player.getUniqueId(), name, command.cooldownMillis());
      if (left > 0L) {
         player.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(player, "chat.command.cooldown",
            "command", "/" + name, "time", CommandCooldowns.words(Messages.language(player), left)))));
      }

      return left > 0L;
   }

   private static int executeWithPermission(BaseCommand root, BaseCommand command, CommandContext<CommandSource> context, CommandCooldowns cooldowns) throws CommandSyntaxException {
      CommandSource source = context.getSource();
      if (!hasPermission(source, command.permission)) {
         sendNoPermission(source);
         return 1;
      }

      if (source instanceof com.velocitypowered.api.proxy.Player player && mustWait(root, command, player, cooldowns)) {
         return 1;
      }

      UseListener listener = useListener;
      if (listener != null && source instanceof com.velocitypowered.api.proxy.Player player) {
         try {
            listener.used(root, command, player, context.getInput());
         } catch (RuntimeException ignored) {
            // telling other plugins must never stop the command
         }
      }

      return command.run(context);
   }
}
