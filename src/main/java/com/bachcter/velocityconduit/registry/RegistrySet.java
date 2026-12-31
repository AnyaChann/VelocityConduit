package com.bachcter.velocityconduit.registry;

import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerFieldRegistry;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;

/**
 * M13F Gate A: the complete set of domain registries, built once during composition and then immutable.
 *
 * <p>A {@link Builder} collects each domain's registrations; {@link Builder#build()} freezes every registry and
 * rejects duplicate stable ids. Consumers receive the {@code RegistrySet} (or one typed registry from it) through
 * constructors. Two sets built independently never see each other's registrations, so a synthetic test module cannot
 * leak into another test or into the production set. Later slices add the command, trigger and condition registries
 * here.
 */
public final class RegistrySet {
   private final ActionTypeRegistry actions;
   private final CommandTypeRegistry commands;
   private final TriggerEventRegistry events;
   private final TriggerFieldRegistry triggerFields;
   private final ConditionRegistry conditions;
   private final ActionSlotRegistry slots;
   private final PlaceholderRegistry placeholders;

   private RegistrySet(
      ActionTypeRegistry actions,
      CommandTypeRegistry commands,
      TriggerEventRegistry events,
      TriggerFieldRegistry triggerFields,
      ConditionRegistry conditions,
      ActionSlotRegistry slots,
      PlaceholderRegistry placeholders
   ) {
      this.placeholders = placeholders;
      this.slots = slots;
      this.conditions = conditions;
      this.actions = actions;
      this.commands = commands;
      this.events = events;
      this.triggerFields = triggerFields;
   }

   public PlaceholderRegistry placeholders() {
      return this.placeholders;
   }

   public ActionSlotRegistry slots() {
      return this.slots;
   }

   public ConditionRegistry conditions() {
      return this.conditions;
   }

   public TriggerEventRegistry events() {
      return this.events;
   }

   public TriggerFieldRegistry triggerFields() {
      return this.triggerFields;
   }

   public CommandTypeRegistry commands() {
      return this.commands;
   }

   public ActionTypeRegistry actions() {
      return this.actions;
   }

   /** A builder pre-filled with every built-in registration. */
   public static Builder builtIns() {
      Builder builder = new Builder(
         ActionTypeRegistry.builtInBuilder(), CommandTypeRegistry.builtInBuilder(), TriggerEventRegistry.builtInBuilder(), TriggerFieldRegistry.builtInBuilder(),
         ConditionRegistry.builtInBuilder(), ActionSlotRegistry.builtInBuilder(), PlaceholderRegistry.builtInBuilder()
      );
      // M33: the built-in plugin integrations' placeholders (their events and conditions come with the registries above)
      for (com.bachcter.velocityconduit.integration.Integration integration : com.bachcter.velocityconduit.integration.IntegrationManager.pluginIntegrations()) {
         integration.placeholders().forEach(placeholder -> builder.placeholder(placeholder.requiring(integration.id())));
      }

      return builder;
   }

   /**
    * A builder with every core registration and no integration's vocabulary (VeloAuth's event and condition are left
    * out). Production starts here and lets {@code IntegrationManager.contribute} add what the integrations declare; the
    * result equals {@link #builtIns()} when every integration is accepted.
    */
   public static Builder coreBuilder() {
      return new Builder(
         ActionTypeRegistry.builtInBuilder(), CommandTypeRegistry.builtInBuilder(), TriggerEventRegistry.builder().addCore(), TriggerFieldRegistry.builtInBuilder(),
         ConditionRegistry.builder().addCore(), ActionSlotRegistry.builtInBuilder(), PlaceholderRegistry.builtInBuilder()
      );
   }

   /** An empty builder, for a test that wants only its own modules. */
   public static Builder empty() {
      return new Builder(ActionTypeRegistry.builder(), CommandTypeRegistry.builder(), TriggerEventRegistry.builder(), TriggerFieldRegistry.builder(), ConditionRegistry.builder(), ActionSlotRegistry.builder(), PlaceholderRegistry.builder());
   }

   /** Composition-time builder. It is discarded after {@link #build()}; the built set has no mutators. */
   public static final class Builder {
      private final ActionTypeRegistry.Builder actions;
      private final CommandTypeRegistry.Builder commands;
      private final TriggerEventRegistry.Builder events;
      private final TriggerFieldRegistry.Builder triggerFields;
      private final ConditionRegistry.Builder conditions;
      private final ActionSlotRegistry.Builder slots;
      private final PlaceholderRegistry.Builder placeholders;

      private Builder(
         ActionTypeRegistry.Builder actions,
         CommandTypeRegistry.Builder commands,
         TriggerEventRegistry.Builder events,
         TriggerFieldRegistry.Builder triggerFields,
         ConditionRegistry.Builder conditions,
         ActionSlotRegistry.Builder slots,
         PlaceholderRegistry.Builder placeholders
      ) {
         this.placeholders = placeholders;
         this.slots = slots;
         this.conditions = conditions;
         this.actions = actions;
         this.commands = commands;
         this.events = events;
         this.triggerFields = triggerFields;
      }

      public Builder event(TriggerEventRegistry.Event event) {
         this.events.add(event);
         return this;
      }

      public Builder placeholder(PlaceholderRegistry.Entry entry) {
         this.placeholders.add(entry);
         return this;
      }

      /** Adds an event right after the one named {@code anchor} (see {@link TriggerEventRegistry.Builder#addAfter}). */
      public Builder eventAfter(String anchor, TriggerEventRegistry.Event event) {
         this.events.addAfter(anchor, event);
         return this;
      }

      /** Adds a condition right after {@code anchor}, with the words the editor reads it with. */
      public Builder conditionAfter(String anchor, ConditionRegistry.Leaf leaf, String label, String negatedLabel) {
         this.conditions.addAfter(anchor, leaf);
         this.conditions.leafLabel(leaf.id(), label, negatedLabel);
         return this;
      }

      public Builder slot(ActionSlotRegistry.Slot slot) {
         this.slots.add(slot);
         return this;
      }

      public Builder condition(ConditionRegistry.Leaf leaf) {
         this.conditions.add(leaf);
         return this;
      }

      /** M32c: adds a condition at the end, with the words the editor reads it with. */
      public Builder condition(ConditionRegistry.Leaf leaf, String label, String negatedLabel) {
         this.conditions.add(leaf);
         this.conditions.leafLabel(leaf.id(), label, negatedLabel);
         return this;
      }

      public Builder triggerField(TriggerFieldRegistry.Field field) {
         this.triggerFields.add(field);
         return this;
      }

      public Builder command(CommandTypeRegistry.Type type) {
         this.commands.add(type);
         return this;
      }

      public Builder action(ActionTypeRegistry.Type type) {
         this.actions.add(type);
         return this;
      }

      /** Freezes the set. Throws {@link IllegalStateException} on a duplicate id in any registry. */
      public RegistrySet build() {
         ConditionRegistry conditions = this.conditions.build();
         return new RegistrySet(this.actions.conditions(conditions).build(), this.commands.build(), this.events.build(), this.triggerFields.build(), conditions, this.slots.build(), this.placeholders.build());
      }
   }
}
