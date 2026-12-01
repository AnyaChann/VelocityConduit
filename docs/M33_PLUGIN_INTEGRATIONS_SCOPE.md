# M33 — VeloAuth as it is published, and the popular proxy plugins: Scope

**Status:** Drafted 2026-12-01. Every decision in section 11 was taken the same day: the owner agreed to each
recommendation, except that nothing is proposed to the VeloAuth repository (decision 1). **M33a implemented
2026-12-01** ([note](M33A_VELOAUTH_DESIGN.md), [acceptance](M33_ACCEPTANCE.md)); **M33b implemented 2026-12-01**
(LuckPerms, on the shared `PluginApiIntegration`, [acceptance](M33_ACCEPTANCE.md)); **M33c implemented 2026-12-01**
(Bedrock, see 5.4); **M33d implemented 2026-12-01** (MiniPlaceholders, see 5.5); **M33e implemented 2026-12-01** (Maintenance, see
5.6); **M33f implemented 2026-12-01** (LimboAuth and AuthMeVelocity, see 5.2); **M33g implemented 2026-12-01**
(LibertyBans, see 5.7); **M33h done 2026-12-01** (Wiki, Configuration Reference, README, acceptance record). Every
part is in at code level and has a real-proxy scenario in `tools/check/real-proxy-acceptance.cjs`; what a person still
has to try is in [M33_ACCEPTANCE.md](M33_ACCEPTANCE.md).
**Milestone:** M33, following M32 (`1.7.0`, the public API) and `1.7.1`. It takes up the candidates
[M16](M16_INTEGRATION_OVERHAUL_SCOPE.md) section M16d left for later: permission and group data, a placeholder bridge,
Bedrock identity, and more login plugins.
**Audience:** Project owner, contributors, QA.

## 1. Why

**VeloAuth support only works with a fork.** VelocityConduit listens for
`net.rafalohaki.veloauth.api.event.PlayerAuthenticatedEvent`. The Configuration Reference already calls this "the
forked build with `PlayerAuthenticatedEvent`". The VeloAuth that server owners download has no such event (section 4.1),
so on their proxies:

- VeloAuth is reported as *incompatible* ("no event");
- `veloauth_auth_success` loads with a warning and never runs.

The most common reason to install VelocityConduit next to VeloAuth, "do something when the player has logged in", does
not work with the published VeloAuth.

**Other popular plugins are only reachable through workarounds.** On a proxy, server owners most often combine
VelocityConduit with:

- a permission plugin (LuckPerms);
- Bedrock players (Geyser and Floodgate);
- placeholders (MiniPlaceholders);
- maintenance mode (Maintenance);
- punishments (LibertyBans, LiteBans);
- another login plugin (LimboAuth, nLogin, AuthMeVelocity, JPremium).

Today the only bridges are:

- `console_command` running the other plugin's commands (it can act, but cannot read);
- `/velocityconduit auth`, for a login plugin that can run a console command after a login.

Nothing can read a player's group, tell a Bedrock player apart, show another plugin's placeholder, or react when
maintenance starts or a player is banned.

M32 lets those plugins integrate themselves through the API. That depends on their authors. M33 builds the common cases
in, the way VeloAuth and the proxy are built in (M16).

## 2. Goals

1. **The published VeloAuth works.** `veloauth_auth_success` runs on an unmodified VeloAuth, with `%auth_method%` as
   good as VeloAuth makes it observable. The fork, and any future VeloAuth that ships an event, keep working and are
   preferred when present.
2. **One integration per plugin, all built the same way.** Each plugin in section 5 is an `Integration` of kind
   `PLUGIN`:
   - discovered, reported, isolated and switched off (`integrations.<id>: off`) like VeloAuth;
   - its vocabulary (events, conditions, placeholders) is declared whether or not the plugin is installed;
   - so a definition stays valid, warns "needs X", and shows a "Needs X" badge in Weditor.
3. **Read and react; acting stays with the plugin's own commands.** Integrations add events, conditions and
   placeholders. Changing another plugin's data (add a group, ban, start maintenance) stays a `console_command` with
   that plugin's command, which is already privileged and reviewed (decision 4).
4. **Never block, never trust.**
   - Every read is cached or already in memory, and returns empty text on a miss.
   - Every value from another plugin is outside text (the M32 rule: it may not split a console line).
   - A plugin that throws or hangs is cut off like any integration (call timeout, failure threshold).
5. **Shown everywhere.** Every new event, condition and placeholder has a name, a sentence, an example and a
   translation (en, vi). The Wiki reference pages and both editors list it, which `M17ReferenceCheck` enforces.
6. **Proven on a real proxy.** `tools/check/real-proxy-acceptance.cjs` grows a section per plugin that can run without
   a person: it downloads the real plugin from Modrinth or Hangar, checksum verified. Anything only a person can test
   (a Bedrock client, a second backend) is listed in an acceptance record and never claimed as done until it is.

## 3. Non-goals

- **Writing another plugin's data.** No `luckperms_add_group` or `ban` action; `console_command` already does it with
  the plugin's own commands (decision 4).
- **Shading or bundling another plugin**, or downloading one at run time. Integrations bind to what the server already
  has.
- **Backend (Paper) plugins.** VelocityConduit lives on the proxy. PlaceholderAPI, AuthMe and Vault are reached only
  through a proxy-side plugin that bridges them (AuthMeVelocity, for example).
- **Hot-plugging.** Installing or removing a plugin still needs a restart to change the vocabulary (M16 decision 2).
- **A generic "any plugin's event" trigger by class name.** It is too sharp to give admins; another plugin that wants
  this uses the M32 API.
- **Changing the M32 API.** M33 uses the same `Integration` interfaces internally; it adds nothing to
  `com.bachcter.velocityconduit.api`.

## 4. What is known today (research, 2026-12-01)

Each integration starts with a research note: the exact API, the version range, the threading rules and a compatibility
test (the M16 rule). This section records what was checked while drafting, so the notes start from facts and not from
memory.

### 4.1 VeloAuth (rafalohaki/VeloAuth)

| Finding | Source |
|---|---|
| No public API and no events. The source tree of `main` (360 entries), `staging` and the tag `v1.6.0` has no `api` package. GitHub records no commit ever touching `api/event/PlayerAuthenticatedEvent.java`. | GitHub tree and commits API, 2026-12-01 |
| A successful `/login` or `/register` ends in the package-private `command.PostAuthFlow.execute`, which checks premium status, updates the cache, starts a session and transfers the player to a backend. It fires no event. | `src/main/java/net/rafalohaki/veloauth/command/PostAuthFlow.java` |
| `config.Settings` has public `getAuthServerName()` and `getAuthServerMode()` (`external` or `embedded`), plus `isPremiumBypassAuthServerEnabled()` and `isFloodgateBypassAuthServerEnabled()`. | `config/Settings.java` |
| The README asks for Velocity 4.3.1 or newer (it builds against the 4.3.1 API) and Java 25. Modrinth still says "3.4.0+ / 3.5.x" and Java 21. Last Modrinth update 2026-11-28, about 12k downloads. | README; Modrinth API |

**Consequence:**
- A published VeloAuth can only be followed by observing it: VeloAuth's auth server, then the move to a real backend.
- An event added upstream would remove the guess, but none is asked for (decision 1).
- Its public `Settings` getters can be read by reflection, but they are internal classes, not an API. A rename breaks
  them, and that must show as *incompatible*, not as wrong behaviour.

### 4.2 The others

| Plugin | Confirmed | Still to verify in the research note |
|---|---|---|
| **LuckPerms** | (none here; the wiki page did not render) | `LuckPermsProvider.get()`, `User#getPrimaryGroup()`, `getCachedData().getMetaData()` prefix/suffix/meta, `InheritanceNode` checks, `NodeAddEvent`/`NodeRemoveEvent`/`UserDataRecalculateEvent`, which reads are safe off the main path |
| **Floodgate** | `FloodgateApi.getInstance()`, `isFloodgatePlayer(UUID)`, `getPlayer(UUID)` for online players ([wiki](https://wiki.geysermc.org/floodgate/api/)) | `FloodgatePlayer` getters (device OS, input mode, linked account, Java username); Geyser's `GeyserApi.api().isBedrockPlayer(UUID)` when only Geyser is on the proxy |
| **MiniPlaceholders** | `Expansion.builder(name).audiencePlaceholder(...).globalPlaceholder(...).build()` then `register()`; `MiniPlaceholders.audiencePlaceholders()` returns a `TagResolver`; Velocity 3.5+ ([README](https://github.com/MiniPlaceholders/MiniPlaceholders)) | Package names, current version, global vs audience resolvers on the proxy |
| **Maintenance** (kennytv) | `MaintenanceProvider.get()` (null until loaded), `MaintenanceProxy` cast on a proxy, `isMaintenance()`, `getServer(name)`, `isMaintenance(Server)`, `getEventManager().registerListener(listener, MaintenanceChangedEvent.class)` ([wiki](https://github.com/kennytv/Maintenance/wiki/API), edited 2024-05-18) | Current version (wiki shows 4.2.1; Hangar has 5.x), a per-server change event |
| **LimboAuth** (Elytrium) | An event API exists: 1.1.13 added `ChangePasswordEvent`. Latest release 1.1.14 ([releases](https://github.com/Elytrium/LimboAuth/releases)). Needs LimboAPI. | The login/register event names and fields, the year of the last release (maintenance status) |
| **nLogin** | Has a developer API (Maven 10.4) whose events may fire asynchronously | Everything about Velocity: the docs returned HTTP 403 to automated reads |
| **LibertyBans** | Supports Velocity 3 and 4; Java 17; its API is the `bans-api` module; mutes on Velocity need SignedVelocity ([README](https://github.com/A248/LibertyBans)) | Entry point, punish/pardon event names and fields |
| **AuthMeVelocity, JPremium, LiteBans** | (not checked yet) | Whether each has a proxy-side event for a login or a punishment, and its version range |

## 5. The integrations

Names follow the existing rules:

- events, placeholders and conditions are namespaced `<id>_<name>`;
- login events are one per source (`<id>_auth_success`, setting `%auth_method%`);
- the config key is `integrations.<id>: auto | off`.

Everything below is the proposal the research notes confirm or trim.

### 5.1 VeloAuth, published build (`veloauth`)

Three ways to know a player has logged in, tried in order at discovery. The report says which is in use:

1. **An event**, the fork's `PlayerAuthenticatedEvent` (today's bridge, unchanged).
2. **Observed.** The first time in a visit that the player is on a server VeloAuth does not count as its auth
   server, they have logged in, and `veloauth_auth_success` runs once per visit. VeloAuth itself answers which server
   is its auth server (`getConnectionManager().isAuthServer(RegisteredServer)`, by reflection). `%auth_method%`:
   - `premium` for an online-mode account (through the auth server or past it);
   - `bedrock` for a player who is not premium and went straight to a backend (VeloAuth's Floodgate bypass);
   - `offline` for everyone else: a password login, a registration or a session (VeloAuth does not say which).
3. **Neither:** *incompatible*, with the reason, as today.

- **Embedded mode.** VeloAuth's embedded auth server is registered with the proxy too (on loopback), and
  `isAuthServer` recognises it, so both modes are covered the same way.
- **Safety: no false logins.** VeloAuth denies every connection to another server until the player has logged in
  (its `ServerPreConnectEvent` handler runs first and fails closed). A player who disconnects from the auth server
  never fires. A player sent back to the auth server (`/logout`) does not fire twice in one visit.
- **No `veloauth_logged_in` condition** (dropped while researching, 2026-12-01): a player who has not logged in can
  only be on the auth server, so `server: <auth server>` (or `not:` it) already says it. The `auth_method` condition
  stays core and gains the values `offline` and `bedrock`.
- **Research note:** [M33A_VELOAUTH_DESIGN.md](M33A_VELOAUTH_DESIGN.md).

### 5.2 Other login plugins (`limboauth`, `nlogin`, `authmevelocity`, `jpremium`)

Each one, only if its research note finds a proxy-side login event, gets:

- `<id>_auth_success`, with `%auth_method%` from what the plugin reports (`login`, `register`, `premium`, `session`…);
- optionally `<id>_register` and `<id>_logout`, when the plugin has them and they are distinct.

A plugin without such an event stays on `external_auth_success` through `/velocityconduit auth`, and the Wiki shows
how to wire it.

**As built (2026-12-01):**
- **LimboAuth.** `limboauth_auth_success` comes from its `PostAuthorizationEvent` / `PostRegisterEvent` (`login`,
  `register`). LimboAuth fires nothing when it lets a player through without a password, so its public
  `needAuth(Player)` is asked as they reach a server: `session`, or `premium` for an online-mode account.
- **AuthMeVelocity.** `authmevelocity_auth_success` comes from `ProxyLoginEvent` / `ProxyRegisterEvent`.
- **How they are read.** Both are read by reflection (no API jar is published for either), through one
  `LoginPluginIntegration`.
- **Not done.** No separate `_register` / `_logout` events (`%auth_method%` says register). nLogin and JPremium could
  not be checked (no public build to read) and stay on `/velocityconduit auth`.

### 5.3 LuckPerms (`luckperms`)

| Kind | Name | Meaning |
|---|---|---|
| placeholder | `%luckperms_group%` | the primary group |
| placeholder | `%luckperms_prefix%`, `%luckperms_suffix%` | from cached meta, inserted as MiniMessage text like any placeholder |
| placeholder | `%luckperms_meta:<key>%` | a meta value |
| condition | `luckperms_group: <group>` | the player is in the group, inherited groups included |
| condition | `luckperms_permission: <node>` | the permission as LuckPerms resolves it with context, beside the core `permission` leaf, which asks Velocity |
| event | `luckperms_group_added`, `luckperms_group_removed` | a group was added or removed for an online player; `%luckperms_changed_group%` |

- **Reads:** only from LuckPerms' cached data of online users. An offline user is never loaded.
- **Events:** only for online players, and debounced, since one command can change several nodes.

### 5.4 Bedrock players (`floodgate`, falling back to `geyser`)

| Kind | Name | Meaning |
|---|---|---|
| condition | `bedrock: true \| false` | Floodgate's `isFloodgatePlayer`, else Geyser's `isBedrockPlayer` |
| placeholder | `%floodgate_device%`, `%floodgate_input%` | device OS and input mode, when the note confirms the getters |
| placeholder | `%floodgate_java_name%`, condition `floodgate_linked` | a linked Java account |

There is no event: a Bedrock player is a `join` like anyone else, and `bedrock: true` filters it.

**As built (2026-12-01):**
- **One integration.** It has the id `bedrock` (Floodgate preferred, else Geyser), so the names do not depend on which
  plugin answers. The placeholders are `%bedrock_device%`, `%bedrock_input%` and `%bedrock_username%` (instead of
  `floodgate_…`), and the conditions are `bedrock` and `bedrock_linked`.
- **Reflection.** Floodgate and Geyser publish their API only as snapshots (OpenCollab's repository has no release),
  so by decision 2 they are read by reflection, through their API interfaces.

### 5.5 MiniPlaceholders (`miniplaceholders`), both directions

1. **Theirs in our messages.** A `message`, `title`, `actionbar` or `broadcast` may use MiniPlaceholders tags
   (`<luckperms_prefix>`, `<server_online>` …). They are resolved through `MiniPlaceholders.audiencePlaceholders()` and
   the global resolver when the text is rendered, for the receiving player.
   - Never in `console_command` or any command line: there a tag stays literal.
   - A tag only resolves where MiniMessage is already the format (M13 format detection).
2. **Ours in theirs.** An expansion `velocityconduit` offers:
   - read-only values such as `<velocityconduit_var:<name>>` (the player's variable);
   - `<velocityconduit_cooldown:<trigger>>`.
   Other plugins' MiniMessage text (tab lists, chat) can then show them. The expansion is registered at start-up when
   MiniPlaceholders is active and unregistered when the integration is off.

**As built (2026-12-01):**
- **Every placeholder exposed.** The expansion offers every `%placeholder%` of the registry (player ones as audience
  placeholders, proxy ones as global), so `<velocityconduit_var:<name>>` is one of them. There is no separate
  cooldown tag.
- **Built against API 3.1.0.** It is the newest whose bytecode the release build's JDK 21 reads; 3.2.0 (Java 25) runs
  it.
- **Legacy texts unchanged.** A legacy `&` text never becomes MiniMessage because of one of their tags.

### 5.6 Maintenance (`maintenance`)

| Kind | Name | Meaning |
|---|---|---|
| event (proxy) | `maintenance_changed` | maintenance turned on or off; `%maintenance_enabled%` |
| condition | `maintenance: true \| false` | the whole network |
| condition | `maintenance_server: <server>` | a backend in maintenance |
| placeholder | `%maintenance_enabled%` | `true` / `false` |

**As built (2026-12-01):**
- **Events.** `maintenance_server_changed` was added beside `maintenance_changed` (Maintenance's API has both). The
  events' value is `%maintenance_state%` (`on` / `off`), because a value may not share the placeholder's name.
- **Conditions.** They also exist in `proxy_conditions`, and `%maintenance_servers%` was added.
- **Unknown state.** When the state cannot be read, neither `true` nor `false` is met.

### 5.7 Punishments (`libertybans`, `litebans`)

| Kind | Name | Meaning |
|---|---|---|
| event (proxy) | `<id>_punished` | a ban, mute, warn or kick was issued |
| event (proxy) | `<id>_pardoned` | a punishment was lifted |

- **Event values:** `%punish_type%`, `%punish_reason%`, `%punish_operator%`, `%punish_duration%`, `%punished_name%`.
  The target may be offline, so these are proxy events with the name as a value, not player events.
- **Reason text:** the reason is typed by staff and shown verbatim. It is outside text, so it can never extend a
  console line.

**As built (2026-12-01):**
- **LibertyBans only.** LibertyBans is read through its Omnibus event bus by reflection: its API jar is not on a
  repository this build can reach.
- **LiteBans left out.** Its `Events.Listener` is an abstract class, which needs its API jar from JitPack at build
  time, and the plugin cannot be run without a paid licence. It stays a candidate.

### 5.8 Later, only on demand (section 12)

ajQueue (queue position), PremiumVanish or SayanVanish (vanish state), RedisBungee-style network counts, SkinsRestorer.

## 6. Shared design

- **Binding: compile-time for published APIs, reflection for internals.**
  - LuckPerms, Floodgate/Geyser, MiniPlaceholders, Maintenance and LibertyBans publish API jars. The plugin compiles
    against them with `provided` scope, never shaded.
  - Each integration's code lives in its own class that is loaded only when the plugin is present (the `ConduitHook`
    pattern of the example plugin). A `LinkageError` at discovery or at a call makes the integration *incompatible*;
    `IntegrationManager` already catches it.
  - Reflection stays for VeloAuth and for any plugin without a published API (decision 2).
- **Load order.** Each plugin is an optional `@Dependency` in `@Plugin`, so Velocity loads it first.
- **One login-source helper.** VeloAuth's observed mode, the other login plugins and `/velocityconduit auth` share
  "once per visit, then the triggers of that source". Today this logic is split between `TriggerManager.authenticated`
  and the VeloAuth bridge.
- **Caching and threads.**
  - Placeholders and conditions read in-memory state only.
  - Events from another plugin's thread are handed to the trigger scheduler; they never run actions on that thread.
  - The call timeout (`integrations.call-timeout`) bounds every synchronous call into another plugin.
- **Outside text.** Every placeholder an integration adds is marked `fromOutside()` (M32), so a console line refuses a
  value with whitespace.
- **Version ranges.** Each integration states the range it was tested with. Outside it, the integration still binds;
  `integrations info` shows "untested version" and the start-up line says so.
- **Build.** New Maven repositories (OpenCollab for Floodgate, the plugins' own repositories) are added with the
  existing retry loop in CI. A missing repository must fail the build clearly, not silently drop an integration.

## 7. Sub-milestones

| Part | Content | Proof |
|---|---|---|
| **M33a** | VeloAuth published build: observed mode; the fork's event path unchanged; docs drop "the forked build" | `M33aCheck` (fake VeloAuth classes for the event, observed and incompatible paths; no double fire; disconnect on the auth server); real-proxy section with the real VeloAuth (bot registers and logs in through the auth server) |
| **M33b** | LuckPerms | `M33bCheck` against the real API jar with a fake provider; real-proxy section with LuckPerms on H2 (a group set from the console, read in a message, `luckperms_group_added` runs) |
| **M33c** | Floodgate / Geyser | `M33cCheck` with fakes; Bedrock client acceptance by a person |
| **M33d** | MiniPlaceholders, both directions | `M33dCheck`; real-proxy section (a tag in a message, our expansion read back) |
| **M33e** | Maintenance | `M33eCheck`; real-proxy section (maintenance on from the console fires `maintenance_changed`) |
| **M33f** | Other login plugins, one per research note | one check each; real-proxy sections where the plugin runs without a backend mod |
| **M33g** | Punishments | `M33gCheck`; real-proxy section with LibertyBans on H2 |
| **M33h** | Wiki page *Integrations* rewritten per plugin (en, vi), Configuration Reference, `integrations info` texts, acceptance record | `M13I18nWikiCheck`, `M17ReferenceCheck`, browser suites |

**Order:**
- M33a first: it fixes a promise the docs already make.
- Then M33b and M33d, the most asked-for.
- Each part can ship in a patch or minor release of its own.

## 8. Editors, Wiki and chat

- **Editors.** Nothing new to build. Events appear under the plugin's name, conditions and placeholders in their
  pickers, and the "Needs <plugin>: <state>" badge comes from the registries (M16f, M32c). The browser suites get a case
  per integration through the mock server, like the QuestsPlus case of M32.
- **Dry run.** A condition from an integration asks the admin to assume a fact, like other facts the dry run cannot know
  (`preview.fact.*`, M31). Examples: "assume the player is in group vip", "assume a Bedrock player".
- **Integrations listing.** `/velocityconduit integrations` and the Configs page show, per plugin:
  - the binding mode (event, observed, API);
  - the tested version range.

## 9. Acceptance

- Automated checks per part (section 7), and the full suite (`run.sh`, `run.ps1`, CI) green.
- `real-proxy-acceptance.cjs` per part:
  - plugins come from Modrinth or Hangar, with their published checksums;
  - each section is skipped (not failed) when its plugin cannot be downloaded, and the summary says which ran;
  - each section starts from a fresh `run/` folder.
- `M33_ACCEPTANCE.md` keeps three things apart:
  - what the scripts proved;
  - what a person tested (Bedrock client, real login plugins with real accounts);
  - what is still open.

## 10. Risks

| Risk | Mitigation |
|---|---|
| VeloAuth renames `Settings` or changes how the auth server is used, and observed mode guesses wrong | Shape check at discovery (incompatible, never guessing); the real-proxy section runs the newest VeloAuth before each release. No upstream event is asked for (decision 1), so this stays the main risk of M33a |
| VeloAuth now targets Velocity 4.3.1 and Java 25 while VelocityConduit runs on 3.3.0+ | VeloAuth's own requirement; observed mode itself needs nothing new. The real-proxy section runs VeloAuth on 4.3.1 |
| A published API changes binary shape (LuckPerms 6, Maintenance 5, MiniPlaceholders 3) | `provided` scope plus `LinkageError` → incompatible; tested-range warning; the newest version in the real-proxy run |
| More Maven repositories make CI flakier | Retry loop already in place; pin versions; mirror to a single repository if it becomes a problem |
| Values from other plugins in console lines | `fromOutside()` on every integration placeholder; checks per integration |
| Scope creep: "one more plugin" | Section 5.8 and the backlog: a plugin joins only with a research note and a real request |

## 11. Decisions (taken 2026-12-01)

1. **VeloAuth: observed mode, nothing upstream.** The published VeloAuth is followed by observing it (5.1), and the
   fork's event keeps working when present.
   - The owner does not want to touch the VeloAuth repository, so no event is proposed there.
   - The recommendation had been to also offer VeloAuth a small public event in the shape of the fork's.
   - If VeloAuth ever ships an event of its own, it is a new research note.
2. **Binding: compile against published API jars** (`provided`, never shaded, in classes loaded only when the plugin is
   present). Reflection only where there is no published API (VeloAuth).
3. **Plugins:**
   - VeloAuth, LuckPerms, Floodgate/Geyser, MiniPlaceholders and Maintenance are in M33a–e.
   - The other login plugins and punishments (M33f–g) go in as far as their research notes allow.
   - Section 5.8 stays backlog.
4. **No actions on other plugins' data.** `console_command` with the plugin's own command does it, privileged and
   reviewed.
5. **MiniPlaceholders both ways** (5.5).
6. **Releases:**
   - M33a ships as `1.7.2` if it is ready alone; the rest is `1.8.0`.
   - The M32 API becomes stable in `1.8.0` as promised. If a breaking change is needed before then, the promise moves
     to `1.9.0` and the changelog says so.

## 12. Backlog (candidates, not commitments)

- ajQueue: `%ajqueue_position%`, `queue_joined` event.
- Vanish plugins: `vanished: true`, so join and leave messages can skip vanished staff.
- RedisBungee-style network-wide counts.
- SkinsRestorer.
- A generic "another plugin's event by class name" trigger. Rejected for admins; the M32 API is the way.
- Actions that write other plugins' data (decision 4).
