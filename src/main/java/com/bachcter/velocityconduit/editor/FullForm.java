package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.ServerChoice;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.util.CommandValidator;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.LoadSettings;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.lowlevel.Compose;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.common.FlowStyle;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.exceptions.Mark;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.MappingNode;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.Node;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.NodeTuple;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.ScalarNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * M43d: a command written in a short form ({@code type: server}, {@code message_self}...) as the list of actions that does
 * the same, so that more can be added to it. Only the lines of the short form change: what else stands in the command, its
 * comments and its order stay as they are. Nothing is written here; the text goes the way of one that was typed.
 */
public final class FullForm {
   /** The short forms that a list of actions can do as well. {@code list}, {@code find}, {@code reply} and {@code block} are more than that. */
   private static final Set<String> CAN = Set.of("message_self", "message_other_player", "broadcast", "console_command", "server", "alias", "toggle");
   private static final String TYPE = "type";
   private static final String ACTIONS = "actions";
   private static final String ON_FAILURE = "on_failure";

   /** @param sign {@code '-'} goes, {@code '+'} comes, a space stays */
   public record Line(char sign, String text) {
   }

   /** @param notes what is not quite the same afterwards */
   public record Turned(String yaml, List<Line> lines, List<Text> notes) {
   }

   private record Form(Map<String, Object> fields, List<Text> notes) {
   }

   private FullForm() {
   }

   /** Whether the command or subcommand is written in a short form that can be turned. */
   public static boolean can(Section command) {
      return command != null && command.get(TYPE) != null && CAN.contains(CommandTypeRegistry.normalise(String.valueOf(command.get(TYPE))));
   }

   /**
    * @param yaml       the definition as {@link EditorBrowser.Source} shows it
    * @param part       the command itself (empty) or one of its subcommands
    * @param own        the fields that only this type reads
    * @param proxyKnows which commands the proxy has: what an alias stands for runs there or on the player's server
    * @return null when it is not written in a way that can be turned line by line
    */
   static Turned turn(String yaml, String name, String part, Section command, Set<String> own, Predicate<String> proxyKnows) {
      Form form = form(command, proxyKnows);
      MappingNode fields = form == null ? null : find(yaml, name, part);
      if (fields == null) {
         return null;
      }

      List<String> lines = new ArrayList<>(List.of(yaml.split("\n", -1)));
      TreeMap<Integer, Integer> gone = new TreeMap<>(); // the first line of a field that goes, and its last one
      int column = 0, place = 0;
      for (NodeTuple field : fields.getValue()) {
         String key = key(field);
         boolean type = TYPE.equals(key);
         if (type || own.contains(key) || form.fields().containsKey(key)) {
            Mark start = field.getKeyNode().getStartMark().orElseThrow();
            if (!lines.get(start.getLine()).substring(0, Math.min(start.getColumn(), lines.get(start.getLine()).length())).isBlank()) {
               return null;
            }

            column = start.getColumn();
            gone.put(start.getLine() + 1, YamlSourcePatcher.lastLine(yaml, field.getValueNode()));
            if (!type && place == 0) {
               place = start.getLine() + 1; // the actions stand where the first of its own fields stood
            }
         }
      }

      List<Line> out = new ArrayList<>();
      List<String> fresh = written(form.fields(), column);
      int until = 0;
      for (int at = 1; at <= lines.size(); at++) {
         if (gone.containsKey(at)) {
            until = Math.max(until, gone.get(at));
         }

         if (at <= until) {
            out.add(new Line('-', lines.get(at - 1)));
         }

         if (at == place) {
            // what goes is shown before what comes
            for (int more = at + 1; more <= until; more++) {
               out.add(new Line('-', lines.get(more - 1)));
            }
            fresh.forEach(line -> out.add(new Line('+', line)));
            at = Math.max(at, until);
         } else if (at > until) {
            out.add(new Line(' ', lines.get(at - 1)));
         }
      }

      return new Turned(String.join("\n", out.stream().filter(line -> line.sign() != '-').map(Line::text).toList()), out, form.notes());
   }

   private static Form form(Section command, Predicate<String> proxyKnows) {
      if (!can(command)) {
         return null;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      List<Text> notes = new ArrayList<>();
      List<Object> actions = new ArrayList<>();
      out.put(ACTIONS, actions);
      Object message = command.get("message");
      switch (CommandTypeRegistry.normalise(String.valueOf(command.get(TYPE)))) {
         case "message_self" -> actions.add(action("message", "message", message));
         case "broadcast" -> actions.add(action("broadcast", "message", message, "view_permission", command.get("view_permission")));
         case "message_other_player" -> {
            actions.add(action("message", "message", message, "to", "%otherPlayer%"));
            if (command.get("sent") != null) {
               actions.add(action("message", "message", command.get("sent")));
               notes.add(Text.of("diag.fullForm.sentAnyway"));
            }
            out.put(ON_FAILURE, List.of(action("message", "message", "<red>%failure_reason%")));
            notes.add(Text.of("diag.fullForm.noReply"));
         }
         case "server" -> {
            Object server = command.get("server");
            actions.add(action("connect", "server", server, ServerChoice.PICK, command.get(ServerChoice.PICK)));
            if (message != null) {
               List<Object> names = server instanceof List<?> several ? new ArrayList<>(several) : new ArrayList<>(List.of(String.valueOf(server)));
               Map<String, Object> said = action("message", "message", message);
               if (names.stream().noneMatch(one -> String.valueOf(one).indexOf('%') >= 0)) {
                  said.put("if", List.of(new LinkedHashMap<>(Map.of("server", names.size() == 1 ? names.get(0) : names)))); // only who has arrived
               } else {
                  notes.add(Text.of("diag.fullForm.saidAnyway"));
               }
               actions.add(said);
            }
            out.put(ON_FAILURE, List.of(action("message", "message", "<red>%failure_reason%")));
            notes.add(Text.of("diag.fullForm.alreadyThere"));
         }
         case "alias" -> {
            String runs = String.valueOf(command.get("runs")).trim().replaceFirst("^/+", "").trim();
            String first = runs.split("\\s+")[0].toLowerCase(Locale.ROOT);
            boolean proxy = proxyKnows.test(first);
            actions.add(proxy ? action("player_command", "command", runs) : action("player_command", "command", "/" + runs, "runs-on", "backend"));
            notes.add(Text.of(proxy ? "diag.fullForm.runsOnProxy" : "diag.fullForm.runsOnServer", "command", "/" + first));
         }
         case "console_command" -> {
            Section steps = command.isSection("to-run") ? command.getSection("to-run") : null;
            if (steps == null) {
               return null;
            }
            for (String key : steps.getRoutesAsStrings(false)) {
               if (!steps.isSection(key)) {
                  return null;
               }
               Section step = steps.getSection(key);
               boolean console = "console".equalsIgnoreCase(String.valueOf(step.get("executes-on")).trim()), backend = "backend".equalsIgnoreCase(String.valueOf(step.get("runs-on")).trim());
               actions.add(action(console ? "console_command" : "player_command", "command", step.get("command"), "runs-on", !console && backend ? "backend" : null));
            }
            if (actions.size() > 1) {
               notes.add(Text.of("diag.fullForm.oneAfterAnother"));
            }
         }
         case "toggle" -> {
            String variable = String.valueOf(command.get("variable")).trim();
            boolean on = Boolean.TRUE.equals(CommandValidator.toBoolean(command.get("starts_on") == null ? "false" : command.get("starts_on")));
            Map<String, Object> branch = new LinkedHashMap<>();
            branch.put("if", List.of(new LinkedHashMap<>(Map.of("var", variable + (on ? " = off" : " = on")))));
            branch.put(ACTIONS, set(variable, on, command));
            actions.add(action("choose", "branches", List.of(branch), "else", set(variable, !on, command)));
         }
         default -> {
            return null;
         }
      }
      return new Form(out, notes);
   }

   private static List<Object> set(String variable, boolean on, Section command) {
      return new ArrayList<>(List.of(action("set_var", "name", variable, "value", on ? "on" : "off"), action("message", "message", command.get(on ? "message_on" : "message_off"))));
   }

   /** @param fields names and values in turn; what is null is left out */
   private static Map<String, Object> action(String type, Object... fields) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("type", type);
      for (int i = 0; i < fields.length; i += 2) {
         if (fields[i + 1] != null) {
            out.put((String)fields[i], fields[i + 1]);
         }
      }
      return out;
   }

   /** The fields as the editor writes them, set in as far as the command's other fields. */
   private static List<String> written(Map<String, Object> fields, int column) {
      try {
         var document = DraftDocuments.load("");
         fields.forEach(document::set);
         String indent = " ".repeat(column);
         return document.dump().replace("\r\n", "\n").stripTrailing().lines().map(line -> line.isEmpty() ? line : indent + line).toList();
      } catch (Exception e) {
         throw new IllegalStateException(e); // it reads nothing
      }
   }

   /** The fields of the command or subcommand, when they stand on lines of their own. */
   private static MappingNode find(String yaml, String name, String part) {
      Node root = new Compose(LoadSettings.builder().build()).composeString(yaml).orElse(null);
      Node here = below(below(root, DraftTarget.Kind.COMMAND.directory()), name);
      for (String child : CommandParts.names(part)) {
         here = below(below(here, "subcommands"), child);
      }
      return here instanceof MappingNode fields && fields.getFlowStyle() != FlowStyle.FLOW && CommandParts.usage(part) == 0 ? fields : null;
   }

   private static Node below(Node node, String key) {
      return node instanceof MappingNode fields
         ? fields.getValue().stream().filter(field -> key.equalsIgnoreCase(key(field))).findFirst().map(NodeTuple::getValueNode).orElse(null) : null;
   }

   private static String key(NodeTuple field) {
      return field.getKeyNode() instanceof ScalarNode scalar ? scalar.getValue() : "";
   }
}
