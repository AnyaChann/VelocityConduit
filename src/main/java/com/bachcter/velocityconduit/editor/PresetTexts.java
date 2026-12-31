package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ForEachAction;
import com.bachcter.velocityconduit.actions.RepeatAction;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.schema.CommandSchema;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * M40c: which questions of a preset ask for a text players see, so that the page puts its text tools above them, and
 * what that text can say about the run. A question counts when every place that uses its answer is such a text, and none
 * is inside a tag: the address in {@code <click:open_url:'${url}'>} is an address even though a message holds it.
 */
public final class PresetTexts {
   /**
    * @param player whether every place it goes to has a player
    * @param values the values of the run ({@code %name%} without the %) that every place it goes to can fill
    */
   public record Place(boolean player, List<String> values) {
      private Place with(List<CommandParameter> more) {
         List<String> all = new ArrayList<>(this.values);
         more.stream().map(one -> one.name).filter(name -> !all.contains(name)).forEach(all::add);
         return new Place(this.player, all);
      }
   }

   /** M43f: what players read of an item of a menu and of a part of a dialog. */
   private static final Set<String> PIECE_TEXTS = Set.of("name", "lines", "text", "button", "tip", "label");
   private final RegistrySet registries;
   private final Map<String, Place> places = new LinkedHashMap<>();
   private final Set<String> refused = new LinkedHashSet<>();

   private PresetTexts(RegistrySet registries) {
      this.registries = registries;
   }

   /** The questions that ask for a text players see, by id. */
   public static Map<String, Place> of(PresetFile file, RegistrySet registries) {
      PresetTexts found = new PresetTexts(registries);
      for (PresetFile.Part part : file.parts()) {
         if (part.kind() == DraftTarget.Kind.COMMAND) {
            found.command(part.part(), part.body());
         } else {
            found.trigger(part.body());
         }
      }
      found.places.keySet().removeAll(found.refused);
      found.places.keySet().removeIf(id -> file.input(id) == null || file.input(id).type() != PresetFile.InputType.TEXT);
      return found.places;
   }

   private void command(String name, Map<?, ?> body) {
      this.command(name, string(body.get("command")), body);
   }

   /** @param line what can be typed */
   private void command(String name, String line, Map<?, ?> body) {
      Set<String> texts = new LinkedHashSet<>();
      for (FieldSpec field : CommandSchema.form(this.registries.commands(), string(body.get(CommandSchema.TYPE))).fields()) {
         if (field.formatted()) texts.add(field.key());
      }
      Set<String> values = new LinkedHashSet<>();
      List<CommandParameter> typed = line.isEmpty() ? null : CommandValidator.parseArguments(line, "command", "", new Problems());
      if (typed != null) typed.forEach(parameter -> values.add(parameter.name));
      Place place = new Place(true, List.copyOf(values));
      body.forEach((key, value) -> {
         if (key.equals("subcommands") && value instanceof Map<?, ?> children) {
            children.forEach((child, under) -> {
               if (under instanceof Map<?, ?> fields) this.command(string(child), fields); else this.use(under, false, place);
            });
         } else if (key.equals(CommandFactory.USAGES) && value instanceof List<?> usages) {
            usages.forEach(usage -> {
               if (usage instanceof Map<?, ?> fields) this.command(name, string(fields.get(CommandFactory.ARGUMENTS)), fields); else this.use(usage, false, place);
            });
         } else if (key.equals("actions") || key.equals("on_failure") || key.equals("on_error")) {
            this.actions(value, key.equals("actions") ? place : new Place(true, java.util.stream.Stream.concat(place.values().stream(), ActionSlotRegistry.FAILURE_VARIABLES.stream().map(one -> one.name)).toList()));
         } else {
            this.use(value, texts.contains(string(key)), place);
         }
      });
   }

   private void trigger(Map<String, Object> body) {
      Set<String> events = new LinkedHashSet<>();
      for (Object event : body.get("on") instanceof List<?> many ? many : body.get("on") == null ? List.of() : List.of(body.get("on"))) events.add(string(event).trim());
      boolean proxyWide = this.registries.events().isProxyWide(events, string(body.get("scope")));
      // what each of its events fills; what only one of them fills is empty when another one starts the trigger
      Set<String> own = null;
      for (String id : events) {
         TriggerEventRegistry.Event event = this.registries.events().find(id);
         Set<String> filled = new LinkedHashSet<>(event == null ? List.of() : event.provides());
         if (own == null) own = filled; else own.retainAll(filled);
      }
      List<String> values = new ArrayList<>(own == null ? Set.of() : own);
      body.forEach((key, value) -> {
         ActionSlotRegistry.Slot slot = this.registries.slots().all().stream()
            .filter(one -> one.owner() == ActionSlotRegistry.Owner.TRIGGER && one.key().equals(key)).findFirst().orElse(null);
         if (slot == null) {
            this.use(value, false, null);
            return;
         }
         List<String> here = new ArrayList<>(values);
         if (slot.variables(proxyWide).stream().anyMatch(ActionSlotRegistry.FAILURE_VARIABLES::contains)) {
            ActionSlotRegistry.FAILURE_VARIABLES.forEach(parameter -> here.add(parameter.name));
         }
         this.actions(value, new Place(!proxyWide, here));
      });
   }

   private void actions(Object value, Place place) {
      for (Object item : value instanceof List<?> list ? list : value == null ? List.of() : List.of(value)) {
         if (item instanceof Map<?, ?> action) {
            List<String> texts = this.registries.actions().formattedKeys(string(action.get("type")));
            String type = ActionTypeRegistry.normalise(string(action.get("type")));
            // M43d: what the lists inside it know besides
            Place inside = switch (type) {
               case "repeat" -> place.with(RepeatAction.VALUES);
               case "for_each" -> new Place(true, place.values()).with(ForEachAction.VALUES);
               default -> place;
            };
            action.forEach((key, field) -> {
               FieldKind kind = ActionSchema.kindOf(this.registries.actions(), type, string(key));
               if (kind == FieldKind.ACTIONS) {
                  this.actions(field, inside);
               } else if ((kind == FieldKind.BRANCHES || kind == FieldKind.PIECES) && field instanceof List<?> branches) {
                  for (Object branch : branches) {
                     if (branch instanceof Map<?, ?> one) {
                        one.forEach((name, held) -> {
                           if (name.equals("actions")) this.actions(held, inside); else this.use(held, kind == FieldKind.PIECES && PIECE_TEXTS.contains(name), place);
                        });
                     } else {
                        this.use(branch, false, place);
                     }
                  }
               } else {
                  this.use(field, texts.contains(string(key)), place);
               }
            });
         } else {
            this.use(item, false, place);
         }
      }
   }

   private void use(Object value, boolean text, Place place) {
      if (value instanceof Map<?, ?> nested) {
         nested.values().forEach(one -> this.use(one, false, place));
      } else if (value instanceof List<?> list) {
         list.forEach(one -> this.use(one, text, place));
      } else if (value instanceof String written) {
         for (PresetFile.Mark mark : PresetFile.marks(written)) {
            if (!text || insideTag(written, mark.at())) {
               this.refused.add(mark.id());
               continue;
            }
            this.places.merge(mark.id(), place, (one, other) -> new Place(one.player() && other.player(), one.values().stream().filter(other.values()::contains).toList()));
         }
      }
   }

   /** Whether a position is between a tag's {@code <} and its {@code >}; a {@code >} in quotes does not end it. */
   static boolean insideTag(String text, int at) {
      boolean inside = false;
      char quote = 0;
      for (int i = 0; i < at; i++) {
         char c = text.charAt(i);
         if (c == '\\') {
            i++;
         } else if (!inside) {
            char next = i + 1 < text.length() ? text.charAt(i + 1) : ' ';
            inside = c == '<' && (Character.isLetter(next) || "/#!?".indexOf(next) >= 0);
         } else if (quote != 0) {
            if (c == quote) quote = 0;
         } else if (c == '\'' || c == '"') {
            quote = c;
         } else if (c == '>') {
            inside = false;
         }
      }
      return inside;
   }

   private static String string(Object value) {
      return value == null ? "" : String.valueOf(value);
   }
}
