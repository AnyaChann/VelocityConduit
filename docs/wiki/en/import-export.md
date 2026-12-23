# Export and import

Weditor can move YAML between servers: export what you have, import what someone sent you. Both read or write only Commands and Triggers; `config.yaml`, state, backups and language files are never exported or imported. Neither action runs anything.

## Export

**Export** in the **⋯** menu of a definition downloads it as YAML with its own comments, or copies it. For a trigger, **Export with chain…** also takes the triggers it starts (or the ones that start it); untick any you do not want. **Export** in the **⋯** menu of a file gives the file exactly as stored. **Export everything as a bundle**, above the list, makes a `.zip` with a small `vc-export.yml` manifest and a checksum for each file.

Export reads what is **stored**. Changes in your open draft are not included, and the dialog says so. A definition with console or backend actions is flagged: exporting it is allowed, but importing it somewhere else will need the privileged permission.

In chat or the console, `/velocityconduit editor export definition|file|chain|all …` writes the same files into `plugins/velocityconduit/exports/` (the newest 20 are kept). It needs the edit permission because it writes a file on the server.

## Import

**Import YAML**, above the list, needs the edit permission. It takes one `.yml` file, pasted YAML, or an export `.zip`. **Continue** shows the plan, with a status for every definition. Nothing is written yet.

| Status | Meaning | What happens |
|---|---|---|
| **new** | the name is free | **Import** |
| **same** | the same definition is already there | **Skip** |
| **name used** | the name exists with different content | **Skip**, unless you choose **Replace** (**Show diff** shows what changes) or **Rename** |
| **invalid**, **reserved**, **bad name** | the plugin cannot read it, or the name is reserved (`velocityconduit`, `vc`) or not allowed | not imported until it is fixed or renamed |
| **blocked** | it has console or backend actions and you lack the privileged permission | not imported |

New and renamed definitions go into **one new file per kind** (`_imported-<date>-<time>.yml`); a hand-written or default file is never appended to. **Replace** edits the file that holds that definition and is refused for that item if the file cannot be patched without touching anything else. Names inside other definitions (`then`, `run_trigger`) are not rewritten; a renamed target is reported as a warning.

The whole result is validated together. **Review** then **Apply** are two steps with one-time tokens. If any file fails to write or the reload rejects the result, every file touched by the import is restored and the failure is reported. A backup of each replaced file is kept in the **Backups** tab. If the proxy itself stops between two file writes the import is not atomic; the backups are what remains. Files that changed after you reviewed, or that another admin has an unsaved draft on, refuse the apply: review again.

A plan with console or backend actions is not applied from the browser. **Get the console code** then takes the place of **Apply** and shows a one-time command, `/velocityconduit weditor import <code> confirm`, to run in the proxy console or in chat. Whoever runs it needs the privileged permission.

Limits: 512 KiB per YAML, 2 MiB per zip (at most 400 entries, 1 MiB per entry, 8 MiB expanded), 200 definitions of at most 64 KiB each. A hostile archive (a name that leaves its folder, a bomb, bad UTF-8, control characters) is refused as a whole.

In chat or the console, put the file in `plugins/velocityconduit/imports/` and run `/velocityconduit editor import <file>`, then `editor import show [n]`, `resolve <n> skip|import|replace|rename [name]`, `review` and `confirm <token>` (or `cancel`). Items are numbered from 1. Only a plain file directly inside `imports/` is read; symbolic links are refused. Uploading from the browser has no chat equivalent.

## Related

- [Commands and Triggers](editor) — the Explorer, where the buttons and menus are.
- [Backups and recovery](backups) — each replaced file is backed up before an import writes it.
