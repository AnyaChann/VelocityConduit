package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.i18n.Text;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * The one-time, expiring apply codes of M10a design D4 (steps 4-6) and the M10d slice. A code binds a browser
 * session, the initiating actor, the exact allow-listed target source, the draft revision and the in-core single-use
 * {@link DraftSession.Confirmation}. It is minted by the web adapter and consumed only by the
 * {@code /velocityconduit weditor apply <code>} command; {@link #consume(String)} removes it the instant it is read, so a
 * replayed or stale code can never apply twice.
 *
 * <p>Like the session store, the code is an opaque {@link SecureRandom} value and nothing here is persisted. The clock
 * is injected so expiry is tested without sleeping. Codes are never logged.
 */
public final class ApplyCodes {
   /** The alphabet of an apply code: URL-safe, chat-safe and a valid Brigadier word (letters and digits only). */
   private static final char[] ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();
   private static final int CODE_LENGTH = 32;

   /**
    * One minted apply code. {@code defaultTarget} records that the target is a shipped built-in file (which always
    * needs the extra confirmation) and {@code needsConfirmation} is the full decision, so the command layer never
    * re-derives it.
    */
   public record Entry(
      String code,
      String instanceId,
      String webSessionId,
      UUID actorId,
      String sourceName,
      int revision,
      String baseFingerprint,
      boolean defaultTarget,
      boolean needsConfirmation,
      DraftSession.Confirmation confirmation,
      long expiresAt
   ) {
   }

   /**
    * What became of a code that was handed to a page to wait for and has been used in the console. {@code finished} is
    * false while its save is still running. Kept for a short time so that the page can ask instead of guessing.
    */
   public record Outcome(String webSessionId, UUID actorId, boolean finished, boolean applied, Text text, long until) {
   }

   private final Map<String, Entry> codes = new HashMap<>();
   private final Map<String, Outcome> outcomes = new HashMap<>();
   private final SecureRandom random = new SecureRandom();
   private final LongSupplier clock;

   public ApplyCodes(LongSupplier clock) {
      this.clock = clock;
   }

   /** Mints a fresh code for an already-validated draft; the previous code for the same draft is left to expire. */
   public synchronized Entry mint(
      String instanceId, String webSessionId, UUID actorId, String sourceName, int revision, String baseFingerprint,
      boolean defaultTarget, boolean needsConfirmation, DraftSession.Confirmation confirmation, long ttlMillis
   ) {
      this.purge();
      String code = this.randomCode();
      Entry entry = new Entry(
         code, instanceId, webSessionId, actorId, sourceName, revision, baseFingerprint, defaultTarget, needsConfirmation,
         confirmation, this.now() + ttlMillis
      );
      this.codes.put(code, entry);
      return entry;
   }

   /** The code without consuming it, so the command can ask for the extra confirmation before spending it. */
   public synchronized Optional<Entry> peek(String code) {
      if (code == null || code.isBlank()) {
         return Optional.empty();
      }

      Entry entry = this.codes.get(code);
      return entry != null && entry.expiresAt() > this.now() ? Optional.of(entry) : Optional.empty();
   }

   /**
    * M15c.7: the newest unexpired code that this browser session minted for this exact draft (source and revision) and
    * that waits for the console. Read-only. It lets a reloaded page show the same code it was already given.
    */
   public synchronized Optional<Entry> findPending(String webSessionId, UUID actorId, String sourceName, int revision) {
      Entry best = null;
      for (Entry entry : this.codes.values()) {
         if (entry.expiresAt() <= this.now() || !entry.needsConfirmation()
            || !entry.webSessionId().equals(webSessionId) || !entry.actorId().equals(actorId)
            || !entry.sourceName().equals(sourceName) || entry.revision() != revision) {
            continue;
         }

         if (best == null || entry.expiresAt() > best.expiresAt()) {
            best = entry;
         }
      }

      return Optional.ofNullable(best);
   }

   /** Atomically removes and returns the code, or empty when it is unknown, expired or already consumed. */
   public synchronized Optional<Entry> consume(String code) {
      if (code == null || code.isBlank()) {
         return Optional.empty();
      }

      Entry entry = this.codes.remove(code);
      if (entry == null || entry.expiresAt() <= this.now()) {
         return Optional.empty();
      }

      // Only a code that waits for the console has a page that will ask about it.
      if (entry.needsConfirmation()) {
         this.outcomes.put(code, new Outcome(entry.webSessionId(), entry.actorId(), false, false, null, Long.MAX_VALUE));
      }

      return Optional.of(entry);
   }

   /**
    * Notes how the save of a consumed code ended. A code that was never consumed has no outcome and stays as it is. A saved
    * draft may have had a second code (given to another tab): its page then hears that the change was saved, too.
    */
   public synchronized void settle(Entry entry, boolean applied, Text text, long keepMillis) {
      if (!this.outcomes.containsKey(entry.code())) {
         return;
      }

      Outcome outcome = new Outcome(entry.webSessionId(), entry.actorId(), true, applied, text, this.now() + keepMillis);
      this.outcomes.put(entry.code(), outcome);
      if (applied) {
         this.codes.values().removeIf(other -> {
            boolean same = other.needsConfirmation() && other.webSessionId().equals(entry.webSessionId()) && other.actorId().equals(entry.actorId())
               && other.sourceName().equals(entry.sourceName()) && other.revision() == entry.revision();
            if (same) {
               this.outcomes.put(other.code(), outcome);
            }
            return same;
         });
      }
   }

   /** What became of a used code, only for the browser session and the actor it was minted for. */
   public synchronized Optional<Outcome> outcome(String code, String webSessionId, UUID actorId) {
      this.purge();
      Outcome used = this.outcomes.get(code);
      return used != null && used.webSessionId().equals(webSessionId) && used.actorId().equals(actorId) ? Optional.of(used) : Optional.empty();
   }

   public synchronized int size() {
      this.purge();
      return this.codes.size();
   }

   /**
    * Drops every outstanding code. Used when the web editor is turned off ({@code /velocityconduit weditor off} or a
    * reload that disables it), so a code minted before the switch can never reach the save path afterwards.
    */
   public synchronized void clear() {
      this.codes.clear();
      this.outcomes.clear();
   }

   private long now() {
      return this.clock.getAsLong();
   }

   private void purge() {
      long now = this.now();
      this.codes.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
      this.outcomes.values().removeIf(used -> used.until() <= now);
   }

   private String randomCode() {
      StringBuilder code = new StringBuilder(CODE_LENGTH);
      for (int index = 0; index < CODE_LENGTH; index++) {
         code.append(ALPHABET[this.random.nextInt(ALPHABET.length)]);
      }

      return code.toString();
   }
}
