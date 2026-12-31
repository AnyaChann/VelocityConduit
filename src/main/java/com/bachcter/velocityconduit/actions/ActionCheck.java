package com.bachcter.velocityconduit.actions;

/** M43d: the conditions of one action or branch ({@code if}), asked at the moment it is its turn. */
@FunctionalInterface
public interface ActionCheck {
   /** What does not hold, as it is written in the file ({@code server: [lobby]}), or null when all does. Ask once: a chance is drawn. */
   String failure(ExecutionContext context);

   default boolean holds(ExecutionContext context) {
      return this.failure(context) == null;
   }
}
