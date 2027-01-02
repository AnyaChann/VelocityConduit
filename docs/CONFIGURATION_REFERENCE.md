# Configuration and Administration Reference

This document contains the detailed YAML, trigger, command, and editor reference. For a short project overview and build instructions, see the [main README](../README.md).

Inside Weditor, the Wiki's **Reference** pages (Command types, Action types, Trigger events, Conditions, Placeholders and limits) are generated from the running plugin's registries, with an example for every entry; they are the authoritative list of what a definition can use. This document stays the reference for reading outside the plugin.

## Configuration

The data directory `plugins/velocityconduit/` contains:

| Path | Contents |
|---|---|
| `config.yaml` | Plugin settings for player-state retention, trigger-chain limits, editor backup retention, how Weditor looks, and web-editor connection/security. Existing `settings.useLegacyColours` values are tolerated but deprecated and ignored; message format is selected per template. |
| `commands/*.yml` / `*.yaml` | Commands entered by players. Each file is loaded separately; command names must be unique across files |
| `triggers/*.yml` / `*.yaml` | Triggers: run automatically when an event occurs, without anyone entering a command. Same rules as `commands/` |
| `.internal/` | Plugin-owned bookkeeping; do not edit it. `state.db` holds the players (who was seen, their `once` / `cooldown` / `max_times` counters and their variables) and what the plugin notes for itself; `state.json` is a copy of the players ([Where players are kept](#where-players-are-kept-m40f)). `native/` holds the database's library for your system |
| `.editor-backups/` | The file as it was before each change, beside the changed file; Weditor's Backups tab restores from it |

**After an upgrade** (M27a) the plugin brings `config.yaml` up to date when it starts and on `/velocityconduit reload`: every setting the new version adds is written into your file with its comment, after the setting that comes before it in the bundled file, in your file's indentation and line endings; a renamed setting gets its new name, and one the plugin no longer reads gets a `# Not used since config-version <n>` line. Your values, your comments and keys you added are never changed. The old file is kept in `.editor-backups/` first (restorable from Weditor's Backups tab), the console lists what was added, and `config-version` at the top records the version. If the result would not parse, or would change a value, nothing is written and the console says why.

On first run, the plugin creates `commands/default.yaml` and `triggers/default.yaml` with [examples](wiki/en/overview.md#what-a-new-installation-has) of what it can do. The seven commands that are switched on are seen only by the player who types them; the command for everyone and all nine triggers are switched off. Ready-made commands and triggers are [presets](wiki/en/editor.md#presets), and complete files to copy are on the Wiki's [Worked examples](wiki/en/examples.md) page. Files you already have are never replaced; these two are written only when the folder holds no YAML file.
Each file can wrap its contents in a `commands:` or `triggers:` section (recommended).

`/velocityconduit reload` reloads everything. **If any file contains an error, the entire reload is aborted** and the currently running commands and triggers are kept unchanged. Startup behaves differently: valid parts are still used, invalid parts are skipped and reported to the console (with `file > name > ...`).
An entry with `enabled: false` is not validated in detail.

## Commands (`commands/`)

A command says who may use it, what can be typed, and what happens. With `actions`, `usages` or `subcommands` it needs no `type`. The types are short forms for one job:

| `type` | What it does | Fields |
|---|---|---|
| `sequence` | runs a list of actions; the same as no `type` | `actions` |
| `message_self` | a text to the player who types it | `message` |
| `message_other_player` | a text to another player | `message`, `sent` |
| `broadcast` | a text to everyone | `message`, `view_permission` |
| `console_command` | commands in the proxy console | `to-run`, one entry for each step |
| `server` | takes the player to a server | `server`, `message` |
| `alias` | types another command | `runs` |
| `list` | who is online, in pages | `line`, `header`, `empty`, `server`, `with_permission`, `per_page` (10) |
| `find` | on which server a player is | `message` (with `%found_player%` and `%found_server%`), `offline` |
| `reply` | answers the last private message | `message`, `sent`, `nobody` |
| `toggle` | turns a variable of the player `on` and `off` | `variable`, `message_on`, `message_off`, `starts_on` (`false`) |
| `block` | hides a command of the network from those without `permission` | `message` |

Hidden players are left out of `list`, and `find` calls them offline. `block` hides the command its `command` line names, whatever the key is; several can hide the same one. It takes no arguments, usages or subcommands and is no subcommand itself. What a player sees in the suggestions changes with the next server they go to; the command itself is refused from the reload on. When the game signed the line and the proxy cannot stop it without disconnecting the player, it runs that once, and the console says so. On Velocity 3.3.0 the command only leaves the suggestions and still runs; stopping it needs 3.4.0 or newer.

### Arguments

An argument is `[name:type]`; `%name%` stands for what was typed, in every text and action of the command. The game checks and suggests it while the player types.

| `type` | What fits |
|---|---|
| `word`, `string`, `greedy_string` | one word; one word or a text in quotes; the rest of the line (only as the last) |
| `player` | the name of a player; those online are suggested |
| `known_player` | a player who has been here, online or not |
| `server` | a server of `velocity.toml` |
| `number`, `decimal` | a number, whole or with a decimal point. A range stands in brackets: `number(1-60)`, `number(1-)`, `decimal(..0.5)` |
| `duration` | a time with one unit: `30s`, `10m`, `2h` |
| `yes_no` | `yes` or `no` |
| `choice(shop,arena)` | one of these words |

`[page:number?]` may be left out, and `[page:number=1]` is `1` then. Only the last arguments may be left out. A default that is not of its type is a load error.

### Several ways to type a command: `usages` (M43c)

```yaml
warp:
  command: /warp
  missing: true
  actions:                          # /warp alone
    - type: message
      message: "<gray>Places: <white>shop, arena"
  usages:
    - arguments: "[place:choice(shop,arena)]"
      warmup: 3s
      actions:
        - type: connect
          server: "%place%"
    - arguments: "[place:choice(shop,arena)] [who:player]"
      permission: network.staff
      actions:
        - type: message
          message: "<gray>You asked for %who%."
```

- `usages` is a list; each entry has `arguments` (only arguments, no fixed words) and `actions`. What stands under the command is what happens when its own `command` line is typed.
- When a word fits several ways, the most exact type gets it, in this order: `choice`, `yes_no`, `number`, `decimal`, `duration`, `server`, `known_player`, `player`, `word`, `string`, `greedy_string`. Two ways that cannot be told apart are a load error.
- An entry can have `permission`, `conditions`, `refused`, `missing`, `cooldown`, `once`, `max_times`, `confirm`, `warmup`, `sound`, `on_failure`, `on_error` and `enabled`. The permission, conditions and limits of the command are asked as well; the others are as the command says when the entry does not say them.

### What a command asks before it runs (M43c)

| Field | Value |
|---|---|
| `conditions` | what must hold for the player, as in a [trigger](#triggers-triggers); `refused` is what they are told otherwise |
| `cooldown` | see [Cooldown](#cooldown) |
| `once: true`, `max_times: 3` | how often one player may use it in all; kept in the state database |
| `confirm: 15s` | asks whether they mean it. A click, or the same line typed again within that time, runs it |
| `warmup: 3s` | runs after that time, unless they left the server they typed it on |
| `missing` | what they are told when an argument is missing. `true` tells how the command is typed, and `%usage%` stands for that in a text of your own. Without it the line goes on to the server behind |

They are asked in this order: permission, conditions, uses left, confirm, cooldown, warmup. A run that is refused, not confirmed or left during the warmup uses up nothing.

`on_failure` and `on_error` (without a `type`, or with `sequence`) hold actions for when an action could not do its work or breaks, as in a trigger.

### Text and placeholders

Each message template automatically detects its format: valid MiniMessage tags use MiniMessage, valid legacy `&`/`§` colour codes use Legacy, and text without recognized formatting is treated as literal Raw text. A single template must not mix Legacy codes and MiniMessage tags; Weditor validation reports this before apply. Prefix a marker with a backslash to show it literally, for example `\\&a`, `\\§a`, or `\\<gold>`. The former `settings.useLegacyColours` key is deprecated and ignored; existing files containing it still load, and new `config.yaml` templates omit it.
Available placeholders: `%player_name%`, `%player_id%`, `%player_ping%`, `%server_name%`, `%server_online_players%`, `%proxy_total_players%`, plus the proxy facts `%proxy_server_count%`, `%proxy_server_online:<server>%` (players on that server, `Unknown` for an unknown name), `%proxy_client_brand%`, `%proxy_client_version%`, `%proxy_protocol%` and `%proxy_virtual_host%` (client facts say `Unknown` when the proxy does not know them). Only the first two proxy facts work in a proxy-wide trigger, where there is no player. See [M16d](M16D_PROXY_FACTS_DESIGN.md).

### `type: sequence` and the `actions` list

Runs a list of `actions` in order; `delay: 3s` pauses (units: `ms`, `s`, `m`, `h`, `d`; each `delay` is limited to 7 days) and then continues without blocking the proxy. If the player leaves while waiting, the remaining steps are dropped.

| `type` | Fields |
|---|---|
| `message` | `message` (one line or a list of lines) |
| `broadcast` | `message`, optional `view_permission` |
| `title` | `title` and/or `subtitle`, `fade-in` / `stay` / `fade-out` (ticks, 20 ticks = 1 second) |
| `actionbar` | `message` |
| `bossbar` | `message`, `color`, `overlay`, `progress`, `duration` (5s by default) |
| `animation` | a `text` that moves on the action bar, as a title or subtitle, or on a boss bar; see [Animations](#animations-animation-m41) |
| `sound` | `sound` (Minecraft ID such as `ui.toast.in`), `volume`, `pitch` |

A step that reports a normal failure or an execution error is logged by default; when the enclosing trigger defines `on_failure` or `on_error`, the corresponding handler is run as well. The main sequence still continues with subsequent steps.
The following actions are only available **inside triggers**: `run_trigger`, `console_command`, `player_command` (see below).

### For whom, only if, and wait: `to`, `if`, `wait` (M43d)

Fields that mean the same in every action that has them:

| Field | Where | Meaning |
|---|---|---|
| `if` | every action, and `delay` | conditions, as a trigger has them. When they do not hold, this one is left out and the next one runs |
| `to` | actions a player sees, hears or that are done to them | who gets it: `player` (default), `server`, `server:NAME`, `everyone`, `permission:NODE`, `player:NAME`, or an argument or variable that holds a name, such as `%friend%` |
| `wait` | `connect`, `console_command`, `player_command`, `server_command` | `true`: the next action begins when this one is done. Default `false` |

```yaml
actions:
  - type: title
    to: everyone
    title: "<red>Restart soon"
  - type: connect
    if:
      - not:
          - server: lobby
    server: lobby
    wait: true
```

- With `to`, the text is still about the player the list runs for; `%player_name%` does not become the reader's name. `for_each` does that.
- Without a player (`scope: proxy`), `player` and `server` are errors: the action needs a `to` that names somebody.
- A name that is not online is a *failure* (`on_failure`). Nobody found by `server`, `everyone` or `permission:` is not.
- `connect` and `player_command` for others than the player are **privileged**, as `kick` always is.
- Something costly for many players, such as `connect`, is spread over ticks, 50 players in each.

### Actions that hold actions (M43d)

| `type` | Fields | What it does |
|---|---|---|
| `choose` | `branches` (each with `if` and `actions`), `else` | runs the first branch whose conditions hold, or `else` |
| `random` | `branches` (each with `actions` and a `weight`, 1 to 1,000,000, default 1) | draws one branch |
| `repeat` | `actions`, `times`, `while`, `every` | runs its actions so many `times`, as long as `while` holds, or for good; `every` is the pause between two turns. `%turn%`, `%turns_left%` |
| `for_each` | `players` (as `to`), `matching`, `every`, `actions` | runs its actions for each of the players, as if they had started it; `%started_by%` is who did. With `every`, one after the other |
| `wait_for` | `until`, `within`, `otherwise` | goes on when the conditions hold. After `within`, `otherwise` runs and the list ends |
| `stop` | `what`: `all` (default), `repeat`, `turn` | nothing after it runs; or only the `repeat`, or this turn of it, ends |

```yaml
actions:
  - type: repeat
    times: "%seconds%"
    every: 1s
    actions:
      - type: title
        title: "<gold>%turns_left%"
  - type: random
    branches:
      - weight: 9
        actions:
          - type: message
            message: "Nothing this time."
      - actions:
          - type: broadcast
            message: "%player_name% won!"
```

- They can stand inside each other to any depth that anybody can read; one list holds up to 10,000 actions and one action up to 1,000 branches.
- A `repeat` without `times` takes at least 50 ms a turn. It ends when its player leaves, when its definition is changed or switched off, and with **Stop** in Weditor's Runs.
- A run with a very long `repeat` lets other runs go on in between; it holds up no thread.
- An action inside that fails goes to `on_failure` like any other, and the list goes on.

### More actions (M43d)

| `type` | Fields | |
|---|---|---|
| `stop_sound` | `sound` | without it, every sound |
| `clear_chat` | `lines` (100; at most 1,000) | empty lines push the chat out of sight |
| `clear_bossbar` | | the bars VelocityConduit shows |
| `suggestions` | `words`, `op` (`set`, `add`, `remove`) | what the chat offers with Tab; Minecraft 1.19.1 and newer |
| `server_links` | `links`, one `Label \| https://…` a line | *Server Links* in the pause menu; Minecraft 1.21 and newer. `website`, `support`, `news`, `bug_report` and the game's other labels are shown in the player's language |
| `set_cookie` | `key` (`mynetwork:origin`), `value` (up to 5,120 bytes) | kept by the game until it is closed, also over a transfer; Minecraft 1.20.5 and newer |
| `set_global` | `name`, `op`, `value` | like `set_var`, for the whole network; `%global:NAME%` in every text, also without a player. Kept over a restart, written every few seconds |
| `log` | `message`, `file` | a line in the console, or with date and time in `logs/FILE.log` in the plugin's folder. At 10 MB the file becomes `FILE.1.log` |
| `server_command` | `command`, `server` | see below; **privileged** |
| `plugin_message` | `channel`, `data`, `server`, `format` (`texts`, `raw`) | for a plugin on a server that listens to the channel; somebody has to be on that server. **Privileged** |
| `add_server`, `remove_server` | `name`, `address` | the proxy's list of servers, until it restarts; `velocity.toml` stays as it is. **Privileged** |

An action for a newer game does nothing for a player on an older one.

### A command on a server: `server_command` (M43d)

```yaml
actions:
  - type: server_command
    server: survival                       # without it, the server the player is on
    command: "give %player_name% diamond 3"
    wait: true
```

It runs in the console of a server behind the proxy, also when nobody is on it. The same VelocityConduit jar has to be in
that server's `plugins` folder: Paper, Folia, Spigot 1.19 and newer, and their forks. The proxy has to be Velocity 3.4.0 or newer.
There is no port to open: the commands travel as pings of the server list, encrypted and signed with a secret both sides know.

**The secret.** With `player-info-forwarding-mode = "modern"` both sides already have one, and nothing is to be done. Otherwise
type `vcserver key` in the console of the server, and the line it answers with, `velocityconduit pair <server> <key>`, in the
console of the proxy. `velocityconduit pair <server> forget` takes it back.

**On the server**, `plugins/VelocityConduit/config.yml` has `allow` (the commands the proxy may run, by their first words;
empty: every one) and `log` (a line for each). `/vcserver` tells how it stands, `/vcserver reload` reads the file again;
permission `velocityconduit.server`.

- A command runs once or not at all. When the server stops in between and nobody can tell, the reason says so, and it is not sent again.
- It is a *failure* when the server is not reachable, does not know the command, does not allow it, or answers in red. `%failure_reason%` holds what it said.
- Plugins there see the console. A command of the game that ran but failed (`give` to somebody who is not there) is a failure on Paper and Folia; Spigot and very old Paper do not hand out what the game says, so there it counts as done. The same goes for `say`, `me`, `tell` and `teammsg` everywhere: they run under the name of the server.
- A value typed by a player may not add words to it, as in `console_command`.
- Commands for the same server that come at the same time go together, up to 1,000 in one ping; one is at most 16,000 bytes long.

### On the player's screen: `menu`, `dialog`, `sidebar`, `book` (M43f)

Shown by the proxy itself, on any server, with nothing installed there. The Wiki page *Menus, dialogs and sidebars* has examples of all of them.

```yaml
- type: menu
  title: "Where to?"
  rows: 3                       # 1 to 6; default 3
  refresh: 1s                   # how often values are read again; or never
  if-busy: replace              # when the server has a menu open: replace (default) or skip
  wait: false                   # true: the next action waits until it is closed
  items:
    - slot: 12                  # 1 (top left) to 54, "10-17", "1, 3", a list, border or rest
      item: copper_golem_statue, lightning_rod   # the first one the player's game knows
      amount: 1                 # 1 to 99, or a value such as %proxy_total_players%
      name: "<aqua>Survival"
      lines: ["<gray>%proxy_server_online:survival% playing"]
      glint: true
      head: "%player_name%"     # a player's name, or the text of a skin
      model: 7                  # for a resource pack
      if: [{permission: network.vip}]
      click: any                # any, left, right or shift
      close: true               # whether a click closes the menu
      actions: [{type: connect, server: survival}]    # %click% is left, right, shift or other
  on_close: []                  # when the player closes it without a click
```

| `type` | Fields | |
|---|---|---|
| `menu` | above | Minecraft 1.8 and newer; needs a player who runs the list |
| `close_menu` | | closes a menu, dialog or book, also one of the server |
| `dialog` | `title`, `parts`, `esc` | Minecraft 1.21.6 and newer; older games get the texts and buttons in chat |
| `sidebar` | `title`, `lines` (at most 15), `refresh`, `duration`, `if-busy` | stays over a change of server |
| `clear_sidebar` | | the sidebar of the server comes back |
| `book` | `text`; a line with only `---` begins a page | at most 100 pages; nobody gets an item |

The parts of a dialog:

| Part | Its other fields | `%name%` in the actions of a button |
|---|---|---|
| `text: "…"` | | |
| `field: name` | `label`, `start`, `long` (256; at most 10,000), `lines` (at most 55) | what was written |
| `switch: name` | `label`, `on` | `true` or `false` |
| `range: name` | `label`, `from` (0), `to` (10), `step` (1), `start` | the number |
| `choice: name` | `label`, `options` (a list of texts, or `value: text`), `start` | the value |
| `button: "…"` | `tip`, `actions` | |

- Which items and packets a version of the game has comes from a table in the jar. For a game newer than the table nothing is shown, and the console says so once.
- The game is only read along for a player from the moment something is shown there. `sidebar`, `afk`, `back`, the conditions `afk`, `world`, `game_mode` and `health`, and `if-busy: skip` have to know from the start: a configuration that uses one of them reads along for everybody. Whoever may open Weditor is read along in any case, so that **Show me** can put back what the server shows there.
- A sidebar or a menu can belong to the server behind or to another plugin on the proxy. Both are seen, also when that plugin has Velocity read these packets itself, as TAB's scoreboard and protocolize do.

### Animations: `animation` (M41)

```yaml
- type: animation
  show: title                     # actionbar (default), title, subtitle or bossbar
  text: "<gold><b>TOURNAMENT</b></gold>"
  in: unfold
  while: shine
  stay: 5s
  wait: false                     # the next one plays at the same time
- type: animation
  show: subtitle
  text: "<gray>It begins in <white><count></white>"
  in: none
  stay: 5s
```

| Field | Value | Default |
|---|---|---|
| `text` | the text; several lines come one after another. `<count>` is the time left of `stay`, `<bar>` a bar of 20 signs that empties | needed, unless there are `frames` |
| `show` | `actionbar`, `title`, `subtitle`, `bossbar` | `actionbar` |
| `in` / `out` | `typewriter`, `words`, `sweep`, `scatter`, `decode`, `unfold`, `gather`, `slide`, `fade`, `none` | `typewriter` / `fade` |
| `in-time` / `out-time` | a time | by the length of the text; `fade` 500ms / 1s |
| `while` | `none`, `shine`, `colors`, `wave`, `sparkle`, `pulse`, `blink`, `lights`, `fill`, `glitch` | `none` |
| `cycle`, `colors` | how long one round of `while` takes, and its colours: names or `#rrggbb` with commas, or a list | by the kind |
| `stay` | a time, also `0` | `3s` |
| `end` | shown for two seconds when a countdown is over | nothing |
| `in-sound`, `count-sound` | a sound id: for every letter or word that comes, and for every second of a countdown | none |
| `cursor` | a sign after a text that is typed | none |
| `from`, `track` | for `slide`: `right` or `left`; `dots` marks its way | `right`, `none` |
| `frames`, `speed`, `still` | drawn by hand instead of a text: a line for each frame, `300ms \| text` for one that is seen longer; how long a frame is seen; whether frames of different width begin at the same place | none, `150ms`, `true` |
| `times` | how often it plays | `1` |
| `color`, `overlay`, `progress` | of a boss bar. `progress` is `0.0` to `1.0`, `drain` or `fill` | `yellow`, `progress`, full; a countdown drains it |
| `after` | how long it waits after the animations it plays together with have begun | `0` |
| `wait` | whether the next action waits until it is over | `true` |
| `to` | `player`, `server` (everyone on theirs), `everyone` | `player`; `everyone` where no player is involved |
| `view_permission` | only players who have it see it | everyone in `to` |
| `if-busy` | `replace`, `wait` (up to a minute), `skip` | `replace` |

- A time has a unit (`ms`, `s`, `m`, `h`, `d`), goes in steps of 50ms, and is at most 7 days.
- **Together.** Entries that follow one another play at the same time while each but the last has `wait: false`, `to`, `view_permission` and `if-busy` are the same, and every one has a place of its own. The next action comes when all of them are over, or at once when the last has `wait: false` too.
- **Everywhere.** Allowed in commands, player triggers and proxy-wide triggers. Without a player `to: player` and `to: server` are load errors, as are `%player_name%` and the like in the text.
- **Its place.** The title with its subtitle is one place and the action bar another; boss bars stand under each other. `if-busy` looks at other animations. A plain `title` or `actionbar` always takes the place, and `clear_title` ends an animation there. A player who moves to another server keeps seeing it, but with `to: server` it ends as they leave; one who joins or comes to that server while it plays sees it from then on.
- **Values.** Placeholders in the text are read again every second. `%player_name%`, `%player_id%`, `%random:…%` and typed arguments stay what they were at the start.
- **What the game can do.** At most 20 changes a second. Before 1.16 a colour becomes the nearest of the 16, and 1.8 has no boss bars. A field that changes nothing where it stands is a load warning; so is `while: blink` with a `cycle` under 334ms, because light that flashes more than three times a second can harm people.
- **Many viewers.** No limit on animations or viewers. In each 50 ms, sending all of them together gets 1 ms for every core of the machine, 20 ms at most. When that is not enough (several hundred viewers of a text in which every letter changes its colour 20 times a second), everyone sees fewer moments of it. Words and times stay the same. [What it costs](M39_COST.md#an-animation-that-many-players-see).

### Cooldown

`cooldown: 30s` on a command makes the same player wait that long between two runs (`ms`, `s`, `m`, `h`, `d`; above 0 and at most `3650d`). A value that cannot be read is an error, as for a trigger.

- It is counted for each player and each command, whichever alias they type. A subcommand has its own `cooldown`, or none: its parent's does not count for it. One on a way to type the command (`usages`) is counted beside that of the command.
- The wait starts when the command runs, not when it is refused for a missing permission or a line that does not fit. A refused run is not reported to other plugins as a use.
- The player is told how long is left, in their language. `velocityconduit.cooldown.bypass` skips every cooldown.
- It is kept in memory: a reload keeps the wait (a shorter `cooldown` counts at once), a restart clears it. `state reset` does not touch it.
- An `alias` command and a trigger's `player_command` run a line as the player, so the cooldown of the command they run counts.

### When it starts again before it is over: `while-running` (M43b)

A command with `actions` or a trigger with a `delay` may start again for the same player while the last run is still going on. `while-running` says what happens then:

| Value | What happens |
|---|---|
| `together` | Both run side by side. The default. |
| `skip` | The new one does not start. A player who typed the command is told to wait; a trigger is noted as skipped in its history. |
| `restart` | The last one ends where it stands, and the new one starts. |
| `queue` | The new one waits until the last one is over. |

- It is counted for each player and each definition; a run without a player (a `schedule` for the whole proxy, the console) is counted by itself.
- A run is over when its list has come to the end, with its delays. A boss bar or a scoreboard it left on the screen does not count.
- A run that waits in line is let go when its player leaves.

### Subcommands

`subcommands` holds commands below a command, up to eight levels deep (M43c). Each is named by its key and is written like a command: a `type` or `actions`, `aliases`, `permission`, `usages`, more `subcommands`. With the parent `/info`, the child `rules` is run as `/info rules`.

```yaml
info:
  command: /info
  message: "<gold>Server info</gold>"
  type: message_self
  subcommands:
    rules:
      aliases: [r]
      type: message_self
      message: "<white>1. Be kind."
    staff:
      permission: network.staff
      subcommands:
        note:
          command: /note [who:known_player]
          actions:
            - type: message
              message: "<gray>Nothing is written about %who%."
```

- `command` is needed only when a subcommand takes arguments. It starts with the name of the subcommand.
- A subcommand has only a permission of its own: that of the command above it is not asked. A command that holds nothing but subcommands does nothing itself; who types it reads how it is used.
- Switching a command off switches what is below it off too.

### `type: message_other_player`

Sends the message to another player, who must be named by a parameter called exactly `otherPlayer`, for example
`/msg [otherPlayer:player] [message:greedy_string]`. Without that parameter the command is refused when it loads.

## Triggers (`triggers/`)

```yaml
triggers:
  welcome:
    on: first_join            # one event, or a list: [join, server_switch]
    conditions:               # optional; all must match
      - server: lobby
    cooldown: 10s             # optional
    actions:
      - type: title
        title: "<gold>Welcome %player_name%"
      - delay: 3s
      - type: message
        message: "<white>Enjoy your stay on %server_name%!"
```

| `on` | When |
|---|---|
| `login`, `first_server` | Before the player is let in; when their first server is chosen (M43e, [below](#coming-in-the-server-list-the-chat-and-servers-events-of-m43e)) |
| `join` | Player joins the proxy (after reaching the first server) |
| `first_join` | First time this UUID joins the proxy; runs before `join` |
| `server_switch` | Server change; use `from` / `to` (a name or list) to filter |
| `disconnect` | Player disconnects |
| `server_stopped` | The server a player is on stops or crashes; can send them to another server (see below) |
| `veloauth_auth_success` | VeloAuth reports the player has authenticated and is on a playable server (see below) |
| `online_mode_auth_success` | The proxy is in online mode and Mojang verified the player's account, as they join (needs `integrations.online-mode-auth: true`; see below) |
| `external_auth_success` | Another login plugin reported a login through `/velocityconduit auth` (see below) |
| `interval` | Repeats according to `every`: per player by default, or once for the whole proxy with `scope: proxy` (see below) |
| `transferred`, `cookie`, `chat`, `command_done`, `plugin_message`, `server_started`, `server_down`, `server_list` | M43e, [below](#coming-in-the-server-list-the-chat-and-servers-events-of-m43e) |
| `schedule` | Runs at fixed times of day (`at`, `days`, `dates`, `timezone`), once for the whole proxy (see below) |
| `conditions_met` | No event of its own: each time the trigger's `conditions` become true for an online player (see below) |
| `chain` | Runs only when called by another trigger (see below) |

Additional trigger placeholders: `%previous_server%` (empty when the player just joined the proxy), `%trigger%` (the event that activated it, e.g. `join`, `interval`, `schedule`), `%first_join%` (`true`/`false`), `%auth_method%` (only for the login events; empty for other events).

### Conditions (`conditions`)

A list, with exactly one key per entry; a list used as a value means "any of these values":

- `server: [lobby, survival]`: the player is on one of these servers
- `permission: some.permission`
- `first_join: true|false`
- `username: "^Admin_.*"`: regex matching the **entire** name, case-sensitive
- `auth_method: [login, session]`: authentication method (case-insensitive)
- `all: [...]`, `any: [...]`, `xor: [...]`, `not: [...]`: combine conditions, nested up to 8 levels. `xor` asks for exactly one of them, not more; `one` is the same, its word in 1.16.0

More of them: [time, chance, version, runs](#time-chance-client-version-run-count-conditions-m17f), `locale`, `client_brand`, `server_online` and `last_seen` (further below), [values, time played, address, days, the network](#conditions-of-m43e).

When a condition fails, the trigger does not run and **does not** count as a run. On `disconnect` triggers, `server` and `permission` may be unreliable (data may already be gone when the player leaves), so a warning is emitted during load.

### Rate limits

- `once: true`: once per player (equivalent to `max_times: 1`; cannot be combined with `max_times`)
- `max_times: N`: at most N times per player (1 to 1,000,000)
- `cooldown: 10s`: minimum time between two runs for the same player (up to `3650d`)
- `while-running: skip`: what happens when it starts again before it is over (`together`, `skip`, `restart` or `queue`); the same as for a command, [above](#when-it-starts-again-before-it-is-over-while-running-m43b)

Counters are tracked by **(player, trigger name)** and are shared across all `on` values of that trigger; **renaming a trigger resets its counter**. A run is counted when the trigger starts, even if the player disconnects during a `delay`.

### Chain: `then`, `run_trigger`, `on: chain`

A trigger can call another trigger for the same player:

```yaml
triggers:
  welcome:
    on: first_join
    actions:
      - type: run_trigger       # runs immediately at this step; does not wait for the target to finish
        trigger: sound-fx
    then: [show-rules]          # runs after all actions (including delays) finish
  show-rules:
    on: chain                   # required to be called; can be combined, e.g. [join, chain]
    actions: [...]
```

- The target trigger must still satisfy its own conditions and limits, evaluated against the original event; `from` / `to` only apply to real events. Variables such as `%trigger%`, `%first_join%`, etc. belong to the original event.
- **If the target does not exist, is disabled, was discarded because of an error, or does not include `chain` in `on`**: the entire chain stops and a warning is written to the console (also warned about during load).
- **If the target is rejected** because of a condition or cooldown: retry it `chain.retries` times, waiting `chain.retry-delay` between attempts; when retries are exhausted, the chain stops. The console says so once after each load, because it may happen with every player; `/velocityconduit history` has every time. If the target has already exhausted `once` / `max_times`, stop immediately without retrying. Therefore, place `once` / `max_times` on the root trigger or on the first trigger of a loop, not on a target in the middle of a chain.
- **Loops are allowed** (a trigger may call itself or create a cycle). When a trigger in the loop is fully rejected, the loop returns to the first trigger; when that first trigger refuses to run again (for example, because `max_times` is exhausted), the loop ends silently. A loop with nothing to stop it runs until `chain.max-runs`, or for good with `chain.max-runs: 0`; add a `delay` inside the loop if you want a slower pace.
- Size limits, fixed in the plugin (not configurable), far above what a definition needs: 1,000 conditions and groups per `conditions` / `proxy_conditions` tree, 1,000 values per list-valued condition, 1,000 characters per condition value, 8 levels of condition nesting, 10,000 actions per action list, 1,000 steps per `to-run`, 3 MB per file. A definition over a limit is a load error that names the limit.
- Limits in `config.yaml`, under `chain`: `max-depth` (1-1000, default 100; an entire loop counts as one level, and deeper chains are **load-time errors**), `max-runs` (0-100000, default 100; `0` = no limit, see below), `retries` (0-100, default 3), `retry-delay` (100ms-1h, default 1s). A `config.yaml` written by a version before 1.11.1 keeps the values it has (8 and 32).
- **Without a limit on the runs** (`chain.max-runs: 0`, M43b): a chain goes on until a trigger in it refuses, its player leaves, or the trigger is switched off. A chain that waits in every turn, even for one tick, keeps its own pace. One that does not wait makes 100 runs at once and then 20 a second, and the console says so once. A chain in which each run starts more than one other grows without end, so it is stopped when 10,000 of its lists and calls wait at the same moment.

#### Started by another plugin: `external: true` (M32b)

A chain target with `external: true` may also be started by another plugin on the proxy, through VelocityConduit's
API (`triggers(plugin).run(trigger, player)`), for an online player. Default `false`, so no trigger is callable unless
it says so; written on a trigger that does not listen to `chain` it is ignored with a warning.

```yaml
daily-reward:
  on: chain
  external: true
  cooldown: 20h
  actions:
    - type: message
      message: "<gold>Daily reward claimed!"
```

Its conditions, `once`, `max_times` and cooldown apply as for an event, and it starts a chain of its own. The run
history records the run on `chain` and names the plugin ("started by the plugin quests-plus"); a plugin that asks for a
trigger without `external: true` is recorded as skipped. A plugin may also clear a player's counters of such a trigger,
as `/velocityconduit state reset` does, but of no other trigger. One plugin may start at most 5,000 triggers a second.

### Action failure/error handlers: `on_failure` and `on_error`

A trigger can define an optional action list for a normal action failure and a separate list for an exceptional action error:

```yaml
triggers:
  notify-failure:
    on: join
    actions:
      - type: console_command
        command: "some-command"
    on_failure:
      - type: message
        message: "Command failed: %failed_command% (%failure_reason%)"
    on_error:
      - type: message
        message: "Action error: %failed_action% — %error%"
```

- `on_failure` handles an action explicitly classified as **FAILURE**.
- `on_error` handles an action that throws or completes exceptionally (**ERROR**).
- The main action sequence is not stopped by either outcome.
- Handlers inherit the original execution context and chain and do not count as an additional `once` / `max_times` trigger run.
- Handler placeholders: `%failed_action%`, `%failed_command%`, `%failure_reason%`, and `%error%`.
- A handler does not recursively invoke the parent trigger's handler if the handler itself fails.
- For `player_command` sent through Velocity, a `false` completion can mean forwarding and is therefore treated as success. Backend execution success/failure remains unobservable.

See [the detailed M7 design notes](ERROR_HANDLING_PROXY_CONDITIONS.md) for the outcome semantics.

### Commands in actions: `console_command`, `player_command`

Available in triggers and in a command's `sequence` (before, a command needed `type: console_command` with `to-run` steps). The text uses placeholders and the command's parameters just like a `message`. A typed command run from the console has no player: its `player_command` actions are skipped.

```yaml
actions:
  - type: console_command          # runs from the proxy console
    command: "send %player_name% lobby"
  - type: player_command           # player runs it; runs-on: velocity (default) | backend
    command: "server lobby"
    runs-on: velocity              # backend = sends it as a chat line to the player's server, requiring '/' at the beginning
```

A value from a player may not add arguments to a console line (M27c). In a `console_command`, or a `to-run` step with `executes-on: console`, a value that holds a space is refused, and the action fails with the reason (so `on_failure` can react; a step is skipped and the console says so), when it comes from the player: a `string` or `greedy_string` parameter, a command trigger's `%command_args%` or `%failed_command%`, what the client sends (`%proxy_client_brand%`, `%proxy_virtual_host%`, `%proxy_mods%`, `%player_locale%`) or a player variable (`%var:<name>%`). The one exception is free text the owner asked for: a `greedy_string` parameter, or `%command_args%`, that ends the line (`say %message%`). Loading and Weditor warn about a template that would refuse. In every line, a value is put in as it is: a `%placeholder%` the player types is not expanded, and control characters are dropped.

Write proxy commands **without** a leading `/` (it is stripped and a warning is issued if present). These actions run with full permissions, like `console` commands: only people trusted to edit these files should have access. `player_command` is skipped if the player has left; `console_command` still runs.

### `on: interval`

```yaml
triggers:
  reminder:
    on: interval
    every: 10m                     # 1s to 7d; runs for EVERY online player
    start: after                   # after (default) | join
    conditions:
      - server: lobby
    actions:
      - type: actionbar
        message: "<aqua>Type /rules"
```

- Each player has a separate timer, starting when they join the proxy: the first run occurs after one `every` (`start: join` runs immediately on join). Timers are in memory, so they **restart when the proxy restarts**.
- It checks about once per second, so it may be delayed by up to one second; a late tick runs once and is not backfilled.
- Two of these checks never run at the same time (M40f): when one takes longer than a second, the next waits for it, so nobody gets a message twice. A trigger that hangs for 10 seconds, usually in another plugin's placeholder, is named in the log and left to itself. The others go on without it, and it runs again once it has come back or its file was reloaded. The same goes for `conditions_met` and `schedule`.
- It runs only for players who are online and on a server. Conditions, `once` / `max_times` / `cooldown` are checked on every run; rejected runs are silently skipped. An `interval` trigger starts its own chain.
- Reloads that change `every` or remove a trigger take effect within one second; newly added triggers start counting from the reload.
- This trigger runs **once per player**, so a `broadcast` inside it sends N times to N players. For one server-wide message, use `scope: proxy` below; for a personalized message per player, use `message` or `actionbar`.
- With login plugins that hold players in a waiting server (limbo), the trigger also runs for players who have not logged in yet; add a `server` condition to restrict it.

### `on: conditions_met`, the blank event

Nothing happens to start this trigger: its own `conditions` decide when it runs. (From 1.9.1.)

```yaml
triggers:
  arena-rules:
    on: conditions_met             # always alone, never in a list with another event
    conditions:                    # required, at least one
      - server: arena
      - not:
          - permission: network.rules.read
    cooldown: 10m                  # optional, like once and max_times
    actions:
      - type: actionbar
        message: "<aqua>Type /rules to read the arena rules"
```

- It runs **once each time all the conditions become true** for a player, and again only after at least one of them was false in between. Conditions that are already true when the player joins count as having become true.
- The conditions are looked at about once a second, for players who are online and on a server. A change that comes and goes within a second can be missed.
- `once`, `max_times` and `cooldown` apply to each run. A run they refuse is not made up for later: the conditions have to become false and true again.
- What was true is remembered in memory, per player and trigger. A `reload` keeps it, so it does not run anything again; a trigger that was added, renamed or switched on by the reload is looked at for the first time, and runs for each online player whose conditions are true. Leaving the network or restarting the proxy forgets it.
- `first_join: true` holds during the whole first visit. `auth_method` has no value here and never matches. `chance` is drawn again on every look, so it comes true sooner or later; loading warns about it.
- Without `conditions`, or together with another event, the trigger is an error and is not loaded. `%trigger%` is `conditions_met`; `then` and `run_trigger` work as usual.
- With login plugins that hold players in a waiting server (limbo), players who have not logged in yet are looked at too; add a `server` condition to leave them out.
- `on: interval` with conditions is the other choice: it runs again and again for as long as they are true.

### Proxy-wide triggers: `scope: proxy` and `on: schedule`

These two modes run **once for the whole proxy**, not for a particular player: use them for announcements, restart warnings, and periodic console commands.

```yaml
triggers:
  announcement:
    on: interval
    scope: proxy                   # default is player
    every: 30m                     # 1s to 7d
    actions:
      - type: broadcast
        message: "<aqua>%proxy_total_players% players online. Type /rules"
  restart-warning:
    on: schedule
    at: ["03:55"]                  # HH:mm (24-hour), one time or a list
    days: [mon, thu]               # optional; empty means every day
    timezone: Asia/Ho_Chi_Minh     # optional; defaults to the timezone of the proxy host
    actions:
      - type: broadcast
        message: "<red>Restart in 5 minutes"
      - delay: 5m
      - type: broadcast
        message: "<red>Restarting now."
```

- `days`: `mon`..`sun`, full names (`monday`), `weekdays`, `weekend`, case-insensitive, and can be combined. `dates` (M43e): `12-25` every year, `2026-12-25` once, `15` or `last` every month, or a span with both ends, `12-24 - 12-26`; one or a list. With both, a day has to match both. Dates that are all over are a warning. `timezone` uses an IANA time zone name. An invalid name or invalid `at` format (`24:00`, `9:5`, `21:30:00`) is a **load-time error**.
- **`proxy_conditions`** is optional on proxy-wide `schedule` and `interval` triggers and evaluates proxy-wide facts without a player context. `online_players` is an exact value or `min` / `max`; `time`, `date`, `chance`, `server_online`, `server_up`, `compare`, `global`, `online`, `online_with` and `hostname` work here too; nested `all`, `any`, `xor`, and `not` groups are supported up to 8 levels. A failed proxy condition skips that occurrence; interval timers still advance and schedule occurrences are not backfilled.
- There is no player here. An action that is for a player needs a [`to`](#for-whom-only-if-and-wait-to-if-wait-m43d) that names somebody (`everyone`, `server:lobby`, `permission:…`); without it, it is an error, and so are `run_trigger` and `then`. `%player_*%` and `%server_*%` placeholders are also errors, while `%proxy_total_players%`, `%proxy_server_count%`, `%proxy_server_online:<server>%` and `%trigger%` are allowed. The following are also errors: `conditions`, `once`, `max_times`, `cooldown`, `then`, and multiple `on` values. Proxy-wide triggers therefore do not use player-based limits.
- `start` only applies to player-scoped `interval`; `every` only applies to `interval`; `at`, `days`, and `timezone` only apply to `schedule`. Putting them in the wrong place only produces a warning.
- **`schedule`** runs when the clock **enters** a minute matching `at` (and `days` in the selected `timezone`); it checks every second, so it may be delayed by about one second, and a delayed tick that still occurs within the matching minute runs once. When the proxy was too busy to check during that minute, the trigger runs once as soon as it can, up to five minutes late (M40f). A trigger loaded during the matching minute **does not** run for that minute; a minute completely missed while the proxy was offline is not backfilled. During a daylight-saving transition that skips a local time, the trigger does not run that day; when the clock moves backward and repeats an hour, the trigger runs **only once**.
- **`interval` with `scope: proxy`** counts from when the trigger is loaded (the first run is after one `every` from the first tick that sees it); a late tick runs once and is not backfilled; changing `every` or removing the trigger resets the timer. The timer is in memory and therefore restarts when the proxy restarts.
- When no one is online, `broadcast` has no recipients (no error), while `console_command` and `delay` continue to run normally.
- Each run is its own chain, but `run_trigger`/`then` are not available, so a proxy-wide trigger cannot call another trigger.

### Coming in, the server list, the chat and servers: events of M43e

| `on` | When | Settings and values |
|---|---|---|
| `login` | The proxy knows who it is, before the player is let in. A `kick` turns them away with its message | no server yet |
| `first_server` | The proxy looks for the first server. The first `connect` chooses it; the other actions run once the player is there | |
| `transferred` | The player came through a transfer from another address (1.20.5+), right after `join`; needs Velocity 3.4.0 or newer | |
| `cookie` | The game's answer to the question for a cookie, asked as the player joins (1.20.5+) | `cookie: "name:path"`, `%cookie_value%` (empty when there is none) |
| `chat` | A player wrote in the chat. Listens only | `words` (one or a list), `%chat_message%` |
| `command_done` | A player's command was carried out | `commands`, `%command%`, `%command_args%`, `%command_result%`: `done`, `wrong`, `failed`, `server` |
| `plugin_message` | A plugin on a backend server sent something | `channel`, `%plugin_data%`, `%plugin_data_1%` to `%plugin_data_5%` |
| `server_started`, `server_down` | A server answers again; it did not answer twice in a row. Once for the whole proxy | `%server%` |
| `server_list` | A game asks for the entry in the server list. Once for the whole proxy | `motd`, `%hostname%` |
| `afk`, `back` | M43f: a player has done nothing for the time in `after` (default `5m`, at least `1s`), or does something again after it. Being moved by a server does not count as doing something | `after`, `%afk_for%` |

```yaml
triggers:
  members-only:
    on: login
    conditions:
      - not:
          - permission: network.member
    actions:
      - type: kick
        message: "<red>The network opens on Friday at 8 pm."
  our-line:
    on: server_list
    actions:
      - type: motd
        text: "<gold><bold>My Network</bold>\n<white>%proxy_total_players% are playing right now"
        max: "+1"
```

- **`login`**: the player's game cannot show or do anything yet, so actions that need it (`message`, `title`, `connect`, …) are left out, with a warning when loading. After a `delay` they run.
- **`first_server`**: servers that do not answer are passed over; when none is left, or there is no `connect`, Velocity uses its own `try` list.
- **`chat`**: `words` are found in any case and only as whole words; a phrase is several in a row, and `*` stands for any letters. A message that another plugin has stopped is not seen.
- **`plugin_message`**: only what a backend server sends counts, never what a player's game sends.
- **`server_started` / `server_down`**: with such a trigger the servers are asked every 10 seconds, or as often as `integrations.server-status` says. What is found at the first question after a start is no news.
- **`server_list`**: the first trigger whose `proxy_conditions` hold and that reaches a `motd`, also inside `choose` and `random`, answers. `motd` has `text` (two lines), `players` (a number, `+5` or `hidden`), `max` (a number or `+1`), `hover` and `version`; what is left out stays as the proxy has it. The answer is made at most once a second and shared by all who ask; when `%hostname%` or `hostname` is used, once for each address. No other action runs here, and `motd` works nowhere else. Another plugin that writes the list, such as MiniMOTD, is heard first: a trigger that answers has the last word, and where none does, that plugin's entry stays. While Maintenance is on, its entry is the one that is seen.
- **`conditions_met` with `scope: proxy`** and `proxy_conditions` runs once for the whole proxy each time they become true.

### Conditions of M43e

```yaml
conditions:
  - compare: "%player_ping% > 200"     # = != > < >= <= contains; texts, numbers, any placeholder
  - online_for: "> 10m"                # this visit
  - playtime: "> 10h"                  # all visits together, counted from 1.15.0 on
  - ping: "< 150"                      # milliseconds
  - hostname: "*.example.com"          # the address that was typed; one or a list
  - online_mode: true                  # signed in with a bought account
  - date: "12-24 - 12-26"              # the same as `dates` of a schedule
  - global: "event = open"             # a variable of the network; a name alone: it is set
  - online: [Alex, Steve]              # one of them is on the network
  - online_with: network.staff         # somebody with this permission is
  - afk: "> 10m"                       # has done nothing for so long; true means 5m (M43f)
  - world: nether                      # as the server calls it; one or several (M43f)
  - game_mode: [creative, spectator]   # one or several (M43f)
  - health: "< 6"                      # two for each heart, 20 is full (M43f)
```

`compare`, `hostname`, `date`, `global`, `online` and `online_with` also work in `proxy_conditions`. Hidden players do not count for `online` and `online_with`. `%online_for%` and `%playtime%` show the two times.

### Integrations (`integrations`, M16b)

```yaml
integrations:
  veloauth: auto          # auto | off. off: never bind VeloAuth; veloauth_auth_success triggers load with a warning and never run
  luckperms: auto         # auto | off (M33b). LuckPerms' placeholders, conditions and group events
  bedrock: auto           # auto | off (M33c). Bedrock players, from Floodgate or Geyser
  miniplaceholders: auto  # auto | off (M33d). MiniPlaceholders' tags in messages, and these placeholders in theirs
  maintenance: auto       # auto | off (M33e). kennytv's Maintenance: events, conditions and placeholders
  limboauth: auto         # auto | off (M33f). limboauth_auth_success
  authmevelocity: auto    # auto | off (M33f). authmevelocity_auth_success
  libertybans: auto       # auto | off (M33g). libertybans_punished, libertybans_pardoned
  librelogin: auto        # auto | off (M38c). librelogin_auth_success
  nuvotifier: auto        # auto | off (M38c). nuvotifier_vote
  ajqueue: auto           # auto | off (M38c). ajQueue's placeholders, condition and event
  vanish: auto            # auto | off (M38c). Hidden players, from SayanVanish
  tab: auto               # auto | off (M38c). These placeholders in TAB's texts
  call-timeout: 1s        # 100ms-10s, a bounded call into another plugin that takes longer is abandoned and counted as an error
  failure-threshold: 20   # errors within one minute that switch an integration off until `integrations check` (0-1000; 0 = never)
```

Missing keys keep these defaults. A wrong value is a warning and the default is used. `veloauth` and the other plugins' keys (`luckperms` …) are read at start-up (changing it needs a restart, because the events and conditions an integration provides are fixed at start-up); `call-timeout` and `failure-threshold` apply on reload. The proxy integration is always on. A trigger or command that uses an event, a condition (`auth_method`) or a placeholder of an integration that is not active still loads and stays editable, with one warning per item naming the state (`integration.unavailable`, `integration.incompatible`, `integration.failed`). Design: [M16b](M16B_CONFIG_COMMANDS_ISOLATION_DESIGN.md).

A plugin that adds events, placeholders or conditions through VelocityConduit's API (M32c) is an integration too, of
kind *a plugin that uses VelocityConduit's API*, under its namespace (its plugin id with `-` turned into `_`):
`integrations.quests_plus: off` switches it off like `veloauth` (read at start-up). Its calls are bounded differently:
they run on the caller's thread, and one slower than 50 ms counts as an error towards `failure-threshold`. Design:
[M32c](M32C_CONTRIBUTE_DESIGN.md).

Such a plugin may also add **actions** (M32d), written `- type: <namespace>_<name>` with the fields it declares. Every
one of them is **privileged**, like `console_command`: saving a draft that adds or keeps one needs
`velocityconduit.editor.privileged` and, from Weditor, the console confirmation. A preview or dry run shows it as not
simulated. While the plugin is off or switched off the action is a failure (`on_failure` runs, with "… is not active"
as `%failure_reason%`); an exception in the plugin is an error (`on_error`). Design: [M32d](M32D_ACTIONS_DESIGN.md).

### Player variables: `set_var`, `var`, `%var:<name>%` (M17F)

```yaml
actions:
  - type: set_var
    name: visits          # 1-32 of a-z, 0-9 and _
    op: add               # set (default) | add | remove
    value: 1              # text for set, a number for add (default 1); placeholders allowed
conditions:
  - var: "visits >= 3"    # a name alone means "is set"; = != > >= < <= compare
```

- Kept with the player ([Where players are kept](#where-players-are-kept-m40f)), across restarts; removed with them when pruned or forgotten.
- Up to 200 variables per player and 1,000 characters per value. A change that breaks a limit, or `add` on a text, is a *failure* outcome (`on_failure`).
- `%var:<name>%` is empty while the variable is unset. Available in commands and player triggers; not in proxy-wide triggers.

### `on: command`: react to, or stop, a player's command (M17F)

```yaml
triggers:
  no-spawn-in-arena:
    on: command
    commands: [spawn, "warp *"]   # a name matches with any arguments; a pattern with a space matches the whole line
    cancel: true                  # stop the command when the trigger runs
    conditions:
      - server: arena
    actions:
      - type: message
        message: "<red>/%command% is disabled here."
```

- Conditions and limits decide before the command runs. Without `commands` the trigger reacts to every command (a warning says so when `cancel: true`).
- A command whose arguments the client signs (`/msg`, `/me` …, 1.19.1+) cannot be stopped: Velocity would disconnect the player. It runs, the trigger still runs, and the console says so once per trigger. `/velocityconduit` and `/vc` are never stopped.
- Velocity 3.3.0 does not say whether a command is signed, so on 3.3.0 no command is stopped: each runs, its trigger still runs, and the console says so once per trigger. Stopping commands needs Velocity 3.4.0 or newer.
- `%command%` is the command's name; its arguments are never passed to actions.

### LuckPerms (`luckperms`, M33b)

With [LuckPerms](https://luckperms.net) on the proxy (`integrations.luckperms: auto`, the default), VelocityConduit
reads what LuckPerms keeps for online players. It never loads an offline player and never changes anything in
LuckPerms (use `console_command` with `lpv …` for that).

| Kind | Name | Meaning |
|---|---|---|
| placeholder | `%luckperms_group%` | the player's primary group |
| placeholder | `%luckperms_prefix%`, `%luckperms_suffix%` | the prefix and suffix, as plain text (their `&`, `§`, hex and MiniMessage formatting removed, because a placeholder is always inserted as literal text) |
| placeholder | `%luckperms_meta:<key>%` | a meta value |
| condition | `luckperms_group: vip` or `[vip, mvp]` | the player is in the group (or any of the list), directly or through inheritance |
| condition | `luckperms_permission: network.fly` | LuckPerms gives the player the permission, with its contexts (`permission` asks the proxy instead) |
| event | `luckperms_group_added`, `luckperms_group_removed` | LuckPerms added or removed a group for a player who is online (`parent add`, `remove`, `set`, `clear`, promotions); `%luckperms_changed_group%` is the group, one run per group |

Everything is declared whether LuckPerms is installed or not: without it, or with `integrations.luckperms: off`, the
placeholders are empty, the conditions are not met and the events never run, with one warning per definition when
it loads. It needs LuckPerms' API 5.x (LuckPerms 5.4 or newer); another major version shows as incompatible. Checked
on a real proxy with LuckPerms-Velocity 5.5.71 (`tools/check/real-proxy-acceptance.cjs luckperms`).

### Bedrock players (`bedrock`, M33c)

With [Floodgate](https://geysermc.org/wiki/floodgate/) or [Geyser](https://geysermc.org) on the proxy
(`integrations.bedrock: auto`, the default), VelocityConduit can tell Bedrock players apart. Floodgate is used when both
are there; the start-up line and `integrations info bedrock` say which one answers.

| Kind | Name | Meaning |
|---|---|---|
| condition | `bedrock: true` or `false` | the player joined from Bedrock Edition (through Geyser), or not |
| condition | `bedrock_linked: true` or `false` | the Bedrock account is linked to a Java account |
| placeholder | `%bedrock_device%` | the device, as Floodgate or Geyser names it (Android, iOS, Windows 10 …) |
| placeholder | `%bedrock_input%` | `keyboard_mouse`, `touch`, `controller` or `vr` |
| placeholder | `%bedrock_username%` | the Bedrock (Xbox) name, without the prefix Floodgate adds |

The placeholders are empty for a Java player. There is no event: a Bedrock player joins like anyone else, and
`bedrock: true` picks them out. While neither plugin is active (or with `integrations.bedrock: off`), neither
`bedrock: true` nor `bedrock: false` is met. Floodgate and Geyser publish their API only as snapshots, so they are read
by reflection: if they rename what is read, the integration shows as incompatible instead of guessing. Checked on a real
proxy with Floodgate 2.2.5 and with Geyser 2.12.1 (`real-proxy-acceptance.cjs bedrock`); a Bedrock client is still to be
tried by a person.

### MiniPlaceholders (`miniplaceholders`, M33d)

With [MiniPlaceholders](https://github.com/MiniPlaceholders/MiniPlaceholders) 3 on the proxy
(`integrations.miniplaceholders: auto`, the default), placeholders work both ways:

- **Theirs in these texts.** A `message`, `title`, `actionbar`, boss bar, tab list or kick text that goes to one player
  may use any MiniPlaceholders tag, for example `<luckperms_prefix>` from its LuckPerms expansion, which keeps the
  prefix's colours. It is resolved for that player. A text whose only tags are MiniPlaceholders' counts as MiniMessage;
  a legacy (`&`) text keeps such a tag as written. A `broadcast` (no single receiver) and every console command line
  leave them as written. `%placeholders%` are still filled afterwards as plain text, so a value never becomes a tag.
- **These in theirs.** Every `%placeholder%` of VelocityConduit is offered to other plugins' MiniMessage texts as the
  expansion `velocityconduit`: `<velocityconduit_player_name>`, `<velocityconduit_var:coins>`,
  `<velocityconduit_proxy_server_status:survival>`. Player placeholders need the text's receiver; proxy ones work
  anywhere. Values are plain text there too.

It adds no event, condition or placeholder of its own. Built against MiniPlaceholders' API 3.1 (MiniPlaceholders 2.x
shows as incompatible). Checked on a real proxy with MiniPlaceholders 3.2.0 (`real-proxy-acceptance.cjs
miniplaceholders`).

### Maintenance (`maintenance`, M33e)

With kennytv's [Maintenance](https://hangar.papermc.io/kennytv/Maintenance) on the proxy
(`integrations.maintenance: auto`, the default):

| Kind | Name | Meaning |
|---|---|---|
| event (proxy) | `maintenance_changed` | maintenance mode turned on or off for the network; `%maintenance_state%` is `on` or `off` |
| event (proxy) | `maintenance_server_changed` | maintenance turned on or off for one backend server; `%maintenance_server%`, `%maintenance_state%` |
| condition | `maintenance: true` or `false` | the network is in maintenance, for players and in `proxy_conditions` |
| condition | `maintenance_server: survival` or a list | a server (or any of a list) is in maintenance, for players and in `proxy_conditions` |
| placeholder | `%maintenance_enabled%` | `true` or `false` |
| placeholder | `%maintenance_servers%` | the servers in maintenance, sorted, separated by commas |

The events run once for the proxy, like `proxy_start`. When Maintenance cannot be asked (not installed, off, or failing),
neither `maintenance: true` nor `maintenance: false` is met and `%maintenance_enabled%` is empty. It only reads: start
maintenance with Maintenance's own command (`maintenance on`). Built against Maintenance's API 5.0; checked on a real
proxy with Maintenance 5.1.1 on Velocity 4.3.1 (`real-proxy-acceptance.cjs maintenance`). Maintenance 5.1 itself does
not load on Velocity 3.5.1.

### LibertyBans (`libertybans`, M33g)

With [LibertyBans](https://github.com/A248/LibertyBans) on the proxy (`integrations.libertybans: auto`, the default):

| Event (proxy) | When | Values |
|---|---|---|
| `libertybans_punished` | a ban, mute, warn or kick is issued | `%punish_type%`, `%punish_reason%`, `%punish_operator%` (a name, or `console`), `%punish_duration%` (`7d`, `2h 30m` or `permanent`), `%punished_name%` |
| `libertybans_pardoned` | a ban, mute or warn is lifted | the same; `%punish_operator%` is who lifted it |

The punished player may be offline, so these run once for the proxy (use `broadcast`, `console_command` …). The reason
is typed by staff: it is plain text, and a console line refuses it if it holds a space. It only reads: punishing stays
LibertyBans' own command. LibertyBans' API is reached through its Omnibus event bus by reflection (its API jar is not
on a repository this build can reach); checked on a real proxy with LibertyBans 1.1.4 (`real-proxy-acceptance.cjs
libertybans`). LiteBans is not supported yet (see the M33 scope).

### NuVotifier (`nuvotifier`, M38c)

| Event (proxy) | When | Values |
|---|---|---|
| `nuvotifier_vote` | a voting site told [NuVotifier](https://github.com/NuVotifier/NuVotifier) about a vote | `%vote_player%` (the name typed on the site), `%vote_site%` |

The voter may be offline, so it runs once for the proxy. Both values are outside text: they are never expanded, and a
console line refuses one that holds a space. Checked with NuVotifier 2.7.3.

### ajQueue (`ajqueue`, M38c)

| Kind | Name | Meaning |
|---|---|---|
| placeholder | `%ajqueue_position%` | the player's place in the queue [ajQueue](https://modrinth.com/plugin/ajqueue) shows them, 1 being next; empty in no queue |
| placeholder | `%ajqueue_server%` | the server or group they wait for; empty in no queue |
| condition | `ajqueue_queued: true` or `false` | the player waits in a queue, or in none. Neither is met without ajQueue |
| event | `ajqueue_sent` | ajQueue moved the player to the server they waited for; they are there by then |

Checked with ajQueue 2.9.1.

### Hidden players (`vanish`, M38c)

From [SayanVanish](https://modrinth.com/plugin/sayanvanish) on the proxy.

| Kind | Name | Meaning |
|---|---|---|
| condition | `vanished: true` or `false` | the player is hidden, or is not |
| event | `vanish_started` | a player who is online became hidden |
| event | `vanish_ended` | a hidden player who is online is visible again |

- **Without a vanish plugin** (or with `integrations.vanish: off`) nobody can be hidden: `vanished: false` is met, with no
  warning. When the plugin is there but cannot be read, neither value is met. So write `vanished: false`, never
  `not: [vanished: true]`: that one is met when nobody knows, and gives hidden staff away.
- Joining while hidden runs neither event; nor does changing servers.
- A `/vanish` on a backend server reaches the proxy through the database both share (SayanVanish's `database.yml`).

Checked with SayanVanish 1.7.2, hidden by its proxy command.

### TAB (`tab`, M38c)

Every placeholder of this plugin, in [TAB](https://modrinth.com/plugin/tab-was-taken)'s texts as
`%velocityconduit_<name>%` or `%velocityconduit_<name>:<argument>%`, refreshed every second. An unknown name is empty. A
value is plain text: colour codes, tags and `%placeholders%` inside it are removed. TAB reads the same names through
MiniPlaceholders when that is installed. Checked with TAB 6.3.0; a TAB whose API has no placeholder patterns is shown as
incompatible.

Notes on all of M38c, and why PAPIProxyBridge is not supported: [M38c plugin notes](M38C_PLUGIN_NOTES.md).

### Backend status: `integrations.server-status` (M17F)

`server-status: 30s` (5s-10m; default `off`) makes the proxy ping every backend server on that interval. `%proxy_server_status:<server>%` (online / offline / unknown), `%proxy_server_players:<server>%`, `%proxy_server_max:<server>%` and the `server_up` condition (one name or a list; in `conditions` and in `proxy_conditions`) read the last answer and never wait. While the ping is off, servers are unknown and `server_up` is false. A reload applies a change.

### Send, show and kick: `connect`, `tablist`, `clear_title`, `kick` (M17F)

```yaml
actions:
  - type: connect
    server: lobby                 # or a list, see "Several servers" below; placeholders allowed; failure when unknown, down or refused
  - type: tablist
    header: "<gold>My Network"    # either side may be left out: it keeps what the player sees
    footer: "<gray>You are on %server_name%"
  - type: tablist
    clear: true                   # removes both (not together with header/footer)
  - type: clear_title             # reset: true also forgets the fade times
  - type: kick
    message: "<red>Maintenance"   # optional; privileged
```

- All four need a player: commands and player triggers, not proxy-wide triggers.
- `connect` does not show Velocity's own "connecting…" messages; its failure reason (`%failure_reason%` in `on_failure`) says what went wrong.
- `kick` is **privileged**: saving a draft that adds one needs the privileged editor permission and the one-time console confirmation.

### Time, chance, client version, run count: conditions (M17F)

```yaml
conditions:
  - time: "18:00-23:00 sat,sun Europe/Berlin"  # range, optional days and zone; past midnight allowed
  - chance: 25%                                # 25 or "25%"
  - client_version: ">= 1.20.5"                # > >= < <= =, or a range "1.19 - 1.20.4"
  - run_count: "daily-reward < 7"              # a trigger name, optionally compared
```

- `time` excludes its end (`08:00-22:00` is false at 22:00); without a zone the proxy machine's zone is used. `time` and `chance` also work in `proxy_conditions`.
- `client_version` compares the protocol the client speaks, using Velocity's own version list; a version that Velocity does not know is a load error, and a bare version (`1.20.5`) is refused because it could mean "exactly" or "at least".
- `run_count` counts only the runs of triggers with `max_times` or `cooldown` (the ones the state file keeps).

### Clock, random and locale placeholders (M17F)

| Placeholder | Value |
|---|---|
| `%time%`, `%date%` | the proxy's time (`21:05`) and date (`2026-11-10`) |
| `%datetime:<style>%` | `time`, `seconds` (`21:05:09`), `12h` (`9:05 PM`), `date`, `dmy` (`10/11/2026`), `mdy` (`11/10/2026`), `full` (`2026-11-10 21:05`); another style is empty |
| `%random:<min>-<max>%` | a whole number, both ends included (`%random:1-6%`); a backwards or wider-than-10⁹ range is empty |
| `%player_locale%` | the client's language, `vi_vn` (needs a player) |

### `on: kicked` (M17F)

Runs when a backend server kicks a player or refuses their connection. `%kicked_from%` is that server and `%kick_reason%` its message as plain text on one line (at most 1,000 characters). The trigger only observes: Velocity still decides whether the player is sent to another server or disconnected, so a message action reaches them only if they stay connected.

### `on: server_stopped`: when a server stops (M40e)

```yaml
triggers:
  back-to-lobby:
    on: server_stopped
    conditions:
      - server: [survival, skyblock]     # optional; it sees the server that stopped
    actions:
      - type: connect
        server: [lobby-1, lobby-2]
        pick: fewest
      - type: message
        message: "<yellow>%stopped_server% has stopped. You are back in the lobby."
```

Runs for each player whose server stops or crashes while they are on it. `%stopped_server%` names it.

- **Where they go:** the trigger's first `connect` action decides, before Velocity disconnects the player or uses its own `try` list. Servers that do not answer are passed over, and when one refuses the player the next is tried. When none takes them, Velocity decides as it does without the plugin.
- **When the actions run:** once the player is on the new server, so a message or title is seen there. The move itself is not done twice. If they cannot stay online, the run history says so.
- **Without a `connect` action** Velocity decides, and the actions run wherever the player ends up.
- **A kick is not a stop.** After a disconnection by the server, the plugin asks it whether it still answers. If it does, this was a kick or a ban and the event does not run. A server that says "Server closed" is believed at once. One question serves everybody who falls at the same moment.
- **Leave `enable-status` on** in the backend's `server.properties` (the default). With `enable-status=false` a server never answers, so a kick from it would look like a stop, and a lobby set this way would be passed over.
- Nothing is asked and nobody waits while no `server_stopped` trigger is switched on.

### `type: server`: server shortcuts (M17F)

```yaml
lobby:
  type: server
  command: /lobby
  aliases: [hub]
  server: lobby
  message: "<green>Welcome back to the lobby"   # optional, shown after arrival
```

A player already on that server is told so; if the move fails, the player is told why, in their language.

### Several servers: a list and `pick` (M40e)

`server` in `type: server` and in the `connect` action takes one name or a list of up to 1,000. `pick` says which one is tried first:

```yaml
lobby:
  type: server
  command: /lobby
  server: [lobby-1, lobby-2, lobby-3]
  pick: fewest        # first (default), fewest or random
```

| `pick` | Tried first |
|---|---|
| `first` | the first in the list, then the others in order |
| `fewest` | the server with the fewest players, counting those on their way to it |
| `random` | any of them |

When a server does not take the player (down, full, refused), the next one is tried. Only when none does is it a failure, with the names in the message. A player who is on one of the servers already stays there. A name the proxy does not know is passed over while another is known.

### Command arguments: `arguments: true` (M17F.2)

On an `on: command` trigger, `arguments: true` passes everything after the command's name as `%command_args%` (plain text, at most 1,000 characters). Without it the actions see only `%command%`.

### Resource packs: `resource_pack` action and `on: resource_pack` (M17F.2)

```yaml
actions:
  - type: resource_pack
    url: "https://example.com/packs/network.zip"   # http or https
    hash: 2fd4e1c67a2d28fced849ee1bb76e7391b93eb12  # SHA-1, 40 hex characters (recommended)
    required: false                                  # true: declining disconnects the player (privileged)
    prompt: "<gold>Our pack adds the custom items"
triggers:
  pack-declined:
    on: resource_pack
    pack_status: [declined, failed]   # loaded | declined | failed | discarded; empty: all
    actions:
      - type: message
        message: "<yellow>Without the pack some items look wrong (%pack_status%)."
```

The same URL is always offered under the same id, so offering it again replaces it. `on: resource_pack` also runs for packs a backend server offers.

### `transfer` (M17F.2)

`- type: transfer` with `host` (placeholders allowed) and `port` (default 25565) moves the player to a server outside this proxy. It needs a 1.20.5+ client (an older one is a failure, nothing is sent) and a target server that accepts transfers. **Privileged.**

### `on: server_registered` / `on: server_unregistered` (M17F.2)

Run once for the whole proxy, like `schedule`, when a backend server is added or removed while the proxy runs; `%server%` is its name and `proxy_conditions` apply. On a Velocity without these events the console says so once and the triggers never run.

### `locale`, `client_brand`, `server_online` conditions (M17F.2)

```yaml
conditions:
  - locale: [vi, en_us]            # a language alone matches all its countries
  - client_brand: [fabric, forge]  # the client's brand starts with one of them
  - server_online: "lobby >= 5"    # or just "lobby": somebody is there (also in proxy_conditions)
```

### `%run_count:<trigger>%`, `%proxy_uptime%` (M17F.2)

`%run_count:daily-reward%` is how often the player ran that trigger (only triggers with `max_times` or `cooldown` are counted). `%proxy_uptime%` is how long the proxy has run: `40s`, `12m`, `3h 12m`, `2d 4h`.

### `type: alias` (M17F.2)

```yaml
h:
  type: alias
  command: /h [home:word?]
  runs: "home %home%"
```

Runs the named command as the player, with their permissions: on the proxy when the proxy knows it, otherwise on the player's backend server as if they had typed it. An alias that runs itself is refused.

### `run_random`, `last_seen`, `on: locale_change` (M17F.3)

```yaml
triggers:
  daily-gift:
    on: join
    cooldown: 1d
    conditions:
      - last_seen: "> 7d"          # since the previous visit; > >= < <=; a first visit matches none
    actions:
      - type: run_random
        triggers: [gift-coins, gift-key, gift-title]   # two or more triggers with on: chain
        weights: [6, 3, 1]                             # optional, one per trigger
  language-hint:
    on: locale_change              # only a new language, not other setting changes
    actions:
      - type: message
        message: "<gray>%previous_locale% -> %player_locale%"
```

### More proxy placeholders (M17h)

| Placeholder | Value |
|---|---|
| `%proxy_max_players%` | the player limit shown in the server list (`show-max-players`) |
| `%proxy_servers%` | the registered backend servers, comma separated |
| `%proxy_version%` | the proxy software and version, e.g. `Velocity 3.4.0` |
| `%proxy_default_server%` | the first server of the try list |
| `%proxy_online_mode%` | `true` for a Mojang/Microsoft account, `false` for an offline-mode player |
| `%proxy_view_distance%`, `%proxy_main_hand%`, `%proxy_chat_mode%` | the player's client settings |
| `%proxy_mods%` | the mod ids a Forge client reported; empty otherwise |

The Wiki's Placeholders page lists these with every value a trigger run fills (trigger, event and failure values) and explains command parameters.

### Login events: one per source

Every source of a login has an event of its own, so a trigger names the source it trusts and a plugin added later gets an event of its own instead of sharing one. Each runs once per visit, when the player **has logged in**, and sets `%auth_method%` (and the `auth_method` condition) for its triggers.

| Event | Source | `%auth_method%` |
|---|---|---|
| `veloauth_auth_success` | **VeloAuth**, on its own; needs VeloAuth. VeloAuth as published has no login event, so it is followed through its auth server: the first time in a visit that the player is on a server other than VeloAuth's auth server, they have logged in (VeloAuth lets nobody else past it; `external` and `embedded` auth servers alike). A VeloAuth build with its own `PlayerAuthenticatedEvent` is read from that event instead. `/velocityconduit integrations info veloauth` says which | as published: `premium` (an online-mode account), `offline` (a password, a registration or a session: VeloAuth does not say which) or `bedrock` (a Floodgate player VeloAuth let skip the auth server); with the event: `login`, `register`, `totp`, `premium` or `session` |
| `online_mode_auth_success` | **The proxy's online mode**: with `integrations.online-mode-auth: true`, an online-mode player counts as logged in when they join | `premium` |
| `limboauth_auth_success` | **LimboAuth** (M33f), on its own; needs LimboAuth. After a login or registration in LimboAuth's virtual server, or, when LimboAuth lets the player through without a password (a remembered login, a premium or Floodgate player), as they reach a server | `login`, `register`, `session` or `premium` |
| `authmevelocity_auth_success` | **AuthMeVelocity** (M33f), on its own; needs AuthMeVelocity. When AuthMe, on a backend, logged the player in or registered them | `login` or `register` |
| `librelogin_auth_success` | **LibreLogin** (M38c), on its own; needs LibreLogin. When LibreLogin lets the player in | `login`, `register`, `session` or `premium` |
| `external_auth_success` | **Any other login plugin** through the console command `/velocityconduit auth <player> [method] [server]`: put it in the plugin's "commands after login" setting. With a server, the triggers wait until the player is there. Only the console may run it | what the command named (letters, digits, `_`, `-`; `external` by default) |

List several in `on` to react to more than one source (`on: [veloauth_auth_success, external_auth_success]`); a visit then runs the trigger once per source that reports. `join` / `first_join` still mean "just connected" (before login). Without a source, a login trigger is valid and simply never runs.

**Upgrade from 1.2.0-beta.8 or earlier:** the single `auth_success` event no longer exists. A trigger that still has `on: auth_success` fails to load with a message that names the three events above; replace it with the source you use (`veloauth_auth_success` for what `auth_success` did with VeloAuth). Nothing else changed: the `auth_method` condition and `%auth_method%` are the same.

### `on: server_connect`: before a server move, and stopping it (M17i)

```yaml
vip-only:
  on: server_connect
  to: vip                 # from / to filter like server_switch
  cancel: true            # stop the move; the player stays where they are
  conditions:
    - not:
        - permission: network.vip
  actions:
    - type: message
      message: "<red>%target_server% is for VIP players."
```

Runs before a player moves to another server, while their conditions still see the server they are on (`%previous_server%`); `%target_server%` is where they were going. The first server of a visit is never stopped and starts nothing (use `join`).

### `brand_received`, `proxy_start`, `proxy_reload`, `proxy_shutdown` (M17i)

- `on: brand_received` runs when the client reports its brand, usually just after the join; `client_brand` and `%proxy_client_brand%` are known then (they may still be empty at `join`).
- `on: proxy_start` (once, when the proxy has started and the plugin is ready), `on: proxy_reload` (`velocity reload`) and `on: proxy_shutdown` (just before the proxy stops, while players are still online; delays after it may not finish; needs Velocity 3.4.0 or newer) run once for the whole proxy, like `schedule`.

## Administration Commands

Permission: `velocityconduit.admin`. In the proxy console these commands work with and without the slash (M40a).

- `/velocityconduit reload`: reload configuration, commands, and triggers
- `/velocityconduit triggers`: list active triggers
- `/velocityconduit history [trigger <name> | player <name | UUID> | clear]` (M20): the newest 15 decisions the trigger runtime made, newest first: a trigger **ran**, was **skipped** (and why: the condition that did not hold, as written, such as `server: [lobby]`; the cooldown; `once` / `max_times` used up; a `server_switch` move that `from` / `to` did not ask for; `proxy_conditions`; a chain call that was refused or will be retried), **failed** (the action, by its `type:`, and its reason) or had its chain **stopped** (a missing target, a chain limit). Identical decisions are merged into one line with a count (`×12`); hover a line's time for the first and last occurrence. With `trigger <name>` and nothing recorded, it says whether that trigger is loaded and which events it waits for. The history holds at most 20,000 lines for all triggers together; when it is full, the trigger with the most lines gives up its oldest, so one that runs for every player cannot push out a quiet one (M40f). It lives in memory only (it survives `reload`, not a proxy restart), and `clear` empties it. A `command` trigger whose pattern did not match the typed command is not recorded.
- `/velocityconduit check` (M38d): look through the commands and triggers that are switched on for what cannot work as written: a server name the proxy does not know (with the nearest one it does), an event or condition of a plugin that is missing, off or incompatible, a chain whose next trigger is off or that nothing calls. Files that could not be read are named too (M40a). The triggers whose runs failed come first, with the reason of the last failure, until they are changed or have run well for a day (M40a). Suggestions are listed after the problems: two `first_join` triggers that both greet a new player, and every other warning loading gave. A player who may open the editor can click a finding to open the definition. The same list is at the top of Weditor's **Overview** page. It is read-only and never runs by itself, because servers can be registered later
- `/velocityconduit load` (M43b): what kept the plugin busy in the last hour: how long it was at work, how much of one processor core that is, and the ten commands and triggers that were the most work, each with its runs, its longest go and how many of its runs wait at a pause. The look at all players once a second (for `conditions_met`, `interval` and `schedule`) has a line of its own. It also names what was slowed down because it calls itself without a pause, and says when work stands in line behind something slow. The same is at the end of Weditor's **Overview** page. The numbers are in memory only
- `/velocityconduit pair` (M43d): for each server, whether `server_command` can run there and what is missing if not. `pair <server> <key>` keeps the key the server gave (proxy console only), `pair <server> forget` drops it.
- `/velocityconduit state reset <player | UUID> [trigger | /command]`: reset `once` / `cooldown` / `max_times` counters for one trigger, `once` / `max_times` of one command with its ways to type it, or all
- `/velocityconduit state forget <player | UUID>`: treat the player as never seen (`first_join` runs again). Best used after they have disconnected, because an online player is recorded again when they leave
- `/velocityconduit integrations [info <id> | check]`: list the integrations (the proxy itself and other plugins such as VeloAuth) with their state and reason; `info` adds version, error count and the triggers that depend on it; `check` re-detects, re-arms an integration the error limit switched off, and says whether a restart is needed. See *Integrations* below.
- `/velocityconduit debug`: say whether debug is on, what it watches and for how many more minutes.
- `/velocityconduit debug on [player <name> | trigger <name> | command <name>]`: show what VelocityConduit decides, live: each trigger decision as it is made (ran, or skipped / failed / stopped and why: the same reasons as `/velocityconduit history`), each command run (who, with which arguments) and each action of a command that fails, plus the chat editor's confirmation steps. Without a target it watches everything; with one, only that player, trigger or command. The lines go to the console, in the server's language, and to the admin who turned it on, in their own. At most 50 lines a second are shown, and one more says how many were left out. It switches itself off after 30 minutes, and is off after a proxy restart; confirmation tokens are never shown.
- `/velocityconduit debug off`: turn it off now.
- `/velocityconduit weditor start` (or `/velocityconduit weditor`): start the listener and print a one-time pairing link (requires `editor.web.enabled: true` and edit permission, `velocityconduit.editor.edit`; the console always qualifies). Browsing alone does not open the port.
- `/velocityconduit weditor code`: with `editor.web.short-code: true`, print a short single-use sign-in code and the address to enter it at (same permission as `start`).
- `/velocityconduit weditor mode relay|local`: open Weditor that way this time; `weditor mode` alone says which way plain `weditor` uses (`editor.web.mode`, default `relay`). `weditor start` opens it the default way too. `/velocityconduit weditor relay` (from 1.4.0) is the same as `mode relay`.
- `/velocityconduit weditor mode relay`: open Weditor through the relay, with no listener on the proxy, and print a one-time link to the relay's page (same permission as `start`; experimental, see *Weditor without a port* below).
- `/velocityconduit weditor stop`: stop the listener and revoke its sessions, pairing tokens, and apply codes immediately.
- `/velocityconduit weditor status`: show the listener state, address, session count, and time remaining before idle shutdown.
- `/velocityconduit weditor check`: print a read-only checklist of the connection settings (enabled, effective URL, bind class, port, listener state, time left), hints for known bad combinations and a one-request self-check of the running listener. It needs the permission to open the listener and never prints a token. Players also get a **Check** button on `status`.
- `/velocityconduit weditor import <code> confirm`: the console or chat step that applies an **import plan** containing privileged console or backend actions (see *Import and export* below). Like `weditor apply`, the code is one-time and the person running it needs `velocityconduit.editor.privileged`.
- `/velocityconduit weditor apply <code> confirm`: the console or chat step that saves a draft whose definition has a privileged console or
  backend action. Weditor shows this command with its one-time code instead of saving; without `confirm` the command only says why it has to be
  confirmed. Every other draft, whichever file it is in, is saved from the browser.
- `/velocityconduit weditor delete <code> confirm`: the step that deletes a default or hand-written YAML file which someone asked to delete in
  Weditor. Only the proxy console may run it.
- `/velocityconduit weditor restore <code> confirm`: the console or chat step that restores the saved version someone chose in Weditor's **Backups** tab.

### In-game (chat) editor

`/velocityconduit editor` edits Commands and Triggers from chat or the proxy console. It needs `velocityconduit.admin` for the root command plus an editor permission:

| Permission | Allows |
|---|---|
| `velocityconduit.editor` | Open the editor and browse (read-only). |
| `velocityconduit.editor.edit` | Create and change definitions, and Apply them. |
| `velocityconduit.editor.privileged` | Apply a draft that adds or changes a privileged action: `console_command`, `server_command`, `plugin_message`, `add_server`, `remove_server`, backend `player_command`, `kick`, `transfer`, `connect` or `player_command` for others than the player, a required `resource_pack`, or (M32d) any action another plugin added. |

**Players** get buttons; the **console** gets the same screens as plain text with the typed command printed beside each control. `/velocityconduit editor help` lists every typed command, so everything a button does can also be typed (for scripts and the console).

- **Menu**: `/velocityconduit editor` opens `[Commands] [Triggers] [Backups] [Drafts] [Help]`.
- **Lists**: one row per definition: the name (click to view it), its type, `[Edit]` and an `[ON]`/`[OFF]` switch. Enable and Disable apply immediately, with a backup and a reload. Rename, Copy and Delete are on the detail screen (click the name).
- **Forms**: a Command or Trigger is a list of `key: value` lines. Hover a line for its help, click it to fill the chat box with the command that sets it. Only the settings that apply to the chosen type or event are shown. Conditions are a numbered list with `[Remove]`, `[Add]` and `[Clear]`.
- **Action lists, steps and subcommands**: a short row per entry with `[Edit]` and `[↑]`/`[↓]`; an `Add:` row has a button per action type. One entry opens its own screen with its fields and Copy / Delete buttons. Screens drawn for players count from 1; the typed commands and the console count actions from 0.
- **Actions inside actions** (M43d): the screen of a `choose`, `random`, `repeat`, `for_each` or `wait_for` lists the lists in it, each with `[Actions]`, and for branches `[if]` or `[weight]`, `[↑]`, `[↓]` and `[✕]`. Typed, the way to such a list stands after the kind and counts from 1: `/velocityconduit editor actions trigger.actions.2.branches.1.actions greet`. `/velocityconduit editor action branch trigger.actions greet 1 add` changes the branches; also `copy N`, `delete N`, `up N`, `down N`, `weight N 5` and `if N server: lobby, permission: network.vip`.
- **Flow**: `/velocityconduit editor flow <command|trigger> <name>` (or a `[Flow]` button) draws the stages of a definition (`WHEN → IF → DO` for a trigger, `TYPES → DO` for a command), the triggers that start it (`FROM`) and the ones it starts (`NEXT`, from `then` and `run_trigger`). A link that would not carry a run says why. It reads the saved YAML, opens no draft and runs nothing.
- **Review and apply**: every change goes into one **draft** per admin (discarded after 10 idle minutes or on disconnect). After an edit the screen shows what changes, `No problems found.` or the warnings, and `[Apply] [Discard]`; `[Keep editing]` returns to the definition so several changes can be made before one Apply. `[Diff]`, `[Flow]` and, for triggers, `[Dry run]` show the draft without executing anything. A destructive change, or one with a privileged action, asks twice (`[Review]` then `[Apply]`). `/velocityconduit editor review` re-checks a draft that was left open.
- **Safety**: nothing is written until Apply. Apply validates the exact bytes, copies the file into `.editor-backups/`, reloads and rolls back if the reload is rejected. Every Apply, Discard and Review button carries a one-time token bound to the admin, the draft and its revision, and permissions are re-checked on every click.
- **Backups**: `/velocityconduit editor backups` browses the saved versions of each file and restores one through the same checks.

### Web editor (`editor.web`)

`editor.web.enabled: true` (as in the `config.yaml` the plugin ships; without the key it is off) permits the web editor but opens nothing by
itself: it starts only when an authorized actor runs `/velocityconduit weditor`. With `mode: relay` (the default) no port is opened at all, see
*Weditor without a port* below; the rest of this section is about the listener of `mode: local`, which binds to loopback (`127.0.0.1`).
The listener automatically closes after `editor.web.idle-timeout` (default `30m`) without authenticated browser activity, or earlier
when `/velocityconduit weditor stop` is run, `editor.web.enabled: false` is loaded, the active bind/port changes, or the proxy shuts down.
The former `/velocityconduit web` root remains as a backwards-compatible alias (including `off` as an alias for `stop`).
`editor.web.bind` is `auto` by default: `127.0.0.1` on a normal machine, and `0.0.0.0` when the proxy runs inside a container (Docker, Podman, Kubernetes; detected from `/.dockerenv`, `/run/.containerenv`, `KUBERNETES_SERVICE_HOST` and `/proc/1/cgroup`, overridable with `-Dvelocityconduit.container=true|false`), because a published container port cannot reach a loopback-only listener. In that case no `public-base-url` is required, the printed URL is `http://localhost:<port>`, and Host/Origin checks still accept only loopback names and the configured public URL. Publish the port to the host's loopback (`-p 127.0.0.1:38123:38123`) so it is not exposed on the network. `weditor check` says when this applies.

A **port forward to another local port** works: `ssh -L 8080:127.0.0.1:38123` or `docker -p 127.0.0.1:8080:38123`. A loopback `Host`
(`localhost`, `127.x.x.x`, `[::1]`) with any explicit port is served, and a signed-in call is accepted only from that same origin
(`http://localhost:8080`), so another page on the same machine (another port) is still refused. A loopback name without a port, or any
other name, is refused as before.

For a **trusted LAN or VPN** (Tailscale, ZeroTier, WireGuard) without HTTPS, bind to `0.0.0.0` (or the machine's LAN address) and set
`editor.web.allow-lan-http: true`; no `public-base-url` is needed. Browsers may then open `http://<private address>:<port>`: only this
machine's private IPv4 addresses are accepted (`192.168.x`, `10.x`, `172.16-31.x`, `100.64-127.x`, link-local), never a public one.
`editor.web.lan-hosts` (default `[]`) adds names for that path, such as `mypc.local` or a MagicDNS name (a name only: no scheme, no port;
a bad entry is a warning). The printed link uses the first `lan-hosts` name, otherwise the machine's preferred private address (a home
network before a container bridge, before a VPN), and `weditor check` lists the other addresses. Inside a container (`bind: auto`) this
path is not used, because the container's own addresses are not where a browser goes. A wildcard bind listens on every interface, so
restrict inbound port `38123` with the host firewall.

On a **hosting panel** (Pterodactyl, Pelican and the like) there is an IP and a port but no HTTPS and no SSH: set `editor.web.port` to a port
the panel allocates, `public-base-url` to `http://<server IP>:<that port>`, and `editor.web.allow-insecure-http: true` (default `false`;
without it an `http://` public URL on a non-loopback bind is refused). Host and Origin must then match that address.

Plain http to another machine means the one-time link, the session cookie and every edit travel **unencrypted**: the cookie stays
`HttpOnly` and `SameSite=Strict` but cannot be `Secure` (a browser would drop it). Whenever the printed address is plain http and not
loopback, the console warns at start, `weditor start` / `weditor code` add a note under the link, `weditor check` shows a warning, and
Weditor shows **Not encrypted** in its top bar. Prefer an HTTPS `public-base-url` where you can. Optional `editor.web.trusted-proxies` lists reverse-proxy TCP peer IPs whose
`X-Forwarded-For` header may be used as the rate-limit key; by default the header is ignored and the direct client address is used, so a
client cannot raise its own rate-limit budget by spoofing it.
A browser session begins only when an authorized actor opens the one-time link printed by `/velocityconduit weditor`; the link is single-use and expires, and the browser
session is short-lived. The UI lists Commands and Triggers by file. The page of a definition has the tabs **What it does** (its settings and
actions), **Try it** (a dry run), **Recent runs** (triggers) and **Links**. Edits go into a detached draft, one for Commands and one for
Triggers per person. **Save** checks the draft, backs the file up, writes it, reloads, and puts the file back if the reload fails; a definition
with a privileged console or backend action is saved with the one-time `/velocityconduit weditor apply <code> confirm` instead. A permitted editor
adds a Command or Trigger with **+** on a file: the definition starts in the draft and switched off, and a new trigger must name a starting event.
The preview has a switch: **Rendered** (an approximate, display-only view of recognized formatting) or **Raw** (the exact configured text). Where applicable, Weditor also shows the server-detected **Legacy**, **Raw**, or **MiniMessage** format. A preview never runs an action. The **Wiki** tab holds short, offline guides packaged with the plugin, and the language selector in the top bar switches the Weditor language (see [M13a/M13b](M13AB_I18N_WIKI.md)). English and Vietnamese are bundled; to add a language, place `lang/<code>.yml` (a translated copy of the bundled `en.yml`, with `meta.name`) in the plugin data folder and run `/velocityconduit reload`. A file named like a bundled language overrides only the keys it contains, untranslated messages fall back to English, and problems in these files are reload warnings. Translated Wiki pages go to `lang/wiki/<code>/<page>.md`. The same language files translate the plugin's own chat and console replies (`/velocityconduit`, the chat editor, `weditor`, `reload`, `state`, `debug`): `language.default` in `config.yaml` (default `en`) is the console's language and the fallback, and with `language.follow-client: true` (the default) each player sees their Minecraft client language when it is available. Your own command and trigger messages are never translated. The service refuses a non-loopback bind unless `editor.web.public-base-url` is set
and HTTPS, `allow-lan-http` is on (with no public URL), or `allow-insecure-http` is on (with an `http://` one); that URL must be a root URL with no path (e.g. `https://mc.example.com`), because the UI loads root-absolute
assets and `/api` from the site root — a URL with a path is refused with a warning and the default loopback URL is used.
It validates the HTTP `Host` header against the addresses it actually serves. State-changing API calls
require a same-origin request and a CSRF token, request bodies are size-limited, and the pairing and apply-code
endpoints are rate-limited. See [M10b](M10B_WEB_SESSIONS.md), [M10d](M10D_APPLY.md), and
[M10e](M10E_HARDENING.md) for the session/apply model and the exact security boundary. The integrated build
passed a real Velocity proxy smoke test on 2026-11-07 with no issues observed, per the project owner; detailed
M10-specific proxy scenarios and current real-browser acceptance are not documented. The default local HTTP port is
`38123`; on existing installations, edit `editor.web.port` manually because plugin upgrades preserve the current
`config.yaml`.

### How Weditor looks (`editor.look`, M42)

| Key | Values | Default |
|---|---|---|
| `editor.look.colors.normal` | `auto`, one colour `"#2fb5ea"`, or two that run into each other `"#2fb5ea #3ddc84"` | `auto` |
| `editor.look.colors.warning` | the same, for the last two minutes of a session | `auto` |
| `editor.look.colors.critical` | the same, for the last 30 seconds | `auto` |
| `editor.look.grow-time` | how long the page takes to grow after signing in, `0s` to `10s`; `0s` shows it at once | `2.5s` |
| `editor.look.animations` | `false`: nothing in Weditor moves, as with the system's setting for less motion | `true` |
| `editor.look.sliding` | `false`: the line, its rings and the search are at once where they belong | `true` |
| `editor.look.game-pictures` | `true`: the items in the menu creator look exactly as in the game; see below | `true` |

A colour needs quotes, because `#` begins a comment in YAML. Where it would be hard to see on the light or the dark theme, a darker or lighter tone of it is used there. A value that cannot be read is reported and its default is used; nothing else is affected. These can be edited in the **Configs** tab, which shows them on the page at once; after `/velocityconduit reload` an open page has them when it is loaded again.

With `game-pictures: true` the proxy fetches the game's own file from Mojang once, when somebody first signs in to Weditor and not before (about 40 MB, from `piston-meta.mojang.com` and `piston-data.mojang.com`, in the version the plugin knows last), checks its SHA-1, paints a picture of every item from it into `.internal/game-pictures/` (about 1 MB) and deletes the game again. Only people who are signed in to Weditor get the pictures. Leaving it at `true` means that you accept [Minecraft's terms](https://www.minecraft.net/eula); the plugin itself contains none of the game's pictures. While they are missing, and for an item that is not among them, Weditor shows its own drawings. A plugin version with newer items fetches once more, again at the first sign-in. `false` deletes the pictures.

`state.prune-after` in `config.yaml` (default `off`) removes players absent longer than the threshold (minimum `1d`, e.g. `365d`). Trade-off: a removed player who returns is treated as new.

`state.keep-runs` in `config.yaml` (default `30d`, allowed `1d` to `30d`) says how far back **Overview** and **Recent runs** in Weditor can look. Only counts are kept for that time, no names and no texts: about 3 KB for each trigger, whether it ran once or a million times. What each run said stays in memory and is gone when the proxy stops. With `off` nothing is written down, and the counts begin anew with every start of the proxy.

### Where players are kept (M40f)

- **`.internal/state.db`** is a SQLite database with one row per player. Only the players who are needed are in memory, so neither the start nor the memory grows with the number of players who have ever joined. Changes are saved about two seconds after they happen. If the proxy is killed, those two seconds are what can be lost.
- **`.internal/state.json`** is a copy that versions up to 1.10 read. It is written once a day, when the proxy stops, and a minute after a player was forgotten or pruned. Changing it changes nothing; use `/velocityconduit state`.
- **The first start** after an upgrade moves the players from `state.json` into the database. For 100,000 players that takes about two seconds.
- **Going back** to 1.10 or older: stop the proxy normally, then replace the jar; the older version goes on from the copy. After a crash the copy can be a day old, so start and stop the newer version once first. When the newer version returns, it takes over what the older one changed. A `once` trigger that ran in either of them does not run again.
- **What VelocityConduit notes for itself** is in the same database: which files Weditor made, which language files it installed, that a folder was emptied on purpose, and the open drafts while the [draft journal](#draft-journal-editordraftsjournal-default-false) is on. Up to 1.10 each of these was a hidden file (`.internal/.editor-owned-sources`, `.editor-no-default-seed` in `commands/` and `triggers/`, `lang/.bundled-hashes`, `.editor-drafts/`). They are taken over and deleted at the start, also when an older version has written them again. An older version does not know these notes: it asks for the console before it deletes or renames a file Weditor made, puts its examples back into a folder you emptied, and offers its own language files as `<code>.yml.new`. Backups stay ordinary files, so you can open them even when VelocityConduit does not run.
- **A damaged database** is moved aside as `state.db.corrupt-<time>`, never deleted, and the copy is used. The console says so, and from when the copy is.
- **Where the database cannot be used** the players stay in `state.json`, as before, and the console says why. That happens when another process has the file open, when the host lets no native library run, and on a system the jar has no library for (it has Linux and Windows on x86-64, Linux on ARM64, and macOS). `-Dvelocityconduit.state=json` before `-jar` asks for it.
- **While neither file can be read** (locked, no access, a failing disk), nobody counts as new, and triggers with `once`, `cooldown` or `max_times` do not run for the players concerned. The history gives the reason.
- **Backups:** copy the whole `.internal/` folder, best while the proxy is stopped. Never let two proxies share one data folder.
- **Java 24 and newer on Velocity 3.x** print a warning at the start: *A restricted method in java.lang.System has been called*. That is the database's library being loaded, and it is harmless. `--enable-native-access=ALL-UNNAMED` before `-jar` hides it. Velocity 4 has this built in.

Every editor save first copies the target file into a `.editor-backups/` folder next to it, so a rejected reload can be rolled back. The **Enabled** switch is the exception: when the file differs from its newest backup only in `enabled:` lines, no new backup is taken (that one already holds the state before the switches), and a rejected reload restores the previous bytes from memory. `editor.backups.max-per-file` in `config.yaml` sets how many backups are kept per target file (default `20`, allowed `1`–`100`; pinned ones count); above that, the oldest backups of that file without a pin are deleted, and other files are never touched. An invalid value is ignored with a startup warning and the default is used; zero is not allowed because the backup just taken may be needed for an immediate rollback.

### Connecting, session lifetime and recovery (M15c, M15d)

Two opt-in settings, both described under *Short sign-in code* and *Draft journal* below; the existing ones decide the rest of the behaviour: `editor.web.idle-timeout` (default `30m`, the listener), the browser session lifetime (30 idle minutes, 8 hours at most) and the pairing-link lifetime are unchanged. Weditor always shows a countdown next to the language picker (amber in the last two minutes, red in the last half minute; the **+** beside it calls `POST /api/session/extend` (authenticated, CSRF, rate limited), which adds 15 minutes to the browser session and to the listener's idle shutdown, never leaving more than one hour ahead and never past the 8-hour cap, and ordinary renewal never cuts the added time back; at the 8-hour cap there is no **+** and a banner offers **Sign in again**); after it ended, the page takes a pasted link or token and returns to the saved workspace. A failed `weditor start` names its cause (feature off, refused config, port in use, no permission to listen, address not on this machine) and `weditor check` explains the settings (`bind`, `port`, `public-base-url`, `allow-lan-http`, `trusted-proxies`). There is no automatic port change. In the browser, where you were and unsaved field text are kept in the tab's `sessionStorage` only (at most 5 scopes, 40 fields, 16 KiB per value, 128 KiB in all, 4 hours; never the draft, a token or a cookie), offered back with Restore / Discard, and cleared on sign-out, Apply or Discard. An unsaved Draft lives in memory and survives a listener stop and start, but is lost after 10 idle minutes, on a player's disconnect and on a proxy restart (unless `editor.drafts.journal` is on, see below); the page's activity heartbeat (visible tab, input in the last minute) renews the person's own draft through `POST /api/draft/touch`, an abandoned tab does not, and `GET /api/session` reports `timing.draftRemainingMs`. After a reload during "waiting for the console" the page reads the same one-time code back through `GET /api/draft/pending-apply` (same browser session only, never a new code). Tabs of one browser warn each other through a `BroadcastChannel` that carries only a random tab id. See [M15c](M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md), [M15c.4/6/7](M15C_DRAFT_TABS_APPLY_DESIGN.md), [M15d](M15D_RECONNECT_AND_EXPIRY_DESIGN.md), [M15d connection](M15D_CONNECTION_DESIGN.md).

#### Short sign-in code (`editor.web.short-code`, default `false`)

With it on, `/velocityconduit weditor code` (same permission as `start`) prints a code like `K7M2-QX9R` and the address to open, for "console on the server, browser on another device". 8 symbols from a 30-symbol alphabet (no `0 O 1 I L U`), about 39 bits, drawn with `SecureRandom`. It works once, lives at most 2 minutes (or `pairing-ttl` if shorter), one outstanding code per actor and at most 3 at a time. The 5th wrong guess while codes are outstanding revokes every outstanding code (logged, never naming a code), so one minted code faces at most 5 guesses out of 6.6 × 10¹¹; each client is also limited to 5 short-code attempts a minute. The sign-in box takes the code as `shortCode`; every failure gets the same generic 401 as a bad link. With the setting off, the command says which setting to change and a `shortCode` sent to the sign-in route is refused. A code is far weaker than a link, so leave it off unless you need it. Review: [M15D_SHORT_CODE_DESIGN.md](M15D_SHORT_CODE_DESIGN.md).

#### Weditor without a port (`editor.web.relay`, M26, experimental)

Experimental: the protocol and the settings may still change.

```yaml
editor:
  web:
    relay:
      enabled: true   # default
      url: ""         # empty: the project's relay; or https://your-relay.example
```

`editor.web.mode` (default `relay`; `local` for the listener) decides what `/velocityconduit weditor` does; an unknown value warns and keeps `relay`. When the relay cannot be reached, the command says why and names `weditor mode local`; it never opens a port on its own.

`/velocityconduit weditor` (in relay mode) connects **out** to the relay over a WebSocket and prints `https://<relay>/#r=<channel>.<key>&pair=<token>`. Nothing listens on the proxy. The relay serves a small loader page; the loader fetches Weditor's own page, scripts and translations from the plugin through the channel, so they always match the running version, and from then on carries every request of the page. Frames are sealed with AES-256-GCM under a 256-bit key that only the link's `#fragment` holds (a browser never sends the fragment), with the channel and the direction in the associated data; the plugin refuses an altered, replayed, reflected or foreign frame without answering. A request goes through the same handlers as on the listener: the pairing token, the session cookie (kept by the loader for that tab), CSRF, permissions and console confirmations all apply; only the Host and Origin checks, which guard a listening socket, do not, and rate limits are counted per relay client. `weditor stop` and the idle timeout close the channel and revoke its sessions like the listener's; the listener and a channel can be open together. `url` must be `https://host[:port]` with no path (plain `http` only for a relay on this machine); a bad value warns and leaves no relay. `weditor status` shows `listener=` and `relay=`, and `weditor check` says whether the relay can be used. The relay's source and deploy steps are in `relay/` of the repository. Review: [M26_RELAY_MODE_SCOPE.md](M26_RELAY_MODE_SCOPE.md).

#### Draft journal (`editor.drafts.journal`, default `false`)

With it on, open editor drafts are also kept in `.internal/state.db` (within about 5 seconds of a change and on an orderly shutdown) and brought back after a proxy restart as ordinary pending drafts, with a fresh 10-minute idle window. An entry holds the target, the fingerprint it was opened against, the file text as opened and the edited text, never a session, cookie or token. A restored draft is still reviewed, validated, permission-checked and, when privileged, confirmed from the console, and the save is refused if the file changed meanwhile. Entries are deleted when the draft ends (apply, discard, disconnect, idle expiry), after 24 hours, when malformed or hostile, and when the setting is turned off. Review: [M15C_DRAFT_JOURNAL_DESIGN.md](M15C_DRAFT_JOURNAL_DESIGN.md).

### Import and export (M15a, M15b)

Both move only Commands and Triggers YAML; no new setting and no new permission.

| | Export | Import |
|---|---|---|
| Permission | `velocityconduit.editor` (browse); the chat/console form writes a file and needs `velocityconduit.editor.edit` | `velocityconduit.editor.edit`; privileged content also needs `velocityconduit.editor.privileged` and is applied only with a console code |
| Weditor | **Export** in the menu of a definition (⋮, a trigger also with its chain) or of a file (⋯); **Export** over the list takes everything as a bundle (`.zip` with a `vc-export.yml` manifest and SHA-256 per file) | **Import** over the list: file, pasted YAML or `.zip` |
| Chat / console | `/velocityconduit editor export definition|file|chain|all …` writes into `plugins/velocityconduit/exports/` (newest 20 kept) | put the file in `plugins/velocityconduit/imports/`, then `editor import <file>`, `show [n]`, `resolve <n> skip|import|replace|rename [name]`, `review`, `confirm <token>`, `cancel` |
| Reads / writes | stored files only; never changes them | nothing is written before Review and Apply |

Import limits (constants): YAML 3 MB; zip 8 MB, 5,000 entries, 3 MB per entry, 8 to 32 MB expanded (more with more memory for the proxy: 16 MB with 512 MB); 5,000 definitions; nesting depth 64; no more than 256 KB without a space or a line break, which takes the YAML reader minutes. What is larger than 512 KB is sent to the plugin in parts. A hostile archive (a name that leaves its folder, an encrypted or damaged zip, a bomb, bad UTF-8, control characters) is refused whole. Every definition is classified (new, identical, conflict, invalid, reserved, bad name, blocked); conflicts default to skip. New definitions go to a new `_imported-<date>-<time>.yml` per kind (several when they are more than one 3 MB file can hold), a replacement patches the file that holds the definition. The combined result is validated, then written all-or-nothing through the backup/reload/rollback path. The write is not atomic if the proxy dies between two file writes; the backups remain. See [M15a](M15A_EXPORT_DESIGN.md) and [M15b](M15B_IMPORT_DESIGN.md).

### Presets (M38b)

A preset is one YAML file: a `preset:` header with questions, and ordinary definitions with `${question}` marks. The bundled ones are in the jar; your own are `plugins/velocityconduit/presets/<id>.yml` (at most 1,000). That folder is never loaded as definitions. No new setting and no new permission: presets need `velocityconduit.editor.edit`, and one that holds console or backend actions also needs `velocityconduit.editor.privileged` to be used.

| | Weditor | Chat / console |
|---|---|---|
| Use one | **Preset** over the list | `editor presets`, then `editor presets use <id> [input=value …]` (also `name=` and `enabled=no`; an answer with spaces in double quotes), `editor import review`, `confirm <token>` |
| Save one | **Save as preset** on a definition or a file | `editor presets save <id> from command\|trigger <name>` |
| Take one in | **Import** over the list: keep it, or use it now | put the file in `imports/`, then `editor presets keep <file>` |

Header: `format: 1` and `name` (60 characters) are required; `description` (200), `base` (the name offered for what it makes), `needs` (integration ids) and `inputs` are optional. An input has a `type` (`text`, `number`, `duration`, `time`, `server`, `servers` (several, with a comma between them; written as a list), `permission`, `choice`), `label` (80), `help` (200), `default` and, for `choice`, `options` (1 to 500). Limits (constants): 50 inputs, 500 definitions, 3 MB, 1,000 characters in an answer. A mark is refused in a key, in `type` and in the header, and `${name}` is the chosen name. Answers are put into the parsed values, never into the text of the file.

One definition gets the chosen name; several get `<name>-<their own name>`, and `then`, `run_trigger`, `run_random` and the failure lists follow. The result is one new file `<name>.yml` for each kind, written all or nothing through the import's plan, so validation, confirmation, reload and rollback are the same. A preset that is replaced or deleted is copied to `presets/.editor-backups/` first, with the same `editor.backups.max-per-file`. See the Wiki's [Preset files](wiki/en/import-export.md#preset-files) for an example, and [M38](M38_PRESETS_AND_DEFAULTS_SCOPE.md).

## Related design and implementation notes

- [M7: Action Failure Handling and Proxy Conditions](ERROR_HANDLING_PROXY_CONDITIONS.md)
- [M8: Admin-Friendly In-Game Configuration Editor](M8_ADMIN_CONFIG_EDITOR.md)
- [M10: Visual Configuration Studio](M10_WEB_EDITOR_SCOPE.md)
- [M10b: Web Sessions and Read-only Visual Browser](M10B_WEB_SESSIONS.md)
- [M10c: Block Editor and Shared-Core Writes](M10C_BLOCK_EDITOR.md)
- [M10d: Review, Apply, and Safe Persistence](M10D_APPLY.md)
- [M10e: Hardening, UX, and Release Readiness](M10E_HARDENING.md)
- [M12: Backup Browser and Safe Restore](M12_BACKUP_RESTORE_SCOPE.md)
- [M15: Quality of Life: Import/Export, State Recovery and Connection](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md)
- [M15c.5 draft journal](M15C_DRAFT_JOURNAL_DESIGN.md) and [M15d.6 short sign-in code](M15D_SHORT_CODE_DESIGN.md)
- [M13: Built-in Wiki, i18n, and Configs](M13_BUILTIN_WIKI_CONFIGS_SCOPE.md)
- [M13F: Editor Core Unification](M13F_EDITOR_CORE_UNIFICATION_SCOPE.md)
- [M14: Chat Editor Overhaul](M14_CHAT_EDITOR_OVERHAUL_SCOPE.md)
