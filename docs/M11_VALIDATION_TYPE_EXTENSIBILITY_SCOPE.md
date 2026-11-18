# M11 — Validation Reliability and Type Extensibility: Scope

**Status:** Design and implementation reference. M11 is implemented at code level and is undergoing preliminary real-proxy testing. See [the milestone tracker](development/MILESTONES.md) for current validation status.
**Milestone:** M11, following the M10 Visual Configuration Studio.
**Audience:** Tech Lead, Developer, QA, and project owner.
**Primary outcome:** Make validation errors reliably actionable at the exact field or configuration path, and make supported Command/Action/Trigger Types easier to extend without scattering type-specific logic across the codebase.

## 1. Executive Summary

M11 has two connected workstreams:

1. **Validation and error handling.** Preserve per-field error state in the editor, map diagnostics to the correct field, keep that state synchronized as users edit, and improve the structured information passed from the shared validator to each UI. The current M10 behavior is a baseline: an identified field can be marked immediately and Locate must not jump from `command` to `message` because those words occur in the same sentence. M11 should make this reliable across rerenders, multiple simultaneous errors, command forms, action forms, trigger settings, and future Types.
2. **Type extensibility.** Establish a clear, testable way to add more supported Types later. A Type should declare its identity, display metadata, fields, requiredness, input/editor hints, validation/serialization behavior, and capabilities in an authoritative place, while existing editors reuse that information rather than accumulating duplicated switch statements and hard-coded field lists.

M11 should improve the existing shared editor/schema/parser architecture, not replace it. Existing parsers remain authoritative for runtime validity and command semantics. Browser-side validation may provide earlier feedback, but must not become a competing source of truth.

The Tech Lead should split these workstreams into small, independently reviewable tasks and prioritize them using real user-reported errors and the next concrete Type candidates.

## 2. Baseline and Relationship to M10

M10 delivered the Visual Configuration Studio, draft-only edits, review/apply protections, schema-aware forms, validation toasts, and immediate highlighting where a diagnostic can be mapped safely.

The current validation-to-field mapping is intentionally conservative: explicit field metadata or a well-defined parser phrase may identify an input; ambiguous diagnostics must remain visible without guessing a field. M11 should not regress this rule.

M11 is not a requirement to add a predetermined list of new Types. First identify which Types are genuinely needed, then use them to prove the extension path is understandable and fully tested.

## 3. Goals

### 3.1 Reliable validation and per-field state

- Keep invalid-field state visible without requiring a user to press **Locate**.
- Retain independent error state for each invalid field. Correcting one field must not silently clear another field's error.
- Recompute or clear a field's state when its value changes, when a relevant validation result arrives, or when its editor context/type is replaced.
- Preserve field identity across rerenders so a valid field does not lose or inherit the wrong error marker.
- Map errors using structured metadata such as definition, editor section, field key/path, action index, trigger setting, severity, and diagnostic code where available. Do not infer a field from arbitrary words in prose.
- Handle multiple errors for one field, multiple invalid fields, warnings, unmappable parser diagnostics, and stale/asynchronous results consistently.
- Keep the full authoritative diagnostic list in Review; transient toasts supplement the inline field state rather than replace it.
- Distinguish validation failures from network, permission, stale-draft, and unexpected internal errors, with actionable messages that do not expose secrets or stack traces.

### 3.2 Add new Types with low friction

- Define a single authoritative schema/registration contract for supported Types.
- Give each Type a stable ID, label/help metadata, field schema, required/optional rules, input hints, and any special capabilities needed by the editor.
- Reuse the same Type/schema metadata for form rendering, validation presentation, draft serialization, and tests where practical.
- Keep true domain-specific behavior in typed handlers or parser/factory implementations rather than disguising it as generic field configuration.
- Make missing or unknown Type metadata fail visibly and safely; never silently drop fields or rewrite YAML to an incomplete shape.
- Add tests proving an additional Type can be registered and used without unrelated UI code changes, while preserving all current Types and hand-maintained YAML compatibility.

## 4. Candidate Workstreams

The following are the expected workstreams. They are planning scope, not permission for a broad rewrite; the Tech Lead must approve bounded tasks before implementation.

### M11-A — Structured validation diagnostics

Review the current parser/validator feedback path and add structured field/path identity where it can be known at the source. Prefer a typed field key/path over parsing English diagnostic text. Keep original messages intact for people and for diagnostics that cannot be mapped safely.

Deliverables to consider:
- A structured diagnostic model that can represent severity, code, file, definition, route/action index, field key/path, and user-facing detail.
- A mapping layer from existing parser problems to structured diagnostics without weakening or replacing parser validation.
- Explicit treatment of unmappable diagnostics: show the original error and offer Review navigation, but do not highlight an arbitrary input.

### M11-B — Per-field validation-state lifecycle

Define how field state is created, retained, replaced, and removed across input changes and UI renders.

Deliverables to consider:
- A field-state model keyed by stable editor context + field path (and action index where applicable), not a document-wide duplicated DOM ID.
- Deterministic precedence when a field has both an error and warning.
- Correct handling of input edits, type changes, action add/edit/reorder/remove, switching definitions, validation response ordering, and editor rerender.
- Accessible state via `aria-invalid`, visible styling, focused Locate behavior, and a useful error description.
- No stale red markers or toasts after a field is valid; no disappearance of unrelated field errors before they are resolved.

### M11-C — Extensible Type/schema contract

Inspect current `CommandSchema`, `ActionSchema`, trigger models, renderers, and parser/factory code before choosing the extension seam.

Deliverables to consider:
- A documented contract/registry for a Type's stable ID, labels, supported fields, requiredness, help/input metadata, serialization expectations, and capability flags.
- Clear separation between generic schema-driven behavior and genuinely Type-specific runtime logic.
- Removal of duplicated Type lists where one authoritative source can be safely reused.
- Safe unknown-Type handling and compatibility tests for existing configuration files.
- A small proof-of-extension using one additional or test-only Type selected during planning, demonstrating that the normal path does not require editing a long chain of unrelated conditionals.

Do not force every behavior into a universal field schema. Types with distinct semantics may require specialized Java handlers; the goal is a documented extension point, not an abstraction that obscures behavior.

### M11-D — Integration and verification

- Add focused tests for diagnostic creation, field mapping, per-field lifecycle, and Type registration/rendering.
- Test at least two simultaneously invalid fields and prove fixing one leaves the other marked.
- Reproduce the M10 regression case where `missing required field 'command'` must never select `message`.
- Test ambiguous diagnostics and verify they remain readable without false field targeting.
- Verify new Type metadata is used consistently by the UI and backend, and existing Types remain backwards-compatible.
- Run targeted checks and the full regression script on the exact integration revision when the environment allows it.
- Perform real-browser verification for focus, accessible state, rerenders, multiple errors, and switching between Types. Report real-proxy validation separately if any change touches runtime parsing or execution.

## 5. Non-goals

Unless separately approved, M11 does not include:
- Rewriting all command, action, and trigger parsers or changing runtime semantics.
- Replacing authoritative parser validation with browser-only validation.
- Adding speculative Types without a concrete use case and agreed definition of their behavior.
- Creating a plugin system for arbitrary third-party Types or executing untrusted Type definitions.
- Rewriting the whole editor UI framework or introducing a large frontend dependency.
- Silently migrating or dropping unknown YAML fields from existing configuration.
- Weakening draft isolation, permission checks, confirmation, stale-write protection, backup/rollback, or safe apply behavior.

## 6. Prioritization and Delivery Shape

Before implementation, the Tech Lead should:
1. Collect reproducible validation failures and identify the next realistic Type(s) that need to be supported.
2. Trace how current schemas, parser factories, server DTOs, browser forms, and serialization share or duplicate Type information.
3. Define a small first batch. Prefer structured diagnostics and a stable schema contract before broad UI refactoring.
4. Write task-specific acceptance criteria and identify which Type is used to prove the extension path.
5. Keep validation work and Type-extensibility work independently testable; integrate them at a defined seam rather than combining unrelated refactors.

Suggested phases:
- **M11a — Architecture and failure inventory:** map current validation/data paths and identify real extension needs.
- **M11b — Structured diagnostics and field-state model:** implement focused validation improvements with regressions.
- **M11c — Type schema/registration seam:** implement the smallest proven extensibility path and migrate only approved Types.
- **M11d — Integration, compatibility, and docs:** run regression suites and document how a future Type is added and tested.

These phases may be adjusted by the Tech Lead after code inspection.

## 7. Acceptance Criteria

M11 is complete only when the approved tasks demonstrate the following applicable behaviors:

- An identified invalid field is marked immediately and stays marked until its own value is corrected or a relevant new validation result changes its state.
- Fixing field A does not clear still-invalid field B.
- The field identity in a diagnostic remains correct across re-render, action edit/reorder, type switch, and definition navigation.
- `command` diagnostics never map to `message` merely because both words occur in the same prose.
- Unmappable diagnostics are shown verbatim and never highlight an arbitrary field.
- Multiple diagnostics, error/warning precedence, stale responses, and empty/unknown validation results have deterministic tests.
- A new Type can be added through the documented schema/registration contract, with only genuinely Type-specific runtime handling added where necessary.
- Form rendering, required-field feedback, and serialization use the expected metadata for the new Type.
- Every existing Type and representative legacy YAML fixture passes backward-compatibility tests.
- Full regression results and real-browser results are reported honestly on the exact revision; unrun checks are not described as passing.
- Existing permissions, draft isolation, Review/apply, confirmation, unknown-field preservation, and rollback guarantees remain intact.

## 8. Developer Guardrails

- Inspect the current code and tests before introducing new interfaces; this scope is not a substitute for source analysis.
- Reuse shared schemas and parsers. Do not create a parallel hand-maintained Type list if an authoritative one can safely supply it.
- Keep field paths stable and explicit; avoid deriving identity from visible labels or arbitrary diagnostic wording.
- Treat server validation as authoritative. Client-side checks are for immediate feedback only.
- Add regression coverage with each behavior change, including errors and edge cases.
- Keep changes small and independently reviewable. Report exactly which tests ran and which need a real browser or proxy.
