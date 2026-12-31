package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.OneAtATime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The single source of truth for the top-level fields of a trigger (M13F F5): key, whether it is required, the
 * applicability expression the editor evaluates against the selected events, and a short note.
 *
 * <p>The parser derives its known-field set from here, so a field the registry lists is a field the parser
 * recognises, and the editor can only reveal a field through the same capability names {@link TriggerEventRegistry}
 * declares. The registry does not weaken any parser rule: an inactive value is preserved and shown as inactive, never
 * turned into behaviour. The expression grammar is a conjunction joined by {@code &}: {@code capability:<name>},
 * {@code context:player}, {@code context:proxy}, {@code event:<id>}; empty means always applicable.
 *
 * <p>Gate A: an immutable instance built through a {@link Builder}; a duplicate key fails the build.
 */
public final class TriggerFieldRegistry {
   /**
    * One trigger field.
    *
    * @param key      the YAML key
    * @param when     the applicability expression; empty when the field always applies
    * @param note     why the field applies or is hidden
    * @param required whether the parser requires it
    */
   public record Field(String key, String when, String note, boolean required) {
      public Field {
         if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("a trigger field key is required");
         }

         when = when == null ? "" : when;
         note = note == null ? "" : note;
      }
   }

   private final Map<String, Field> fields;

   private TriggerFieldRegistry(Map<String, Field> fields) {
      this.fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
   }

   public static Builder builder() {
      return new Builder();
   }

   public static Builder builtInBuilder() {
      return new Builder().addBuiltIns();
   }

   public static TriggerFieldRegistry builtIn() {
      return builtInBuilder().build();
   }

   public static final class Builder {
      private final List<Field> collected = new ArrayList<>();

      private Builder() {
      }

      public Builder add(Field field) {
         if (field == null) {
            throw new IllegalArgumentException("a trigger field is required");
         }

         this.collected.add(field);
         return this;
      }

      public Builder addBuiltIns() {
         this.add(new Field("on", "", "at least one event is required", true));
         this.add(new Field("enabled", "", "whether the trigger is active", false));
         this.add(new Field("scope", "capability:scope", "'scope' only applies to events with a selectable execution context", false));
         this.add(new Field("every", "capability:interval", "'every' only applies to interval-style triggers", false));
         this.add(new Field("start", "capability:interval&context:player", "'start' only applies to per-player interval-style triggers", false));
         this.add(new Field("at", "capability:schedule", "'at'/'days'/'timezone' only apply to schedule-style triggers", false));
         this.add(new Field("days", "capability:schedule", "'at'/'days'/'timezone' only apply to schedule-style triggers", false));
         this.add(new Field("dates", "capability:schedule", "'dates' only applies to schedule-style triggers", false));
         this.add(new Field("timezone", "capability:schedule", "'at'/'days'/'timezone' only apply to schedule-style triggers", false));
         this.add(new Field("from", "capability:server_switch", "'from'/'to' only apply to server-switch-style triggers", false));
         this.add(new Field("to", "capability:server_switch", "'from'/'to' only apply to server-switch-style triggers", false));
         this.add(new Field("commands", "capability:command", "'commands'/'cancel' only apply to command triggers", false));
         this.add(new Field("cancel", "capability:cancellable", "'cancel' only applies to command and server_connect triggers", false));
         this.add(new Field("arguments", "capability:command", "'arguments' only applies to command triggers", false));
         this.add(new Field("words", "capability:chat", "'words' only applies to chat triggers", false));
         this.add(new Field("channel", "capability:plugin_message", "'channel' only applies to plugin_message triggers", false));
         this.add(new Field("cookie", "capability:cookie", "'cookie' only applies to cookie triggers", false));
         this.add(new Field("after", "capability:afk", "'after' only applies to afk and back triggers", false));
         this.add(new Field("pack_status", "capability:resource_pack", "'pack_status' only applies to resource_pack triggers", false));
         this.add(new Field("external", "capability:chain_target", "'external' only applies to a trigger another one can start (on: chain)", false));
         this.add(new Field("once", "context:player", "per-player run limits", false));
         this.add(new Field("max_times", "context:player", "per-player run limits", false));
         this.add(new Field("cooldown", "context:player", "per-player run limits", false));
         this.add(new Field(OneAtATime.FIELD, "", "what happens when it starts again before it is over", false));
         this.add(new Field("conditions", "context:player", "'conditions' need a player; a trigger that runs for the proxy must use 'proxy_conditions' instead", false));
         this.add(new Field("proxy_conditions", "context:proxy", "'proxy_conditions' only apply to a trigger that runs for the proxy", false));
         this.add(new Field("then", "context:player", "'then' starts other triggers, which need a player", false));
         this.add(new Field("on_failure", "", "failure and error handler actions", false));
         this.add(new Field("on_error", "", "failure and error handler actions", false));
         this.add(new Field("actions", "", "required: at least one action", true));
         return this;
      }

      public TriggerFieldRegistry build() {
         Map<String, Field> map = new LinkedHashMap<>();
         for (Field field : this.collected) {
            if (map.putIfAbsent(field.key(), field) != null) {
               throw new IllegalStateException("duplicate trigger field '" + field.key() + "'");
            }
         }

         return new TriggerFieldRegistry(map);
      }
   }

   public Field find(String key) {
      return key == null ? null : this.fields.get(key);
   }

   /** Every key the parser recognises at the top level of a trigger, in registration order. */
   public Set<String> keys() {
      return this.fields.keySet();
   }

   public List<Field> all() {
      return List.copyOf(this.fields.values());
   }
}
