# M32 — A public API for other plugins and developers: Scope

**Status:** Drafted 2026-11-30. Every decision in section 12 was taken as recommended the same day. **M32a implemented
2026-11-30** at code level ([design note](M32A_FOUNDATION_DESIGN.md)); **M32b implemented 2026-11-30**
([design note](M32B_ACT_AND_OBSERVE_DESIGN.md)); **M32c implemented 2026-11-30** ([design note](M32C_CONTRIBUTE_DESIGN.md));
**M32d implemented 2026-11-30** ([design note](M32D_ACTIONS_DESIGN.md)); **M32e implemented 2026-11-30**: the guide
[docs/API.md](API.md), the Wiki page *Plugins that build on it*, the `-api-javadoc` jar, JitPack, and the example
plugin in [tools/example-addon](../tools/example-addon/) (`M32eCheck`). **Every part of M32 is in at code level**; a
real-proxy run with the example plugin is still to do (M32A section 7, the example's README).
**Milestone:** M32, following M31 (`1.6.0`, dry run for commands). It takes up M16e, the API sketch that
[M16](M16_INTEGRATION_OVERHAUL_SCOPE.md) left as a potential follow-up.
**Audience:** Project owner, developers of other Velocity plugins, QA.
**Primary outcome:** another Velocity plugin can build on VelocityConduit through a small, versioned, documented Java
API: read what is loaded, act within the limits the admin chose (player variables, triggers marked callable), hear what
happens (Velocity events), and add its own trigger events, placeholders and conditions, which then appear in Chat,
Weditor and the Wiki like the built-in ones. A developer finds a guide, Javadoc and a working example addon.

## 1. Why

- Today the only way to extend VelocityConduit is to change its code: `docs/EXTENDING.md` says there is no public API.
  Integrations go one way: VelocityConduit reads VeloAuth and the proxy (M16), but no other plugin can tell it that
  something happened, or read what it knows.
- The cases an admin runs into:
  - A quest, minigame or vote plugin wants "a player finished X" to run the admin's trigger (a message, a title, a
    sound, a move to another server) instead of shipping its own configuration for those.
  - A plugin wants to read or set a player variable that the admin's triggers already use (the `var` condition,
    `%var:%`), or to offer a value such as `%questsplus_level%` inside VelocityConduit's messages.
  - A Discord bridge or a dashboard wants to hear "trigger X ran / was skipped" and "the definitions were reloaded"
    without reading the console.
  - A developer wants a condition such as `questsplus_has_quest` in the admin's YAML, with the editors and the Wiki
    understanding it as they understand `server` or `permission`.
- M16 built most of the ground: the Integration Manager, guarded calls with a timeout and a breaker, vocabulary
  contributed with `needing(id)` and `from(source)`, and registry metadata that drives the editors and the Wiki
  reference (M17c). M16 stopped before publishing an API because "a public API is a long-term promise". M32 makes
  that promise, and keeps it small.

## 2. Goals

1. One entry point, `ConduitProvider.get()`, returning a `ConduitApi` that says its `apiVersion()`.
2. **Read:** the plugin version, the loaded definitions (names, kinds, events, enabled, source file), the integration
   states, and the recent run history (M20).
3. **Act, only where the admin allowed it:** player variables in the calling plugin's own namespace, a trigger's
   counters reset, and running a trigger that opts in with `external: true`.
4. **Observe:** Velocity events for a trigger decision, the use of a command definition, and a reload or apply.
5. **Contribute:** trigger events (with the values they fill), placeholders and conditions, fixed at start-up as Gate A
   requires; listed under the contributing plugin's name in the editors, documented in the Wiki reference, with a
   "Needs <plugin>" badge when that plugin is missing. Actions are an option (M32d, decision 1).
6. **Isolation:** a misbehaving addon cuts off only itself, the way a failing integration does today.
7. **For developers:** an `-api` jar with sources and Javadoc, a guide (`docs/API.md` and a Wiki page in English and
   Vietnamese) and an example addon that the regression suite builds and runs.

## 3. Non-goals

- **No HTTP API.** Weditor's `/api/*` routes stay private to Weditor (bound to a session, CSRF/Origin/Host guarded, free
  to change in any release). A tool outside the proxy talks to a plugin that uses this API.
- **No writing definitions through the API.** The YAML files stay the source of truth, changed through Chat, Weditor or
  the files themselves, with review, backups and rollback. An addon cannot add, edit or delete a command or a trigger.
- **No live vocabulary.** Contributions are fixed at start-up (Gate A, M16 decision 2): installing or removing an addon
  needs a proxy restart to change which events, conditions and placeholders exist. Placeholder values stay live.
- **No access** to files, drafts, editor sessions, Weditor tokens, the relay or `config.yaml`.
- **No command types from addons** (backlog).
- **Not a sandbox.** An addon runs in the same JVM with full Java access; nothing here stops a hostile plugin. The rules
  in section 6 protect the admin's intent (nothing becomes callable or privileged unless the admin wrote it) and the
  players (values from an addon stay text). The guide says so plainly.
- **No change for a server without addons:** every existing YAML file and setting works as before.

## 4. Shape of the API

A sketch: the M32a design note fixes the exact names and signatures.

### 4.1 Getting it

The addon declares an optional (or required) dependency and keeps every API reference in a class of its own, so nothing
loads the API classes when VelocityConduit is not installed:

```java
@Plugin(id = "questsplus", dependencies = {@Dependency(id = "velocityconduit", optional = true)})
public final class QuestsPlus {
   @Subscribe
   public void onInit(ProxyInitializeEvent event) {
      if (this.proxy.getPluginManager().isLoaded("velocityconduit")) {
         ConduitHook.install(this); // the only class that imports com.bachcter.velocityconduit.api
      }
   }
}
```

```java
ConduitApi api = ConduitProvider.get(); // IllegalStateException when VelocityConduit is not loaded
api.apiVersion();                       // 1
api.isReady();                          // false until the definitions are loaded (section 5)
```

### 4.2 Read

```java
api.pluginVersion();                                         // "1.7.0"
api.definitions().triggers();                                // List<TriggerInfo>: name, events, scope, enabled, external, file
api.definitions().commands();                                // List<CommandInfo>: name, aliases, type, enabled, permission, file
api.integrations();                                          // List<IntegrationInfo>: id, kind, state, version, reason
api.history().recent(HistoryQuery.trigger("welcome").limit(20)); // List<RunRecord>, the same lines as /velocityconduit history
```

Every answer is an immutable snapshot of what is live at the time of the call, and follows reloads and applies.

### 4.3 Act

```java
PlayerVariables vars = api.variables(this);           // bound to the calling plugin
vars.get(uuid, "stage");                              // Optional<String>: reads any variable
vars.set(uuid, "questsplus_stage", "3");              // writes only names that start with "questsplus_"
api.triggers(this).run("daily-reward", player);       // CompletableFuture<RunResult>; only a trigger with external: true
api.triggers(this).resetCounters(uuid, "daily-reward"); // as /velocityconduit state reset does
```

A trigger becomes callable only when the admin says so:

```yaml
daily-reward:
  on: chain
  external: true   # new; default false, so no existing trigger becomes callable
  cooldown: 20h
  actions:
    - type: message
      message: "<gold>Daily reward claimed!"
```

A run takes the normal path: conditions, `once` / `cooldown` / `max_times`, chain limits; the run history records it as
"run by questsplus". `RunResult` says whether it ran and, if not, why (the same reasons as M20).

### 4.4 Observe

Velocity events posted by VelocityConduit through the proxy's event manager. They are fire-and-forget: VelocityConduit
never waits for a listener, so a slow listener cannot delay a trigger.

| Event | When | Carries |
|---|---|---|
| `ConduitTriggerRunEvent` | every decision the run history records | trigger, event, player (if any), outcome (`RAN`, `SKIPPED`, `FAILED`, `STOPPED`), a reason code and its English text |
| `ConduitCommandUseEvent` | a command definition is used | command, player or console, the subcommand reached, the line as typed (player text) |
| `ConduitDefinitionsLoadEvent` | after the first load, `/velocityconduit reload`, an editor apply, a restore or an import | the cause, the counts of commands and triggers, the load problems as codes |
| `ConduitReadyEvent` | once, after the first load | nothing; the API answers in full from here on |

None of them can be cancelled (decision 5). An addon steers the admin's triggers through variables and its own events.

### 4.5 Contribute

Only inside the registration window (section 5):

```java
ConduitRegistrar r = ConduitProvider.get().registrar(this);

ConduitEvent questDone = r.event("quest_done")                // on: questsplus_quest_done
   .forPlayer()
   .shown("A quest is finished", "When a player hands in a quest. %questsplus_quest% is the quest's id.")
   .values("quest", "reward")                                 // %questsplus_quest%, %questsplus_reward%
   .example("""
      quest-done:
        on: questsplus_quest_done
        actions:
          - type: title
            title: "<gold>%questsplus_quest% done!"
      """)
   .register();

r.placeholder("level", context -> String.valueOf(this.levels.cached(context.playerId()))) // %questsplus_level%
   .shown("The player's quest level")
   .example("message: \"Level %questsplus_level%\"")
   .register();

r.condition("has_quest", ValueKind.TEXT, (context, value) -> this.quests.has(context.playerId(), value) ? Answer.YES : Answer.NO)
   .labels("has the quest", "does not have the quest")
   .example("conditions:\n  - questsplus_has_quest: dragon")
   .register();

// later, from any thread:
questDone.fire(player, Map.of("quest", "dragon", "reward", "100 coins"));
```

- Everything an addon adds is named `<plugin id>_<name>` (a `-` in the plugin id becomes `_`), like the integration
  vocabulary of M16 (`veloauth_auth_success`, `%proxy_server_online:%`). The values an event fills share that namespace.
- Each registration needs a name, a sentence and an example, as `M17ReferenceCheck` requires of the built-ins. The
  example is loaded through `DraftValidator` at registration; a registration without them, with an invalid example, a
  duplicate id or a name outside the namespace is refused with one console line, and only that registration is lost.
- The texts are English unless the addon gives a translation (`shown(Locale, …)`); the editors fall back to English, as
  they do for a registry key a language file does not translate.
- A contributed event is player-scoped (`forPlayer()`) or proxy-wide (`forProxy()`, no player, the proxy-wide actions
  only), and its triggers accept every setting that its capabilities allow, like any other event.

## 5. Registration window and start-up order

**The problem.** The registries are built once, inside `VelocityConduit.onProxyInitialization`. Velocity loads a plugin
after the plugins it depends on, and runs the `ProxyInitializeEvent` handlers of the same order one after the other, so
an addon's own handler runs when VelocityConduit has already built its registries and loaded the definitions. A
contribution made there would come too late, and an admin's trigger that uses it would fail to load first.

**The proposal: start in two phases** (decision 2).

| Phase | Velocity order | What happens |
|---|---|---|
| 1 | `PostOrder.FIRST` | configuration, languages, state, integration discovery; `ConduitProvider` is published and the registrar is open |
| — | any order before `LAST` | addons register in their own `ProxyInitializeEvent` handler (or in their constructor) |
| 2 | `PostOrder.LAST` | the registrar closes; the registries are built (core, integrations, addons); the definitions load; integrations start; commands are registered; `proxy_start` runs; `ConduitReadyEvent` is posted |

- A registration after phase 2 throws an `IllegalStateException` that names the window.
- Between the phases, reads answer empty and `isReady()` is false; `fire` and `run` are refused with the same message.
- The proxy accepts players only after `ProxyInitializeEvent` has completed, so moving the first load and the command
  registration to the end of it should change nothing a player can see. The M32a design note confirms this on the
  oldest and the newest supported Velocity (3.3.0 and 4.3.1, step 7 of the suite) before anything else is built on it.
- If it cannot be proven, the fallback is VelocityConduit's own `ConduitRegisterEvent`, posted from phase 1 and awaited
  (or Java's `ServiceLoader` over the plugins that depend on VelocityConduit); see decision 2.

## 6. Rules: safety, isolation, limits

These extend section 5 of the M16 scope ("no new trust", "never block, never throw", "fail closed on shape") to code
that calls in rather than code that is called.

- **Values stay text.** An event's values, a placeholder's result and a variable written by an addon are inserted as
  literal text (M27), never read as MiniMessage or legacy colours, never split into extra console-command arguments
  (`InjectionGuardCheck`), and cut at 256 characters.
- **Nothing becomes callable or privileged by itself.** A trigger runs from an addon only through an event it listens to
  or `external: true`. A contributed condition or event cannot loosen the review of a draft; contributed actions (M32d)
  are reviewed as privileged (the console confirmation that `console_command` needs) through `DraftInspector`, whatever
  the addon says.
- **Never block, never throw into VelocityConduit.** A placeholder resolver or a condition check runs inline (a message
  is being built), so it must answer from the addon's own cache. Each call is guarded: an exception gives an empty value
  or a condition that is not met (recorded as such in the run history), and a call slower than 50 ms is counted as an
  error. The breaker of M16 applies per addon (`integrations.failure-threshold` within a minute): the addon becomes
  `FAILED`, its placeholders answer empty, its conditions are not met, its events stop firing, and everything else goes
  on. `/velocityconduit integrations check` re-admits it, as it does an integration.
- **Bounded.** Per addon, as documented and tested constants: 16 events, 8 values per event, 32 placeholders, 16
  conditions, 8 actions; 50 fired events a second (the rest are dropped and counted); 20 trigger runs a second; 16
  variables per player in its namespace, on top of the 32 a player has today (decision 4).
- **Thread-safe.** Every API method may be called from any thread and returns immutable data. `fire` and `run` hand the
  work to the proxy scheduler; actions never run on the caller's thread.
- **The admin stays in control.** Each addon is listed as an integration of a new kind, `ADDON`, in
  `/velocityconduit integrations`, `integrations info` and Weditor's Configs tab (state, version, what it contributes,
  which definitions use it, its counters). `integrations.<addon id>: off` in `config.yaml` keeps its vocabulary declared
  (so definitions stay valid) but stops it firing, running, writing variables and answering placeholders and conditions
  (decision 6).
- **No secrets in reports**, as in M16: plugin ids, versions, states and reason codes; never player IPs or message text.

## 7. Versioning and packaging

- **One public package**, `com.bachcter.velocityconduit.api` (and `api.event`). Everything else stays internal and may
  change in any release. A new `ApiBoundaryCheck` fails when the package imports anything but itself, `java.*`, the
  Velocity API or Adventure, or when an internal type appears in a public signature.
- **`apiVersion()`**, an integer starting at 1. Within it the API only grows: nothing is removed, renamed or given
  another meaning, and a new interface method has a default. A breaking change means `apiVersion` 2 and, by the version
  rule in `CONTRIBUTING.md`, a new major plugin version.
- **Experimental first.** An `@Experimental` annotation (in the API package, no new library) marks what may still
  change. The whole API ships experimental in 1.7.x, as relay mode did, and is frozen at 1.8.0 (decision 7).
- **Artifacts.** Same Maven module, no new library: `maven-jar-plugin` builds `velocity-conduit-<version>-api.jar` (only
  the API package), with `-api-sources.jar` and `-api-javadoc.jar`. `release.yml` attaches them to the GitHub Release
  next to the plugin jar and its checksum, and a `jitpack.yml` gives Maven and Gradle coordinates from the same tag
  (decision 8). An addon uses the dependency as `provided` / `compileOnly`. Modrinth keeps publishing the plugin jar only.

## 8. Sub-milestones

| | Milestone | Done when |
|---|---|---|
| M32a | Foundation | The API package, `ConduitProvider`, `apiVersion`, `@Experimental`; the two-phase start (section 5), its order checked against Velocity's source and the APIs of 3.3.0 and 4.3.1 (a real-proxy run stays with the owner); the registrar window and its refusals; read-only snapshots (version, definitions, integrations, history); `ConduitReadyEvent`; the `-api` jars; `ApiBoundaryCheck`. With no addon installed every existing check passes unchanged. **Done 2026-11-30** ([design note](M32A_FOUNDATION_DESIGN.md)). |
| M32b | Act and observe | Player variables (namespace, quota, literal values); counters reset; `external: true` (parser, both editors, the Wiki, the parity matrix) and `triggers().run`; the other three events of section 4.4, posted without waiting; per-addon rate limits; the run history names the addon. **Done 2026-11-30** ([design note](M32B_ACT_AND_OBSERVE_DESIGN.md)). |
| M32c | Contribute | Events with values, placeholders and conditions from addons, through `RegistrySet.Builder` with `needing(<id>)` and `from(<plugin name>)`; a generic runtime tag for addon events (`TriggerType` is an enum) dispatched by event id; metadata validated at registration; the `ADDON` integration kind with its breaker and `integrations.<id>: off`; the editors' pickers, "values it fills" (M17g) and badges; the Wiki reference; the dry run answers UNKNOWN for an addon condition (a dry run never calls another plugin; it fills no event's values, an addon's included). **Done 2026-11-30** ([design note](M32C_CONTRIBUTE_DESIGN.md)). |
| M32d | Actions (decision 1) | Actions from addons in the scopes they declare, reviewed as privileged, reporting their outcome so `on_failure` / `on_error` react, shown as NOT SIMULATED in previews and dry runs. **Done 2026-11-30** ([design note](M32D_ACTIONS_DESIGN.md)). |
| M32e | For developers | `docs/API.md` (getting started, each part with an example, threading, limits, versioning, what is not a sandbox); a Wiki page "For developers" (en, vi); Javadoc in the `-api-javadoc` jar; `EXTENDING.md`, `CONFIGURATION_REFERENCE.md`, the README and the parity matrix updated; an example addon in `tools/example-addon/`, compiled against the `-api` jar alone and run by the suite. **Done 2026-11-30** (`M32eCheck`). |

## 9. Editors, Wiki and chat

- **Chat and Weditor** list an addon's events under its own heading (as VeloAuth's are), and its conditions and
  placeholders beside the built-ins, from registry metadata only (`M13F9Check` keeps the editors free of id lists).
  "Needs QuestsPlus: not installed / off / failed" appears where M16f shows it for integrations.
- **`external: true`** is a trigger setting like the others: shown for chain targets, with its help text, in both editors
  and in the review (a trigger becoming callable is named in the review as a change worth a look).
- **The Wiki reference** (generated at run time, M17c) shows addon entries with their name, sentence and example, under
  the addon's name. The public Wiki site (M28) is static and lists the built-ins only.
- **`/velocityconduit info`** and Weditor's bug report list the installed addons and their API use, so a report names
  them.

## 10. Acceptance

- `M32ApiCheck` covers: the provider and version; snapshots before and after a reload; variable namespace, quota and
  literal values; `external` runs and refusals (not callable, not ready, rate limit); counter reset; each event posted
  and never awaited; the registration window, late and duplicate registrations, names outside the namespace, invalid
  examples; the limits; the breaker and `off`; a value such as `<red>` or `&c` staying text; addon actions reviewed as
  privileged (if M32d).
- The example addon is compiled against the `-api` jar alone (proving the boundary), its main class loads with
  VelocityConduit absent, and the check runs it with the plugin on Velocity 3.3.0 and 4.3.1 (step 7).
- `web-browser-acceptance.cjs` gains an M32 section: an addon event and condition in the pickers under its heading, the
  badge, the Wiki reference entries, the `ADDON` row in Configs; axe-core clean in both themes.
- `M13F9Check`, `M16cGoldenCheck` (placeholder output unchanged), `M17ReferenceCheck` and the whole suite still pass.
- Real-proxy acceptance with the example addon, and with one third-party addon if one exists by then, is recorded
  separately from the automated results; nothing is called real-proxy validated unless it was.

## 11. Risks

- **A long-term promise** (the risk M16 named). Mitigated by a small surface, the experimental period, the additive rule
  and `ApiBoundaryCheck`, which stops an internal class from leaking into the contract unnoticed.
- **The start-up order changes** (section 5). It is the most sensitive path in the plugin: M32a proves it first, on both
  supported Velocity versions, and keeps the fallback ready.
- **`TriggerType` is an enum.** Addon events need one runtime tag and dispatch by event id; the counters, the run history
  and `/velocityconduit debug` already key on the trigger's name. New code goes into `api/` and a small dispatcher;
  `TriggerManager` (1,310 lines) should barely grow.
- **Class loading when VelocityConduit is absent.** An addon that imports the API in its main class fails to load
  without it. The guide shows the separate-hook pattern, and the example addon is checked to load without the plugin.
- **Hot code.** Addon placeholders sit on the path every message takes; they answer from cache, are guarded and timed,
  and `M16cGoldenCheck` proves the built-in output does not change.
- **Support load.** Bugs in third-party addons may be reported here; the integrations report and `/velocityconduit info`
  name the addon, its state and its error count.

## 12. Decisions (taken 2026-11-30: the owner agreed to every recommendation, which comes first in each item)

1. **Actions from addons.** Recommended: in, as M32d, after M32a–c, always reviewed as privileged. Otherwise: backlog,
   as M16 left them ("actions are the privileged surface").
2. **Registration window.** Recommended: the two-phase start (`PostOrder.FIRST` / `LAST`). Alternatives: VelocityConduit's
   own `ConduitRegisterEvent` posted from its start and awaited, or `ServiceLoader` over the plugins that depend on it.
3. **Which triggers may be callable.** Recommended: only chain targets (`on: chain`) with `external: true`, so "callable"
   is one deliberate kind of trigger. Otherwise: any trigger with `external: true`.
4. **Variables.** Recommended: an addon writes only `<id>_*` variables, with a quota of its own (16 per player) on top of
   the existing 32, and reads any variable. Otherwise: writes to any variable, sharing the 32.
5. **Cancellable events.** Recommended: none in M32; a cancellable "before a trigger runs" event and events an addon fires
   that a trigger can cancel (`cancel: true`, as `command` and `server_connect` do) go to the backlog.
6. **`integrations.<addon id>: off`.** Recommended: the same meaning as for VeloAuth (vocabulary stays declared and
   valid, nothing fires, runs, writes or answers). Otherwise: also refuse its registrations, which turns the admin's
   definitions that use them into load errors.
7. **Stability.** Recommended: experimental through 1.7.x, frozen at 1.8.0. Otherwise: frozen from the first release.
8. **Distribution.** Recommended: GitHub Release assets plus JitPack. Maven Central later, once the API is frozen.
   GitHub Packages rejected: it needs a token even to read a public package.
9. **Release.** Recommended: M32a, M32b, M32c and M32e in `1.7.0` (a large update; no YAML or setting needs editing, so
   not a major version); M32d in a later 1.7.x if decision 1 keeps it.

## 13. Backlog (candidates, not commitments)

- Cancellable events (decision 5).
- A condition on an addon event's values (they are already placeholders; a generic value leaf would let one trigger
  tell `quest: dragon` from `quest: goblin`).
- Command types from addons.
- Remembering a removed plugin's vocabulary, so a trigger that uses it still loads (with a warning) as VeloAuth's does
  (found in M32c: today it does not load once the plugin is gone).
- Vocabulary that changes without a restart (needs a Gate A redesign).
- An addon's condition answering inside a dry run through a dedicated, side-effect-free hook.
- Translations of an addon's texts through VelocityConduit's language files.
- Maven Central (decision 8).
- An HTTP API for tools outside the proxy. Rejected (section 3).
