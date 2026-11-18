# M17F — Command and Trigger Extensions: Scope

**Status:** Proposed on 2026-11-10. On the owner's request the same day, per-player variables, the `command` event with `cancel` and the cached backend status moved into M17F.1; decisions 1–3 were then taken (wave as proposed, release first `1.2.0-beta.9`, later `1.2.0-beta.8` with M17, privileged list as proposed) and **all of M17F.1 was implemented on 2026-11-10** (section 6a). Decisions 4–5 were taken the same day and **M17F.2 was implemented** (section 6b), except `book`, which waits for a real-proxy test. The owner then chose M17F.3 as recommended (`locale_change`, `last_seen`, `random` as `run_random`; `chat` only if a server needs it) and moved all of M17F into `1.2.0-beta.8`; **M17F.3 was implemented the same day** (section 6c).
**Milestone:** M17F, a follow-up inside M17 that builds on M17c. It needs M17c merged: every addition is documented by the generated Wiki reference and checked by `M17ReferenceCheck`.
**Audience:** Project owner, Developer, QA.
**Primary outcome:** More things a server can do with commands and triggers: new **actions** (send a player to a server, set the tab list, kick, offer a resource pack…), **conditions** (time of day, chance, client version, how often a player ran a trigger…), **placeholders**, **trigger events** (a player runs a command, is kicked from a server, answers a resource pack…) and **command types** (a server shortcut such as `/lobby`, an alias). Each is one registration plus its runtime code; the editors, the Wiki and the checks pick it up from the registries.

## 1. Why now — findings

Read from the code on `claude/nifty-curie-lcdnan` at `309df28` and from the API jars the plugin builds against (Velocity API 3.4.0-SNAPSHOT, Adventure 4.26.1).

### 1.1 The vocabulary today

| Kind | Entries |
|---|---|
| Command types (5) | `message_self`, `message_other_player`, `broadcast`, `console_command`, `sequence` |
| Actions (9 + `delay`) | `message`, `broadcast`, `title`, `actionbar`, `bossbar`, `sound`, `run_trigger`, `console_command`, `player_command` |
| Trigger events (8) | `join`, `first_join`, `server_switch`, `disconnect`, `auth_success` (VeloAuth), `interval`, `schedule`, `chain` |
| Conditions (6 + `all`/`any`/`not`) | `server`, `permission`, `first_join`, `username`, `auth_method` (VeloAuth), `online_players` (proxy) |
| Placeholders (12) | `player_name`, `player_id`, `player_ping`, `proxy_total_players`, `server_name`, `server_online_players`, and the proxy facts of M16d |

### 1.2 Adding vocabulary is now cheap — and checked

Since M13F and M17c an addition is: one registration (id, scopes, fields, help, label, description, example), its parser and runtime code, a Vietnamese translation, and a runtime check. Weditor and the Chat editor build their forms from the registry; the Wiki reference lists it; `M17ReferenceCheck` refuses an entry without a name, sentence, valid example or translation; `M13F9Check` refuses id lists in the editors. What is *not* automatic, and what this scope therefore has to settle per item: the runtime behaviour, the **privileged** rule (`DraftInspector`, section 5), and how it behaves when there is no player (proxy-wide triggers).

### 1.3 What the proxy can actually do (verified in the API jar)

| Capability | API | Notes |
|---|---|---|
| Send a player to a backend server | `Player.createConnectionRequest(server)` | Asynchronous; the result (success, already connected, server down, kicked) can be an action outcome. |
| Kick a player from the network | `Player.disconnect(Component)` | Final for the player. |
| Move a player to another proxy/host | `Player.transferToHost(InetSocketAddress)` | Needs a 1.20.5+ client; the target server must accept transfers. |
| Tab list header and footer | `Audience.sendPlayerListHeaderAndFooter`, `Player.clearPlayerListHeaderAndFooter` | |
| Clear or reset a title | `Audience.clearTitle`, `resetTitle` | |
| Offer a resource pack | `Player.sendResourcePackOffer(ResourcePackInfo)` | URL, hash, required flag, prompt. |
| Open a written book | `Audience.openBook(Book)` | Present in the API; whether Velocity delivers it must be verified on a real proxy before it is promised. |
| Dialog screens | `Audience.showDialog(DialogLike)` | Adventure 4.26.1 ships only the `DialogLike` interface, no builders, and the proxy has no implementation. **Still not possible from the proxy**; stays deferred (as recorded since M7). |
| Events a trigger could listen to | `CommandExecuteEvent`, `PlayerChatEvent`, `KickedFromServerEvent`, `PlayerResourcePackStatusEvent`, `PlayerSettingsChangedEvent`, `ServerRegisteredEvent` / `ServerUnregisteredEvent`, `ProxyReloadEvent`, `ProxyPingEvent`, … | All present in the jar. |
| Player facts for conditions/placeholders | `getEffectiveLocale`, `getClientBrand`, `getProtocolVersion`, `getModInfo`, `StateStore.runCount`, `StateStore.lastSeen` | Read from memory, never blocking. |

## 2. Goals and non-goals

**Goals**

- A first wave of additions that servers ask for most (section 4), each documented, translated and checked like the existing vocabulary.
- Every new action has a defined outcome (success / failure / error) so `on_failure` and `on_error` work with it.
- Every new item states whether it works in proxy-wide triggers.
- Existing YAML keeps its meaning; nothing is renamed or removed.

**Non-goals**

- **Changing what happens in Velocity**, apart from the one case in 4.7: a `command` trigger may block a command that carries no signed arguments. Chat is never cancelled, kicks are never changed.
- Scripting, expressions or user code; anything that calls the network (webhooks, HTTP); a public API for other plugins.
- Dialog screens (section 1.3).
- Storing chat text or command arguments beyond the run that uses them.

## 3. How each addition is built (the checklist)

For every item in section 4, one change contains:

1. The registration with its fields, help, label, description and example (`.shown`, `.withExample`), and its scopes (command / player trigger / proxy-wide trigger).
2. Parser rules in the existing parser (`ActionParser`, `ConditionParser`, `TriggerFactory`, `CommandFactory`) with stable diagnostic codes.
3. Runtime code, non-blocking, with an `ActionOutcome` for actions.
4. Its line in `DraftInspector` when it is privileged (section 5).
5. Vietnamese text for every new `registry.*` key.
6. A runtime check with the fake players and fake server of `M5Runtime`/`M6Runtime` (what the player receives; what happens without a player; the outcome), and the editor checks already in place.
7. The integration rules of M16 when it needs another plugin (none in the first wave).

The Wiki reference, the Weditor forms, the Chat editor forms and `M17ReferenceCheck` need no further edit.

## 4. Candidates

Size: S (a day or less), M (a few days), L (a week or more). "Proxy-wide" says whether it works in a trigger with no player.

### 4.1 Actions

| Action | What it does | API | Proxy-wide | Privileged | Size | Wave |
|---|---|---|---|---|---|---|
| `connect` | Sends the player to a named backend server; failure when the server is down or refuses. | `createConnectionRequest` | no | no (decision 3) | S | **1** |
| `tablist` | Sets the tab list header and/or footer (MiniMessage, placeholders); `clear: true` removes them. | `sendPlayerListHeaderAndFooter` | no | no | S | **1** |
| `clear_title` | Clears (or resets) the current title. | `clearTitle` / `resetTitle` | no | no | S | **1** |
| `kick` | Disconnects the player from the network with a message. | `disconnect` | no | **yes** | S | **1** |
| `resource_pack` | Offers a resource pack (url, sha1, required, prompt). | `sendResourcePackOffer` | no | no; `required: true` can disconnect a player who declines (decision 3) | M | 2 |
| `transfer` | Moves the player to another host and port. | `transferToHost` | no | **yes** | M | 2 |
| `book` | Opens a written book (title, author, pages). | `openBook` | no | no | M | 2, after a real-proxy test |
| `random` | Runs one of several nested action lists, optionally weighted. | — (nested slots, as `on_failure`) | yes | as its contents | L | 3 |

### 4.2 Conditions

| Condition | Value | Fact | Scope | Size | Wave |
|---|---|---|---|---|---|
| `time` | `between: "08:00-22:00"`, optional `days`, `timezone` (the `schedule` grammar) | clock | player and proxy | S | **1** |
| `chance` | a percentage, `25` or `25%` | random | player and proxy | S | **1** |
| `client_version` | `min` / `max` Minecraft version (`1.20.5`) | protocol version | player | S | **1** |
| `run_count` | `trigger: name`, `min` / `max` | `StateStore.runCount` | player | S | **1** |
| `locale` | one or a list (`vi_vn`, `en_us`) | `getEffectiveLocale` | player | S | 2 |
| `client_brand` | one or a list (`vanilla`, `fabric`, …) | `getClientBrand` | player | S | 2 |
| `server_online` | `server: lobby`, `min` / `max` players | registered server | player and proxy | S | 2 |
| `last_seen` | `more_than: 7d` / `less_than` | `StateStore.lastSeen` | player | M | 3 |

### 4.3 Placeholders

| Placeholder | Value | Scope | Size | Wave |
|---|---|---|---|---|
| `%time%`, `%date%`, `%time:<pattern>%` | proxy clock (pattern from a fixed safe list) | proxy | S | **1** |
| `%random:<min>-<max>%` | a whole number | proxy | S | **1** |
| `%player_locale%` | `vi_vn` | player | S | **1** |
| `%run_count:<trigger>%` | how many times the player ran a trigger | player | S | 2 |
| `%proxy_uptime%` | `3h 12m` | proxy | S | 2 |

### 4.4 Trigger events

| Event | Fires when | Values for the run | Scope | Size | Wave |
|---|---|---|---|---|---|
| `kicked` | a backend server kicks the player (the player may be sent elsewhere) | `%kicked_from%`, `%kick_reason%` (plain text) | player | M | **1** |
| `command` | the player runs a command matching `commands: [spawn, "warp *"]` | `%command%` (name only by default, decision 4) | player | M | 2 |
| `resource_pack` | the player answers a pack offer | `%pack_status%` (accepted, declined, loaded, failed) | player | M | 2 (with the action) |
| `server_registered` / `server_unregistered` | a backend server is added or removed | `%server%` | proxy | S | 2 |
| `chat` | the player sends a chat message matching a pattern | `%message%`, never stored | player | M | 3, only if decision 4 says yes |
| `locale_change` | the player changes client language | `%player_locale%` | player | S | 3 |

### 4.5 Command types

| Type | What it does | Size | Wave |
|---|---|---|---|
| `server` | A shortcut that sends the player to a server (`/lobby`, `/survival`), with the usual permission, aliases and an optional message; failure is told to the player. | S | **1** |
| `alias` | Runs another command as the player (`/h` → `/home`), arguments passed through. | M | 2 (decision 5) |

### 4.6 Looked at and left out

- **Dialog screens:** no builders in Adventure 4.26.1 and no proxy support (section 1.3).
- Three items first left out were re-evaluated on 2026-11-10 against the code and the API; see 4.7.

### 4.7 Re-evaluated: blocking commands, per-player variables, backend status and MOTD

| Item | Verdict | Why | Size |
|---|---|---|---|
| **Block a command** (`on: command` + `cancel: true`) | **Feasible** | `TriggerManager.fire` checks conditions and limits synchronously inside the event handler, before any action runs, so the decision can be set on the event. `CommandExecuteEvent.InvocationInfo.signedState()` says whether the command carries signed arguments: it is cancelled when `UNSIGNED` or `SIGNED_WITHOUT_ARGS`; with `SIGNED_WITH_ARGS` (`/msg`, `/me`…) Velocity would disconnect the player, so the trigger's actions still run, the command is not cancelled, and the console says so once per trigger. To verify on a real proxy per client version. | M (2–3 days) |
| **Block chat** | **Not natively** | Velocity disconnects a 1.19.1+ player whose signed chat message a plugin denies ([PaperMC forum](https://forums.papermc.io/threads/how-to-cancel-playerchatevent.697/post-2171)), and `PlayerChatEvent` does not say whether a message is signed. Observing chat stays possible (wave 3). Cancelling would need an integration with SignedVelocity (proxy and backends), an M16-style candidate. | — |
| **Per-player variables** | **Feasible, smaller than first estimated** | It extends the existing per-player record of `JsonStateStore` (first/last seen, name, trigger runs) with a `vars` map: an additive field, same file version, pruned with the player, written with the same atomic flush. Action `set_var` (`set` / `add` / `remove`), condition `var` (`equals`, `min`, `max`), placeholder `%var:<name>%` (parameterised placeholders exist since M16d). Limits: names `[a-z0-9_]{1,32}`, values up to 256 characters, 32 variables per player. Player-only; proxy-wide variables are not included. | M (3–4 days) |
| **Backend status** (up/down, player count, max) | **Feasible** | `RegisteredServer.ping()` is asynchronous, so placeholders must not call it. A background task pings each registered backend every `server-status.interval` (default off; 30s when on) and keeps the last answer; `%server_status:<server>%`, `%server_players:<server>%`, `%server_max:<server>%` and a `server_up` condition read that cache and never wait. These are the proxy's own backends, which Velocity already contacts; the "no outbound network" rule of M16 is about outside services. | S–M (2 days) |
| **Server-list MOTD** | **Feasible, but a separate feature** | `ProxyPingEvent.setPing` can replace the description and player counts. It is not a trigger (no player, no actions): it would be a `motd:` section in `config.yaml` (lines with MiniMessage and proxy placeholders, optional rotation), editable in the Configs tab. Velocity's own `velocity.toml` already has a static MOTD; the gain is live placeholders. | S–M (1–2 days) |

## 5. Security and privileged rules

`DraftInspector` decides which drafts need the privileged permission and a console confirmation; the Wiki reads the same rule (`privilegeOf`). Proposed:

| Item | Privileged | Why |
|---|---|---|
| `kick` | always | removes a player from the network |
| `transfer` | always | sends a player to a host outside this network |
| `resource_pack` with `required: true` | when required | a player who declines is disconnected |
| `connect`, `server` command type | no (decision 3) | the player could usually do it with `/server`; a server they may not enter is still guarded by the backend |
| `alias` command type | as the command it runs; no when it runs as the player | it runs with the player's own permissions |
| everything else in section 4 | no | messages, display, read-only facts |

Data rules: `%kick_reason%`, `%command%` and `%message%` are plain text (never parsed as formatting, as all inserted values today), cut to 256 characters, and exist only for the run. A `command` trigger sees the command name; arguments only when decision 4 allows it. Nothing new is logged.

## 6a. What was built (2026-11-10)

All of M17F.1. The first three parts below were built first, on the owner's request; the actions, conditions, placeholders, the `kicked` event and the `server` command type followed once decisions 1–3 were taken.

**Per-player variables.**
- Stored in the per-player record of `state.json` as an optional `"vars"` object (the file stays version 2; an older plugin ignores the key). Kept through trigger runs, touches, name changes and trigger resets; removed with the player (`forget`, pruning).
- Action `set_var` (`name`, `value`, `op: set | add | remove`; commands and player triggers). `add` works on whole and decimal numbers, a missing variable counts as 0 and the default amount is 1. The value may hold placeholders, filled as plain text when the action runs. A broken limit is a *failure* outcome, so `on_failure` can react.
- Condition `var`: `name` (set), or `name <op> value` with `= != > >= < <=`. Order comparisons are numeric; `=` / `!=` compare numbers as numbers and text ignoring case. A dry run cannot see variables, so the editor's preview leaves a `var` condition undecided; the "test against an online player" button reads the real values.
- Placeholder `%var:<name>%`, empty when unset.
- Limits: names `[a-z0-9_]{1,32}`, values up to 256 characters, 32 variables per player.

**The `command` event.**
- `on: command` with `commands: [spawn, "warp *"]` (a name matches the command with any arguments; a pattern with a space matches the whole line; `*` matches anything; empty: every command) and `cancel: true`.
- Conditions and limits are checked synchronously in the event handler, so the decision is made before the command runs. The command is stopped when it is unsigned, signed without arguments, or from a client too old to sign. With signed arguments (`/msg`, `/me` …) it is not stopped, because Velocity would disconnect the player; the trigger still runs and the console says so once per trigger. On a Velocity build that does not report the signed state the command is not stopped either. The plugin's own `/velocityconduit` and `/vc` are never stopped, so a trigger cannot lock the administrators out.
- `%command%` is the command's name only; its arguments are matched against and then forgotten.
- Loading warns when `commands` / `cancel` are used with another event, and when `cancel: true` has no `commands` (it would stop every command its conditions let through).
- Both editors offer the two settings for command triggers (from the trigger schema); `velocityconduit editor trigger … set commands|cancel` works in chat.

**Cached backend status.**
- `integrations.server-status` in `config.yaml`: `off` (the default) or 5s–10m. The proxy integration pings every registered backend in the background on that interval (each ping times out after 5 s) and keeps the last answer; the interval is read before every round, so a reload applies a change.
- Placeholders `%proxy_server_status:<server>%` (online, offline, unknown), `%proxy_server_players:<server>%`, `%proxy_server_max:<server>%`; condition `server_up` (one server or a list, all must be up) for player and proxy-wide triggers. They read memory only; while the ping is off servers are unknown and `server_up` is false.

**Checks.** New `M17FCheck` (46): the variable rules; the state file round trip and every path that rebuilds a player record; `set_var`, `var` and `%var:%` against a real store; command triggers loaded from YAML and run through a real `TriggerManager` and `TriggerListener` with real Velocity `CommandExecuteEvent`s in each signed state; the settings, placeholders and `server_up` in both scopes. The golden vocabulary checks (`M13F6Check`, `M16cCheck`) were updated for the new names. Every new entry passes `M17ReferenceCheck` (documented, translated, example loads) and appears in the generated Wiki.

**Actions.**
- `connect` (`server`, placeholders allowed; commands and player triggers). Velocity's own "connecting…" messages are not shown. Outcome: success when the player arrives or is already there; failure, with `%failure_reason%`, when there is no such server, it cannot be reached, it refuses the player (its reason as plain text) or another plugin cancels the move.
- `tablist` (`header`, `footer`, `clear`). A side that is not given keeps what the player sees; `clear: true` removes both and cannot be combined with text.
- `clear_title` (`reset: true` also forgets the fade times).
- `kick` (`message`, optional: without it the client shows its own "Kicked by an operator"). **Privileged** (decision 3): `DraftInspector` treats it like a console command, so a draft that adds one needs the privileged permission and the console confirmation, and the Wiki says so.

**Conditions.**
- `time: "08:00-22:00"`, optionally followed by days (`sat,sun`, `weekdays`, `weekend`) and a time zone (`Europe/Berlin`); the end is excluded, a range past midnight belongs to its starting day; player and proxy-wide.
- `chance: 25` or `"25%"`, drawn each time it is checked; 0 and 100 warn that the result is fixed; player and proxy-wide.
- `client_version: ">= 1.20.5"` (> >= < <= =) or `"1.19 - 1.20.4"`, compared by protocol number through Velocity's own version list, so a version this Velocity does not know is a load error. A bare version is refused, because "1.20.5" could mean "exactly" or "at least".
- `run_count: "welcome"` (ran at least once) or `"welcome >= 3"`, read from the state file; only triggers with `max_times` or `cooldown` are counted.
- A dry run imagines no clock, draw, client or past run, so the editor's preview leaves these undecided; the test against an online player reads the real values.

**Placeholders.** `%time%` (21:05), `%date%` (2026-11-10), `%datetime:<style>%` with a fixed list of styles (`time`, `seconds`, `12h`, `date`, `dmy`, `mdy`, `full`; an unknown style is empty, so a message can never ask for an arbitrary pattern), `%random:<min>-<max>%` (whole numbers, both ends included, at most 10⁹ apart; otherwise empty), `%player_locale%` (`vi_vn`). The table in 4.3 named the style placeholder `%time:<pattern>%`; a placeholder is either plain or parameterised, so the styles became `%datetime:<style>%`.

**The `kicked` event.** `KickedFromServerEvent`, observed only (its result is never changed): `%kicked_from%` and `%kick_reason%` (plain text on one line, cut to 256 characters, kept only for the run). It fires both for a kick and for a refused connection.

**The `server` command type.** `server` (required) and `message` (optional, shown after arrival), with the usual `permission`, `aliases` and `sound`. A player already on that server, or one the move fails for, is told why in their language.

**Checks.** `M17FCheck` now has 96 checks: the connection outcomes with a recording player and fake connection requests (success, already there, unknown, refused with a reason, unreachable, cancelled), what `tablist`, `clear_title` and `kick` send, the privileged rule, the four conditions against a fixed clock and a fixed draw (including time zones, days and past midnight), version ranges by protocol, `run_count` against a real store, the placeholders against a fixed clock, a real `KickedFromServerEvent` through the `TriggerListener`, and a loaded `server` command. The vocabulary goldens `M6Check`, `M8cCheck`, `M11cCheck`, `M13F4Check`, `M13F5Check`, `M13F6Check`, `M13F7Check` and `M16cCheck` name the new entries.

**Still to verify on a real proxy:** stopping a command on 1.19.1+ clients (unsigned and signed-without-arguments), a `/msg` that is not stopped, the ping against a stopped backend; `connect` and `/lobby` to a running and a stopped server; the tab list header and footer; `kick` and its privileged confirmation; `on: kicked` when a backend kicks a player; `client_version` and `%player_locale%` with real clients.

## 6b. What was built in M17F.2 (2026-11-10)

**Command arguments (decision 4).** `arguments: true` on an `on: command` trigger passes the command's arguments as `%command_args%` (plain text, cut to 256 characters, only for the run). Without it, as before, only `%command%` (the name) reaches the actions. Both editors offer the setting.

**Resource packs.**
- Action `resource_pack` (`url` http(s), `hash` the SHA-1 as 40 hex characters, `required`, `prompt`; commands and player triggers). The pack's id is derived from its URL, so offering the same pack again replaces it. Without `hash` loading warns: the client then downloads the pack on every offer. **Privileged when `required: true`** (decision 3): a player who declines a required pack is disconnected; `DraftInspector` reads the `required` field and the Wiki says "Privileged when required is true".
- Event `on: resource_pack` with `%pack_status%`: `loaded`, `declined`, `failed` (download failed, invalid URL, reload failed) or `discarded`. Accepting and downloading are steps on the way and run nothing. The optional field `pack_status: [declined, failed]` picks the answers a trigger reacts to. The event fires for every pack the player answers, also those a backend server sends.

**Transfer.** Action `transfer` (`host`, placeholders allowed; `port`, default 25565). Always **privileged**. A client older than 1.20.5 is a failure and nothing is sent; the host is passed unresolved, so the proxy does not wait for DNS. The other server must accept transfers (`accepts-transfers` on that server).

**Server events.** `on: server_registered` and `on: server_unregistered` run once for the whole proxy (like `schedule`) with `%server%`; `proxy_conditions` apply. They are observed through a listener of their own, so a Velocity without these events only loses these two triggers (the console says so once). The proxy's clock never runs them.

**Conditions.**
- `locale: [vi, en_us]`: a language alone matches every country of it; case and `-` / `_` do not matter.
- `client_brand: [fabric, forge]`: the brand the client reports starts with one of them, ignoring case (`lunarclient` matches `lunarclient:v2.18…`). A client that has not sent its brand yet matches none.
- `server_online: "lobby >= 5"` (or just `lobby`: somebody is there), for player and proxy-wide triggers; read from the proxy's own count, never by pinging. The table in 4.2 suggested `server: lobby` with `min`/`max`; the one-line form matches `run_count` and fits the editors' text control.
- A dry run imagines none of these facts, so the editor's preview leaves them undecided.

**Placeholders.** `%run_count:<trigger>%` (from the state file, triggers with `max_times` or `cooldown`) and `%proxy_uptime%` (`40s`, `12m`, `3h 12m`, `2d 4h`, since the plugin started).

**The `alias` command type (decision 5).** `runs: "home %home%"` with the alias's own parameters (`command: /h [home:word?]`). It always runs as the player, with the player's permissions: a command the proxy knows runs on the proxy, any other is sent to the player's backend server as if they had typed it (so `/home` of a backend plugin works). An alias that names itself or one of its own aliases is refused, as is an empty `runs`.

**Not built: `book`.** Section 1.3 makes it depend on a real-proxy test of `openBook`, which this container cannot run. It stays planned; once the owner confirms that a book opens on a 1.20+ client through Velocity, it is a small addition.

**Checks.** `M17FCheck` now has 128 checks; the new 32 run real `CommandExecuteEvent`, `PlayerResourcePackStatusEvent`, `ServerRegisteredEvent` and `ServerUnregisteredEvent` objects through the listeners and a real `TriggerManager` (with a fake proxy for the broadcasts), the resource pack offer through a recording builder, transfer with a 1.20.5 and a 1.20.4 client, the privileged rule on drafts, the three conditions, the two placeholders against a fixed clock and a real store, and the alias on both paths. The goldens `M6Check`, `M8cCheck`, `M11cCheck`, `M13F4Check`, `M13F5Check`, `M13F6Check`, `M13F7Check` and `M16cCheck` name the new entries.

**Still to verify on a real proxy:** a required and an optional pack on a 1.20+ client (accept, decline, wrong hash), the privileged confirmation of a required pack and of `transfer`; `transfer` to a server with `accepts-transfers=true`; `server_registered` with a plugin that registers servers at run time; `/h` alias to a backend command and to a proxy command; `client_brand` with Fabric and vanilla; `%command_args%` with a real command.

## 6c. What was built in M17F.3 (2026-11-10)

**`run_random` instead of a nested `random`.** The `random` of section 4.1 would hold several nested action lists, which neither editor can edit today (an action list inside an action). As recommended, it became `type: run_random` with `triggers: [gift-coins, gift-key, gift-title]` and optional `weights: [6, 3, 1]` (one whole number from 1 to 1000 per trigger, all equal when left out; 2 to 20 triggers). It is a `run_trigger` whose target is drawn when the step runs: the picked trigger must listen to `chain`, its conditions and limits decide whether it starts, and the chain graph, the load warnings and the flow preview see every possible target. Player triggers only, like `run_trigger`.

**`last_seen`.** `last_seen: "> 7d"` (also `>=`, `<`, `<=`, any duration with ms/s/m/h/d) compares with the player's **previous** visit, i.e. when they left last time. The state file's last-seen time is moved as soon as a player joins, before the join triggers run, so the plugin notes the earlier value for the length of the visit (`Visits`, memory only). A first visit has no previous one and matches none; `first_join` is the condition for it.

**`on: locale_change`.** Velocity reports a client's settings on join and whenever any setting changes (view distance, skin parts …). The trigger runs only when the language differs from the one the client reported earlier in the same visit; the first report of a visit is only noted. `%previous_locale%` is the old language and `%player_locale%` the new one.

**Not built:** `chat` (decision 4: only if a server needs it) and `book` (waits for a real-proxy test).

**Checks.** `M17FCheck` has 140 checks; the 12 new ones cover the weighted draw, the load rules of `run_random`, a missing target warning, a draw through a real `TriggerManager` that starts only the picked chain trigger, `last_seen` against a fixed clock (8 days, 10 minutes, a first visit), the previous time kept on join and forgotten on leave, and real `PlayerSettingsChangedEvent`s (first report, same language, a change, a new visit).

**Still to verify on a real proxy:** a player who changes the client's language in the options menu; `last_seen` for a player who comes back after a while; `run_random` in a real chain.

## 6. Waves and order

| Wave | Content | Size |
|---|---|---|
| **M17F.1** | **done (2026-11-10):** per-player variables (`set_var`, `var`, `%var:%`), the `command` event with `commands` / `cancel`, the cached backend status (`integrations.server-status`, `%proxy_server_status:%`, `%proxy_server_players:%`, `%proxy_server_max:%`, `server_up`); actions `connect`, `tablist`, `clear_title`, `kick`; conditions `time`, `chance`, `client_version`, `run_count`; placeholders `%time%`, `%date%`, `%datetime:%`, `%random:%`, `%player_locale%`; event `kicked`; command type `server` | done |
| M17F.2 | **done (2026-11-10):** `resource_pack` action and event, `transfer`; conditions `locale`, `client_brand`, `server_online`; placeholders `%run_count:%`, `%proxy_uptime%`; events `server_registered` / `server_unregistered`; command type `alias`; `arguments` on command triggers. **Waiting for a real-proxy test:** `book` | done but `book` |
| M17F.3 | **done (2026-11-10):** `run_random` (the `random` action as a weighted pick of chain triggers), `last_seen` condition, `locale_change` event. **Only if a server needs it:** `chat` | done but `chat` |

Each wave ships when its items pass the checklist of section 3 and the full suite (CI).

## 7. Acceptance

- `tools/check/run.sh` passes, including `M17ReferenceCheck` with every new entry, and a runtime check per new item.
- Each new item appears in the Wiki reference, in Weditor's pickers and in the Chat editor without a hand-written list.
- Proxy-wide triggers refuse player-only items with a clear error, as they do today.
- A real-proxy pass by the owner per wave: each action on a real client, each event fired by the real proxy, the privileged confirmation for `kick` / `transfer`.

## 8. Open decisions

1. **Decided 2026-11-10 — first wave:** M17F.1 as in section 6; done.
2. **Decided 2026-11-10 — release:** first M17F.1 in `1.2.0-beta.9`, after beta.8. Revised the same day by the owner: **all of M17 and M17F (M17F.1–M17F.3) ship together in `1.2.0-beta.8`**. The polish and the new vocabulary are then tested in one pre-release, so its real-proxy and real-browser lists are longer.
3. **Decided 2026-11-10 — privileged list** as in section 5: `kick` and `transfer` always privileged, `resource_pack` when required, `connect` and the `server` type not privileged. `kick` is privileged in M17F.1; the others arrive in M17F.2.
4. **Decided 2026-11-10 — command and chat events:** the `command` event passes the command name only, and arguments when a trigger asks for them (`arguments: true`, built in M17F.2); `chat` only if a server needs it (wave 3), and never stored.
5. **Decided 2026-11-10 — `alias` command type:** yes, running as the player only; built in M17F.2.
6. **Decided 2026-11-10 — per-player variables** in M17F.1; done.
7. **Decided 2026-11-10 — blocking commands** in M17F.1 with the `command` event; done. Chat is observed only (wave 3).
8. **Decided 2026-11-10 — backend status** in M17F.1; done. The MOTD stays a small separate feature, if wanted.
