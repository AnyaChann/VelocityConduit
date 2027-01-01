# Triggers in depth

A trigger waits for an event, looks at its conditions, and then runs its actions. This page is about the events around coming in, the server list, the chat and the servers themselves, and about the conditions that ask for more than a server or a permission. All of them are listed under [trigger events](trigger-events) and [conditions](conditions).

## The door

Three events follow each other while somebody comes in:

| `on` | When | What it is for |
|---|---|---|
| `login` | the proxy knows who it is, but nobody is let in yet | turning somebody away |
| `first_server` | the proxy looks for their first server | choosing it |
| `join` | they are on a server | everything they should see |

```yaml
triggers:
  members-only:
    on: login
    conditions:
      - not:
          - permission: network.member
    actions:
      - type: kick
        message: "<red>The network opens on Friday at 8 pm."
  new-players-first:
    on: first_server
    conditions:
      - first_join: true
    actions:
      - type: connect
        server: [tutorial-1, tutorial-2]
        pick: fewest
```

- On `login` a `kick` is what the player reads when they are turned away. Their game cannot show anything else yet, so a message there is left out, and the plugin says so when it loads. Counting, setting variables and telling others all work.
- On `first_server` the first `connect` decides. A server that does not answer is passed over; without a `connect`, or when none answers, Velocity decides as always. The other actions run once the player is there.

## Your line in the server list

With `on: server_list` the action `motd` says what a game shows for your network:

```yaml
triggers:
  our-line:
    on: server_list
    actions:
      - type: choose
        branches:
          - if:
              - date: 12-24 - 12-26
            actions:
              - type: motd
                text: |-
                  <red><bold>My Network</bold> <gray>| <white>Merry Christmas
                  <white>%proxy_total_players% <gray>are unwrapping presents
        else:
          - type: motd
            text: |-
              <gradient:#4CAF87:#8BD8BD><bold>My Network</bold></gradient> <gray>1.8 - 1.21
              <white>%proxy_total_players% are playing right now
            max: "+1"
            hover: |-
              <yellow>Survival, SkyBlock, Minigames
              <gray>play.example.com
```

| Field | What it says |
|---|---|
| `text` | the two lines under the name |
| `players` | the number of players: a number, `+5` for five more than there are, or `hidden` |
| `max` | the number behind it: a number, or `+1` for one more than the players shown |
| `hover` | the lines over the number |
| `version` | a short text in place of the number, such as "Back at 8 pm" |

What you leave out stays as the proxy has it, or as another plugin such as MiniMOTD wrote it. The first trigger whose conditions hold gives the answer. While Maintenance is on, its line is shown. It is made once a second at most, however many games ask, so a busy list costs the proxy nothing. Nobody is known here: conditions and placeholders are those of the network, and `%hostname%` is the address that was typed. Weditor shows the line in the preview while you write.

## What players say and type

```yaml
triggers:
  how-to-join:
    on: chat
    words: [ip, "how do i join"]
    cooldown: 1m
    actions:
      - type: message
        message: "<aqua>The address is <white>play.example.com"
  after-the-vote:
    on: command_done
    commands: [vote]
    actions:
      - type: message
        message: "<gray>Thank you for supporting us!"
```

- `chat` only listens: the message goes on as it is. `words` finds whole words in any case, so `ip` is not found in "ship"; `serv*` finds "server" and "servers". Without `words` every message counts. `%chat_message%` is what was written.
- `command_done` runs after a command, [`command`](trigger-events#command) before it. `%command_result%` is `done`, `wrong` when it was typed in a way it does not know, `failed`, or `server` when a server takes care of it.

## Servers that come and go

`server_down` runs when a server has not answered twice in a row, `server_started` when it answers again. Both run once for the whole proxy, and `%server%` is the name.

```yaml
triggers:
  tell-staff:
    on: server_down
    actions:
      - type: message
        to: permission:network.staff
        message: "<red>%server% does not answer any more."
  survival-is-back:
    on: server_started
    proxy_conditions:
      - compare: "%server% = survival"
    actions:
      - type: broadcast
        message: "<green>Survival is back!"
```

While such a trigger is on, the servers are asked every 10 seconds, or as often as `integrations.server-status` in `config.yaml` says. For the players who were on the server there is [`server_stopped`](trigger-events#server-stopped): it runs for each of them and can send them on.

## Another network, another plugin

- `transferred` runs when somebody comes from another address through a transfer, right after `join`. The proxy has to be Velocity 3.4.0 or newer.
- `cookie` asks the player's game for a note, by its name in `cookie`, as they join. Another network, or your own [`set_cookie`](action-types#set-cookie), may have left it. `%cookie_value%` is its text. Both need Minecraft 1.20.5 or newer.
- `plugin_message` hears a plugin on one of your servers on the `channel` you name. `%plugin_data_1%` to `%plugin_data_5%` are the first texts in it. What a player's own game sends is never taken.

```yaml
triggers:
  arena-won:
    on: plugin_message
    channel: "myplugin:events"
    conditions:
      - compare: "%plugin_data_1% = arena_won"
    actions:
      - type: broadcast
        message: "<gold>%player_name% has won on %plugin_data_2%!"
```

## Something comes true

`conditions_met` has no event of its own: it runs each time its conditions become true for a player. With `scope: proxy` it looks at the network instead, and runs once for all of it:

```yaml
triggers:
  crowd:
    on: conditions_met
    scope: proxy
    proxy_conditions:
      - online_players: {min: 100}
    actions:
      - type: broadcast
        message: "<gold>A hundred players at once. Thank you!"
```

It is looked at once a second, and runs again only after the conditions were false in between.

## On certain days

A `schedule` can have `dates` beside `days`:

```yaml
triggers:
  christmas:
    on: schedule
    at: "18:00"
    dates: ["12-24", "12-25"]
    actions:
      - type: broadcast
        message: "<red>Merry Christmas!"
```

| Written | Days |
|---|---|
| `12-25` | that day of every year |
| `2026-12-25` | that one day |
| `15`, `last` | that day of every month |
| `12-24 - 12-26` | from one to the other, both included; `12-24 - 01-02` goes over the new year |

The condition `date` reads the same, and is true for the whole day.

## Conditions that compare

| Condition | True when |
|---|---|
| `compare: "%player_ping% > 200"` | two values stand like that to each other; each is a text, a number or any placeholder, also one of another plugin. `=`, `!=`, `>`, `<`, `>=`, `<=` and `contains` |
| `online_for: "> 10m"` | this visit has lasted so long; `%online_for%` shows it |
| `playtime: "> 10h"` | all visits together have lasted so long; `%playtime%` shows it. Counted from version 1.15.0 on |
| `ping: "< 150"` | their ping is like that |
| `hostname: "*.example.com"` | they typed this address |
| `online_mode: true` | they signed in with a bought account |
| `global: "event = open"` | a [variable of the network](actions#values-for-the-whole-network) has this value; only a name means that it is set |
| `online: Alex` | this player is on the network |
| `online_with: network.staff` | somebody with this permission is on the network |

All but the ones about a player also work in `proxy_conditions`. Hidden players do not count for the last two.

## Several conditions together

Conditions in one list all have to be true. Four words put them together in another way, and they can stand inside each other:

| Word | True when |
|---|---|
| `all` | every one of them is true |
| `any` | at least one of them is true |
| `xor` | exactly one of them is true, not more |
| `not` | not all of them are true; with a single condition in it: that one is false |

```yaml
triggers:
  one-arena-open:
    on: join
    conditions:
      - xor:
          - server_up: arena-1
          - server_up: arena-2
      - not:
          - permission: network.staff
    actions:
      - type: message
        message: "<yellow>One arena is open today. Come and play!"
```

In Weditor these four are the gates AND, OR, XOR and NOT under [Only when](editor#only-when). `one` means the same as `xor`; version 1.16.0 knew only that word.
