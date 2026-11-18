package com.bachcter.velocityconduit.actions;

import com.mojang.brigadier.context.CommandContext;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.Map.Entry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Everything an {@link Action} needs to run, independent of Brigadier: the player it runs for and a way to look up
 * command arguments by name. A typed command builds one from its Brigadier context; a trigger (no typed command)
 * builds one with {@link #of(Player)}, where every argument is empty.
 */
public final class ExecutionContext {
   private final Player player;
   private final Function<String, String> arguments;
   private final ChainLink chain;

   public ExecutionContext(Player player, Function<String, String> arguments) {
      this(player, arguments, null);
   }

   private ExecutionContext(Player player, Function<String, String> arguments, ChainLink chain) {
      this.player = player;
      this.arguments = arguments;
      this.chain = chain;
   }

   /** The same context, belonging to the given trigger chain (see {@link ChainLink}). */
   public ExecutionContext withChain(ChainLink link) {
      return new ExecutionContext(this.player, this.arguments, link);
   }

   /** The chain this context belongs to, or null for a typed command and for a trigger that nothing called. */
   public ChainLink chain() {
      return this.chain;
   }

   /** Whether the chain this context belongs to was stopped; always false outside a chain. */
   public boolean aborted() {
      return this.chain != null && this.chain.aborted();
   }

   /** Context without command arguments (used by triggers). */
   public static ExecutionContext of(Player player) {
      return new ExecutionContext(player, name -> "");
   }

   /**
    * Context for a trigger that runs for the proxy and has no player ('schedule', 'interval' with 'scope: proxy'):
    * {@link #player()} is null, and of the built-in placeholders only %proxy_total_players% is filled.
    */
   public static ExecutionContext forProxy(Function<String, String> arguments) {
      return new ExecutionContext(null, arguments, null);
   }

   /** Context for a typed command. Throws ClassCastException if the source is not a player, as before. */
   public static ExecutionContext fromBrigadier(CommandContext<CommandSource> context) {
      Player player = (Player)context.getSource();
      return new ExecutionContext(player, name -> CommandParameter.resolveArgument(context, name));
   }

   /** The player the actions run for; null when the trigger runs for the proxy (see {@link #forProxy}). */
   public Player player() {
      return this.player;
   }

   /** Value of the named argument, or "" when it is missing. */
   public String argument(String name) {
      String value = this.arguments.apply(name);
      return value == null ? "" : value;
   }

   /** Returns the same context with temporary variables layered over the existing trigger/command variables. */
   public ExecutionContext withValues(Map<String, String> values) {
      if (values == null || values.isEmpty()) {
         return this;
      }

      return new ExecutionContext(this.player, name -> values.containsKey(name) ? values.get(name) : this.argument(name), this.chain);
   }

   /**
    * Formats the authored template first, then inserts placeholder values as literal text components. User-provided
    * arguments and names can therefore never activate Legacy/MiniMessage formatting in the value being substituted.
    */
   public Component format(String template, List<CommandParameter> parameters) {
      Component result = Usefuls.serializeColours(template);
      for (CommandParameter parameter : parameters) {
         result = replaceLiteral(result, "%" + parameter.name + "%", this.argument(parameter.name));
      }

      for (Entry<String, String> entry : Usefuls.placeholders().valuesIn(template, this.player).entrySet()) {
         result = replaceLiteral(result, entry.getKey(), entry.getValue());
      }

      return result;
   }

   private static Component replaceLiteral(Component component, String token, String value) {
      if (token == null || token.isEmpty()) return component;
      return component.replaceText(TextReplacementConfig.builder()
         .matchLiteral(token)
         .replacement(Component.text(value == null ? "" : value))
         .build());
   }

   /** Replaces %parameter% placeholders first, then the built-in placeholders (same order as before the refactor). */
   public String fill(String template, List<CommandParameter> parameters) {
      String result = template;

      for (CommandParameter parameter : parameters) {
         result = result.replace("%" + parameter.name + "%", this.argument(parameter.name));
      }

      return Usefuls.placeholders().replace(result, this.player);
   }
}
