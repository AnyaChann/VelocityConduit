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
