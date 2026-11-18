# M16a — Integration Manager foundation: design note

**Status:** Implemented at code level; automated check `M16aCheck`. Not yet run on a real proxy. Scope: [M16 Integration Overhaul](M16_INTEGRATION_OVERHAUL_SCOPE.md).
**Goal:** put VeloAuth on a general life cycle without changing anything an admin or a trigger author can see.

## What changed

| Piece | Role |
|---|---|
| `Integration` | Contract: `id`, `displayName`, `kind` (`PROXY` / `PLUGIN`), `discover(Context)`, `start(Context, Services, errors)`, `stop()`. |
| `IntegrationState` | `DISABLED`, `ABSENT`, `INCOMPATIBLE`, `ACTIVE`, `FAILED`. |
| `IntegrationReport` | Immutable snapshot (id, name, kind, state, version, reason, error count, last error). No secrets. |
| `IntegrationManager` | Runs the three phases over every integration, guarded. Exposes `reports()`, `report(id)`, `isActive(id)`. |
| `ProxyIntegration` | The Velocity proxy as an always-ACTIVE integration (reports the proxy version; contributes nothing yet). |
| `VeloAuthIntegration` | Discovery that used to live in `VeloAuthBridge.register/connect`. Same messages, same console lines. |
| `VeloAuthBridge` | Reflection reader unchanged (`create`, `handle`, ids). `registerWith` is now public; `register/connect` were removed. |

## Life cycle and startup order

```
StartupConsole "Integrations" section
IntegrationManager.discover()          ← new: BEFORE RegistrySet.build()
RegistrySet.builtIns().build()
TriggerManager created, TriggerListener registered
TriggerManager.authEvents(manager.isActive("veloauth"))   ← before the first load, as before
IntegrationManager.start(Services)     ← registers VeloAuth's event handler
… first load of commands and triggers …
onProxyShutdown → IntegrationManager.stop()
```

`discover` never registers a listener. It only finds the other side and checks its shape, so a later part of M16 can add vocabulary to the registry builder before it is frozen. `start` registers listeners and only runs for ACTIVE integrations, after the trigger runtime exists, so no event can arrive before it can be handled.

## Behaviour that must not change

- VeloAuth missing: ABSENT, same console line, `auth_success` triggers load with the same warning.
- Installed without the event: INCOMPATIBLE, same warning line. Event present but without `getPlayer()`/`getMethod()` of the right type: INCOMPATIBLE (before: the "could not connect" warning); nothing is registered either way.
- Active: one handler registered for VeloAuth's own event class, same "active" line, same data to `TriggerManager.authenticated`.
- A malformed event is reported through the error sink and never thrown into Velocity.

Small, intended differences: the Integrations console section is printed slightly earlier (before the registries are built); a failure while discovering or starting is logged with `log.integration.failed` instead of `log.veloauth.connectFailed` unless it is the shape check above; and `/velocityconduit` shows nothing new yet (commands arrive in M16b).

## Failure handling

- `discover`/`start`/`stop` are called inside `try { … } catch (Exception | LinkageError e)`. A throw in discover or start makes that integration FAILED (reason = message) and is logged once; the others carry on.
- The error sink given to `start` counts errors and remembers the last message. In M16a an error never changes the state; the circuit breaker and `call-timeout` are M16b.
- A disabled id is not discovered (state DISABLED). Configuration is wired in M16b; M16a passes an empty set. The PROXY integration cannot be disabled.
- Duplicate ids are refused when the manager is built.

## TriggerManager

`TriggerManager.authEvents(boolean)` stays: it only changes a load-time warning and is exercised by `M5Runtime`. It is now fed from `IntegrationManager.isActive("veloauth")`, so the manager's report is the single source of truth. Moving the auth vocabulary out of `ConditionParser`/`ConditionRegistry`/`TriggerEventRegistry` into the integration is M16c.

## Checks

`M16aCheck` (36 checks, fake plugins only): every state, exceptions and `LinkageError` in discover and start, a disabled and a proxy integration, error counting, stop after a failure, duplicate ids, and VeloAuth discovery against a real class loader (absent, no instance, missing event, wrong shape, right shape, event delivery end to end, non-events ignored). `M5Check` and `M5Runtime` run unchanged.

## Not done here (by design)

Configuration (`integrations:`), `/velocityconduit integrations`, circuit breaker and timeout, dependency report (M16b); placeholder registry and vocabulary contributions (M16c); proxy facts (M16d.1); Weditor view and docs (M16f). A real-proxy run with VeloAuth, before and after, is still to be recorded.
