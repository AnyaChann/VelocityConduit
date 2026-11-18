# M12 — Backup Browser and Safe Restore: Scope

**Status:** Implementation complete at code level for beta.5 (M12a–M12d integrated on one revision); **QA in progress**. The last recorded full regression pass is on pre-follow-up revision `75f34fc`. A later QA review fixed a case where a foreign admin could consume another admin’s pending Weditor restore code and added a regression in `M12cCheck`. The same follow-up narrowed HTML Boolean attribute handling in the shared web DOM helper and added explicit ARIA true/false runtime assertions. The full suite and updated runtime harness must be rerun on the current branch head. The post-write reload-rollback path has targeted live-proxy evidence in [`docs/M12D_HARDENING.md`](M12D_HARDENING.md), but final live byte-equality/recovery-backup/replay assertions and broader real-browser/proxy acceptance remain outstanding. See the [milestone tracker](development/MILESTONES.md) for current status.
**Milestone:** M12, following the M10 Visual Configuration Studio and M11 validation work.
**Audience:** Tech Lead, Developer, QA, and project owner.
**Primary outcome:** Let an authorized administrator browse retained YAML backups, inspect a selected snapshot, and restore it through the same validated, rollback-safe configuration path from either the in-game Chat editor or Weditor.

## 1. Problem and Current Baseline

The editor already creates per-file snapshots in a `.editor-backups/` directory beside each target YAML file. Backup names contain the original filename and a timestamp, for example:

```text
commands/.editor-backups/example.yaml.20261026T221530123.bak
```

The shared `ManagedFileWriter` creates these snapshots before a file is replaced, renamed, or deleted. A failed write or rejected reload can use the snapshot to roll back automatically. Retention is configured by `editor.backups.max-per-file` (default `20`, allowed range `1`–`100`) and applies independently to each target file. An administrator can explicitly protect an important snapshot; protected snapshots are excluded from automatic pruning until protection is removed.

What is missing is an operator-friendly way to discover a retained snapshot and restore it. Today, an administrator who wants to recover an earlier version must locate the backup on disk, copy it over the target manually, and reload/recover the configuration themselves. That bypasses the editor's guided workflow and makes it easy to restore the wrong file or miss a validation/reload failure.

M12 should add a backup browser and restore workflow, not replace the existing backup or rollback mechanism.

## 2. Goals

- List backups discoverable under the allowed `commands/.editor-backups/` and `triggers/.editor-backups/` directories.
- Group snapshots by their original YAML target and show enough metadata to choose the intended version: target filename, snapshot timestamp, size, and whether the original target currently exists.
- Let an administrator inspect a selected snapshot before restoring it, including a bounded text diff against the current target when one exists.
- Restore the selected snapshot to its original YAML target through the existing validator, safe writer, and configuration reload path.
- If the original target was deleted, allow a restore to recreate that same target only when its path and filename pass the normal allow-list and the complete resulting configuration validates.
- Create a safety backup of the current target before replacing it. If validation, writing, or reload fails, preserve the pre-restore state and report the failure clearly.
- Expose the same backup inventory, selection model, safety rules, and restore semantics in Chat and Weditor.
- Preserve exact snapshot bytes, including comments, ordering, formatting, and fields the current editor does not understand.
- Preserve the configured retention limit for automatic snapshots while allowing explicitly protected snapshots to survive pruning.

## 3. Operator Experience

### 3.1 Chat editor

Add a **Backups** entry to the existing `/velocityconduit editor` workflow.

The chat experience should let an administrator:

1. Choose **Commands** or **Triggers**.
2. Browse a paginated list grouped by YAML source file.
3. Select a file and view its retained backups, newest first.
4. Select a snapshot to review its target, timestamp, size, current-target status, and preview/diff.
5. Choose **Restore**, review the destructive-operation summary, then explicitly confirm or cancel.
6. See the result: restored successfully, refused by validation/reload, stale selection, permission denied, or another actionable failure. Include the target path and the safety backup created from the pre-restore state when applicable.

Long backup histories must be paginated. The in-game UI should use the editor's established clickable controls and operation-token pattern; a button click is an interaction, not authorization by itself.

Provide equivalent command syntax for console operators, which cannot activate Adventure click events. Use opaque server-issued backup identifiers rather than asking the user to type filesystem paths or raw backup filenames.

### 3.2 Weditor

Provide both a contextual and a discoverable entry point:

- A **View backups** action on a YAML file in the Explorer.
- A **Backups / Recovery** entry in the editor's navigation or existing safety/recovery area for browsing all allowed backup groups.

Use a file-oriented browser rather than a global Graph/timeline view. The file list groups saved versions by YAML source; select a file and then a snapshot to see its target, timestamp, size, retention/protection status, current-target status, and diff. Keep the preview readable for long files; cap the initial diff and let the operator expand or scroll rather than rendering an unbounded page. An explicit **Keep this version** action protects an important snapshot from automatic cleanup; protected snapshots must be unprotected before manual deletion.

Do not restore merely because a row is selected. The operator must deliberately start Restore, review the target and snapshot again, and complete the confirmation step. After a successful restore, refresh the file tree and definition browser from the authoritative server response.

### 3.3 Shared behavior

Chat and Weditor must call the same backend backup service and the same restore implementation. Do not create a web-only restore path or a second validator. The UI may differ, but the same snapshot must resolve to the same target and produce the same safety outcome from either frontend.

## 4. Safe Restore Protocol

Restore is a whole-file configuration change and must be treated as destructive.

1. **Discover safely.** Enumerate only regular backup files immediately inside the expected backup directories for `commands/` and `triggers/`. Recognize only the existing generated filename pattern and supported YAML target extensions. Ignore malformed entries and reject symbolic links or paths that resolve outside the allowed data directories.
2. **Resolve on the server.** The client submits an opaque backup ID, never an absolute path, parent-relative path, or arbitrary target filename. The server resolves the ID to a validated backup record and its original target.
3. **Recheck on confirmation.** Re-read the selected snapshot and its fingerprint/hash, verify it still exists and is unchanged, and re-check permission, the target path, and the current target fingerprint. If the target or snapshot changed after preview, refuse the stale operation and ask the administrator to refresh/review it.
4. **Preview before replacement.** Show the target file and snapshot timestamp. If a current target exists, show a bounded diff from the current bytes to the selected snapshot. If the target is missing, state explicitly that restore will recreate it.
5. **Require explicit confirmation.** The final confirmation is bound to the actor/session, selected backup ID, target, snapshot fingerprint, and operation stage. It must expire, be single-use, and be invalidated when the actor/session or selection changes. For Weditor, reuse the existing one-time console/chat confirmation mechanism; never trust a browser-supplied `confirmed` flag. Chat confirmations must still re-check permission and token ownership.
6. **Validate the exact bytes.** Use the real parser/validator on the selected snapshot in the context of the full current configuration before writing. Refuse invalid YAML, duplicate definitions, invalid cross-file references, or any configuration the authoritative loader rejects. There is no force-restore bypass in M12.
7. **Create a recovery point.** If the target currently exists, save its exact current bytes as a new backup before writing the selected snapshot. The selected historical snapshot must not be accidentally pruned while it is being restored.
8. **Write and reload through the shared path.** Use the shared safe writer/atomic-write conventions and the normal configuration reload. Do not edit active in-memory configuration directly from the UI.
9. **Roll back on failure.** If writing or reload fails, restore the pre-restore target bytes (or remove a newly recreated target), reload the previous state, retain the selected historical backup where possible, and show a clear failure result. The last-known-good active configuration must remain authoritative.
10. **Report completion.** Report the restored target, selected backup timestamp, and the newly created pre-restore recovery backup where applicable. Refresh file/definition listings only after the authoritative operation result is known.

Because restoring a YAML file can reintroduce privileged console/backend actions, Weditor restore must use the separate console/chat confirmation gate even if an ordinary edit to that same file could otherwise be applied directly. Chat must use an equally explicit, token-bound confirmation flow.

## 5. Path, Ownership, and Compatibility Rules

- M12 operates only on YAML definition sources directly under the plugin's allowed `commands/` and `triggers/` directories. It does not restore `config.yaml`, `.internal/`, `state.json`, editor manifests, arbitrary server files, or a whole data-directory snapshot.
- A backup maps to the original filename recorded by the generated backup-name pattern and the known containing directory. The client cannot choose a different destination.
- A deleted source can be recreated at its original name only after normal filename checks, duplicate-name checks, whole-config validation, and the regular reload acceptance path pass.
- When a source is renamed, migrate its retained backup filenames to the new basename so File history stays with the same YAML source. Move protection markers with their snapshots, preserve existing destination history without overwriting a snapshot, and report a warning if history migration cannot finish. Deleting a source leaves snapshots available to recreate that source at the recorded filename.
- Do not infer editor ownership from a filename prefix. Existing managed-source provenance, manual-file rules, default-source confirmation policy, and unknown-field preservation continue to apply.
- Backups are exact file snapshots, not independent full-configuration snapshots. One restore operation changes one YAML file only.
- Retention remains per unprotected target history and is governed by `editor.backups.max-per-file`. Protected snapshots do not count as candidates for automatic pruning, so the retained count can exceed the configured limit when necessary. Unprotected snapshots may still be pruned.
- If a snapshot cannot be identified unambiguously, has an invalid name, is not a regular file, is unreadable, or does not map to an allowed target, hide it from normal restore choices or mark it unavailable; never guess a destination.

## 6. Architecture and Implementation Shape

The Tech Lead should inspect the current `ManagedFileWriter`, `EditorService`, `DefinitionFileManager`, `EditorCommand`, and `WebServer` implementations before choosing concrete interfaces.

Suggested decomposition:

- **M12a — Shared backup inventory and restore service:** server-side records/opaque IDs, strict path resolution, safe listing, bounded metadata/diff preview, snapshot fingerprinting, and restore through shared validation/write/reload logic.
- **M12b — Chat backup browser:** paginated browsing, inspect, token-bound confirmation/cancel, console-compatible syntax, permissions, and actionable results.
- **M12c — Weditor backup browser:** Explorer/contextual entry point, global recovery view, preview/diff, explicit confirmation handoff, and state refresh after success/failure.
- **M12d — Hardening and verification:** retention/pruning interactions, deleted and renamed sources, concurrency/stale state, error paths, compatibility tests, docs, and real-proxy/browser checks.

These are planning slices, not a mandate for specific class names. Keep the backend service independently testable and avoid moving filesystem policy into front-end code.

## 7. Non-Goals

Unless explicitly approved as separate scope, M12 does not include:

- Full proxy-data backups or restore of `config.yaml`, player state, plugin internals, or unrelated files.
- Bundled archives, scheduled backups, external storage providers, or cloud syncing.
- Editing backup contents in place.
- Arbitrary restore destinations, path traversal, or an unrestricted file browser.
- A force option that bypasses parser validation, reload checks, or rollback protections.
- Changing the backup naming scheme, global retention policy, or automatic-save rollback behavior as unrelated cleanup.
- Replacing the existing writer/reloader architecture or creating a separate web persistence path.

## 8. Acceptance Criteria

M12 is complete only when the applicable criteria below are demonstrated by automated tests and UI verification:

- An authorized administrator can list and paginate backups for both Commands and Triggers from Chat and Weditor.
- Each entry is accurately tied to its original target and timestamp; malformed files, unexpected extensions, symlinks, and out-of-root paths cannot be selected for restore.
- The operator can inspect a selected snapshot and distinguish an overwrite from recreating a deleted source.
- Selecting a backup alone never mutates disk or active configuration.
- Restore requires explicit confirmation, and stale, expired, replayed, cross-user, or wrong-stage tokens are refused.
- Client-supplied paths and backup identifiers cannot escape the allowed directories or change the resolved target.
- A valid snapshot is restored byte-for-byte through shared validation and reload code.
- A target that no longer exists can be recreated only when filename, duplicate-definition, full validation, and reload checks pass.
- An invalid snapshot or rejected reload leaves the pre-restore file and active configuration unchanged, with an actionable error shown to the operator.
- A successful restore first preserves the pre-restore contents as a recovery backup, and the selected snapshot is not unexpectedly removed by retention during the operation.
- Editing the target or replacing the selected snapshot after preview causes the restore to fail stale rather than overwrite concurrent changes.
- Manual files, editor-managed files, built-in defaults, rename/delete leftovers, unknown YAML fields, and long filenames are covered by relevant tests.
- Both frontends call the shared implementation and enforce the same path, permission, validation, confirmation, and rollback rules.
- Tests cover empty history, many backups and pagination, retention limits (including `max-per-file: 1`), explicitly protected snapshots, rename-history continuity, unreadable/corrupt snapshots, simultaneous restore attempts, write exceptions, reload rejection, and recovery after failure.
- The full regression script and focused M12 checks are run on the exact integration revision; browser and real-proxy results are reported separately and honestly.

## 9. Prioritization Notes

Start with the shared inventory/restore service and its safety tests before adding either UI. The most important edge case is restoring an old snapshot when the current file has changed or been deleted: the implementation must preserve the current state, validate the selected bytes against the complete present configuration, and roll back cleanly if reload is rejected.

Prefer a small end-to-end slice first (list one target's backups → preview → confirm restore → verify rollback on forced reload failure), then expand to pagination, deleted-file recovery, and parity across Chat and Weditor.


## 10. Current QA Status

Implementation is integrated; M12 is not being tracked as an implementation task anymore. QA remains open. The integrated revision's `M12aCheck`, `M12bCheck`, `M12cCheck`, `M12dCheck`, and full regression script pass according to the current verification record. The specific post-write rollback scenario was also reached on a live Velocity proxy and is documented in [M12d Hardening and Verification](M12D_HARDENING.md). Do not treat those results as completion of the entire QA pass: broader real-browser and real-proxy acceptance testing still needs to be completed and recorded.
