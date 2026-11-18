# M10 — Web Editor UI/UX Implementation Notes

**Status:** Records the major interface changes implemented during M10 follow-up work. M10 is implemented at code level, but real-proxy validation is still preliminary; see [the milestone tracker](development/MILESTONES.md).

This document records user-visible behavior and design decisions that are easy to lose when the milestone tracker only records implementation and test status. It complements, rather than replaces, the [M10 scope and architecture reference](M10_WEB_EDITOR_SCOPE.md).

## 1. Explorer-style configuration navigation

The web editor's configuration navigation was reorganized around a familiar file-explorer model instead of presenting commands and triggers as a flat collection.

- Organize entries by YAML file, then by the definitions contained in that file.
- Use a collapsible tree so users can expand or collapse folders and YAML files as needed.
- Keep the tree usable with long names and paths, and allow the navigation and editor content to scroll independently.
- Use compact type, enabled/disabled, and draft indicators so status remains visible without overwhelming the definition names.
- Keep the layout responsive; on narrower viewports the workspace can move to a single-column arrangement.
- Use a compact **+** affordance beside the relevant folder to add a YAML file, rather than a large text button taking up explorer space.

The goal is to make the relationship between a definition and its source YAML immediately understandable, similar to navigating a project in an IDE.

## 2. Trigger Chain Explorer

Trigger-chain information is presented as a vertical, collapsible tree so administrators can follow links from one trigger to the next.

- Preserve the configured order and show the source YAML path for each trigger.
- Distinguish **`run_trigger`** from **`then`**: **`run_trigger`** invokes a target at its position in the action sequence, while **`then`** continues after the current trigger's actions have completed.
- Show targets even when they are disabled or do not declare **`on: chain`**, rather than hiding a potentially important reference.
- Stop expanding a branch when further expansion would be unsafe or misleading; do not recursively expand a loop indefinitely.
- Include concise in-context guidance explaining how trigger chains work.

This is a read/understandability aid. It must not imply that the explorer executes a chain or predicts runtime outcomes beyond what the configuration can establish.

## 3. Editor controls and visual hierarchy

Follow-up work focuses on clarity and recognition while retaining the established editor layout.

- Improve the visual distinction of actions such as **Enable/Disable**, **Add action**, **Save**, and related operations so primary and secondary actions are easier to scan.
- Prefer recognizable icons and compact status tags where they reduce clutter, while keeping accessible labels or tooltips for icon-only controls.
- Keep the interface relatively clean and avoid replacing the existing layout wholesale when a targeted affordance improvement is sufficient.
- Support longer content and independent scrolling instead of forcing the entire page into a fixed-height viewport.

These changes are intended to improve discoverability, not to change the underlying command/trigger semantics.

## 4. Validation feedback and field state

The editor's validation UI is being refined alongside M11's diagnostic and field-state work.

- Associate validation feedback with the actual invalid field and keep its state coherent as the user edits and the UI rerenders.
- Do not locate an error by jumping to a similarly named field.
- Avoid styling that makes an entire input group appear invalid when the diagnostic applies only to one field.
- Keep the error message actionable and visually distinct from ordinary helper text.

The precise field/error presentation should be considered part of the M11 validation work, not evidence that every visual edge case has already passed regression testing.

## 5. YAML ownership and UI consistency

The web mock and editor behavior must follow the same source/ownership rules as the real editor:

- An editor-created or editor-managed YAML source remains editor-managed after a rename; ownership must not be inferred solely from a filename prefix.
- A manually maintained underscore-prefixed YAML file must not be silently reclassified as editor-managed after restart.
- The **Add YAML** flow should communicate that the editor manages the created source and explain the applicable naming/source policy.
- Draft, source, and enabled/disabled indicators should reflect the real editor registry rather than mock-only assumptions.
- The editor's confirmation/apply controls should follow the actual change set and authorization workflow; do not ask for confirmation when there is no diff.

These are UX-visible consequences of the source registry and apply-safety rules, not merely styling details.

## 6. Validation status and remaining caution

The implementation has received code-level checks, and a real-browser smoke test was reported on 2026-10-22. The project owner has also begun preliminary testing of M10–M11 on a real Velocity proxy. This is not a claim that every responsive layout, validation state, chain edge case, or browser interaction has been exhaustively tested.

Before treating the web editor as fully validated:

1. Rerun the full regression suite against the exact release candidate.
2. Complete the real-proxy pass for M10–M11.
3. Verify that type-specific controls remain available when switching between command types, including **sequence**.
4. Recheck field-level error presentation, long YAML paths/names, narrow layouts, and chain loops/disabled targets.

Record new UI changes here when they materially alter navigation, interaction, validation feedback, or the source/ownership model. Keep release validation status in [the milestone tracker](development/MILESTONES.md).
