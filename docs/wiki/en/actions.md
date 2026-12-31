# Actions in depth

Actions run from top to bottom. This page is about everything that is not one action after the other: who gets an action, when it is left out, and lists inside lists. All [action types](action-types) are in the reference.

## Who gets it: `to`

An action is for the player who typed the command or for whom the trigger runs. `to` gives it to others:

```yaml
commands:
  restart:
    command: /restartsoon
    permission: network.admin
    actions:
      - type: title
        to: everyone
        title: "<red>Restart in 5 minutes"
      - type: sound
        to: "permission:network.staff"
        sound: block.note_block.bell
```

| `to` | Who |
|---|---|
| `player` | the player it runs for; the same as no `to` |
| `server` | everybody on that player's server |
| `server:lobby` | everybody on the server `lobby` |
| `everyone` | everybody on the network |
| `permission:network.vip` | everybody with that permission |
| `%friend%` | the player whose name stands in an argument or a variable |

- The text stays about the player it runs for: `%player_name%` is their name, whoever reads it. To have each player read their own name, use [for each player](#for-each-player).
- A scheduled or proxy-wide trigger has no player, so there `to` names somebody: `everyone`, `server:lobby` or `permission:…`.
- To connect, kick or type a command for others than the player is confirmed once in the proxy console when you apply it, as `console_command` is.

## Only when: `if`

Every action and every pause can have an `if` with [conditions](conditions). When they do not hold, that one is left out, and the next one runs.

```yaml
triggers:
  hello:
    on: join
    actions:
      - type: message
        message: "<green>Welcome, %player_name%!"
      - type: message
        if:
          - permission: network.staff
        message: "<gray>The staff channel is open."
```

In Weditor, open an action: **For whom** and **Only if** stand below its fields. Once set, both stand on its row.

## One of several

`choose` runs the first branch whose conditions hold, and `else` when none does. `random` draws one branch each time; a `weight` of 9 comes nine times as often as a `weight` of 1.

```yaml
triggers:
  greet-by-rank:
    on: join
    actions:
      - type: choose
        branches:
          - if:
              - permission: network.staff
            actions:
              - type: message
                message: "<aqua>On duty, %player_name%."
          - if:
              - permission: network.vip
            actions:
              - type: broadcast
                message: "<gold>%player_name% is here!"
        else:
          - type: message
            message: "<gray>Welcome back."
```

What comes after `choose` or `random` in the list runs when the branch is over, whichever it was.

## Again and again

`repeat` runs its `actions` so many `times`, `while` conditions hold, or, without either, for good.

```yaml
commands:
  countdown:
    command: /countdown [seconds:number(1-60)]
    actions:
      - type: repeat
        times: "%seconds%"
        every: 1s
        actions:
          - type: title
            title: "<gold>%turns_left%"
            fade-in: 0
            fade-out: 0
      - type: title
        title: "<green>Go!"
```

- `every` is the pause between two turns. `%turn%` counts up from 1, and `%turns_left%` down to 0.
- `while` is looked at before each turn.
- A `repeat` for good takes at least 50 ms a turn, a tick of the game, so it cannot hold up the proxy.
- It ends when the player leaves, when you change or switch off what it belongs to, or with **Stop** on the [Runs](editor) page.

## For each player

`for_each` runs its actions once for every player it names, as if each of them had started it: name, server, permissions and variables are their own. `%started_by%` is who did.

```yaml
commands:
  callall:
    command: /callall
    permission: network.staff
    actions:
      - type: for_each
        players: everyone
        matching:
          - not:
              - server: event
        actions:
          - type: message
            message: "<yellow>%player_name%, %started_by% is waiting for you. You are on %server_name%."
```

- `players` takes the same as `to`. `matching` leaves out those for whom the conditions do not hold.
- They all begin at once; with `every: 1s` one after the other.
- When every player should simply get the same, `to` is shorter.

## Wait for something

A `delay` waits for a time. `wait_for` waits until conditions hold:

```yaml
commands:
  starter:
    command: /starter
    actions:
      - type: connect
        server: survival
      - type: wait_for
        until:
          - server: survival
        within: 20s
        otherwise:
          - type: message
            message: "<red>That took too long. Try again."
      - type: message
        message: "<green>You are there!"
```

Without `within` it waits as long as the player is online. When the time is over, `otherwise` runs and the list ends there.

Actions that take a moment, such as `connect` or `server_command`, can have `wait: true`: the next action then begins once they are done.

## Stop

`stop` ends everything: nothing after it runs. Inside a `repeat`, `what: repeat` ends only the repeat, and `what: turn` goes on with the next turn.

## Values for the whole network

`set_var` keeps something for one player. `set_global` keeps it for the network, also over a restart, and `%global:name%` shows it in every text:

```yaml
triggers:
  count-joins:
    on: first_join
    actions:
      - type: set_global
        name: players_ever
        op: add
        value: 1
      - type: broadcast
        message: "<yellow>%player_name% is number %global:players_ever%!"
```

## Commands on a server

`console_command` runs in the console of the proxy. `server_command` runs in the console of a server behind it, also when nobody is on that server:

```yaml
commands:
  reward:
    command: /reward
    once: true
    actions:
      - type: server_command
        server: survival
        command: "give %player_name% diamond 3"
```

Without `server` it is the one the player is on. To set it up:

1. Put the same VelocityConduit jar into the `plugins` folder of that server and restart it. It works on Paper, Folia, Spigot 1.19 or newer and their forks. No port, no password.
2. With `player-info-forwarding-mode = "modern"` that is all: both sides already share its secret.
3. Otherwise type `vcserver key` in the console of the server, and the line it answers with in the console of the proxy.

`/velocityconduit pair` tells for each server whether commands can be sent there. The proxy has to be Velocity 3.4.0 or newer.

- When a command fails, `on_failure` runs, and `%failure_reason%` says what the server answered.
- `allow` in `plugins/VelocityConduit/config.yml` on the server can limit the proxy to some commands, for example `[give, "lp user"]`.
- What a player typed cannot add words to a command, the same as in the proxy console.

## Write it down

`log` writes a line to the console of the proxy, or with `file: help` into `logs/help.log` in the folder of the plugin, with date and time. A file is started anew at 10 MB; the one before it is kept.
