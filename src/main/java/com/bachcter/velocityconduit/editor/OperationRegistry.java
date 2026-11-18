package com.bachcter.velocityconduit.editor;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The per-admin registry of operations waiting to be confirmed (M8 hardening, issue #7 item 1).
 *
 * <p>The old chat adapter kept a single anonymous "pending" per admin, so a stale Confirm/Cancel button could act on
 * whatever operation happened to be current when it was clicked. Here every operation gets a fresh, unguessable
 * token bound to the <b>actor</b>, the <b>draft session</b>, the <b>draft revision</b> and the <b>confirmation
 * stage</b>. A callback is accepted only when all four still match the live state, which is what makes a stale,
 * replayed, forged or foreign token a no-op:
 *
 * <ul>
 *   <li>a token from an older revision is rejected because the draft changed since the button was rendered;</li>
 *   <li>a token from a superseded operation is rejected because {@link #begin} replaced the pending token;</li>
 *   <li>replaying the step-one Confirm of a two-step operation is rejected because advancing to step two rotates the
 *       token, so the step-one token can never be used as the second confirmation;</li>
 *   <li>a token named by another admin is rejected because the registry is keyed by actor and the bound actor must
 *       match.</li>
 * </ul>
 *
 * <p>All state transitions are guarded by one monitor: a begin/confirm/cancel sequence cannot interleave with another
 * callback for the same (or any) admin, which closes the check-then-act races the plain {@code HashMap} had
 * (issue #7 item 4). The map is deliberately not a {@code ConcurrentHashMap}: the compound transitions, not the
 * individual lookups, are what need to be atomic.
 */
public final class OperationRegistry {
   /** The two stages of an operation that needs a second confirmation. */
   public enum Stage {
      FIRST,
      SECOND
   }

   /**
    * An operation waiting for the admin to press Confirm.
    *
    * @param token        the unguessable callback token bound to actor, session, revision and stage
    * @param session      the exact draft the operation was validated against
    * @param confirmation the single-use save token for that revision
    * @param action       a human-readable description for the confirmation messages
    * @param needsSecond  whether a second, explicit confirmation is required before saving
    */
   public record Pending(
      Token token, DraftSession session, DraftSession.Confirmation confirmation, String action, boolean needsSecond
   ) {
   }

   /** The binding of a callback token. {@code value} is the unguessable secret. */
   public record Token(String value, UUID actor, UUID session, int revision, Stage stage) {
   }

   /** The outcome of a callback. */
   public sealed interface Decision permits Rejected, Advanced, Confirmed, Cancelled {
   }

   /**
    * The callback was refused. {@code invalidated} is true when the registry also discarded the pending operation
    * (the draft expired or changed underneath it), so the admin must start again.
    */
   public record Rejected(com.bachcter.velocityconduit.i18n.Text text, boolean invalidated) implements Decision {
      /** The refusal in English. */
      public String message() {
         return this.text.english();
      }
   }

   /** A two-step operation moved to its second stage; render the new token and ask again. */
   public record Advanced(Pending pending) implements Decision {
   }

   /** The operation is ready to be written; the caller performs the save. */
   public record Confirmed(Pending pending) implements Decision {
   }

   /** A cancel matched the operation; the caller discards {@code pending().session()}. */
   public record Cancelled(Pending pending) implements Decision {
   }

   /** 128 bits of {@link SecureRandom}, URL-safe and short enough to type comfortably in console. */
   private static final int TOKEN_BYTES = 16;

   private final Map<UUID, Pending> pending = new HashMap<>();
   private final SecureRandom random = new SecureRandom();
   private final Object lock = new Object();

   /**
    * M13F F2: whether {@code session} is exactly the draft of the actor's still-unconfirmed operation, at the revision
    * its Confirm/Cancel buttons were rendered for. Such a draft holds nothing the admin has not already been asked to
    * confirm, so a newer chat operation may supersede it (the registry already invalidates the old buttons).
    */
   public boolean isUnconfirmedAtCurrentRevision(UUID actor, DraftSession session) {
      synchronized (this.lock) {
         Pending current = this.pending.get(actor);
         return current != null && current.session() == session && current.token().revision() == session.revision();
      }
   }

   /**
    * Registers a new operation, replacing (and thereby invalidating) any earlier pending operation for the actor.
    */
   public Pending begin(
      UUID actor, DraftSession session, DraftSession.Confirmation confirmation, String action, boolean needsSecond
   ) {
      synchronized (this.lock) {
         // Any earlier pending operation is dropped: a late callback carrying its token will no longer match.
         this.pending.remove(actor);
         Token token = new Token(this.newToken(), actor, session.id(), session.revision(), Stage.FIRST);
         Pending created = new Pending(token, session, confirmation, action, needsSecond);
         this.pending.put(actor, created);
         return created;
      }
   }

   /**
    * Processes a Confirm callback. The token must match the live pending operation <em>and</em> the draft must still
    * belong to the actor and be at the same revision; otherwise the callback is refused (and the stale pending is
    * discarded when the draft has moved on).
    */
   public Decision confirm(UUID actor, String tokenValue) {
      synchronized (this.lock) {
         Pending current = this.pending.get(actor);
         if (current == null) {
            return new Rejected(com.bachcter.velocityconduit.i18n.Text.of("diag.operationRegistry.thereNothingWaitingConfirmedStart"), false);
         }

         if (!matches(current, tokenValue)) {
            return new Rejected(
               com.bachcter.velocityconduit.i18n.Text.of("diag.operationRegistry.confirmationStaleReplayedDifferentOperation"),
               false
            );
         }

         Decision stale = this.validateLive(actor, current);
         if (stale != null) {
            return stale;
         }

         if (current.needsSecond() && current.token().stage() == Stage.FIRST) {
            Token second = new Token(this.newToken(), actor, current.session().id(), current.session().revision(), Stage.SECOND);
            Pending advanced = new Pending(second, current.session(), current.confirmation(), current.action(), true);
            this.pending.put(actor, advanced);
            return new Advanced(advanced);
         }

         this.pending.remove(actor);
         return new Confirmed(current);
      }
   }

   /**
    * Processes a Cancel callback. A stale or foreign token never cancels the current draft: the pending is left
    * untouched and the callback is refused.
    */
   public Decision cancel(UUID actor, String tokenValue) {
      synchronized (this.lock) {
         Pending current = this.pending.get(actor);
         if (current == null) {
            return new Rejected(com.bachcter.velocityconduit.i18n.Text.of("diag.operationRegistry.thereNoOperationWaitingCancelled"), false);
         }

         if (!matches(current, tokenValue)) {
            return new Rejected(
               com.bachcter.velocityconduit.i18n.Text.of("diag.operationRegistry.cancelStaleReplayedDifferentOperation"),
               false
            );
         }

         Decision stale = this.validateLive(actor, current);
         if (stale != null) {
            return stale;
         }

         this.pending.remove(actor);
         return new Cancelled(current);
      }
   }

   /** The actor's live pending operation, if any. */
   public Optional<Pending> peek(UUID actor) {
      synchronized (this.lock) {
         return Optional.ofNullable(this.pending.get(actor));
      }
   }

   /** Drops any pending operation for the actor (used when a draft is closed outside a Confirm/Cancel callback). */
   public void clear(UUID actor) {
      synchronized (this.lock) {
         this.pending.remove(actor);
      }
   }

   public int size() {
      synchronized (this.lock) {
         return this.pending.size();
      }
   }

   private static boolean matches(Pending current, String tokenValue) {
      return tokenValue != null && tokenValue.equals(current.token().value());
   }

   /**
    * Returns a {@link Rejected} decision (and discards the pending) when the bound draft is closed, owned by someone
    * else, or at a different revision; returns {@code null} when the operation is still valid.
    */
   private Decision validateLive(UUID actor, Pending current) {
      DraftSession session = current.session();
      if (!session.admin().equals(actor)) {
         this.pending.remove(actor);
         return new Rejected(com.bachcter.velocityconduit.i18n.Text.of("diag.operationRegistry.draftBelongsAnotherAdmin"), true);
      }

      if (session.state() == DraftSession.State.CLOSED) {
         this.pending.remove(actor);
         return new Rejected(com.bachcter.velocityconduit.i18n.Text.of("diag.operationRegistry.draftExpiredWasClosedBefore"), true);
      }

      if (session.revision() != current.token().revision()) {
         this.pending.remove(actor);
         return new Rejected(
            com.bachcter.velocityconduit.i18n.Text.of("diag.operationRegistry.draftChangedSinceConfirmationWas"), true
         );
      }

      return null;
   }

   private String newToken() {
      byte[] bytes = new byte[TOKEN_BYTES];
      this.random.nextBytes(bytes);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
   }
}
