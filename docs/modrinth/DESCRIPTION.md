**Custom commands and automatic triggers for your Velocity proxy, built in a web editor instead of a YAML file, and never able to break what is running.**

> 🧪 **Open beta.** VelocityConduit is feature-complete and tested on every change, but it is new to public networks and may still have bugs. Back up `plugins/velocityconduit/` before you upgrade, and please [report anything odd](https://github.com/AnyaChann/VelocityConduit/issues/new?template=bug_report.md): every report helps.

![Weditor, the built-in web editor, with the "welcome" command open: the Explorer lists the command files and the editor shows its actions in order](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-commands.png)

## Why VelocityConduit?

Running a network means a pile of small things: a `/lobby` and a `/discord`, a welcome for new players, a warning before the nightly restart, a reminder of the rules. On a proxy, each one usually means another plugin, or a config file edited by hand on a live server, where one typo takes everything down.

VelocityConduit puts all of it in one place, and makes changing it safe:

- 🧩 **One plugin for the small things.** Commands, welcome messages, scheduled broadcasts, server shortcuts, first-join tours: no more five plugins for five jobs.
- 🖱️ **No YAML required.** Build commands and triggers in **Weditor**, a web editor that works on your phone, or with clickable buttons in chat. The YAML is still there if you prefer it.
- 🛡️ **A mistake can't take your network down.** Every change is a draft until you save it. You see the exact diff, the file is backed up, and if the reload fails it is put back as it was. Something broken never replaces what is running.
- 🔍 **No more guessing why it didn't run.** *Recent runs* tells you, per trigger or per player, what ran, what was skipped and why ("condition not met: server lobby"), and what failed.
- 🧪 **Try it before your players do.** A dry run shows what a trigger would do for a player you describe, or what typing `/warp lobby fast` would do, without running anything.

## What you can build

- `/lobby`, `/hub`, `/survival`: **server shortcuts** in four lines.
- A **first-join tour**: a title, a sound, a pause, then a rules reminder, chained one after another.
- **Scheduled messages**: "Restart in 5 minutes" at 03:55 on Mondays and Thursdays, or a tip every 30 minutes while enough players are online.
- **Staff tools**: an `/alert` only staff can use, console commands behind a permission.
- **Smart reactions**: greet players by their client's language, react to a kick or a server switch, welcome a player after a login, announce a LuckPerms rank change, offer a resource pack and help those who decline it.
- **Counters and limits**: run something once per player, at most three times, or once a day, with player variables to count visits.

20+ events, 15+ conditions (permission, server, time, chance, client version, language…) and 17 action types (titles, boss bars, sounds, tab list, server transfer, console commands…) to combine. Full list in the [Wiki](https://wiki.2c2tmc.io.vn).

![Weditor on a phone: a trigger open on its own screen, with its tabs, its settings and the draft bar with its one button](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-phone.png)

## Works with the plugins you already run

All optional. When one is on the proxy, VelocityConduit reads it; none is modified, and each can be switched off in `config.yaml`.

| Plugin | What you get |
|---|---|
| **VeloAuth**, **LimboAuth**, **AuthMeVelocity**, **LibreLogin** | a trigger when a player has logged in |
| **LuckPerms** | group, prefix, suffix and meta placeholders, conditions, group added or removed events |
| **Floodgate** or **Geyser** | conditions and placeholders for Bedrock players |
| **MiniPlaceholders** | its tags in your messages, and VelocityConduit's placeholders for other plugins |
| **Maintenance** | events, conditions and placeholders for maintenance mode |
| **LibertyBans** | triggers when a player is punished or pardoned |
| **NuVotifier** | a trigger for each vote |
| **ajQueue** | a player's place in the queue, and a trigger when their wait ends |
| **SayanVanish** | a condition for hidden players, and triggers when they hide or show themselves |
| **TAB** | VelocityConduit's placeholders in the tab list and scoreboard |

Other login plugins can report a login with a console command.

**For developers:** a public [API](https://github.com/AnyaChann/VelocityConduit/blob/master/docs/API.md), stable since 1.8.0, lets your plugin read what is loaded, run commands and triggers, listen to what happens and add its own events, conditions, actions and placeholders.

## Made to be easy to live with

- **Opens anywhere.** `/vc weditor` gives you a link, and the editor opens even when your proxy runs on a hosting panel or a home connection with no port open (through an end-to-end encrypted relay). It can also stay entirely on your machine.
- **Explains itself.** A built-in Wiki, in the editor and offline, covers every command type, action, event, condition and placeholder.
- **Speaks your players' language.** English and Vietnamese out of the box, each player in their own client's language, and you can add more.
- **Careful with power.** Changes that add console commands need a one-time code confirmed in the console or in chat, and three permission levels separate who can look, who can edit and who can touch the console.
- **Upgrades without surprises.** New settings are added to your `config.yaml` with their comments; your commands and triggers are kept.

## Get started in a minute

1. Drop the jar into your proxy's `plugins/` folder and restart.
2. Run `/vc weditor` in the console and open the link.
3. Pick one of the examples (they ship switched off) and switch it on: it applies at once. Or build your own and press **Save**.

Prefer files? `plugins/velocityconduit/commands/` and `triggers/` are plain YAML, full of commented examples. See the [worked examples](https://github.com/AnyaChann/VelocityConduit/blob/master/docs/wiki/en/examples.md).

## Good to know

- **Requires** Velocity 3.3.0 or newer (3.4.0+ recommended, tested up to 4.3) and Java 17+. No other plugin is required.
- **Permissions:** `velocityconduit.admin` for `/vc`, plus `velocityconduit.editor`, `.editor.edit` and `.editor.privileged` for the editors. Each of your commands can have its own permission.
- **Network use:** no telemetry, no update check. The proxy connects out only while Weditor is open in relay mode (the default). The relay at `relay.2c2tmc.io.vn` is experimental, run by the author, and sees only encrypted data. Its address, like the Wiki's, is temporary and may change in a later version. Run your own copy, or use `/vc weditor mode local` to keep the editor on your machine. "Report a bug" only opens a pre-filled GitHub issue.
- **Open source** under the MIT License, with an automated test suite run on every change.

📖 [Wiki](https://wiki.2c2tmc.io.vn) · 🛠️ [Source](https://github.com/AnyaChann/VelocityConduit) · 🐞 [Report a bug](https://github.com/AnyaChann/VelocityConduit/issues/new?template=bug_report.md) · 💡 [Suggest a feature](https://github.com/AnyaChann/VelocityConduit/issues/new?template=feature_request.md) · 📝 [Changelog](https://github.com/AnyaChann/VelocityConduit/blob/master/CHANGELOG.md)

<sub>Inspired by the command and trigger vocabulary of VelocityCommands by Daniel Banks (Dann). VelocityConduit is an independent project by BachCter, built with help from Claude (Anthropic), OpenAI Codex and Paperclip, and is not affiliated with the original author.</sub>
