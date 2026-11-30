# M32d — Actions from other plugins: design note

**Status:** Implemented 2026-11-30 at code level (automated check: `M32dCheck`). Part of [M32](M32_PUBLIC_API_SCOPE.md)
(decision 1: in, always reviewed as privileged), on top of [M32c](M32C_CONTRIBUTE_DESIGN.md).

Actions are the privileged surface: an action does something, where an event, a condition or a placeholder only tells
something. M16 left them out for that reason, and M32 lets them in on one condition: **every action another plugin
adds is reviewed as privileged**, like `console_command`, whatever the plugin says.

## 1. Registering

`ConduitRegistrar.action(name, runner)` returns a builder, in the same window as the rest of M32c:

| Call | Meaning |
|---|---|
| `field(key, help)` / `optionalField(key, help)` | the keys an admin writes under `- type: <namespace>_<name>`; at most 8, lower case letters, digits and `_`, never `type` |
| `withoutPlayer()` | it also works in a trigger that runs for the proxy (by default: in `sequence` commands and player triggers) |
| `shown(label, sentence)`, `example(yaml)` | required, as for the rest; the example is one action entry (`- type: …`) and must load |
| `register()` | at most 8 actions per plugin; the same refusals as M32c |

## 2. Running

A plugin action is an `OutcomeAction`, so it takes part in an action list like the built-in ones: delays, `on_failure`
and `on_error`, the run history, `/velocityconduit debug`.

- Its fields are filled when it runs, placeholders and values included, as plain text (as `message` fills them), and
  handed to the plugin's `ActionRunner` with the player (empty for a proxy trigger).
- The runner returns `ActionResult.success()` (or null), or `ActionResult.failure(reason)`: a failure, which runs
  `on_failure` with the reason as `%failure_reason%` (plain text). An exception is an error, which runs `on_error`.
- The call is guarded as in M32c: it runs on the action list's thread, an exception or a call slower than 50 ms counts
  against the plugin, and the breaker can switch it off. A plugin with slow work hands it to its own executor and
  answers at once.
- While the plugin is off, failing or missing its integration, the action is a failure ("QuestsPlus is not active"),
  so `on_failure` can react and the history shows why.

## 3. Privileged, always

`DraftInspector` keeps its hand-written, fail-closed list of privileged types; at start-up VelocityConduit adds every
action type another plugin contributed. A draft that adds or keeps one then needs the privileged permission and, from
Weditor, the console confirmation, exactly as `console_command` does. The Wiki reference says so (it asks the same rule,
`DraftInspector.privilegeOf`).

## 4. Elsewhere

- **Editors:** the action is offered in the lists its scopes allow, with its fields and help, from the registry (the
  M13F rule: no id lists in the editors). It is listed under the plugin in the Integrations view ("type: …").
- **Previews and dry runs:** it is NOT SIMULATED (a dry run never calls another plugin).
- **Missing plugin:** as for its other vocabulary (M32c), an action of a plugin that is no longer installed is an
  unknown type: the definition does not load until the plugin is back or the action is removed.

## 5. Checks

`M32dCheck`: the builder's refusals and limits; the type in the registry (scopes, fields, needs, preview, example) and
in the Integrations view; privileged in `DraftInspector` (and `privilegeOf`), a built-in that is not stays not; a
trigger and a `sequence` command with the action parsed by the real parser (a missing required field, a list where a
text is due); run by the real runtime: fields filled as plain text, success, failure into `on_failure` with its reason,
an exception into `on_error`, a slow call counted, off or failed means a failure; a proxy trigger only when
`withoutPlayer()`; an example that does not load is dropped.
