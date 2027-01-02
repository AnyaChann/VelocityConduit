package com.bachcter.velocityconduit.editor;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/**
 * Holds the active drafts of each admin (in memory only): M36, one per kind, so a Commands draft and a Triggers draft
 * live side by side and neither replaces the other. Provides the session lifecycle: open, touch, disconnect and
 * idle-timeout sweeps. Nothing is auto-saved: a timed-out or disconnected draft is simply discarded.
 *
 * <p>Which of an admin's drafts {@link #find(UUID)} and the other single-draft methods mean: the kind of the request in
 * hand ({@link #scope}, set by the web server for each request from its path or the page's kind), else the kind the admin
 * opened last (the chat editor), else the only draft they have.
 *
 * <p>Every public method takes a lock. Velocity runs command callbacks and lifecycle events (disconnect, scheduled
 * sweeps) on more than one thread, and the lifecycle transitions here are compound (sweep-then-open, find-then-touch,
 * disconnect-then-close). A plain {@code HashMap} made those interleavings unsafe; the lock makes each transition
 * atomic without turning the map itself into a concurrent map (issue #7 item 4).
 */
public final class DraftSessionManager {
   /** Default idle timeout from the design (§1): ten minutes. */
   public static final long DEFAULT_TIMEOUT_MILLIS = 10L * 60 * 1000;

   private final Map<UUID, EnumMap<DraftTarget.Kind, DraftSession>> sessions = new HashMap<>();
   private final Map<UUID, DraftTarget.Kind> lastKind = new HashMap<>();
   private final ThreadLocal<DraftTarget.Kind> scope = new ThreadLocal<>();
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
      void dropped(UUID admin, DraftTarget.Kind kind);
   }

   /** M36: the kind a request works on, for this thread until the returned scope is closed. Null leaves it unset. */
   public final class Scope implements AutoCloseable {
      private final DraftTarget.Kind previous;

      private Scope(DraftTarget.Kind kind) {
         this.previous = DraftSessionManager.this.scope.get();
         if (kind != null) {
            DraftSessionManager.this.scope.set(kind);
         }
      }

      @Override
      public void close() {
         if (this.previous == null) {
            DraftSessionManager.this.scope.remove();
         } else {
            DraftSessionManager.this.scope.set(this.previous);
         }
      }
   }

   public Scope scope(DraftTarget.Kind kind) {
      return new Scope(kind);
   }

   public void setJournal(Journal journal) {
      this.journal = journal;
   }

   private void dropped(UUID admin, DraftTarget.Kind kind) {
      Journal current = this.journal;
      if (current != null) {
         try {
            current.dropped(admin, kind);
         } catch (RuntimeException ignored) {
            // The journal is a convenience; it must never break the draft lifecycle.
         }
      }
   }

   // ---- the map --------------------------------------------------------------------------------------

   private DraftTarget.Kind kindLocked(UUID admin) {
      DraftTarget.Kind kind = this.scope.get();
      if (kind != null) {
         return kind;
      }

      kind = this.lastKind.get(admin);
      if (kind != null) {
         return kind;
      }

      EnumMap<DraftTarget.Kind, DraftSession> mine = this.sessions.get(admin);
      return mine != null && mine.size() == 1 ? mine.keySet().iterator().next() : null;
   }

   private DraftSession getLocked(UUID admin, DraftTarget.Kind kind) {
      EnumMap<DraftTarget.Kind, DraftSession> mine = this.sessions.get(admin);
      return mine == null || kind == null ? null : mine.get(kind);
   }

   private DraftSession currentLocked(UUID admin) {
      return this.getLocked(admin, this.kindLocked(admin));
   }

   private void putLocked(DraftSession session) {
      this.sessions.computeIfAbsent(session.admin(), id -> new EnumMap<>(DraftTarget.Kind.class)).put(session.target().kind(), session);
   }

   private void removeLocked(DraftSession session) {
      EnumMap<DraftTarget.Kind, DraftSession> mine = this.sessions.get(session.admin());
      if (mine != null && mine.get(session.target().kind()) == session) {
         mine.remove(session.target().kind());
         if (mine.isEmpty()) {
            this.sessions.remove(session.admin());
            this.lastKind.remove(session.admin());
         }
      }
   }

   private static boolean live(DraftSession session) {
      return session != null && session.state() != DraftSession.State.CLOSED;
   }

   // ---- lifecycle ------------------------------------------------------------------------------------

   /** M15c.5: puts a draft recovered from the journal back, unless the admin already has a live one of its kind. */
   public boolean restore(DraftSession session) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         if (this.getLocked(session.admin(), session.target().kind()) != null) {
            return false;
         }

         this.putLocked(session);
         return true;
      } finally {
         this.lock.unlock();
      }
   }

   /** M15c.5: a draft was closed by a successful save; the journal forgets it at once instead of at its next pass. */
   public void closed(DraftSession session) {
      this.dropped(session.admin(), session.target().kind());
   }

   /** M15c.5: consistent copies of every live draft that is not in the middle of a save. */
   public List<DraftSession.Snapshot> snapshots() {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         List<DraftSession.Snapshot> out = new ArrayList<>();
         for (EnumMap<DraftTarget.Kind, DraftSession> mine : this.sessions.values()) {
            for (DraftSession session : mine.values()) {
               if (session.state() != DraftSession.State.CLOSED) {
                  out.add(session.snapshot());
               }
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

   /** Opens a draft for the admin, replacing (and closing) any draft they already had of the same kind. */
   public DraftSession open(UUID admin, DraftTarget target, YamlDocument document, String baseFingerprint) {
      return this.open(admin, target, document, baseFingerprint, document.dump());
   }

   /** Opens a detached draft while retaining the raw source text for safe scalar-only save patches. */
   public DraftSession open(UUID admin, DraftTarget target, YamlDocument document, String baseFingerprint, String originalSourceText) {
      this.lock.lock();
      try {
         long now = this.now();
         this.sweepLocked(now);
         DraftSession previous = this.getLocked(admin, target.kind());
         if (previous != null) {
            this.removeLocked(previous);
            previous.close();
         }

         DraftSession session = new DraftSession(admin, target, document, baseFingerprint, now, originalSourceText);
         this.putLocked(session);
         this.lastKind.put(admin, target.kind());
         return session;
      } finally {
         this.lock.unlock();
      }
   }

   /** The admin's live draft of the kind in hand (see the class comment), if any. Expired drafts are discarded on read. */
   public Optional<DraftSession> find(UUID admin) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         DraftSession session = this.currentLocked(admin);
         return live(session) ? Optional.of(session) : Optional.empty();
      } finally {
         this.lock.unlock();
      }
   }

   /** M36: the admin's live draft of one kind, whatever kind is in hand. */
   public Optional<DraftSession> find(UUID admin, DraftTarget.Kind kind) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         DraftSession session = this.getLocked(admin, kind);
         return live(session) ? Optional.of(session) : Optional.empty();
      } finally {
         this.lock.unlock();
      }
   }

   /** M36: whether the admin has unsaved changes of either kind (a Configs draft waits for both). */
   public boolean hasAny(UUID admin) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         EnumMap<DraftTarget.Kind, DraftSession> mine = this.sessions.get(admin);
         return mine != null && mine.values().stream().anyMatch(one -> live(one) && one.changed());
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
         for (EnumMap<DraftTarget.Kind, DraftSession> mine : this.sessions.values()) {
            DraftSession session = mine.get(kind);
            if (live(session) && session.target().sourceName().equalsIgnoreCase(sourceName)) {
               return Optional.of(session);
            }
         }
         return Optional.empty();
      } finally {
         this.lock.unlock();
      }
   }

   /**
    * Closes the admin's draft (of the kind in hand) when it changes nothing compared with its source file, so a save
    * that left every value as it was never leaves a pending draft behind. Returns whether a draft was released.
    */
   public boolean releaseIfUnchanged(UUID admin) {
      return this.release(admin, false);
   }

   /** M44d: the same, but a draft whose changes were all taken back stays as long as they can be put back. */
   public boolean releaseIfDone(UUID admin) {
      return this.release(admin, true);
   }

   private boolean release(UUID admin, boolean keepRedo) {
      this.lock.lock();
      try {
         DraftSession session = this.currentLocked(admin);
         if (session == null || session.changed() || keepRedo && session.canRedo() || session.state() == DraftSession.State.SAVING) {
            return false;
         }

         this.removeLocked(session);
         session.close();
         this.dropped(admin, session.target().kind());
         return true;
      } finally {
         this.lock.unlock();
      }
   }

   /**
    * M15c.4: milliseconds before the admin's draft (of the kind in hand) is discarded for lack of activity, or empty when
    * there is no live draft. Read-only: it does not refresh the idle timer.
    */
   public java.util.OptionalLong remainingMillis(UUID admin) {
      this.lock.lock();
      try {
         long now = this.now();
         this.sweepLocked(now);
         DraftSession session = this.currentLocked(admin);
         if (!live(session)) {
            return java.util.OptionalLong.empty();
         }

         return java.util.OptionalLong.of(Math.max(0L, this.timeoutMillis - (now - session.lastTouch())));
      } finally {
         this.lock.unlock();
      }
   }

   /** Refreshes the idle timer of the admin's draft (of the kind in hand). Returns the session when one is live. */
   public Optional<DraftSession> touch(UUID admin) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         DraftSession session = this.currentLocked(admin);
         if (!live(session)) {
            return Optional.empty();
         }

         session.touch(this.now());
         return Optional.of(session);
      } finally {
         this.lock.unlock();
      }
   }

   /** M36: the kind the admin works on outside a request scope (the chat editor), until they open or browse another. */
   public void focus(UUID admin, DraftTarget.Kind kind) {
      if (admin == null || kind == null) return;
      this.lock.lock();
      try {
         this.lastKind.put(admin, kind);
      } finally {
         this.lock.unlock();
      }
   }

   /** M36: refreshes the idle timer of every draft of the admin: they are using the page, whichever kind is on screen. */
   public void touchAll(UUID admin) {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         EnumMap<DraftTarget.Kind, DraftSession> mine = this.sessions.get(admin);
         if (mine != null) {
            for (DraftSession session : mine.values()) {
               if (live(session)) session.touch(this.now());
            }
         }
      } finally {
         this.lock.unlock();
      }
   }

   /** Cancels and discards the admin's draft of the kind in hand, for example when they press Discard. */
   public boolean disconnect(UUID admin) {
      this.lock.lock();
      try {
         return this.disconnectLocked(this.currentLocked(admin));
      } finally {
         this.lock.unlock();
      }
   }

   /** M36: cancels and discards every draft of the admin, when they leave the proxy. */
   public boolean disconnectAll(UUID admin) {
      this.lock.lock();
      try {
         EnumMap<DraftTarget.Kind, DraftSession> mine = this.sessions.get(admin);
         this.lastKind.remove(admin);
         boolean any = false;
         for (DraftSession session : mine == null ? List.<DraftSession>of() : new ArrayList<>(mine.values())) {
            any |= this.disconnectLocked(session);
         }
         return any;
      } finally {
         this.lock.unlock();
      }
   }

   private boolean disconnectLocked(DraftSession session) {
      if (session == null) {
         return false;
      }

      // A save owns the session while it is SAVING; closing it underneath the writer would race the disk write and
      // the reload. The writer closes or re-opens the session when it finishes.
      if (session.state() == DraftSession.State.SAVING) {
         return false;
      }

      this.removeLocked(session);
      session.close();
      this.dropped(session.admin(), session.target().kind());
      return true;
   }

   /**
    * Removes a specific session only if it is still one of the admin's current ones. This is the identity-checked cancel
    * used by the operation-token callbacks: it can never discard a newer draft that replaced the one being cancelled.
    */
   public boolean discard(UUID admin, DraftSession expected) {
      this.lock.lock();
      try {
         if (expected == null || this.getLocked(admin, expected.target().kind()) != expected) {
            return false;
         }

         return this.disconnectLocked(expected);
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

   /** How many live drafts there are, of every admin and kind. */
   public int size() {
      this.lock.lock();
      try {
         this.sweepLocked(this.now());
         int total = 0;
         for (EnumMap<DraftTarget.Kind, DraftSession> mine : this.sessions.values()) {
            total += mine.size();
         }
         return total;
      } finally {
         this.lock.unlock();
      }
   }

   private List<UUID> sweepLocked(long now) {
      List<DraftSession> expired = new ArrayList<>();
      for (EnumMap<DraftTarget.Kind, DraftSession> mine : this.sessions.values()) {
         for (DraftSession session : mine.values()) {
            // A save in flight is never swept; it owns its session until it finishes.
            if (now - session.lastTouch() > this.timeoutMillis && session.state() != DraftSession.State.SAVING) {
               expired.add(session);
            }
         }
      }

      LinkedHashSet<UUID> admins = new LinkedHashSet<>();
      for (DraftSession session : expired) {
         session.close();
         this.removeLocked(session);
         this.dropped(session.admin(), session.target().kind());
         admins.add(session.admin());
      }

      return new ArrayList<>(admins);
   }
}
