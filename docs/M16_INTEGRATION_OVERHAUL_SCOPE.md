# M16 — Integration Overhaul: an Integration Manager for other plugins and the proxy itself: Scope

**Status:** Scope agreed on 2026-11-08 (decisions in section 9). M16a, M16b, M16c, M16d.1 and M16f are implemented at code level (design notes [M16A](M16A_INTEGRATION_MANAGER_DESIGN.md), [M16B](M16B_CONFIG_COMMANDS_ISOLATION_DESIGN.md), [M16C](M16C_PLACEHOLDERS_AND_CONTRIBUTIONS_DESIGN.md), [M16D](M16D_PROXY_FACTS_DESIGN.md), [M16F](M16F_VISIBILITY_AND_DOCS_NOTE.md)); acceptance is tracked in [M16_ACCEPTANCE.md](M16_ACCEPTANCE.md). Delivery is deliberately small and fast: M16a, M16b, M16c, the proxy-facts part of M16d and M16f. External-plugin integrations beyond VeloAuth and the public API (M16e) are backlog. Each sub-milestone still needs a short design note before implementation (same rule as M15).
**Milestone:** M16, following M15.
**Audience:** Project owner, Tech Lead, Developer, QA.
**Primary outcome:** Replace the one hard-wired VeloAuth bridge with an **Integration Manager**: one place that discovers, validates, starts, isolates, reports and (where safe) switches off every connection between VelocityConduit and the outside world, whether that is another plugin's API or the Velocity proxy's own API. New integrations then become a registration, not an edit to `VelocityConduit.onProxyInitialization`.

## 1. Why — findings from the current code

Everything below was read from the current `main`, not assumed.

### 1.1 There is exactly one integration, and it is hard-wired

- `VeloAuthBridge` is the only integration. `VelocityConduit.onProxyInitialization` calls `VeloAuthBridge.register(this, proxy, triggerManager, logger)` directly, and the plugin declares `@Dependency(id = "veloauth", optional = true)`.
- It finds the plugin by id, loads `PlayerAuthenticatedEvent` by name in VeloAuth's class loader, reads three getters by reflection and forwards `(player, method, server)` to `TriggerManager.authenticated`. It does this well (never throws into Velocity's event system, degrades silently when VeloAuth is missing or too old), but none of it is reusable: discovery, version/shape checks, error reporting and the "is it listening?" flag are all written inside that class.
- The "is it available?" fact travels as a bare boolean (`TriggerManager.authEvents(boolean)`) that only changes a load-time warning. The auth knowledge is spread over `ConditionParser.AUTH_METHODS`, `ConditionRegistry` (`auth_method` leaf), `TriggerEventRegistry` (`auth_success`, `AUTH_METHOD_VALUE`) and `TriggerManager`. Adding a second plugin would copy that pattern four times.

### 1.2 The registries are closed on purpose

- `RegistrySet` is built once at startup (`RegistrySet.builtIns().build()`), is immutable, and has no runtime `register`/`unregister` (Gate A, enforced by `M13F*Check`). `docs/EXTENDING.md` states there is **no public API for other plugins**.
- So today an integration cannot add an event, a condition or an action without a code change in this plugin, and the order matters: discovery has to happen **before** `build()`, which is currently not the case (`VeloAuthBridge.register` runs after it).

### 1.3 Proxy facts are fixed

- Built-in placeholders are a closed set (`Usefuls.BASE_PLACEHOLDERS`: `player_name`, `player_id`, `player_ping`, `proxy_total_players`, `server_name`, `server_online_players`) and `ExecutionContext` fills them by name. The proxy knows far more (online count of a named server, backend ping/status, client brand, protocol version, virtual host, plugin list) that an author cannot reach.
- Nothing tells an admin which integrations exist, which are active, which failed to bind, or which triggers depend on a missing one. The only signal is a console line at startup and a warning on `auth_success` triggers.

### 1.4 What already protects us (and must be kept)

- Values inserted into messages are literal text components, never re-parsed as formatting (`ExecutionContext.format`).
- Privileged actions need `velocityconduit.editor.privileged`; Weditor and Chat share one editor core (M13F) driven by registry metadata; `M13F9Check` forbids id lists in editors.
- Reflection is wrapped so a malformed foreign event cannot throw into Velocity (`VeloAuthBridge.handle`).

## 2. Goals

- An **Integration Manager** that owns the lifecycle of every integration: detect → check compatibility → bind → report → isolate failures → unbind on shutdown.
- Two kinds of source behind one interface: **external plugins** (VeloAuth first) and the **proxy itself** (Velocity's API as a first-class, always-present integration).
- A single declarative way for an integration to **contribute vocabulary** (events, condition facts, placeholders) to the registries, with the rest of the plugin reading metadata, not ids.
- **Visibility.** An admin can see every integration, its state and the reason, and see which commands/triggers use something that is not available. Console and Chat first; Weditor read-only view second.
- **Fault isolation.** A broken or slow integration can never stall the proxy's event thread, break command execution or take down other integrations.
- **VeloAuth moves onto the manager with identical behaviour** (same events, same `auth_success`, same warnings), proving the manager before anything new depends on it.

## 3. Non-goals

- Changing the YAML schema of existing commands/triggers, or removing any existing event, condition or placeholder.
- Runtime hot-plugging of vocabulary. The registries stay immutable; integrations that add vocabulary are fixed at startup and a change needs a proxy restart (section 6).
- Loading code from outside the plugin, scripting, or any user-supplied class/JAR. Integrations are code shipped in this plugin.
- Compile-time dependencies on other plugins. Every external integration stays reflection-based and optional, as `VeloAuthBridge` is today.
- Any outbound network call, database or remote service (an integration talks to a plugin in the same JVM or to the proxy API only).
- Making Weditor able to edit integration settings in M16 (`integrations.*` is view-only there, like `editor.web.*`).

## 4. Workstreams

Delivery order is in section 9 (decision 1). Each part ships separately and keeps all existing checks green.

### M16a — Integration model and manager (foundation)

1. **Contract (internal, in `integration/`).**
   - `Integration`: `id` (stable, lower case), display name, `Kind` (`PROXY` or `PLUGIN`), the Velocity plugin id it needs (for `PLUGIN`), and a `bind(Context)` step that returns a result.
   - `IntegrationState`: `DISABLED` (config off), `ABSENT` (plugin not installed), `INCOMPATIBLE` (installed but the expected class/method/version is missing; reason text), `ACTIVE`, `FAILED` (bound, then errored beyond the threshold; reason text).
   - `IntegrationReport`: id, state, detected plugin version, reason, what it contributes, counters (events received, errors, last error time). Immutable; safe to hand to Chat and Weditor.
2. **`IntegrationManager`.**
   - Holds the ordered list of built-in integrations, reads `integrations.*` from `config.yaml`, discovers plugins through `proxy.getPluginManager()`, binds them, and exposes `reports()` and `report(id)`.
   - Runs **before** `RegistrySet.build()` so contributions (M16c) can be added to the builder. The current `VeloAuthBridge.register` call site moves into the manager.
   - Every call into a foreign class goes through one guarded wrapper (try/catch of `Exception | LinkageError`, error counter, rate-limited logging, optional circuit breaker, see M16b).
3. **VeloAuth migrates** to an `Integration` implementation. `VeloAuthBridge` keeps its tested reflection code; discovery, state and reporting move to the manager. `TriggerManager.authEvents(boolean)` stays (it only drives a load-time warning) but is fed from the manager's report ("can `auth_success` fire?"), so there is one source of truth. Design note: [M16A_INTEGRATION_MANAGER_DESIGN.md](M16A_INTEGRATION_MANAGER_DESIGN.md).
4. **Proxy integration (`PROXY`).** Always present, cannot be disabled, and the single home for facts that come from the Velocity API (section M16c). It exists so "the proxy itself" is modelled the same way as a plugin and appears in the same list.
5. **Tests.** Fake plugin containers and fake foreign classes (the existing `M5` approach) cover: absent, incompatible, active, throwing getter, `LinkageError`, double bind, shutdown unbind.

### M16b — Configuration, diagnostics and isolation

1. **Configuration (`config.yaml`).**
   ```yaml
   integrations:
     # auto: use the plugin when it is installed and compatible. off: never bind it.
     veloauth: auto
     # Calls into another plugin that take longer than this are abandoned and counted as an error (100ms-10s).
     call-timeout: 1s
     # After this many errors inside one minute an integration is switched to FAILED until reload/restart (1-1000, 0 = never).
     failure-threshold: 20
   ```
   Unknown ids under `integrations:` produce a warning, not an error. Defaults reproduce today's behaviour exactly.
2. **Commands.** `/velocityconduit integrations` (list), `/velocityconduit integrations info <id>` (state, version, contributions, counters, last error), `/velocityconduit integrations check` (re-run detection and report what changed; vocabulary changes still need a restart). Console-compatible syntax. Permission: the existing admin node, no new node (decision 6).
3. **Dependency report.** *(Events, conditions and placeholders are all covered since the dependency follow-up; see the M16b note.)* Reload and startup list every command/trigger that uses an integration that is not `ACTIVE` (for example "trigger `welcome-login` listens to `auth_success` but VeloAuth is `ABSENT`"). This generalises the current single warning and reuses `Problems` with stable `Diagnostic` codes (`integration.unavailable`, `integration.incompatible`, `integration.failed`).
4. **Isolation.** Foreign calls never run on the thread that does a player's work without a bound. Event bridges forward on the event thread but hand off to the existing scheduler and enforce `call-timeout` for any blocking read; a repeated failure trips the breaker for that integration only and logs once per minute, not per event.
5. **Startup console** (`StartupConsole`) shows one line per integration with its state, replacing the current ad-hoc VeloAuth lines. Localised (`en`, `vi`) through `Messages`. *Status: done in M16f (one uniform line per integration, from the reports).*

### M16c — Contributing vocabulary through the registries

1. **Contribution point.** An `Integration` may supply, at bind time and before `build()`, any of: trigger events, condition leaves, and placeholders (the registry entry types that already exist, plus a new `PlaceholderRegistry`, see 2). It cannot replace or shadow a built-in id; a duplicate fails startup validation of that integration only (state `INCOMPATIBLE`), never the plugin.
2. **Placeholders become a registry.** `Usefuls.BASE_PLACEHOLDERS` / `PROXY_PLACEHOLDERS` are re-expressed as built-in entries of a `PlaceholderRegistry` with a scope (`PLAYER`, `PROXY`), a name, a one-line description and a resolver. Existing names, fill order and literal-text insertion are unchanged (covered by the existing placeholder checks plus a golden test). Integration placeholders are namespaced `%<integration>_<name>%` to prevent collisions (for example `%proxy_server_online:lobby%`, final syntax decided in the design note).
3. **Editors read metadata.** Weditor and Chat list a placeholder, event or condition from registry metadata, with the integration that provides it and a clear "needs X" badge when that integration is not active. No id comparison in `app.js`, `WebViews`, `EditorBrowser` or `EditorCommand` (`M13F9Check` keeps enforcing it).
4. **VeloAuth vocabulary moves into the integration.** `auth_success` and `auth_method` are declared by `VeloAuthIntegration` (carrying `requires = "veloauth"`, the single source for dependency warnings, badges and `integrations info`); the core registries no longer name them. First marked-only, then moved (M16c note section 3a). The YAML grammar and diagnostics are unchanged (`M5Check` and `M13F*Check` pass without edits to expectations).
5. **Unavailable is valid, not an error.** As today for `auth_success`, a definition that uses an integration vocabulary item that is not installed still loads, warns, and never fires. It must remain editable and exportable, and an import must not be refused for it (M15b already treats unknown-but-valid content with a warning).

### M16d — Built-in proxy facts and the first new plugin integrations

**Only item 1 is in M16.** Items 2-5 are candidates for later; they stay out until a server needs them, and each would need a research note with the exact API, the version range and a compatibility test first (section 9, decision 3).

1. **Proxy integration facts** (no foreign plugin, lowest risk): online count and status of a named backend server, backend count, the player's client brand, protocol version and virtual host, and the player's previous server on a switch. Exposed as namespaced placeholders and, where it makes sense, condition leaves, all read-only and bounded.
2. **Permission and group data** (for example a LuckPerms-style API): a group / prefix / suffix placeholder and a `group` condition leaf, read through the plugin's API by reflection. Cached or asynchronous reads only; a miss returns empty text, never blocks.
3. **Placeholder bridge for the Velocity ecosystem** (for example MiniPlaceholders): resolve its placeholders inside messages, still inserted as literal text.
4. **Authentication and Bedrock-identity plugins** (a second login plugin, Floodgate-style data): only as an event or a fact source; never as a way to bypass VeloAuth's `auth_success` semantics.
5. Anything not on this list is backlog until a real server needs it.

### M16e — Optional public API for other plugins (potential, not implemented in M16)

Marked as a potential follow-up by the owner (2026-11-08): not part of this milestone's delivery, kept here as a design sketch for a later one (section 9, decision 1). It is the "manage APIs from other plugins" half of the idea in the other direction: other plugins call VelocityConduit. **Taken up by [M32](M32_PUBLIC_API_SCOPE.md) (drafted 2026-11-30), which supersedes this sketch.**

1. **Shape.** A small, versioned, additive-only Java interface obtained through the Integration Manager (for example a service looked up by interface, with an `apiVersion` integer):
   - read: `integrations()`, state of an integration, list of definitions (names only);
   - act: `fire(triggerName, player)` for a trigger that explicitly opts in with `external: true` (default false, so no existing trigger becomes remotely callable);
   - contribute (the only registry write path): `IntegrationProvider` objects offered **during a defined startup window** before `RegistrySet.build()`, never afterwards.
2. **Safety rules.**
   - A foreign plugin's contribution is untrusted: its placeholder values are literal text, its events cannot start a privileged action unless the trigger's own definition already carries the privileged permission gate, and it cannot read or write files in this plugin.
   - `external: true` triggers run with the same permission context as a console-started trigger; the player argument is checked to be online.
   - Rate limit and per-caller counters; a misbehaving caller is cut off like a failing integration.
   - Pure additive versioning: a field is never removed or repurposed within a major `apiVersion`.
3. **Packaging.** No separate API JAR in M16; the contract is a documented set of interfaces that foreign plugins reach by reflection or by compiling against a published subset (decision recorded in the design note). Documentation goes in `docs/EXTENDING.md` and the Wiki.
4. Until then `docs/EXTENDING.md` keeps saying there is no public API.

### M16f — Visibility in Weditor and Chat, documentation, hardening

1. **Weditor.** A read-only **Integrations** view (state badge, version, what it provides, which definitions depend on it), available to anyone with `velocityconduit.editor`. *Deviation: shown as a read-only section of the existing Configs tab, not as a tab of its own (see the M16f note).* No toggle in Weditor; enabling/disabling stays a `config.yaml` change (consistent with decision 8 of M15 about immutable settings from the web).
2. **Badges in the editors.** Done afterwards: Weditor's event cards and condition pickers show "Needs <integration>: <state>" when the integration is not active (see the M16f note). *Chat has no such picker, so nothing was added there.*
3. **Documentation.** New Wiki page *Integrations* (English and Vietnamese); `CONFIGURATION_REFERENCE.md` documents `integrations.*` and the new commands; `EXTENDING.md` gets a "How to add an integration" checklist that replaces the VeloAuth copy-paste pattern; parity matrix updated.
4. **Checks and acceptance.** See section 7.

## 5. Security and safety requirements (apply to every sub-milestone)

- **No new trust.** Anything returned by another plugin is untrusted text. It is inserted as a literal component, length-bounded, and never parsed as MiniMessage/legacy/raw formatting or as a command.
- **No new code paths to privilege.** An integration can contribute vocabulary, never bypass `velocityconduit.editor.privileged`, the validators or the review/apply path. Imported or edited definitions that use integration vocabulary go through the same checks as any other.
- **Never block, never throw.** Every foreign call is guarded, bounded by `integrations.call-timeout`, and failures are counted and rate-limited. A failing integration affects only itself.
- **Fail closed on shape, open on presence.** A wrong class or method shape means `INCOMPATIBLE` (nothing bound). A missing plugin means `ABSENT` and the rest of the plugin works unchanged.
- **Reflection hygiene.** Class lookup only in the target plugin's own class loader; no `setAccessible` on non-public members; no execution of methods other than the documented getters; no class loading from user input.
- **No secrets in reports.** Integration reports and logs contain plugin ids, versions, states and short reason codes, never tokens, IPs of players or message content.
- **Resource bounds.** Maximum integrations, contributed entries per integration and placeholder value length are constants, documented and tested.
- **Existing guarantees stay:** permission re-checks on every callback, CSRF/origin/Host guards in Weditor, one-time tokens, backups and rollback.

## 6. Constraints and risks

- **Registries are immutable.** This is a feature (Gate A), so vocabulary contributions are fixed at startup. Consequences: installing or removing a plugin needs a proxy restart to change which events/conditions exist; `integrations check` can report the difference but not apply it. Placeholder *values* and runtime state are live. If a live vocabulary is ever wanted, it needs a new Gate A discussion and is explicitly out of scope.
- **Startup order.** The manager must run before `RegistrySet.build()`. Plugin discovery through `PluginManager` works at `ProxyInitializeEvent` for plugins loaded by Velocity, but an optional dependency that is still initialising may not be ready. The VeloAuth path already handles a missing instance; the design note must define the same behaviour for every integration and when to retry (for example once on first matching event).
- **Foreign API drift.** Other plugins change their API without notice. Mitigation: shape checks at bind, `INCOMPATIBLE` instead of a crash, a compatibility test per supported version range, and a visible reason in the report.
- **Placeholder refactor touches hot code.** `ExecutionContext` and `Usefuls` are used by every message. M16c.2 must be a pure refactor first (golden test), then new entries.
- **Public API is a long-term promise.** M16e commits the project to additive versioning; if the owner is not ready for that, drop it.
- **Java 17 / JDK-only.** No new library; reflection and `java.util.concurrent` only.
- **Size.** `VelocityConduit.java` and `TriggerManager` should lose lines in this milestone, not gain them. New code goes into `integration/`.
- **Real-world baseline.** The owner reports VeloAuth has been installed alongside this plugin in every real-proxy test from M7 to date with no problems (owner report, no scenario matrix checked in). That is the baseline M16a must not regress; the acceptance step is the same real-proxy setup before and after the migration, recorded in `M16_ACCEPTANCE.md`.

## 7. Acceptance (draft)

- **Parity of VeloAuth:** with VeloAuth present, absent, too old and throwing, behaviour and every user-visible message match the pre-M16 build (M5 checks unchanged and green); `auth_success`, `auth_method`, `first_join` and `server` conditions work as before.
- **Manager:** every state (`DISABLED`, `ABSENT`, `INCOMPATIBLE`, `ACTIVE`, `FAILED`) is reachable in tests and reported by `integrations`, `integrations info` and the startup console; a throwing foreign call and a `LinkageError` neither propagate nor stop other integrations; the breaker trips and logs once per minute.
- **Config:** defaults equal today's behaviour; `off` prevents binding; unknown ids warn; invalid values fall back with a warning, like other `config.yaml` sections.
- **Vocabulary:** an inactive integration's events/conditions/placeholders are valid, warn, never fire, and stay editable/exportable/importable; a duplicate id from an integration disables only that integration.
- **Placeholders:** the golden test proves identical output for every pre-M16 template; integration placeholders are inserted as literal text (a value containing `<red>` or `&c` stays text).
- **Editors:** Weditor and Chat show the integration list and the "needs X" notes from metadata; `M13F9Check` still passes; the existing jsdom and Chromium + axe-core suites stay green and cover the new view.
- **Docs:** Wiki (en/vi), configuration reference, `EXTENDING.md` and the parity matrix updated; drift checks pass.
- **Honest reporting:** automated/fake-plugin results and real-proxy results (with real VeloAuth and at least one other real plugin) are recorded separately in a new `M16_ACCEPTANCE.md`, as in M15. Nothing is called real-proxy validated unless it was.
- `tools/check/run.ps1` / `run.sh` pass, with new `M16aCheck`–`M16fCheck` suites per sub-milestone.

## 8. Backlog — candidates, not commitments

Each needs evidence of real friction before it is promoted:

- Hot-plugging vocabulary without restart (needs a Gate A redesign).
- Per-integration settings in Weditor Configs (today `integrations.*` is view-only there).
- Integration-provided **actions** (for example "grant group", "send to queue"). Rejected for now: actions are the privileged surface and each one needs its own security review.
- A published API JAR with Maven coordinates (only after M16e proves its shape).
- Integration health pushed to a webhook or Discord. Rejected: no outbound network call by design.
- Auto-install or download of missing plugins. Rejected.
- Event replay / sandbox mode for integration events (a fake `auth_success` dry-run in Weditor), possibly a natural extension of the existing dry-run work (M9).

## 9. Decisions (settled 2026-11-08)

1. **Direction and size.** M16 consumes other APIs (VeloAuth, the proxy); it does not publish an API to other plugins. M16e is a potential follow-up, not part of this milestone. This follows the owner's "fast but solid" instruction; the owner did not answer the API question directly, so this is the recommendation applied. Say so if the API should come back in.
2. **Vocabulary is fixed at startup.** Accepted. Registries stay immutable; installing or removing a plugin needs a restart to change which events/conditions exist.
3. **External plugins.** Plugins other than VeloAuth (permissions/group, placeholder bridges, Bedrock identity) are candidates only and are not in M16. The proxy's own facts (M16d.1) are in.
4. **Start-up order.** The manager runs before `RegistrySet.build()`. Accepted.
5. **VeloAuth baseline.** Owner-reported working since M7 (section 6). M16a must keep its behaviour identical.
6. **Still the recommendation, change if you disagree:** placeholder syntax `%<integration>_<name>%` with a single-argument form such as `%proxy_server_online:lobby%`; no new permission nodes (list/Weditor view use `velocityconduit.editor`, console/Chat `integrations` commands use `velocityconduit.admin`); new read-only facts default to `auto`; an integration failure never disables or edits a definition, it is only reported and skipped.

## 10. Delivery order

1. **M16a** foundation plus VeloAuth migration, behaviour-identical, checked against the same real VeloAuth setup.
2. **M16b** config, commands, isolation, dependency report.
3. **M16c** placeholder registry (pure refactor with a golden test first), then vocabulary contributions.
4. **M16d.1** proxy facts, once M16c is in.
5. **M16f** Weditor view, docs and hardening, in parallel with M16c/M16d once the report model is stable.
