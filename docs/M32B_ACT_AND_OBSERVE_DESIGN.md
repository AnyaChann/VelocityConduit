# M32b — Act and observe: design note

**Status:** Implemented 2026-11-30 at code level (automated check: `M32bCheck`). Part of [M32](M32_PUBLIC_API_SCOPE.md),
on top of [M32a](M32A_FOUNDATION_DESIGN.md). Decisions 3 (callable = chain target with `external: true`), 4 (an addon
writes only its own variables, 16 of them per player on top of the 32) and 5 (no cancellable event) apply.

M32b lets another plugin act where the admin allowed it and hear what happens. It adds one trigger setting,
`external`, and nothing else to the YAML.

## 1. `external: true`

A trigger setting that applies to chain targets only (`capability:chain_target`, so `on: chain` or a list that holds
`chain`), default false: no existing trigger becomes callable. Written anywhere else it is ignored with a warning, as
`cancel` and `arguments` are. It is registered like every other setting, so both editors offer it from the registry
(group *Where it runs*, a yes/no control), the review shows it as any changed line, and the parsers and editors agree
on it in `M13F5Check`'s sweep.

## 2. Acting

`ConduitApi` gains two handles, bound to the calling plugin (its main instance, looked up as for `registrar`):

| Call | Does |
|---|---|
| `triggers(plugin).run(trigger, player)` | Starts a loaded trigger that is a chain target with `external: true`, for an online player. Returns a `CompletableFuture<RunResult>`: `RAN`, `SKIPPED` (its conditions, `once`, `max_times` or cooldown said no; the reason as in the run history) or `REFUSED` (not loaded, not callable, the player offline, the rate limit). The work runs on the proxy's scheduler, never on the caller's thread. |
| `triggers(plugin).resetCounters(player, trigger)` | Forgets one player's `once` / `max_times` / cooldown for a callable trigger, as `/velocityconduit state reset` does. False when nothing was reset, or when the trigger is not loaded or not callable: a plugin cannot re-arm a reward the admin did not hand it. |
| `variables(plugin)` | `get(player, name)` and `all(player)` read any variable; `set(player, name, value)` and `remove(player, name)` write only names in the plugin's namespace (`<namespace>_…`). |

A run takes the trigger runtime's own path (the one an interval run takes): conditions, then the limits, a fresh chain
with its own budget, the actions with their `on_failure` / `on_error`. Its event is `chain`. The run history names the
plugin: "started by the plugin quests-plus", or the reason followed by it when it was skipped; a plugin that asks for a
trigger which is not callable is recorded as a skip ("asked to start it, but it is not marked external: true") so the
admin sees it. Unknown names and rate-limited calls are not recorded (a plugin could otherwise fill the history).

Before the API is ready, `run` throws an `IllegalStateException` (as `registrar` does after its window); the reads
answer empty as in M32a.

**Rate limit.** Each plugin may start 20 triggers in any one second; the 21st is `REFUSED` with that reason.

## 3. Variables: namespace and quota

Variable names stay `[a-z0-9_]{1,32}` and values 256 characters, stored as given and shown as plain text (M17F, M27).
A plugin that asks for `variables(this)` claims its namespace. From then on each variable belongs to a pool: the
namespace it starts with (the longest one when two match), or the shared pool. A new variable is refused when its pool
is full: 16 for a plugin's pool, 32 for the shared one, whoever writes it (an admin's `set_var` may write into a
plugin's variables). With no plugin, every variable is in the shared pool and nothing changes. A plugin's variables
written before a restart count in the shared pool until the plugin claims its namespace again, which it normally does
while the proxy starts.

`set` throws `IllegalArgumentException` for a name outside the namespace or a value too long, and
`IllegalStateException` when the pool is full.

## 4. Observing

Three events, posted with `fireAndForget` (VelocityConduit never waits; none can be cancelled):

| Event | Posted | Carries |
|---|---|---|
| `ConduitTriggerRunEvent` | for every decision the run history records, from the history's listener (beside `/velocityconduit debug`) | the decision as a `RunRecord` (count 1) and, for a run started through the API, the plugin |
| `ConduitCommandUseEvent` | when a player uses a command definition and holds its permission, from the executor every registered command runs through | the command, the subcommand reached, the player, the label typed (name or alias) and the whole line |
| `ConduitDefinitionsLoadEvent` | after the first load, `/velocityconduit reload`, and every reload Weditor or the chat editor makes (apply, restore, import, the rollback of a failed write) | the cause (`STARTUP`, `RELOAD`, `EDITOR`), whether the new definitions went live, the commands and triggers now live, the errors and warnings |

`ConduitDefinitionsLoadEvent` for the start is posted right after `ConduitReadyEvent`.

## 5. Checks

`M32bCheck` drives the real trigger runtime (as `M20HistoryCheck` does) and the real state store: a callable trigger
runs, is skipped by its conditions and its `once`, and the history names the plugin; a trigger without `external` or
not on `chain` is refused (and recorded), an unknown one and an offline player are refused (and not recorded); the
rate limit; `resetCounters` re-arms only a callable trigger; variables (namespace, both pools, `set_var` unchanged
without plugins, the quota shared with `set_var`, literal values, refusals); the parser and the editor's schema for
`external`; each event, its contents and that it is posted without waiting.
