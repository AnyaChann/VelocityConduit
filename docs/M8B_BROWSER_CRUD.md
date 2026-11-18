# M8b — Chat Browser and Basic CRUD

**Status:** Implemented (`src/main/java/com/bachcter/velocityconduit/editor/`, `commands/EditorCommand.java`)
**Spec:** [M8_ADMIN_CONFIG_EDITOR.md](M8_ADMIN_CONFIG_EDITOR.md) §3.A, §6, §8 (M8b)
**Foundation:** [M8A_EDITOR_FOUNDATION_DESIGN.md](M8A_EDITOR_FOUNDATION_DESIGN.md) (drafts, sessions, permissions, safe writer)
**Regression:** `tools/check/M8bCheck.java` (41 checks, pure logic, no proxy)

## 1. What M8b adds

M8a defined the session lifecycle, permissions, draft validation and the safe write protocol, but nothing rendered or
drove it. M8b adds the chat browser and the first CRUD operations on top of that foundation:

- a **paginated listing** of Commands and Triggers, with **search** and a **detail** view;
- **create**, **copy**, **rename**, **enable/disable** and **delete**, each through a validated draft and a confirmed,
  safe save;
- **name-conflict detection** before any file is touched;
- a **Drafts** view for the admin's own open draft, plus **cancel** (and the foundation's idle **timeout**) which
  discard the draft without saving.

## 2. Layering (why it is testable without a proxy)

```
EditorCommand (Adventure + Brigadier)   renders views, turns button clicks into commands
        │  calls
        ▼
EditorBrowser (pure Java)               permission checks, catalog listing, CRUD → validated DraftSession
        │  uses
        ▼
EditorService / DraftSession / DraftValidator / ManagedFileWriter   (M8a foundation)
        │  reads
        ▼
ConfigManager → CommandFactory / TriggerFactory …   the parser/validator stays the only authority
```

`EditorBrowser` imports no Velocity or Adventure type, so `M8bCheck` exercises the whole browse/CRUD surface directly.
`EditorCommand` is a thin adapter: it renders `EditorBrowser`'s records as chat components and turns clicks into the
same `/velocityconduit editor …` commands a human would type, so every action is re-authorized on the callback.

## 3. Browser model

| Class | Responsibility |
|---|---|
| `DefinitionCatalog` | Read-only index built from the live `ConfigManager.Source`s: name, kind, file, origin (editor/manual), enabled, type/summary. Search + conflict lookups. |
| `DefinitionEntry` | One definition's summary row. |
| `Page<T>` | Pagination that clamps out-of-range requests to the valid page. |
| `EditorBrowser` | Entry point: `listing`, `detail`, `currentDraft`, `cancel`, and the CRUD operations; every method checks permissions and returns a `View`/`Operation`. |

The catalog is never authoritative: it re-reads the live sources on every call, so a reload (including one triggered by
a save) is reflected immediately, and it is rebuilt on demand rather than cached.

## 4. CRUD semantics

All operations open a draft of the **editor-managed** file for the kind (`commands/_editor.yml`, `triggers/_editor.yml`),
apply one structural edit, then validate the whole configuration in context through the real parsers. Nothing is
written until the admin presses **Confirm**, which calls the M8a `EditorService.save` with a fresh single-use token
(backup → atomic write → reload → rollback on rejection).

| Operation | Effect | Notes |
|---|---|---|
| create | Inserts `name: {enabled: false}` | Starts **disabled**, so a half-filled definition can never take effect; M8c fills the type-specific fields. |
| copy | Deep-copies any definition (manual or managed) into the managed file | Copy is forced **disabled**; unknown fields are preserved; the source file is never modified. This is also the safe route to move a hand-written definition under editor management (full import workflow remains M8a §5.3 / M8e). |
| rename | Moves the managed definition's node to a new key | Managed only; conflicts refused. Renaming can break `run_trigger`/`then` references — the validator reports that and blocks the save. |
| enable/disable | Sets `enabled` | Managed only. Enabling an incomplete definition fails validation and the file is left untouched. |
| delete | Removes the managed definition's node | Managed only; always requires confirmation. |

### 4.1 Only managed files are written

A definition is *editor-managed* iff it lives in an `_*.yml` file (matches `DraftTarget.isManaged()`). Rename, delete
and enable/disable **refuse** a definition from an administrator-authored file with an explanation; the detail view
marks it read-only. This honours M8b's requirement: hand-written YAML is never rewritten without a verified
round-trip-safe strategy or an explicit import workflow. Copy is allowed *from* a manual definition because it only
ever writes the managed copy.

### 4.2 Name conflicts

`EditorBrowser` pre-checks the catalog before opening any draft, so a duplicate name is reported immediately with the
file that already uses it (`a command named 'x' already exists in commands/foo.yml`). The parser's own duplicate check
still runs during validation as the final authority.

## 5. Permissions

Checked on entry and again on every state-changing callback through the M8a `EditorActor`/`EditorPermission`:

- `velocityconduit.editor` — open the editor, browse, search, view details, see/cancel a draft;
- `velocityconduit.editor.edit` — create, copy, rename, enable/disable, delete, confirm;
- `velocityconduit.editor.privileged` — save a draft containing a privileged console action (unchanged from M8a).

The `editor` literal requires the browse permission; the browser re-checks edit on every operation. A player source is
resolved to its UUID; console maps to the zero UUID.

## 6. Commands

```
/velocityconduit editor
/velocityconduit editor commands [page]
/velocityconduit editor triggers [page]
/velocityconduit editor search <command|trigger> <text>
/velocityconduit editor show <command|trigger> <name>
/velocityconduit editor new <command|trigger> <name>
/velocityconduit editor copy <command|trigger> <source> <name>
/velocityconduit editor rename <command|trigger> <from> <to>
/velocityconduit editor enable|disable <command|trigger> <name>
/velocityconduit editor delete <command|trigger> <name>
/velocityconduit editor confirm | cancel | drafts
```

Listing and detail rows carry clickable `[Show]`, `[Rename]`, `[Copy]`, `[Enable]`/`[Disable]`, `[Delete]`, `[Prev]`,
`[Next]`, `[Confirm]` and `[Cancel]` buttons.

For an in-game player, these controls are clickable chat components. For a Velocity `ConsoleCommandSource`, the same rows print the full executable command inline (without the leading `/`), because console input cannot activate Adventure click events. Confirmation and cancellation lines include the one-time operation token, so the operator can type `velocityconduit editor confirm <token>` or `velocityconduit editor cancel <token>` directly. Destructive/privileged operations print a fresh token for each confirmation stage. Rename/Copy show the full command followed by `<new-name>` instead of relying on a suggest-command prompt.

- `[Show]` runs `/velocityconduit editor show <kind> <name>` and only reads: it displays the definition (including a
  read-only one) and never opens or changes a draft. A failed lookup is reported as a visible error.

- `[Enable]`/`[Disable]` takes effect immediately for the selected definition; it does not open a draft or need `Review & apply`. The shared safe-save path validates the resulting YAML, creates a backup, reloads the configuration, and rolls the file back if reload fails. If any admin has an unapplied draft against that same YAML file, the toggle is refused so that draft cannot become stale; apply or discard the draft first.
- `[Rename]`/`[Copy]` are **prompts**: they use `ClickEvent.suggestCommand` to fill the chat box with
  `/velocityconduit editor rename|copy <kind> <source>` plus a trailing space, and the admin types the new name and
  presses Enter. A literal placeholder (`NEW_NAME`, `COPY_NAME`) is never executed. The name is validated by
  `EditorBrowser` when the completed command runs, and a conflict is reported before any draft is opened.
- `[Copy]` is also offered for a read-only hand-written definition, because copying it into an editor-managed file is
  the only supported way to change it; the hand-written source file is never modified.

## 7. Cancel, timeout, stale drafts

- **Cancel** (`/velocityconduit editor cancel`) discards the admin's draft and clears any pending confirmation;
  nothing is written.
- **Timeout** and **disconnect** are handled by the M8a `DraftSessionManager` (idle 10 min, swept on every callback);
  a timed-out or disconnected draft is simply dropped.
- A **stale confirmation** (the draft changed, or the token was already used) is rejected by the foundation's
  single-use token check; the browser's `confirm` surfaces the failure instead of saving.

## 8. Acceptance-criteria mapping (M8b)

| Spec AC | Where satisfied | Check |
|---|---|---|
| Discover and inspect definitions without opening files | `DefinitionCatalog` + listing/detail views | catalog/pagination/detail checks |
| CRUD enforces permissions | `EditorBrowser` requireBrowse/requireEdit; `EditorCommand` literal guard | permission checks |
| Name conflicts detected | `requireNameFree` before opening a draft | conflict checks |
| Clear success/error feedback | `EditorOperationException` messages; validation feedback rendered as ERROR/WARN rows; save outcome with backup name and counts | conflicts, enable/disable checks |
| Cancel and timeout abandon the draft without saving | `EditorBrowser.cancel` + `DraftSessionManager` sweep | cancel checks (timeout/persist covered by `M8a2Check`/`M8aQaCheck`) |
| Safe persistence, manual files untouched | managed-files-only writes; `ManagedFileWriter` backup/rollback | create/copy checks assert manual files are byte-for-byte unchanged |

## 9. Deliberately out of scope for M8b (next phases)

- **M8c:** schema-driven command/action forms (create currently makes a disabled placeholder); action-list component
  builder.
- **M8d:** event/scope-aware trigger forms, condition trees, chains, `on_failure`/`on_error` editors.
- **M8a §5.3 / M8e:** the full manual→managed import workflow (copy is the interim path), rollback command,
  in-game help, and real-proxy (in-game click) validation. The Adventure rendering compiles against Adventure 4.26.1
  and 5.2.0; its click behaviour is exercised by the pure layer and remains for M8e's real-proxy pass.
