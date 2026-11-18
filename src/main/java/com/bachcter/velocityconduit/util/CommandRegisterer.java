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
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import net.kyori.adventure.text.Component;

public class CommandRegisterer {
   public static void registerCommand(BaseCommand var0) {
      registerCommand(var0, List.of());
   }

   public static void registerCommand(BaseCommand var0, List<BaseCommand> var1) {
      LiteralArgumentBuilder<CommandSource> var2 = BrigadierCommand.literalArgumentBuilder(var0.name);
      boolean var3 = hasParameters(var0);
      if (!var3 || firstParameterOptional(var0)) {
         var2.executes(var1x -> executeWithPermission(var0, var1x));
      }

      if (var3) {
         if (!validateParameters(var0)) {
            return;
         }

         var2.then(buildParameterChain(var0, 0));
      }

      if (var1 != null) {
         for (BaseCommand var5 : var1) {
            var2.then(buildSubcommand(var5));
         }
      }

      CommandManager var6 = VelocityConduit.instance.getProxy().getCommandManager();
      String[] var7 = var0.aliases == null ? new String[0] : var0.aliases.toArray(new String[0]);
      BrigadierCommand var8 = new BrigadierCommand(var2);
      var6.register(var6.metaBuilder(var8).aliases(var7).build(), var8);
   }

   private static LiteralArgumentBuilder<CommandSource> buildSubcommand(BaseCommand var0) {
      LiteralArgumentBuilder<CommandSource> var1 = BrigadierCommand.literalArgumentBuilder(var0.name);
      boolean var2 = hasParameters(var0);
      if (!var2 || firstParameterOptional(var0)) {
         var1.executes(var1x -> executeWithPermission(var0, var1x));
      }

      if (var2) {
         if (!validateParameters(var0)) {
            return var1;
         }

         var1.then(buildParameterChain(var0, 0));
      }

      return var1;
   }

   static RequiredArgumentBuilder<CommandSource, ?> buildParameterChain(BaseCommand var0, int var1) {
      CommandParameter var2 = var0.parameters.get(var1);
      RequiredArgumentBuilder<CommandSource, String> var3 = var2.createArgumentBuilder();
      boolean var4 = var1 == var0.parameters.size() - 1;
      if (var4 || var2.isOptional()) {
         var3.executes(var1x -> executeWithPermission(var0, var1x));
      }

      if (!var4) {
         var3.then(buildParameterChain(var0, var1 + 1));
      }

      return var3;
   }

   private static boolean hasParameters(BaseCommand var0) {
      return var0.parameters != null && !var0.parameters.isEmpty();
   }

   private static boolean firstParameterOptional(BaseCommand var0) {
      return hasParameters(var0) && var0.parameters.get(0).isOptional();
   }

   private static boolean validateParameters(BaseCommand var0) {
      List<CommandParameter> var1 = var0.parameters;

      for (int var2 = 0; var2 < var1.size(); var2++) {
         CommandParameter var3 = var1.get(var2);
         String var4 = var3.type == null ? "" : var3.type.replace("?", "");
         if ("greedy_string".equalsIgnoreCase(var4) && var2 != var1.size() - 1) {
            Usefuls.log(Messages.server("log.register.greedyLast", "parameter", var3.name));
            Usefuls.log(Messages.server("log.register.skipped", "command", var0.name));
            return false;
         }

         if (var3.isOptional() && var2 != var1.size() - 1) {
            Usefuls.log(Messages.server("log.register.optionalLast", "parameter", var3.name));
            Usefuls.log(Messages.server("log.register.skipped", "command", var0.name));
            return false;
         }
      }

      return true;
   }

   private static boolean hasPermission(CommandSource var0, String var1) {
      return var1 == null || var1.isEmpty() || var0.hasPermission(var1);
   }

   private static void sendNoPermission(CommandSource var0) {
      var0.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(var0, "chat.command.noPermission"))));
   }

   private static int executeWithPermission(BaseCommand var0, CommandContext<CommandSource> var1) throws CommandSyntaxException {
      CommandSource var2 = (CommandSource)var1.getSource();
      if (!hasPermission(var2, var0.permission)) {
         sendNoPermission(var2);
         return 1;
      } else {
         return var0.run(var1);
      }
   }
}
