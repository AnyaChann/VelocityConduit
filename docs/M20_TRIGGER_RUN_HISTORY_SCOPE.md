# M20 — Trigger Run History: Scope

**Status:** Drafted 2026-11-22. Decisions in section 6 taken the same day (proposed defaults; the owner can change any of them before M20b). **M20a and M20b implemented 2026-11-22.**
**Milestone:** M20, following M19 (`1.2.0-beta.10`).
**Audience:** Project owner, Developer, QA.
**Primary outcome:** an admin can answer "did my trigger run, and if not, why?" without reading the console or reproducing the event: every trigger decision (ran, skipped and why, an action failed, a chain stopped) is kept in a short in-memory history, shown by `/velocityconduit history` and, in M20b, beside the trigger in Weditor.

## 1. Why

A trigger engine's first support question is "why didn't it run?". Before M20 the answer was in one of four places, or nowhere:

- **Nowhere** for the common cases. A trigger refused by its conditions, its cooldown or `once` / `max_times`, or a `server_switch` whose `from` / `to` did not match, is skipped silently (`TriggerManager.fire`, `evaluate`): correct behaviour, but indistinguishable from "the event never happened".
- **The console**, for chain stops and action errors (`log.trigger.chainStopped`, `log.trigger.failed`), mixed in with every other plugin's output.
- **The dry run** (M9-F2) answers "would it run for this player now?", not "what happened at 21:03?", and cannot reproduce a `chance` roll or a cooldown that has since expired.
- **`state.json`** holds counters, not reasons.

## 2. Goals

- Record, in memory, each decision the trigger runtime makes about a loaded trigger: **ran**, **skipped** (with the reason: the server filter, the first condition that did not hold, the cooldown, `once` / `max_times`, the proxy conditions, a chain call refused), **failed** (an action failed or threw, with the action and the reason) and **stopped** (a chain stopped: missing target, target not listening to `chain`, a chain limit, out of stack).
- Name the condition that failed, as written (`server: [lobby]`), from the same evaluation that decided, so a random `chance` roll is reported exactly as it was decided.
- Show it in the reader's language, from chat and the console (M20a) and in Weditor (M20b).
- Cost nothing noticeable on the hot path, and stay bounded whatever the triggers do.

## 3. Non-goals

- **No persistence.** History is lost on a proxy restart (it survives `/velocityconduit reload`). Persisting it would write player names to disk on every event, for a diagnostic aid.
- **No new setting.** The size is fixed (section 6, decision 2).
- **Not recorded:** a `command` trigger whose pattern did not match the typed command (that would record every command every player types), and triggers that are not loaded (disabled or with errors): the history view says so when it is asked about such a trigger instead.
- No metrics, charts or export.

## 4. Workstreams

### M20a — Recorder and `/velocityconduit history` — implemented 2026-11-22

1. `RunHistory` (`triggers/`): a bounded, thread-safe, insertion-ordered record of entries `{first, last, count, trigger, player (or the proxy), event, outcome, detail}`. A decision identical to an existing entry (same trigger, player, event, outcome and detail) is **merged** into it (count + 1, newest time, moved to the newest position) instead of added, so an interval trigger that is skipped for the same player every minute takes one line, not hundreds.
2. `Condition#failure(ConditionContext)`: the condition that made a test fail, as written, or null when it passes. `ConditionParser` builds every leaf and group so that `failure` and `test` are the same single evaluation (`all` reports its first failing entry, `any` the entries that all failed, `not` the group that held). `TriggerManager.evaluate` uses `failure` instead of `test`, so the reason is the decision.
3. `TriggerManager` records at every decision point: `fire` (events), `command`, `runInterval`, `runProxyWide` (schedule and proxy-wide intervals, proxy conditions), the chain (`start`, a refused call and its retries, `abort` / `limit` / `outOfStack`), `handleIssue` (action failure and error, with or without an `on_failure` / `on_error` handler) and the catch-all exception paths.
4. `/velocityconduit history [trigger <name> | player <name> | clear]`, permission `velocityconduit.admin` like the rest of the root: the newest 15 matching entries, newest first, one line each (time, outcome, trigger, player, event, reason, `×N` for merged entries) with hover text for the first and last time. Asked about a trigger with no entries, it says whether that trigger is loaded and which events it listens to. Console and chat, English and Vietnamese.
5. Check: `M20HistoryCheck` drives the real `TriggerManager` with fake players (as `M17ICheck` does) through every outcome above, the merge rule, the capacity bound, the `chance` single-evaluation rule and the chat command's rendering.

### M20b — Weditor: "Recent runs" beside the trigger — implemented 2026-11-22

1. `GET /api/history?trigger=<name>`: the trigger's entries, details rendered in the session's language; read-only, browse permission.
2. A foldable **Recent runs** section on the trigger's detail page, fetched when it is opened and by a refresh button (never on a timer), with the same "not loaded / listens to" hint when it is empty.
3. Mock server support and a `web-browser-acceptance.cjs` block; English and Vietnamese; a Wiki section.

**Result.** `WebServer.handleHistory` (`GET /api/history?trigger=`, browse permission, at most 50 entries) sends each entry's times, count, outcome, event and player name (never the id), and its reason as English text plus `{key, params}`, which the page renders with `renderServerText` in the active language; the answer also carries `loaded` and `events` for the empty state. `historyFold` (`app.js`) adds a folded **Recent runs** section at the end of every trigger's detail; its open state is remembered like the Preview fold, it fetches on open and on Refresh only (one request at a time), and each row shows the time (first / last on hover), an outcome badge, the player (or *proxy*), the event, `×N` and the reason. `web-browser-acceptance.cjs` (13 new assertions) covers no fetch while folded, one fetch on open, Refresh, no timer, every outcome, the empty and not-loaded states, Vietnamese and axe-core; it ran green locally (229 passed) with the CI's Playwright 1.63.0 / axe-core 4.14.0, the first local run of the browser checks, M19's included. Wiki: a *Recent runs* section on the Commands and Triggers page (en, vi).

## 5. Acceptance

- `tools/check/run.sh` / `run.ps1` pass, including `M20HistoryCheck` and `M13I18nWikiCheck` (every new key in both languages).
- On a real proxy: a trigger with a failing condition, one on cooldown and a `once` trigger each show the matching reason in `/velocityconduit history` after the event; a chain with a missing target shows the stop.

## 6. Decisions

1. **Decided 2026-11-22 — memory only.** Kept across `/velocityconduit reload`, lost on restart; `history clear` empties it. Reason: section 3.
2. **Decided 2026-11-22 — 500 entries, merged.** Fixed, no setting. With merging, 500 distinct lines is several days of a small network's joins; an entry is a few hundred bytes.
3. **Decided 2026-11-22 — one view per surface, no global Weditor page in M20.** Chat gets the global list with filters; Weditor gets the per-trigger list, where the question is asked. A global Weditor page can follow if the per-trigger one proves too narrow.
4. **Decided 2026-11-22 — the failing condition is named as written.** `server: [lobby]`, not a sentence per condition type: it matches the YAML the admin wrote and needs no translation per condition.
