package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.editor.DraftSession;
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

   private final Map<String, Entry> codes = new HashMap<>();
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
      return entry != null && entry.expiresAt() > this.now() ? Optional.of(entry) : Optional.empty();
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
   }

   private long now() {
      return this.clock.getAsLong();
   }

   private void purge() {
      long now = this.now();
      this.codes.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
   }

   private String randomCode() {
      StringBuilder code = new StringBuilder(CODE_LENGTH);
      for (int index = 0; index < CODE_LENGTH; index++) {
         code.append(ALPHABET[this.random.nextInt(ALPHABET.length)]);
      }

      return code.toString();
   }
}
