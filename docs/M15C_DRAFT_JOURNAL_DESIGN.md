# M15c.5 — Draft Journal: Design Note

**Status:** Design, implemented (verified by `M15c5Check`, jsdom and Chromium against the mock server; not on a real proxy).
**Scope:** [M15 scope](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md), M15c item 5. Decision 3 kept it out of M15 ("drafts stay memory-only"); the owner then asked for it. This note records what was built and how it keeps the reasons for the old rule.
**Audience:** Developer, QA, Tech Lead.

## 1. What actually loses a draft today

Corrected from the scope's assumption: **stopping the web listener does not discard a draft.** `WebServer.stop()` clears web sessions, apply codes and pending import/delete/restore state, not the `DraftSessionManager`. A draft is lost when (a) it is idle for 10 minutes, (b) its player disconnects, (c) the proxy restarts, (d) it is applied or discarded. The journal addresses (c) only; it deliberately does not change (a), (b) or (d).

## 2. Design

- **Opt-in.** `editor.drafts.journal: false` by default. Off means no folder, no file, no read; leftovers are deleted on the next pass. Only an explicit `true` turns it on.
- **Since M40f** the entries are in `.internal/state.db`, under `drafts/<admin-uuid>.commands` and `.triggers`, with the same content and the same checks when they are read. What follows describes the files used up to 1.10; those are taken over.
- **Where and what.** `plugins/velocityconduit/.editor-drafts/<admin-uuid>.json`, one file per admin: the target (kind, name, file name, two flags), the fingerprint the draft was opened against, the revision, the text of the file as opened, the original source text and the edited text. Written to a temp file then moved atomically; owner-only permissions where the file system has them. Never any session, cookie, CSRF value, confirmation token or apply code.
- **When written.** A pass every 5 seconds (`DraftJournal.tick`) writes drafts whose `(session, revision)` changed and that actually change their file; deletes the file of any admin with no live changed draft. A crash can lose the last few seconds of edits. On an orderly shutdown (`ProxyShutdownEvent`, first thing) `flushAndFreeze` writes everything at once and from then on nothing can be deleted, so the disconnects that follow a shutdown do not erase the journal.
- **When removed.** `DraftSessionManager` tells the journal whenever a draft leaves memory for good (discard, disconnect, idle sweep, released-because-unchanged) and after a successful save; the next pass deletes the file. A draft edited back to its original text is removed even while still open.
- **Restore.** At startup, only when the journal is on, each file is validated strictly and put back as an ordinary draft in state EDITING at its old revision, with a fresh 10-minute idle window. Confirmation tokens are not restored. `GET /api/draft` and the session view carry `restored: true` until the next edit, and Weditor says "restored after the proxy restarted; review it before applying". An admin who already has a live draft is never overwritten.
- **Rejected without reading further (and the file deleted):** not JSON; another version; an `actor` that is not the file's name; a kind other than COMMAND/TRIGGER; a name with a control character, `/` or `\`; a file name that is not a plain `*.yml`/`*.yaml` basename or that resolves outside `commands/`/`triggers/`; text over 1 MiB each or a file over 4 MiB; a negative revision; unreadable YAML; older than 24 hours or dated more than an hour in the future. Files not named `<uuid>.json` are left alone; symbolic links are not followed.

## 3. Why the old rule's reasons still hold

| Reason for "memory-only" | How it is kept |
|---|---|
| Unapproved (possibly privileged) content should not linger on disk | Off by default; owner-only file; deleted when the draft ends, after 24 hours at most, and when the setting is turned off. Anyone who can read the plugin folder can already read the live config. |
| A restored draft must not bypass a check | It is a normal draft: review, validation, permission re-check (privileged still needs the permission and the console confirmation), and the writer refuses it if the file changed since (fingerprint). Tested: a hand edit made while the proxy was down is untouched and the save is refused. |
| Stale state must not surprise | 24 h cap; fresh idle window; the restored flag and the toast tell the person what it is. |
| A bad file must not break startup | Every entry is validated in isolation; failure deletes that entry and logs one warning (`log.draftJournal.*`). |

## 4. Known limits

- Not crash-proof: up to about 5 seconds of edits are lost on a hard crash. A draft that is mid-save is written on the next pass.
- If Velocity disconnects players before delivering `ProxyShutdownEvent`, players' drafts are already gone from the journal and only console drafts (never disconnected) survive. Not verified on a real proxy.
- Players' drafts are keyed by their UUID: they come back when that player is online within 10 minutes of the restart, otherwise they idle out.
- The chat editor shows a restored draft through the usual `editor drafts` / review screens without a special banner.

## 5. Tests

`M15c5Check`: off writes nothing and clears leftovers; a changed draft is written (fields, no secrets, owner-only, no temp file), an unchanged one is not; restart brings it back (text, revision, base fingerprint, diff baseline, flag), saves through the normal path and leaves no entry; a file that changed meanwhile refuses the save; every way a draft ends removes its entry; 12 kinds of hostile entry, old entries, odd file names, a symbolic link and a live draft are handled; shutdown flush and freeze; the web view flags a restored draft, a listener restart keeps the draft. Chromium: the restored notice appears once and not after an edit.
