package com.bachcter.velocityconduit.web;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * In-memory pairing tokens and browser sessions (M10a design D4). Everything is keyed by opaque ids from
 * {@link SecureRandom} (256 bits), so a URL or cookie alone never authenticates anything, and nothing is persisted.
 *
 * <p>Lifecycle:
 * <ol>
 *   <li>{@link #startPairing(UUID)} mints a one-time pairing token (short TTL) for an actor id;</li>
 *   <li>{@link #redeem(String)} consumes the token <em>atomically</em> and returns a session (a second redeem of the
 *       same token returns empty, generically);</li>
 *   <li>{@link #find(String)} resolves a cookie id, dropping it the moment it expires;</li>
 *   <li>{@link #logout(String)} drops a session immediately.</li>
 * </ol>
 *
 * <p>The clock is injected so expiry is tested without sleeping. Tokens, ids and CSRF values are never logged.
 */
public final class WebSessions {
   /** The session cookie name; the value is the opaque session id. */
   public static final String COOKIE = "vcweb_session";

   /** M15d.6: 30 symbols, no 0/O, 1/I/L or U, so a code read aloud or off a screen is not misread. About 39 bits for 8 symbols. */
   public static final String SHORT_ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
   public static final int SHORT_LENGTH = 8;
   /** Wrong guesses allowed while codes are outstanding before every outstanding code is burned. */
   public static final int SHORT_MAX_FAILURES = 5;
   /** A short code never lives longer than this, whatever {@code pairing-ttl} says. */
   public static final long SHORT_MAX_TTL_MILLIS = 2L * 60 * 1000;
   public static final int SHORT_MAX_OUTSTANDING = 3;

   private final Map<String, Pairing> pairings = new HashMap<>();
   private final Map<String, Pairing> shortCodes = new HashMap<>();
   private int shortFailures;
   private final Map<String, Session> sessions = new HashMap<>();
   private final SecureRandom random = new SecureRandom();
   private final LongSupplier clock;
   private final long sessionTtlMillis;
   private final long pairingTtlMillis;
   private final long maxLifetimeMillis;

   public WebSessions(long sessionTtlMillis, long pairingTtlMillis, LongSupplier clock) {
      this(sessionTtlMillis, pairingTtlMillis, WebConfig.DEFAULT_SESSION_MAX_LIFETIME_MILLIS, clock);
   }

   /**
    * @param sessionTtlMillis idle window: each authenticated request renews the session for this long
    * @param maxLifetimeMillis absolute cap since sign-in, so renewal can never keep a credential alive forever
    */
   public WebSessions(long sessionTtlMillis, long pairingTtlMillis, long maxLifetimeMillis, LongSupplier clock) {
      this.maxLifetimeMillis = Math.max(sessionTtlMillis, maxLifetimeMillis);
      this.sessionTtlMillis = sessionTtlMillis;
      this.pairingTtlMillis = pairingTtlMillis;
      this.clock = clock;
   }

   /** A one-time pairing token scoped to {@code actorId}. Expired tokens are dropped first. */
   public synchronized String startPairing(UUID actorId) {
      this.purge();
      String token = randomId();
      this.pairings.put(token, new Pairing(actorId, this.now() + this.pairingTtlMillis));
      return token;
   }

   /**
    * Consumes a pairing token and opens a session, or returns empty when the token is unknown or expired. The token is
    * removed before the session is created, so two concurrent redeems cannot both succeed.
    */
   public synchronized Optional<Session> redeem(String token) {
      if (token == null || token.isBlank()) {
         return Optional.empty();
      }

      Pairing pairing = this.pairings.remove(token);
      if (pairing == null || pairing.expiresAt() <= this.now()) {
         return Optional.empty();
      }

      this.purge();
      long now = this.now();
      Session session = new Session(randomId(), pairing.actorId(), randomId(), now, now + this.sessionTtlMillis);
      this.sessions.put(session.id(), session);
      return Optional.of(session);
   }

   /** A freshly minted short code and when it stops working. */
   public record ShortCode(String code, long expiresAt) {
      /** The code as typed on a keyboard: two groups of four, e.g. {@code K7M2-QX9R}. */
      public String display() {
         return this.code.substring(0, 4) + "-" + this.code.substring(4);
      }
   }

   /** The outcome of trying a short code: the session, or empty, and whether this attempt burned every outstanding code. */
   public record ShortRedeem(Optional<Session> session, boolean burned) {
   }

   /**
    * M15d.6: mints a short, single-use sign-in code for {@code actorId}. It lives at most {@link #SHORT_MAX_TTL_MILLIS} (or
    * {@code pairing-ttl} if that is shorter); an actor has one outstanding code (a new one replaces the old) and at most
    * {@link #SHORT_MAX_OUTSTANDING} are outstanding at once. Minting starts a fresh failure count.
    */
   public synchronized ShortCode startShortPairing(UUID actorId) {
      this.purge();
      this.shortCodes.values().removeIf(pairing -> pairing.actorId().equals(actorId));
      while (this.shortCodes.size() >= SHORT_MAX_OUTSTANDING) {
         String oldest = null;
         long oldestAt = Long.MAX_VALUE;
         for (Map.Entry<String, Pairing> entry : this.shortCodes.entrySet()) {
            if (entry.getValue().expiresAt() < oldestAt) {
               oldestAt = entry.getValue().expiresAt();
               oldest = entry.getKey();
            }
         }
         this.shortCodes.remove(oldest);
      }

      StringBuilder code = new StringBuilder(SHORT_LENGTH);
      for (int i = 0; i < SHORT_LENGTH; i++) {
         code.append(SHORT_ALPHABET.charAt(this.random.nextInt(SHORT_ALPHABET.length())));
      }

      long expiresAt = this.now() + Math.min(this.pairingTtlMillis, SHORT_MAX_TTL_MILLIS);
      this.shortCodes.put(code.toString(), new Pairing(actorId, expiresAt));
      this.shortFailures = 0;
      return new ShortCode(code.toString(), expiresAt);
   }

   /**
    * M15d.6: consumes a short code and opens a session. Every wrong attempt while codes are outstanding counts, whoever
    * sends it; the {@link #SHORT_MAX_FAILURES}th burns every outstanding code, so guessing 39 bits online is bounded to
    * five tries per minted code. Without an outstanding code nothing is counted (there is nothing to protect), and the
    * comparison visits every outstanding code so its time does not depend on how much of one matched.
    */
   public synchronized ShortRedeem redeemShort(String input) {
      this.purge();
      if (this.shortCodes.isEmpty()) {
         return new ShortRedeem(Optional.empty(), false);
      }

      String normalized = normalizeShort(input);
      Map.Entry<String, Pairing> hit = null;
      if (normalized != null) {
         byte[] given = normalized.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
         for (Map.Entry<String, Pairing> entry : this.shortCodes.entrySet()) {
            if (java.security.MessageDigest.isEqual(given, entry.getKey().getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
               hit = entry;
            }
         }
      }

      if (hit == null) {
         this.shortFailures++;
         if (this.shortFailures >= SHORT_MAX_FAILURES) {
            this.shortCodes.clear();
            this.shortFailures = 0;
            return new ShortRedeem(Optional.empty(), true);
         }

         return new ShortRedeem(Optional.empty(), false);
      }

      this.shortCodes.remove(hit.getKey());
      this.shortFailures = 0;
      long now = this.now();
      Session session = new Session(randomId(), hit.getValue().actorId(), randomId(), now, now + this.sessionTtlMillis);
      this.sessions.put(session.id(), session);
      return new ShortRedeem(Optional.of(session), false);
   }

   /** Upper-cases and drops spaces and hyphens; null unless exactly {@link #SHORT_LENGTH} symbols of the alphabet remain. */
   static String normalizeShort(String input) {
      if (input == null || input.length() > 32) {
         return null;
      }

      StringBuilder out = new StringBuilder(SHORT_LENGTH);
      for (int i = 0; i < input.length(); i++) {
         char c = Character.toUpperCase(input.charAt(i));
         if (c == '-' || c == ' ') {
            continue;
         }

         if (SHORT_ALPHABET.indexOf(c) < 0) {
            return null;
         }

         out.append(c);
      }

      return out.length() == SHORT_LENGTH ? out.toString() : null;
   }

   /** The live session for a cookie id, or empty when unknown/expired. Expired sessions are dropped on read. */
   public synchronized Optional<Session> find(String id) {
      if (id == null || id.isBlank()) {
         return Optional.empty();
      }

      Session session = this.sessions.get(id);
      if (session == null) {
         return Optional.empty();
      }

      if (session.expiresAt() <= this.now()) {
         this.sessions.remove(id);
         return Optional.empty();
      }

      return Optional.of(session);
   }

   /**
    * Like {@link #find} but slides the expiry forward by the session TTL (never past the absolute lifetime cap), so an
    * active editor is not signed out mid-edit while an abandoned one still expires.
    */
   public synchronized Optional<Session> findAndRenew(String id) {
      Optional<Session> found = this.find(id);
      if (found.isEmpty()) {
         return found;
      }

      Session old = found.get();
      long renewed = Math.min(this.now() + this.sessionTtlMillis, old.createdAt() + this.maxLifetimeMillis);
      if (renewed <= old.expiresAt()) {
         return found;
      }

      Session next = new Session(old.id(), old.actorId(), old.csrfToken(), old.createdAt(), renewed);
      this.sessions.put(id, next);
      return Optional.of(next);
   }

   /** What one press of "+" adds to the time left. */
   public static final long EXTEND_MILLIS = 15L * 60 * 1000;
   /** The most time that may be left after adding: pressing "+" again and again cannot bank more than this. */
   public static final long MAX_AHEAD_MILLIS = 60L * 60 * 1000;

   /**
    * Adds {@link #EXTEND_MILLIS} to the time left on a live session, on request of the person using it. The result never
    * leaves more than {@link #MAX_AHEAD_MILLIS} and never passes the absolute sign-in cap; at either limit nothing
    * changes. Ordinary renewal never shortens an extended session. Returns the session as it is afterwards.
    */
   public synchronized Optional<Session> extend(String id) {
      Optional<Session> found = this.find(id);
      if (found.isEmpty()) {
         return found;
      }

      Session old = found.get();
      long now = this.now();
      long cap = Math.min(now + MAX_AHEAD_MILLIS, old.createdAt() + this.maxLifetimeMillis);
      long target = Math.min(Math.max(old.expiresAt(), now) + EXTEND_MILLIS, cap);
      if (target <= old.expiresAt()) {
         return found;
      }

      Session next = new Session(old.id(), old.actorId(), old.csrfToken(), old.createdAt(), target);
      this.sessions.put(id, next);
      return Optional.of(next);
   }

   /** Drops a session immediately; returns whether one was removed. */
   public synchronized boolean logout(String id) {
      return this.sessions.remove(id) != null;
   }

   /**
    * Revokes everything: every pairing token and every browser session. Used when the web editor is turned off
    * ({@code /velocityconduit weditor off} or a reload that disables it), so no cookie issued before the switch survives.
    */
   public synchronized void clear() {
      this.pairings.clear();
      this.shortCodes.clear();
      this.shortFailures = 0;
      this.sessions.clear();
   }

   /** The idle renewal window this instance actually uses (a config reload does not change it). */
   public long sessionTtlMillis() {
      return this.sessionTtlMillis;
   }

   /** Milliseconds until the session expires if it is not renewed, measured on this instance's clock. Never negative. */
   public long remainingMillis(Session session) {
      return session == null ? 0L : Math.max(0L, session.expiresAt() - this.now());
   }

   /** How long ago {@code session} signed in (the Configs tab shows it). */
   public long ageMillis(Session session) {
      return Math.max(0L, this.now() - session.createdAt());
   }

   /** The longest a session lasts after its sign-in, however often it is renewed. */
   public long maxLifetimeMillis() {
      return this.maxLifetimeMillis;
   }

   /** Milliseconds until the absolute sign-in cap, after which renewal can no longer extend the session. Never negative. */
   public long hardRemainingMillis(Session session) {
      return session == null ? 0L : Math.max(0L, session.createdAt() + this.maxLifetimeMillis - this.now());
   }

   public synchronized int sessionCount() {
      this.purge();
      return this.sessions.size();
   }

   public synchronized int pairingCount() {
      this.purge();
      return this.pairings.size();
   }

   private long now() {
      return this.clock.getAsLong();
   }

   private void purge() {
      long now = this.now();
      this.pairings.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
      this.shortCodes.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
      this.sessions.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
   }

   private String randomId() {
      byte[] bytes = new byte[32];
      this.random.nextBytes(bytes);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
   }

   private record Pairing(UUID actorId, long expiresAt) {
   }

   /** A redeemed browser session: the actor it belongs to, its CSRF token and its expiry. */
   public record Session(String id, UUID actorId, String csrfToken, long createdAt, long expiresAt) {
   }
}
