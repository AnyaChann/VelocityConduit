**Make things happen across your whole Velocity network: welcomes, restart warnings, vote and rank messages, your own commands. There is no plugin to write, and when something does not run, it tells you why.**

> 🧪 **Open beta.** Every change is tested by an automated suite, but VelocityConduit is new to public networks, so expect some bugs. Back up `plugins/velocityconduit/` before you upgrade, and please [tell us what goes wrong](https://github.com/AnyaChann/VelocityConduit/issues/new?template=bug_report.md).

## Why VelocityConduit?

**1. It works for the network, not for one server.** A trigger starts when a player joins, changes server, votes or gets a new rank, at 03:55 on Mondays, or every 30 minutes. Conditions decide who it runs for, and one trigger can start the next. There are 48 events, 38 conditions and 43 actions to combine.

![Weditor with the trigger first-welcome open: it starts when a player joins for the first time, then shows the network's name in big moving letters, plays a sound, waits three seconds and sends a chat message](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-trigger.png)

**2. It tells you why something did not run.** *Recent runs* lists what ran and what was skipped, with the reason. A dry run shows what would happen for a player you describe, without doing it. *Show me* plays the messages, titles and sounds on a game screen in your browser, and in the game for you alone. Colours, links and placeholders are buttons, so nobody has to learn codes first. The *Overview* names what failed and what cannot work, such as a server name with a typo.

![The Recent runs of a VIP greeting: it ran for Alex, was skipped for Steve because the permission was missing, and was skipped for Alex again because of the cooldown](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-runs.png)

**3. You can change it while players are online.** Edit in your browser, on your phone or with buttons in chat. A change stays a draft until you save it, and you can read the exact difference first. Saving backs up the file. A file with an error never replaces what is running, and if the reload fails the old one is put back.

![Review changes: no problems found, one change, the cooldown from 1h to 12h shown line by line, and Save in the bar below](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-review.png)

**4. Your messages can move.** A title types itself, shines, counts down or runs across the screen. Choose one of 79 examples, write your own words, and watch them on a game screen before any player does. On a new installation, type `/showcase` or `/train` in game: a short show that only you see.

![What a new player sees, as Weditor draws it: the name OAKVALE unfolds and shines, a greeting types itself below it, and three seconds later a line arrives in chat](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/first-welcome.gif)

![The animation creator: a game screen with the title and the greeting below it, a time bar for each of them, and the settings of the chosen one beside it](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-animation.png)

**5. It puts things of its own on the screen.** A chest with items to click, a window with fields to fill in, a book, lines at the right side that stay up to date. They work on every server of your network, for games from 1.8 on (windows from 1.21.6 on), and nothing has to be installed there. You build them on a picture of the game's screen, and try a click before any player does.

![The creator of menus: a chest in the game with the rules, a lobby and a survival server to click, the text over one of them with the players who are there now, and beside it the name and the lines of that item](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-menu.png)

**6. Its conditions are a circuit you can read.** The line runs through each of them, into gates such as AND and OR, and on to the actions. One press shows whether it would run for a player, and where it stops.

![Only when, drawn as a circuit: the line of the page runs through three conditions, two of them into an OR gate, the one that is turned round past it, all of them into an AND gate, and from there back to the actions. It was tried with a player who is online: the way that is true for them is green](https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-conditions.png)

## Is it for you?

**Yes, if** you run several servers behind Velocity and want more than one or two of these things without writing Java.

**Use something else if:**
- You only want `/lobby` or `/discord`. A plugin made for just that is smaller, with nothing to learn.
- You have one server and no proxy. VelocityConduit runs on Velocity only.
- You cannot accept a beta on a busy network yet.

## Get started

1. Drop the jar into your proxy's `plugins/` folder and restart the proxy.
2. Run `/vc weditor` in the proxy console and open the link it prints.
3. Weditor asks what you want to do. Choose **Welcome new players**, or **All presets** to see the 47 ready-made presets.
4. Answer the two or three questions and press **Save**. It is on at once, and the next new player is greeted.

<img src="https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/docs/images/weditor-phone.png" width="300" alt="Weditor on a phone: Add something new, with a list of presets such as First-join welcome and Join and leave messages">

Prefer files? `plugins/velocityconduit/commands/` and `triggers/` are plain YAML. Each starts with an example, and many more are on the [examples page](https://github.com/AnyaChann/VelocityConduit/blob/master/docs/wiki/en/examples.md).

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

**For developers:** a public [API](https://github.com/AnyaChann/VelocityConduit/blob/master/docs/API.md), stable since 1.8.0, lets your plugin read what is loaded, run commands and triggers, listen to what happens and add its own events, conditions, actions and placeholders.

## What it costs your proxy

Measured on a laptop, with and without the plugin:

- **Start-up:** 0.9 seconds more. **Memory:** about 11 MB more, however many players have ever joined.
- **A join:** 0.1 ms with no triggers, 0.5 ms when 10 triggers run and 3 ms when 100 run. The first joins after a start are slower.
- **With nobody online:** no difference we could measure.
- **With 300 players online:** about 17 MB more memory, and no difference in CPU time that we could measure while nothing runs.
- **An animation for 300 players:** next to nothing while its text rests. One whose letters all change colour 20 times a second keeps about one core busy while it plays. However many are watching, animations take a fifth of the processor at most; above that, everyone sees fewer moments of them.

[How this was measured, and what was not](https://github.com/AnyaChann/VelocityConduit/blob/master/docs/M39_COST.md)

**If the relay is ever gone,** your commands and triggers go on as before, because they never use it. You can still edit with `/vc weditor mode local`, in chat or in the files.

## Made to be easy to live with

- **Opens anywhere.** `/vc weditor` gives you a link that works even on a hosting panel or a home connection with no port open, through an end-to-end encrypted relay. It can also stay on your machine.
- **Explains itself.** The built-in Wiki covers every command type, action, event, condition and placeholder, offline too.
- **Speaks your players' language.** English and Vietnamese are included, each player gets their own client's language, and you can add more.
- **Careful with power.** A change that adds a console command needs a one-time code from the console or chat. Separate permissions decide who can look, who can edit and who can touch the console.
- **Easy to upgrade.** New settings are added to your `config.yaml`; your commands and triggers are kept.

## Good to know

- **Requires** Velocity 3.3.0 or newer (3.4.0+ recommended, tested up to 4.4) and Java 17+. No other plugin is required.
- **Permissions:** `velocityconduit.admin` for `/vc`, plus `velocityconduit.editor`, `.editor.edit` and `.editor.privileged` for the editors. Each of your commands can have its own permission.
- **Network use:** no telemetry, no update check. The proxy connects out only while Weditor is open in relay mode (the default). The relay at `relay.2c2tmc.io.vn` is experimental, run by the author, and sees only encrypted data. Its address, like the Wiki's, is temporary and may change in a later version. Run your own copy, or use `/vc weditor mode local` to keep the editor on your machine. "Report a bug" only opens a pre-filled GitHub issue.
- **Open source** under the MIT License, with an automated test suite run on every change.

📖 [Wiki](https://wiki.2c2tmc.io.vn) · 🛠️ [Source](https://github.com/AnyaChann/VelocityConduit) · 🐞 [Report a bug](https://github.com/AnyaChann/VelocityConduit/issues/new?template=bug_report.md) · 💡 [Suggest a feature](https://github.com/AnyaChann/VelocityConduit/issues/new?template=feature_request.md) · 📝 [Changelog](https://github.com/AnyaChann/VelocityConduit/blob/master/CHANGELOG.md)

<sub>Inspired by the command and trigger vocabulary of VelocityCommands by Daniel Banks (Dann). VelocityConduit is an independent project by BachCter, built with help from Claude (Anthropic), OpenAI Codex and Paperclip, and is not affiliated with the original author.</sub>
