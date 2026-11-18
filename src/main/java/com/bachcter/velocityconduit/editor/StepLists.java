package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.types.ConsoleCommandType;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * M13F F4.2: the shared Step List operations for {@code console_command.to-run} (Gate C).
 *
 * <p>{@code to-run} is a YAML <em>mapping</em> of numbered steps, not a list. The editor may show it as an ordered
 * list of rows, but this class only ever reads and writes the mapping: keys are opaque strings kept exactly as they
 * are, the order of the mapping is the order the parser runs the steps in, new keys never overwrite existing ones,
 * and keys inside a step that the editor does not know are carried through untouched. Every operation returns an
 * {@link EditOp} that recreates the mapping, so nothing here can emit a sequence.
 *
 * <p>The parser ({@link ConsoleCommandType}) stays the authority; the checks here mirror its per-step rules so an
 * invalid step never enters the Draft from a form.
 */
public final class StepLists {
   /** The fields of one step, all required by the parser. */
   public static final List<String> FIELDS = List.of("executes-on", "runs-on", "command");

   private StepLists() {
   }

   /** The mapping at {@code route} as detached values in document order; an absent mapping reads as empty. */
   public static Map<String, Object> read(YamlDocument document, String route) {
      return readMapping(document.get(route));
   }

   /** Detaches a raw mapping node (a Section or Map) so changes never touch the live Draft. Null reads as empty. */
   public static Map<String, Object> readMapping(Object raw) {
      if (raw == null) {
         return new LinkedHashMap<>();
      }

      Object copy = EditOp.deepCopy(raw);
      if (copy instanceof Map<?, ?> map) {
         Map<String, Object> out = new LinkedHashMap<>();
         map.forEach((key, value) -> out.put(String.valueOf(key), value));
         return out;
      }

      throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.runMappingStepsSoStep"));
   }

   /**
    * The key a new step gets: one more than the largest whole-number key, or {@code 1} when there is none. A key that
    * is somehow taken is skipped forward, so the result never matches an existing key. Deterministic for a given set.
    */
   public static String nextKey(Set<String> existing) {
      long highest = 0;
      for (String key : existing) {
         if (!key.isEmpty() && key.length() <= 17 && key.chars().allMatch(Character::isDigit)) {
            highest = Math.max(highest, Long.parseLong(key));
         }
      }

      long candidate = highest + 1;
      while (existing.contains(Long.toString(candidate))) {
         candidate++;
      }

      return Long.toString(candidate);
   }

   /** Appends a step under a fresh key. */
   public static EditOp add(YamlDocument document, String route, Map<String, Object> provided) {
      Map<String, Object> steps = read(document, route);
      requireRoom(steps.size());
      Map<String, Object> step = build(null, provided);
      steps.put(nextKey(steps.keySet()), step);
      return EditOp.replace(route, steps);
   }

   /** Refuses to grow a step list that already holds the most steps the parser accepts. */
   static void requireRoom(int size) {
      if (size >= ConsoleCommandType.MAX_STEPS) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.consoleCommandType.tooManySteps", "count", size + 1, "max", ConsoleCommandType.MAX_STEPS));
      }
   }

   /** Changes the provided fields of the step under {@code key}; every other field of the step is kept. */
   public static EditOp update(YamlDocument document, String route, String key, Map<String, Object> provided) {
      Map<String, Object> steps = read(document, route);
      Object existing = require(steps, key);
      if (!(existing instanceof Map<?, ?> map)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.stepSectionSoCannotEdited", "key", key));
      }

      Map<String, Object> current = new LinkedHashMap<>();
      map.forEach((k, v) -> current.put(String.valueOf(k), v));
      steps.put(key, build(current, provided));
      return EditOp.replace(route, steps);
   }

   public static EditOp remove(YamlDocument document, String route, String key) {
      Map<String, Object> steps = read(document, route);
      require(steps, key);
      steps.remove(key);
      return EditOp.replace(route, steps);
   }

   /** Copies a step under a fresh key, directly after the original. Every field, known or not, is carried over. */
   public static EditOp duplicate(YamlDocument document, String route, String key) {
      Map<String, Object> steps = read(document, route);
      Object original = require(steps, key);
      requireRoom(steps.size());
      String fresh = nextKey(steps.keySet());
      Map<String, Object> result = new LinkedHashMap<>();
      for (Map.Entry<String, Object> entry : steps.entrySet()) {
         result.put(entry.getKey(), entry.getValue());
         if (entry.getKey().equals(key)) {
            result.put(fresh, EditOp.deepCopy(original));
         }
      }

      return EditOp.replace(route, result);
   }

   /** Moves a step by {@code delta} positions (-1 earlier, +1 later). Keys and step contents are unchanged. */
   public static EditOp move(YamlDocument document, String route, String key, int delta) {
      Map<String, Object> steps = read(document, route);
      require(steps, key);
      List<String> order = new java.util.ArrayList<>(steps.keySet());
      int from = order.indexOf(key);
      int to = from + delta;
      if (to < 0 || to >= order.size()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of(delta < 0 ? "diag.stepLists.cannotMoveTop" : "diag.stepLists.cannotMoveBottom"));
      }

      order.remove(from);
      order.add(to, key);
      Map<String, Object> result = new LinkedHashMap<>();
      for (String k : order) {
         result.put(k, steps.get(k));
      }

      return EditOp.replace(route, result);
   }

   private static Object require(Map<String, Object> steps, String key) {
      if (key == null || !steps.containsKey(key)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.noStepRun", "key", key));
      }

      return steps.get(key);
   }

   /** The step map to store: the existing fields (unknown ones included), then the provided known fields over them. */
   private static Map<String, Object> build(Map<String, Object> existing, Map<String, Object> provided) {
      Map<String, Object> step = existing == null ? new LinkedHashMap<>() : new LinkedHashMap<>(existing);
      Map<String, Object> fields = provided == null ? Map.of() : provided;
      for (Map.Entry<String, Object> field : fields.entrySet()) {
         if (!FIELDS.contains(field.getKey())) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.fieldValidRunStep", "key", field.getKey()));
         }

         if (field.getValue() == null) {
            continue;
         }

         if (!(field.getValue() instanceof String) && !(field.getValue() instanceof Number) && !(field.getValue() instanceof Boolean)) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.fieldRunStepText", "key", field.getKey()));
         }

         step.put(field.getKey(), String.valueOf(field.getValue()));
      }

      for (String name : FIELDS) {
         Object value = step.get(name);
         if (value == null || String.valueOf(value).isBlank()) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.requiredFieldBlankRunStep", "name", name));
         }
      }

      String executes = String.valueOf(step.get("executes-on"));
      String runs = String.valueOf(step.get("runs-on"));
      ConsoleCommandType.ConsoleExecutesOn executesOn = ConsoleCommandType.ConsoleExecutesOn.parse(executes);
      if (executesOn == null) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.invalidExecutesValidValues", "executes", executes, "validValues", ConsoleCommandType.ConsoleExecutesOn.validValues()));
      }

      ConsoleCommandType.ConsoleCommandServer runsOn = ConsoleCommandType.ConsoleCommandServer.parse(runs);
      if (runsOn == null) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.invalidRunsValidValues", "runs", runs, "validValues", ConsoleCommandType.ConsoleCommandServer.validValues()));
      }

      if (executesOn == ConsoleCommandType.ConsoleExecutesOn.CONSOLE && runsOn == ConsoleCommandType.ConsoleCommandServer.BACKEND) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.stepLists.consoleCommandsMayOnlyRun"));
      }

      return step;
   }
}
