# M10c — Block Editor and Shared-Core Writes

**Status:** Implemented. Edits change a detached draft only; no route writes a file or reloads configuration.
**Design:** [`docs/M10A_DESIGN.md`](M10A_DESIGN.md) (D2 source allow-list) and [`docs/M10_WEB_EDITOR_SCOPE.md`](M10_WEB_EDITOR_SCOPE.md) §5.3, §6, §8.
**Reuses:** `DraftSession`/`EditOp`, `ActionLists`, `ActionSchema`, `EditorBrowser`, `EditorService`, and `EditorPermission`. Web is a thin adapter over the same core operations chat and console use.

## 1. What M10c adds

- A shared **write-target policy** (`TargetPolicy`) that classifies every loaded source and decides what may be written.
- **Built-in default files become writable** (`commands/default.yaml`, `triggers/default.yaml`) from web, chat and console
  through the same core operations. Hand-authored files stay read-only (copy-to-edit only).
- The **action block editor**: add, copy, remove, reorder and edit action blocks in a detached draft, preserving every
  field the editor does not understand.
- Web draft-mutation routes that edit only the draft and return the refreshed draft, validation and action blocks.
- The dependency-free frontend grows a schema-driven block editor for a sequence command's actions.

## 2. Shared write-target policy (M10a D2)

`com.bachcter.velocityconduit.editor.TargetPolicy` is the single authority. It classifies a source file name as the loader
reports it, never a client-supplied path:

| Class     | Identified by                                              | Read | Write |
|-----------|-----------------------------------------------------------|------|-------|
| `managed` | file name starts with `_` (`commands/_editor.yml`)         | yes  | yes   |
| `default` | the shipped `commands/default.yaml` / `triggers/default.yaml` | yes | **yes (M10c)** |
| `manual`  | any other `commands/*.yml` / `triggers/*.yml`              | yes  | no — copy-to-edit |

`DefinitionEntry.origin()` and the web `origin` label now delegate to this policy, and `EditorBrowser` gates every write
(`requireWritable`, the draft-reuse check, `editorWritable`) on it. The resolved, allow-listed path is always taken from
the catalog entry, so a browser cannot name a file. A write to `manual` is refused with the existing
"copy it into an editor file" message.

## 3. Block operations (detached draft)

Each mutation produces one `EditOp` that replaces the whole action list, so the session's op log and revision stay
meaningful. `ActionLists` implements the pure logic and `EditorBrowser` exposes it:

- `addAction(type, fields)` — append a block; only a valid type/field set is accepted.
- `duplicateAction(index)` — copy a block and insert it directly after the original, carrying every field.
- `deleteAction(index)` — remove a block.
- `moveAction(index, delta)` — reorder a block by one position.
- `editAction(index, type, fields)` — replace a block's fields, keeping any it does not manage.

Unknown fields inside a block (`x-note`, …) are preserved by every operation and surfaced by the block view, so an edit
never silently drops data.

## 4. Web API (M10c subset of M10A design §6)

All routes require a session and re-check permissions; state-changing requests require the same-origin check and CSRF
header. No route writes a file — that is M10d's apply path.

| Method | Route                              | Purpose |
|--------|------------------------------------|---------|
| GET    | `/api/commands/{name}/actions`     | action blocks + valid types + per-type field schema |
| POST   | `/api/commands/{name}/actions`     | `{op: "add"\|"copy"\|"remove"\|"move"\|"edit", index?, delta?, type?, fields?}` |
| POST   | `/api/commands/{name}/form`        | `{type, fields}` whole command form |
| POST   | `/api/commands/{name}/field`       | `{field, value}` or `{field, clear: true}` |

Each mutation returns `{draft, validation, actions}`. The detail route renders a definition's action list from the open
draft when one exists, falling back to the live configuration otherwise.

## 5. Frontend

A sequence command on an editable source renders a block editor instead of the read-only timeline: per-block
`↑`/`↓`/`Copy`/`Edit`/`Remove` controls and an add/edit form whose inputs are generated from the shared `ActionSchema`
(so the browser cannot offer a field the parser would reject). Every mutation re-renders from the server's response, so
the view cannot drift from the draft. Vanilla JS/CSS, no build step, no CDN.

**M10 fix B** extends the browser to the rest of the M10 goal:

- **Trigger Actions.** A trigger on an editable source renders the same block editor. Its action vocabulary comes from
  the shared `ActionSchema` scope for that trigger (a player trigger offers `run_trigger`/`title`, a proxy-wide trigger
  only `broadcast`/`console_command`), decided from the trigger's `on`/`scope` through `TriggerSchema`.
- **Command form/field editing.** A non-sequence command renders the guided `CommandForm` (type choices plus the fields
  valid for the current type). Changing the type posts the whole form to `/form`; committing one field posts to
  `/field`. Both re-render from the server's response, so a field edit is visible before it is applied.
- **Raw vs rendered preview.** Each preview card is labelled `raw` (the exact configured text, always shown) or
  `rendered`, an approximate, display-only rendering of the supported MiniMessage basic tags and legacy `&`/`§` codes.
  The renderer is presentation only and never runs an action; input it does not understand is left as plain text.

## 6. Tests

`tools/check/M10cCheck.java` — **73 checks, 0 failed**, covering:

- the source-class and writability matrix (managed/default/manual, null);
- a built-in default command being written (add action, disable) with the draft resolving to `commands/default.yaml`;
- a hand-authored command being refused;
- block add/copy/remove/reorder/edit with correct ordering;
- unknown-field preservation across copy/edit/move, and the view reporting the kept field;
- the web action-list view (types, schema, foreign fields, `origin: default`, `canEditHere`);
- web block mutations editing only the draft (the on-disk default file is byte-identical afterwards);
- trigger action blocks (M10 fix B): the trigger action-list route, a player-vs-proxy action vocabulary, a web add, a
  command sequence refusing the trigger-only `run_trigger`, and the trigger file staying byte-identical;
- command form/field editing (M10 fix B): a non-sequence detail carrying the form, a whole-form `/form` edit, a single
  `/field` edit, a field not valid for the type refused, and the command file staying byte-identical;
- refusals: manual target, missing CSRF, revoked session, browse-only session, unknown op.

Run the whole suite with `bash tools/check/run.sh` (JDK 21 + Maven). The final line must be `ALL CHECKS PASSED`.
Unit/loopback checks do not claim real-proxy or real-browser security; M10e performs that validation.

## 7. Out of scope for M10c (owned by later slices)

- **M10d:** semantic diff navigation, the one-time apply code, and the safe write/backup/reload/rollback path
  (`EditorService.save`). M10c produces the draft those steps apply.
- **M10e:** hardening and real-proxy/real-browser validation.
- A full trigger **field/condition editor** in the web UI is still out of scope: M10 fix B wires trigger **action blocks**
  and the non-sequence **command form**, matching the M10 goal of editing commands and triggers. Trigger events, scope,
  conditions, chains, and handlers remain edited through the chat/console `TriggerEditor`; the shared target policy
  already applies to trigger default sources.
