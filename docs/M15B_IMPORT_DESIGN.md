# M15b — YAML Import: Design Note

**Status:** Design, implemented (see section 12 for what differs from this note).
**Scope:** [M15 scope](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md), workstream M15b; decisions 6 (all-or-nothing multi-file), 8 (Chat/console are file-based; browser upload is Weditor-only) and 9 (no new permission nodes).
**Builds on:** [M15a export](M15A_EXPORT_DESIGN.md), `ManagedFileWriter`, `DraftValidator`, `DraftInspector`, `DefinitionCatalog`, the `BackupService` ticket pattern ([M12](M12_BACKUP_RESTORE_SCOPE.md)), `YamlSourcePatcher`.
**Audience:** Developer, QA, Tech Lead.

Import is the highest-risk workstream of M15: it is the one place where text that did not come from this server's admin is turned into configuration. Everything below is arranged so that **nothing is written until a person has reviewed an exact plan, and a failure at any point leaves every file as it was.**

## 1. What the code does today (and why import cannot just be "a draft")

The scope sketched import as "an ordinary draft/review". Reading the code shows that does not fit, so this note refines that sentence.

| Fact | Where | Consequence for import |
|---|---|---|
| A draft is **one document for one target** (`DraftTarget`: one kind, one name, one file) and an admin has **one** draft at a time. | `DraftTarget`, `DraftSessionManager` | An import touches several files and can mix commands and triggers. |
| `DraftValidator` replaces **one** source with the draft and parses the rest as stored. | `DraftValidator.parse` | A new `validateAll` over several replaced sources is needed. |
| `ManagedFileWriter` writes **one** file per call (`save`, `createFile`), reloads after each, and has one global lock. | `ManagedFileWriter` | An all-or-nothing multi-file write needs a new batch method. |
| Restore (M12) already has the shape import needs: a preview, a **token-bound two-stage** confirmation (`REVIEW` → `CONFIRM`, 2-minute tokens, actor/stage checks), a re-check of fingerprints, validation in context, a write through the writer with a recovery backup and rollback. | `BackupService.beginRestore/advance/restore` | Import copies this protocol. |
| A direct change must not touch a file another admin holds a changed draft against. | `EditorBrowser` (hot toggle uses `findBySource(...).changed()`) | Import applies the same refusal. |
| Reserved names `velocityconduit` and `vc` are refused for command names, aliases and the invocation. | `CommandValidator.RESERVED_COMMAND_NAMES` | Reported per definition before any write. |
| Privileged actions (`console_command`, backend `player_command`) need `velocityconduit.editor.privileged` and a second confirmation. | `DraftInspector`, `EditorBrowser.needsSecondConfirmation` | Same rule, applied per imported definition. |
| Every web request body is capped at 64 KiB and read as UTF-8 text. | `WebServer.MAX_BODY_BYTES`, `readBody` | A dedicated, larger, binary-safe reader for the import route only. |
| A new editor-owned file is recorded in the provenance registry after the writer accepts it. | `DefinitionFileManager.create` → `EditorSourceRegistry.markEditor` | Same for the file an import creates. |

So import is its **own plan object** (`ImportPlan`), not a draft. It reuses the draft's pieces (the parsers through `DraftValidator`, the diff and validation presentation, the writer's backup/rollback) and gives the admin the same Review → Apply feel.

## 2. Goals and non-goals

**Goals**

1. Take YAML or an export bundle and turn it into Commands and Triggers on this server, through a visible plan the admin can change item by item.
2. Never write before an explicit, current, two-stage confirmation; never overwrite silently; never escape `commands/` and `triggers/`.
3. Apply **all or nothing**: if any file fails to write, validate or reload, every file is returned to its previous bytes.
4. Refuse hostile input (oversize, zip tricks, YAML bombs, bad encodings) with nothing written and a clear reason.
5. Make export → import a clean round trip, and re-importing something already present a no-op.

**Non-goals (v1)**

- Importing `config.yaml`, language files, `state.json`, backups (restore exists) or anything outside commands and triggers.
- Adding new definitions to an **existing** file (new definitions always go to a new file; see 3.5). Possible later.
- Rewriting references between imported definitions when one is renamed (it is reported, not changed).
- A merge of two versions of one definition. Replace is whole-definition.
- Crash-atomicity across files (section 6).
- Any outbound network access (no import from a URL).

## 3. The pipeline

Seven stages. A failure in stages 1–3 refuses the whole input; stages 4–6 describe each definition; stage 7 writes.

### 3.1 Receive

| Source | How | Limits |
|---|---|---|
| Weditor: file | A file picker (`.yml`, `.yaml`, `.zip`); the page POSTs the raw bytes | YAML 512 KiB, zip 2 MiB |
| Weditor: paste | A text box; the page POSTs the text as `application/x-yaml` | 512 KiB |
| Chat / console | `editor import <file>` reads `plugins/velocityconduit/imports/<file>` | same limits; basename `[A-Za-z0-9._-]{1,100}`, regular file, **not a symlink**, inside `imports/` |

- Web route: `POST /api/import/plan`. Same guards as every `/api/*` route (Host, session, **CSRF header** because it is a POST, same-origin) and the `edit` permission. A dedicated reader enforces the route's own byte limit while streaming, answers 413 without buffering the rest, and drains a bounded amount so the client sees the 413 (the same technique as the existing `readBody`).
- A dedicated rate limiter (10 per minute) because parsing is the expensive step.
- The importer never writes the upload anywhere. It lives in memory in the plan.

### 3.2 Unpack (pure, no I/O)

- **Text.** Decoded with a strict UTF-8 decoder (malformed or unmappable input is an error, never replacement characters). A leading BOM is removed. Any NUL or other C0 control character except tab, LF and CR refuses the input.
- **Zip.** Read with `ZipInputStream` (never `ZipFile`, never extracting to disk) under hard caps, all counted **while reading**, so a bomb is stopped before it is held in memory:
  - at most 400 entries; at most 1 MiB uncompressed per entry; at most 8 MiB uncompressed in total;
  - an entry name is accepted only as `commands/<basename>` or `triggers/<basename>` with the same basename rule as the loader (`[A-Za-z0-9_-]{1,64}\.(yml|yaml)`), or the single top-level `vc-export.yml`;
  - **a hostile name refuses the whole archive**, it is not skipped: `..`, a leading `/`, a backslash, a drive letter, a NUL, an absolute path, a name that normalises to something else, a case-insensitive duplicate, or an encrypted entry;
  - any other well-formed entry (a README, a `.txt`, another directory) is **not read** and is listed as ignored.
- **Manifest.** If `vc-export.yml` is present its `format` must be `1` (a higher number is a warning: "made by a newer version"), and each entry's SHA-256 is compared with the entry's bytes. A mismatch is a **warning** on that file ("changed since it was exported"), never a refusal: the manifest is informational and the file's own content is what is validated.

### 3.3 Parse into a detached plan

- Parse each YAML file with the same loader the editor uses (`DraftDocuments.load`). A file that does not parse is an invalid file: it is listed with the parser's message and contributes nothing.
- **Bombs and shape.** Alias/anchor expansion is bounded by the loader's limit (the SnakeYAML default of 50 aliases for collections; the importer asserts this in a test and sets it explicitly if the default ever differs). Additionally: root must be a mapping; nesting depth at most 64; at most 200 definitions in the whole import; at most 64 KiB of source per definition; **duplicate keys among a file's definitions refuse that file** (the loader would otherwise keep one silently). Custom YAML tags are not constructed.
- **Shape and kind.** A file with a top-level `commands:` or `triggers:` mapping is that kind. A root-level file has no wrapper, so the kind is decided **per definition** (a definition with `on` is a trigger; with `command` or `type` is a command). A definition that is neither, or both, is invalid ("cannot tell command from trigger"). The caller may force a kind (`kind=command|trigger`) for a whole root-level file.
- **Source text is kept.** Each definition keeps its own source slice (comments included, using the M15a extraction in the other direction), so what is written is what was reviewed.

### 3.4 Classify every definition

| Status | Meaning | Default resolution |
|---|---|---|
| `NEW` | the name is free in its kind (case-insensitive) | **import** |
| `IDENTICAL` | same name and an equal node tree as the stored definition | **skip** (a no-op, never offered as replace) |
| `CONFLICT` | same name, different content | **skip** |
| `INVALID` | the real parsers reject it in context, with the field-level diagnostics | cannot be imported |
| `RESERVED` | a reserved name, alias or invocation | cannot be imported (offer rename for a reserved *name*; the invocation must be fixed in the YAML) |
| `BADNAME` | a name the editor would refuse (length over 64, characters the loader refuses) | cannot be imported until renamed |
| `BLOCKED` | privileged content and the actor lacks `velocityconduit.editor.privileged` | cannot be imported; the rest of the plan is unaffected |

The **default for any name collision is skip**, as decided in the scope. Nothing about a conflict is ever resolved by silence.

### 3.5 Resolve (the admin's choices)

Per definition: **skip**, **import** (for `NEW`), **rename** (an editable name, pre-filled `name-2`, `name-3`… and checked live against both the catalog and the other imported names), or **replace** (for `CONFLICT`, with a bounded diff against the stored definition from `DraftDiff`).

Where things go:

- `NEW` and renamed definitions go into **one new editor-managed file per kind**: `commands/_imported-<yyyyMMdd-HHmm>.yml` and/or `triggers/_imported-<yyyyMMdd-HHmm>.yml`, wrapped (`commands:` / `triggers:`, the same shape M15a writes). A manual or default file is never appended to.
- `replace` edits **the file that currently holds that definition**. The replacement is done on the source text with a new `YamlSourcePatcher.replaceDefinition` (the mirror of `extractDefinition`): the old definition's slice is swapped for the incoming one, indented to match, and the result is verified by composing it and checking that every **other** definition in the file has an unchanged node tree and the replaced one equals the incoming tree. If that proof fails, **that replace is refused for that item** ("cannot be replaced in place; rename it or skip it"), nothing is guessed.
- References are not rewritten. If an imported definition is renamed and another imported definition's `then` / `run_trigger` still names the old name, the plan shows a warning on the referring item. (The parser's own chain warnings also appear in 3.6.)

### 3.6 Check the whole result

After every resolution change the plan is recomputed from scratch:

1. Build the proposed bytes of every file that would change: the new file(s), and each file with a replaced definition.
2. Validate **together**: a new `DraftValidator.validateAll(context, changes)` replaces all those sources at once (several of one kind and of both kinds) and parses commands and triggers exactly as a reload would. Errors block Apply. Warnings are shown, filtered the same way the editor's Review does (new warnings and ones about the touched definitions).
3. Count privileged definitions among the **accepted** items with `DraftInspector`.
4. Refuse the plan if a touched file has a **changed open draft** by any admin (`findBySource`), naming the file and telling the admin to apply or discard it first.

The review shows, per item: status, the resolution, a one-line summary, warnings, and for replacements the diff; and a total: `N new, M replaced, K skipped, P privileged, W warnings`, and the files that would be created and changed.

### 3.7 Two-stage apply

Modelled on restore (`BackupService`):

1. `review` — the plan must currently validate with no errors and have at least one accepted item. A **review token** is issued (128-bit, bound to actor, plan id, a hash of the plan's exact proposed bytes and every touched file's fingerprint, 2-minute TTL).
2. `confirm` — the review token is spent and a **confirm token** is issued; the second stage is the one that writes. For Weditor this is the **Apply** button after the review screen; in chat it is `[Apply]` / `editor import confirm <token>`.
3. On the confirm token the service re-checks, in this order: the actor and the token/stage/TTL; the actor still has `edit` (and `privileged` when any accepted item is privileged); every touched file's fingerprint equals the plan's (a **new** file's path is still absent); no changed open draft touches them; the plan's bytes still hash to the reviewed hash. Any mismatch → refuse with "the files changed since you reviewed this; review it again" and **nothing written**.
4. It then calls `ManagedFileWriter.applyBatch` (3.8). The token is spent whether or not the write succeeds; a failure needs a fresh review.

**Privileged plans are not applied from the browser.** If any accepted item is privileged, Weditor's Apply mints a one-time code and shows it, exactly as the draft Apply does today; the admin runs `/velocityconduit weditor import <code> confirm` in the console or in chat. The console/chat actor must hold the privileged permission.

### 3.8 The writer: `ManagedFileWriter.applyBatch`

A new method on the existing writer, under the **same lock** (a concurrent editor save or restore is refused, as today):

```
applyBatch(List<Change> changes, BatchValidator validator) -> BatchOutcome
Change = { path, newBytes, expectedFingerprint (null = must not exist) }
```

1. Lock; for each change check the fingerprint (or absence).
2. Validate the whole result once (`validator` runs `validateAll` on the exact bytes). Errors → nothing written.
3. Back up every **existing** file (the writer's normal `.editor-backups/` snapshot), remembering each name.
4. Write every file with the writer's atomic write (created files via a create-new write, existing files replaced).
5. Reload **once**.
6. If any write throws, the reload throws, or the reload reports the configuration was not applied: restore **every** touched file (replace existing ones from their snapshots, delete created ones) and reload again; report the original failure.
7. On success return the backup names (one per replaced file) and the created paths; the caller then records provenance for created files (`markEditor`), and a failure to record it is a warning, as `DefinitionFileManager.create` does today.

The seam used by tests to force write failures (`FileWrite`) already exists and is reused to test steps 4 and 6.

## 4. Interfaces

### 4.1 Core

- `editor/ImportArchive` — stage 3.2, pure: bytes in, a list of named texts plus ignored names and warnings out, or a refusal.
- `editor/ImportService` — stages 3.3–3.7: plan creation, resolution, review/confirm tokens, apply. Holds **one pending plan per actor** in memory (replaced by a new upload, dropped on cancel, on expiry (15 minutes idle), on apply, and when the web listener stops), keyed by an unguessable id.
- `YamlSourcePatcher.replaceDefinition`, `DraftValidator.validateAll`, `ManagedFileWriter.applyBatch` — the three small extensions above.

Result records carry a `Text` for every message, as the rest of the editor does, so Weditor and Chat render them in the reader's language.

### 4.2 Weditor (HTTP)

| Method | Route | Purpose |
|---|---|---|
| POST | `/api/import/plan?name=&kind=` | raw body; creates the plan and returns it |
| GET | `/api/import/plan` | the actor's current plan (a reload of the page can show it again) |
| POST | `/api/import/resolve` | `{planId, items:[{id, action, name}]}` → the recomputed plan |
| GET | `/api/import/diff?item=` | a bounded diff for one replacement |
| POST | `/api/import/review` | `{planId}` → review token |
| POST | `/api/import/apply` | `{planId, token}` → confirm token, then (non-privileged) the write; `{planId, token, confirmed:true}` on the second stage |
| POST | `/api/import/apply-code` | privileged plans: mint the one-time code for the console |
| POST | `/api/import/cancel` | drop the plan |

UI: **Import** in the Explorer header beside Export. A dialog with a file picker and a paste box, then the plan: a table (status badge, name, resolution select, rename field, diff expander), a summary line, the warnings, and **Review** → **Apply**. The page keeps nothing but the plan id; the plan is on the server, so a reload shows it again (and the M15c recovery path is not involved).

### 4.3 Chat and console

```
editor import <file>                       read imports/<file> and show the plan
editor import resolve <n> skip|import|replace|rename <name>
editor import review
editor import confirm <token>
editor import cancel
editor import show [n]                     the plan, or one item with its diff
```

- Items are numbered **from 1** (new screens in M14 count from 1 for players; the import commands use 1 everywhere so the console and chat agree).
- Players get buttons for Skip / Import / Replace and a prompt button for Rename (the click fills the chat box, as `[Rename]` does today); the console prints the equivalent commands.
- Tab completion offers files in `imports/`.
- Requires `velocityconduit.editor.edit`; the console has it.

## 5. Permissions

No new nodes (decision 9). Importing needs `velocityconduit.editor.edit`. An item with a privileged action needs `velocityconduit.editor.privileged`; without it the item is `BLOCKED` and the rest of the plan can still be applied. Every callback re-checks permission and ownership; a token is never authority on its own.

## 6. Safety and failure model

| Situation | Result |
|---|---|
| Oversize input, a hostile zip name, a bomb, bad encoding, a control character | Whole input refused, nothing stored, nothing written |
| A file or a definition that does not parse | Listed as invalid; the rest of the plan stands |
| A file changed on disk, or a draft opened on it, between review and apply | Refused at apply, nothing written, review again |
| Validation fails on the combined result | Apply is disabled (and refused again at the writer) |
| A write fails part-way | Every touched file is restored from its snapshot (created ones deleted), the configuration is reloaded again, the failure is reported |
| The reload rejects the result | Same rollback |
| The proxy crashes **between** two file writes | Not atomic. The snapshots in `.editor-backups/` and the created file are what remain; the Backup browser can restore a replaced file. This limit is stated in the user documentation. |
| An expired token, another admin's token, a replayed token | Refused; a spent token never works twice |
| Another save or restore in progress | Refused (the writer's lock) |

Resource limits (all constants, all tested): 512 KiB / 2 MiB input, 400 zip entries, 1 MiB per entry, 8 MiB total, 200 definitions, 64 KiB per definition, depth 64, 10 plan requests per minute, 15 minutes plan idle, 2 minutes per token.

## 7. Round trip with export

- A bundle from M15a imported into a clean server: every definition is `NEW`, goes into a new `_imported-…` file, and after apply the loaded definitions equal the exported ones.
- The same bundle imported on the server it came from: every definition is `IDENTICAL` and the plan has nothing to apply.
- A definition export (wrapped, with its header comment) is a valid single-file import.

## 8. Files (best estimate)

| File | Change |
|---|---|
| `editor/ImportArchive.java`, `editor/ImportService.java` | new |
| `editor/YamlSourcePatcher.java` | `replaceDefinition`, duplicate-key detection |
| `editor/DraftValidator.java` | `validateAll` |
| `editor/ManagedFileWriter.java` | `applyBatch` and its records |
| `editor/EditorBrowser.java` | `imports()` accessor |
| `web/WebServer.java` | routes, limited raw reader, limiter, apply code |
| `web/WebCommand.java` | `weditor import <code> confirm` |
| `commands/EditorCommand.java` | `import` subtree |
| `resources/web/app.js`, `style.css`, `mock-server.js` | Import dialog and mock routes |
| `resources/lang/en.yml`, `vi.yml` | text |
| `docs/wiki/en|vi`, parity matrix, changelog, milestones | documentation |
| `tools/check/M15bCheck.java` (+ runners) | new check, registered in **both** runners |

## 9. Test plan

**`M15bCheck` (pure logic, loopback HTTP, command)**

- *Archive (hostile).* Zip-slip names (`../x`, `a/../../x`, `/etc/x`, `C:\x`, `a\b`, NUL), case-insensitive duplicates, an encrypted entry, too many entries, an entry over 1 MiB, a total over 8 MiB, a compression bomb (a long run of zeros) stopped before it is held in memory, a README and a stray directory ignored, a manifest with a wrong checksum (warning), a higher `format` (warning), a missing manifest (fine).
- *Text.* Invalid UTF-8, a BOM, NUL and control characters, CRLF, a very long line, empty input.
- *YAML.* An alias bomb, deeply nested input (depth over 64), duplicate keys, custom tags, a non-mapping root, binary garbage, 201 definitions, an oversize definition.
- *Classify.* NEW / IDENTICAL / CONFLICT / INVALID / RESERVED / BADNAME / BLOCKED each reachable; kind detection for root-level files including the ambiguous case; case-insensitive name matching; rename collision with the catalog and with another imported name.
- *Plan.* Defaults (skip on conflict); resolutions recompute validation and the file list; replace-in-place keeps every other definition's tree and comments; a replace that cannot be proved is refused for that item; a renamed reference warning; a privileged item blocked without the permission and allowed with it.
- *Apply.* Two stages with the right tokens; stale, foreign-actor, replayed, expired and wrong-stage tokens refused; a touched file changed on disk, a new file path created meanwhile, and an open changed draft each refuse at apply with nothing written; a privileged plan cannot be applied from the web route and needs the console code; the plan's bytes are what was reviewed (tamper check).
- *Writer batch.* Success writes every file and one reload; a forced write failure on the 2nd of 3 files restores the 1st (bytes equal) and deletes created files; a reload that rejects restores everything; a reload that throws restores everything; the lock refuses a concurrent save; backups exist for replaced files only; provenance is recorded for created files.
- *Round trip.* Export (M15a) → import into a clean data directory equals the original definitions; export → import on the same directory is all `IDENTICAL`.
- *HTTP.* 401/403, CSRF required on every POST, per-route size limit with a 413 that the client can read, rate limit, one plan per actor, a plan not visible to another actor, nothing written by `plan`/`resolve`/`review`.
- *Command.* Every subcommand for a player and for the console, 1-based numbering, buttons vs plain text, tab completion from `imports/`, traversal and symlink refusal, a file over the limit.
- *Read-only before confirm.* A tree hash of `commands/` and `triggers/` is identical after upload, resolve and review.

**Browser (mock server).** Pick and paste, per-item resolution, rename collision message, diff expander, Review → Apply, a privileged plan that shows the console code, a refusal shown in the dialog, axe, keyboard-only use, both themes.

**Real proxy (reported separately).** Import a bundle exported from another server; a replacement; a privileged plan confirmed from the console; deliberately break the new file to see the rollback.

## 10. Decisions made in this note

1. Import is its own plan object with a draft-like Review → Apply, not a draft (section 1). This refines the scope sentence that said "an ordinary draft".
2. Every import is two-stage; privileged plans are confirmed only from the console or chat.
3. New definitions go to one new `_imported-…` file per kind; replace edits in place or is refused for that item.
4. A hostile zip is refused as a whole; harmless extras are ignored and listed.
5. The manifest is informational: a checksum mismatch is a warning.
6. Root-level files get their kind per definition, with a caller override.
7. Items are numbered from 1 in Chat and the console.
8. Not atomic against a crash between file writes; stated openly.

## 11. Open points to verify during implementation

- The loader's real alias limit and its behaviour on duplicate keys (the importer must not rely on either; the check above proves them).
- Whether `BoostedYAML` preserves everything `extractDefinition`/`replaceDefinition` rely on for flow-style and block-scalar definitions in files written by hand (the M15a check covers extraction; replacement needs its own cases).
- How a file with **only comments** loads (it failed in an M15a fixture); the importer must report such a file as empty, not crash.
- Whether the plan should survive a plugin reload (proposed: no, plans are memory-only and a reload that changes any touched file already invalidates them).

## 12. Implementation notes

Implemented as designed in `ImportArchive`, `ImportService`, `ManagedFileWriter.applyBatch`, `DraftValidator.validateAll`, `YamlSourcePatcher.replaceDefinition`, the `/api/import/*` routes, `weditor import <code> confirm`, the `editor import` subtree and the Weditor Import dialog. `M15bCheck` covers hostile archives, YAML shapes, the patcher, plan statuses, apply (new, replace, privileged), tokens, stale files, open drafts, the writer batch with rollback, the HTTP routes and the commands.

Differences and choices worth knowing:

- Plans are memory-only per actor and idle out after 15 minutes. They are **not** cleared when the web listener stops (only pending console codes are); a plan is protected at apply time by its fingerprints and hash, so a stale one is refused.
- The Weditor import limiter allows 10 plan/apply requests per minute per client address.
- Verified with automated checks only: Java checks, jsdom and Chromium against the mock server. No acceptance against a running proxy with a real browser has been done.
