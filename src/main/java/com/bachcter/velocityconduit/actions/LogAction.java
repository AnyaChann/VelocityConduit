package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.OwnLogs;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** M43d: writes a line to the console, or into a file of its own ({@link OwnLogs}). */
public final class LogAction implements OutcomeAction {
   private static volatile Consumer<String> console = line -> {
   };

   private final String message;
   private final String file;
   private final List<CommandParameter> parameters;

   /** @param file null for the console */
   public LogAction(String message, String file, List<CommandParameter> parameters) {
      this.message = message;
      this.file = file;
      this.parameters = List.copyOf(parameters);
   }

   /** Where lines for the console go. */
   public static void console(Consumer<String> to) {
      console = to;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      String line = OwnLogs.oneLine(context.fill(this.message, this.parameters));
      if (this.file == null) {
         console.accept(line);
         return CompletableFuture.completedFuture(ActionOutcome.success());
      }

      OwnLogs logs = OwnLogs.all();
      if (logs == null) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(Text.of("runtime.log.notReady")));
      }

      logs.write(this.file, line);
      return CompletableFuture.completedFuture(ActionOutcome.success());
   }
}
