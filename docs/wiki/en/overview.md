# First steps

VelocityConduit makes things happen across your whole network: welcomes, restart warnings, vote and rank messages, and your own commands. You set them up without writing a plugin, and when something does not run, [Recent runs](editor#recent-runs) says why.

Weditor is the built-in web editor of VelocityConduit. It lets an administrator browse, preview and change Commands, Triggers and a few supported `config.yaml` settings from a browser. Everything on these Wiki pages ships inside the plugin, so the Wiki works without Internet access.

## 1. Sign in

1. In the proxy console or in chat, run `/velocityconduit weditor` (or the shorter `/vc weditor`). It opens through the relay, with no port to open; `/vc weditor mode local` uses a port on this machine instead.
2. Open the one-time link it prints. A link works once and expires quickly. The first page is the [Overview](editor#overview): what needs attention, how many players are online, and what ran. On a new server it asks what you want to do.
3. The browser session is short-lived. A clock in the top bar shows the time left (press it to add 15 minutes); when it has ended, paste the new link into the box on the page to continue where you left off.

If the page cannot be opened or keeps refusing you, run `/velocityconduit weditor check`. [Connecting](connecting) explains expiry, reconnecting, start errors and that check.

> Your session may be read-only. Editing needs the `velocityconduit.editor.edit` permission; browsing only needs the browse permission.

## 2. Edit, review, apply

Every normal change follows the same steps:

1. **Edit** — change fields, actions or settings. The change is stored in a detached draft. Nothing runs and no file is written.
2. **Save** — press **Save** in the draft bar, or `Ctrl+S` (`⌘S` on a Mac). The server checks the draft, creates a backup, writes the file, reloads the configuration and rolls back if the reload fails. The draft bar says how many changes are waiting, and its one button says what it will do: **Save**; **Get the console code** when the definition has a console or backend action and must be confirmed in the console; or a disabled **Save** with **Fix N problems first** beside it, which opens the list. A draft with errors is not saved. Warnings do not stop a save; the message names them.
3. **Review** (optional) — **Review changes** shows the validation, the list of changes and the exact diff. **Save** in the bar below saves what you see.

Commands and triggers each have their own draft, open side by side: a change to a trigger never touches the draft of a command. The draft bar shows the draft of the tab you are on, and the other tab carries a dot while its draft has unsaved changes. If you edit another command while the command draft has unsaved changes (or another trigger while the trigger draft has), Weditor asks: **Save and continue**, **Discard and continue** or **Stay**.

Two exceptions are immediate: the **Enabled** switch of a definition, and creating, renaming or deleting a YAML file. Both still back up and reload on the server. A definition with console or backend actions (`console_command`, `kick`, `transfer`…) is not switched at once, on or off: Weditor shows the one-time command to confirm it in the console, the same way as saving such a draft.

## What a new installation has

Some examples of what VelocityConduit can do, in `commands/default.yaml` and `triggers/default.yaml`. Open one in Weditor to put in words of your own, or delete those you do not need.

Commands to try in game. Only the player who types them sees anything:

| Command | What it shows |
|---|---|
| `/showcase` | [Animations](animations) at every place at once: big letters, a bar that counts down, a train above the hotbar, then some lines in chat |
| `/train` | A countdown, then a train with the player's name on its cars |
| `/liftoff` | Big numbers that count down, with pictures drawn by hand below them |
| `/fortune` | A random number that decodes, and a cooldown |
| `/chest` | A chest that opens after five turns, with one of three prizes drawn by chance |
| `/menu` | A [chest](menus) with items to click: your own head, how many are online, a bell that rings |
| `/handbook` | A [book](menus#a-book) with two pages |
| `/feedback` | A [window](menus#a-dialog) with fields to fill in, from Minecraft 1.21.6 on |
| `/panel` | A [sidebar](menus#a-sidebar) that stays up to date, and `/panel off` |
| `/network` | A menu in chat, with subcommands and a ping that is measured live |
| `/note` | A note of your own: several ways to type one command, and `/note clear` asks first |
| `/online` | Who is online, in pages |

Two are switched off because they reach other players: `/callstaff` calls every staff member who is online, and `/celebrate` shows everyone the name of a winner and needs the permission `velocityconduit.celebrate`.

The [triggers](trigger-events) are all switched off. Press **Show me** to see one, change what you like, and switch it on:

| Trigger | What it does |
|---|---|
| `welcome-show`, `welcome-tips` | An animated welcome for new players that goes on in a second trigger |
| `next-stop` | A train with the name of the server a player comes to |
| `rank-greeting` | A greeting of its own for staff, for VIPs and for everybody else |
| `server-rescue` | Takes players to the lobby when their server stops |
| `visit-counter`, `tenth-visit` | Counts the visits of each player and celebrates the tenth |
| `friday-event` | Counts down for everyone every Friday evening |
| `lucky-evening` | A surprise for one in ten, in the evening only |
| `team-call` | Conditions put together: exactly one of two teams, and either the evening or a captain who is online |
| `fell-asleep`, `woke-up` | Notices who has done nothing for ten minutes, and when they are back |
| `hide-plugins` | Keeps `/plugins` for your staff |
| `our-line` | Your line in the server list, with another one at Christmas |
| `how-to-join` | Answers whoever asks for the address in the chat |

Weditor asks **What do you want to do?** Choose one of the six jobs, or **All presets**. Answer two or three questions and press **Save**. A panel then says what happens from now on, for example who gets the welcome. **Change more** opens what you made.

If you prefer files, both files explain each example in a comment, and the [worked examples](examples) are complete files to copy.

## Light and dark

Weditor follows your system's light or dark setting. The button beside your account switches between **Automatic**, **Light** and **Dark**; a choice you make is remembered in this browser. Message previews keep the dark background of Minecraft chat in both, so colours look as they will in game.

## Updating, going back, removing

- **Updating.** Replace the jar and restart the proxy. `config.yaml` gets the settings the new version adds, with their comments, after the old file is copied to `.editor-backups/` (the log names the copy); the values you set are never changed. Your commands and triggers are not touched.
- **Going back to an older version.** Stop the proxy normally and replace the jar with the older one. Your commands, triggers and `config.yaml` stay as they are; a setting the older version does not know is reported once and ignored. The players (who has been here, their counters and variables) are in `.internal/state.db`, with a copy in `.internal/state.json` that older versions read. They go on from the copy, and when you return to the newer version it takes over what they changed. An older version puts its examples back into a folder you emptied on purpose.
- **Removing.** Delete the jar and restart. Everything VelocityConduit made stays in `plugins/velocityconduit/` until you delete that folder: `config.yaml`, `commands/`, `triggers/`, `lang/`, `.internal/` (the players), and, if you used the editor, `.editor-backups/`, `exports/`, `imports/` and `presets/`. The commands it registered are gone with it.

## Where to go next

- [Commands and Triggers](editor) — a short tour of the editor.
- [Presets](editor#presets) — start from a ready-made command or trigger, and save your own.
- [Overview](editor#overview) — what needs attention, and what is running.
- [Configs tab](configs) — the supported `config.yaml` settings.
- [Message formats](text-formats) — Legacy, Raw and MiniMessage.
- [Animations](animations) — text that moves, made on a game screen.
- [Export and import](import-export) — move YAML between servers.
- [Connecting](connecting) — expiry, reconnecting and the connection check.
- [Backups and recovery](backups) — undo a change safely.
- [Step-by-step workflows](workflows) — detailed task guides.
- [Integrations](integrations) — the proxy, the login plugins, LuckPerms, Bedrock players, MiniPlaceholders, Maintenance, LibertyBans, votes, queues, hidden players, TAB, and what happens when one is missing.
- [Language and translations](language) — the interface language and adding a new one.

The reference covers every command type, action, trigger event, condition and placeholder. It is generated from the plugin you are running, so it always matches its version:

- [How do I…?](how-do-i) — everyday jobs, each with the preset that does it.
- [Commands in depth](commands) — arguments, several ways to type a command, subcommands, confirmations.
- [Actions in depth](actions) — who gets an action, conditions, branches, repeats, commands on a server.
- [Triggers in depth](triggers) — turning players away, the first server, the server list, the chat, servers that go and come.
- [Command types](command-types) — every command type and its fields.
- [Action types](action-types) — every action, its fields and what it does.
- [Trigger events](trigger-events) — every starting event, its scope and the values it fills.
- [Conditions](conditions) — the conditions and the `all`, `any`, `one` and `not` groups.
- [Trigger chains](chains) — `then`, `run_trigger`, `on: chain`, limits and retries.
- [Placeholders and limits](placeholders) — every placeholder and runtime limit.
- [Worked examples](examples) — complete files you can copy.
