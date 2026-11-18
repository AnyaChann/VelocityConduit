package com.bachcter.velocityconduit.editor;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/**
 * Holds the ONE active draft of each admin (in memory only). Provides the session lifecycle: open, touch, disconnect
 * and idle-timeout sweeps. Nothing is auto-saved: a timed-out or disconnected draft is simply discarded.
 *
 * <p>Every public method takes a lock. Velocity runs command callbacks and lifecycle events (disconnect, scheduled
 * sweeps) on more than one thread, and the lifecycle transitions here are compound (sweep-then-open, find-then-touch,
 * disconnect-then-close). A plain {@code HashMap} made those interleavings unsafe; the lock makes each transition
 * atomic without turning the map itself into a concurrent map (issue #7 item 4).
 */
public final class DraftSessionManager {
   /** Default idle timeout from the design (§1): ten minutes. */
   public static final long DEFAULT_TIMEOUT_MILLIS = 10L * 60 * 1000;

   private final Map<UUID, DraftSession> sessions = new HashMap<>();
   private final long timeoutMillis;
   private volatile Journal journal;
   private final LongSupplier clock;
   private final ReentrantLock lock = new ReentrantLock();

   public DraftSessionManager() {
      this(DEFAULT_TIMEOUT_MILLIS, System::currentTimeMillis);
   }

   public DraftSessionManager(long timeoutMillis, LongSupplier clock) {
      this.timeoutMillis = timeoutMillis;
      this.clock = clock;
   }

   /** M15c.5: told when a draft leaves memory for good (closed, discarded, expired, released), so its journal copy goes too. */
   public interface Journal {
      void dropped(UUID admin);
   }

   public void setJournal(Journal journal) {
      this.journal = journal;
   }

   private void dropped(UUID admin) {
      Journal current = this.journal;
      if (current != null) {
         try {
            current.dropped(admin);
         } catch (RuntimeException ignored) {
            // The journal is a convenience; it must never break the draft lifecycle.
         }
      }
   }

   /** M15c.5: puts a draft recovered from the journal back, unless the admin already has a live one. */
   public boolean restore(DraftSession session) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         if (this.sessions.containsKey(session.admin())) {
            return false;
         }

         this.sessions.put(session.admin(), session);
         return true;
      } finally {
         this.lock.unlock();
      }
   }

   /** M15c.5: a draft was closed by a successful save; the journal forgets it at once instead of at its next pass. */
   public void closed(DraftSession session) {
      this.dropped(session.admin());
   }

   /** M15c.5: consistent copies of every live draft that is not in the middle of a save. */
   public List<DraftSession.Snapshot> snapshots() {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         List<DraftSession.Snapshot> out = new ArrayList<>();
         for (DraftSession session : this.sessions.values()) {
            if (session.state() != DraftSession.State.CLOSED) {
               out.add(session.snapshot());
            }
         }
         return out;
      } finally {
         this.lock.unlock();
      }
   }

   public long timeoutMillis() {
      return this.timeoutMillis;
   }

   public long now() {
      return this.clock.getAsLong();
   }

   /** Opens a draft for the admin, replacing (and closing) any draft they already had. */
   public DraftSession open(UUID admin, DraftTarget target, YamlDocument document, String baseFingerprint) {
      return this.open(admin, target, document, baseFingerprint, document.dump());
   }

   /** Opens a detached draft while retaining the raw source text for safe scalar-only save patches. */
   public DraftSession open(UUID admin, DraftTarget target, YamlDocument document, String baseFingerprint, String originalSourceText) {
      this.lock.lock();
      try {
         long now = this.now();
         this.sweepLocked(now);
         DraftSession previous = this.sessions.remove(admin);
         if (previous != null) {
            previous.close();
         }

         DraftSession session = new DraftSession(admin, target, document, baseFingerprint, now, originalSourceText);
         this.sessions.put(admin, session);
         return session;
      } finally {
         this.lock.unlock();
      }
   }

   /** The admin's live draft, if any. Expired drafts are discarded on read. */
   public Optional<DraftSession> find(UUID admin) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         DraftSession session = this.sessions.get(admin);
         if (session == null || session.state() == DraftSession.State.CLOSED) {
            return Optional.empty();
         }

         return Optional.of(session);
      } finally {
         this.lock.unlock();
      }
   }

   /**
    * Finds any live draft tied to one YAML source, regardless of owner. A direct hot toggle must not mutate that file
    * while another admin holds a detached draft against its old fingerprint.
    */
   public Optional<DraftSession> findBySource(DraftTarget.Kind kind, String sourceName) {
      if (kind == null || sourceName == null) return Optional.empty();
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         for (DraftSession session : this.sessions.values()) {
            if (session.state() != DraftSession.State.CLOSED
               && session.target().kind() == kind
               && session.target().sourceName().equalsIgnoreCase(sourceName)) {
               return Optional.of(session);
            }
         }
         return Optional.empty();
      } finally {
         this.lock.unlock();
      }
   }

   /**
    * Closes the admin's draft when it changes nothing compared with its source file, so a save that left every value as
    * it was never leaves a pending draft behind. Returns whether a draft was released.
    */
   public boolean releaseIfUnchanged(UUID admin) {
      this.lock.lock();
      try {
         DraftSession session = this.sessions.get(admin);
         if (session == null || session.changed() || session.state() == DraftSession.State.SAVING) {
            return false;
         }

         this.sessions.remove(admin);
         session.close();
         this.dropped(admin);
         return true;
      } finally {
         this.lock.unlock();
      }
   }

   /**
    * M15c.4: milliseconds before the admin's draft is discarded for lack of activity, or empty when there is no live
    * draft. Read-only: it does not refresh the idle timer.
    */
   public java.util.OptionalLong remainingMillis(UUID admin) {
      this.lock.lock();
      try {
         long now = this.now();
         this.sweepLocked(now);
         DraftSession session = this.sessions.get(admin);
         if (session == null || session.state() == DraftSession.State.CLOSED) {
            return java.util.OptionalLong.empty();
         }

         return java.util.OptionalLong.of(Math.max(0L, this.timeoutMillis - (now - session.lastTouch())));
      } finally {
         this.lock.unlock();
      }
   }

   /** Refreshes the idle timer of the admin's draft. Returns the session when one is live. */
   public Optional<DraftSession> touch(UUID admin) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         DraftSession session = this.sessions.get(admin);
         if (session == null || session.state() == DraftSession.State.CLOSED) {
            return Optional.empty();
         }

         session.touch(this.now());
         return Optional.of(session);
      } finally {
         this.lock.unlock();
      }
   }

   /** Cancels and discards the admin's draft, for example when they disconnect or switch servers. */
   public boolean disconnect(UUID admin) {
      this.lock.lock();
      try {
         DraftSession session = this.sessions.get(admin);
         if (session == null) {
            return false;
         }

         // A save owns the session while it is SAVING; closing it underneath the writer would race the disk write and
         // the reload. The writer closes or re-opens the session when it finishes.
         if (session.state() == DraftSession.State.SAVING) {
            return false;
         }

         this.sessions.remove(admin);
         session.close();
         this.dropped(admin);
         return true;
      } finally {
         this.lock.unlock();
      }
   }

   /**
    * Removes a specific session only if it is still the admin's current one. This is the identity-checked cancel used
    * by the operation-token callbacks: it can never discard a newer draft that replaced the one being cancelled.
    */
   public boolean discard(UUID admin, DraftSession expected) {
      this.lock.lock();
      try {
         DraftSession session = this.sessions.get(admin);
         if (session == null || session != expected) {
            return false;
         }

         if (session.state() == DraftSession.State.SAVING) {
            return false;
         }

         this.sessions.remove(admin);
         session.close();
         this.dropped(admin);
         return true;
      } finally {
         this.lock.unlock();
      }
   }

   /** Discards every draft idle for longer than the timeout and returns the affected admins. */
   public List<UUID> sweep(long now) {
      this.lock.lock();
      try {
         return this.sweepLocked(now);
      } finally {
         this.lock.unlock();
      }
   }

   public int size() {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         return this.sessions.size();
      } finally {
         this.lock.unlock();
      }
   }

   private List<UUID> sweepLocked(long now) {
      List<UUID> expired = new ArrayList<>();
      for (Map.Entry<UUID, DraftSession> entry : this.sessions.entrySet()) {
         DraftSession session = entry.getValue();
         if (now - session.lastTouch() > this.timeoutMillis) {
            // A save in flight is never swept; it owns its session until it finishes.
            if (session.state() == DraftSession.State.SAVING) {
               continue;
            }

            session.close();
            expired.add(entry.getKey());
         }
      }

      for (UUID admin : expired) {
         this.sessions.remove(admin);
         this.dropped(admin);
      }

      return expired;
   }
}
