package com.bachcter.velocityconduit.editor;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.editor.DryRun.Line;
import com.bachcter.velocityconduit.editor.DryRun.State;
import com.bachcter.velocityconduit.editor.DryRun.Trace;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.CommandType;
import com.bachcter.velocityconduit.types.CommandWays;
import com.bachcter.velocityconduit.types.ConsoleCommandType;
import com.bachcter.velocityconduit.types.Reached;
import com.bachcter.velocityconduit.types.commands.AliasCommand;
import com.bachcter.velocityconduit.types.commands.BroadcastCommand;
import com.bachcter.velocityconduit.types.commands.ConsoleCommand;
import com.bachcter.velocityconduit.types.commands.MessageOtherPlayerCommand;
import com.bachcter.velocityconduit.types.commands.MessageSelfCommand;
import com.bachcter.velocityconduit.types.commands.FindCommand;
import com.bachcter.velocityconduit.types.commands.ListCommand;
import com.bachcter.velocityconduit.types.commands.ReplyCommand;
import com.bachcter.velocityconduit.types.commands.ToggleCommand;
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
public final class CommandDryRun {
   private CommandDryRun() {
   }

   /**
    * M43c: one of several ways to type a command, and what the line that is tried is to it.
    *
    * @param part   which one, see {@link CommandParts}
    * @param line   how it is typed: {@code /warp <place>}
    * @param takes  whether it is the one that takes the line
    * @param values what was typed for each argument then
    * @param why    why it does not take the line; null when it does, or when the line is about something else altogether
    */
   public record Way(String part, String line, String permission, boolean takes, Map<String, String> values, Text why) {
   }

   /** @param section the command as written, so its actions can be named with what they are set to; null when it is not at hand */
   static Trace run(DraftValidator.Parsed parsed, ChainSettings chain, DryRun.Conditions conditions, String name, DryRunContext dry, Section section) {
      Trace trace = trace(parsed, chain, conditions, name, dry, section);
      BaseCommand command = name == null ? null : parsed.commands().stream().filter(one -> one.name.equalsIgnoreCase(name)).findFirst().orElse(null);
      if (command == null || command.type == CommandType.BLOCK) {
         return trace;
      }

      List<Way> ways = new ArrayList<>();
      String typed = dry == null || dry.line() == null ? "" : dry.line().replaceFirst("^/+", "").trim();
      int space = indexOfWhitespace(typed);
      String label = space < 0 ? typed : typed.substring(0, space);
      boolean mine = label.equalsIgnoreCase(command.name) || command.aliases != null && command.aliases.stream().anyMatch(label::equalsIgnoreCase);
      ways(command, "/" + command.name, mine ? label.length() : -1, typed, mine ? taker(command, typed, label) : null, ways);
      return ways.size() < 2 ? trace : new Trace(trace.name(), trace.match(), trace.lines(), trace.noteTexts(), ways);
   }

   /** The way that takes a line, read by the tree the proxy registers. */
   private static BaseCommand taker(BaseCommand command, String line, String label) {
      Reached[] matched = new Reached[1];
      LiteralArgumentBuilder<CommandSource> tree = CommandRegisterer.tree(label.toLowerCase(Locale.ROOT), command, command.children(), (reached, context) -> {
         matched[0] = reached;
         return 1;
      }, false);
      if (tree != null) {
         CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
         dispatcher.register(tree);
         try {
            dispatcher.execute(label.toLowerCase(Locale.ROOT) + line.substring(label.length()), ASSUMED);
         } catch (CommandSyntaxException e) {
            return null;
         }
      }

      return matched[0] == null || !matched[0].fits() ? null : matched[0].command();
   }

   /** @param end how far the line is about this command; -1 when it is not about it */
   private static void ways(BaseCommand command, String path, int end, String line, BaseCommand taker, List<Way> ways) {
      List<BaseCommand> own = new ArrayList<>();
      if (command.acts()) {
         own.add(command);
      }

      own.addAll(command.usages());
      for (BaseCommand way : own) {
         Reached read = end < 0 ? null : CommandWays.read(way, line, end, com.bachcter.velocityconduit.types.ArgumentType.Facts.ANY);
         boolean takes = way == taker;
         ways.add(new Way(CommandParts.of(way), CommandWays.line(way, path), way.permission == null ? "" : way.permission.trim(), takes, takes ? read.values() : Map.of(),
            read == null || takes ? null : why(read)));
      }

      for (BaseCommand child : command.children()) {
         int at = end;
         while (at >= 0 && at < line.length() && Character.isWhitespace(line.charAt(at))) {
            at++;
         }

         int next = at;
         while (next >= 0 && next < line.length() && !Character.isWhitespace(line.charAt(next))) {
            next++;
         }

         String word = at < 0 ? "" : line.substring(at, next);
         boolean here = child.name.equalsIgnoreCase(word) || child.aliases != null && child.aliases.stream().anyMatch(word::equalsIgnoreCase);
         ways(child, path + " " + child.name, here ? next : -1, line, taker, ways);
      }
   }

   private static Text why(Reached read) {
      return switch (read.what()) {
         case FITS -> Text.of("preview.dry.way.other");
         case MISSING -> Text.of("preview.dry.way.missing", "name", read.at().name);
         case WRONG -> Text.of("preview.dry.way.wrong", "typed", read.typed(), "name", read.at().name, "type", read.at().argument().written());
         case EXTRA -> Text.of("preview.dry.way.extra", "extra", read.typed().trim());
      };
   }

   private static Trace trace(DraftValidator.Parsed parsed, ChainSettings chain, DryRun.Conditions conditions, String name, DryRunContext dry, Section section) {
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
      lines.add(new Line(0, Text.of("preview.dry.cmd.header", "name", "/" + (command instanceof com.bachcter.velocityconduit.types.commands.BlockCommand block ? block.blocked().get(0) : command.name), "type", typeName(command))));
      if (command.aliases != null && !command.aliases.isEmpty()) {
         lines.add(new Line(0, Text.of("preview.dry.cmd.aliases", "list", String.join(", ", command.aliases.stream().map(alias -> "/" + alias).toList()))));
      }

      if (command.type == CommandType.BLOCK) {
         return new Trace(command.name, blocked(command, section, facts, lines, notes), lines, notes);
      }

      // the line: what was assumed, or the command alone when nothing has to follow it
      String typed = facts.line() == null ? null : facts.line().replaceFirst("^/+", "").trim();
      if (typed == null || typed.isEmpty()) {
         if (!CommandWays.match(command, "", 0, com.bachcter.velocityconduit.types.ArgumentType.Facts.ANY).fits()) {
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
      Reached[] matched = new Reached[1];
      LiteralArgumentBuilder<CommandSource> tree = CommandRegisterer.tree(label, command, children, (reached, context) -> {
         matched[0] = reached;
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
         lines.addAll(said(command, dispatcher, input, matched));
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

      BaseCommand executed = matched[0] == null || !matched[0].fits() ? null : matched[0].command();
      if (executed == null) {
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.cmd.syntax", "error", "-", "usage", usage(command, children))));
         return new Trace(command.name, State.FAIL, lines, notes);
      }

      Map<String, String> arguments = new LinkedHashMap<>(matched[0].values());
      BaseCommand owner = executed.owner();
      boolean sub = owner != command;
      String way = "/" + label + (sub ? " " + owner.place() : "");
      lines.add(new Line(0, State.PASS, Text.of("preview.dry.cmd.matches", "command", owner.usages().isEmpty() ? way : CommandWays.line(executed, way))));
      for (CommandParameter parameter : executed.parameters == null ? List.<CommandParameter>of() : executed.parameters) {
         String value = arguments.get(parameter.name);
         if (value == null && parameter.fallback() != null) {
            value = parameter.fallback();
            arguments.put(parameter.name, value);
            lines.add(new Line(1, Text.of("preview.dry.cmd.argumentDefault", "name", parameter.name, "value", value)));
            continue;
         }

         lines.add(new Line(1, value == null
            ? Text.of("preview.dry.cmd.argumentLeftOut", "name", parameter.name)
            : Text.of("preview.dry.cmd.argument", "name", parameter.name, "type", parameter.baseType(), "value", value)));
      }

      // the permission of the command that matched (a subcommand has its own); one of several ways to type it can ask for one more
      List<String> needed = new ArrayList<>();
      for (BaseCommand one : owner == executed ? List.of(executed) : List.of(owner, executed)) {
         if (one.permission != null && !one.permission.isBlank() && !needed.contains(one.permission.trim())) {
            needed.add(one.permission.trim());
         }
      }

      if (needed.isEmpty()) {
         lines.add(new Line(0, State.PASS, Text.of("preview.dry.cmd.permissionNone")));
      }

      for (String permission : needed) {
         if (!facts.hasPermissions()) {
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
      }

      Trace stopped = rules(section, command, executed, facts, lines, notes);
      if (stopped != null) {
         return stopped;
      }

      if (executed.whileRunning() != OneAtATime.Mode.TOGETHER) {
         lines.add(new Line(0, Text.of("preview.dry.cmd.whileRunning", "mode", executed.whileRunning().id)));
      }

      // the line fits and the permission is held: the command runs. What it does is marked line by line; a part that
      // cannot be predicted (a trigger it starts, a console line) does not make it any less certain that it runs.
      lines.add(new Line(0, Text.of("preview.dry.actions")));
      actions(executed, parsed, chain, conditions, facts, arguments, DryRun.rawActions(CommandParts.section(section, CommandParts.of(executed))), lines, notes);
      if (executed.sound != null && !executed.sound.isBlank()) {
         lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.sound", "sound", executed.sound)));
      }
      return new Trace(command.name, State.PASS, lines, notes);
   }

   /** A command kept from players: whether this one may use it. What it does then is up to whoever it belongs to. */
   private static State blocked(BaseCommand command, Section section, DryRunContext facts, List<Line> lines, List<Text> notes) {
      boolean named = command.permission != null && !command.permission.isBlank();
      boolean asks = command.rules().condition() != com.bachcter.velocityconduit.triggers.Condition.ALWAYS;
      State state = named || asks ? State.PASS : State.FAIL;
      if (named) {
         String permission = command.permission.trim();
         state = !facts.hasPermissions() ? State.UNKNOWN : facts.hasPermission(permission) ? State.PASS : State.FAIL;
         String key = state == State.UNKNOWN ? "preview.dry.cmd.permissionUnknown" : state == State.PASS ? "preview.dry.cmd.permissionHeld" : "preview.dry.cmd.permissionMissing";
         lines.add(new Line(0, state, Text.of(key, "permission", permission)));
         if (state == State.UNKNOWN) {
            notes.add(Text.of("preview.dry.cmd.notePermission", "permission", permission));
         }
      }

      if (asks && state != State.FAIL) {
         State met = DryRun.askConditions(section == null ? null : section.get("conditions"), facts, lines);
         state = met == State.PASS ? state : met;
      }

      if (state == State.PASS) {
         lines.add(new Line(0, State.PASS, Text.of("preview.dry.cmd.blockOpen")));
      } else if (state == State.FAIL) {
         String said = ((com.bachcter.velocityconduit.types.commands.BlockCommand)command).message();
         lines.add(new Line(0, State.WOULD_EXECUTE, said == null || said.isEmpty() ? Text.of("preview.dry.cmd.blockClosed") : Text.of("preview.dry.cmd.refusedSays", "text", said)));
      }

      return state;
   }

   /** What the command asks before it runs. @return how it ends when a condition does not hold or is not known, otherwise null */
   private static Trace rules(Section section, BaseCommand command, BaseCommand executed, DryRunContext facts, List<Line> lines, List<Text> notes) {
      BaseCommand owner = executed.owner();
      for (BaseCommand one : owner == executed ? List.of(executed) : List.of(owner, executed)) {
         if (one.rules().condition() != com.bachcter.velocityconduit.triggers.Condition.ALWAYS) {
            State state = DryRun.askConditions(CommandParts.section(section, CommandParts.of(one)).get("conditions"), facts, lines);
            if (state != State.PASS) {
               String said = one.rules().refused() != null ? one.rules().refused() : owner.rules().refused();
               if (state == State.FAIL) {
                  lines.add(new Line(0, State.WOULD_EXECUTE, said == null ? Text.of("preview.dry.cmd.refused") : Text.of("preview.dry.cmd.refusedSays", "text", said)));
               }
               return new Trace(command.name, state, lines, notes);
            }
         }

         if (one.rules().maxTimes() > 0) {
            lines.add(new Line(0, Text.of("preview.dry.cmd.maxTimes", "count", one.rules().maxTimes())));
         }

         if (one.cooldownMillis() > 0L) {
            lines.add(new Line(0, Text.of("preview.dry.cmd.cooldown", "cooldown", FlowPreview.formatDelay(one.cooldownMillis()))));
         }
      }

      if (executed.rules().confirmMillis() > 0L) {
         lines.add(new Line(0, Text.of("preview.dry.cmd.confirm", "time", FlowPreview.formatDelay(executed.rules().confirmMillis()))));
      }

      if (executed.rules().warmupMillis() > 0L) {
         lines.add(new Line(0, Text.of("preview.dry.cmd.warmup", "time", FlowPreview.formatDelay(executed.rules().warmupMillis()))));
      }

      return null;
   }

   /** What a player reads when an argument is missing, when the command says something then. */
   private static List<Line> said(BaseCommand command, CommandDispatcher<CommandSource> dispatcher, String input, Reached[] matched) {
      try {
         dispatcher.execute(input, ASSUMED);
      } catch (CommandSyntaxException e) {
         return List.of();
      }

      Reached reached = matched[0];
      String missing = reached == null || reached.fits() ? null : reached.command().rules().missing();
      if (missing == null) {
         return List.of();
      }

      BaseCommand owner = reached.command().owner();
      String usage = String.join("\n", CommandWays.allLines(owner, owner.children(), "/" + owner.path()));
      return List.of(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.missingSays", "text", missing.isEmpty() ? usage : missing.replace("%usage%", usage))));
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
      } else if (command instanceof ListCommand) {
         lines.add(new Line(1, State.NOT_SIMULATED, Text.of("preview.dry.cmd.list")));
      } else if (command instanceof FindCommand find) {
         String target = values.apply(find.who());
         lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.find", "target", target.isEmpty() ? "-" : target, "player", who, "text", fill.apply(find.message()))));
      } else if (command instanceof ReplyCommand reply) {
         lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.reply", "player", who, "text", fill.apply(reply.message()))));
      } else if (command instanceof ToggleCommand toggle) {
         lines.add(new Line(1, State.WOULD_EXECUTE, Text.of("preview.dry.cmd.toggle", "variable", toggle.variable(), "player", who)));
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
      List<BaseCommand> below = children;
      int from = 0;
      List<com.mojang.brigadier.context.ParsedCommandNode<CommandSource>> nodes = parse.getContext().getNodes();
      for (int i = 0; i < nodes.size(); i++) {
         if (i > 0) {
            String word = nodes.get(i).getRange().get(parse.getReader().getString());
            BaseCommand child = nodes.get(i).getNode() instanceof com.mojang.brigadier.tree.LiteralCommandNode<CommandSource>
               ? below.stream().filter(one -> one.name.equals(word) || one.aliases.contains(word)).findFirst().orElse(null) : null;
            if (child == null) {
               break;
            }

            reached = child;
            below = child.children();
         }

         from = nodes.get(i).getRange().getEnd();
      }

      Reached line = CommandWays.match(reached, parse.getReader().getString(), from, com.bachcter.velocityconduit.types.ArgumentType.Facts.ANY);
      if (parse.getReader().canRead()) {
         String rest = parse.getReader().getRemaining().trim();
         int space = indexOfWhitespace(rest);
         String word = space < 0 ? rest : rest.substring(0, space);
         if (line.what() == Reached.What.WRONG && line.at().argument().kind() != com.bachcter.velocityconduit.types.ArgumentType.Kind.STRING) {
            return Text.of("preview.dry.cmd.syntaxType", "word", line.typed(), "name", line.at().name, "type", line.asked().stream().map(com.bachcter.velocityconduit.types.ArgumentType::written).collect(java.util.stream.Collectors.joining(" | ")));
         }

         if (!parse.getExceptions().isEmpty()) {
            CommandSyntaxException error = parse.getExceptions().values().iterator().next();
            return Text.of("preview.dry.cmd.syntaxInvalid", "word", word, "error", error.getRawMessage().getString());
         }

         boolean takesNothing = CommandWays.of(reached).stream().allMatch(way -> way.parameters.isEmpty());
         if (takesNothing && !below.isEmpty()) {
            return Text.of("preview.dry.cmd.syntaxSubcommand", "word", word, "name", "/" + reached.path(),
               "list", String.join(", ", below.stream().map(child -> child.name).toList()));
         }
         return Text.of("preview.dry.cmd.syntaxExtra", "extra", rest);
      }

      if (line.fits()) {
         return null;
      }

      if (line.what() == Reached.What.WRONG) {
         return Text.of("preview.dry.cmd.syntaxType", "word", line.typed(), "name", line.at().name, "type", line.asked().stream().map(com.bachcter.velocityconduit.types.ArgumentType::written).collect(java.util.stream.Collectors.joining(" | ")));
      }

      List<String> missing = new ArrayList<>();
      if (line.what() == Reached.What.MISSING && line.at() != null) {
         List<CommandParameter> parameters = line.command().parameters;
         for (CommandParameter parameter : parameters.subList(parameters.indexOf(line.at()), parameters.size())) {
            if (!parameter.isOptional()) {
               missing.add(parameter.shown());
            }
         }
      } else if (!below.isEmpty()) {
         missing.add(String.join(" | ", below.stream().map(child -> child.name).toList()));
      }

      return missing.isEmpty() ? null : Text.of("preview.dry.cmd.syntaxMissing", "missing", String.join(" ", missing));
   }

   /** "/warp <server> [speed]", then one line per other way to type it and per subcommand: what the player can type. */
   static String usage(BaseCommand command, List<BaseCommand> children) {
      return String.join(" | ", CommandWays.allLines(command, children, "/" + command.name));
   }

   private static String typeName(BaseCommand command) {
      return command.type == null ? "-" : command.type.name().toLowerCase(Locale.ROOT);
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
