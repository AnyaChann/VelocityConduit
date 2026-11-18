# Action Failure Handling and Proxy Conditions

This document describes the implemented M7 behavior for action outcomes, trigger-local failure/error handlers, and proxy-wide conditions. These changes are now integrated into the `main` branch.

1. **`on_failure`** — a trigger-local handler for an action that reports a normal failure.
2. **`on_error`** — a trigger-local handler for an action that throws or completes exceptionally.
3. **`proxy_conditions`** — conditions evaluated by proxy-wide `schedule` / `interval` triggers without pretending that a player exists.

## Command result semantics

Velocity's `CommandManager.executeAsync` returns `CompletableFuture<Boolean>`. The API documents the future as a possible execution result, and Velocity's implementation uses `false` for forwarding as well as for commands that are not executed by the proxy. `CommandResult.FORWARDED` explicitly means the command was forwarded and may or may not be successfully executed by the backend.

Therefore this branch deliberately uses these rules:

- `console_command` + future `true`: success.
- `console_command` + future `false`: failure.
- any command future completing exceptionally: error.
- `player_command` with `runs-on: velocity` + future `false`: success from this plugin's perspective because forwarding is an expected behavior.
- `player_command` with `runs-on: backend`: success once `spoofChatInput` accepts the line; backend execution cannot be observed from Velocity.
- Other synchronous action exceptions: error.

- A Velocity syntax error can still produce a `true` boolean result even though Velocity reports `CommandResult.SYNTAX_ERROR`; this branch intentionally does not mislabel that API result as a confirmed action failure.\n\nThis avoids false-positive `on_failure` callbacks for normal backend forwarding.

## `on_failure` / `on_error`

Both are trigger-level action lists:

```yaml
on_failure:
  - type: message
    message: "Command failed: %failed_command% (%failure_reason%)"

on_error:
  - type: message
    message: "Trigger action error: %failed_action% — %error%"
```

Failure/error handlers:

- run once for the action that produced the outcome;
- do not stop the main action sequence;
- do not recursively invoke the parent trigger's failure/error handler if the handler itself fails;
- inherit the original execution context and chain;
- may use `%failed_action%`, `%failed_command%`, `%failure_reason%`, and `%error%`;
- do not add another run to the trigger's `once` / `max_times` accounting.

`on_error` is for exceptional execution. `on_failure` is for a valid action outcome explicitly classified as failure.

## Proxy-wide conditions

Player conditions remain intentionally invalid for proxy-wide triggers because there is no player context.

```yaml
proxy_conditions:
  - online_players:
      min: 10
      max: 100
```

The first supported proxy fact is the total number of online players. The parser is separate from `ConditionParser` so player-oriented conditions cannot accidentally become valid for a player-less trigger.

Semantics:

- conditions are checked immediately before a scheduled/interval proxy run;
- all top-level conditions are ANDed;
- `all`, `any`, and `not` can group proxy conditions;
- a failed condition skips that occurrence silently;
- an interval timer is still advanced when the condition blocks a run;
- a schedule occurrence is not retried until its next matching minute;
- `proxy_conditions` is an error on a normal player-scoped trigger;
- existing `conditions` remains an error on proxy-wide triggers.

## Deliberately not included

- Dialog support remains dropped/deferred.
- Backend command success/failure is not observable from `player_command: runs-on: backend`.
- `on_failure` does not interpret `player_command` proxy forwarding as a failure.