package com.bachcter.velocityconduit.types;

import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandSource;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.Suggest;
import java.util.List;

/**
 * One argument of a command, as {@code [name:type]} says. It may be left out when a '?' follows the type or the name, or
 * when it has a value of its own for that case (M43c): {@code [page:number=1]}.
 */
public class CommandParameter {
   /** The kinds of argument that can be written, the ones that take anything first: that is how they have always been listed. */
   public static final List<String> TYPES = List.of("string", "greedy_string", "word", "player", "known_player", "server", "number", "decimal", "duration", "yes_no", "choice");

   public String name;
   public String type;
   /** What it is when it is left out, as it is written (it may hold placeholders); null when nothing is said. */
   private final String fallback;
   private final ArgumentType argument;

   public CommandParameter(String name, String type) {
      this(name, type, null);
   }

   private CommandParameter(String name, String type, String fallback) {
      this.name = name;
      this.type = type;
      this.fallback = fallback;
      ArgumentType read = ArgumentType.read(this.baseType()).type();
      this.argument = read == null ? ArgumentType.of(ArgumentType.Kind.STRING) : read;
   }

   /** What came out of reading {@code [name:type]}. {@code wrong} is null when the shape itself or the type's name is not right. */
   public record Read(CommandParameter parameter, Text wrong) {
   }

   /** Parses "[name:type]" (brackets optional). Returns null if malformed or the type is unknown. */
   public static CommandParameter from(String specification) {
      return read(specification).parameter();
   }

   public static Read read(String specification) {
      if (specification == null) {
         return new Read(null, null);
      }

      String text = specification.trim();
      text = (text.startsWith("[") ? text.substring(1) : text);
      text = (text.endsWith("]") ? text.substring(0, text.length() - 1) : text);
      int colon = text.indexOf(':');
      if (colon < 0) {
         return new Read(null, null);
      }

      String name = text.substring(0, colon).trim();
      String type = text.substring(colon + 1).trim();
      String fallback = null;
      int equals = type.indexOf('=', bracketEnd(type));
      if (equals >= 0) {
         fallback = type.substring(equals + 1).trim();
         type = type.substring(0, equals).trim();
      }

      if (name.endsWith("?")) {
         name = name.substring(0, name.length() - 1).trim();
         if (!type.endsWith("?")) {
            type = type + "?";
         }
      }

      ArgumentType.Read read = ArgumentType.read(withoutMark(type));
      if (name.isEmpty() || read.type() == null) {
         return new Read(null, name.isEmpty() ? null : read.wrong());
      }

      if (fallback != null) {
         if (fallback.isEmpty()) {
            return new Read(null, Text.of("diag.argument.defaultEmpty", "name", name));
         }

         // one that holds a placeholder is only known when the command is used
         if (fallback.indexOf('%') < 0 && !read.type().fits(fallback)) {
            return new Read(null, Text.of("diag.argument.defaultWrong", "name", name, "value", fallback, "type", read.type().written()));
         }
      }

      return new Read(new CommandParameter(name, type, fallback), null);
   }

   /** Where the bracket of {@code choice(…)} ends: an '=' before that belongs to what is in it. */
   private static int bracketEnd(String type) {
      int open = type.indexOf('(');
      int equals = type.indexOf('=');
      return open < 0 || equals >= 0 && equals < open ? 0 : Math.max(0, type.indexOf(')', open));
   }

   public static boolean isValidType(String type) {
      return type != null && ArgumentType.read(withoutMark(type.trim())).type() != null;
   }

   public boolean isOptional() {
      return this.fallback != null || isOptionalType(this.type);
   }

   private static boolean isOptionalType(String type) {
      return type != null && type.trim().endsWith("?");
   }

   private static String withoutMark(String type) {
      return isOptionalType(type) ? type.trim().substring(0, type.trim().length() - 1).trim() : type;
   }

   /** What it is when it is left out, or null. */
   public String fallback() {
      return this.fallback;
   }

   /** What can be typed for it. */
   public ArgumentType argument() {
      return this.argument;
   }

   /** The type without the optional '?' suffix. */
   public String baseType() {
      return withoutMark(this.type == null ? "" : this.type.trim());
   }

   /** As it is written in a command: {@code [page:number(1-)=1]}. */
   public String written() {
      return "[" + this.name + ":" + this.baseType() + (this.fallback != null ? "=" + this.fallback : this.isOptional() ? "?" : "") + "]";
   }

   /** As a player reads it: {@code <who>}, or {@code [page]} for one that may be left out. */
   public String shown() {
      return this.isOptional() ? "[" + this.name + "]" : "<" + this.name + ">";
   }

   public RequiredArgumentBuilder<CommandSource, ?> createArgumentBuilder() {
      return this.createArgumentBuilder(this.name);
   }

   /** @param label the name of the node, where two arguments of one name stand side by side */
   public RequiredArgumentBuilder<CommandSource, ?> createArgumentBuilder(String label) {
      RequiredArgumentBuilder<CommandSource, ?> node = BrigadierCommand.requiredArgumentBuilder(label, this.argument.inGame());
      return switch (this.argument.kind()) {
         case PLAYER -> node.suggests((context, builder) -> Suggest.visiblePlayers(builder, VelocityConduit.instance.getProxy()));
         case KNOWN_PLAYER -> node.suggests((context, builder) -> Suggest.knownPlayers(builder, VelocityConduit.instance.getProxy()));
         case SERVER -> node.suggests((context, builder) -> Suggest.names(builder, VelocityConduit.instance.getProxy().getAllServers().stream().map(server -> server.getServerInfo().getName())));
         case CHOICE, YES_NO, DURATION -> node.suggests((context, builder) -> Suggest.inOrder(builder, this.argument.offers()));
         default -> node;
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
