# M33a — VeloAuth as it is published: research note and design

**Status:** Implemented 2026-12-01 (`VeloAuthObserver`, `M33aCheck`). Part of [M33](M33_PLUGIN_INTEGRATIONS_SCOPE.md).

## 1. What VeloAuth offers (checked 2026-12-01)

Source: [rafalohaki/VeloAuth](https://github.com/rafalohaki/VeloAuth), branches `main` and `staging`, tag `v1.6.0`.

- **No public API and no event.**
  - No `api` package on any of those refs.
  - GitHub records no commit ever touching `api/event/PlayerAuthenticatedEvent.java`.
  - The event VelocityConduit has listened to since M7 exists only in a fork.
- **How a login ends.**
  - A successful `/login` or `/register` runs the package-private `command.PostAuthFlow.execute`, which checks premium
    status, updates the cache, starts a session and transfers the player to a backend. Nothing is fired.
- **The gate.**
  - `listener.AuthListener.onServerPreConnect` (priority `Short.MAX_VALUE`) first sets the result to *denied*.
  - It then allows only the auth server, or a backend after verifying the player.
  - On a first connection, a premium player (online mode, `premium.bypass-auth-server`) or a Floodgate player
    (`floodgate.bypass-auth-server`) may go straight to a backend. Everyone else is redirected to the auth server.
  - A player with a valid session who reaches the auth server is transferred on at once.
- **The auth server.**
  - `VeloAuth#getConnectionManager()` (public) returns `connection.ConnectionManager` (public class).
  - That class has public `boolean isAuthServer(RegisteredServer)`, `getAuthServerName()` and `resolveAuthServer()`.
  - In `embedded` mode, `authserver.AuthServerProvider` registers its own limbo with the proxy (`registerServer`, on
    loopback), so it is an ordinary `RegisteredServer`. `isAuthServer` checks its exact identity.
- **Requirements.** The README says Velocity 4.3.1 or newer (it builds against that API) and Java 25. Modrinth still
  says 3.4.0+ and Java 21.

## 2. The rule

The first time in a visit that a player is on a server that VeloAuth's own `isAuthServer` does not claim, VeloAuth has
let them through, so they have logged in. `veloauth_auth_success` then runs once for that visit; dedup stays in
`TriggerManager.authenticated`, per source and visit, as for every login source.

| Seen | `%auth_method%` |
|---|---|
| online-mode account (via the auth server or past it) | `premium` |
| not premium, first server is a backend | `bedrock` (only VeloAuth's Floodgate bypass leads there) |
| anything else (through the auth server) | `offline`: a password, a registration or a session |

## 3. Design

- **`VeloAuthIntegration.detect`.**
  - If the fork's event has the right shape, it is used (unchanged, reason `log.veloauth.byEvent`).
  - Otherwise, if `VeloAuthObserver.lookup` finds the public `getConnectionManager().isAuthServer(RegisteredServer)`
    returning `boolean`, VeloAuth is followed through its auth server (reason `log.veloauth.byAuthServer`).
  - Otherwise it is *incompatible* (`log.veloauth.noEvent`, or the event's shape problem). Nothing is guessed.
- **`VeloAuthObserver`** listens to `ServerPostConnectEvent`, asks VeloAuth whether the current server is its auth
  server, and if not reports the login through the manager's gated listener.
  - If VeloAuth throws, or has no connection manager yet, an error is counted (`log.veloauth.observeFailed`) and no
    login is reported.
- **Reporting.**
  - The reason of an active integration now says how it is followed. It shows in the start-up line
    (`log.integration.line.activeHow`) and in `integrations info`.
  - `IntegrationManager` keeps the discovered reason and restores it when the error limit re-admits the integration.
- **Vocabulary.** `ConditionParser.AUTH_METHODS` gains `offline` and `bedrock`, so `auth_method: offline` loads without
  a warning. No new condition (the scope's `veloauth_logged_in` was dropped: `server: <auth server>` already says it).

## 4. Proof

- `M33aCheck` (22 checks): fake VeloAuth builds compiled into their own class loaders.
  - Builds: as published, the fork, a wrong-shape event, neither, a wrong return type, a non-public getter.
  - Every `%auth_method%` case; arrival on the auth server; no current server.
  - VeloAuth throwing or not ready; the startup-line form.
- `M16aCheck` unchanged: the fork's event path and the incompatible cases still pass.
- Real proxy: section 5.

## 5. Real-proxy acceptance

`tools/check/real-proxy-acceptance.cjs veloauth` runs VeloAuth from Modrinth on Velocity 4.3.1, with its default
`external` auth server. A bot that never logs in, `/register`, the next visit with `/login`, and a move to a second
server in the same visit: 20 checks, passed 2026-12-01 with VeloAuth 1.6.3.

What it proved and what is still open (`embedded`, `premium`, `bedrock`) is in
[M33_ACCEPTANCE.md](M33_ACCEPTANCE.md).
