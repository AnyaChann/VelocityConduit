# M15d.3–7 — Start Errors, Connection Check, Copy Link, Automatic Retry: Design Note

**Status:** Design, implemented together with this note.
**Scope:** [M15 scope](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md), workstream M15d items 3, 4, 5 and 7. Item 6 (short pairing code) stays deferred (decision 7). Items 1–2 are in [M15D_RECONNECT_AND_EXPIRY_DESIGN.md](M15D_RECONNECT_AND_EXPIRY_DESIGN.md).
**Audience:** Developer, QA, Tech Lead.

No lifetime, permission, listener-opening rule or security guard changes. Nothing here opens a port, mints a credential or prints a token.

## 1. What exists today

| Fact | Where |
|---|---|
| `start()` returns false for a disabled feature, a refused config (`WebConfig.refusal()`: a non-loopback bind without an https `public-base-url`) or a bind exception, and logs the reason. The command prints one generic line for all three. | `WebServer.start`, `WebCommand.start` (`chat.web.startFailed`) |
| `weditor status` prints raw settings (`bind`, `port`, `url`, sessions, idle time). | `WebCommand.status` |
| LAN use depends on `bind`, `public-base-url` (https), `allow-lan-http` and `trusted-proxies`; a wrong mix surfaces in the browser as "unexpected Host header". | `WebServer.allowedHosts/allowedOrigins`, [M10b](M10B_WEB_SESSIONS.md) |
| The link line says "valid a few minutes"; players can click it but cannot copy it, the console prints it plain. | `WebCommand.start/link` |
| On a network error the page shows a gate with a manual **Try again** button; the offline banner reacts to the browser's online/offline events. | `gate`, `net()` in `bind()` |

## 2. Design

### 2.1 Actionable start failures (item 3)

`WebServer` keeps the reason of the **last** `start()` as a `Text` (`lastStartFailure()`, cleared at the start of each attempt), classified:

| Cause | Reason | Tells the admin |
|---|---|---|
| feature off | `diag.web.start.disabled` | set `editor.web.enabled: true`, reload |
| config refused | `diag.web.start.refused` (wraps the existing `diag.webConfig.*` text) | set an https `public-base-url`, or bind to loopback |
| port in use (`BindException`, "in use") | `diag.web.start.addressInUse` | stop the other program or change `editor.web.port` |
| not allowed to bind (`BindException`, permission/access) | `diag.web.start.permission` | use a port above 1024 or another address |
| address not on this machine / unresolvable | `diag.web.start.badAddress` | fix `editor.web.bind` |
| anything else | `diag.web.start.other` with the library message | check the log |

There is **no port fallback**: a port that moves breaks bookmarks and firewall rules. The command prints `The web editor could not start: <reason>`; the log line is unchanged.

### 2.2 Connection check (item 4)

`WebServer.diagnose()` returns a read-only checklist (`OK`, `INFO`, `WARN`, `FAIL` + a `Text`), shown by the new `weditor check` command and linked from `weditor status`:

- feature enabled; config accepted (or the refusal);
- the endpoint: effective URL, bind class (loopback / wildcard / one address), configured vs actual port, listener running or not, idle time left;
- hints for known bad mixes: wildcard or LAN bind with `allow-lan-http: false` ("a browser on `http://<ip>` is refused; open the public URL or opt in on a trusted LAN"); loopback bind with a `public-base-url` ("reachable only through a reverse proxy on this machine"); an https `public-base-url` with an empty `trusted-proxies` ("every visitor shares one rate-limit bucket"); https means a `Secure` cookie ("open it over https");
- a **self-check** when the listener runs: one `GET /api/health` to the listener's own address with a 1.5 s timeout (the health route needs no session and does not refresh the idle clock).

It is only available to an actor who may open the listener (`canOpenListener`), prints no token or cookie, and changes no state. Players get a `[Check]` button on `status`.

### 2.3 Link ergonomics (item 5)

The `weditor` link line becomes: the clickable link, a `[Copy link]` button for players (`ClickEvent.copyToClipboard`), and a second line "This link works once and expires in N". The console keeps the plain URL.

### 2.4 Automatic retry (item 7)

When the page cannot reach the server it shows the existing gate and now **retries by itself**: after 2, 4, 8, 15 then every 30 seconds, at most 12 attempts, showing "Trying again in N s (attempt k of 12)". An attempt is the existing `loadSession` retry; it succeeds silently into the saved workspace (the M15c record is flushed when the gate appears), or answers 401 (the listener was restarted and sessions are gone), which opens the reconnect form. The browser's `online` event retries at once. After the last attempt the gate says it gave up, names the command to run and offers the reconnect form (a restarted listener needs a new link) plus the manual button. Attempts wait while the tab is hidden. The offline banner is unchanged.

## 3. Tests

- `M15dCheck`: each start-failure cause (a real occupied port, a refused remote bind, a disabled feature, an unresolvable bind, a cleared failure after a good start); every diagnose hint and the self-check (answers / does not answer); the self-check refreshes no idle clock; the `weditor` command for a player (copy button, validity line, no token in the check) and for the console, `check` and `status` permissions.
- jsdom: the retry schedule.
- Chromium: automatic recovery from a server that disappears, the give-up state with the reconnect form, the countdown text.
