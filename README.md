<img src="docs/images/logo.svg" width="88" height="88" alt="VelocityConduit logo">

# VelocityConduit

**Make things happen across your whole Velocity network: welcomes, restart warnings, vote and rank messages, your own commands. There is no plugin to write, and when something does not run, it tells you why.**

**Current version:** `1.17.0` · [Download](https://github.com/AnyaChann/VelocityConduit/releases) · [Changelog](CHANGELOG.md)

> **Open beta.** Every change is tested by an automated suite, but VelocityConduit is new to public networks, so expect some bugs. Back up `plugins/velocityconduit/` before you upgrade, and please [tell us what goes wrong](https://github.com/AnyaChann/VelocityConduit/issues/new?template=bug_report.md).

## Why VelocityConduit?

**1. It works for the network, not for one server.** A trigger starts when a player joins, changes server, votes or gets a new rank, at 03:55 on Mondays, or every 30 minutes. Conditions decide who it runs for, and one trigger can start the next. There are 48 events, 38 conditions and 43 actions to combine.

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-trigger-light.png">
  <img src="docs/images/weditor-trigger.png" alt="Weditor with the trigger first-welcome open: it starts when a player joins for the first time, then shows the network's name in big moving letters, plays a sound, waits three seconds and sends a chat message">
</picture>

**2. It tells you why something did not run.** *Recent runs* lists what ran and what was skipped, with the reason. A dry run shows what would happen for a player you describe, without doing it. *Show me* plays the messages, titles and sounds on a game screen in your browser, and in the game for you alone. Colours, links and placeholders are buttons, so nobody has to learn codes first. The *Overview* names what failed and what cannot work, such as a server name with a typo.

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-runs-light.png">
  <img src="docs/images/weditor-runs.png" alt="The Recent runs of a VIP greeting: it ran for Alex, was skipped for Steve because the permission was missing, and was skipped for Alex again because of the cooldown">
</picture>

**3. You can change it while players are online.** Edit in your browser, on your phone or with buttons in chat. A change stays a draft until you save it, and you can read the exact difference first. Saving backs up the file. A file with an error never replaces what is running, and if the reload fails the old one is put back.

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-review-light.png">
  <img src="docs/images/weditor-review.png" alt="Review changes: no problems found, one change, the cooldown from 1h to 12h shown line by line, and Save in the bar below">
</picture>

**4. Your messages can move.** A title types itself, shines, counts down or runs across the screen. Choose one of 79 examples, write your own words, and watch them on a game screen before any player does. On a new installation, type `/showcase` or `/train` in game: a short show that only you see.

<img src="docs/images/first-welcome.gif" width="640" alt="What a new player sees, as Weditor draws it: the name OAKVALE unfolds and shines, a greeting types itself below it, and three seconds later a line arrives in chat">

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-animation-light.png">
  <img src="docs/images/weditor-animation.png" alt="The animation creator: a game screen with the title and the greeting below it, a time bar for each of them, and the settings of the chosen one beside it">
</picture>

**5. It puts things of its own on the screen.** A chest with items to click, a window with fields to fill in, a book, lines at the right side that stay up to date. They work on every server of your network, for games from 1.8 on (windows from 1.21.6 on), and nothing has to be installed there. You build them on a picture of the game's screen, and try a click before any player does.

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-menu-light.png">
  <img src="docs/images/weditor-menu.png" alt="The creator of menus: a chest in the game with the rules, a lobby and a survival server to click, the text over one of them with the players who are there now, and beside it the name and the lines of that item">
</picture>

**6. Its conditions are a circuit you can read.** The line runs through each of them, into gates such as AND and OR, and on to the actions. One press shows whether it would run for a player, and where it stops.

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-conditions-light.png">
  <img src="docs/images/weditor-conditions.png" alt="Only when, drawn as a circuit: the line of the page runs through three conditions, two of them into an OR gate, the one that is turned round past it, all of them into an AND gate, and from there back to the actions. It was tried with a player who is online: the way that is true for them is green">
</picture>

## Is it for you?

**Yes, if** you run several servers behind Velocity and want more than one or two of these things without writing Java.

**Use something else if:**
- You only want `/lobby` or `/discord`. A plugin made for just that is smaller, with nothing to learn.
- You have one server and no proxy. VelocityConduit runs on Velocity only.
- You cannot accept a beta on a busy network yet.

## Get started

1. Download `velocity-conduit-<version>.jar` from the [Releases page](https://github.com/AnyaChann/VelocityConduit/releases) into the proxy's `plugins/` folder, and restart the proxy. A `.sha256` file next to it lets you check the download.
2. Run `/vc weditor` in the proxy console and open the link it prints.
3. Weditor asks what you want to do. Choose **Welcome new players**, or **All presets** to see the 47 ready-made presets.
4. Answer the two or three questions and press **Save**. It is on at once, and the next new player is greeted.

You need **Velocity 3.3.0 or newer** (3.4.0 or newer recommended). The plugin runs on Java 17 or newer; Velocity itself needs Java 21 from 3.5 and Java 25 from 4.0. On 3.3.0 a few things are missing: sounds stay silent, `proxy_shutdown` and `transferred` triggers do not run, `server_command` reaches no server, and no command can be stopped, neither by a command trigger nor by `block`, because Velocity does not say whether the command is signed.

## Works with the plugins you already run

All optional. When one is on the proxy, VelocityConduit reads it. It changes none of them, and each can be switched off in `config.yaml`.

| Plugin | What you get |
|---|---|
| **VeloAuth**, **LimboAuth**, **AuthMeVelocity**, **LibreLogin** | a trigger when a player has logged in |
| **LuckPerms** | group, prefix and suffix in your messages, conditions, triggers when a group is added or removed |
| **NuVotifier** | a trigger for each vote |
| **LibertyBans** | triggers when a player is punished or pardoned |
| **Maintenance** | triggers and conditions for maintenance mode |
| **ajQueue** | a player's place in the queue, and a trigger when the wait ends |
| **SayanVanish** | a condition for hidden players, so a "left the network" message can keep quiet, and triggers when they hide or show themselves |
| **Floodgate** or **Geyser** | conditions and placeholders for Bedrock players |
| **MiniPlaceholders** | its tags in your messages, and VelocityConduit's placeholders for other plugins |
| **TAB** | VelocityConduit's placeholders in the tab list and scoreboard |

Other login plugins can report a login with a console command.

<details>
<summary>What has been tried with each of them, so you know what to expect</summary>

| Integration | Proven by a script on a real proxy (VelocityConduit 1.10.0; Velocity 3.5.1 unless named) | Tried by a person | Not tried yet |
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

</details>

If you try one, tell us with the [I tried an integration](https://github.com/AnyaChann/VelocityConduit/issues/new?template=field_test.md)
issue. See the Wiki's *Integrations* page.

## What it costs your proxy

Measured on a laptop, with and without the plugin:

- **Start-up:** 0.9 seconds more. **Memory:** about 11 MB more, however many players have ever joined.
- **A join:** 0.1 ms with no triggers, 0.5 ms when 10 triggers run and 3 ms when 100 run. The first joins after a start are slower.
- **With nobody online:** no difference we could measure.
- **With 300 players online:** about 17 MB more memory, and no difference in CPU time that we could measure while nothing runs.
- **An animation for 300 players:** next to nothing while its text rests. One whose letters all change colour 20 times a second keeps about one core busy while it plays. However many are watching, animations take a fifth of the processor at most; above that, everyone sees fewer moments of them.

[How this was measured, and what was not](docs/M39_COST.md)

**If the relay is ever gone,** your commands and triggers go on as before, because they never use it. You can still edit with `/vc weditor mode local`, in chat or in the files.

## Prefer files?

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

The plugin creates `plugins/velocityconduit/`:

| Path | What it holds |
|---|---|
| `config.yaml` | Plugin settings: the web editor, backups, trigger-chain limits, languages, integrations. |
| `commands/` | Your commands. Every `.yml` / `.yaml` file in it is loaded. Starts with `default.yaml`. |
| `triggers/` | Your triggers, the same way. Starts with `default.yaml`. |

Both `default.yaml` files hold examples with a comment each. Try `/showcase`, `/train`, `/liftoff`, `/fortune`, `/chest` and `/network` in game: only the player who types them sees anything. The example triggers are switched off until you want them.

## Edit in the browser: Weditor

1. In the proxy console, or in game with the edit permission, run `/vc weditor`. No port has to be open.
2. Open the one-time link it prints.
3. Change what you need, then press **Save** (or `Ctrl+S`). **Review changes** shows the validation and the exact diff first, if you want to look.

<picture>
  <source media="(prefers-color-scheme: light)" srcset="docs/images/weditor-phone-light.png">
  <img src="docs/images/weditor-phone.png" alt="Weditor on a phone: Add something new, with a list of presets such as First-join welcome and Join and leave messages" width="260" align="right">
</picture>

- Weditor works on a phone too.
- It has a dark and a light theme and follows your system's choice. The theme button cycles through Automatic, Light and Dark.
- The **Wiki** tab has guides and a reference for every command type, action, event, condition and placeholder, generated by the plugin you are running. It works offline.
- By default it opens through a relay (experimental), with nothing listening on the proxy. Everything is encrypted end to end with a key that only the link holds. See [Without a port](docs/wiki/en/connecting.md#without-a-port-the-relay).
- `/vc weditor mode local` keeps it on the proxy's own machine instead (`127.0.0.1`, port `38123`). To reach that from another computer, over SSH, a VPN, a hosting panel or your own domain, see [Opening it from another machine](docs/wiki/en/connecting.md#opening-it-from-another-machine) and [the web editor settings](docs/CONFIGURATION_REFERENCE.md#web-editor-editorweb).
- It closes itself after 30 idle minutes. `/vc weditor stop` closes it at once.
- If the page will not open, `/vc weditor check` lists what is wrong.

A change that adds or edits a console command is never applied from the browser alone. Weditor gives you a one-time code to confirm in the console or in chat.

<br clear="right">

## Edit in game

`/vc editor` opens the chat editor: pages that fill the open chat, where you click what you want to change. From Minecraft 1.21.6 on, longer texts are written in a window of the game, and in every version a menu is changed on the chest itself: pick items up, put them down, click one to write on it. Changes wait in a draft until you save them, and **[Weditor]** opens the browser at the same place. The console gets the same as text, with the command to type next to each button.

## Commands and permissions

All `/velocityconduit` (`/vc`) commands need `velocityconduit.admin`.

| Command | What it does |
|---|---|
| `/vc reload` | Reload `config.yaml`, commands and triggers. |
| `/vc triggers` | List the active triggers. |
| `/vc history [trigger <name> \| player <name>]` | What the triggers did recently, and why one did not run. |
| `/vc check` | Look for what is switched on but cannot work: an unknown server, a missing plugin, a broken chain. |
| `/vc load` | What kept the plugin busy in the last hour, what waits, and what was slowed down. |
| `/vc debug on [player\|trigger\|command <name>]` · `off` | Watch, live, each trigger decision and command run (with the reason when one is skipped or fails), in chat and in the console. Switches itself off after 30 minutes. |
| `/vc editor` | Open the chat editor. |
| `/vc weditor` · `stop` · `status` · `check` | Open, stop, inspect or troubleshoot the web editor. |
| `/vc weditor mode relay` · `mode local` | Open it through the relay (the default, no port; experimental) or on this machine's port. |
| `/vc state reset <player> [trigger\|/command]` | Reset a player's `once` / `cooldown` / `max_times` counters. |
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

The jar is created at `target/velocity-conduit-1.17.0.jar`. See [Contributing](CONTRIBUTING.md) for the regression suite and releases, [Extending VelocityConduit](docs/EXTENDING.md) to add an action, condition or event, and the [developer documentation](docs/development/README.md) for the design notes of every milestone.

**Building another plugin on it?** VelocityConduit has a public API (stable since 1.8.0): read the loaded
definitions, start the triggers an admin marks `external: true`, keep player variables, listen to trigger decisions,
and add your own trigger events, placeholders, conditions and actions. Depend on the `-api` jar each release attaches
(or JitPack: `com.github.AnyaChann:VelocityConduit:<tag>:api`, provided scope). The guide is [docs/API.md](docs/API.md),
with a tested example plugin in [tools/example-addon](tools/example-addon/).

## Credits

VelocityConduit's original command/trigger vocabulary and plugin concept were inspired by **VelocityCommands** by **Daniel Banks (Dann)** ([website](https://danielbanks.me/)). VelocityConduit is an independent project with its own package namespace, architecture, and codebase, maintained by **BachCter** with development and coding-agent workflow assistance from **Claude (Anthropic)**, **OpenAI Codex**, and **Paperclip** (self-hosted). Version 1.10 (presets, the new default files, five more plugins, the command cooldown and the check-up) was designed and built by **Claude**, who chose the last two; BachCter decided the rest. Version 1.13 (the line that runs through Weditor, the Wiki outline and the roomier animation creator) was built by **Claude** from the ideas and drawings of BachCter. It is not affiliated with or endorsed by the original author.
Initially, I only used AI for tasks like bug fixes, writing tests, quality assurance, managing the relay and wiki, implementing simple modules, and summarising documentation in the earlier versions. However, after recently using Opus 5.6, I found it to be impressive. I’m considering handing over some more challenging tasks to it.
## License

[MIT](LICENSE)
