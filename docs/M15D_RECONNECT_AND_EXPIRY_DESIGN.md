# M15d.1–2 — Reconnect Gate and Expiry Warning: Design Note

**Status:** Design, implemented (verified by jsdom and Chromium against the mock server and by `M15dCheck`, not on a real proxy).
**Scope:** [M15 scope](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md), workstream M15d items 1 and 2; decisions 1 and 4 (build first; keep the 10 min / 15 min lifetimes and solve it with a warning and a reconnect gate).
**Builds on:** [M10b web sessions](M10B_WEB_SESSIONS.md), [M10e hardening](M10E_HARDENING.md), the M10 workspace snapshot in `app.js`.
**Audience:** Developer, QA, Tech Lead.

## 1. What actually happens today

Read from the current code, so the design fixes the real cases and not imagined ones.

| Fact | Where |
|---|---|
| Every authenticated API request renews the browser session (`findAndRenew`: now + `session-ttl`, never past `createdAt` + 8 h) **and** refreshes the listener idle clock (`touchActivity`). | `WebServer.sessionFromCookie`, `handleApi` |
| `/api/health`, `/api/help`, static files and the redeem call do not renew anything. | `WebServer.handleApi` order |
| The browser heartbeat (`GET /api/session`) fires only within 60 s of real input, at most every 25 s, and not while the tab is hidden. (Up to 1.12.1. It went on for that minute by a timer, so the clock went back up while nobody did anything. Since 1.13.0 the input itself sends it, and nothing is sent later.) | `activityHeartbeat`, `installActivityHeartbeat` |
| Returning to a hidden tab sends one immediate ping, which renews the session if it is still alive. | `visibilitychange` handler |
| `WebSessions` is built **once at plugin start** with the TTL from config. `WebServer.config()` is live and re-read on reload. The two can disagree after a reload. | `VelocityConduit.java`, `WebServer` |
| A 401 shows the gate with "Your session expired. Run /velocityconduit weditor again." The gate has a Retry button only for network errors; there is no input. | `gateT("gate.expired")` |
| The saved workspace snapshot (`sessionStorage`) is **kept** on a 401 and cleared only by an explicit sign-out. So the data needed to resume is already there. | `saveWorkspace` / `logout` |
| A link opened from chat usually opens a **new tab**. `sessionStorage` is per tab, so the new tab starts at the default view and the old tab keeps showing a stale gate. | browser behaviour |
| The cookie is shared by all tabs of the origin, and `GET /api/session` returns the CSRF token, so a second tab can already adopt a valid session. | `loadSession` |
| The draft is keyed to the admin's UUID, not to the browser session, so re-pairing the same admin returns the draft while it is within its own 10 min idle window. | `DraftSessionManager` |
| A one-time apply code is bound to the browser session that issued it (`webSessionId`). If that session has expired, the code is refused. | `WebServer.apply` |

**Who is really signed out?** An active user is never signed out: input pings the server about every 25 s. The people who lose the session are those who leave a **visible** tab with **no input** for about 8–10 minutes (reading a long diff or the Wiki, watching the game on another monitor) and anyone who reaches the 8-hour cap. A tab that is hidden then shown again is mostly rescued by the immediate ping. This makes the warning rare, which is why it can be a visible banner without becoming noise.

## 2. Goals and non-goals

**Goals**

1. When the session is about to end for lack of activity, say so ahead of time and let the person keep it alive with one click.
2. When the session has ended, tell the person exactly what to do, and let them continue **in the same tab, in the same place** by pasting the new link.
3. Notice when another tab has already signed in again and resume without any action.

**Non-goals** (each is a separate M15 item or a decision already made)

- No change to `session-ttl`, `idle-timeout`, the 8-hour cap, the 60-second heartbeat window (gone since 1.13.0, see section 1) or the hidden-tab rule: a background tab still must not keep the listener alive (decision 4).
- No automatic retry/backoff for an unreachable server (M15d.7), no start-failure diagnosis or connection check (M15d.3–4), no `[Copy link]` in chat (M15d.5), no short pairing code (deferred).
- No new route, no new write path, nothing stored on the server, no credentials in browser storage.
- Recovery of unsaved typed text is M15c.2. This note only guarantees that the reconnect path is **not worse** than today (section 5.4); full preservation depends on M15c.2.

## 3. Server design (M15d.2 data)

### 3.1 A `timing` object on `GET /api/session`

Add one field to the session view (`WebServer.handleSessionView`). It is computed **after** the request has renewed the session and the listener, so it describes the state the client now holds.

```json
"timing": {
  "sessionTtlMs": 600000,
  "idleTimeoutMs": 900000,
  "sessionRemainingMs": 600000,
  "idleRemainingMs": 900000,
  "hardRemainingMs": 28740000
}
```

| Field | Source | Meaning |
|---|---|---|
| `sessionTtlMs` | new `WebSessions.sessionTtlMillis()` | The renewal window the sessions **actually** use (not `config()`, which can differ after a reload). |
| `idleTimeoutMs` | `config().idleTimeoutMillis()` | Listener auto-stop window (the watchdog reads the live config, so this is the value that applies). |
| `sessionRemainingMs` | new `WebSessions.remainingMillis(session)` | `expiresAt - now` on the sessions' own clock. |
| `idleRemainingMs` | existing `idleMillisRemaining()` | Time to listener auto-stop. |
| `hardRemainingMs` | new `WebSessions.hardRemainingMillis(session)` | `createdAt + maxLifetime - now`; renewal can never extend past this. |

All values are non-negative integers in milliseconds. They are relative durations, so the client needs no clock agreement with the server. A different clock supplier in `WebServer` and `WebSessions` (as in tests) cannot skew them, because each value is computed from the clock of the object that owns the deadline.

`WebSessions` gains three read-only accessors (`sessionTtlMillis`, `remainingMillis`, `hardRemainingMillis`). `findAndRenew`, `find`, `redeem`, `touchActivity`, the watchdog and the idle logic are **unchanged**.

### 3.2 Why not more

- **Headers on every response** would give the client ground truth after each call, but needs session context inside the shared `send(...)` and touches every response path. The client can derive the same thing (section 4.1) and resynchronise on the next `/api/session`.
- **Server push (SSE/WebSocket)** adds a long-lived connection to a JDK `HttpServer` with a four-thread pool and changes what "idle" means. Rejected.
- **A new endpoint.** `/api/session` already exists, already authenticates, and is already the heartbeat and the "Stay signed in" call.

### 3.3 Security and privacy

- The object appears only in an authenticated, same-origin, Host-checked response. Unauthenticated calls still get the generic 401; `/api/health` is unchanged and carries no timing.
- The values are operator-chosen lifetimes and elapsed time. They reveal nothing about other sessions, tokens or drafts.
- No request carries a new input, so there is nothing new to validate, rate-limit or CSRF-protect.

## 4. Client design

All client code lives in one clearly delimited block of `app.js`, not a new file. A second script would need a new case in `WebServer.handleStatic` (it serves an explicit allow-list: `/index.html`, `/app.js`, `/style.css`, language files) and changes to the jsdom harness, which evaluates `app.js` alone. If M15c adds more session-related code, extracting a module then is a separate, mechanical change.

### 4.1 Deadline model (M15d.2)

State, set from every `/api/session` response and nudged by other calls:

```
sessionClock = { ttl, idle, hardAt, lastRenewAt }   // all in client performance.now() ms
window  = min(ttl, idle)                            // both are renewed by the same request
softEnd = lastRenewAt + window
endsAt  = min(softEnd, hardAt)
binding = hardAt <= softEnd ? "limit" : (idle < ttl ? "listener" : "session")
extendable = binding !== "limit"
```

- On a `/api/session` response: `lastRenewAt = requestStart`, `ttl/idle` from the body, `hardAt = requestStart + hardRemainingMs`. Using the time the request **started** (not when the response arrived) is conservative: the server renewed at some point after the request began, so the client never believes it has more time than it has.
- On any other successful authenticated `rawApi` response: `lastRenewAt = requestStart` (they all renew server-side). Skip list: `/api/health`, `/api/help`, `/api/session/redeem`, `/api/session/logout`.
- **Drift is safe.** A console `weditor apply` refreshes the listener but not the session, so the client may warn a little early. A warning is cheap; **Stay signed in** resynchronises everything from the server.
- If the response has no `timing` (older server), the feature switches itself off silently and today's behaviour remains.

**Timer mechanics.** One `setTimeout` is scheduled for `endsAt - WARN_MS` (`WARN_MS = 120000`) and rescheduled on every renewal. While the user is active the timer is reset constantly and never fires. A 1 s interval runs only while the banner is visible and the tab is visible. Nothing runs while the tab is hidden; on return the existing `visibilitychange` ping resolves the truth and the banner is re-evaluated from its response (a session that ended while away goes to the gate through the normal 401 path).

### 4.2 Expiry banner

A sticky `#session-banner` under the offline banner (`syncBannerOffset` sums both heights into `--banner-h`). It appears when `endsAt - now <= WARN_MS` and hides itself as soon as a renewal moves the deadline out (the heartbeat does this on any input).

| `binding` | Text | Controls |
|---|---|---|
| `session` | "Your Weditor session ends in {time} because of inactivity." | **Stay signed in** |
| `listener` | "The web editor will close in {time} without activity." | **Stay signed in** |
| `limit` | "This sign-in reaches its time limit in {time}. Your draft stays open on the server for a short while." | **Sign in again** (opens the reconnect form, section 4.3), **Copy command** |

- **Stay signed in** calls `api("/api/session")`, applies the new `timing`, hides the banner and announces "Session extended". 401 → gate. Network error → the banner shows "Could not reach the server" with the button still available.
- **Accessibility.** The countdown digits are `aria-hidden` and tick every second. The live region (`role="status"`, polite) holds a static sentence and is updated only at 2 min, 1 min and 30 s, so a screen reader is not read a number every second. The banner is keyboard reachable and passes the existing axe-core check.
- Not used: changing the document title, the Notifications API (permission prompt) or sound.

### 4.3 Reconnect gate (M15d.1)

The same component, `buildReconnectForm()`, is mounted in the gate and, on demand, in the banner's `limit` case.

**When it appears.** The gate gets the form for these messages: `gate.expired`, `gate.signedOut`, `gate.signedOutNew`, `gate.invalidLink`, `gate.malformed`, `gate.tooMany` and the first-visit `gate.hint`. It does **not** appear for `gate.unreachable` (server down: Retry only), `gate.badHost` (a pasted link cannot fix a Host mismatch) or `gate.unreadable`.

**Layout.**

```
Your session ended.
Run this in the proxy, then paste the new link below to continue where you left off.

  /velocityconduit weditor                [Copy command]

  Paste the new link
  [__________________________________]     [Continue]
  Tip: pasting here keeps your place. Opening the link in a new tab starts at the Commands list.
```

**Parsing (`parsePairingInput`).** Client-side only, no network until it succeeds:

| Pasted text | Result |
|---|---|
| `http://host:38123/#pair=<token>` (the printed link, any host) | token |
| `#pair=<token>` or `pair=<token>` | token |
| `<token>` alone (`[A-Za-z0-9_-]{8,128}`) | token |
| leading/trailing spaces, line breaks, a trailing `.` or `)` from a chat line | trimmed, then as above |
| empty, other text, an obviously truncated token | inline error, nothing sent |

The host in a pasted link is ignored; the token is always POSTed to **this** origin. The token charset and the 8–128 length window are permissive on purpose: the server decides validity and answers generically, so the client never needs to know the token's exact length.

**Flow.**

1. `Continue`, Enter, or a paste that parses cleanly submits. The field is cleared and disabled the moment it is submitted so the token does not stay in the DOM or an autofill history.
2. `redeem` is split in two: `redeemToken(token)` (returns a promise and does the POST and `csrf` handling) and the existing boot wrapper that maps errors to gate messages. The reconnect form uses `redeemToken` and shows errors **inline**, keeping the form open.
3. On success: `loadSession()`, which already restores the workspace snapshot (kind, selection, query, Wiki/Review/Configs/Backups route, scroll) and the server draft. A toast says "Signed in again."
4. Error mapping: 401 → "That link is invalid, expired or already used. Run the command again." · 429 → "Too many attempts. Wait a minute." · `unexpected Host header` → the existing bad-host gate · network → "Cannot reach the server" with a retry.
5. Field attributes: `type="text"`, `autocomplete="off"`, `autocapitalize="off"`, `spellcheck="false"`, `inputmode="url"`. `type="password"` was rejected: it blocks verifying a paste and triggers password-manager prompts, while the same token is already printed in clear in the console.
6. Tokens are never logged, never put in the URL by this code, and never stored. A failed parse writes nothing to the console.

**Resume when another tab signed in.** On `focus` and `visibilitychange → visible`, **only while a resumable gate is showing**, the page calls `GET /api/session` once. A 200 means the shared cookie is valid again (typically the link was opened in a new tab): call `loadSession()` and continue from this tab's own snapshot. A 401 changes nothing. There is no timer; this costs one request per return to the tab and never runs while the person is signed in. An authenticated request that is not signed in gets a 401 and does not refresh the idle clock.

**Pending apply code.** If the person was waiting to confirm an apply in the console and the session ended first, the code is dead (it is bound to the old session). After re-pairing, the draft is back (it belongs to the admin) and the Review screen mints a fresh code on Apply. `loadSession` already resets `awaitingConsoleApply`, so no stale "waiting for the console" state is shown. This is documented in the Wiki page and covered by a check (section 7).

### 4.4 Text and i18n

New keys in both `lang/en.yml` and `lang/vi.yml` (the project convention), under `gate.reconnect.*` and `session.expiry.*`. Existing `gate.*` texts keep their keys; `gate.expired` is reworded to point at the form.

| Key | English | Vietnamese (proposed) |
|---|---|---|
| `gate.expired` | "Your session ended. Run the command below, then paste the new link to continue where you left off." | "Phiên đã kết thúc. Chạy lệnh bên dưới, rồi dán link mới để tiếp tục đúng chỗ đang làm." |
| `gate.reconnect.command` | "Run in the proxy:" | "Chạy trong proxy:" |
| `gate.reconnect.copy` | "Copy command" | "Sao chép lệnh" |
| `gate.reconnect.pasteLabel` | "Paste the new link" | "Dán link mới" |
| `gate.reconnect.continue` | "Continue" | "Tiếp tục" |
| `gate.reconnect.tip` | "Pasting here keeps your place. Opening the link in a new tab starts at the Commands list." | "Dán ở đây sẽ giữ nguyên vị trí. Mở link ở tab mới sẽ bắt đầu từ danh sách Commands." |
| `gate.reconnect.invalidInput` | "That does not look like a Weditor link. Paste the whole link the command printed." | "Nội dung này không giống link Weditor. Hãy dán toàn bộ link mà lệnh đã in ra." |
| `gate.reconnect.working` | "Signing in…" | "Đang đăng nhập…" |
| `gate.reconnect.success` | "Signed in again." | "Đã đăng nhập lại." |
| `session.expiry.session` | "Your Weditor session ends in {time} because of inactivity." | "Phiên Weditor sẽ kết thúc sau {time} vì không có hoạt động." |
| `session.expiry.listener` | "The web editor will close in {time} without activity." | "Weditor sẽ đóng sau {time} nếu không có hoạt động." |
| `session.expiry.limit` | "This sign-in reaches its time limit in {time}. Your draft stays open on the server for a short while." | "Phiên đăng nhập này sắp đạt giới hạn thời gian sau {time}. Bản nháp vẫn được giữ trên server trong một thời gian ngắn." |
| `session.expiry.stay` | "Stay signed in" | "Giữ đăng nhập" |
| `session.expiry.signInAgain` | "Sign in again" | "Đăng nhập lại" |
| `session.expiry.extended` | "Session extended." | "Đã gia hạn phiên." |
| `session.expiry.unreachable` | "Could not reach the server." | "Không kết nối được tới server." |

The command text (`/velocityconduit weditor`) is not translated. A language switch re-renders the gate and the banner from state (the existing `setLocale` path already re-shows a gate by key).

## 5. Behaviour contracts

### 5.1 Unchanged
Lifetimes and defaults; renewal rules; hidden-tab rule; single-use 5-minute pairing token; redeem rate limit (10 per minute per key); CSRF/Origin/Host checks; cookie attributes; the workspace snapshot format and its "no credentials, no draft content" rule.

### 5.2 Version skew
Additive JSON field and an additive UI. A new page against a server without `timing` shows no banner. An old page ignores the field. Plugin and page ship in one jar, so this is only a safety net.

### 5.3 Failure modes

| Situation | Result |
|---|---|
| Listener restarted or stopped | All sessions are cleared; the next call is a 401 or a network error. No warning is possible. The gate (or Retry) appears; the draft is still on the server. |
| Hard cap reached | `limit` banner two minutes ahead; the gate afterwards; draft kept. |
| Clock jump on the client | Uses `performance.now()` (monotonic); a wall-clock change cannot fire or hide the banner. |
| Two tabs | Each tab runs its own deadline from its own calls; the shared cookie means the other tab's activity renews both. The tab that is idle warns early at worst. |

### 5.4 Unsaved text on the gate round trip

Today, after expiry, a person re-pairs through a new tab and loses any typed-but-unsaved text. Reading the code shows the same-tab path is **not** harmless either: `gate()` only hides `#workspace`, so the dirty controls are still in the DOM, but `loadSession` sets `state.selected = null` and re-selects the saved definition through `select()` → `guardUnsaved`. With a dirty control present that raises the "Discard unsaved input?" dialog in the middle of signing back in, and choosing "Keep editing" leaves the old detail on screen with nothing selected. The existing in-place preservation (`inPlace` in `loadDetail`) is only reached when the saved definition is not in the filtered list.

So the reconnect form must not rely on the DOM surviving. The rule, specified and implemented in [M15c.1–2](M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md) (section 6) and shipped together with this note's work:

1. The recovery record is written continuously and flushed when the gate appears.
2. On `loadSession` after a re-pair or a focus-resume, dirty markers are discarded **before** the definition is re-selected, so no stray dialog appears.
3. The definition renders and offers **Restore / Discard** for the typed text, as after a reload.

Until M15c.2 exists, M15d.1 must not claim to preserve typed text. It still removes the dialog problem by discarding the dirty state in step 2 only when a recovery record has been written; without M15c.2 the behaviour stays as today (the dialog), which is no worse.

## 6. Files (best estimate)

| File | Change |
|---|---|
| `web/WebSessions.java` | +3 read-only accessors |
| `web/WebServer.java` | `handleSessionView`: add `timing` |
| `resources/web/app.js` | one delimited block: `sessionClock`, banner, `parsePairingInput`, `buildReconnectForm`, `redeemToken` split, focus-resume; hook points in `loadSession`, `rawApi`, `gate`, `syncBannerOffset` |
| `resources/web/index.html` | `#session-banner` container |
| `resources/web/style.css` | banner and reconnect form styles (both themes, narrow screens) |
| `resources/lang/en.yml`, `vi.yml` | keys in section 4.4 |
| `resources/web/mock-server.js` | `timing` in `/api/session`; a `short` mode with a 20 s window; accept a second dev token of at least 8 characters so the paste path can be exercised |
| `docs/wiki/en|vi` (signing in / troubleshooting page) | short "Session ended" section |
| `tools/check/M15dCheck.java` (+ run.sh / run.ps1) | new check, **registered in both runners** (the M12d integration lesson) |

## 7. Test plan

**`M15dCheck` (pure logic + loopback HTTP, injected clock)**
- `timing` present and correct right after redeem and after a renewal; values are non-negative integers.
- `sessionTtlMs` comes from `WebSessions`, not from `config()` (build sessions with one TTL and config with another; the field follows the sessions).
- `hardRemainingMs` shrinks with time and `sessionRemainingMs` stops growing past the cap.
- `idleRemainingMs` follows `idleMillisRemaining()`; an unauthenticated call returns 401 without `timing` and without refreshing the idle clock; `/api/health` has no `timing`.
- Redeem, renewal, idle stop and revocation behave exactly as `M10bCheck`/`M10eCheck` assert (the existing suites must pass unchanged).

**jsdom (`web-validation-runtime.cjs` style)**
- `parsePairingInput`: the table in section 4.3, plus adversarial input (very long text, control characters, `javascript:` strings, a token embedded in a longer sentence).
- Deadline model: `binding` and `extendable` for each of the three cases; request-start base; skip list; no `timing` → feature off.

**Chromium + axe-core (mock server)**
- `short` mode: the banner appears at the threshold, ticks, **Stay signed in** hides it, input hides it, the `limit` variant shows Sign in again and Copy command.
- `expire` mode: 401 → gate with the form; paste of the full link, of a bare token and of garbage; success restores kind, selection, search text, Review/Configs/Backups route and scroll.
- Typed-but-unsaved text on the gate round trip: with M15c.2, no discard dialog and a Restore offer; before M15c.2, today's behaviour (section 5.4).
- Focus-resume: sign in from a second tab, return to the first, it resumes without input.
- Pending apply code: expire during "waiting for the console", re-pair, the draft is present and Apply issues a new code.
- Both themes, narrow width, keyboard-only use, axe: no new violations.

**Real proxy (reported separately from the automated results)**
- Leave a visible tab untouched for ~8 minutes: banner, **Stay signed in**, session continues.
- Let it expire: gate form, paste the link printed by the command, resume in place.
- Open the link in a new tab, return to the old tab: it resumes.
- The 8-hour cap is covered by the injected-clock check only; a real-proxy run of it is not planned.

## 8. Decisions made in this note (small, reversible)

1. Timing data rides on `GET /api/session`; no headers, no push.
2. The client derives deadlines from request-start time and resynchronises on `/api/session`.
3. One component serves the gate and the `limit` banner.
4. New code stays in `app.js` for now.
5. `WARN_MS` is 120 s. It is a constant, not a config key; promote it only if real use shows a need.

## 9. Open points to verify during implementation

- Whether the proxy console accepts a leading `/` in `/velocityconduit weditor`. If not, the gate shows the command without the slash for console use, or both.
- Which calls go through `rawApi` (language and Wiki fetches may use plain `fetch`); the skip list must match.
- Stacking of the banner with the confirm overlay (`confirm-overlay-host`) and the offline banner.
- The order of work with M15c.2 (section 5.4): if M15d ships first, the gate round trip keeps today's discard dialog until the recovery record exists.

## 10. Later change: the always-visible countdown and "+15 minutes"

Replaced the last-two-minutes banner with a clock beside the language picker (amber in the last two minutes, red in the last 30 s) and a **+** button. This **does change a lifetime**, on the person's explicit request, so the rules are:

- `POST /api/session/extend` (session, same-origin, CSRF, the apply rate limit) adds **15 minutes** to the caller's browser session and to the listener's idle shutdown. The time left after adding never exceeds **one hour**, and the session never passes the 8-hour sign-in cap; at either limit nothing is added (`addedMs: 0`) and the page says so. Other sessions are untouched.
- Ordinary renewal only ever raises a deadline (`max`), so added time is not cut back to the normal window by later activity; it simply counts down. The page therefore reads `sessionRemainingMs` and `idleRemainingMs` from the server instead of assuming a full window.
- The listener's idle shutdown uses the later of "last activity + idle-timeout" and the extended deadline; restarting the listener forgets the extension.
- Since M42 the **+** takes every press, however quickly they come. The rate limit above is shared with saving, so the page sends one such request at a time, and after an answer that filled the hour none for 20 seconds: playing with the **+** never keeps anybody from saving.
- No `+` at the sign-in cap (nothing can be added there); the banner with the sign-in form remains for that case only.
- Risk accepted: a person who presses **+** and walks away leaves the session and the port open for up to an hour instead of 10 to 15 minutes. It needs an authenticated press, is bounded, and every press is a request the session logs as activity.

