package com.bachcter.velocityconduit.editor;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One admin's in-memory draft. The draft owns a detached {@link YamlDocument} parsed from the target file's text; the
 * active configuration's sections are never handed to it, so an edit here cannot mutate what is live.
 *
 * <p>The session is bound to one admin UUID, carries a monotonic {@code revision}, and issues single-use
 * confirmation tokens tied to a revision. A stale or replayed token is rejected, which is what stops an old chat
 * button from confirming an outdated draft (M8a design §1).
 */
public final class DraftSession {
   public enum State {
      EDITING,
      VALIDATED,
      SAVING,
      CLOSED
   }

   /** The outcome of trying to start a save against the current session state. */
   public enum SaveStart {
      /** The session was VALIDATED and carried a fresh confirmation; it is now SAVING. */
      OK,
      /** The session is not validated (edited, already saving, or closed). */
      NOT_VALIDATED,
      /** The confirmation was missing, stale (wrong revision) or already used. */
      STALE
   }

   /** M44b: so many changes can be taken back, as long as they are not more text than this. */
   private static final int MOST_STEPS = 50;
   private static final int MOST_REMEMBERED = 4_000_000;

   private final UUID id = UUID.randomUUID();
   private final UUID admin;
   private final DraftTarget target;
   private volatile YamlDocument document;
   private final String baseText;
   private final boolean restored;
   private final int restoredRevision;
   private final String originalSourceText;
   /** M40d: the file's text as last typed as YAML in Weditor, in the person's own layout; null until then. */
   private String typedText;
   /** {@link #typedText} as the serializer writes it: while the draft reads the same, that text is saved as it is. */
   private String typedDump;
   private final String baseFingerprint;
   private final List<EditOp> operations = new ArrayList<>();
   /** The confirmations this draft handed out and nobody has used yet. */
   private final Set<UUID> issuedTokens = new HashSet<>();
   private State state = State.EDITING;
   private int revision;
   private long lastTouch;
   private UUID cancelToken = UUID.randomUUID();
   /** M44b: what the draft was before each of its latest changes, the newest last, and what was taken back. */
   private final Deque<Past> before = new ArrayDeque<>();
   private final Deque<Past> after = new ArrayDeque<>();
   private YamlDocument base;

   /** The whole text of a draft at one moment. */
   private record Past(String text, String typedText, String typedDump) {
      private int size() {
         return this.text.length() + (this.typedText == null ? 0 : this.typedText.length());
      }
   }

   DraftSession(UUID admin, DraftTarget target, YamlDocument document, String baseFingerprint, long now) {
      this(admin, target, document, baseFingerprint, now, document.dump());
   }

   DraftSession(UUID admin, DraftTarget target, YamlDocument document, String baseFingerprint, long now, String originalSourceText) {
      this(admin, target, document, document.dump(), baseFingerprint, now, originalSourceText, 0, false);
   }

   /**
    * M15c.5: a draft that came back from the journal after a restart. {@code document} is the edited tree and
    * {@code baseText} the normalized text of the file as it was when the draft was opened, so the diff, the
    * "has it changed" test and the revision counter pick up where they stopped. Confirmation tokens are not restored.
    */
   static DraftSession restored(
      UUID admin, DraftTarget target, YamlDocument document, String baseText, String baseFingerprint,
      String originalSourceText, String typedText, int revision, long now
   ) throws Exception {
      DraftSession session = new DraftSession(admin, target, document, baseText, baseFingerprint, now, originalSourceText, revision, true);
      session.typedText = typedText;
      session.typedDump = typedText == null ? null : DraftDocuments.load(typedText).dump();
      return session;
   }

   private DraftSession(
      UUID admin, DraftTarget target, YamlDocument document, String baseText, String baseFingerprint, long now,
      String originalSourceText, int revision, boolean restored
   ) {
      this.admin = admin;
      this.target = target;
      this.document = document;
      this.restored = restored;
      this.restoredRevision = revision;
      this.revision = revision;
      // The normalized dump remains the baseline for the existing semantic diff. The raw source is separate and is
      // used only by YamlSourcePatcher when a save can safely change scalar tokens without rewriting presentation.
      this.baseText = baseText;
      this.originalSourceText = originalSourceText == null ? "" : originalSourceText;
      this.baseFingerprint = baseFingerprint;
      this.lastTouch = now;
   }

   public UUID id() {
      return this.id;
   }

   /** The admin this draft belongs to. A callback from any other player is rejected. */
   public UUID admin() {
      return this.admin;
   }

   public DraftTarget target() {
      return this.target;
   }

   /** The detached draft tree. Mutating it does not touch the active configuration. */
   public YamlDocument document() {
      return this.document;
   }

   /** SHA-256 of the target file when the draft was opened, or null for a not-yet-existing file. */
   public String baseFingerprint() {
      return this.baseFingerprint;
   }

   /**
    * The normalized serialization of the detached draft when it was opened, before any edit. Used by the existing
    * diff view; it is not a byte-faithful source snapshot. Use originalSourceText() for the original presentation.
    */
   public String baseText() {
      return this.baseText;
   }

   /** Original UTF-8 source text captured when the draft opened; never used as the authoritative config tree. */
   public String originalSourceText() {
      return this.originalSourceText;
   }

   /** M15c.5: whether this draft was brought back from the journal after a restart and has not been edited since. */
   public synchronized boolean restored() {
      return this.restored && this.revision == this.restoredRevision;
   }

   /** A consistent copy of everything the journal stores, taken under the session's monitor. */
   public record Snapshot(
      UUID sessionId, UUID admin, DraftTarget target, String baseFingerprint, String baseText, String originalSourceText,
      String typedText, String draftText, int revision, boolean changed, State state
   ) {
   }

   public synchronized Snapshot snapshot() {
      return new Snapshot(
         this.id, this.admin, this.target, this.baseFingerprint, this.baseText, this.originalSourceText,
         this.typedText, this.document.dump(), this.revision, this.changed(), this.state
      );
   }

   public synchronized State state() {
      return this.state;
   }

   public synchronized int revision() {
      return this.revision;
   }

   public synchronized long lastTouch() {
      return this.lastTouch;
   }

   private int changedAtRevision = -1;
   private boolean changedAtThatRevision;

   /**
    * Whether the draft differs from the file it was opened from. Operations alone do not say so: an edit can set a value
    * to what it already was, or a later edit can undo an earlier one. Only a draft that changed something is a pending
    * draft; one that did not is released instead of being offered for review and apply.
    */
   public synchronized boolean changed() {
      if (this.operations.isEmpty() && this.typedText == null && !this.restored) {
         return false;
      }

      if (this.changedAtRevision != this.revision) {
         // typed text can differ in nothing but its comments or its layout, and that is a change of the file as well
         this.changedAtThatRevision = this.typedText != null ? !this.textToSave().equals(this.originalSourceText) : !this.baseText.equals(this.document.dump());
         this.changedAtRevision = this.revision;
      }

      return this.changedAtThatRevision;
   }

   public synchronized List<EditOp> operations() {
      return List.copyOf(this.operations);
   }

   /**
    * The token a Cancel callback must carry to discard this draft revision. It is rotated on every edit, so a Cancel
    * button rendered before a change can no longer discard the newer draft (issue #7 item 1).
    */
   public synchronized UUID cancelToken() {
      return this.cancelToken;
   }

   /** Whether {@code token} is the current cancel token; a null or stale token is refused. */
   public synchronized boolean acceptsCancel(UUID token) {
      return token != null && token.equals(this.cancelToken);
   }

   /** Applies an edit and moves the session back to EDITING; a prior validation is no longer valid. */
   public synchronized void edit(EditOp op, long now) {
      Past past = this.now();
      op.apply(this.document);
      this.remember(past);
      this.operations.add(op);
      this.state = State.EDITING;
      this.revision++;
      this.cancelToken = UUID.randomUUID();
      this.lastTouch = now;
   }

   /**
    * Applies one logical batch of edits as a single atomic Draft commit.
    *
    * <p>The batch is first run against a detached working copy of the draft document. If any operation is rejected or
    * throws, the working copy is discarded and the draft document, operation history, revision, state and cancel token
    * are left exactly as they were. If the batch leaves the document semantically unchanged, nothing is committed and
    * the revision is not incremented. Otherwise the whole batch is recorded once, the revision is incremented exactly
    * once, the cancel token is rotated once and the prior validation is invalidated once.
    *
    * <p>Callers must use this instead of repeated {@link #edit} calls when one form submission emits several
    * operations; looping over {@code edit} would revision, rotate tokens and invalidate validation per operation.
    *
    * @param ops the operations of one logical mutation, applied in order
    * @param now the current time in milliseconds
    * @return {@code true} when the draft changed and the revision advanced; {@code false} for an empty or no-op batch
    * @throws RuntimeException the operation's own failure; the draft is unchanged
    */
   public synchronized boolean editBatch(List<EditOp> ops, long now) {
      if (ops == null || ops.isEmpty()) {
         return false;
      }

      List<EditOp> batch = List.copyOf(ops);
      String before = this.document.dump();
      YamlDocument working;
      try {
         working = DraftDocuments.load(before);
      } catch (Exception e) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("diag.draftSession.couldPrepareWorkingCopyDraft"), e);
      }

      for (EditOp op : batch) {
         op.apply(working);
      }

      if (before.equals(working.dump())) {
         this.lastTouch = now;
         return false;
      }

      // The identical operations just succeeded against an identical copy, so applying them to the live document
      // cannot fail halfway; the draft is only mutated once the whole batch is known to be good.
      this.remember(new Past(before, this.typedText, this.typedDump));
      for (EditOp op : batch) {
         op.apply(this.document);
      }

      this.operations.addAll(batch);
      this.state = State.EDITING;
      this.revision++;
      this.cancelToken = UUID.randomUUID();
      this.lastTouch = now;
      return true;
   }

   /**
    * The text a save writes. It keeps the layout of the file, or the one typed in Weditor: changed values are put in
    * place; after a change of structure only the definitions that changed are written anew; the last resort is the whole
    * document as the serializer writes it.
    */
   public synchronized String textToSave() {
      String layout = this.typedText != null ? this.typedText : this.originalSourceText;
      String serialized = this.document.dump();
      // the serializer writes some values otherwise than people do (1.10, 0x1F): what nobody changed stays as it was written
      if (!layout.isEmpty() && serialized.equals(this.typedText != null ? this.typedDump : this.baseText)) return layout;
      return YamlSourcePatcher.preserveScalarEdits(layout, serialized)
         .or(() -> YamlSourcePatcher.preserveDefinitions(layout, serialized, this.target.kind().directory()))
         .orElse(serialized);
   }

   /** M40d: whether text of this draft was typed as YAML. */
   public synchronized boolean typed() {
      return this.typedText != null;
   }

   /**
    * M40d: takes the file's whole new text, in which a person typed one definition anew, as one edit of this draft.
    * {@code document} is that text as read. Returns whether the draft changed.
    */
   synchronized boolean retype(String text, YamlDocument document, long now) {
      this.lastTouch = now;
      if (text.equals(this.textToSave())) return false;
      this.remember(this.now());
      this.typedText = text;
      this.typedDump = document.dump();
      this.document = document;
      this.state = State.EDITING;
      this.revision++;
      this.cancelToken = UUID.randomUUID();
      return true;
   }

   // ---- M44b: undo ------------------------------------------------------------------------------------

   private Past now() {
      return new Past(this.document.dump(), this.typedText, this.typedDump);
   }

   private void remember(Past past) {
      this.after.clear();
      push(this.before, past);
   }

   private static void push(Deque<Past> pasts, Past past) {
      pasts.addLast(past);
      long size = 0;
      for (Past one : pasts) {
         size += one.size();
      }
      while (pasts.size() > 1 && (pasts.size() > MOST_STEPS || size > MOST_REMEMBERED)) {
         size -= pasts.removeFirst().size();
      }
   }

   public synchronized boolean canUndo() {
      return !this.before.isEmpty();
   }

   public synchronized boolean canRedo() {
      return !this.after.isEmpty();
   }

   /** So many changes can be taken back one by one. */
   public synchronized int steps() {
      return this.before.size();
   }

   /** Takes the last change back; false when there is none left to take back. It is a new revision: what was validated or confirmed before counts no more. */
   public synchronized boolean undo(long now) throws Exception {
      return this.step(this.before, this.after, now);
   }

   /** Puts back what {@link #undo} took. */
   public synchronized boolean redo(long now) throws Exception {
      return this.step(this.after, this.before, now);
   }

   private boolean step(Deque<Past> from, Deque<Past> to, long now) throws Exception {
      this.lastTouch = now;
      Past here = this.now();
      while (!from.isEmpty()) {
         Past past = from.peekLast();
         if (past.equals(here)) {
            from.removeLast(); // a change that changed nothing
            continue;
         }

         YamlDocument read = DraftDocuments.load(past.text());
         from.removeLast();
         push(to, here);
         this.document = read;
         this.typedText = past.typedText();
         this.typedDump = past.typedDump();
         this.state = State.EDITING;
         this.revision++;
         this.cancelToken = UUID.randomUUID();
         return true;
      }

      return false;
   }

   /** The file as it was when the draft was opened, to compare with; null when it cannot be read. Not to be changed. */
   synchronized YamlDocument base() {
      if (this.base == null) {
         try {
            this.base = DraftDocuments.load(this.baseText);
         } catch (Exception unreadable) {
            return null;
         }
      }

      return this.base;
   }

   /** Convenience for {@link EditOp#set(String, Object)}. */
   public void set(String route, Object value, long now) {
      this.edit(EditOp.set(route, value), now);
   }

   /** Convenience for {@link EditOp#remove(String)}. */
   public void remove(String route, long now) {
      this.edit(EditOp.remove(route), now);
   }

   public synchronized void markValidated(long now) {
      this.state = State.VALIDATED;
      this.lastTouch = now;
   }

   public synchronized void markSaving(long now) {
      this.state = State.SAVING;
      this.lastTouch = now;
   }

   public synchronized void close() {
      this.state = State.CLOSED;
   }

   /** A save attempt failed without changing the draft; it goes back to EDITING so the admin can fix or cancel it. */
   public synchronized void markFailed(long now) {
      this.state = State.EDITING;
      this.lastTouch = now;
   }

   public synchronized void touch(long now) {
      this.lastTouch = now;
   }

   /** A fresh single-use confirmation bound to the current revision. */
   public synchronized Confirmation newConfirmation() {
      Confirmation confirmation = new Confirmation(this.revision, UUID.randomUUID());
      this.issuedTokens.add(confirmation.token());
      return confirmation;
   }

   /**
    * Whether this very draft handed out the confirmation, for the revision it has now, and nobody has used it. Another
    * draft of the same file can have the same revision number, so the number alone proves nothing.
    */
   public synchronized boolean awaits(Confirmation confirmation) {
      return confirmation != null && confirmation.revision() == this.revision && this.issuedTokens.contains(confirmation.token());
   }

   /**
    * Accepts a confirmation only if this draft issued it for the current revision and it has not been used before. A
    * token for an older revision is stale (the draft changed since the button was rendered) and is rejected.
    */
   public synchronized boolean accept(Confirmation confirmation) {
      return this.awaits(confirmation) && this.issuedTokens.remove(confirmation.token());
   }

   /**
    * Atomically begins a save: verifies the session is VALIDATED, consumes the confirmation and moves the session to
    * SAVING in one critical section. A concurrent Cancel/disconnect or a second Confirm cannot slip between the state
    * check and the state change (issue #7 item 4).
    */
   public synchronized SaveStart beginSave(Confirmation confirmation, long now) {
      if (this.state != State.VALIDATED) {
         return SaveStart.NOT_VALIDATED;
      }

      if (!this.accept(confirmation)) {
         return SaveStart.STALE;
      }

      this.state = State.SAVING;
      this.lastTouch = now;
      return SaveStart.OK;
   }

   /** A single-use confirm token for a specific draft revision. */
   public record Confirmation(int revision, UUID token) {
   }
}
