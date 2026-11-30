# M32c — Contribute: design note

**Status:** Implemented 2026-11-30 at code level (automated check: `M32cCheck`). Part of [M32](M32_PUBLIC_API_SCOPE.md),
on top of [M32a](M32A_FOUNDATION_DESIGN.md) and [M32b](M32B_ACT_AND_OBSERVE_DESIGN.md).

Another plugin adds trigger events, placeholders and conditions to VelocityConduit's vocabulary while the proxy
starts. They are registered like VeloAuth's (M16): through the registries' builder, marked with the integration they
need and the source they come from, so Chat, Weditor, the Wiki reference, the parsers and the run history treat them
like the built-in ones. Actions stay out (M32d).

## 1. Registering

`ConduitRegistrar` (from `registrar(this)`, during the window of M32a) gains three builders. Every name becomes
`<namespace>_<name>`; the builder checks what it can at once and throws to the plugin's developer, so a mistake shows
when the plugin is written, not on a server.

| Builder | Needs | Gives |
|---|---|---|
| `event(name)` | `.shown(label, sentence)`, `.example(trigger yaml)`; optional `.forProxy()` (default: for a player) and `.values(names…)` | a `ConduitEvent` handle to fire it |
| `placeholder(name, resolver)` | `.shown(sentence)`, `.example(message line)`; optional `.withArgument()` (`%ns_name:argument%`) and `.withoutPlayer()` | nothing |
| `condition(name, kind, check)` | `.labels(is, is not)`, `.shown(help)`, `.example(conditions yaml)`; `kind` is `TEXT`, `TEXT_OR_LIST` or `BOOLEAN` | nothing |

Refused with `IllegalArgumentException`: a name that is not `[a-z0-9_]`, a full name over 64 characters, a name used
twice by the same plugin (an event's values count, since they are read as `%<namespace>_<value>%` like placeholders),
missing text or example, and the limits: 16 events, 8 values per event, 32 placeholders, 16 conditions. Refused with
`IllegalStateException`: a registration after the window. The namespaces `proxy` and `veloauth` belong to built-in
integrations; a plugin with such an id cannot use the API.

## 2. Each plugin is an integration of kind `ADDON`

When the window closes, every plugin that asked for a registrar becomes an `AddonIntegration` in the Integration
Manager, beside the proxy and VeloAuth: id = its namespace, name = its Velocity name, kind `ADDON`, state `ACTIVE` with
its version (it is installed: it called the API). Everything of M16 then applies unchanged:

- `/velocityconduit integrations` and `integrations info`, the start-up line, Weditor's Configs section;
- `integrations.<namespace>: off` in `config.yaml` (addon ids are accepted beside `veloauth`): the vocabulary stays
  declared, so definitions that use it still load, but nothing fires, conditions are not met, placeholders are empty,
  and (as the scope's section 6 asks) it starts no trigger, clears no counter and writes no variable;
- the trial build: a contribution the registries reject (a name that clashes with a built-in or with another plugin)
  marks that plugin `INCOMPATIBLE` and leaves the others alone;
- the breaker: an error is counted against the plugin, and `integrations.failure-threshold` errors in a minute switch it
  to `FAILED` until `/velocityconduit integrations check`;
- "Needs QuestsPlus" badges and the warnings for definitions that use the vocabulary of a plugin that is not active.

One difference from VeloAuth stays: VeloAuth's vocabulary is declared whether VeloAuth is installed or not, because it
is part of this plugin; a plugin's vocabulary exists only when the plugin is installed and registers it. After a plugin
is removed, a trigger that listens to its event or uses its condition does not load (the start-up report names it),
and its placeholders are shown as written. Remembering a removed plugin's vocabulary is backlog.

**Examples.** After the registries are built, each registration's example is loaded through `DraftValidator`, as
`M17ReferenceCheck` does for the built-ins. One that has an error is dropped with one console line naming the plugin and
the entry, and the registries are built again without it.

## 3. Events

The registries give each event its own runtime tag, and `TriggerType` is an enum. So `TriggerType` holds 64 spare tags
(`PLUGIN_EVENT_01` … `64`); an event takes one when it is registered and the tag takes the event's id, once, for the
life of the proxy. Everything keyed on the tag — the trigger set's index, capabilities, the values an event fills, the
history's event name, `%trigger%` — then works as for a built-in event. An unused tag is never parsed or listed.

`ConduitEvent.fire(player, values)` (or `fire(values)` for an event `forProxy()`) checks the values (declared names
only, 256 characters at most; a declared value left out is empty), then hands the event to the proxy's scheduler: the
triggers listening to it run as for any event, with `%<namespace>_<value>%` filled as plain text. It returns false
when nothing was handed over: the plugin is off or failed, the player is offline, or the plugin fired more than 50
events in one second. It throws before the API is ready.

## 4. Placeholders and conditions

Both are called while a message is built or a trigger is decided, so they run on that thread and must answer from the
plugin's own cache. Each call is guarded: an exception gives an empty value or a condition that is not met, a call
slower than 50 ms is counted as an error, and both count towards the breaker. A placeholder's value is cut to 256
characters and inserted as text (M16c, M27).

A condition reads a new fact, `PLUGIN`: a dry run never calls another plugin, so it answers "cannot tell" for it. Its
value reaches the check as written (`TEXT`), once per listed value until one holds (`TEXT_OR_LIST`), or as the fact
itself for `BOOLEAN` (`true` needs the check to hold, `false` needs it not to).

The dry run treats a plugin's event like any other event: it can be assumed, and its values are not filled (no
event's values are).

## 5. Checks

`M32cCheck`: the builders' refusals and limits; the window; a plugin as an `ADDON` integration (report, kind, version,
needs badges); a plugin's event in the registries (source, values, example) firing a trigger through the real runtime
with its values as plain text, the tag's id everywhere, the 50-a-second limit, `off`, a player offline; placeholders and
conditions guarded (exception, slow call, breaker), gated by the state, cut to 256 characters; a bad example dropped
and the registries rebuilt; a clash between two plugins marks only the second one; `M13F5Check` skips the spare tags.
