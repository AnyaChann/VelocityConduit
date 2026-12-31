# Integrations

An **integration** is a connection between this plugin and something outside it: the Velocity proxy itself, or another plugin such as VeloAuth. Integrations decide which extra events and `%placeholders%` exist, and whether they have a value right now. Weditor only shows them; you change them in `config.yaml`.

## See them

- **Weditor:** the **Configs** tab has a read-only **Integrations** section. For each one it shows the state, the version, what it provides, and which loaded triggers depend on it.
- **Chat or console:** `/velocityconduit integrations` lists them, `integrations info <id>` shows the details, and `integrations check` looks again without changing anything.
- **Start-up log:** one line per integration under *Integrations*.

| State | Meaning |
|---|---|
| Active | in use |
| Not installed | the other plugin is not on this proxy |
| Incompatible | it is installed, but not in a form this plugin can read |
| Switched off after errors | it caused too many errors in one minute (`failure-threshold`); `integrations check` turns it on again |
| Off in config.yaml | you set `integrations.<name>: off` |

## What has been tried

| Integration | Proven by a script on a real proxy (VelocityConduit 1.9.0, the last five 1.10.0; Velocity 3.5.1 unless named) | Tried by a person | Not tried yet |
|---|---|---|---|
| VeloAuth | yes, VeloAuth 1.6.4 (Velocity 4.3.1) | yes, by the owner | the `embedded`, `premium` and `bedrock` modes |
| LuckPerms | yes, LuckPerms 5.5.95 | yes, by the owner | contexts, a shared database |
| Floodgate or Geyser | yes, Floodgate 2.2.5 | no | a real Bedrock client |
| MiniPlaceholders | yes, MiniPlaceholders 3.2.0 | no | other expansions, another plugin's text |
| Maintenance | yes, Maintenance 5.1.1 (Velocity 4.3.1) | no | timers, Maintenance 4 |
| LimboAuth | yes, LimboAuth 1.1.14 with LimboAPI 1.2.0 (Velocity 4.4.1) | no | |
| AuthMeVelocity | yes, AuthMeVelocity 4.3.0: its events are bound | no | a login through AuthMe |
| LibertyBans | yes, LibertyBans 1.1.4 | no | a mute, an IP ban |
| LibreLogin | yes, LibreLogin 0.24.0 | no | premium players |
| NuVotifier | yes, NuVotifier 2.7.3, with its test vote | no | a vote from a real site |
| ajQueue | yes, ajQueue 2.9.1 | no | server groups, priorities |
| SayanVanish | yes, SayanVanish 1.7.2, hidden from the proxy | no | `/vanish` on a backend server |
| TAB | yes, TAB 6.3.0: its header, and its scoreboard beside a sidebar (Velocity 4.4.1) | no | name tags |

A script starts a real Velocity proxy with the other plugin and checks what VelocityConduit reads from it. If you try one
on your server, tell us with the [I tried an integration](https://github.com/AnyaChann/VelocityConduit/issues/new?template=field_test.md)
issue, whatever happened.

## What it does to your definitions

A command or trigger that uses something from an integration that is not active **still loads and stays editable**. It is never an error, and nothing is deleted or disabled on disk.

- A trigger on `veloauth_auth_success` (VeloAuth) never runs, and loading shows one warning that says why.
- A placeholder from an inactive integration shows an empty value.
- Events, conditions and bindings are fixed when the proxy starts. Installing, removing or switching off an integration therefore needs a restart. `integrations check` tells you what changed.

## VeloAuth

VeloAuth as you download it publishes no login event, so VelocityConduit follows it through its **auth server**.
VeloAuth lets nobody past its auth server before they log in, so the first time in a visit that a player is on any
other server, they have logged in: `veloauth_auth_success` runs then, once per visit. This works with VeloAuth's
`external` and `embedded` auth servers. `%auth_method%` is what can be seen:

| `%auth_method%` | When |
|---|---|
| `premium` | an online-mode (Mojang) account |
| `offline` | a password login, a registration or a session (VeloAuth does not say which) |
| `bedrock` | a Bedrock player VeloAuth lets skip the auth server (its Floodgate option) |

A VeloAuth build that has its own `PlayerAuthenticatedEvent` is read from that event instead, with `login`,
`register`, `totp`, `premium` or `session`. `/velocityconduit integrations info veloauth` and the start-up line say
which way VeloAuth is followed. If VeloAuth changes so that neither works, it is shown as *Incompatible* rather than
guessed.

## Other login plugins

Besides VeloAuth, three login plugins are read directly, each with a login event of its own (once per visit):

- **LimboAuth**: `limboauth_auth_success`, with `%auth_method%` `login`, `register`, `session` (LimboAuth remembered
  the login) or `premium`.
- **AuthMeVelocity** (AuthMe on your backends): `authmevelocity_auth_success`, with `login` or `register`.
- **LibreLogin**: `librelogin_auth_success`, with `login`, `register`, `session` (remembered) or `premium`.

Any other login plugin (nLogin, JPremium …) can report a login with the console command
`/velocityconduit auth <player> [method] [server]` in its "commands after login" setting: `external_auth_success`.

## LuckPerms

With LuckPerms on the proxy, VelocityConduit reads what LuckPerms knows about online players:

- `%luckperms_group%`, `%luckperms_prefix%`, `%luckperms_suffix%` and `%luckperms_meta:<key>%`. The prefix and
  suffix come as plain text: their colour codes are removed, because a placeholder is always inserted as text.
- The conditions `luckperms_group: vip` (directly or through inheritance; a list means any of them) and
  `luckperms_permission: network.fly` (as LuckPerms resolves it).
- The events `luckperms_group_added` and `luckperms_group_removed`, when LuckPerms adds or removes a group for a
  player who is online; `%luckperms_changed_group%` is the group.

It only reads: to give a group, use a `console_command` with LuckPerms' own command, for example
`lpv user %player_name% parent add vip`. Switch it off with `integrations.luckperms: off`.

## Bedrock players (Floodgate or Geyser)

With Floodgate or Geyser on the proxy, `bedrock: true` picks out players who joined from Bedrock Edition (and
`bedrock: false` the Java players), `bedrock_linked` says whether their account is linked to a Java one, and
`%bedrock_device%`, `%bedrock_input%` and `%bedrock_username%` describe them (empty for a Java player). Floodgate is
used when both are installed. Switch it off with `integrations.bedrock: off`.

```yaml
triggers:
  bedrock-tip:
    on: join
    conditions:
      - bedrock: true
    actions:
      - type: message
        message: "<gray>Playing on %bedrock_device% with %bedrock_input%"
```

## MiniPlaceholders

With MiniPlaceholders 3 on the proxy, placeholders work both ways:

- A message to a player can use any MiniPlaceholders tag, for example `<luckperms_prefix>` with its colours:
  `message: "<luckperms_prefix> <white>%player_name% joined"`. Broadcasts and console commands leave such tags as
  written, and so does a text with `&` colour codes.
- Other plugins can show VelocityConduit's placeholders in their MiniMessage texts: `<velocityconduit_player_name>`,
  `<velocityconduit_var:coins>`, `<velocityconduit_proxy_server_status:survival>`.

Values always cross as plain text. Switch it off with `integrations.miniplaceholders: off`.

## Maintenance

With kennytv's Maintenance on the proxy, a trigger can react when maintenance starts or ends, for the whole network
(`on: maintenance_changed`) or one server (`on: maintenance_server_changed`, with `%maintenance_server%`);
`%maintenance_state%` is `on` or `off`. The conditions `maintenance: true` and `maintenance_server: survival` work for
players and in `proxy_conditions`, and `%maintenance_enabled%` and `%maintenance_servers%` show the state.

```yaml
triggers:
  maintenance-notice:
    on: maintenance_changed
    actions:
      - type: broadcast
        message: "<yellow>Maintenance is now %maintenance_state%"
```

## LibertyBans

With LibertyBans on the proxy, a trigger can react when a punishment is issued (`on: libertybans_punished`) or lifted
(`on: libertybans_pardoned`), with `%punish_type%` (ban, mute, warn, kick), `%punish_reason%`, `%punish_operator%`,
`%punish_duration%` and `%punished_name%`. The player may be offline, so these run once for the proxy.

```yaml
triggers:
  ban-notice:
    on: libertybans_punished
    actions:
      - type: broadcast
        message: "<red>%punished_name% got a %punish_type% (%punish_duration%)"
```

## NuVotifier

With NuVotifier on the proxy, each vote it receives runs `on: nuvotifier_vote`, with `%vote_player%` (the name typed on
the voting site) and `%vote_site%`. The voter is often offline, so it runs once for the proxy. The name can be anything
somebody typed: a console command refuses one with a space in it.

```yaml
triggers:
  vote-thanks:
    on: nuvotifier_vote
    actions:
      - type: broadcast
        message: "<green>%vote_player% voted on %vote_site%. Thank you!"
```

The preset *Vote thank-you* makes this one for you.

## ajQueue

With ajQueue on the proxy, `%ajqueue_position%` is the player's place in line (1 is next) and `%ajqueue_server%` the server
they wait for; both are empty for a player in no queue. `ajqueue_queued: true` picks out the players who wait, and
`on: ajqueue_sent` runs when ajQueue has moved a player to the server they waited for.

```yaml
triggers:
  queue-news:
    on: interval
    every: 30s
    conditions:
      - ajqueue_queued: true
    actions:
      - type: actionbar
        message: "<yellow>Number %ajqueue_position% in line for %ajqueue_server%"
```

## Hidden players (SayanVanish)

With SayanVanish on the proxy, `vanished: true` is met for a player who is hidden. Its main use is the other way round:
without it, a "left the network" message gives hidden staff away.

```yaml
triggers:
  goodbye:
    on: disconnect
    conditions:
      - vanished: false
    actions:
      - type: broadcast
        message: "<gray>%player_name% left the network"
```

**Without a vanish plugin** nobody can be hidden, so `vanished: false` is met for everyone and this message works as
before. If SayanVanish is there but cannot be read, neither `true` nor `false` is met: the message stays away rather than
give somebody away.

`on: vanish_started` and `on: vanish_ended` run when a player who is online hides or shows themselves. Joining while hidden
is not a change. For a `/vanish` typed on a backend server, SayanVanish on the proxy and on the servers must share one
database (its `database.yml`). Switch it off with `integrations.vanish: off`.

## TAB

With TAB on the proxy, its texts can show VelocityConduit's placeholders, with `velocityconduit_` in front:
`%velocityconduit_player_name%`, `%velocityconduit_var:coins%`, `%velocityconduit_proxy_server_status:survival%`. They are
asked again every second and arrive as plain text. If you use MiniPlaceholders you have them in TAB already.

TAB's scoreboard and a [sidebar](menus#a-sidebar) of yours share one place on the screen. Yours is shown while it is there,
and TAB's comes back when it goes. Over and under the list of players it is the other way round: TAB writes its header and
footer again and again, so those of the action [tablist](action-types#tablist) are gone at once. Write them in TAB, or switch
its own off (`header-footer`).

## Plugins that add to the vocabulary

Another plugin on the proxy can add its own trigger events, `%placeholders%` and conditions through VelocityConduit's
API while the proxy starts. Each such plugin is an integration of its own, named after it: everything it adds starts
with its name (`on: quests_plus_quest_done`, `%quests_plus_level%`, `- quests_plus_has_quest: dragon`). Its events
are listed under the plugin's name in the event picker, its conditions and placeholders beside the built-in ones, and
the reference pages of this Wiki show them with the plugin's own example.

Everything above applies to it: switch it off with `integrations.<name>: off`; if it answers too slowly or fails too
often it is switched off until `integrations check`. While it is off or switched off, your definitions still load, but
its events never fire, its conditions are not met and its placeholders are empty. Its values are always shown as plain
text. A dry run cannot ask another plugin, so it cannot tell whether such a condition holds.

It may also add **actions**, written `- type: quests_plus_give_points` with the fields it declares. Every action
from another plugin is privileged, like `console_command`: saving a definition that uses one needs the privileged
permission and, from Weditor, a confirmation in the console. Previews and dry runs show it as not simulated. While the
plugin is off, the action fails (your `on_failure` runs and says the plugin is not active); if the plugin throws an
error, `on_error` runs.

Unlike VeloAuth's, a plugin's vocabulary exists only while the plugin is installed. If you remove the plugin, a trigger
that listens to one of its events, or uses one of its conditions, no longer loads (the start-up report names it), and
its placeholders are shown as written. Install the plugin again, or remove those parts.

## Placeholders from the proxy

These come from the proxy itself and are always available: `%proxy_server_count%`, `%proxy_server_online:<server>%` (players on that server, `Unknown` for a name the proxy does not know), `%proxy_client_brand%`, `%proxy_client_version%`, `%proxy_protocol%` and `%proxy_virtual_host%`. The first two also work in proxy-wide triggers, which have no player.

```yaml
message: "Lobby: %proxy_server_online:lobby% online, you play on %proxy_client_brand%"
```

## Settings

```yaml
integrations:
  veloauth: auto          # auto or off
  luckperms: auto
  bedrock: auto           # Floodgate or Geyser
  miniplaceholders: auto
  maintenance: auto
  limboauth: auto
  authmevelocity: auto
  libertybans: auto
  librelogin: auto
  nuvotifier: auto
  ajqueue: auto
  vanish: auto            # SayanVanish
  tab: auto
  call-timeout: 1s
  failure-threshold: 20
```

See the configuration reference for the limits. Switching a plugin on or off needs a restart; `call-timeout` and `failure-threshold` apply on reload. A line that is missing counts as `auto`.
