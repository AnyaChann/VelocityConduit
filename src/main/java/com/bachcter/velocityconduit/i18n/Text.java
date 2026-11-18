package com.bachcter.velocityconduit.i18n;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A message produced by the plugin's core (a validation or parse problem, an editor refusal, a web API error) as a
 * stable key plus named parameters, so each interface can show it in its reader's language.
 *
 * <p>{@link #english()} renders it exactly as before the message had a key, which keeps logs, regression checks and
 * any reader without a translation unchanged. A parameter is fixed when the text is created: a plain value becomes
 * its {@code String.valueOf} (as string concatenation did), and a nested {@code Text} is rendered in the reader's
 * language together with its parent.
 */
public final class Text {
   private final String key;
   private final Map<String, Object> params;

   private Text(String key, Map<String, Object> params) {
      this.key = key;
      this.params = Collections.unmodifiableMap(params);
   }

   /** {@code Text.of("diag.web.unknownOp", "op", op)}: parameters as name, value, name, value... */
   public static Text of(String key, Object... params) {
      Map<String, Object> map = new LinkedHashMap<>();
      if (params != null) {
         for (int i = 0; i + 1 < params.length; i += 2) {
            Object value = params[i + 1];
            map.put(String.valueOf(params[i]), value instanceof Text ? value : String.valueOf(value));
         }
      }

      return new Text(key, map);
   }

   /** Text that has no key (for example an exception message from a library); shown as it is in every language. */
   public static Text raw(String message) {
      return of(RAW, "text", message == null ? "" : message);
   }

   /** The text an exception carries: its own {@link Text} when it has one, its plain message otherwise. */
   public static Text of(Throwable error) {
      if (error instanceof Localized localized && localized.text() != null) {
         return localized.text();
      }

      return raw(error == null ? "" : error.getMessage());
   }

   static final String RAW = "raw";
   static final String JOIN = "join";

   /** Parts (plain values or texts) joined by {@code separator}, each part rendered in the reader's language. */
   public static Text join(String separator, List<?> parts) {
      Map<String, Object> map = new LinkedHashMap<>();
      map.put("separator", separator);
      for (int i = 0; i < parts.size(); i++) {
         Object value = parts.get(i);
         map.put(String.valueOf(i), value instanceof Text ? value : String.valueOf(value));
      }

      return new Text(JOIN, map);
   }

   public String key() {
      return this.key;
   }

   public Map<String, Object> params() {
      return this.params;
   }

   public boolean isRaw() {
      return RAW.equals(this.key);
   }

   /** The English text: what the message said before it had a key. */
   public String english() {
      return this.render(LanguageCatalog.DEFAULT_LANGUAGE);
   }

   public String render(String language) {
      if (this.isRaw()) {
         return String.valueOf(this.params.get("text"));
      }

      if (JOIN.equals(this.key)) {
         StringBuilder out = new StringBuilder();
         this.params.forEach((name, value) -> {
            if (!name.equals("separator")) {
               if (!name.equals("0")) {
                  out.append(this.params.get("separator"));
               }

               out.append(value instanceof Text nested ? nested.render(language) : value);
            }
         });
         return out.toString();
      }

      List<Object> flat = new ArrayList<>();
      this.params.forEach((name, value) -> {
         flat.add(name);
         flat.add(value instanceof Text nested ? nested.render(language) : value);
      });
      return Messages.format(language, this.key, flat.toArray());
   }

   /** The key and parameters as plain data for the web API; a nested text is itself {@code {key, params}}. */
   public Map<String, Object> toJson() {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("key", this.key);
      Map<String, Object> values = new LinkedHashMap<>();
      this.params.forEach((name, value) -> values.put(name, value instanceof Text nested ? nested.toJson() : value));
      out.put("params", values);
      return out;
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof Text text && this.key.equals(text.key) && this.params.equals(text.params);
   }

   @Override
   public int hashCode() {
      return 31 * this.key.hashCode() + this.params.hashCode();
   }

   @Override
   public String toString() {
      return this.english();
   }

   /** An exception (or other carrier) that holds a {@link Text}; {@code getMessage()} stays the English text. */
   public interface Localized {
      Text text();
   }

   /** An IllegalArgumentException with a translatable message, for the parsers' user-facing refusals. */
   public static final class Refusal extends IllegalArgumentException implements Localized {
      private final transient Text text;

      public Refusal(Text text) {
         super(text.english());
         this.text = text;
      }

      @Override
      public Text text() {
         return this.text;
      }
   }

   /** An IllegalStateException with a translatable message, for runtime failures a reader may see. */
   public static final class LocalizedState extends IllegalStateException implements Localized {
      private final transient Text text;

      public LocalizedState(Text text) {
         super(text.english());
         this.text = text;
      }

      public LocalizedState(Text text, Throwable cause) {
         super(text.english(), cause);
         this.text = text;
      }

      @Override
      public Text text() {
         return this.text;
      }
   }

   /** An IOException with a translatable message, for file problems a reader may see. */
   public static final class LocalizedIO extends java.io.IOException implements Localized {
      private final transient Text text;

      public LocalizedIO(Text text) {
         super(text.english());
         this.text = text;
      }

      @Override
      public Text text() {
         return this.text;
      }
   }
}
