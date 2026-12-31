package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** M43d: the words the player's chat offers with Tab (Minecraft 1.19.1 and newer). */
public final class SuggestionsAction implements OutcomeAction {
   static final int MIN_PROTOCOL = 760;

   public enum Op { SET, ADD, REMOVE }

   private final List<String> words;
   private final Op op;
   private final List<CommandParameter> parameters;

   public SuggestionsAction(List<String> words, Op op, List<CommandParameter> parameters) {
      this.words = List.copyOf(words);
      this.op = op;
      this.parameters = List.copyOf(parameters);
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      var player = context.receiver();
      if (com.bachcter.velocityconduit.triggers.TriggerManager.protocol(player) < MIN_PROTOCOL) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(Text.of("runtime.oldClient", "version", "1.19.1")));
      }

      List<String> filled = this.words.stream().map(word -> context.fill(word, this.parameters)).filter(word -> !word.isBlank()).distinct().toList();
      switch (this.op) {
         case SET -> player.setCustomChatCompletions(filled);
         case ADD -> player.addCustomChatCompletions(filled);
         case REMOVE -> player.removeCustomChatCompletions(filled);
      }

      return CompletableFuture.completedFuture(ActionOutcome.success());
   }
}
