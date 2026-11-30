package com.bachcter.velocityconduit.api;

import java.util.Objects;
import java.util.Optional;

/**
 * What one of your actions did. A failure runs the trigger's {@code on_failure} with the reason as
 * {@code %failure_reason%} (plain text) and is shown in the run history.
 *
 * @since 1.7.0
 */
public final class ActionResult {
   private static final ActionResult SUCCESS = new ActionResult(null);

   private final String reason;

   private ActionResult(String reason) {
      this.reason = reason;
   }

   /** It did what it should. */
   public static ActionResult success() {
      return SUCCESS;
   }

   /**
    * It could not do it, for a reason the admin should see, such as "the player has no account".
    *
    * @param reason plain text, one short sentence
    */
   public static ActionResult failure(String reason) {
      Objects.requireNonNull(reason, "reason");
      return new ActionResult(reason.isBlank() ? "failed" : reason);
   }

   public boolean isSuccess() {
      return this.reason == null;
   }

   /** Why it failed; empty for a success. */
   public Optional<String> reason() {
      return Optional.ofNullable(this.reason);
   }

   @Override
   public String toString() {
      return this.reason == null ? "ActionResult[success]" : "ActionResult[failure: " + this.reason + "]";
   }
}
