package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.backend.ServerLines;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * M43d: runs a command on the console of a server behind the proxy, where VelocityConduit is too ({@link ServerLines}).
 * What a player typed can add no words to it, as with {@code console_command}.
 */
public final class ServerCommandAction implements OutcomeAction {
   private final String server;
   private final String command;
   private final List<CommandParameter> parameters;

   /** @param server null for the server the player is on */
   public ServerCommandAction(String server, String command, List<CommandParameter> parameters) {
      this.server = server;
      this.command = command;
      this.parameters = List.copyOf(parameters);
   }

   /** What it runs, as it is written. */
   public String command() {
      return this.command;
   }

   /** Where, as it is written; null for the server the player is on. */
   public String server() {
      return this.server;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      ExecutionContext.Filled filled = context.fillConsole(this.command, this.parameters);
      if (filled.refused() != null) {
         return done(ActionOutcome.failure(Text.of("runtime.consoleValueRefused", "placeholder", filled.refused())));
      }

      String line = filled.text().trim();
      if (line.startsWith("/")) {
         line = line.substring(1).trim();
      }

      if (line.isEmpty()) {
         return done(ActionOutcome.success());
      }

      String name;
      if (this.server == null) {
         name = context.receiver() == null ? null : context.receiver().getCurrentServer().map(one -> one.getServerInfo().getName()).orElse(null);
         if (name == null) {
            return done(ActionOutcome.failure(Text.of("runtime.serverCommand.noServer")));
         }
      } else {
         String written = context.fill(this.server, this.parameters).trim();
         RegisteredServer there = VelocityConduit.instance.getProxy().getServer(written).orElse(null);
         if (there == null) {
            return done(ActionOutcome.failure(Text.of("runtime.connect.unknownServer", "server", written)));
         }

         name = there.getServerInfo().getName();
      }

      ServerLines lines = ServerLines.all();
      if (lines == null) {
         return done(ActionOutcome.failure(Text.of("runtime.serverCommand.oldProxy")));
      }

      String sent = line;
      return lines.run(name, line).thenApply(answer -> outcome(name, sent, answer));
   }

   private static ActionOutcome outcome(String server, String line, ServerLines.Answer answer) {
      return answer.state() == ServerLines.State.RAN ? ActionOutcome.success() : ActionOutcome.failure(reason(server, line, answer));
   }

   /** Why a command did not run on a server, or why nothing can be sent there. */
   public static Text reason(String server, String line, ServerLines.Answer answer) {
      return switch (answer.state()) {
         case RAN -> Text.of("runtime.serverCommand.ready", "server", server);
         case FAILED -> Text.of("runtime.serverCommand.failed", "server", server, "command", line, "said", answer.said());
         case UNKNOWN -> Text.of("runtime.serverCommand.unknown", "server", server, "command", line);
         case NOT_ALLOWED -> Text.of("runtime.serverCommand.notAllowed", "server", server, "command", line);
         case ERROR -> Text.of("runtime.serverCommand.error", "server", server, "command", line, "said", answer.said());
         case NOT_THERE -> Text.of("runtime.serverCommand.notThere", "server", server);
         case OTHER_SECRET -> Text.of("runtime.serverCommand.otherSecret", "server", server);
         case NO_SECRET -> Text.of("runtime.serverCommand.noSecret", "server", server);
         case UNREACHABLE -> Text.of("runtime.serverCommand.unreachable", "server", server);
         case UNSURE -> Text.of("runtime.serverCommand.unsure", "server", server, "command", line);
         case TOO_LONG -> Text.of("runtime.serverCommand.tooLong", "max", ServerLines.LONGEST);
         case TOO_MANY -> Text.of("runtime.serverCommand.tooMany", "server", server);
      };
   }

   private static CompletionStage<ActionOutcome> done(ActionOutcome outcome) {
      return CompletableFuture.completedFuture(outcome);
   }

   @Override
   public boolean isHeavy() {
      return true;
   }
}
