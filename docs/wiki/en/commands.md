# Commands in depth

A command says who may use it, what can be typed, and what happens. A command with `actions` needs no `type`; the other [command types](command-types) are short forms for one job.

```yaml
commands:
  warp:
    command: /warp
    actions:
      - type: message
        message: "<gray>Places: <white>shop, arena"
```

## What can be typed

Each argument is `[name:kind]`. What the player typed is `%name%` in every text and action below it. The game suggests what fits while they type.

| Kind | What fits |
|---|---|
| `word` | one word |
| `string` | one word, or text in quotes |
| `greedy_string` | the rest of the line; only as the last one |
| `player` | a player who is online |
| `known_player` | a player who has been here, online or not |
| `server` | a server of the network |
| `number` | a whole number; `number(1-60)` sets a range |
| `decimal` | a number, also with a decimal point; it can have a range, too |
| `duration` | a length of time, such as `30s`, `10m` or `2h` |
| `yes_no` | yes or no |
| `choice(shop,arena)` | one of the words you name |

- `[page:number?]` may be left out. `[page:number=1]` may be left out too, and is `1` then. Only the last arguments can be left out.
- In Weditor each argument is a row under **Command**: its name, its kind, and whether it may be left out.

## Several ways to type it

`usages` holds other ways to type the same command. Each has its own `arguments` and `actions`; what stands right under the command is what happens when only its name is typed.

```yaml
commands:
  warp:
    command: /warp
    actions:
      - type: message
        message: "<gray>Places: <white>shop, arena"
    usages:
      - arguments: "[place:choice(shop,arena)]"
        actions:
          - type: connect
            server: "%place%"
      - arguments: "[place:choice(shop,arena)] [who:player]"
        permission: network.staff
        actions:
          - type: message
            message: "<gray>You asked for %who%."
```

- The way that fits what was typed runs. When a word fits several kinds, the most exact one gets it: a choice before a number, a number before a player, any word last.
- Two ways that nobody could tell apart are an error, and it names both.
- A usage can have its own `permission`, `conditions`, `cooldown`, `confirm` and the other settings below. The command's own apply first: a player needs both permissions.
- In Weditor, choose **Another way to type it** under **More options**. Each way is a branch of the line. **Try it** says which way takes a line, and why the others do not.

## Subcommands

`subcommands` are commands of their own below a command, up to eight levels deep. Each is named by its key and can have everything a command has: a type or `actions`, `aliases`, `usages` and more subcommands.

```yaml
commands:
  shop:
    command: /shop
    subcommands:
      sell:
        aliases: [s]
        actions:
          - type: message
            message: "<gray>Hold what you want to sell."
      admin:
        permission: network.admin
        subcommands:
          close:
            confirm: 15s
            actions:
              - type: broadcast
                message: "<red>The shop is closed."
```

- `/shop admin close` runs the last one. A `command` line is only needed when a subcommand takes arguments: `command: /sell [amount:number]`.
- A subcommand has a permission of its own; the permission of what stands above it does not count for it.
- A command that only holds subcommands does nothing by itself. A player who types it reads how it is used.

## Before it runs

| Field | What it does |
|---|---|
| `conditions` | what has to be true for the player, the same [conditions](conditions) as in a trigger; `refused` is what they read otherwise |
| `cooldown` | how long the same player waits before the next time |
| `once`, `max_times` | once for each player, or so many times in all |
| `confirm: 15s` | asks "are you sure?" first; the player has that long to click or to type it again |
| `warmup: 3s` | waits first; going to another server ends the wait |
| `missing` | what a player reads who leaves something out. `true` shows how the command is typed; in words of your own, `%usage%` stands for that |

Only a run that starts counts for `once`, `max_times` and `cooldown`.

## When an action fails

`on_failure` holds actions for when one could not be done, such as a server that is down; `on_error` for when one breaks. They are the same as in a [trigger](trigger-events) and can use `%failure_reason%`.

## Short forms

| Type | What it is for |
|---|---|
| [list](command-types#list) | who is online, in pages: everyone, one server, or those with a permission |
| [find](command-types#find) | on which server somebody is |
| [reply](command-types#reply) | `/r`: answers the last private message |
| [toggle](command-types#toggle) | turns a variable of the player on and off; a trigger can ask for it |
| [block](command-types#block) | hides a command of the network from those without the permission |

`block` hides the command that its `command:` line names; the name of the definition itself does not matter. It can stay in the suggestions of players who are online already, until they go to another server. On Velocity 3.3.0 it only leaves the suggestions and still runs; stopping it needs 3.4.0 or newer.
