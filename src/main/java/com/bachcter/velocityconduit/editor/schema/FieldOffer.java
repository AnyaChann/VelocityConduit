package com.bachcter.velocityconduit.editor.schema;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * M40e: what an editor offers to put into a field, so that nobody has to know the values by heart: names the proxy knows
 * at that moment, or a fixed set of choices. The parser stays the authority: an offer never limits what a file may hold.
 *
 * @param live    which of the proxy's own lists is offered ({@code servers}), or {@code recipients}; empty for none
 * @param options the choices, value to words, the one that applies when the field is absent first; empty for none
 * @param several the key of a list field: this one only means something once that list holds more than one; empty for always
 * @param placeholders M43: whether placeholders in it are filled when it runs, so the page offers them for a field that is
 *                no text players see, such as a command (one that is has them among its text tools)
 */
public record FieldOffer(String live, Map<String, String> options, String several, boolean placeholders) {
   public static final FieldOffer NONE = new FieldOffer("", Map.of(), "");
   public static final FieldOffer SERVERS = new FieldOffer("servers", Map.of(), "");
   /** Which of several servers comes first. */
   public static final FieldOffer PICK = new FieldOffer("", ordered(
      "first", "The first of them that answers", "fewest", "The one with the fewest players", "random", "Any of them, at random"), "server");

   /** M43d: who an action is for; besides these a server, a permission or a player is named. */
   public static final FieldOffer RECIPIENTS = new FieldOffer("recipients", ordered("player", "Only this player", "server", "Everybody on their server", "everyone", "Everybody"), "");
   /** M43d: for whom a list runs; it always runs for somebody else. */
   public static final FieldOffer PLAYERS = new FieldOffer("recipients", ordered("everyone", "Everybody", "server", "Everybody on their server"), "");

   /** M43d: what an action does with the value it names. */
   public static final FieldOffer SET_ADD_REMOVE = of("set", "Set", "add", "Add", "remove", "Remove");

   public FieldOffer(String live, Map<String, String> options, String several) {
      this(live, options, several, false);
   }

   /** The same offer for a field whose placeholders are filled when it runs. */
   public FieldOffer withPlaceholders() {
      return new FieldOffer(this.live, this.options, this.several, true);
   }

   /** M43b: what happens when a command or trigger starts again before it is over. */
   public static final FieldOffer WHILE_RUNNING = of(
      "together", "Both run", "skip", "The new one is left out", "restart", "It starts over", "queue", "The new one waits its turn");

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
      if (this.placeholders) {
         field.put("placeholders", true);
      }
   }
}
