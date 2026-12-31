package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.actions.ActionParser.ActionLocation;
import com.bachcter.velocityconduit.backend.ServerLines;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.OwnLogs;
import com.bachcter.velocityconduit.util.Problems;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;

/** M43d: the plain actions of that milestone: what they are called, which fields they have, and how they are read. {@link FlowParser} has those that hold other actions. */
final class PlainParser {
   private static final Set<ActionTypeRegistry.Scope> EVERYWHERE = EnumSet.allOf(ActionTypeRegistry.Scope.class);

   private PlainParser() {
   }

   static void register(ActionTypeRegistry.Builder builder) {
      builder.add(new ActionTypeRegistry.Type("stop_sound", EVERYWHERE,
         List.of(ActionTypeRegistry.Field.optional("sound", "Minecraft sound id of the one that stops; without it, every sound").inSummary()),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> stopSound(fields, at, problems))
         .shown("Stop a sound", "Stops one sound the player hears, or all of them.")
         .withExample("- type: stop_sound\n  sound: music_disc.cat").addressed());
      builder.add(new ActionTypeRegistry.Type("clear_chat", EVERYWHERE,
         List.of(ActionTypeRegistry.Field.optional("lines", "how many empty lines (default 100: as many as a client keeps)").of(FieldKind.NUMBER)),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> clearChat(fields, at, problems))
         .shown("Clear the chat", "Pushes what stands in the player's chat out of sight with empty lines.")
         .withExample("- type: clear_chat").addressed());
      builder.add(new ActionTypeRegistry.Type("clear_bossbar", EVERYWHERE, List.of(),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> new ClearBossbarAction())
         .shown("Clear the boss bars", "Takes away the boss bars VelocityConduit shows the player, also those of animations.")
         .withExample("- type: clear_bossbar").addressed());
      builder.add(new ActionTypeRegistry.Type("suggestions", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("words", "words the chat offers with Tab (placeholders allowed)").withPlaceholders().of(FieldKind.STRING_LIST).inSummary(),
            ActionTypeRegistry.Field.optional("op", "set (default), add or remove").offering(FieldOffer.SET_ADD_REMOVE)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> suggestions(fields, parameters, at, problems))
         .shown("Words for the chat", "Sets the words the player's chat offers with Tab, adds some, or takes some away (Minecraft 1.19.1 and newer).")
         .withExample("- type: suggestions\n  words: [\":heart:\", \":star:\", \"gg\"]\n  op: add").addressed());
      builder.add(new ActionTypeRegistry.Type("server_links", EVERYWHERE,
         List.of(ActionTypeRegistry.Field.required("links", "one link a line: Website | https://example.com. A label such as website, support, news or bug_report is shown in the player's language").of(FieldKind.MULTILINE_TEXT).playerText()),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> serverLinks(fields, parameters, at, problems))
         .shown("Links in the pause menu", "Sets the links under 'Server Links' in the player's pause menu (Minecraft 1.21 and newer).")
         .withExample("- type: server_links\n  links:\n    - \"website | https://example.com\"\n    - \"<aqua>Our Discord | https://example.com/discord\"").addressed());
      builder.add(new ActionTypeRegistry.Type("set_cookie", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("key", "the cookie's name, e.g. mynetwork:origin").inSummary(),
            ActionTypeRegistry.Field.required("value", "the text to store (placeholders allowed)").withPlaceholders().inSummary("= ")
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> setCookie(fields, parameters, at, problems))
         .shown("Set a cookie", "Stores a short text in the player's game until they close it. After a transfer the other network can read it (Minecraft 1.20.5 and newer).")
         .withExample("- type: set_cookie\n  key: \"mynetwork:origin\"\n  value: \"%server_name%\"").addressed());
      builder.add(new ActionTypeRegistry.Type("set_global", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("name", "the variable: lower case letters, digits and _").inSummary(),
            ActionTypeRegistry.Field.optional("value", "the value to store, or the number to add (placeholders allowed)").withPlaceholders().inSummary("= "),
            ActionTypeRegistry.Field.optional("op", "set (default), add or remove").offering(FieldOffer.SET_ADD_REMOVE)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> setGlobal(fields, parameters, proxyWide, at, problems))
         .shown("Set a network variable", "Stores a value for the whole network under a name, adds to a number, or removes it. Every text can show it with %global:name%.")
         .withExample("- type: set_global\n  name: total_votes\n  op: add\n  value: 1"));
      builder.add(new ActionTypeRegistry.Type("log", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("message", "the line to write (placeholders allowed)").withPlaceholders().of(FieldKind.MULTILINE_TEXT).inSummary(),
            ActionTypeRegistry.Field.optional("file", "a file of its own, logs/NAME.log in the plugin's folder; without it, the console")
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> log(fields, parameters, proxyWide, at, problems))
         .shown("Write to a log", "Writes a line to the proxy's console, or with the date and time into a file of its own.")
         .withExample("- type: log\n  message: \"%player_name% asked for help on %server_name%\"\n  file: help"));
      builder.add(new ActionTypeRegistry.Type("server_command", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("command", "console command text (no leading '/')").withPlaceholders().inSummary(),
            ActionTypeRegistry.Field.optional("server", "the server that runs it (placeholders allowed); without it, the one the player is on").withPlaceholders().inSummary("-> ").offering(FieldOffer.SERVERS)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> serverCommand(fields, parameters, proxyWide, at, problems))
         .shown("Command on a server", "Runs a command on the console of a server behind the proxy. VelocityConduit has to be in that server's plugins folder too (Paper, Folia, Spigot and their forks).")
         .withExample("- type: server_command\n  server: survival\n  command: \"give %player_name% diamond 3\"").awaited());
      builder.add(new ActionTypeRegistry.Type("plugin_message", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("channel", "the channel the other plugin listens to, e.g. myplugin:main").inSummary(),
            ActionTypeRegistry.Field.required("data", "what is sent: each line is one text (placeholders allowed)").withPlaceholders().of(FieldKind.MULTILINE_TEXT),
            ActionTypeRegistry.Field.optional("server", "the server it goes to; somebody has to be there. Without it, the one the player is on").withPlaceholders().inSummary("-> ").offering(FieldOffer.SERVERS),
            ActionTypeRegistry.Field.optional("format", "texts (default): each line as a plugin reads it with readUTF; raw: the text as it is").offering(FieldOffer.of("texts", "One text for each line", "raw", "The text as it is"))
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> pluginMessage(fields, parameters, proxyWide, at, problems))
         .shown("Message to a plugin", "Sends a plugin message to a server behind the proxy, for a plugin there that listens to its channel.")
         .withExample("- type: plugin_message\n  channel: \"myplugin:main\"\n  data:\n    - open-menu\n    - \"%player_name%\""));
      builder.add(new ActionTypeRegistry.Type("add_server", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("name", "the server's name on the proxy (placeholders allowed)").withPlaceholders().inSummary(),
            ActionTypeRegistry.Field.required("address", "its address and port, e.g. 10.0.0.5:25566").withPlaceholders().inSummary("= ")
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> serverList(fields, parameters, proxyWide, true, at, problems))
         .shown("Add a server", "Makes a server known to the proxy until it restarts. velocity.toml stays as it is.")
         .withExample("- type: add_server\n  name: event\n  address: \"10.0.0.5:25566\""));
      builder.add(new ActionTypeRegistry.Type("remove_server", EVERYWHERE,
         List.of(ActionTypeRegistry.Field.required("name", "the server's name on the proxy (placeholders allowed)").withPlaceholders().inSummary()),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> serverList(fields, parameters, proxyWide, false, at, problems))
         .shown("Remove a server", "Makes the proxy forget a server until it restarts. Players who are on it stay there. velocity.toml stays as it is.")
         .withExample("- type: remove_server\n  name: event"));
      builder.add(new ActionTypeRegistry.Type("motd", EnumSet.of(ActionTypeRegistry.Scope.PROXY_TRIGGER),
         List.of(
            ActionTypeRegistry.Field.optional("text", "the two lines under the network's name (placeholders of the network allowed)").of(FieldKind.MULTILINE_TEXT).playerText().inSummary(),
            ActionTypeRegistry.Field.optional("players", "the number of players shown: a number, +5 for five more than there are, or hidden").withPlaceholders().inSummary("players "),
            ActionTypeRegistry.Field.optional("max", "the number behind it: a number, or +1 for one more than the players shown").withPlaceholders().inSummary("of "),
            ActionTypeRegistry.Field.optional("hover", "the lines shown when the mouse is over the number").of(FieldKind.MULTILINE_TEXT).playerText(),
            ActionTypeRegistry.Field.optional("version", "a short text where the number would be; the game marks the network as another version then, but players can still join").playerText().inSummary()
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> motd(fields, parameters, at, problems))
         .withPreview("motd", true)
         .shown("Entry in the server list", "Says what a game shows for the network in its server list. Only in a trigger with 'on: server_list'; what you leave out stays as the proxy has it.")
         .withExample("- type: motd\n  text:\n    - \"<gold><bold>My Network</bold> <gray>since 2015\"\n    - \"<white>%proxy_total_players% are playing right now\"\n  max: \"+1\"\n  hover:\n    - \"<yellow>Survival, SkyBlock, Minigames\"\n    - \"<gray>example.com\""));
   }

   private static Action motd(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String text = lines(fields, "text", at, problems);
      String hover = lines(fields, "hover", at, problems);
      String version = ActionParser.optionalText(fields, "version", at, problems);
      String players = ActionParser.optionalText(fields, "players", at, problems);
      String max = ActionParser.optionalText(fields, "max", at, problems);
      if (text == null && hover == null && version == null && players == null && max == null) {
         problems.error(at.where(), Text.of("diag.actionParser.motdEmpty"), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, "text"));
         return null;
      }

      for (String key : List.of("players", "max")) {
         String count = key.equals("players") ? players : max;
         if (count != null && count.indexOf('%') < 0 && !MotdAction.COUNT.matcher(count.trim()).matches() && !(key.equals("players") && MotdAction.HIDDEN.equalsIgnoreCase(count.trim()))) {
            invalid(key, Text.of(key.equals("players") ? "diag.actionParser.motdPlayers" : "diag.actionParser.motdMax", "value", count), at, problems);
            return null;
         }
      }

      if (text != null && text.lines().count() > MotdAction.LINES) {
         problems.warn(at.where(), Text.of("diag.actionParser.motdLines", "count", text.lines().count()), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "text"));
      }

      MotdAction action = new MotdAction(text, players, max, hover == null ? null : hover.lines().toList(), version, parameters);
      for (String one : action.texts()) {
         forProxy(one, "text", true, at, problems);
         CommandValidator.warnUnknownPlaceholders(one, parameters, "text", at.where(), problems);
      }

      return action;
   }

   /** Lines below each other or as a list, empty ones too; null when there are none. */
   private static String lines(Map<String, Object> fields, String key, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         return null;
      }

      String text = raw instanceof List<?> list ? list.stream().map(line -> line == null ? "" : String.valueOf(line)).collect(java.util.stream.Collectors.joining("\n")) : ActionParser.optionalText(fields, key, at, problems);
      return text == null || text.isBlank() ? null : text.stripTrailing();
   }

   private static Action stopSound(Map<String, Object> fields, ActionLocation at, Problems problems) {
      String sound = ActionParser.optionalText(fields, "sound", at, problems);
      return sound == null ? new StopSoundAction(null) : ActionParser.soundId(sound, "sound", at, problems) == null ? null : new StopSoundAction(sound);
   }

   private static Action clearChat(Map<String, Object> fields, ActionLocation at, Problems problems) {
      return new ClearChatAction((int)ActionParser.decimal(fields, "lines", ClearChatAction.LINES, 1, ClearChatAction.MOST, at, problems));
   }

   private static Action suggestions(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      List<String> words = list(fields, "words", at, problems);
      String op = ActionParser.optionalText(fields, "op", at, problems);
      SuggestionsAction.Op what = op == null ? SuggestionsAction.Op.SET : switch (op.trim().toLowerCase(Locale.ROOT)) {
         case "set" -> SuggestionsAction.Op.SET;
         case "add" -> SuggestionsAction.Op.ADD;
         case "remove" -> SuggestionsAction.Op.REMOVE;
         default -> null;
      };
      if (what == null) {
         invalid("op", Text.of("diag.playerVars.badOp", "op", op), at, problems);
      }

      if (words == null || what == null) {
         return null;
      }

      words.forEach(word -> CommandValidator.warnUnknownPlaceholders(word, parameters, "words", at.where(), problems));
      return new SuggestionsAction(words, what, parameters);
   }

   private static Action serverLinks(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      List<String> lines = list(fields, "links", at, problems);
      if (lines == null) {
         return null;
      }

      List<ServerLinksAction.Link> links = new ArrayList<>();
      for (String line : lines) {
         ServerLinksAction.Link link = ServerLinksAction.Link.read(line);
         if (link == null || link.url().indexOf('%') < 0 && !ServerLinksAction.isAddress(link.url())) {
            invalid("links", Text.of("diag.actionParser.badLink", "line", line), at, problems);
            return null;
         }

         CommandValidator.warnUnknownPlaceholders(line, parameters, "links", at.where(), problems);
         links.add(link);
      }

      return new ServerLinksAction(links, parameters);
   }

   private static Action setCookie(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String key = ActionParser.requiredText(fields, "key", false, at, problems);
      String value = ActionParser.requiredText(fields, "value", true, at, problems);
      if (key == null || value == null) {
         return null;
      }

      Key name;
      try {
         name = key.indexOf(':') < 0 ? null : Key.key(key.trim());
      } catch (InvalidKeyException e) {
         name = null;
      }

      if (name == null) {
         invalid("key", Text.of("diag.actionParser.badCookieKey", "key", key), at, problems);
         return null;
      }

      if (value.getBytes(StandardCharsets.UTF_8).length > SetCookieAction.MOST_BYTES) {
         invalid("value", Text.of("runtime.setCookie.tooLong", "max", SetCookieAction.MOST_BYTES), at, problems);
         return null;
      }

      CommandValidator.warnUnknownPlaceholders(value, parameters, "value", at.where(), problems);
      return new SetCookieAction(name, value, parameters);
   }

   private static Action setGlobal(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      return ActionParser.parseSetVar(fields, parameters, at, problems) instanceof SetVarAction read
         ? new SetGlobalAction(read.name(), read.op(), forProxy(read.value(), "value", proxyWide, at, problems), parameters) : null;
   }

   private static Action log(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      String message = ActionParser.requiredText(fields, "message", true, at, problems);
      String file = ActionParser.optionalText(fields, "file", at, problems);
      if (file != null) {
         file = file.trim().toLowerCase(Locale.ROOT);
         file = file.endsWith(".log") ? file.substring(0, file.length() - 4) : file;
         if (!OwnLogs.NAME.matcher(file).matches()) {
            invalid("file", Text.of("diag.actionParser.badLogFile", "file", file), at, problems);
            return null;
         }
      }

      if (message == null) {
         return null;
      }

      forProxy(message, "message", proxyWide, at, problems);
      CommandValidator.warnUnknownPlaceholders(message, parameters, "message", at.where(), problems);
      return new LogAction(message, file, parameters);
   }

   private static Action serverCommand(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      String command = ActionParser.requiredText(fields, "command", false, at, problems);
      Server server = server(fields, parameters, proxyWide, "server_command", at, problems);
      if (command == null || server == null) {
         return null;
      }

      if (command.getBytes(StandardCharsets.UTF_8).length > ServerLines.LONGEST) {
         invalid("command", Text.of("runtime.serverCommand.tooLong", "max", ServerLines.LONGEST), at, problems);
         return null;
      }

      forProxy(command, "command", proxyWide, at, problems);
      CommandValidator.warnUnknownPlaceholders(command, parameters, "command", at.where(), problems);
      CommandValidator.warnConsoleValues(command, parameters, "command", at.where(), problems);
      return new ServerCommandAction(server.name(), command, parameters);
   }

   private static Action pluginMessage(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      String channel = ActionParser.requiredText(fields, "channel", false, at, problems);
      List<String> data = list(fields, "data", at, problems);
      String format = ActionParser.optionalText(fields, "format", at, problems);
      Server server = server(fields, parameters, proxyWide, "plugin_message", at, problems);
      if (format != null && !format.equalsIgnoreCase("texts") && !format.equalsIgnoreCase("raw")) {
         invalid("format", Text.of("diag.actionParser.badDataFormat", "format", format), at, problems);
         return null;
      }

      if (channel == null || data == null || server == null) {
         return null;
      }

      try {
         PluginMessageAction.channel(channel.trim());
      } catch (IllegalArgumentException e) {
         invalid("channel", Text.of("diag.actionParser.badChannel", "channel", channel), at, problems);
         return null;
      }

      for (String line : data) {
         forProxy(line, "data", proxyWide, at, problems);
         CommandValidator.warnUnknownPlaceholders(line, parameters, "data", at.where(), problems);
      }

      return new PluginMessageAction(channel.trim(), data, "raw".equalsIgnoreCase(format), server.name(), parameters);
   }

   private static Action serverList(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, boolean adds, ActionLocation at, Problems problems) {
      String name = ActionParser.requiredText(fields, "name", false, at, problems);
      String address = adds ? ActionParser.requiredText(fields, "address", false, at, problems) : null;
      if (name == null || adds && address == null) {
         return null;
      }

      if (address != null && address.indexOf('%') < 0 && ServerListAction.address(address) == null) {
         invalid("address", Text.of("diag.actionParser.badAddress", "address", address), at, problems);
         return null;
      }

      for (String key : adds ? List.of("name", "address") : List.of("name")) {
         String text = key.equals("name") ? name : address;
         forProxy(text, key, proxyWide, at, problems);
         CommandValidator.warnUnknownPlaceholders(text, parameters, key, at.where(), problems);
      }

      return new ServerListAction(name, address, parameters);
   }

   /** @param name null for the server the player is on */
   private record Server(String name) {
   }

   /** The {@code server} field; null after saying what is wrong with it. */
   private static Server server(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, String type, ActionLocation at, Problems problems) {
      String server = ActionParser.optionalText(fields, "server", at, problems);
      if (server == null) {
         if (proxyWide) {
            problems.error(at.where(), Text.of("diag.actionParser.needsServer", "type", type), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, "server"));
            return null;
         }

         return new Server(null);
      }

      forProxy(server, "server", proxyWide, at, problems);
      CommandValidator.warnUnknownPlaceholders(server, parameters, "server", at.where(), problems);
      return new Server(server);
   }

   private static String forProxy(String text, String key, boolean proxyWide, ActionLocation at, Problems problems) {
      if (proxyWide && text != null) {
         CommandValidator.rejectPlayerPlaceholders(text, key, at.where(), problems);
      }

      return text;
   }

   /** Texts one below the other, or as a list; null after saying that there are none. */
   private static List<String> list(Map<String, Object> fields, String key, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      List<String> lines = new ArrayList<>();
      for (Object one : raw instanceof List<?> many ? many : raw == null ? List.of() : List.of(raw)) {
         String text = ActionParser.scalar(one);
         if (text == null) {
            invalid(key, Text.of("diag.actionParser.fieldText", "key", key), at, problems);
            return null;
         }

         text.lines().filter(line -> !line.isBlank()).forEach(lines::add);
      }

      if (lines.isEmpty()) {
         problems.error(at.where(), Text.of("diag.actionParser.missingRequiredField", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, key));
         return null;
      }

      return lines;
   }

   private static void invalid(String key, Text text, ActionLocation at, Problems problems) {
      problems.error(at.where(), text, at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
   }
}
