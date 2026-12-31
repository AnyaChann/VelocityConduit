package com.bachcter.velocityconduit.types;

import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.FindPlayerAction;
import com.bachcter.velocityconduit.actions.ListPlayersAction;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.actions.ReplyAction;
import com.bachcter.velocityconduit.actions.ServerChoice;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.types.commands.BroadcastCommand;
import com.bachcter.velocityconduit.types.commands.ConsoleCommand;
import com.bachcter.velocityconduit.types.commands.MessageOtherPlayerCommand;
import com.bachcter.velocityconduit.types.commands.MessageSelfCommand;
import com.bachcter.velocityconduit.types.commands.SequenceCommand;
import com.bachcter.velocityconduit.types.commands.ServerCommand;
import com.bachcter.velocityconduit.types.commands.AliasCommand;
import com.bachcter.velocityconduit.types.commands.BlockCommand;
import com.bachcter.velocityconduit.types.commands.FindCommand;
import com.bachcter.velocityconduit.types.commands.ListCommand;
import com.bachcter.velocityconduit.types.commands.ReplyCommand;
import com.bachcter.velocityconduit.types.commands.ToggleCommand;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Turns one command section of the config into a command object. Pure: it does not touch Velocity and it never
 * throws on bad input; every problem goes into the {@link Problems} collector.
 */
public final class CommandFactory {
   /** M43c: the other ways to type a command, each with what it does. */
   public static final String USAGES = "usages";
   /** M43c: what can be typed for one of them. */
   public static final String ARGUMENTS = "arguments";
   /** M43c: what a command is that has actions and says no {@code type}. */
   public static final String WITH_ACTIONS = "sequence";
   /** M43c: a command, its subcommands, theirs …: so many words may follow the command's name. */
   public static final int MAX_LEVELS = 8;
   /** What one way to type a command may say. */
   private static final Set<String> USAGE_KEYS = Set.of(ARGUMENTS, "permission", "conditions", "refused", "missing", "cooldown", "once", "max_times",
      "confirm", "warmup", "sound", "enabled", "type");

   private CommandFactory() {
   }

   /**
    * @return null if the command is invalid (errors reported), a disabled instance if it is disabled, otherwise the
    *         fully built command
    */
   public static BaseCommand create(String name, Section section, String where, Problems problems) {
      return create(RegistrySet.builtIns().build(), name, section, where, problems);
   }

   /** Creates a command against the registries of {@code registries}; production passes the plugin's own set. */
   public static BaseCommand create(RegistrySet registries, String name, Section section, String where, Problems problems) {
      return create(registries, name, section, null, where, problems);
   }

   /**
    * @param command M43c: the command it is a way to type, or null for a command and a subcommand
    */
   private static BaseCommand create(RegistrySet registries, String name, Section section, BaseCommand command, String where, Problems problems) {
      CommandTypeRegistry registry = registries.commands();
      int errorsBefore = problems.errors(); // the shared fields count too: a cooldown that cannot be read stops the command
      BaseCommand base = BaseCommand.from(registry, name, section, where, problems, command);
      if (base == null || !base.isEnabled()) {
         return base;
      }

      CommandTypeRegistry.Type type = registry.find(base.typeId);
      boolean ways = command == null && section.contains(USAGES);
      // a command that is only there for its other ways and its subcommands does nothing by itself
      boolean idle = WITH_ACTIONS.equals(base.typeId) && !section.contains("actions") && (ways || command == null && section.isSection("subcommands"));
      BaseCommand result = idle ? base : type == null ? null : type.handler().build(name, section, base, registries, where, problems);
      if (result != null && result.typeId == null) {
         // each type builds its own subclass from the base; keep the id it was read as (M32a: the API shows it)
         result.typeId = base.typeId;
      }
      if (result != null) {
         result.cooldownMillis = base.cooldownMillis;
         result.idle = idle;
         result.owner = command;
         result.rules = rules(registries, name, section, base, where, problems);
         if (command != null) {
            result.rules = result.rules.within(command.rules);
            result.sound = result.sound == null ? command.sound : result.sound;
         } else if (ways) {
            result.usages = usages(registries, result, section.get(USAGES), where, problems);
         }
      }

      return problems.errors() > errorsBefore ? null : result;
   }

   /** M43c: what a command asks before it runs, and what follows a failure. */
   private static CommandRules rules(RegistrySet registries, String name, Section section, BaseCommand base, String where, Problems problems) {
      Condition condition = section.contains("conditions")
         ? ConditionParser.parse(section.get("conditions"), where, problems, registries.conditions()) : Condition.ALWAYS;
      String refused = said(section, "refused", where, problems);
      String missing = null;
      if (section.contains("missing")) {
         Boolean usage = CommandValidator.toBoolean(section.get("missing"));
         missing = usage == null ? said(section, "missing", where, problems) : usage ? "" : null;
      }

      for (String text : new String[] {refused, missing}) {
         if (text != null) {
            CommandValidator.warnUnknownPlaceholders(text, with(base.parameters, USAGE), text.equals(refused) ? "refused" : "missing", where, problems);
         }
      }

      return new CommandRules(condition == null ? Condition.ALWAYS : condition, refused, missing, CommandValidator.maxTimes(section, where, problems),
         CommandValidator.duration(section, "confirm", where, problems), CommandValidator.duration(section, "warmup", where, problems),
         handler(registries, ActionSlotRegistry.COMMAND_ON_FAILURE, name, section, base, where, problems),
         handler(registries, ActionSlotRegistry.COMMAND_ON_ERROR, name, section, base, where, problems));
   }

   /** What {@code missing} can use beside the values of every text: how the command is typed, a line for each way. */
   public static final CommandParameter USAGE = new CommandParameter("usage", "string");

   private static List<CommandParameter> with(List<CommandParameter> parameters, CommandParameter... more) {
      List<CommandParameter> all = new ArrayList<>(parameters);
      all.addAll(List.of(more));
      return all;
   }

   /** A text for the player, or null when the field is not there. */
   private static String said(Section section, String field, String where, Problems problems) {
      if (!section.contains(field)) {
         return null;
      }

      String text = CommandValidator.text(section, field, true, where, problems);
      return text != null && validateMessageFormat(text, field, where, problems) ? text : null;
   }

   private static ActionSequence handler(RegistrySet registries, String slotId, String name, Section section, BaseCommand base, String where, Problems problems) {
      ActionSlotRegistry.Slot slot = registries.slots().find(slotId);
      Object raw = slot == null ? null : section.get(slot.key());
      if (raw == null) {
         return null;
      }

      String at = where + " > " + slot.key();
      if (!(raw instanceof List<?> entries)) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerFactory.fieldListActions", "key", slot.key()), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_LIST, slot.key()));
         return null;
      }

      List<CommandParameter> values = new ArrayList<>(base.parameters);
      values.addAll(slot.variables(false));
      return ActionParser.parse(name + " > " + slot.key(), entries, values, at, problems, slot.allowRunTrigger(), List.of(), false, registries.actions(), slot.key());
   }

   /** M43c: the line of a way to type a command, for {@code command:} of the thing it becomes; null after an error. */
   static String usageLine(BaseCommand command, Section section, String where, Problems problems) {
      Object raw = section.get(ARGUMENTS);
      if (raw != null && !(raw instanceof String)) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.fieldText", "key", ARGUMENTS), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_TEXT, ARGUMENTS));
         return null;
      }

      String line = raw == null ? "" : ((String)raw).trim();
      String rest = line.replaceAll("\\[[^\\]]*\\]", " ").trim();
      if (!rest.isEmpty()) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.usages.words", "words", rest), Diagnostic.command(Diagnostic.Codes.COMMAND_EXTRA_WORDS, ARGUMENTS));
         return null;
      }

      return line;
   }

   /** M43c: the other ways to type a command. One with an error is left out and stops the command, as an error in an action does. */
   private static List<BaseCommand> usages(RegistrySet registries, BaseCommand command, Object raw, String where, Problems problems) {
      if (!(raw instanceof List<?> entries)) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.usages.list"), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_LIST, USAGES));
         return List.of();
      }

      if (command.type == CommandType.BLOCK) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.usages.blocked"), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, USAGES));
         return List.of();
      }

      Map<Integer, BaseCommand> usages = new LinkedHashMap<>();
      for (int number = 1; number <= entries.size(); number++) {
         String at = where + " > usage " + number;
         try (Problems.PathScope ignored = problems.scope(USAGES + "." + number)) {
            if (!(entries.get(number - 1) instanceof Map<?, ?> fields)) {
               problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.usages.entry"), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_SECTION, ARGUMENTS));
               continue;
            }

            Section section = section(fields);
            BaseCommand usage = create(registries, command.name, section, command, at, problems);
            if (usage != null && usage.isEnabled()) {
               usage.number = number;
               usages.put(number, usage);
               warnUnknown(registries, usage, section, at, problems);
            }
         }
      }

      apart(command, usages, where, problems);
      return List.copyOf(usages.values());
   }

   /** One of the {@code usages} of a command as a section of its own, or null. @param number from 1 */
   public static Section usageSection(Section command, int number) {
      return command.get(USAGES) instanceof List<?> entries && number >= 1 && number <= entries.size() && entries.get(number - 1) instanceof Map<?, ?> fields ? section(fields) : null;
   }

   private static Section section(Map<?, ?> fields) {
      try {
         YamlDocument document = YamlDocument.create(new ByteArrayInputStream(new byte[0]));
         document.set("usage", new LinkedHashMap<>(fields));
         return document.getSection("usage");
      } catch (IOException e) {
         throw new UncheckedIOException(e); // it reads nothing
      }
   }

   private static void warnUnknown(RegistrySet registries, BaseCommand usage, Section section, String where, Problems problems) {
      Set<String> known = new HashSet<>(USAGE_KEYS);
      registries.commands().fieldsOf(usage.typeId).forEach(field -> known.add(field.key()));
      registries.slots().of(ActionSlotRegistry.Owner.COMMAND).forEach(slot -> known.add(slot.key()));
      for (String key : section.getRoutesAsStrings(false)) {
         if (!known.contains(key)) {
            java.util.Optional<String> near = com.bachcter.velocityconduit.util.DidYouMean.nearestField(key, known.stream().filter(one -> !section.contains(one)).sorted().toList());
            problems.warn(where, near.isPresent()
               ? com.bachcter.velocityconduit.i18n.Text.of("diag.triggerFactory.unknownFieldNear", "key", key, "near", near.get())
               : com.bachcter.velocityconduit.i18n.Text.of("diag.triggerFactory.unknownFieldIgnored", "key", key), Diagnostic.command(Diagnostic.Codes.FIELD_UNKNOWN, key));
         }
      }
   }

   /** Every two ways must be told apart by what is typed. */
   private static void apart(BaseCommand command, Map<Integer, BaseCommand> usages, String where, Problems problems) {
      List<Map.Entry<Integer, BaseCommand>> ways = new ArrayList<>();
      if (command.acts()) {
         ways.add(Map.entry(0, command));
      }

      ways.addAll(usages.entrySet());
      for (int i = 0; i < ways.size(); i++) {
         for (int j = i + 1; j < ways.size(); j++) {
            if (CommandWays.clash(ways.get(i).getValue(), ways.get(j).getValue())) {
               String name = "/" + command.path();
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.usages.alike", "one", CommandWays.line(ways.get(i).getValue(), name), "other", CommandWays.line(ways.get(j).getValue(), name)),
                  Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, USAGES + "." + ways.get(j).getKey() + "." + ARGUMENTS));
            }
         }
      }
   }

   /** M43c: a command and its subcommands belong together from now on. A word that is both a choice and a subcommand is an error. */
   public static void join(BaseCommand command, List<BaseCommand> children, String where, Problems problems) {
      command.adopt(children);
      Set<String> names = new HashSet<>();
      for (BaseCommand child : children) {
         names.add(child.name);
         names.addAll(child.aliases);
      }

      Set<String> said = new HashSet<>();
      for (BaseCommand way : CommandWays.of(command)) {
         if (!way.parameters.isEmpty() && (way.acts() || way.owner() != way)) {
            for (String word : way.parameters.get(0).argument().choices()) {
               if (names.contains(word.toLowerCase(Locale.ROOT)) && said.add(word)) {
                  problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.usages.subcommand", "word", word), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, "command"));
               }
            }
         }
      }
   }

   /** M43c: which kind of command a definition is: what its {@code type} says, {@link #WITH_ACTIONS} when it needs none, "" otherwise. */
   public static String typeOf(Section section) {
      if (section == null) {
         return "";
      }

      Object type = section.get("type");
      return type != null ? CommandTypeRegistry.normalise(String.valueOf(type))
         : section.contains("actions") || section.contains(USAGES) || section.contains("subcommands") ? WITH_ACTIONS : "";
   }

   /** The built-in command types, in form order. Their per-type parsing is the former {@code switch} in {@code create}. */
   static void registerBuiltIns(CommandTypeRegistry.Builder builder) {
      builder.add(new CommandTypeRegistry.Type("broadcast", CommandType.BROADCAST,
         List.of(
            FieldSpec.required("message", "text shown to everyone, MiniMessage accepted").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("view_permission", "only players with this permission see the broadcast")
         ),
         (name, section, base, actionTypes, where, problems) -> {
            String message = CommandValidator.text(section, "message", true, where, problems);
            String viewPermission = CommandValidator.optionalText(section, "view_permission", where, problems);
            if (message != null && validateMessageFormat(message, "message", where, problems)) {
               CommandValidator.warnUnknownPlaceholders(message, base.parameters, "message", where, problems);
               return new BroadcastCommand(base, message, viewPermission);
            }

            return null;
         })
         .shown("Broadcast", "Sends one message to every player online, or only to players with a permission.")
         .withExample("alert:\n  type: broadcast\n  command: /alert [message:greedy_string]\n  message: \"<red>[Alert]</red> %message%\"\n  permission: network.alert"));
      builder.add(new CommandTypeRegistry.Type("message_self", CommandType.MESSAGE_SELF,
         List.of(FieldSpec.required("message", "text sent to the player").of(FieldKind.MULTILINE_TEXT).playerText()),
         (name, section, base, actionTypes, where, problems) -> {
            String message = CommandValidator.text(section, "message", true, where, problems);
            if (message != null && validateMessageFormat(message, "message", where, problems)) {
               CommandValidator.warnUnknownPlaceholders(message, base.parameters, "message", where, problems);
               return new MessageSelfCommand(base, message);
            }

            return null;
         })
         .shown("Reply to the player", "Sends a message back to the player who typed the command.")
         .withExample("ping:\n  type: message_self\n  command: /ping\n  message: \"<gray>Your ping is <green>%player_ping%ms\""));
      builder.add(new CommandTypeRegistry.Type("message_other_player", CommandType.MESSAGE_OTHER_PLAYER,
         List.of(
            FieldSpec.required("message", "text sent to the target player; needs a parameter named 'otherPlayer'")
               .of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("sent", "what the player who types it reads, so they see what they wrote").of(FieldKind.MULTILINE_TEXT).playerText()
         ),
         (name, section, base, actionTypes, where, problems) -> {
            String message = CommandValidator.text(section, "message", true, where, problems);
            if (base.parameters.stream().noneMatch(parameter -> parameter.name.equals("otherPlayer"))) {
               problems.error(
                  where,
                  com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.typeMessageOtherPlayerNeeds", "name", name),
                  Diagnostic.command(Diagnostic.Codes.COMMAND_MISSING_PARAMETER, "command")
               );
            }

            if (message != null && validateMessageFormat(message, "message", where, problems)) {
               CommandValidator.warnUnknownPlaceholders(message, base.parameters, "message", where, problems);
               String sent = said(section, "sent", where, problems);
               if (sent != null) {
                  CommandValidator.warnUnknownPlaceholders(sent, base.parameters, "sent", where, problems);
               }
               return new MessageOtherPlayerCommand(base, message, sent);
            }

            return null;
         })
         .shown("Message another player", "Sends a message to the player named by the command's otherPlayer parameter.")
         .withExample("poke:\n  type: message_other_player\n  command: /poke [otherPlayer:player]\n  message: \"<yellow>%player_name% poked you!\""));
      builder.add(new CommandTypeRegistry.Type("sequence", CommandType.SEQUENCE,
         List.of(
            FieldSpec.required("actions", "the ordered action list (see the action builder)").of(FieldKind.ORDERED_LIST),
            FieldSpec.optional(OneAtATime.FIELD, "what happens when the same player uses it again before it is over: together (default), skip, restart or queue")
               .offering(FieldOffer.WHILE_RUNNING),
            FieldSpec.optional("on_failure", "what happens when an action cannot be done, such as a server that is off").of(FieldKind.ORDERED_LIST),
            FieldSpec.optional("on_error", "what happens when an action breaks").of(FieldKind.ORDERED_LIST)
         ),
         (name, section, base, registries, where, problems) -> {
            ActionSlotRegistry.Slot slot = registries.slots().find(ActionSlotRegistry.COMMAND_ACTIONS);
            Object actions = section.get(slot.key());
            OneAtATime.Mode whileRunning = CommandValidator.whileRunning(section, where, problems, Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, OneAtATime.FIELD));
            if (actions == null) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.missingRequiredFieldActions"), Diagnostic.command(Diagnostic.Codes.FIELD_MISSING, "actions"));
            } else if (!(actions instanceof List<?> entries)) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.fieldActionsListActions"), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_LIST, "actions"));
            } else {
               ActionSequence sequence = ActionParser.parse(name, entries, base.parameters, where, problems, slot.allowRunTrigger(), List.of(), false, registries.actions(), slot.key());
               if (sequence != null) {
                  return new SequenceCommand(base, sequence, whileRunning);
               }
            }

            return null;
         }).withCapabilities(CommandTypeRegistry.Capability.ACTION_LIST)
         .shown("Sequence of actions", "Runs a list of actions in order, with delays between them where you want.")
         .withExample("welcome:\n  type: sequence\n  command: /welcome\n  actions:\n    - type: title\n      title: \"<gold>Welcome %player_name%\"\n    - delay: 2s\n    - type: message\n      message: \"<gray>Type /help to get started.\""));
      builder.add(new CommandTypeRegistry.Type("console_command", CommandType.CONSOLE_COMMAND,
         List.of(FieldSpec.required("to-run", "numbered console steps (executes-on/runs-on/command)").of(FieldKind.KEYED_STEP_MAP)),
         (name, section, base, actionTypes, where, problems) -> {
            if (section.get("to-run") == null) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.missingRequiredFieldRun"), Diagnostic.command(Diagnostic.Codes.FIELD_MISSING, "to-run"));
            } else if (!section.isSection("to-run")) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.fieldRunSectionNumberedSteps"), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_SECTION, "to-run"));
            } else {
               List<ConsoleCommandType> steps = ConsoleCommandType.parseSteps(section.getSection("to-run"), where, problems);
               if (steps != null) {
                  for (ConsoleCommandType step : steps) {
                     CommandValidator.warnUnknownPlaceholders(step.getCommand(), base.parameters, "to-run command", where, problems);
                     if (step.getExecutesOn() == ConsoleCommandType.ConsoleExecutesOn.CONSOLE) {
                        CommandValidator.warnConsoleValues(step.getCommand(), base.parameters, "to-run command", where, problems);
                     }
                  }

                  return new ConsoleCommand(base, steps);
               }
            }

            return null;
         }).withCapabilities(CommandTypeRegistry.Capability.STEP_LIST)
         .shown("Console steps", "Runs numbered command steps, as the console or as the player, on the proxy or on the backend.")
         .withExample("hub:\n  type: console_command\n  command: /hub\n  to-run:\n    1:\n      executes-on: console\n      runs-on: velocity\n      command: send %player_name% lobby"));
      builder.add(new CommandTypeRegistry.Type("server", CommandType.SERVER,
         List.of(
            FieldSpec.required("server", "the backend server to send the player to, or several, separated by commas").withPlaceholders().of(FieldKind.STRING_LIST).offering(FieldOffer.SERVERS),
            FieldSpec.optional(ServerChoice.PICK, "which of several servers comes first: first, fewest or random").offering(FieldOffer.PICK),
            FieldSpec.optional("message", "text shown after the player arrives").of(FieldKind.MULTILINE_TEXT).playerText()
         ),
         (name, section, base, registries, where, problems) -> {
            Object server = section.get("server") instanceof List<?> several ? several : CommandValidator.text(section, "server", false, where, problems);
            String message = section.contains("message") ? CommandValidator.text(section, "message", true, where, problems) : null;
            if (server == null) {
               return null;
            }

            ServerChoice target = ServerChoice.read(server, section.get(ServerChoice.PICK), base.parameters, where, problems, key -> Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
            if (target == null) {
               return null;
            }

            if (message != null && !validateMessageFormat(message, "message", where, problems)) {
               return null;
            }

            if (message != null) {
               CommandValidator.warnUnknownPlaceholders(message, base.parameters, "message", where, problems);
            }

            return new ServerCommand(base, target, message);
         })
         .shown("Server shortcut", "Sends the player to a backend server, or to one of several, such as /lobby. If the move fails, the player is told why.")
         .withExample("lobby:\n  type: server\n  command: /lobby\n  aliases: [hub]\n  server: lobby\n  message: \"<green>Welcome back to the lobby\""));
      builder.add(new CommandTypeRegistry.Type("alias", CommandType.ALIAS,
         List.of(FieldSpec.required("runs", "the command it stands for, without '/'; %parameters% pass the arguments on").withPlaceholders()),
         (name, section, base, registries, where, problems) -> {
            String runs = CommandValidator.text(section, "runs", false, where, problems);
            if (runs == null) {
               return null;
            }

            String line = runs.trim().replaceFirst("^/+", "").trim();
            if (line.isEmpty()) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.aliasEmpty"), Diagnostic.command(Diagnostic.Codes.FIELD_EMPTY, "runs"));
               return null;
            }

            // an alias that runs itself (or one of its own names) would loop until the proxy stops it
            String target = (line.contains(" ") ? line.substring(0, line.indexOf(' ')) : line).toLowerCase(Locale.ROOT);
            String own = base.command.trim().replaceFirst("^/+", "").split("\\s+")[0].toLowerCase(Locale.ROOT);
            if (target.equals(own) || base.aliases.stream().anyMatch(alias -> alias.equalsIgnoreCase(target))) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.aliasLoop", "target", target), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, "runs"));
               return null;
            }

            CommandValidator.warnUnknownPlaceholders(line, base.parameters, "runs", where, problems);
            return new AliasCommand(base, line);
         })
         .shown("Alias", "Another name for a command: it runs the command you name as the player, with their own permissions, and passes its arguments on.")
         .withExample("h:\n  type: alias\n  command: /h [home:word?]\n  runs: \"home %home%\""));
      registerPlayerTools(builder);
   }

   /** M43c: what servers ask for most, in a few lines each. */
   private static void registerPlayerTools(CommandTypeRegistry.Builder builder) {
      builder.add(new CommandTypeRegistry.Type("list", CommandType.LIST,
         List.of(
            FieldSpec.required("line", "one player on the list; the placeholders in it are that player's").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("header", "stands above the names; %list_count%, %list_page% and %list_pages% count them").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("empty", "what is said when nobody is on the list").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("server", "only players on this server, or on one of several; without it, the whole network").withPlaceholders().of(FieldKind.STRING_LIST).offering(FieldOffer.SERVERS),
            FieldSpec.optional("with_permission", "only players with this permission, such as staff.member"),
            FieldSpec.optional("per_page", "how many names a page has (default 10)").of(FieldKind.NUMBER)
         ),
         (name, section, base, registries, where, problems) -> {
            int errors = problems.errors();
            List<CommandParameter> known = with(base.parameters, ListPlayersAction.VALUES.toArray(CommandParameter[]::new));
            String line = needed(section, "line", known, where, problems);
            String header = optional(section, "header", known, where, problems);
            String empty = optional(section, "empty", known, where, problems);
            List<String> servers = new ArrayList<>();
            for (Object server : section.get("server") instanceof List<?> several ? several : section.contains("server") ? List.of((Object[])String.valueOf(section.get("server")).split(",")) : List.of()) {
               if (server != null && !String.valueOf(server).isBlank()) {
                  servers.add(String.valueOf(server).trim());
               }
            }

            int perPage = 10;
            if (section.contains("per_page")) {
               String text = String.valueOf(section.get("per_page")).trim();
               perPage = text.matches("\\d{1,3}") ? Integer.parseInt(text) : 0;
               if (perPage < 1 || perPage > MOST_LINES) {
                  problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.perPage", "raw", text, "most", MOST_LINES), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, "per_page"));
               }
            }

            // the page can be typed without a word about it, unless the command has a use for the last argument itself
            CommandParameter last = base.parameters.isEmpty() ? null : base.parameters.get(base.parameters.size() - 1);
            if (base.parameters.stream().noneMatch(parameter -> parameter.name.equals(ListPlayersAction.PAGE)) && (last == null || last.argument().kind() != ArgumentType.Kind.GREEDY_STRING)) {
               base.parameters = with(base.parameters, CommandParameter.from("[" + ListPlayersAction.PAGE + ":number(1-)=1]"));
            }

            return problems.errors() > errors ? null
               : new ListCommand(base, new ListPlayersAction.Look(servers, CommandValidator.optionalText(section, "with_permission", where, problems), header, line, empty, perPage));
         })
         .shown("List of players", "Shows who is online, in pages: everyone, the players of one server, or those with a permission such as the staff. Hidden players are left out.")
         .withExample("staff:\n  type: list\n  command: /staff\n  with_permission: staff.member\n  header: \"<gold>Staff online: %list_count%\"\n  line: \"<gray>- <white>%player_name%</white> on %server_name%\"\n  empty: \"<gray>No staff member is online.\""));
      builder.add(new CommandTypeRegistry.Type("find", CommandType.FIND,
         List.of(
            FieldSpec.required("message", "what is said when the player is online; %found_player% and %found_server% say who and where").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("offline", "what is said when they are not").of(FieldKind.MULTILINE_TEXT).playerText()
         ),
         (name, section, base, registries, where, problems) -> {
            CommandParameter who = base.parameters.stream()
               .filter(parameter -> parameter.argument().kind() == ArgumentType.Kind.PLAYER || parameter.argument().kind() == ArgumentType.Kind.KNOWN_PLAYER)
               .findFirst().orElse(base.parameters.isEmpty() ? null : base.parameters.get(0));
            if (who == null) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.findNeedsPlayer", "name", name), Diagnostic.command(Diagnostic.Codes.COMMAND_MISSING_PARAMETER, "command"));
            }

            List<CommandParameter> known = with(base.parameters, FindPlayerAction.VALUES.toArray(CommandParameter[]::new));
            String message = needed(section, "message", known, where, problems);
            String offline = optional(section, "offline", known, where, problems);
            return who == null || message == null ? null : new FindCommand(base, who.name, message, offline);
         })
         .shown("Find a player", "Says on which server a player is. A hidden player counts as offline.")
         .withExample("find:\n  type: find\n  command: /find [who:player]\n  message: \"<gray><white>%found_player%</white> is on <green>%found_server%\"\n  offline: \"<red>%who% is not online.\""));
      builder.add(new CommandTypeRegistry.Type("reply", CommandType.REPLY,
         List.of(
            FieldSpec.required("message", "text sent to the player of the last private message").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("sent", "what the player who types it reads, so they see what they wrote").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("nobody", "what is said when there is nobody to answer").of(FieldKind.MULTILINE_TEXT).playerText()
         ),
         (name, section, base, registries, where, problems) -> {
            List<CommandParameter> known = with(base.parameters, ReplyAction.OTHER);
            String message = needed(section, "message", known, where, problems);
            String sent = optional(section, "sent", known, where, problems);
            String nobody = optional(section, "nobody", known, where, problems);
            return message == null ? null : new ReplyCommand(base, message, sent, nobody);
         })
         .shown("Answer a message", "Sends a message to the player of the last private message, as /r does. Works together with 'Message another player'.")
         .withExample("r:\n  type: reply\n  command: /r [text:greedy_string]\n  message: \"<gray>[<white>%player_name%</white> to you] %text%\"\n  sent: \"<gray>[you to <white>%otherPlayer%</white>] %text%\""));
      builder.add(new CommandTypeRegistry.Type("toggle", CommandType.TOGGLE,
         List.of(
            FieldSpec.required("variable", "the player variable it turns on and off; conditions and texts can read it"),
            FieldSpec.required("message_on", "what is said when it is on now").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.required("message_off", "what is said when it is off now").of(FieldKind.MULTILINE_TEXT).playerText(),
            FieldSpec.optional("starts_on", "whether it is on for a player who has never used it (default: false)").of(FieldKind.BOOLEAN)
         ),
         (name, section, base, registries, where, problems) -> {
            int errors = problems.errors();
            String variable = CommandValidator.text(section, "variable", false, where, problems);
            if (variable != null && !com.bachcter.velocityconduit.state.PlayerVars.validName(variable.trim())) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.badName", "name", variable), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_NAME, "variable"));
            }

            Boolean startsOn = section.contains("starts_on") ? CommandValidator.toBoolean(section.get("starts_on")) : Boolean.FALSE;
            if (startsOn == null) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.yesOrNo", "key", "starts_on", "raw", section.get("starts_on")), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_BOOLEAN, "starts_on"));
            }

            String on = needed(section, "message_on", base.parameters, where, problems);
            String off = needed(section, "message_off", base.parameters, where, problems);
            return problems.errors() > errors ? null : new ToggleCommand(base, variable.trim(), startsOn, on, off);
         })
         .shown("On and off", "Turns a player variable on and off each time it is typed, such as /alerts. A trigger can then ask for it in its conditions.")
         .withExample("alerts:\n  type: toggle\n  command: /alerts\n  variable: alerts\n  message_on: \"<green>You will see alerts.\"\n  message_off: \"<gray>You will not see alerts any more.\""));
      builder.add(new CommandTypeRegistry.Type("block", CommandType.BLOCK,
         List.of(FieldSpec.optional("message", "what is said to those who may not use it; without it, the game's own words about an unknown command").of(FieldKind.MULTILINE_TEXT).playerText()),
         (name, section, base, registries, where, problems) -> {
            if (!base.parameters.isEmpty()) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.blockTakesNothing"), Diagnostic.command(Diagnostic.Codes.COMMAND_INVALID_PARAMETER, "command"));
               return null;
            }

            int errors = problems.errors();
            String message = optional(section, "message", base.parameters, where, problems);
            return problems.errors() > errors ? null : new BlockCommand(base, message);
         })
         .shown("Block a command", "Hides a command of the network, with its aliases: only players with the permission see it in the suggestions and can run it.")
         .withExample("plugins:\n  type: block\n  command: /plugins\n  aliases: [pl, \"?\", about, version]\n  permission: network.plugins"));
   }

   /** As many lines as the chat of the game keeps. */
   private static final int MOST_LINES = 100;

   private static String needed(Section section, String field, List<CommandParameter> known, String where, Problems problems) {
      String text = CommandValidator.text(section, field, true, where, problems);
      if (text == null || !validateMessageFormat(text, field, where, problems)) {
         return null;
      }

      CommandValidator.warnUnknownPlaceholders(text, known, field, where, problems);
      return text;
   }

   private static String optional(Section section, String field, List<CommandParameter> known, String where, Problems problems) {
      return section.contains(field) ? needed(section, field, known, where, problems) : null;
   }

   private static boolean validateMessageFormat(String message, String field, String where, Problems problems) {
      MessageFormatParser.Detection detection = MessageFormatParser.detect(message);
      if (detection.valid()) return true;
      problems.error(where + " > " + field, detection.text(),
         Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, field));
      return false;
   }

   /** Enabled, valid subcommands of a command, in config order. */
   public static List<BaseCommand> createSubcommands(Section parent, String where, Problems problems) {
      return createSubcommands(RegistrySet.builtIns().build(), parent, where, problems);
   }

   public static List<BaseCommand> createSubcommands(RegistrySet registry, Section parent, String where, Problems problems) {
      return subcommands(registry, parent, 1, where, problems);
   }

   /** @param level how many words follow the command's name */
   private static List<BaseCommand> subcommands(RegistrySet registry, Section parent, int level, String where, Problems problems) {
      if (!parent.contains("subcommands")) {
         return List.of();
      }

      if (level > MAX_LEVELS) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.subcommandsTooDeep", "count", MAX_LEVELS), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, "subcommands"));
         return List.of();
      }

      if (!parent.isSection("subcommands")) {
         problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.subcommandsSectionIgnored"));
         return List.of();
      }

      Section subcommands = parent.getSection("subcommands");
      List<BaseCommand> result = new ArrayList<>();
      Set<String> seen = new HashSet<>();

      for (Object keyObject : subcommands.getKeys()) {
         String key = String.valueOf(keyObject);
         String subWhere = where + " > subcommand " + key;
         // Every problem of this child is addressed as subcommands.<key>[.<field>], the key as stored.
         try (Problems.PathScope ignored = problems.scope("subcommands." + key)) {
            if (!CommandValidator.isValidName(key)) {
               problems.error(subWhere, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.invalidSubcommandNameUseLetters"));
            } else if (!subcommands.isSection(key)) {
               problems.warn(subWhere, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.subcommandDefinitionExpectedSectionIgnored"));
            } else {
               String id = key.toLowerCase(Locale.ROOT);
               if (!seen.add(id)) {
                  problems.warn(subWhere, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.duplicateSubcommandNameIgnored"));
               } else {
                  Section section = subcommands.getSection(key);
                  BaseCommand subcommand = create(registry, id, section, null, subWhere, problems);
                  if (subcommand != null && subcommand.isEnabled()) {
                     if (subcommand.type == CommandType.BLOCK) {
                        problems.error(subWhere, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.blockIsNoSubcommand"), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, "type"));
                        continue;
                     }

                     for (String alias : subcommand.aliases) {
                        if (!seen.add(alias)) {
                           problems.error(subWhere, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.subcommandAliasTaken", "alias", alias), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_ALIAS, "aliases"));
                        }
                     }

                     join(subcommand, subcommands(registry, section, level + 1, subWhere, problems), subWhere, problems);
                     result.add(subcommand);
                  }
               }
            }
         }
      }

      return result;
   }
}
