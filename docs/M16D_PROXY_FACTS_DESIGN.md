# M16d.1 — Proxy facts as placeholders: design note

**Status:** Implemented at code level; automated check `M16dCheck`. Not yet run on a real proxy. Scope: [M16](M16_INTEGRATION_OVERHAUL_SCOPE.md), built on [M16c](M16C_PLACEHOLDERS_AND_CONTRIBUTIONS_DESIGN.md).
**Only d.1 is in M16.** Items d.2-d.5 (permission/group plugin, placeholder bridge, Bedrock identity, a second login plugin) stay candidates and are not started.

## What was added

The `proxy` integration (always active) now offers read-only facts from the Velocity API. All values are plain text, bounded (256 characters) and read from data the proxy already holds in memory, so none of them blocks or needs `integrations.call-timeout`.

| Placeholder | Scope | Value |
|---|---|---|
| `%proxy_server_count%` | proxy | number of registered backend servers |
| `%proxy_server_online:<server>%` | proxy | players on that server; `Unknown` for a name the proxy does not know |
| `%proxy_client_brand%` | player | client brand (`vanilla`, `fabric`, ...), `Unknown` if the client did not send one |
| `%proxy_client_version%` | player | newest Minecraft version the player's protocol covers |
| `%proxy_protocol%` | player | protocol number |
| `%proxy_virtual_host%` | player | the host name the player typed to connect, `Unknown` if not available |

The two server placeholders work in proxy-wide triggers (`interval` with `scope: proxy`, `schedule`) where there is no player; the other four need a player and are rejected there, as every player placeholder is.

## Parameterised placeholders

`PlaceholderRegistry` supports `%name:argument%`. An argument is 1-64 characters of `A-Z a-z 0-9 _ . -`. Rules, all covered by `M16dCheck`:

- A parameterised placeholder without an argument (`%proxy_server_online%`), or an argument on a plain one (`%player_name:x%`), is **not** a placeholder: the text stays as written. The validator warns about the first case ("needs an argument") and ignores the second, as it ignored every `%word:word%` text before.
- Text that does not match the token shape (`%a:bad name%`, an argument longer than 64) stays as written.
- One text resolves at most 50 distinct tokens; the rest stay as written. Resolution is still lazy, one call per distinct token.
- Existing templates are unaffected: `M16cGoldenCheck` (nine output checks) passes unchanged.

Server-name matching follows `ProxyServer.getServer(name)`. An unknown name gives `Unknown`, consistent with `%server_name%`, rather than `0`, so a typo is visible.

## Deliberately left out

- **Server status / ping.** The API only offers an asynchronous ping; reading it in a message would block or need a cache with its own refresh and failure rules. Not built until someone needs it.
- **Previous server on a switch.** Already available to triggers as the `%previous_server%` variable.
- **Condition leaves** for these facts (for example "server X has at least N players"). The `online_players` condition already covers the proxy total; a per-server condition can be added the same way later if wanted.

## Checks

`M16dCheck` (22): argument rules and limits, `references()`, all six facts with a fake proxy and players (including missing brand/host), proxy context, validator behaviour, and the manager path (`builtIns` → `contribute` → `build`) that registers them.
