package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;

/**
 * The result of one action. {@code message} is the English reason (logs and existing callers); {@code text} is the same
 * reason as a translatable message, so {@code %failure_reason%} can be shown in the reader's language.
 */
public record ActionOutcome(Kind kind, String message, Throwable error, Text text) {
   public enum Kind {
      SUCCESS,
      FAILURE,
      ERROR
   }

   public ActionOutcome(Kind kind, String message, Throwable error) {
      this(kind, message, error, message == null ? null : Text.raw(message));
   }

   public static ActionOutcome success() {
      return new ActionOutcome(Kind.SUCCESS, null, null);
   }

   public static ActionOutcome failure(String message) {
      return new ActionOutcome(Kind.FAILURE, message, null);
   }

   public static ActionOutcome failure(Text text) {
      return new ActionOutcome(Kind.FAILURE, text.english(), null, text);
   }

   public static ActionOutcome error(Throwable error) {
      Text text = error == null || error.getMessage() == null && !(error instanceof Text.Localized) ? null : Text.of(error);
      return new ActionOutcome(Kind.ERROR, error == null ? null : error.getMessage(), error, text);
   }

   public static ActionOutcome error(String message, Throwable error) {
      return new ActionOutcome(Kind.ERROR, message, error);
   }

   public static ActionOutcome error(Text text, Throwable error) {
      return new ActionOutcome(Kind.ERROR, text.english(), error, text);
   }
}
