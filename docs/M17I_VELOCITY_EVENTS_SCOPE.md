# M17i — What Velocity offers: login sources and new events: Scope

**Status:** Proposed and accepted on 2026-11-10 ("add the useful parts of Velocity") after the owner noticed that the login vocabulary depended on VeloAuth; **implemented the same day**. Ships in `1.2.0-beta.8` with M17 and M17F.
**Audience:** Project owner, Developer, QA.

## 1. Findings

- `auth_success`, the `auth_method` condition and `%auth_method%` came only from VeloAuth's `PlayerAuthenticatedEvent` (read by reflection). A network with another login plugin (LibreLogin, nLogin, JPremium, AuthMe through AuthMeVelocity …), or with no login plugin, could not use them; the editors and the Wiki said "Needs VeloAuth".
- Velocity itself only knows Mojang's authentication (online mode: `PreLoginEvent`, `GameProfileRequestEvent`, `LoginEvent`, `PostLoginEvent`, `Player.isOnlineMode()`); a password login on an offline-mode network is always a login plugin's business.
- Velocity 3.4 raises 47 events; the plugin used 8. Of the rest, a few are useful to people writing triggers (below); the others are technical (handshake, plugin messages, channels, configuration phase, cookies, query) or features of their own (server-list MOTD, hiding commands from tab completion).

## 2. Decisions

1. **Logins from any source.** `auth_success` and `auth_method` become core vocabulary (no integration required). Three sources feed them; the first login that runs in a visit counts and later reports in the same visit are ignored (a newer report may still replace one that waits for its server, as before):
   - VeloAuth, as before;
   - the console command `/velocityconduit auth <player> [method] [server]` (console only; method `[a-z0-9_-]{1,32}`, `external` by default; a server makes the triggers wait until the player is there, like VeloAuth's report), for any login plugin that can run a command after a login;
   - `integrations.online-mode-auth: true` (default false): an online-mode player's join counts as a login with method `premium`.
2. **New events:**
   - `server_connect` (`ServerPreConnectEvent`): before a player moves to another server; `from` / `to` filter like `server_switch`; `cancel: true` stops the move; `%target_server%`. The first connection of a visit is never stopped (stopping it would leave the player without a server).
   - `brand_received` (`PlayerClientBrandEvent`): the client's brand arrives after the join, so `client_brand` is reliable here.
   - `proxy_start` (run by the plugin when it is ready, since it starts inside the proxy's own start event), `proxy_reload` (`ProxyReloadEvent`), `proxy_shutdown` (`ProxyPreShutdownEvent`, while players are still online): proxy-wide, like `schedule`.
3. **Kept for later:** choosing the first server (`PlayerChooseInitialServerEvent`), the server-list MOTD (`ProxyPingEvent`), hiding commands from tab completion, post-command results, cookies and transfer events, chat (decision 4 of M17F).
4. `cancel` now applies to every event with the new `cancellable` capability (`command`, `server_connect`); `commands` stays command-only.
5. Newer events are registered in listeners of their own (`ServerEventsListener`, `LifecycleListener`, `ShutdownListener`, `BrandListener`), so an older Velocity only loses those triggers and says so once in the console. On Velocity 3.3.0 that is `ShutdownListener` alone (`ProxyPreShutdownEvent` arrived in 3.4.0).

## 3. Checks

- `M17ICheck` (16): the console command (method, once per visit, console only, offline player, bad method, after a new visit, `external` default); online-mode-auth on and off, for online and offline players; the setting's parsing; `auth_success` needs no integration; real `ServerPreConnectEvent`s (stopped with `to: vip`, other moves untouched, the first server never stopped, both triggers see the values); `cancel` on a non-cancellable event warns; a real `PlayerClientBrandEvent`; real `ProxyReloadEvent` and `ProxyPreShutdownEvent` and the plugin's `proxy_start` through a fake proxy; the clock runs none of them.
- `M5Runtime`: each login scenario is its own visit; `auth_success` loads without a warning whatever VeloAuth's state.
- The integration-marking checks (`M10hCheck`, `M16cCheck`, `M16DependencyCheck`, `M16VocabularyCheck`, `M17ReferenceCheck`) now use the proxy integration's `server_up` and placeholders, or a stand-in condition, as their example of "needs an integration", since the login vocabulary no longer needs one.

## 4. Acceptance (owner, real proxy)

- [ ] With VeloAuth: one `auth_success` per visit. Without it: another login plugin running `velocityconduit auth <player> <method>` after a login starts it; a player cannot run the command.
- [ ] `integrations.online-mode-auth: true` on an online-mode proxy: `auth_success` with `premium` at join.
- [ ] `server_connect` with `to: vip` and `cancel: true`: `/server vip` is refused for a player without the permission; they stay where they are.
- [ ] `brand_received` with a Fabric and a vanilla client; `proxy_start`, `velocity reload` and `shutdown` run their triggers.
