package com.bachcter.velocityconduit.editor;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.editor.DryRun.Line;
import com.bachcter.velocityconduit.editor.DryRun.State;
import com.bachcter.velocityconduit.editor.DryRun.Trace;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.ConsoleCommandType;
import com.bachcter.velocityconduit.types.commands.AliasCommand;
import com.bachcter.velocityconduit.types.commands.BroadcastCommand;
import com.bachcter.velocityconduit.types.commands.ConsoleCommand;
import com.bachcter.velocityconduit.types.commands.MessageOtherPlayerCommand;
import com.bachcter.velocityconduit.types.commands.MessageSelfCommand;
import com.bachcter.velocityconduit.types.commands.ServerCommand;
import com.bachcter.velocityconduit.util.CommandRegisterer;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * M31: a <b>dry run of a command</b>: what happens when a player types a given line. The line is parsed by the very
 * Brigadier tree the proxy registers ({@link CommandRegisterer#tree}), so the arguments, the optional and greedy ones,
 * and the subcommand come out as they would on the proxy. Then the permission of the command that matched is checked
 * against the assumed permissions, and what it would do is described with the typed values filled in.
 *
 * <p>Like the trigger dry run it executes nothing, sends nothing and reads nothing from the proxy: a placeholder other
 * than the command's own parameters is left as written, a console or backend command is {@link State#NOT_SIMULATED},
 * and a fact that was not assumed (the permissions, the line) is never guessed: the trace stops with {@link
 * State#UNKNOWN} or {@link State#UNDETERMINED} instead of predicting.
 */
final class CommandDryRun {
   private CommandDryRun() {
   }

   /** @param section the command as written, so its actions can be named with what they are set to; null when it is not at hand */
   static Trace run(DraftValidator.Parsed parsed, ChainSettings chain, DryRun.Conditions conditions, String name, DryRunContext dry, Section section) {
      DryRunContext facts = dry == null ? DryRunContext.empty() : dry;
      List<Line> lines = new ArrayList<>();
      List<Text> notes = new ArrayList<>();
      BaseCommand command = name == null ? null : parsed.commands().stream()
         .filter(candidate -> candidate.name.equalsIgnoreCase(name)).findFirst().orElse(null);
      if (command == null) {
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.cmd.disabled", "name", name)));
         return new Trace(name, State.FAIL, lines, notes);
      }

      List<BaseCommand> children = parsed.subcommands() == null ? List.of() : parsed.subcommands().getOrDefault(command.name, List.of());
      lines.add(new Line(0, Text.of("preview.dry.cmd.header", "name", "/" + command.name, "type", typeName(command))));
      if (command.aliases != null && !command.aliases.isEmpty()) {
         lines.add(new Line(0, Text.of("preview.dry.cmd.aliases", "list", String.join(", ", command.aliases.stream().map(alias -> "/" + alias).toList()))));
      }

      // the line: what was assumed, or the command alone when nothing has to follow it
      String typed = facts.line() == null ? null : facts.line().replaceFirst("^/+", "").trim();
      if (typed == null || typed.isEmpty()) {
         if (!runsAlone(command)) {
            lines.add(new Line(0, State.UNDETERMINED, Text.of("preview.dry.cmd.lineMissing", "usage", usage(command, children))));
            notes.add(Text.of("preview.dry.cmd.noteLineMissing", "usage", usage(command, children)));
            return new Trace(command.name, State.UNDETERMINED, lines, notes);
         }
         typed = command.name;
         lines.add(new Line(0, Text.of("preview.dry.cmd.lineAlone", "line", "/" + typed)));
      } else {
         lines.add(new Line(0, Text.of("preview.dry.cmd.line", "line", "/" + typed)));
      }

      int space = indexOfWhitespace(typed);
      String label = (space < 0 ? typed : typed.substring(0, space)).toLowerCase(Locale.ROOT);
      List<String> labels = new ArrayList<>();
      labels.add(command.name.toLowerCase(Locale.ROOT));
      if (command.aliases != null) {
         command.aliases.forEach(alias -> labels.add(alias.toLowerCase(Locale.ROOT)));
      }
      if (!labels.contains(label)) {
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.cmd.otherCommand", "label", "/" + label, "name", "/" + command.name)));
         notes.add(Text.of("preview.dry.cmd.noteOtherCommand", "label", "/" + label));
         return new Trace(command.name, State.FAIL, lines, notes);
      }

      // parse it with the tree the proxy registers
      Map<String, String> arguments = new LinkedHashMap<>();
      BaseCommand[] matched = new BaseCommand[1];
      LiteralArgumentBuilder<CommandSource> tree = CommandRegisterer.tree(label, command, children, (executed, context) -> {
         matched[0] = executed;
         for (CommandParameter parameter : executed.parameters == null ? List.<CommandParameter>of() : executed.parameters) {
            String value = argument(context, parameter.name);
            if (value != null) {
               arguments.put(parameter.name, value);
            }
         }
         return 1;
      }, false);
      if (tree == null) {
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.cmd.notRegistered")));
         return new Trace(command.name, State.FAIL, lines, notes);
      }

      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(tree);
      String input = label + (space < 0 ? "" : typed.substring(space));
      // say in words why a line does not fit (too short, a word too many, not a subcommand) instead of Brigadier's
      // "Unknown command at position 15"
      Text unfit = unfit(dispatcher.parse(input, ASSUMED), command, children);
      if (unfit != null) {
         lines.add(new Line(0, State.FAIL, unfit));
         lines.add(new Line(0, Text.of("preview.dry.cmd.syntaxRuns")));
         notes.add(Text.of("preview.dry.cmd.noteSyntax", "usage", usage(command, children)));
         return new Trace(command.name, State.FAIL, lines, notes);
      }
      try {
         dispatcher.execute(input, ASSUMED);
      } catch (CommandSyntaxException e) {
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.cmd.syntax", "error", e.getMessage(), "usage", usage(command, children))));
         lines.add(new Line(0, Text.of("preview.dry.cmd.syntaxRuns")));
         notes.add(Text.of("preview.dry.cmd.noteSyntax", "usage", usage(command, children)));
         return new Trace(command.name, State.FAIL, lines, notes);
      }

      BaseCommand executed = matched[0];
      if (executed == null) {
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.cmd.syntax", "error", "-", "usage", usage(command, children))));
         return new Trace(command.name, State.FAIL, lines, notes);
      }

      boolean sub = executed != command;
      lines.add(new Line(0, State.PASS, Text.of("preview.dry.cmd.matches", "command", "/" + label + (sub ? " " + executed.name : ""))));
      for (CommandParameter parameter : executed.parameters == null ? List.<CommandParameter>of() : executed.parameters) {
         String value = arguments.get(parameter.name);
         lines.add(new Line(1, value == null
            ? Text.of("preview.dry.cmd.argumentLeftOut", "name", parameter.name)
            : Text.of("preview.dry.cmd.argument", "name", parameter.name, "type", parameter.baseType(), "value", value)));
      }

      // the permission of the command that matched (a subcommand has its own)
      String permission = executed.permission == null ? "" : executed.permission.trim();
      if (permission.isEmpty()) {
         lines.add(new Line(0, State.PASS, Text.of("preview.dry.cmd.permissionNone")));
      } else if (!facts.hasPermissions()) {
         lines.add(new Line(0, State.UNKNOWN, Text.of("preview.dry.cmd.permissionUnknown", "permission", permission)));
         lines.add(new Line(0, State.UNKNOWN, Text.of("preview.dry.cmd.actionsPermissionUnknown")));
         notes.add(Text.of("preview.dry.cmd.notePermission", "permission", permission));
         return new Trace(command.name, State.UNKNOWN, lines, notes);
      } else if (!facts.hasPermission(permission)) {
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.cmd.permissionMissing", "permission", permission)));
         lines.add(new Line(0, Text.of("preview.dry.cmd.actionsPermissionMissing")));
         return new Trace(command.name, State.FAIL, lines, notes);
      } else if (facts.hasAllPermissions()) {
         lines.add(new Line(0, State.PASS, Text.of("preview.dry.cmd.permissionHeldAll", "permission", permission)));
      } else {
         lines.add(new Line(0, State.PASS, Text.of("preview.dry.cmd.permissionHeld", "permission", permission)));
      }

      if (executed.cooldownMillis() > 0L) {
         lines.add(new Line(0, Text.of("preview.dry.cmd.cooldown", "cooldown", FlowPreview.formatDelay(executed.cooldownMillis()))));
      }

      // the line fits and the permission is held: the command runs. What it does is marked line by line; a part that
      // cannot be predicted (a trigger it starts, a console line) does not make it any less certain that it runs.
      lines.add(new Line(0, Text.of("preview.dry.actions")));
      actions(executed, parsed, chain, conditions, facts, arguments, DryRun.rawActions(sub ? child(section, executed.name) : section), lines, notes);
      if (executed.sound != null && !executed.sound.isBlank()) {
         lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.sound", "sound", executed.sound)));
      }
      return new Trace(command.name, State.PASS, lines, notes);
   }

   /** The subcommand of that name as written, whatever its case. */
   private static Section child(Section parent, String name) {
      Section children = parent == null || !parent.isSection(SubcommandForms.KEY) ? null : parent.getSection(SubcommandForms.KEY);
      if (children != null) {
         for (String route : children.getRoutesAsStrings(false)) {
            if (route.equalsIgnoreCase(name) && children.isSection(route)) {
               return children.getSection(route);
            }
         }
      }

      return null;
   }

   /** What the command that matched would do, one line per effect. */
   private static State actions(BaseCommand command, DraftValidator.Parsed parsed, ChainSettings chain, DryRun.Conditions conditions, DryRunContext facts,
                               Map<String, String> arguments, List<Map<String, Object>> entries, List<Line> lines, List<Text> notes) {
      List<CommandParameter> parameters = command.parameters == null ? List.of() : command.parameters;
      java.util.function.Function<String, String> values = name -> arguments.getOrDefault(name, "");
      String player = facts.hasPlayerName() ? facts.playerName() : null;
      Object who = player == null ? Text.of("preview.dry.cmd.thePlayer") : player;
      boolean[] placeholders = new boolean[1];
      java.util.function.Function<String, String> fill = template -> {
         String filled = ExecutionContext.fillArguments(template, parameters, values, false).text();
         if (filled != null && filled.indexOf('%') >= 0) {
            placeholders[0] = true;
         }
         return filled == null ? "" : filled;
      };
      State path = State.PASS;

      if (command instanceof MessageSelfCommand message) {
         lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.messageSelf", "player", who, "text", fill.apply(message.message()))));
      } else if (command instanceof MessageOtherPlayerCommand message) {
         String target = values.apply("otherPlayer");
         lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.messageOther", "target", target.isEmpty() ? "-" : target, "text", fill.apply(message.message()))));
         notes.add(Text.of("preview.dry.cmd.noteOtherOnline", "target", target.isEmpty() ? "-" : target));
      } else if (command instanceof BroadcastCommand broadcast) {
         boolean filtered = broadcast.viewPermission != null && !broadcast.viewPermission.isBlank();
         lines.add(new Line(1, State.WOULD_EXECUTE, filtered
            ? Text.of("preview.dry.cmd.broadcastPermission", "permission", broadcast.viewPermission.trim(), "text", fill.apply(broadcast.message))
            : Text.of("preview.dry.cmd.broadcast", "text", fill.apply(broadcast.message))));
      } else if (command instanceof ServerCommand server) {
         List<String> targets = server.server().servers().stream().map(name -> fill.apply(name).trim()).toList();
         String target = String.join(", ", targets);
         if (facts.hasServer() && targets.stream().anyMatch(facts.server()::equalsIgnoreCase)) {
            lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.serverAlready", "player", who, "server", facts.server())));
         } else {
            lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.server", "player", who, "server", target)));
            if (server.message() != null) {
               lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.serverMessage", "text", fill.apply(server.message()))));
            }
            notes.add(Text.of("preview.dry.cmd.noteServer", "server", target));
         }
      } else if (command instanceof AliasCommand alias) {
         String line = fill.apply(alias.runs()).trim().replaceFirst("^/+", "").replaceAll("\\s+", " ");
         lines.add(new Line(1, State.NOT_SIMULATED, Text.of("preview.dry.cmd.alias", "player", who, "line", "/" + line)));
         String first = (indexOfWhitespace(line) < 0 ? line : line.substring(0, indexOfWhitespace(line))).toLowerCase(Locale.ROOT);
         boolean ours = parsed.commands().stream().anyMatch(other -> other.name.equalsIgnoreCase(first)
            || other.aliases != null && other.aliases.stream().anyMatch(name -> name.equalsIgnoreCase(first)));
         if (ours) {
            notes.add(Text.of("preview.dry.cmd.noteAlias", "line", "/" + line));
         }
      } else if (command instanceof ConsoleCommand console) {
         int number = 0;
         for (ConsoleCommandType step : console.steps()) {
            number++;
            boolean onConsole = step.getExecutesOn() == ConsoleCommandType.ConsoleExecutesOn.CONSOLE;
            boolean onProxy = step.getRunsOn() == ConsoleCommandType.ConsoleCommandServer.VELOCITY;
            ExecutionContext.Filled filled = ExecutionContext.fillArguments(step.getCommand(), parameters, values, onConsole);
            if (filled.text() != null && filled.text().indexOf('%') >= 0) {
               placeholders[0] = true;
            }
            if (filled.refused() != null) {
               lines.add(new Line(1, State.FAIL, Text.of("preview.dry.cmd.stepRefused", "number", number, "token", filled.refused())));
               continue;
            }
            if (onConsole && !onProxy) {
               lines.add(new Line(1, State.FAIL, Text.of("preview.dry.cmd.stepConsoleBackend", "number", number)));
               continue;
            }
            lines.add(new Line(1, State.NOT_SIMULATED, Text.of(onConsole ? "preview.dry.cmd.stepConsole" : onProxy ? "preview.dry.cmd.stepPlayerProxy" : "preview.dry.cmd.stepPlayerBackend",
               "number", number, "player", who, "line", filled.text())));
         }
      } else if (command.action() instanceof ActionSequence sequence) {
         path = DryRun.traceSequence(parsed.triggers(), chain, facts, conditions, sequence, entries, 1, lines, notes);
      } else {
         lines.add(new Line(1, State.NOT_SIMULATED, Text.of("preview.dry.cmd.other", "type", typeName(command))));
      }

      if (placeholders[0]) {
         notes.add(Text.of("preview.dry.cmd.notePlaceholders"));
      }
      return path;
   }

   /**
    * Why a line does not fit the tree, in words, or null when it does. The parse says how far the line got: a word
    * left over is a word too many (or, right after the command, not one of its subcommands); a line that ends on a
    * node that cannot run is missing the parameters still to come.
    */
   private static Text unfit(com.mojang.brigadier.ParseResults<CommandSource> parse, BaseCommand command, List<BaseCommand> children) {
      BaseCommand reached = command;
      int consumed = 0;
      List<com.mojang.brigadier.context.ParsedCommandNode<CommandSource>> nodes = parse.getContext().getNodes();
      for (int i = 1; i < nodes.size(); i++) {
         if (nodes.get(i).getNode() instanceof com.mojang.brigadier.tree.LiteralCommandNode<CommandSource> literal) {
            reached = children.stream().filter(child -> child.name.equals(literal.getLiteral())).findFirst().orElse(command);
            consumed = 0;
         } else {
            consumed++;
         }
      }

      if (parse.getReader().canRead()) {
         String rest = parse.getReader().getRemaining().trim();
         int space = indexOfWhitespace(rest);
         String word = space < 0 ? rest : rest.substring(0, space);
         if (!parse.getExceptions().isEmpty()) {
            CommandSyntaxException error = parse.getExceptions().values().iterator().next();
            return Text.of("preview.dry.cmd.syntaxInvalid", "word", word, "error", error.getRawMessage().getString());
         }
         boolean takesNothing = command.parameters == null || command.parameters.isEmpty();
         if (reached == command && consumed == 0 && takesNothing && !children.isEmpty()) {
            return Text.of("preview.dry.cmd.syntaxSubcommand", "word", word, "name", "/" + command.name,
               "list", String.join(", ", children.stream().map(child -> child.name).toList()));
         }
         return Text.of("preview.dry.cmd.syntaxExtra", "extra", rest);
      }

      if (parse.getContext().getCommand() == null) {
         List<String> missing = new ArrayList<>();
         List<CommandParameter> parameters = reached.parameters == null ? List.of() : reached.parameters;
         for (int i = consumed; i < parameters.size(); i++) {
            if (!parameters.get(i).isOptional()) {
               missing.add("<" + parameters.get(i).name + ">");
            }
         }
         if (!missing.isEmpty()) {
            return Text.of("preview.dry.cmd.syntaxMissing", "missing", String.join(" ", missing));
         }
      }
      return null;
   }

   /** A command typed alone runs when it has no parameter or its first one is optional (CommandRegisterer). */
   private static boolean runsAlone(BaseCommand command) {
      return command.parameters == null || command.parameters.isEmpty() || command.parameters.get(0).isOptional();
   }

   /** "/warp <server> [speed]", then one line per subcommand: what the player can type. */
   static String usage(BaseCommand command, List<BaseCommand> children) {
      List<String> forms = new ArrayList<>();
      forms.add(("/" + command.name + " " + parameterText(command)).trim());
      for (BaseCommand child : children) {
         forms.add(("/" + command.name + " " + child.name + " " + parameterText(child)).trim());
      }
      return String.join(" | ", forms);
   }

   private static String parameterText(BaseCommand command) {
      List<String> parts = new ArrayList<>();
      for (CommandParameter parameter : command.parameters == null ? List.<CommandParameter>of() : command.parameters) {
         parts.add(parameter.isOptional() ? "[" + parameter.name + "]" : "<" + parameter.name + ">");
      }
      return String.join(" ", parts);
   }

   private static String typeName(BaseCommand command) {
      return command.type == null ? "-" : command.type.name().toLowerCase(Locale.ROOT);
   }

   private static String argument(CommandContext<CommandSource> context, String name) {
      try {
         Object value = context.getArgument(name, Object.class);
         return value == null ? null : String.valueOf(value);
      } catch (IllegalArgumentException e) {
         return null;
      }
   }

   private static int indexOfWhitespace(String text) {
      for (int i = 0; i < text.length(); i++) {
         if (Character.isWhitespace(text.charAt(i))) {
            return i;
         }
      }
      return -1;
   }

   /** The imagined player who types the line; the tree checks no permission itself (the trace does, above). */
   private static final CommandSource ASSUMED = new CommandSource() {
      @Override
      public Tristate getPermissionValue(String permission) {
         return Tristate.TRUE;
      }
   };
}
