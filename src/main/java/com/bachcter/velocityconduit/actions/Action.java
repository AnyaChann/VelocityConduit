package com.bachcter.velocityconduit.actions;

/**
 * One unit of work (send a message, run a console command, ...). Shared by typed commands and, from M1 on, by
 * triggers. Implementations must not depend on Brigadier; read arguments through the {@link ExecutionContext}.
 */
@FunctionalInterface
public interface Action {
   void run(ExecutionContext context);
}
