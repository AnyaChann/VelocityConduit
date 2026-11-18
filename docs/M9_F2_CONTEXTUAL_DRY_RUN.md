# F2 — Contextual Dry Run (M9 extension)

**Status: extension, not an M9 deliverable.** M9 scope stays as defined in
[M9_QUALITY_OF_LIFE_SCOPE.md](M9_QUALITY_OF_LIFE_SCOPE.md). F2 is an optional extension of the M8 editor and adds no M9
row to the milestone tracker or `README.md`.

## What it does

`/<root> editor dryrun [event <e>] [player <name>] [server <s>] [permission <node>] [auth <method>] [online <n>] [firstjoin <t|f>]`
traces the path the open draft's trigger would take for the hypothetical facts typed in chat. Each step is reported as
`PASS`, `FAIL`, `UNKNOWN`, `NOT_SIMULATED` or (actions) `WOULD_EXECUTE`. Contextual traces are also shown from the trigger view.

Code: `DryRun`, `DryRunConditions`, `DryRunContext`, `DryRunInput` (pure models in `editor/`), wired in `EditorCommand` and
`EditorBrowser`. Checks: `tools/check/M9aCheck`, `M9bCheck`, `M9cCheck`, `M9dCheck` (in `tools/check/run.sh` / `run.ps1`).

## Safety contract

A dry run executes no action, reads no runtime/`StateStore` state, edits no draft and writes no file. Stateful limits
(`cooldown`, `max_times`, loop counters) are only described, never evaluated or changed.

## Simulation limits

- **Event match:** the hypothetical event is matched against the trigger's `on` list. A mismatch is `FAIL` and traces no
  action; an absent event is `UNDETERMINED` (nothing is concluded).
- **`chain` event (not an event-start):** `chain` is a trigger type, not an event that starts a trigger. The runtime
  never starts a trigger with `chain`; it only enters one from a parent's `run_trigger`/`then` call. So
  `event chain` is `NOT_SIMULATED` with an explanatory message and never marks the root actions `WOULD_EXECUTE`, whether
  `chain` is the only `on` value or sits next to a real event. The `events:` line still lists `chain`, marked as not an
  event-start. To trace a chain-only trigger, dry-run the trigger that calls it and follow the `run_trigger` step.
  `join`, `first_join`, `server_switch`, `disconnect` and `auth_success` are the events that start a root;
  `interval` and `schedule` start their trigger on their own schedule and are matched as such.
- **`server_switch` `from`/`to`:** the dry run models no previous/current server, so a `server_switch` trigger with
  `from`/`to` filters is `NOT_SIMULATED`, never an implied `PASS`.
- **Uncertain conditions:** any condition whose shape the dry run cannot model is `NOT_SIMULATED`; a
  `NOT_SIMULATED` child dominates an `UNKNOWN` one. A condition on a fact the user did not supply is `UNKNOWN`.
  Actions are labelled `WOULD_EXECUTE` only when their trigger's conditions are known to `PASS`. If the condition
  result is `UNKNOWN` or `NOT_SIMULATED`, action prediction stops at that point; the trace never presents those
  actions as definite. The same rule applies when a root `server_switch` has `from`/`to` filters, because the
  hypothetical context does not model the previous server.
- **Command actions:** reported `NOT_SIMULATED` (the proxy cannot simulate them); `player_command` with `runs-on: backend`
  is called out specifically.
- **`run_trigger` chains:** bounded by `chain.max-depth` and `chain.max-runs`. A missing/disabled target or target
  that does not listen to `chain` stops the runtime chain, so later caller actions are marked not reached. If a called
  trigger's conditions are `FAIL`, `UNKNOWN`, or `NOT_SIMULATED`, the remainder is not predicted; the dry run does
  not expand retry/loop refusal behavior into a definite result. If chain expansion reaches a real cycle, the cycle is
  reported and further action prediction stops. Cycle detection uses only the current recursion path, so converging
  calls (diamond) are not mistaken for a cycle.

## Release gate

Real-proxy click-through of the dry-run editor flow must pass before any beta release; the pure and runtime checks do not
replace it.
