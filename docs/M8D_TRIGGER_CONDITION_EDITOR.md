# M8d — Trigger, Condition, Chain and Handler Editor

**Status:** Implemented (`src/main/java/com/bachcter/velocityconduit/editor/`, `commands/EditorCommand.java`)
**Spec:** [M8_ADMIN_CONFIG_EDITOR.md](M8_ADMIN_CONFIG_EDITOR.md) §3.B–C, §4 (Triggers, Conditions, Actions and Advanced Sections), §8 (M8d)
**Foundation:** [M8A_EDITOR_FOUNDATION_DESIGN.md](M8A_EDITOR_FOUNDATION_DESIGN.md) (drafts, sessions, permissions, safe writer); [M8B_BROWSER_CRUD.md](M8B_BROWSER_CRUD.md) (browser and CRUD)
**Regression:** `tools/check/M8dCheck.java` (73 checks, pure logic, no proxy)

## 1. What M8d adds

M8b could create a disabled trigger placeholder but not fill it in. M8d is the guided trigger editor on top of the same
draft/session/writer foundation:

- **event- and scope-aware forms**: `join`, `first_join`, `server_switch`, `disconnect`, `auth_success`, `interval`,
  `schedule`, `chain`; the editor offers `every` only for an interval trigger, `at`/`days`/`timezone` only for a
  schedule trigger, `from`/`to` only for `server_switch`, and per-player run limits only for a trigger that runs for
  players;
- a **recursive condition-tree builder** for `server`, `permission`, `first_join`, `auth_method`, `username` and the
  `all` / `any` / `not` groups, nested up to the parser's own depth limit;
- **`proxy_conditions`** for proxy-wide triggers (`online_players` and its groups), kept separate from player
  conditions;
- **chains** (`then`) and **`on_failure` / `on_error` handler** lists.

Everything is applied to a **draft**; nothing is written until the M8b confirm step, which re-validates and then saves
through the M8a backup/atomic-write/rollback protocol.

## 2. Layering (why it is testable without a proxy)

```
EditorCommand (Adventure + Brigadier)   renders the form, turns button clicks into commands
        │  calls
        ▼
TriggerEditor (pure Java)               guided field/condition/chain/handler operations on a draft
        │  uses                         │ reads
        ▼                               ▼
EditorBrowser (openOrReuse a draft)   TriggerSchema + ConditionTree (schema metadata, context rules, tree model)
        │  uses
        ▼
EditorService / DraftSession / DraftValidator / ManagedFileWriter   (M8a foundation)
        │  reads
        ▼
TriggerFactory / ConditionParser / ProxyConditionParser / ActionParser   the parser/validator stays the only authority
```

`TriggerEditor`, `TriggerSchema` and `ConditionTree` import no Velocity or Adventure type, so `M8dCheck` exercises the
whole trigger-editing surface directly. `EditorCommand` is a thin adapter that renders the form and turns clicks into
the same `/velocityconduit editor trigger …` commands a human would type, so every callback is re-authorized.

## 3. Schema metadata and context rules

`TriggerSchema` derives its vocabulary from the parsers so editor and runtime cannot drift:

| Source | Used for |
|---|---|
| `TriggerType.values()` | the list of valid events |
| `ConditionParser.NAMES` / `ProxyConditionParser.NAMES` | player vs proxy condition names |
| `ConditionParser.AUTH_METHODS` | `auth_method` suggestions |
| `ConditionParser.MAX_DEPTH` / `ProxyConditionParser.MAX_DEPTH` | the condition nesting limit |
| `TriggerFactory.MIN/MAX_EVERY_MILLIS`, `MAX_TIMES_LIMIT` | interval and run-limit bounds |

`TriggerSchema.rule(field, events, scope)` returns whether each field is **shown** and a short **note** explaining why,
so the chat layer can explain a hidden field instead of silently ignoring it. `TriggerSchema.issues(...)` names the
combinations the editor **refuses** to write (with a plain-language reason) — the same combinations the parser rejects:

- player `conditions` on a trigger that runs for the proxy (use `proxy_conditions`);
- `proxy_conditions` on a player-scoped trigger;
- `then` on a proxy-wide trigger;
- more than one event on a proxy-wide trigger;
- `scope: player` on a schedule trigger.

Warnings the parser also raises (`join` + `first_join`, stale `every`/`at`/`from`) are hints, not refusals.

**The parser is still the authority.** Every operation returns a `DraftValidator.Result` produced by the real
`TriggerFactory`/`ConditionParser`/`ProxyConditionParser`/`ActionParser`, and the writer re-validates the exact bytes
before touching the disk. When the schema and the parser could disagree, the parser wins and its error is shown.

## 4. Condition tree builder

`ConditionTree` is a small sealed model (`Leaf`, `Group`) with a YAML round-trip and a depth function:

- `fromList(raw)` reads the draft's `conditions`/`proxy_conditions` list; an unrecognised shape returns `null`, so the
  editor **leaves the field untouched** rather than damaging a hand-written value;
- `toList(tree)` serialises back to the list-of-single-key-maps the parser expects;
- `depth(tree)` counts group nesting exactly as the parser does, so comparing it against
  `ConditionParser.MAX_DEPTH` (8) forbids exactly what the parser rejects;
- `add` / `remove` / `get` / `isGroup` operate on dotted index paths (`0.1`, or `root`), so the chat layer can add a
  leaf or a group at any position and remove any node without re-writing the rest of the tree.

The editor only ever rewrites the `conditions`/`proxy_conditions` list it is editing; every other trigger field (and
every unknown field) is carried through as a node it never touches.

## 5. Commands

```
/velocityconduit editor trigger <name>                                  show the trigger editor form
/velocityconduit editor trigger <name> set <field> <value>              set a scalar/list field
/velocityconduit editor trigger <name> unset <field>                    remove an optional field
/velocityconduit editor trigger <name> condition add <path> <type> <value>
/velocityconduit editor trigger <name> condition remove <path>
/velocityconduit editor trigger <name> condition group <path> <all|any|not>
/velocityconduit editor trigger <name> condition clear
/velocityconduit editor trigger <name> proxy add|remove|group|clear ... proxy_conditions (online_players)
```

`set` accepts `on` (comma-separated events), `scope`, `from`, `to`, `once`, `max_times`, `cooldown`, `every`, `start`,
`at`, `days`, `timezone` and `then` (comma-separated trigger names). `path` is a dotted index path (`root` for the top
level). As in M8b, a change produces a validated draft and a `[Confirm]`/`[Cancel]` step; because the editor **reuses
the admin's draft** for the same trigger, several fields can be set across commands before one confirm.

## 6. Reference compatibility (M8c)

The main `actions` list is M8c's schema-driven action/component builder. M8d supplies the surrounding trigger
structure — events, scope, limits, `conditions`/`proxy_conditions`, `then`, and the `on_failure`/`on_error` slots —
and accepts an already-built action list for the handler slots (`TriggerEditor.setHandler(key, actions)`), so M8c's
builder can drop straight in without a second action model.

## 7. Acceptance-criteria mapping (M8d)

| Spec AC | Where satisfied | Check |
|---|---|---|
| Prevents or clearly identifies incompatible event/scope/condition/action combinations | `TriggerSchema.issues` refuses before a draft is built; the parser's validation reports the rest | schema + conditions checks (`player conditions are refused on a proxy-wide trigger`, …) |
| Nested conditions respect the depth limit | `ConditionTree.depth` vs `ConditionParser.MAX_DEPTH` | depth-limit checks (8 accepted, 9 refused) |
| Proxy-wide triggers use `proxy_conditions` and reject player-only options | schema rules + `TriggerEditor.setConditions`/`setProxyConditions` guards | conditions checks |
| Unknown fields preserved | only the edited routes are written; `_editor.yml` copy keeps everything else | preservation checks (`x-owner`/`x-meta` survive) |
| Draft-only, parser-authoritative, safe persistence | reuse of the M8a/M8b foundation | end-to-end save + re-validate checks |

## 8. Deliberately out of scope for M8d (next phases)

- **M8c:** the type-specific command forms and the main action-list component builder.
- **M8-F1 (CTE-15):** configuration diff and non-executing static Execution Flow Preview.
- **M8e:** the full manual→managed import workflow, rollback command, in-game help, and the real-proxy (in-game click)
  pass over the EditorCommand rendering.
