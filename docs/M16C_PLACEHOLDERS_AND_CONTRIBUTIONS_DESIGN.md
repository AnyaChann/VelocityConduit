# M16c — Placeholder registry and integration contributions: design note

**Status:** Implemented at code level; automated checks `M16cGoldenCheck` and `M16cCheck`. Not yet run on a real proxy. Scope: [M16](M16_INTEGRATION_OVERHAUL_SCOPE.md).

## 1. Placeholder registry (a pure refactor first)

`PlaceholderRegistry` (package `registry`) replaces `Usefuls.BASE_PLACEHOLDERS`, `PROXY_PLACEHOLDERS`, `basePlaceholderValues`, `proxyPlaceholderValues` and the two `replace…Placeholders` helpers. It is immutable, built with a `Builder` (a duplicate name fails the build) and carried by `RegistrySet.placeholders()`. The six built-ins keep their names, scope (player / proxy), meaning and order.

| Rule | Why |
|---|---|
| Resolved only for the names a text contains | cheaper, and an integration's placeholder costs nothing in messages that do not use it |
| A value is cut to 256 characters; a resolver that throws or returns null gives an empty value | a faulty provider cannot break a message |
| `replace` works in one pass | a value that contains a token is never expanded again |
| Callers still insert values as literal text components | unchanged `ExecutionContext.format` guarantee |

`Usefuls.placeholders()` returns the plugin's frozen registry once it started, and the built-ins before that (tests, tools). `CommandValidator` (unknown placeholder, player placeholder in a proxy trigger) and `ExecutionContext` (`format`, `fill`) read it, so an integration's placeholder is accepted by the validator and filled at run time.

**Parity proof.** `M16cGoldenCheck` was written and run against the code *before* the refactor (9 checks: all six built-ins, a player on no server, unknown and wrong-case tokens, proxy context, repeated tokens, command parameters first, formatting codes inside a value) and is unchanged after it. The only intended differences are the single-pass replace and the 256-character cap; neither changes any value a built-in can produce.

## 2. What an integration can contribute

`Integration` gained two optional methods:

- `placeholders()`: entries named `<id>_<name>` (the prefix is enforced, so an integration cannot take or shadow a core name).
- `contribute(RegistrySet.Builder)`: events, conditions or other vocabulary, marked `needing(id)`.

`IntegrationManager.contribute(builder)` runs after `discover()` and before `build()`. For each integration it first builds a throw-away set (built-ins plus every integration accepted so far plus this one). A rejection (bad prefix, duplicate id, exception) marks that integration `INCOMPATIBLE`, skips its contribution and never stops start-up. Contributions are therefore declarations: pure, repeatable, with no side effects.

Vocabulary is registered **whatever the integration's state**, so a definition that uses it stays valid, editable, exportable and importable when the plugin is missing or off. A placeholder gives an empty value while its integration is not ACTIVE; its resolver runs through the manager, so a throwing provider is counted as that integration's error and counts toward the error limit.

Provider contract: a placeholder resolver runs while a message is being built, so it must answer from cached data and not block. Blocking reads belong behind `IntegrationManager.call` (M16b).

## 3. What did not move, and why *(superseded: it moved later, see 3a)*

The VeloAuth *declarations* (`auth_success` event, `auth_method` condition, the `AUTH_METHODS` list, `Fact.AUTH_METHOD`, `TriggerType.AUTH_SUCCESS`, `ConditionContext.authMethod`) stay in the core registries. They are tied to core types (the trigger runtime, the condition context, the chain's `%auth_method%`), and `ConditionRegistry.builtIn()` / `ConditionParser` default to those registries in many callers and checks; moving them would touch the parser, the chain and the editors for no change in behaviour. Instead they now carry `requires = "veloauth"` (`Event.requires`, `Leaf.requires`), which is what the load warning (M16b) and `integrations info` read, so the registry metadata remains the single source of truth for "what needs which integration". A later milestone can move the code if a second integration needs the same hooks.

## 3a. VeloAuth's declarations moved afterwards

`auth_success` (`VeloAuthIntegration.authSuccessEvent()`) and `auth_method` (`authMethodLeaf()`, with its words "logged in with" / "did not log in with") are now declared by `VeloAuthIntegration`; the core `addCore()` of `TriggerEventRegistry` and `ConditionRegistry` no longer mentions them.

- **Two compositions, one result.** `RegistrySet.coreBuilder()` is the core only; production starts from it and `IntegrationManager.contribute` adds what the integrations declare. `RegistrySet.builtIns()` and the per-registry `builtIn()` / `addBuiltIns()` (used by tests, the default parser arguments and the dry run) are the core plus the shipped integrations' declarations, so every existing caller is unchanged. `M16VocabularyCheck` proves the two are identical: event ids and order, presentation, capabilities and contexts, the whole condition vocabulary with its labels and options.
- **Position is kept.** Builders gained `addAfter(anchor, ...)`; the event goes right after `disconnect` and the condition right after `first_join`, where they always were, so the editors list them in the same place.
- **Still core, on purpose.** The runtime types the declarations refer to: `TriggerType.AUTH_SUCCESS`, `Capability.AUTH_METHOD_VALUE` (the `chain` event carries it too), `Fact.AUTH_METHOD`, `ConditionContext.authMethod`, the parser handler `ConditionParser.authMethod` (now public) and `AUTH_METHODS`. The parsers, the chain and the editors read the registry and needed no change.
- **A declaration survives every state.** With VeloAuth absent, incompatible or `integrations.veloauth: off`, the event and condition are still registered, so definitions that use them stay valid. A manager that is given a full `builtIns()` builder would find the vocabulary already there and reject VeloAuth's contribution as a duplicate; production passes `coreBuilder()`.

## 4. Visible changes

- `/velocityconduit integrations info <id>` lists what the integration provides: events, conditions and placeholders marked as needing it (`veloauth`: `on: auth_success`, `auth_method`).
- Nothing else changes for admins or trigger authors. No new config, no new permission.

## 5. Not in M16c

Parameterised placeholders (`%proxy_server_online:lobby%`) and the proxy facts that use them arrive with M16d.1. The "needs X" badge in Weditor and Chat pickers is M16f (the metadata it reads exists now). No warning is produced for a *command or trigger text* that uses a placeholder of an inactive integration; the value is simply empty.
