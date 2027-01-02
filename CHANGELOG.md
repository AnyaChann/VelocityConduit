# Changelog

## 1.18.0 — One line through every page (Release, 2027-01-02)

Weditor, for small servers and for very large ones. Nothing to change in your files. Still an open beta.

**The same look on every page**
- Overview, **Try it**, **Recent runs**, **Links**, **Backups** and **Configs** are drawn on the line, as commands and triggers
  are. **Configs** has its parts and a search at the left, and a button at each changed value that puts the default back. About
  takes the whole width.
- Letters, buttons and fields have the same few sizes everywhere, and on a phone they are large enough for a finger.

**Changes that cannot get lost**
- An action keeps what you type, as the fields of a command do. There is no **Save action** any more, only **Done**.
- **Undo** and **Redo**, for every change since the last save: two arrows in the bar below, or Ctrl+Z and Ctrl+Y.
- A yellow dot in the list marks what has unsaved changes.

**Hundreds of commands and triggers**
- **Ctrl+K**, or the magnifier at the top, goes to any command, trigger, setting, page or Wiki article.
- The list can be arranged by file, by event or type, or by the first word of the name, and can show only what needs a look, what
  is off, or what is on and has not run.
- Long lists show a few entries first and the rest on request, with a search. Pages with a thousand triggers open without delay.

**Numbers that last**
- Overview and **Recent runs** show 24 hours, 7 days or 30 days, also after a restart of the proxy. Only counts are kept, by the
  hour, no names and no texts. `state.keep-runs` in `config.yaml` (`30d` at first) sets how long, or `off`.

**Trying things out**
- A dry run asks about what cannot be known beforehand, such as the time or a random draw: **Suppose this is true** or **false**,
  and it goes on from there.

**Smaller things**
- Fade-in, stay and fade-out of a title show seconds beside the ticks.
- Items show the game's own pictures at first (`editor.look.game-pictures`, now on in a new `config.yaml`; a file that says
  `false` keeps it, and the menu creator offers them once). The proxy fetches them from Mojang, about 40 MB, when somebody first
  signs in to Weditor, never at its start. With them on you accept Minecraft's terms.
- Configs and `/vc integrations` say in your own language why another plugin is not connected; until now it was the proxy's.
- When something was changed in the chat or in another tab at the same time, the message says so in plain words.

## 1.17.0 — Made in the game (Release, 2027-01-02)

The editor in chat is new. Nothing to change in your files, and every command typed before goes on working. Still an open beta.

**Pages instead of long lists**
- `/vc editor` shows one page at a time, and each fits into the open chat (20 lines). What is set stands first, in words; what is
  not set is one row of names to add from. Hover over anything to read what it is for.
- A change brings you back to the same page, with the changed line marked. **[Undo]** takes back one step, and **[Save]** shows
  everything that changes before it writes.
- New there: the conditions of a command, a trigger or an action with their groups, the ways to type a command, the branches of an
  action in words, presets and help by topic, and one search for commands and triggers.
- **[Weditor]** opens the browser at the command or trigger you are looking at. `/vc weditor at <command|trigger> <name>` does the
  same.

**Windows of the game (Minecraft 1.21.6 and newer)**
- Texts are written in a window: as long as you like, with several lines and a look at the finished text. A cooldown, a condition
  or an item of a menu has all its values in one window. What cannot be saved is told there, and what you typed stays.
- Older games use the chat box as before. `/vc editor windows off` turns the windows off for you alone.

**A menu on the chest itself (every version from 1.8 on)**
- **[On the chest]** opens a `menu` as your players will see it. Pick an item up and put it down elsewhere, click one to write on
  it, click an empty slot to choose from all items your game knows, with a search.
- Done, undo, title, rows, border and a look at the finished menu lie in the lowest row. Your own items are not touched.
- Without the chest, each item of a menu and each part of a dialog has a page of its own in the chat, with all its settings.

**Repaired**
- `while-running` as the only setting of a command without a `type` was refused, in chat and in Weditor.

## 1.16.5 — What is there (Release, 2027-01-02)

Repairs of the editor in chat. Nothing to change in your files. Still an open beta.

- A new trigger can be built before it is saved: **[Keep editing]** opens it, as it does for a command.
- A click on a value puts the value of now into the chat box, so one letter can be corrected without typing all of it again. A
  text the chat box would cut or change (more than 256 characters, several lines) is left out, and the hover says so.
- The items of a `menu` and the parts of a `dialog` stand there by place and name, also those without actions, with the buttons
  that fit them. They were called "Branch 2: weight", and two of their buttons were refused.
- The form of a command shows the type it has from its actions and how many actions there are, instead of raw data. Its
  conditions can be typed there, and a button leads to its subcommands.
- "No problems found" is said only when something was looked at. A command that does nothing yet, and anything that is switched
  off, says that it was not checked.
- `cancel` without its code asks which draft to discard, with a button for each.
- A change is described by what it is (`on: join, server_switch`), and lists are counted properly.
- Also repaired: **[the action around it]** led nowhere, an action was called by a number one lower than its own, and a preset
  with long answers filled the chat box with more than it holds.

## 1.16.4 — Items you know (Release, 2027-01-02)

Weditor only, and one new switch. Nothing to change in your files. Still an open beta.

**The game's own pictures**
- Switch on **The game's own pictures** in Configs (`editor.look.game-pictures`, off at first) and the items in the menu creator
  and on the game screen look exactly as they do in the game.
- The proxy then fetches the game from Mojang once (about 40 MB), paints the pictures from it, keeps them in
  `.internal/game-pictures/` (under 1 MB) and deletes the game's file. With the switch you accept Minecraft's terms. Nothing of
  the game is in the plugin, and nothing is fetched while it is off.
- Configs shows how far it is. Whatever is missing, Weditor's own drawings take its place: for all items when Mojang cannot be
  reached or the game cannot be read (Configs says why and offers **Try again**), and for a single one that the game's file does
  not hold completely or in a form known here. A version Mojang does not list is replaced by its newest release.

**Weditor's own drawings**
- All 1,689 items are drawn again and look much more like those of the game: tools, armour, food, spawn eggs, music discs and the
  rest in their own shape and colours, and blocks as they lie in a slot: stairs, slabs, fences, doors, chests, heads, beds.
- They are larger in the search and on the shelf of the menu creator, and blocks are sharper on the game screen.
- An item of a newer game than this list knows still gets a drawing that fits its name.

## 1.16.3 — On the line (Release, 2027-01-01)

Weditor only. Nothing to change in your files. Still an open beta.

- What opens and closes does so in one short movement: the parts of a definition, actions, branches, console steps, the
  searches, files in the list and the pages of the Wiki. Menus and pop-ups drop down. It is off with **Sliding** or
  **Animations** in Configs, and for whoever asks their system for less motion.
- The conditions of a single action are on the line of the page too: it goes off to them, through each of them and their gate,
  and comes back below. They have the whole width now.
- The ring of a condition stands inside its block, as the sign of a NOT does.
- Repaired: with **Only when** folded away, the lines of its conditions stayed on the page.

## 1.16.2 — Menus that arrive (Release, 2027-01-01)

Two repairs of what 1.16.0 brought. Nothing to change in your files. Still an open beta.

- A `menu` that opens while its player is changing servers comes up where they arrive, also when they are sent on at once.
  When another screen takes its place it counts as closed, so the actions after a menu with `wait: true` go on: they never
  ran before. A reload or `close_menu` in that moment now closes it; it was shown all the same, and after a reload its clicks
  did nothing.
- A `sidebar` with `refresh: never` shows its new lines after a reload, and every sidebar follows a new `duration`, counted
  from when it came. A shorter one can end it at once.

## 1.16.1 — XOR by its own name (Release, 2027-01-01)

One word. Nothing to change in your files. Still an open beta.

- The gate XOR is written `xor` in the file, as it is called in Weditor. `one`, its word in 1.16.0, goes on working, and Weditor
  leaves it where it stands. 1.16.0 does not know `xor`.

## 1.16.0 — Something to click (Release, 2027-01-01)

M43, the third part, which completes it. VelocityConduit puts things of its own on a player's screen, on every server of your
network and with nothing to install there. Every file of 1.15 works as before, word for word. Still an open beta.

**On the player's screen**
- `menu` is a chest of one to six rows. Every item has a name, lines, conditions for who sees it, and its own actions.
- `dialog` is a window with texts, fields, switches and buttons, from Minecraft 1.21.6 on. What is typed can be used in the
  actions. Older games get its texts and buttons in chat.
- `sidebar` keeps up to 15 lines at the right side up to date. What your server or TAB shows there comes back when it goes.
  `book` opens pages to read.
- Menus, books and sidebars work with games from 1.8 on. Everybody sees the items their own game has, also with ViaVersion on
  the proxy.
- `afk` and `back` start when a player goes quiet and when they are there again. New conditions: `afk`, `world`, `game_mode`
  and `health`.
- The plugin reads along only while something you have loaded needs it, and for people who may open Weditor, so that
  **Show me** can put back what your server shows there.

**A creator for them**
- You build on a picture of the game's screen: begin with an example, look an item up among those of every version, pull it
  over several slots, lay a border. **Try it** clicks as a player does.

**Conditions as a circuit**
- **Only when** is drawn as logic gates on the line of the page. The line goes through every condition, into AND, OR or XOR, and
  on to the actions. Every condition and every gate can be turned round.
- **Would it run?** lights what holds, and the line is dark from the place where it says no.
- New in the file: `one`, which is XOR: exactly one of several conditions holds.

**Weditor**
- What starts a trigger, a condition, the kind of a command and **More options** are chosen with the search that actions have.
- Fields have lost their frames, and **Insert** puts a value into every field that takes one.
- **On failure** and **On error** hang from the line under the actions.

**Also**
- Five new presets, among them *Server menu*, *Report form* and *Sidebar for the network*, new default examples for new servers
  (`/menu`, `/feedback`, `/handbook`, `/panel`), and a new Wiki page: *Menus, dialogs and sidebars*.
- A chain that ends because the next trigger did not want to start, by its conditions or limits, is told to the console once
  after each load, not again with every player. *Recent runs* has every time.

## 1.15.0 — Triggers that listen (Release, 2027-01-01)

M43, the second part. A trigger can now stand at the door, write your line in the server list, react to words in the chat and
notice a server that comes back. A condition can compare any value. Every file of 1.14 works as before, word for word. Still
an open beta.

**Events**
- `login` turns somebody away before they are in, with your reason. `first_server` chooses where a visit begins, past a server
  that is down.
- `server_list` writes your line in the game's server list with the new action `motd`: its text, its numbers and what stands
  over them, by the day or by how many are playing. It is made once a second at most, so a busy list costs nothing.
- `chat` listens for words. It never changes or stops a message. `command_done` runs when a command is over.
- `server_started` tells you that a server answers again.
- `plugin_message` hears a plugin on one of your servers; `transferred` and `cookie` hear another network.
- `conditions_met` can look at the whole network with `scope: proxy`, and a `schedule` can have `dates`.

**Conditions**
- `compare` compares any value, those of integrations too: `"%player_ping% > 200"`.
- `online_for`, `playtime`, `ping`, `hostname` and `online_mode` ask about a player, `date`, `server_up`, `online` and `global`
  about the day and the network. Playtime counts from this version on.

**In Weditor**
- The preview shows your line in the server list while you write it.
- **Try it** can imagine the new events too, and says what a trigger waits for.

**Also**
- Six new presets, among them *Closed, but not for everyone*, *Your line in the server list* and *Know when a server goes
  down*, and a new Wiki page: *Triggers in depth*.

## 1.14.0 — Commands that decide (Release, 2027-01-01)

M43, the first part. A command or a trigger can now choose, repeat, wait, and act for others, and it can run a command on one
of your servers. Every file of 1.13 works as before, word for word. Still an open beta.

**Actions inside actions**
- `choose` runs the first branch whose conditions hold, `random` draws one, `repeat` does a list again and again, `for_each`
  runs one for each player who matches, `wait_for` waits until something is true, and `stop` ends the list.
- Every action can have `if`, conditions for it alone, and `to`: a server, everyone, those with a permission, or one player.
- A `repeat` without a number goes on for good, and stops when its player leaves or you switch it off.
- In Weditor each branch hangs from the line, and **Add action** is a search.

**A command on one of your servers**
- `server_command` runs a line in the console of a server you name: real items, money, teleports. Put the same jar into that
  server's `plugins` folder; there is no port and no password to set. Works on Paper, Folia and Spigot, from Velocity 3.4.0 on.

**Commands**
- One command, several ways to type it (`usages`), and subcommands inside subcommands.
- Arguments that are a number, a time, a server, a choice, yes or no, or a player who may be offline. The game suggests the
  values and marks a wrong one.
- `conditions`, `once`, `confirm`, `warmup` and `on_failure` for commands too.
- New kinds: `list` (who is online), `find`, `reply`, `toggle`, and `block`, which hides a command from players and stops it
  (on Velocity 3.3.0 it only hides it).

**More actions**
- `set_global` keeps a value for the whole network, `log` writes to a file, and there are `server_links`, `suggestions`,
  `set_cookie`, `plugin_message`, `add_server`, `remove_server`, `clear_chat`, `clear_bossbar` and `stop_sound`.

**Under load**
- With a thousand triggers and a thousand players the look for conditions takes a quarter of the time it took, and intervals
  next to none. Work for many players is spread out, so nobody waits.
- `while-running` says what happens when something starts again before it is over.
- `/velocityconduit load`, and *Load in the last hour* on the Overview, say which command or trigger is busiest.

**Also**
- Eight new presets, among them *Greeting by rank*, *Call the staff* and *Prize draw*, and new default examples for new servers.
- Two new Wiki pages: *Commands in depth* and *Actions in depth*.

## 1.13.2 — A button that stays where it is (Release, 2026-12-30)

Two repairs in Weditor. Nothing to change in your files. Still an open beta.

- **+ Add event** stays in its place in a trigger with several events. It moved away as the mouse came near, so a click could
  miss it. The link to the Wiki on each event is now a small book that is always there.
- A choice in a list of a trigger's settings that has been saved is no longer marked as unsaved.

## 1.13.1 — A bar like the one in the game (Release, 2026-12-29)

Only the picture of the game changes, in the animation creator, in **Show me** and in the GIF you can save. Nothing to change
in your files. Still an open beta.

- The bar at the bottom has the sizes and places of Minecraft's own: the slots and the chosen one, hearts, food, the
  experience bar with its level, and the armour of a full iron set.
- It carries what a player usually has with them instead of a minecart and rails: a diamond sword, a diamond pickaxe and an
  iron axe, all a little worn, then oak planks, dirt, torches, a bucket of water, diamonds and bread.
- All of it is drawn for VelocityConduit; none of the game's own pictures are in the plugin.

## 1.13.0 — One line through it all (Release, 2026-12-29)

M42. Weditor without boxes in boxes: one surface, and one line that leads from the session's clock to what is open.
Making an animation has more room, and a long Wiki page says where you are. Only what you see changes: your commands,
triggers and permissions stay as they are. The one new thing in your files is `editor.look` in `config.yaml`, which the plugin
adds when it starts. Still an open beta.

**One surface**
- The parts of a page are headings with a thin line between them, on every page. Fields, dialogs, menus and code keep their
  borders.
- The line of the logo runs through Weditor, and all of it comes from one place: the clock of your session. To the left it
  carries the name and leads to the open page, the open file and what is open in it, and to a search. To the right it goes
  down from your account, through the switch that turns a command or trigger on and around **Form** or **YAML**, whichever you
  look at, to the open tab, and on through the parts and actions in the order they run. While a trigger is off, it ends at that
  switch; turn it on, and the current runs from there. When you choose another view, tab, page, command or trigger, it slides
  over to that, and from **Form** or **YAML** a new current runs down into what it shows.
- The line has the colour of the time left. It turns amber two minutes before the session ends and red in the last half
  minute, and the new colour runs along it from the clock. The clock and the view you look at, which it goes around, glow
  faintly in the same colour. Who asked their system for less motion sees the colour change at once.
- After you sign in, the page grows out of the name: the line runs from the V down its branches, and each part is there when
  the line has come to it. That takes two and a half seconds and keeps nobody waiting: everything loads meanwhile, and a
  press, a key or the wheel ends it. A page that is loaded again is there at once.
- The top bar is icons and the clock. A press on the clock adds 15 minutes and sends a light along the line; press as fast as
  you like. The language is its letters, and your name and what you may do are behind the round picture. On a phone it takes one
  row instead of two.
- Messages come at the lower right, above the bar with **Save**, and no longer cover the clock or the switch.

**As you like it**
- **Configs** has a new group, *How Weditor looks* (`editor.look` in `config.yaml`). Give the line your own colours, one or two
  for each state of the clock: write them or pick them, and see at once what becomes of them. On the light and on the dark
  theme each gets the tone that can be seen there.
- Choose how long the page takes to grow after signing in, from not at all to ten seconds, and try it with one press.
- Switch off all animations, or only the sliding.

**The Wiki: On this page**
- A column beside the text lists its headings, smaller ones too, and marks what is on the screen. On a phone and in the
  floating Wiki it is one line at the top.
- The line leads to the page you read and to the search, down the edge of the list, in Weditor and in the
  [public Wiki](https://wiki.2c2tmc.io.vn), which has the new look as well.

**Animations: a creator with room**
- The game screen has the game's own size on a laptop, and the time goes across the whole window. Draw the time larger, pull
  a block, or change it with the arrow keys.
- The examples are a gallery with a search, their groups one press away.
- The settings are those of one text at a time, and that text is framed on the screen. What holds for all of them, such as
  who sees it, is one button.
- Frame by frame: choose several frames and copy, move or remove them together, and see the frame before as a shadow.

**Fixed**
- Undo in the creator no longer empties the list of frames.
- On a phone, a test run of a chain of many triggers is no longer squeezed into a narrow column.
- With a long list, a command or trigger opens several times faster: the page no longer goes through the whole list again
  after every answer of the plugin.
- A command or trigger opened from another page is no longer left under the foot of the list.
- The clock of your session no longer goes back up by itself. For a minute after you last did something, the page kept adding
  time. Only what you do adds time now, and when the time is over the page says so by itself instead of standing at 0:00. With
  two tabs open, both clocks show the same.
- While a command or trigger waits for the console, the page finds out within three seconds what became of it.
- While Weditor loads, no words show up that change or disappear a moment later.
- On a phone without a connection, the way back to the list is no longer hidden under the top bar.
- A page that was scrolled to its very end is back there at once when it is loaded again. On a scaled display that took two
  seconds. Over a slow connection a scrolled page comes back to its place too, instead of staying at the top.

The owner had the idea of the line, drew where it goes and decided how everything looks; Claude (Anthropic) designed the
details and built it.

## 1.12.1 — Examples to start from (Release, 2026-12-28)

A new installation has examples of what VelocityConduit can do again, and Weditor says what really became of a one-time code.
Nothing to change in your files. Still an open beta.

**Examples in the default files**
- Five commands to try in game, seen only by the player who types them: `/showcase`, `/train` (a train with your name on its
  cars), `/liftoff` (a countdown with pictures below it), `/fortune` (a number that decodes, with a cooldown) and `/network`
  (a menu to click, with subcommands).
- `/celebrate` shows everyone the name of a winner. It is switched off, and needs the permission
  `velocityconduit.celebrate`.
- Nine triggers, all switched off until you want them: an animated welcome in two parts, the name of the server a player comes
  to, a rescue to the lobby when a server stops, a counter of visits and a reward for the tenth, an event every Friday, a
  surprise for one in ten, and `/plugins` for staff only. **Show me** plays them before any player sees them.
- The files of a server that has some already stay as they are. To get the examples, copy them from
  [default-commands.yaml](https://github.com/AnyaChann/VelocityConduit/blob/master/src/main/resources/default-commands.yaml) and
  [default-triggers.yaml](https://github.com/AnyaChann/VelocityConduit/blob/master/src/main/resources/default-triggers.yaml).

**Fixed: saving with a code in the console**
- When the draft ran out or was discarded in another tab before the code was used, Weditor said that the console had confirmed
  the change, though nothing was saved. It now says what happened: saved, not saved and why, run out, or changed since.
- **Save** no longer stays blocked after a code has run out. While a code still waits, **Save** shows its command again.
- A code saves only the draft it was made for. Before, it could also save another draft of the same file that had come to the
  same revision number.

## 1.12.0 — Text that moves (Release, 2026-12-27)

M41. Titles, action bars and boss bars that type themselves, shine, count down or run across the screen, made on a game screen
in Weditor. Nothing to change in your files. Still an open beta.

**A new action: Animation**
- It moves a text on the action bar, as a title, as a subtitle or on a boss bar. How it appears, what it does while it stays
  and how it leaves are chosen apart from each other: ten kinds each.
- Several texts play together: a title, its subtitle, a line on the action bar and a boss bar.
- `<count>` in the text counts down, and `<bar>` empties. Placeholders such as the number of players online are read again
  every second while the text is there.
- For one player, everyone on their server, or the whole network, also only for those with a permission. So a trigger at a set
  time can show a title or a boss bar to everyone; a plain `title` still needs a player.
- When another animation is there already, the new one takes its place, waits for its turn (up to a minute), or is left out.
- Any number of players can watch. The plugin measures how long the sending takes: when hundreds of players see a text whose
  letters all change, everyone gets fewer moments of it, and the proxy stays quick.
  [Measured](docs/M39_COST.md#an-animation-that-many-players-see) with 1,000 connections.

**The creator in Weditor**
- A game screen with the letters, places and sizes of the game's default window plays the text while you change it, and says
  when it is too wide.
- **79 examples** to begin with: greetings, events, countdowns, news, rewards, warnings and more. Your own words stay when you
  try another one.
- A time bar for every line. Pull a block to give it more time or to let it begin later.
- **Draw it frame by frame** for those who want every moment their own way, also as text.
- **Show me** plays it in the game while you work on it, and again after every change. A GIF of it can be saved.
- **Make it move**, on a title, an action bar or a boss bar you have, opens its text in the creator.

**Show me, now on a screen**
- **Show me** on a command or a trigger plays the whole of it on the same game screen, with chat, sounds and the waits. Nobody
  has to be online. Playing it in the game for you, or for a player you choose, is one button there.

**Presets**
- New: **Welcome back**, **Big announcement** (`/headline`) and **Event countdown**. That makes 28.
- **First-join welcome** shows your network's name unfolding, **Restart warning** counts down on a boss bar, and **Rank-up
  announcement** shines. What you have made from them stays as it is.

**A new installation**
- `/showcase` is a short show now: big letters, a bar that counts down, a train above the hotbar, and lines in chat at the
  end. Only the player who types it sees it. The files of a server that has some already stay as they are.

**Text tools**
- **Insert** has 32 signs that every player's game can draw, such as stars, arrows and hearts.

**Fixed**
- Now and then Weditor said that the console had confirmed a change just as it showed the code for it, and the code was gone.
  Nothing had been saved.
- After actions were added or removed, the number beside the heading stayed at the old count.
- In chat, an action with many fields filled the whole screen with lines that said *unset*. What is not set is one row of
  buttons now.
- Leaving the YAML view asked the server for something that is not there, which showed as an error in the browser's console.
- The preview in Weditor showed `&x&f&f&8&8&0&0`, `&#ff8800`, `<rainbow>` and emoji differently from the game.

**For developers**
- `POST /api/show/try` plays actions that are in no definition yet, and `POST /api/<kind>/<name>/show` can answer without
  playing anything.
- New checks: `M41AnimationCheck`, `animation-runtime.cjs` and `web-animation-acceptance.cjs`, and the scenarios `animation` and
  `audience` of `real-proxy-acceptance.cjs`. The page and the plugin draw every moment on their own and are held to the same
  fixtures.

## 1.11.1 — Room to create (Release, 2026-12-27)

Most limits were chosen early on and never measured. They are measured now: most are three to a hundred times higher, and what
could really harm a proxy or throw a player out is guarded where it happens. Nothing to change in your files. Still an open beta.

**Far higher limits**

| | before | now |
|---|---|---|
| actions in one list | 100 | 10,000 |
| steps of a console or backend command | 50 | 1,000 |
| one `delay` | 10 minutes | 7 days |
| `every` | from 5 seconds | from 1 second |
| conditions in one tree, values in one condition | 100, 50 | 1,000, 1,000 |
| servers to choose from, triggers of `run_random` | 50, 20 | 1,000, 1,000 |
| variables per player, characters in a value | 32, 256 | 200, 1,000 |
| lines in the run history | 5,000 | 20,000 |
| your own presets, questions in one, definitions in one | 100, 12, 50 | 1,000, 50, 500 |
| one import: definitions, YAML, zip | 200, 512 KB, 2 MB | 5,000, 3 MB, 8 MB |

- `chain.max-depth` goes up to 1,000 and `chain.max-runs` up to 100,000. A new `config.yaml` starts with 100 for both; **yours
  keeps the values it has** (8 and 32 unless you changed them). Raise them there or under **Configs**.
- What is left is the size of a file, 3 MB. Split a larger one: any number of files is read.

**Steady with large contents**
- Weditor stays quick with long lists: 1,000 actions open in half a second, and adding one condition to 1,000 takes under a
  second instead of most of a minute. A long list shows the rows on screen, with a button to add at either end.
- A large import or save goes to the plugin in parts. Before, a save of more than 64 KB was refused, and a large import over
  the relay was lost without a word.
- Text that a player's game cannot take (too long, or colours nested too deep) is split, cut or flattened before it is sent. It threw
  the player out before.
- Triggers and commands that wait in a `delay` are counted for the whole proxy, so that a mistake cannot fill its memory.
- A file that is damaged, too large or built to be slow is named with its reason, and the others load.

**A tidier list in Weditor**
- One row over the list holds its tools: **Preset**, which adds a command or a trigger, new file, import, export and
  the search, with the button that folds all files at its end. They have their names where there is room and are icons in a
  narrow list; only a very small screen puts them into a menu. On a phone the row stays in view while you scroll.
- The search is a magnifier after the tools. Press it, or `/`, and it slides out to the right; in a narrow list it takes the row.
  Backups have the same one. The Wiki's is always open and moves the same way.
- The bar at the bottom of a phone or a narrow window is quieter: only the open page is marked. A window with room has the names
  beside the icons.
- How many commands or triggers there are, or how many a search found, stands at the bottom of the list.
- A small tab on the edge of the list hides it, as **Ctrl+B** does.
- The icons of the navigation move when you point at them, each in its own way: the cursor blinks, the bolt strikes, the clock
  turns back. The buttons that add, import, export, copy, refresh and fold answer when they are pressed. Nothing moves when your
  system asks for less motion.

**Fixed**
- At exactly 100 actions, the actions of a list could not be edited any more, only removed.
- On a page without a scrollbar, Weditor showed a bare strip at the right edge of the window.
- In a list that was dragged narrow, the search's hint and the path over the list were cut off.
- **Configs** was narrower than the Overview. Both have the same margin now.
- An import could write a file that was too large to be read back.
- Exporting a long chain read every trigger again for each of its members.

**For developers**
- Per plugin: 100 events with 32 values each, 500 placeholders, 100 conditions, 100 actions with 32 fields, 200 variables per
  player, and 5,000 events and 5,000 trigger starts a second.
- `POST /api/upload` takes a request body in parts of 512 KB; the request it belongs to names it in `X-VC-Upload`.
- New checks: `GuardsCheck` and the browser check `web-long-acceptance.cjs`.

## 1.11.0 — Easy to start, deep to explore (Release, 2026-12-26)

M40. Something of your own runs within five minutes of installing, without learning a colour code or a YAML key first, and
everything for people who like to dig is still there. Nothing to change in your files. Still an open beta.

**The first five minutes**
- Weditor asks a new server **What do you want to do?**: welcome new players, send them to a server, share a link, announce
  something, warn before a restart, or give staff a private chat. Each opens the questions of one preset. The page is also
  beside the list while nothing is open.
- After **Save**, a panel says what happens from now on: who gets the welcome, when a trigger runs next, or which permission
  a player needs.
- The console ends its start with one sentence that says where to begin, until the server has something of its own.
- **A new server** gets one command, `/showcase`, and no trigger. The switched-off examples of before are presets now. Your
  files are not touched.

**The Overview**
- Weditor opens with an **Overview**: what needs attention, how many players are on which server, what the clock starts next,
  and which triggers ran or failed. It follows by itself while it is open, and takes the place of *Check-up*.
- A trigger whose runs failed is named with the reason, there and by `/vc check`, until you change it or it has run well for
  a day. A file that could not be read is named there too, not only in the console.

**See it at once**
- **Show me** on every command and trigger plays what a player would see and hear, in game, for you alone: messages, titles,
  action bars, boss bars, sounds and the waits between them. It also plays changes you have not saved.
- Nothing else happens. Commands, moves and other triggers are left out and listed, and nothing is counted.
- From a console link you choose which online player sees it. In chat: `/vc editor play <command|trigger> <name>`.

**Text without codes**
- Every message field in Weditor has tools: colours, blends, bold and the like, links, a text on hover, and **Insert** for
  placeholders, named by what they mean and with an example. They work on the words you select, or on the whole text, and
  Undo takes a change back.
- A text with & codes can be changed to tags with one press. It looks the same.

**Simple first**
- A command or a trigger shows the parts it uses. The others wait under **More options** at the end, each with one line that
  says when you would want it. *Always show every part* keeps the page as it was before.
- **Form | YAML**, at the top of *What it does*, shows the text of a command or a trigger as it stands in its file, with your
  unsaved changes. **Edit** lets you type it there: your comments and layout are kept, a mistake is shown with its line, and
  it goes through your draft like any other change.
- **Review changes** has no buttons of its own any more. **Save** in the bar below it saves what you see.

**Everyday jobs**
- **More than one lobby:** a server shortcut and the *Send to a server* action take several servers. Choose which one is tried
  first: the first in the list, the one with the fewest players, or any of them. One that is down or full is passed over.
- **When a server stops** or crashes, its players can move to a lobby with a message instead of being disconnected. A kick or
  a ban is left alone. For those who write YAML: the event `server_stopped` and `%stopped_server%`.
- Two new presets do both: **Lobby command** and **When a server stops**.
- Wherever a server is asked for, the names of your servers stand under the field, one click to add.
- A new Wiki page, **How do I...?**, lists everyday jobs. Click the name of a preset there and answer its questions.

**Fixed**
- A placeholder inside `<gradient>`, `<rainbow>` or `<transition>` was shown to players as `%player_name%`.
- A link whose address holds something like `&b=2` was refused as a mix of codes and tags.
- A text whose only tag was a switched-off style, such as `<!bold>`, was shown with the tag in it.
- A `schedule` with several times in the hour that comes twice when summer time ends ran twice at each of them.
- Four presets told players to use `/rules`, `/vote` or `/lobby`, commands that nobody had made.
- Adding or removing something in a form wrote the whole YAML file anew. Only the definition you changed is touched now.
- On Windows, every new file came with the warning that editing it would need a confirmation. It does not.
- `/vc weditor` did not work in the proxy console when it was typed with its slash.
- After a reload, a page of a certain length did not go back to the place where you were.

**For developers**
- `VisibleAction` marks an action that only shows something. `FieldSpec.playerText()` marks a command field that players read.
  `PlaceholderRegistry.Entry.called(label, sample)` names a placeholder for the **Insert** list.
- Weditor's own addresses: `GET /api/overview` and `/api/overview/live` take the place of `GET /api/checkup`; new are
  `GET /api/show`, `POST /api/{kind}/{name}/show`, `POST /api/show/stop`, and `GET` and `POST /api/{kind}/{name}/yaml`.
  `/api/reference` has `label`, `sample`, `topic`, `formatted`, `suggest`, `options` and `several`.
- In a preset file, a question can ask for `servers`, and `base: ${id}` offers the name of the chosen server.
- New checks: `M40OverviewCheck`, `M40StartCheck`, `M40ShowCheck`, `M40TextCheck`, `M40SimpleCheck`, `M40JobsCheck`, a browser
  check for each part, and the scenarios `overview`, `show` and `stop` of `real-proxy-acceptance.cjs`.

## 1.10.2 — Steady with many players (Release, 2026-12-25)

The first part of M40. VelocityConduit stays steady with a thousand players online and hundreds of thousands who have ever
joined, and Weditor no longer loses what you type. Nothing to change in your files. Still an open beta.

**Your players are kept in a database**
- What the plugin remembers about players (first visit, limits, cooldowns, variables) is now in `state.db`. Before, one text
  file was written as a whole every two seconds. Memory and start-up no longer grow with the number of known players:
  100,000 are there after 0.05 seconds and need about 5 MB.
- The first start moves your players over. `state.json` stays beside the database as a copy, so you can go back to 1.10.1
  and forward again without anybody counting as new.
- **Fixed:** with very many known players (about 200,000 on a proxy with 512 MB) the old file no longer fitted into memory,
  was taken for a damaged one, and everybody counted as new.
- What the plugin notes for itself moved into the database too. The hidden files among your own are gone; backups stay files.
- The jar grows from 2.7 to 7.4 MB, because it carries SQLite for Linux, Windows and macOS. Elsewhere the old file is used.

**A thousand players at once**
- A reminder for everybody never reaches anybody twice, also when the proxy is busy.
- A trigger that hangs, usually in another plugin's placeholder, is named in the log. The others go on without it.
- **Recent runs** keeps 5,000 lines. A reminder for everybody no longer pushes out the trigger that failed this morning.
- Typing a player's name in a command offers only names that begin with it, fifty at most.
- Measured on a real proxy with 300 players at once: [what it costs](docs/M39_COST.md#300-players-at-once).

**Weditor**
- Long lists (players, servers, events, kinds of conditions) have a field to search in. Capitals and accents make no
  difference.
- **Fixed:** the page was drawn again after a save, also under your hands. What you typed next could be lost, a choice from
  an open list went nowhere, a condition you had just added disappeared, and the keyboard focus jumped to the top.
- **Fixed:** a file you imported was refused as changed when the clock went to the next minute between looking at it and
  applying it, also with a code in the console.
- **Fixed:** going to another definition right after typing asked whether to discard it, although it was being saved. A
  setting with a space at its end stayed marked as not saved.
- **Fixed:** on a slow connection the form of one command could appear on the page of another.

**For developers**
- New checks: `M40StateCheck`, `M40PlayersCheck`, `M40NotesCheck`, `web-m40-acceptance.cjs`, and the scenarios `state` and
  `crowd` of `real-proxy-acceptance.cjs`.

## 1.10.1 — What it is for, and what it costs (Release, 2026-12-24)

M39: the README and the Modrinth page now say what VelocityConduit is for, who should use something else, and what it
costs. No new features, and nothing to change in your files. Still an open beta.

**The pages**
- They start with what happens on your network and three reasons to use it, each with a picture from a real proxy.
- **"Is it for you?"** also says when another plugin is the better choice.
- Getting started goes through a preset: **Add**, two or three answers, **Save**.
- The numbers are exact now: 35 events, 24 conditions, 17 actions and 23 presets.

**Measured on a real proxy**
- About 0.7 seconds more start-up time and 10 MB more memory. A join takes 0.5 ms when 10 triggers run and 3 ms when
  100 run. [How it was measured, and what was not](docs/M39_COST.md).

**The Wiki**
- *Overview* opens with what the plugin does. *Connecting* says what happens if the relay is ever gone: your commands and
  triggers go on, and you can still edit with `/vc weditor mode local`, in chat or in the files.

**For developers**
- `real-proxy-acceptance.cjs` has two new scenarios: `pictures` takes the pictures of the pages, `cost` measures.
- `M39bPagesCheck` fails when a number, a preset name, a plugin or a picture on the two pages is no longer true.

## 1.10.0 — Presets, five more plugins and a check-up (Release, 2026-12-24)

M38: presets, new default files, five more plugins, a cooldown for commands and a check-up. Your files are read and written
as before. Still an open beta.

**New: presets**
- **Add**, beside the search in Weditor, starts from one of 23 ready-made presets: a first-join welcome, `/lobby`,
  `/rules`, a restart warning, announcements, a rank-up message… Answer a few questions, see the preview, the YAML and the
  files beside them, and save. **Blank** is still there.
- What a preset makes is switched on when it is saved; a switch adds it switched off. It goes into a new file of its own,
  written all or nothing, with the same validation, console confirmation and rollback as an import.
- **A name in use is caught as you type it**: a definition, an alias, what players type for another command, a file. A
  free one is offered.
- **Save as preset** keeps any command, trigger or whole file, with the triggers it starts, and lets you choose what to
  ask next time. A chain can be used twice: the copies start their own triggers, not each other's.
- Your presets are plain files in `plugins/velocityconduit/presets/`. Download one to share it. **Import YAML** recognises
  a preset and asks whether to keep it or use it now. Replacing or deleting one keeps a backup.
- **In chat and the console:** `/vc editor presets`, `presets use <id> [input=value …]`,
  `presets save <id> from command|trigger <name>` and `presets keep <file>`.
- An answer only fills in a value. It can never add a line, an action or a setting to what is saved.

How to write one: [Preset files](docs/wiki/en/import-export.md#preset-files) in the Wiki.

**New: five more plugins**
- **LibreLogin:** `on: librelogin_auth_success`, with `%auth_method%`.
- **NuVotifier:** `on: nuvotifier_vote` for each vote, with `%vote_player%` and `%vote_site%`. The preset *Vote thank-you*
  uses it.
- **ajQueue:** `%ajqueue_position%`, `%ajqueue_server%`, the condition `ajqueue_queued` and the event `ajqueue_sent`.
- **SayanVanish:** `vanished: false` keeps a "left the network" message quiet about hidden staff, and holds for everyone on
  a server without a vanish plugin. Events: `vanish_started`, `vanish_ended`.
- **TAB:** its texts can show VelocityConduit's placeholders, as `%velocityconduit_var:coins%`.
- Each has its switch in `config.yaml` and was run on a real proxy with the released plugin. PAPIProxyBridge is not
  supported: it answers too late for a placeholder ([why](docs/M38C_PLUGIN_NOTES.md#papiproxybridge-not-taken)).

**New: a cooldown for commands**
- `cooldown: 30s` on any command makes the same player wait between two runs. They are told how long is left, in their
  language. A subcommand has its own cooldown, or none.
- The wait starts when the command runs, not when it is refused for a permission or a wrong argument.
  `velocityconduit.cooldown.bypass` skips it. It is kept over a reload and forgotten at a restart.

**New: a check-up**
- `/vc check`, and the page **Check-up** in Weditor, list what is switched on but cannot work as written, each with its
  reason and a way to open it: a server the proxy does not have (with the nearest name), a plugin that is missing, a chain
  whose next trigger is off. Two triggers that both greet a new player are a suggestion.
- It runs only when you ask, and changes nothing.
- On a phone it is in the bottom bar, beside **Triggers**. **About** has moved from there into the account menu.

The cooldown and the check-up (M38d) were chosen and designed by Claude; the owner decided the rest.

**Changed: what a new installation starts with**
- Two short files instead of 23 demonstrations. Commands: `/showcase`, `/lobby` (also `/hub`), `/discord`,
  `/rules`, and `/alert` for staff. Triggers: a first-join welcome, a server-switch notice, a rules reminder and a restart
  warning. All are switched off except `/showcase`.
- `/showcase` now answers only the player who types it. Before, any player could use it to write to the whole network.
- `config.yaml` lists the switch of every integration (`luckperms`, `bedrock`, `maintenance`…), not only `veloauth`.
- The larger examples are now presets, or on the Wiki's *Worked examples* page.

**If you are upgrading:** your `commands/` and `triggers/` files are not touched. If you still have the old `/showcase` in
`commands/default.yaml`, its message goes to everyone; change its `type` to `message_self` or switch it off.
`config.yaml` gains the new integration lines, all on `auto`, which is what a missing line already meant.

**Fixed**
- On a phone, a short list of commands, triggers or backups no longer ends in a differently coloured page: it is one
  surface down to the bottom bar.
- **Import** refuses a file whose YAML aliases repeat each other many times over. A few lines of such a file could use up
  the proxy's memory. Ordinary anchors and aliases work as before.

## 1.9.1 — A trigger started by its conditions (Release, 2026-12-24)

M37. Your files are read and written as before. Still an open beta.

**New: `on: conditions_met`**, a trigger with no event of its own. It runs when its conditions become true for an online
player.

```yaml
triggers:
  vip-thanks:
    on: conditions_met
    conditions:
      - permission: network.vip
    once: true
    actions:
      - type: message
        message: "<gold>Thank you for supporting us!"
```

- It runs **once each time the conditions become true**, also for a player who joins with them already true, and again
  only after they were false in between. They are looked at about once a second.
- It needs at least one condition and cannot be combined with another event. `once`, `max_times` and `cooldown` work as
  usual.
- In Weditor the event is called **Its conditions become true**; searching for "blank" finds it too. The events that
  cannot stand beside it are locked, and **Only when** stays open until it has a condition.
- To run again and again for as long as conditions are true, use `on: interval` with conditions, as before.

All the details: [the configuration reference](docs/CONFIGURATION_REFERENCE.md).

## 1.9.0 — Weditor redesigned where people work (Release, 2026-12-23)

M36. No YAML, setting or command changes: your files are read and written as before. Still an open beta.

**The detail page**
- A command or trigger opens with its name, its file and where it came from in words, its switch, and one **⋯** menu for
  rename, export and delete. Under it are tabs: **What it does**, **Try it**, **Recent runs** (triggers) and **Links**.
- An action, a console step or a subcommand is one line; click it to edit it in place. **Only when** reads as sentences.
- **One button saves**, and it says what it will do: **Save**, **Get the console code** when the change must be confirmed
  in the console, or disabled with **Fix N problems first**.
- **Commands and Triggers each have their own draft.** Neither blocks the other, and each tab keeps its open definition.
- **On a phone** the list and the definition are two screens, with one way back.

**The other screens**
- Import is a table of definitions, each with its status and what to do with it. **Try it** answers in sentences and
  follows a chain into other files. Sign-in moved from Configs to a panel behind your name.
- Icons keep their size and place on every tab on a scaled Windows screen (125, 150, 175 %).
- Wiki tables show all their columns on a desktop screen.
- When the session ends, an open dialog comes back after you sign in again, with what you typed.

**Fixed**
- Emptying an optional field was never saved.
- In a sequence command, adding a console action could save its text as the command's own, and a Sound action could
  overwrite the command's sound.
- Changing one field of a form could join the lines of a tab list, a resource pack's prompt or a subcommand's message.
- A renamed definition moved to the end of its file.
- Links and the chain map left out the targets of `run_random` and the links from failure lists.
- A dry run could not read the conditions of a chained trigger in another file. The dry run, the flow and the log named
  some actions by their Java class.
- An empty `commands/` or `triggers/` folder offered no way to make the first file.
- The chat editor's help for the fields of an action, and the import's warnings, were always in English.

**For scripts that call the web API:** an item of the import plan has `type`, `command` and `actions` instead of the
English `summary`. Everything else was only added to.

**To build it from source** you need JDK 21 or newer; the README said 17. The jar still runs on Java 17.

What was checked: [docs/M36_ACCEPTANCE.md](docs/M36_ACCEPTANCE.md).

## 1.8.6 — Polished repository: documents, a fresh proxy, evidence (Release, 2026-12-22)

M35a and M35c. Still an open beta: the owner chose to keep it for this release.

- **What has been tried, in one place.** The README and the Wiki's Integrations page have a table: which integrations a
  script proves on a real Velocity proxy (with the plugin version), which a person has tried (VeloAuth and LuckPerms, by
  the owner), and which nobody has tried yet.
- **Tell us when you try one.** A new issue template, "I tried an integration", asks for the versions and what happened.
- **A quieter console.** `/vc reload` no longer prints "Registering commands..." and "Successfully registered N
  commands!" before its summary line; failures are still printed. The start-up hint names `/velocityconduit weditor`.
  `/vc weditor status` shows `url=` only while the listener listens; through the relay nothing answers there.
- **The documents are right.** The README named 1.8.3 as the current version; it names the release now, and a new check
  (`ReleaseVersionCheck`) and the release workflow fail when the README, `pom.xml`, the plugin and this file disagree.
  The API and Modrinth guides no longer name old versions. `MILESTONE.md` is gone (it was history). A new check
  (`M35aReferencesCheck`) builds the real `/velocityconduit` command tree and fails when a document names a command or a
  setting that does not exist; none did.
- **The real-proxy script** matches today's start-up and reload messages again, and runs LimboAuth on Velocity 4.4.1
  (the newest LimboAPI refuses 4.3.1). All nine scenarios pass on 1.8.6, each plugin at its newest version.
- **Kept on purpose:** `relay.2c2tmc.io.vn` and `wiki.2c2tmc.io.vn` are temporary addresses and say so; no Hangar page
  yet.

## 1.8.5 — Polishing the repository: for contributors (Release, 2026-12-21)

M35b. Nothing changes for a server owner: no command, setting, message or file format. (`1.8.4` was tagged first, but the
regression suite failed on Linux, so it was never published: the generated map of the checks listed two files in a
different order there. This release carries the fix.)

- **The check suite passes on Windows.** `M15aCheck` and `M15bCheck` skip the cases that need a symbolic link when
  Windows will not create one, and say so. `run.ps1` runs every check to the end and prints one list of what failed.
- **A map of the checks.** [tools/check/README.md](tools/check/README.md) says in one line what each of the 128 check
  programs proves. It is generated from each program's header; `ChecksMapCheck` fails when a header is missing or the
  page is out of date.
- **The repository keeps itself up to date.** Dependabot proposes Maven and GitHub Actions updates weekly (grouped, at
  most three pull requests open); the CI Actions are pinned by commit SHA. `LinkCheck` fails when a relative link or a
  link to a heading in the live documents leads nowhere.
- **No warnings.** The build runs with `-Werror`, and each `@SuppressWarnings` says why on its own line
  (`WarningsCheck`).
- **`WebServer` is smaller.** The definition and file routes moved to `DefinitionRoutes`, as a pure move (the export,
  import and backup routes went the same way earlier). The other large files were read and stay; the reasons are in
  [docs/M35_ACCEPTANCE.md](docs/M35_ACCEPTANCE.md).
- **Found:** on Windows Java cannot give a file a stable identity, so a file the editor creates is not recorded as
  editor-owned there; it stays manual, which is the safe side. Noted for the owner to decide.

## 1.8.3 — Polishing: every day (Release, 2026-12-21)

M34b, Polishing: every day.

- **`/vc reload` says what it changed.** `Nothing changed: still 3 commands and 2 triggers.`, or `Reloaded 3 commands and
  2 triggers: 1 command added, 1 trigger changed.` It compares each definition's content with the last load, so moving a
  definition to another file or editing a comment does not count.
- **Counts read right in the editors too.** The summaries of a list in the chat editor and Weditor (`1 action(s)`,
  `3 field(s)`) are `1 action`, `3 fields`, and in Vietnamese in a Vietnamese session.
- **A very long message no longer fills the console.** The editor's `diff` cuts a line at 160 characters; Weditor's
  Review has the exact diff.
- **Weditor: the error and offline state text had too little contrast** on the dark theme (3.6:1). It is readable now.
- **One word for one thing, in both languages.** The panel is `Review & apply` everywhere. In Vietnamese: one tone-mark
  style (`xoá`, `hoà`, `huỷ`, `tuỳ`), `định nghĩa` for a definition in the Wiki as in Weditor, `file`, `tải lại`, `lần
  chạy`, `server` for a Minecraft server and `máy chủ` for the machine that runs the proxy. The list is in
  [docs/GLOSSARY.md](docs/GLOSSARY.md); `M34bGlossaryCheck` fails on a second word.
- New checks: `M34bGlossaryCheck`, `M34bReloadCheck`, and `web-polish-sweep.cjs` (every Weditor screen at three widths,
  in both themes and both languages, with axe-core and a keyboard-only pass). `M34bReloadSize` measures a reload with
  2,000 definitions. Results in `docs/M34_ACCEPTANCE.md`.

## 1.8.2 — Polished: the bad day, and one definition at a time (Release, 2026-12-21)

M34c, Polished: the bad day. Plus renaming and deleting one definition in the Weditor.

- **Weditor: rename or delete one definition.** Select a definition and use **Rename** or **Delete** beside its enable
  switch. Before, only a whole file could be renamed or deleted in the browser; one definition could only be changed
  with `editor rename` / `editor delete` in the chat. Both stage a draft like every other edit: the draft bar shows the
  change, and nothing is written until you Review and Save (the file is backed up first). A command's `command:` text
  follows its new name, in the browser and in the chat, so the loader no longer warns that the text starts with the old
  name. Anything else that names the old definition (a trigger's `then`, for example) is still yours to change.
- **An unreadable `config.yaml` is one clear error.** It says where the parser stopped (`line 1, column 11`), that the
  built-in defaults are used meanwhile, that the file is left as it is, and what to do. The web editor's start-up line no
  longer says "Disabled in config.yaml" when the file could not be read at all.
- **A command name that another plugin has is announced.** A definition named `server` (or one with an alias another
  plugin uses) replaces that command; the log now says so. Before, a reload then removed it for good until a restart.
- **A reload no longer leaves a gap.** A command that is still defined is registered over the old one; only the commands
  that are gone are unregistered.
- **Weditor: a file with one definition is a file row again.** It was merged into a single row beside the other files,
  which looked like it belonged to the group above and hid the file's origin, rename and delete. Every file now has its
  own row with its definitions under it.
- The editor's flow preview showed `usage: //name` for a command written with its slash.
- The Wiki's overview says what happens when you update, go back to an older version, or remove the plugin.
- `docs/M34_ACCEPTANCE.md` lists each failure that was provoked on a real proxy and what it printed.

## 1.8.1 — Polish: the first minutes (Release, 2026-12-21)

M34a, Polish: the first minutes with VelocityConduit.

- **A quieter start-up log.** About 25 lines on a fresh proxy instead of 40. The plugins are two lines (`Installed:` and
  `Not installed:`), the switched-off definitions are one line, and the banner is plain ASCII, so a Windows console that
  is not set to UTF-8 no longer prints it as `?`.
- **`/vc help`.** `/vc help` lists every subcommand you may use and what it is for, and `/vc help [name]` shows how one
  is used. A wrong word (`/vc hlep`) now says which word was wrong, what was probably meant and what works, instead of
  Brigadier's "Incorrect argument for command at position 3". A sender without permission is shown only what they may use.
- **Errors in your YAML say what was meant.** A mistyped trigger, action type, command type, condition or field now
  answers with the near match (`invalid trigger 'joinn' in 'on' (did you mean 'join'?)`) or the short list of what is
  valid; a long list becomes a pointer to the Wiki. A condition written as `type: permission` with `value: vip` says
  to write `permission: vip` on its own list line. A field with the wrong name that stands for a required one
  (`text:` for `message:`) is one message, not an unknown-field warning and a missing-field error.
- **`/vc reload` says each problem once.** The console has the full list in the log; the reload summary no longer
  repeats it there. In game the first five problems are shown, with a pointer to the console log for the rest.
- **Counts read right.** `1 command`, `2 commands` instead of `command(s)`, in English everywhere the plugin counts;
  Vietnamese has one form. Message texts can use `{count:one|other}`.
- The `Then trigger(s)` label in the Weditor is now `Then triggers`.
- The jar now carries VelocityConduit's MIT licence at its root; the bundled BoostedYAML's Apache 2.0 licence moved to
  `META-INF/licenses/` (before, only the library's licence was there).

## 1.8.0 — VeloAuth as published, and the popular proxy plugins (Release, 2026-12-01)

The public API of 1.7.0 is now stable: within `apiVersion()` 1 it only grows (no change was needed to freeze it).

M33: VelocityConduit now reads the popular proxy plugins directly. VeloAuth works as published, and there are
integrations for LuckPerms, Floodgate or Geyser, MiniPlaceholders (both ways), Maintenance, LimboAuth, AuthMeVelocity
and LibertyBans:
- each one is switched off with `integrations.<id>: off`;
- each one is read-only: acting stays a `console_command` with the plugin's own command;
- each one is checked on a real proxy with the real plugin (`tools/check/real-proxy-acceptance.cjs <scenario>`).

- **LibertyBans (M33g).** The proxy events `libertybans_punished` and `libertybans_pardoned`, with `%punish_type%`,
  `%punish_reason%`, `%punish_operator%`, `%punish_duration%` and `%punished_name%`. Read-only, through LibertyBans'
  Omnibus event bus. Checked on a real proxy with LibertyBans 1.1.4 (warn, a timed ban of an offline player, unban).
  LiteBans is not supported yet.

- **LimboAuth and AuthMeVelocity as login sources (M33f).** `limboauth_auth_success` (`login`, `register`, or `session` /
  `premium` when LimboAuth lets the player through without a password) and `authmevelocity_auth_success` (`login`,
  `register`), each once per visit, read from the plugins' own events. nLogin and JPremium could not be checked (no
  public build or API docs to read); they keep `external_auth_success` through `/velocityconduit auth`. Checked on a
  real proxy with LimboAuth 1.1.14 (and LimboAPI 1.2.0, Velocity 4.3.1); AuthMeVelocity 4.3.0 binds, a login through
  AuthMe is still to be tried.

- **Maintenance (M33e).** With kennytv's Maintenance on the proxy: the proxy events `maintenance_changed` and
  `maintenance_server_changed` (`%maintenance_state%` on or off, `%maintenance_server%`), the conditions `maintenance`
  and `maintenance_server` (also in `proxy_conditions`), and `%maintenance_enabled%`, `%maintenance_servers%`. When
  Maintenance cannot be asked, neither true nor false is met. Checked on a real proxy with Maintenance 5.1.1 (Velocity
  4.3.1; Maintenance 5.1 does not load on 3.5.1).

- **MiniPlaceholders, both ways (M33d).** With MiniPlaceholders 3 on the proxy, a message to a player may use any of its
  tags (`<luckperms_prefix>` keeps its colours), resolved for that player; and every `%placeholder%` of VelocityConduit
  is offered to other plugins as the expansion `velocityconduit` (`<velocityconduit_var:coins>`). Values cross as plain
  text both ways; broadcasts, console lines and legacy (`&`) texts leave such tags as written. Checked on a real proxy
  with MiniPlaceholders 3.2.0.

- **Bedrock players (M33c).** With Floodgate or Geyser on the proxy: the conditions `bedrock: true | false` and
  `bedrock_linked`, and `%bedrock_device%`, `%bedrock_input%`, `%bedrock_username%`. Floodgate is preferred; the
  start-up line says which one answers; `integrations.bedrock: off` switches it off. Both publish their API only as
  snapshots, so they are read by reflection (a change shows as incompatible, never a guess). Checked on a real proxy
  with Floodgate 2.2.5 and with Geyser 2.12.1 (a Java player reads as one); a Bedrock client is still to be tried.

- **LuckPerms (M33b).** With LuckPerms on the proxy: `%luckperms_group%`, `%luckperms_prefix%`, `%luckperms_suffix%`
  (as plain text) and `%luckperms_meta:<key>%`; the conditions `luckperms_group` (inherited groups count) and
  `luckperms_permission`; the events `luckperms_group_added` and `luckperms_group_removed` for online players, with
  `%luckperms_changed_group%`. Read-only, from LuckPerms' cache; `integrations.luckperms: off` switches it off.
  Built against LuckPerms' API 5.5 (provided by LuckPerms, never bundled). Checked on a real proxy with
  LuckPerms-Velocity 5.5.71 (`real-proxy-acceptance.cjs luckperms`, 16 checks).

- **VeloAuth as you download it now works (M33a).** VelocityConduit listened for `PlayerAuthenticatedEvent`, which only
  a fork of VeloAuth has, so with the published VeloAuth `veloauth_auth_success` never ran (VeloAuth showed as
  incompatible). VeloAuth lets nobody past its auth server before they log in, so VelocityConduit now follows it there:
  the first time in a visit a player is on another server, they have logged in. `%auth_method%` is `premium`,
  `offline` (a password, a registration or a session) or `bedrock` (Floodgate players VeloAuth lets skip the auth
  server); `auth_method` accepts the two new values. A VeloAuth build with its own event is still read from it.
  `/velocityconduit integrations info veloauth` and the start-up line say which way VeloAuth is followed. Proven on a
  real proxy with VeloAuth 1.6.3 from Modrinth: `tools/check/real-proxy-acceptance.cjs veloauth` (a bot registers and
  logs in; 20 checks).

- **Real-proxy acceptance for the API, as a script.** `tools/check/real-proxy-acceptance.cjs` runs the plugin as built
  and `tools/example-addon` on a real Velocity (downloaded, checksum verified), with NanoLimbo as the backend and a bot
  player: 21 checks, with the example's integration on and then off. It passes on Velocity 3.5.1 and 4.3.1. It is run
  by hand before a release, not in CI (see Contributing).

## 1.7.1 — Switching an integration off works again (Release, 2026-12-01)

`integrations.<id>: off` in `config.yaml` takes effect when the proxy starts, for VeloAuth and for plugins that use the
API. The API itself is unchanged: plugins built against 1.7.0 keep working.

- **`integrations.<id>: off` now works from start-up.** `config.yaml` was first read after the integrations were
  discovered, so at start-up every integration ran as `auto` whatever it said: switching off VeloAuth, or a plugin that
  uses the API, did nothing until it was noticed as a difference on `/velocityconduit integrations check`. The
  `integrations` section is now read before discovery. Found by the first run of `tools/example-addon` on a real proxy
  (Velocity 3.5.1), which now passes: the plugin's action, event, placeholder and condition work for a joining player,
  and with `integrations.conduit_example: off` nothing is greeted, the placeholder is empty and `on_failure` shows
  "ConduitExample is not active".

## 1.7.0 — A public API for other plugins (Release, 2026-12-01)

Other Velocity plugins can build on VelocityConduit: read what is loaded, start the triggers you mark `external: true`,
keep their own player variables, hear what happens, and add events, placeholders, conditions and actions that appear
in both editors and the Wiki like the built-in ones. You stay in control: each such plugin is listed as an integration
and can be switched off, and its actions are always privileged. The API is experimental until 1.8.0. Nothing changes
for a server without such plugins.

- **Open beta, and on Modrinth.** VelocityConduit is published on Modrinth as an open beta: each release goes there
  in the beta channel, and the README and the Modrinth page say so. Please report anything odd.
- **The first part of a public API for other plugins** (M32a, experimental). Another Velocity plugin can reach
  VelocityConduit through `ConduitProvider.get()` and read the loaded commands and triggers, the integrations and the
  recent run history; `ConduitReadyEvent` says when the definitions are loaded. Each release also attaches
  `velocity-conduit-<version>-api.jar` and its sources, to build against (provided scope, never shaded).
- **Other plugins can act where you let them** (M32b, experimental). A trigger that listens to `chain` and says
  `external: true` (**Other plugins may start it** in both editors) may be started by another plugin for an online
  player; its conditions, `once`, `max_times` and cooldown still apply, at most 20 runs a second per plugin, and Recent
  runs and `/velocityconduit history` name the plugin. Such a plugin may also clear a player's counters of that trigger,
  of no other. Without `external: true` nothing changes. A plugin can read every player variable and keep up to 16 of
  its own per player (named after it, such as `quests_plus_stage`), beside the 32 `set_var` uses; they show as plain
  text. Plugins can also hear each trigger decision, each use of a command and each reload.
- **Other plugins can add events, placeholders and conditions** (M32c, experimental). A plugin registers them while
  the proxy starts, named after it (`on: quests_plus_quest_done`, `%quests_plus_level%`, `- quests_plus_has_quest:
  dragon`); they appear in both editors under the plugin's name, in the Wiki's reference with the plugin's example, and
  work like the built-in ones. Each such plugin is listed in `/velocityconduit integrations` and Weditor's Configs tab,
  can be switched off with `integrations.<name>: off`, and is switched off by itself after too many errors or slow
  answers (more than 50 ms) until `integrations check`. While it is off your definitions still load; its events never
  fire, its conditions are not met, its placeholders are empty, and it starts no trigger and writes no variable. Its
  values are always plain text, and a console command refuses one that holds a space. Its vocabulary
  exists only while it is installed: after removing the plugin, a trigger that uses its event or condition no longer
  loads.
- **Other plugins can add actions** (M32d, experimental), written `- type: quests_plus_give_points` with the fields
  the plugin declares. Every action from another plugin is **privileged**, like `console_command`: saving a definition
  that uses one needs `velocityconduit.editor.privileged` and, from Weditor, the console confirmation. Previews and dry
  runs show it as not simulated. A failure it reports runs `on_failure` with its reason; an error runs `on_error`; while
  the plugin is off the action fails and says so.
- **A guide for plugin developers** (M32e): [docs/API.md](docs/API.md) and a Wiki page, *Plugins that build on it*,
  for the owner of the proxy. Each release also attaches the API's Javadoc, and JitPack builds the API from a release
  tag (`com.github.AnyaChann:VelocityConduit:<tag>:api`). A small example plugin, `tools/example-addon`, shows every
  part; the regression suite compiles it against the API alone and runs it with the plugin.
- **VelocityConduit starts at the end of the proxy's start-up** instead of in the middle of the other plugins (so they
  can register with it first). Its start-up lines print after theirs, and the integrations are looked for once every
  other plugin has started. Players see no difference: the proxy accepts connections only after all of it.

## 1.6.1 — Dry runs that read plainly (Release, 2026-11-29)

The dry runs of commands and triggers explain themselves: why a line does not fit, which fact is still to assume, and whose permissions are assumed. Typing into a dry run no longer counts as unsaved input.

- **A command's dry run reads more plainly.** A line that does not fit says why in words (what is still missing, what
  is left over, which subcommands there are) instead of the parser's "Unknown command at position 15". The player
  field is who types the line, apart from the line's own arguments, and their permissions are a choice: every
  permission (the default, to see what the command does), none, or a list (`permission all` in chat). The result says
  "the command as saved", not "the trigger", and a step marked "not simulated" no longer repeats it in its text.
- **A trigger's dry run is easier to use.** Its permissions are a choice too, an ordinary player (no permissions) at
  first, so a permission condition has an answer instead of "cannot tell". A `first_join` event counts as a first
  visit without ticking it again. The login method, the online count and the first visit are folded under **More
  facts**. When a result cannot tell, it names what is still to assume (the server, the permissions...) or what a dry
  run cannot assume at all (the time, a random draw, a variable).
- The Wiki's **Dry run** section is a step-by-step guide: a trigger, a command, what each mark in the result means,
  and the chat syntax.
- Fixed: typing into a dry run counted as unsaved draft input: leaving the definition asked to discard it, and the
  first keystroke closed an open review.

## 1.6.0 — A dry run for commands (Release, 2026-11-29)

Commands get a dry run: type what a player would type and see what happens, nothing runs. A command whose last parameter is optional can now be used without it.

- **Dry run for commands.** Beside each command in Weditor, and from chat with
  `/velocityconduit editor dryrun … line /<command> …`: type what a player would type, and optionally who, on which
  server and with which permissions. The line is read by the very command tree the proxy registers, so the dry run
  shows which arguments it gets (or why it does not fit), which subcommand it reaches, whether the permission is held,
  and what it would do with the typed values filled in. Console and backend commands are listed but not simulated, and a
  console value with a space is refused as the proxy refuses it. Nothing runs.
- Fixed: a command whose last parameter is optional, after a required one (`/warp [target:word] [note:greedy_string?]`),
  could not be used without that last value: `/warp lobby` was "unknown or incomplete". It now runs with the optional
  value left empty. (The dry run above found it.)
- **With reduced motion, Weditor's screens appear without their entrance animation** (the rise, pop and fade, and the
  draft bar sliding in) instead of a shortened one. Shortened, a slow machine could still paint its first frame: the
  Wiki 6px low or a dialog transparent for a moment. The check of the Wiki's page list also waits for any animation to
  finish before it measures.

## 1.5.4 — Chat and Weditor in step (Release, 2026-11-29)

Chat and Weditor can do the same things again: what was only in one of them is now in both.

- **YAML files from chat and the console.** `/velocityconduit editor files commands|triggers` lists the files with
  their origin and how many definitions each holds; `file create`, `file rename` and `file delete` change them, and
  `new <kind> <name> <file>` adds a definition inside a chosen file. The rules are Weditor's: renaming a default or
  hand-written file asks first, deleting always asks, a default or hand-written file is deleted only from the console,
  and a file changed after the question is refused instead of replaced.
- **Pin backups from chat**: `/velocityconduit editor backups pin <id>` and `unpin <id>`; a pinned version shows ★.
- **Test a trigger's conditions from chat**: `/velocityconduit editor trigger <name> condition test [player]` checks
  them against an online player, `… proxy test` the proxy conditions against the online count. Your open draft of that
  trigger is used first. Nothing runs.
- **Report a bug from `/velocityconduit info`**: a [Report a bug] button opens a new issue with the versions filled in
  (the console prints the link).
- **Dry run in Weditor**: a **Dry run** section beside each trigger. Assume an event, a player, a server, permissions,
  a login method, the online count or a first visit, and see whether it would run, each check, and the actions that
  would run. It uses your unsaved changes to that trigger when there are some. Nothing runs or is sent.
- **One player's runs in Weditor**: a player's name in **Recent runs** opens their runs across every trigger. With the
  edit permission you can clear that player's counters for the trigger there (`once`, `max_times`, the cooldown), as
  `/velocityconduit state reset` does, after a confirmation.
- The parity matrix (`docs/M13F_PARITY_MATRIX.md`) lists the operations added since M17 and what stays in one of the
  two on purpose; `M30ParityCheck` (110 checks) covers the new chat and web routes.

## 1.5.3 — A faster regression suite (Release, 2026-11-28)

The regression suite, which gates every release, takes about 4 minutes instead of 17. Nothing in the plugin changed.

- **The regression suite runs in about a quarter of the time** (17 minutes to about 4 in CI). CI runs it as five parts side by side (the Java and
  runtime checks, the longest browser check, the other browser checks, and the plugin on the oldest and on the newest
  Velocity), `run.sh` runs the Java checks several at a time, and the longest check, the editor/parser parity sweep
  over every event combination, uses every core. Nothing is checked less: the sweep still covers every combination and
  gives the same counts. `run.sh` can run some parts only (`VC_STEPS`), see CONTRIBUTING.md.

## 1.5.2 — Steadier Wiki page list (Release, 2026-11-28)

The Wiki's page list no longer opens by itself, the top bar is measured right after a language switch, and the logo and README screenshots have slightly rounded corners.

- **The Wiki's page list no longer stays open on its own.** Folded behind **Pages** (in the floating Wiki and on a
  phone), it stayed open after a reload, after reopening the window or after an "In the Wiki" link, which looked like a
  stuck menu. It now starts folded whenever the Wiki is drawn or a page is opened, and opens only from **Pages**.
- **Switching the language measures the top bar at once**, so the Explorer and the Wiki's page list sit right under it
  even when the new labels change its height (they wrap in Vietnamese with some fonts). It used to wait for the next
  resize notice, and CI caught the page list a few pixels low.
- The README's Weditor screenshots show the new logo and colours, with slightly rounded corners; the logo's navy ground has slightly rounded corners too.

## 1.5.1 — A logo, and Weditor in its colours (Release, 2026-11-28)

VelocityConduit has a logo, and Weditor, the public Wiki and the relay's page take its colours.

- **VelocityConduit has a logo**: the letters V and C drawn as circuit traces, cyan to green on navy. It is in
  Weditor's top bar and About tab, the favicon of Weditor, the public Wiki and the relay's page, on the relay's page
  itself, and at the top of the README. The files are `docs/images/logo.svg` and `docs/images/logo-512.png`; the checks
  keep every embedded copy identical to the SVG.
- **Weditor takes the logo's colours.** The accent is the logo's cyan (buttons, links, the chosen row, focus rings) and
  the flow colour its green (the line under the top bar, the steps of a trigger), in both themes; the dark theme's
  ground is the logo's navy. Primary buttons in the dark theme have navy text on cyan. Every text still measures APCA
  Lc 60 or more in both themes.

## 1.5.0 — The Wiki beside the editor (Release, 2026-11-28)

The Wiki opens in a floating window over Weditor, so a page can be read next to the command or trigger it explains.

- **A floating Wiki beside the editor** (M29). The book button in the top bar, or F1, opens the Wiki in a window over
  Weditor, so a page can be read next to the command or trigger it explains. Every "In the Wiki" link opens there, at its
  entry, instead of leaving the editor. Drag its title bar (or use its move button and the arrow keys) to move it, its
  corner to resize it; minimize it to its title bar, close it with Esc. It keeps its place, size and page for the tab,
  even after a reload. "Open in the Wiki tab" shows the same page full size. On a phone it is a full-screen sheet.
- **A long line of code in the Wiki can be scrolled with the keyboard**, like a wide table.

## 1.4.5 — A tidier folded Explorer (Release, 2026-11-27)

The folded Explorer keeps only the button that opens it again.

- **The folded Explorer no longer repeats Commands / Triggers.** Folded to its slim rail, it keeps only the button that
  opens it again; the navigation rail beside it already switches between Commands and Triggers.

## 1.4.4 — Report a bug from Weditor (Release, 2026-11-27)

The About tab can open a bug report with your versions already filled in.

- **Report a bug from the About tab.** **Report on GitHub** opens a new issue from the project's bug template with the
  plugin, Velocity and Java versions, the connection (relay or listener), the interface language and the browser already
  filled in; nothing is sent until you submit it there. **Copy the report** copies the same report for another channel.

## 1.4.3 — A public Wiki, and your sign-in in Configs (Release, 2026-11-27)

The Wiki can be read without a proxy, on its own site that the relay links to; the Configs tab shows who is signed in and for how long; the Vietnamese Wiki reads naturally.

- **A public Wiki, linked from the relay** (M28, experimental). The Wiki can now be read without signing in to a proxy:
  `wiki-site/` builds it as plain static files (every page in English and Vietnamese, the reference pages and the
  step-by-step guides from the plugin itself) that any web server can host. The relay's `/wiki` leads there
  (`/wiki/<page>` and `/wiki/<lang>/<page>` open one page), and the relay's own page links to it. The Wiki is its own
  site, never the relay's origin. The step-by-step guides now say `/velocityconduit weditor` instead of `weditor start`.
- **A trigger's event chip turns its arrow** when its list opens and closes, like the command type picker. It used to
  appear already turned.
- **The Configs tab opens with your sign-in.** A read-only **Sign-in** section shows who is signed in (the console, or a player with their UUID), what they may do, whether the page came through the relay or this proxy's listener, when the session started, when it ends if left idle and the 8-hour limit. **+15 minutes** extends the session and **Sign out** ends it. The **Web editor connection & security** group now also shows `editor.web.mode` and the relay in use.
- **Vietnamese Wiki**: every page reworded to read naturally and to use the same words as the Vietnamese interface (Cấu hình, trình chỉnh sửa, Luồng, Tích hợp…).

## 1.4.2 — Weditor opens through the relay (Release, 2026-11-27)

`/velocityconduit weditor` alone now opens Weditor through the relay, with no port to open; `weditor mode local` keeps the old way.

- **`/velocityconduit weditor` opens Weditor through the relay by default**, so there is nothing to forward or open. `/velocityconduit weditor mode local` opens the listener on this machine instead, `weditor mode` says which way is in use, and `editor.web.mode: local` makes the old way the default again (an upgraded `config.yaml` gets `mode: relay` with its comment). If the relay cannot be reached, the command says why and names `weditor mode local`; it never opens a port on its own. `weditor start` and `weditor relay` still work.
- **A language file may be up to 1 MiB** (it was 256 KiB): the bundled Vietnamese file had grown to the old limit, where it would have been skipped.

## 1.4.1 — The project's relay (Release, 2026-11-27)

Weditor opens without a port with no setting at all: the project's relay is online and is the default. The Vietnamese texts read more naturally.

- **`/velocityconduit weditor relay` works without a setting**: the project's relay (`https://relay.2c2tmc.io.vn`) is now the default for `editor.web.relay.url`. Your own relay still takes precedence when you set one. The relay is still experimental.
- **Vietnamese**: 172 texts reworded to read naturally.

## 1.4.0 — Settings follow upgrades (Release, 2026-11-27)

`config.yaml` now takes in the settings each new version adds, a player can no longer slip arguments into a console command, a command's `sequence` can run commands, and Weditor can be opened without a port (experimental).

### Commands

- **A command's `sequence` can run commands.** `console_command` and `player_command` now work in a typed command's actions, between messages, titles and delays, not only in triggers. A sequence with a `console_command` needs the console confirmation to save, like a trigger with one, and a player's argument cannot add arguments to the console command (see Security).

### Settings follow upgrades

- **`config.yaml` is brought up to date when the plugin starts.** Settings a new version adds are written into your file with their comments, at the right place and in your indentation; renamed settings get their new name. Your values, comments and own keys are never changed, the old file is kept in Backups first, and the console lists what was added. Before, an upgraded proxy never saw new settings in its file, and Weditor's Configs tab could not edit them.

### Security

- **A player can no longer add arguments to a console command.** In a `console_command` or a console `to-run` step, a value from a player that holds a space (a `string` parameter, `%command_args%`, the client brand, a player variable…) is refused, and the action fails with the reason. Free text still works with a `greedy_string` parameter at the end, such as `say %message%`. Loading and Weditor warn about a template that would refuse.
- **What a player types is put in as it is.** A `%placeholder%` inside an argument or a variable is no longer expanded, and control characters are dropped.
- **Weditor sends stricter headers**: `Permissions-Policy`, `Cross-Origin-Opener-Policy`, `Cross-Origin-Resource-Policy`, and `Strict-Transport-Security` over the public https address.

### Weditor without a port (experimental)

- **`/velocityconduit weditor relay` opens Weditor with nothing listening on the proxy**, for a hosting panel or a home connection where you cannot open or forward a port. The proxy connects out to a relay and the link opens the relay's page, the way LuckPerms opens its editor.
- **The relay cannot read or change anything.** The page and every change are encrypted end to end (AES-256-GCM) with a key that is only in the link after `#`, which a browser never sends; an altered, replayed or misdirected frame is refused.
- **It is the same Weditor.** Its page still comes from your proxy, so it always matches the plugin version; sign-in, the session clock, drafts and console confirmations work as on a local link, and a reload keeps you signed in in that tab.
- Settings under `editor.web.relay`: `enabled` (on by default) and `url` (your own relay, or empty for the project's). `weditor status` shows `listener=` and `relay=`, and `weditor check` says whether the relay can be used.
- The relay's source is in `relay/` (a Cloudflare Worker), with deploy steps in `relay/README.md`. The checks run the real Weditor page in Chromium through a local copy of it.

## 1.3.1 — Runs on Velocity 3.3.0 (Release, 2026-11-26)

VelocityConduit now runs on Velocity 3.3.0 as well as 3.4.0 and newer. It was checked on Velocity 3.3.0, 3.4.0, 3.5.1, 4.0.0, 4.1.1, 4.2.0 and 4.3.1, and every change is now checked on 3.3.0, 3.4.0 and 4.3.1.

### Velocity versions

- **Velocity 3.3.0 is supported**, as well as 3.4.0 and newer up to 4.3.1. On 3.3.0, `proxy_shutdown` triggers do not run (the event arrived in 3.4.0), and a command trigger with `cancel: true` lets the command run, because 3.3.0 does not say whether it is signed; the console says so. `proxy_reload` triggers used to be lost on 3.3.0 together with `proxy_shutdown`; they now run.
- The regression suite runs the built plugin on Velocity 3.3.0 and 4.3.1 as well as on 3.4.0, so an API that is missing on the oldest or changed on the newest is caught before a release. Velocity 4.x is built for Java 25, so the suite and CI now run on JDK 25; the plugin itself still runs on Java 17.

## 1.3.0 — Save in one step (Release, 2026-11-25)

Saving in Weditor takes one click or `Ctrl+S`, switching a command or trigger with console actions on or off shows its console confirmation straight away, and switching things on and off no longer fills the backups.

### Backups

- **Switching commands and triggers on and off no longer floods the backups.** Each switch used to take a backup, so a few dozen switches pushed the backups of real edits out of `max-per-file`. Now a run of switches shares one backup, the state before the first of them: when the file differs from its newest backup only in `enabled:` lines, no new one is taken. A real edit still backs up as always, and a rejected reload still restores the file exactly.

### Saving in Weditor

- **Save in one step.** The draft bar has a **Save** button, and `Ctrl+S` (`⌘S`) does the same from anywhere, even from inside a field: what you just typed is sent first. Before, every save went through Review & apply and then Confirm & apply. **Review changes** still shows the validation and the exact diff when you want to look.
- A draft with errors is not saved: the review opens with the errors listed. Warnings do not stop a save; the message names them.
- **Editing another command or trigger no longer fails.** While one has unsaved changes, Weditor asks: **Save and continue**, **Discard and continue** or **Stay**, and then makes the edit you just did.
- **A language switch applies everywhere at once.** The console confirmation, the open Review and the Backups page used to stay in the old language, and the open command or trigger was not redrawn while something typed was waiting. Now all of them are redrawn, and text typed in a form, the action being edited included, is kept.
- **Fewer pop-ups.** Warnings are marked on their field instead of popping up, the Review panel does not repeat its own list as pop-ups, and the messages after creating or saving are shorter.
- **On a phone, Commands and Triggers stand out in the middle of the bottom tab bar**, flanked by Configs and Backups on the left and Wiki and About on the right. Their icons sit on a tile, filled while that list is open. The rail on a wider screen is unchanged.

### Enable switch and console actions

- **The Enabled switch of a command or trigger with console or backend actions now shows the console confirmation straight away.** Before, switching one on was refused with a message pointing to a chat command, and Weditor has no field to do it otherwise. Now the switch makes the change a draft and shows `/velocityconduit weditor apply <code> confirm`, the same as saving any other change with such actions. `/velocityconduit editor enable|disable` in chat asks for the usual two confirmations.
- **Switching such a definition off needs the same confirmation.** Before, only switching it on did.
- A definition without console or backend actions is still switched at once.
- **Every console command Weditor hands you has a "Copy without /" button**, for consoles that do not take the slash (a hosting panel's, for example): the apply confirmation, a backup restore, an import, and the sign-in screen's `/velocityconduit weditor`.

### Wiki

- **A command in the Wiki can be copied without its slash.** Each `/velocityconduit …` and `/vc …` command in a page has a small copy button that copies it as `velocityconduit …`, ready for the console. In game, press `/` and paste.
- The Wiki search looks and works like the other search boxes: a magnifier, a `/` hint, and pressing `/` focuses it.
- The Wiki's **Copy** buttons also work when Weditor is opened over plain http, where the browser's clipboard API is not available.

## 1.2.0 — Open Weditor from wherever the proxy runs (Release, 2026-11-24)

The first stable release of 1.2: everything in the 1.2.0 pre-releases below, and Weditor can now be opened from wherever the proxy runs. From now on, versions are plain release numbers: 1.2.1 for fixes, 1.3.0 for new features.

### Open Weditor from wherever the proxy runs

- **An SSH or Docker port forward can use any local port.** `ssh -L 8080:127.0.0.1:38123` used to end in "unexpected Host header". A loopback address with any port is now served, and signed-in calls are accepted only from that same page, so another page on your machine still cannot use the session.
- **A home network or a VPN works without a domain.** `allow-lan-http: true` with `bind: 0.0.0.0` no longer needs an https `public-base-url`. The printed link uses this machine's private address instead of `localhost`. The new `editor.web.lan-hosts` adds names such as `mypc.local` or a Tailscale MagicDNS name. Only private addresses are accepted on this path, never the server's public one.
- **Hosting panels (Pterodactyl, Pelican and the like) are supported.** Set `port` to a port the panel gives you, `public-base-url` to `http://IP:PORT`, and the new `editor.web.allow-insecure-http: true`. Before, there was no way to open Weditor there.
- **Plain http is always visible.** When the address is plain http to another machine, the console warns at start, the link in chat has a note, `weditor check` shows a warning, and Weditor shows **Not encrypted** in its top bar.
- `weditor check` explains SSH with any port, the LAN and VPN option, and the hosting panel steps. On the LAN path it lists the other addresses that work. The Wiki page *Connecting* has a table for each kind of hosting.

## 1.2.0-beta.12 — Back navigation, About tab and a calmer Weditor (Pre-release, 2026-11-24)

The last pre-release of 1.2.0. From the next version on, versions are plain release numbers: 1.2.0, then 1.2.1 for fixes and 1.3.0 for new features.

### About tab

- **Weditor has an About tab**, under the Wiki: what VelocityConduit is, its version (marked pre-release or release), the Velocity and Java versions it runs on, a **Copy for a bug report** button that copies those three in one line, links to the Wiki, the releases and the project page, and the credits.

### A useful debug command

- **`/velocityconduit debug on` shows what VelocityConduit decides, live.** Each trigger decision as it is made (ran, or skipped / failed / stopped and why: the same reasons as `/velocityconduit history`), each command run with who ran it and with which arguments, and each action of a command that fails, with the reason. Before, it only logged a few steps of the chat editor, in English.
- **Watch one thing:** `debug on player <name>`, `trigger <name>` or `command <name>` (names are suggested), so a busy server does not flood the console.
- The lines also go to the admin who turned it on, in chat and in their language. Debug switches itself off after 30 minutes, so it is never left on by accident; `/velocityconduit debug` says what it watches and for how long.

### Back and forward in Weditor

- **Back returns to the previous screen instead of leaving Weditor.** Every screen you open (a command or trigger, the Commands or Triggers list, Configs, Backups and the file open there, a Wiki page) is a step in the browser's history, so the browser's Back and Forward buttons, a phone's back gesture and a mouse's back button move between them. Each screen comes back where it was scrolled.
- A **Back** button at the left of the top bar does the same. It shows when there is a screen to go back to and says which one ("Back to Commands / welcome").
- With text typed but not yet saved to the draft, Back asks first, as the tabs do. **Keep editing** stays on the screen with the text.
- After a reload, Back and Forward still work, and the page comes back exactly where it was scrolled (on a desktop, a far-down position used to come back short).

### The shipped examples, and the event picker

- **The example files are written the way the editor writes them.** On a new server, `commands/default.yaml` and `triggers/default.yaml` are now in the editor's own format (block lists, the editor's quoting and indentation). The first change made in Weditor or the chat editor changes only the lines it edits; before, it rewrote the whole file, so Review & apply and the backups showed every line as changed (adding one action changed about 70 lines of the commands file and 210 of the triggers file). The examples themselves are the same. A server that already has these files keeps them.
- **A command's type is picked like a trigger's events.** The type is a chip with its name ("Reply to the player", "Broadcast"); it opens a list of every type, each with an icon, one sentence on what it does and its Wiki entry. A pick changes the type at once, as the dropdown did.
- **Add command and Add trigger open in a floating dialog**, like creating a file, instead of replacing the open definition. A name that is taken keeps the dialog open with the field marked; Back returns from the new definition to the one you had open.
- In the event list, an event's Wiki link is a book icon in the corner of its row. As text it took a line of its own on hover, and the row grew under the pointer.
- **Events that cannot be combined with the choice** are hidden behind a bar right under the search box, with a lock, the reason and a **Show them (N)** button. The small "Show" link at the end of the list was easy to miss.
- For developers: the dev mock server's `default.yaml` files are now the shipped examples, read from the same two files, so the mock shows what a new server shows (the Chain map of the "welcome journey" included).

### Light theme (M21)

- Weditor has a light theme (GitHub Light colours). It follows the system's light or dark setting by default; the new button beside the language picker switches between **Automatic**, **Light** and **Dark**, and a choice is remembered in this browser.
- Both themes read more clearly, measured with APCA (the contrast method proposed for WCAG 3, which asks more of small text and of dark themes than WCAG 2): every text on the main screens is at least Lc 60 in both themes, placeholders and disabled text at least Lc 30, and no text is smaller than 11px. In Dark, secondary and coloured text (links, ok / warning / error words, the Explorer's types) is brighter, the cards stand apart from the page, and primary buttons are white on a deeper blue. See `docs/M23_APCA_PALETTE_AND_ICONS.md`.
- Action buttons that had only a word now carry an icon: Add step / subcommand / action, Refresh, Test, Close, Confirm & apply, Review & apply in Configs, In the Wiki, and the Commands / Triggers switch in Backups.
- On a phone, the draft bar sits exactly on the bottom tab bar (it could leave a half-pixel gap).
- **On a phone, every screen scrolls to its end.** The bottom tab bar covered the last 58px of every screen (the end of a command, a trigger, Configs and the Wiki), so the last stage or setting could not be reached. Since M19e the page reserved room only for the draft bar: the rule that adds the tab bar was overridden by a later one.
- On a phone, the thin line under the top bar stays under the top bar. It was drawn across the page at the bottom of the first screen, where it crossed the stage rail.
- **More Conduit.** A second colour, teal "flow", runs beside the blue: in the brand mark, a thin line under the top bar, and the rail that joins the stages of a command or trigger. Behind the page, a diagonal wash runs from blue (top left) to teal (bottom right) under a very faint, even grain: a surface with some depth, without a pattern to look at (a dot grid was tried first). The grain is hidden on a phone.
- **Crisper corners.** Corners are 4, 6 or 8px instead of up to 12px, and badges, chips and the event picker's buttons are no longer pills; only the on/off switch stays round. With nothing open, the empty pane shows its icon alone.
- **Fields keep their width in a narrow editor.** When the editor pane is narrow (a smaller window, or the Explorer dragged wider), the labels of a form move above its fields, as on a phone, instead of squeezing the fields to a sliver. A trigger's settings go to one column, and an action's tools move under its summary, which kept only a few characters per line beside them. The form's own width decides, not the window's.
- **Switching theme is animated.** The new theme grows as a circle from the theme button, or fades where the browser cannot do that; instant with reduced motion.
- **The light theme is easier on the eyes.** There is no pure white surface: the page and panels are a soft grey-white, and every text still meets the APCA targets.
- **Backups:** the timeline's dots sit exactly on its line. The version dots were 2px right of the line and slightly larger than the current-file dot, and a selected one had a lighter ring that made it look larger still.
- **One kind of dropdown everywhere.** The language picker, the Configs fields, the trigger condition rows and the Export / Import dialogs used the browser's own dropdown; they now use the same one as the editors. Its arrow is the page's chevron and turns up while open, and the chosen option shows a check mark.
- Message previews keep Minecraft's dark chat background in both themes, so MiniMessage and legacy colours look as they will in game.
- Every colour of the stylesheet is now a theme token (122 hard-coded colours replaced); the dark theme is unchanged.
- Checked with axe-core in both themes. The browser checks now run the light theme throughout (Playwright pages prefer light) plus a dark pass; they found and fixed three light contrast issues before release (diff text, links on a selected event, the integration "off" badge).

### Internal: the Weditor page script is split (M22)

- The 11,885-line `app.js` is now twenty files in `web/js/` (`core.js` first, one file per screen, `main.js` last), loaded in order by `index.html`. Nothing changes for the page. The browser checks pass with the same counts as before the split.
- `/app.js` is no longer served; `/js/<name>.js` is. A browser that kept the old page open loads the new files on its next reload.
- For contributors: see `docs/M22_WEDITOR_SCRIPT_SPLIT_SCOPE.md` for which file holds what, and the one rule a split adds: code that runs while the page loads may only use names from its own or an earlier file.

## 1.2.0-beta.11 — Trigger run history (Pre-release, 2026-11-22)

M20: see why a trigger ran or did not, from chat, the console or beside the trigger in Weditor.

### Upgrade notes (from 1.2.0-beta.10)

- Nothing has to change: no new setting, no new YAML vocabulary, and `config.yaml`, command/trigger files and `state.json` are untouched. The history lives in memory only.
- If an `on_failure` / `on_error` handler compares `%failed_action%` with `messageself`, `setvar`, `cleartitle` or `resourcepack`, use `message`, `set_var`, `clear_title` or `resource_pack` instead (see "Fixed" below).

### Trigger run history (M20)

"Why didn't my trigger run?" now has an answer without reading the console: `/velocityconduit history` shows what the triggers did recently, newest first.

- Every decision is recorded: a trigger **ran**; was **skipped**, with the reason (the condition that did not hold, as you wrote it, such as `server: [lobby]`; the cooldown; `once` / `max_times` used up; a `server_switch` move that `from` / `to` did not ask for; `proxy_conditions`; a chain call that was refused or will be retried); **failed** (which action, and why); or had its chain **stopped** (a target that is gone, a chain limit).
- `/velocityconduit history trigger <name>` and `player <name>` narrow it down. For a trigger with nothing recorded it says whether the trigger is loaded and which events it waits for. `clear` empties it.
- The same decision repeated is one line with a count (`×12`), so a busy `interval` trigger cannot push everything else out. At most 500 lines, kept in memory: the history survives `reload`, not a proxy restart, and never writes player names to disk.
- A `chance` condition is rolled once: the reason shown is the roll that decided.
- **In Weditor**, every trigger's page ends with a folded **Recent runs** section: the same history for that trigger, with the reason under each line and the count of merged repeats. It loads when you open it and when you press Refresh, never on its own.
- English and Vietnamese, in chat and in Weditor; a Wiki section on the Commands and Triggers page. New check: `M20HistoryCheck`; `web-browser-acceptance.cjs` covers Recent runs.

### Fixed

- A Wiki table wider than the page (on a phone, in a narrow window, or with wider fonts) can now be scrolled from the keyboard: its scrolling box takes focus and is announced as a table region. Found by the accessibility check in CI, where the fonts made a table scroll.
- `%failed_action%` (in `on_failure` / `on_error`) now gives the action's `type:` as written in the YAML for `message`, `set_var`, `clear_title` and `resource_pack`. It gave the internal class name before (`messageself`, `setvar`, `cleartitle`, `resourcepack`).

## 1.2.0-beta.10 — GitHub-inspired Weditor layout & published releases (Pre-release, 2026-11-22)

M19 reorganises Weditor around a left navigation rail, an Explorer styled like a code browser and a Review & apply side panel, so a draft can be reviewed without leaving the definition being edited. This is also the first version published as a GitHub Release with a downloadable jar.

### Upgrade notes (from 1.2.0-beta.9)

- Nothing has to change: M19 is web-editor-only and does not touch `config.yaml`, command/trigger files or `state.json`. There is no new YAML vocabulary and no new setting.
- **Review & apply moved.** It is no longer a page that replaces the Explorer and the editor; it opens as a panel on the right (see below). The steps are unchanged: check the diff and the validation, then **Confirm & apply**. A draft with privileged console or backend actions still needs the one-time `/velocityconduit weditor apply <code> confirm` command.
- **Download instead of building.** The jar and its SHA-256 checksum are attached to the release (see "Published releases" below).

### Navigation: a rail on the left

- The section buttons (Commands, Triggers, Configs, Backups, Wiki) moved from a row across the top to a rail on the left: icon and label on a wide screen (1280px and up), icons only from 821 to 1279px (the label shows as a tooltip and stays readable by screen readers), and a bottom tab bar on a phone (820px and below).
- On a phone, the draft bar, the Configs bar and the back-to-top button sit above the bottom tab bar instead of under it.
- The top bar names the section you are in (`VelocityConduit / Triggers`), in the selected language.

### Explorer: like a code browser

- The search box moved into the Explorer, and the Explorer fills its column from top to bottom. The search field follows the Explorer's width when you drag it wider or narrower.
- A breadcrumb at the top shows where you are: the kind, the folders, the file and the selected definition.
- Folders and files open and close with one chevron icon, and folders have a line icon like every other icon (the old filled gold folder is gone). All icons now use one line weight.
- A file with a single definition takes one row, and the kind's root folder is not repeated as its own level.
- A short list ends after its last row instead of stretching to the editor's height. A long definition name keeps enough room to stay readable next to its badges.
- The folded Explorer strip centres its icons.

### Review & apply: a side panel with a line diff

- **Review & apply** in the draft bar opens a panel on the right with the diff, the validation results and **Close** / **Confirm & apply** at its bottom. The same button closes it. The Explorer and the editor stay usable beside it, and a field you are typing in keeps its text when the panel opens.
- The panel stays open when you select another definition and refreshes when the draft changes. It does not ask the server for anything while it is closed.
- Each change is shown line by line, like the Backups snapshot diff: `+` and `-` rows, a `@@ path @@` line per change and long unchanged runs folded, under a `+added / -removed` count. A multi-line message no longer shows as one "before → after" block. The Changes summary is limited to two lines.
- Discard is a trash icon in the draft bar; its name is in the tooltip and is read by screen readers. On a phone the draft bar fits on one row.

### Other editor polish

- **Configs** unlocks as soon as a Commands/Triggers draft is applied or discarded, without pressing Refresh.
- Discard, Export, Export with chain and Sign out are icon buttons; the Configs bar buttons are smaller.
- The Backups list and the Wiki's page list are full-height sidebars under the top bar, like the Explorer, with the search on top.
- Switching the language now also re-labels the Explorer's resize handle, the session clock and the Explorer's tooltips; a page loaded in Vietnamese labels the resize handle in Vietnamese.
- Checks: `web-browser-acceptance.cjs` (the rail at each width, the bottom bar and draft bar not overlapping, the review panel and its refresh rule, the line diff, the Configs unlock, the tooltips and the Wiki layout), `web-m15-acceptance.cjs`, `web-validation-runtime.cjs`, `M13ConfigsCheck`, `M13I18nWikiCheck`.

### Published releases

- Pushing a version tag (for example `v1.2.0-beta.10`) publishes a GitHub Release: the workflow checks that the tag matches `pom.xml`, `VelocityConduit.VERSION` and this changelog, runs the whole regression suite, then attaches the jar and its `.sha256` checksum. The section of this changelog becomes the release notes. How to cut a release: [CONTRIBUTING.md](CONTRIBUTING.md#releasing).
- `@Plugin` now reads its version from `VelocityConduit.VERSION`, so the version Velocity shows and the one in `/velocityconduit` and in exports can no longer differ.
- **CI fix:** the regression suite was set to run on pushes to `main`, a branch this repository does not have, so pushes to `master` were never checked (pull requests were). It now runs on every push to `master`.

### Internal

- `EditorCommand` and `WebServer` were split into one file per route group (backups, import, export, trigger editor, flow map, actions/steps/subcommands, drafts and review). `WebServer.java` went from 3,750 to 2,872 lines and `EditorCommand.java` from 4,204 to 1,228. No behaviour change.

## 1.2.0-beta.9 — Per-source login events, safe limits & editor polish (Pre-release, 2026-11-18)

A breaking change to how logins are reported (M18's safe limits on conditions/actions/steps), plus trigger-editor polish: a chip-based event picker, events grouped by source, a "back to top" button and a foldable Explorer.

### Upgrade notes (from 1.2.0-beta.8)

- **Breaking:** a trigger with `on: auth_success` no longer loads — see "one login event per source" below for the three replacements and how to pick one.
- **Safe limits:** definitions that already exceed the new condition/action/step limits (see "Safe limits on conditions, groups and actions" below) report a load error naming the limit until they are trimmed; everything under the limits is unaffected.
- Nothing else has to change: the event picker, grouping, back-to-top button and Explorer fold are editor-only and do not touch `config.yaml`, command/trigger files or `state.json`.
- **Build:** `velocity-api` is now pinned to the `3.4.0` release (was `3.4.0-SNAPSHOT`), so a clean build no longer depends on what happened to be published to the snapshot repository that day. No code changes were needed; the full regression suite still passes.
- Checks: `M18LimitsCheck`, `web-browser-acceptance.cjs` (173).

### Breaking: one login event per source (replaces `auth_success`)

`auth_success` was one event shared by three sources of a login. A plugin added later (another login integration) would have had to share it, so each source now has an event of its own, listed under its own heading in the editor:

- `veloauth_auth_success`: VeloAuth (declared by the VeloAuth integration; needs VeloAuth).
- `online_mode_auth_success`: the proxy's own online-mode check (`integrations.online-mode-auth: true`), `%auth_method%` is `premium`.
- `external_auth_success`: any other login plugin, through `/velocityconduit auth <player> [method] [server]`.

**Upgrade:** a trigger with `on: auth_success` no longer loads. The error names the three replacements; use the one for your source (for VeloAuth, `veloauth_auth_success`), or list several in `on`. Each source counts one login per visit on its own (before, the first source to report won and the others were ignored). The `auth_method` condition, `%auth_method%`, the command and the settings are unchanged. The default `auth-welcome` example and the Wiki examples are updated.

### "Starts when": the chip is the picker

- **Click the event to change it.** A chosen event's chip opens the list to put another event in its place: one pick swaps it and closes the list. "+ Add event" sits right beside the chips (it replaces "Change events" at the far right) and opens the same list to add more.
- **The list floats.** It opens under the chips with a fixed height and its own scroll, so the limits and the actions below stay where they are. Esc, "Done" or a click outside closes it. A trigger without an event still shows the list in the page.
- **No lock while swapping.** Replacing a trigger's only event offers every event, including those that run once for the whole proxy.
- **Less repetition.** The open "When it runs" step no longer repeats the event name above its chip, and the folded optional groups (*Per-player limits*, *Only when*) read as one short list without rules between them.
- Checks: `web-browser-acceptance.cjs` (173).

### Event picker: grouped by source, then by moment

The event list in the trigger editor now has a heading per source (Velocity proxy, VeloAuth, Other login plugins), and inside it the groups it already had. A source with no event matching the search is hidden. Event sources are translated like groups (Vietnamese included).

### Back to top

A trigger, a command or a Wiki page can be very long. A round button at the bottom right now appears once the page is scrolled well past the top and takes you back to it. It sits above the draft bar, is hidden (and skipped by Tab) at the top, follows the reduced-motion setting, and moves focus to the page's start. It is translated (Vietnamese included).

### Explorer: no gap under the top bar, and it can be folded away

- The Explorer (and the Wiki's page list) stuck 56px below the top of the page whatever the top bar's real height, which left a few pixels of page background showing between the two. The page now measures the bar and keeps them flush, including after a language or font change.
- On a wide screen (above 820px) a new button at the start of the Explorer's header folds it to a slim rail so the editor can use the full width; the same button in the rail brings it back. The choice is remembered in this browser. On a narrow screen the Explorer already stacks above the editor, so the button is not shown.
- A three-digit action number (the list limit is 100) uses a smaller size so it stays inside its circle.
- The Preview's step numbers are now joined by one continuous rail even after a tall step, and a title and subtitle in the same text format show that format once.

### Safe limits on conditions, groups and actions

Nothing could stop a trigger from growing without bound: the editor let you keep adding conditions, groups, actions and steps, and the parsers accepted any number. These limits are now enforced on load, by the editor, and in the web page (the add buttons lock and say why).

- **Conditions:** at most 100 conditions and groups together in one `conditions` / `proxy_conditions` tree (at every nesting level), at most 50 values in one list-valued condition (`server: [a, b, ...]`), and at most 256 characters in one value (including a `username` regular expression). Nesting stays limited to 8 levels.
- **Actions:** at most 100 actions in one list (`actions`, `on_failure`, `on_error`, a command's actions).
- **Console steps:** at most 50 steps in one `to-run`.
- A definition over a limit is a load error that names the limit, so an existing file that is over one will report it until it is trimmed. The editor refuses to add or copy past a limit, and reports the same message. Messages are in English and Vietnamese.
- The web editor reads the numbers from the server, so there is one set of limits. New check: `M18LimitsCheck`.

## 1.2.0-beta.8 — Polish, generated Wiki reference & new trigger vocabulary (Pre-release, 2026-11-11)

All of M17 and M17F in one pre-release: the polished layout, the generated Wiki reference and CI (M17a–d), the "When it runs" step (M17g), every placeholder and value on the Wiki (M17h), logins from any login plugin and more Velocity events (M17i), and the new commands and trigger vocabulary (M17F.1–M17F.3).

### Upgrade notes (from 1.2.0-beta.7)

- **Nothing has to change.** Existing commands, triggers and `state.json` load as before; every addition is optional.
- **New `config.yaml` keys** (an existing `config.yaml` is never rewritten, so add them by hand if you want them; missing means off): `integrations.server-status` (e.g. `30s`, for `%proxy_server_status:<server>%` and `server_up`) and `integrations.online-mode-auth: true` (an online-mode join counts as a login).
- **Language files:** many new messages. An unedited `lang/en.yml` / `lang/vi.yml` is refreshed on start; an edited one is kept and the new text is offered beside it as `<code>.yml.new` (missing messages fall back to the bundled text).
- **`state.json`** gains an optional `vars` object for player variables (still version 2; an older plugin ignores it).
- **Logins:** `auth_success` and `auth_method` no longer need VeloAuth, so a trigger on them no longer warns at load when VeloAuth is missing. Another login plugin can report logins with the console command `/velocityconduit auth <player> [method] [server]`.
- **Privileged actions:** drafts that add `kick`, `transfer`, or a `resource_pack` with `required: true` need the privileged editor permission and the console confirmation, like a console command.
- Wiki: the Reference pages are generated by the plugin itself, so they always match the version you run.

### M17F.1 Command and trigger extensions

- **Player variables.** `set_var` stores a value for a player (`set`, `add` a number, `remove`), the `var` condition compares it (`visits >= 3`) and `%var:visits%` shows it. Kept in `state.json` across restarts; 32 per player, 256 characters each.
- **Command triggers.** `on: command` with `commands: [spawn, "warp *"]` reacts when a player runs a command, and `cancel: true` stops it. Commands whose arguments the client signs (`/msg`, `/me` …) cannot be stopped without Velocity disconnecting the player, so they run and the console says so once; `/velocityconduit` and `/vc` are never stopped. `%command%` gives the command's name only.
- **Backend server status.** `integrations.server-status: 30s` (default `off`) pings the backend servers in the background; `%proxy_server_status:survival%`, `%proxy_server_players:survival%`, `%proxy_server_max:survival%` and the `server_up` condition (player and proxy-wide triggers) read the last answer without waiting.
- **New actions.** `connect` sends the player to a backend server (a failure, with the reason, when the server is unknown, down or refuses them, so `on_failure` can tell them); `tablist` sets the header and/or footer of the player list, or removes them with `clear: true`; `clear_title` removes the current title (`reset: true` also forgets the fade times); `kick` disconnects the player with a message. `kick` is privileged: a draft that adds one needs the privileged permission and the console confirmation, like a console command.
- **New conditions.** `time: "18:00-23:00 sat,sun Europe/Berlin"` (a time of day, optional days and time zone, past midnight allowed), `chance: 25%`, `client_version: ">= 1.20.5"` (or a range `1.19 - 1.20.4`) and `run_count: "daily-reward < 7"` (runs of a trigger with `max_times` or `cooldown`). `time` and `chance` also work in proxy-wide triggers.
- **New placeholders.** `%time%`, `%date%`, `%datetime:<style>%` (`time`, `seconds`, `12h`, `date`, `dmy`, `mdy`, `full`), `%random:1-6%` and `%player_locale%`.
- **New event.** `on: kicked` runs when a backend server kicks or refuses a player, with `%kicked_from%` and `%kick_reason%` (plain text, one line). It only observes: what Velocity does next is unchanged.
- **New command type.** `type: server` makes a shortcut such as `/lobby` (with the usual `permission` and `aliases`, and an optional `message` after arrival); a player already there, or one the server refuses, is told why in their language.
- All of it appears in the Weditor and Chat editors and in the Wiki's generated reference, in English and Vietnamese, with new Worked examples. Upgrade: nothing to change; existing `config.yaml` files have no `server-status` key, which means off.
- Checks: `M17FCheck` (96) runs every addition against real parsers, a real `TriggerManager` and `TriggerListener`, real Velocity events and a recording player; the vocabulary goldens (`M6Check`, `M8cCheck`, `M11cCheck`, `M13F4Check`, `M13F5Check`, `M13F6Check`, `M13F7Check`, `M16cCheck`) are updated for the new names.

### M17F.2 Command and trigger extensions (second wave)

- **Command arguments on request.** `arguments: true` on an `on: command` trigger passes the command's arguments as `%command_args%` (plain text); without it only the name reaches the actions, as before.
- **Resource packs.** The `resource_pack` action offers a pack (`url`, `hash`, `required`, `prompt`); offering the same URL again replaces it. `on: resource_pack` runs when the player has `loaded`, `declined`, `failed` or `discarded` it (`%pack_status%`), and `pack_status: [declined, failed]` picks the answers. A **required** pack is privileged: a player who declines it is disconnected.
- **Transfer.** The `transfer` action moves a 1.20.5+ player to another server address (`host`, `port`); an older client is a failure. Always privileged.
- **Server added or removed.** `on: server_registered` and `on: server_unregistered` run once for the whole proxy with `%server%`.
- **New conditions.** `locale: [vi, en_us]`, `client_brand: [fabric, forge]` and `server_online: "lobby >= 5"` (also in proxy-wide triggers).
- **New placeholders.** `%run_count:<trigger>%` and `%proxy_uptime%`.
- **New command type.** `type: alias` (`/h` → `runs: "home %home%"`) runs another command as the player, with their own permissions: on the proxy when the proxy knows it, otherwise on their backend server.
- Not yet: the `book` action waits for a test on a real proxy.
- Checks: `M17FCheck` (128) with real Velocity events for commands, resource packs and server changes; vocabulary goldens updated.

### M17i Logins from any login plugin, and more of Velocity's events

- **`auth_success` no longer needs VeloAuth.** A login can come from VeloAuth (as before), from any other login plugin through the console command `/velocityconduit auth <player> [method] [server]` (put it in that plugin's "commands after login"), or, with `integrations.online-mode-auth: true`, from Mojang's online-mode check at join (`%auth_method%` premium). One login counts per visit, whichever source reports it first. The `auth_method` condition and `%auth_method%` follow. Upgrade: nothing to change; the editors and the Wiki no longer say "Needs VeloAuth" for them.
- **`on: server_connect`** runs before a player moves to another server; with `cancel: true` (and `from` / `to`, conditions …) it stops the move, for example a VIP-only server. `%target_server%` is where they were going. The first server of a visit is never stopped.
- **`on: brand_received`** runs when the client reports its brand (just after the join), so `client_brand` is reliable there.
- **`on: proxy_start`, `on: proxy_reload`, `on: proxy_shutdown`** run once for the whole proxy when it starts, when `velocity reload` runs and just before it stops (players are still online then).
- An older Velocity without one of these events only loses those triggers, and the console says so once.
- Checks: new `M17ICheck` (16); the integration-marking checks use the proxy integration as their example now. Scope: `docs/M17I_VELOCITY_EVENTS_SCOPE.md`.

### M17h Placeholders: everything Velocity offers, and every value on the Wiki

- **New proxy placeholders.** `%proxy_max_players%` (the server list's show-max-players), `%proxy_servers%` (the registered servers), `%proxy_version%`, `%proxy_default_server%` (first of the try list); for a player `%proxy_online_mode%` (premium or offline account), `%proxy_view_distance%`, `%proxy_main_hand%`, `%proxy_chat_mode%` and `%proxy_mods%` (Forge mod ids). The player's IP address and the MOTD are left out on purpose (personal data; formatted text).
- **The Wiki lists every value.** The Placeholders page now also has, generated from the plugin: the values of every trigger run (`%trigger%`, `%first_join%`, `%previous_server%`, `%auth_method%`), the values only some events fill (`%command%`, `%command_args%`, `%kicked_from%`, `%kick_reason%`, `%pack_status%`, `%previous_locale%`, `%server%`, each with the events that fill it), the values in `on_failure` / `on_error` (`%failed_action%`, `%failed_command%`, `%failure_reason%`, `%error%`) and command parameters (`[name:type]` → `%name%`). Each trigger event lists the values it fills.
- For developers: a value added to an action slot needs an entry in `RunValues` with a sentence, an example and a Vietnamese translation, or `M17ReferenceCheck` fails.
- Checks: `M17ReferenceCheck` (194), `web-browser-acceptance.cjs` (162).

### M17g "When it runs" in the Web Editor

- **Short when nothing changes.** A trigger's events show as chips with "Change events"; the list of 15 events only opens when asked (and by itself for a new trigger). ✕ on a chip removes an event while another one stays.
- **Quick to find.** One line per event with a "Find an event" box, the player events split into *Joining and leaving* and *While playing*, and the Wiki link on the chosen and hovered rows only.
- **Less noise.** Events that cannot be combined with the choice are hidden behind one note ("3 events run once for the whole proxy…  Show").
- **What an event gives.** Under the chips: "Values for the actions: `%command%` `%command_args%`", each one copyable. A trigger that uses a value none of its events fills (`%kick_reason%` in a `join` trigger) now gets a warning that names the event that fills it; `chain` triggers are exempt.
- An event's own settings (`commands`, `cancel`, `pack_status`, `every`, …) sit right under its chip; two events say "Runs when any of these happens", and `join` + `first_join` warn right there. Empty limits read "e.g. 3" instead of looking set.
- With several events, settings that only one of them reads (From/To of a server switch) say so; many chips stay on one row.
- Fixed: Review & apply opened while the Wiki was shown drew the review inside the Wiki page.
- Fixed: the recovery offer could keep the event search text (nothing to restore), and a restored event tick stayed hidden in the folded list; now the search is never kept and a restored tick shows as a chip and is saved.
- *Per-player limits* is now an optional, folded group like *Only when*: closed while a trigger has no limit, open when it has one.
- Fixed: a folded group's title listed the values of the other optional group too ("Only when · Cooldown: 10s").
- Checks: `M17GCheck` (17), `web-browser-acceptance.cjs` (159). Scope: `docs/M17G_WHEN_IT_RUNS_SCOPE.md`.

### M17F.3 Command and trigger extensions (third wave)

- **`run_random`.** Starts one of several chain triggers, picked at random each time: `triggers: [gift-coins, gift-key, gift-title]`, optionally `weights: [6, 3, 1]`. The picked trigger follows every chain rule (conditions, limits), and each possible target is checked when loading.
- **`last_seen`.** `last_seen: "> 7d"` compares with the player's previous visit (when they left last time), so a "welcome back after a week" works in a join trigger. A first visit matches none.
- **`on: locale_change`.** Runs when a player switches their client to another language while online, with `%player_locale%` and `%previous_locale%`; other setting changes run nothing.
- Not built: a `chat` event (only if a server needs it) and the `book` action (waits for a real-proxy test).
- Checks: `M17FCheck` (140).

### M17 Polishing (M17b)

- **Phones:** the top bar scrolls away again instead of staying pinned (it is two rows tall on a phone); all five tabs fit at 390px (they drop their icons below 560px), and on a narrower screen the tab row fades on the side that hides more tabs.
- **Wiki on a narrow screen:** the page list folds behind one "Pages" button that names the open page, so a page opens on its title instead of a screen of links. Choosing a page folds the list again.
- **Configs:** on a wide screen a setting's row is at most 980px wide, so its control stays near its name; the section lines still run the full width.
- **Search box:** on a wide screen it is as wide as the Explorer it filters, instead of running into the detail pane.
- **Import:** the file picker and the per-definition choices look like the other buttons and selects instead of the browser's defaults.
- **Review:** a change is labelled `added`, `changed` or `removed` in the page's language (it showed the server's `ADDED`/`CHANGED`/`REMOVED` in every language).
- The Explorer and detail pane no longer cast the old card shadow; the Configs bar no longer reaches 6px past the screen edges on a phone.
- Dev mock server: the Configs tab is read-only for a viewer, as on the plugin.
- Checks: `web-browser-acceptance.cjs` (118, with axe-core on the folded Wiki and the Import dialog on a phone).

### M17 Wiki reference (M17c)

- **The Wiki's Reference section is complete.** Command types, Action types, Trigger events, Conditions and Placeholders and limits are generated from the plugin itself: every entry with its name, what it does, its fields or settings, where it can be used, whether it is privileged, the integration it needs (and "Needs VeloAuth: Not installed" when that integration is not active) and a copyable example. A type, event, condition or placeholder added in a later version, or by an integration, appears without a documentation change. The pages read in English and Vietnamese, have an "On this page" list and are searchable; a search hit opens the matching entry.
- **Trigger chains** and **Worked examples** are new written pages (English and Vietnamese). Every example on them is loaded by the plugin's checks, so it works as written.
- **Links from the editors.** Each event card and the action type picker link to their Wiki entry; the picker names the chosen type ("Chat message") and says what it does.
- New read-only `GET /api/reference` (browse permission, ETag, nothing but what the editors already show).
- The proxy's placeholders (`%proxy_server_count%` and the others) now have Vietnamese descriptions; the Wiki's code blocks no longer draw a box around every line.
- For developers: a new command type, action type, event, condition or placeholder needs `.shown(...)` / `.withExample(...)` and its translations, or `M17ReferenceCheck` fails; see `docs/EXTENDING.md`.
- Checks: `M17ReferenceCheck` (99), `web-validation-runtime.cjs` (170), `web-browser-acceptance.cjs` (130).

### M17 Tooling (M17d)

- **Continuous integration.** GitHub Actions runs the whole regression suite on every push to `main` and every pull request: build, every Java check, the jsdom and Chromium (axe-core) checks of the web editor, and the runtime checks on Adventure 4.26.1 and 5.2.0. A browser check that could not run fails the build instead of being skipped.
- **`tools/check/run.sh` runs every check.** It had left out 13 checks that only `run.ps1` ran (`M10iCheck`, `M13GateBCheck`, `M13F2Check`–`M13F9Check`); all pass. Both runners now keep one list in the same order and refuse to start when a check file is missing from it. Downloads of the Adventure 5.2.0 jars are retried.
- **Fixed: an import upload just over the 2 MiB limit could get a connection reset instead of the 413.** The server drained only 1 MiB of an oversized body before answering, which is enough for the 64 KiB JSON routes but not for the import route; it now drains past that route's own limit. Found by the first CI run of this release, where `M15bCheck` saw the reset.

## 1.2.0-beta.7 — Integrations, Quality of Life & Web Editor polish (Pre-release, 2026-11-09)

### Upgrade notes (from 1.2.0-beta.6)

- **Language files are now real files.** The plugin keeps `lang/en.yml` and `lang/vi.yml` in `plugins/velocityconduit/lang/` (no more `.yml.example`; obsolete `.example` copies are removed). On upgrade a file is refreshed only while you have not edited it (the plugin remembers what it installed in `lang/.bundled-hashes`); an edited file is kept and the new text is offered beside it as `<code>.yml.new`, which is never loaded. A file that lacks a message still falls back to the bundled text.
- **New defaults for new installs** (an existing `config.yaml` is never rewritten): `editor.web.session-ttl` and `editor.web.idle-timeout` are `30m` (were `10m` and `15m`), and `editor.web.bind` is `auto`.
- **`editor.web.bind: auto`** binds `127.0.0.1` on a normal machine and `0.0.0.0` inside a container (Docker, Podman, Kubernetes), where a published port cannot reach a loopback-only listener. In that case no `public-base-url` is required, the printed URL is `http://localhost:<port>`, and Host/Origin checks still accept only loopback names and the configured public URL. Publish the port to the host's loopback (`-p 127.0.0.1:38123:38123`). An explicit `0.0.0.0` still needs an https `public-base-url`. `-Dvelocityconduit.container=true|false` overrides the detection.
- The Weditor top bar and page title now say **Web Editor** (was "configuration browser").

### Web Editor polish

- **Configs on a phone is readable again.** Each setting's name, description and control are stacked in one column below 640px; the seamless layout had forced two columns, so the control overlapped the description.
- **The draft bar is fully on screen.** Since the seamless layout it sat half its width off the left edge, hiding "Pending draft" and the file name. It is now docked to the bottom edge across the whole width.
- **One layout.** The seamless layout is no longer an experimental block that overrides the old card layout; its rules are part of the stylesheet. Nothing else moves, except that on narrow screens the Backups file list uses the same padding as the Explorer, so its search box lines up with the rows. Checks: `web-browser-acceptance.cjs` (no page wider than the window at 390 and 1440px, Configs controls below their description on a phone, the draft bar docked and on screen).
- **Search boxes are protected against long input.** The definition, Wiki and Backups search boxes accept at most 80 characters, and a query echoed in a "No match" message is clipped to 40 characters, so pasted text cannot stretch a panel.
- **Language in the Configs tab.** `language.default` (chosen from the available languages, including ones added in `lang/`) and `language.follow-client` are editable like the other Configs fields, with the same review, backup and rollback.
- **Startup text follows `language.default` from the first line.** The banner, "Configuration:" and the file lines used to be printed before the language was known and were always English.
- **New top bar.** The language picker (with a globe icon), the countdown and **Sign out** (with an icon) share one height and style; the signed-in person is shown as an avatar, the name and the role under it. On a phone the bar fits the screen (icon-only Sign out) and the page can no longer grow wider than the viewport.

### M15 Quality of Life, M16 Integration Overhaul

- **VeloAuth's vocabulary is declared by its integration.** The `auth_success` event and the `auth_method` condition are no longer part of the core registries: `VeloAuthIntegration` declares them and the integration manager adds them while the registries are built, in the same position as before and with the same words, so nothing changes for definitions, parsers, the chain or the editors. A new `RegistrySet.coreBuilder()` is the core alone; `builtIns()` is unchanged. They stay declared when VeloAuth is missing or switched off. Check: `M16VocabularyCheck` (production composition equals the full set).
- **"Needs X" badges in Weditor's pickers.** An event card and a condition option whose integration is not active now say so (`Needs VeloAuth: Not installed`, or incompatible / switched off after errors / off in config.yaml). Nothing is added for active integrations or for events and conditions that need none. The server adds `needsName` / `needsState` to the trigger settings; presentation only, nothing is blocked. Checks: `M10hCheck`, `web-m16-acceptance.cjs`.
- **Warnings for conditions and placeholders of an inactive integration.** Loading and reloading (and, since the follow-up, validating a draft in Review) now also warn, once per definition and item, when a command or trigger uses the `auth_method` condition or an integration's `%placeholder%` while that integration is not installed, incompatible, switched off after errors or off in `config.yaml`. The definition stays valid and editable; the warning says why the condition has no data or the placeholder shows nothing. Stable codes `integration.unavailable` / `integration.incompatible` / `integration.failed`. Check: `M16DependencyCheck`.
- **Integrations visible and documented (M16f).** Weditor's **Configs** tab has a read-only **Integrations** section (state, version, reason, what each provides, which loaded triggers depend on it, error count; nothing to edit). The start-up console shows one uniform line per integration instead of ad-hoc VeloAuth lines. New Wiki page *Integrations* (English and Vietnamese), an "Add an integration" checklist in `docs/EXTENDING.md`, parity-matrix rows, and `docs/M16_ACCEPTANCE.md` separating automated results from the real-proxy checks still to do. Note: [M16F](docs/M16F_VISIBILITY_AND_DOCS_NOTE.md). Check: `web-m16-acceptance.cjs`.
- **Proxy facts as placeholders (M16d.1).** `%proxy_server_count%`, `%proxy_server_online:<server>%`, `%proxy_client_brand%`, `%proxy_client_version%`, `%proxy_protocol%` and `%proxy_virtual_host%`, offered by the always-on proxy integration. Placeholders can now take an argument (`%name:argument%`, 1-64 of letters, digits, `_`, `.`, `-`); a missing or unexpected argument leaves the text as written, and the validator warns when a parameterised placeholder has none. Server facts work in proxy-wide triggers, client facts need a player. Values are plain text and read from memory, never blocking. Other plugins (permissions/groups, placeholder bridges) remain candidates and are not included. Design: [M16D](docs/M16D_PROXY_FACTS_DESIGN.md). Check: `M16dCheck`.
- **Placeholder registry and integration contributions (M16c).** The built-in `%placeholders%` are now an immutable `PlaceholderRegistry` (same six names, scopes and output; proven by a golden check written before the refactor). Values are resolved only for names a text uses, cut to 256 characters, empty if a provider fails, and replaced in one pass. Integrations can declare placeholders (`%<id>_<name>%`, prefix enforced) and registry vocabulary; the manager trial-builds each contribution and skips one that clashes (marking it incompatible) instead of failing start-up. A text that uses an inactive integration's placeholder stays valid and shows an empty value. `auth_success` and `auth_method` now declare which integration they need, and `/velocityconduit integrations info` lists what an integration provides. Design: [M16C](docs/M16C_PLACEHOLDERS_AND_CONTRIBUTIONS_DESIGN.md). Checks: `M16cCheck`, `M16cGoldenCheck`.
- **Integrations: configuration, command, isolation (M16b).** New `integrations:` section in `config.yaml` (`veloauth: auto|off`, `call-timeout`, `failure-threshold`; defaults keep today's behaviour). `/velocityconduit integrations` lists every integration with its state; `info <id>` adds version, errors and the triggers that depend on it; `check` re-detects, re-arms an integration that was switched off after too many errors, and says when a restart is needed. A failing integration is isolated: its events are guarded, more than `failure-threshold` errors in a minute switch only it off, and its log lines are limited to one a minute. Triggers that use an event of an inactive integration now get a warning that names the state (not installed, unreadable, switched off after errors, off in config) with a stable diagnostic code. Design: [M16B](docs/M16B_CONFIG_COMMANDS_ISOLATION_DESIGN.md). Checks: `M16bCheck`.
- **Integration Manager foundation (M16a).** VeloAuth is now one `Integration` among others behind an `IntegrationManager` that discovers (before the registries are built), starts, guards and reports each integration (states `DISABLED`, `ABSENT`, `INCOMPATIBLE`, `ACTIVE`, `FAILED`); the Velocity proxy is modelled as an always-active integration. No change for admins or trigger authors: same VeloAuth detection, console lines, warnings and `auth_success` behaviour. A broken integration is reported and left unbound without affecting the rest. Config, commands and Weditor view follow in M16b/M16f. Design: [M16A](docs/M16A_INTEGRATION_MANAGER_DESIGN.md); scope: [M16](docs/M16_INTEGRATION_OVERHAUL_SCOPE.md). Check: `M16aCheck`.

- **Weditor warns before the session ends and lets you sign in again in place (M15d.1–2).** `GET /api/session` now carries a read-only `timing` object. A countdown beside the language picker always shows how long is left if nothing happens (amber in the last two minutes, red in the last half minute); the **+** button beside it adds 15 minutes (`POST /api/session/extend`: to the session and to the listener's idle shutdown, at most one hour ahead, never past the 8-hour cap, never cut back by ordinary renewal). At the 8-hour sign-in cap, which cannot be extended, there is no **+** and a banner offers **Sign in again**. When the session has ended, the page shows the command to run with a **Copy** button and a box that takes the printed link (or just the token): pasting it signs in again in the same tab and returns to where you were. A tab also resumes by itself when another tab signed in. Lifetimes are unchanged. Design: [M15D](docs/M15D_RECONNECT_AND_EXPIRY_DESIGN.md).
- **Weditor remembers more across a reload (M15c.1–2).** The trigger action list in view, the action being edited, open folds and the Explorer's collapsed files are restored. Text you typed but did not save is kept in the tab (never the draft or any credential) and offered back with **Restore** / **Discard** after a reload, a crash or signing in again; a field whose saved value changed meanwhile is not overwritten and its text can be copied. Signing in again no longer interrupts with a discard dialog. Design: [M15C](docs/M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md).
- **Short sign-in code (M15d.6, opt-in).** With `editor.web.short-code: true`, `/velocityconduit weditor code` prints a code like `K7M2-QX9R` for "console here, browser on another device"; type it into the sign-in box. 39 bits, single use, at most 2 minutes, the 5th wrong guess revokes every outstanding code, plus its own rate limit, and every failure looks like a bad link. Off by default. Security review: [M15D_SHORT_CODE_DESIGN.md](docs/M15D_SHORT_CODE_DESIGN.md).
- **Draft journal (M15c.5, opt-in).** With `editor.drafts.journal: true`, open drafts are kept in `.editor-drafts/` and come back after a proxy restart as ordinary pending drafts (flagged "restored", still reviewed and validated, refused if the file changed). Off by default; entries expire after 24 hours and when the draft ends. Design: [M15C_DRAFT_JOURNAL_DESIGN.md](docs/M15C_DRAFT_JOURNAL_DESIGN.md). Docs corrected: stopping the listener never discarded a draft.
- **Draft survival, second tab, reload while waiting for the console (M15c.4, 6, 7).** An actively used page now keeps its own draft alive (a new `POST /api/draft/touch` from the existing activity heartbeat; a hidden or idle tab still keeps nothing alive; previously only the session was renewed, so a person reading Review for ten minutes could lose the draft). After signing in again the page says the draft is still open and for how many minutes. Two tabs of one browser warn each other that they share one draft. If you reload while waiting for the console, the page shows the same one-time code again (`GET /api/draft/pending-apply`, same browser session only, never a new code) and notices when the console confirms. Design: [M15c.4/6/7](docs/M15C_DRAFT_TABS_APPLY_DESIGN.md).
- **Easier connecting (M15d.3–5, 7).** A failed `/velocityconduit weditor` start now says why and which setting to change (port in use, no permission to listen, address not on this machine, remote bind without an https `public-base-url`, feature off) instead of one generic line. New `/velocityconduit weditor check` lists the connection settings, explains known bad combinations (LAN address with `allow-lan-http: false`, loopback bind behind a proxy, https without `trusted-proxies`) and tests that the listener answers; it prints no token and needs the permission to open the listener. The link line has a **Copy link** button for players and states how long the link lasts. When the page cannot reach the server it retries by itself (2, 4, 8, 15, then 30 s; twelve attempts), resumes into the saved workspace, or offers the reconnect form. Design: [M15D connection](docs/M15D_CONNECTION_DESIGN.md).
- **Export YAML (M15a).** One definition (with its comments), one file (byte for byte), a trigger with its chain, or everything as a `.zip` with a manifest and checksums, from Weditor (download or copy, browse permission) or `/velocityconduit editor export definition|file|chain|all` (writes into `plugins/velocityconduit/exports/`, edit permission). Export reads stored files only and never changes them. Design: [M15A](docs/M15A_EXPORT_DESIGN.md).
- **Import YAML (M15b).** Upload or paste a `.yml` file or an export `.zip` in Weditor (**Import**, edit permission), or put a file in `plugins/velocityconduit/imports/` and use `/velocityconduit editor import <file>`. Every definition gets a status (new, identical, conflict, invalid, reserved, bad name, blocked); conflicts default to skip and can be replaced (with a diff) or renamed. New definitions go into a new `_imported-<date>-<time>.yml` per kind; replacements patch the file that holds the definition. The combined result is validated, then Review and Apply with one-time tokens; the write is all-or-nothing with backups, one reload and rollback. Privileged plans are applied only from the console with a one-time code (`weditor import <code> confirm`). Inputs are bounded (512 KiB YAML, 2 MiB zip, 400 entries, 8 MiB expanded, 200 definitions) and a hostile archive is refused whole. Not atomic if the proxy dies between two file writes (backups remain). Design: [M15B](docs/M15B_IMPORT_DESIGN.md).
- **Documentation (M15e).** New Wiki pages *Connecting and staying connected* and *Export and import* (English and Vietnamese); `CONFIGURATION_REFERENCE.md` documents `weditor check`, `weditor import`, the export/import commands, folders and limits; the parity matrix lists the connection features; [M15_ACCEPTANCE.md](docs/M15_ACCEPTANCE.md) separates automated results from the real-browser and real-proxy checks that are still to do.
- Checks: `M15dCheck`, `M15aCheck`, `M15bCheck`, `M15cCheck`, `M15d6Check`, `M15c5Check`, `web-m15-acceptance.cjs` (now with axe-core on the recovery conflict panel, retry, import review and console-wait screens), and new jsdom checks.

## 1.2.0-beta.6 — Unified Editors & UX Overhaul (Pre-release, 2026-11-07)

### Upgrade notes (from 1.2.0-beta.5)

- **Message format is detected per template.** `settings.useLegacyColours` is deprecated and ignored: a file that still contains it loads without error, but the old global switch no longer decides how text is parsed. Each message (message, broadcast, action bar, title, boss bar...) is classified on its own as MiniMessage (a valid tag), Legacy (a valid `&`/`§` code) or Raw (neither, shown literally). A single template that mixes Legacy codes and MiniMessage tags is now a validation problem (Weditor refuses to apply it); write `\&a`, `\§a` or `\<gold>` to show a marker literally. New `config.yaml` files no longer contain the key; existing files are never rewritten.
- **The Chat editor looks different for players** (the console is unchanged): `/velocityconduit editor` opens a menu and the syntax list is `/velocityconduit editor help`; lists, forms and the review screen are buttons; Rename, Copy and Delete are on a definition's detail screen. Screens drawn for players count actions from 1, while the typed `action ...` commands and the console still count from 0.
- Existing YAML files keep working unchanged; bundled defaults only change for new installs.
- **`/vc` is a short alias of `/velocityconduit`** (same permission, same subcommands). Both names are reserved for the plugin: a command definition named `velocityconduit` or `vc`, or with either as an alias, is refused with an error (Weditor and the Chat editor refuse the name when it is typed). If another plugin already owns `vc`, the alias is skipped with a warning at startup and `/velocityconduit` still works.
- Weditor gains a language selector (English / Vietnamese; the first visit follows the browser), an offline Wiki and a Configs tab. Add a language by copying the `<code>.yml` files the plugin keeps in `plugins/velocityconduit/lang/` to a new `<code>.yml`.

### M14: Chat editor overhaul

- `/velocityconduit editor` now opens a menu of buttons (Commands, Triggers, Backups, Drafts, Help) instead of the syntax list; the full list moved to `/velocityconduit editor help`.
- The command and trigger lists show one short row per definition: the name (click to view it), the muted type, `[Edit]` and an `[ON]`/`[OFF]` switch that toggles it. File and origin are in the hover. `[Edit]` opens the command form or the trigger editor, which previously had to be typed.
- Rename, Copy and Delete moved to the detail screen (click the name), so the destructive buttons are not repeated on every row. The console still prints every control as a command.
- The command form shows `key: value` lines only: the field help is the hover, the field name is a click target that pre-fills the `set` command, and `[Actions]` / `[Steps]` buttons replace the typed hint.
- New `/velocityconduit editor flow <command|trigger> <name>` (and a `[Flow]` button on the detail screen, the command form and the trigger screen): a simple visualised flow like Weditor's. A trigger reads `WHEN -> IF -> DO`, with `FROM` (triggers that start it) above and `NEXT` (its `then` names and `run_trigger` actions) below; each linked name is clickable and a link that would not carry a run says why (missing, disabled, not listening to `chain`). A command reads `TYPES -> DO`. It reads the stored YAML only, opens no draft and runs nothing. The console gets plain ASCII and prints the command that opens a linked flow.
- Every clickable control now looks the same and unlike plain text: green and underlined, inside dark-grey brackets (red for Delete and the OFF switch). Clickable names are underlined. Aqua stays the colour of plain labels and information, so a button is no longer mistaken for a field name.
- The trigger editor (`/velocityconduit editor trigger <name>`) follows the same style for players: one `key: value` line per setting that applies (an unset one shows as `(unset)`), the help in the hover and the name as a click target that pre-fills `set`. A boolean has a `[Toggle]`, `scope` a switch to the other scope, and conditions are a numbered list with `[Remove]` on each plus `[Add]` and `[Clear]`. `[Actions]`, `[On fail]`, `[On error]`, `[Flow]` and `[Show]` replace the three lines of typed syntax, and the settings that do not apply are a count with the names in the hover. The console keeps the typed syntax.
- The action list (`/velocityconduit editor actions <command|trigger[.on_failure|.on_error]> <name>`) is buttons for players: a short numbered row per action (counted from 1) with `[Edit]` and `[↑]`/`[↓]`, a switch between a trigger's lists (`Actions`, `On fail`, `On error`), and an `Add:` row with one button per action type that pre-fills `action add ... <type> <first required field>=`. `[Edit]` opens the new `/velocityconduit editor action show <kind> <name> <index>`: the action as `key: value` lines (a click pre-fills `action edit`) with `[Copy]`, `[Delete]` and move buttons. The console keeps the typed list and 0-based indexes.
- Fixed: the action list of a trigger no longer says "This command is 'untyped'; set type to sequence" (that warning is for commands only).
- The review and apply screen. After any edit a player no longer gets about 45 lines (the diff, then the whole flow preview). The screen is the change's name, the diff summary, at most six changed lines (green `+`, red `-`) with a "+N more" note, either `No problems found.` or the warnings, and the buttons `[Apply] [Discard]` and `[Keep editing] [Flow]` (plus `[Diff]` when lines were left out). `[Keep editing]` returns to the definition so several changes can be made before one Apply. A destructive or privileged change still asks twice: `[Review]` first, then a second screen with `[Apply]` and a new token. After a save the player gets `[Commands]`/`[Triggers]` and `[Menu]`. The operation tokens, validation, backup and rollback are unchanged, and the console keeps the long text.
- The secondary screens follow the same style for players (the console keeps the typed text and indexes):
  - **Drafts** (`editor drafts`): the open draft's target and state, with `[Review] [Keep editing] [Discard]` and `[Diff] [Flow] [Dry run] [Menu]`. New `editor review` re-validates a draft left open and offers Apply / Discard, so a draft no longer needs another edit to be applied.
  - **Diff, flow preview and dry run** end with buttons (`[Review] [Keep editing]` and the other views) instead of a typed hint; diff lines are coloured. The dry run offers `[join] [first_join] [server_switch] [disconnect]` and `[More facts]`, and shows no event buttons for a command.
  - **Steps** and **Subcommands**: a short row per entry with `[Edit]` and `[↑]`/`[↓]`, `[Add step]` / `[Add subcommand]`, and new `editor step show <name> <key>` and `editor sub show <name> <child>` screens (fields as `key: value`, Copy / Rename / Set field / Delete and move buttons).
  - **Backups**: the root is `[Commands] [Triggers] [Menu]`; a backed-up file is one line with `[Snapshots]`; a snapshot is its time with `[Inspect] [Restore]` (size, status and the full time in the hover); `[Back]` buttons and, after a restore, `[Backups] [Menu]`. Cancel of a pending restore is red.
- Scope and UI principles: [M14 scope](docs/M14_CHAT_EDITOR_OVERHAUL_SCOPE.md).

### M13c–M13e: Configs tab and automatic text-format detection

- Weditor has a **Configs** tab: a typed form over a fixed allow-list of `config.yaml` settings, not a YAML editor. Editable: `state.prune-after`, `chain.max-depth` (1–32), `chain.max-runs` (1–500), `chain.retries` (0–10), `chain.retry-delay` (100ms–5m) and `editor.backups.max-per-file` (1–100). Each field shows its description, the current effective value, the default and the allowed range. The whole `editor.web.*` group is shown read-only, and the server refuses a request that tries to change it, an unknown key or any other path, however the request is made.
- Changes go through the same Review, apply, backup, reload and rollback path as Commands and Triggers; comments, key order and unknown keys in `config.yaml` are preserved.
- Message format is detected per template, by one classifier shared by the runtime, validation and Weditor's format label (**Legacy**, **Raw** or **MiniMessage**). Detection happens before placeholders are substituted and values are inserted as literal text, so a player name or command argument cannot inject formatting. A template that mixes Legacy and MiniMessage is reported as a validation problem, and a backslash (`\&a`, `\<gold>`) shows a marker literally. `settings.useLegacyColours` is deprecated and ignored (see the upgrade notes).
- Checks: `M13ConfigsCheck` and `M13FormatDetectionCheck`.

### M13a/M13b: Weditor languages and the built-in Wiki

- Weditor speaks English and Vietnamese. A language selector sits in the top bar; the first visit follows the browser language, an explicit choice is remembered (only the language code is stored), and anything untranslated falls back to English, never to a raw key. Switching language re-renders in place: it keeps the Configs values being edited and the Commands/Triggers draft, and sends nothing to the server. Interface text lives in one YAML file per language (`src/main/resources/lang/<code>.yml`), served by the plugin (`/i18n/index.json`, `/i18n/<code>.json`). Translated now: the shell and navigation, sign-in screen, session area, Configs tab and Wiki; the Commands/Triggers/Backups editor bodies are still English.
- The Help tab is now the **Wiki**: an offline, searchable set of short guides authored in `docs/wiki/` and packaged into the JAR (`/wiki/index.json`, `/wiki/<locale>/<page>.md`). Pages: overview and sign-in, Commands and Triggers, the step-by-step workflows, Configs (and why `editor.web.*` is read-only), message formats and escapes, backups, and languages. The detailed reference for command types, actions, events, conditions, chains and placeholders is listed as "Coming later". Pages are rendered by a small allow-listed Markdown renderer that never inserts HTML; only in-Wiki and http(s) links become links.
- Languages are added as files, without code changes: drop `plugins/velocityconduit/lang/<code>.yml` (a translated copy of `en.yml` with `meta.name`) and run `/velocityconduit reload`; the language shows up in the picker with English for anything untranslated. A file named `en.yml` or `vi.yml` there overrides only the texts it contains, and `lang/wiki/<code>/<page>.md` adds translated Wiki pages. Bundled languages are discovered by listing `lang/` in the JAR, and the page no longer has a language list of its own. Broken files, unknown keys and messages whose `{placeholders}` differ from English are reload warnings and fall back to English. `LanguageCatalog` is the one catalog for the whole plugin.
- The chat editor and console speak the reader's language: every reply of `/velocityconduit` and its `editor`, `weditor`, `reload`, `state` and `debug` commands (about 300 messages) is now a message key with English and Vietnamese text. Players see their Minecraft client language when it is available; the console uses the new `language.default` in `config.yaml` (`en` by default), and `language.follow-client: false` shows that language to everyone. Command syntax, names and YAML keys are never translated. Validation and other messages produced by the editor core are still English (next step). A check now fails if a chat sentence is written into the Java code again.
- Event, condition, action and trigger-setting text is translatable: every label, phrase and help text a registry declares gets a key derived from its id (`registry.event.join.label`, `registry.condition.server.negLabel`, `registry.action.sound.volume.help`, ...), with the English kept in the registration and 124 Vietnamese translations in `vi.yml`. Weditor and the chat editor show it in the reader's language; a new registration shows its English until a language file translates its key. See "Translations of registry text" in `docs/EXTENDING.md`.
- Validation problems, editor refusals and web API errors are translatable: 383 core messages now carry a stable key and named parameters (`Text`), with English rebuilt exactly as before (logs and checks unchanged) and Vietnamese translations. The chat editor, `/velocityconduit reload` and Weditor (API errors, Review and toast validation rows, backups, Configs diagnostics) show them in the reader's language. Diff/flow/dry-run line bodies and server logs followed in a later step (below). A check now fails on a literal sentence in a problem, refusal or API error.
- Weditor's Commands, Triggers and Backups screens are translated: about 620 `ui.*` messages in English and Vietnamese (Explorer, detail and flow view, chain map, forms, steps, subcommands, action lists and previews, trigger settings and condition builder, dependency tree, Review & apply, dialogs, backups and restore), with real plural forms for counts. Switching language redraws the Explorer and draft banner and re-reads the open definition when no typed input is pending. A check fails when a sentence is written into a display position of `app.js` again.
- The rest of the plugin's English is translatable: the diff, flow-preview and dry-run lines (`preview.*`), `%failure_reason%` (in the player's language), the server log (`log.*`, in `language.default`), the language loader's own warnings, file create/rename/delete and toggle results, console apply/restore/delete confirmations, backup restore results, the writer's and JSON parser's errors, trigger-setting conflicts and the step-by-step guides of the Wiki (`help.api.*`), about 475 new messages in English and Vietnamese. English output is unchanged. Command syntax, YAML terms, debug lines and library exception messages stay as they are.
- Checks: new `M13I18nWikiCheck` (bundle and placeholder parity, used/unused keys, Wiki completeness and links, allow-listed routes, packaging); the jsdom runtime check covers translation fallback and the Markdown renderer; the browser acceptance covers the Wiki, search, language switching and axe-core on the Wiki in both languages. See `docs/M13AB_I18N_WIKI.md`.

M13F (Editor Core Unification) is complete and merged into `main` (pull request #71), including phases F1–F9 and the
UI/UX rework that followed them. The full `tools/check/run.ps1` suite passes. The project owner also reports that
the integrated build passed a real Velocity proxy smoke test on 2026-11-07 with no issues observed. Detailed
scenario-by-scenario coverage remains in `docs/M13F_ACCEPTANCE.md`. Existing YAML files keep working unchanged;
bundled defaults only change for new installs.

### Post-M13F UI polish

- Fix: the Content-Security-Policy blocked the inline `data:` SVG used for the search-field and folder icons (`img-src 'self'`), so the search icon never showed on a real deployment. `img-src` is now `'self' data:`; images cannot run script and remote image sources stay blocked. `M10eCheck` asserts it.
- Weditor flow, after M13F added many panels: the Edit, Review, Apply explanation lives in the Help tab ("How editing works") instead of taking room on every definition. The trigger and sequence screens follow the work order: settings, then the action list tabs and block editor, then a collapsible preview of the selected list (the preview used to sit above the tabs that change it). The subcommand type picker uses the same styled select as the other forms instead of the browser default.
- `docs/EXTENDING.md`: the developer checklist for adding a command type, action, condition (with or without a new fact), trigger event or trigger setting. For each it lists what to write, with code, what the registries give for free, what stays hand-written on purpose (`DraftInspector`'s privileged list, runtime behaviour) and which check proves it. Linked from the README; `docs/M11D_INTEGRATION_AND_EXTENSION.md` now points to it for the how-to.
- Adding an action type or a condition needs only its registration:
  - Action fields declare what they are: `Field.playerText()` (text a player sees) and `Field.inSummary(prefix)` (shown in the one-line summary). The MiniMessage / legacy format check in `ActionParser`, the editor's row summary (`ActionLists.describe`, now `ActionTypeRegistry.summarise`) and the rendered fields of a web row (`ActionRow.textFields`, `formattedKeys`) read them instead of switching on `message` / `broadcast` / `actionbar` / `bossbar` / `title`. A multi-line text field accepts a list of lines by its kind, not by type id.
  - Each condition carries its runtime check and the one fact it reads (`Leaf.checkedBy(handler, Fact)`). `ConditionParser` and `ProxyConditionParser` call the leaf's handler instead of a switch; `DryRunConditions` no longer has its own copy of every condition: it runs the same check against the imagined facts and answers UNKNOWN when the declared fact is missing. A leaf registered without a handler is still reported as unhandled.
  - `M13F9Check` registers a synthetic action and a synthetic condition and requires the parser, the editor summary, the web rows, the runtime, the preview and the live test to handle them with no other code.
- Bundled defaults brought up to date (new installs, or a commands/triggers folder left empty; existing files are never rewritten):
  - Fix: the `messageother` example had no `otherPlayer` parameter, so `message_other_player` refused it as soon as it was switched on. It is now `/messageother [otherPlayer:player] [message:greedy_string]`. `M1Check` now loads every default command switched on, subcommands included, so an example that only works while disabled fails the check.
  - New `info` command showing subcommands (`/info rules`, `/info discord`). New examples of the M13 features in the triggers: `reminder` uses a `not` condition, `announcement` uses `proxy_conditions` (at least 5 online), `welcome-kit` uses `on_failure` with `%failure_reason%`.
  - The long manuals at the top of both files are replaced by a short key reference and a pointer to the editor and `docs/CONFIGURATION_REFERENCE.md`, which already holds the full text; the reference gains the missing Subcommands and `message_other_player` sections. Comments say what each example shows. Empty `aliases:` keys are gone and the sound ids are consistent.
  - The eleven `chain-explorer-*` / `chain-loop-*` triggers were test scaffolding for the dependency tree, not examples; they moved to `tools/check/fixtures/chain-explorer.yaml`, which `M4Check` reads. Example names that existed before are kept.
  - New showcase in the default triggers, "welcome journey" (`journey-start`, `journey-kit`, `journey-rules`, `journey-tip`, `journey-staff-note`): one connected chain that uses `once`, a `not` condition, `run_trigger` in the middle of the actions, two `then` targets with a second hop, and both `on_failure` and `on_error`, so the editor's Chain map and path view have something real to draw. `lobby-greeting` shows one trigger for two events with an `any` group, `cooldown` and `max_times`. Like every default trigger they ship switched off, and `M2Check` still loads them all switched on without warnings. Unlike the removed `chain-explorer-*` scaffolding they are meant to be read: each carries a comment that says what it shows.
- Conditions get help from the running proxy:
  - Value suggestions: the server condition offers the proxy's registered servers as one-click chips, and the VeloAuth method offers its known methods. The condition declares where its suggestions come from (`Builder.leafSuggestions`, `suggest` in the browser schema); `GET /api/live` returns the servers and online players.
  - "Would it run for [player]?": test the conditions as they are on screen, saved or not, against an online player, optionally as their first join or with a login method. Proxy conditions test against the current player count ("Test now"). The answer and a ✓/✗ per row come from the runtime parsers (`ConditionProbe`, `POST /api/conditions/test`), so it is the same answer the trigger would give. Testing saves nothing and runs no action.
  - The plugin supplies the live facts through `LiveFacts` (`ProxyLiveFacts` reads Velocity); without a proxy nothing is suggested and the test says no player is online. `M13F6Check` covers the probe; the browser acceptance runs a test (48 checks).
- "Only when" reads as a sentence:
  - A summary above the conditions says what they mean, built from the tree: "Runs only if the player is on server lobby and does not have permission vip.join." With none: "No conditions: the actions run every time."
  - Each row reads "The player [is on server] [lobby]". One select names the check and whether it must hold ("is on server" / "is not on server"), so a single negation needs no group. A negated condition is stored as `not: [condition]`; a yes/no condition stores `false`.
  - "All of these must be true" / "Any one of these is enough" choose how the rows combine (`any` around the rows in YAML). Nested groups moved behind "Use groups (advanced)"; a tree the simple list cannot show opens there, and the choice survives redraws. Switching views saves nothing.
  - The phrases live in the Condition Registry (`Builder.leafLabel`, `leafLabel(id, negated)`, `label` / `negLabel` / `subject` in the browser schema). YAML is unchanged. `M13F6Check` and the browser acceptance (45 checks) cover it.
- A draft exists only when something changed. `DraftSession.changed()` compares the draft with the file as it was opened (not the number of edits), so saving a value that is already there, or changing a value and then changing it back, leaves no pending draft: it is released (`DraftSessionManager.releaseIfUnchanged`) instead of showing the draft banner and asking for Review & apply. An unchanged draft no longer blocks opening another definition or the hot Enable/Disable switch. The page now clears the draft banner when the server answers `draft: null` (it used to keep the old one). `M13F2Check` covers same-value saves, undo-to-original and switching away.
- Condition groups are named for a person: "All of these", "Any of these" and "Not all of these", each with one line on what it means. `not` is labelled "Not all of these" because the parser negates the AND of its children (with one condition inside, that condition must be false). The labels live in the Condition Registry (`Builder.groupLabel`, `groupLabel(id)`, `groupInfo` in the browser schema); a group without one is shown by its id. YAML keeps `all`, `any` and `not`. `M13F6Check` covers it.
- Condition builder: each condition is one line (what is checked, its value, a remove icon), with the same styled selects as the rest of the page and quiet "+ Condition" / "+ Group" links instead of four grey buttons. It saves itself shortly after a change once every value is filled in ("Fill in every value to save." until then); only a hand-written value the builder cannot show keeps a Save button. An empty list says "No conditions: the actions always run." Checkboxes and the condition builder take the full width of their group, so "Per-player limits" no longer leaves a hole beside the checkbox; group explanations are a tooltip on the heading only. The dev mock serves the condition schema.
- Trigger events read as what happens instead of a grid of ids. Each event has a label, one sentence on when it fires and a group (Player activity, On a timer, Started by another trigger), declared in the Trigger Event Registry (`Event.shown(...)`, `presentations()`); an event registered without one is listed by its id under "Other". The id stays visible, small, beside the label.
  - Scope is a choice between "Each online player" and "Once for the whole proxy", shown only for events that support it.
  - Settings that exist only for the chosen event (servers for a server change, timing for a timer) sit right under the picker (`placement: "event"`, `TriggerSchema.EVENT_GROUPS`).
  - An event that runs once for the whole proxy must be alone, so the picker locks the other choices while one is picked instead of letting the save fail.
  - `M13F5Check` requires a label, description and group for every built-in event; the browser acceptance checks the labels and the lock (40 checks).
- Simplification pass after the overhaul, aimed at fewer controls rather than more explanation:
  - Settings and command fields save to the draft when a value is committed (Enter, leaving the field, a click). The per-field Save and Clear buttons, "Save fields" and "Save events / scope" are gone; emptying an optional field removes it. Ticking several events waits half a second before saving. A condition is still saved with one "Save conditions" button, because it is built in several clicks. The draft and Review & apply are unchanged, so nothing reaches the server configuration without Apply.
  - The redraw after a save keeps the caret in the field the user moved to.
  - "Add action", "Add step" and "Add subcommand" are folded behind one button each; the fold remembers being open, opens to edit an item and opens by itself when it holds unsaved text.
  - Removed per-page text: the source notice, the section and group explanations (now tooltips), the field help under each setting (now the placeholder and tooltip), the list descriptions, the footer note. The preview starts folded. The read-only key list is hidden when the definition has an editor.
  - Fix: a player or proxy condition that was not set yet opened as a raw JSON box (`[]`) instead of the condition builder.
- Overhaul of the Commands and Triggers screens around three questions, each with a numbered heading: 1 "When this trigger runs" / "The command", 2 "What it does" (the action list with its failure tabs, or the console steps), and then the preview. Trigger settings are ordered where, timing, per-player limits, conditions; the then-trigger setting moves under the action lists as "After it runs" because it describes what follows them (`placement` in the field specs, `TriggerSchema.GROUP_AFTER_ACTIONS`). Subcommands are an optional fold that opens itself when the command has any. Unsaved text in the moved setting is kept like any other field. The dev mock now serves field specs so the page can be checked in a browser; `web-browser-acceptance.cjs` checks the order (35 checks).
- Trigger settings read in the order of the question they answer: "When it runs" (events and scope, with its own Save directly under them instead of at the bottom of the page), "Where it runs", "Per-player limits", "Timing", "Only when" (conditions) and "After it runs" (then-triggers). Each group says in one line what it is for (`TriggerSchema.groupHelp`, sent to the page as `groupHelp`), and a line above the settings explains that each Save puts only its own setting into the draft. Setting keys and YAML are unchanged; `M13F5Check` requires every group to have an explanation.
- The built-in Help (`/api/help`) now documents what M13F added: the three trigger action lists (primary, `on_failure`, `on_error`), console steps and one-level subcommands with inactive-field preservation, and troubleshooting for "changed elsewhere", "another definition is being edited" and unsaved-input marking.

### Integration and acceptance (M13F F9)

- Drift suite (`M13F9Check`): what a Command Type owns (an action list, a numbered step list) is now declared by the Command Type registry as capabilities, and how an Action Type is previewed (card kind, rendered or described only) by the Action Type registry. Weditor, Chat and the web views read that metadata; none of them compares a command type id or keeps a list of registry ids any more (`app.js` had one list of action types and several `"sequence"` / `"console_command"` comparisons). The trigger settings also name the keys that have their own control. Behaviour is unchanged.
- Real-browser acceptance (`tools/check/web-browser-acceptance.cjs`, optional like the jsdom check): 33 interaction checks and an axe-core WCAG 2 A/AA scan in Chromium against the dev mock server, wired into `run.ps1` as step 4c. It found and F9 fixed: the mock reported the Draft kind as `commands`, so the page sent a stale revision; untouched selects of the step form counted as unsaved edits; the step and subcommand forms had no layout; the faint text colour and the type hint failed AA contrast.
- `docs/M13F_ACCEPTANCE.md` separates automated, browser and proxy verification and gives the scenario list to run on a real Velocity proxy, which has not been run.

### Parity and interaction (M13F F8)

- `docs/M13F_PARITY_MATRIX.md` lists every Command, Trigger, Condition and Action List operation with its Chat command and its Weditor route, and marks what is read-only in both adapters. `M8hCheck` runs equivalent operation sequences through the Chat commands and through the browser operations the Web adapter calls, from identical files, and requires the same Draft tree for command forms, sequence actions, trigger action lists, console steps, subcommands, trigger settings and conditions.
- Closed the gaps the matrix exposed: Chat can copy an action block (`action copy`), replace a condition in place (`condition set`, `proxy set`) and change several command fields in one draft revision (`change command <name> [type] key=value ...`); Weditor can rename a subcommand in place, as Chat can (`sub rename`), keeping its position and every key.
- Weditor sends the Draft revision with step and subcommand writes too. Before, those two routes were unguarded, so a stale page could overwrite a newer Draft without a conflict.
- Diagnostics from an `on_failure` or `on_error` list now carry that list's key (`on_failure.2.message`) instead of `actions.2.message`, and Weditor points a diagnostic about another list at that list's tab instead of marking a block of the wrong list.
- Problems inside a console step or a subcommand are addressed: `to-run.<key>[.<field>]` and `subcommands.<name>[.<field>]` (a nested action list as `subcommands.<name>.actions.N.<field>`, without a top-level action index). Messages are unchanged; Weditor marks and focuses the step or child row, or the field of its edit form while that step or child is open, and never falls back to a block of the top-level definition. The ignored-alias warning of a subcommand now points at that child's aliases.
- The dev mock server answers the step, subcommand and action-slot routes in the shape of the real ones.
- The jsdom runtime check was out of date with the backup dialog (it looked for buttons that no longer exist) and is repaired; it also covers the F8 behaviour. It only runs when `jsdom` is installed (`NODE_PATH` or `JSDOM_MODULE`); otherwise `run.ps1` prints SKIP.
- Text typed into a command form, trigger settings, step or subcommand form and not yet saved is kept when the form is redrawn (after another field is saved, after a type change, after a conflict reload) and is marked as unsaved. A form that was just submitted is reset.

### Action types and slots (M13F F7)

- An action type's registered fields are now a full contract: key, required, help and value kind (`message` is multi-line text, `fade-in`, `stay`, `volume` and similar are numbers). That contract is also the parser's accepted-key list: `ActionParser` warns `unknown field 'x' ignored` centrally from it, and the per-method allow-lists are gone. `delay` has its own contract (one required field, no `type`), and a step is a delay or a typed action, never both.
- The four places that hold an action list are now Action List Slots in an immutable `ActionSlotRegistry` (part of the `RegistrySet`): command actions, trigger actions, `on_failure` and `on_error`. A slot names its owner and YAML key, whether it is required, whether `run_trigger` is allowed and whether `then` follows, and its placeholders. The loaders parse each list bound to its slot, so the trigger and failure placeholders now have a single definition. Behaviour is unchanged.
- A trigger's `on_failure` and `on_error` lists are edited with the same block editor as `actions`, in Weditor (a tab per list, listed from the slot registry) and in Chat (`actions trigger.on_failure <name>`, `action add|edit|delete|move trigger.on_error <name> ...`). Each list is offered only the action types the parser accepts in that list's context, so a proxy-wide trigger's handlers offer only the player-less actions; deleting the last action of an optional list removes the key instead of leaving an empty list, which the parser rejects. The raw JSON text boxes for the two handlers are gone.
- `M13F7Check` requires, for every slot and for player and proxy context, that the action types the slot offers are exactly the ones the real parser accepts there, that the failure placeholders are readable only in the handlers, and that unknown keys are reported from the contract for every type.

### Conditions (M13F F6)

- Trigger conditions now live in an immutable `ConditionRegistry` (part of the `RegistrySet`): the PLAYER leaves (`server`, `permission`, `first_join`, `auth_method`, `username`), the PROXY leaf (`online_players`), the shared `all`/`any`/`not` groups, each leaf's value shape, and the nesting limit per scope. `ConditionParser` and `ProxyConditionParser` stay separate runtime parsers with their own typed handlers, but they ask the registry which names exist, so their "valid conditions" text, the unknown-condition error and the depth limit come from it. A leaf the registry lists without a parser handler is reported as such instead of being silently honoured.
- The editor reads conditions through the registry: a tree containing an unknown condition, a condition of the other scope (a player condition under `proxy_conditions`) or a malformed node is shown as unsupported and is never edited by node, so Weditor and Chat can no longer write a partial tree over it. Proxy conditions have the same add/remove/group operations as player conditions.
- Chat parses condition values with the registry's grammar per value shape (boolean, one-or-list text, text, exact-or-range count) with the same messages as before. Weditor builds its condition controls from the vocabulary the server sends instead of hard-coded lists; a leaf is edited by its value shape.
- Fix: the Weditor condition builder refused to open a `proxy_conditions` tree whose `online_players` was a plain number, because its whole-number check used an escaped `\\d` inside a regular-expression literal.
- `M13F6Check` pins registry/parser agreement for every leaf and scope, nested group handling, value-shape round trips, unknown nodes and depth limits. The editor now counts nested groups exactly like the parser (it used to count a leaf as a level, so it refused a tree with 8 nested groups that the parser and the Weditor builder accept, which also blocked every edit of such an existing config).

### Trigger events and fields (M13F F5)

- Trigger events now live in an immutable `TriggerEventRegistry` (id, display order, execution context, capabilities, availability note) and the top-level trigger fields in an immutable `TriggerFieldRegistry` (key, required, applicability expression). Both are part of the plugin's `RegistrySet`; `TriggerType` stays the runtime tag the listeners use but no longer carries context or capability data.
- `TriggerFactory` reads the same registries as the editor: the `on` vocabulary and its error text, the known-field set, and the interval/schedule/scope/`server_switch` checks are driven by capabilities instead of event ids. Parser messages and rules are unchanged.
- `TriggerSchema` is built over the registries, so the editor can only offer a setting through a capability the parser also uses. A selected event set resolves to one explicit context, or the editor reports the conflict (for example `schedule` with `join`, or `schedule` with `scope: player`) and never guesses which event wins.
- The event-specific parser warnings and the chain rules now come from capabilities too: `CHAIN_TARGET`, `EVENT_SOURCE`, `AUTH_METHOD_VALUE`, `PLAYER_LEAVING` and `SHARED_JOIN_MOMENT` replace the event-id comparisons for the `join` + `first_join`, `auth_method` and `disconnect` warnings, the chain-depth start check and the "only listens to chain" warning. Warning texts are unchanged. The built `Trigger` answers `listensToChain()`, `startsFromEvent()` and `listensToInterval()` for the runtime, the chain graph and the previews, and `M13F5Check` requires those answers to equal the registry's for every event combination.
- `M13F5Check` sweeps every combination of the eight events and scopes and requires that a field the editor offers is honoured by the real parser and a field it hides is ignored or rejected.

### Editor command domain (M13F F4)

- Command Types now live in one immutable `CommandTypeRegistry` (id, form order, fields, handler), and action types in an immutable `ActionTypeRegistry`, both composed into a `RegistrySet` that the plugin builds once and passes through constructors. There is no static registry, `register`, `unregister` or `reset`; a duplicate id fails when the set is built. The error text `invalid type ... (valid types: ...)` is unchanged.
- `console_command.to-run` has a Step List editor in Weditor and Chat (`steps`, `step add|edit|delete|copy|move`). It reads and writes the YAML mapping only: stored keys and their order are kept, a new step gets the next free number and never overwrites a key, unknown keys inside a step are kept, and step values are checked with the parser's own rules.
- Commands have a one-level subcommand builder in Weditor and Chat (`subcommands`, `sub add|edit|delete|move`). Names follow the parser and collide case-insensitively. Aliases on a subcommand stay in the file and show as inactive; the builder never writes or removes them.
- Behaviour change: switching a command's Type no longer deletes fields the new Type does not use. They stay in the file, the form lists them as inactive, and `unset` / the Remove button removes one explicitly.
- The command form shows the parameters read from the `command` text; the text stays the only thing written.
- Fix: reordering, duplicating or removing a `to-run` step left the old entries in place, because the edit merged into the existing section. A new replace operation rewrites the mapping.

### Editor value codec (M13F F3, command form)

- Saving the Weditor command form no longer rewrites fields the person did not change. Previously every non-empty field was written back as the text it displayed, so `aliases: [a, b]` became the string `a, b`, a list-of-lines `message` became one comma-joined string, and a boolean `enabled` became text. A new `FieldCodec` decodes and encodes each field by its `FieldKind` against the stored node: unchanged text is a no-op, a List or scalar keeps its stored shape, `enabled` text becomes a boolean, and text can never overwrite a structured field such as a sequence's `actions`.
- A line-list `message` is now shown one line per row in the form instead of comma-joined.

- The same codec now drives action blocks. Saving a block no longer rewrites unchanged fields: a list-of-lines `message` stays a List (and shows one line per row), numbers such as `stay` or `volume` stay numbers instead of becoming strings, and a number typed over a stored decimal stays a decimal.
- Fix: editing `fade-in` or `fade-out` on a title block through the form or Chat failed with 'not valid for a title action', because the field name was folded like a type id (`fade_in`) before matching.

- Trigger fields that the parser accepts as a scalar or a List (`from`, `to`, `at`, `days`, `then`) keep their stored shape: re-submitting the same content no longer rewrites `then: other` as `then: [other]`, one item over a scalar stays a scalar, and several items become a List.
- Regression gate: `M13F3Check` now submits every shipped default command, sequence action block and trigger exactly as the editor shows it and requires the Draft to stay untouched.

### Editor Draft boundary (M13F F2)

- Opening another target while the Draft holds unsaved edits is refused instead of silently discarding them: Web answers `409 DRAFT_SWITCH_REQUIRED` naming the held and requested targets, and Chat shows the same message. A Draft that was only opened is replaced as before, and a newer chat operation still supersedes a chat operation whose Confirm/Cancel is unanswered.
- Web mutations (command form/field/actions, trigger settings) accept an optional `revision`. A stale value answers `409 REVISION_CONFLICT` with the current revision and Draft summary and changes nothing; requests without `revision` stay unconditional.
- Weditor sends the Draft revision it last saw with every Draft-mutating request (command form/field/actions, trigger settings) and runs those requests one at a time. After a `REVISION_CONFLICT` it adopts the server Draft and reloads the definition so the change can be reviewed and repeated; a blocked target switch names the held and requested targets. The mock server mirrors both responses.

- Chat's `form` and `actions` views now read the actor's open Draft (falling back to the live configuration when there is none), matching Weditor, so an edit is visible in Chat before it is applied. `draftCommandForm` and `draftActionList` remain as aliases of the single Draft-aware read.

### Editor reliability (M13F Gate B)

- Commit a multi-operation form save (Trigger event/scope settings, Command whole-form save) as one atomic Draft batch: one revision, one cancel-token rotation and one validation invalidation. A rejected operation now leaves the Draft untouched, and a semantic no-op no longer advances the revision.
- Restore the `proxy_conditions` hint when player `conditions` are refused on a proxy-wide trigger, and align the stale Weditor trigger-settings assertions in `M10eCheck` with the schema-driven `app.js`. The full regression suite is green again.

## 1.2.0-beta.5 — Backup Recovery, Editor Reliability, and Explorer Polish (Pre-release, 2026-10-29)

**Controlled pre-release for testing, not a production-validated stable release.** The project owner reports 100% pass for the full regression suite on merged code revision `22efa503` (2026-10-29). Re-run the build and full suite on the exact versioned beta.5 candidate. Broader real-browser/proxy acceptance for M10–M12 and real VeloAuth integration remain outstanding.

### Editor follow-up from live QA (verification pending)

- Make web and in-game `Enable`/`Disable` hot toggles: write the single enabled flag immediately without opening a draft or requiring `Review & apply`. Each real change uses the shared backup, validation, atomic write, reload and rollback path; repeating the current state is a no-op.
- Refuse a hot toggle when any admin has an unapplied draft targeting the same YAML file, avoiding stale draft fingerprints and lost work. Add regression coverage for immediate persistence, backups, no-op requests and same-source draft conflict.
- Preserve existing YAML presentation when hot toggle needs to add a previously missing `enabled` field: insert only the field into block-style source when the node marks are unambiguous, otherwise use the existing serializer fallback. Existing scalar-only edit formatting preservation remains unchanged.
- Preserve existing YAML presentation for scalar-only edits: patch the changed scalar tokens in the original source only when the document shape/order is unchanged and the patched node tree matches the validated draft. Structural edits still fall back to the normal serializer.
- Fix the active Commands/Triggers tab so it closes the Backups overlay even when the selected kind is unchanged, and ignore stale navigation callbacks when switching tabs quickly.
- Apply subtle press/hover feedback to Recovery controls and respect reduced-motion preferences. Added YAML-source and web-navigation regression checks. The project owner reports the full regression suite passed on merged revision `22efa503`; rerun the build and runtime/browser checks against the exact versioned candidate before publishing.

### M12 — Backup Browser and Safe Restore (QA in progress)

- After a confirmed restore, refresh the open command/trigger detail and preview from the authoritative server data, clear a matching stale enabled override, and discard a detached draft only when it targets the restored YAML file.
- Add explicit, confirmation-gated deletion of individual retained backup snapshots. Deletion uses an opaque backup ID, checks edit permission on the server, only deletes an inventoried regular snapshot inside the expected backup directory, and never modifies the live YAML target. Unrestorable snapshots can still be selected for deletion.
- Added backend regression coverage for permission denial, single-snapshot deletion, live-target isolation and replay refusal, plus web runtime coverage for the delete button and irreversible-action confirmation.
- Added a shared backup inventory and restore service for retained `commands/` and `triggers/` YAML snapshots.
- Added paginated backup browsing, snapshot inspection with bounded diffs, and token-bound review/confirmation flows in the in-game Chat editor and Weditor.
- Restores use opaque server-issued IDs and the shared validation, write/reload, pre-restore recovery-backup, and rollback path; clients cannot choose filesystem paths or confirm a restore by setting a browser flag.
- Integrated `M12aCheck`–`M12dCheck` into the full regression runner. The project owner reports the full regression suite passed 100% on merged revision `22efa503` (2026-10-29), including the foreign-actor restore-code regression. `M12cCheck` now covers foreign-attempt/owner-success/replay-refusal. A further web helper fix limits empty-attribute presence semantics to actual HTML Boolean attributes and preserves explicit ARIA true/false strings; the updated runtime harness covers both. The full suite, updated runtime harness, and Maven build must be rerun against the exact versioned beta.5 candidate. Broader real-browser and real-proxy QA remains in progress.

### Explorer source fidelity and startup/editor polish

- Preserve command and trigger definition order from the source YAML in the Explorer while keeping file/folder navigation predictable.
- Refresh YAML source metadata for Explorer requests, fetch all definition pages before calculating per-file counts, and log distinct source-scan problems so unreadable files are diagnosable.
- Use a terminal icon for Commands and a lightning-bolt icon for Triggers in both Explorer and backup file groups instead of the ambiguous `Y` marker.
- Add the cyan/blue VC startup banner with a clear V shape, editor-accent branding, and terminal-aware ANSI colour fallback.
- Keep startup output as independent log lines so interleaved plugin logs cannot break a framed banner.
## 1.2.0-beta.4 — Editor Safety and Visual Configuration Improvements (Pre-release, 2026-10-26)

### Highlights

- Web editor sessions now slide: `session-ttl` is an inactivity window renewed by every authenticated request (hard cap 8 hours after sign-in), so active editing is no longer interrupted. Idle listener shutdown is unchanged and still counts browser activity.
- Move plugin-owned bookkeeping (`state.json`, `.editor-owned-sources`) into `.internal/` in the data folder; legacy files are migrated automatically on first start, and future temp/generated files should use `InternalFiles`.
- Embed safety warnings directly in the persistent `.internal/state.json` and `.internal/.editor-owned-sources` files; older state files are rewritten with the warning while preserving player history, and existing v2 manifests are upgraded on startup.
- Disable web-editor apply when the server's semantic diff contains no effective changes.
- Render Commands and Triggers in a VS Code-style directory/YAML/definition Explorer, with compact tags and independent scrolling panes.
- Expand the shipped trigger examples from 10 to 21, adding disabled-only nested `run_trigger`/`then` trees, multiple targets, and a bounded loop for safe Explorer testing.
- Keep static descendant links visible beneath disabled or non-chain targets while marking where the runtime path stops, so disabled default examples still demonstrate the full configured graph.
- Show trigger chains in a top-down, collapsible Explorer tree, distinguish `run_trigger` action steps from `then` links, explain their different timing, and stop following branches that cannot accept `on: chain` calls.
- Pass `then` targets and trigger events as structured data to the Explorer, so collection-count summaries such as `2 item(s)` are never mistaken for trigger names.
- Add allow-listed YAML file management for commands and triggers: list/read metadata, create empty source files, rename files, and delete them with a backup plus reload rollback. The bundled `default.yaml` can be renamed or deleted after explicit confirmation; manual files also require confirmation for destructive operations.
- Recreate bundled `default.yaml` only when the corresponding YAML directory is empty after an allowed file operation; deleting a custom file does not reseed the default while another YAML source remains.
- Keep `DefinitionFileManager` usable in read-only dry-run fixtures without a write engine; list operations remain available and file mutations fail cleanly. Require explicit confirmation for default-file rename/delete in both the UI and backend, while keeping unconfirmed requests refused.
- Let Add command/trigger select the destination YAML file in the Explorer or Add form; resolve the basename against the server's allow-listed file list and keep the new definition in the draft until Review & apply. All allowed YAML sources remain editable; source provenance determines whether an additional console/chat confirmation is required.
- Verify editor-owned YAML provenance with a versioned manifest containing a source UUID, SHA-256 content hash and filesystem identity. Never infer editor ownership from an underscore prefix; stale fingerprints, missing identities and legacy filename-only records fall back to manual confirmation. Draft fingerprints also include filesystem identity to catch same-content replacements between Review and apply.

### Field-specific validation feedback

- Validation errors now mark the matching input invalid immediately, without requiring a click on **Locate**.
- Field targeting uses the parser's explicit field name and the active editor context; it no longer searches arbitrary words in the diagnostic or picks the first input as a fallback.
- Editing a field clears only that field's stale highlight/toast. Other fields that remain invalid stay marked until edited or a new validation result arrives.
- Required action-field errors are shown per field, and the static asset versions were bumped so browsers fetch the corrected UI.

### Persistent web-editor session after console apply

- A successful `/velocityconduit weditor apply <code> confirm` now consumes the one-time code and closes the draft without logging out the browser session. The existing tab detects the closed draft and refreshes when the operator returns, so another edit can start without a new pairing link; normal session expiry, logout and web-listener shutdown still apply.

### Contextual validation toasts

- Replaced persistent inline validation messages in the interactive command/action/trigger editors with automatically dismissed toasts that include the definition and field/action context where available.
- Added a **Locate** action to validation toasts. It scrolls to and highlights the matching field or action block when the parser feedback can be mapped; generic or numerous diagnostics offer a route to Review & apply.
- Validation toasts clear when the user edits the relevant form or a new validation result arrives. Required action fields are reported on submit rather than leaving a permanent message under the form; full validation details remain visible in Review for safe decision-making.

### M10 add-definition workflow (GH #35)

- Added **Add Command** and **Add Trigger** entry points to the web editor. A new definition is created as a disabled placeholder in the authenticated user's detached draft only: no file is written and no reload happens until the shared Review & apply path runs.
- A new Trigger must name a starting event; the new definition then opens directly in the command form / trigger settings and the action block editor. The trigger settings form edits events and (for interval triggers) scope through the shared `TriggerEditor`, so the vocabulary cannot drift from the parser.
- Names are validated server-side for charset and length (max 64), and a name that already exists in any loaded source — built-in default, editor-managed, or hand-written — is refused before any draft is opened, so a failed Add never replaces or corrupts the open draft.
- The web routes reuse the existing permission checks, target allow-list, and detached-draft lifecycle; there is no separate validator, permission model, or write path. Client-supplied filesystem paths are never accepted.
- Added `M10hCheck` (wired into `run.sh` / `run.ps1`): draft-only creation for commands and triggers, draft-aware detail/form/action/settings views, name charset/length/duplicate rejection, permission and CSRF refusals, discard-leaves-no-trace, a successful apply to the managed target, and rollback on a rejected reload for a never-written target.
- Updated `docs/M10_WEB_EDITOR_SCOPE.md`, the README, and the built-in help/quick-start to distinguish definition-level Add from adding an action block. The local mock server (`mock-server.js`) supports the add and trigger-settings routes for demos.

### M10 web-editor security hardening (M10g)

- The web apply route no longer applies a privileged change. A built-in default target or a draft containing a privileged console action returns `409` with a one-time apply code; the operator confirms it with `/velocityconduit weditor apply <code> confirm` in the console or chat. Ordinary managed edits still apply directly from the browser. Browser-supplied `confirmed` is never the authority.
- Added `editor.web.allow-lan-http` (default `false`). With the default, a wildcard bind accepts only loopback and the configured `public-base-url`; the local-IPv4 Host/Origin allowances are disabled, so the plain-HTTP path that would send the session cookie in the clear is off unless the operator explicitly opts in.
- Added `editor.web.trusted-proxies` (default empty). The rate-limit key is the direct TCP peer unless the peer is listed, in which case the first `X-Forwarded-For` hop is used; a client can no longer raise its own budget by spoofing the header.
- Opening the listener (`/velocityconduit weditor start`) now requires edit permission (`velocityconduit.editor.edit`) or the console; browse permission alone no longer opens a port.
- The web UI pauses its listener-activity heartbeat while the tab is hidden, so a backgrounded tab cannot keep the listener alive indefinitely.
- Note: the editor's default local HTTP port is `38123` (the M10a design example showed the earlier `8123`). Existing `config.yaml` files are preserved on upgrade, so set `editor.web.port` there manually if needed.

### Validation status and limitations

- The complete regression script has not been run against this exact beta.4 candidate. Run `tools/check/run.ps1` on Windows or `bash tools/check/run.sh` on POSIX and require `ALL CHECKS PASSED` before publishing a release artifact.
- Real Velocity-proxy validation remains outstanding; automated checks and the owner-reported browser smoke test are not substitutes for a real-proxy pass. Real VeloAuth integration testing also remains outstanding.
- This is a controlled pre-release, not a production-validated stable version. Keep a backup of the proxy configuration before upgrading.

## 1.2.0-beta.3 — Contextual Dry Run Pre-release

This is a controlled pre-release built on the M8 editor baseline. It includes the optional F2 contextual dry-run extension merged after beta.2; it is not a stable release.

### Highlights

- Added `editor dryrun` tracing for hypothetical trigger context, including event matching, conditions, and bounded `run_trigger` chains.
- Made predictions conservative: actions are only marked `WOULD_EXECUTE` when the modeled trigger path is known to pass; unknown or non-simulatable conditions do not produce definite action predictions.
- Corrected chain-path reporting so missing, disabled, or non-chain targets stop caller prediction, and documented simulation boundaries.
- Added M9a–M9d pure-logic regression checks for the contextual dry run and review fixes.
- Synchronized the Maven artifact version and the version displayed by `/velocityconduit info` to `1.2.0-beta.3`.

### Validation status and limitations

- The full regression script (`tools/check/run.ps1` on Windows or `bash tools/check/run.sh` on POSIX) has **not been verified on this exact beta.3 source revision**. Run it before relying on the artifact.
- F2 still needs a real Velocity-proxy click-through; pure-logic checks do not replace this release gate.
- The project owner reported the M8 editor real-proxy click pass complete on 2026-10-20. M7 real-proxy validation and real VeloAuth integration testing remain outstanding.
- F3 live execution trace is not included. Dialog support remains deferred.
- Backend command success/failure cannot be observed for `player_command` with `runs-on: backend`.

This is a pre-release for controlled testing. Back up the proxy configuration before upgrading; do not treat it as production-validated.

## 1.2.0-beta.2 — M8 Editor Pre-release

This pre-release completes the M8 chat-first in-game configuration editor milestone and prepares it for broader real-server testing.

### Highlights

- Added the chat-first Commands/Triggers browser with search, pagination, details, and safe CRUD workflows.
- Added schema-aware command forms, action-list editing, trigger/condition editing, chains, and failure/error handlers.
- Added detached drafts, parser-backed validation, safe writes, backups/rollback, stale-draft protection, and preservation of unknown YAML fields.
- Added semantic configuration diffs and a static Execution Flow Preview that does not execute actions.
- Hardened confirmations with per-operation tokens, permission/ownership checks, and concurrency-safe draft transitions.
- Improved Rename/Copy prompts, multi-word action-field parsing, Show/search routing, and chat listing readability.
- Kept hand-written YAML supported and backward-compatible; no backend plugin/mod is required for the chat-first editor.

### Validation and limitations

- Automated editor and runtime regression checks are included under `tools/check/`; run `tools/check/run.ps1` (Windows) or `tools/check/run.sh` (POSIX) on the exact release commit before treating the artifact as production-ready.
- The project owner reported completing the M8 real-proxy click pass on 2026-10-20 with no further issues observed.
- F2 contextual dry run and F3 live execution trace are not included in this release; both remain optional extensions under consideration and do not block the M8 F1 baseline.
- Real-proxy validation for M7 and real VeloAuth integration testing remain separate outstanding validation items.
- Dialog support remains deferred because the required API was unavailable.
- Backend command success/failure cannot be observed for `player_command` with `runs-on: backend`.

This is a pre-release, not a stable release. Use it for controlled testing and retain a backup of the proxy configuration before upgrading.

## 1.2.0-beta.1 — First Beta

First beta release of VelocityConduit after the M0–M7 implementation cycle.

### Highlights

- Refactored execution through the shared Action/ExecutionContext layer.
- Added sequence actions, delays, titles, action bars, boss bars, and sounds.
- Added join, first-join, server-switch, disconnect, and auth-success triggers.
- Added trigger conditions, persistent limits/state, reload safety, pruning, and /velocityconduit state administration.
- Added trigger chains, retries, loops, and runtime chain limits.
- Added optional VeloAuth integration and %auth_method%.
- Added console_command and player_command actions.
- Added player-scoped and proxy-scoped intervals plus scheduled proxy-wide triggers.
- Added on_failure and on_error handlers with explicit action outcomes.
- Added proxy_conditions for proxy-wide trigger execution based on online_players.
- Expanded automated regression coverage through M7 and Adventure 4.26.1 / 5.2.0 compatibility checks.

### Known Limitations / Beta Status

- Real-proxy validation is still pending for M7 (M4–M6 validated by the project owner, 2026-10-19).
- Real VeloAuth integration testing is still pending.
- Dialog support is deferred because the required API was unavailable.
- Backend command success/failure cannot be observed from player_command with runs-on: backend.

This beta is intended for controlled testing before a stable release.
