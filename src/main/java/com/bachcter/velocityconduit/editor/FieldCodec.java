package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.util.CommandValidator;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * M13F F3: the loss-aware bridge between a stored YAML node and the text a form control shows and submits.
 *
 * <p>Display text is never written to YAML as-is. {@link #display} turns a stored node into text for a control, and
 * {@link #encode} turns what the control submitted back into the node to store, <em>given the node currently stored</em>.
 * That second input is what keeps a round trip honest:
 * <ul>
 *   <li>text equal to the field's current display is a no-op and the original node is not touched, so a List stays a
 *       List, a scalar stays a scalar and the field's comments and key order survive;</li>
 *   <li>a List-or-scalar field keeps its stored shape unless the submitted content genuinely needs the other one;</li>
 *   <li>a boolean is converted with the parser's own rules, and text that is not a boolean is passed on for the parser
 *       to reject instead of being coerced here;</li>
 *   <li>a structured node (an action sequence, a step map, anything unknown) is never rewritten from text.</li>
 * </ul>
 * The parser remains the only authority on whether a value is valid; nothing here validates.
 */
public final class FieldCodec {
   private FieldCodec() {
   }

   /** The text a plain control shows for {@code stored}; structured nodes have no text form and show as empty. */
   public static String display(FieldKind kind, Object stored) {
      if (stored == null || stored instanceof Section || stored instanceof Map<?, ?>) {
         return "";
      }

      if (stored instanceof List<?> list) {
         String separator = kind == FieldKind.MULTILINE_TEXT ? "\n" : ", ";
         List<String> parts = new ArrayList<>();
         for (Object item : list) {
            parts.add(String.valueOf(item));
         }

         return String.join(separator, parts);
      }

      return String.valueOf(stored);
   }

   /**
    * The node to store for a submission, or empty when nothing should change.
    *
    * @param kind      what the field means
    * @param stored    the node currently stored for the field, or {@code null} when absent
    * @param submitted what the adapter submitted: text from a control, or an already typed value
    * @return the value to write, or empty for a no-op
    * @throws EditorBrowser.EditorOperationException when text is submitted for a structured field
    */
   public static Optional<Object> encode(String field, FieldKind kind, Object stored, Object submitted) {
      if (submitted == null) {
         return Optional.empty();
      }

      if (!kind.textEditable()) {
         return structured(field, kind, stored, submitted);
      }

      if (submitted instanceof String text) {
         return fromText(kind, stored, text);
      }

      return typed(kind, stored, submitted);
   }

   /**
    * M13F F3: the node to store for a typed list of strings, for a field the parser accepts as a scalar or a List
    * (trigger {@code from}, {@code to}, {@code at}, {@code days}, {@code then}), or empty when nothing should change.
    *
    * <p>Equal content is a no-op, so a scalar {@code then: other} is not rewritten as {@code [other]}. One item over a
    * stored scalar stays a scalar; several items, or a stored List, or an absent field become a List.
    *
    * @param canon how two spellings of one item are treated as equal (for example lower-casing days)
    */
   public static Optional<Object> encodeStringList(Object stored, List<String> items, java.util.function.UnaryOperator<String> canon) {
      if (stored != null && !(stored instanceof Section) && !(stored instanceof Map<?, ?>)) {
         List<String> current = new ArrayList<>();
         if (stored instanceof List<?> list) {
            for (Object item : list) {
               current.add(canon.apply(String.valueOf(item)));
            }
         } else {
            current.add(canon.apply(String.valueOf(stored)));
         }

         List<String> wanted = new ArrayList<>();
         for (String item : items) {
            wanted.add(canon.apply(item));
         }

         if (current.equals(wanted)) {
            return Optional.empty();
         }

         if (items.size() == 1 && !(stored instanceof List<?>)) {
            return Optional.of(items.get(0));
         }
      }

      return Optional.of(new ArrayList<>(items));
   }

   /**
    * Whether a change found by {@link #encode} empties an optional field, so the field is taken out instead of being
    * stored as {@code ""}: the parser reads a blank optional text as absent and refuses a blank number, switch or
    * duration. A required field keeps its empty value, and the parser reports it.
    */
   static boolean empties(FieldSpec spec, Object submitted) {
      return (spec == null || !spec.required()) && submitted instanceof String text && text.isBlank();
   }

   private static Optional<Object> structured(String field, FieldKind kind, Object stored, Object submitted) {
      if (submitted instanceof String text) {
         if (text.isBlank() || text.equals(display(kind, stored))) {
            return Optional.empty();
         }

         throw new EditorBrowser.EditorOperationException(
            "'" + field + "' is a structured value and cannot be written from text; use its dedicated editor"
         );
      }

      return Optional.of(submitted);
   }

   private static Optional<Object> fromText(FieldKind kind, Object stored, String raw) {
      String text = kind == FieldKind.MULTILINE_TEXT ? raw.replace("\r\n", "\n").replace('\r', '\n') : raw;
      if (text.equals(display(kind, stored))) {
         return Optional.empty();
      }

      return switch (kind) {
         case BOOLEAN -> {
            Boolean flag = CommandValidator.toBoolean(text);
            yield Optional.of(flag == null ? text : flag);
         }
         case STRING_LIST -> Optional.of(listFromText(stored, text));
         case NUMBER -> Optional.of(numberFromText(stored, text));
         case MULTILINE_TEXT -> stored instanceof List<?>
            ? Optional.of(new ArrayList<>(List.of(text.split("\n", -1))))
            : Optional.of(text);
         default -> Optional.of(text);
      };
   }

   /**
    * Text that reads as a number is stored as a number so an unchanged-looking edit never turns a number into a
    * string. A whole number typed over a stored decimal stays a decimal. Anything else is passed on as text for the
    * parser to reject.
    */
   private static Object numberFromText(Object stored, String text) {
      String trimmed = text.trim();
      boolean decimalStored = stored instanceof Double || stored instanceof Float;
      if (trimmed.matches("-?\\d{1,9}")) {
         int whole = Integer.parseInt(trimmed);
         return decimalStored ? (Object)Double.valueOf(whole) : (Object)Integer.valueOf(whole);
      }

      if (trimmed.matches("-?\\d{1,15}\\.\\d{1,15}")) {
         return Double.valueOf(trimmed);
      }

      return text;
   }

   /**
    * Comma separated text becomes a List. A field stored as one scalar stays a scalar while the text names a single
    * item, so editing the only alias does not silently turn the scalar into a List.
    */
   private static Object listFromText(Object stored, String text) {
      List<String> items = new ArrayList<>();
      for (String part : text.split(",")) {
         String item = part.trim();
         if (!item.isEmpty()) {
            items.add(item);
         }
      }

      if (items.size() == 1 && stored != null && !(stored instanceof List<?>)) {
         return items.get(0);
      }

      return items;
   }

   private static Optional<Object> typed(FieldKind kind, Object stored, Object submitted) {
      if (kind == FieldKind.BOOLEAN) {
         Boolean flag = CommandValidator.toBoolean(submitted);
         Object value = flag == null ? submitted : flag;
         return value.equals(stored) ? Optional.empty() : Optional.of(value);
      }

      if (submitted instanceof List<?> list && (kind == FieldKind.STRING_LIST || kind == FieldKind.MULTILINE_TEXT)) {
         List<String> items = new ArrayList<>();
         for (Object item : list) {
            items.add(String.valueOf(item));
         }

         return items.equals(stored) ? Optional.empty() : Optional.of(items);
      }

      return submitted.equals(stored) ? Optional.empty() : Optional.of(submitted);
   }
}
