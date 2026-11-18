# M13F — Editor Core Unification and Chat/Web Parity

**Status:** Planned; architecture audit completed against merged `main` revision `ee524541ef4ee55f9c0b6298885399f73ffa014b`. Implementation has not started.  
**Branch:** `feature/m13f-editor-core-unification`  
**Detailed design:** [M13F Editor Core — Architecture and Domain Design](M13F_EDITOR_CORE_DESIGN.md) — the implementation-level architecture baseline for Draft lifecycle, typed values, registries, nested YAML, mutation/revision semantics, adapters, Apply safety and legacy compatibility.  
**Audience:** Tech Lead, Developer, QA, and project owner.  
**Relationship:** M13F is a separately tracked M13 workstream after M13c–M13e. It restructures the Commands/Triggers editing architecture; it does not reopen or expand the M13 Configs product scope.  
**Primary outcome:** Deliver complete, equivalent editing capabilities in Chat Editor and Weditor through one shared Editor Core, following the product direction originally inspired by LuckPerms.

## 1. Executive Summary

The original product direction is not "Chat is the primary editor and Web is a visual supplement." Both are complete editor experiences. They may use different interaction patterns—commands and prompts in Chat, forms and visual builders in Weditor—but they must edit the same supported data, observe the same draft, apply the same validation and mutation rules, and produce equivalent configuration.

The current code already has valuable shared foundations: `EditorService`, `DraftSession`, `DraftValidator`, `ManagedFileWriter`, `ActionLists`, `ActionTypeRegistry`, and the `EditorBrowser` facade. M13F should preserve and strengthen these components rather than replace the safety-critical persistence path or perform a broad rewrite without staged proof.

The audit found recurring seams where the two interfaces or the editor and runtime can drift:

- Chat reads some Command Form and Action List views from live configuration, while Weditor explicitly reads draft-aware views.
- Command field values are flattened to display strings in the web DTO and then submitted as though those strings retained their YAML types. The current path can change a YAML List such as `aliases` or a multiline `message` into a scalar string.
- Command Types and their fields are described independently by `CommandType`, `CommandFactory`, and `CommandSchema`; there is no equivalent of the Action Type registry for Commands.
- Trigger definitions, fields, and event capabilities are distributed across factory, schema, editor, chat command, browser, and frontend code. Some capability checks in the parser remain event-ID checks instead of consuming the metadata presented to the editor.
- Condition names and editor input behavior are still partly hardcoded in `app.js`.
- Action Type registration is a good existing pattern, but parser field recognition, text-format handling, and the fixed `.actions` route still leave independent knowledge in parser/editor code. Trigger handler lists `on_failure` and `on_error` should use the same list-editor engine as `actions`.
- Structured Command nodes such as `console_command.to-run` and `subcommands` are not represented by a complete nested editor schema.

These are source-inspection findings. Each behavior must be turned into a focused reproducer/regression test before or during implementation; this document does not claim a full test suite or real-browser/proxy run has been performed.

## 2. Product and Architecture Principles

### 2.1 Two complete interfaces, one editor

Chat Editor and Weditor are peers. Every supported Commands/Triggers operation available in one must be available in the other. Equivalent does not mean visually identical:

- Chat may use guided commands, suggestions, prompts, and compact summaries.
- Weditor may use typed controls, nested forms, condition trees, and action blocks.
- Both adapters call the same application operations and use the same server-produced snapshot and schema metadata.
- Neither adapter owns business rules, field allow-lists, YAML coercion rules, or validation semantics.

### 2.2 One authoritative definition per domain concept

Command Type, Trigger Event, Condition, Action Type, field, and action-list slot metadata must not be duplicated in UI-specific lists or independent switches when a shared declaration is practical.

A registry describes stable IDs, scope/context, editor metadata, and the runtime/parser handler. It does not turn every domain behavior into generic data. Distinct semantics remain in typed Java handlers.

### 2.3 Runtime parsing remains authoritative

Editor-side metadata may improve immediate feedback and determine which controls are offered, but it must not replace runtime parsing/validation. A capability or field shown as supported must be accepted and understood by the real parser/runtime. Registration of a new item may still require a genuinely new typed runtime handler.

### 2.4 Preserve user data

- Preserve unknown YAML fields.
- Preserve known but currently inactive fields unless an explicit, reviewed operation removes them.
- Preserve YAML value types and semantic content across read/edit/write.
- Never convert a structured node to a display summary and later mistake that summary for its original value.
- Keep source-preserving writes, backups, fingerprint checks, permission checks, Review/Apply, reload, and rollback intact.

### 2.5 No universal schema that hides semantics

Use common schema primitives and domain-specific registries. Do not create a giant generic metadata language or force nested structures and runtime-specific behavior into a flat field list.

## 3. Audit Findings and Work Items

The IDs below form the M13F issue inventory. They are work items to verify and resolve, not claims that every related implementation decision has already been made.

### M13F1 — Baseline audit and behavior inventory

- Map the complete data path for Commands, Triggers, Conditions, Actions, Action Handler lists, Draft validation, and Apply.
- Identify each authoritative parser/runtime reader and every editor/UI consumer of the same concept.
- Build a matrix of existing YAML fields, value shapes, requiredness, defaults, scope, and mutation support.
- Record live-vs-draft read paths, field codecs, nested structures, and duplicated registries/switches.
- Audit compatibility boundaries with pre-existing subsystems: M12 Backup/Restore, `ManagedFileWriter`, source-provenance registry and file mutations, M13 Configs drafts, `.internal/state.json`, and legacy configuration migration.
- Convert every confirmed compatibility dependency into a focused fixture or regression test before changing its contract.
- Establish the exact `main` regression baseline, including shell and PowerShell runners, Maven build, runtime harness, and browser/proxy checks where available.

**Exit criteria:** a reviewed source-to-surface matrix; reproducible tests for each confirmed defect; no implementation assumptions based only on documentation or UI appearance.

### M13F2 — Draft-aware snapshots and adapter boundary

- Introduce a single read path for the actor's effective editor state: their open Draft when it targets the selected definition, otherwise the current live definition.
- Ensure Chat and Web request the same snapshot model; remove accidental live-only views from editing flows.
- Make revision, owner, target, file/source, and capability metadata explicit in the snapshot where required.
- Route Chat and Web mutations through the same application operations, not parallel field or type logic.
- Define stale-revision behavior for overlapping edits from two interfaces. A response from an older revision must never overwrite newer UI state or silently replace a newer Draft.
- Keep `EditorBrowser` temporarily as a compatibility facade if useful, but move domain operations and snapshot creation into smaller core services with clear responsibilities.

**Exit criteria:** edit a definition in Chat and observe that exact Draft in Weditor; edit it in Weditor and observe it in Chat; concurrent/stale requests are rejected or reconciled deterministically.

### M13F3 — Typed value codec and recursive field schema

- Replace display-string round-tripping with a typed value representation/codec.
- Distinguish scalar text, multiline text, booleans, numbers, durations, enums, string lists, maps/sections, and nested/repeated nodes.
- Define field metadata for control kind, requiredness, defaults, help, options, validation hints, serialization, and conditional applicability.
- Preserve YAML List values and multiline message semantics; do not encode a List as a comma-joined display string and then store that string as YAML.
- Give all adapters the same read/decode, display/edit, and encode/write behavior.
- Keep client validation advisory; the existing parser remains authoritative.

**Exit criteria:** semantic round-trip tests cover every supported YAML value shape, including aliases and list-valued messages; a no-op edit does not change the meaning or type of a field.

### M13F4 — Command Type Registry and complete Command model

- Add a `CommandTypeRegistry` following the proven parts of `ActionTypeRegistry`.
- Derive accepted Type IDs, order, fields, allowed keys, requiredness, editor metadata, and parser dispatch from the registry.
- Keep specialized typed handlers for each command's actual semantics; do not move runtime behavior into browser code.
- Remove duplicated Type/field inventories from `CommandType`, `CommandFactory`, `CommandSchema`, and presentation-only field sets where the registry can be authoritative.
- Model `console_command.to-run` as a nested, ordered Step List with typed fields (`executes-on`, `runs-on`, `command`), add/edit/remove/reorder, and validation.
- Audit `subcommands`: either provide a complete supported nested editor, or clearly expose it as preserved read-only data until its editing semantics are approved. Never imply that a runtime-supported feature is fully editable when it is not.
- Preserve current YAML compatibility and existing Command Type order/IDs unless a separately approved migration says otherwise.

**Exit criteria:** registry-derived Chat and Web forms agree with the real factory; a test-only Command Type can be registered without editing unrelated UI lists; nested command structures have explicit supported behavior.

### M13F5 — Trigger Event and Trigger Field registries

- Define each Event's stable ID, execution context, capabilities, runtime hook/handler, and editor presentation once.
- Ensure capabilities drive parser/factory behavior as well as field visibility, scope choices, action scope, and runtime execution. A field shown because an Event has a capability must actually be parsed and consumed.
- Introduce a Trigger Field Registry for top-level settings, including type, editor control, group/order, requiredness, defaults, constraints, and applicability predicates.
- Remove duplicated known-field sets and parallel field mutation switches from `TriggerFactory`, `TriggerSchema`, `TriggerEditor`, `EditorCommand`, `EditorBrowser`, and `app.js` where a shared field declaration can be consumed.
- Keep event-specific runtime behavior in typed handlers and prove capability behavior against the real runtime.

**Exit criteria:** for every Event, the parser, runtime, Chat and Weditor agree on supported settings and scope; adding an editor-visible capability cannot create a setting the parser ignores.

### M13F6 — Condition Registry and shared Condition Builder model

- Register condition IDs, player/proxy scope, value kind, argument structure, allowed operators/options, help, parser handler, and editor metadata.
- Derive supported condition choices and builder metadata for both interfaces from the same registry.
- Remove the hardcoded condition option/value-editor dispatch from `app.js` where metadata can express it.
- Preserve condition-tree semantics, validation diagnostics, unknown-node behavior, and proxy/player scope restrictions.
- Keep genuinely irregular condition logic in typed parsers/handlers.

**Exit criteria:** a test-only Condition is selectable and editable in both interfaces through registration plus its typed handler, with no unrelated JavaScript condition switch change.

### M13F7 — Complete Action Registry and Action List Slots

- Retain `ActionTypeRegistry` as the starting point; audit it for parser field allow-lists, requiredness, value kinds, format validation, scope and serialization consistency.
- Make parser unknown-field checks and editor field metadata derive from one registered definition where practical.
- Move remaining Action-type-specific editor metadata out of JavaScript switches; retain typed runtime handlers.
- Introduce an Action List Slot abstraction describing owner, route, scope, order, and presentation.
- Generalize `ActionLists` and its application operations across `actions`, `on_failure`, and `on_error`.
- Reuse the same Block Editor interaction model in Chat and Web for every supported slot.
- Validate scope from the current Draft, not a stale catalog snapshot.

**Exit criteria:** all supported Action Types use registry-derived schema and parser checks; all three Trigger/Command handler slots use the same mutation engine and appropriate scope.

### M13F8 — Chat Editor and Weditor feature parity

- Inventory every supported operation on Commands and Triggers, then map it to both adapters.
- Provide parity for Event/Type, common and specialized fields, aliases, parameters, nested Steps, subcommands (where approved), Conditions, execution limits, chains, Action Lists, and failure/error handlers.
- Ensure each UI exposes preserved/inactive/unknown data without silently deleting it.
- Make field save behavior, multi-field edits, validation presentation, and focus/navigation coherent for each interface.
- Prevent type/event changes or server refreshes from losing unsaved values; define explicit dirty-state and conflict handling.
- Keep presentation appropriate to each medium; do not force the Chat Editor to imitate browser forms.

**Exit criteria:** a documented parity matrix has no unexplained gaps for the approved feature set; equivalent Chat/Web edits produce the same canonical Draft.

### M13F9 — Integration, regression, and documentation

- Add cross-adapter parity tests comparing canonical Draft trees after equivalent edit sequences in both directions.
- Add registry extension tests for Command Type, Trigger Event, Condition, and Action Type.
- Add typed-value round-trip, nested-node, unknown/inactive-field preservation, draft revision, stale request, validation mapping, and handler-slot tests.
- Test existing YAML fixtures and the actual loader/runtime path; keep parser validation authoritative.
- Run the full shell and PowerShell regression runners and Maven build on the exact integration commit.
- Perform real-browser testing for forms, builders, navigation, focus, rerendering, dirty state, and concurrent/stale responses.
- Perform real-proxy testing for runtime event/capability behavior, command execution, trigger execution, and safe Apply/rollback where changes touch those paths.
- Update milestone tracking, M8/M10/M11 references, and built-in Wiki/Configuration reference only after behavior is implemented and verified.

**Exit criteria:** all automated checks pass on the exact commit; browser and proxy checks are reported separately and honestly; no existing safety or compatibility guarantee regresses.

## 4. Target Architecture

The normative architecture and domain contracts are specified in [M13F Editor Core — Architecture and Domain Design](M13F_EDITOR_CORE_DESIGN.md). That document is the implementation reference for F2–F9; this scope document remains the milestone, work-item and acceptance tracker. If code inspection reveals a contradiction, record an explicit design decision before changing either contract.


The target is a modular Editor Core with two peer adapters:

```
Chat Editor Adapter                   Weditor Adapter
(commands / prompts)                  (forms / visual builders)
          \\                              //
           \\                            //
              Shared Editor Application Core
              - draft-aware snapshots
              - typed value codec
              - field/list/nested-node mutations
              - validation and structured diagnostics
              - revision and conflict handling
                          |
              Domain Registries / Schemas
              - CommandTypeRegistry
              - TriggerEventRegistry
              - TriggerFieldRegistry
              - ConditionRegistry
              - ActionTypeRegistry
              - ActionListSlot definitions
                          |
                Existing Runtime Parsers
                and typed execution handlers
                          |
                 Shared Safe Apply Layer
       permission / review / confirmation / fingerprint
            backup / write / reload / rollback
```

The Core should expose application operations and immutable snapshots, not UI-specific controls or HTTP/chat concepts. Registries should expose domain metadata and typed handlers, not arbitrary executable scripts or user-supplied code.

The persistence layer remains separate from the UI and domain registries. Reuse `EditorService`, `DraftSession`, `DraftValidator`, and `ManagedFileWriter` where their contracts are sound. Any common session/transaction abstraction must preserve Configs' separate allow-list and source-patching constraints; M13F does not turn Configs into a general YAML editor.

## 5. Scope Boundaries

M13F covers the Commands and Triggers editing experience and the shared editing primitives they use.

M13F does **not**:
- add a Configs tab or Config editing capability to Chat;
- expand the Weditor-only Configs allow-list from M13c–M13e;
- add arbitrary YAML or filesystem editing;
- replace the parser/runtime with browser-side validation;
- rewrite the safe writer, backup, permission, confirmation, stale-write, reload, or rollback protocols without a separately tested reason;
- require pixel-identical Chat and Web UI;
- create a third-party plugin system for arbitrary Types or Conditions;
- force every domain-specific runtime behavior into generic metadata.

Unknown YAML and currently inapplicable known fields must remain visible/preserved according to the editor's preservation policy. Removing them requires an explicit operation and review.

### 5.1 Compatibility review: existing systems

M13F is an Editor Core refactor, not a data-format migration. The existing persistence and runtime services are not disposable implementation details. Initial source inspection gives the following impact assessment:

| Existing system | Direct coupling to Editor Core changes | Indirect risk | Compatibility contract |
|---|---|---|---|
| **M12 Backup Browser / Restore** | **Low.** `BackupService` inventories opaque snapshots and raw files; it does not render Command/Trigger forms or consume the new field schema/value codec. | **Medium–high.** Restore validates the selected bytes through `DraftValidator` and then writes/reloads through `ManagedFileWriter`. A parser or runtime semantic change can make a historically valid snapshot fail validation or behave differently after restore. | Keep snapshot naming, source mapping, opaque-ID resolution, token-bound review/confirm, path restrictions, exact-byte restore, retention protection, and recovery behavior. Every supported legacy YAML fixture must still restore through the current parser, or be explicitly documented as incompatible with a deliberate migration. |
| **`ManagedFileWriter`** | **High shared dependency.** Used by definition Apply, Backup Restore, file create/rename/delete flows, and the Weditor Configs apply path. | **High.** A change to the write/backup/fingerprint/lock/reload contract can affect nearly every persistence operation, not just the editor. | Retain fingerprint checks, validation of the exact bytes being written, pre-write backup, retention/pruning, atomic write, reload acceptance, rollback, and serialization of concurrent writes. M13F must not replace this writer as an incidental part of UI/schema unification. |
| **Backup privilege gate (`DraftInspector`)** | **Low UI coupling; separate security-sensitive reader.** It inspects YAML nodes directly rather than trusting UI metadata. | **High for privileged actions.** Its recognition of `console_command` and backend (or missing-`runs-on`) `player_command` determines whether privileged permission and confirmation are required. | Registry metadata may become the shared description, but it must preserve the fail-closed behavior and remain aligned with the real parser. A UI-only capability flag must never weaken this gate. |
| **Source provenance and file mutations** | **Medium.** `EditorSourceRegistry` and `DefinitionFileManager` sit beside Draft editing and share the writer. | **Medium–high.** Source identity determines whether a file is editor-managed, manual, or a built-in default, which changes confirmation policy. Rename/delete also interact with backup history and protection markers. | Preserve the v2 provenance manifest, UUID/hash/filesystem-identity checks, fail-closed handling of legacy filename-only records, manual/default confirmation, and rename/delete backup-history behavior. Never infer ownership from underscore filenames. |
| **M13 Configs drafts** | **Low domain coupling.** Configs has its own `ConfigDraft`, scalar-patching logic, and allow-list; it is not a Commands/Triggers Draft. | **Medium through the shared writer and retention setting.** Configs Apply uses `ManagedFileWriter`; `editor.backups.max-per-file` is a live retention input. | Keep Configs Weditor-only, preserve its allow-listed source-patching policy and read-only `editor.web.*` settings, and do not route it through the new Command/Trigger field schema. |
| **Runtime state (`.internal/state.json`)** | **Low direct coupling.** It is not part of editor Drafts or M12 backup inventory. | **Medium–high if Trigger identity or runtime semantics change.** Version 2 stores per-player counters keyed by trigger name and still reads version 1 files. Renaming IDs or changing trigger-name semantics can affect `once`, `cooldown`, and `max_times` history. | Do not rewrite/reset state as part of Editor Core migration. Preserve serialized event IDs, trigger names, and runtime counter semantics; test old state fixtures when any such semantics are intentionally changed. |
| **Legacy config migration and wrapped YAML** | **Low direct coupling.** Startup migration is owned by `ConfigManager`. | **Medium if the new schema assumes only one YAML root shape or drops old field forms.** Existing installs may have been migrated from `commands.yml`, and bundled defaults use top-level `commands:` / `triggers:` wrappers. | Preserve flat and wrapped source support, both `.yml` and `.yaml`, and the existing `commands.yml` migration behavior. No implicit rewrite of user files is allowed. |

**Backup conclusion:** the Backup feature should need little or no production-code change from M13F. The main risk is semantic coupling through the authoritative parser/validator and the shared writer—not coupling to the editor's visual schema. Keep `BackupService` as a separate service and treat its current APIs and safety protocol as a compatibility boundary.

#### Required compatibility invariants

- Editor read/write operations must not deserialize a backup into a form DTO and then serialize that DTO back to disk. Restore continues to use the selected snapshot's exact bytes.
- The canonical parser remains the authority for both Draft Apply and Backup Restore. A registry/schema refactor must not make the editor accept data that the parser rejects, or make valid historical data disappear from the parser.
- Existing serialized Type/Event/Condition/Action IDs remain stable. If an internal Java name changes, preserve the old YAML identifier or provide an explicit, tested alias; never silently rewrite saved YAML.
- `DraftTarget.Kind`, source-relative paths, wrapper unwrapping, and whole-file validation semantics remain compatible with Backup's `DraftTarget(kind, null, targetFile)` validation route.
- `DraftInspector` must continue to require privileged permission/confirmation for `console_command` and backend or incomplete `player_command` entries, including entries restored from old snapshots.
- Preview, opening a draft, switching editor adapters, and discarding a draft must not mutate backup files, source provenance, or runtime player state.
- No M13F step may modify `.internal/state.json`, `.editor-owned-sources`, `config.yaml`, or retained backup bytes unless a separate migration is explicitly scoped and tested.

#### Compatibility regression coverage

Existing M12 checks already cover important preservation cases, including byte-exact restore of CRLF/comment/unknown-field content and wrapped `commands:` sources, as well as stale restore, retention, rename/delete history, and rollback paths. That is a useful base, but it is not proof that every legacy Type/Event/Condition/Action combination survives a parser/registry refactor.

F1/F9 must add or extend fixtures to cover:

1. Restoring historical Command and Trigger files containing every shipped Type/Event, condition, Action, handler list, aliases/list value, multiline message, nested `console_command.to-run`, and supported `subcommands` shape. Assert both byte equality and the same parsed runtime model after reload.
2. Restoring snapshots containing privileged actions. Assert the permission/confirmation gate stays fail-closed for both Chat and Weditor paths.
3. An old snapshot that is invalid under the new parser: preview/restore must report validation failure and leave the current file and active configuration unchanged; do not silently drop unsupported fields or offer a force restore.
4. The existing M12a–M12d suites, plus writer/retention, source-registry migration, Configs patching, legacy `commands.yml` migration, and state-v1-to-v2 regression suites on the exact integration revision.
5. No-op editor interactions and ordinary Commands/Triggers changes leave `.internal/state.json`, source provenance, and unrelated backup histories unchanged.

## 6. Implementation Order and Change Discipline

The work is intentionally incremental. Do not implement all sub-milestones in one large PR.

Recommended dependency order:

1. **F1** baseline and defect reproducers.
2. **F2** draft-aware snapshots and the adapter boundary.
3. **F3** typed values and recursive field metadata.
4. **F4–F7** domain registries and nested/action-list models. These may be split into small PRs, but their integration points must be agreed before parallel work.
5. **F8** finish Chat/Web feature parity using the stable Core.
6. **F9** full integration, regression, browser/proxy validation, and docs.

Each PR must:
- name the M13F work item(s) it addresses;
- be independently reviewable and include focused regression tests;
- preserve existing YAML compatibility unless migration is explicitly approved;
- state exactly which checks ran and which did not;
- avoid combining unrelated UI redesign with parser/runtime changes;
- not claim Chat/Web parity based only on matching controls or DTO fields.

No later workstream should be marked complete merely because its registry or UI metadata exists. Completion requires parser/runtime agreement and parity evidence.

## 7. Acceptance Matrix

| Concern | Required proof |
|---|---|
| Chat/Web peer behavior | Every approved operation is reachable through both adapters |
| Draft consistency | Both interfaces read and mutate the same actor-bound Draft revision |
| Value preservation | YAML type and semantic round-trip tests pass |
| Registry consistency | UI offerings, parser acceptance, and runtime semantics agree |
| Extensibility | Test-only registrations flow through schema, both adapters, parser and validation |
| Nested data | Step Lists, condition trees, and Action List slots have explicit typed operations |
| Preservation | Unknown and inactive values survive unrelated edits |
| Diagnostics | Field identity remains stable through edits, reorders and rerenders |
| Concurrency | Stale revisions and out-of-order responses cannot overwrite current Draft state |
| Safety | Permission, confirmation, fingerprint, backup, reload and rollback guarantees remain intact |
| Existing services | M12 Backup/Restore, ManagedFileWriter, source provenance, Configs drafts, state storage, and legacy migration retain their contracts |
| Backup compatibility | Historical snapshots remain byte-exact; parser acceptance and privileged-action checks remain correct after restore |
| Compatibility | Existing M0–M13 YAML fixtures and runtime behavior remain valid |
| Verification honesty | Maven, regression, browser and proxy results are reported by exact revision and environment |

## 8. Initial Confirmed Issue Register

| ID | Area | Finding from source inspection | Planned resolution |
|---|---|---|---|
| F-01 | Commands / Draft | Chat `commandForm()` and `actionList()` read live views while Web uses draft-aware views | F2 |
| F-02 | Commands / Codec | Web form values flatten Lists to strings; write path does not restore types | F3 |
| F-03 | Commands / Codec | Alias coercion differs between Chat and Web | F3 |
| F-04 | Commands / Schema | `CommandType`, `CommandFactory`, and `CommandSchema` keep separate Type/field knowledge | F4 |
| F-05 | Commands / Nested data | `console_command.to-run` has no proper shared Step Builder model | F4 |
| F-06 | Commands / Coverage | `subcommands` are runtime-supported but not represented as a complete editor model | F4 |
| F-07 | Triggers / Registry | Event/capability metadata is not yet authoritative for all parser/runtime checks | F5 |
| F-08 | Triggers / Schema | Trigger fields and mutation/presentation knowledge are duplicated across Java and JavaScript | F5 |
| F-09 | Conditions | Condition options and value-editor behavior are partly hardcoded in `app.js` | F6 |
| F-10 | Actions | Action parser field/format checks retain knowledge outside the registry | F7 |
| F-11 | Action Lists | Editor mutation/view paths assume `.actions`; failure/error handler slots are not fully generalized | F7 |
| F-12 | Detail model | Presentation-only known-field sets are independently maintained | F2–F5 |
| F-13 | Parity / State | Dirty-input, refresh, revision, and conflict behavior needs one explicit cross-adapter contract | F2 and F8 |
| F-14 | Backward compatibility | Pre-M13F services (M12 Backup/Restore, shared writer, source provenance, Configs, runtime state, and legacy YAML migration) have explicit compatibility boundaries and regression coverage | F1 and F9 |

This register is the initial audit baseline. F1 may add, split, reclassify, or close findings after each path has a focused reproducer.

## 9. Status Reporting

Use these terms precisely:

- **Audited:** source path traced and finding recorded.
- **Reproduced:** a focused test demonstrates the defect.
- **Implemented:** code is present on the named branch/commit.
- **Automated verified:** the named check/build passed on the exact revision.
- **Browser verified:** the relevant behavior was exercised in a real browser.
- **Proxy verified:** the relevant runtime behavior was exercised on a real Velocity proxy.
- **Accepted:** all applicable criteria for that work item are met.

A source inspection, synthetic check, or passing JavaScript syntax check is not a substitute for a real build, full regression run, browser verification, or proxy validation.
