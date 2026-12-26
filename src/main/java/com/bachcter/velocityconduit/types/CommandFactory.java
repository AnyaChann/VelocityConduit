package com.bachcter.velocityconduit.types;

import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionSequence;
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
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns one command section of the config into a command object. Pure: it does not touch Velocity and it never
 * throws on bad input; every problem goes into the {@link Problems} collector.
 */
public final class CommandFactory {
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
      CommandTypeRegistry registry = registries.commands();
      int errorsBefore = problems.errors(); // the shared fields count too: a cooldown that cannot be read stops the command
      BaseCommand base = BaseCommand.from(registry, name, section, where, problems);
      if (base == null || !base.isEnabled()) {
         return base;
      }

      CommandTypeRegistry.Type type = registry.find(base.typeId);
      BaseCommand result = type == null ? null : type.handler().build(name, section, base, registries, where, problems);
      if (result != null && result.typeId == null) {
         // each type builds its own subclass from the base; keep the id it was read as (M32a: the API shows it)
         result.typeId = base.typeId;
      }
      if (result != null) {
         result.cooldownMillis = base.cooldownMillis;
      }

      return problems.errors() > errorsBefore ? null : result;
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
               .of(FieldKind.MULTILINE_TEXT).playerText()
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
               return new MessageOtherPlayerCommand(base, message);
            }

            return null;
         })
         .shown("Message another player", "Sends a message to the player named by the command's otherPlayer parameter.")
         .withExample("poke:\n  type: message_other_player\n  command: /poke [otherPlayer:player]\n  message: \"<yellow>%player_name% poked you!\""));
      builder.add(new CommandTypeRegistry.Type("sequence", CommandType.SEQUENCE,
         List.of(FieldSpec.required("actions", "the ordered action list (see the action builder)").of(FieldKind.ORDERED_LIST)),
         (name, section, base, registries, where, problems) -> {
            ActionSlotRegistry.Slot slot = registries.slots().find(ActionSlotRegistry.COMMAND_ACTIONS);
            Object actions = section.get(slot.key());
            if (actions == null) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.missingRequiredFieldActions"), Diagnostic.command(Diagnostic.Codes.FIELD_MISSING, "actions"));
            } else if (!(actions instanceof List<?> entries)) {
               problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.fieldActionsListActions"), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_LIST, "actions"));
            } else {
               ActionSequence sequence = ActionParser.parse(name, entries, base.parameters, where, problems, slot.allowRunTrigger(), List.of(), false, registries.actions(), slot.key());
               if (sequence != null) {
                  return new SequenceCommand(base, sequence);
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
            FieldSpec.required("server", "the backend server to send the player to, or several, separated by commas").of(FieldKind.STRING_LIST).offering(FieldOffer.SERVERS),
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
         List.of(FieldSpec.required("runs", "the command it stands for, without '/'; %parameters% pass the arguments on")),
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
      if (!parent.contains("subcommands")) {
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
                  BaseCommand subcommand = create(registry, id, subcommands.getSection(key), subWhere, problems);
                  if (subcommand != null && subcommand.isEnabled()) {
                     if (!subcommand.aliases.isEmpty()) {
                        problems.warn(
                           subWhere, com.bachcter.velocityconduit.i18n.Text.of("diag.commandFactory.aliasesSupportedSubcommandsIgnored"),
                           Diagnostic.command(Diagnostic.Codes.SUBCOMMAND_ALIASES_IGNORED, "aliases")
                        );
                     }

                     result.add(subcommand);
                  }
               }
            }
         }
      }

      return result;
   }
}
