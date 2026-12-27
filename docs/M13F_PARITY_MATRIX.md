# M13F parity matrix (Chat and Weditor)

Parity means the same supported domain operations and the same resulting canonical Draft tree, not identical controls
(design 12.3). Every row below is reachable from both adapters, or is marked read-only in both with its YAML preserved.
Chat commands are written `editor <command>`; Weditor operations are the routes the page calls
(`/api/{commands|triggers}/<name>/…`). Both call the same `EditorBrowser` operation.

`M8hCheck` (`chatWebParity`) runs the sequences marked **T** through the Chat commands and through the browser
operations the Web adapter calls, from identical files, and requires equal Draft trees.

## Definitions

| Operation | Chat | Web | Test |
|---|---|---|---|
| Create, copy, rename, delete | `new`, `copy`, `rename`, `delete` | Explorer buttons | M8bCheck, M10 |
| Hot enable / disable (applies immediately) | `enable`, `disable` | `/enabled` | M10 |
| Review, diff, preview, dry run, apply, discard | `diff`, `preview`, `dryrun`, `confirm`, `cancel` | Review & apply, Discard | M8e, M9 |

## Commands

| Operation | Chat | Web | Test |
|---|---|---|---|
| Choose the type | `change <kind> <name> <type>` | `/form` | **T** |
| Set one field | `set command <name> <field> <value>` | `/field` | **T** |
| Set several fields (and the type) in one revision | `change command <name> [type] key=value …` | `/form` (all fields of the form) | **T**, one-revision check |
| Clear a field | `unset command <name> <field>` | `/field` with `clear` | **T** |
| Inactive fields (known, unused by the type) | listed by `form`; removed with `unset` | listed; Remove button (`/field` clear) | **T** |
| Parameter DSL (`command` text) | shown by `form` | chips | read-only in both; the text is canonical |
| Unknown fields | listed as extra, kept | listed as extra, kept | read-only in both |
| Sequence actions: add, edit, copy, move, delete | `action add|edit|copy|move|delete command …` | `/actions` | **T** |
| Console steps: add, edit, copy, move, delete | `step add|edit|copy|move|delete <name> …` | `/steps` | **T** |
| Subcommands: add, edit (type, fields), rename, move, delete | `sub add|edit|rename|move|delete <name> …` | `/subcommands` | **T** |
| Subcommand aliases | refused | shown inactive, kept | read-only in both |
| Subcommand `actions` / `to-run` | text refused | "kept as stored" | read-only in both |
| Nested subcommands | refused | not offered | not supported by the parser |
| Dry run a command from the line a player types (M31): the arguments, the subcommand, the permission, what it would do | `dryrun … line /<command> …` (the open draft) | the **Try it** tab of the command's page: `POST /api/commands/<name>/dryrun` (the open draft of that command, else as saved) | M31CommandDryRunCheck, web-browser-acceptance |
| Let other plugins start a chain target (M32b): the `external` trigger setting | `editor trigger <name> set external true\|false` (and the trigger's settings screen) | **Other plugins may start it** under *Event details*, from the trigger-field registry (`capability:chain_target`) | M32bCheck, M13F5Check |

## Triggers

| Operation | Chat | Web | Test |
|---|---|---|---|
| Events and scope | `trigger <name> set on|scope …` | `/trigger` (settings) | M8d, M10e |
| Per-field settings (`every`, `start`, `at`, `days`, `timezone`, `from`, `to`, `once`, `max_times`, `cooldown`, `then`) | `trigger <name> set|unset <field> …` | per-field Save / Clear (`/trigger`) | **T** (cooldown), M8d |
| Player conditions: add, set in place, remove, group, clear | `trigger <name> condition add|set|remove|group|clear …` | condition builder | **T** |
| Proxy conditions: same operations | `trigger <name> proxy add|set|remove|group|clear …` | condition builder | M8d, M13F6Check |
| Unsupported condition tree (unknown / other-scope / malformed node) | shown, refused for node edits | shown raw | read-only in both |
| Action lists `actions`, `on_failure`, `on_error`: add, edit, copy, move, delete | `action … trigger[.on_failure|.on_error] …` | list tabs on `/actions` | **T** |
| Test the conditions against an online player, or the proxy conditions against the online count (M17F, chat M30) | `trigger <name> condition test [player]`, `trigger <name> proxy test` (the open draft of that trigger first, else as saved) | **Test** beside the conditions (`/api/conditions/test`) | M30ParityCheck, M17FCheck |
| Dry run a trigger without opening a draft (chat M9, web M30) | `dryrun …` (the open draft) | **Dry run** section beside the trigger: `POST /api/triggers/<name>/dryrun` (the open draft of that trigger, else as saved) | M30ParityCheck, M9a–M9d, web-browser-acceptance |

## YAML files (M10, chat M30)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| List the YAML files of a kind with their origin and how many definitions each holds | `files commands|triggers` | the Explorer's files | M30ParityCheck, M10 |
| Create an empty YAML file | `file create <kind> <file>` | **New YAML file** (`POST /api/<kind>/files`) | M30ParityCheck, M10 |
| A new definition inside a chosen file | `new <kind> <name> <file>` | **Add** beside a file (`targetFile`) | M30ParityCheck, M10h |
| Rename a file (a default or hand-written one asks first; the question carries the file's fingerprint) | `file rename <kind> <file> <new> [confirm <fingerprint>]` | **Rename** (`PATCH /api/<kind>/files/<file>`) | M30ParityCheck, M10 |
| Delete a file and the definitions in it (always asks; a default or hand-written one is confirmed only from the console) | `file delete <kind> <file> [confirm <fingerprint>]` (a player is shown the console command) | **Delete** (a console code for those files) | M30ParityCheck, M10 |

Both call `DefinitionFileManager`. A file holding the person's own open draft is not renamed or deleted under it; a file
changed after the question is refused instead of replaced.

## Backups (M12, M24, chat pin M30)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| Browse the backed-up files and their versions, inspect one with its diff | `backups`, `backups snapshots …`, `backups show <id>` | the Backups tab | M12bCheck, M12cCheck |
| Restore a version through review and confirm | `backups restore <id>`, `confirm <token>`, `cancel` | **Restore this version** | M12bCheck, M12cCheck |
| Pin a version so the automatic clean-up keeps it, and unpin it | `backups pin|unpin <id>` (★ on the row) | the pin button (`POST /api/backups/protect`) | M30ParityCheck, M12cCheck |
| Delete one retained version | not offered (accepted gap) | **Delete** with a console code | M12cCheck |

## Runs and counters (M20, web M30)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| One trigger's recent runs (ran, skipped and why, failed, stopped) | `history trigger <name>` | **Recent runs** beside the trigger (`GET /api/history?trigger=`) | M20HistoryCheck, web-browser-acceptance |
| One player's runs across every trigger | `history player <name>` | a player's name in Recent runs (`GET /api/history?player=`) | M30ParityCheck, M20HistoryCheck, web-browser-acceptance |
| Clear one player's counters of one trigger (`once`, `max_times`, the cooldown) | `state reset <player> <trigger>` | **Clear … counters** in that player's runs, after a confirmation, edit permission (`POST /api/triggers/<name>/reset`) | M30ParityCheck, web-browser-acceptance |
| Clear the whole history; make a player count as new everywhere | `history clear`, `state forget <player>` | not offered (proxy-wide; kept to Chat and the console) | M20HistoryCheck |

## About (M17, chat M30)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| Versions and links | `/velocityconduit info` | the About tab | M17ReferenceCheck |
| Report a bug with the versions filled in | **[Report a bug]** on `info` (the console prints the link) | **Report a bug** on the About tab | web-browser-acceptance (web); the chat link is not automated |

## Export (M15a)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| Export one definition (comments kept), one file (byte for byte), a trigger chain, or everything as a zip | `export definition|file|chain|all …` (writes into `exports/`, needs the edit permission) | `/api/export/plan`, `/api/export` (download or copy, browse permission) | M15aCheck |
| Import a YAML file or export zip through a plan (new / identical / conflict / invalid / reserved / blocked), resolve per item, review, two-stage apply, all-or-nothing write | `import <file>`, `show`, `resolve`, `review`, `confirm <token>`, `cancel` (reads `imports/`, edit permission); privileged plans: `weditor import <code> confirm` | `/api/import/*` (upload or paste; privileged plans mint a console code) | M15bCheck |
| Use a preset: choose, answer, name, preview, review, all-or-nothing write (M38b) | `presets`, `presets use <id> [input=value …]`, then `import review`, `confirm <token>` | **Add**; `/api/presets`, `/api/presets/preview`, `/api/presets/plan`, then `/api/import/review` and `apply` | M38bPresetCheck, M30ParityCheck |
| Begin on a server with nothing of its own (M40a) | the last line of the start in the console, then `presets` | the start page, *What do you want to do?*: on the **Overview** and beside an empty list, then the same preset questions (`fresh` in `GET /api/overview`, `/api/commands` and `/api/triggers`) | M40StartCheck, web-start-acceptance |
| See it in game (M40b): the part of a definition that can be seen, for one player, nothing else done | `play <command\|trigger> <name> [subcommand]`, for oneself; from the console `play <command\|trigger> <name> <player> [subcommand]`; **[Show me]** in the definition's screen and the draft's | **Show me** on a definition and after Save: `GET /api/show`, `POST /api/<kind>/<name>/show`, `POST /api/show/stop` (the open draft of it, else as saved; edit permission) | M40ShowCheck, web-show-acceptance |
| Write a coloured or clickable text without knowing the tags (M40c) | none: chat and console take the text as it is written, tags included | the tools above every field that holds a text players see: colour, style, link, **Insert**, *Change to tags*; `formatted`, `label`, `sample` and `topic` in the forms, `/api/presets` and `/api/reference` | M40TextCheck, text-tools-runtime, web-text-acceptance |
| Find the optional parts, and read a definition as YAML (M40d) | the definition's screen lists every setting; the YAML of one is what `editor export` writes | **More options** on the page (the empty parts, each with when it is wanted) and **YAML** in place of the form: `GET /api/<kind>/<name>/yaml` (the open draft of it, else as saved; browse permission) | M40SimpleCheck, web-simple-acceptance |
| Type a definition anew as YAML (M40d) | not in chat, where a text of several lines cannot be typed; `import <file>` with *Replace* takes one from a file | **Edit** in the **YAML** view: `POST /api/<kind>/<name>/yaml` (`yaml`, `stamp`) puts it in the draft | M40SimpleCheck, web-simple-acceptance |
| Make a text move (M41): the action `animation` | the same fields as any action, one by one; **[Show me]** plays it | the creator: a game screen, examples, a time bar for each line, frames by hand; *Make it move* on a title, an action bar or a boss bar; `POST /api/show/try` plays what is not in the draft yet | M41AnimationCheck, animation-runtime, web-animation-acceptance |
| Several servers to choose from (M40e): `server` as a list, `pick`; the event `server_stopped`; the presets `lobby` and `server-stops` | the same fields and presets as any other; several names with a comma between them | chips with the names of the proxy's servers under the field; *Which one first* appears with the second server; names in the Wiki's *How do I…?* open the preset | M40JobsCheck, web-jobs-acceptance |
| Keep a definition, or a preset file, as a preset (M38b) | `presets save <id> from command\|trigger <name>` (asks for the servers and permissions it finds), `presets keep <file>` (reads `imports/`) | **Save as preset** on a definition or a file, with the choice of pieces and questions; **Import YAML**; `/api/presets/source`, `save`, `keep`, `own/<id>` (download, delete) | M38bPresetCheck, M30ParityCheck |

Intentional differences: the browser downloads or copies; Chat and the console write a generated file name into the one
fixed `exports/` folder. Neither path changes any stored file. For import, the browser uploads or pastes while Chat and the console
read a file from the fixed `imports/` folder (accepted gap: no upload from Chat); the plan, the checks, the two-stage tokens and
the privileged-code rule are the same.

## Integrations (M16)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| See every integration: state, version, reason, error count, what it provides, which triggers depend on it | `integrations`, `integrations info <id>` (admin permission) | read-only **Integrations** section of the Configs tab (`integrations` in `GET /api/configs`, browse permission) | M16bCheck, M16cCheck, web-m16-acceptance |
| Re-detect, re-arm an integration switched off after errors, say whether a restart is needed | `integrations check` | not applicable | M16bCheck |
| Switch an integration on or off, change `call-timeout` / `failure-threshold` | edit `config.yaml` (reload; `veloauth` needs a restart) | not applicable (view-only, like `editor.web.*`) | M16bCheck |

Intentional difference: Weditor only reads; there is no toggle and no `check` button, so nothing in the browser can change what the proxy binds.

## Overview (M38d, M40a)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| List the triggers whose runs failed, and what is switched on but cannot work as written, with the reason and a way to the definition | `check` (admin permission); a click opens the definition for a player who may browse the editor | the top of the **Overview** page; `GET /api/overview` | M38dCheck, M40OverviewCheck, web-overview-acceptance |
| The state at a glance: players by server, what is on and off, what the clock starts next, what ran lately | in parts: `commands`, `triggers`, `history`, and Velocity's own `/glist` | the rest of the **Overview** page, which follows by itself while it is open (`GET /api/overview/live`) | M40OverviewCheck, web-overview-acceptance |

## Connecting and keeping state (M15c, M15d)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| Say why the listener did not start (feature off, refused config, port in use, no permission, bad address) | the reason is printed by `weditor start` | not applicable (the page cannot open without a listener) | M15dCheck |
| Connection checklist with hints for known bad settings and a self-check | `weditor check` (players: `[Check]` on `status`) | not applicable | M15dCheck |
| Copy the pairing link | players: `[Copy link]`; console prints the plain URL | not applicable | M15dCheck |
| Session expiry warning, **Stay signed in**, sign in again in place | not applicable | `timing` in `GET /api/session`, banner and reconnect gate | jsdom, web-m15-acceptance |
| Automatic retry while the server is unreachable | not applicable | gate with countdown, twelve attempts | jsdom, web-m15-acceptance |
| Sign in with a short code instead of a link (opt-in) | `weditor code` (same permission as `start`) | the sign-in box takes `shortCode` | M15d6Check, jsdom, web-m15-acceptance |
| Keep open drafts across a proxy restart (opt-in journal) | the same journal restores the player's or console's draft at startup; `editor drafts` lists it | `restored` in the draft view and a notice | M15c5Check, web-m15-acceptance |
| Keep the person's own draft alive while the page is in use; say how long it has left after signing in again | the chat editor's draft lives with the player's connection (`DraftSessionManager`, 10 idle minutes, renewed by every edit) | `POST /api/draft/touch` from the activity heartbeat; `timing.draftRemainingMs`; notice after the gate | M15cCheck, jsdom, web-m15-acceptance |
| Warn that a second tab shares the draft | not applicable | `BroadcastChannel` between tabs of one browser | jsdom, web-m15-acceptance |
| Rebuild "waiting for the console" after a reload | not applicable: the chat editor uses two-stage tokens and `editor review` re-issues its buttons for a draft left open | `GET /api/draft/pending-apply` returns the code this session was already given | M15cCheck, web-m15-acceptance |
| Remember where you were; keep unsaved text across a reload | not applicable (the chat editor has no page to reload; its draft lives on the server) | workspace snapshot v2 and tab-only recovery record | jsdom, web-m15-acceptance |

These are Weditor-only by design: they exist because a browser tab can expire, reload or lose its network, which a chat
session cannot. The two Chat/console-visible parts, the start reason and the connection check, are typed commands.

## Not in the matrix on purpose

Rebase, merge, durable undo, several Drafts per actor and editing a whole YAML file as text are non-goals (design 17). Configs
(`ConfigDraft`) is Weditor-only by design and does not use these registries.

Weditor-only by design as well: the Wiki and the floating Wiki (M13, M29; Chat links to it instead), the light and dark
themes, Ctrl+S and the other keyboard shortcuts, and the relay (M26), which only changes how the page reaches the proxy.
Chat-only by design: `reload`, `debug`, `integrations check`, `weditor start|stop|code`, `history clear` and
`state forget`, which act on the whole proxy rather than on one definition.

Neither editor's: the public API for other plugins (M32, [docs/API.md](API.md)). What it adds to the vocabulary
(events, placeholders, conditions, actions) is edited in both like the built-in vocabulary, from the registries.

## Interaction contract (Weditor)

- Every Draft write carries the revision the page last saw and runs one at a time (`GUARDED_ROUTE`: form, field, actions,
  trigger, steps, subcommands). A stale revision answers `REVISION_CONFLICT`, nothing is applied, and the page reloads
  the definition.
- Text typed into a form and not yet saved survives a re-render of that form and a conflict reload, is marked as unsaved
  (`unsaved-input`) and is never mixed with the committed Draft value. A form that was just submitted is reset instead.
- A problem inside a console step or a subcommand is addressed by where it is (`to-run.5.command`, `subcommands.help.message`) and Weditor marks that row, or the field of its form while it is open.
- A diagnostic names the action list it is about (`actions.N…`, `on_failure.N…`, `on_error.N…`). When another list is
  showing it points at that list's tab, and activating it opens the list.
