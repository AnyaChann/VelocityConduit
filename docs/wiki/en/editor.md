# Commands and Triggers

The **Commands** and **Triggers** tabs share one layout: an Explorer on the left and the selected definition on the right.

On a phone or in a narrow window (up to 820 px) the list and the definition are two screens. Tap a definition to open it; the bar at the top (**‹ Commands** or **‹ Triggers**) or the browser's Back returns to the list where you left it. Each tab keeps its open definition. On those screens an action's move, copy and remove buttons sit in the **⋯** menu at the end of its row.

## Explorer

- Definitions are grouped by YAML file. Use the search box (press `/`) to filter by name, type, summary or file.
- Beside a folder or file you can add a definition, add a YAML file, rename or delete a file, or open its backups.
- To rename or delete **one definition**, select it and use **Rename** or **Delete** in the **⋯** menu beside its enable switch. Either one only stages a draft: the draft bar shows what changes, and nothing is written until you Review and Save. A command's `command:` text follows the new name; anything else that refers to the old name (a trigger's `then` list, for example) is yours to change.
- The badge on a row shows its source: **editor** (created by the editor), **default** (a bundled default file) or **manual** (a hand-written file). All three can be edited. Renaming or deleting a default or manual file asks you to confirm first.
- **On a Windows server** a file the editor creates shows as **manual**, and renaming or deleting it asks you to confirm. The editor can tell its own files from hand-written ones only by the file's identity on disk, which Java does not give on Windows, so it takes the safe side. Nothing else changes: the file works and can be edited as usual.

## A command

- The type picker decides which fields the form shows. Required fields are marked with an asterisk.
- A `sequence` command has an **Actions** list. Add, edit, copy, reorder or remove blocks; actions run from top to bottom.
- A `console_command` command keeps ordered **Steps** and may group one level of **Subcommands**.

## A trigger

1. **When this trigger runs** — choose one or more events, then add only the limits you need: servers, timing, per-player limits and conditions.
2. **What it does** — build the primary action list. The `on_failure` and `on_error` tabs hold the handler lists.
3. **After it runs** — start other triggers once every action has finished.

> Conditions are a gate. When they are false nothing runs, not even `on_failure`.

## Preview

The preview is descriptive only. It never sends a message, plays a sound or runs a command. Cards are labelled **raw** (the exact configured text) or **rendered** (an approximate display), and message fields show the format the server detected. See [Message formats](text-formats).

## Validation

Problems found by the server are listed in Review and marked on the related field. A draft with errors cannot be applied. Drafts that contain privileged console or backend actions need the one-time `/velocityconduit weditor apply <code> confirm` command in the proxy console.

## Dry run

**Dry run** shows what would happen, without anything happening: nothing runs, nothing is sent, nothing is saved. Open it at the end of a trigger's or a command's page. It uses your unsaved changes to that definition when you have some, otherwise the definition as saved.

### A trigger

1. Choose one of the trigger's **events**, or none to check only its conditions.
2. Fill in what to assume: the **player**, the **server** they are on, and **their permissions**. Permissions start as **No permissions** (an ordinary player); choose **Every permission** (like an admin) or **Only these…** to type a list.
3. Open **More facts** only when the trigger reads them: the login method, how many players are online, a first visit. A `first_join` event is always a first visit.
4. Press **Dry run**.

The result says whether the trigger **would run**, then each check (the event, the conditions) and the actions that would run.

### A command

1. In **What the player types**, type the line, for example `/warp lobby fast`. The command's own line is shown under it (`/warp [target:word] [note:greedy_string?]`). Press **Enter** or **Dry run**.
2. **Who types it** and **The server they are on** are about the player typing, not the line: a player name the command takes goes in the line.
3. **Their permissions** start as **Every permission**, to see what the command does; choose **No permissions** or **Only these…** to see who may use it.

The line is read exactly as the proxy reads it, so the result shows which arguments it gets, which subcommand it reaches, whether the permission is held, and what it would do with the typed values filled in. A line that does not fit says why: what is still missing, what is left over, or which subcommands there are.

### Reading the result

| Mark | Meaning |
|---|---|
| **pass** / **fail** | the check holds, or does not, for what you assumed |
| **would run** | this action would run |
| **unknown** | a fact is missing; the line under it names what is still to assume |
| **not simulated** | something a dry run cannot tell |

Not simulated are console and backend commands, a move to another server, and the facts a dry run cannot assume: the time, a random draw, a variable. At the top, **Would run**, **Would not run** or **Cannot tell from these facts** sums it up. Placeholders other than a command's own arguments are filled only when it really runs.

### From chat or the console

`/velocityconduit editor dryrun` dry-runs your open draft, with the facts typed after it: `event <e>`, `player <name>`, `server <s>`, `permission <node>` (again for more; `permission all` for every permission, `permission none` for none), `auth <method>`, `online <n>`, `firstjoin true|false`, and for a command `line /<command> …`, which comes last. For example:

```
/velocityconduit editor dryrun event join player Steve server lobby permission none
/velocityconduit editor dryrun player Steve permission all line /warp lobby fast
```

## Recent runs

A trigger's page ends with **Recent runs**: what happened to it lately, newest first. Each line says whether it **ran**, was **skipped** (with the reason: the condition that did not hold, as you wrote it; the cooldown; `once` / `max_times` used up; a server move that `from` / `to` did not ask for), **failed** (which action, and why) or had its chain **stopped**, for which player and on which event. The same decision repeated is one line with a count; hover the time to see when it first and last happened. With nothing recorded, the section says whether the trigger is loaded at all and which events it waits for.

A player's name opens **their** runs across every trigger, each line naming its trigger; **Back** returns to the trigger. With the edit permission, that view also offers to clear the player's counters for this trigger (`once`, `max_times` and the cooldown start again for them, as `/velocityconduit state reset` does); it asks first, and the trigger itself does not change.

It is fetched when you open the section and when you press **Refresh**. The plugin keeps the newest decisions about all triggers in memory only, so a proxy restart empties it. From chat or the console, `/velocityconduit history` shows the same.

## The Wiki beside the editor

The book button in the top bar, or **F1**, opens the Wiki in a window over Weditor, so a page can be read next to what you are editing. Every **In the Wiki** link in the editors opens there, at the entry it names.

- Drag its title bar to move it (or focus its move button and use the arrow keys); drag its bottom-right corner to resize it.
- **Minimize** folds it to its title bar; **Esc** or its close button closes it. It keeps its place, size and page for this browser tab, even after a reload.
- **Open in the Wiki tab** shows the same page full size. On a phone it fills the screen.

## Export and import

**Export** and **Import** (Explorer header) move definitions, files and whole sets between servers as YAML. See [Export and import](import-export).

## Recovered text

Text you typed but did not save is kept in this browser tab. After a reload, a crash or signing in again, Weditor offers it back with **Restore** or **Discard**; nothing is applied on its own. A field whose saved value changed in the meantime is not overwritten: its text is shown so you can copy it. Closing the tab, signing out, applying or discarding the draft clears it.
