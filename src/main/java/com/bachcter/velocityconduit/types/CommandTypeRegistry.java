package com.bachcter.velocityconduit.types;

import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The single source of truth for Command Types (M13F F4.1): id, form order, type-specific fields, the keys each type
 * may carry, the common fields, and the handler that builds the command.
 *
 * <p>{@link CommandFactory}, {@code BaseCommand.from} and the editor {@code CommandSchema} all read from here. Like
 * {@code ActionTypeRegistry} it is an immutable instance (Gate A): collected in a {@link Builder}, frozen by
 * {@link Builder#build()}, duplicate ids fail the build.
 *
 * <p>Registration order is the form order. The "valid types" text of a parse error keeps its historical order through
 * a separate message order so existing error text stays byte-identical.
 */
public final class CommandTypeRegistry {
   /**
    * Builds one command of a type from an already-read {@code base}; returns null after reporting an error. The
    * registries are the ones of the {@link RegistrySet} the command is loaded with, so a command that parses actions
    * uses that set's action types and action slots.
    */
   @FunctionalInterface
   public interface Handler {
      BaseCommand build(
         String name, Section section, BaseCommand base, RegistrySet registries, String where, Problems problems
      );
   }

   /**
    * One registered command type.
    *
    * @param id      the normalised id, e.g. {@code message_self}
    * @param runtime the runtime tag stored on the built command
    * @param fields  the type-specific form fields, in form order
    * @param handler never null
    */
   public record Type(String id, CommandType runtime, List<FieldSpec> fields, Handler handler, Set<Capability> capabilities,
                      String label, String description, String example) {
      public Type(String id, CommandType runtime, List<FieldSpec> fields, Handler handler) {
         this(id, runtime, fields, handler, Set.of());
      }

      public Type(String id, CommandType runtime, List<FieldSpec> fields, Handler handler, Set<Capability> capabilities) {
         this(id, runtime, fields, handler, capabilities, "", "", "");
      }

      public Type {
         id = normalise(id);
         if (id.isEmpty()) {
            throw new IllegalArgumentException("a command type id is required");
         }

         if (runtime == null || handler == null) {
            throw new IllegalArgumentException("command type '" + id + "' needs a runtime tag and a handler");
         }

         fields = List.copyOf(fields == null ? List.of() : fields);
         capabilities = capabilities == null || capabilities.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(capabilities));
         label = label == null ? "" : label.trim();
         description = description == null ? "" : description.trim();
         example = example == null ? "" : example.strip();
      }

      /** M17c: the same type with the name and sentence people read it by (Wiki, type picker). */
      public Type shown(String label, String description) {
         return new Type(this.id, this.runtime, this.fields, this.handler, this.capabilities, label, description, this.example);
      }

      /** M17c: the same type with its documented example (one whole command definition, not translated). */
      public Type withExample(String yaml) {
         return new Type(this.id, this.runtime, this.fields, this.handler, this.capabilities, this.label, this.description, yaml);
      }

      /** The same type with these capabilities. */
      public Type withCapabilities(Capability... declared) {
         return new Type(this.id, this.runtime, this.fields, this.handler, declared.length == 0 ? Set.of() : EnumSet.copyOf(java.util.Arrays.asList(declared)), this.label, this.description, this.example);
      }
   }

   /** What a type owns in the editor, so adapters ask the registry instead of comparing type ids. */
   public enum Capability {
      /** The command owns an ordered action list (the COMMAND_ACTIONS slot): a sequence. */
      ACTION_LIST,
      /** The command owns a numbered console step list ({@code to-run}). */
      STEP_LIST
   }

   /** Fields every command reads, whatever its type. */
   static final List<FieldSpec> COMMON = List.of(
      FieldSpec.required("command", "the command line, e.g. /alert [message:greedy_string]"),
      FieldSpec.optional("aliases", "extra names the command also answers to (comma separated)").of(FieldKind.STRING_LIST),
      FieldSpec.optional("permission", "permission a player needs to run the command"),
      FieldSpec.optional("cooldown", "how long the same player waits before running it again, such as 30s, 10m or 2h"),
      // M43c: what is asked before it runs
      FieldSpec.optional("conditions", "what has to be true for the player, as in a trigger; otherwise nothing happens and they are told so").of(FieldKind.CONDITION_TREE),
      FieldSpec.optional("refused", "what the player is told when the conditions do not hold").of(FieldKind.MULTILINE_TEXT).playerText(),
      FieldSpec.optional("missing", "what the player is told when an argument is missing; %usage% is how the command is typed. true says just that").of(FieldKind.MULTILINE_TEXT).playerText(),
      FieldSpec.optional("once", "whether each player may use it once and never again").of(FieldKind.BOOLEAN),
      FieldSpec.optional("max_times", "how many times each player may use it in all").of(FieldKind.NUMBER),
      FieldSpec.optional("confirm", "asks the player to confirm, and how long they have for it, such as 15s"),
      FieldSpec.optional("warmup", "how long the player waits before it runs, such as 3s; going to another server ends the wait"),
      FieldSpec.optional("sound", "sound played for the player after the command runs"),
      FieldSpec.optional("enabled", "whether the command is active (default: true)").of(FieldKind.BOOLEAN),
      FieldSpec.optional("usages", "other ways to type the command, each with its own arguments, permission and actions").of(FieldKind.ORDERED_LIST)
   );

   /** M43c: what can be typed after the command's name, in one of its {@code usages}. */
   public static final FieldSpec ARGUMENTS = FieldSpec.required("arguments", "what is typed after the command's name, such as [place:choice(shop,arena)]; empty for nothing");
   /** M43c: the common fields a usage does not have. */
   public static final Set<String> OF_THE_COMMAND = Set.of("aliases", "usages");

   private final Map<String, Type> types;
   private final List<String> messageOrder;

   private CommandTypeRegistry(Map<String, Type> types, List<String> messageOrder) {
      this.types = Collections.unmodifiableMap(new LinkedHashMap<>(types));
      this.messageOrder = List.copyOf(messageOrder);
   }

   public static Builder builder() {
      return new Builder();
   }

   public static Builder builtInBuilder() {
      return new Builder().addBuiltIns();
   }

   public static CommandTypeRegistry builtIn() {
      return builtInBuilder().build();
   }

   public static final class Builder {
      private final List<Type> collected = new ArrayList<>();
      private List<String> messageOrder;

      private Builder() {
      }

      public Builder add(Type type) {
         if (type == null) {
            throw new IllegalArgumentException("a command type is required");
         }

         this.collected.add(type);
         return this;
      }

      /** The leading order of ids in the "valid types" parse error; any registered id it omits follows in registration order. */
      public Builder messageOrder(List<String> ids) {
         this.messageOrder = ids.stream().map(CommandTypeRegistry::normalise).toList();
         return this;
      }

      public Builder addBuiltIns() {
         CommandFactory.registerBuiltIns(this);
         // Form order is registration order; the historical error text lists the types in enum order.
         return this.messageOrder(List.of("message_self", "message_other_player", "broadcast", "console_command", "sequence"));
      }

      public CommandTypeRegistry build() {
         Map<String, Type> map = new LinkedHashMap<>();
         for (Type type : this.collected) {
            if (map.putIfAbsent(type.id(), type) != null) {
               throw new IllegalStateException("duplicate command type id '" + type.id() + "'");
            }
         }

         List<String> order = new ArrayList<>();
         if (this.messageOrder != null) {
            for (String id : this.messageOrder) {
               if (!map.containsKey(id) || order.contains(id)) {
                  throw new IllegalStateException("the message order names an unregistered or repeated command type '" + id + "'");
               }

               order.add(id);
            }
         }

         // Types the explicit order does not list (a later registration) follow in registration order.
         for (String id : map.keySet()) {
            if (!order.contains(id)) {
               order.add(id);
            }
         }

         return new CommandTypeRegistry(map, order);
      }
   }

   public Type find(String id) {
      return id == null ? null : this.types.get(normalise(id));
   }

   public boolean isKnown(String id) {
      return this.find(id) != null;
   }

   /** The ids in form order. */
   public List<String> ids() {
      return List.copyOf(this.types.keySet());
   }

   /** The ids in the order of the "valid types" parse error. */
   public List<String> validTypes() {
      return List.copyOf(this.messageOrder);
   }

   /** The ids in the order of the "valid types" parse error, comma separated. */
   public String validTypesText() {
      return String.join(", ", this.messageOrder);
   }

   public List<FieldSpec> commonFields() {
      return COMMON;
   }

   /** The type-specific fields (empty for an unknown type). */
   /** Whether the type has the capability; an unknown or blank type has none. */
   public boolean has(String id, Capability capability) {
      Type type = this.find(id);
      return type != null && type.capabilities().contains(capability);
   }

   /** The ids of the types with the capability, in form order. */
   public List<String> withCapability(Capability capability) {
      return this.types.values().stream().filter(type -> type.capabilities().contains(capability)).map(Type::id).toList();
   }

   public List<FieldSpec> fieldsOf(String id) {
      Type type = this.find(id);
      return type == null ? List.of() : type.fields();
   }

   /** Every type-specific key of any type. */
   public Set<String> allTypeSpecificKeys() {
      Set<String> keys = new LinkedHashSet<>();
      for (Type type : this.types.values()) {
         for (FieldSpec field : type.fields()) {
            keys.add(field.key());
         }
      }

      return keys;
   }

   public static String normalise(String id) {
      return id == null ? "" : id.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
   }
}
