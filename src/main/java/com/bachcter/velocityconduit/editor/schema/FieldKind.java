package com.bachcter.velocityconduit.editor.schema;

/**
 * M13F F3: the semantic kind of a field's value, independent of how an adapter draws it. A kind says what the stored
 * YAML node means and how the editor may round-trip it; it never names a control, DOM id or Chat component.
 *
 * <p>The existing parser stays the only authority on whether a value is valid. A kind only decides how text is
 * decoded for display and encoded back, so a no-op edit never changes a field's meaning or storage shape.
 */
public enum FieldKind {
   /** A YAML scalar accepted as text. Written exactly as submitted, never trimmed or coerced. */
   STRING,

   /** Text that may be stored as one scalar or as a List of lines; the stored shape is preserved on edit. */
   MULTILINE_TEXT,

   /** A boolean. Submitted text is converted with the parser's own rules; unrecognised text is left to the parser. */
   BOOLEAN,

   /** A scalar or a List of strings (for example {@code aliases}); the stored shape is preserved on edit. */
   STRING_LIST,

   /**
    * A YAML number (whole or decimal). Text that reads as a number is stored as a number, a whole number over a stored
    * decimal stays decimal, and text that is not a number is left for the parser to reject.
    */
   NUMBER,

   /** A YAML sequence such as a sequence command's {@code actions}. Never edited as text. */
   ORDERED_LIST,

   /** A mapping whose entries are ordered steps such as {@code console_command.to-run}. Never edited as text. */
   KEYED_STEP_MAP,

   /** A node the editor cannot model safely. Preserved read-only. */
   RAW;

   /** Whether a plain text control can faithfully show and edit this kind. */
   public boolean textEditable() {
      return this == STRING || this == MULTILINE_TEXT || this == BOOLEAN || this == STRING_LIST || this == NUMBER;
   }
}
