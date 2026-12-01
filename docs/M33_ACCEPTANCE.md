# M33 — Acceptance record

What scripts proved, what a person tested, and what is still open, kept apart ([M33 scope](M33_PLUGIN_INTEGRATIONS_SCOPE.md)
section 9). Nothing is listed as tested by a person unless one did.

## Summary (2026-12-01)

| Part | Automated check | Real-proxy scenario | Still for a person |
|---|---|---|---|
| M33a VeloAuth as published | `M33aCheck` 22 | `veloauth` 20, VeloAuth 1.6.3 | `embedded`, `premium`, `bedrock` |
| M33b LuckPerms | `M33bCheck` 33 | `luckperms` 16, LuckPerms 5.5.71 | contexts, a shared database |
| M33c Bedrock (Floodgate or Geyser) | `M33cCheck` 21 | `bedrock` 9, Floodgate 2.2.5 and Geyser 2.12.1 | a Bedrock client |
| M33d MiniPlaceholders | `M33dCheck` 21 | `miniplaceholders` 9, MiniPlaceholders 3.2.0 | other expansions, another plugin's text |
| M33e Maintenance | `M33eCheck` 18 | `maintenance` 12, Maintenance 5.1.1 | timers, Maintenance 4 |
| M33f LimboAuth, AuthMeVelocity | `M33fCheck` 14 | `limboauth` 17 (1.1.14), `authmevelocity` 6 (binds) | a login through AuthMe |
| M33g LibertyBans | `M33gCheck` 13 | `libertybans` 11, LibertyBans 1.1.4 | a mute, an IP ban |

Not done, and why:
- **nLogin and JPremium:** no public build or API docs could be read.
- **LiteBans:** it needs its API jar at build time and a paid licence to run.

These keep `external_auth_success` (for logins) or `console_command`.

## M33g — Punishments (LibertyBans)

**Automated, no proxy:** `M33gCheck` (12 checks) with a fake LibertyBans under its real class and method names (as read
from LibertyBans 1.1.4: Omnibus, `PostPunishEvent`, `PostPardonEvent`, `Punishment`, `PlayerVictim`, `PlayerOperator`).
It covers:
- binding: absent, missing API, active;
- a permanent ban;
- a timed mute from the console;
- a pardon with who lifted it;
- the listeners unregistered on stop;
- `off`;
- the vocabulary.

The check caught one bug before any real run: the pardon listener read the punishment through `PostPunishEvent`'s getter.

**Real proxy, by script** (`tools/check/real-proxy-acceptance.cjs libertybans`), 2026-12-01: 11 checks passed.
- **Setup:** LibertyBans 1.1.4 from Modrinth, Velocity 3.5.1.
- **Events:** from the console, `warn`, `ban <player> 1h` (the player offline) and `unban` ran `libertybans_punished`
  twice and `libertybans_pardoned` once. The type, the reason, `console`, `permanent` / `1h` and the player's name
  were all right.

**Not done:** LiteBans. Its listener is an abstract class, so it needs LiteBans' API jar from JitPack at build time, and
it cannot be run without a paid licence.

**By a person: not yet.** **Still open:** a mute (needs SignedVelocity on the proxy and backends), a punishment by a
player, an IP ban.

## M33f — Other login plugins

**Automated, no proxy:** `M33fCheck` (14 checks) with fake LimboAuth and AuthMeVelocity builds under their real class and
accessor names (as read from LimboAuth 1.1.14 and AuthMeVelocity 4.3.0), each in its own class loader. It covers:
- login and register events;
- LimboAuth letting a player through (`needAuth`: session or premium);
- an event without a player;
- a build whose event no longer leads to a player, and one without the events;
- `off`;
- the login-source list.

**Real proxy, by script**, 2026-12-01:
- **`real-proxy-acceptance.cjs limboauth`** (17 checks), with LimboAuth 1.1.14 and LimboAPI 1.2.0 (the newest; Elytrium
  publishes them as betas), Velocity 4.3.1, and premium lookups off:
  - a bot that never logs in runs nothing;
  - `/register` runs `register`;
  - the next visit, which LimboAuth remembered, runs `session`;
  - after a restart, `/login` runs `login`;
  - none of these runs twice.
  - LimboAPI's last "release" (1.1.26) asks for a newer Velocity than 3.5.1 and does not run on 4.3.1.
- **`real-proxy-acceptance.cjs authmevelocity`** (6 checks): AuthMeVelocity 4.3.0 binds (`[OK] AuthMeVelocity 4.3.0:
  active`).

**Not checked:** nLogin (not on Modrinth; its API docs refuse automated reads) and JPremium (paid, closed). They keep
`external_auth_success` through `/velocityconduit auth`.

**By a person: not yet.** **Still open:** a login through AuthMe on a Paper backend, and LimboAuth's premium and Floodgate
paths with real accounts.

## M33e — Maintenance

**Automated, no proxy:** `M33eCheck` (18 checks) with Maintenance's real API 5.0.0. A fake `MaintenanceProxy` is set
through `MaintenanceProvider`, and its events are delivered to the listeners the integration registered. It covers:
- not installed and not ready;
- placeholders, and conditions for players and the proxy;
- both events;
- Maintenance throwing: neither value met;
- listeners inert after stop;
- `off`;
- no reference to Maintenance in the integration class.

**Real proxy, by script** (`tools/check/real-proxy-acceptance.cjs maintenance`), 2026-12-01: 12 checks passed.
- **Setup:** Maintenance-Velocity 5.1.1 from Modrinth on Velocity 4.3.1. On Velocity 3.5.1 Maintenance 5.1.1 does not
  load at all (`NoSuchMethodError` in Adventure); VelocityConduit then reported it as not installed and warned about
  the triggers that use it.
- **Network maintenance:** with the bot whitelisted, `maintenance on` and `maintenance off` ran `maintenance_changed`
  with `on`, then `off`.
- **One server:** `maintenance on survival` ran `maintenance_server_changed` with `survival`. On the next visit
  `%maintenance_servers%` listed it (beside Maintenance's sample `PaperServer1`) and `maintenance_server: survival`
  was met.

**By a person: not yet.** **Still open:** Maintenance's timers (`maintenance starttimer`), and Maintenance 4.x.

## M33d — MiniPlaceholders, both ways

**Automated, no proxy:** `M33dCheck` (21 checks) with MiniPlaceholders' real API 3.1.0 (its expansion registry is static
and works without a proxy). It covers:
- the parser with another plugin's tags: a receiver or none, a legacy text, an unknown tag, a value that looks like a
  tag, a tag that throws;
- the expansion registered, read by another text and withdrawn on stop;
- `off`;
- the integration class holds no reference to MiniPlaceholders.

**Real proxy, by script** (`tools/check/real-proxy-acceptance.cjs miniplaceholders`), 2026-12-01: 9 checks passed.
- **Setup:** MiniPlaceholders-Velocity 3.2.0 from Modrinth (built against API 3.1.0: binary compatible), Velocity 3.5.1.
- **Start-up:** `[OK] MiniPlaceholders 3.2.0: active, both ways: …`.
- **Both ways at once:** a message `<velocityconduit_player_name>` is resolved by MiniPlaceholders, answered by the
  expansion VelocityConduit registered.
- **Legacy text:** an `&` text keeps the tag as written.

**By a person: not yet.** **Still open:** another expansion's tags (LuckPerms, Player) in a real message, and VelocityConduit's
placeholders in another plugin's text (a tab list plugin).

## M33c — Bedrock players (Floodgate or Geyser)

**Automated, no proxy:** `M33cCheck` (21 checks) with fake Floodgate and Geyser builds under their real class and
method names, each in its own class loader, with non-public implementations so every call goes through the API
interfaces. It covers:
- both installed (Floodgate used);
- Geyser alone;
- Floodgate not ready (Geyser used instead);
- a Floodgate without that API;
- every condition and placeholder;
- a throwing Floodgate;
- `off`.

**Real proxy, by script** (`tools/check/real-proxy-acceptance.cjs bedrock`), 2026-12-01: 9 checks passed, twice.

- Floodgate 2.2.5 build 141 (from GeyserMC's download API, sha256 verified), Velocity 3.5.1:
  `[OK] Bedrock (Floodgate or Geyser) 2.2.5-SNAPSHOT (b141-81b65cc): active, through Floodgate`.
- `VC_BEDROCK_WITH=geyser`: Geyser 2.12.1 build 1317 alone: `… active, through Geyser`.
- In both, a Java player reads as one: `bedrock: false` is met, `bedrock: true` is not, the placeholders are
  empty, and nothing is logged about asking the plugin.

**By a person: not yet.** **Still open:**
- a real Bedrock client: `bedrock: true`, the device, input and name, a linked account;
- Floodgate and Geyser together on one proxy.

## M33b — LuckPerms

**Automated, no proxy:** `M33bCheck` (33 checks): the real `LuckPermsHook` against LuckPerms' own API interfaces
(net.luckperms:api 5.5), faked and registered through `LuckPermsProvider`; the integration class holds no reference to
LuckPerms.

**Real proxy, by script** (`tools/check/real-proxy-acceptance.cjs luckperms`), 2026-12-01: 16 checks passed.

- **Setup:** LuckPerms-Velocity 5.5.71 from Modrinth (sha512 verified, H2 storage), Velocity 3.5.1 build 615,
  VelocityConduit 1.7.1 with M33b. A group `vip` with prefix `&6[VIP]` and meta `rank-color: gold` is made with
  `lpv` console commands.
- **Start-up:** `[OK] LuckPerms 5.5.71: active`.
- **New player:** `%luckperms_group%` is `default`, with no prefix or meta, and `luckperms_group: vip` is not met.
- **Online changes:** `lpv user … parent add vip` runs `luckperms_group_added` with `vip`, and `parent remove`
  runs `luckperms_group_removed`.
- **Offline change:** `parent set vip` while the player is away runs no event. On the next visit the placeholders
  read `vip`, the prefix `[VIP]` as plain text and the meta `gold`, and `luckperms_group: vip` is met.

**By a person: not yet.** **Still open:**
- LuckPerms with contexts (per-server groups);
- a LuckPerms on a database shared with backends;
- LuckPerms 5.4.

## M33a — VeloAuth as published

**Automated, no proxy:** `M33aCheck` (22 checks) with fake VeloAuth builds; `M16aCheck` (the fork's event path);
`M5Runtime` (once per visit per source).

**Real proxy, by script** (`tools/check/real-proxy-acceptance.cjs veloauth`), 2026-12-01: 20 checks passed.

- **Setup:** VeloAuth 1.6.3 from Modrinth (sha512 verified), Velocity 4.3.1 build 45, VelocityConduit 1.7.1 with M33a.
  VeloAuth's default `external` auth server `limbo` and the backends `lobby` and `survival` are NanoLimbo instances.
  VeloAuth's premium lookups are switched off for the test.
- **Start-up:** `[OK] VeloAuth 1.6.3: active, through its auth server: …`; `integrations info veloauth` says the same.
- **Never logs in:** a bot that never logs in stays on the auth server, and `veloauth_auth_success` does not run.
- **`/register`:** VeloAuth moves the bot to `lobby`, and the trigger runs once with `%auth_method%` `offline`.
- **Next visit:** VeloAuth asks for `/login` again (it keeps no session across a disconnect), and the trigger runs once
  with `offline`.
- **Same visit, second server:** the console moves the bot to `survival`, and the trigger does not run again.
- **History and errors:** `/velocityconduit history` shows one run per visit, and nothing is logged about asking
  VeloAuth.

Learned on the way:
- VeloAuth denies a logged-in player who tries to go back to the auth server, so there is no second arrival from it.
- VeloAuth's `/logout` disconnects the player.

**By a person: not yet.**

**Still open:**
- **`embedded` auth server.** It is registered with the proxy like any server and recognised by the same
  `isAuthServer`, but has not been run: it downloads its runtime on first start.
- **`premium`.** Needs an online-mode proxy and a real Mojang account, with and without `premium.bypass-auth-server`.
- **`bedrock`.** Needs Floodgate, Geyser and a Bedrock client.
- **A Velocity older than 4.3.1.** VeloAuth itself now asks for 4.3.1.
