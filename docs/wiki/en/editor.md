# Commands and Triggers

The **Commands** and **Triggers** tabs share one layout: the list of your files on the left, the page of the selected definition on the right.

On a phone or in a narrow window (up to 820 px) the list and the page are two screens. Tap a definition to open it; the bar at the top (**‹ Commands** or **‹ Triggers**) or the browser's Back returns to the list where you left it. Each tab keeps its open definition. On those screens the buttons that move, copy and remove an action, a step or a subcommand are in the **⋮** menu at the end of its row.

## The list

- Definitions are grouped by YAML file. At the bottom of the list stands how many there are, or how many a search found.
- **Preset**, first in the row over the list, starts a command or a trigger from a [preset](#presets) or from nothing.
- **New file**, **Import** and **Export** beside it create a YAML file, import YAML and export everything. In a narrow list they are icons without a name; on a very small screen a **⋮** menu holds them.
- The magnifier after them, or the `/` key, opens the search. It filters by name, type, summary or file; a type is found by its name on the page or by its id in the YAML. **Esc** clears what you typed, and then closes the search.
- The funnel arranges the list: **By file**, **By event** (commands: **By type**) or **By the first word of the name**, and shows **Only what needs a look**, **Only what is off** or what is **On, but has not run** lately. Your browser remembers the arrangement.
- With more than 200 commands or triggers, all files are closed at first and one is open at a time.
- **Ctrl+K**, or the magnifier at the top of the page, goes to any command, trigger, setting, page or Wiki article from wherever you are: type a part of its name and press **Enter**. Before you type it lists what you opened lately.
- A yellow dot behind a name marks the command or trigger that has unsaved changes.
- The button at the end of the row folds or unfolds all files.
- The small tab on the edge of the list hides it, and so does **Ctrl+B**. Press Ctrl+B again, or click the narrow strip that is left, to bring it back.
- On a file, **+** adds a command or a trigger to it. Its **⋮** menu renames, exports or deletes the file, opens its backups and saves the whole file as a preset.
- To rename or delete **one definition**, select it and use the **⋮** menu beside its **Enabled** switch. Either one goes into your draft, and nothing is written until you press **Save**. A command's `command:` text follows the new name; anything else that refers to the old name (a trigger's `then` list, for example) is yours to change.
- The tag on a file says where the file comes from: **Weditor** (made in this editor), **default** (the file that comes with the plugin) or **by hand** (written outside the editor). All three are edited the same way. Renaming a default or hand-written file asks you to confirm first. Deleting one also needs a one-time command in the proxy console, and a deleted default file is not made again.
- **On a Windows server** a file made in the editor is tagged **by hand**, and is renamed or deleted with the same questions as a hand-written one. The editor can tell its own files from others only by the file's identity on disk, which Java does not give on Windows, so it takes the safe side. Nothing else changes: the file works and can be edited as usual.

## Presets

A preset is a ready-made command, trigger or group of them that asks a few questions first: which server, how often, what to say. The plugin comes with more than twenty, and you can [save your own](#save-as-preset).

### Add from a preset

1. Choose a preset. **What do you want to do?** has the six that most people begin with: it is on the [Overview](#overview) of a new server and, on a wide screen, beside the list while nothing is open. **Preset** over the list has all of them: search by name, or pick a group. **Blank command** and **Blank trigger** start from nothing instead.
2. Give it a **name** and answer the questions. For a single command the name is what players type; a server shortcut is called like the server you choose, until you type another name. When a preset makes several definitions, the name goes in front of each one: `tour` gives `tour-start`, `tour-rules` and so on.
3. Look at the result beside the form: a **Preview**, the **YAML**, and the files that will be written.
4. Press **Save**. A panel says what happens from now on: who can type the command, or when the trigger runs next. **Change more** opens what you made.

- A name that is in use is refused, in any letter case: a definition, another command's name or alias, or a file. **Use …** fills in a free one.
- What you add is switched on. Turn off **Switch on as soon as it is saved** to add it switched off.
- It goes into a new file with the name you chose, in the commands folder, the triggers folder or both. No existing file is changed. All of it is written, or nothing.
- Afterwards it is an ordinary definition. Edit it as you like; it keeps no link to the preset.
- **Uses the console** marks a preset with a console or backend action. It needs the privileged permission, and **Get the console code** takes the place of **Save**: run the one-time command it shows in the proxy console or in chat.
- **Needs …** names a plugin the preset uses. When that plugin is not on the proxy you can still add the preset; it starts working once the plugin is installed.

### Save as preset

Any command or trigger can become a preset, in any file, whoever wrote it. Choose **Save as preset** in the **⋮** menu of the open definition or on its row in the list. In the **⋮** menu of a file it takes everything in that file.

1. **Preset name**: it must differ from your other presets and from the built-in ones. Capitals, accents and spaces make no difference. You can replace one of your own.
2. **What goes in**: the definition and the triggers it starts. Untick what you do not want.
3. **What to ask each time**: the servers, permissions, times and texts that were found. Tick those that change from one use to the next (50 at most) and write the question for each. The rest stays as it is now.
4. Press **Save preset**. It is under **Your presets** the next time you press **Preset**.

A preset leaves out the aliases of a command, because two commands cannot share one. Saving a preset does not change the definition it was made from.

The **⋮** menu of one of your presets downloads or deletes it. Deleting or replacing a preset asks first and keeps a [backup](backups#backups-of-presets); what was made from it stays. To hand a preset to someone or to write one by hand, see [Preset files](import-export#preset-files).

### Presets in chat

| Command | What it does |
|---|---|
| `/velocityconduit editor presets` | lists them, each with its id |
| `editor presets use <id>` | shows the questions with their usual answers, and the plan |
| `editor presets use <id> name=news every=30m message="Vote for us!"` | the same with your answers; put quotes around an answer with spaces |
| `editor presets save <id> from command <name>` | keeps a command as a preset; `from trigger <name>` for a trigger |

`use` writes nothing yet. Finish with `editor import review` and the `confirm` command it shows. Add `enabled=no` to add it switched off. A preset saved from chat takes the triggers that the definition starts along, and asks for the servers and permissions it found; use Weditor to choose.

## A definition's page

| Tab | What it holds |
|---|---|
| **What it does** | The settings and the actions, as a form or as [YAML](#yaml). This is where you edit. |
| **Try it** | A [dry run](#dry-run) for a player you describe. |
| **Recent runs** | For a trigger: [what happened to it lately](#recent-runs). |
| **Links** | The definitions it starts; for a trigger also those that start it, with a map of the whole chain. See [Trigger chains](chains). |

A change goes into your draft as soon as you press **Enter** or leave the field, in an action as in a setting: there is nothing else to press. The bar at the bottom then offers **Save** (or **Ctrl+S**), **Review changes** and **Discard**. Its two arrows take back the last change and put it back, one at a time and as often as you like; **Ctrl+Z** and **Ctrl+Y** do the same. While you are typing, they belong to the field, as everywhere. Commands and triggers have a draft each, and a draft holds one definition at a time.

A list with more than a dozen entries, such as the players, the servers or the events, can be searched: open it and type a part of the name. Capitals and accents make no difference. It shows the first 50 and says how many more there are; the arrow keys, **Enter** and **Esc** work as in any list.

The **Enabled** switch does not wait for a save: it takes effect at once. It is refused while anyone has an unsaved draft for the same file.

A line leads from the clock of your session to what is open, and on through its parts and actions in the order they run. While the definition is off, the light ends at the switch.

### More options

A page shows the parts that a definition uses. Those that are optional and empty are in the last part, **More options**. Press it, and a search slides out, as for an action: each part has a line that says when you would want it. Choose one to add it to the page.

- A part that holds something is always shown.
- One that you added and left empty is back under **More options** the next time you open the definition.
- **Always show every part**, at the end of that part, keeps every part on the page. Your browser remembers the choice.

### YAML

**Form** and **YAML**, at the top of **What it does**, are two views of the same definition. **YAML** shows it as text with its comments, and with the changes of your draft before you save them. **Copy** takes all of it.

**Edit** lets you type it. **Put in the draft** checks the text and adds it to your draft, and the form shows it as well. Nothing is saved until you save the draft, as with every other change.

- Your comments and your way of writing are kept. The rest of the file is not touched.
- A mistake is shown with its line, and your text stays. Often it is a text with a colon or a sign such as `%` or `@` at its start: put that text in quotes.
- Keep the first line (`commands:` or `triggers:`) and the name under it. To rename, use the **⋮** menu.
- **Tab** and **Shift+Tab** move lines in and out. **Ctrl+Enter** puts the text in the draft. To leave the text with the keyboard, press **Escape**, then **Tab**.
- A definition that uses YAML anchors (`&name`, `*name`) has no **Edit** button: change it in its file and run `/vc reload`.

## A command

- **Command** holds the type, the line players type and the fields of the chosen type. A required field is marked with an asterisk. What can be typed after the name stands below it, a row for each argument: its name, its kind, and whether it may be left out. The aliases, the permission, the cooldown and all else a command can ask for are under [More options](#more-options) until you use them; see [Commands in depth](commands).
- **Cooldown** makes the same player wait between two runs, such as `30s`, `10m` or `2h`. They are told how long is left. Each subcommand has its own, or none. Players with the permission `velocityconduit.cooldown.bypass` never wait, and a proxy restart clears every wait.
- **Actions** is there for the type **Sequence** (`sequence`): add, edit, copy, reorder or remove actions; they run from top to bottom. **Add action** opens a search: type what it should do, such as `sound` or `countdown`. For **Console steps** (`console_command`) it lists the steps, which run in order.
- **Turn into actions**, beside the type, writes a short form such as a broadcast or a server shortcut as a list of actions, so that you can add a sound, a pause or a branch to it. It shows which lines change first.
- **Other ways to type it**, under **More options**, adds a branch with arguments and actions of its own.
- **Subcommands** holds commands below this one, up to eight levels deep, each with its own type, fields and actions. A command of any type can have them; while there are none, they are under **More options**.
- A field that the chosen type does not use stays in the file and is listed on the page. It is used again when you change the type back.

## A trigger

1. **When it runs**: under **Starts when**, choose one or more events, and set the details and the timing of those that have them. **Only when** and the per-player limits are under [More options](#more-options) until you use them.
2. **Actions**: what the trigger does, from top to bottom. **On failure** and **On error** under **More options** (`on_failure` and `on_error` in the YAML) add a branch under the actions, with a list of its own: what to do when an action fails or breaks with an error.
3. **After it runs**: the triggers to start once every action has finished; also under **More options** until you use it.

### Only when

What starts a trigger, a condition and the type of a command are chosen as an action is: a search opens right there, with what is often used first and the rest in groups. Type what you mean, for example `kick` or `rank`, or take one from a group. **Esc** closes it.

The conditions are drawn as a circuit on the line of the page. The line goes into every condition at its left and comes out at its right. From there it runs through the gates and back to the lamp, and on to the actions.

- **+ Condition** adds one. As soon as there are two, their lines run together in a gate.
- Press a gate to choose what it does. **AND**: every one has to be true. **OR**: one is enough. **XOR**: exactly one, not more.
- **+ or** beside a condition gives it a gate of its own, for something else that can stand in for it. In a list with an OR gate the same button is **+ and**. When only one condition is left at such a gate, the gate goes.
- **+ not** beside a condition turns it round. Its words say so, as in *is not on server*, and the line enters it through a small triangle with a circle, the sign of a NOT. Beside a gate it turns the whole list round, so that the trigger runs when the list does not hold. **− not** in the same place takes it away.

The sentence at the lamp says the same in words: *Runs only if the player is on server lobby and has permission vip*.

While it is folded away, **Only when** says beside its name what has to be true.

Under that sentence, choose a player who is online now and press **Would it run?**. Nothing runs. Whatever holds lights up, and where the answer is no, the line is dark from there on. While nobody is online there is nobody to choose.

> Conditions are a gate. While they do not hold nothing runs, not even **On failure**.

## Actions inside actions

**Choose**, **By chance**, **Repeat**, **For each player** and **Wait until** hold actions of their own. They hang from the line as branches, each with its own **+** at the end. What comes after the branches is on the line again.

- **Its condition or its weight** stands at the beginning of a branch; press it to change it. The buttons beside it move, copy and remove the branch, and **Another branch** adds one.
- **An arrow** at the beginning folds a branch. Folded, it says how many actions are in it.
- Open an action, and **For whom** and **Only if** stand below its fields. The funnel on its row sets **Only if** as well. Once set, both stand on the row.

What each of them does, with examples: [Actions in depth](actions).

## Text tools

Every field that holds a text players see has a row of tools above it. Select some words, or none for the whole text, then press:

- **Colour**: the 16 colours of the game, four blends from one colour to another, or your own.
- **B**, *I*, U and S: bold, italic, underlined, strikethrough. On a phone they are under **Style**.
- **Link**: open a web page, run a command, put a command in the chat box, or show a text on hover. Click into a link to change or remove it.
- **Insert**: what the text can say about this run, such as the player's name or their server, by what it means and with an example. A command, a value to store and every other field that takes placeholders has **Insert** too, at the end of its line.

The tools write tags such as `<gold>`, which you can edit by hand as well. **Ctrl+Z** takes a change back. A text that uses `&` codes shows **Change to tags** instead: it rewrites the codes, and the text looks the same.

A placeholder in the address or the command of a link is not filled in, so Weditor refuses it there.

**Make it move**, below a title, an action bar or a boss bar, opens its text in the creator of [animations](animations).

**Menu**, **Dialog** and **Sidebar** are made on a game screen of their own: see [Menus, dialogs and sidebars](menus#make-one).

## Preview

**Preview**, below the actions, draws what the player gets: the messages, titles, action bars, boss bars, animations and sounds. Its switch chooses **Rendered** (roughly as in the game) or **Raw** (exactly the text in the file). A step that acts on the server is only described: the preview never sends a message, plays a sound or runs a command. A message field also names the format the server detected. See [Message formats](text-formats).

## Show me

**Show me**, beside the name of a command or trigger, plays all that can be seen of it: on a game screen in Weditor, and in the game for you alone. That is messages, titles, action bars, boss bars, [animations](animations), sounds and the waits between them, with your own name in the placeholders. Your unsaved changes are part of it. Weditor offers it after **Save** too.

- **The screen** has the letters, the places and the size of the game's default window, and needs nobody online. Press a step beside it to go there, or pull the bar under it. The buttons there turn on the sound, change what is behind the text and save it as a GIF.
- **Nothing else happens.** Commands, moves to another server, variables and the triggers it would start are left out and listed. Nothing is counted: no cooldown, no limit, no recent run.
- It plays also when the definition is off, or its conditions would not let it run. To find out whether it would run, use [Try it](#dry-run).
- A message to everyone is shown only to you.
- Of several branches one is played: the first, or the one that comes most often. Choose another beside the screen. **Repeat** plays its first ten turns.
- A wait is cut to 5 seconds, a boss bar or a title that stays longer goes away after 10, and an animation ends after a minute. The real time is shown beside it.
- A value that only a real run knows, such as what somebody typed, stands as `<message>`.
- **Stop** ends it in the game, and **Play it again** plays it once more. For a command with subcommands, choose which one to see.

To see it in the game you have to be on your network. If you opened Weditor from the console, press **Choose a player**; they are told that it is a preview. Show me needs the edit permission.

In chat: `/velocityconduit editor play trigger welcome`, or the **[See it]** button of a definition. A subcommand comes after the name. In the console the player comes first: `/velocityconduit editor play command rules Steve building`.

## Validation

The problems the server finds are listed under **Review changes** and marked on their fields. Select a problem to go to its field. A draft with errors cannot be saved.

A definition with console or backend actions is saved from the console. The **Save** button then reads **Get the console code** and shows a one-time command, `/velocityconduit weditor apply <code> confirm`, to run in the proxy console or in chat.

The code works once, for five minutes (`editor.web.apply-ttl`), and only for the draft as it was when you got it. Weditor tells you what became of it: saved, not saved and why, or run out. After it ran out, or after another change, save again for a new code.

## Dry run

A dry run shows what would happen, without anything happening: nothing runs, nothing is sent, nothing is saved. It is the **Try it** tab of a command's or a trigger's page. It uses your unsaved changes to that definition when you have some, otherwise the definition as saved.

### A trigger

1. Choose one of the trigger's **events**, or none to check only its conditions.
2. Fill in what to assume: the **player**, the **server** they are on, and **their permissions**. Permissions start as **No permissions** (an ordinary player); choose **Every permission** (like an admin) or **Only these…** to type a list.
3. Open **More facts** only when the trigger reads them: the login method, how many players are online, a first visit. A `first_join` event is always a first visit.
4. Press **Dry run**.

The result says whether the trigger **would run**, then lists each check (the event, the conditions) and what it would do.

When only another trigger starts this one, the tab names the triggers that do. Dry run one of those to see the whole chain.

### A command

1. In **What the player types**, type the line, for example `/warp lobby fast`. The command's own line is shown under it (`/warp [target:word] [note:greedy_string?]`). Press **Enter** or **Dry run**.
2. **Who types it** and **The server they are on** are about the player typing, not the line: a player name the command takes goes in the line.
3. **Their permissions** start as **Every permission**, to see what the command does; choose **No permissions** or **Only these…** to see who may use it.

The line is read exactly as the proxy reads it, so the result shows which arguments it gets, which subcommand it reaches, whether the permission is held, and what it would do with the typed values filled in. A line that does not fit says why: what is still missing, what is left over, or which subcommands there are.

### Reading the result

At the top, **Would run**, **Would not run** or **Cannot tell from these facts** sums it up. Below it, each check is a sentence with a mark:

| Mark | Meaning |
|---|---|
| ✓ | it holds for what you assumed |
| ✕ | it does not hold |
| ? | it cannot be told: a fact is missing, or it is something only the real moment knows |

**Suppose this is true / false.** The time, a random draw, a variable or the answer of another plugin cannot be worked out here. Such a condition asks you instead: choose **true** or **false**, and the dry run goes on from there, so that you see where each answer leads. Press the same word once more to take the answer back. This works for the conditions of an action and of a branch too.

**What it would do** lists the actions in order; the actions of a trigger that one of them starts are shown inside its row. An action tagged **not simulated** is one a dry run does not do, so it cannot tell what comes of it: a console or backend command, or a move to another server. Cooldowns and run limits are not checked. Placeholders other than a command's own arguments are filled only when it really runs.

### From chat or the console

`/velocityconduit editor dryrun` dry-runs your open draft, with the facts typed after it: `event <e>`, `player <name>`, `server <s>`, `permission <node>` (again for more; `permission all` for every permission, `permission none` for none), `auth <method>`, `online <n>`, `firstjoin true|false`, and for a command `line /<command> …`, which comes last. For example:

```
/velocityconduit editor dryrun event join player Steve server lobby permission none
/velocityconduit editor dryrun player Steve permission all line /warp lobby fast
```

## Recent runs

The **Recent runs** tab of a trigger shows what happened to it lately, newest first. Each line says whether it **ran**, was **skipped** (with the reason: the condition that did not hold, as you wrote it; the cooldown; `once` / `max_times` used up; a server move that `from` / `to` did not ask for), **failed** (which action, and why) or had its chain **stopped**, for which player and on which event. The same decision repeated is one line with a count; hover the time to see when it first and last happened. With nothing recorded, the tab says whether the trigger is loaded at all and which events it waits for.

A player's name opens **their** runs across every trigger, each line naming its trigger; **Back** returns to the trigger. With the edit permission, that view also offers to clear the player's counters for this trigger (`once`, `max_times` and the cooldown start again for them, as `/velocityconduit state reset` does); it asks first, and the trigger itself does not change.

It is fetched when you open the tab and when you press **Refresh**. The plugin keeps up to 20,000 lines for all triggers together. When they are used up, the trigger with the most lines gives up its oldest, so a reminder that runs for everyone does not push out the trigger that failed this morning. They are in memory only: a proxy restart empties them. How often a trigger ran, was skipped or failed is counted beyond that, for up to 30 days ([`state.keep-runs`](configs)), and the tab shows it above the lines. From chat or the console, `/velocityconduit history` shows the same.

## Overview

**Overview** is the first page after signing in, and the first entry of the menu. It says whether everything is all right, and what is running. On a server that has no command or trigger of its own yet, it asks **What do you want to do?** first.

- **What needs attention** is at the top. Each entry gives its reason, and **Open** goes to the definition.
  - **Problems:** a file that could not be read; a trigger whose runs failed; a server name this proxy does not have, with the nearest one that it does; an event or a condition of a plugin that is missing or switched off; a chain whose next trigger is off.
  - **Suggestions** (marked with a question mark): two triggers that both greet a new player, and the other warnings from the last load.
- **The numbers:** players online, commands and triggers that are switched on, and how often triggers have run. Each leads to what is behind it.
- **24 hours, 7 days or 30 days** at the top chooses how far back the page looks. A long list shows its first entries; **See all** opens the rest with a search and an order to choose.
- **Players by server:** the servers with the most players first.
- **Coming up:** what the clock starts next, and how often the others repeat. The times are in your own time zone. When a schedule is written in another one, its own time shows when you point at it.
- **Ran lately:** each trigger with its runs, its failures and its last run. Its name opens its [recent runs](#recent-runs).
- **Load in the last hour:** how long the plugin was at work, and the commands and triggers that were the most work. **Longest** is the longest it was busy in one go. **Waiting** counts the runs that are at a pause now. **Slowed down** marks a trigger that calls itself again and again without a pause: put a `delay` into it.

As long as the page is open, the numbers follow by themselves every few seconds, and every row keeps its place. What needs attention is looked for when the page opens, after a change was loaded, and when you press **Check again**. It is about what is loaded, not about an open draft, and it changes nothing.

A trigger that failed stays on the list until it is changed, or until it has run well for a day. The counts go on after a proxy restart; how long they are kept is set by `state.keep-runs` in [Configs](configs).

From chat or the console, `/velocityconduit check` lists what needs attention, and `/velocityconduit load` shows the load.

## The editor in chat

`/velocityconduit editor` (short: `/vc editor`) opens an editor in the chat of the game. Open the chat (**T**) to see a page whole, and click what you want to change. It works in the same draft as Weditor, needs the same permissions, and nothing is written until you press **[Save]**.

- What is set stands first, in words. What is not set is one row of names at the end: click one to add it.
- Click a value to change it, and **✕** to take it out. Hover over anything to read what it is for.
- After a change you are on the same page again, and the changed line has a yellow dot. **[Undo]** takes the last step back. **[Save]** shows everything that changes before it writes.
- **[See it]** plays it for you alone. **[Weditor]** opens the browser at what you are looking at.
- **Help** on the first page lists every command of the editor by what it does. The console has no buttons; the same commands are typed there.

### Windows of the game

From Minecraft 1.21.6 on, texts are written in a window of the game: as long as you like, with several lines, and with a look at the finished text. A cooldown, a condition or an item has all its values in one window. What cannot be saved is told there, and what you typed stays. Older games use the chat box as before. If you like the chat box better, `/velocityconduit editor windows off` turns the windows off for you.

### A menu on the chest itself

On the page of a `menu` action, **[On the chest]** opens the menu as your players will see it, in every version of the game:

- Right-click an item to pick it up, then click another slot. On another item, the two change places.
- Left-click an item for its name, lines, slot, amount and what happens on a click.
- Click an empty slot to choose from all items your game knows. The items in the lower half are there to take at once.
- The lowest row has the tools: Done, Undo, the title, a row more or less, a border, the search, a look at the finished menu, and a place to throw things away.

Your own items are not touched: the editor only lies over them, and they are there again when it closes.

## The Wiki beside the editor

The book button in the top bar, or **F1**, opens the Wiki in a window over Weditor, so a page can be read next to what you are editing. Every **In the Wiki** link in the editors opens there, at the entry it names.

- Drag its title bar to move it (or focus its move button and use the arrow keys); drag its bottom-right corner to resize it.
- **Minimize** folds it to its title bar; **Esc** or its close button closes it. It keeps its place, size and page for this browser tab, even after a reload.
- **Open in the Wiki tab** shows the same page full size. On a phone it fills the screen.

**On this page** lists the headings of the page and marks what is on the screen. It stands beside the text where there is room. In this window and on a phone it is one line at the top that names what you are reading: press it to see them all.

## Export and import

Definitions, files and whole sets move between servers as YAML: **Export** is in the menu of a definition (**⋮**) and of a file (**⋮**). Over the list, **Export** takes everything as one bundle, and **Import** takes YAML in. See [Export and import](import-export).

## Recovered text

Text you typed but did not save is kept in this browser tab. After a reload, a crash or signing in again, Weditor offers it back with **Restore** or **Discard**; nothing is applied on its own. A field whose saved value changed in the meantime is not overwritten: its text is shown so you can copy it. Closing the tab, signing out, saving or discarding the draft clears it.
