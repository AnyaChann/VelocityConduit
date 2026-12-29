# M15c.4, 6, 7 — Draft Survival, Second Tab, Reload While Waiting for the Console: Design Note

**Status:** Design, implemented (verified by `M15cCheck`, jsdom and Chromium against the mock server; not on a real proxy).
**Scope:** [M15 scope](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md), workstream M15c items 4, 6 and 7. Items 1–3 are in [M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md](M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md); item 5 (draft journal) stays in the backlog (decision 3).
**Audience:** Developer, QA, Tech Lead.

No lifetime, permission or file-write rule changes. A draft is still memory-only, one per admin, discarded after 10 idle minutes.

## 1. What the code did

| Fact | Where |
|---|---|
| A draft is discarded after **10 minutes** without a touch (`DraftSessionManager.DEFAULT_TIMEOUT_MILLIS`). `touch` runs when the admin edits through `writableDraft`/`openTrigger`. | `DraftSessionManager`, `EditorBrowser` |
| The page's activity heartbeat (visible tab, input in the last minute, at most every 25 s) called `GET /api/session`. That renews the **browser session and the listener**, but `currentDraft` only reads: it did **not** renew the draft. A person reading Review or typing unsaved text for 10 minutes lost their draft while signed in. | `activityHeartbeat`, `EditorBrowser.currentDraft` |
| The page learns `state.draft` from `/api/session` and does not say how long it will last. | `loadSession` |
| Apply of a draft that needs the console (privileged action, built-in target) mints a code bound to session, actor, source and revision and returns it with a `409`. The page keeps it only in memory (`awaitingConsoleApply`). After a reload the saved route reopened the **ordinary Review**, whose Apply would mint a second code, and nothing noticed that the first one was still waiting. | `WebServer.handleWebApply`, `renderConsoleConfirm`, `loadSession` |
| Two tabs of one browser share one cookie, so one admin and one draft. A change saved in one is a `REVISION_CONFLICT` in the other. | `DraftRoutes`, `GUARDED_ROUTE` |

## 2. Design

### 2.1 Keep an actively used draft alive; say how long it has (item 4)

- **Server.** `DraftSessionManager.remainingMillis(admin)` (read-only) and `EditorBrowser.draftRemainingMillis/keepDraftAlive`. `GET /api/session` adds `timing.draftRemainingMs` only when a draft exists. New `POST /api/draft/touch` (CSRF, browse permission, no body) renews **the caller's own** draft and answers `{draft, draftRemainingMs}`; with no draft it is a no-op.
- **Page.** When a draft is open, the existing activity heartbeat calls `touch` instead of `GET /api/session`. The conditions are unchanged (visible tab, input in the last 60 s, 25 s apart; since 1.13.0 the input itself sends it), so a hidden or abandoned tab never keeps a draft alive, and nothing extends a lifetime beyond what the person is actually doing. **Stay signed in** also touches the draft.
- **Message.** After a sign-in again (the gate was showing), the page says "Your draft for *name* is still open (*N* min left without activity)". *N* is rounded **up** from the server's number (never promising less than it says); an older server that sends none gets the same sentence without the time. A plain reload says nothing.

### 2.2 Second tab (item 6)

Tabs of one browser announce themselves over a same-origin `BroadcastChannel` (`velocityconduit:m15-tabs:v1`): `hello` on start, `here` every 10 s, `bye` on sign-out or `pagehide`. A message is `{v:1, t, id}` with a random 64-bit tab id: no name, text or credential, and nothing goes to the server. A peer is dropped on `bye` or after 150 s without a beat (background timers can be slowed). While at least one other signed-in tab exists the page shows a dismissible note: both tabs share one draft, so a change saved in one can conflict with the other. Dismissal is per tab and lasts until it signs out. Messages that are not exactly well-formed are ignored. No synchronisation is attempted, and without `BroadcastChannel` the feature is off.

Since 1.13.0 `hello` and `here` also say how long the session still lasts (`left`) and when it reaches its limit (`limit`), in milliseconds, so that the clock of a tab that is only looked at goes on with the tab that is used. A tab takes it only from one with the same limit, which is the same sign-in, and only when it is more than it knows.

### 2.3 Reload while waiting for the console (item 7)

- **Server.** `GET /api/draft/pending-apply` answers `{pending:false}` or `{pending:true, code, target, revision, expiresAt, message}`. It returns a code only when the **same browser session** minted it for the **same actor, source and draft revision**, it is unexpired and it needs the console. It reads the code the session was already given (`ApplyCodes.findPending`) and never mints a new one, so it discloses nothing new. Another session of the same admin, another actor, a browse-only session, an edited draft (new revision) and an expired code all answer `pending:false`.
- **Page.** After loading the session with a draft open, the page asks once. If a code is pending it remembers the code (so the heartbeat can ask what became of it, section 2.4) and, when the saved route had Review open, shows the console screen with the same command and a line saying where it comes from, instead of the Review. With no pending code, the saved Review reopens exactly as before.

### 2.4 What became of a code (after 1.12.0)

Up to 1.12.0 the heartbeat took a missing draft for the console's confirmation. A draft is also missing when it ran out, when it was discarded in another tab, or when the kind on screen has none, and the page said "confirmed" each time.

- **Server.** `GET /api/draft/apply-code/<code>` answers `{status, drafts}`, with the reason as text after a failed save. `status` is `waiting` (also while the save runs), `applied`, `failed`, `changed` (the draft is another revision now), `closed` (the draft is gone) or `expired` (the code is, or it is not known to this session). `ApplyCodes` keeps the outcome of a used console code for ten minutes, for the same browser session and actor only. The request renews no draft.
- **Page.** It remembers one code per kind (`state.consoleWaits`), and the heartbeat asks for each. Since 1.13.0 the page asks every 3 seconds by itself while a code waits, as Backups, Import and Presets do. Only `applied` counts as confirmed and drops the recovery copy of typed text. **Save** asks too: while the code waits it shows the command again, otherwise it goes on to a new save.

## 3. Failure model

| Situation | Result |
|---|---|
| `touch` fails with 401 | the existing gate handling, same as the session ping |
| `touch` for an admin whose draft was already discarded | `draft:null`; a code that waited for that draft answers `closed` |
| `pending-apply` request fails | the saved Review reopens (today's behaviour) |
| the code expires or the draft changes while the page was reloading | `pending:false`; the person reviews and applies again |
| `BroadcastChannel` unavailable or throws | no tab warning, nothing else changes |

## 4. Tests

- `M15cCheck`: remaining time (not renewed by reading, renewed by touch, per admin, discarded at the limit); `timing.draftRemainingMs` present only with a draft; `touch` (no draft, with draft, session, CSRF, method, browse-only); `pending-apply` (nothing pending, privileged draft, same code on every read, another session of the same admin sees nothing, an edit makes it stale, the console apply clears it, browse-only).
- jsdom: minutes left (rounding, malformed, none) and the tab message validation.
- Chromium: heartbeat is a touch with a draft, a session ping without, silent when hidden or idle; the survival message after the gate and not after a reload; two tabs warn each other, clear on sign-out, Dismiss sticks; a reload during the console wait shows the same command and no Apply button, a console apply is noticed, and without a code Review reopens; axe on the tab note and the restored console screen.
