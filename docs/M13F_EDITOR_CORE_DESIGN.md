# M13F — Editor Core: Architecture and Domain Design

**Status:** Design baseline for M13F; implementation has not started.  
**Branch:** `feature/m13f-editor-core-unification`  
**Parent scope:** [M13F Editor Core Unification](M13F_EDITOR_CORE_UNIFICATION_SCOPE.md)  
**Source baseline:** merged M13c–M13e main, commit `ee524541ef4ee55f9c0b6298885399f73ffa014b`; compatibility amendments are tracked on this branch.  
**Audience:** Tech Lead, Developer, QA, and project owner.

This document defines the intended architecture and the contracts that implementation must preserve. It is deliberately more specific than the milestone scope: the goal is to settle data ownership, mutation semantics, parser/registry boundaries, nested YAML shapes, concurrency, adapter behavior, and compatibility before production code is moved.

The design is a source-informed baseline, not a claim that implementation or acceptance tests have passed. If implementation discovers a real contradiction in the existing runtime, stop and record an explicit architecture decision before changing the contract. Do not resolve such a contradiction by silently expanding a phase or adding a second representation.

## 1. Design objective and language

### 1.1 Objective

Chat Editor and Weditor are two adapters over one Commands/Triggers editing application. Both must read and mutate the same actor-bound Draft, receive the same server-computed schema and validation result, and enter the same Apply protocol. Their interaction patterns may differ.

The Core must solve the actual defects found in the current implementation:

- live-only Chat views versus Draft-aware Web views;
- conversion of typed YAML values into display strings and back;
- duplicated Type/Event/Condition/Action and field knowledge;
- incomplete nested Command and Trigger builders;
- Action List handling tied to a fixed `actions` route;
- missing revision checks on Web mutation requests;
- implicit Draft replacement and multi-operation mutations that do not form one atomic revision.

It must not become a universal YAML editor, a browser-side parser, a dynamic third-party extension platform, or a replacement for the existing persistence and runtime layers.

### 1.2 Normative terms

- **MUST / MUST NOT** describe compatibility or safety requirements.
- **SHOULD / SHOULD NOT** describe the default architecture; deviations require a written reason and tests.
- **MAY** describes an optional implementation choice that does not change the external contract.

A UI hint is never a parser guarantee. The runtime parser and final loader remain authoritative.

## 2. Decisions to lock before implementation

| Concern | Design decision |
|---|---|
| Editor ownership | One shared application Core; Chat and Weditor are peer adapters. Neither owns domain rules. |
| Draft count | Keep one active in-memory Draft per actor in the first delivery. Do not introduce multiple drafts, persistent drafts, or collaborative editing. |
| Cross-adapter identity | Chat and Web resolve to the same actor UUID; a Web session is not a separate Draft owner. |
| Draft representation | Keep a detached BoostedYAML document for the entire target YAML source, plus original source text, target metadata, revision and operation history. |
| Definition boundary | The UI edits one named Command or Trigger inside that source document. The source document remains the unit of fingerprint, validation, Apply, Backup and rollback. |
| Source truth | Existing runtime parsers/factories and the actual reload remain authoritative. Registries supply shared vocabulary and dispatch, not replacement runtime semantics. |
| Value transport | Use typed value envelopes. Never flatten Lists, Maps, Sections, booleans or numbers into display strings and later store those strings as YAML. |
| Source-shape preservation | Preserve an existing scalar-versus-list/map shape unless the user explicitly requests a conversion or the field has a documented canonical storage shape. |
| Unknown and inactive fields | Preserve them by default. Type/Event switches must not silently remove known-but-inactive or unknown fields. Removal is an explicit operation. |
| Batch mutation | One logical operation or batch is atomic and increments the Draft revision once. A rejected structural mutation changes nothing. |
| Concurrency | Every mutation carries Draft ID and expected revision. A stale request is rejected with the current snapshot; it never overwrites a newer Draft. |
| Session switching | Opening another target must not silently replace an existing Draft. Require an explicit Apply, Discard, or Stay decision. |
| Registries | Build one immutable RegistrySet during composition, inject it into all runtime/editor consumers through constructors, and never expose a process-global mutable registry. Use domain-specific registries over neutral metadata contracts. |
| Conditions | Keep player and proxy parsing/execution contexts distinct, while sharing tree/group primitives and descriptive metadata. |
| Action Lists | Use one list-editing engine with explicit slot metadata; do not assume every slot is named `actions` or has identical execution context. |
| YAML writes | Retain the existing source patcher, writer, fingerprint, backup, reload and rollback contracts. |
| Configs | Keep the Weditor-only Configs draft, allow-list, and source-patching policy separate from the Commands/Triggers Core. |
| Backup and state | Do not redesign M12 Backup/Restore or `.internal/state.json` as part of M13F. |
| Rebase and undo | Do not promise automatic rebase, merge, durable undo, or operation-history recovery in this delivery. Stale disk state is refused; the operator refreshes/reopens and reapplies deliberately. |

These decisions are the architectural baseline for F2–F8. They are not permission to change runtime YAML syntax.

### 2.1 Three early implementation traps — hard gates

The following are confirmed hazards in the inspected implementation. They must be addressed explicitly before the related code is migrated; they are not optional cleanup.

#### Gate A — No static mutable domain registries

Current source: `actions/ActionTypeRegistry.java`.

The existing `ActionTypeRegistry` stores Types in a static mutable map and exposes `register`, `unregister` and `reset`. That design allows test registrations to affect unrelated tests or runtime consumers unless every test reliably resets global state. A new system MUST NOT copy this lifecycle.

Required design:

- Build a complete `RegistrySet` from domain module registrations during plugin composition.
- Freeze it into immutable registries/maps before publishing it to runtime or Editor Core consumers.
- Pass the `RegistrySet` or the relevant typed registry interfaces through constructors. No static `TYPES` map, global singleton registry, service-locator lookup or production `reset()`.
- Duplicate stable IDs fail registry construction; they never silently replace an existing built-in module.
- Tests create independent RegistrySet instances/builders. A synthetic test module must be invisible to another test and to the production set.
- Verify that a built RegistrySet cannot be mutated, that duplicate IDs fail construction, and that independently built sets do not observe one another's registrations.
- Registration order is retained deterministically for UI ordering.

A mutable builder may exist only during composition/test setup. The published RegistrySet and all contained registries are immutable.

#### Gate B — One logical form save is one atomic Draft batch

Current source:

- `DraftSession.edit(EditOp, now)` applies one operation and increments `revision` immediately.
- `TriggerEditor.apply(List<EditOp>)` loops over the operations and calls `session.edit` for each.
- `CommandForms.apply(...)` returns multiple EditOps; `EditorBrowser.applyCommandForm(...)` passes them to `applyOps`, which also loops over `session.edit`.

Therefore a single settings/form submission can increment the revision several times. `TriggerEditor.setSettings` validates only after all operations, but the in-memory Draft was still mutated and revisioned operation by operation. That is not an atomic commit.

**First correctness-focused code change after recording the baseline:** implement and test the batch-commit API on the existing Draft path (`DraftSession`, `TriggerEditor`, `EditorBrowser`) before migrating additional form consumers. This closes an already-present revision/atomicity defect independently of the later Module System extraction.

Required design:

1. Receive the complete logical operation batch with one Draft ID and expected revision.
2. Validate all operation addresses and payload shapes against one starting snapshot.
3. Apply to a detached working document/copy; do not mutate the live Draft while the batch is being prepared.
4. If any operation is rejected or throws, discard the working copy. The Draft document, operation history, revision, validation state and confirmation token remain unchanged.
5. If the resulting document is semantically unchanged, return a no-op without incrementing revision.
6. Otherwise commit the document and operation batch once, increment revision exactly once, rotate revision-bound tokens once and invalidate prior validation once.
7. Run authoritative full-configuration parser validation for the committed revision. Parser errors leave the accepted Draft editable; malformed operations do not commit.

Do not implement this by issuing several sequential mutation requests or by simply grouping validation after repeated calls to `edit`. Introduce one explicit batch-commit API in the Draft/Core layer and route both `TriggerEditor` and `CommandForms` migrations through it.

#### Gate C — YAML node shape is part of the value contract

Current source: `types/ConsoleCommandType.java` parses `to-run` as a BoostedYAML `Section` by iterating its keys. It is a mapping with numbered/ordered keys, not a YAML List.

The visual representation may be an array-like Step List, but that is a presentation projection only. The Value Codec MUST preserve the storage node kind:

- represent ordered YAML mappings separately from YAML sequences;
- treat existing mapping keys as opaque data and retain their original string form; do not parse and regenerate them during ordinary edits;
- retain insertion/order semantics required by the parser, including non-canonical numeric-looking keys;
- encode `to-run` back as a mapping/Section, never as a YAML sequence;
- keep the current parser as final authority and preserve unknown keys inside each step.

A conversion from mapping-backed steps to a YAML List requires a separately approved parser/YAML migration. It is not a UI implementation detail.


## 3. Architecture and dependency boundaries

### 3.1 Layer model

The intended dependency direction is:

1. **Runtime domain and parser layer** — Command, Trigger, Condition and Action semantics; typed factories/handlers; authoritative parsing and runtime execution.
2. **Neutral schema and registry contracts** — stable IDs, field value shapes, accepted keys, contexts, applicability descriptors and references to typed handlers. This layer must not depend on HTTP, chat components, DOM, or Velocity UI classes.
3. **Editor Application Core** — actor-bound Draft lifecycle, immutable snapshots, typed value codec, typed mutations, revision control, diagnostics and validation orchestration.
4. **Adapters** — Chat command/prompt adapter and Weditor HTTP/JSON adapter. They translate user intent to Core operations and render returned snapshots; they do not implement business rules.
5. **Persistence and safety boundary** — existing EditorService/ManagedFileWriter/BackupService/source-provenance/file-manager contracts. The Core requests a reviewed Apply; it does not write files directly.

The runtime is not downstream of the user interface. Both adapters call the same Core; the Core delegates parsing to the real runtime parsers. Neither adapter calls the other adapter.

### 3.2 Component responsibilities

| Component | Owns | Must not own |
|---|---|---|
| Chat Adapter | Brigadier commands, prompts, clickable summaries, chat-safe rendering and operation-token presentation | YAML coercion, field allow-lists, parser rules, persistence |
| Weditor Adapter | HTTP request/response mapping, browser session checks, JSON DTOs, accessible controls and client dirty-input handling | Type registries, parser rules, file paths, writer calls |
| Editor Application Service | Open/read snapshot, edit operations, validation, review preparation, Apply orchestration and conflict results | Runtime action execution or raw HTTP/Adventure components |
| Draft Session Manager | Actor-to-session ownership, lifecycle, timeout, revision and state transitions | YAML field semantics |
| Draft Mutation Engine | Typed operation validation, atomic batch application and revision changes | Arbitrary client-supplied dotted paths |
| Value Codec | Loss-aware conversion between YAML nodes and typed adapter values | Business validation that belongs to the parser |
| Schema/Registry Set | Stable IDs, field descriptions, accepted keys, capabilities, scopes, slot and condition metadata | Generic execution scripts or front-end-specific HTML |
| Draft Validator | Whole-configuration dry parse through the same factories/parsers as reload | A competing validation engine |
| Diagnostics Mapper | Stable diagnostic addresses and compatibility DTO fields | Guessing a field from English error text |
| EditorBrowser | Transitional compatibility facade while callers migrate | Long-term ownership of all application/domain logic |
| ManagedFileWriter | Shared file write, backup, retention, reload, rollback and serialization lock | Editor UI decisions or registry knowledge |
| BackupService | Backup inventory, preview, opaque ID and safe restore protocol | Form DTO conversion or arbitrary file access |

### 3.3 Package and dependency rule

The new shared contracts should live in a neutral package such as `com.bachcter.velocityconduit.schema` or an equivalently dependency-neutral location. Do not make runtime parser packages depend on a package whose meaning is “Web editor” or “Chat editor”.

Existing domain-local registries may be retained as compatibility facades during migration, but there must be one authoritative registry instance/set per running plugin. Editor metadata can be attached to a neutral domain definition; adapter-specific rendering remains in the adapters.

### 3.4 Registry lifecycle

- Built-in domain modules are registered during plugin composition/bootstrap.
- A builder may collect modules during initialization, but `build()` produces a frozen RegistrySet with immutable, insertion-ordered maps/lists/sets.
- The production RegistrySet is immutable for the lifetime of the plugin.
- The completed RegistrySet (or typed registry interfaces from it) is injected via constructors into runtime parsers/factories, Draft validation and Editor Application services. Consumers must not look it up through static fields.
- Duplicate stable IDs fail construction. They do not replace an existing registration.
- Tests create a fresh builder/RegistrySet per fixture. No test calls a global `reset()` to clean up shared state.
- Do not add a user-supplied code loader, arbitrary third-party class registration or hot-reloadable Type plugin framework.
- Registration order is explicit and stable because it determines UI ordering and help output.

The existing static mutable ActionTypeRegistry is a migration source only. It must be adapted behind the new immutable construction path; its static `TYPES` map and `reset()` must not become the new runtime architecture.

## 4. Draft ownership, document model and lifecycle

### 4.1 What a Draft represents

A Draft is one detached YAML source document, not an isolated serialized DTO for a single field and not a live runtime object.

It retains:

- server-resolved target kind and source file;
- optional definition name within that file;
- detached BoostedYAML document;
- original UTF-8 source text and base file fingerprint;
- unique Draft ID and actor UUID;
- monotonically increasing revision;
- lifecycle state and timestamps;
- a bounded in-memory list of typed operations for semantic diff/review;
- validation diagnostics associated with the revision they describe.

The document remains at source-file scope because saving, fingerprinting, validating, backing up and restoring operate on a whole YAML file. Other definitions in the same source and fields the editor does not understand must survive an edit to the selected definition.

The UI snapshot is a projection of this Draft. It is not the source document and must never become an alternate serialization authority.

### 4.2 One Draft per actor and cross-adapter behavior

For the first delivery, preserve the current one-active-Draft-per-actor model:

- A player editing in Chat and the same player editing in Weditor resolves to one actor UUID and one Draft.
- Multiple browser tabs or devices for that actor do not fork the Draft. They share its revision.
- The console retains its existing stable actor identity.
- Different actors may hold separate Drafts against the same file. The first successful Apply changes the file fingerprint; a later Apply from another actor must be refused as stale.
- Do not silently synchronize two independently owned Drafts or automatically merge their operations.

Opening the same target returns the existing session. Requesting a different target while a Draft exists returns a structured `DRAFT_SWITCH_REQUIRED` result. The adapter then offers Apply, Discard, or Stay. A target change must never call the current implicit “replace and close previous session” path without the explicit decision.

Configs continues to be mutually exclusive with a Commands/Triggers Draft as it is today. It remains a separate Weditor-only workflow.

### 4.3 Lifecycle state machine

| State | Meaning | Allowed transitions |
|---|---|---|
| NONE | No active Draft | Open → EDITING |
| EDITING | Draft may contain valid or invalid working data | Mutate → EDITING; successful validation → VALIDATED; discard/timeout/disconnect → CLOSED |
| VALIDATED | Current revision has no blocking parser errors | Mutate → EDITING; issue review/confirmation; begin Apply → SAVING |
| SAVING | An Apply owns the session and is writing/reloading | Success → CLOSED; failure → EDITING |
| CLOSED | Session is discarded or successfully applied | No further mutation; open a new session |

Validation is revision-specific. A validation result for revision N cannot mark revision N+1 as validated. Any accepted mutation clears the old validation state and Apply token.

A failed validation does not destroy the user's work. The Draft remains editable with diagnostics. Warnings retain current behavior: parser errors block Apply; warnings do not become errors merely because the UI displays them.

### 4.4 Timeout, disconnect and permission changes

- Preserve the current default idle timeout and scheduled sweep.
- A disconnect/server switch of the actor discards their non-saving Draft; there is no autosave.
- A Draft in SAVING cannot be discarded or swept underneath the writer.
- Every state-changing callback re-resolves the actor and checks current permissions. A Web cookie or clickable chat component is never authorization.
- Loss of edit permission prevents mutation and Apply. It does not authorize another actor to take ownership of the Draft.
- A stale confirmation, wrong owner, expired token or replay is rejected.

### 4.5 No-op and operation history

A no-op operation must not increment revision or create a semantic diff. The operation history is for current-Draft change summaries and tests only. It is not durable, not an audit log and not a promise of Undo/Rebase in M13F.

Automatic rebase and text merge are out of scope. If the disk fingerprint differs from the base fingerprint, refuse Apply and require the operator to refresh/reopen and deliberately repeat the edit.

## 5. Immutable snapshots and the adapter contract

### 5.1 Snapshot content

Every read surface must be generated from the actor's effective Draft when one exists for the requested target; otherwise it may return a read-only live snapshot. Editing must open a Draft before accepting mutations.

A snapshot should carry:

- snapshot/API schema version;
- Draft ID, target kind, source name, definition name and revision;
- Draft state and whether the current revision has blocking errors;
- definition Type/Event and server-computed execution context;
- typed values with their original YAML shape metadata;
- field descriptors and applicability status/reason;
- nested builder data for supported structures;
- unknown and currently inactive fields as preserved read-only data;
- structured diagnostics for the same revision;
- server-derived permissions such as canBrowse/canEdit/canApply;
- provenance classification needed to explain confirmation policy, but not a client-controlled ownership flag.

Do not expose absolute filesystem paths, trusted file identities, internal confirmation secrets or mutable YamlDocument references.

### 5.2 Live view versus Draft view

There must not be separate business methods named “live form” and “draft form” used by different adapters. There is one application read operation:

- if the actor has a Draft for the requested source/definition, use that Draft;
- otherwise return a live snapshot marked read-only/not-open;
- after a mutation, return the authoritative new Draft snapshot and validation for its new revision.

The old EditorBrowser live/draft methods may delegate to the new application service temporarily, but adapter code must not choose one path based on medium.

### 5.3 Adapter result envelope

Every mutation returns one of:

- accepted mutation with new revision, snapshot and diagnostics;
- accepted mutation that remains parser-invalid, with the changed snapshot and diagnostics;
- revision conflict with the current authoritative snapshot;
- explicit target-switch decision required;
- unsupported/unknown field or operation;
- invalid value shape or disallowed operation;
- permission/session/target refusal.

A parser-invalid Draft is not the same as a mutation request rejected for malformed structure. The former stays in the Draft for correction; the latter must leave the Draft untouched.

The Web adapter should serialize this envelope to JSON. The Chat adapter should render it as text/components. Both consume the same semantic result.

## 6. Typed YAML values and the Value Codec

### 6.1 Why the codec is a Core boundary

Current display conversion is lossy: a YAML List can become comma-joined text; a Section/Map can become an empty string; a value submitted by Web can then be stored as though it were the original YAML node.

The new Core must keep three concepts separate:

1. **Stored YAML value** — actual scalar/list/map/section and scalar subtype.
2. **Editor value** — typed, immutable representation sent to an adapter.
3. **Display text** — how a control presents that value.

Display text is never written directly to YAML without the field codec.

### 6.2 Required value kinds

The codec must at least represent:

| Value kind | YAML forms to support | Important rule |
|---|---|---|
| STRING | YAML string/scalar accepted as text | Do not trim or coerce unless the field contract explicitly says so. |
| MULTILINE_TEXT | String or supported line List | Preserve whether storage was a scalar or a list of lines. |
| BOOLEAN | Boolean, and existing parser-accepted textual forms | Encode using the field's documented storage policy; do not serialize arbitrary text as boolean. |
| INTEGER | Whole-number YAML scalar | Do not silently truncate a decimal or numeric string. |
| DECIMAL | Numeric scalar | Preserve numeric type/precision within the library's supported range. |
| DURATION | Existing duration string syntax | Keep duration as text; parsing and range checks stay with the parser. |
| ENUM | Stable YAML string ID | Display labels never replace stored IDs. |
| STRING_LIST | YAML scalar or List where the parser permits both | Keep source shape; changing one item to many requires an explicit list value. |
| MAP / SECTION | Ordered mapping | Preserve nested keys and values; never display “N fields” and write that summary back. |
| ORDERED_LIST | YAML Sequence/List | Preserve element order and List shape. Never encode it as a mapping by inference. |
| ORDERED_MAPPING | YAML Mapping/BoostedYAML Section | Preserve key identity and insertion order. Never encode it as a YAML List merely because the UI presents rows. |
| KEYED_STEP_MAP | Mapping whose entries represent ordered/named steps, including `console_command.to-run` | Preserve string keys and mapping shape; the renderer may project entries to an ordered Step List. |
| CONDITION_TREE | List of one-key maps and nested groups | Preserve exact supported leaf value shapes and nesting semantics. |
| ACTION_STEP | Action or special delay entry | Preserve ordered List shape and distinguish regular action from bare delay. |
| RAW / UNKNOWN | Any node the editor cannot safely model | Preserve read-only; never coerce to String or replace with an empty value. |

Additional scalar metadata should retain null/missing distinction, original scalar category and storage shape where relevant. YAML parser/library subtype details must not be guessed from rendered text.

### 6.3 Value envelope and source-shape policy

The wire representation should be a discriminated value envelope, not plain JavaScript strings. Conceptually it contains:

- semantic kind;
- typed value payload;
- stored shape (scalar/list/map/section/raw);
- scalar category when applicable;
- whether the value is editable by the selected field contract;
- optional display-only text.

The concrete JSON field names may be selected during F2/F3, but the distinctions above are mandatory.

Each Field Descriptor declares one of these storage policies:

- **PRESERVE_SOURCE_SHAPE** — retain scalar versus list/map representation if the user edits the value without explicitly converting it;
- **CANONICAL_SHAPE** — field has one documented canonical representation and conversion is explicit and migration-tested;
- **MULTI_SHAPE** — parser accepts multiple shapes; UI offers a visible shape choice and codec preserves the current shape unless the operator changes it.

Examples:

- **aliases** is currently accepted as a scalar or a List. A chip/list control must not submit a comma-separated String and accidentally create one invalid alias.
- Command and Action message fields that accept a List of lines must preserve line-list storage when that was the original representation. If the user chooses to convert it to a scalar multiline block, that is a visible conversion, not an implicit formatting side effect.
- Trigger **on**, **from**, **to**, **then**, **at** and **days** may be scalar or List according to current parser readers. Do not normalize every single-item List to a scalar without explicit policy.
- **enabled**, **once**, and other booleans must not become strings because a browser input returned text.
- **console_command.to-run** is a mapping-backed numbered step structure. Its UI row array is not its transport/storage type; the codec must encode it as an ordered mapping with the original/assigned keys.

A no-op decode/display/encode cycle must preserve both the semantic YAML value and the intended storage shape.

### 6.4 Recursive structures and unknown nodes

- Nested maps and lists are copied deeply and retain insertion order.
- A decoder that cannot faithfully represent a node returns RAW/UNKNOWN, not an empty string.
- Unsupported YAML constructs, ambiguous aliases, anchors, malformed field shapes, or nodes outside the safe mutation contract are read-only until an explicit, validated repair exists.
- An unrelated edit must retain those nodes.
- A field that is known globally but inactive for the current Type/Event is displayed separately as inactive/preserved. It is not treated as an unknown field and it is not deleted.

## 7. Field descriptors and schema contract

### 7.1 Field descriptor

A shared field descriptor must describe domain data, not an HTML control. At minimum it needs:

- stable field ID and YAML key/path identity;
- value kind and accepted YAML shapes;
- storage-shape policy;
- requiredness and default semantics;
- allowed values/options and their stable IDs;
- constraints/range/length information when these can be shared with the parser;
- help/description and stable display order/group;
- context/applicability rule;
- serialization behavior;
- whether the value is editable, read-only, inactive-but-preserved or raw;
- parser/diagnostic identity for validation mapping.

The adapter may map a value kind to a text box, textarea, select, chips or nested builder. The domain schema must not contain DOM IDs, CSS classes, HTML fragments or Chat components.

### 7.2 Parser and editor agreement

Metadata must be consumed by the parser for mechanical facts it fully describes, such as accepted Type IDs, accepted field keys, or enum vocabulary. This reduces duplicate sources of truth.

Domain-specific rules remain typed Java code. For example:

- validating command parameter DSL;
- enforcing console/backend execution combinations;
- evaluating player versus proxy condition semantics;
- checking cross-trigger chain depth;
- interpreting placeholders and MessageFormat;
- calculating whether an event has a player or proxy execution context.

Do not replace these rules with generic declarative predicates that the runtime cannot execute or test.

### 7.3 Applicability

Applicability is computed on the server from the current Draft, not from a stale live catalog or browser guess.

The server returns for each descriptor:

- applicable / not applicable / unknown context;
- reason and the event/capability/context that caused the decision;
- whether an existing value is inactive but preserved;
- whether mutation is permitted in the current Draft state.

The browser renders that decision. It does not evaluate a free-form predicate string as an authority.

## 8. Registry contracts and domain behavior

### 8.1 RegistrySet

The application should consume one immutable RegistrySet containing:

- Command Type definitions;
- Trigger Event definitions;
- Trigger Field definitions;
- Condition definitions with player/proxy scopes;
- Action Type definitions;
- Action List Slot definitions;
- shared value-kind and option definitions.

This is not a universal parser. Each domain has a typed handler interface and may keep a distinct parser/factory. Registry data must not erase domain boundaries.

### 8.2 CommandTypeRegistry

Each Command Type definition declares:

- stable YAML ID and display order;
- fields read by that Type;
- allowed keys and requiredness;
- editor field metadata and nested-node descriptors;
- typed parser/factory handler;
- capabilities relevant to the editor, such as “owns action list” or “owns numbered console step list”.

Required compatibility:

- Keep the YAML IDs and normalization behavior accepted by CommandType.parse: message_self, message_other_player, broadcast, console_command and sequence.
- Keep common fields read by BaseCommand: command, aliases, permission, sound and enabled.
- Preserve disabled Command behavior: BaseCommand currently short-circuits after enabled=false and does not validate Type-specific fields. The editor must represent an incomplete disabled definition without inventing a valid Type or silently rewriting it.
- Preserve current alias normalization and warnings, command-line parameter DSL, type-specific message behavior, and parser diagnostics.
- Keep specialized typed factories/handlers. Do not turn CommandFactory into a generic map-to-runtime-object engine.

A Type switch changes the active form, not the underlying data. Previously populated fields that no longer apply become inactive/preserved. The operator may explicitly remove them after reviewing the value.

### 8.3 Command parameter DSL

The YAML field **command** is the canonical source for command syntax and embedded parameters such as player or greedy-string parameters.

- The editor may parse it into parameter chips, syntax hints or a preview.
- The editor must write the canonical command string, not a separate parameter array.
- Parser validation of names, brackets, parameter types/order, command-name mismatch and placeholders remains authoritative.
- Changing a parameter changes the command string and creates one Draft mutation.
- The UI must distinguish the registered Command name (the YAML definition key) from the command text prefix; the current parser treats the key as the registration identity.

### 8.4 Nested Command subcommands

The runtime currently supports one level of named child definitions under **subcommands**. The new editor should provide a complete one-level builder for that existing supported shape:

- add, edit, remove, reorder and rename named child definitions;
- use the same Command Type registry and value codec for each child;
- preserve unknown child fields;
- validate the complete parent and children through the real CommandFactory path;
- prevent duplicate child names and invalid names;
- explicitly state that recursive subcommands are not supported by the current parser and are not introduced by M13F.

Subcommand aliases are currently not supported: the parser warns and ignores them. Do not present alias editing as supported for child definitions. Existing alias data must not be silently removed; show it as inactive/preserved or a parser warning until an independent compatibility decision is made.

### 8.5 Numbered console command Step List

The current **console_command.to-run** shape is a Section/mapping of numbered or ordered keys, not a YAML List.

The visual editor may render it as an ordered Step List, but encoding must retain the parser's mapping shape:

- preserve the existing keys and their order for unchanged steps;
- add new steps using unique, deterministic keys that cannot overwrite existing ones;
- reorder by moving mapping entries while preserving each step's contents;
- support edit/remove/add and validation for executes-on, runs-on and command;
- preserve unknown keys within a step;
- retain current enum values and semantic constraints, including console commands not running on backend;
- never serialize this structure as a YAML sequence unless a separate parser migration is explicitly approved.

The exact key-generation strategy for new steps is an implementation detail, but it must be deterministic and covered by round-trip tests.

The Codec contract for this node is explicitly `ORDERED_MAPPING` / `KEYED_STEP_MAP`, not `ORDERED_LIST`. A round-trip test must prove that a Section with numbered keys decodes to the visual Step List and re-encodes to a mapping with the same keys/order and semantically identical step contents. A separate test must prove that no list serialization is emitted.

### 8.6 TriggerEventRegistry

Each Event definition declares:

- stable YAML event ID and display order;
- execution context: PLAYER, PROXY or SELECTABLE_SCOPE;
- capabilities such as INTERVAL, SCHEDULE, SERVER_SWITCH and SCOPE;
- runtime event hook/handler identity;
- fields it enables or excludes;
- whether it can begin a chain and its action execution context;
- any event-specific help/availability note.

Capability metadata must be used by parser/factory behavior as well as UI visibility. A newly declared capability cannot merely reveal a field while TriggerFactory continues to ignore it.

Preserve current event IDs and runtime semantics for join, first_join, server_switch, disconnect, auth_success, interval, schedule and chain. Preserve mixed-event behavior and warnings/errors during the first registry migration. In particular:

- schedule is fixed proxy context;
- interval supports player or proxy scope;
- proxy-wide interval/schedule constraints remain enforced;
- server-switch from/to filtering remains limited to that event capability;
- chain-only triggers retain their current call/chain semantics;
- auth_success availability and first_join/state semantics remain unchanged.

A selected event set must resolve into one explicit execution context before field and Action Slot applicability is calculated. If a combination is contradictory under current parser rules, the editor reports the conflict and does not guess which event wins.

### 8.7 TriggerFieldRegistry

The registry describes all current top-level Trigger fields:

- on, scope, enabled, actions;
- from, to;
- conditions, proxy_conditions;
- once, max_times, cooldown;
- every, start;
- at, days, timezone;
- then;
- on_failure, on_error.

Each field definition declares YAML shape, value kind, required/default behavior, applicability resolver, nested editor kind and diagnostics identity.

The parser still owns the semantic rules. The registry must not weaken existing errors or turn ignored fields into runtime behavior. Existing inactive values are preserved and presented as inactive; the editor does not automatically delete them when Events change.

### 8.8 ConditionRegistry and condition trees

Use one metadata vocabulary with explicit PLAYER and PROXY scopes, but keep the runtime parsers and context handlers separate:

- Player parser/context: server, permission, first_join, auth_method, username, and group operators all/any/not.
- Proxy parser/context: online_players and group operators all/any/not.
- Group operators share tree operations and the implicit top-level AND model.
- Simple condition values may be scalar or list as currently accepted; list means “any of these” for a simple leaf.
- online_players retains exact-number or min/max-map forms.
- Maximum nesting remains the current parser limit of 8 unless a separate runtime change is approved.
- Existing one-key-map YAML structure remains canonical.
- Preserve case normalization, auth-method warnings, regex validation and player/proxy scope errors.

Do not merge ConditionParser and ProxyConditionParser into one runtime function merely to reduce file count. The absence/presence of a player is a real semantic difference.

An unknown condition node or malformed shape that the current ConditionTree cannot represent must remain untouched and visible as unsupported/raw; the builder must not serialize a partial tree over it.

### 8.9 ActionTypeRegistry

Retain the current ActionTypeRegistry pattern and expand its field contract to cover:

- accepted YAML keys (including type and type-specific keys);
- editor fields, requiredness and value kind;
- accepted value shapes and storage policy;
- options, constraints and help;
- action scopes: COMMAND, TRIGGER, PROXY_TRIGGER;
- parser handler;
- text-format/placeholder metadata where it can be shared without duplicating runtime rules.

Current built-in action IDs remain stable: message, broadcast, title, actionbar, bossbar, sound, run_trigger, console_command and player_command.

Important exceptions:

- **delay** is a special bare Step shape, such as delay: 3s. It is not an ordinary registered Action Type with a type field.
- message and broadcast currently accept string or list-of-lines values; other text actions have their own accepted shapes. Preserve those distinctions.
- MessageFormatParser remains the authority for Legacy/Raw/MiniMessage detection/validation introduced by M13E.
- Placeholder availability and proxy/player restrictions remain in typed parser handlers.
- Parser unknown-field checks should derive from registered accepted keys where practical. Do not keep an independent Set.of(...) allow-list in every parser method if the same field contract can express it.
- Do not infer that an action is valid in every slot merely because it exists in ActionTypeRegistry.

### 8.10 ActionListSlot definitions

The initial supported slots are:

| Slot | Owner | Requiredness | Execution context |
|---|---|---|---|
| COMMAND_ACTIONS | Sequence Command | Required by current Sequence parser | Command parameters and player context |
| TRIGGER_ACTIONS | Trigger | Required by current Trigger parser | Player or proxy context resolved from Trigger events/scope |
| TRIGGER_ON_FAILURE | Trigger | Optional | Failure-handler variables plus player/proxy context |
| TRIGGER_ON_ERROR | Trigger | Optional | Error-handler variables plus player/proxy context |

A slot definition includes:

- stable slot ID, owner kind and YAML route;
- required/optional/empty-list semantics;
- ActionTypeRegistry scope resolver;
- whether run_trigger is allowed;
- placeholder/parameter context;
- failure/error context variables where relevant;
- display order/help;
- parser handler or slot-specific parser binding.

All slots use the same list mutation engine: add, edit, duplicate, remove and reorder. Each slot still validates with its correct parser context. Sharing the UI engine does not mean treating on_failure/on_error as identical to the primary actions list.

The current Weditor JSON textarea for failure/error handlers is replaced with the shared Block Editor. Chat uses its guided block commands/prompts. The list is never edited through arbitrary client-supplied YAML routes.

## 9. Typed mutation model and revision protocol

### 9.1 Operations, not raw document paths

The client requests a domain operation, not an arbitrary dotted YAML route. Supported operation families include:

- set/clear a registered field;
- select Command Type or Trigger Events/scope;
- add/edit/remove/reorder/duplicate an Action Step in a named Action List Slot;
- add/edit/remove/reorder a Condition node at a typed tree address;
- add/edit/remove/reorder a numbered console step;
- add/edit/remove/reorder a supported subcommand;
- explicit remove of a known inactive or unknown field when policy permits it.

Every request is resolved against the server-held Draft and the RegistrySet for the specified revision. The server constructs the internal node address. The client cannot select a filesystem path or mutate arbitrary YAML roots.

### 9.2 Typed addresses

Use an internal typed address model rather than relying on visible labels or loosely constructed strings. It must identify:

- source definition;
- field ID;
- optional Action List Slot;
- optional action/step index;
- optional nested condition path;
- optional subcommand name;
- optional nested field ID.

The address is evaluated only against the expected Draft revision. Action and condition indices are one-based in user-facing diagnostics to remain compatible with current Problem routes; internal collection indexing may remain zero-based. The DTO must state which convention it uses.

Stable per-node UUIDs are not required in the first delivery. Revision-bound typed paths are sufficient: a reorder invalidates stale addresses, and the returned snapshot supplies the new locations.

### 9.3 Atomic batch mutation

A form that changes multiple related properties is one logical mutation.

Required algorithm:

1. Verify actor, permissions, Draft ID, target and expected revision.
2. Resolve and validate every requested operation against the same current Draft snapshot.
3. Apply the batch to a detached working copy of the YAML document.
4. Verify structural/value-shape invariants for the resulting tree.
5. If any mutation operation itself is rejected, discard the working copy; the Draft document, revision, operation list and validation state remain unchanged.
6. If the working copy is semantically unchanged, return a no-op with the same revision.
7. Otherwise commit the working copy once, record the batch, increment revision exactly once and return the new snapshot.
8. Run authoritative parser validation for that new revision and attach its diagnostics.

Parser errors do not roll back an accepted edit: the Draft may be temporarily invalid so the user can correct it. A malformed operation or unsupported shape is rejected before changing the Draft.

This corrects the current pattern where multiple EditOps are applied one by one and increment revision separately. The current source demonstrates this in both `TriggerEditor.apply(List<EditOp>)` and `EditorBrowser.applyOps`; `CommandForms.apply` produces a multi-op command form batch consumed by the latter. `DraftSession.edit` currently increments revision per operation. Do not simulate a batch by issuing sequential requests from the UI.

The first Draft Core migration gate is to replace these loops with one batch-commit operation. Tests must cover at least:

- a Trigger event/scope settings save that emits two EditOps but increments revision once;
- a Command whole-form save that emits several EditOps but increments revision once;
- an invalid operation in the middle of a batch leaves the original document, history, revision, validation and tokens untouched;
- a semantic no-op does not increment revision;
- a parser-invalid resulting Draft commits as one revision and remains editable with diagnostics.

### 9.4 Compare-and-set revision protocol

Every mutation and Apply preparation request carries:

- Draft ID;
- expected revision;
- target identity (kind/source/definition);
- typed operation payload.

If the expected revision does not equal the server's current revision, return REVISION_CONFLICT with the current snapshot. Do not try to replay the stale operation automatically.

Every successful mutation returns the new revision. Any validation response is tagged with the revision it validates. The browser/Chat adapter must ignore a response older than the latest revision it has accepted.

For Weditor, also keep a monotonically increasing local request sequence per editor panel. This prevents a slower response to request N from replacing the UI after request N+1 has already rendered. The server revision remains the authority; the local sequence is only a presentation race guard.

### 9.5 Multiple adapters and tabs

Two adapters for the same actor intentionally share a Draft. If both submit from revision 5, only the first accepted mutation may commit revision 6. The other receives a conflict and must refresh/reconcile. Never create separate chat/web replicas of a Draft.

A network retry with an old expected revision cannot apply twice: it is rejected as stale after the first mutation. A dedicated durable idempotency ledger is not required for the first delivery.

## 10. Validation, diagnostics and review

The three early hard gates in §2.1 are prerequisites for the implementation phases: isolated immutable RegistrySet construction, true Draft batch commit and mapping-preserving YAML Value Codec. Later phases must not proceed by temporarily reintroducing static mutable registries, per-EditOp revision increments for logical forms, or sequence serialization for mapping-backed step nodes.


### 10.1 Validation remains authoritative

The Core calls the existing parser path in full configuration context:

- draft source substitutes the corresponding live source;
- all other Commands and Triggers sources remain in context;
- wrapped commands:/triggers: documents are unwrapped using the same DraftRoutes/ConfigManager semantics;
- duplicate names, aliases, trigger chains and cross-file references are checked by the real parser;
- no runtime action is executed and no Velocity state is mutated.

The actual configuration reload remains the final authority after the file has been written.

### 10.2 Diagnostic model

Retain current stable Diagnostic codes and human-readable messages. Extend structured identity to include:

- severity and stable code;
- source file and definition;
- definition kind;
- typed node address;
- Action List Slot, when applicable;
- one-based action/step index or nested condition path;
- original detail text;
- Draft revision that produced the diagnostic.

The existing compatibility fields — field, code, actionIndex, where/detail — remain available while adapters migrate.

A diagnostic that cannot be mapped to a unique node remains unmapped and is rendered verbatim. Never infer a control from message words, labels, or the first matching DOM element.

Diagnostic state is keyed by Draft ID + revision + typed address. A new validation result replaces the state for that revision; it must not clear unrelated errors that remain valid in the same result. Reordering or changing Type/Event triggers a fresh validation, and returned addresses are based on the new structure.

### 10.3 Review and Apply preparation

Review combines:

- semantic change summary from typed operations;
- semantic YAML diff;
- text diff against original source;
- parser errors and newly introduced warnings;
- preserved unknown/inactive fields;
- privileged-action status;
- source provenance and whether additional confirmation is required.

The review does not execute actions or mutate live runtime state.

### 10.4 Warning and error policy

- Parser ERROR blocks Apply.
- Parser WARN remains non-blocking unless an existing runtime rule already treats it otherwise.
- Warnings introduced by the Draft are shown at Review; pre-existing unrelated warnings are filtered using the existing contextual baseline behavior.
- Unknown fields are preserved and reported according to current parser behavior.
- A warning must never be “fixed” by silently deleting its underlying field.

## 11. Apply and persistence boundary

### 11.1 Apply sequence

The application must preserve the current Safe Apply sequence:

1. Re-resolve actor and edit permission.
2. Verify Draft owner, ID, current revision, VALIDATED state and single-use confirmation.
3. Re-check privileged permission using the independent fail-closed privilege inspection.
4. Resolve target through TargetPolicy and the server-side allow-list.
5. Serialize the Draft through the YAML codec and source-patching strategy.
6. Validate the exact bytes that will be written using DraftValidator in the current full configuration context.
7. Check the base file fingerprint/file identity again.
8. Create the pre-write backup through ManagedFileWriter.
9. Write using the existing atomic/safe file mechanism.
10. Reload the actual plugin configuration/runtime.
11. If reload rejects or throws, restore the pre-write bytes and reload the previous state.
12. On success, refresh editor provenance when applicable and close the Draft.
13. Return the authoritative result and recovery-backup reference.

A Web confirmation click is an intent signal, not the privileged confirmation authority. Preserve the existing one-time console/chat confirmation gate for privileged Weditor Apply.

### 11.2 Privileged-action detection

DraftInspector currently detects:

- any console_command;
- player_command with runs-on backend;
- player_command missing runs-on (conservative fail-closed handling).

The new design may make the recognized action metadata derive from the Action Registry, but the security result must remain independent of browser metadata. Missing or unknown execution context must not weaken the gate.

Restore of a historical snapshot follows the same privileged policy. Do not route Restore through a form codec.

### 11.3 YAML source preservation

Keep both the detached YAML document and original raw source text.

- Scalar-only edits may use YamlSourcePatcher to replace only scalar tokens when shape/order are unchanged and the patched parse tree matches the validated Draft.
- Structural edits, multiline changes, aliases/ambiguous source marks or patch verification failure fall back to the existing serializer.
- That serializer can normalize comments, quote style, list indentation and scalar presentation. This limitation must be visible in the semantic/text review; do not promise byte-identical hand-edited files after structural changes.
- A no-op save should retain the original source text and must not rewrite formatting.
- Backup Restore remains byte-exact and bypasses editor form serialization entirely.

The codec is not a source formatter and must not create a second YAML writer.

### 11.4 File operations and hot toggles

Create/rename/delete YAML source file operations remain in DefinitionFileManager and ManagedFileWriter, outside field-schema mutation. They continue to use:

- server-resolved paths;
- source provenance and manual/default confirmation rules;
- file fingerprints;
- backup history migration/protection behavior;
- no-default-seed marker logic;
- writer serialization and rollback.

The existing immediate Enable/Disable hot toggle remains a narrow, explicit exception. It changes only the enabled flag through a safe writer/reload path, is refused while any Draft targets the same source, and must not be generalized into arbitrary immediate field writes.
A definition with a privileged action is never switched this way, in either direction: the switch opens the same
one-field change as a Draft and asks for the console confirmation (Weditor: the one-time apply code; chat: the second
confirmation).

## 12. API and UI adapter requirements

### 12.1 Chat adapter

Chat maps command/prompt intent to typed Core operations. It may provide suggestions, concise previews, pagination and clickable controls. Every click callback re-resolves actor and permissions and includes Draft ID/revision. Render administrator-provided YAML strings as literal text; do not parse them as MiniMessage or allow them to forge click events.

### 12.2 Weditor adapter

WebServer remains an authenticated adapter. It must:

- resolve the current actor from WebSessions on every request;
- re-check permissions every time;
- validate CSRF/origin/rate/body-size rules already in place;
- accept typed operations and expected revision;
- never accept arbitrary filesystem paths or trust client-supplied provenance/capability/confirmed privilege flags;
- return the canonical Core snapshot and diagnostics;
- preserve unsaved local text input during rerender when the user has edited it, and clearly distinguish local unsaved input from committed Draft data;
- discard stale/out-of-order responses rather than rendering them over newer state.

WebViews becomes a pure mapping layer from Core snapshots/results to JSON. app.js becomes a metadata-driven renderer and state reconciler; it must not own lists of supported Command Types, Trigger Events, fields, Conditions, Action Types or YAML coercion rules.

### 12.3 UI parity contract

Parity means the same supported domain operations and resulting canonical Draft tree, not identical controls.

Every operation in the approved parity matrix must be reachable from both adapters. If a structure is intentionally read-only in the first release, it must be marked as such in both adapters and its YAML must remain preserved.

## 13. Compatibility boundaries with existing systems

M13F is an Editor Core refactor, not a file-format migration. The following systems remain outside the new Core's ownership.

| System | Contract to preserve |
|---|---|
| M12 Backup Browser / Restore | Opaque IDs, snapshot naming, path allow-list, exact bytes, preview, token-bound review/confirm, retention protection, recovery backup, stale detection, validator/writer/reload/rollback. Historical data must still be parsed by the authoritative runtime. |
| ManagedFileWriter | One serialized writer; fingerprint and identity checks; exact-byte validation; backup/retention; safe/atomic write; reload acceptance; rollback and recovery. No second writer. |
| DraftInspector | Fail-closed privileged-action recognition for console_command and backend/incomplete player_command. A registry/UI refactor cannot weaken it. |
| EditorSourceRegistry | Preserve v2 source UUID, SHA-256 and filesystem identity checks; old v1 name-only provenance remains fail-closed/manual; never infer ownership from underscore filenames. |
| DefinitionFileManager | Server-resolved create/rename/delete; backup history and .keep-marker migration; manual/default confirmation; no-default-seed marker behavior. |
| M13 Configs | Keep Weditor-only ConfigDraft, approved scalar patcher and allow-list. editor.web.* remains read-only. Configs does not use Command/Trigger field registries. |
| .internal/state.json | Do not rewrite, back up, reset or migrate it from the Editor Core. Preserve v1-to-v2 read/migration and v2 per-player trigger counters. Trigger counters are keyed by trigger name; renaming a Trigger starts new counters as current behavior. |
| Legacy configuration | Keep commands.yml startup migration, root and commands:/triggers: wrapper forms, .yml and .yaml files, and existing settings.useLegacyColours tolerance/deprecation. No implicit rewrite of user files. |
| M13E message formatting | Preserve per-message Legacy/Raw/MiniMessage detection and MessageFormatParser validation. Do not reintroduce a global format switch or duplicate a competing browser heuristic. |

### 13.1 Explicit compatibility invariants

- Existing serialized Type/Event/Condition/Action IDs remain stable. Internal Java renames require explicit tested aliases; never silently rewrite user YAML.
- Existing scalar/list/map storage forms remain accepted according to the real parsers.
- Existing disabled definition behavior remains intact.
- Existing unknown and inactive fields survive unrelated edits and Type/Event changes.
- M12 restores raw snapshot bytes; the Core never decodes and re-encodes a backup as a form DTO.
- Opening, viewing, previewing, switching adapter, or discarding a Draft must not mutate backup files, source provenance or runtime player state.
- A parser behavior change that rejects a historical valid snapshot is a separately reviewed compatibility change, not an accidental consequence of metadata migration.

## 14. Failure and conflict behavior

| Condition | Required behavior |
|---|---|
| No active Draft | Read may return live read-only snapshot; mutation returns SESSION_REQUIRED or opens through an explicit edit workflow. |
| Different target while Draft exists | Return DRAFT_SWITCH_REQUIRED; do not discard or replace it. |
| Wrong actor or permission revoked | Refuse; no mutation. |
| Stale Draft revision | Return REVISION_CONFLICT and current snapshot. |
| Stale disk fingerprint/file identity | Refuse Apply; preserve Draft for deliberate refresh/reopen. No automatic merge. |
| Structural mutation payload invalid | Reject atomically; Draft and revision unchanged. |
| Parser errors after accepted mutation | Keep Draft and return diagnostics; Apply remains blocked. |
| Unknown or inactive field | Preserve; render read-only/inactive unless explicit removal is supported. |
| Unknown Type/Event/Action/Condition | Do not silently reinterpret; preserve YAML and report parser diagnostic. |
| Unsupported YAML shape | Show raw/preserved state; disable destructive builder operation. |
| Timeout/disconnect | Discard non-saving Draft; no autosave. |
| Apply write/reload failure | ManagedFileWriter restores old bytes and last-known-good runtime; Draft returns editable where the current service contract allows. |
| Backup snapshot stale/unreadable/invalid | BackupService refuses Restore; current file and active configuration remain unchanged. |
| Old Web response arrives late | Ignore it if its request sequence or revision is older than the currently rendered state. |

Error codes and concrete DTO field names may be selected in F2, but these outcomes must be represented explicitly; adapters must not infer them from error-message text.

## 15. Implementation sequence and architectural gates

Implementation order follows the dependency graph, not the visual page order.

### F1 — Baseline and inventory

Deliver:
- exact source-to-surface matrix for Command, Trigger, Condition, Action, handlers, nested nodes and persistence boundaries;
- reproducer tests for live-vs-Draft divergence, value-shape loss, target switch, multi-operation revision behavior and stale Web writes;
- golden fixtures from shipped default resources and representative hand-authored configurations;
- exact baseline for regression shell/PowerShell, Maven and available browser/proxy checks.

Gate: no implementation begins while any Core-owned mutation path or parser/runtime consumer remains unaccounted for.

### F2 — Draft application boundary and lifecycle

Deliver:
- single application service and adapter contract;
- immutable snapshot/result records;
- Draft ID + expected revision;
- explicit target-switch behavior;
- atomic batch mutation;
- stale response/conflict handling;
- Chat and Web parity tests over the same actor session.

Gate: Chat mutation is visible in Weditor without reopening; Weditor mutation is visible in Chat; stale requests never overwrite a newer revision; opening another target cannot silently lose work.

### F3 — Value codec and field contract

Deliver:
- typed value envelopes and loss-aware YAML codec;
- field descriptor and storage-shape policies;
- preservation of scalar/list/map/raw structures;
- semantic and shape round-trip tests;
- migration of Command Form and Action Block form transport from strings to typed values.

Gate: every field shape used by shipped configuration has a no-op round-trip test; no known supported value is flattened or silently coerced.

### F4 — Command domain

Deliver:
- CommandTypeRegistry and parser/factory agreement;
- common/type-specific field metadata;
- command DSL parameter presentation;
- one-level subcommand builder;
- mapping-backed console_command Step List;
- inactive-field preservation and explicit removal.

Gate: all current Command Types, disabled definitions, aliases and nested shapes retain existing runtime behavior and round-trip.

### F5 — Trigger Event and top-level field domain

Deliver:
- TriggerEventRegistry and runtime capability agreement;
- TriggerFieldRegistry;
- server-computed execution context/applicability;
- parser migration away from duplicate known-field and event-ID capability checks where safe.

Gate: every existing Event combination has parser/runtime/editor parity tests; capability metadata cannot enable a parser-ignored field.

### F6 — Condition domain

Deliver:
- ConditionRegistry with PLAYER/PROXY scope;
- shared condition-tree operation model;
- typed leaf value codec and group operations;
- removal of duplicate browser condition switches where registry metadata is sufficient.

Gate: nested all/any/not, leaf scalar/list/map values, depth limits, unknown nodes and proxy/player restrictions match the existing parsers.

### F7 — Action Registry and Action List Slots

Deliver:
- complete Action Type field contracts and parser unknown-field checks;
- special DelayStep contract;
- ActionListSlot definitions for all four initial slots;
- shared Block Editor and operations in both adapters;
- slot-specific placeholder, proxy/player and failure/error validation.

Gate: every slot offers only actions the real parser accepts; each slot's execution context and placeholders remain correct.

### F8 — Full parity and interaction behavior

Deliver:
- reviewed parity matrix;
- dirty input preservation;
- explicit multi-field changes;
- nested builders;
- inactive/unknown field display;
- field focus/diagnostics;
- revision and conflict UI behavior.

Gate: equivalent Chat/Web operation sequences produce equivalent canonical Draft trees; no unsupported item appears editable in one adapter only.

### F9 — Integration and acceptance

Run on the exact integration commit:
- all shell regression checks;
- PowerShell regression checks;
- Maven build/test/package;
- parser/registry drift suites;
- legacy YAML and Backup restore fixtures;
- source provenance / writer / Configs / state migration compatibility checks;
- real-browser behavior and accessibility;
- real Velocity proxy runtime and safe Apply/rollback tests for changed parser/runtime paths.

Report automated, browser and proxy verification separately. No phase is accepted solely because UI metadata or a registry exists.

## 16. Required test matrix

| Area | Minimum fixtures and assertions |
|---|---|
| Draft lifecycle | Open, same-target reuse, target switch decision, disconnect, timeout, permission loss, save in progress, one Draft shared across Chat/Web |
| Concurrency | Two adapters at same revision; two actors on same source; stale mutation; stale review; out-of-order response; no lost update |
| Batch mutation | Multiple related fields in one revision; failure midway leaves Draft untouched; no-op leaves revision unchanged |
| Values | String, multiline, bool, integer, decimal, duration, enum, scalar/list variants, nested map/section, null/missing, unknown/raw |
| Command | Every shipped Type; disabled incomplete Command; parameter DSL; alias scalar/list; list-valued message; type switch preserving inactive keys |
| Subcommands | Add/edit/remove/reorder one level; invalid/duplicate child; unsupported aliases; no recursive child support |
| Console steps | Mapping-backed ordered keys; key collision; add/edit/remove/move; executes-on/runs-on combinations; unknown step fields preserved |
| Trigger | Every event ID; mixed event sets; selectable/fixed execution context; interval/schedule/switch capability; start/at/days/timezone; from/to; once/cooldown/max_times/then |
| Conditions | Player and proxy scopes; every leaf; all/any/not; scalar/list/map shape; malformed one-key map; unknown leaf; max depth |
| Actions | Every Action Type; scope restrictions; special DelayStep; message format/placeholder behavior; unknown field preservation |
| Action List Slots | Command actions, Trigger actions, on_failure, on_error; empty/missing rules; placeholder sets; proxy/player type scope; add/edit/reorder/remove |
| Diagnostics | Stable code; exact typed address; one-based compatibility indices; two simultaneous errors; unmapped message; address after reorder; stale validation ignored |
| Source preservation | No-op unchanged; scalar patch preserves comments/quotes/line endings; structural fallback text diff; patch verification failure |
| Apply safety | Permission, privileged confirmation, source policy, exact-byte validation, fingerprint/file identity, backup, atomic write, reload rejection, rollback |
| Backup | M12a–M12d, byte-exact CRLF/comments/unknown fields, wrappers, every legacy Type/Event/Action fixture, privileged restore refusal |
| Existing systems | EditorSourceRegistry v1 fail-closed/v2, DefinitionFileManager rename/delete/protected history, ConfigDraft scalar patch, commands.yml migration, state v1-to-v2 and counter continuity |
| Runtime parity | Same accepted YAML produces same Command/Trigger/Action model and behavior before/after registry migration on a real proxy |

Golden fixtures must include both shipped resources, plus hand-authored root and wrapped source files. Include both .yml and .yaml. Include unknown and inactive fields in fixtures, not only clean examples.

## 17. Explicit non-goals and deferred decisions

The following are intentionally not part of this architecture baseline:

- multiple simultaneous Drafts per actor;
- persistent Draft recovery after restart;
- collaborative editing or automatic merge between actors;
- automatic rebase, arbitrary text merge, durable undo or full operation audit history;
- arbitrary YAML editor or filesystem browser;
- editing .internal/state.json or editor provenance manifests;
- backup scheduling, cloud storage or whole-data-directory restore;
- changing YAML Type/Event/Condition/Action IDs or introducing a file-format migration;
- a third-party dynamic Type/Condition plugin system;
- merging player and proxy runtime condition contexts;
- converting mapping-backed console steps into a YAML list;
- recursively nested subcommands beyond the current one-level parser support;
- replacing the existing writer, BackupService or ConfigDraft architecture;
- redesigning Weditor visual style or forcing Chat to imitate browser controls.

Any request to add one of these items requires a separate scope and compatibility decision.

## 18. Two-pass architecture review

The design was checked twice against the source and against its own dependency/implementation order. These are design reviews, not runtime test results.

### Pass 1 — Source-to-contract completeness

| Source area inspected | Contract explicitly covered |
|---|---|
| DraftSession / DraftSessionManager / EditOp | Source-level document, one actor Draft, explicit switching, atomic batch, one revision, timeout, disconnect, stale requests |
| EditorService / DraftValidator / DraftRoutes / DraftDocuments | Real parser authority, whole-config context, wrapper handling, safe exact-byte validation |
| CommandType / BaseCommand / CommandFactory / CommandValidator / ConsoleCommandType | Stable Type IDs, disabled definitions, common fields, alias/list values, parameter DSL, subcommands and numbered steps |
| TriggerType / TriggerFactory / TriggerSchema / TriggerEditor | Event IDs, capability/context rules, fields, combined events, schedule/interval/switch, player/proxy restrictions |
| ConditionParser / ProxyConditionParser / ConditionTree | Separate contexts, shared groups, node/value shapes, depth and malformed-node preservation |
| ActionTypeRegistry / ActionParser / ActionLists | Scope, accepted keys, special DelayStep, message format, placeholder semantics, all four Action List slots |
| WebServer / WebViews / app.js / EditorCommand | One Core result contract, typed DTOs, actor identity, revision concurrency, dirty input and safe rendering |
| Diagnostic / EditorFeedback | Stable code and address, no prose guessing, old DTO compatibility |
| YamlSourcePatcher / ManagedFileWriter / TargetPolicy / EditorSourceRegistry / DefinitionFileManager | Text-preservation limits, source policy, write protocol, backup and provenance compatibility |
| BackupService / M12 checks | Byte-exact restore, parser coupling, privilege gate, stale and rollback |
| ConfigDraft / ConfigManager / JsonStateStore / M13E | Separate Configs policy, legacy migration, wrappers, state counters and message-format behavior |

### Pass 2 — Consistency and redesign-risk review

The following potential contradictions were checked and resolved in this design:

1. **One Draft versus two interfaces:** both use the same actor UUID and revision; no separate Chat/Web draft model.
2. **Whole-file persistence versus per-definition UI:** the YAML document and Apply target remain source-file scoped; selected definition is an editing projection.
3. **Typed display versus source fidelity:** codec carries source shape and raw nodes; display text is never the serialization contract.
4. **Registry versus parser authority:** registry drives shared mechanical metadata and handler routing; typed parser/runtime logic remains authoritative.
5. **Capability metadata versus real Trigger behavior:** context and capability are consumed by parser/factory as well as UI; current event combination semantics are frozen by regression tests.
6. **Shared Action List UI versus different slot semantics:** one mutation engine, explicit per-slot rules for scope, placeholders, requiredness and run_trigger.
7. **Unknown/inactive preservation versus Type switching:** switches never perform implicit field deletion; explicit remove is separate.
8. **Batch edit versus revision state:** one logical transaction commits once or not at all.
9. **Concurrency versus one active Draft:** shared actor session uses compare-and-set revisions; independent actors conflict by file fingerprint.
10. **Core refactor versus existing persistence:** ManagedFileWriter, BackupService, Configs, provenance and runtime state remain outside the Core refactor.
11. **Nested editor completeness versus parser support:** to-run remains mapping-backed; subcommands are one level only; condition trees respect existing parser depth.
12. **Feature parity versus UI identity:** both adapters expose the same approved operations and result semantics, not the same visual layout.
13. **Source formatting versus semantic correctness:** scalar patch and structural serializer fallback are distinct and visible in review.
14. **Implementation order versus registry dependency:** Draft/codec contracts are fixed before domain registries; adapters migrate only after the application contract stabilizes.

### Review outcome

The architecture has explicit decisions for the current known data paths and high-risk boundaries. No production implementation should begin until F1 confirms the inventory against the exact branch head and turns each source-derived assumption into a focused reproducer or compatibility fixture.

A new issue discovered during F1 is not automatically absorbed into an existing phase. Record it, determine whether it changes a locked contract, and either add a bounded work item or obtain an explicit design decision first.

## 19. Architecture acceptance gate

Before F2 implementation is considered ready, reviewers must be able to answer **yes** to all of these:

- Is there exactly one authoritative Draft per actor and one source document per Draft?
- Can both adapters read the same immutable snapshot and mutate only with an expected revision?
- Are batch operations atomic and revision changes deterministic?
- Can every currently supported YAML value shape survive a no-op codec round-trip?
- Are unknown, inactive, malformed and unsupported nodes preserved without silent coercion or deletion?
- Does each Command Type, Trigger Event, Condition, Action Type and Action List Slot have one shared definition consumed by the relevant parser and adapters?
- Are genuinely domain-specific rules still implemented in typed runtime handlers?
- Are all current nested data shapes represented according to what the parser actually accepts?
- Do diagnostics identify exact fields/nodes without parsing prose?
- Does Apply still use the same privilege, source-provenance, fingerprint, backup, write, reload and rollback guarantees?
- Are M12 Backup/Restore, M13 Configs, editor provenance, state.json and legacy YAML migration outside the refactor's mutation scope?
- Is every non-goal explicit enough that the implementation cannot accidentally promise it?

If any answer is no, architecture review is not complete. Do not compensate with a broad abstraction or defer the missing contract to UI implementation.
