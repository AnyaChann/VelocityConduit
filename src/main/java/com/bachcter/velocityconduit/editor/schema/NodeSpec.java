package com.bachcter.velocityconduit.editor.schema;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The fields offered for one node kind (a command type, or an action type). Field order is the order a guided form
 * asks them in.
 *
 * @param id     the type this node describes (for example {@code broadcast} or {@code sound})
 * @param fields the fields shown for it, never null and never containing a duplicate key
 */
public record NodeSpec(String id, List<FieldSpec> fields) {
   public NodeSpec {
      fields = List.copyOf(fields);
   }

   /** The field keys, in form order. */
   public Set<String> keys() {
      Set<String> keys = new LinkedHashSet<>();
      for (FieldSpec field : this.fields) {
         keys.add(field.key());
      }

      return keys;
   }

   public Optional<FieldSpec> field(String key) {
      if (key == null) {
         return Optional.empty();
      }

      return this.fields.stream().filter(field -> field.key().equals(key)).findFirst();
   }

   public boolean has(String key) {
      return this.field(key).isPresent();
   }
}
