package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * M38b: makes a preset out of stored definitions, of any file and whoever wrote it. It collects a definition (or a file)
 * with the triggers that it starts, finds the values that look like answers, and puts a question mark in their place.
 * It reads the loaded definitions only; {@link PresetService} writes the result.
 */
public final class PresetMaker {
   /** One definition that can go in. {@code words} is what players type, or the trigger's events. */
   public record Piece(DraftTarget.Kind kind, String name, String words, List<String> aliases) {
      public String key() {
         return this.kind.directory() + "/" + this.name;
      }
   }

   /** Where a value was found: the piece, and the number of the action it is in (0 outside the actions). */
   public record Place(String piece, int step) {
   }

   /** A value that looks like an answer, with every place that holds it. */
   public record Candidate(PresetFile.InputType type, String value, List<Place> places) {
   }

   public record Source(String name, String file, List<Piece> pieces, List<Candidate> candidates) {
   }

   /** A value to ask for, and the question. */
   public record Ask(PresetFile.InputType type, String value, String label) {
   }

   /** What to keep: {@code pieces} by {@link Piece#key}; {@code replaces} is the id of an own preset, or null. */
   public record Request(DraftTarget.Kind kind, String name, String file, List<String> pieces, List<Ask> asks, String title, String description, String replaces) {
   }

   private record Stored(DraftTarget.Kind kind, String name, String file, Map<String, Object> body) {
      String key() {
         return this.kind.directory() + "/" + this.name;
      }
   }

   /** What holds conditions: of a trigger or command, of an action (M43d), and the groups of them. */
   private static final Set<String> CONDITIONS = Set.of("conditions", "proxy_conditions", "any", "xor", "one", "all", "not", "if", "while", "until", "matching");
   private final DraftValidator.Context context;

   PresetMaker(DraftValidator.Context context) {
      this.context = context;
   }

   // ---- collecting -----------------------------------------------------------------------------------

   private List<Stored> collect(DraftTarget.Kind kind, String name, String file) {
      List<Stored> triggers = stored(DraftTarget.Kind.TRIGGER, this.context.triggerSources());
      List<Stored> all = kind == DraftTarget.Kind.TRIGGER ? triggers : stored(kind, this.context.commandSources());
      Map<String, Stored> found = new LinkedHashMap<>();
      Deque<Stored> next = new ArrayDeque<>();
      for (Stored one : all) {
         boolean wanted = file != null ? one.file().equalsIgnoreCase(file) : one.name().equalsIgnoreCase(name);
         if (wanted && found.putIfAbsent(one.key(), one) == null) next.add(one);
      }
      if (found.isEmpty()) {
         throw file != null ? refusal("diag.preset.emptyFile", "file", file) : refusal("diag.export.noDefinition", "kind", kind.name().toLowerCase(Locale.ROOT), "name", String.valueOf(name));
      }
      while (!next.isEmpty()) {
         for (String target : FlowMap.targets(next.poll().body())) {
            for (Stored trigger : triggers) {
               if (trigger.name().equalsIgnoreCase(target) && found.putIfAbsent(trigger.key(), trigger) == null) next.add(trigger);
            }
         }
      }
      if (found.size() > PresetFile.MAX_DEFINITIONS) throw refusal("diag.import.tooManyDefinitions", "limit", PresetFile.MAX_DEFINITIONS);
      return List.copyOf(found.values());
   }

   private static List<Stored> stored(DraftTarget.Kind kind, List<ConfigManager.Source> sources) {
      List<Stored> out = new ArrayList<>();
      for (ConfigManager.Source source : sources) {
         Section root = source.definitions();
         if (root == null) continue;
         for (String name : root.getRoutesAsStrings(false)) {
            if (root.isSection(name)) out.add(new Stored(kind, name, source.file(), PresetFile.plain(root.getSection(name))));
         }
      }
      return out;
   }

   Source source(DraftTarget.Kind kind, String name, String file) {
      List<Stored> all = this.collect(kind, name, file);
      List<Piece> pieces = new ArrayList<>();
      Map<String, Candidate> candidates = new LinkedHashMap<>();
      for (Stored one : all) {
         Object words = one.kind() == DraftTarget.Kind.COMMAND ? one.body().getOrDefault("command", "/" + one.name()) : one.body().get("on");
         String said = words instanceof List<?> list ? String.join(", ", list.stream().map(String::valueOf).toList()) : words == null ? "" : String.valueOf(words);
         pieces.add(new Piece(one.kind(), one.name(), said, one.kind() == DraftTarget.Kind.COMMAND ? PresetService.aliases(one.body()) : List.of()));
         walk(one.body(), "", 0, (type, value, step) -> {
            Candidate known = candidates.computeIfAbsent(type + ":" + value, ignored -> new Candidate(type, value, new ArrayList<>()));
            known.places().add(new Place(one.key(), step));
         });
      }
      String title = file == null ? all.get(0).name() : file.substring(file.lastIndexOf('/') + 1).replaceFirst("\\.[^.]+$", "");
      return new Source(title, file, pieces, List.copyOf(candidates.values()));
   }

   private interface Finder {
      void found(PresetFile.InputType type, String value, int step);
   }

   private static void walk(Object value, String key, int step, Finder finder) {
      if (value instanceof Map<?, ?> nested) {
         nested.forEach((name, item) -> {
            if (!name.equals("aliases")) walk(item, meaning(nested, name), step, finder);
         });
      } else if (value instanceof List<?> list && servers(key, list) != null) {
         finder.found(PresetFile.InputType.SERVERS, servers(key, list), step);
      } else if (value instanceof List<?> list) {
         boolean actions = key.equals("actions") || key.equals("on_failure") || key.equals("on_error");
         for (int index = 0; index < list.size(); index++) walk(list.get(index), key, actions && step == 0 ? index + 1 : step, finder);
      } else if (value != null) {
         PresetFile.InputType type = typeOf(key);
         String text = String.valueOf(value);
         // Only what can be given back as an answer can be asked for: one line, of the right shape.
         if (type != null && text.equals(text.trim()) && PresetFile.problem(new PresetFile.Input("x", type, "x", "", "", List.of()), text) == null) finder.found(type, text, step);
      }
   }

   /** M43d: the {@code to} of an action is for whom it is, that of a trigger a server. */
   private static String meaning(Map<?, ?> around, Object key) {
      return key.equals(ActionTypeRegistry.TO) && around.get("type") != null ? "" : String.valueOf(key);
   }

   /** Several servers in one place are one question; null for any other list. */
   private static String servers(String key, List<?> list) {
      if (typeOf(key) != PresetFile.InputType.SERVER || list.size() < 2 || !list.stream().allMatch(String.class::isInstance)) return null;
      String text = String.join(", ", list.stream().map(String::valueOf).toList());
      return PresetFile.servers(text).size() == list.size()
         && PresetFile.problem(new PresetFile.Input("x", PresetFile.InputType.SERVERS, "x", "", "", List.of()), text) == null ? text : null;
   }

   /** The kind of question a field's value can become; null for a field that is not asked for. */
   private static PresetFile.InputType typeOf(String key) {
      return switch (key) {
         case "server", "from", "to" -> PresetFile.InputType.SERVER;
         case "delay", "every", "cooldown", "within", "after" -> PresetFile.InputType.DURATION;
         case "at" -> PresetFile.InputType.TIME;
         case "message", "title", "subtitle" -> PresetFile.InputType.TEXT;
         default -> key.endsWith("permission") ? PresetFile.InputType.PERMISSION : null;
      };
   }

   // ---- making ---------------------------------------------------------------------------------------

   PresetFile make(Request request) {
      List<Stored> all = this.collect(request.kind(), request.name(), request.file());
      List<Stored> kept = all.stream().filter(one -> request.pieces() == null || request.pieces().contains(one.key())).toList();
      if (kept.isEmpty()) throw refusal("diag.preset.nothingKept");

      String title = clean(request.title());
      String description = clean(request.description());
      if (title.isEmpty()) throw refusal("diag.preset.noName");
      if (title.length() > PresetFile.MAX_NAME_CHARS) throw refusal("diag.preset.headerTooLong", "field", "name", "limit", PresetFile.MAX_NAME_CHARS);
      if (description.length() > PresetFile.MAX_DESCRIPTION_CHARS) throw refusal("diag.preset.headerTooLong", "field", "description", "limit", PresetFile.MAX_DESCRIPTION_CHARS);

      List<PresetFile.Input> inputs = new ArrayList<>();
      Map<String, String> marks = new LinkedHashMap<>();
      Map<PresetFile.InputType, Integer> numbers = new LinkedHashMap<>();
      for (Ask ask : request.asks()) {
         if (inputs.size() == PresetFile.MAX_INPUTS) throw refusal("diag.preset.tooManyInputs", "limit", PresetFile.MAX_INPUTS);
         int number = numbers.merge(ask.type(), 1, Integer::sum);
         String id = ask.type().name().toLowerCase(Locale.ROOT) + (number > 1 ? "_" + number : "");
         String label = clean(ask.label());
         if (label.length() > PresetFile.MAX_LABEL_CHARS) throw refusal("diag.preset.headerTooLong", "field", "label", "limit", PresetFile.MAX_LABEL_CHARS);
         if (marks.putIfAbsent(ask.type() + ":" + ask.value(), "${" + id + "}") == null) {
            inputs.add(new PresetFile.Input(id, ask.type(), label.isEmpty() ? id : label, "", ask.value(), List.of()));
         }
      }

      // What their names begin with together ("journey-" of journey-start, journey-kit) is the name to choose later.
      String shared = kept.size() > 1 ? shared(kept) : "";
      Map<String, String> parts = new LinkedHashMap<>();
      Map<String, String> renamed = new LinkedHashMap<>();
      Set<String> taken = new HashSet<>();
      for (Stored one : kept) {
         String part = !shared.isEmpty() ? one.name().substring(shared.length()) : kept.size() > 1 && request.file() == null && one == all.get(0) ? "main" : one.name();
         while (!taken.add(one.kind() + ":" + part.toLowerCase(Locale.ROOT))) part += "-2";
         parts.put(one.key(), part);
         if (one.kind() == DraftTarget.Kind.TRIGGER) renamed.put(one.name().toLowerCase(Locale.ROOT), part);
      }
      UnaryOperator<String> rename = target -> renamed.getOrDefault(target.trim().toLowerCase(Locale.ROOT), target);

      List<PresetFile.Part> made = new ArrayList<>();
      for (Stored one : kept) {
         refuseMarks(one);
         Object body = mark(FlowMap.renameTargets(one.body(), rename), "", marks);
         made.add(new PresetFile.Part(one.kind(), parts.get(one.key()), PresetFile.map((Map<?, ?>) body)));
      }
      String base = kept.size() == 1 ? "" : !shared.isEmpty() ? shared.replaceFirst("[-_]+$", "") : this.nameOf(request, all);
      return new PresetFile(title, description, base, inputs, this.needs(kept), made);
   }

   private String nameOf(Request request, List<Stored> all) {
      String name = request.file() == null ? all.get(0).name() : request.file().substring(request.file().lastIndexOf('/') + 1).replaceFirst("\\.[^.]+$", "");
      String usable = name.replaceAll("[^A-Za-z0-9_-]+", "-").replaceAll("^[-_]+|[-_]+$", "");
      return usable.isEmpty() ? "preset" : usable;
   }

   private static String shared(List<Stored> kept) {
      String start = kept.get(0).name();
      for (Stored one : kept) {
         while (!one.name().startsWith(start)) start = start.substring(0, start.length() - 1);
      }
      String prefix = start.replaceFirst("[^-_]*$", "");
      return prefix.replaceAll("[-_]", "").isEmpty() || kept.stream().anyMatch(one -> one.name().length() == prefix.length()) ? "" : prefix;
   }

   /** Everything but {@code enabled} and a command's other names, which two commands cannot share. */
   private static Object mark(Object value, String key, Map<String, String> marks) {
      if (value instanceof Map<?, ?> nested) {
         Map<String, Object> out = new LinkedHashMap<>();
         nested.forEach((name, item) -> {
            if (!name.equals("enabled") && !name.equals("aliases")) out.put(String.valueOf(name), mark(item, meaning(nested, name), marks));
         });
         return out;
      }
      if (value instanceof List<?> list) {
         String together = servers(key, list) == null ? null : marks.get(PresetFile.InputType.SERVERS + ":" + servers(key, list));
         return together != null ? together : list.stream().map(item -> mark(item, key, marks)).toList();
      }
      PresetFile.InputType type = value == null ? null : typeOf(key);
      String mark = type == null ? null : marks.get(type + ":" + value);
      return mark == null ? value : mark;
   }

   /** A text that holds {@code ${word}} already would turn into a question nobody asked for. */
   private static void refuseMarks(Stored one) {
      Deque<Object> next = new ArrayDeque<>(List.of(one.body()));
      while (!next.isEmpty()) {
         Object value = next.poll();
         if (value instanceof Map<?, ?> nested) nested.values().stream().filter(item -> item != null).forEach(next::add);
         else if (value instanceof List<?> list) list.stream().filter(item -> item != null).forEach(next::add);
         else if (value instanceof String text && PresetFile.hasMark(text)) throw refusal("diag.preset.hasMark", "name", one.name());
      }
   }

   private static String clean(String text) {
      return text == null ? "" : text.replaceAll("[\\p{Cntrl}]+", " ").trim();
   }

   /** The integrations its events, conditions, actions and placeholders come from. */
   private List<String> needs(List<Stored> kept) {
      RegistrySet registries = this.context.registries();
      Set<String> out = new LinkedHashSet<>();
      for (Stored one : kept) this.needs(one.body(), "", registries, out);
      out.remove("");
      return List.copyOf(out);
   }

   private void needs(Object value, String key, RegistrySet registries, Set<String> out) {
      if (value instanceof Map<?, ?> nested) {
         nested.forEach((rawName, item) -> {
            String name = String.valueOf(rawName);
            if (CONDITIONS.contains(key)) {
               for (ConditionRegistry.Scope scope : ConditionRegistry.Scope.values()) {
                  ConditionRegistry.Leaf leaf = registries.conditions().find(scope, name);
                  if (leaf != null) out.add(leaf.requires());
               }
            }
            this.needs(item, name, registries, out);
         });
      } else if (value instanceof List<?> list) {
         for (Object item : list) this.needs(item, key, registries, out);
      } else if (value instanceof String text) {
         if (key.equals("on")) {
            TriggerEventRegistry.Event event = registries.events().find(text.trim().toLowerCase(Locale.ROOT));
            if (event != null) out.add(event.requires());
         } else if (key.equals("type")) {
            ActionTypeRegistry.Type type = registries.actions().find(text.trim().toLowerCase(Locale.ROOT));
            if (type != null) out.add(type.requires());
         } else if (text.indexOf('%') >= 0) {
            for (PlaceholderRegistry.Entry entry : registries.placeholders().all()) {
               if (!entry.requires().isEmpty() && text.contains("%" + entry.name() + (entry.parameterised() ? ":" : "%"))) out.add(entry.requires());
            }
         }
      }
   }

   private static Text.Refusal refusal(String key, Object... params) {
      return new Text.Refusal(Text.of(key, params));
   }
}
