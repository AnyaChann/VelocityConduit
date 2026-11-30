# M32a — Public API foundation: design note

**Status:** Implemented 2026-11-30 at code level (automated checks: `M32ApiCheck`, `ApiBoundaryCheck`). Real-proxy
acceptance (section 7) is still to do. Part of [M32](M32_PUBLIC_API_SCOPE.md); every decision of its section 12 was
taken as recommended on 2026-11-30.

M32a lays the ground the rest of M32 builds on: the public package, how an addon reaches it, the start-up window in
which an addon may register, read-only snapshots, the `-api` jars and the check that keeps the contract honest. It adds
no YAML, no setting and no console line; a proxy without addons starts and behaves as before.

## 1. The public package

`com.bachcter.velocityconduit.api` (and `api.event`) is the whole contract. Everything else in the jar stays internal.

| Type | What it is |
|---|---|
| `ConduitProvider` | `get()` (throws `IllegalStateException` while VelocityConduit is not running), `find()` (an `Optional`). `register` / `unregister` are for VelocityConduit itself and refuse an implementation from another class loader. |
| `ConduitApi` | `apiVersion()` (1), `pluginVersion()`, `isReady()`, `definitions()`, `integrations()`, `history()`, `registrar(plugin)` |
| `Definitions` | the live commands and triggers: `commands()`, `triggers()`, `command(name)`, `trigger(name)` |
| `CommandInfo`, `TriggerInfo`, `IntegrationInfo`, `RunRecord` | read-only views; interfaces, so later revisions can add methods with a default |
| `History`, `HistoryQuery` | the run history (M20), newest first, filtered by trigger or player, 1 to 500 lines |
| `ConduitRegistrar` | an addon's handle for the registration window: its plugin id, its namespace (`<id>_`, a `-` becomes `_`), `isOpen()`. M32c adds what can be registered. |
| `event.ConduitReadyEvent` | posted once when the definitions are loaded and the API answers in full |
| `Experimental` | marks what may still change; the whole package carries it until 1.8.0 (decision 7) |

Info types are interfaces rather than records: a record's canonical constructor changes when a component is added,
which would break the additive rule. Enums (`IntegrationInfo.State`, `IntegrationInfo.Kind`, `RunRecord.Outcome`) may
gain constants (M32c adds `Kind.ADDON`); the Javadoc says so.

What `Definitions` lists is what is **loaded**: a disabled definition or one with errors is not live and is not
listed, exactly as `/velocityconduit commands` and `triggers` show. Each read is a fresh immutable copy of the live set,
so it follows `/velocityconduit reload`, an editor apply, a restore or an import.

## 2. Reaching the API

`ConduitProvider` holds one implementation in a static field. `register` accepts it only when its class comes from the
same class loader as `ConduitProvider`, which is VelocityConduit's own: an addon cannot replace it, and an addon that
wrongly shades the API gets its own empty copy and a clear `IllegalStateException` instead of a half-working one.

The implementation lives in the internal package `com.bachcter.velocityconduit.addon` (`ApiService`, `AddonWindow`,
`ApiViews`).

## 3. Two-phase start

Velocity's source (both `dev/3.0.0` and `dev/4.0.0`, read 2026-11-30) settles the facts section 5 of the scope relied on:

- `PostOrder` maps to numbers (FIRST 32766, EARLY 16383, NORMAL 0, LATE -16384, LAST -32767); handlers run from the
  highest number down. Handlers with the same number keep registration order (a stable sort), and the plugins' main
  classes are registered in load order, dependencies first.
- The handlers of one event run one after the other, async ones included: the next starts when the previous finished.
- `ProxyInitializeEvent` is fired and joined **before** the proxy binds its port: no player can connect during it.
- On 3.4 and later `order` is read when `priority` is left at its default (0); on 3.3.0 `priority` is read only with
  `order = CUSTOM`. So `@Subscribe(order = PostOrder.FIRST)` and `order = PostOrder.LAST`, with no `priority`, mean the
  same on every supported Velocity. (`order` is deprecated in the API, not ignored; the two methods suppress the warning.)

`VelocityConduit` therefore has two handlers of `ProxyInitializeEvent`:

| Handler | Order | Does |
|---|---|---|
| `openApi` | `PostOrder.FIRST` | sets `instance`, creates the `ApiService` and publishes it through `ConduitProvider`; the registration window is open. Nothing else: no file is read, nothing is printed. |
| `onProxyInitialization` | `PostOrder.LAST` | closes the window first, then everything it did before, unchanged and in the same order (configuration, state, integrations, registries, triggers, commands, Weditor, `proxy_start`); at the end the API becomes ready and `ConduitReadyEvent` is posted (`fireAndForget`, never awaited). |

An addon registers in its own `ProxyInitializeEvent` handler at any order but `LAST` (or in its constructor). A
registration after the window throws an `IllegalStateException` that names the window. Before the API is ready, the
reads answer empty and `isReady()` is false.

What changes for a server: VelocityConduit's start-up lines print after the other plugins' `ProxyInitializeEvent` work
instead of in the middle of it, and the integrations are discovered after every other plugin's ordinary
`ProxyInitializeEvent` handler has run, VeloAuth's included, whatever the plugins' load order. Players see nothing: the port
opens after both phases. `VelocityConduit.instance` is set in the first phase, so it is never null later than before.

## 4. Thread-safety

Every API method may be called from any thread. `CommandsManager` now swaps its command list and subcommand map as
whole immutable values (volatile), as `TriggerManager` already swaps its trigger set, so a read during a reload sees
either the old set or the new one. The run history was already thread-safe. A command's source file and registry type
id are now kept on the loaded command (`BaseCommand.file()`, `typeId()`) so the API can show them.

## 5. The `-api` jars

The same Maven module builds, beside the plugin jar, `velocity-conduit-<version>-api.jar` (the API package only) and
`velocity-conduit-<version>-api-sources.jar`, with `maven-jar-plugin` (already used; no new build plugin, no library).
`release.yml` attaches both to the GitHub Release. Javadoc and the JitPack coordinates come with the guide (M32e).
Modrinth still gets the plugin jar only.

## 6. Checks

- **`ApiBoundaryCheck`.** The API sources import only the API itself, `java.*`, the Velocity API and Adventure, and name no
  internal class; no public signature (reflection over the compiled classes, generic types included) mentions an
  internal type; the package carries `@Experimental`; the `-api` jar holds the API package and nothing else (when the
  jar was built). Every public signature is compared with `tools/check/fixtures/api-signatures.txt`: a signature that
  disappeared or changed fails (apiVersion 1 only grows), and so does a new one until the fixture is refreshed with
  `VC_UPDATE_FIXTURES=1`, so a change to the contract is always a deliberate, reviewed diff.
- **`M32ApiCheck`.** The provider before, during and after a run, and its class-loader guard; the API before it is
  ready (empty reads, `isReady` false); the registrar (plugin lookup, namespace, the same handle twice, refusal of a
  non-plugin, of VelocityConduit itself and after the window); the snapshots against definitions parsed by the real
  parsers (names, events, aliases, type ids, subcommands, files, immutability, a reload seen by the next read); the
  history queries and their bounds; `ConduitReadyEvent` posted once, after `isReady`; and the two handlers' effective
  order computed the way Velocity does, with the `priority` default of the Velocity API on the classpath, so step 7
  checks it against 3.3.0 and 4.3.1.

## 7. Real-proxy acceptance (to do, with the owner)

A check cannot run Velocity's own event manager. On a real proxy (3.3.0 or later, and 4.x), with a small test plugin
that declares `@Dependency(id = "velocityconduit")` and, in its own `ProxyInitializeEvent` handler, calls
`ConduitProvider.get().registrar(this)`:

1. The call succeeds and `isOpen()` is true; the same call from a handler with `order = PostOrder.LAST` throws.
2. A `ConduitReadyEvent` listener sees `isReady()` true and the loaded definitions.
3. Without the test plugin, the start-up output and behaviour match 1.6.1 apart from where VelocityConduit's lines
   appear; VeloAuth, if installed, is still `ACTIVE`.

M32e ships the example addon that makes this a one-jar test.
