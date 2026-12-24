# M38c — More plugins: what each one offers, and what was built

**Status:** Built 2026-12-24 by Claude, released as `1.10.0`. LibreLogin, NuVotifier, ajQueue, SayanVanish and TAB are in;
PAPIProxyBridge is left out (below).
**Audience:** Contributors, QA.
**Scope:** section 6 of [M38](M38_PRESETS_AND_DEFAULTS_SCOPE.md). The pattern is M33's: read and react only, names of our
own, vocabulary that exists without the plugin, outside text never expanded, `integrations.<id>: off`, an error limit.

Each was read in its **released jar**, not only its source, and then run on a real proxy. All five are read by reflection,
by class name in the plugin's own class loader, so the build needs no new library and nothing of theirs is shipped.

## What was found

| Plugin | Read in | Reached through | Threads and cost |
|---|---|---|---|
| **LibreLogin** `librelogin` | 0.24.0 | `VelocityBootstrap.getLibreLogin()` → its own event bus → `AuthenticatedEvent` with `LOGIN`, `REGISTER`, `PREMIUM`, `SESSION` | it calls listeners in the middle of letting the player in, so nothing may be thrown back at it |
| **NuVotifier** `nuvotifier` | 2.7.3 | `VotifierEvent`, an ordinary Velocity event holding the `Vote` | fired and forgotten; no player, often nobody online by that name |
| **ajQueue** `ajqueue` | 2.9.1 | `AjQueueAPI.getInstance()`: queue manager, `SuccessfulSendEvent` | queues are in the proxy's memory; a listener cannot be removed |
| **SayanVanish** `sayanvanish` | 1.7.2 | `SayanVanishVelocityAPI.getInstance().isVanished(id, true)`, two Velocity events | `true` answers from memory, `false` asks its database |
| **TAB** `tab` | 6.3.0 | `TabAPI.getInstance()`: placeholder manager, event bus | TAB asks on its own threads, once a second here |

## What the jars changed in the plan

- **SayanVanish repeats itself.** It fires "vanished" or "not vanished" for *every* player each time they reach a server,
  and again from its own check. Passed on as they come, `vanish_ended` would run for everyone who joins. So only a change
  counts: the first report of a visit is how the player came in, and nothing runs for it.
- **TAB forgets every placeholder on `/tab reload`.** It says when it has loaded again, and they are offered again then.
- **TAB reads what it is given.** Colour codes, tags and other `%placeholders%` inside a value would work, and a value can
  be something a player typed. A value therefore loses its codes and tags, and its `%` signs when there are two or more.
- **Our names in TAB have a prefix**, `%velocityconduit_var:coins%`, the same as in MiniPlaceholders. TAB has names of its
  own, and one of ours without a prefix could take the place of one of them.
- **LibreLogin stops the proxy** after writing its first config. That is its own doing, and worth knowing in a test.

## What `vanished: false` means

It is written on a "left the network" message, so the wrong answer either silences that message or gives hidden staff away.

| On the proxy | `vanished: true` | `vanished: false` |
|---|---|---|
| no vanish plugin, or `integrations.vanish: off` | not met | **met**: nobody can be hidden. No warning when loading, none in the check-up |
| SayanVanish, working | met when hidden | met when not hidden |
| SayanVanish that cannot be read, or switched off after errors | not met | **not met**: nobody knows, and a message that stays away is better than one that gives staff away |

This is the one condition that can be met without its plugin. `bedrock: false` and `ajqueue_queued: false` stay as they
were: not met when nothing can be asked.

## PAPIProxyBridge: not taken

`%papi:<placeholder>%` was to be added only if there was a clean way. There is none in 1.8.4:

- Its API only answers later. A value is asked of the backend with a plugin message, with a one-second limit and three tries.
- Our placeholders are read at once, while a message is built or a condition is checked. Waiting would hold up an event for
  every player.
- Keeping the last answer would show nothing the first time and an old value afterwards. In a condition, or in a console
  command, a wrong value is worse than none.

It becomes possible when a trigger can have a step that waits for a value. That is a feature of its own.

## What proves it

**By a check:** `M38cCheck` (43 at the time of writing), with fake builds that have the real class and method names: each
plugin active, missing, not ready, of another shape, and failing.

**By a script on a real proxy:** `real-proxy-acceptance.cjs`, on Velocity 3.5.1, with the released plugins and a bot.

| Scenario | What was seen |
|---|---|
| `librelogin` | no event for a player who never logs in; `register`, `session` and `login`, once each |
| `nuvotifier` | NuVotifier's own test vote for someone offline, with the name and the site |
| `ajqueue` | first in line for a paused server, then sent: `ajqueue_sent` once, already on that server |
| `vanish` | hidden, shown, hidden, and another server: three events, no more; who leaves hidden is not announced, and who joins hidden is not a change |
| `tab` | our placeholders in TAB's header, and again after TAB reloads |

**Open, for a person:** a vote from a real voting site; `/vanish` on a Paper backend, which needs a database that the
servers and the proxy share; LibreLogin with premium players; ajQueue's groups and priorities; TAB's scoreboard and name tags.
