# M43 — Commands and Triggers Overload: Scope

**Status:** Approved on 2026-12-29, with all recommendations of section 10; `webhook` comes later. M43a is done: the load is
measured, everything that was uncertain has been tried, and the look of the branches was chosen on 2026-12-30. M43b to M43d
went out with 1.14.0, M43e with 1.15.0, M43f and M43g with 1.16.0, all on 2027-01-01.
**Milestone:** M43.
**Audience:** Project owner, contributors.
**Primary outcome:** Whatever a proxy can do for a player, a command or a trigger can do, without code. It stays easy to
read, and it stays fast when very many of them run at the same time.

| Part | What it is |
|---|---|
| **M43a** | measure today's limits, try the uncertain ideas on a real Velocity, and a mockup to click through |
| **M43b** | the engine: ready for heavy load, and for lists of actions inside an action |
| **M43c** | commands: one model, several ways to type a command, real argument types |
| **M43d** | actions: for whom, only if, one after another; and new ones, such as a command on a chosen server |
| **M43e** | events and conditions: new ones, for players and for the proxy |
| **M43f** | below the API: menus, sidebars, dialogs, books, and who is away from the keyboard |
| **M43g** | presets, default examples, Wiki, pictures and the full run of checks |

Two rules hold for all of it:

- **Every file of 1.13 keeps working, word for word.** No name is removed or changes its meaning, and no file is rewritten.
- **Simple first.** What a new user sees does not grow. Everything new is one step away, under *More options* or in a search.

## 1. Where it stands

There are 7 command types, 18 actions beside `delay`, and events for joining, moving, leaving, logging in, typing a command
and the clock. What gets in the way:

- **Commands**
  - Seven types that overlap. `message_self`, `broadcast` and `console_command` are each a `sequence` with one action, and
    turning one into another means writing it again.
  - One name has one form. `/warp`, `/warp <place>` and `/warp <place> <player>` cannot do three different things.
  - An argument is a word, a text or a player who is online. There is no number, server, time or choice, so a wrong value is
    only noticed by the action.
  - A command has a permission and a cooldown, but none of the conditions a trigger has.
  - Subcommands go one level deep.
- **Actions**
  - Most of them reach only the player who started them. A title for a whole server needs an `animation`.
  - A list always runs from top to bottom. "If they are a VIP do this, otherwise that" needs two or three chained triggers.
  - `run_trigger` and `run_random` are not available in commands.
- **Triggers**
  - Nothing can be decided before a player is in: who may log in, on which server they begin, what the server list says.
  - The proxy itself has no `conditions_met`: "when the lobby passes 50 players" cannot be said.
- **Load**
  - Measured so far: 100 triggers on a join take 2.9 ms; looking at the triggers of 1,000 players takes 0.9 ms a second;
    300 real players with 100 triggers lose nothing ([what it costs](M39_COST.md)).
  - With 1,000 definitions one look at 1,000 players takes 96 ms, in one go (M43a, section 3).
  - Each `delay` is a task of its own in Velocity's scheduler. Waiting costs little, but when 1,000 of them end in the same
    moment, up to 415 threads run at once.
  - Not measured yet: a command that is spammed, and slow commands of other plugins, with real connections.

## 2. What is possible

Velocity's API is not the limit of a proxy, and the plugin is far from both: it listens to 15 of the API's 46 events. Every
packet between a game and a server passes through the proxy, and a plugin can read it there, stop it, or write one of its own.

| How deep | What it gives | Where |
|---|---|---|
| **The API** | login, the first server, the server list, chat, variables, branches | M43b to M43e |
| **The game's own packets** | menus, sidebars, dialogs, books; whether a player moves; what the server behind tells their game, such as their health | M43f |
| **The server behind, asked for it** | real items, teleports, blocks, money | a command run as the player and with their rights (`player_command` with `runs-on: backend`, there already), a line on its console (`server_command`), or another plugin there (`plugin_message`) |
| **Out of reach** | changing the world of a server behind without its help. What a proxy draws there is a picture in one player's game | |

**Tried on 2026-12-29 and 30** with a trial plugin on real proxies: Velocity 3.4.0 with a game of 1.21.4, 3.5.1 with 1.21.8 and
1.21.11, and 4.4.1 with 1.21.11 and 26.1. The player was a program that speaks the real protocol and writes down what it gets, and
so was the server behind, except for `server_command`. It has not been looked at in the real game yet.

| | Result |
|---|---|
| A book through the API (`openBook`) | nothing arrives, in all three. Their code does not carry out `showDialog` either |
| A book, a sidebar and a chest menu, written as packets | arrive whole, in all four runs |
| A click in that menu | read by the proxy; the server behind never hears of it |
| A dialog with a field to type in, and its answer (1.21.6 and later) | arrives; what was typed comes back to the proxy, not to the server |
| Walking, and standing still | told apart, although a game repeats its place every second |
| The health that the server behind sends | read on the way |
| `player_command` with `runs-on: backend`, with 1.13.1 itself | `/spawn` on a join, `/kit daily` and `/home base` reach the server behind as if the player had typed them |
| A line for the console of a chosen server, inside a ping (`server_command`, section 5) | runs on real Paper and Folia servers, also with nobody online: three real diamonds are in the player's inventory. The answer comes back in 35 to 190 ms, because the server runs the line in its next tick. 1,000 lines at once run once each, and nobody on the way can read a line or use it a second time |
| Refusing a login with a text of our own, choosing the first server, answering the server list | work |
| A cookie in the player's game, and links in the pause menu | the cookie comes back, the links arrive |
| Words offered in chat, `stop_sound`, a server added and removed while the proxy runs | work |
| Reading chat | works. A line without a signature can be stopped too; a signed one was not tried (decision 4) |
| Messages of a plugin on the server behind | arrive, and one that a player's game made up is told apart |
| What reading costs | 0.3 to 0.5 µs for each step: 6 to 10 ms of one core in a second for 1,000 players who all run |

**The price:** the packets have other numbers in almost every version of the game, 20 different tables in the 29 versions looked
at since 1.8. A new version of the game may need a new version of the plugin before it has menus.

**Nothing had to be left out:** all that sections 5 and 6 rest on works on Velocity 3.4.0, 3.5.1 and 4.4.1.

## 3. M43b: the engine under load

Built first, because everything after it adds work.

**Goals**, on the laptop of `M39_COST.md` with `-Xmx512M`, beside what 1.13.1 needs there. It was measured in M43a with 1,000
simulated players on ten servers, nothing else running:

| | 1.13.1 | Goal |
|---|---|---|
| One look a second at 1,000 definitions with `conditions_met` | 96 ms, in one go | under 30 ms in all, never more than 2 ms in one go |
| The same with `interval` | 24 ms, in one go | the same |
| One look at 100 definitions | 8.7 ms and 1.9 ms | under 4 ms |
| Memory of 1,000 definitions that watch 1,000 players | 45 MB and 73 MB | under 40 MB |
| A join, 10 of 1,000 definitions run | 0.34 ms | no slower |
| 1,000 joins at once, 1,000 definitions | 437 ms of work (68 ms with 100 definitions) | nobody waits for the plugin, no run is lost or doubled |
| A typed line, 1,000 watched commands | 0.34 ms | under 0.05 ms |
| 100,000 waiting `delay`s | 25 MB, 99 % less than 2 ms late, at most 31 ms | the same, without hundreds of threads when many end at once |
| A file from 1.13 | | no slower than with 1.13, within what can be measured |

What costs most today: for each pair of a trigger and a player, everything known of that player is put together anew.

**How**

1. **Only what can match is looked at.** Triggers are sorted when they are loaded: by event, and by server and command name
   where they name one. A trigger for `survival` costs nothing when somebody joins `lobby`.
2. **The same question is asked once.** What is known of a player is put together once per look, and many triggers that need the
   same permission or the same time get one answer. Cheap conditions come before dear ones; the result is the same.
3. **One clock for everything that waits,** in place of a scheduler task for each `delay`. Waiting itself is cheap already; it
   is for the moment when very many end together, where the last one begins 0.15 seconds late today.
4. **Work for many is spread.** It gets a share of each 50 ms, as animations have it since M41. What a player waits for comes
   first: their command, their join, a server that stopped. Reminders and announcements come after it.
5. **What is slow stands alone.** A slow command of another plugin, or a server that does not answer, holds up only the run
   that asked for it.
6. **Guards nobody feels.** A trigger in a loop without a pause is slowed down, and the console names the definition and the
   file. Every limit is measured first and stands far above what somebody writes by hand. A player who sends very many
   commands is stopped by Velocity already: the second of two within 50 ms goes past the plugin, to the server behind
   (`command-rate-limit` in `velocity.toml`).
7. **`while-running`** says what happens when a trigger or command starts again for the same player before it is over:
   `together` (as today), `skip`, `restart` or `queue`.
8. **It shows who costs what.** `/velocityconduit load` and a part of *Overview* list, for the last hour: which definitions ran
   most, which took longest, how much waits, and what was slowed down.
9. **Loops without end are allowed** (wished for by the owner while M43b was built). `chain.max-runs: 0` takes the limit off
   chains. A loop with a pause in every turn, even one tick, keeps its own pace; one without makes 100 turns at once and then
   20 a second. It ends when a trigger in it refuses, when the player leaves, or when the trigger is switched off. Only a chain
   in which each run starts more than one other is stopped, at 10,000 that wait at once.

An action may now hold a list of actions (section 5), eight levels deep like conditions.

## 4. M43c: commands

**One model.** A command says who may use it, what can be typed, and what happens. With `actions` no `type` is needed:

```yaml
commands:
  warp:
    command: /warp
    conditions:                       # the same as in a trigger
      - server: [lobby, survival]
    refused: "<red>Not from here."
    actions:                          # /warp alone
      - type: message
        message: "<gray>Places: <aqua>spawn, shop, arena"
    usages:
      - arguments: "[place:choice(spawn,shop,arena)]"
        actions:
          - type: connect
            server: "%place%"
      - arguments: "[place:choice(spawn,shop,arena)] [who:player]"
        permission: warp.others
        actions:
          - type: connect
            to: "%who%"
            server: "%place%"
```

What stands directly under the command is what happens when only its name is typed. The seven types stay as short forms. In
Weditor a button turns a short form into the full one, and shows the change first (it comes with M43d).

| New | What it does |
|---|---|
| `usages` | several ways to type one command, each with its own permission, conditions and actions. Two that cannot be told apart are a load error that names both |
| Argument types | `number` and `decimal` (with a range), `duration`, `server`, `choice(…)`, `yes_no`, `known_player` (also those who are offline). The game suggests the values and marks a wrong one while it is typed |
| Default values | `[page:number=1]` |
| Deeper subcommands | up to eight levels, with aliases on every level |
| `conditions`, `refused` | when it may be used, and what is said when not |
| `missing` | what is said when an argument is missing, by itself how the command is typed. Without this field the line goes on to the server behind, as today, and that one says it does not know the command |
| `once`, `max_times` | as in triggers |
| `on_failure`, `on_error` | as in triggers |
| `confirm: 15s` | asks first, with a button in chat; for `/restart` and the like |
| `warmup: 3s` | waits, and stops if the player leaves the server |

New short forms, for what servers ask for most:

| `type` | What it does |
|---|---|
| `list` | who is online, in pages: everyone, one server, or those with a permission (`/list`, `/staff`), with a text for each line. Hidden players are left out |
| `find` | on which server a player is (`/find`) |
| `reply` | answers the last private message (`/r`), beside `message_other_player` |
| `toggle` | turns a player variable on and off (`/alerts`), with a text for each |
| `block` | commands of the network that others may neither see in the suggestions nor run (`/plugins`) |

**As built.** How each part works is in the [reference](CONFIGURATION_REFERENCE.md#commands-commands) and on the Wiki page
[Commands in depth](wiki/en/commands.md). What was decided on the way:

- A subcommand has only its own permission, as in 1.13. A `usages` entry needs the command's and its own.
- When a word fits two ways to type a command, the more exact type gets it, `choice` first and any word last.
- A run that is refused, not confirmed or left during the warmup uses up no `once`, `max_times` or `cooldown`.
- `missing` tells nothing by itself: without it the line goes on to the server behind, as before.
- In Weditor each way to type a command and each subcommand is a branch of the line, and its settings open in place. *Add
  action* is a search, and *Try it* says which way takes a line and why the others do not.

## 5. M43d: actions

**For every action**

| Field | What it does |
|---|---|
| `to` | for whom: `player` (as today), `server`, `server:<name>`, `everyone`, `permission:<name>`, or a player from an argument. The word and its first values are those of `animation` |
| `if` | conditions for this action alone |
| `wait` | whether the next one waits until it is over, for actions that take time |

With `to`, triggers of the proxy, such as `schedule`, can use titles, sounds and all else that needs a player today.

**The way through a list**

| `type` | What it does | Its fields |
|---|---|---|
| `choose` | the first branch whose conditions hold, or `else` | `branches`, each with `if` and `actions`; `else` |
| `random` | one of several lists, with weights, without a trigger for each | `branches`, each with `weight` and `actions` |
| `repeat` | a list several times, with a pause, or while conditions hold | `times` or `while`, `every`, `actions`; with neither of the first two it goes on for good |
| `wait_for` | goes on when conditions become true, for example "is on survival", or does something else after a while | `until`, `within`, `actions`, `otherwise` |
| `for_each` | a list for each player who matches, spread as in section 3 | `players`, `actions` |
| `stop` | ends the list here | |

**`repeat` for good.** It ends at `stop`, when its player leaves, and when its definition is switched off or changed; reloading
others does not touch it. Without `every` or a pause in its list it makes at most 20 turns a second, so it cannot hold up the
proxy. `chain.max-runs` does not count its turns. `while-running: skip` keeps a second one from running beside the first.

```yaml
actions:
  - type: choose
    branches:
      - if:
          - permission: vip.join
        actions:
          - type: message
            to: everyone
            message: "<gold>%player_name% is here"
      - if:
          - first_join: true
        actions:
          - type: server_command
            server: survival
            command: "give %player_name% bread 16"
    else:
      - type: actionbar
        message: "<gray>Welcome back, %player_name%"
```

`run_trigger` and `run_random` can be used in commands as well.

**New things to do**

| `type` | What it does | |
|---|---|---|
| `stop_sound`, `clear_chat`, `clear_bossbar` | the counterparts of what exists | |
| `set_global` | a variable of the whole network, `%global:<name>%`, kept in the database | |
| `log` | a line in the console or in a file of its own that does not grow without end | |
| `plugin_message` | tells a plugin on the server behind something | privileged |
| `server_command` | a line on the console of a chosen server: real items, money, teleports | privileged; decision 8 |
| `suggestions` | words the game offers while somebody types in chat | |
| `server_links` | links in the pause menu, 1.21 and later | |
| `set_cookie` | remembers something in the player's game, also after `transfer`; 1.20.5 and later | |
| `add_server`, `remove_server` | a server for as long as the proxy runs | privileged |

**A command on a chosen server**

```yaml
actions:
  - type: server_command
    server: survival              # without it: the server the player is on
    command: "give %player_name% diamond 3"
```

- **To set it up,** the same jar goes into the `plugins` folder of that server too, and the server is restarted. There the
  plugin only takes orders from the proxy; nothing else of it runs.
- **No port, no password, no address.** The proxy knows where each server is. The line travels inside the ping with which a
  proxy asks a server how it is, locked with the forwarding secret that both have already (`modern` forwarding). Whoever has
  that secret could always join as anybody, as an admin too, so there is nothing new to guard.
- **Nobody has to be online,** also when the empty server has gone to sleep. The answer tells apart a command that worked, one
  that failed and one the server does not know, so `on_failure` can react.
- **Without `modern` forwarding** the two have no secret in common; then one command in each console pairs them.
- **Who may:** it is privileged like `console_command`, and what a player typed cannot add words to the line (M27c). A server
  can narrow what it takes in its own settings.
- `enable-status` in `server.properties` has to stay on. Nothing appears in the console of either side but the command itself.

On which servers:

| Server | `server_command` |
|---|---|
| Paper, and what is built on it, such as Purpur and Pufferfish | the same jar, from 1.17 on; older servers run on an older Java than this plugin. Tried on Paper 1.17.1, 1.20.4, 1.21.11 and 26.1.2. On 1.17.1 the lines run, but what a command answers cannot be read |
| Folia | the same jar. Tried on 1.21.11 and 26.1.2 |
| Spigot | the same jar, from 1.19.4 on by what its source says. Tried on 1.21.11. Spigot knows no `modern` forwarding, so the two are paired by a command, and it does not hand out what a command of the game itself answers, so one that failed counts as run |
| Servers with mods that load Bukkit plugins, such as Arclight and Mohist | likely the same jar; to be tried |
| Fabric, Forge, NeoForge | possible, with a mod of our own for each. They have no ready place for it, but their forwarding mods use the same secret. Later, if it is asked for |
| Sponge | possible, its API has the place. Later, if it is asked for |
| Vanilla | no, nothing can be installed there |

`player_command` with `runs-on: backend` needs nothing on the server behind and works with every kind, with the player's rights.

*Privileged* is what it is today: saving it needs `velocityconduit.editor.privileged` and the confirmation in the console.
`kick`, `connect` and `player_command` for more than the player themself become privileged too.

## 6. M43e: events and conditions

**Events**

| `on` | When | What it can do |
|---|---|---|
| `login` | a player is known, but not in yet | refuse with a reason: a closed network, a full one, an old version |
| `first_server` | the proxy chooses where a visit begins | choose the server: by permission, version, address or how full it is |
| `server_list` | somebody looks at the server list | set the text, the sample and the numbers. Prepared in advance, so that a flood of requests costs nothing |
| `chat` | a player writes in chat | react to words; decision 4 |
| `command_done` | a command is over | |
| `server_started` | a server answers again | the counterpart of `server_stopped`; needs `integrations.server-status` |
| `plugin_message` | a plugin on the server behind says something | it starts a trigger with values. Never accepted from a player's game |
| `transferred`, `cookie` | a player comes from another proxy; their game answers what it remembers | |
| `conditions_met` with `scope: proxy` | conditions of the proxy become true: "the lobby has 50 players" | |
| `schedule` with `dates` | single days, spans of days, or days of each month | |

**Conditions**

| | |
|---|---|
| `compare: "%any_placeholder% >= 5"` | compares any value, those of integrations too |
| `online_for`, `playtime` | how long this visit and all visits together have lasted. The second counts from the update on |
| `ping`, `hostname`, `online_mode` | their connection, the address they typed, a bought account |
| `date` | a day or a span: `12-24 - 12-26` |
| `server_up` | whether a server answers |
| `global` | a variable of the network |
| `online` | whether a certain player, or anybody with a permission, is on |

Each of them comes with its placeholder where it has a value.

**Built 2026-12-30.** Tried on a real Velocity (scenario `events` of `real-proxy-acceptance.cjs`): turned away at `login`, the
first server past one that is down, a cookie, the line in the server list (200 who ask at once get it in the same second), words
in the chat, `command_done`, every new condition, a server that is killed and comes back. The plugin starts on Velocity 3.3.0 too.
What was decided on the way:

- A trigger with `server_list` gives an answer that is made once a second at most; only `motd`, `choose` and `random` mean
  something there, and Weditor offers nothing else.
- `server_down` waits for two answers that are missing: a server that saves its world may be late once.
- In Weditor a condition about the network or the clock no longer reads as if it were about the player.
- A dry run imagines the event, not what was written or sent, and says what the trigger waits for.

## 7. M43f: below the API

| | What it does | From |
|---|---|---|
| `type: menu` | a chest of one to six rows. Each item has a name, lines, conditions and a list of actions | 1.8 |
| `type: dialog` | a window with text, fields and buttons. What is typed can be used in the actions, like an argument of a command | 1.21.6; before that the lines and buttons come in chat |
| `type: sidebar` | lines at the right side, with placeholders that stay up to date | 1.8 |
| `type: book` | opens a book | 1.8 |
| `on: afk`, `on: back`, condition `afk` | a player has neither moved nor looked around for a time, and is there again | 1.8 |
| conditions `world`, `game_mode`, `health` | what the server behind told the player's game | 1.8 |

```yaml
commands:
  servers:
    command: /servers
    actions:
      - type: menu
        title: "<gold>Where to?"
        rows: 3
        items:
          - slot: 12
            item: diamond_sword
            name: "<aqua>Survival"
            lines: "<gray>%proxy_server_online:survival% online"
            actions:
              - type: connect
                server: survival
```

- **Tried** with games from 1.8.8 to 26.1, on Velocity 3.4, 3.5 and 4.4, and beside a menu, a sidebar and a move of a server of
  its own.
- **One table for each version of the game,** made and checked by a script. In a version it does not know, these actions do
  nothing and say so in the console and in the run history; all else goes on.
- **It costs nothing where it is not used.** The plugin reads along only while a loaded definition needs it, and for those who
  may open Weditor, so that *Show me* can put back what the server shows. Where it does, a packet takes about 15 ns longer: with
  1,000 players some hundredth of one processor core.
- **Velocity's inside is touched in one place.** What is needed there is looked for at the start; if it is not there, these
  actions are off, with the reason.
- **It gives way.** The server behind, or another plugin on the proxy such as TAB, may have a sidebar or a menu of its own;
  `if-busy` decides, as for animations. When a menu is closed, the player's own items are shown again as the server behind last
  said, and when a sidebar goes, the other one comes back.
- **Written by ourselves**, without a library: the plugin stays small and under its own licence.

**In Weditor, also 2026-12-31:** what starts a trigger, a condition and the type of a command are chosen with the search that actions
have (`web/js/pick.js`, `web/js/pick-lists.js`), and the line under a search that is opened runs to its cross. **More options** opens the same search, on the page's own line. Every
field lost its frame: a line under it, which lights up from the left when the field is used, red or yellow when something is wrong,
dashed while it is not saved. A field that is no text players see but whose placeholders are filled when it runs (a command, a value
to store, a server's name) has **Insert** at the end of its line; the server says which (`FieldOffer.placeholders`,
`Field.withPlaceholders()`), and `M17ReferenceCheck` finds one that was forgotten.

**Only when** is a circuit (`web/js/gates.js`) on the line of the page (`through` in `tree-wire.js`). Every condition is a block that the
line goes into at the left and comes out of at the right. A ring stands where it goes in. A condition that is turned round has the sign of
a NOT there, a small triangle with a circle, inside its block and before its words, which say no themselves; a gate has it under its tip.
From there it goes down into the gate of the list, and what comes out runs back under the list to the lamp, where the conditions stand in
words; the try hangs below it as a small branch. The last condition goes down nearest to the words and those above it further to the
right, so no line crosses another, however deep the groups go. A try lights what holds (`held` in the answer of `/api/conditions/test`, by
the place of a condition), and where it says no, the line is dark from there. It is the same on a phone, where a branch has conditions,
and in the creator of a menu. The conditions of one action stand beside the line, which goes on past them: the actions
after it run without them too. What comes out of them goes back to it. Three versions before it did not last: with the gates at the left on the line one had to search for them,
with the line under each condition it seemed to pass below it instead of through it, and a NOT as a plate with its name in it was plain
to read but ugly.

**The gates** are AND (`all`), OR (`any`) and, new, XOR (`xor`: exactly one, also of three or more). "+ not" beside a condition or
a gate turns that round, the last gate too, which makes NAND, NOR and XNOR; "− not" in the same place takes it away. An arrow in the gate shows that it can be chosen, and its menu says in words what each
does. `xor` is new in the file as well; `any`, `all` and `not` are as before. In 1.16.0 the word was `one`. The owner found it hard to read,
so since 1.16.1 it is `xor`, and `one` is read for good.

**On failure** and **On error** of a trigger are no tabs any more: they hang from the line under the actions, as they do at a command
(`GET .../actions` answers with all three lists, `op: clear` takes one away). Where somebody wants to see every part, settings and lists
that hold nothing stand in one line as words to press.

## 8. In Weditor and in chat

- **Choosing an action** becomes a search with groups: *Show*, *Move*, *Decide*, *Remember*, *Tell others*. Those that are used
  most on this network stand on top. The same goes for events and conditions.
- **Branches hang from the line** that runs through the actions since M42. The line itself goes straight on; at `choose` each
  branch leaves it, runs down along its own actions and ends at the plus that adds one more. Inside a branch an action has an icon
  and no number, and a branch can be folded.
- **The usages of a command** stand below each other as they are typed, and *Try it* says which of them a line would take, and why
  not the others. A command with one form does not show them; the first other one is offered under *More options*.
- **`to` and `if`** are two quiet chips on an action, there only when they are set.
- **The chat editor** can do the same, with a path for actions inside actions.
- **Menus and dialogs** are made on the game screen of the animation creator, by a click on a slot.
- **A dry run and *Show me*** know all of it, and say what they leave out. The dry run says which branch is taken and why; in
  *Show me* one chooses the branch to look at.

The mockup of M43a shows all of this but menus, dialogs and the chat editor.

Found on the way, in 1.13: a trigger with two or more events moves its button *+ Add an event* aside while it is being pressed,
because the Wiki link of an event only appears under the mouse. Repaired in 1.13.2.

## 9. Not in it

- Code or formulas in YAML. `compare` compares two values and does not calculate.
- A version for a single Paper server (postponed). On a server behind, the plugin only takes orders.
- Skins, which need calls to Mojang, and a tab list of the whole network, which belongs to the `tab` integration. Both are
  possible.
- Things in the world, such as holograms and particles. Possible too, but they need to know where everybody stands.
- Folders inside `commands/` and `triggers/`, and changing many definitions at once.
- Reading or changing private messages of other plugins.
- `webhook` (decision 3), and the console of a server through RCON, which `server_command` makes needless.

## 10. Decisions

The owner agreed to all of them on 2026-12-29.

| # | Question | Decision |
|---|---|---|
| 1 | How many releases? | **Three.** 1.14.0 with the engine, commands and actions (M43b to M43d); 1.15.0 with events and conditions (M43e); 1.16.0 with menus and the rest of M43f. Each is tried on real servers before the next one begins, and a fault is found sooner |
| 2 | The seven old command types | **Keep them for good**, as short forms. The editor offers the full form first |
| 3 | `webhook`: a message to a web address, such as a Discord channel | **Decided on 2026-12-29: later.** If it comes, its addresses stand in a file of their own, not in `config.yaml`, which people paste into bug reports, and what the project's pages say about network use changes with it |
| 4 | `chat`: a proxy cannot stop a signed message (1.19.1 and later) without throwing the player out | **Listen only.** What was written is not kept in the run history |
| 5 | What reaches many players at once | **Privileged** where it moves, kicks or types for them; messages, titles and sounds are free, as `broadcast` is |
| 6 | The name `usages` | **Keep it.** "Overload" is a word of programmers |
| 7 | Go below the API (M43f)? | **Yes, as the last release.** It is what players see most, and it needs the actions inside actions of 1.14.0. It can change places with 1.15.0. The price is a new table with most new versions of the game |
| 8 | `server_command`: the plugin on the servers behind as well, only to take orders | **Yes,** for Paper, what is built on it, and Spigot; mods later. It is the shortest way to real items and money: one file to copy and nothing to set. RCON would need a port and a password on every server, and it is not encrypted |

## 11. How it is checked

| Check | What it proves |
|---|---|
| A new scenario `overload` on a real Velocity | the goals of section 3 with real connections: a restart of the network, spam, loops, a dead server, all at the same time. Nothing lost, nothing twice |
| A load check without a proxy | 1,000 players and 1,000 definitions, before and after, in under a minute |
| Every definition of 1.13 (defaults, presets, examples, fixtures) | it does the same as with 1.13: the same actions in the same order |
| 1.13 → new → 1.13 in one folder | the old version leaves out what it does not know, names it, and loads the rest |
| Each new command form, action, event and condition | read, refused when wrong, run, dry run, shown and edited in Weditor and in chat, both languages |
| Real Velocity 3.4, 3.5.1 and 4.4.1, games from 1.8 to the newest | what arrives in the game; what an older game cannot do is said, not dropped silently |
| `server_command` on real Paper, Folia and Spigot servers, empty and full | the line runs once and its answer is right: with either side restarted, with a wrong secret, with the same message twice, with a server that is down |
| Menus, dialogs, sidebars and books in the real game | that they look as in Weditor, by hand, before the release |
| The browser suites, laptop and phone | choosing, branches and usages; a list with 1,000 definitions stays quick |

## 12. Risks

| Risk | What is done |
|---|---|
| The new engine behaves differently in a rare case | it is compared with the old one, definition by definition, before the old one is removed |
| Too much to choose from | groups, a search, and those used most on top; a new user's page looks as it does now |
| `login` or `server_list` keeps players out by mistake | whoever has `velocityconduit.login.bypass` always gets in; a fault in the trigger lets the player in and is logged |
| A new version of the game has other packets | only M43f waits for a new table; the console says so, and all else goes on |
| A server behind runs a line it should not | only the proxy has the secret, a message works once, writing one is privileged, and a server can narrow what it takes |
| What worked in the trials of section 2 fails in the real game | each is looked at there by hand before its release; what fails is left out and written down here, the others go on |
