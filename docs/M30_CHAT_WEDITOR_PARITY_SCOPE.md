# M30: Chat and Weditor in step again

## Why

Since M17 each editor gained things the other did not have. An audit after 1.5.3 found:

- only in Weditor: the YAML file actions (list, create, rename, delete, add a definition inside a chosen file),
  pinning a backup, testing a trigger's conditions against an online player, and reporting a bug;
- only in chat and the console: the dry run of a trigger, one player's runs across every trigger
  (`history player`), and clearing a player's counters (`state reset`).

The owner asked for all of them to be in both, and for the parity matrix and the checks to follow.

## Milestones

| | Milestone | Done when | Status |
|---|---|---|---|
| M30a | YAML files from chat | `editor files`, `file create|rename|delete`, `new <kind> <name> <file>` call the same `DefinitionFileManager` as Weditor, with its rules: a default or hand-written file asks before a rename; a delete always asks and, for those files, is confirmed only from the console; the confirmation carries the file's fingerprint, so a file changed meanwhile is refused; a file holding the person's open draft is left alone | done: `M30ParityCheck` |
| M30b | Backups and conditions from chat | `backups pin|unpin <id>` through `BackupService.setProtected` (★ on a pinned row); `trigger <name> condition test [player]` and `proxy test` through `ConditionProbe`, reading the person's open draft of that trigger first, else the file as saved | done: `M30ParityCheck` |
| M30c | Report a bug from chat | `/velocityconduit info` offers [Report a bug]: a new issue with the plugin, Velocity and Java versions filled in; the console prints the link | done (not automated) |
| M30d | Dry run in Weditor | a **Dry run** fold beside each trigger, `POST /api/triggers/<name>/dryrun`: the facts become `DryRunInput` tokens; the open draft of that trigger when there is one, else `EditorBrowser.dryRunSaved` (the file parsed as a reload would, no draft opened); browse permission; the verdict, each line with its state and depth, and the notes, all translatable | done: `M30ParityCheck`, `web-browser-acceptance.cjs` |
| M30e | One player's runs and their counters in Weditor | a player's name in Recent runs opens `GET /api/history?player=` (each row names its trigger); with the edit permission, after a confirmation, `POST /api/triggers/<name>/reset` clears that player's counters of the trigger through `PlayerState` (the plugin's `StateStore`) | done: `M30ParityCheck`, `web-browser-acceptance.cjs` |
| M30f | Documented | the M17–M30 rows and the intentional differences in [the parity matrix](M13F_PARITY_MATRIX.md); the Wiki's editor and backups pages | done |

## How it fits

- Chat: `FileRoutes` (new) beside the other route classes of `EditorCommand`; `BackupBrowserRoutes.backupPin`;
  `TriggerRoutes.conditionTest`. `EditorCommand.withLiveFacts` lets the checks supply who is online; the plugin reads
  the proxy (`ProxyLiveFacts`).
- Core: `EditorService.readSaved` reads a definition's file as saved; `EditorBrowser.dryRunSaved` and
  `EditorBrowser.conditionsOf` build on it, so neither opens a draft.
- Web: `WebServer.handleDryRun`, `handlePlayerHistory`, `handleCounterReset`; `PlayerState` (new) is how the web server
  resolves a player and clears counters without depending on the trigger runtime. `js/dryrun.js` (new) and
  `js/history.js` draw them; the dev mock server answers the same routes.

## Left as it is

- Deleting one retained backup version stays in Weditor (it asks for a console code there); Chat does not offer it.
- `history clear` and `state forget` stay in Chat and the console: they act on the whole proxy, not on one trigger.
