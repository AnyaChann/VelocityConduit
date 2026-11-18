package com.bachcter.velocityconduit.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A tiny dependency-free JSON writer for the web API (M10a design §6: "JSON via a minimal hand-rolled writer"). The
 * web layer only ever serialises scalars, lists and maps, so a recursive writer is enough; there is no reflection and
 * no external library.
 *
 * <p>Values are {@code null}, {@code String}, {@code Boolean}, {@code Number}, {@code Map} or {@code Iterable}. A map
 * key is stringified; any other object is written as its {@code toString()} in a JSON string, so an accidental rich
 * value can never produce malformed JSON.
 *
 * <p>M10c adds {@link #read(String)}, a small recursive-descent reader, so the draft-mutation routes can accept a
 * structured body (an action's field map, a list of values). It only accepts the JSON subset those routes send; a
 * malformed body throws {@link IllegalArgumentException} and the caller answers 400.
 */
public final class Json {
   private Json() {
   }

   public static String write(Object value) {
      StringBuilder out = new StringBuilder(256);
      writeValue(out, value);
      return out.toString();
   }

   private static void writeValue(StringBuilder out, Object value) {
      if (value == null) {
         out.append("null");
      } else if (value instanceof String text) {
         writeString(out, text);
      } else if (value instanceof Boolean || value instanceof Number) {
         out.append(value);
      } else if (value instanceof Map<?, ?> map) {
         writeObject(out, map);
      } else if (value instanceof Iterable<?> list) {
         writeArray(out, list);
      } else {
         writeString(out, String.valueOf(value));
      }
   }

   private static void writeObject(StringBuilder out, Map<?, ?> map) {
      out.append('{');
      boolean first = true;
      for (Map.Entry<?, ?> entry : map.entrySet()) {
         if (!first) {
            out.append(',');
         }

         first = false;
         writeString(out, String.valueOf(entry.getKey()));
         out.append(':');
         writeValue(out, entry.getValue());
      }

      out.append('}');
   }

   private static void writeArray(StringBuilder out, Iterable<?> values) {
      out.append('[');
      boolean first = true;
      for (Object value : values) {
         if (!first) {
            out.append(',');
         }

         first = false;
         writeValue(out, value);
      }

      out.append(']');
   }

   private static void writeString(StringBuilder out, String text) {
      out.append('"');
      for (int index = 0; index < text.length(); index++) {
         char c = text.charAt(index);
         switch (c) {
            case '"' -> out.append("\\\"");
            case '\\' -> out.append("\\\\");
            case '\n' -> out.append("\\n");
            case '\r' -> out.append("\\r");
            case '\t' -> out.append("\\t");
            case '\b' -> out.append("\\b");
            case '\f' -> out.append("\\f");
            default -> {
               if (c < 0x20) {
                  out.append(String.format("\\u%04x", (int)c));
               } else {
                  out.append(c);
               }
            }
         }
      }

      out.append('"');
   }

   // ---- reader (M10c) ------------------------------------------------------------------------------

   /** Parses a JSON object/array/scalar body; a malformed body throws {@link IllegalArgumentException}. */
   public static Object read(String json) {
      Reader reader = new Reader(json);
      Object value = reader.value();
      reader.skipWhitespace();
      if (!reader.atEnd()) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.unexpectedTrailingContentJsonBody"));
      }

      return value;
   }

   private static final class Reader {
      private final String text;
      private int index;

      private Reader(String text) {
         this.text = text == null ? "" : text;
      }

      private boolean atEnd() {
         return this.index >= this.text.length();
      }

      private void skipWhitespace() {
         while (!this.atEnd() && Character.isWhitespace(this.text.charAt(this.index))) {
            this.index++;
         }
      }

      private Object value() {
         this.skipWhitespace();
         if (this.atEnd()) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.emptyJsonBody"));
         }

         return switch (this.text.charAt(this.index)) {
            case '{' -> this.object();
            case '[' -> this.array();
            case '"' -> this.string();
            case 't', 'f' -> this.bool();
            case 'n' -> this.nullValue();
            default -> this.number();
         };
      }

      private Map<String, Object> object() {
         Map<String, Object> out = new LinkedHashMap<>();
         this.index++; // '{'
         this.skipWhitespace();
         if (this.peek() == '}') {
            this.index++;
            return out;
         }

         while (true) {
            this.skipWhitespace();
            String key = this.string();
            this.skipWhitespace();
            this.expect(':');
            out.put(key, this.value());
            this.skipWhitespace();
            char next = this.peek();
            this.index++;
            if (next == '}') {
               return out;
            }

            if (next != ',') {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.expectedJsonObject"));
            }
         }
      }

      private List<Object> array() {
         List<Object> out = new ArrayList<>();
         this.index++; // '['
         this.skipWhitespace();
         if (this.peek() == ']') {
            this.index++;
            return out;
         }

         while (true) {
            out.add(this.value());
            this.skipWhitespace();
            char next = this.peek();
            this.index++;
            if (next == ']') {
               return out;
            }

            if (next != ',') {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.expectedJsonArray"));
            }
         }
      }

      private String string() {
         this.skipWhitespace();
         this.expect('"');
         StringBuilder out = new StringBuilder();
         while (!this.atEnd()) {
            char c = this.text.charAt(this.index++);
            if (c == '"') {
               return out.toString();
            }

            if (c != '\\') {
               out.append(c);
               continue;
            }

            if (this.atEnd()) {
               break;
            }

            char escape = this.text.charAt(this.index++);
            switch (escape) {
               case '"' -> out.append('"');
               case '\\' -> out.append('\\');
               case '/' -> out.append('/');
               case 'b' -> out.append('\b');
               case 'f' -> out.append('\f');
               case 'n' -> out.append('\n');
               case 'r' -> out.append('\r');
               case 't' -> out.append('\t');
               case 'u' -> {
                  if (this.index + 4 > this.text.length()) {
                     throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.truncatedUEscapeJsonString"));
                  }

                  out.append((char)Integer.parseInt(this.text.substring(this.index, this.index + 4), 16));
                  this.index += 4;
               }
               default -> throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.invalidEscapeJsonString"));
            }
         }

         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.unterminatedJsonString"));
      }

      private Object number() {
         int start = this.index;
         while (!this.atEnd() && "+-.eE0123456789".indexOf(this.text.charAt(this.index)) >= 0) {
            this.index++;
         }

         String raw = this.text.substring(start, this.index);
         if (raw.isEmpty()) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.invalidJsonValue"));
         }

         try {
            if (raw.indexOf('.') < 0 && raw.indexOf('e') < 0 && raw.indexOf('E') < 0) {
               return Long.parseLong(raw);
            }

            return Double.parseDouble(raw);
         } catch (NumberFormatException e) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.invalidJsonNumber", "raw", raw));
         }
      }

      private Boolean bool() {
         if (this.text.startsWith("true", this.index)) {
            this.index += 4;
            return Boolean.TRUE;
         }

         if (this.text.startsWith("false", this.index)) {
            this.index += 5;
            return Boolean.FALSE;
         }

         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.invalidJsonLiteral"));
      }

      private Object nullValue() {
         if (this.text.startsWith("null", this.index)) {
            this.index += 4;
            return null;
         }

         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.invalidJsonLiteral"));
      }

      private char peek() {
         if (this.atEnd()) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.unexpectedEndJsonBody"));
         }

         return this.text.charAt(this.index);
      }

      private void expect(char expected) {
         if (this.atEnd() || this.text.charAt(this.index) != expected) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.json.expectedJsonBody", "expected", expected));
         }

         this.index++;
      }
   }
}
