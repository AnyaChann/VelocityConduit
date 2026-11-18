# M16b — Configuration, commands, isolation and dependency report: design note

**Status:** Implemented at code level; automated checks `M16bCheck` and additions to `M5Runtime`. Not yet run on a real proxy. Scope: [M16](M16_INTEGRATION_OVERHAUL_SCOPE.md); foundation: [M16a](M16A_INTEGRATION_MANAGER_DESIGN.md).

## 1. Configuration

```yaml
integrations:
  veloauth: auto          # auto | off
  call-timeout: 1s        # 100ms-10s
  failure-threshold: 20   # errors per minute, 0-1000, 0 = never switch off
```

- Parsed by `IntegrationSettings.parse` in `ConfigManager` on every load. A missing section keeps today's behaviour. A wrong value is a **warning** and falls back to its default (it never switches an integration off by accident); unknown ids and `proxy` are warned about and ignored. A bare YAML `off` is the boolean false and is accepted.
- `veloauth: off` is read at start-up. Changing it needs a restart (events and conditions are fixed at start-up, M16 decision 2). `call-timeout` and `failure-threshold` are read live, so a reload applies them.

## 2. Isolation

| Mechanism | Behaviour |
|---|---|
| Delivery gate | Data an integration hands over passes a gate: dropped when the integration is not ACTIVE; a throwing listener is one counted error, never thrown. |
| Error limit | More than `failure-threshold` errors in a rolling minute switch that integration to FAILED (reason shows the count) and drop its events. Others are unaffected. |
| Rate-limited log | One log line per integration per minute (every error is still counted); the switch-off itself is always logged, with the command to turn it on. |
| `call(id, read, fallback)` | Runs a possibly blocking read on a daemon pool (at most 4 threads), abandons it after `call-timeout`, counts it as an error and returns the fallback. Not used by VeloAuth (its reads are plain getters); it is the entry point future providers (M16d) use. |

The VeloAuth event path is **guarded but not timed**: an event is delivered on Velocity's thread and cannot be abandoned. Only bounded reads through `call` are subject to `call-timeout`.

## 3. `/velocityconduit integrations` (admin permission, no new node)

- *(none)*: every integration with state, version and the reason when it is not active.
- `info <id>`: state, kind, version, reason, error count, last error, and which loaded triggers depend on it.
- `check`: re-detects without rebinding (`Integration.probe`, no console output), re-arms an integration the error limit switched off, and compares the config with what start-up used. A difference is reported with "restart the proxy": nothing is rebound or unbound at runtime.

## 4. Dependency report

`TriggerEventRegistry.Event` has a new `requires` (integration id), set for `auth_success` (`veloauth`). When triggers load or reload, each trigger whose event requires an integration that is not ACTIVE gets one warning that names the state (not installed / unreadable / switched off after errors / off in config) with a stable diagnostic code: `integration.unavailable`, `integration.incompatible`, `integration.failed`. The trigger stays valid and editable and never fires, as before. `TriggerManager.authEvents(boolean)` remains as a shortcut for tests; production passes the manager's reports.

**Follow-up (conditions and placeholders).** `IntegrationDependencies.warn` runs at every load and reload over the raw YAML of commands and triggers: a key under `conditions` / `proxy_conditions` that names a condition marked as needing an integration (today `auth_method`), and any `%placeholder%` (or `%name:argument%`) of an integration, give one warning per definition, integration and item, with the same three diagnostic codes and a state-specific text. Disabled definitions are skipped; the definition always stays valid. The same warnings (events too) are also produced while a draft is validated: `DraftValidator.Context` carries the integration view, and `parse`, `validate` and `validateAll` add them for both the draft and the baseline, so Review shows only the ones the edit introduces or that belong to the edited definition, as it does for every other warning. A context with no view (tools, tests) adds nothing. They are warnings only and never block Apply. Check: `M16DependencyCheck` (18).

The per-integration console line at start-up came with M16f.

## 5. Checks

`M16bCheck` (32): config defaults, valid and invalid values, quoted/bare `off`; gate; rate-limited logging with a fake clock; the limit at exactly N errors; reset by `check`; mode and detection changes needing a restart; threshold 0; `call` value, exception, timeout and unknown id. `M5Runtime` now asserts the warning text and diagnostic code for each non-active state.
