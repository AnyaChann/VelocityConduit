package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.actions.ActionOutcome;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.OutcomeAction;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * M32d: one parsed action of another plugin, in an action list. Its outcome feeds {@code on_failure} / {@code on_error}
 * like any built-in action's.
 */
public final class PluginAction implements OutcomeAction {
   private final AddonIntegration addon;
   private final AddonIntegration.ActionDecl decl;
   private final Map<String, String> templates;
   private final List<CommandParameter> parameters;

   PluginAction(AddonIntegration addon, AddonIntegration.ActionDecl decl, Map<String, String> templates, List<CommandParameter> parameters) {
      this.addon = addon;
      this.decl = decl;
      this.templates = templates;
      this.parameters = parameters;
   }

   /** The type it was written as, for the history and {@code %failed_action%}. */
   public String type() {
      return this.decl.id();
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      return CompletableFuture.completedFuture(this.addon.run(this.decl, context, this.templates, this.parameters));
   }

   @Override
   public String toString() {
      return "PluginAction[" + this.decl.id() + "]";
   }
}
