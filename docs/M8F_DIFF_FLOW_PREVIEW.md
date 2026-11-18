# M8-F1 — Configuration Diff and Static Execution Flow Preview

**Status:** Implemented (F1 of the M8 Execution Flow Preview)
**Scope:** the two read-only previews the editor shows before a save: a configuration **diff** and a static,
non-executing **execution-flow preview**. This is F1 from [docs/M8_ADMIN_CONFIG_EDITOR.md](M8_ADMIN_CONFIG_EDITOR.md) §5.
Contextual dry run (F2) and live tracing (F3) are **not** part of this change and are not implied to exist.

## What this adds

- `editor diff` — a semantic diff of the open draft against the file it was opened from.
- `editor preview` — a static flow preview of the open draft.
- Both views are also shown automatically before every confirmation.
- A **second, explicit confirmation** is required for destructive operations (delete, rename, delete-action) and for
  drafts that contain a privileged console action.

No backend plugin/mod is involved. The existing parser/validator remains the single source of truth: the preview is
built from the models the real loader produces, and it never executes, simulates, or mutates anything.

## Configuration diff (`DraftDiff`)

`DraftSession` now snapshots the target file's YAML text when the draft opens (`baseText`). `DraftDiff.between` walks
the base tree and the current draft tree and reports, per path:

- `+` added, `-` removed, `~` changed, with before/after values.

The comparison is semantic, not textual, so:

- re-indentation and key reordering are not reported as changes;
- a field the editor does not understand (for example `x-owner`) is **not** reported as removed when it is untouched —
  this is the same unknown-field round-trip guarantee M8a proved, now visible to the admin;
- a list is compared element-wise, so an added or removed action shows up at its index.

## Static execution flow preview (`FlowPreview`)

`FlowPreview.preview` parses the draft in context through the real loader and derives:

- definition kind, name, command type / trigger events, and scope (player vs proxy);
- interval/schedule and limit information (cooldown, max_times);
- condition branches. Because no runtime context is supplied, conditions that depend on a player, server, permission,
  authentication state or proxy fact are reported **UNKNOWN**, never guessed;
- the action sequence in execution order, including delays;
- `then` / `run_trigger` links, `on_failure` and `on_error` handler branches;
- proxy-wide `proxy_conditions` for schedule/proxy-interval triggers;
- a **bounded chain graph** walked with the project's `chain.max-depth` / `chain.max-runs` limits (`ChainSettings`),
  which flags unresolved references and explains loops instead of expanding them indefinitely.

Result states are explicit and only used where they are meaningful:

| State | Meaning |
|---|---|
| **PASS** | reserved for a fully determined pass (not used to guess runtime branches) |
| **FAIL** | the draft does not validate, or a referenced trigger cannot run (missing/disabled/not `chain`) |
| **UNKNOWN** | a condition or call depends on runtime state, or a loop/bound was reached |
| **NOT SIMULATED** | a command action; in particular `player_command` with `runs-on: backend`, whose result the proxy cannot observe |

The preview never calls `Action.run`, never schedules anything, and never reads live proxy state. A `console_command`
or `player_command` step is described, not executed: the check suite includes a case proving a console command is
previewed successfully with no Velocity runtime present.

## Second confirmation

`EditorBrowser.needsSecondConfirmation(session, destructive)` is true when the draft contains a privileged console
action (`DraftInspector.hasPrivilegedActions`) or the caller flagged the operation as destructive. In that case the
first Confirm re-shows the diff and flow and asks again; only the second Confirm saves. The single-use confirmation
token still binds the save to the exact draft revision, so a stale button is rejected.

## Acceptance criteria (F1)

- Preview a draft without executing actions — **yes** (checks: `flow*`, `neverExecutes`).
- Show action order, delays, trigger links, condition branches and failure/error handlers where applicable — **yes**.
- Mark runtime-dependent branches unknown when there is insufficient context — **yes** (`[UNKNOWN]`).
- Bound loops and graph traversal using the project's chain safety limits — **yes** (`flowBounded`).
- Identify unresolved trigger references and configuration errors — **yes** (`flowRefsAndLoops`, `flowInvalid`).
- Include a second confirmation for destructive/privileged changes — **yes** (`secondConfirmation`).

## Verification

`tools/check/M8fCheck.java` is part of the regression suite (`tools/check/run.ps1`) and runs with no proxy or Velocity
runtime. `FlowPreview.formatDelay` and the diff/render helpers are covered by the checks.

## Non-goals

This change does **not** implement F2 (contextual dry run) or F3 (live execution trace), does not evaluate conditions
against a hypothetical context, and does not observe real execution outcomes.
