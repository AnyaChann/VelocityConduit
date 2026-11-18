# M9 — Quality of Life (QoL): Scope for Tech Lead and Developer

**Status:** Proposed working scope — feature selection is intentionally not locked.
**Milestone:** M9, following the M8 editor baseline.
**Audience:** Tech Lead / project planner and implementation Dev.
**Primary outcome:** Make VelocityConduit Fork easier and faster to use in everyday server administration without destabilizing established behavior.

## 1. Executive Summary

M9 is a **Quality of Life milestone**, not a commitment to build one large feature. It should deliver a small, coherent set of practical usability improvements chosen from real friction observed while using the plugin.

The schema-aware auto-fill/autocomplete engine is a candidate with good architectural fit, but it is **not the whole M9 scope and is not automatically approved for implementation**. The Tech Lead should compare it with other small improvements, prioritize by user impact and implementation risk, then define bounded implementation tasks. The Dev should implement only the approved task and its acceptance criteria.

M9 should favor incremental, testable improvements over broad refactoring or new subsystems.

## 2. Baseline and Relationship to M8

The M8 chat-first configuration editor provides the baseline to improve:

- Commands/Triggers browser, search, pagination, detail view, and safe CRUD workflows.
- Schema-aware command forms and action-list editing.
- Trigger event/scope fields, condition trees, chains, and failure/error handlers.
- Draft-based editing, parser-backed validation, confirmation tokens, safe persistence, backups/rollback, stale-write protection, and preservation of unknown YAML fields.
- Semantic configuration diff and static, non-executing Execution Flow Preview (F1).
- Chat UX hardening and operation/concurrency checks.

**M8 is considered essentially complete at the F1 baseline.** F2 (contextual dry run) and F3 (live execution trace) remain optional directions under consideration. They are not M9 requirements and must not be pulled into M9 by default. Reopen either only if there is a separate, explicit prioritization decision supported by a clear use case and safety design.

## 3. Goals

M9 should improve one or more of these outcomes:

1. **Discoverability:** admins can discover valid commands, options, fields, and next steps without repeatedly consulting documentation.
2. **Lower input friction:** common editing workflows require fewer repetitive keystrokes and fewer avoidable syntax mistakes.
3. **Actionable feedback:** errors explain what is wrong, where it is wrong, and how to correct it.
4. **Consistent interaction:** lists, prompts, navigation, confirmation, cancel, and validation behave predictably.
5. **Safe by default:** usability changes preserve validation, permissions, draft ownership, confirmation, rollback, and backward compatibility.
6. **Maintainability:** new UX behavior reuses existing schemas, parsers, catalogs, and editor services instead of duplicating domain rules.

## 4. Non-goals

Unless separately approved, M9 does not include:

- Implementing F2 contextual dry run or F3 live execution trace.
- Rewriting the command execution or configuration-loading architecture.
- Introducing a new backend plugin/mod, inventory GUI, resource pack, web UI, or external service just for UX.
- Replacing manual YAML configuration or silently rewriting hand-maintained files.
- Adding speculative features solely because they are technically interesting.
- Changing existing command/trigger semantics as a side effect of a UX task.
- Building a generic completion framework for arbitrary third-party backend commands that the proxy cannot inspect.
- Relaxing permission, validation, confirmation, concurrency, or rollback guarantees.

## 5. Candidate Backlog — Ideas, Not Commitments

These candidates are deliberately listed as options for Tech Lead evaluation, not as a promise to deliver every item.

### QoL-C1 — Context-aware auto-fill / autocomplete

**Candidate value:** Reduce repetitive typing and help admins construct valid editor commands with fewer mistakes.

Potential first slice:

- Suggest valid command/trigger kinds and existing definition names.
- Suggest action types, condition types, valid fields, operators, enum values, and relevant next tokens where the current context makes them knowable.
- Where appropriate, derive dynamic choices from the current draft or in-memory definition catalog.
- Keep results filtered, deterministic, de-duplicated, and limited to values valid at that argument position.
- Prefer completion for structured values over attempting to guess arbitrary free-form text.

Implementation constraints:

- Reuse Brigadier's argument context and suggestion APIs; do not infer parsed arguments with fragile `split(" ")` logic on raw input.
- Reuse the existing schema/catalog/parser source of truth. Do not introduce a second field/type registry that can drift from the parser.
- Respect actor permissions and editor context; never expose definitions or privileged options to an unauthorized source.
- Suggestions must be read-only: no draft mutation, file write, reload, action execution, or change to pending confirmation state.
- Handle empty and partial input, trailing spaces, unknown or malformed context, and text fields with spaces/quotes/escapes gracefully.
- Do not promise completion of arbitrary third-party or backend command arguments that the proxy cannot discover.
- Avoid blocking I/O or expensive work in the suggestion path.

A sensible implementation boundary is a small shared suggestion helper/provider layer plus focused integration into existing Brigadier arguments. Exact class names and the first argument set belong in the approved task design, not this scope.

### QoL-C2 — More actionable usage and validation feedback

Potential examples:

- Make incomplete or invalid editor commands explain the accepted form and show a compact, relevant example.
- Ensure parser/validation errors identify the definition and field/path where possible.
- Avoid overwhelming players with repeated or excessively long chat output.

Only pursue if a concrete current pain point is identified; do not replace the parser's authoritative validation with a duplicate validator.

### QoL-C3 — Small chat UX consistency improvements

Potential examples:

- Consistent labels and navigation affordances across list, detail, form, and confirmation views.
- Clearer empty states, search results, page boundaries, and cancellation outcomes.
- Reduce visual clutter while preserving readable separation between entries and click targets.

Keep this to specific, reproducible usability problems. Do not reopen the fixed M8 chat-list issues without evidence of a regression.

### QoL-C4 — Reduce repeated steps in frequent workflows

Potential examples:

- Shortcuts or defaults for a demonstrably common edit flow.
- Better contextual examples for fields that are hard to remember.
- Small improvements to repeated action/condition editing.

Any shortcut must preserve the same parser validation, draft lifecycle, permission checks, confirmation stages, and unknown-field preservation as the full workflow. Do not add persistent preference/config complexity without a clear benefit.

### QoL-C5 — Regression and operator-facing polish

Potential examples:

- Focused tests for real user-reported edge cases.
- Documentation for confusing but supported behavior.
- More useful diagnostics for common configuration mistakes.

Testing/documentation alone can be a valid M9 task when it resolves a known source of friction; do not add test infrastructure without a defined gap.

## 6. Prioritization Process — Required Before Implementation

The Tech Lead should first perform a short scope-selection pass:

1. Review open issues, known pain points, and observations from actual in-game use after M8.
2. For each candidate, describe the user problem and a reproducible example; avoid solution-first tasks without a demonstrated need.
3. Rank candidates by:
   - frequency of the problem;
   - time or mistakes saved for an administrator;
   - severity of the current friction;
   - implementation and compatibility risk;
   - testability and confidence in a safe fix.
4. Select a small first batch with a clear stopping point. Keep unselected ideas in the backlog instead of expanding the milestone.
5. Create implementation tasks that name the exact command/interaction, expected behavior, affected areas, test plan, and explicit non-goals.

Do not assume the auto-fill engine must be implemented first. If real-use evidence points to a cheaper, more frequent pain point, the Tech Lead may prioritize that instead.

## 7. Suggested Delivery Shape

These are planning phases, not fixed sub-milestone promises:

### M9a — Friction review and task selection

- Inventory real pain points and related issues.
- Inspect current editor behavior and existing architecture before proposing new abstractions.
- Write and prioritize concrete candidate tasks.
- Record accepted and deferred ideas in the issue/task tracker.

**Exit condition:** the first batch is small, ordered, and has measurable acceptance criteria.

### M9b — Implement selected QoL improvements

- Ship one bounded improvement at a time.
- Prefer existing APIs and source-of-truth models.
- Add focused tests alongside each behavioral change.
- Keep every task independently reviewable and reversible.

### M9c — Integration and usability verification

- Run targeted checks and the full regression script where feasible.
- Test the actual Brigadier tree and command source for suggestion/command changes.
- Perform real-proxy verification for any behavior that depends on client chat, clickable components, or input prompts.
- Confirm that safe drafts, permissions, confirmation-token behavior, manual YAML compatibility, and M8 features remain intact.

### M9d — Documentation and closeout

- Update README, help text, and relevant design/implementation notes.
- Summarize delivered vs deferred candidates.
- Record remaining validation gaps honestly.
- Do not describe a task as real-proxy validated unless that test actually happened.

## 8. General Acceptance Criteria

Every M9 task must define task-specific acceptance tests. In addition, apply the relevant shared requirements below:

- **Behavior preservation:** Existing commands, triggers, YAML formats, and execution semantics remain unchanged unless the task explicitly calls for a behavior change.
- **Single source of truth:** Reuse established schemas, parsers, catalogs, and validation services.
- **Safety preservation:** No bypass of permissions, detached drafts, per-operation confirmation tokens, stale-write protection, backups/rollback, or privileged-action confirmation.
- **No accidental side effects:** Suggestions/help/previews stay read-only unless a separately confirmed editing action is invoked.
- **Robust input handling:** Cover empty, partial, malformed, whitespace-heavy, and multi-word input where applicable.
- **Deterministic UX:** Ordering and filtering are predictable; repeated suggestions do not produce duplicates.
- **Automated coverage:** Add focused assertions for success, refusal/error paths, and relevant regression cases.
- **Integration coverage:** Run the existing `tools/check/run.ps1` (Windows) or `tools/check/run.sh` (POSIX) suite on the implementation branch before declaring the milestone complete when the environment allows it. Record the exact result; do not infer that tests passed merely because they exist.
- **Runtime honesty:** Automated/fake-source results and real-proxy manual results must be reported separately.

## 9. Guidance for the Tech Lead

For each proposed task, produce a compact implementation brief containing:

- Problem and evidence.
- Target command path or interaction.
- Proposed behavior and examples, including invalid/edge inputs.
- Existing classes/APIs to reuse and why.
- Expected files/components to touch (best estimate, not a mandate).
- Permission/security implications.
- Automated tests and whether real-proxy verification is required.
- Acceptance criteria and explicit out-of-scope items.
- Risk and rollback/disable strategy where applicable.

The Tech Lead owns prioritization, architecture boundaries, and review. Avoid turning each QoL issue into a large refactor.

## 10. Guidance for the Developer

- Implement only the approved task; do not independently promote candidate backlog items into committed scope.
- Inspect the current source and neighboring tests before editing. The milestone document and this scope are planning references; code and parser behavior remain authoritative.
- Reuse existing schemas, catalogs, parsers, and safe editor services; do not duplicate their rules.
- Keep changes minimal, readable, and testable. Do not add dependencies without a justified requirement.
- Add regression tests for the new behavior and for likely failure modes.
- Preserve manual YAML files, unknown fields, and existing command/trigger behavior.
- Never execute commands/actions, mutate a draft, write a file, or replace a pending confirmation as a side effect of generating suggestions.
- Report exactly what changed, tests run and results, and any checks that remain unverified.
- If the current model cannot express the desired completion safely (for example, arbitrary backend arguments or free-form text with ambiguous quoting), return no suggestion or use a conservative fallback rather than guessing.

## 11. M9 Definition of Done

M9 is complete when the selected high-value QoL tasks—not every candidate in this document—are implemented and verified; acceptance criteria for each selected task pass; the relevant regression suite is green or any environment blocker is recorded; documentation reflects actual behavior; and deferred candidates remain explicitly deferred.

M9 must not be considered complete merely because a large engine was added. The measure is whether the selected improvements reliably reduce real user friction without weakening the plugin's existing safety or compatibility guarantees.

## 12. Deferred / Revisit Later

- **M8-F2 — Contextual Dry Run:** revisit only with a concrete use case and proof that simulation introduces no external side effects or live state mutations.
- **M8-F3 — Live Execution Trace:** revisit only if real operational needs justify the runtime, privacy, and diagnostic complexity.
- **Auto-fill beyond structured editor values:** revisit only when the proxy has a reliable source of valid choices and can complete them without changing or corrupting free-form input.
