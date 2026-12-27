package com.bachcter.velocityconduit.animation;

import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;

/** The texts of one run, with the values its placeholders have now. All lines of an animation see the same values. */
final class RunWords implements Words {
   /** A number drawn by chance stays the one that was drawn; the others never change. */
   private static final Set<String> FIXED = Set.of("random", "player_name", "player_id");

   private final ExecutionContext context;
   /** The placeholders that can change while the animation plays, as a text to look them up in; empty when there are none. */
   private final String living;
   private volatile Map<String, String> values;

   RunWords(ExecutionContext context, List<CommandParameter> parameters, String texts) {
      this.context = context;
      this.values = context.valuesIn(texts, parameters);
      StringBuilder living = new StringBuilder();
      Set<String> own = new java.util.HashSet<>(parameters.stream().map(parameter -> "%" + parameter.name + "%").toList());
      Map<String, String> known = this.values;
      PlaceholderRegistry.references(texts).stream().filter(one -> !FIXED.contains(one.name()))
         .map(one -> one.argument() == null ? "%" + one.name() + "%" : "%" + one.name() + ":" + one.argument() + "%")
         .filter(token -> known.containsKey(token) && !own.contains(token)).distinct().forEach(living::append);
      this.living = living.toString();
   }

   private RunWords(RunWords other) {
      this.context = other.context;
      this.living = other.living;
      this.values = other.values;
   }

   /** The same texts for those who see them later, when the values may be others. */
   RunWords copy() {
      return new RunWords(this);
   }

   boolean same(RunWords other) {
      return this.values.equals(other.values);
   }

   @Override
   public Component read(String text) {
      return this.context.format(text, text.indexOf('%') < 0 ? Map.of() : this.values);
   }

   boolean live() {
      return !this.living.isEmpty();
   }

   /** Reads the placeholders again; false when all of them are what they were. */
   boolean again() {
      Map<String, String> now = new LinkedHashMap<>(this.values);
      now.putAll(Usefuls.placeholders().valuesIn(this.living, this.context.player()));
      if (now.equals(this.values)) {
         return false;
      }

      this.values = now;
      return true;
   }
}
