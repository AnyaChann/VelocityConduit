# M15 — Quality of Life: YAML Import/Export, Weditor State Recovery and Connection: Scope

**Status:** Scope agreed. Everything in this scope is implemented at code level: M15a, M15b, M15c (items 1–7, with item 5 as an opt-in journal), M15d (items 1–7, with item 6 as an opt-in short code) and M15e. Decisions 3 and 7 (which kept the journal and the short code out) were reversed by the owner on request; the design notes [M15C_DRAFT_JOURNAL_DESIGN.md](M15C_DRAFT_JOURNAL_DESIGN.md) and [M15D_SHORT_CODE_DESIGN.md](M15D_SHORT_CODE_DESIGN.md) hold the security reasoning. Nothing has been verified on a real proxy or in a real browser: see [M15_ACCEPTANCE.md](M15_ACCEPTANCE.md). The nine open questions were settled on 2026-11-08 by adopting the recommendations (section 9). Each sub-milestone still needs a short design note before implementation.
**Milestone:** M15, following M13/M13F/M14.
**Audience:** Project owner, Tech Lead, Developer, QA.
**Primary outcome:** Make everyday work in Weditor safer and less repetitive: move definitions between servers as YAML, never lose work to a refresh or an expired session, and get connected (and reconnected) without guessing.

This is a Quality of Life milestone in the sense of [M9](M9_QUALITY_OF_LIFE_SCOPE.md): a small set of bounded, independently reviewable improvements chosen from observed friction, not one large subsystem. Unselected ideas stay in the backlog (section 8). Delivery order is fixed in section 9, decision 1.

## 1. Why — findings from the current code

Everything below was read from the current `main` (1.2.0-beta.6), not assumed.

### 1.1 Import/export

- There is **no export and no import**. The only YAML-adjacent features in Weditor are copy-to-clipboard of a text snippet and the "YAML file name" dialog that creates an empty `commands: {}` / `triggers: {}` file (`DefinitionFileManager.create`).
- Moving a command or trigger to another server, sharing one with someone, or keeping a copy outside `.editor-backups/` means opening the data directory by hand.
- The building blocks already exist and should be reused: `DefinitionFileManager` (allow-listed `commands/` and `triggers/`, basename-only `[A-Za-z0-9_-]{1,64}.(yml|yaml)`), `ManagedFileWriter` (backup, atomic write, reload, rollback), `EditorSourceRegistry` (provenance), `DraftDiff`, `FlowMap` (chain links), `BackupService` (opaque ids, 1 MiB snapshot cap as precedent) and the `PRIVILEGED` permission with its second confirmation.
- The HTTP layer caps every request body at 64 KiB (`WebServer.MAX_BODY_BYTES`), which is too small for an import.

### 1.2 Losing work on refresh

M10 already persists **navigation** across a reload (`velocityconduit:m10-workspace:v1` in `sessionStorage`, plus `#vc-workspace=` in the URL): kind, search query, selected definition, Help/Wiki page, Review, Configs, Backups route, list and page scroll. It deliberately never stores credentials or draft content in the browser.

What a refresh still loses:

| Lost on refresh | Why |
|---|---|
| Text typed in a field but not yet saved to the draft | Only kept across *re-renders* (`data-unsaved-input`); a reload triggers a `beforeunload` warning at best |
| Edits in the Configs tab | Held client-side until Review |
| Which action is being edited, the active trigger action list, which blocks are expanded, which Explorer files are collapsed | Not part of the saved route |
| The condition-test player (Weditor has no dry-run screen; Review scroll is already in the saved page scroll) | Not part of the saved route |
| The draft itself, after 10 idle minutes, a player disconnect or a proxy restart (a listener stop does **not** discard it) | `DraftSessionManager` is memory-only and drops expired/disconnected drafts by design (M8a); the proxy-restart case is covered by the optional journal ([M15C_DRAFT_JOURNAL_DESIGN.md](M15C_DRAFT_JOURNAL_DESIGN.md)) |

The draft is keyed to the actor's UUID, **not** to the browser session. So re-pairing the same admin after a session expiry gets the draft back if it is still within its idle window. Nothing in the UI says so.

### 1.3 Connecting

- The pairing link is single-use, valid 5 minutes, carried in `#pair=<43-char token>`. Reopening it, or opening it on another device, fails with a generic "invalid link".
- The session lasts 10 minutes **idle** (renewed to an 8-hour cap). The heartbeat only pings within 60 s of real input and stops while the tab is hidden, so reading a long Wiki page or switching to the game for ten minutes signs the admin out. The listener separately auto-stops after 15 idle minutes.
- On a 401 the gate says the session expired. It does not give the command to run, cannot accept a new link, and the admin must close the tab or paste the new link into the address bar.
- Start failures print one generic message (`chat.web.startFailed`); an address-in-use, a bad bind and a refused remote bind look the same to the admin.
- `weditor status` prints raw settings. A LAN setup depends on four interacting settings (`bind`, `public-base-url` over HTTPS, `allow-lan-http`, `trusted-proxies`) and the only feedback for a wrong combination is a browser error ("unexpected Host header").
- For players the printed link is clickable, but there is no "copy" control, and a console user must select it by hand.

## 2. Goals

- An admin can **export** one definition, one YAML file or everything, and **import** it elsewhere, through the same draft → review → apply safety path as any other edit.
- An import can never write a file directly, never escape the managed directories, never silently overwrite, and never smuggle in a privileged action that the actor is not allowed to save.
- A page refresh, a brief network drop or an expired session returns the admin to the same place with the same unsaved work, or says plainly what could not be recovered and why.
- Connecting to Weditor is explainable: when it fails, the plugin says which of the usual causes it is; when a session ends, the browser says what to do and can resume from the saved workspace.
- Keep every existing guarantee: permission re-checks on every callback, CSRF/origin/Host guards, one-time tokens, backups, rollback, unknown-field preservation, Chat/Web parity.

## 3. Non-goals

- Changing the YAML schema, command/trigger semantics or the editor core.
- Weakening the draft model: a timed-out or disconnected draft is still discarded (section 9, decision 3).
- Importing or exporting `config.yaml`, `state.json`, `.editor-backups/`, the provenance manifest or language packs. `editor.web.*` stays immutable from Weditor.
- A public template/marketplace service, accounts, or any outbound network call.
- Opening the listener automatically at proxy start (see section 8).
- Persisting credentials, cookies, CSRF tokens or pairing tokens in browser storage.
- A new frontend framework or build step; Weditor stays dependency-free vanilla JS/CSS, and the server stays JDK-only.

## 4. Workstreams

Sub-milestones are independent enough to ship separately. M15c and M15d do not depend on M15a/M15b and can run in parallel with them.

### M15a — Export (read-only, lowest risk)

Design note: [M15A_EXPORT_DESIGN.md](M15A_EXPORT_DESIGN.md). It refines decision 9 in one place: Chat/console export writes a file on the server, so it requires the edit permission; the Weditor download stays browse-level.

1. **Scopes.** A definition; a YAML file (byte-exact copy of the stored file, so comments and ordering survive); all Commands; all Triggers; **a definition plus its chain** (the definitions reachable through `then` / `run_trigger` / `on: chain`, computed with `FlowMap` and shown for the admin to untick).
2. **Format.**
   - Single file: plain `.yml` as stored.
   - Single definition: the smallest valid wrapper (`commands:` / `triggers:` with one entry). The source segment is extracted with `YamlSourcePatcher` so comments are kept (required, decision 5). If extraction is not possible for a file, the export falls back to a re-dump and tells the admin that comments were dropped.
   - Multiple items: a `.zip` (`java.util.zip`, no new dependency) holding one YAML per source file and a small `vc-export.yml` header: format version, plugin version, creation time, entry list with SHA-256. The header is informational for the importer; the YAML files remain valid on their own.
3. **Delivery.**
   - Weditor: a download (`Content-Disposition: attachment`, `X-Content-Type-Options: nosniff`, sanitised file name) and a copy-to-clipboard for a single definition (reusing the existing plain-HTTP fallback).
   - Chat/console: `editor export <scope> ...` writes into one allow-listed directory, `plugins/velocityconduit/exports/`, and prints the file name. No arbitrary output path is ever accepted.
4. **Permission (decision 9).** Export reuses `velocityconduit.editor` (browse): it shows nothing the actor cannot already view. Import reuses `velocityconduit.editor.edit`, plus `velocityconduit.editor.privileged` for privileged actions. No new permission nodes. A privileged action in an export is listed in the summary but needs no extra node to export.
5. **What is never exported:** `config.yaml`, `state.json`, backups, the provenance manifest, anything outside `commands/` and `triggers/`.

### M15b — Import (highest risk, designed carefully)

Design note: [M15B_IMPORT_DESIGN.md](M15B_IMPORT_DESIGN.md). It refines step 7 below: import is its own plan object with a draft-like Review → Apply, because a draft is one document for one target and one per admin, which cannot hold a multi-file, multi-kind import.

The pipeline has seven stages. A stage that fails stops the import with nothing written.

1. **Receive.** Weditor: file upload or paste. Chat/console: `editor import <file>` for a file the admin placed in `plugins/velocityconduit/imports/` (basename only). A route-specific body limit applies (proposal: 512 KiB for YAML, 2 MiB for a zip); the global 64 KiB cap stays for every other route.
2. **Unpack safely.** UTF-8 only. For a zip: entry-count limit, per-entry and total uncompressed size limits (zip-bomb guard), only `*.yml`/`*.yaml` entries, entry names reduced to a validated basename (no `..`, separators, absolute paths or symlinks — zip-slip guard), duplicate names refused.
3. **Parse into a detached plan.** Use the same YAML loader and the same Command/Trigger/Action/Condition parsers as the runtime (no second validator). YAML alias/anchor expansion is bounded. Unknown fields are kept; an unknown *type* (for example from a newer plugin version) is reported by name, not guessed.
4. **Classify each definition:** `new`, `identical` (no-op), `conflict` (same name exists), `invalid` (with the parser's field-level diagnostics), `reserved` (`velocityconduit` / `vc` names and aliases are refused as everywhere else).
5. **Resolve conflicts, per definition and never by default:** skip, import as a suggested free name (`name-2`), or replace (with a `DraftDiff` against the current version). The default is **skip**.
6. **Check the whole result:** chain references that would point at a missing or disabled definition, alias collisions across the existing set, and privileged actions (`console_command`, `player_command`, backend commands). A privileged import needs the `PRIVILEGED` node and the same second confirmation as M8-F1; without the node those definitions are listed as blocked, the rest can proceed.
7. **Review and apply.** The result opens as an ordinary draft/review (Chat: the M14 review screen; Weditor: the existing Review → console apply code). The default destination is a **new editor-managed file** (`_imported-<yyyyMMdd-HHmm>.yml`), so a manual or default file is never touched unless the admin picks it. Apply goes through `ManagedFileWriter` with the usual backup, reload and rollback. A multi-file import is **all-or-nothing** (decision 6): if any file fails to write or reload, every file touched by that import is rolled back. This may need a small extension of `ManagedFileWriter`, to be specified in the M15b design note.

Console imports keep working with no clicks: the same stages print as text with explicit `confirm <token>` commands. Chat and console import is file-based (`imports/` folder); browser upload is Weditor-only and is recorded as an intentional gap in the parity matrix (decision 8).

### M15c — Weditor workspace and unsaved-work recovery

Design note for items 1–2 (richer route, unsaved-input recovery): [M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md](M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md). It refines decision 2: validity is a per-field baseline comparison rather than a whole-draft revision and fingerprint.

Principle: the browser stores **where you were** and **what you typed but have not saved**, never credentials and never the server's draft. Tiers, from cheap to optional:

1. **Richer route.** Extend the saved workspace with the trigger action list in view, the action being edited, expanded blocks, the Explorer's collapsed files and the condition-test player. (Weditor has no dry-run screen, and Review scroll is already part of the saved page scroll.) Same `sanitize*` validation style as today (types, length caps, unknown values dropped). Navigation-only, no content.
2. **Unsaved-input recovery.** Keep unsaved field text, per tab, in `sessionStorage` under a key made of kind, name, field path and the draft revision plus source fingerprint it was typed against. After a reload, show a banner — "Recovered unsaved changes in *N* fields — [Restore] [Discard]" — instead of silently refilling. If the revision or fingerprint no longer matches, say so and offer the recovered text for copying rather than applying it over newer content. Entries are capped (size and count), expire, and are cleared on Apply, Discard, sign-out and tab close. This is the one place the browser holds content; the owner approved it on those terms (decision 2), and the M10 "no content in browser storage" comment in `app.js` must be updated to describe the exception.
3. **Configs tab edits** use the same mechanism.
4. **Make the draft's survival visible.** After re-pairing, show "Your draft for *X* is still open (N min left)". Verify whether the session heartbeat refreshes the draft's idle clock while a person is actively editing; if not, make an *active* Weditor session keep its own draft alive without extending it for an abandoned tab.
5. **Draft journal — built later, opt-in (decision 3 reversed by the owner).** Persisting the draft across a proxy restart changes the M8a "memory-only" rule, so it is off by default (`editor.drafts.journal`). A listener stop never discarded the draft. See [M15C_DRAFT_JOURNAL_DESIGN.md](M15C_DRAFT_JOURNAL_DESIGN.md).
6. **Two tabs.** Detect a second tab on the same workspace and warn (the server already allows one draft per admin and answers `DRAFT_SWITCH_REQUIRED`); do not try to synchronise them.
7. **Reload during an apply.** After a refresh while "waiting for console confirmation", the UI rebuilds the state from the server (`/api/session`, draft status) instead of showing a stale review.

### M15d — Connecting and staying connected

Design notes: items 1–2 (reconnect gate, expiry warning) [M15D_RECONNECT_AND_EXPIRY_DESIGN.md](M15D_RECONNECT_AND_EXPIRY_DESIGN.md); items 3–5 and 7 (start errors, connection check, copy link, automatic retry) [M15D_CONNECTION_DESIGN.md](M15D_CONNECTION_DESIGN.md).

1. **Reconnect gate.** On expiry the gate shows the exact command (`/vc weditor`), a **Copy command** button, and an input that accepts a pasted pairing link *or* bare token. On success it re-pairs and restores the saved workspace (the snapshot survives a 401 today because it is only rewritten while signed in).
2. **Expiry warning.** The `/api/session` response gains remaining session time and remaining listener-idle time. Two minutes before either ends, a banner offers **Stay signed in** (one authenticated ping). Hidden-tab behaviour is unchanged (a background tab must not keep the listener alive); the warning is shown on return. Defaults stay at `session-ttl` 10 min and `idle-timeout` 15 min (decision 4).
3. **Actionable start failures.** Distinguish and name: address already in use, cannot bind/permission, remote bind refused (no HTTPS `public-base-url`), feature disabled. The message tells the admin which setting to change. No port fallback: a moving port breaks bookmarks and firewall rules.
4. **Connection check.** Extend `weditor status` (and a `[Check]` in chat) with a plain checklist: listener state, effective URL, bind class (loopback / LAN / public), `allow-lan-http`, HTTPS and Secure-cookie expectation, trusted proxies, time left, active sessions, plus **hints** for known bad combinations ("bind is 0.0.0.0 but `allow-lan-http` is false, so a browser on `http://192.168.x.x` will be refused"). Read-only, never prints a token, and runs only for an actor allowed to open the listener.
5. **Pairing link ergonomics.** Players get a `[Copy link]` next to the clickable link (`ClickEvent.copyToClipboard`); the line says how long it stays valid. The console keeps the plain URL.
6. **Short pairing code — built later, opt-in (decision 7 reversed by the owner; review in [M15D_SHORT_CODE_DESIGN.md](M15D_SHORT_CODE_DESIGN.md)).** An 8-character single-use code for the "console on the server, browser on another device" case is not part of M15. It is in the backlog and needs a security review of entropy, TTL and rate limit first. Until then, the reconnect gate (item 1) and `[Copy link]` (item 5) cover the cross-device case.
7. **Automatic retry.** When the proxy is restarting or the network blips, retry with backoff and resume silently, keeping the existing offline banner.

### M15e — Hardening, i18n, docs, regression

- Wiki pages (`docs/wiki/en|vi`) for Import/Export and Connecting; update the Help text and `CONFIGURATION_REFERENCE.md`.
- All new text through `lang/en.yml` and `lang/vi.yml`; syntax and identifiers stay untranslated.
- Update the dev mock server (`mock-server.js`) so the jsdom and Chromium + axe-core checks cover the new screens.
- Update the [M13F parity matrix](M13F_PARITY_MATRIX.md): import/export and the connection status must exist in Chat/console as typed commands, or be recorded as an intentional Weditor-only gap.
- Fill the real-browser and real-proxy acceptance rows honestly (section 7).

## 5. Security and safety requirements (apply to every sub-milestone)

- Import and export routes go through the existing guards: Host check, same-origin + CSRF for state changes, per-callback permission re-check, rate limiting, generic errors.
- No route accepts a path. Directories are server-chosen; names are validated basenames.
- Nothing from an import is written before Review + Apply, and nothing is applied without the actor's current permission (and `PRIVILEGED` where needed).
- Resource limits on every input: bytes, entry count, expanded size, YAML alias expansion, number of definitions, depth. Limits are constants documented in the M15b note and covered by tests.
- Downloads are `attachment` with `nosniff`; file names are sanitised; no HTML is ever rendered from an uploaded file.
- Browser storage holds only the data listed in M15c, is per tab, bounded, and is cleared on sign-out. Tokens, cookies and CSRF values are never stored or logged.
- Diagnostics (connection check, start errors) never print tokens and are only shown to an actor allowed to open the listener.

## 6. Constraints and risks

- **Round-trip fidelity.** Re-dumping YAML loses comments and ordering. File-level export is byte-exact; definition-level export depends on the `YamlSourcePatcher` extraction working for default-wrapped and editor files (see M10f).
- **Import is the main risk.** It is a new way to introduce privileged actions and large inputs. It ships after export, behind its own design note and a dedicated check suite, and is default-skip on every conflict.
- **Multi-file atomicity** may need a small extension to `ManagedFileWriter`, which today is per file.
- **Client storage is a policy change.** M10's stated rule is "no draft content in browser storage". M15c tier 2 narrows that rule (approved, decision 2); the limits in section 5 are the conditions of that approval.
- **Java 17 / JDK-only.** Zip handling uses `java.util.zip`; no new library.
- **Size.** `WebServer` (~3,000 lines) and `app.js` (~8,800 lines) are already large. New import/export and connection code should live in new classes/modules, not grow those files.

## 7. Acceptance (draft)

- **Export:** a single definition, a file and a chain export and re-import byte-for-byte or semantically equal on a clean server; nothing outside `commands/` and `triggers/` can be exported.
- **Import:** every malicious-input case is refused with nothing written (zip-slip name, oversize, zip bomb, alias bomb, non-UTF-8, duplicate names, reserved names, path in a name); every conflict defaults to skip; a privileged import is blocked without `PRIVILEGED`; a failed write rolls back; a successful one leaves a backup.
- **Refresh:** reload at each listed point (open action editor, typed-but-unsaved field, Review, Configs edit, Backups preview, waiting for console apply) returns to the same place; stale recovered input is never applied over newer content.
- **Reconnect:** session expiry → paste new link → same workspace, same draft (when still alive); the expiry warning appears and **Stay signed in** works; a hidden tab still does not keep the listener alive.
- **Diagnostics:** each documented bad configuration produces its specific hint; address-in-use is reported as such.
- **Parity and quality:** the M13F parity matrix is updated; existing checks, the jsdom (61) and Chromium + axe-core (48) suites and `tools/check/run.ps1` / `run.sh` pass; new `M15aCheck`–`M15dCheck` suites cover each sub-milestone.
- **Honest reporting:** automated/loopback results and real-proxy / real-browser results are recorded separately, as in earlier milestones. Nothing is called real-proxy validated unless it was.

## 8. Backlog — candidates, not commitments

Found while researching; each needs evidence of real friction before it is promoted:

- Undo/redo of recent changes within a draft (revisions already exist).
- Bulk actions in the list: enable/disable several, move definitions between files.
- Global search across action text and messages, not just names.
- Keyboard shortcuts (Review, Apply, next/previous definition).
- Optional `editor.web.autostart`. Rejected for now: it opens a port without an authorised command, which M10 deliberately avoids.
- QR code for the pairing link. Rejected: the link appears in a console or chat, not on a screen the other device can scan.
- Import/export of the six Configs allow-list values.

## 9. Decisions (settled 2026-11-08)

The owner adopted the recommendation for every open question.

1. **Priority and order.** M15d.1–2 (reconnect gate, expiry warning) and M15c.1–2 (richer route, unsaved-input recovery) first; then M15a (export); then M15b (import); M15e closes the milestone. M15c and M15d may run in parallel with M15a/M15b.
2. **Browser storage for unsaved text.** Allowed in `sessionStorage` only: per tab, bounded in size and count, expiring, bound to draft revision and source fingerprint, shown as Restore/Discard (never auto-applied), and cleared on Apply, Discard, sign-out and tab close. Credentials and the server's draft are still never stored.
3. **Draft journal.** Not in M15. Drafts stay memory-only.
4. **Lifetimes.** Keep `session-ttl` 10 min and `idle-timeout` 15 min; solve the friction with the expiry warning and the reconnect gate.
5. **Definition-level export fidelity.** Comments must be kept by extracting the source segment; a re-dump is only a labelled fallback.
6. **Multi-file import.** All-or-nothing with rollback of every touched file.
7. **Short pairing code.** Deferred to the backlog pending a security review.
8. **Import in Chat/console.** File-based flow (`imports/` folder + `editor import <file>`) is enough; Weditor-only upload is an accepted, documented parity gap.
9. **Permissions.** No new nodes: export = `velocityconduit.editor`, import = `.edit`, privileged content = `.privileged`.
