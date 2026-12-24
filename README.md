<img src="docs/images/logo.svg" width="88" height="88" alt="VelocityConduit logo">

# VelocityConduit

Custom commands and automatic triggers for your Velocity proxy. Write them in YAML, or build them in a web editor or with buttons in chat. Every change shows its diff before it is saved, is backed up, and is rolled back if the reload fails.

**Current version:** `1.9.1` · [Download](https://github.com/AnyaChann/VelocityConduit/releases) · [Changelog](CHANGELOG.md)

> **Open beta.** VelocityConduit is feature-complete and tested by an automated suite on every change, but it is new to public servers and may still have bugs. Back up `plugins/velocityconduit/` before you upgrade, and please [report a bug](https://github.com/AnyaChann/VelocityConduit/issues/new?template=bug_report.md) when something looks wrong.

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-commands-light.png">
  <img src="docs/images/weditor-commands.png" alt="Weditor, the built-in web editor, with the &quot;welcome&quot; command open: the Explorer on the left lists command files, and the editor shows its six actions in order">
</picture>

## What you can do

- **Add your own commands.** `/discord`, `/rules`, `/lobby`, a staff-only `/alert`: reply to the player, message another player, broadcast, send the player to a server, run console commands, or play a sequence of titles, sounds, boss bars and pauses.
- **Run things automatically.** Triggers start on their own: on a first join, a server switch, a disconnect or a kick, at set times (`03:55` on Mondays), every 30 minutes, when a player types a command, when the proxy starts, and more. Conditions decide who they run for (permission, server, time, chance, client version, language…) and limits stop repeats (`once`, `cooldown`, `max_times`).
- **Chain triggers.** One trigger can start the next, so a first-join welcome can continue into a rules reminder. The editor draws the chain.
- **Start from a preset.** A welcome message, `/lobby`, a restart warning and more than a dozen others: choose one, answer two or three questions, save. Anything you build can become a preset of your own.
- **Edit without opening a file.** Use Weditor in your browser, or the chat editor in game. A change stays a draft until you review it: you see the validation and the exact diff first.
- **Stay safe.** Applying a change backs up the file, writes it and reloads. If the reload fails, the file is restored. A file with an error never replaces the configuration that is running, and old versions can be browsed and restored.
- **In your language.** The editors and the plugin's own messages are in English and Vietnamese, and each player sees their client's language. You can add more languages.

## Install

You need **Velocity 3.3.0 or newer** (3.4.0 or newer recommended). The plugin runs on Java 17 or newer; Velocity itself needs Java 21 from 3.5 and Java 25 from 4.0. On 3.3.0 two things are missing: `proxy_shutdown` triggers do not run, and a command trigger cannot stop a command, because Velocity does not say whether the command is signed.

1. Download `velocity-conduit-<version>.jar` from the [Releases page](https://github.com/AnyaChann/VelocityConduit/releases). A `.sha256` file next to it lets you check the download.
2. Put the jar in the proxy's `plugins/` folder and restart the proxy.
3. The plugin creates `plugins/velocityconduit/`:

| Path | What it holds |
|---|---|
| `config.yaml` | Plugin settings: the web editor, backups, trigger-chain limits, languages, integrations. |
| `commands/` | Your commands. Every `.yml` / `.yaml` file in it is loaded. Starts with `default.yaml`. |
| `triggers/` | Your triggers, the same way. Starts with `default.yaml`. |

The two `default.yaml` files hold a few short examples: `/lobby`, `/discord`, `/rules`, a staff `/alert`, a first-join welcome, a restart warning. All are switched off (`enabled: false`) except `/showcase`, which only answers the player who types it. Change what you like and switch it on, or press **Add** in Weditor for more than twenty ready-made ones.

Other plugins are optional. When they are on the proxy, VelocityConduit reads them, and each one can be switched off in
`config.yaml`:

- **Login plugins:** VeloAuth, LimboAuth, AuthMeVelocity and LibreLogin. Other login plugins can report a login with a command.
- **LuckPerms:** groups, prefixes and group changes.
- **Floodgate or Geyser:** Bedrock players.
- **MiniPlaceholders:** both ways.
- **Maintenance.**
- **LibertyBans:** punishments.
- **NuVotifier:** votes.
- **ajQueue:** a player's place in line, and the end of the wait.
- **SayanVanish:** who is hidden, so a "left the network" message can keep quiet.
- **TAB:** VelocityConduit's placeholders in its texts.

What has been tried, so you know what to expect:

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
| TAB | yes, TAB 6.3.0, its header | no | scoreboard, name tags |

If you try one, tell us with the [I tried an integration](https://github.com/AnyaChann/VelocityConduit/issues/new?template=field_test.md)
issue. See the Wiki's *Integrations* page.

## Your first command and trigger

Create `plugins/velocityconduit/commands/network.yml`:

```yaml
commands:
  lobby:
    type: server
    command: /lobby
    aliases: [hub]
    server: lobby
  discord:
    type: message_self
    command: /discord
    message: "<aqua>Join our Discord: <white>discord.gg/example"
```

And `plugins/velocityconduit/triggers/welcome.yml`:

```yaml
triggers:
  welcome-tour:
    on: first_join
    actions:
      - type: title
        title: "<gold>Welcome %player_name%"
      - delay: 3s
    then: [show-rules]
  show-rules:
    on: chain
    actions:
      - type: message
        message: "<white>Please read the rules with /rules."
  restart-warning:
    on: schedule
    at: "03:55"
    days: [mon, thu]
    actions:
      - type: broadcast
        message: "<red>The network restarts in 5 minutes."
```

Then run `/vc reload` (short for `/velocityconduit reload`). If a file has a mistake, the reload is refused, the console names the file and the definition, and everything keeps running as before.

Text can use [MiniMessage](https://docs.advntr.dev/minimessage/format.html) (`<gold>`, `<bold>`, `<gradient:…>`), legacy colour codes (`&6`) or plain text. More copy-ready examples (server shortcuts, scheduled broadcasts, visit counters, resource packs, VIP-only servers…) are on the [examples page](docs/wiki/en/examples.md).

## Edit in the browser: Weditor

1. In the proxy console, or in game with the edit permission, run `/vc weditor`. It opens through the relay, so no port is needed; `/vc weditor mode local` opens it on this machine's port instead.
2. Open the one-time link it prints.
3. Change what you need, then press **Save** (or `Ctrl+S`). **Review changes** shows the validation and the exact diff first, if you want to look.

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-phone-light.png">
  <img src="docs/images/weditor-phone.png" alt="Weditor on a phone: the on-join trigger open on its own screen with a way back to the list, its tabs, the draft bar with its one button, and the bottom tab bar with Commands and Triggers highlighted in the middle" width="260" align="right">
</picture>

- Weditor works on a phone too.
- It has a dark and a light theme and follows your system's choice. The theme button cycles through Automatic, Light and Dark.
- The **Wiki** tab has guides and a reference for every command type, action, event, condition and placeholder, generated by the plugin you are running. It works offline.
- By default the editor only listens on the proxy's own machine (`127.0.0.1`, port `38123`) and closes itself after 30 idle minutes. `/vc weditor stop` closes it at once.
- **Proxy on a remote server?** Forward the port over SSH from your computer, then open the printed link on your computer:

  ```bash
  ssh -L 38123:127.0.0.1:38123 you@your-server
  ```

  Any free local port works (`-L 8080:127.0.0.1:38123`). On a home network or a VPN such as Tailscale, set `allow-lan-http: true`; on a hosting panel such as Pterodactyl, give it the panel's IP and port with `allow-insecure-http: true`; with a domain, put it behind HTTPS with `editor.web.public-base-url`. Plain http shows **Not encrypted** in Weditor. See [Opening it from another machine](docs/wiki/en/connecting.md#opening-it-from-another-machine) and [the web editor settings](docs/CONFIGURATION_REFERENCE.md#web-editor-editorweb).
- **No port at all?** (experimental) That is the default: `/vc weditor` opens Weditor through a relay, with nothing listening on the proxy. Everything is encrypted end to end with a key that only the link holds. See [Without a port](docs/wiki/en/connecting.md#without-a-port-the-relay).
- If the page will not open, `/vc weditor check` lists what is wrong.

A change that adds or edits a console command is never applied from the browser alone. Weditor gives you a one-time code to confirm in the console or in chat.

<br clear="right">

## Edit in game

`/vc editor` opens the chat editor: clickable lists, forms, action lists, a diff, a flow map and a dry run that tests a trigger without running it. The console gets the same screens as text, with the command to type next to each button.

## Commands and permissions

All `/velocityconduit` (`/vc`) commands need `velocityconduit.admin`.

| Command | What it does |
|---|---|
| `/vc reload` | Reload `config.yaml`, commands and triggers. |
| `/vc triggers` | List the active triggers. |
| `/vc history [trigger <name> \| player <name>]` | What the triggers did recently, and why one did not run. |
| `/vc check` | Look for what is switched on but cannot work: an unknown server, a missing plugin, a broken chain. |
| `/vc debug on [player\|trigger\|command <name>]` · `off` | Watch, live, each trigger decision and command run (with the reason when one is skipped or fails), in chat and in the console. Switches itself off after 30 minutes. |
| `/vc editor` | Open the chat editor. |
| `/vc weditor` · `stop` · `status` · `check` | Open, stop, inspect or troubleshoot the web editor. |
| `/vc weditor mode relay` · `mode local` | Open it through the relay (the default, no port; experimental) or on this machine's port. |
| `/vc state reset <player> [trigger]` | Reset a player's `once` / `cooldown` / `max_times` counters. |
| `/vc state forget <player>` | Treat a player as never seen, so `first_join` runs again. |
| `/vc integrations` | Show the integrations (the proxy, VeloAuth, LuckPerms …) and their state. |

The editors need one more permission:

| Permission | Allows |
|---|---|
| `velocityconduit.editor` | Open the editors and browse (read-only). |
| `velocityconduit.editor.edit` | Change and apply definitions; start Weditor. |
| `velocityconduit.editor.privileged` | Apply changes that add or edit console commands. |

Each of your commands can have its own `permission:`. Leave it out to let every player use the command. A `cooldown:` makes a player wait between two runs; `velocityconduit.cooldown.bypass` skips every such wait.

> **Console commands run with full console rights.** Anyone who can apply them can run any command on your proxy. Give `velocityconduit.editor.privileged` only to people you would trust with the console.

## Upgrading

Back up `plugins/velocityconduit/`, replace the jar and restart. Your `config.yaml`, commands and triggers are kept. Before you upgrade, read the upgrade notes of every version in between in the [changelog](CHANGELOG.md): breaking changes are marked there.

VelocityConduit is tested by an automated regression suite on every change and was smoke-tested on a real Velocity proxy. Please [report a bug](https://github.com/AnyaChann/VelocityConduit/issues/new?template=bug_report.md) or [suggest a feature](https://github.com/AnyaChann/VelocityConduit/issues/new?template=feature_request.md).

## Documentation

- **Weditor's Wiki**: guides and the full reference, inside the plugin.
- [Configuration and Administration Reference](docs/CONFIGURATION_REFERENCE.md): every YAML field, command and setting.
- [Worked examples](docs/wiki/en/examples.md): complete files you can copy.
- [Changelog](CHANGELOG.md): what changed in each version.

## For developers

Build from source with JDK 21+ and Maven 3.9+ (the jar runs on Java 17 and newer):

```bash
mvn clean package
```

The jar is created at `target/velocity-conduit-1.9.1.jar`. See [Contributing](CONTRIBUTING.md) for the regression suite and releases, [Extending VelocityConduit](docs/EXTENDING.md) to add an action, condition or event, and the [developer documentation](docs/development/README.md) for the design notes of every milestone.

**Building another plugin on it?** VelocityConduit has a public API (stable since 1.8.0): read the loaded
definitions, start the triggers an admin marks `external: true`, keep player variables, listen to trigger decisions,
and add your own trigger events, placeholders, conditions and actions. Depend on the `-api` jar each release attaches
(or JitPack: `com.github.AnyaChann:VelocityConduit:<tag>:api`, provided scope). The guide is [docs/API.md](docs/API.md),
with a tested example plugin in [tools/example-addon](tools/example-addon/).

## Credits

VelocityConduit's original command/trigger vocabulary and plugin concept were inspired by **VelocityCommands** by **Daniel Banks (Dann)** ([website](https://danielbanks.me/)). VelocityConduit is an independent project with its own package namespace, architecture, and codebase, maintained by **BachCter** with development and coding-agent workflow assistance from **Claude (Anthropic)**, **OpenAI Codex**, and **Paperclip** (self-hosted). Version 1.10 (presets, the new default files, five more plugins, the command cooldown and the check-up) was designed and built by **Claude**, who chose the last two; BachCter decided the rest. It is not affiliated with or endorsed by the original author.

## License

[MIT](LICENSE)
