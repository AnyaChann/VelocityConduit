# Export and import

Weditor can move YAML between servers: export what you have, import what someone sent you. Both read or write only Commands and Triggers; `config.yaml`, state, backups and language files are never exported or imported. Neither action runs anything.

## Export

**Export** in the **⋮** menu of a definition downloads it as YAML with its own comments, or copies it. For a trigger, **Export with chain…** also takes the triggers it starts (or the ones that start it); untick any you do not want. **Export** in the **⋯** menu of a file gives the file exactly as stored. **Export** over the list takes everything as one bundle: a `.zip` with a small `vc-export.yml` manifest and a checksum for each file.

Export reads what is **stored**. Changes in your open draft are not included, and the dialog says so. A definition with console or backend actions is flagged: exporting it is allowed, but importing it somewhere else will need the privileged permission.

In chat or the console, `/velocityconduit editor export definition|file|chain|all …` writes the same files into `plugins/velocityconduit/exports/` (the newest 20 are kept). It needs the edit permission because it writes a file on the server.

## Import

**Import**, over the list, needs the edit permission. It takes one `.yml` file, pasted YAML, or an export `.zip`. (A [preset file](#share-and-import-a-preset) is recognised and handled on its own.) **Continue** shows the plan, with a status for every definition. Nothing is written yet.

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

Limits: 3 MB per YAML, 8 MB per zip (at most 5,000 entries, 3 MB per entry, 16 MB expanded when the proxy has 512 MB of memory, up to 32 MB with more), 5,000 definitions. What is more than one file can hold is written to several. A hostile archive (a name that leaves its folder, a bomb, bad UTF-8, control characters) is refused as a whole.

In chat or the console, put the file in `plugins/velocityconduit/imports/` and run `/velocityconduit editor import <file>`, then `editor import show [n]`, `resolve <n> skip|import|replace|rename [name]`, `review` and `confirm <token>` (or `cancel`). Items are numbered from 1. Only a plain file directly inside `imports/` is read; symbolic links are refused. Uploading from the browser has no chat equivalent.

## Preset files

[Presets](editor#presets) of your own are files in `plugins/velocityconduit/presets/`, at most 1,000, one preset in each. They are read when someone looks at the presets, so a file you put there appears without a reload. This folder is never loaded as commands or triggers. A file that cannot be used is listed with the reason and stops nothing else.

### Write a preset

A preset is a `preset:` header and ordinary definitions. This one makes a command and a trigger:

```yaml
preset:
  format: 1
  name: Weekly event
  description: A reminder every Saturday and a command to get there.
  base: event
  inputs:
    server:
      type: server
      label: Which server is the event on?
      default: survival
    time:
      type: time
      label: When does the reminder go out?
      help: The proxy's own clock.
      default: "19:55"
    colour:
      type: choice
      label: Colour of the reminder
      options:
        gold: Gold
        aqua: Aqua
      default: gold
commands:
  join:
    type: server
    command: /join
    server: ${server}
triggers:
  reminder:
    on: schedule
    at: ${time}
    days: [sat]
    actions:
      - type: broadcast
        message: "<${colour}>The event starts soon! Type /${name}-join"
```

Used with the name `event`, it makes the command `/event-join` and the trigger `event-reminder`.

| Key | What it is |
|---|---|
| `format` | `1`. Required. |
| `name` | the preset's name, up to 60 characters. Required. |
| `description` | one line on what it does, up to 200 characters |
| `base` | the name offered for what it makes. With the mark of a `server` question, such as `${server}`, it is the name of the chosen server. Without `base`: the definition's own name, or the file's name when there are several |
| `needs` | the ids of the [integrations](integrations) it uses, for example `[luckperms]` |
| `inputs` | the questions, by id: small letters, digits and `_`. Up to 50; `name` and `enabled` are taken |

Each question has a `type`, and can have a `label` (the question itself), a `help` line and a `default`:

| Type | Answer |
|---|---|
| `text` | one line, up to 1000 characters |
| `number` | a whole number, 1 or more |
| `duration` | `30s`, `10m`, `2h` |
| `time` | a time of day, `03:55` |
| `server` | one of the proxy's servers |
| `servers` | one or more servers, with a comma between them; several become a list |
| `permission` | one permission |
| `choice` | one of its `options`: a list, or `value: label` pairs |

- A mark such as `${server}` is replaced by the answer to that question. `${name}` is the name chosen for what the preset makes. Placeholders such as `%player_name%` stay as they are and are filled when the definition runs.
- A mark can stand in any value of a definition except its `type`. It cannot be part of a key, and in the header only `base` can be one. An answer only fills in a value: it can never add a line, an action or a setting.
- Names that the definitions use for each other (`then`, `run_trigger`, `run_random`) follow the new name, so a chain can be added twice without the copies touching each other.
- Leave `enabled` out: the person who uses the preset decides.
- Limits: 3 MB and 500 definitions in one preset.

### Share and import a preset

**Download**, in the **⋯** menu of one of your presets, gives you its file. To take one in, drop it into **Import** or put it in the `presets` folder. The import sees that it is a preset and asks: **Keep as a preset**, or **Use it now** without keeping it. When a preset with that name is there already, it is not overwritten unless you choose to replace your own.

In chat or the console, put the file in `plugins/velocityconduit/imports/` and run `/velocityconduit editor presets keep <file>`. A kept preset is written anew, so comments in the file are lost; a file you put in the folder yourself stays as you wrote it.

> Look at a preset from someone else before you save what it makes, as with any YAML. Its console and backend actions are marked, need the privileged permission and are confirmed in the console.

## Related

- [Commands and Triggers](editor) — the list, with the buttons and menus.
- [Backups and recovery](backups) — each replaced file is backed up before an import writes it.
