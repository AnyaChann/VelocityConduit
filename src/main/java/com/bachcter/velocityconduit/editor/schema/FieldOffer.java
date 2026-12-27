package com.bachcter.velocityconduit.editor.schema;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * M40e: what an editor offers to put into a field, so that nobody has to know the values by heart: names the proxy knows
 * at that moment, or a fixed set of choices. The parser stays the authority: an offer never limits what a file may hold.
 *
 * @param live    which of the proxy's own lists is offered ({@code servers}); empty for none
 * @param options the choices, value to words, the one that applies when the field is absent first; empty for none
 * @param several the key of a list field: this one only means something once that list holds more than one; empty for always
 */
public record FieldOffer(String live, Map<String, String> options, String several) {
   public static final FieldOffer NONE = new FieldOffer("", Map.of(), "");
   public static final FieldOffer SERVERS = new FieldOffer("servers", Map.of(), "");
   /** Which of several servers comes first. */
   public static final FieldOffer PICK = new FieldOffer("", ordered(
      "first", "The first of them that answers", "fewest", "The one with the fewest players", "random", "Any of them, at random"), "server");

   /** A choice between a few values: each value and the words for it, the usual one first. */
   public static FieldOffer of(String... pairs) {
      return new FieldOffer("", ordered(pairs), "");
   }

   private static Map<String, String> ordered(String... pairs) {
      Map<String, String> out = new LinkedHashMap<>();
      for (int at = 0; at < pairs.length; at += 2) {
         out.put(pairs[at], pairs[at + 1]);
      }
      return java.util.Collections.unmodifiableMap(out);
   }

   /** Adds what is offered to a field's description for the page and for the reference. */
   public void describe(Map<String, Object> field) {
      if (!this.live.isEmpty()) {
         field.put("suggest", this.live);
      }
      if (!this.options.isEmpty()) {
         field.put("options", this.options.entrySet().stream().map(option -> ordered("value", option.getKey(), "label", option.getValue())).toList());
      }
      if (!this.several.isEmpty()) {
         field.put("several", this.several);
      }
   }
}
