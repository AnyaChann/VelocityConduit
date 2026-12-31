package com.bachcter.velocityconduit.actions;

import com.mojang.brigadier.context.CommandContext;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.bachcter.velocityconduit.util.Usefuls;
import net.kyori.adventure.text.Component;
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
   /** M43d: who gets what the action sends ({@code to}). What is written in it stays about {@link #player}. */
   private final Player receiver;
   private final Function<String, String> arguments;
   /** What {@link #withValues} laid over the arguments. One map, however often: a loop may do it in every turn, for days. */
   private final Map<String, String> over;
   private final ChainLink chain;
   /** M43d: the command or trigger this belongs to, or null. */
   private final LiveDefinitions.Origin origin;
   /** M43d: texts that are the same for many receivers, by what is written; null when there is one receiver. */
   private final Map<String, Component> texts;

   public ExecutionContext(Player player, Function<String, String> arguments) {
      this(player, player, arguments, Map.of(), null, null, null);
   }

   private ExecutionContext(
      Player player, Player receiver, Function<String, String> arguments, Map<String, String> over, ChainLink chain, LiveDefinitions.Origin origin, Map<String, Component> texts
   ) {
      this.player = player;
      this.receiver = receiver;
      this.arguments = arguments;
      this.over = over;
      this.chain = chain;
      this.origin = origin;
      this.texts = texts;
   }

   /** The same context, belonging to the given trigger chain (see {@link ChainLink}). */
   public ExecutionContext withChain(ChainLink link) {
      return new ExecutionContext(this.player, this.receiver, this.arguments, this.over, link, this.origin, null);
   }

   /** M43d: the same context, belonging to a command or trigger; null when it is not one of the files. */
   public ExecutionContext withOrigin(LiveDefinitions.Origin origin) {
      return new ExecutionContext(this.player, this.receiver, this.arguments, this.over, this.chain, origin, null);
   }

   /** M43d: false once the command or trigger it belongs to was switched off, taken away or written anew. */
   boolean isInForce() {
      return this.origin == null || this.origin.isInForce();
   }

   /** M43d: the same for others to get: what is written stays about the player. */
   ExecutionContext withReceiver(Player other) {
      return new ExecutionContext(this.player, other, this.arguments, this.over, this.chain, this.origin, this.texts);
   }

   /** M43d: for {@link #withReceiver} many times over: each text is worked out once. */
   ExecutionContext forMany() {
      return new ExecutionContext(this.player, this.receiver, this.arguments, this.over, this.chain, this.origin, new java.util.concurrent.ConcurrentHashMap<>());
   }

   /** M43c: the same for another player: the values are theirs, the arguments stay. */
   ExecutionContext withPlayer(Player other) {
      return new ExecutionContext(other, other, this.arguments, this.over, this.chain, this.origin, null);
   }

   /** The chain this context belongs to, or null for a typed command and for a trigger that nothing called. */
   public ChainLink chain() {
      return this.chain;
   }

   /** Whether the chain this context belongs to was stopped; always false outside a chain. */
   public boolean aborted() {
      return this.chain != null && this.chain.aborted();
   }

   /** M43c: context for a typed command: what was typed for each argument, by name. */
   public static ExecutionContext typed(Player player, Map<String, String> values) {
      return new ExecutionContext(player, values::get);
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
      return new ExecutionContext(null, arguments);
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

   /** M43d: the player who gets what is sent: the one it runs for, unless the action says {@code to}. */
   public Player receiver() {
      return this.receiver;
   }

   /** Value of the named argument, or "" when it is missing. */
   public String argument(String name) {
      String value = this.known(name);
      return value == null ? "" : value;
   }

   /** M43e: the same, but null when it is missing. */
   public String known(String name) {
      return this.over.containsKey(name) ? this.over.get(name) : this.arguments.apply(name);
   }

   /** Returns the same context with temporary variables layered over the existing trigger/command variables. */
   public ExecutionContext withValues(Map<String, String> values) {
      if (values == null || values.isEmpty()) {
         return this;
      }

      Map<String, String> all = new java.util.HashMap<>(this.over);
      all.putAll(values);
      return new ExecutionContext(this.player, this.receiver, this.arguments, all, this.chain, this.origin, null);
   }

   /**
    * Formats the authored template first, then inserts placeholder values as literal text components. User-provided
    * arguments and names can therefore never activate Legacy/MiniMessage formatting in the value being substituted.
    */
   public Component format(String template, List<CommandParameter> parameters) {
      Component known = this.texts == null || template == null ? null : this.texts.get(template);
      if (known == null) {
         known = this.format(template, this.valuesIn(template, parameters));
         if (this.texts != null && template != null) {
            this.texts.put(template, known);
         }
      }

      return known;
   }

   /** The arguments and placeholders in the template, each token as it is written there with the value it has now. */
   public Map<String, String> valuesIn(String template, List<CommandParameter> parameters) {
      Map<String, String> values = new java.util.LinkedHashMap<>();
      if (template != null && template.indexOf('%') >= 0) {
         for (CommandParameter parameter : parameters) {
            String token = "%" + parameter.name + "%";
            if (template.contains(token)) {
               values.putIfAbsent(token, this.argument(parameter.name));
            }
         }

         Usefuls.placeholders().valuesIn(template, this.player).forEach(values::putIfAbsent);
      }

      return values;
   }

   /** As {@link #format(String, List)}, with values that were read before. */
   public Component format(String template, Map<String, String> values) {
      // M33d: for the player, another plugin's tags (MiniPlaceholders) are resolved too; values still go in as literal text
      return MessageFormatParser.filled(Usefuls.serializeColours(template, this.player, values), values);
   }

   /** As {@link #format}, for a place that shows one text (a title, the action bar): no more of it than the player's client reads. */
   public Component shown(String template, List<CommandParameter> parameters) {
      return com.bachcter.velocityconduit.util.SafeText.fit(this.format(template, parameters), this.receiver);
   }

   /**
    * The template with every {@code %parameter%} and built-in placeholder filled in one pass (M27b): a value is put in
    * as it is and never searched for tokens again, so a player who types {@code %proxy_virtual_host%} as an argument
    * gets those characters, not the value. Control characters are dropped from every value.
    */
   public String fill(String template, List<CommandParameter> parameters) {
      return this.fill(template, parameters, false).text();
   }

   /**
    * A line for the proxy console (M27c): like {@link #fill}, but a value that comes from the player (a typed argument,
    * what the client sends, a player variable) must not contain whitespace, which would add arguments to the console's
    * command. The one exception is a {@code greedy_string} parameter (or a command trigger's {@code %command_args%})
    * that ends the template: free text the owner asked for. {@link Filled#refused()} names the token that was refused.
    */
   public Filled fillConsole(String template, List<CommandParameter> parameters) {
      return this.fill(template, parameters, true);
   }

   /** A filled line; {@code refused} is the first token whose value a console line may not take, or null. */
   public record Filled(String text, String refused) {
   }

   /**
    * M31: fills only a command's own {@code %parameter%} tokens with the given values, by the rules {@link #fill} and
    * {@link #fillConsole} use for them (control characters dropped; for a console line, a value with whitespace is
    * refused unless it is a {@code greedy_string} that ends the line). Every other placeholder is left as written: the
    * dry run reads nothing from the proxy.
    */
   public static Filled fillArguments(String template, List<CommandParameter> parameters, Function<String, String> values, boolean console) {
      if (template == null || template.indexOf('%') < 0 || parameters == null || parameters.isEmpty()) {
         return new Filled(template, null);
      }
      Map<String, CommandParameter> byToken = new java.util.LinkedHashMap<>();
      for (CommandParameter parameter : parameters) {
         if (parameter != null && parameter.name != null && !parameter.name.isEmpty()) {
            byToken.putIfAbsent("%" + parameter.name + "%", parameter);
         }
      }
      if (byToken.isEmpty()) {
         return new Filled(template, null);
      }
      String alternatives = String.join("|", byToken.keySet().stream().sorted((a, b) -> b.length() - a.length())
         .map(java.util.regex.Pattern::quote).toList());
      java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(alternatives).matcher(template);
      StringBuilder out = new StringBuilder();
      String refused = null;
      int last = 0;
      while (matcher.find()) {
         CommandParameter parameter = byToken.get(matcher.group());
         String raw = values.apply(parameter.name);
         String value = withoutControlCharacters(raw == null ? "" : raw);
         String type = parameter.type == null ? "" : parameter.type.replace("?", "").trim();
         boolean freeText = template.substring(matcher.end()).isBlank() && type.equalsIgnoreCase("greedy_string");
         if (console && !freeText && refused == null && hasWhitespace(value)) {
            refused = matcher.group();
         }
         out.append(template, last, matcher.start()).append(value);
         last = matcher.end();
      }
      out.append(template, last, template.length());
      return new Filled(out.toString(), refused);
   }

   /** Trigger values that come from what the player typed or the client sent; the other trigger values are the proxy's. */
   private static final java.util.Set<String> PLAYER_TRIGGER_VALUES = java.util.Set.of("command_args", "failed_command", "previous_locale",
      // M33g: what staff typed into LibertyBans (a reason, the target's name) may hold anything
      "punish_reason", "punished_name",
      // M38c: a voting site passes on whatever name was typed there
      "vote_player", "vote_site",
      // M43e: what a player wrote, what their game holds, what a server's plugin says (it may well pass on a player's words), what was typed as an address
      "chat_message", "cookie_value", "plugin_data", "plugin_data_1", "plugin_data_2", "plugin_data_3", "plugin_data_4", "plugin_data_5", "hostname");

   private Filled fill(String template, List<CommandParameter> parameters, boolean console) {
      if (template == null || template.indexOf('%') < 0) {
         return new Filled(template, null);
      }
      Map<String, CommandParameter> byToken = new java.util.LinkedHashMap<>();
      for (CommandParameter parameter : parameters) {
         if (parameter != null && parameter.name != null && !parameter.name.isEmpty()) {
            byToken.putIfAbsent("%" + parameter.name + "%", parameter);
         }
      }
      StringBuilder alternatives = new StringBuilder();
      byToken.keySet().stream().sorted((a, b) -> b.length() - a.length())
         .forEach(token -> alternatives.append(java.util.regex.Pattern.quote(token)).append('|'));
      java.util.regex.Pattern tokens = java.util.regex.Pattern.compile(alternatives + com.bachcter.velocityconduit.registry.PlaceholderRegistry.tokenPattern().pattern());
      com.bachcter.velocityconduit.registry.PlaceholderRegistry registry = Usefuls.placeholders();
      Map<String, String> placeholders = registry.valuesIn(template, this.player);

      java.util.regex.Matcher matcher = tokens.matcher(template);
      StringBuilder out = new StringBuilder();
      String refused = null;
      int last = 0;
      while (matcher.find()) {
         String token = matcher.group();
         CommandParameter parameter = byToken.get(token);
         String value;
         boolean fromPlayer;
         boolean freeText = false;
         if (parameter != null) {
            value = this.argument(parameter.name);
            fromPlayer = !TRIGGER_VALUE_NAMES.contains(parameter.name) || PLAYER_TRIGGER_VALUES.contains(parameter.name);
            String type = parameter.type == null ? "" : parameter.type.replace("?", "").trim();
            freeText = template.substring(matcher.end()).isBlank() && (type.equalsIgnoreCase("greedy_string") || parameter.name.equals("command_args"));
         } else if (placeholders.containsKey(token)) {
            value = placeholders.get(token);
            String name = token.substring(1, token.length() - 1);
            int colon = name.indexOf(':');
            // the client's text, the player's variables and (M32c) another plugin's values: anything may be in them
            fromPlayer = registry.outsideText(colon < 0 ? name : name.substring(0, colon));
         } else {
            continue;
         }
         value = withoutControlCharacters(value);
         if (console && fromPlayer && !freeText && refused == null && hasWhitespace(value)) {
            refused = token;
         }
         out.append(template, last, matcher.start()).append(value);
         last = matcher.end();
      }
      out.append(template, last, template.length());
      return new Filled(out.toString(), refused);
   }

   /** Every trigger value the trigger manager supplies, so a command's own parameters can be told from them. */
   private static final java.util.Set<String> TRIGGER_VALUE_NAMES = triggerValueNames();

   /** M43f: a value that is always the proxy's own, never what a player wrote; nothing else may have its name. */
   static boolean isProxyValue(String name) {
      return TRIGGER_VALUE_NAMES.contains(name) && !PLAYER_TRIGGER_VALUES.contains(name);
   }

   private static java.util.Set<String> triggerValueNames() {
      java.util.Set<String> names = new java.util.HashSet<>();
      for (List<CommandParameter> list : List.of(ActionSlotRegistry.TRIGGER_VARIABLES, ActionSlotRegistry.PROXY_TRIGGER_VARIABLES, ActionSlotRegistry.FAILURE_VARIABLES)) {
         for (CommandParameter parameter : list) {
            names.add(parameter.name);
         }
      }
      return java.util.Set.copyOf(names);
   }

   static String withoutControlCharacters(String value) {
      if (value == null || value.isEmpty()) {
         return "";
      }
      StringBuilder out = new StringBuilder(value.length());
      value.codePoints().filter(c -> !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT || c == 0x200D)
         .forEach(out::appendCodePoint);
      return out.toString();
   }

   static boolean hasWhitespace(String value) {
      return value != null && value.codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
   }
}
