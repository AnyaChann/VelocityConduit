# M31: a dry run for commands

## Why

The dry run (M9, in Weditor since M30) traced triggers only: for a command it said "the dry run traces triggers".
Whether a trigger runs depends on its event and conditions; whether a command runs, and what it does, depends on the
line a player types: which arguments it gets, which subcommand it reaches, whether the player holds the permission. The
owner asked for the same dry run beside commands.

## Milestones

| | Milestone | Done when | Status |
|---|---|---|---|
| M31a | One command tree | `CommandRegisterer.tree(label, command, children, executor, log)` builds the Brigadier tree the proxy registers; registration and the dry run both use it, so a line is read alike | done: `M31CommandDryRunCheck`, the runtime checks |
| M31b | The trace | `CommandDryRun`: the typed line (`DryRunContext.line`, the `line` fact, which comes last and takes the rest) is matched against the name and the aliases, parsed by that tree (arguments, optional and greedy ones, the subcommand); the permission of the command that matched is held, not held or not assumed (then UNKNOWN, nothing predicted); what it would do, per type, with only its own `%parameters%` filled (`ExecutionContext.fillArguments`): a message, a broadcast and to whom, the server a player is sent to (or that they are already there), an alias's line (not simulated), console steps (not simulated, or refused for a value with a space as on the proxy), a sequence's actions as for a trigger, the sound | done: `M31CommandDryRunCheck` |
| M31c | Chat and Weditor | `editor dryrun … line /<command> …` for a command draft, with Dry run among the draft's views and try buttons; a Dry run section beside each command (`POST /api/commands/<name>/dryrun`, the open draft of that command, else as saved; `line` at most 256 characters) | done: `M31CommandDryRunCheck`, `web-browser-acceptance.cjs` |
| M31d | Documented | the Wiki's editor page (en, vi), the parity matrix, the changelog | done |

## Found on the way

A required parameter followed by an optional last one (`/warp [target:word] [note:greedy_string?]`) could not end the
line: the tree made a node executable only when its own parameter was optional, so `/warp lobby` was "unknown or
incomplete" on the proxy. A node is now executable when it is the last one or the next one is optional.

## Left as it is

- A dry run reads nothing from the proxy: whether a target player is online, whether a server exists and is up, and the
  values of placeholders other than the command's own parameters are not known; the trace says so.
- `run_trigger` is not an action of a command, so a command's dry run never enters a trigger.
- Chat dry-runs the open draft only, as for triggers; Weditor also dry-runs the command as saved.
