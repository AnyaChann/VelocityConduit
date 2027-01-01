package com.bachcter.velocityconduit.editor.schema;

import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The schema of a command definition, mirroring the vocabulary of {@code CommandFactory}/{@code BaseCommand}
 * (M8a design §3: forms are derived from the parsers' own field sets). Only the fields relevant to a chosen command
 * type are offered; the parser stays the only authority on whether a value is actually valid.
 *
 * <p>Common fields are read for every type by {@code BaseCommand.from}. Type-specific fields are read by exactly one
 * branch of {@code CommandFactory.create}. A key that appears in neither set is "foreign" and is never touched by the
 * editor.
 */
public final class CommandSchema {
   /** The discriminator field. */
   public static final String TYPE = "type";

   private CommandSchema() {
   }

   /** The fields specific to a type (without the common fields or {@code type} itself). */
   public static List<FieldSpec> typeSpecific(CommandTypeRegistry registry, String type) {
      return registry.fieldsOf(normalise(type));
   }

   /**
    * M13F F3: the value kind of a command field, whatever the type. An unknown key is {@link FieldKind#RAW}: it is
    * preserved and never rewritten from text.
    */
   public static FieldKind kindOf(CommandTypeRegistry registry, String key) {
      for (FieldSpec field : registry.commonFields()) {
         if (field.key().equals(key)) {
            return field.kind();
         }
      }

      for (String type : registry.ids()) {
         for (FieldSpec field : typeSpecific(registry, type)) {
            if (field.key().equals(key)) {
               return field.kind();
            }
         }
      }

      return key != null && (key.equals(TYPE) || key.equals(CommandTypeRegistry.ARGUMENTS.key())) ? FieldKind.STRING : FieldKind.RAW;
   }

   /** The full form for a type: {@code type}, the common fields, then the type-specific fields. */
   public static NodeSpec form(CommandTypeRegistry registry, String type) {
      List<FieldSpec> fields = new ArrayList<>();
      fields.add(FieldSpec.required(TYPE, "one of: " + String.join(", ", registry.ids())));
      fields.addAll(registry.commonFields());
      fields.addAll(typeSpecific(registry, type));
      return new NodeSpec(normalise(type), fields);
   }

   /** M43c: the same for one of the {@code usages} of a command: what can be typed stands in {@code arguments}, and some fields are the command's alone. */
   public static NodeSpec form(CommandTypeRegistry registry, String type, boolean usage) {
      if (!usage) {
         return form(registry, type);
      }

      List<FieldSpec> fields = new ArrayList<>();
      for (FieldSpec field : form(registry, type).fields()) {
         if (field.key().equals("command")) {
            fields.add(CommandTypeRegistry.ARGUMENTS);
         } else if (!CommandTypeRegistry.OF_THE_COMMAND.contains(field.key())) {
            fields.add(field);
         }
      }

      return new NodeSpec(normalise(type), fields);
   }

   /** A field as the files spell it, however it was typed: {@code to_run} is {@code to-run}. An unknown one stays as it is. */
   public static String key(CommandTypeRegistry registry, String typed) {
      String key = normalise(typed);
      Set<String> known = allKnownKeys(registry);
      return known.contains(key) ? key : known.stream().filter(one -> normalise(one).equals(key)).findFirst().orElse(key);
   }

   public static Set<String> allKnownKeys(CommandTypeRegistry registry, boolean usage) {
      Set<String> keys = allKnownKeys(registry);
      if (usage) {
         keys.remove("command");
         keys.removeAll(CommandTypeRegistry.OF_THE_COMMAND);
         keys.add(CommandTypeRegistry.ARGUMENTS.key());
      }

      return keys;
   }

   public static boolean isAllowed(CommandTypeRegistry registry, String type, String key, boolean usage) {
      return key != null && (key.equals(TYPE) || form(registry, normalise(type), usage).keys().contains(key));
   }

   /** Every key the editor knows for a command, in any type. Everything else is foreign and preserved. */
   public static Set<String> allKnownKeys(CommandTypeRegistry registry) {
      Set<String> keys = new LinkedHashSet<>();
      keys.add(TYPE);
      for (FieldSpec field : registry.commonFields()) {
         keys.add(field.key());
      }

      keys.addAll(registry.allTypeSpecificKeys());
      return keys;
   }

   /** The common field keys (everything a command reads whatever its type, without {@code type}). */
   public static Set<String> commonKeys(CommandTypeRegistry registry) {
      Set<String> keys = new LinkedHashSet<>();
      for (FieldSpec field : registry.commonFields()) {
         keys.add(field.key());
      }

      return keys;
   }

   /** Type-specific keys that are valid for {@code type}. */
   public static Set<String> typeSpecificKeys(CommandTypeRegistry registry, String type) {
      Set<String> keys = new LinkedHashSet<>();
      for (FieldSpec field : typeSpecific(registry, type)) {
         keys.add(field.key());
      }

      return keys;
   }

   /** Whether a key is valid for the given type (a common field, {@code type}, or a type-specific field of it). */
   public static boolean isAllowed(CommandTypeRegistry registry, String type, String key) {
      if (key == null) {
         return false;
      }

      if (key.equals(TYPE)) {
         return true;
      }

      String normalised = normalise(type);
      if (form(registry, normalised).keys().contains(key)) {
         return true;
      }

      return false;
   }

   public static boolean isKnownType(CommandTypeRegistry registry, String type) {
      return registry.isKnown(type);
   }

   /** Normalises a type value the same way the parser does (case-insensitive, '-'/' ' for '_'). */
   public static String normalise(String type) {
      return type == null ? "" : type.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
   }
}
