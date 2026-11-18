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

## Triggers

| Operation | Chat | Web | Test |
|---|---|---|---|
| Events and scope | `trigger <name> set on|scope …` | `/trigger` (settings) | M8d, M10e |
| Per-field settings (`every`, `start`, `at`, `days`, `timezone`, `from`, `to`, `once`, `max_times`, `cooldown`, `then`) | `trigger <name> set|unset <field> …` | per-field Save / Clear (`/trigger`) | **T** (cooldown), M8d |
| Player conditions: add, set in place, remove, group, clear | `trigger <name> condition add|set|remove|group|clear …` | condition builder | **T** |
| Proxy conditions: same operations | `trigger <name> proxy add|set|remove|group|clear …` | condition builder | M8d, M13F6Check |
| Unsupported condition tree (unknown / other-scope / malformed node) | shown, refused for node edits | shown raw | read-only in both |
| Action lists `actions`, `on_failure`, `on_error`: add, edit, copy, move, delete | `action … trigger[.on_failure|.on_error] …` | list tabs on `/actions` | **T** |

## Export (M15a)

| Operation | Chat / console | Web | Test |
|---|---|---|---|
| Export one definition (comments kept), one file (byte for byte), a trigger chain, or everything as a zip | `export definition|file|chain|all …` (writes into `exports/`, needs the edit permission) | `/api/export/plan`, `/api/export` (download or copy, browse permission) | M15aCheck |
| Import a YAML file or export zip through a plan (new / identical / conflict / invalid / reserved / blocked), resolve per item, review, two-stage apply, all-or-nothing write | `import <file>`, `show`, `resolve`, `review`, `confirm <token>`, `cancel` (reads `imports/`, edit permission); privileged plans: `weditor import <code> confirm` | `/api/import/*` (upload or paste; privileged plans mint a console code) | M15bCheck |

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

Rebase, merge, durable undo, several Drafts per actor and arbitrary YAML editing are non-goals (design 17). Configs
(`ConfigDraft`) is Weditor-only by design and does not use these registries.

## Interaction contract (Weditor)

- Every Draft write carries the revision the page last saw and runs one at a time (`GUARDED_ROUTE`: form, field, actions,
  trigger, steps, subcommands). A stale revision answers `REVISION_CONFLICT`, nothing is applied, and the page reloads
  the definition.
- Text typed into a form and not yet saved survives a re-render of that form and a conflict reload, is marked as unsaved
  (`unsaved-input`) and is never mixed with the committed Draft value. A form that was just submitted is reset instead.
- A problem inside a console step or a subcommand is addressed by where it is (`to-run.5.command`, `subcommands.help.message`) and Weditor marks that row, or the field of its form while it is open.
- A diagnostic names the action list it is about (`actions.N…`, `on_failure.N…`, `on_error.N…`). When another list is
  showing it points at that list's tab, and activating it opens the list.
