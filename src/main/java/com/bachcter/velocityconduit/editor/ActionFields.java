package com.bachcter.velocityconduit.editor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The chat input grammar for action fields (M8 hardening, issue #7 item 3). It turns one command remainder into the
 * field map {@link ActionLists} expects, without guessing at YAML: a value is a plain {@code String} or, when written
 * as a list, a {@code List<Object>}. It is deliberately free of any Velocity or Adventure type so it can be tested on
 * its own, and it is the only thing that reads action field text.
 *
 * <p>Grammar (whitespace-separated {@code key=value} fields):
 * <ul>
 *   <li>Every field is {@code key=value}; a key is non-empty and contains no {@code =} or whitespace, and the same key
 *       may appear only once (a duplicate is an error rather than a silent overwrite).</li>
 *   <li>An <b>unquoted</b> value runs to the next unescaped whitespace. {@code \} escapes the next character, so
 *       {@code message=Welcome\ to\ our\ server}, {@code command=a\=b} and {@code text=line\nbreak} are all valid;
 *       {@code \} must be written {@code \\} to be literal.</li>
 *   <li>A <b>quoted</b> value is wrapped in matching {@code "} or {@code '} and may contain spaces, {@code =} and
 *       escaped characters ({@code \"}, {@code \\}); the quotes are not part of the value.</li>
 *   <li>An <b>empty</b> value is written {@code key=} and yields the empty string; {@code key=""} does the same.</li>
 *   <li>A <b>list</b> value is written {@code key=[a, "b c", d]}: elements are separated by commas; an unquoted
 *       element runs to the next {@code ,} or {@code ]} (spaces allowed) and is trimmed, a quoted element follows the
 *       quoted rules, and {@code key=[]} yields an empty list. A lone {@code [} that is not at the start of a value is
 *       ordinary text.</li>
 * </ul>
 *
 * <p>Any malformed input (a bare token without {@code =}, an unterminated quote or escape, an unterminated list, a
 * stray {@code ]}, a duplicate key) throws {@link EditorBrowser.EditorOperationException} naming the problem. The
 * callers parse before they touch a draft or a pending confirmation, so malformed input never mutates either.
 */
public final class ActionFields {
   private ActionFields() {
   }

   /** One parsed {@code action edit} remainder: an optional leading type, then the fields. */
   public record Parsed(String type, Map<String, Object> fields) {
   }

   /** Parses only the {@code key=value} fields of an {@code action add}. */
   public static Map<String, Object> parse(String text) {
      return parseFields(text);
   }

   /**
    * Parses an {@code action edit} remainder: an optional leading bare token (the new type) followed by any number
    * of {@code key=value} fields. A first token that contains {@code =} is treated as a field, leaving the type
    * unchanged. An empty remainder keeps the type and changes no field.
    */
   public static Parsed parseEdit(String text) {
      Input in = new Input(text == null ? "" : text);
      in.skipWhitespace();
      String type = null;
      int start = in.pos;
      while (!in.done() && !Character.isWhitespace(in.peek()) && in.peek() != '=') {
         in.pos++;
      }

      if (!in.done() && in.peek() == '=') {
         in.pos = start;
      } else {
         type = in.text.substring(start, in.pos);
         if (type.isEmpty()) {
            type = null;
         }
      }

      in.skipWhitespace();
      return new Parsed(type, parseFields(in.text.substring(in.pos)));
   }

   private static Map<String, Object> parseFields(String text) {
      Map<String, Object> fields = new LinkedHashMap<>();
      Input in = new Input(text == null ? "" : text);
      in.skipWhitespace();
      while (!in.done()) {
         int start = in.pos;
         while (!in.done() && !Character.isWhitespace(in.peek()) && in.peek() != '=') {
            in.pos++;
         }

         String key = in.text.substring(start, in.pos);
         if (key.isEmpty()) {
            throw problem(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.expectedKeyValueGot", "remaining", in.remaining().trim()));
         }

         if (in.done() || in.peek() != '=') {
            throw problem(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.expectedAfter", "key", key));
         }

         in.next();
         Object value = readValue(in);
         if (fields.containsKey(key)) {
            throw problem(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.fieldGivenMoreThanOnce", "key", key));
         }

         fields.put(key, value);
         in.skipWhitespace();
      }

      return fields;
   }

   private static Object readValue(Input in) {
      if (in.done()) {
         return "";
      }

      char c = in.peek();
      if (c == '"' || c == '\'') {
         return readQuoted(in, c);
      }

      if (c == '[') {
         return readList(in);
      }

      return readUnquoted(in);
   }

   private static String readQuoted(Input in, char quote) {
      in.next();
      StringBuilder value = new StringBuilder();
      while (true) {
         if (in.done()) {
            throw problem(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.unterminatedQuotedValueExpectedClosing", "quote", quote));
         }

         char c = in.next();
         if (c == '\\') {
            value.append(in.nextEscaped());
         } else if (c == quote) {
            return value.toString();
         } else {
            value.append(c);
         }
      }
   }

   private static String readUnquoted(Input in) {
      StringBuilder value = new StringBuilder();
      while (!in.done() && !Character.isWhitespace(in.peek())) {
         char c = in.next();
         if (c == '\\') {
            value.append(in.nextEscaped());
         } else {
            value.append(c);
         }
      }

      return value.toString();
   }

   private static List<Object> readList(Input in) {
      in.next();
      List<Object> items = new ArrayList<>();
      in.skipWhitespace();
      if (in.at(']')) {
         in.next();
         return items;
      }

      while (true) {
         items.add(readListElement(in));
         in.skipWhitespace();
         if (in.done()) {
            throw problem(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.unterminatedListValueExpectedClosing"));
         }

         char c = in.next();
         if (c == ',') {
            continue;
         }

         if (c == ']') {
            return items;
         }

         throw problem(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.expectedInsideListValueGot", "character", c));
      }
   }

   private static Object readListElement(Input in) {
      in.skipWhitespace();
      if (in.done()) {
         throw problem(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.unterminatedListValueExpectedClosing"));
      }

      char c = in.peek();
      if (c == '"' || c == '\'') {
         return readQuoted(in, c);
      }

      StringBuilder value = new StringBuilder();
      while (!in.done() && in.peek() != ',' && in.peek() != ']') {
         char next = in.next();
         if (next == '\\') {
            value.append(in.nextEscaped());
         } else {
            value.append(next);
         }
      }

      return value.toString().trim();
   }

   private static EditorBrowser.EditorOperationException problem(com.bachcter.velocityconduit.i18n.Text message) {
      return new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.malformedFields", "message", message));
   }

   /** A tiny cursor over the input; any read past the end is a caller-checked error, never a silent truncation. */
   private static final class Input {
      private final String text;
      private int pos;

      Input(String text) {
         this.text = text;
      }

      boolean done() {
         return this.pos >= this.text.length();
      }

      char peek() {
         return this.text.charAt(this.pos);
      }

      boolean at(char c) {
         return !done() && peek() == c;
      }

      char next() {
         return this.text.charAt(this.pos++);
      }

      String nextEscaped() {
         if (done()) {
            throw problem(com.bachcter.velocityconduit.i18n.Text.of("diag.actionFields.unterminatedEscapeTrailingWritten"));
         }

         return String.valueOf(next());
      }

      void skipWhitespace() {
         while (!done() && Character.isWhitespace(peek())) {
            this.pos++;
         }
      }

      String remaining() {
         return this.text.substring(this.pos);
      }
   }
}
