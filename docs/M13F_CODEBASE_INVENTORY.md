# M13F — Codebase Inventory & Rebuild Reference

**Status:** Source inventory for the pre-implementation M13F branch.  
**Branch:** feature/m13f-editor-core-unification  
**Inspected revision:** d9d912b27878c72e8c827bab2349735b387df29c  
**Related design:** [M13F Editor Core — Architecture and Domain Design](M13F_EDITOR_CORE_DESIGN.md)  
**Related scope:** [M13F Editor Core Unification](M13F_EDITOR_CORE_UNIFICATION_SCOPE.md)

> This document records what the existing source files do and how they should be treated during a Module-first rebuild. It is not a target package tree and does not claim that implementation has started. Reusable behavior may move behind new interfaces; retaining behavior does not require retaining the old package, API or coupling.

## 1. How to use this inventory

The fork has accumulated significantly more behavior than the upstream author's original structure anticipated. The old folders are therefore a map of existing functionality, not a blueprint for the new architecture.

- **KEEP / WRAP:** coherent, valuable behavior; retain behind a clean interface.
- **REFACTOR:** preserve behavior but split responsibilities or remove coupling.
- **MODULE CANDIDATE:** type-specific behavior and metadata should be owned by a registered domain module.
- **ADAPTER:** protocol/UI-specific translation; it must not own domain rules.
- **PROTECT:** safety, persistence, state or compatibility boundary; do not casually rewrite.
- **REASSESS:** coupled, duplicated or incomplete implementation; audit before retaining.

Do not delete a legacy class until its behavior, callers, YAML compatibility, security requirements and regression coverage have a new owner.

### Three early rebuild hazards

1. **Static mutable registry:** `ActionTypeRegistry` currently uses a static mutable Type map with `register/unregister/reset`. Do not copy this pattern. Construct one immutable `RegistrySet` at bootstrap and inject it through constructors; tests get isolated instances.
2. **Non-atomic form batches:** `DraftSession.edit` increments revision per EditOp. `TriggerEditor.apply(List<EditOp>)` and `EditorBrowser.applyOps` loop over edits; `CommandForms.apply` returns a multi-op batch consumed by that loop. One logical form submission can therefore increment revision several times. Replace the loops with one detached-working-copy batch commit.
3. **Mapping-backed numbered steps:** `console_command.to-run` is a BoostedYAML `Section` (ordered mapping), not a YAML List. A UI may render an ordered Step List, but the Codec must re-encode a mapping with the original/assigned keys.

These are hard implementation gates, not optional refactors. The detailed contract and tests are in §2.1, §3.4, §6.2, §8.5 and §9.3 of the [Editor Core Design](M13F_EDITOR_CORE_DESIGN.md).

## 2. Source tree overview

The inspected production tree contains **115 Java files** under src/main/java/com/bachcter/velocityconduit.

| Folder | Java files | Responsibility |
|---|---:|---|
| velocityconduit/ | 5 | Plugin bootstrap and orchestration |
| actions/ | 19 | Runtime action contracts, parser, sequence and concrete actions |
| commands/ | 4 | Command entry points and Chat/Weditor lifecycle commands |
| configs/ | 1 | Plugin settings and multi-file YAML source loading |
| editor/ | 35 | Draft lifecycle, editing, validation, Apply, backup and previews |
| editor/schema/ | 4 | Existing editor field/node metadata |
| integration/ | 1 | Optional external plugin bridge |
| state/ | 3 | Durable player and trigger state |
| triggers/ | 16 | Trigger runtime, event dispatch, conditions and chains |
| types/ | 5 | Command runtime model and parser |
| types/commands/ | 5 | Concrete Command Type implementations |
| util/ | 9 | Validation, diagnostics, formatting and shared helpers |
| web/ | 8 | Weditor HTTP/API, sessions and security |

## 3. Package inventory

### 3.1 Root package — plugin bootstrap and orchestration

Path: src/main/java/com/bachcter/velocityconduit/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| VelocityConduit.java | Velocity plugin entry point and current composition root. Creates ConfigManager, StateStore, TriggerManager, CommandsManager, EditorService, EditorBrowser and WebServer; registers event listeners/commands and schedules recurring tasks. | **REFACTOR.** Keep lifecycle/bootstrap responsibility, but move most concrete wiring to a dedicated composition/bootstrap layer. Register the immutable ModuleRegistry/RegistrySet here. Reduce static singleton access. |
| CommandsManager.java | Coordinates command and trigger loading together, parsing, validation, accepted reload application and Brigadier command registration. Keeps the previous live runtime when a reload is rejected. | **REFACTOR.** Preserve atomic reload semantics. Split source orchestration from domain-specific parsing/registration. |
| DebugLog.java | Runtime-only debug enable flag and logging sink. Disabled by default and not persisted. | **KEEP / WRAP.** Small coherent service; inject sink. |
| InternalFiles.java | Resolves bookkeeping files under .internal and migrates legacy files from the data root. | **PROTECT.** Preserve path and migration semantics. This is infrastructure, not a domain module registry. |
| LoadReport.java | Immutable result of one load/reload: applied flag, loaded/trigger counts, disabled/skipped counts, files and Problems. | **KEEP.** Reusable load result contract. |

### 3.2 actions/ — Action runtime domain

Path: src/main/java/com/bachcter/velocityconduit/actions/

This is a high-value reusable domain. Typed Commands and Triggers share the Action contract and execute through ExecutionContext.

| File | Current responsibility | Rebuild direction |
|---|---|---|
| Action.java | Minimal runtime contract for one unit of work executed with ExecutionContext. | **KEEP.** Core runtime abstraction. |
| OutcomeAction.java | Action extension that returns an asynchronous CompletionStage of ActionOutcome. | **KEEP.** Preserve asynchronous result support. |
| ActionOutcome.java | SUCCESS / FAILURE / ERROR result model with message and error. | **KEEP.** Stable outcome contract. |
| ExecutionContext.java | Runtime facts/services for an action: player (nullable for proxy scope), argument/placeholder resolution and optional trigger-chain link. | **KEEP / REFACTOR.** Preserve context semantics; gradually replace global lookups with injected runtime services. |
| ActionSequence.java | Ordered Action/Delay runner. Schedules continuation after delays and routes asynchronous failures/errors to callbacks. | **KEEP.** Proven execution engine. Delay is a special step shape, not a normal registered Action Type. |
| ActionParser.java | Parses YAML Action entries, validates fields, ranges, placeholders and scope, then creates runtime Actions. It still contains type-specific parse methods and accepted-field lists. | **MODULE CANDIDATE / REFACTOR.** Generic parsing orchestration may remain, but each Action module should own its descriptor, typed parser and runtime construction. |
| ActionTypeRegistry.java | Current registry for Action IDs, allowed scopes, field metadata and typed parse Handler. Internally it has a static mutable `TYPES` map and public register/unregister/reset methods; ActionSchema derives options from it. | **MODULE CANDIDATE.** Useful registry prototype only. Replace its production static state with an immutable RegistrySet built once and constructor-injected into parser/schema consumers. Test fixtures must create isolated registries instead of relying on global reset. |
| ChainLink.java | Narrow interface allowing an Action to ask whether a trigger chain is aborted and request a trigger call without depending on TriggerManager. | **KEEP.** Good dependency inversion seam. |
| ChainSettings.java | Immutable chain depth/run/retry limits and defaults. | **KEEP.** Reusable domain value object. |
| CommandAction.java | Executes console/player proxy/backend commands from triggers and determines action outcome semantics. | **KEEP.** Runtime implementation; parsing and metadata move into its Action module. |
| ConsoleStepsAction.java | Executes already-validated numbered ConsoleCommandType steps. | **KEEP / REASSESS.** Preserve behavior; this belongs to the special Console Command Type workflow, not necessarily generic Action Type registration. |
| BroadcastAction.java | Broadcasts formatted text, respecting optional view permission. | **KEEP.** Concrete Action implementation. |
| MessageSelfAction.java | Sends formatted text to the executing player. | **KEEP.** Concrete Action implementation. |
| MessageOtherPlayerAction.java | Sends formatted text to a target player selected by command parameter. | **KEEP.** Concrete Action implementation. |
| ActionBarAction.java | Sends an Adventure action-bar message. | **KEEP.** Concrete Action implementation. |
| TitleAction.java | Sends title/subtitle with timing configuration. | **KEEP.** Concrete Action implementation. |
| BossBarAction.java | Shows a timed boss bar and schedules its removal. | **KEEP.** Preserve scheduler and player lifecycle behavior. |
| SoundAction.java | Plays a configured sound to the executing player. | **KEEP.** Concrete Action implementation. |
| RunTriggerAction.java | Calls another Trigger through ChainLink; invalid outside a trigger chain. | **KEEP.** Runtime implementation; descriptor/parser belong to its Action module. |

**Current limitation:** ActionTypeRegistry is more modular than CommandFactory, but not yet a complete Module System. ActionParser still owns type-specific parsing and field knowledge. A new Action should register its own ID, descriptor, parser and runtime factory; shared ActionSequence execution remains generic.

### 3.3 types/ and types/commands/ — Command domain

Paths: src/main/java/com/bachcter/velocityconduit/types/ and types/commands/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| BaseCommand.java | Common command data and behavior: name, aliases, permission, enabled state, parameters, common parsing and Brigadier execution. | **REFACTOR.** Preserve common invocation semantics; separate definition model, runtime handler and platform registration where needed. |
| CommandFactory.java | Central switch that parses a Command section and creates Broadcast, MessageSelf, MessageOtherPlayer, Sequence or Console runtime objects. | **MODULE CANDIDATE / REFACTOR.** Main Command Type extensibility bottleneck. Move type-specific descriptor/parser/factory to registered CommandType modules. |
| CommandType.java | Closed enum/type identifier for supported Command Types. | **MODULE CANDIDATE.** Replace as the primary extension point with stable IDs and CommandTypeRegistry. Preserve old IDs/aliases through compatibility tests. |
| CommandParameter.java | Parses parameter declarations, validates supported argument types and builds/reads Brigadier arguments. | **KEEP / REFACTOR.** Reusable argument model; Brigadier details should stay in the Velocity command adapter boundary. |
| ConsoleCommandType.java | Parses numbered `to-run` entries from a BoostedYAML `Section` by iterating its mapping keys; each value is a step Section with executes-on, runs-on and command. It is not a YAML List. | **MODULE CANDIDATE.** Preserve the ordered mapping and its keys. Model a Step List only as a UI projection; the Codec must encode a mapping/Section, never a Sequence/List. |
| commands/BroadcastCommand.java | Runtime Command implementation for broadcast text and view permission. | **KEEP.** |
| commands/ConsoleCommand.java | Runtime Command implementation that executes parsed ConsoleStepsAction. | **KEEP.** Preserve proxy/backend restrictions. |
| commands/MessageSelfCommand.java | Runtime Command implementation for sending text to the invoking player. | **KEEP.** |
| commands/MessageOtherPlayerCommand.java | Runtime Command implementation for messaging another player. | **KEEP.** |
| commands/SequenceCommand.java | Runtime Command implementation that executes an ordered ActionSequence. | **KEEP.** Reuse common Action List capabilities. |

**Important split today:** CommandType, CommandFactory and editor/schema/CommandSchema independently know about the type set. The new CommandTypeModule should own the stable ID, descriptor, type-specific parser and runtime factory. Shared Command fields should be defined once in the Command domain.

### 3.4 triggers/ — Trigger runtime domain

Path: src/main/java/com/bachcter/velocityconduit/triggers/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| Trigger.java | Immutable validated Trigger runtime object: events, server filters, conditions, limits, actions, interval/schedule, failure/error handlers. | **KEEP / REFACTOR.** Preserve runtime semantics; consider composing capability-specific settings instead of growing a flat record. |
| TriggerType.java | Closed event enum with stable IDs, execution contexts and capabilities such as interval/schedule/server-switch/scope. | **MODULE CANDIDATE.** Replace closed registration with TriggerEvent modules. Preserve IDs and player/proxy context semantics. |
| TriggerFactory.java | Parses Trigger YAML, event vocabulary, fields, conditions, actions, schedules, interval/cooldown limits and chain settings. Contains event-specific checks and known-field lists. | **MODULE CANDIDATE / REFACTOR.** Split generic Trigger composition from event-specific modules that contribute fields, capabilities and parser behavior. |
| TriggerManager.java | Owns live TriggerSet and handles event dispatch, interval/schedule ticking, cooldown/max-times, auth handoff, chain calls and retries. | **KEEP / REFACTOR CAREFULLY.** High-value runtime behavior with many edge cases. Preserve via regression tests while separating event-specific policy. |
| TriggerSet.java | Immutable loaded Trigger collection indexed by event/name; exposes proxy-wide and player-interval groups and ChainGraph. | **KEEP.** Useful immutable runtime snapshot/index. |
| TriggerListener.java | Thin Velocity event listener forwarding connect/disconnect to TriggerManager. | **KEEP.** Platform event adapter. |
| TriggerSchedule.java | Schedule value model for times, days and timezone. | **KEEP.** May become a Schedule Event module-owned type. |
| Condition.java | Player-condition functional contract and ALWAYS default. | **KEEP.** |
| ConditionContext.java | Player facts available to conditions: username, server, previous server, first join, permission predicate and auth method. | **KEEP.** Platform-neutral context. |
| ConditionParser.java | Parses player conditions and recursive all/any/not groups into executable conditions. | **MODULE CANDIDATE / REFACTOR.** Register leaf Condition modules while retaining group/tree primitives. |
| ProxyCondition.java | Proxy-wide condition functional contract and ALWAYS default. | **KEEP.** |
| ProxyConditionContext.java | Facts for proxy-wide conditions, currently online player count. | **KEEP.** Keep distinct from player context. |
| ProxyConditionParser.java | Parses proxy-only conditions and all/any/not groups. | **MODULE CANDIDATE / REFACTOR.** Use proxy-scoped Condition modules; do not merge incompatible execution contexts. |
| ChainGraph.java | Immutable graph of then/run_trigger calls; identifies loops/SCCs and calculates chain depth. | **KEEP.** Non-trivial algorithm; preserve dedicated graph tests. |
| ChainRun.java | Thread-safe shared counters/abort state/facts for one event-triggered chain. | **KEEP.** Runtime concurrency primitive. |
| ChainContext.java | One Trigger's position in a chain; implements Action's ChainLink boundary and delegates calls to TriggerManager. | **KEEP.** Useful cross-domain adapter. |

**Critical domain rule:** Player Conditions and Proxy Conditions do not have the same runtime facts or evaluator interfaces. They may share descriptor primitives and tree builders, but must not be forced into one unsafe execution context.

### 3.5 editor/ — current Editor application, domain tools and safety infrastructure

Path: src/main/java/com/bachcter/velocityconduit/editor/

This folder is a historical accumulation, not one coherent target package. It currently mixes Draft lifecycle, application orchestration, domain-specific forms, projections, persistence safety, backup, previews and simulation. Do not move the entire folder wholesale into a new Core.

#### A. Draft lifecycle, mutation and actor contracts

| File | Current responsibility | Rebuild direction |
|---|---|---|
| DraftSession.java | One actor-bound in-memory Draft over a detached whole-source YamlDocument; stores target, source baseline/fingerprint, revision, EditOp history, state and confirmation tokens. Its current `edit(EditOp, now)` applies one operation and increments revision for each call. | **KEEP / REFACTOR.** Valuable foundation. Add immutable typed snapshots and an atomic batch-commit API: a logical form/batch increments revision exactly once, or not at all. |
| DraftSessionManager.java | Thread-safe active-Draft map per actor; opens/finds/touches/disconnects/timeouts Drafts. Current open silently replaces an existing Draft. | **REFACTOR.** Keep locking/lifecycle but require explicit switch Apply/Discard/Stay. Add atomic batch mutation/one revision commit. |
| DraftTarget.java | Identifies Commands/Triggers kind, source file and definition name. | **KEEP / REFACTOR.** Preserve source identity; the source document remains the fingerprint/validation/Apply unit. |
| EditOp.java | Low-level YAML SET/REMOVE/CREATE/MOVE operations using dotted BoostedYAML routes. | **REFACTOR.** Keep mutation primitives but wrap in typed mutation envelopes with Draft ID and expected revision. |
| EditorActor.java | Platform-neutral actor identity and permission interface shared by Chat and Web. | **KEEP.** Good adapter-independent security boundary. |
| EditorPermission.java | Browse/edit/privileged permission nodes and checks. | **KEEP / REFACTOR.** Recheck authorization for every state-changing operation. |
| OperationRegistry.java | Per-actor opaque single-use confirmation tokens bound to actor, Draft, revision and confirmation stage. | **PROTECT / REFACTOR.** Preserve replay/stale token guarantees. This is not a Domain Type Registry. |
| DraftDocuments.java | Loads detached BoostedYAML with settings aligned to ConfigManager. | **KEEP.** Good document factory; formalize behind Value Codec/document service. |
| DraftRoutes.java | Resolves root-level vs wrapped commands:/triggers: definition routes. | **KEEP.** Important YAML compatibility helper. |

#### B. Application facade, browsing and catalogs

| File | Current responsibility | Rebuild direction |
|---|---|---|
| EditorService.java | Orchestrates Draft open/edit/validate/review/save, writer, source registry and backups. Also contains a separate ConfigDraft settings-edit workflow. | **REFACTOR / PROTECT.** Extract Commands/Triggers Editor Application Core. Keep Configs Draft/allow-list/source patching separate from Commands/Triggers Core. |
| EditorBrowser.java | Large platform-neutral facade for listing/detail/forms/action lists/trigger editor/backup/diff/flow/dry-run and sealed View records. | **REASSESS / SPLIT.** Do not keep as the new Core. Split into application use cases, query services and adapter-facing snapshot/DTO models. |
| DefinitionCatalog.java | Read-only index of loaded Command/Trigger definitions for listing, search and name-conflict checks. | **KEEP / REFACTOR.** Preserve catalog behavior, separate from presentation. |
| DefinitionEntry.java | Read-only summary projection of one definition. | **KEEP / REFACTOR.** Not a full typed definition/Draft snapshot. |
| Page.java | Generic immutable pagination result. | **KEEP.** |

#### C. Domain editing and structured node builders

| File | Current responsibility | Rebuild direction |
|---|---|---|
| CommandForms.java | Produces a List of EditOps from CommandSchema/forms; a whole-form save can contain multiple operations. The current EditorBrowser caller applies them one-by-one through applyOps. Type switching also currently removes some known inactive type-specific fields. | **MODULE CANDIDATE / REFACTOR.** Move form contributions into CommandType modules. Route the full form batch through one atomic Draft commit. Preserve inactive fields by default; remove only explicitly. |
| ActionFields.java | Parses Chat text grammar for key=value, quotes, escapes and list syntax into typed values. | **ADAPTER.** Keep as Chat input parser only; Weditor JSON must not depend on this grammar. |
| ActionLists.java | Pure Action List read/add/update/remove/reorder logic; preserves unknown fields and uses ActionTypeRegistry. Some callers still assume fixed route names. | **KEEP / REFACTOR.** Generalize as reusable list mutation engine driven by ActionListSlot metadata (actions, then, on_failure, on_error, sequence actions, etc.). |
| ConditionTree.java | Recursive Leaf/Group condition model with all/any/not operators and YAML round-trip. | **KEEP / REFACTOR.** Strong reusable AST/builder; leaf descriptors should come from Condition modules. |
| TriggerEditor.java | Guided Trigger editor for events, scope, conditions, interval/schedule, action lists, then and failure/error handlers. Its private `apply(List<EditOp>)` loops over `session.edit` for each operation; `setSettings` can therefore change revision more than once even though it validates only after the loop. | **MODULE CANDIDATE / REFACTOR.** Preserve use cases/rules; move Event-specific fields into TriggerEvent modules and generic structures into Core builders. Replace its edit loop with one atomic batch commit. |
| TriggerSchema.java | Trigger editor metadata/applicability rules derived from TriggerType/parsers/factory. | **MODULE CANDIDATE.** Move metadata to TriggerEvent and Condition module descriptors; avoid a second central schema. |
| schema/ActionSchema.java | Derives Action types/scopes/fields from ActionTypeRegistry; models delay specially. | **MODULE CANDIDATE.** Retain generic descriptor primitives; Action modules own type metadata. |
| schema/CommandSchema.java | Hardcoded Command Type list, common fields and type-specific fields. | **MODULE CANDIDATE.** Remove duplicate type catalog; type-specific fields move to CommandType modules. |
| schema/FieldSpec.java | Minimal key/required/help field descriptor. | **REFACTOR.** Extend to typed FieldDescriptor: value kind, YAML shape, defaults, constraints, applicability and preservation policy. |
| schema/NodeSpec.java | Ordered descriptor for node ID and fields. | **KEEP / REFACTOR.** Useful seed, but needs nested nodes, capabilities and slot metadata. |

#### D. Projections, feedback and diagnostics

| File | Current responsibility | Rebuild direction |
|---|---|---|
| DraftDiff.java | Semantic path-based diff between initial Draft and current Draft; ignores formatting-only changes. | **KEEP / REFACTOR.** Useful projection over typed snapshots; distinct from source-format patching. |
| FlowPreview.java | Read-only Trigger/chain flow projection for Chat/Web. | **KEEP / REFACTOR.** Return neutral projection data to both adapters. |
| EditorFeedback.java | Converts Problems into validation rows carrying file/definition/route/field/code/action index. | **KEEP / REFACTOR.** Preserve structured identity; don't bind the core diagnostic model to a specific UI layout. |
| DraftInspector.java | Inspects target definition for console/backend privileged actions, including ambiguous runs-on, to require additional authorization/confirmation. | **PROTECT.** Keep fail-closed behavior. Prefer a typed security evaluator over fragile YAML walking. |

#### E. Validation and non-executing analysis

| File | Current responsibility | Rebuild direction |
|---|---|---|
| DraftValidator.java | Validates one Draft in the context of all live Command/Trigger source files through actual parsers/loaders. | **KEEP / REFACTOR.** Critical runtime-authority guarantee. Core should orchestrate registered parsers but not replace their semantics. |
| DryRun.java | Non-executing Trigger dry-run trace using hypothetical facts and parsed TriggerSet; does not call Action.run or mutate StateStore. | **KEEP / REFACTOR.** Preserve explicit no-execution guarantee. |
| DryRunConditions.java | Evaluates/describes condition outcomes conservatively for dry-run. | **KEEP.** Preserve tri-state/unknown semantics. |
| DryRunContext.java | Hypothetical facts for a Trigger dry run. | **KEEP.** Distinct from live ExecutionContext. |
| DryRunInput.java | Normalizes/validates input facts supplied to dry-run. | **KEEP / ADAPTER.** Keep input parsing separate from simulation engine. |

#### F. Apply, persistence, file policy and backup

| File | Current responsibility | Rebuild direction |
|---|---|---|
| ManagedFileWriter.java | Shared safe write transaction: stale fingerprint, exact-byte validation, backup, temporary write/fsync/atomic replacement, real reload and rollback on rejection. | **PROTECT — KEEP.** One of the most valuable proven components. All adapters must use one writer path. |
| BackupService.java | M12 shared backup inventory, preview/diff/protected snapshots, tokenized restore and restore through ManagedFileWriter. | **PROTECT — KEEP.** Do not redesign as a side effect of M13F. |
| DefinitionFileManager.java | Allow-listed Commands/Triggers YAML file listing/create/rename/delete/recreate; safe server-side path derivation and writer/provenance use. | **PROTECT / REFACTOR.** Keep filesystem safety and CRUD; separate from UI routing. |
| EditorSourceRegistry.java | Persistent provenance for editor-managed source files. Verifies content hash and filesystem file identity; fails closed to MANUAL. | **PROTECT — KEEP.** This is source-file provenance, not Module Type registration. |
| TargetPolicy.java | Classifies DEFAULT/MANAGED/MANUAL source and centralizes edit/confirmation policy. | **PROTECT / REFACTOR.** Preserve policy; make inputs explicit/testable. |
| YamlSourcePatcher.java | Preserves original YAML comments, indentation, quoting, line endings and list style for scalar-only edits; falls back to serializer for structural changes. | **PROTECT — KEEP.** High-value source-compatibility component. |

**Naming trap — four different concepts:**
- ActionTypeRegistry is a domain type registry prototype.
- EditorSourceRegistry is a persistent file provenance registry.
- OperationRegistry is a confirmation-token registry.
- DefinitionCatalog is a read-only index of user definitions.

Do not merge them into one Registry abstraction.

### 3.6 commands/ — command entry points and Chat Adapter

Path: src/main/java/com/bachcter/velocityconduit/commands/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| EditorCommand.java | Chat Editor Brigadier routes, prompts, suggestions, rendering, confirm/cancel flows and delegation into EditorBrowser/TriggerEditor. Very large and interaction-heavy. | **ADAPTER / SPLIT.** Preserve established Chat UX, split by interaction groups, call shared Editor operations and snapshots. Do not put domain field rules here. |
| ReloadCommand.java | Admin command adapter for config reload and LoadReport feedback. | **KEEP / REFACTOR.** Thin adapter over reload service. |
| StateCommand.java | Admin commands to reset trigger counters or forget a player's stored seen-state. | **KEEP / ADAPTER.** Delegate to StateStore application boundary. |
| WebCommand.java | Weditor and legacy web command roots: start/stop/status, pairing URL and apply/delete code workflows. | **ADAPTER / REFACTOR.** Keep lifecycle/confirmation bridge; Web details stay in Web adapter. |

### 3.7 web/ — Weditor HTTP Adapter and session security

Path: src/main/java/com/bachcter/velocityconduit/web/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| WebServer.java | Large HTTP server/router. Handles requests, session and actor checks, CSRF/origin/rate limits, editor API routes, JSON parsing and mutation/apply/file/backup responses. | **ADAPTER / SPLIT.** Separate HTTP bootstrap, security middleware, route/controller groups and DTO mapping. It must not become a second Core or own domain rules. |
| WebViews.java | Converts EditorBrowser View records into JSON-compatible maps. | **ADAPTER / REFACTOR.** Serialize neutral Core snapshots/descriptors instead of old View objects. |
| WebConfig.java | Web settings and validation: bind, port, public URL, TTLs, LAN HTTP and trusted proxies. | **KEEP / REFACTOR.** Preserve secure defaults and validation. |
| WebSessions.java | Opaque in-memory browser sessions and one-time pairing tokens with expiry. | **PROTECT — KEEP.** Preserve entropy, one-time redeem, TTL and secret non-logging. |
| ApplyCodes.java | One-time expiring codes bound to Web session, actor, source, revision, fingerprint and Draft confirmation. | **PROTECT — KEEP / REFACTOR.** Preserve all bindings and replay protection. |
| WebActors.java | Resolves current actor and permissions on every Web request. | **KEEP.** Good live authorization seam. |
| Json.java | Small JSON writer and restricted recursive-descent reader for API data. | **REASSESS / ISOLATE.** Replace only after dependency constraints are checked. It must not determine YAML value shape. |
| RateLimiter.java | In-memory rate limiter for sensitive Web flows/endpoints. | **PROTECT — KEEP.** Preserve request limits and trusted client-IP policy. |

### 3.8 configs/ — configuration and source loading

Path: src/main/java/com/bachcter/velocityconduit/configs/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| ConfigManager.java | Reads config.yaml, command/trigger multi-file sources, defaults, chain/state/web settings and legacy commands.yml migration. Handles root/wrapped shapes and .yml/.yaml. | **PROTECT / REFACTOR.** Preserve discovery, migration and per-file error handling. Split plugin settings from definition source-provider concerns where useful. Core should depend on a source abstraction, not concrete ConfigManager. |

Configs editor behavior is a separate Weditor-only ConfigDraft workflow. It must remain outside the Commands/Triggers Editor Core.

### 3.9 state/ — durable player and Trigger state

Path: src/main/java/com/bachcter/velocityconduit/state/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| StateStore.java | Thread-safe contract for first-join, last-seen/name, run counts, cooldown/max-times claims, pruning and reset/forget. | **PROTECT — KEEP.** Stable persistence boundary. |
| JsonStateStore.java | In-memory state mirrored to .internal/state.json; versioned JSON, v1 migration backup, debounced atomic writes and corrupt-file recovery. | **PROTECT — KEEP.** Do not rewrite during Editor Core work or reset trigger counters. |
| PruneTask.java | Periodic removal of old offline player records using current configured retention. | **KEEP.** Small scheduled application service. |

### 3.10 integration/ — optional external plugin bridge

Path: src/main/java/com/bachcter/velocityconduit/integration/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| VeloAuthBridge.java | Reflection-based optional VeloAuth auth-event bridge; avoids compile/load dependency and degrades gracefully if absent/incompatible. | **KEEP / REFACTOR.** Preserve optionality and reflection isolation. Prefer forwarding to a domain event port instead of concrete TriggerManager. |

### 3.11 util/ — cross-cutting utilities

Path: src/main/java/com/bachcter/velocityconduit/util/

| File | Current responsibility | Rebuild direction |
|---|---|---|
| CommandRegisterer.java | Builds/registers Brigadier command trees, aliases, parameters and subcommands. | **REFACTOR.** Keep Velocity/Brigadier adapter behavior; do not put platform details in domain modules. |
| CommandValidator.java | Shared YAML value readers and validators for names, text, booleans, parameters, placeholders, ranges and sounds. | **REFACTOR.** Keep proven primitives; move domain-specific constraints to their modules. |
| ConsoleColours.java | ANSI console color helpers. | **KEEP / REASSESS.** Small presentation utility. |
| Diagnostic.java | Structured diagnostic identity including code, field path, action index and domain kind. | **KEEP / EXTEND.** Stable diagnostic contract; add module/type identity if required. |
| DurationParser.java | Parses duration strings with units ms/s/m/h/d and rejects invalid values. | **KEEP.** Reusable value parser. |
| MessageFormatParser.java | M13E detection/rendering for RAW, Legacy, MiniMessage and MIXED, including escaped marker behavior. | **PROTECT — KEEP.** Preserve M13E semantics. |
| Problems.java | Warning/error collector with human-readable location/message and optional structured Diagnostic. | **KEEP.** Can bridge to a more formal ValidationResult model. |
| StartupConsole.java | Startup output and branded status formatting. | **KEEP.** Presentation infrastructure. |
| Usefuls.java | Legacy aggregate for prefix/logging, placeholders, Adventure formatting and utility behavior. | **REASSESS / SPLIT.** Separate placeholder/message services from UI helpers and reduce static singleton access. |

## 4. Non-Java resources and verification harness

A rebuild inventory must include the frontend and check harness, not only production Java.

### 4.1 Runtime resources

| File | Current role | Rebuild direction |
|---|---|---|
| src/main/resources/config.yaml | Default settings for editor/web, state, chain and backup. | **PROTECT.** Preserve defaults and migration semantics. |
| src/main/resources/default-commands.yaml | The one shipped Command (`showcase`) and an example in a comment, in the editor's own format (DefaultsFormatCheck). | **PROTECT.** Short since M38a, one Command since M40a; the earlier, longer file is the compatibility fixture tools/check/fixtures/example-commands.yaml. The hand-written copy, tools/check/fixtures/handwritten-default-commands.yaml, covers flow lists, double quotes and number keys. |
| src/main/resources/default-triggers.yaml | No Trigger, and an example in a comment (DefaultsFormatCheck). | **PROTECT.** Short since M38a, empty since M40a; the earlier file, covering many event/action/condition cases, is the fixture tools/check/fixtures/example-triggers.yaml. The hand-written copy, tools/check/fixtures/handwritten-default-triggers.yaml, covers flow lists, double quotes and a quoted time. |
| src/main/resources/web/index.html | Weditor document shell. | **ADAPTER.** |
| src/main/resources/web/app.js | Weditor frontend state, API client, forms/builders and rendering. Some domain type/condition behavior remains hardcoded. | **ADAPTER / REFACTOR.** Consume descriptors/snapshots; remove duplicated domain catalogues and switches. |
| src/main/resources/web/style.css | Weditor styles/design system. | **KEEP / REFACTOR.** Preserve useful UI components independently from application logic. |
| src/main/resources/web/mock-server.js | Local mock API server for frontend testing. | **KEEP / REFACTOR.** Align fixtures with the new API contract. |

### 4.2 tools/check/ verification harness

The inspected branch has no src/test/java directory. The project uses tools/check with **54 files**: 51 Java check/runtime sources, two shell/PowerShell runners and one Node validation runtime.

| Group | Files | Behavior protected |
|---|---|---|
| Base runtime | M1Check.java, M1Runtime.java, M2Check.java, M2Runtime.java, M3Check.java, M3Runtime.java, M4Check.java, M4Runtime.java, M5Check.java, M5Runtime.java, M6Check.java, M6Runtime.java, M6bCheck.java, M6bRuntime.java, M7Check.java | Original Command/Action/Trigger runtime behavior. |
| Editor foundation | M8aCheck.java, M8a2Check.java, M8aQaCheck.java, M8bCheck.java, M8cCheck.java, M8dCheck.java, M8eCheck.java, M8fCheck.java, M8gCheck.java, M8hCheck.java | Draft safety, CRUD, forms, Trigger Editor, previews, permissions and confirmation. |
| Dry-run/flow | M9aCheck.java, M9bCheck.java, M9cCheck.java, M9dCheck.java | Trigger dry-run, condition behavior, chains and flow. |
| Weditor/API | M10aCheck.java through M10iCheck.java | Web config/security/session/API and successive hardening. |
| Extensibility/diagnostics | M11aCheck.java, M11bCheck.java, M11cCheck.java | Action registry/schema/parser extensibility and structured diagnostics. |
| Backup/restore | M12aCheck.java, M12bCheck.java, M12cCheck.java, M12dCheck.java | Backup inventory/preview, protected snapshots, restore tokens, permissions and rollback. |
| Configs/format | M13ConfigsCheck.java, M13FormatDetectionCheck.java | Separate Configs workflow and M13E formatting behavior. |
| Focused regressions | DebugLogCheck.java, StartupConsoleCheck.java, YamlSourcePatcherCheck.java | Isolated utility and YAML source-presentation behavior. |
| Harness | run.sh, run.ps1, web-validation-runtime.cjs | Cross-platform check orchestration and Node-based Web validation. |

**Migration rule:** these tests are executable behavior specifications, not historical clutter. Before removing or replacing a legacy class, identify its assertions and move them into the new module/Core tests. Keep milestone checks running throughout the transition.

tools/vineflower.jar is a repository inspection/decompilation tool, not plugin runtime code.

## 5. Current extensibility bottlenecks

| Domain concept | Current files/locations that know about it | Problem to solve |
|---|---|---|
| Command Type | CommandType, CommandFactory, CommandSchema, BaseCommand, EditorCommand, app.js | No complete Command module/registry; adding a Type touches multiple central lists/switches and UI code. |
| Action Type | ActionTypeRegistry, ActionParser, ActionSchema, ActionLists, WebViews, app.js | Best current prototype, but parser-side type knowledge and ActionList slot rendering are incomplete. |
| Trigger Event | TriggerType, TriggerFactory, TriggerSchema, TriggerEditor, EditorCommand, WebViews, app.js | ID, capabilities, fields and parser applicability are not owned by one module. |
| Condition Type | ConditionParser, ProxyConditionParser, TriggerSchema, ConditionTree, app.js | Player/proxy contexts must remain distinct; leaf metadata/dispatch need module ownership. |
| Field metadata | CommandSchema, ActionTypeRegistry.Field, TriggerSchema.Field, FieldSpec, EditorBrowser, WebViews, app.js | Value kind/shape/default/preservation and control rendering are duplicated or under-described. |
| Nested structures | ConsoleCommandType, SequenceCommand, ActionLists, TriggerEditor, ConditionTree | Flat forms cannot describe mapping-backed steps, action slots, subcommands and recursive trees. |
| Action slots | actions, then, on_failure, on_error and Sequence lists | Shared list mutation exists; slot ID, context, requiredness, placeholders and route must become explicit metadata. |

## 6. Reuse strategy

| Existing area | Preserve as behavior/data | New ownership |
|---|---|---|
| Action runtime | Action contracts, ExecutionContext, ActionSequence, outcomes and concrete implementations | Action modules own stable ID, descriptor, typed parser and runtime factory. |
| Command runtime | Invocation semantics, parameters and concrete command behavior | CommandType modules and CommandTypeRegistry. |
| Trigger runtime | Scheduling, limits, chain behavior, TriggerSet and runtime state interaction | TriggerEvent modules plus generic Trigger composition. |
| Conditions | Player/proxy evaluator semantics and contexts | Condition modules plus shared tree/group builders; contexts stay distinct. |
| Draft lifecycle | Actor-bound Draft, whole-source document, timeout, locking and confirmation | Shared Editor Core with immutable snapshots, typed Value Codec, expected revisions and atomic batches. |
| Apply persistence | ManagedFileWriter, BackupService, provenance, file CRUD, source patcher | One shared infrastructure safety boundary called by Apply service. |
| Chat UI | Existing command UX, prompts, suggestions and confirmation interactions | Chat Adapter only; no domain switches. |
| Web UI/API | Visual components, HTTP/session security and API flows | Weditor Adapter consuming the same snapshot/descriptors as Chat. |
| Configs | Separate ConfigDraft and allow-list/source-patching workflow | Remains outside Commands/Triggers Core. |
| Regression | Problems/Diagnostic and milestone checks | Module contract tests plus preserved end-to-end regression suite. |

## 7. Target ownership map

This is a responsibility map, not a frozen package tree.

| New responsibility | Legacy code to mine |
|---|---|
| Module composition/bootstrap | VelocityConduit, CommandsManager, ActionTypeRegistry and current factories |
| Domain Module API / registries | ActionTypeRegistry, CommandType, TriggerType, TriggerSchema, CommandSchema, ActionSchema |
| Command Modules | BaseCommand, CommandFactory, CommandParameter, ConsoleCommandType, types/commands |
| Action Modules and list slots | ActionParser, ActionTypeRegistry, concrete Action classes, ActionLists, ActionSequence |
| Trigger Event Modules | TriggerType, TriggerFactory, TriggerSchema, TriggerSchedule, TriggerManager |
| Condition Modules | ConditionParser, ProxyConditionParser, ConditionTree and context/evaluator classes |
| Shared Editor Core | DraftSession, DraftSessionManager, EditOp, DraftTarget, DraftValidator and selected EditorService behavior |
| Snapshot/Codec/Mutation | DraftDocuments, DraftRoutes, EditorFeedback, Diagnostic, Problems, FieldSpec, NodeSpec |
| Persistence/Apply Safety | ManagedFileWriter, BackupService, EditorSourceRegistry, DefinitionFileManager, TargetPolicy, YamlSourcePatcher |
| Chat Adapter | EditorCommand, ActionFields and Chat presentation/prompt behavior |
| Weditor Adapter | WebServer, WebViews, WebSessions, ApplyCodes, WebActors, WebConfig and browser assets |
| Runtime state/platform integration | StateStore, JsonStateStore, PruneTask, TriggerListener, VeloAuthBridge |

## 8. Non-negotiable compatibility and safety invariants

These must survive regardless of class or package names.

### First implementation gates (before migrating legacy consumers)

- **Registry isolation:** no production static mutable Type registry or global reset. Build immutable RegistrySet during composition and inject into consumers. Unit/integration tests instantiate isolated registry sets.
- **Batch revision:** one logical mutation batch commits once and increments Draft revision once. A malformed batch commits nothing. Do not merely validate once after sequential `DraftSession.edit` calls.
- **YAML shape:** `console_command.to-run` is an ordered mapping/Section. The Step List UI is a projection; the stored and serialized node remains a mapping.


1. Runtime parsers remain authoritative. A descriptor is insufficient unless a typed runtime handler genuinely parses and executes the behavior.
2. A Draft represents the complete source YAML document. Fingerprint, validation, Apply, backup and rollback operate on that file, even when one definition is edited.
3. Preserve YAML value types. Never flatten Lists/Maps/Sections/booleans/numbers to display text and write them back as different scalar values.
4. Preserve unknown and inactive fields unless the user explicitly requests removal.
5. Keep root-level and wrapped commands:/triggers: documents, shipped defaults and both .yml/.yaml extensions.
6. console_command.to-run remains a mapping-backed numbered step structure, not a generic YAML list.
7. Current subcommand behavior is one level deep and child aliases are not fully supported. Do not silently broaden syntax without a runtime decision.
8. Player and proxy-wide Trigger contexts remain distinct; proxy schedule/interval must not receive a fake Player.
9. Preserve chain loops/depth, max-runs, retries, delayed continuation, abort behavior and atomic StateStore claims.
10. Preserve condition semantics, player/proxy contexts, all/any/not groups and current depth limits.
11. Preserve ActionSequence order, delay node, asynchronous outcomes and on_failure/on_error routing.
12. Privileged detection for console/backend commands and ambiguous/missing runs-on remains fail-closed with correct permission/confirmation gates.
13. Apply remains one safety transaction: stale fingerprint, exact-byte validation, backup, atomic write, real reload and rollback.
14. Preserve Backup/Restore opaque IDs/tokens, protected snapshot rules, preview limits, actor/target/fingerprint binding, expiry and restore revalidation.
15. File ownership depends on verified content hash/file identity, never filename conventions alone.
16. Preserve .internal/state.json format/migration and player/trigger counter behavior. Module registration must not reset counters.
17. Configs editor remains a separate Weditor-only workflow outside Commands/Triggers Editor Core.
18. Preserve M13E RAW/Legacy/MiniMessage detection, escapes and mixed-format rejection.
19. Preserve Web opaque sessions, pairing/apply entropy, actor re-resolution, per-request authorization, CSRF/origin protection, rate limits and secret non-logging.

## 9. Recommended rebuild order

1. Freeze this inventory and record the build/check baseline.
2. **First correctness fix:** replace per-EditOp revision increments with one atomic batch commit in the current Draft path; cover Trigger settings and Command whole-form saves before broader migration.
3. Define Module API and immutable RegistrySet. Prove a test-only Command Type, Action Type, Trigger Event and Condition can register without unrelated central switches.
4. Move runtime parsing/dispatch into modules while preserving actual YAML/runtime behavior.
5. Implement shared Draft/Core contracts: typed values, snapshots, atomic mutations, expected revisions, validation orchestration and explicit target switching.
6. Port domain editors as module descriptors/reusable builders: Command fields, ActionListSlot, Trigger Event fields, Condition tree and specialized nested nodes, with the mapping-preserving Step Codec available before exposing `to-run` in the UI.
7. Port Chat and Weditor as peer adapters; remove domain lists/branches from EditorCommand, WebViews, WebServer and app.js.
8. Re-run safety/compatibility suites, especially M10, M11, M12, M13 Configs and M13 Format Detection.

### Architecture proof test

Create a test-only Command Type module that is not built in. After registration:
- runtime parsing accepts it and creates its typed runtime handler;
- its descriptor appears in the Command Type catalogue;
- Core can create/read/edit/validate it through generic values and mutation;
- Chat and Weditor render/edit it from the same descriptor;
- no unrelated CommandFactory switch, CommandSchema list, WebViews branch or app.js Type switch needs changes.

Repeat for Action Type, Trigger Event and Condition modules. Adding a module means implementing its domain module/handler and registering it in composition. It does not mean new runtime behavior can be generated automatically; genuinely new semantics still require typed runtime code.

## 10. Inventory limitations

- This is a source inventory against revision d9d912b27878c72e8c827bab2349735b387df29c, not a build/test execution report. It does not claim that the existing checks pass.
- Role descriptions are based on source declarations, implementation comments, inspected method structure and callers. A dependency/call-graph audit should refine them before deletions.
- The 115-file count covers production Java sources only; it excludes test harness sources, dependencies and generated files.
- The tools/check file list preserves the current verification surface; each test's detailed assertions still need mapping before corresponding legacy code is removed.
- If source changes after the inspected revision, update this inventory and re-audit affected paths before using it as a deletion checklist.
