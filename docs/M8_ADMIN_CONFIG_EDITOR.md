# M8 Proposal — Admin-Friendly In-Game Configuration Editor (Chat-First)

**Status:** Implemented (M8a–M8h); this document remains the design and behavior reference  
**Primary goal:** Make Commands and Triggers easy for administrators to create, understand, edit, and delete without hand-writing YAML.  
**Backend requirement:** No additional backend plugin or mod is required for the chat-first editor.

## 1. Motivation

VelocityConduit already supports commands and triggers with different action types, nested conditions, rate limits, trigger chains, proxy-wide execution rules, and action failure/error handlers. These capabilities are useful but can make manual YAML editing difficult. A small syntax or context mistake can cause a configuration reload to fail.

The primary goal of M8 is therefore **admin-friendliness**, not adding a new visual surface for its own sake.

An inventory GUI was considered first, but it would require a backend-side plugin/mod bridge to render inventories and capture clicks. M8 should instead start with an interactive chat-based editor using Velocity and Adventure chat components. This avoids making a new backend component a prerequisite and keeps configuration logic on the proxy.

M8 is implemented across M8a–M8h. The sections below describe the intended behavior and acceptance criteria; use `README.md` for the project overview and `development/MILESTONES.md` for the current implementation and validation status.

## 2. Product Principles

- **Chat-first, not chat-only forever:** The first implementation uses interactive chat components and editor commands. An inventory-based frontend can be evaluated later without rewriting the configuration model.
- **No required backend component:** All editor screens and configuration operations run on the Velocity proxy.
- **Guide administrators rather than expose raw YAML:** Use short, contextual steps, clear choices, previews, and actionable validation errors.
- **One source of truth:** The current configuration parser and validator remain authoritative. The editor must not invent a second, inconsistent set of validation rules.
- **Schema-driven forms:** Each command type, trigger event, action type, and condition type exposes only the fields relevant to it.
- **Preserve advanced configuration:** Fields the editor does not understand must not be silently discarded when an existing definition is edited.
- **Safe drafts and saves:** Edits are staged, validated, reviewed, and only then persisted and applied.
- **Admin-only operations:** Editing definitions may enable privileged console commands. Every editor operation must require the appropriate admin permission.
- **Manual configuration remains supported:** M8 supplements YAML editing; it does not remove the ability to manage files directly.

## 3. Proposed Chat Experience

### A. Main Browser

Provide an admin entry point for configuration management with separate sections for:

- Commands
- Triggers
- Drafts / pending changes
- Validation errors and recent save results

The browser should support pagination, search, viewing a definition's details, and starting Create, Edit, Copy, Enable/Disable, Rename, Delete, and Preview Flow workflows where each operation is valid.

Long lists must be paginated rather than rendered in a single chat message. Each screen should have clear Back, Next, Cancel, and Help actions.

### B. Guided Editor

The editor asks one manageable question at a time. It shows fields that apply to the selected type and hides unrelated fields.

A command editor may guide the administrator through the command name, command type, arguments, and type-specific content. A sequence command then uses an action-list editor.

A trigger editor guides the administrator through the event/scope, applicable conditions and limits, action sequence, and optional advanced sections such as chains and failure/error handlers.

### C. Component Builder

Actions and conditions are edited as separate components instead of one large YAML block.

For action lists, the administrator can add, edit, delete, and reorder entries. Choosing an action type opens a form containing that action's supported fields.

For conditions, provide a tree builder that supports leaf conditions and nested `all`, `any`, and `not` groups within the current nesting limit. The builder must understand context-specific restrictions, including the difference between player conditions and `proxy_conditions`.

The editor must explain why a field is shown or unavailable, rather than silently ignoring an invalid combination.

### D. Draft, Preview, Validate, Confirm

Every editing session works on a draft rather than immediately changing active configuration.

Before applying a draft, the editor should:

1. Show a human-readable summary of changes and, where available, a static execution-flow preview.
2. Validate the draft using the same parsing and semantic validation rules used by normal configuration loading.
3. Present errors with the affected command/trigger, field or section, and a useful explanation.
4. Ask for confirmation before destructive operations or changes involving privileged actions.
5. Persist and apply the new configuration only if validation succeeds.

A configuration diff and an execution-flow preview are different views: neither one should execute the draft.

A failed validation must leave the active configuration and the previously saved file unchanged.

## 4. Schema-Aware Editing Requirements

The editor must reflect existing VelocityConduit capabilities without allowing invalid combinations.

### Commands

Support the existing command types and their relevant fields, including command arguments and sequence action lists. The editor must not show a sequence-only field for a different command type.

### Triggers

Support existing trigger events:

- `join`
- `first_join`
- `server_switch`
- `disconnect`
- `auth_success`
- `interval`
- `schedule`
- `chain`

Show relevant options based on the selected event and scope. For example, `every` belongs to interval triggers; `at`, `days`, and `timezone` belong to schedule triggers; player-scoped limits must not be offered as valid options for proxy-wide triggers.

### Conditions

Provide a reusable recursive condition builder for currently supported conditions, including `server`, `permission`, `first_join`, `username`, `auth_method`, and the `all` / `any` / `not` groups.

Proxy-wide triggers use the separate `proxy_conditions` model and its supported proxy facts. The editor must not mix player conditions into proxy-wide triggers.

### Actions and Advanced Sections

Support the action types actually available in the current code. Do not display proposed or future action types as though they already exist.

Provide separate editors for:

- Main action sequence
- `then` and `run_trigger` chain configuration where valid
- `on_failure` and `on_error` handler lists
- Proxy-wide trigger options where valid

All validation remains the responsibility of the established parser and execution model; the chat editor is a guided interface to those capabilities.

## 5. Execution Flow Preview (Proposed Extension)

Execution Flow Preview helps administrators understand what a Command or Trigger is expected to do before they save or activate it. It complements configuration preview: configuration preview shows the definition/diff, while flow preview explains the possible execution path.

The feature should be developed in levels. Static analysis is the recommended first target; contextual simulation and live traces are follow-up work and must not be implied to exist in the initial editor.

### Level 1 — Static Flow Preview

Analyze a validated draft and present its possible control flow without executing actions.

Show, where applicable:

- Trigger event and scope.
- Conditions and branches that depend on runtime values.
- Actions in their execution order, including delays.
- `then` and `run_trigger` relationships.
- Chain retry, depth, and maximum-run constraints.
- `on_failure` and `on_error` handler branches.
- Proxy-wide restrictions and `proxy_conditions`.
- Static validation warnings, unresolved references, loops, and paths that cannot be determined from the definition alone.

Use explicit result states such as **PASS**, **FAIL**, **UNKNOWN**, and **NOT SIMULATED** only when their meanings are clear. Without a supplied runtime context, conditions that depend on a player, server, permission, authentication state, or current proxy state must be shown as **UNKNOWN**, not guessed as pass or fail.

For loops and chains, render a bounded graph and explain where runtime limits apply. The preview must never expand an unbounded cycle indefinitely.

### Level 2 — Contextual Dry Run

Allow an administrator to provide a hypothetical context, for example an event type, player name, current server, permissions, authentication method, or proxy player count.

The dry run evaluates the supported conditions against that explicit context and describes the expected path. Actions must be reported as **would execute**; the dry run must not send messages, execute proxy/backend commands, switch servers, wait in real time, change persistent counters/state, or invoke any other external side effect.

Requirements:

- Clearly distinguish user-supplied hypothetical values from live server values.
- Mark unsupported or unavailable facts as **UNKNOWN** or **NOT SIMULATED**.
- Do not mutate live `once`, `cooldown`, `max_times`, chain, or other runtime state.
- Do not call production action implementations merely to discover what they do.
- Use the existing parser and configuration/action models as the source of truth. Any simulation-specific logic must be narrow, explicit, and testable instead of becoming a competing execution engine.
- Bound graph size, recursion, chain expansion, and execution steps.

Backend command results cannot be predicted reliably from the proxy. In particular, `player_command` using `runs-on: backend` must be shown as not simulated; the proxy cannot guarantee whether the backend command will succeed.

### Level 3 — Live Execution Trace (Future)

A separate diagnostic feature may record a real run and show which conditions were evaluated, which actions started or completed, and whether `on_failure` or `on_error` ran.

This is not a dry run: actions have already executed and may have changed server state. Live tracing must be explicitly enabled or requested, permission-gated, bounded, and designed to avoid exposing sensitive command arguments or excessive player data. It should integrate with actual execution outcomes rather than reconstructing them after the fact.

### Implementation Order and Acceptance Criteria

**F1 — Static Flow Preview (recommended first)**

- Preview a draft without executing actions.
- Show action order, delays, trigger links, condition branches, and failure/error handlers where applicable.
- Mark runtime-dependent branches as unknown when there is insufficient context.
- Bound loops and graph traversal using the project's chain safety limits.
- Identify unresolved trigger references and configuration errors.

**F2 — Contextual Dry Run (optional extension under consideration)**

- Evaluate supported conditions against an explicit hypothetical context.
- Produce a trace of the path that would be taken.
- Prove with tests that no action, persistent state, counter, server switch, or command is executed.
- Report any unsupported condition or action as not simulated instead of fabricating a result.

**F3 — Live Execution Trace (optional extension under consideration)**

- Capture actual runtime outcomes from the real action/trigger pipeline.
- Respect admin permissions, retention limits, and data minimization.
- Distinguish a logged result from a predicted result.
- Avoid claiming to know backend command outcomes when Velocity cannot observe them.

F1 is the delivered baseline for M8. F2 and F3 remain optional extensions under consideration and are not requirements for treating the M8 baseline as complete. F2 should proceed only if a prototype demonstrates reliable condition evaluation without side effects; F3 should proceed only if its diagnostic value justifies the runtime, privacy, and operational complexity.

## 6. Safe Configuration Persistence

Editing an existing YAML file in place can damage comments, formatting, or fields that the editor does not understand. M8 must explicitly solve persistence before enabling broad CRUD operations.

Requirements:

- Track the origin of each definition and distinguish editor-managed data from manually maintained files.
- Never silently rewrite unrelated definitions or erase unknown fields.
- Use a managed storage/import strategy or a round-trip-safe representation that preserves fields outside the editor's current schema.
- Keep a recoverable backup of the prior persisted content before replacing it.
- Serialize and validate the draft before changing the active configuration.
- Apply a change only after the normal configuration loader accepts the complete resulting configuration.
- If validation or application fails, restore the prior persisted content and retain the last known-good active configuration.
- Prevent duplicate command/trigger names and detect conflicting edits from stale drafts.
- Make Delete explicit and confirmed; where useful, support Disable as a less destructive alternative.

The exact storage/writer design is a required M8 engineering task. It must be tested before the editor is allowed to update arbitrary existing files. A dedicated editor-managed file is preferable to overwriting administrator-authored YAML, but importing an existing definition for management must also have a safe, documented workflow.

## 7. Session, Input, and Permission Safety

- Require the appropriate admin permission for every editor entry point and every state-changing step.
- Bind each draft to the admin's player/session identity; never treat a clickable chat component as authorization by itself.
- Give editing sessions a timeout and handle disconnects without auto-saving partial drafts.
- Validate input length, quoting/escaping, enums, numeric bounds, regular expressions, durations, time zones, and references using the same rules as configuration loading.
- Prevent stale or replayed actions from confirming an outdated draft.
- Require a second confirmation for destructive operations and changes to privileged console actions.
- Escape or safely render user-provided text in chat previews to avoid misleading interactive components.
- Do not execute arbitrary command text as part of validating or previewing a definition.

## 8. Proposed Implementation Phases

### M8a — Editor Foundation and Safe Drafts

Define the editor session lifecycle, draft data model, schema metadata, permission checks, validation feedback format, and persistence strategy. Prototype round-trip preservation for advanced/unknown fields before enabling writes.

**Acceptance criteria**

- Draft editing does not mutate active configuration.
- The editor's schema is linked to the supported command, trigger, action, and condition models.
- Unsupported fields survive an edit without being silently deleted.
- Failed validation leaves both saved and active configuration unchanged.

### M8b — Browser and Basic CRUD

Add the chat browser for Commands and Triggers with pagination, filtering, detail views, create, copy, rename, enable/disable, and delete workflows where supported by the data model.

Start with straightforward operations and ensure all state-changing operations work through drafts and safe persistence. Existing administrator-authored files must not be overwritten without a verified round-trip-safe strategy or explicit import workflow.

**Acceptance criteria**

- Administrators can discover and inspect definitions without opening files.
- Basic CRUD workflows enforce permissions, detect name conflicts, and provide clear success/error feedback.
- Cancel and timeout abandon the draft without saving.

### M8c — Schema-Driven Command and Action Editor

Add type-specific forms for Commands and a component builder for supported actions, including sequence ordering and reusable fields.

**Acceptance criteria**

- Only valid fields for the selected command/action type are presented as normal options.
- Admins can add, edit, delete, and reorder action entries.
- Existing unknown fields are preserved.

### M8d — Trigger, Condition, and Advanced Editor

Add event- and scope-aware trigger forms, condition trees, trigger limits, chains, and `on_failure` / `on_error` handlers.

**Acceptance criteria**

- The editor prevents or clearly identifies incompatible event, scope, condition, and action combinations.
- Nested conditions respect the implementation's depth limit.
- Proxy-wide triggers use `proxy_conditions` and do not accept player-only options as valid configuration.

### M8e — Validation, Recovery, and Documentation

Complete end-to-end tests, persistence recovery, permissions, stale-draft handling, and user-facing help.

Testing must cover malformed input, unknown-field preservation, duplicate names, conflicting drafts, invalid nested conditions, proxy-wide restrictions, unsafe privileged actions, failed reloads, rollback, timeouts, disconnects, and backward compatibility with manually maintained YAML.

Document the workflow in-game, all available editor operations, supported fields, permission requirements, recovery behavior, limitations, and the manual YAML fallback.

## 9. Example Admin Workflow

Goal: create a proxy-wide announcement every 30 minutes.

1. Open the configuration editor and select **Triggers**.
2. Select **Create Trigger** and enter a unique name.
3. Choose `interval`, then select proxy scope.
4. Enter the interval duration.
5. Add a `broadcast` action and enter the message.
6. Review the editor-generated summary and configuration preview.
7. Run validation and resolve any reported issue.
8. Confirm Save and Apply.

The editor should derive the valid fields from the selected trigger scope and action types; the administrator should not need to manually know the required YAML nesting.

## 10. Explicit Non-Goals

The first M8 implementation does not require or include:

- An inventory GUI or a backend plugin/mod bridge.
- A general-purpose visual programming system.
- A new action/condition runtime separate from the existing engine.
- Automatic arbitrary edits to hand-maintained YAML without field-preserving persistence.
- Arbitrary user-supplied command execution during validation or preview.
- Cloudflare R2 integration or mandatory resource-pack delivery.
- Economy, shop, or third-party plugin integrations.

Inventory GUI can be evaluated later as an alternative frontend over the same draft and configuration model. If a future GUI uses custom assets, a resource pack may be hosted on any suitable HTTPS endpoint, including Cloudflare R2, without making R2 a plugin dependency.

## 11. Definition of Done

M8 is complete when:

1. Administrators can discover, create, inspect, edit, copy, disable/enable, rename, and delete supported Commands and Triggers from in-game chat without manually writing YAML for supported fields.
2. Action lists and nested conditions can be managed through guided component builders.
3. The editor uses the existing parser/validator as the final authority.
4. Unrecognized or unsupported fields are never silently discarded.
5. Drafts, permissions, confirmation, persistence, reload, and rollback are safe and tested.
6. Manually maintained YAML remains supported and is not unexpectedly overwritten.
7. Automated regression and real-proxy tests cover the editor alongside existing M0–M7 behavior.
8. Documentation explains the standard workflow, advanced limitations, and recovery process.

## 12. Recommended Order

1. Define schema metadata and safe draft/persistence strategy; prove unknown-field preservation.
2. Build permission-gated chat navigation and a read-only browser.
3. Implement basic CRUD on a safe, explicit managed-data path.
4. Add command-type and action-list forms.
5. Add trigger, condition-tree, chain, and failure/error editors.
6. Add configuration diff, static Execution Flow Preview (F1), validation diagnostics, confirmations, conflict handling, and rollback.
7. Prototype contextual Dry Run (F2) separately and prove absence of side effects before considering broader support.
8. Complete tests and documentation before making the editor responsible for existing manually maintained definitions.
