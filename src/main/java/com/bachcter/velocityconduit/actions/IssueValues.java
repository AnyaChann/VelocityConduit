package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.velocitypowered.api.proxy.Player;
import java.util.Map;

/** What the actions of {@code on_failure} and {@code on_error} can say of the action that failed; the same for a trigger and a command. */
public final class IssueValues {
   private IssueValues() {
   }

   public static Map<String, String> of(ExecutionContext context, ActionSequence.Issue issue) {
      return Map.of(
         "failed_action", ActionNames.typeOf(issue.action()),
         "failed_command", issue.action() instanceof CommandAction command ? command.command() : "",
         "failure_reason", reason(context, issue.outcome()),
         "error", error(context, issue.outcome().error())
      );
   }

   /** The failure reason in the language of the player the handler runs for (the server's language without one). */
   private static String reason(ExecutionContext context, ActionOutcome outcome) {
      if (outcome.text() == null) {
         return outcome.message() == null ? "" : outcome.message();
      }

      return said(context, outcome.text());
   }

   private static String error(ExecutionContext context, Throwable error) {
      if (error == null) {
         return "";
      }

      // A translatable runtime error is named by the standard exception it extends (IllegalStateException...).
      boolean localized = error instanceof Text.Localized;
      String type = localized ? error.getClass().getSuperclass().getSimpleName() : error.getClass().getSimpleName();
      String message = error.getMessage();
      if (message == null || message.isBlank()) {
         return type;
      }

      message = localized ? said(context, Text.of(error)) : message;
      return message == null || message.isBlank() ? type : type + ": " + message;
   }

   private static String said(ExecutionContext context, Text text) {
      Player player = context == null ? null : context.player();
      return player == null ? Messages.server(text) : Messages.render(player, text);
   }
}
