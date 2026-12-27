# VelocityConduit API: a guide for plugin developers

VelocityConduit lets a Velocity proxy's owner write commands and triggers in YAML or in an editor. Its API lets
another plugin take part:

- **read** the loaded commands and triggers, the integrations and the recent trigger decisions;
- **act** where the admin allows it: start a trigger the admin marked `external: true`, keep player variables;
- **listen** to what happens: trigger decisions, uses of commands, reloads;
- **add vocabulary**: trigger events, placeholders, conditions and actions, which the admin then uses in YAML and finds
  in both editors and the Wiki like the built-in ones.

The API is **stable since VelocityConduit 1.8.0**: within `apiVersion()` 1 it only grows (it was `@Experimental` in
1.7.x, and nothing changed when it was frozen). A complete, tested example plugin is in [`tools/example-addon/`](../tools/example-addon/).
Every type has Javadoc, published as `velocity-conduit-<version>-api-javadoc.jar` with each release.

## 1. Depend on it

The API is one package, `com.bachcter.velocityconduit.api` (and `api.event`), published as
`velocity-conduit-<version>-api.jar` with each GitHub release and through JitPack. Depend on it with the
**provided** / **compileOnly** scope: VelocityConduit brings it at run time. **Never shade it** into your jar; a shaded
copy finds no running VelocityConduit. In the examples, `VERSION` is the tag of a release from 1.8.0 on (for example
`v1.8.5`; the [releases](https://github.com/AnyaChann/VelocityConduit/releases) list them all).

```xml
<repositories>
    <repository>
        <id>jitpack</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.AnyaChann</groupId>
    <artifactId>VelocityConduit</artifactId>
    <version>VERSION</version>
    <classifier>api</classifier>
    <scope>provided</scope>
</dependency>
```

```kotlin
repositories { maven("https://jitpack.io") }
dependencies { compileOnly("com.github.AnyaChann:VelocityConduit:VERSION:api") }
```

Declare the dependency in your plugin, optional or not:

```java
@Plugin(id = "quests-plus", dependencies = {@Dependency(id = "velocityconduit", optional = true)})
```

**Keep every use of the API in a class of its own** and call it only when VelocityConduit is there. Your main class
then loads on a proxy without VelocityConduit:

```java
@Subscribe
public void onProxyInitialization(ProxyInitializeEvent event) {
   if (this.proxy.getPluginManager().isLoaded("velocityconduit")) {
      ConduitHook.install(this, this.proxy, this.logger);   // the only class that imports the API
   }
}
```

## 2. When to call it

| Moment | What works |
|---|---|
| your plugin's constructor, or its `ProxyInitializeEvent` handler at any order but `PostOrder.LAST` | `ConduitProvider.get()`, `registrar(this)` and everything in section 6 |
| VelocityConduit's own `PostOrder.LAST` handler | the registration window closes; the vocabulary is built and the definitions are loaded |
| `ConduitReadyEvent` (posted once, then `isReady()` is true) | everything: the reads answer in full, `run`, `fire` and the variables work |
| `ProxyShutdownEvent` | VelocityConduit stops; `get()` throws afterwards |

Before `ConduitReadyEvent` the reads answer empty, and `run`, `fire` and writing a variable throw
`IllegalStateException`. A `registrar(...)` after the window throws too.

```java
ConduitApi api = ConduitProvider.get();   // or ConduitProvider.find() for an Optional
api.apiVersion();                         // 1
api.isReady();
```

## 3. Read

```java
api.pluginVersion();
api.definitions().triggers();       // List<TriggerInfo>: name, events, proxyWide, file
api.definitions().commands();       // List<CommandInfo>: name, aliases, type, permission, subcommands, file
api.definitions().trigger("welcome");
api.integrations();                 // List<IntegrationInfo>: id, displayName, kind, state, version, reason, errors
api.history().recent(HistoryQuery.trigger("welcome").withPlayer(id).limit(10));   // List<RunRecord>, newest first
```

Every answer is an immutable copy of what is live at that moment; the next call sees a reload.

## 4. Act

**Start a trigger.** Only a trigger the admin made callable: it listens to `chain` and says `external: true`.

```yaml
daily-reward:
  on: chain
  external: true
  cooldown: 20h
  actions:
    - type: message
      message: "<gold>Daily reward claimed!"
```

```java
api.triggers(this).run("daily-reward", player).thenAccept(result -> {
   switch (result.status()) {
      case RAN -> { /* it started */ }
      case SKIPPED -> { /* its conditions, once, max_times or cooldown said no: result.reason() */ }
      case REFUSED -> { /* not loaded, not callable, the player offline, or more than 5,000 runs a second */ }
   }
});
api.triggers(this).resetCounters(player.getUniqueId(), "daily-reward");   // only a callable trigger
```

The run happens on the proxy's scheduler; its conditions and limits apply; the run history names your plugin.

**Player variables.** You read every variable and write the ones named after your plugin (`<namespace>_…`), 200 per
player, apart from the admin's 32. They live in VelocityConduit's state file and the admin's triggers read them
(`var` condition, `%var:<name>%`). Values are plain text, 1,000 characters at most.

```java
PlayerVariables vars = api.variables(this);
vars.set(id, vars.namespace() + "_stage", "3");
vars.get(id, "rank");
```

## 5. Listen

Register a listener as for any Velocity event. VelocityConduit never waits for listeners, and none of these can be
cancelled.

| Event | When |
|---|---|
| `ConduitReadyEvent` | once, when the definitions are loaded |
| `ConduitTriggerRunEvent` | every decision the run history records: ran, skipped (and why), failed, chain stopped; `plugin()` names the plugin that started it through the API |
| `ConduitCommandUseEvent` | a player uses a command definition and holds its permission |
| `ConduitDefinitionsLoadEvent` | the start, `/velocityconduit reload`, and every reload an editor makes; `applied()` is false when an error kept the previous definitions |

## 6. Add vocabulary

Get your registrar during the window: `ConduitRegistrar r = api.registrar(this);`. Everything you add is named after
your plugin: `r.namespace()` (your plugin id with `-` turned into `_`), an underscore, then your name. Each entry needs
a label or sentence and **an example that loads**: VelocityConduit loads every example at start-up, drops the entries
whose example has an error (one console line names them) and shows the rest in its Wiki.

**An event**, for the moments only your plugin knows about:

```java
ConduitEvent questDone = r.event("quest_done")
   .shown("A quest is finished", "When a player hands in a quest. %quests_plus_quest% is the quest.")
   .values("quest", "reward")                    // %quests_plus_quest%, %quests_plus_reward%
   .example("""
      quest-done:
        on: quests_plus_quest_done
        actions:
          - type: title
            title: "<gold>%quests_plus_quest% done!"
      """)
   .register();

questDone.fire(player, Map.of("quest", "dragon", "reward", "100 coins"));   // true when handed to the triggers
```

`.forProxy()` makes an event whose triggers run once for the proxy (`fire(values)`). Values are plain text; one you
leave out is empty. A plugin fires at most 5,000 events a second.

**A placeholder**, `%quests_plus_level%`, or with `.withArgument()` `%quests_plus_level:<argument>%`:

```java
r.placeholder("level", (context, argument) -> String.valueOf(levels.cached(context.playerId().orElse(null))))
   .shown("The player's quest level.")
   .example("message: \"Level %quests_plus_level%\"")
   .register();
```

Its value is plain text, cut at 1,000 characters. Inside a `console_command` a value that holds a space is refused (the
command is not run), as a value the player typed is: it may not add arguments to the console's command.

**A condition**, `- quests_plus_has_quest: dragon` (`TEXT`), `[dragon, goblin]` (`TEXT_OR_LIST`: any of them), or
`true` / `false` (`BOOLEAN`: the check says whether the fact holds):

```java
r.condition("has_quest", ConditionValue.TEXT_OR_LIST, (context, quest) -> quests.has(context.playerId().orElse(null), quest))
   .labels("has the quest", "does not have the quest")
   .shown("a quest the player has taken (one or a list)")
   .example("conditions:\n  - quests_plus_has_quest: dragon")
   .register();
```

**An action**, `- type: quests_plus_give_points` with its fields:

```java
r.action("give_points", context -> {
      boolean done = points.add(context.player().orElseThrow().getUniqueId(), Integer.parseInt(context.field("amount")));
      return done ? ActionResult.success() : ActionResult.failure("the player has no account");
   })
   .field("amount", "how many points")
   .optionalField("note", "a note for the log")
   .shown("Give quest points", "Adds quest points to the player's account.")
   .example("- type: quests_plus_give_points\n  amount: \"10\"")
   .register();
```

Every action from another plugin is **privileged**, whatever you say: saving a definition that uses it needs the
editor's privileged permission and, from Weditor, a confirmation in the console. An action works in `sequence`
commands and player triggers; `.withoutPlayer()` adds triggers that run for the proxy. A failure runs the trigger's
`on_failure` with your reason as `%failure_reason%`; an exception runs `on_error`.

| Limit per plugin | |
|---|---|
| events / values per event | 100 / 32 (500 events for all plugins together) |
| placeholders | 500 |
| conditions | 100 |
| actions / fields per action | 100 / 32 |
| full name | 64 characters |

## 7. Threads and speed

Every API method may be called from any thread, and returns immutable values.

Your placeholders, conditions and actions are called **on VelocityConduit's thread**, while a message is built or a
trigger is decided: answer **at once from your own data** (a cache), and hand slow work (a database, the network) to
your own executor. A call that throws gives an empty value, a condition that is not met or an `on_error`; a call
slower than **50 ms** counts as an error. After `integrations.failure-threshold` errors in a minute (20 by default)
VelocityConduit stops calling your plugin until an admin runs `/velocityconduit integrations check`.

## 8. What the admin sees and controls

Your plugin is listed as an integration (`/velocityconduit integrations`, Weditor's Configs tab, the start-up log) with
its state, version and what it adds. The admin can switch it off with `integrations.<namespace>: off`: definitions that
use your vocabulary still load, but your events do not fire, your conditions are not met, your placeholders are empty
and your actions fail with "… is not active"; `triggers(this).run` is refused with the same reason, `resetCounters`
answers `false`, and `variables(this).set` / `remove` throw an `IllegalStateException` (reading stays allowed). The
breaker does the same after too many errors. This concerns a plugin that registered something: one that only reads or
uses variables and triggers is no integration, and the admin controls it through `external: true` alone. A dry run never calls your plugin. If your plugin is removed, definitions
that use its events, conditions or actions no longer load until it is back.

## 9. Versioning, and what this is not

- `apiVersion()` is 1. Within it the API only grows: nothing is removed, renamed or given another meaning. Enums
  (`IntegrationInfo.Kind`, `RunRecord.Outcome`, …) may gain constants. In 1.7.x the whole API was `@Experimental`;
  since 1.8.0 it is stable, and only a later addition may carry `@Experimental` until it is frozen.
- Everything outside `com.bachcter.velocityconduit.api` is internal and may change in any release.
- It is not a sandbox. Your plugin runs in the same JVM with full Java access. The rules here protect the admin's
  intent (nothing is callable or privileged unless the admin wrote it, every plugin action is reviewed as privileged)
  and the players (your values are shown as text), not the proxy against a hostile plugin.
- There is no HTTP API: Weditor's `/api/*` routes are private to Weditor and may change in any release.

Design notes: [M32 scope](M32_PUBLIC_API_SCOPE.md), [M32a](M32A_FOUNDATION_DESIGN.md), [M32b](M32B_ACT_AND_OBSERVE_DESIGN.md),
[M32c](M32C_CONTRIBUTE_DESIGN.md), [M32d](M32D_ACTIONS_DESIGN.md).
