package com.bachcter.velocityconduit.editor.schema;

/**
 * One field a form may show. The schema decides which inputs the editor offers for a command/action type and whether
 * a value is required. Web block editing enforces required action fields before changing the detached draft, while the
 * existing parser remains the authority for the final configuration's syntax and semantics.
 *
 * @param key      the YAML key
 * @param required whether the field must contain a non-blank value for this type
 * @param help     a short explanation shown with the input
 * @param kind     M13F F3: what the stored value means, which decides how text is decoded and encoded for it
 */
public record FieldSpec(String key, boolean required, String help, FieldKind kind) {
   public FieldSpec(String key, boolean required, String help) {
      this(key, required, help, FieldKind.STRING);
   }

   public static FieldSpec required(String key, String help) {
      return new FieldSpec(key, true, help, FieldKind.STRING);
   }

   public static FieldSpec optional(String key, String help) {
      return new FieldSpec(key, false, help, FieldKind.STRING);
   }

   /** The same field with a different value kind. */
   public FieldSpec of(FieldKind kind) {
      return new FieldSpec(this.key, this.required, this.help, kind);
   }
}
