# M8c — Command Forms and Action-List Builder

**Status:** Implemented (`src/main/java/com/bachcter/velocityconduit/editor/`, `commands/EditorCommand.java`)
**Spec:** [M8_ADMIN_CONFIG_EDITOR.md](M8_ADMIN_CONFIG_EDITOR.md) §3.B, §3.C, §4 (M8c)
**Foundation:** [M8A_EDITOR_FOUNDATION_DESIGN.md](M8A_EDITOR_FOUNDATION_DESIGN.md) (drafts, sessions, permissions, safe writer)
**Browser:** [M8B_BROWSER_CRUD.md](M8B_BROWSER_CRUD.md) (listing, detail, create/copy/rename/delete/confirm)
**Regression:** `tools/check/M8cCheck.java` (77 checks, pure logic, no proxy)

## 1. What M8c adds

M8b created a disabled `{enabled: false}` placeholder and left the type-specific content for later. M8c fills it in:

- a **schema-driven command form** that offers only the fields valid for the selected command type;
- the **action-list builder** for sequence commands: add, edit, delete and reorder entries;
- a rule that the editor **never drops an unknown field**: extra keys on a command, and extra keys inside an
  action entry, are carried through every edit;
- a **builder session**: create → choose type → build actions → one confirm, all on one draft.

## 2. The schema package (`editor.schema`)

M8a §3 proposed deriving the forms from the parsers' own vocabulary. M8c takes the first, non-invasive step: a small
schema package that mirrors the very field sets the parsers read, with a drift guard that fails the build if the two
ever disagree.

| Class | Responsibility |
|---|---|
| `FieldSpec` | One form input: key, required hint, help text. |
| `NodeSpec` | The fields of one node kind, in the order a guided form asks them. |
| `CommandSchema` | The command types and each type's fields, mirroring `CommandType` / `BaseCommand` / `CommandFactory`. |
| `ActionSchema` | The action types per scope and each type's fields, mirroring `ActionParser`'s own `warnUnknown` sets. |

The schema decides only **what the form shows**. It never adds a validation rule: a value the form writes is still
checked by the same `CommandFactory` / `ActionParser` that loads a real file.

### 2.1 Command types and fields

| Type | Type-specific fields |
|---|---|
| `broadcast` | `message`, `view_permission` |
| `message_self` | `message` |
| `message_other_player` | `message` (needs an `otherPlayer` parameter) |
| `sequence` | `actions` (edited through the action builder) |
| `console_command` | `to-run` |

Every type also reads `command`, `aliases`, `permission`, `sound`, `enabled` and `type`.

### 2.2 Action types (command-sequence scope)

`message`, `broadcast`, `title`, `actionbar`, `bossbar`, `sound`, and a bare `delay`. The trigger-only
(`run_trigger`, `console_command`, `player_command`) and proxy-only (`broadcast`, `console_command`) sets are modelled
for the trigger phase (M8d) but are **not** offered in a command sequence, exactly as `ActionParser` rejects them.

## 3. Preserving unknown fields

The product principle is that fields the editor does not understand must never be silently discarded.

- **A command edit** (`CommandForms`) sets only the keys the schema knows. When the type changes it removes only the
  *known* type-specific keys that no longer apply (for example `view_permission` when a broadcast becomes a
  `message_self`); a shared key such as `message` stays, and a foreign key such as `x-owner` or a nested `x-meta` is
  never touched.
- **An action edit** (`ActionLists`) starts from the existing entry, clears only the known action keys the new type
  does not support, applies the supplied fields, and leaves every foreign key inside the entry (`x-note`, …) in place.
- Clearing a foreign field is refused: `unset` only accepts editor fields, so an extra field is never removed by
  accident (M8a §3).

## 4. The action-list builder

`ActionLists` reads the list, and each mutation returns one `EditOp` that replaces the whole list, so the session's
op log and revision stay meaningful.

| Operation | Effect |
|---|---|
| `add` | Appends an entry built from the chosen type and its fields. |
| `update` | Replaces one entry, preserving its foreign fields; a `type` change clears the fields of the old type. |
| `remove` | Deletes one entry. |
| `move` | Moves an entry up or down by one, clamped to the list bounds. |

Every operation opens (or reuses) the managed draft, applies the change, and validates the **whole configuration**
through the real parsers, so an action that is syntactically allowed but semantically empty (a `message` with no text)
is reported before anything is written.

## 5. One draft per builder session

`EditorBrowser.managedDraft` reuses the admin's live draft when it already targets the same managed definition, so a
sequence of `create` → `form` → `action add` → `action add` accumulates in a single draft and is written by **one**
confirm. A brand-new definition that exists only in the open draft therefore keeps working before its first save.

## 6. Commands

```
/velocityconduit editor form <command> <name>
/velocityconduit editor set <command|trigger> <name> <field> <value...>
/velocityconduit editor unset <command|trigger> <name> <field>
/velocityconduit editor actions command <name>
/velocityconduit editor action add command <name> <type> [key=value ...]
/velocityconduit editor action edit command <name> <index> [type] [key=value ...]
/velocityconduit editor action delete command <name> <index>
/velocityconduit editor action move command <name> <index> up|down
```

The form and the action list are read-only for definitions in administrator-authored files; every edit re-checks the
`velocityconduit.editor.edit` permission and re-resolves the acting player on each callback. `confirm`, `cancel` and
the M8a timeout/discard rules are unchanged.

### 6.1 Action field grammar (`ActionFields`)

The `[key=value ...]` remainder of `action add`/`action edit` is parsed by `ActionFields` (pure Java, no Adventure or
Velocity type) rather than by splitting on whitespace, so values may contain spaces. The grammar:

- a field is `key=value`; a key is non-empty, contains no `=` or whitespace, and may appear only once;
- an unquoted value runs to the next unescaped whitespace; `\` escapes the next character
  (`message=Welcome\ to\ our\ server`, `command=say\ a\=b`, `message=line\nbreak`);
- a quoted value is wrapped in matching `"` or `'` and may contain spaces, `=` and escapes
  (`message="Welcome to our server"`, `title="Say \"hi\""`);
- an empty value is `key=` or `key=""` and yields the empty string;
- a list value is `key=[a, "b c", d]` (elements comma-separated, quoted or unquoted and trimmed); `key=[]` is an empty
  list. A value that begins with `[` is a list, so a literal leading bracket must be quoted.

Any malformed input (a bare token without `=`, an unterminated quote/escape/list, a stray `]`, a duplicate key) is
reported with a message and is rejected **before** the draft is opened or a pending confirmation is replaced.
`M8hCheck` covers both the grammar directly and the real Brigadier `action add`/`action edit` path with multi-word
values.

## 7. Acceptance-criteria mapping (M8c)

| Spec AC | Where satisfied | Check |
|---|---|---|
| Only valid fields per type | `CommandSchema` / `ActionSchema` + `CommandForms` / `ActionLists` refusals | drift guard, field-restriction checks |
| A type-specific field is not shown for another type | `EditorBrowser.commandForm` field set | form checks |
| Add / edit / delete / reorder actions | `EditorBrowser.addAction` … `moveAction` | builder checks |
| Unknown fields preserved | `CommandForms` / `ActionLists` preserve foreign keys | form and action preservation checks |
| Parser stays the only authority | every operation validates through `DraftValidator` | empty-action and rejected-entry checks |

## 8. Deliberately out of scope for M8c (next phases)

- **M8d:** event/scope-aware trigger forms, the recursive condition tree (`all`/`any`/`not`), `proxy_conditions`,
  chains and the `on_failure`/`on_error` handler lists — the action builder here is written to be reused for them.
- **M8-F1:** the config diff and static Execution Flow Preview.
- **M8e:** the manual→managed import workflow, rollback command, in-game help, and the real-proxy click pass.

## 9. Drift guard

`M8cCheck` links the schema to the parsers, so the form cannot offer a field the parser does not read or a type it
does not accept:

- the editor's command-type list has the same size as `CommandType.values()` and every value parses;
- a definition built from *every* schema field of a type parses with no errors and no "unknown field" warning;
- a command sequence offers exactly the player action types plus `delay`, and the parser rejects the trigger-only /
  command action types the editor does not offer;
- every schema field of every action type parses with no "unknown field" warning, while a known field of a *different*
  action type **is** reported as unknown — proving the schema is not a superset of the parser's vocabulary.
