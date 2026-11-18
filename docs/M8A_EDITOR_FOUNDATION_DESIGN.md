# M8a-1 Design Note — Draft Model, Schema Metadata, Safe Persistence

**Status:** Design + prototype (no editor code in `src/`)
**Spec:** [M8_ADMIN_CONFIG_EDITOR.md](M8_ADMIN_CONFIG_EDITOR.md) §4, §6, §7, §8 (M8a)
**Prototype:** `tools/check/M8aCheck.java` (14 checks, pure logic, no proxy)

## 0. Decisions in one screen

| Topic | Decision |
|---|---|
| Source of truth | Unchanged: `ConfigManager` → `CommandFactory` / `TriggerFactory` / `ActionParser` / `ConditionParser` / `ProxyConditionParser` + `Problems`. The editor adds **no** validation rules of its own. |
| Draft representation | A draft is a **detached BoostedYAML `YamlDocument`** parsed from the file text (the same node tree the plugin loads), plus metadata. Unknown fields are simply nodes the editor never touches. |
| Writes | The editor writes **only to its own managed files** (`commands/_editor.yml`, `triggers/_editor.yml`; see §5). Admin-authored files are never rewritten; they can be *imported* (§5.3). |
| Why not rewrite arbitrary files | Prototype shows BoostedYAML re-dump keeps unknown fields but **changes formatting and moves/duplicates inline comments** (§5.1). Not acceptable for hand files. |
| Apply | write temp → fsync → backup → atomic replace → existing `CommandsManager.reload()`; if it reports `applied=false`, restore backup. Last-known-good active config is already retained by the existing reload. |
| Validation feedback | Reuse `Problems.Entry(level, where, message)`; the editor adds a thin presentation record (§4). |

## 1. Session / draft lifecycle

State machine per admin session (one active draft per admin, in memory only):

```
 (none) --open--> EDITING --validate--> VALIDATED --confirm--> SAVING --ok--> (closed)
                    ^  |                    |                     |
                    |  +--edit (any change resets to EDITING)     +--fail--> EDITING (disk restored, error shown)
                    +-- cancel / timeout / disconnect / permission loss --> (discarded)
```

Rules:

- **Identity binding:** `DraftSession{ id (random 128-bit), adminUuid, createdAt, lastTouch, baseFingerprint, document, target }`. Every click/command callback carries `sessionId` and `step`, and is accepted only if the sender's UUID equals `adminUuid`, the sender *currently* holds the editor permission, and `sessionId`/`revision` match. A clickable component is never authorization by itself.
- **Revision counter:** each mutation increments `draft.revision`. Confirm components embed `revision`; a stale or replayed confirm (older revision, or already used) is rejected. Confirm tokens are single-use.
- **No mutation of active config:** a draft is built from `Files.readAllBytes` of the target file, parsed into a fresh `YamlDocument` (same settings as `ConfigManager.createYamlDocument`). Active `Source.definitions()` sections are never handed to the editor. Prototype check: "editing the draft does not touch the active document".
- **Timeout:** idle timeout (default 10 min, config `editor.session-timeout`), checked lazily on every callback plus a periodic sweep. Disconnect / server switch of the admin discards the draft; there is no auto-save.
- **Stale detection:** `baseFingerprint` = SHA-256 of the target file bytes at draft start. At SAVING time the file is re-hashed; mismatch → refuse with "file changed on disk since you started", offer *discard* or *rebase* (re-read and re-apply the draft's op list; if an op no longer applies, discard). Same check for definition-name conflicts across all files (the parser already errors on duplicate names; the editor additionally pre-checks to give a precise message).
- **Operation log, not just a tree:** the session also keeps the list of edit ops (`set path value`, `remove path`, `insert/move list item`), which makes rebase, undo and the human-readable change summary cheap, and keeps the diff independent of YAML formatting.
- **Privileged actions:** if the draft contains or adds `console_command` (or `player_command` with `runs-on: backend`), VALIDATED→SAVING requires a second explicit confirm that lists the command text (escaped). Delete always requires the second confirm.
- **Preview is inert:** summary/diff/flow preview read the draft tree only. No action classes are instantiated for execution; validation only constructs parsed definitions (the factories are already pure).

## 2. Draft data model

```java
record DraftTarget(Kind kind /*COMMAND|TRIGGER*/, String name /*null for new*/, Path file /*managed or imported*/)
final class DraftSession { UUID id; UUID admin; DraftTarget target; YamlDocument doc; String baseFingerprint;
                           int revision; State state; Instant lastTouch; List<EditOp> ops; }
```

Edits address nodes by **route** (`triggers.welcome.actions[0].message`), implemented over the live node tree; list items are the `Map<Object,Object>` objects BoostedYAML hands out. Because the editor only `set`s/removes the paths its schema knows, every other node is carried through byte-for-byte *semantically* (prototype: unknown scalar, nested section, list, and field inside an action all survive an edit that changes a known field and adds another).

## 3. Schema metadata linked to existing parsers

Goal: forms are derived from the parsers' own vocabulary so editor and runtime cannot drift.

Today the vocabulary is private literals inside parsers:
`ActionParser.TYPES / PROXY_TYPES / TRIGGER_TYPES` and per-type `warnUnknown(fields, Set.of(...))`, `TriggerFactory.KNOWN_FIELDS`, `ConditionParser.NAMES`, `ProxyConditionParser.NAMES`, `TriggerType`, `CommandType`, limit constants (`MIN_EVERY_MILLIS`, `MAX_TIMES_LIMIT`, `ChainSettings.*_LIMIT`).

**Proposal (M8a-2 implements, behaviour-neutral refactor):**

1. Introduce `FieldSpec(String key, ValueKind kind, boolean required, Bounds bounds, String help)` and `NodeSpec(String id, List<FieldSpec>)` in a new `editor.schema` package.
2. Parsers *consume* the specs instead of private sets: e.g. `warnUnknown(fields, SPEC.keys(), …)` and `TriggerFactory.KNOWN_FIELDS = TriggerSchema.keys()`. The spec is therefore the same object the parser uses for its unknown-field check, so adding a field to a parser without the spec is impossible, not merely tested.
3. Context rules ("which fields are shown") are expressed as small predicates over the draft (`event`, `scope`, `commandType`), e.g. `every` ⇐ `on contains interval`; `at/days/timezone` ⇐ `schedule`; `proxy_conditions` ⇐ proxy-wide; `cooldown/once/max_times` ⇐ player-scoped. These mirror existing parser errors and are **hints only**: the parser's verdict (§4) is final. A guard test iterates every rule and asserts the parser agrees (field offered ⇒ parser accepts it; field hidden ⇒ parser errors/warns), failing the build on drift.
4. Until the refactor lands, a **drift test** (`M8aSchemaCheck`, M8a-2) can reflect on the current constants; this note does not require the refactor to start.

Unknown-key policy: any key not in the spec is "foreign": shown read-only in the detail view as "extra fields (kept)", never offered for deletion except via an explicit *Remove extra field* action, and never removed implicitly. Note the parser only **warns** (`unknown field 'x' ignored`) — a warning is not a request to drop it (prototype check).

## 4. Validation feedback format

Validation = serialize draft → parse with the real factories into a throwaway result → map `Problems`.

```java
record Feedback(Level level /*ERROR|WARN*/, String file, String definition, String field /*nullable*/, String message, String route /*for focus*/)
```

- `Problems.Entry.where` is already `"<file> > <name>"` plus optional action path text; `message` is human-readable. Phase 1 parses `where` (split on `" > "`) into file/definition and keeps the remainder in `message`; no parser change needed. Phase 2 (optional) adds an overload `Problems.error(where, field, message)` that is backward compatible.
- Rendering: errors first, then warnings; each row `[file > definition] message` with a **Focus** click that jumps to the field's form step. Max 8 rows per page; "…and N more" paginated.
- **Blocking rule:** any ERROR blocks Save. WARNs do not block, but warnings *introduced by the draft* (diff against the baseline's warnings) are listed on the confirm screen. A pre-existing warning (e.g. `x-owner` unknown field) must not nag.
- **Whole-configuration validation:** the draft is validated *in context*: all other files are read as-is, the draft replaces/adds its file's text in memory, and `ConfigManager` + factories parse the full set (duplicate names, `run_trigger` targets, chain depth need the whole set). Implementation hook: a `ConfigManager.reloadWith(Map<path, bytes> overrides, Problems)` dry variant that never assigns fields (M8a-2).
- Output also includes the semantic diff (op log) and, later, flow preview — both computed without executing anything.

## 5. Persistence strategy

### 5.1 Prototype findings (BoostedYAML 1.3.1 re-dump of a hand-written file)

Run `java … M8aCheck` (see tools/check). Observed with `HAND_FILE`:

| Property | Result |
|---|---|
| Unknown scalar / nested section / list / field inside action | **Preserved** |
| Unrelated definitions | **Preserved** |
| Header + own-line comments before keys | **Preserved** |
| Inline comments (`key: v  # c`) | **Moved to the line above**; one case was **duplicated** (`# unknown nested section` printed twice); inline comment inside a list item **lost** |
| Quote style, list indentation, scalar style | **Normalised** (`"Hello %player%"` → unquoted, lists de-indented) |
| Byte-identical dump of an unmodified file | **No** |

Conclusion: the node tree is round-trip safe for *data* (the AC), but the writer is not round-trip safe for *text*. Re-dumping admin-authored files would silently alter and sometimes damage comments. Therefore:

### 5.2 Chosen: editor-managed files (Option A) as the only write target in M8a/M8b

- Managed files: `triggers/_editor.yml`, `commands/_editor.yml`. `ConfigManager` skips only dot-files, so the `_` prefix is loaded normally and no loader change is needed (sort order is deterministic). Files carry a header `# Managed by the VelocityConduit in-game editor. Hand edits are kept as data but comments may be reformatted.`
- Definitions record origin: a definition is *editor-managed* iff it lives in an `_editor.yml` file. The browser shows origin; edit/rename/delete of a **manual** definition is not offered (read-only + "Import to editor") until §5.3.
- Initial M8 implementation reused the BoostedYAML dump for all writes. Live QA on beta.5-prep showed that even a scalar edit could reformat unchanged Default.yml content (indentation, quotes, and block lists), making the diff misleading.
- Follow-up decision: YamlSourcePatcher now uses SnakeYAML Engine node marks to replace only changed single-line scalar tokens when the original and serialized draft have the same mapping/sequence shape and order. It reparses the patched text and accepts it only when the resulting node tree matches the validated serialized draft. Unchanged comments, indentation, list style, line endings, and scalar quoting therefore remain intact for scalar-only edits.
- Structural changes (adding/removing/reordering nodes), multiline scalar edits, ambiguous aliases/spans, or any parse/verification failure fall back to the existing BoostedYAML serializer. That fallback remains semantically validated but can normalize formatting; the patcher fails closed rather than risk a malformed or semantically different file.

### 5.3 Import (manual → managed), explicit and reversible

1. Admin picks a manual definition → "Import to editor".
2. Editor copies the definition's **node subtree** (including all unknown fields) into `_editor.yml` under a *pending* name and shows the diff; the original file is **not** modified.
3. Because duplicate names are a parser error, the same save step must remove the original. This is a text edit of the manual file, which is exactly what we avoid. Resolution: instead of deleting, the save step **disables the original by moving it** (`file.yml` → `file.yml.imported-<ts>.bak`, i.e. no longer matches `*.yml`/`*.yaml`) only if the file contains *only* that definition; if it contains others, import is refused with instructions to split the file manually. Never edit a multi-definition manual file. (Open question Q2.)
4. Rollback of an import = restore the `.bak`, delete the managed copy (same backup mechanism below).

### 5.4 Safe write protocol (every save, import, delete)

```
1  check permission + session/revision + baseFingerprint (stale ⇒ abort)
2  serialize draft doc -> bytes; build overrides {managedFile: bytes}
3  dry validate whole config with overrides (reloadWith). ERROR ⇒ abort. DISK UNTOUCHED, ACTIVE UNTOUCHED
4  backup: copy current managed file to  .editor-backups/<name>.<yyyyMMddTHHmmssSSS>.bak  (keep last N=20; dot-dir is ignored by the loader)
5  write bytes to  <file>.tmp (same directory), fsync, Files.move(ATOMIC_MOVE, REPLACE_EXISTING)   [fallback: non-atomic move + warn if FS lacks ATOMIC_MOVE]
6  CommandsManager.reload()  (existing: validates again from disk, swaps atomically, keeps old set on failure)
7  if report.applied == false (or exception): restore the backup bytes the same atomic way, call reload() again, show error. Active config is the last-known-good throughout.
8  success: record result in "recent save results" (file, backup name, counts, warnings)
```

- Step 3 + step 6 are deliberately redundant: 3 gives "fail before touching disk"; 6 is the authority and covers races (another writer, filesystem edits).
- Concurrency: a single in-process write lock for all editor saves; external edits are caught by fingerprint (step 1) and by step 6.
- Crash safety: temp+atomic move means the file is either old or new. A leftover `*.tmp` is ignored by the loader (not `.yml`/`.yaml`) and cleaned at startup. If the proxy dies after step 5 but before 6, the next start loads the new (validated) file; if it were invalid, normal startup rules apply (step 3 makes this unreachable except for external races).
- Rollback command (M8e): `/vc editor rollback <name> [backup]` runs the same protocol with a backup as the "draft".
- Windows: `ConfigManager` already reads files into memory to avoid handle locks; the writer must do the same (never keep handles open), and `ATOMIC_MOVE` over an existing file works on NTFS via `Files.move`.

## 6. Permissions and input safety (M8a scope = design hooks)

- Permission nodes: `velocityconduit.editor` (browse, read-only), `velocityconduit.editor.edit`, `velocityconduit.editor.privileged` (console actions). Checked on entry **and** each state-changing callback.
- Input is never validated by editor code beyond length/charset caps (e.g. ≤ 2000 chars per text field, no control chars); semantic validation is the parser's. All admin-provided text rendered in previews goes through Adventure `Component.text` (never MiniMessage-parsed), so it cannot forge click events.
- No input is ever executed during validate/preview.

## 7. Acceptance criteria mapping (M8a)

| Spec AC | Where satisfied |
|---|---|
| Draft editing does not mutate active configuration | §1 (detached document), prototype "draft isolation" |
| Schema linked to supported models | §3 (parsers consume specs; drift test) |
| Unsupported fields survive an edit | §2, prototype "unknown fields … survive" (7 checks) |
| Failed validation leaves saved + active unchanged | §5.4 steps 3, 6–7; prototype shows real parser rejects bad edit |

## 8. Follow-up tasks (suggested for M8a-2…)

1. Schema package + parser refactor (behaviour-neutral, M1–M7 suites must stay green) + drift test.
2. `ConfigManager.reloadWith(overrides)` dry-run API + `Feedback` mapper.
3. `ManagedFileWriter` implementing §5.4 with fault-injection tests (fail at each step, kill between 5 and 6, stale fingerprint, read-only FS).
4. `DraftSessionManager` with timeout/disconnect/replay tests (fake clock).
5. Import workflow (§5.3).

## 9. Open questions for Tech Lead review

- **Q1:** Accept managed-files-only (§5.2) for M8b CRUD, with import refusing multi-definition files (§5.3)? Alternative: allow in-place rewrite of manual files behind an explicit "I accept comment reformatting" confirm, with backup.
- **Q2:** Is `_editor.yml` naming OK, or prefer a subdirectory? (Loader lists only the directory top level, so a subdirectory would need a loader change.)
- **Q3:** Approve the behaviour-neutral parser refactor for §3 (touches `ActionParser`, `TriggerFactory`, `ConditionParser`)?
- **Q4:** Permission node names.

## 10. Implementation status (M8a-2)

The foundation classes now live in `src/main/java/com/bachcter/velocityconduit/editor/`:

| Design item | Class |
|---|---|
| Identity + permission nodes (§6) | `EditorActor`, `EditorPermission` |
| Session lifecycle, idle timeout, disconnect, one draft per admin (§1) | `DraftSessionManager`, `DraftSession` |
| Player-bound draft, revision counter, single-use/stale confirm tokens (§1) | `DraftSession` |
| Detached draft document; read/write settings match the loader | `DraftDocuments`, `DraftTarget`, `EditOp` |
| Validation through the existing parsers, whole-config context (§4) | `DraftValidator`, `EditorFeedback` |
| Safe write protocol, backup + rollback (§5.2, §5.4) | `ManagedFileWriter` |
| Privileged-action detection for the second confirm (§1) | `DraftInspector` |
| Orchestration used by M8b | `EditorService` (wired in `VelocityConduit`) |

Validation reuses the loader's own code: the command loop of `CommandsManager` was extracted into a pure
`CommandsManager.parseCommands(...)`, and `DraftValidator` calls that plus `TriggerFactory.parse(...)` over the draft
file substituted into the live source list. No second set of rules is introduced and nothing is applied.

Regression: `tools/check/M8a2Check.java` (52 checks) covers permissions, session binding/revision/replay,
timeout/disconnect, draft isolation, unknown-field survival, contextual validation (including duplicates), and the
writer's validate/backup/atomic-write/rollback/stale paths, plus an end-to-end open→validate→save. Still open from
this note: schema spec refactor (§3), `reloadWith` optimisation, and the import workflow (§5.3).
