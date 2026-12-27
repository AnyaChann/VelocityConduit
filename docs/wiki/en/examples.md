# Worked examples

Complete definitions you can copy into a file. Each block is a whole file: put a `commands:` block in the commands folder and a `triggers:` block in the triggers folder, or paste it into [Import](import-export). Every block here is loaded by the plugin's own checks, so it is valid as written.

## A welcome command

A [sequence](command-types#sequence) that greets the player with a title, waits and then explains what to do.

```yaml
commands:
  welcome:
    type: sequence
    command: /welcome
    actions:
      - type: title
        title: "<gold>Welcome %player_name%"
        subtitle: "<gray>to the network"
      - type: sound
        sound: entity.player.levelup
      - delay: 2s
      - type: message
        message: "<gray>Type <white>/help</white> to get started."
```

## Every effect in one command

A [sequence](command-types#sequence) that shows a title, a sound, the action bar and a [boss bar](action-types#bossbar), one after another. Title times are in ticks: 20 ticks are one second.

```yaml
commands:
  effects:
    type: sequence
    command: /effects
    actions:
      - type: title
        title: "<gold>Hello, %player_name%"
        subtitle: "<gray>A title and its subtitle"
        fade-in: 10
        stay: 70
        fade-out: 20
      - type: sound
        sound: ui.toast.in
      - delay: 3s
      - type: actionbar
        message: "<aqua>Ping: %player_ping% ms"
      - type: bossbar
        message: "<yellow>A boss bar, for 8 seconds"
        color: yellow
        overlay: progress
        duration: 8s
```

## A title that moves

A [first_join](trigger-events#first-join) trigger whose title unfolds and shines while a greeting types itself under it. The first line says `wait: false`, so both play together; see [Animations](animations#several-texts-at-once).

```yaml
triggers:
  big-welcome:
    on: first_join
    actions:
      - type: animation
        show: title
        text: "<gold><b>MY NETWORK</b></gold>"
        in: unfold
        in-time: 600ms
        while: shine
        stay: 3900ms
        wait: false
      - type: animation
        show: subtitle
        text: "<gray>Welcome, <white>%player_name%</white>!"
        in: typewriter
        in-time: 900ms
        after: 600ms
        stay: 3s
```

## A countdown for everyone

At 19:55 a boss bar counts down for five minutes and runs out. Then a title begins for everyone online. An [animation](action-types#animation) in a trigger at a [set time](trigger-events#schedule) is always for everyone.

```yaml
triggers:
  tournament:
    on: schedule
    at: "19:55"
    actions:
      - type: animation
        show: bossbar
        text: "<yellow>The tournament begins in <b><count></b>"
        color: yellow
        progress: drain
        in: none
        stay: 5m
        out: none
      - type: animation
        show: title
        text: "<gold><b>TOURNAMENT</b></gold>"
        in: unfold
        while: shine
        stay: 4s
```

## A staff command that runs two others

A [console_command](command-types#console-command) runs its steps in order: the first as the console on the proxy, the second as the player on their own server. Console steps run with full trust, so give it a permission that only staff have.

```yaml
commands:
  bring:
    type: console_command
    command: /bring [playerName:player] [serverName:word]
    permission: network.staff
    to-run:
      1:
        executes-on: console
        runs-on: velocity
        command: "send %playerName% %serverName%"
      2:
        executes-on: player
        runs-on: backend
        command: "/say %playerName% is on the way to %serverName%"
```

## A first-join tour that continues in a second trigger

The first trigger runs on a player's [first join](trigger-events#first-join) and then starts `show-rules`, which listens to the [chain event](trigger-events#chain). See [Trigger chains](chains).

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

## A scheduled broadcast

Runs [at set times](trigger-events#schedule), once for the whole proxy, and only on two days of the week.

```yaml
triggers:
  restart-warning:
    on: schedule
    at: "03:55"
    days: [mon, thu]
    actions:
      - type: broadcast
        message: "<red>The network restarts in 5 minutes."
      - delay: 5m
      - type: broadcast
        message: "<red>Restarting now."
```

## A message when a player changes server

Only for moves from `lobby` to `survival` or `creative`, and at most once every ten seconds per player. See [server_switch](trigger-events#server-switch).

```yaml
triggers:
  switch-notice:
    on: server_switch
    from: lobby
    to: [survival, creative]
    cooldown: 10s
    actions:
      - type: actionbar
        message: "<aqua>Now on %server_name%"
```

## A greeting after a VeloAuth login

[A player logs in with VeloAuth](trigger-events#veloauth-auth-success) needs VeloAuth. The [auth_method](conditions#auth-method) condition limits it to logins with a password (`offline` when VeloAuth is followed through its auth server, which also covers a session), and it runs only on the first join.

```yaml
triggers:
  login-welcome:
    on: veloauth_auth_success
    conditions:
      - auth_method: [login, register, offline]
      - first_join: true
    actions:
      - type: title
        title: "<gold>Welcome %player_name%"
        subtitle: "<gray>Signed in (%auth_method%)"
```

## A reminder that only some players get

Every ten minutes, for players in the lobby who do not have the permission that marks them as having read the rules. The `not` group is described under [Conditions](conditions#group-not).

```yaml
triggers:
  rules-reminder:
    on: interval
    every: 10m
    conditions:
      - server: lobby
      - not:
          - permission: network.rules.read
    actions:
      - type: actionbar
        message: "<aqua>Type /rules to read the server rules"
```

## Something that happens when a player qualifies

No event fits "when the player is on `survival` and has the VIP permission": they may get the permission long after joining. [conditions_met](trigger-events#conditions-met) waits for the conditions themselves. It runs once when they become true, or right after the join if they already are, and `once: true` keeps it to a single time per player.

```yaml
triggers:
  vip-gift:
    on: conditions_met
    once: true
    conditions:
      - server: survival
      - permission: network.vip
    actions:
      - type: message
        message: "<gold>Thank you for being a VIP! Here is a gift."
      - type: console_command
        command: "alert %player_name% is now a VIP"
```

## Counting a player's visits

A [variable](action-types#set-var) per player, added to on every join and shown with `%var:visits%`; a second trigger reads it with the [var](conditions#var) condition. Variables are kept across restarts.

```yaml
triggers:
  visit-counter:
    on: join
    actions:
      - type: set_var
        name: visits
        op: add
      - type: message
        message: "<gray>Welcome back! This is visit number %var:visits%."
  tenth-visit:
    on: join
    conditions:
      - var: "visits = 10"
    actions:
      - type: title
        title: "<gold>10 visits, thank you!"
```

## Stopping a command on one server

A [command trigger](trigger-events#command) with `cancel: true` stops `/spawn` and every `/warp …` on the `arena` server and says why. A command whose arguments the client signs (such as `/msg`) cannot be stopped; the console says so once.

```yaml
triggers:
  no-spawn-in-arena:
    on: command
    commands: [spawn, "warp *"]
    cancel: true
    conditions:
      - server: arena
    actions:
      - type: message
        message: "<red>/%command% is disabled in the arena."
```

## Telling everyone when a server is down

Needs `integrations.server-status` in `config.yaml` (for example `30s`). Every five minutes, a proxy-wide trigger checks [server_up](conditions#server-up-proxy) and broadcasts while `survival` does not answer.

```yaml
triggers:
  survival-down:
    on: interval
    scope: proxy
    every: 5m
    proxy_conditions:
      - not:
          - server_up: survival
    actions:
      - type: broadcast
        message: "<red>Survival is not answering. We are on it."
```

## Server shortcuts: /lobby and /survival

Two [server shortcuts](command-types#server). A player already on that server is told so; if the server is down or refuses them, they are told why in their language.

```yaml
commands:
  lobby:
    type: server
    command: /lobby
    aliases: [hub]
    server: lobby
  survival:
    type: server
    command: /survival
    permission: network.survival
    server: survival
    message: "<green>Welcome to Survival, %player_name%!"
```

## A tab list for everyone and an evening surprise

On every join the [tab list](action-types#tablist) shows the network's name and the player's server. Between 20:00 and 23:00, one player in ten also gets a small surprise: the [time](conditions#time) and [chance](conditions#chance) conditions decide.

```yaml
triggers:
  network-tablist:
    on: [join, server_switch]
    actions:
      - type: tablist
        header: "<gold><bold>My Network"
        footer: "<gray>You are on %server_name% · %time%"
  evening-surprise:
    on: join
    cooldown: 1d
    conditions:
      - time: "20:00-23:00"
      - chance: 10%
    actions:
      - type: title
        title: "<light_purple>Lucky evening!"
        subtitle: "<gray>Rolled %random:1-100%"
```

## Sending new players to a tutorial, and catching kicks

On a first join the player is [sent](action-types#connect) to `tutorial`; if that fails, `on_failure` tells them why. When a backend server [kicks](trigger-events#kicked) a player, a second trigger tells them which server it was and what it said.

```yaml
triggers:
  to-tutorial:
    on: first_join
    actions:
      - type: connect
        server: tutorial
    on_failure:
      - type: message
        message: "<red>The tutorial is not available: %failure_reason%"
  kicked-notice:
    on: kicked
    actions:
      - type: message
        message: "<red>%kicked_from% sent you away: <gray>%kick_reason%"
```

## Offering a resource pack, and helping players who decline it

On the first join the player is offered the network's [resource pack](action-types#resource-pack). A [resource pack trigger](trigger-events#resource-pack) reacts only to `declined` and `failed`. The pack is optional here; with `required: true` a player who declines is disconnected, and saving it needs the privileged confirmation.

```yaml
triggers:
  offer-pack:
    on: join
    once: true
    actions:
      - type: resource_pack
        url: "https://example.com/packs/network.zip"
        hash: 2fd4e1c67a2d28fced849ee1bb76e7391b93eb12
        prompt: "<gold>Our pack adds the custom items"
  pack-declined:
    on: resource_pack
    pack_status: [declined, failed]
    actions:
      - type: message
        message: "<yellow>Without the pack some items look wrong. Rejoin to get it again."
```

## Short aliases: /h and /l

Two [aliases](command-types#alias). `/h` passes its optional argument on to `/home` of the backend server; `/l` runs the proxy's own `/server lobby`. Both run as the player, with the player's own permissions.

```yaml
commands:
  h:
    type: alias
    command: /h [home:word?]
    runs: "home %home%"
  l:
    type: alias
    command: /l
    runs: "server lobby"
```

## Telling the staff when servers come and go

Two proxy-wide triggers on [server_registered](trigger-events#server-registered) and [server_unregistered](trigger-events#server-unregistered), for networks where a plugin adds and removes servers while the proxy runs.

```yaml
triggers:
  server-added:
    on: server_registered
    actions:
      - type: broadcast
        message: "<green>A new server joined the network: %server%"
        view_permission: network.staff
  server-removed:
    on: server_unregistered
    actions:
      - type: broadcast
        message: "<gray>%server% left the network"
        view_permission: network.staff
```

## A welcome back with a random gift

A player who was away for more than a week ([last_seen](conditions#last-seen)) gets one of three gifts, picked by [run_random](action-types#run-random): coins most often, a title rarely. Each gift is a trigger that listens to `chain`.

```yaml
triggers:
  welcome-back:
    on: join
    conditions:
      - last_seen: "> 7d"
    actions:
      - type: message
        message: "<green>Welcome back, %player_name%! Here is a gift."
      - type: run_random
        triggers: [gift-coins, gift-key, gift-title]
        weights: [6, 3, 1]
  gift-coins:
    on: chain
    actions:
      - type: console_command
        command: "eco give %player_name% 500"
  gift-key:
    on: chain
    actions:
      - type: console_command
        command: "crate give %player_name% vote 1"
  gift-title:
    on: chain
    actions:
      - type: title
        title: "<light_purple>Lucky you!"
```

## A login message for any login plugin, and a VIP-only server

Every source of a login has its own event, so a trigger names the one it trusts: [VeloAuth](trigger-events#veloauth-auth-success), [the proxy's online-mode check](trigger-events#online-mode-auth-success) or, below, [another login plugin](trigger-events#external-auth-success). The last one welcomes a player once that plugin reports a login: add `velocityconduit auth %player% nlogin` (in that plugin's own placeholder syntax) to its commands after login. List several events in `on` to react to more than one source. A [server_connect](trigger-events#server-connect) trigger keeps players without the permission out of `vip`.

```yaml
triggers:
  logged-in:
    on: external_auth_success
    actions:
      - type: title
        title: "<green>Welcome, %player_name%"
        subtitle: "<gray>Logged in with %auth_method%"
  vip-only:
    on: server_connect
    to: vip
    cancel: true
    conditions:
      - not:
          - permission: network.vip
    actions:
      - type: message
        message: "<red>%target_server% is for VIP players."
```

## Several lobbies, and a way back when a server stops

`/lobby` takes the player to the [emptiest](command-types#server) of three lobbies; one that is down or full is passed over. When the server a player is on [stops](trigger-events#server-stopped), the trigger moves them to a lobby before Velocity disconnects them, and the message comes once they are there. Leave `enable-status` on in the `server.properties` of your servers: that is how a stop is told apart from a kick.

```yaml
commands:
  lobby:
    type: server
    command: /lobby
    aliases: [hub]
    server: [lobby-1, lobby-2, lobby-3]
    pick: fewest
```

```yaml
triggers:
  back-to-lobby:
    on: server_stopped
    actions:
      - type: connect
        server: [lobby-1, lobby-2, lobby-3]
        pick: fewest
      - type: message
        message: "<yellow>%stopped_server% has stopped. You are back in the lobby."
```
