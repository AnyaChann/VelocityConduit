# Trigger chains

A trigger can start other triggers for the same player. Everything that one real event (a join, a server switch, a timer) sets off is one **chain**.

## Two ways to start a trigger

- `then: [name, …]` starts the named triggers after all of this trigger's actions have finished, delays included.
- An action `- type: run_trigger` ([Start a trigger](action-types#run-trigger)) starts one at that step, without waiting for it to finish.

The trigger being started must listen to the [chain event](trigger-events#chain): `on: chain`, or for example `on: [join, chain]` to run on a join as well.

```yaml
triggers:
  welcome-tour:
    on: first_join
    actions:
      - type: title
        title: "<gold>Welcome %player_name%"
      - delay: 3s
    then: [show-rules]
  show-rules:
    on: chain
    actions:
      - type: message
        message: "<white>Please read the rules with /rules."
```

## What the started trigger sees

- Its own conditions, cooldown, `once` and `max_times` still apply, checked against the original event. `from` and `to` only apply to real events.
- Values such as `%trigger%` and `%first_join%` belong to the original event.

## When a link does not carry a run

- **The target is missing, disabled, discarded because of an error, or does not listen to `chain`:** the whole chain stops and the console says why. Loading warns about it already, and the editor's flow view marks the link.
- **The target refuses because of a condition or its cooldown:** it is tried again `chain.retries` times, `chain.retry-delay` apart. When the retries run out, the chain stops. The console says so once after each load; the **Recent runs** tab has every time.
- **The target has used up `once` or `max_times`:** the chain stops at once, without retries. Put `once` and `max_times` on the first trigger of a chain, not on one in the middle.

## Started by another plugin

A trigger that listens to `chain` and says `external: true` (**Other plugins may start it** in the editor) may also be
started by another plugin on the proxy, through VelocityConduit's API, for a player who is online. Nothing else
changes: its conditions, cooldown, `once` and `max_times` still apply, and it is the first trigger of a chain of its
own. Without `external: true`, no plugin can start it.

```yaml
triggers:
  daily-reward:
    on: chain
    external: true
    cooldown: 20h
    actions:
      - type: message
        message: "<gold>Daily reward claimed!"
```

**Recent runs** and `/velocityconduit history` name the plugin that started it. A plugin may also clear a player's
cooldown and counters of such a trigger, but of no other one.

## Loops

A trigger may start itself or a trigger that leads back to it. When a trigger in the loop refuses, the loop goes back to its first trigger; when that one refuses as well, the loop ends quietly. A loop that nothing stops runs until `chain.max-runs`; add a `delay` to slow it down.

### A loop without end

Set `chain.max-runs` to `0`, and a chain has no limit. It goes on until a trigger in it refuses, the player leaves, or you switch the trigger off.

- **With a pause in every turn**, even a `delay` of one tick, the loop runs at its own pace.
- **Without a pause**, it makes 100 runs at once and then 20 a second, so it does not hold up the proxy. The console says so once, and `/velocityconduit load` names it.
- **When each run starts more than one other**, the chain grows and grows. It is stopped when 10,000 of its runs wait at the same moment.

This moving line stays above the hotbar as long as the player is online:

```yaml
triggers:
  hotbar-tip:
    on: [join, chain]
    while-running: skip
    actions:
      - type: actionbar
        message: "<gray>Use <yellow>/menu <gray>to begin"
      - delay: 2s
      - type: actionbar
        message: "<gray>Use <gold>/vote <gray>for a reward"
      - delay: 2s
    then: [hotbar-tip]
```

## Limits in config.yaml

| Setting | Default | Range | What it limits |
|---|---|---|---|
| `chain.max-depth` | 100 | 1–1000 | Levels in a chain; a whole loop counts as one. A deeper chain is a load error. |
| `chain.max-runs` | 100 | 0–100000 | Trigger runs in one chain, every call and every turn of a loop counted. `0` is no limit. |
| `chain.retries` | 3 | 0–100 | Retries of a target that refused. |
| `chain.retry-delay` | 1s | 100ms–1h | Time between two retries. |

All four can be changed in the [Configs tab](configs).

## When it starts again before it is over

A trigger with a `delay` may start again for the same player while its last run is still going on. `while-running` says what happens then. A command that runs a list of actions has the same setting.

| `while-running` | What happens |
|---|---|
| `together` | Both run side by side. This is the default. |
| `skip` | The new one does not start. |
| `restart` | The last one ends where it stands, and the new one starts. |
| `queue` | The new one waits until the last one is over. |

## When an action fails: on_failure and on_error

A trigger can also list actions for when one of its actions goes wrong. They do not stop the main list, and they do not count as another run of the trigger.

- `on_failure` runs when an action reports a failure, for example a command that answers it did not work.
- `on_error` runs when an action breaks with an error.
- Both can use `%failed_action%`, `%failed_command%`, `%failure_reason%` and `%error%`.

## Reading the flow view

The **Flow** view of a trigger reads left to right: the triggers that start it, then the trigger itself, then the ones it starts, each link labelled `then` or `action n`. A link that would not carry a run says why. In chat, `/velocityconduit editor flow trigger <name>` shows the same.
