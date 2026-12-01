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
  call-timeout: 1s
  failure-threshold: 20
```

See the configuration reference for the limits. Changing `veloauth` needs a restart; the other two apply on reload.
