# Commands and Triggers

The **Commands** and **Triggers** tabs share one layout: an Explorer on the left and the selected definition on the right.

## Explorer

- Definitions are grouped by YAML file. Use the search box (press `/`) to filter by name, type, summary or file.
- Beside a folder or file you can add a definition, add a YAML file, rename or delete a file, or open its backups.
- The badge on a row shows its source: **editor** (created by the editor), **default** (a bundled default file) or **manual** (a hand-written file). All three can be edited.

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

Above Recent runs, **Dry run** asks what would happen without anything happening. Choose one of the trigger's events (or none, to check only the conditions) and fill in what to assume: a player, a server, their permissions, a login method, how many players are online, whether it is their first visit. **Dry run** then says whether the trigger would run, lists each check with **pass** or **fail**, and the actions that would run. Nothing runs, nothing is sent and nothing is saved. It uses your unsaved changes to this trigger when you have some, otherwise the trigger as saved. From chat or the console, `/velocityconduit editor dryrun` does the same for your open draft.

A command has a **Dry run** too. Type what a player would type (for example `/warp lobby fast`), and optionally who, on which server and with which permissions. The line is read exactly as the proxy reads it, so you see which arguments it gets (or why it does not fit), which subcommand it reaches, whether the permission is held, and what it would do with the typed values filled in. Console and backend commands are listed but not simulated; other placeholders are filled only when it really runs. Leave the permissions empty and the dry run cannot tell whether it runs; tick **The player has no permissions** to check a player without any. From chat: `/velocityconduit editor dryrun player Steve permission vc.warp line /warp lobby fast` (`line` comes last).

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
