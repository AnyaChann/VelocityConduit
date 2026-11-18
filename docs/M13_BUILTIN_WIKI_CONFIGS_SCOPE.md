# M13 — Built-in Wiki and Configs: Scope

**Status:** M13c–M13e implementation merged into `main` on 2026-10-30 (merge commit `ee524541`); build/regression and real-browser/real-proxy acceptance remain to be confirmed. M13a i18n and the M13b Wiki shell with short-form content are implemented at code level (see [M13a/M13b implementation note](M13AB_I18N_WIKI.md)); a real-browser pass against the plugin and real-proxy acceptance remain. The long-form Wiki reference articles remain deferred. The separate M13F Editor Core restructuring is tracked in [M13F scope](M13F_EDITOR_CORE_UNIFICATION_SCOPE.md) and does not expand the Configs scope defined here.  
**Milestone:** M13, following M12 Backup Browser and Safe Restore.  
**Audience:** Tech Lead, Developer, QA, and project owner.  
**Primary outcome:** Make Weditor self-explanatory through an offline built-in Wiki and add a guarded **Configs** tab for supported settings in the plugin's `config.yaml`, while keeping every setting that could affect the active web-editor connection read-only.

## 1. Executive Summary

M13 contains four connected workstreams: internationalization, a Wiki foundation, Configs, and shared runtime text-format detection:

1. **Internationalization (i18n):** establish locale resources and translation-aware UI rendering across Weditor, beginning with English and Vietnamese and allowing new locales to be added without rewriting UI code.
2. **Built-in Wiki foundation:** ship an offline, searchable, navigable Wiki shell, page index, and brief getting-started content. The extensive educational articles that explain every Command/Action Type, Trigger Event, Condition, and Chain behavior are deliberately deferred to a follow-up milestone because this reference content is substantial.
3. **Configs tab:** expose supported non-connection settings from the plugin's existing `config.yaml` through typed form controls. Changes remain draft-only until reviewed and applied through the existing server-authoritative safety path.
4. **Automatic text-format detection:** recognize Legacy formatting, plain Raw text, and MiniMessage per configured message, without requiring a global `useLegacyColours` toggle.

The Configs tab is **only available in Weditor**. The in-game Chat editor and console command interface do not gain a Configs tab or a new general-purpose configuration editor. The current Weditor has no Configs tab, and M13 adds no global formatting toggle: message format will be detected per template instead.

The whole `editor.web` subtree is read-only in Weditor. This includes settings that could close the listener, change the address/origin accepted by the server, invalidate sessions, alter pairing/apply lifetimes, or change proxy trust. Disabling a control in the browser is only a UX hint: the backend must independently reject every attempted mutation of these fields.

M13 must reuse the existing YAML parser, permission checks, review/apply workflow, backups, safe writer, reload, and rollback behavior wherever applicable. It must not introduce a second arbitrary YAML writer or silently re-serialize the whole file and discard comments or unknown settings.

## 2. Product Goals

- Establish a maintainable localization system for all Weditor-owned UI text and the Wiki, with English and Vietnamese shipped as initial locales.
- Let an administrator find brief, useful help from inside Weditor, including when the server has no public internet access.
- Deliver the Wiki framework in M13 while deferring the long-form Type/Event/Action/Condition reference content to a later milestone.
- Let an authorized Weditor user change the supported `config.yaml` settings without manually locating YAML paths.
- Detect Legacy, Raw, or MiniMessage from each configured message independently, removing the need for a global formatting-mode toggle.
- Show the current effective value, allowed range/format, default, and a short explanation for each supported field.
- Keep web connection and session configuration visible but immutable from the active Weditor session.
- Preserve comments, key order, formatting, and unknown configuration fields wherever the source-preserving patch path can safely do so.
- Make config changes reviewable, conflict-aware, backed up, validated, and reversible.
- Keep the UI and backend policy aligned so direct or modified API requests cannot bypass the field allow-list.

## 3. Non-goals

M13 does not include:

- A Configs tab in the in-game Chat editor or console UI.
- Editing `editor.web.*` through Weditor, including enabling/disabling the feature, changing its bind address/port/base URL, or changing session and security settings.
- A raw, unrestricted YAML editor or arbitrary file/path access.
- Editing command or trigger definitions from the Configs tab; those remain in Commands and Triggers.
- Editing internal files such as `.internal/state.json`, editor ownership manifests, or backup snapshots as configuration.
- A cloud-hosted Wiki, external account system, runtime CDN, or required internet connection.
- Authoring the complete long-form Wiki explanation for every Type, Event, Action, Condition, and trigger-chain behavior as part of M13; this documentation work is explicitly deferred.
- A global toggle that forces every message field to use one formatting parser.
- Executing commands/actions from a Wiki example or preview.
- Silently replacing unsupported or unknown `config.yaml` keys with values understood by the form.
- Broad redesign of the existing Weditor navigation or editor architecture as part of M13a–M13e. The separate Commands/Triggers Editor Core restructuring is tracked under M13F and is not part of this Configs workstream.

## 4. Weditor Navigation and Information Architecture

Add two top-level Weditor destinations:

- **Wiki** — read-only documentation and help.
- **Configs** — view and edit the explicitly supported `config.yaml` fields.

These destinations are web-only. Do not add them to the in-game Chat editor's menu or introduce duplicate console commands for changing config values.

The Configs destination may be visible to a read-only Weditor session, but it must render immutable values unless the current actor has the existing server-side edit permission. Do not add a separate permission model just for the UI. The backend re-checks the current actor/session and applicable browse/edit permission on every read and mutation.

Use the established Weditor Explorer/workspace style: compact navigation, predictable scrolling, clear group headings, visible read-only treatment, field-level help, and responsive keyboard-accessible controls. Avoid a second settings dashboard or large decorative cards.

## 5. Built-in Wiki

### 5.1 Delivery and offline behavior

- Documentation ships inside the plugin JAR and is served from local packaged resources.
- The Wiki must not require a request to GitHub, a public documentation site, a CDN, or another external service to render or search.
- Keep the source maintainable: authored Wiki pages live in a documented repository location (proposed `docs/wiki/`) and are packaged into the plugin as part of the normal Maven build. Do not duplicate a large portion of the reference manual in ad-hoc frontend strings.
- Render documentation safely. Escape text by default; if Markdown is supported, use a bounded, allow-listed renderer and safe link handling. Never treat configuration values or other request data as trusted HTML.
- Local links and anchors must work inside the Weditor Wiki. External links, when present, are supplementary and must not be required to complete a task.

### 5.2 M13 content boundary

M13 delivers only the Wiki's localized shell and initial short-form content:

- A brief overview and getting-started page.
- A navigable index showing the planned subject areas.
- Short summaries that explain where relevant editor features live.
- Reserved/coming-later entries for the full Command and Action Types, Trigger Events, Conditions, chain execution, and detailed examples.

The detailed articles that explain how each Type, Event, Action, Condition, placeholder, limit, and chain behaves must be planned and authored after the M13 foundation is accepted. Their scope is intentionally deferred so extensive content writing does not block i18n, Configs, and safe text-format detection. Do not mark the full Wiki as complete merely because the shell and index exist.

The existing `docs/CONFIGURATION_REFERENCE.md` and the implementation remain sources of truth during the first short-form content pass. Do not copy obsolete behavior from historical milestone notes.

### 5.3 Wiki interactions

- Provide page navigation and a local full-text search/filter.
- Support headings/anchors and a clear path back to the page index.
- Include concise examples that are safe to copy. Examples must be inert documentation; rendering or opening one must never execute it or mutate live files.
- Provide useful empty/no-results states and preserve scroll/navigation context when moving between pages where practical.
- Ensure the Wiki is readable at common desktop widths, keyboard navigable, and understandable without color alone.
- Add a visible indication when a page is unavailable or malformed; do not fail the whole Weditor because one optional Wiki page cannot be loaded.

## 6. Internationalization (i18n)

M13 must make the Weditor and its Wiki localization-ready across the entire user-facing experience, not just translate Wiki article text.

### 6.1 Initial locales and language selection

- Ship **English (`en`)** and **Vietnamese (`vi`)** translations for the M13 Weditor-owned UI.
- Provide a clear language selector in the Weditor shell. The chosen locale persists as a UI preference only; never store session, pairing, apply, or authentication secrets in browser preference storage.
- Use a predictable default: honor a supported browser language preference on first visit, otherwise fall back to English. An explicit user choice takes precedence on later visits.
- The locale resource is bundled with the plugin. Switching languages must not require Internet access or a request to an external translation service.
- Unknown or unavailable locales fall back to English and must never leave visible keys such as `configs.save` on screen.

### 6.2 Translation architecture and coverage

- Store strings in structured locale resources, with stable translation keys. Do not hard-code user-facing strings throughout the frontend.
- Cover navigation, field labels/help, Wiki navigation, buttons, confirmations, toasts, empty states, loading/error states, accessibility labels, validation presentation, backup/recovery prompts, and new Configs workflows.
- Use one localization helper for interpolation and pluralization/number formatting where relevant; avoid constructing sentences from separately translated fragments where word order may differ.
- The backend remains the authority for validation and permission decisions. Prefer stable diagnostic codes plus structured parameters for editor-owned errors so the frontend can localize them; until an existing parser diagnostic has a stable mapping, show the original diagnostic with a safe English fallback rather than inventing a misleading translation.
- Localize the Weditor Wiki shell/index and its short M13 articles. Detailed domain Wiki content is deferred, but its content model must support locale-specific pages and fallback to the default locale.
- Keep IDs, YAML keys, action/event identifiers, API fields, file paths, and configuration values unchanged when switching the UI locale. Translate their human-facing descriptions and labels only.
- Make locale resources safe to interpolate and render: escape values, reject unsafe HTML, and do not treat translated strings as executable markup.

### 6.3 Localization quality checks

- Test that every visible Weditor-owned string introduced by M13 has a translation key in both initial locales.
- Validate that both locale resources contain compatible keys and interpolation parameters; report missing/unused keys in a check script or test.
- Confirm fallback behavior for unsupported locales and missing translations.
- Confirm that switching languages updates navigation, dialogs, toasts, Wiki shell, Configs labels, and accessibility text without discarding the current draft or changing server state.
- Keep language selection separate from the active Weditor session credentials and all server configuration.

## 7. Configs Tab — Editable Field Allow-list

The Configs tab is a typed form over a **fixed allow-list**, not a general YAML editor. The first implementation supports the following keys from the current shipped `config.yaml` template.

| YAML path | UI control | Validation / accepted values | Policy |
|---|---|---|---|
| `state.prune-after` | Duration input | `off`, or a duration of at least `1d`; use the current parser's accepted duration syntax | Editable |
| `chain.max-depth` | Integer input | 1–32; default 8 | Editable |
| `chain.max-runs` | Integer input | 1–500; default 32 | Editable |
| `chain.retries` | Integer input | 0–10; default 3 | Editable |
| `chain.retry-delay` | Duration input | 100ms–5m; default 1s | Editable |
| `editor.backups.max-per-file` | Integer input | 1–100; default 20; zero is forbidden | Editable |
| `editor.web.*` | Read-only fields grouped under **Web Editor Connection & Security** | Display current values and defaults; no mutation accepted | **Read-only** |

### 7.1 Display and defaults

- Group supported fields by their YAML section: State, Trigger Chains, Backup Retention, and Web Editor Connection & Security.
- For each field show its description, current effective value, default, and allowed value/range. Show units for durations.
- Distinguish a value explicitly present in `config.yaml` from a default supplied because the key is absent; do not imply that a defaulted value is physically written to disk.
- Read-only fields must look and behave as read-only in the UI (not merely disabled with no explanation).
- Unknown/custom keys must be preserved. If surfaced in the UI, show them in a bounded, escaped read-only section; never allow them to be deleted or overwritten by saving supported fields.
- If an existing key has an unsupported structure or type, explain the problem and refuse an unsafe edit rather than silently normalizing unrelated data.

### 7.2 Server-enforced field policy

- Define the editable key set in one authoritative backend schema or equivalent typed policy.
- The backend rejects attempts to change any `editor.web.*` key, any unknown key, or any path outside the fixed `config.yaml` target even if a client manually submits it.
- Never accept a filesystem path or arbitrary YAML document from the browser as the write target.
- A future setting is not editable by default. Add it only through an explicit scope update, authoritative validation, UI metadata, and regression coverage.

## 8. Automatic Text-Format Detection

M13 must also remove the need to set `settings.useLegacyColours` to decide how messages are parsed. The format is detected independently for each authored message template, using one shared server-side classifier for runtime behavior, validation diagnostics, and Weditor's format label.

Recognize these three formats:

1. **MiniMessage** — the template contains at least one syntactically valid, recognized MiniMessage tag or construct supported by the configured MiniMessage parser. Parse with MiniMessage so colours, decorations, gradients, click/hover events, and other supported tags retain their intended semantics.
2. **Legacy** — no MiniMessage construct was detected, but the template contains at least one valid legacy formatting code supported by the plugin (for example `&a`, `&l`, and supported `§` forms). Parse with the matching Adventure Legacy serializer. Only count a code as formatting when its code character is valid; arbitrary ampersands are not enough.
3. **Raw** — neither recognized MiniMessage syntax nor a valid Legacy code is present. Convert the text to a literal text component without interpreting markup. Plain text must always work without additional configuration.

### 8.1 Classification and compatibility rules

- Classify the configured template **before substituting runtime placeholders**. Insert placeholder values as literal text components afterward; user-supplied command arguments or player-provided values must not accidentally inject MiniMessage tags or Legacy formatting into a template.
- If a template contains both recognized MiniMessage and Legacy formatting syntax, report an actionable mixed-format validation diagnostic rather than silently guessing which parser should win. Do not apply a new draft containing this ambiguity until the format is made unambiguous.
- Provide and document an escape convention for users who intentionally need a literal sequence that resembles a formatting marker (for example, text that literally contains `&a` or `<gold>`). Escape handling must be tested with the YAML scalar forms supported by the plugin.
- Detection must use supported parser syntax, not a loose rule that treats every angle-bracket expression as MiniMessage or every ampersand as Legacy. Raw text such as `<3`, `Research & Development`, and unknown angle-bracket text must not be needlessly parsed as markup. A string such as `R&D` is ambiguous because `&D` is also a valid Legacy marker; document and test the literal-marker escape for such cases.
- Apply the same classifier to all runtime message-like fields that currently pass through `Usefuls.serializeColours()`, including messages, broadcasts, action bars, titles/subtitles, and boss bars.
- Expose the detected format in Weditor's read-only preview metadata as **Legacy**, **Raw**, or **MiniMessage**. Keep the exact original text available; the frontend must not maintain a conflicting heuristic that disagrees with the server.
- Add regression coverage for each format, case-insensitive Legacy codes, valid/invalid MiniMessage tags, literal marker escapes, mixed syntax, empty/plain text, placeholder-injection resistance, and compatibility with config files containing the old toggle.

### 8.2 Deprecating `settings.useLegacyColours`

- Remove `settings.useLegacyColours` from the Configs tab's editable-key allow-list; users no longer need to choose a global mode.
- For existing installations, keep the old key tolerated so upgrades do not fail due to an unfamiliar configuration entry, but do not let it override per-message detection. Document it as deprecated/ignored by the new formatter and emit at most one clear startup warning when an explicitly configured legacy value is found.
- Remove the setting from the newly generated default `config.yaml` template when the formatter is implemented. Do not silently rewrite existing user files merely to delete it; preserve the old key until an administrator removes it manually or a separately approved migration does so.
- Include migration fixtures for existing configs with `useLegacyColours: true`, `false`, and a missing key. Verify old files still load, document that their former global parser behavior no longer applies, and explain how to escape any marker text that should remain literal.
- Update the configuration reference and Wiki page to explain the three formats, the detection rules, how to escape literal markers, the migration caveat, and the deprecation of the old toggle.

The read-only `editor.web.*` group must include, at minimum, every field currently parsed by `WebConfig`:

- `enabled`
- `bind`
- `port`
- `public-base-url`
- `session-ttl`
- `pairing-ttl`
- `apply-ttl`
- `idle-timeout`
- `allow-lan-http`
- `trusted-proxies`

Treat the complete `editor.web` subsection as read-only, not only `bind` and `port`. Session, pairing, apply, listener-idle, HTTP, and trusted-proxy settings have security or connection-lifecycle consequences even if they do not all change the listening socket directly.

Explain why this group is read-only: changing it from the active browser session could disconnect the operator, change allowed Host/Origin behavior, affect session security, or leave the Weditor address unreachable. The Wiki should explain that these values must be changed directly in `config.yaml` outside the active Weditor session, followed by the documented reload/restart procedure when the operator intentionally needs to change web connectivity.


## 9. Draft, Review, Apply, and Recovery

### 9.1 Edit lifecycle

1. Weditor fetches the current config snapshot and its source fingerprint from the server.
2. Input changes modify a detached Configs draft only. They must not write the file, reload configuration, or affect runtime behavior immediately.
3. The server validates each field against the allow-list and authoritative type/range rules. Browser-side validation is only for early feedback.
4. **Review** shows each changed YAML path, stored before/after value, effective value where relevant, validation results, and whether a key will be inserted or patched. Keep the review focused on changed fields rather than showing a misleading whole-file rewrite.
5. The existing server-authoritative Weditor apply/confirmation workflow is reused. Do not add a browser endpoint that directly writes `config.yaml` or bypasses any confirmation required by the current safe-apply model.
6. On success, report the effective settings and refresh the Configs view from authoritative server state. On failure, keep the previous active configuration and provide a specific, non-sensitive diagnostic.

### 9.2 Persistence and YAML source fidelity

- Resolve the target to the single known plugin data file `config.yaml`; no client-supplied paths.
- Reuse the existing source-preserving YAML patch facilities if they can safely patch these configuration paths. Otherwise introduce a narrow config-specific patcher that changes only the approved scalar nodes.
- Preserve comments, key order, whitespace, newline style, unknown keys, and unrelated values whenever the source structure permits a safe patch.
- If a missing key needs to be inserted, only insert it when its parent section and source location can be identified unambiguously. If the document's structure is unsupported or ambiguous, refuse the write with an actionable message rather than round-trip serializing the whole file.
- The review must expose the exact changed fields and the file diff. Do not promise perfect comment/format preservation for an operation that falls back to a generic serializer.
- Validate the resulting complete configuration using the existing parser/configuration loading path before treating it as accepted.

### 9.3 Safe write, reload, and rollback

- Use the existing permission checks, source fingerprint/stale-draft checks, backup creation, atomic-write behavior where supported, reload callback, and rollback primitives.
- Create a pre-write backup of `config.yaml` before replacement. Retention rules must not prune the backup required for immediate rollback.
- If validation, writing, or reload fails, restore the exact previous bytes and reload the previous configuration. If rollback itself fails, report a critical recovery error and preserve the recovery artifact.
- A malformed or stale draft must never replace a newer `config.yaml`.
- Because the UI cannot modify `editor.web.*`, a normal Configs apply must not change the active Weditor bind, port, public URL, authentication/session timings, Host/Origin policy, or trusted-proxy policy.
- Confirm that the existing reload route correctly refreshes every affected live consumer (settings, trigger chain limits, prune policy, and backup retention). If any supported setting is not actually reloadable, mark it **restart required** in the UI instead of implying it took effect immediately.

## 10. Security and Operational Requirements

- Reuse the authenticated Weditor session, current actor identity, permission model, CSRF protection, same-origin/Host checks, request-size limits, and API rate limits already applicable to state-changing routes.
- Re-check authorization and edit permission on every mutating request; tab visibility is not authorization.
- Enforce the field allow-list on the server, including for read-only web settings, unknown paths, duplicate/contradictory values, and malformed request bodies.
- Bind a draft to the actor, target, and config fingerprint/revision. Reject stale reviews after external edits.
- Prevent conflicting drafts from silently overwriting each other. If the config source changes after draft creation, require refresh/rebase/review.
- Escape values in UI and Wiki rendering. Never render YAML, documentation examples, diagnostic messages, or config values as trusted HTML.
- Avoid logging session tokens, pairing/apply codes, or unnecessary raw config content. User-facing errors must not reveal stack traces or sensitive internals.
- Preserve the current loopback-default and explicit HTTPS requirements for remote Weditor use; M13 is not a mechanism to loosen them.

## 11. Regression and QA Plan

Add focused checks to the existing regression runners rather than creating a separate test system.

### Internationalization

- English and Vietnamese locale resources are packaged and load without external network access.
- Every M13 Weditor-owned visible string has a stable key and both initial locales; missing keys fail a localization check or use the specified English fallback.
- Language selection persists as a harmless UI preference, follows supported browser language on first visit, and never stores session credentials.
- Switching locale does not lose a draft, change config/runtime state, or alter stable YAML/API identifiers.
- Interpolation, pluralization, translated text, and accessibility labels remain correct in both locales.

### Wiki

- The localized Wiki shell and short initial pages are packaged and load without external network access.
- The index/search/navigation shell works; deep Type/Event/Action/Condition articles are explicitly deferred and are not counted as completed scope.
- Navigation, anchors, local search, no-results state, and missing-page handling work.
- Unsafe HTML/links in page content or values are escaped or rejected.
- Wiki examples are inert; opening/searching a page cannot mutate files or execute actions.
- Weditor remains usable if an optional page is missing or malformed.

### Config policy and UI

- Each approved field accepts valid values and rejects invalid types, bounds, duration syntax, and forbidden zero retention.
- Runtime rendering recognizes Legacy, Raw, and MiniMessage per message; the deprecated `settings.useLegacyColours` value cannot force a global parser mode.
- Configs backend and Weditor form use the server-authoritative allow-list, fingerprinted draft/review, source-preserving scalar patch, shared writer backup/reload/rollback, and read-only display for `editor.web.*`. These changes are under implementation and require CI/regression confirmation before acceptance.
- Defaults are represented accurately when a key is missing.
- All current `editor.web.*` fields render read-only and every attempted server-side mutation is rejected, including direct API requests that bypass the UI.
- Unknown keys and unsupported YAML structures are preserved; saving one supported field does not drop comments or alter unrelated fields where safe patching is supported.
- Configs is available only in Weditor. It does not appear in the Chat editor or add a general console config editor.
- Read-only actors cannot mutate config even if they manually call the API.
- Stale fingerprints, concurrent edits, expired sessions, permission loss, invalid CSRF/origin, and malformed payloads are refused safely.

### Automatic format detection

- Legacy, Raw, and MiniMessage detection is deterministic and consistent between runtime and Weditor; literal text and placeholder values cannot accidentally activate markup, and mixed syntax receives a clear validation diagnostic.
- Test plain text, valid/invalid MiniMessage tags, valid case-insensitive Legacy codes, literal marker escapes, empty strings, mixed markup, and placeholder-injection resistance.
- The deprecated `settings.useLegacyColours` value cannot force a global parser mode and produces at most one clear startup warning when explicitly configured.

### Persistence and runtime

- A successful edit changes only the expected key(s), creates a backup, and refreshes the UI from server state.
- A rejected validation, failed write, or rejected reload leaves the original file bytes and active configuration intact.
- A failed rollback preserves the recovery artifact and reports a critical error.
- Config apply uses the same authorization and confirmation guarantees as the established Weditor safe-apply flow; no alternate direct-write path is introduced.
- Regression runners exercise the Configs backend, source patching, reload/rollback, and web UI runtime behavior.
- Run the full regression suite and `mvn clean package` against the exact integration revision. Perform real-browser and real-Proxy smoke tests before calling the milestone validated.

Suggested check grouping (names may be adjusted to repository conventions): `M13WikiCheck`, `M13ConfigPolicyCheck`, `M13FormatDetectionCheck`, `M13ConfigApplyCheck`, and a Weditor runtime/UI check. These are proposed checks, not existing tests.

## 12. Delivery Slices

- **M13a — i18n foundation:** locale resource format, translation helper, English/Vietnamese bundles, language selection/persistence, fallback behavior, and missing-key checks.
- **M13b — Wiki shell and short content:** localized Wiki navigation/index, offline page rendering and search; reserve full Type/Event/Action/Condition explanations for a follow-up milestone.
- **M13c — Configs schema and read-only connection group:** typed controls for the approved editable settings, effective/default value display, explicit `editor.web.*` read-only presentation, and backend policy enforcement.
- **M13d — Automatic text-format detection:** shared Legacy/Raw/MiniMessage classifier, safe placeholder substitution, clear mixed-format diagnostics, literal-marker escaping, Weditor format metadata, deprecation/migration behavior for `settings.useLegacyColours`, and regression coverage.
- **M13e — Safe config apply:** detached drafts, changed-field review, YAML source-preserving patching, fingerprint/concurrency checks, backup, reload, rollback, and regression coverage.
- **M13f — Integration and acceptance:** localize all M13 UI and documentation surfaces, update the main README/configuration reference, complete runtime/browser checks, and record remaining limitations in the milestone tracker.

Slices may be merged when ready, but no UI should be presented as safely editable until the server-side policy and persistence tests for that path are in place.

## 13. Acceptance Criteria

M13 is ready for acceptance when:

- The Wiki shell, index, short-form content, and search/navigation work from packaged resources without an external network dependency; the full Type/Event/Action/Condition guide is explicitly deferred.
- Weditor supports English and Vietnamese through bundled locale resources, with a language selector, fallback, full M13 UI coverage, and no loss of draft state when switching language.
- The Configs tab exists only in Weditor and edits only the approved `config.yaml` paths; `settings.useLegacyColours` is not an editable setting.
- Every `editor.web.*` value is visible but immutable through both UI and API.
- Unknown fields, comments, and unrelated YAML are not silently lost during an edit.
- Config changes use detached draft, validation, review, permission checks, backup, safe write, reload, and rollback.
- Invalid, stale, unauthorized, or conflicting changes cannot alter the file or active runtime configuration.
- Automated regression checks pass, the versioned candidate builds, and real-browser/real-Proxy QA limitations are documented accurately.

## 14. Existing References

- [Configuration and Administration Reference](CONFIGURATION_REFERENCE.md)
- [M10 — Visual Configuration Studio](M10_WEB_EDITOR_SCOPE.md)
- [M10 UI/UX Implementation Notes](M10_UI_UX_IMPLEMENTATION.md)
- [M11 — Validation Reliability and Type Extensibility](M11_VALIDATION_TYPE_EXTENSIBILITY_SCOPE.md)
- [M12 — Backup Browser and Safe Restore](M12_BACKUP_RESTORE_SCOPE.md)
- [Milestones and validation status](development/MILESTONES.md)
