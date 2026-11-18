package com.bachcter.velocityconduit.types;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandSource;
import com.bachcter.velocityconduit.VelocityConduit;
import java.util.List;

public class CommandParameter {
   /** Valid parameter types (without the optional '?' suffix). */
   public static final List<String> TYPES = List.of("string", "greedy_string", "player", "word");

   public String name;
   public String type;

   public CommandParameter(String name, String type) {
      this.name = name;
      this.type = type;
   }

   /** Parses "[name:type]" (brackets optional). Returns null if malformed or the type is unknown. */
   public static CommandParameter from(String specification) {
      if (specification == null) {
         return null;
      }

      String[] parts = specification.split(":", 2);
      if (parts.length != 2) {
         return null;
      }

      String name = parts[0].replace("[", "").trim();
      String type = parts[1].replace("]", "").trim();
      if (name.endsWith("?")) {
         name = name.substring(0, name.length() - 1).trim();
         if (!type.endsWith("?")) {
            type = type + "?";
         }
      }

      return !name.isEmpty() && isValidType(type) ? new CommandParameter(name, type) : null;
   }

   public static boolean isValidType(String type) {
      if (type == null) {
         return false;
      }

      String trimmed = type.trim();
      if (isOptionalType(trimmed)) {
         trimmed = trimmed.substring(0, trimmed.length() - 1);
      }

      return TYPES.contains(trimmed.toLowerCase());
   }

   public boolean isOptional() {
      return isOptionalType(this.type);
   }

   private static boolean isOptionalType(String type) {
      return type != null && type.trim().endsWith("?");
   }

   /** The type without the optional '?' suffix. */
   public String baseType() {
      String trimmed = this.type == null ? "" : this.type.trim();
      return isOptionalType(trimmed) ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
   }

   public RequiredArgumentBuilder<CommandSource, String> createArgumentBuilder() {
      String base = this.baseType().toLowerCase();

      return switch (base) {
         case "greedy_string" -> BrigadierCommand.requiredArgumentBuilder(this.name, StringArgumentType.greedyString());
         case "word" -> BrigadierCommand.requiredArgumentBuilder(this.name, StringArgumentType.word());
         case "player" -> BrigadierCommand.requiredArgumentBuilder(this.name, StringArgumentType.word()).suggests((context, builder) -> {
            VelocityConduit.instance.getProxy().getAllPlayers().forEach(player -> builder.suggest(player.getUsername()));
            return builder.buildFuture();
         });
         default -> BrigadierCommand.requiredArgumentBuilder(this.name, StringArgumentType.string());
      };
   }

   public static String resolveArgument(CommandContext<?> context, String name) {
      try {
         Object value = context.getArgument(name, Object.class);
         return value == null ? "" : String.valueOf(value);
      } catch (IllegalArgumentException | ClassCastException e) {
         return "";
      }
   }
}
