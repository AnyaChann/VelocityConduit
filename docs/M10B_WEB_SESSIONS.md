# M10b — Web Sessions and Read-only Visual Browser

**Status:** Implemented. Read-only; it never writes a file, reloads configuration, or executes an action.
**Design:** [`docs/M10A_DESIGN.md`](M10A_DESIGN.md) (D1, D2, D4–D6) and [`docs/M10_WEB_EDITOR_SCOPE.md`](M10_WEB_EDITOR_SCOPE.md) §7–§8.
**Reuses:** `EditorBrowser`, `DefinitionCatalog`, `EditorService`/`DraftSession`, and `EditorPermission`. The web layer is a thin formatting adapter; there is no second validator, permission model, or write path.

## 1. What M10b adds

- `/velocityconduit weditor start` (or the bare root) — starts the listener and prints a one-time pairing link.
- `/velocityconduit weditor stop` — stops the listener and revokes sessions, pairing tokens, and apply codes.
- `/velocityconduit weditor status` — shows listener state, bind/base URL, session count, and idle time remaining.
- `/velocityconduit weditor apply <code> [confirm]` — applies a reviewed draft through the shared save path.
- The legacy `/velocityconduit web` root remains as a backwards-compatible alias.
- A JDK-only HTTP server (`com.sun.net.httpserver`) with a read-only JSON API.
- A dependency-free vanilla JS/CSS frontend packaged under `src/main/resources/web/` (no CDN, no build step) that
  lists Commands and Triggers, shows each definition's source label and state, and renders an **inert** visual
  preview (action timeline / trigger fields) from the existing `EditorBrowser` views.

## 2. Configuration (`editor.web`)

```yaml
editor:
  web:
    enabled: false            # off by default; no listener is started
    bind: 127.0.0.1           # loopback default
    port: 38123           # uncommon local HTTP port; existing config files must be updated manually
    public-base-url: ""       # required for a non-loopback browser; never taken from a request header
    session-ttl: 10m
    pairing-ttl: 5m
    apply-ttl: 5m
    idle-timeout: 15m
```

- `enabled: false` → the listener cannot start; `status` still reports the current state.
- `enabled: true` permits use but does not open a port at startup. On existing servers, set `editor.web.enabled: true`, reload, then run `/velocityconduit weditor start`.
- `idle-timeout: 15m` closes the listener after 15 minutes without authenticated browser activity and revokes all credentials. Manual `stop`, disabling the feature, a configured rebind, or proxy shutdown can stop it sooner. The timeout is configurable.
- A non-loopback `bind` is **refused at start** unless `public-base-url` is set and `https`; the plugin never
  advertises a URL it cannot prove reachable. Only loopback is safe by default.
- To reach the listener directly from another LAN device, bind to the server's LAN IP (for example `192.168.1.100`)
  or `0.0.0.0`. A wildcard bind accepts the actual IPv4 addresses assigned to this host in the Host and same-origin
  guards; it still refuses unrelated/forged hosts. Session cookies are `Secure` when the configured public HTTPS
  hostname is used, but not when the browser connects directly over HTTP to a private LAN IP (otherwise the browser
  would drop the cookie and the page would appear not to sign in). Use the HTTP LAN address only on a trusted network.
  Because `0.0.0.0` listens on all IPv4 interfaces, restrict the port with the host firewall and do not port-forward
  it to the public Internet. If only one LAN address is needed, bind directly to that address instead.
- Invalid `port`/`session-ttl`/`pairing-ttl`/`apply-ttl`/`idle-timeout` values fall back to defaults with a startup warning.

## 3. Session and auth model

1. An authorized actor runs `/velocityconduit weditor start`; the proxy mints a 256-bit single-use **pairing token** good for
   `pairing-ttl`. Only the token is printed (in the URL fragment, so it is not sent as a normal request line).
2. The browser `POST`s the token to `/api/session/redeem` once. The token is consumed atomically; a second redeem
   returns a generic failure. The response sets an opaque `HttpOnly`, `SameSite=Strict` (`Secure` when HTTPS) session
   cookie and returns a CSRF token.
3. Every API call re-resolves the actor id and **re-checks permissions**; an offline player or a lost permission
   blocks the request even while the cookie is valid. The session cookie alone is never enough.
4. State-changing requests require a same-origin `Origin` and the double-submit `X-CSRF-Token` header.
   `redeem` is rate-limited and returns generic errors.

Tokens, cookie values and CSRF values are never logged.

## 4. Read-only API (M10b subset of M10A design §6)

All `/api/*` except `health` and `session/redeem` require a valid session. JSON only.

| Method | Route | Purpose |
|---|---|---|
| GET | `/api/health` | liveness; no auth |
| POST | `/api/session/redeem` | consume pairing token, set cookie |
| GET | `/api/session` | current actor, permissions, open draft |
| POST | `/api/session/logout` | drop the session |
| GET | `/api/commands`, `/api/triggers` | `?query&types&page&pageSize` list with source labels; `types` names the type ids that also match the search (M36) |
| GET | `/api/commands/{name}`, `/api/triggers/{name}` | detail; commands also return the action timeline |
| GET | `/api/draft`, `/api/draft/diff`, `/api/draft/flow` | read-only draft views (Failure when none) |
| POST | `/api/draft/discard` | drop the actor's draft |

Source labels: `default` (shipped `commands/default.yaml` / `triggers/default.yaml`), `editor` (`_*.yml`),
`manual` (everything else). Preview rows carry `result: STATIC` (rendered from parsed configuration) or
`NOT_SIMULATED` (commands/console steps never run).

## 5. Tests

`tools/check/M10bCheck.java` — **50 checks, 0 failed**, covering single-use redemption, pairing and session expiry,
`editor.web` defaults and remote-bind refusal, HTTP auth (health/cookie/401), permission revocation, CSRF and
same-origin, source labels, the inert action preview, static assets + path traversal, and redeem rate limiting.

Run the whole suite with `bash tools/check/run.sh` (JDK 21 + Maven). It builds the jar, recompiles all sources against
Adventure 5.2.0, and runs every `*Check` (including `M10bCheck`) plus the runtime checks; the final line must be
`ALL CHECKS PASSED`. Unit/loopback checks do not claim real-proxy or real-browser security; the M10e slice performs the
real reverse-proxy/browser validation.
