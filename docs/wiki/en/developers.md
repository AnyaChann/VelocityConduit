# Plugins that build on VelocityConduit

Other Velocity plugins can build on VelocityConduit through its API. This page is what that means for you as the
owner of the proxy; the guide for plugin developers is [docs/API.md](https://github.com/AnyaChann/VelocityConduit/blob/master/docs/API.md).

## What a plugin can do

- **Read** your commands and triggers, the integrations and the recent trigger runs.
- **Start a trigger you made callable**: one that listens to `chain` and says `external: true` (**Other plugins may
  start it** in the editor, see [Trigger chains](chains)). Its conditions, cooldown, `once` and `max_times` still apply,
  and **Recent runs** and `/velocityconduit history` name the plugin. Nothing else can be started from outside.
- **Keep player variables** named after it (for example `quests_plus_stage`), up to 200 per player, beside the 200 your
  `set_var` actions use. Your triggers read them with the `var` condition and `%var:<name>%`.
- **Add vocabulary** while the proxy starts: trigger events, `%placeholders%`, conditions and actions, all named after
  the plugin (`on: quests_plus_quest_done`, `%quests_plus_level%`). They appear in the editors under the plugin's name
  and in this Wiki's reference pages with the plugin's own example. See [Integrations](integrations).

## What stays in your hands

- Every **action** from another plugin is privileged, like `console_command`: saving a definition that uses one needs
  the privileged permission and, from Weditor, a confirmation in the console.
- Each such plugin is an [integration](integrations): `/velocityconduit integrations` lists it, and
  `integrations.<name>: off` in `config.yaml` switches it off. A plugin that fails too often, or answers more slowly
  than 50 ms, is switched off by itself until `integrations check`.
- What a plugin hands over is always shown as plain text: `<red>` or `&c` from a plugin is not formatting.
- Nothing a plugin does changes your YAML files.

## Trying it

The project has a small example plugin, `tools/example-addon` in the repository. It adds a greeting action, an
event fired after each greeting, a placeholder and a condition, and its README lists the triggers to try it with.
