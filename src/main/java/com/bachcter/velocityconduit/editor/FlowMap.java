package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.types.CommandFactory;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * M14: the simple "visualised flow" of one saved definition, for the Chat editor (Weditor draws the same idea as
 * cards and a chain map).
 *
 * <p>A trigger reads as {@code WHEN -> IF -> DO}, with the triggers that start it and the triggers it starts (its {@code then}
 * names and {@code run_trigger} actions) beside it. A command reads as {@code PLAYER TYPES -> RUN}. The map is read straight from the stored YAML, so it
 * never opens a draft, runs an action or touches the proxy. It names facts only; whether a branch is taken at runtime
 * is not claimed.
 */
public final class FlowMap {
   /** How many action lines a stage lists before it says "and N more". */
   public static final int MAX_ITEMS = 6;

   /** The stages of a flow. The renderer owns the wording. */
   public enum StageKind {
      WHEN, CHECK, RUN, FAILURE, ERROR, PLAYER
   }

   /** One stage and its lines; {@code more} counts lines left out. */
   public record Stage(StageKind kind, List<String> items, int more) {
   }

   /** Why a link to another trigger would not carry a run (the runtime starts a target only when it listens to chain). */
   public enum Block {
      NONE, MISSING, DISABLED, NOT_CHAIN
   }

   /** A link to another trigger. {@code actionIndex} is 0 for {@code then}, otherwise the 1-based action number. */
   public record Link(String name, String relation, int actionIndex, Block block) {
   }

   public record Flow(
      DraftTarget.Kind kind, String name, boolean enabled, List<Stage> stages, List<Link> startedBy, List<Link> starts, boolean readable
   ) {
   }

   /** Where definitions come from: the names of a kind and the stored section of one. */
   public interface Definitions {
      List<String> names(DraftTarget.Kind kind);

      /** The stored section, or null when it cannot be read. */
      Section section(DraftTarget.Kind kind, String name);
   }

   private FlowMap() {
   }

   public static Flow build(DraftTarget.Kind kind, String name, Definitions definitions) {
      Section section = definitions.section(kind, name);
      if (section == null) {
         return new Flow(kind, name, false, List.of(), List.of(), List.of(), false);
      }

      boolean enabled = DefinitionCatalog.isEnabled(section);
      if (kind == DraftTarget.Kind.COMMAND) {
         return new Flow(kind, name, enabled, commandStages(name, section), List.of(), List.of(), true);
      }

      List<Stage> stages = triggerStages(section);
      List<Link> starts = outgoing(section, definitions);
      List<Link> startedBy = incoming(name, definitions);
      return new Flow(kind, name, enabled, stages, startedBy, starts, true);
   }

   // ---- commands -------------------------------------------------------------------------------------

   private static List<Stage> commandStages(String name, Section section) {
      String command = text(section.get("command"));
      List<Stage> stages = new ArrayList<>();
      wayStages(section, command.isEmpty() ? "" : "/" + command.replaceFirst("^/+", ""), stages);
      // M43c: the other ways to type it, and what is below it, each with what it does
      for (String part : CommandParts.all(section)) {
         Section one = CommandParts.section(section, part);
         if (one != null && DefinitionCatalog.isEnabled(one)) {
            String own = text(one.get(CommandParts.usage(part) > 0 ? CommandFactory.ARGUMENTS : "command"));
            int arguments = own.indexOf('[');
            String line = "/" + name + CommandParts.names(part).stream().map(word -> " " + word).reduce("", String::concat);
            wayStages(one, arguments < 0 ? line : line + " " + own.substring(arguments), stages);
         }
      }

      return stages;
   }

   private static void wayStages(Section section, String typed, List<Stage> stages) {
      String type = DefinitionCatalog.commandType(section);
      Object actions = section.get("actions");
      if (!section.contains("type") && !(actions instanceof List<?>) && (section.contains(CommandFactory.USAGES) || section.isSection("subcommands"))) {
         return; // it only holds others
      }

      stages.add(new Stage(StageKind.PLAYER, typed.isEmpty() ? List.of() : List.of(typed), 0));
      List<String> check = checks(section, new String[] {"conditions"}, new String[] {"cooldown", "max_times", "once", "confirm", "warmup"});
      if (!check.isEmpty()) {
         stages.add(stage(StageKind.CHECK, check));
      }

      List<String> items = new ArrayList<>();
      if (actions instanceof List<?>) {
         items.addAll(actionLines(actions));
      } else if (section.isSection("to-run")) {
         Section toRun = section.getSection("to-run");
         int number = 1;
         for (String key : toRun.getRoutesAsStrings(false)) {
            String line = toRun.isSection(key) ? text(toRun.getSection(key).get("command")) : text(toRun.get(key));
            items.add(number++ + " " + (line.isEmpty() ? key : line));
         }
      } else if (!type.isBlank()) {
         items.add(type + (text(section.get("message")).isEmpty() ? "" : ": " + text(section.get("message"))));
      }

      stages.add(stage(StageKind.RUN, items));
      handlers(section, stages);
   }

   /** What is asked before it runs. */
   private static List<String> checks(Section section, String[] conditions, String[] limits) {
      List<String> check = new ArrayList<>();
      for (String key : conditions) {
         Object raw = section.get(key);
         if (raw == null) {
            continue;
         }

         List<ConditionTree> tree = ConditionTree.fromList(raw);
         String described = tree == null ? "?" : tree.isEmpty() ? "" : ConditionTree.describe(tree);
         if (!described.isEmpty()) {
            check.add(described);
         }
      }

      for (String key : limits) {
         String value = text(section.get(key));
         if (!value.isEmpty() && !value.equalsIgnoreCase("false") && !value.equals("0")) {
            check.add(key + (value.equalsIgnoreCase("true") ? "" : " " + value));
         }
      }

      String again = text(section.get(OneAtATime.FIELD));
      if (!again.isEmpty() && OneAtATime.Mode.of(again) != OneAtATime.Mode.TOGETHER) {
         check.add(OneAtATime.FIELD + " " + again);
      }

      return check;
   }

   private static void handlers(Section section, List<Stage> stages) {
      for (var extra : new Object[][] {{"on_failure", StageKind.FAILURE}, {"on_error", StageKind.ERROR}}) {
         Object raw = section.get((String)extra[0]);
         if (raw instanceof List<?> list && !list.isEmpty()) {
            stages.add(stage((StageKind)extra[1], actionLines(raw)));
         }
      }
   }

   // ---- triggers -------------------------------------------------------------------------------------

   private static List<Stage> triggerStages(Section section) {
      List<Stage> stages = new ArrayList<>();

      List<String> when = new ArrayList<>(listOf(section.get("on")));
      for (String key : new String[] {"every", "at"}) {
         String value = text(section.get(key));
         if (!value.isEmpty()) {
            when.add(key + " " + value);
         }
      }

      stages.add(stage(StageKind.WHEN, when));

      stages.add(stage(StageKind.CHECK, checks(section, new String[] {"conditions", "proxy_conditions"}, new String[] {"cooldown", "max_times", "once"})));
      stages.add(stage(StageKind.RUN, actionLines(section.get("actions"))));
      handlers(section, stages);
      return stages;
   }

   /** The triggers this one starts: its {@code then} names and its {@code run_trigger} actions. */
   private static List<Link> outgoing(Section section, Definitions definitions) {
      return named(section).stream().map(link -> new Link(link.name(), link.relation(), link.actionIndex(), block(link.name(), definitions))).toList();
   }

   /** The same links as they are written, without a look at the triggers they name. */
   static List<Link> named(Section section) {
      List<Link> links = new ArrayList<>();
      for (String target : listOf(section.get("then"))) {
         links.add(new Link(target, "then", 0, Block.NONE));
      }

      ActionLists.everyEntry(section.get("actions"), (number, entry) -> {
         String type = ActionSchema.normalise(text(entry.get("type")));
         List<String> targets = type.equals("run_trigger") ? List.of(text(entry.get("trigger"))) : type.equals("run_random") ? listOf(entry.get("triggers")) : List.of();
         targets.stream().filter(target -> !target.isEmpty()).forEach(target -> links.add(new Link(target, "action", number, Block.NONE)));
      });

      return links;
   }

   /**
    * M38b: a definition's values with every trigger it names passed through {@code rename}: {@code then}, the target of a
    * {@code run_trigger} and those of a {@code run_random}, in every action list it has (actions, on_failure, on_error,
    * a subcommand's own). The input is not changed.
    */
   static Object renameTargets(Object value, UnaryOperator<String> rename) {
      return renameTargets(value, true, rename);
   }

   private static Object renameTargets(Object value, boolean definition, UnaryOperator<String> rename) {
      if (value instanceof List<?> list) {
         List<Object> out = new ArrayList<>();
         for (Object item : list) out.add(renameTargets(item, false, rename));
         return out;
      }
      if (!(value instanceof Map<?, ?> map)) {
         return value;
      }

      String type = ActionSchema.normalise(text(map.get("type")));
      Map<String, Object> out = new LinkedHashMap<>();
      map.forEach((rawKey, item) -> {
         String key = String.valueOf(rawKey);
         boolean target = definition && key.equals("then") || type.equals("run_trigger") && key.equals("trigger")
            || type.equals("run_random") && key.equals("triggers");
         out.put(key, target ? renamed(item, rename) : renameTargets(item, false, rename));
      });
      return out;
   }

   private static Object renamed(Object value, UnaryOperator<String> rename) {
      if (value instanceof List<?> list) {
         List<Object> out = new ArrayList<>();
         for (Object item : list) out.add(item instanceof String name ? rename.apply(name) : item);
         return out;
      }
      return value instanceof String name ? rename.apply(name) : value;
   }

   /** M38b: the names a definition's values refer to, wherever {@link #renameTargets} would rewrite them. */
   static List<String> targets(Object value) {
      List<String> names = new ArrayList<>();
      renameTargets(value, name -> {
         if (!name.isBlank()) names.add(name.trim());
         return name;
      });
      return names;
   }

   /** The other triggers whose {@code then} or {@code run_trigger} names this one. */
   private static List<Link> incoming(String name, Definitions definitions) {
      List<Link> links = new ArrayList<>();
      for (String other : definitions.names(DraftTarget.Kind.TRIGGER)) {
         if (other.equalsIgnoreCase(name)) {
            continue;
         }

         Section section = definitions.section(DraftTarget.Kind.TRIGGER, other);
         if (section == null) {
            continue;
         }

         for (Link link : named(section)) {
            if (link.name().equalsIgnoreCase(name)) {
               links.add(new Link(other, link.relation(), link.actionIndex(), Block.NONE));
            }
         }
      }

      return links;
   }

   /** The triggers one trigger starts and those that start it, by the names in the file; names that are no trigger are left out. */
   record Neighbours(List<String> starts, List<String> startedBy) {
   }

   /** M15a: every trigger's neighbours by its name in lower case, from one look at each: to follow a long chain. */
   static Map<String, Neighbours> neighbours(Definitions definitions) {
      Map<String, String> names = new LinkedHashMap<>();
      Map<String, Neighbours> out = new LinkedHashMap<>();
      for (String name : definitions.names(DraftTarget.Kind.TRIGGER)) {
         String key = name.toLowerCase(Locale.ROOT);
         if (names.putIfAbsent(key, name) == null) out.put(key, new Neighbours(new ArrayList<>(), new ArrayList<>()));
      }
      names.forEach((key, name) -> {
         Section section = definitions.section(DraftTarget.Kind.TRIGGER, name);
         if (section == null) return;
         for (Link link : named(section)) {
            String target = link.name().toLowerCase(Locale.ROOT);
            if (!names.containsKey(target)) continue;
            out.get(key).starts().add(names.get(target));
            if (!target.equals(key)) out.get(target).startedBy().add(name);
         }
      });
      return out;
   }

   private static Block block(String target, Definitions definitions) {
      Section section = null;
      for (String name : definitions.names(DraftTarget.Kind.TRIGGER)) {
         if (name.equalsIgnoreCase(target)) {
            section = definitions.section(DraftTarget.Kind.TRIGGER, name);
            break;
         }
      }

      if (section == null) {
         return Block.MISSING;
      }

      if (!DefinitionCatalog.isEnabled(section)) {
         return Block.DISABLED;
      }

      return listOf(section.get("on")).stream().anyMatch(event -> event.equalsIgnoreCase("chain")) ? Block.NONE : Block.NOT_CHAIN;
   }

   // ---- helpers --------------------------------------------------------------------------------------

   private static List<Map<String, Object>> entries(Object raw) {
      try {
         return ActionLists.readList(raw);
      } catch (RuntimeException notAList) {
         return List.of();
      }
   }

   private static List<String> actionLines(Object raw) {
      List<String> lines = new ArrayList<>();
      int number = 1;
      for (Map<String, Object> entry : entries(raw)) {
         String type = ActionLists.typeOf(entry);
         String detail;
         try {
            detail = ActionLists.describe(entry);
         } catch (RuntimeException unreadable) {
            detail = "";
         }

         // A summary that already starts with the type ("delay 2s") is not prefixed with it a second time.
         boolean named = detail != null && detail.regionMatches(true, 0, type, 0, type.length());
         lines.add((number++ + " " + (named ? "" : type + " ") + (detail == null ? "" : detail).trim()).trim());
      }

      return lines;
   }

   private static Stage stage(StageKind kind, List<String> items) {
      if (items.size() <= MAX_ITEMS) {
         return new Stage(kind, List.copyOf(items), 0);
      }

      return new Stage(kind, List.copyOf(items.subList(0, MAX_ITEMS)), items.size() - MAX_ITEMS);
   }

   private static List<String> listOf(Object raw) {
      List<String> out = new ArrayList<>();
      if (raw instanceof List<?> list) {
         for (Object item : list) {
            String value = text(item);
            if (!value.isEmpty() && !(item instanceof Section) && !(item instanceof Map<?, ?>)) {
               out.add(value);
            }
         }
      } else if (raw != null && !(raw instanceof Section) && !(raw instanceof Map<?, ?>)) {
         String value = text(raw);
         if (!value.isEmpty()) {
            out.add(value);
         }
      }

      return out;
   }

   private static String text(Object raw) {
      return raw == null ? "" : String.valueOf(raw).trim();
   }
}
