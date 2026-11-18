# M10e — Hardening, UX, and Release Readiness

**Status:** Implemented — hardening, minimal contextual help, and regression/UX checks are complete. The project owner
reports a **real-browser smoke test completed on 2026-10-22 after the fixes**. The browser/version, exact scenario list,
and evidence have not been committed to this repository, so this is recorded as owner-reported rather than independently
reproduced. **Real Velocity-proxy validation remains pending**; browser-only testing does not establish proxy integration.
**Design:** [`docs/M10A_DESIGN.md`](M10A_DESIGN.md) and [`docs/M10_WEB_EDITOR_SCOPE.md`](M10_WEB_EDITOR_SCOPE.md) §8
(M10e), §9 (acceptance criteria), §10 (guardrails).
**Reuses:** the shared `WebSessions`/`WebServer` session model (M10b), `DraftValidator`/`DraftDiff`/apply codes (M10c,
M10d). M10e adds no new write path; every mutation still ends at the command-layer save.

## 1. What M10e adds

- **Host-header / DNS-rebinding guard.** Every request must name an address the proxy actually serves (the configured
  bind, the configured `public-base-url`, or a loopback name) with the real port. A forged `Host` is refused with `400`
  before routing. The printed browser URL is still taken from configuration, never from the request.
- **Apply-code rate limit.** `POST /api/draft/apply-code` shares the per-remote-host limiter pattern already used by
  `redeem` (30/minute), so the authentication-adjacent minting endpoint cannot be hammered.
- **Minimal built-in help.** `GET /api/help` serves the quick-start steps, the source and preview legends, and the
  safety notes used by the new **Help** tab. It is read-only, unauthenticated static content and reveals nothing about
  the session, draft, or configuration.
- **Contextual field help.** Action-schema fields render their `help` metadata under the input, so the form explains
  itself without a wiki.
- **Asset wiring check (M10 fix B).** `M10eCheck` fetches the served `app.js` and asserts it wires the trigger block
  editor, the command `/form` and `/field` routes, and the raw-vs-rendered preview (`previewMode`), so the "endpoints are
  reachable from the browser" claim is tested, not assumed.
- **Reachable raw label (CTE-59).** The raw-vs-rendered badge is built from `previewMode` *before* the `NOT_SIMULATED`
  early return in `actionCard`, so the non-simulated cards — the ones that are actually raw — render a `raw` badge
  instead of that branch being unreachable. `M10eCheck` asserts the badge is constructed first and used inside the
  `NOT_SIMULATED` branch; the simulation behaviour itself is unchanged (commands/triggers are still not executed).
- **Operator/release docs.** This note plus the README updates complete the "document the outcome honestly" step.

The M10e release does **not** add a wiki; a wiki remains deferred and is not an M10 blocker, as recorded in the scope.

## 2. Security boundary (web API)

All of the following are enforced **server-side**, independent of anything the browser sends. `M10eCheck` exercises
each boundary over real loopback HTTP against the real `WebServer`.

| Boundary | Behaviour |
|---|---|
| Host header | only a served address + real port is accepted; otherwise `400` |
| Origin | a cross-origin request is refused (`403`); a non-browser client with no `Origin` is allowed to read |
| CSRF | state-changing methods require the double-submit `X-CSRF-Token`; a missing/wrong token is `403` |
| Body size | a body over the 64 KiB limit is refused with `413` |
| Rate limits | `redeem` (10/min) and `apply-code` (30/min) are bounded per remote host; over budget is `429` |
| Headers | restrictive `Content-Security-Policy`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `X-Frame-Options: DENY`, and no permissive CORS header |
| Static assets | bundled assets are served for `GET` only; path traversal and unknown assets are `404`; other methods are `405` |
| Sessions | a pairing token is single-use; a logged-out/revoked session cannot read or mutate |
| Web apply (M10g) | a built-in default target or a privileged console action in the draft is **never** applied from the browser: the route returns `409` with a one-time code, and the only confirm path is `/velocityconduit weditor apply <code> confirm` in the console/chat; success consumes the code and closes the draft but keeps the existing browser session active until normal expiry/logout/stop |
| LAN HTTP (M10g) | local-IPv4 `Host`/`Origin` values are accepted on a wildcard bind only when `editor.web.allow-lan-http: true`; otherwise only loopback and the configured public base URL are accepted (the cleartext cookie is the reason the default is off) |
| Rate-limit key (M10g) | the direct TCP peer by default; `X-Forwarded-For` is honoured only when the peer is in `editor.web.trusted-proxies`, so a client cannot raise its own budget by spoofing the header |

Permissions, the target allow-list, the live session, and the draft revision are still re-checked on every write and on
apply (M10b–M10d). Tokens, cookies, CSRF values, and apply codes are never logged.

### 2.1 Rate-limiter bounded-memory trade-off

The per-host limiter caps the number of tracked keys so a flood of unique remote hosts cannot grow the map without
limit. Earlier it evicted the soonest-expiring window when full; because a host that has exhausted its budget sits at
the *oldest* window, 10,000 distinct hosts inside one window could evict it and re-enable the attacker (CTE-53).
The cap now refuses a brand-new key while every tracked window is still live, and only ever removes windows whose
window has actually expired. Memory stays bounded at the cap, and no key's budget can be raised by another host's
traffic. The cost is that, under a sustained unique-host flood that fills the cap, a genuinely new host is refused
until an existing window expires — an intentional availability-for-integrity trade, and one an attacker cannot
weaponise to grant themselves more attempts.

## 3. UX review

- **Empty state** — "No definitions match." is shown when a list/filter returns nothing.
- **Loading state** — the action block editor shows "Loading action blocks…" until the server responds.
- **Error state** — a failed request renders the server's message in the detail pane; a validation failure renders the
  parser feedback with the definition/field route where available.
- **Expired/revoked session** — a `401` (or a failed session load) drops the workspace and shows the gate message
  "Your session expired. Run /velocityconduit weditor again."; a bad pairing link shows the invalid/expired/used message.
- **Keyboard navigation** — tabs, list rows, and every action control are native `<button>` elements, so Tab/Shift+Tab
  and Enter/Space operate them without custom key handling; the Help tab is reachable the same way.
- **Responsive layout** — the layout is a single CSS column (`max-width: 1100px`, list/detail stack), so it degrades to
  one column on narrow viewports.

These were confirmed by code inspection and loopback HTTP checks. The project owner separately reports a real-browser
smoke test on 2026-10-22 after the fixes; its exact browser/version and scenario evidence are not checked into this
repository. Neither code inspection nor a browser-only smoke test substitutes for a real Velocity-proxy click-through.

## 4. Configuration

The relevant settings remain under `editor.web`; the apply-code TTL is
`editor.web.apply-ttl` (default `5m`), and `editor.web.idle-timeout` closes the listener after inactivity (default `15m`).
The service still binds to loopback by default and refuses a non-loopback bind unless `public-base-url` is set and HTTPS.
M10g adds two settings: `editor.web.allow-lan-http` (default `false`) enables cleartext local-IPv4 Host/Origin values on a
wildcard bind, and `editor.web.trusted-proxies` (default empty) lists reverse-proxy peer IPs whose `X-Forwarded-For` header
may set the rate-limit key. Opening the listener now requires edit permission (`velocityconduit.editor.edit`) or the console;
browsing alone does not open a port.

## 5. Tests

Full regression (JDK 21 + Maven):

```
bash tools/check/run.sh
```

**Historical result only:** the full suite result below was recorded on the earlier M10e revision (parent `db4e270` =
M10d), before the follow-up commits and M10f regression check. It is not evidence that the suite passed on the current
integration-PR head. The bash and PowerShell runners now include `M10fCheck`; rerun the full suite on the exact head
before treating the integration as fully regression-verified. No CI run/status check is attached to the current head.
On that historical M10e revision, **`ALL CHECKS PASSED`**, exit code `0`; `M10eCheck` reported **94 passed, 0 failed** across:

- host header: served address accepted; forged host, missing real port, and session routes refused with `400`;
- CSRF: missing and wrong token `403`, matching token accepted; a page reload restores the token from `GET /api/session`;
- origin: cross-origin `403`, same-origin and non-browser reads allowed;
- body size: oversized body `413`;
- rate limits: `redeem` allows 10 then `429`; `apply-code` allows 30 then `429`; expired windows purge and the tracked-key
  map stays bounded; a clock-advancing flood of 10,000 distinct hosts inside one window cannot evict a blocked host
  (the CTE-53 eviction bypass regression);
- security headers: CSP, `nosniff`, `no-referrer`, `DENY`, and no CORS header;
- static assets: bundled index served, traversal/unknown `404`, non-GET `405`; the served `app.js` wires the trigger block
  editor, the command `/form` and `/field` routes, and the raw-vs-rendered preview (M10 fix B), including a raw badge
  that is reachable for the `NOT_SIMULATED` cards (CTE-59);
- manual and idle shutdown: `stop()` revokes sessions, pairing tokens, and apply codes; the idle-timeout regression test exercises automatic listener closure;
- listener lifecycle: enabled-but-idle config does not auto-start, disabling the feature stops/revokes, and a bind/port change only restarts a listener that was already running;
- help: `GET /api/help` responds without a session and is read-only (`POST` `405`);
- session: single-use pairing token and logout revocation.

These results are loopback checks and do not establish real Velocity-proxy integration. The browser smoke test is
owner-reported separately above; it was not independently reproduced as part of this automated suite.

## 6. Out of scope / next

Still outstanding: real Velocity-proxy validation (including the intended network/deployment route), responsive-layout
spot checks with a recorded browser/environment, and final release go/no-go. A real-browser smoke test is reported by the
project owner as completed on 2026-10-22 after the fixes, but its detailed checklist/evidence is not checked into this
repository. Record real-browser and real-proxy outcomes separately.
