# M10 — Visual Configuration Studio: Scope and Architecture

**Status:** Design and architecture reference. M10 is implemented at code level; preliminary real-proxy testing is underway, and full validation is not yet complete. See [the milestone tracker](development/MILESTONES.md) for current validation status. Major user-facing interface changes are recorded in [M10 UI/UX Implementation Notes](M10_UI_UX_IMPLEMENTATION.md).  
**Audience:** Tech Lead, Developer, QA, and project owner.  
**Relationship:** M10 follows M9 QoL and builds on the M8 editor core.  
**Product direction:** A minimal, professional web workspace for visually understanding and editing real Commands and Triggers—not a browser-based copy of chat/console text.

## 1. Executive Summary

M10 adds a browser-based configuration studio while keeping the existing chat and console interfaces supported. Its differentiators are:

1. **Visual command understanding:** render a command's player-facing shape, aliases, permissions, action sequence, and supported message/title/action-bar previews. Trigger views show event/scope/conditions/action paths in a compact visual form.
2. **Block-oriented editing:** edit an action sequence, condition tree, or command configuration as a whole. Add, duplicate, remove, and reorder meaningful blocks instead of changing one field per interaction.
3. **One configuration engine:** web, chat, and console use the same definition catalog, schemas, validation, draft lifecycle, permission checks, operation/revision rules, and safe persistence. Web is a new adapter, not a second editor implementation.
4. **All supported configuration sources:** built-in default definitions must be editable through web, chat, and console. M8's editor-managed-file-only restriction must be replaced by an explicit, allow-listed target policy—not arbitrary path writes. The project must decide and test how to preserve helpful comments and formatting in default files before enabling their writes.
5. **LuckPerms-inspired session authorization:** an authorized server-side command creates a scoped, short-lived browser session and prints a one-time link. The browser edits a detached draft. The operator reviews the change set and confirms in the browser; the server internally uses the same one-time apply-code and shared-save pipeline. The legacy console/chat apply command remains available. A hard-to-guess URL alone is not complete security.
6. **Small built-in help:** provide contextual help and a compact quick-start for the first release. A fuller wiki is explicitly optional and must not block M10.

M10 should favor clarity, reversibility, and useful previews over a large settings dashboard or transient visual effects.

## 2. Product Goals

- Let an administrator understand what a command does before opening its editor.
- Make common edits possible by adding and rearranging meaningful blocks, with changes reviewed together.
- Make the same supported edit reachable from web, chat, and console, including built-in default definitions.
- Keep the current parser/validator as the only authority for validity and runtime semantics.
- Make the web experience responsive and keyboard-accessible, optimized for desktop.
- Keep runtime self-contained by packaging static frontend assets with the plugin; no CDN dependency at runtime.
- Make every change reviewable and reversible through validation, diff, confirmation, backups, and reload rollback.

## 3. Non-goals

Unless separately approved, M10 does not include:

- Replacing or removing the chat and console editor.
- A cloud-hosted control plane, multi-server cloud dashboard, external account service, or external database.
- Running command actions from the preview or implementing live production execution tracing.
- Arbitrary server-file browsing, arbitrary YAML path writes, or a general-purpose remote console.
- A full documentation wiki, user-management portal, or complex role administration UI.
- Rewriting command/trigger parsers, factories, or execution semantics to suit the frontend.
- Automatically saving a draft when the browser closes, session expires, or network fails.
- Exposing the web interface on every network interface by default.

## 4. Reuse M8 and M9

The implementation must inspect and reuse the current classes rather than assume APIs that have not been verified.

| Existing core | M10 responsibility |
|---|---|
| **DefinitionCatalog**, **DefinitionEntry**, **Page** | Listing, search, filtering, and source metadata |
| **EditorBrowser** | Shared browse/edit operations and semantic view models |
| **CommandSchema**, **ActionSchema**, **FieldSpec**, trigger-related schema/parser code | Valid choices and structures for block editors |
| **DraftSession**, **DraftSessionManager**, **EditOp** | Detached draft, mutation tracking, revision, timeout, and stale-change detection |
| **DraftValidator** and existing parser/factories | Authoritative whole-configuration validation |
| **DraftDiff**, **FlowPreview**, contextual **DryRun** where supported | Read-only review, static flow, and conservative contextual prediction |
| **EditorService**, **ManagedFileWriter** | Permission checks, save lifecycle, backups, atomic writes, reload, and rollback |
| Existing Brigadier command layer | Chat/console access, session creation, and apply command |

The browser may add a web-specific adapter and presentation DTOs. It must not implement a second YAML validator, a second permission model, or a competing write path.

M9 QoL features are inputs to M10 where they already exist or have been accepted. M10 must not silently pull deferred M9 ideas into its scope.

## 5. Visual UX

### 5.1 Main workspace

Use a quiet, modern layout: stable left navigation, a focused work area, compact source/status labels, clear typography, and restrained colors. Avoid decorative charts, oversized cards, and transient animation trends.

Core navigation:
- **Commands**
- **Triggers**
- **Drafts / Pending changes**
- **Validation & Review**
- **Help** (small built-in quick-start)

A command list should expose name, type, enabled/disabled state, origin/source file, and a short behavior summary. Search, sort, and filtering must be predictable.

### 5.2 Command preview must be visual, not just YAML/text

A command detail page should visually communicate, to the extent the current model supports it:
- The actual command label (for example, **/welcome**) and aliases.
- Enabled state, permission requirements, and source/origin.
- A readable timeline or block diagram of actions in execution order.
- Preview cards for user-visible Message, Title, ActionBar, Sound, and other supported actions, rendered from parsed configuration without dispatching any action.
- A visible distinction between **known result**, **static description**, and **not simulated / context-dependent** behavior.

Trigger pages should show event and scope, conditions/limits, chains, failure/error handlers, and actions as a readable path.

**Preview safety:** preview code is read-only. It must not send chat messages, play sounds, change player/server state, run console/backend commands, mutate live trigger counters, call external endpoints, or persist a file. Do not present a static prediction as a guaranteed runtime result when conditions or runtime context are unresolved.

### 5.3 Block-oriented editing

The primary editor should edit meaningful blocks, not ask the user to navigate one field at a time:
- Add, duplicate, remove, and reorder action cards.
- Edit an action's relevant values inline or in a focused side panel.
- Edit condition groups as a tree with clear AND/OR/NOT semantics where the current model supports them.
- Show required fields and validation beside the block that needs attention.
- Show type-specific fields only when relevant.
- Allow bulk changes within a draft, then review them together.
- Preserve fields the UI does not understand; clearly mark unknown/advanced fields rather than silently dropping them.

Avoid a raw YAML editor as the primary UX. An advanced/raw mode may be considered later only if it can retain parser validation, unknown fields, source safety, and diff/review guarantees.

### 5.4 Review experience

Before applying changes, show:
- A semantic summary of added/changed/removed definitions and blocks.
- A readable diff tied to the target source file.
- Validation results linked to the relevant definition/block/field when mapping is possible.
- Extra confirmation for delete and privileged console/backend actions.
- The exact target/source and expected reload behavior.

A review must explain if the edit changes a built-in default file rather than an editor-managed file.

### 5.5 Add Definition (Command / Trigger)

Creating a new definition is distinct from adding an action block to an existing one, and is offered as an explicit
**Add Command** / **Add Trigger** entry point in the relevant tab:

- **Add is draft-only.** Clicking Add creates the definition in the authenticated user's detached draft. No file is
  written and no configuration reload occurs until the existing Validate / Review / Confirm & apply pipeline runs.
- **Minimum, schema-driven input.** The Add form collects only what is needed to initialize the definition — a name,
  and for a Trigger a starting event. The command type, fields, action blocks, and a Trigger's scope/conditions/handlers
  are configured in the editor that opens next, sourced from the shared schemas rather than duplicated in the frontend.
- **Server-side validation.** The name is validated for charset and length, and a name that already exists in any loaded
  source (built-in default, editor-managed, or hand-written) is refused before any draft is opened. A failed Add never
  replaces or corrupts the caller's open draft.
- **No new persistence path.** The new definition resolves to an allow-listed managed target (`commands/_editor.yml` /
  `triggers/_editor.yml`) through the same shared target policy as any other edit; a client can never supply a file path.
- **Same permissions and apply flow.** Add respects the existing browse/edit permissions and the same one-time apply,
  backup, safe-write, reload, and rollback behavior as an edit. A new definition starts disabled (the shared editor
  default), so an incomplete draft cannot take effect until it is completed and enabled.

## 6. Built-in Defaults and Shared Editing From Web/Chat/Console

### Requirement

M10 must make built-in default Commands and Triggers editable through all three interfaces:
- Web editor
- In-game chat commands
- Velocity console

This is a shared core capability, not a web-only exception. A user must not get different validation/save semantics solely because they chose another interface.

### Target policy

- Explicitly classify supported sources: editor-managed files, built-in default files, and administrator-managed/custom files.
- Allow writes only to resolved, validated targets that the plugin already knows as supported configuration sources. Never trust a client-provided filesystem path.
- Permission-check and validate every mutation on the server.
- Use detached drafts, a source fingerprint, conflict checks, semantic diff, and the shared safe save path.
- Preserve unknown YAML values.
- Back up the exact target before replacing it; use atomic write where supported; reload through the existing configuration loader; restore and reload the previous version if the new configuration is rejected.
- Provide a clear way to restore a built-in default file from the shipped template or an explicitly saved backup if reset-to-default is approved.
- Keep hand-authored files protected until their write policy and round-trip strategy are explicitly approved.

### Configurable backup retention

Backup retention must be configurable rather than hard-coded. The proposed setting is:

```yaml
editor:
  backups:
    max-per-file: 20
```

- Default to **20 retained backups per target file** to preserve the existing retention behavior.
- Accept only a bounded positive integer (proposed range **1–100**); invalid or missing values fall back to the documented safe default with a clear startup warning.
- Never allow zero to disable backups: the just-created backup may be required immediately to roll back a failed write or rejected reload.
- Prune only backups owned by this editor and matching the exact target file. Delete oldest eligible backups first; never prune unrelated files or a backup currently needed by an in-progress save/rollback.
- Keep the retention policy in the shared core so web, chat, and console saves follow the same rule. A frontend must not choose its own limit.
- Add tests for defaults, lower/upper bounds, invalid configuration, pruning order, multiple target files, and the critical case where a save with a retention limit of 1 is rejected and rollback still restores the original bytes.
- Surface the configured limit and backup location in operator documentation. A full backup browser/restore UI is optional; manual recovery from retained files must remain possible.

The per-file limit is deliberate: each target's backups are managed independently. If later experience shows that many target files still create too much total storage, a separate global byte/count budget can be added with explicit eviction guarantees.

### Formatting/comment preservation decision

The M8 design notes that re-dumping YAML can alter formatting and inline comments. Before writing default files, M10a must choose and test one of these strategies:

1. implement and test a format/comment-preserving structural patch writer for supported mutations; or
2. explicitly document that only supported plugin-managed/default targets are writable, show a formatting-change warning and exact diff, retain backups, and keep custom hand-authored files read-only.

Do not promise comment preservation unless a round-trip test proves it. Do not silently rewrite unrelated configuration.

## 7. Authentication and Session Flow — Learn From LuckPerms

Reference reading:
- [LuckPerms Web Editor guide](https://luckperms.net/wiki/Web-Editor)
- [LuckPerms Web Editor technical details](https://luckperms.net/wiki/Web-Editor-Technical-Details)

LuckPerms' useful product pattern is that a session begins through a server command, the user receives a browser link, and the browser produces a server-side apply command for the changes. Its web application also uses intermediary services for payload exchange and real-time communication. M10 should adopt the scoped-session and server-side-apply ideas without assuming that it needs to clone LuckPerms' cloud infrastructure.

### Proposed self-contained MVP flow

1. An authorized player or console operator runs a command such as **/velocityconduit web** (exact syntax to be finalized in M10a).
2. The proxy creates a high-entropy, short-lived, one-time pairing token, scoped to one proxy instance and the permissions of the initiating actor. It prints a configured, browser-reachable URL. Console output uses a plain URL; in-game output can be clickable.
3. The browser redeems the token once. Raw pairing tokens must not be written to logs, analytics, error reports, or referrer-bearing third-party URLs. After redemption, use an expiring server-side session cookie with appropriate HttpOnly, SameSite, Secure-when-HTTPS, and CSRF protections.
4. The browser can browse only the data authorized for that session. The server re-checks authorization on every API operation; frontend visibility is not a security control. Permission loss or session expiry blocks further mutations.
5. Changes stay in a detached draft. The browser validates and previews changes but cannot write files or reload configuration directly from client-supplied content.
6. In the browser, the operator reviews the change set and explicitly chooses Confirm & apply. The server internally mints and consumes the same one-time apply code used by the legacy command path, re-checking permissions, session, target, draft revision, source fingerprint, and confirmation before applying. The console/chat command remains supported as an alternative.
7. A successful browser apply consumes the one-time apply code and closes the saved draft, but keeps the authenticated browser session alive until normal expiry or explicit logout so another scoped draft can be started without rerunning the console pairing command. Reuse/replay of the consumed code is rejected. The legacy console/chat apply path may end the browser session as before.

### Security constraints

- No default internet-facing bind. Default to loopback; remote access requires explicit bind/public-base-URL configuration and a documented HTTPS deployment path. If remote browser access is a first-release requirement, validate that path during M10a rather than shipping an unreachable localhost-only feature.
- Do not treat a link as a permanent login credential. Pairing tokens are high-entropy, single-use, short-lived, and redeemed once.
- Protect against CSRF, cross-origin abuse, host-header poisoning, request forgery to local addresses, path traversal, arbitrary file access, and unbounded request/body sizes.
- Rate-limit pairing redemption and authentication-related endpoints; return generic failure responses that do not leak whether a token/session exists.
- Apply same-origin checks, safe cookie attributes, restrictive Content-Security-Policy, no permissive CORS, and no remote scripts/CDN assets.
- Bind every browser action to a server-held session, current actor identity/permissions, session expiry, target allow-list, and current draft revision.
- Do not put YAML writes, reload calls, or command execution behind a client-trusted boolean.
- Do not log session tokens, pairing codes, apply codes, cookie values, or secret-bearing configuration.
- Add an explicit off switch and a clear status command; web feature state must be safe and documented by default.

### Deployment decision required in M10a

The actual URL must be reachable from the administrator's browser. A URL containing **127.0.0.1** is not reachable from the admin's PC when the proxy is running on another machine. Choose and test a supported route:
- local-only proxy admin on the same host;
- an explicitly configured private/LAN address; or
- a reverse proxy with HTTPS and a configured public base URL.

Do not invent the browser URL from untrusted Host headers. A centralized relay (as used by LuckPerms) is an optional future architecture, not an implicit MVP dependency.

## 8. Suggested Delivery Plan

These are planning slices; names and boundaries can change after M10a.

### M10a — Product, Source Policy, and Security Design
- Confirm whether M10's first release must support a browser on another machine.
- Define default/custom source allow-list and format/comment-preservation strategy.
- Specify web session, pairing, apply-token, permissions, CSRF/origin, bind, and public URL model.
- Define typed read-only preview DTOs and clearly mark unsupported/context-dependent behavior.
- Record exact API contracts and threat-model acceptance tests.

**Exit:** architecture and source-write policy can be implemented without ambiguous auth or file mutation semantics.

### M10b — Web Sessions and Read-only Visual Browser
- Bundle static assets.
- Implement session redemption and read-only API routes.
- Build Commands/Triggers lists, detail pages, source labels, and visual preview.
- Test authorization and default/custom source rendering.

### M10c — Block Editor and Shared Core Writes
- Build block-oriented command/action/condition editing.
- Expand core editor target policy for approved built-in default sources.
- Keep chat and console editing behavior consistent with the same core operations.
- Add tests for every writable source class, including backups and unknown-field preservation.

### M10d — Review, Apply, and Safe Persistence
- Add semantic diff, validation navigation, one-time apply command plus direct browser Confirm & apply, replay/stale revision checks, and privileged-action confirmation.
- Verify backup, atomic write, reload rejection, rollback, and concurrent edit protection.
- A web apply route may invoke the shared apply pipeline only by internally minting and consuming a one-time session/target/revision-bound code; it must not implement its own file-writing path.

### M10e — Hardening, UX, and Release Readiness
- Run the full regression suite and web/API security checks.
- Manually test from a real browser against a real Velocity proxy, including a remote-browser deployment path if promised.
- Check responsive layout, keyboard navigation, empty/loading/error/expired-session states.
- Update README and operator guidance, recording test outcomes honestly.

### Optional later work — Mini Wiki

A fuller wiki/searchable documentation portal is **deferred and not an M10 release blocker**. M10 should still include concise contextual help, field descriptions sourced from existing schema metadata where possible, and a quick-start page so the UI is not cryptic. A separate wiki can be scoped after the visual editor is stable.

## 9. Acceptance Criteria

M10 is not complete until all applicable items below pass.

### Core and interoperability
- [ ] The same supported default definition can be edited using web, chat, and console.
- [ ] All three interfaces use the same parser validation and shared safe-save path.
- [ ] Editing one definition does not mutate active configuration before apply/confirm.
- [ ] Unknown fields are preserved; the chosen formatting/comment policy passes explicit round-trip tests.
- [ ] Invalid edits do not touch the live file or active configuration.
- [ ] External file modifications are detected as stale; old/replayed apply codes are refused.
- [ ] Backup, reload rejection, rollback, and recovery are tested.
- [ ] Backup retention is configured in the shared core, defaults to 20 per target, is bounded to valid positive values, and prunes only the oldest backups for that target.
- [ ] With the minimum retention setting, a rejected write/reload still has the backup needed for immediate rollback; no in-progress rollback backup can be pruned.

### Visual editor
- [ ] Command details show actual command name/aliases, enabled state, permissions, and source.
- [ ] Action blocks can be added, copied, removed, edited, and reordered in one draft.
- [ ] Enabled/disabled state is a hot toggle from Web: it writes immediately through the shared validation, backup, atomic-write, reload and rollback path without creating a draft. It is refused while any admin has an unapplied draft for the same YAML source. Ordinary field/action edits remain draft-only until Review & apply.
- [ ] Web action Add/Save rejects every blank required field in both the UI and shared server-side operations; a rejected operation leaves the action list unchanged.
- [ ] Reloading the same browser tab resumes the active Commands/Triggers tab, search, selected definition, list/page scroll, Help, and open Review while the session remains valid. Navigation state is stored in `sessionStorage`, with the active tab/definition also encoded in a non-secret URL fragment as a fallback; session/pairing/CSRF/apply credentials and draft content are never persisted in browser storage or the fragment. Staged enabled-state display is rebuilt from the server-side draft.
- [ ] Supported user-visible effects have previews rendered from actual parsed configuration.
- [ ] Preview cannot execute actions or mutate runtime state.
- [ ] Trigger event/scope, conditions, chains, and handlers have a clear visual representation.
- [ ] A permitted user can add a new Command and a new Trigger from the web UI and complete each through Review & apply.
- [ ] Add creates the definition in the detached draft only; no live file is written or reloaded until apply.
- [ ] Duplicate, blank, or invalid (charset/length) names are refused with actionable feedback, without replacing or corrupting another open draft.
- [ ] Cancel/discard or draft timeout after Add leaves the live configuration unchanged.
- [ ] Validation errors map to a definition/block where possible; unmappable parser messages remain visible verbatim.
- [ ] Interactive editor errors and warnings use contextual auto-dismiss toasts. Identified invalid fields are marked immediately without requiring Locate; Locate scrolls to that same field/action. Field mapping uses explicit parser field names and the active editor context, never arbitrary words or the first available input. Editing a field clears only that field's stale highlight/toast while other invalid fields remain marked; a new validation result refreshes the markers. The Review panel retains the full validation list before Apply.
- [ ] Applying from Web requires an explicit Confirm action after Review, uses the same one-time-code/save/backup/reload/rollback pipeline, reports the backup, consumes and closes the current draft, and keeps the authenticated browser session available for another edit until expiry/logout; no console command entry is required for subsequent edits.

### Security
- [ ] A browser link cannot be reused to mint multiple sessions.
- [ ] Expired/revoked sessions cannot read restricted data or mutate a draft.
- [ ] Every write path checks permissions, target allow-list, session, and revision server-side.
- [ ] CSRF/origin/host/path/body-size/rate-limit tests cover web API boundaries.
- [ ] No token or secret-bearing configuration appears in logs.
- [ ] The service does not bind publicly by default and remote-access configuration is documented.

### Delivery
- [ ] Full regression suite is run on the exact implementation revision.
- [ ] Web/API checks are executed and their results recorded.
- [ ] Real-browser + real-proxy smoke tests are reported separately from fake-source/unit tests.
- [ ] Wiki is not required for M10 completion; minimal contextual help is included.

## 10. Developer Guardrails

- Read the current code, M8 design notes, and M9 scope before designing APIs; documentation is not a substitute for checking current behavior.
- Do not expand target access to arbitrary paths. Resolve a logical source ID to a server-owned allow-listed path.
- Treat backup retention as shared core configuration; never permit a retention value that can remove the only backup required for immediate rollback.
- Do not trust values, permission claims, or “validated” flags supplied by the browser.
- Keep the preview inert and mark approximations honestly.
- Keep web-specific code thin and isolated; avoid bringing a large framework/dependency set into the Java plugin without a cost/benefit review.
- If a requirement needs a new service, account model, or broad refactor, document the trade-off before expanding scope.
- Report tests with exact commands, revision, counts, and outcomes. Never claim UI security or real-proxy usability solely because unit tests pass.
