# Commands and Triggers

The **Commands** and **Triggers** tabs share one layout: an Explorer on the left and the selected definition on the right.

## Explorer

- Definitions are grouped by YAML file. Use the search box (press `/`) to filter by name, type, summary or file.
- Beside a folder or file you can add a definition, add a YAML file, rename or delete a file, or open its backups.
- The badge on a row shows its source: **managed** (created by the editor), **default** (a bundled default file) or **manual** (a hand-written file). All three can be edited.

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

## Export and import

**Export** and **Import** (Explorer header) move definitions, files and whole sets between servers as YAML. See [Export and import](import-export).

## Recovered text

Text you typed but did not save is kept in this browser tab. After a reload, a crash or signing in again, Weditor offers it back with **Restore** or **Discard**; nothing is applied on its own. A field whose saved value changed in the meantime is not overwritten: its text is shown so you can copy it. Closing the tab, signing out, applying or discarding the draft clears it.
