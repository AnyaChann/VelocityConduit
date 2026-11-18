package com.bachcter.velocityconduit.actions;

/**
 * 'type: run_trigger' (and each name of a trigger's 'then'): starts another trigger for the same player. The called
 * trigger must listen to 'chain'. It starts right away, at this step, and this trigger does not wait for it to finish.
 * Whether it may start (conditions, cooldown, max_times) and what happens when it may not is decided by the trigger
 * code behind {@link ChainLink}.
 */
public final class RunTriggerAction implements Action {
   private final String target;
   private final String where;

   /**
    * @param target name of the trigger to start
    * @param where  the place in the config this came from, e.g. "triggers/a.yml > welcome > action 2" (for messages)
    */
   public RunTriggerAction(String target, String where) {
      this.target = target;
      this.where = where;
   }

   public String target() {
      return this.target;
   }

   public String where() {
      return this.where;
   }

   @Override
   public void run(ExecutionContext context) {
      ChainLink chain = context.chain();
      if (chain == null) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("runtime.runTriggerOutside", "where", this.where));
      }

      chain.call(this.target, context);
   }
}
