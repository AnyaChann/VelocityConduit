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

## One command, several ways to type it

`/warp` alone lists the places, `/warp shop` goes to one after three seconds of standing by, and `/warp shop Alex` is only for the staff. Each entry under [`usages`](commands#several-ways-to-type-it) is tried from the top; the game suggests the places while the player types. `/warp help` is a subcommand.

```yaml
commands:
  warp:
    command: /warp
    actions:
      - type: message
        message: "<gray>Places: <white>shop, arena, mine"
    usages:
      - arguments: "[place:choice(shop,arena,mine)]"
        warmup: 3s
        actions:
          - type: connect
            server: "%place%"
      - arguments: "[place:choice(shop,arena,mine)] [who:player]"
        permission: network.staff
        actions:
          - type: message
            message: "<gray>You asked for %who% at %place%."
    subcommands:
      help:
        aliases: [h]
        actions:
          - type: message
            message: "<gray>Type /warp and a place."
```

## Letting players switch something off

`/greetings` turns a variable of the player on and off, and the trigger asks for it. The variable is `on` or `off`.

```yaml
commands:
  greetings:
    type: toggle
    command: /greetings
    variable: greetings
    starts_on: true
    message_on: "<green>You will be greeted."
    message_off: "<gray>No more greetings."
triggers:
  greeting:
    on: join
    conditions:
      - not:
          - var: "greetings = off"
    actions:
      - type: title
        title: "<gold>Welcome, %player_name%"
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

## A daily gift by chance

`/daily` works once a day. [By chance](action-types#random) draws one of three lists of actions: out of ten players, six get coins, three a key and one something rare. The gift itself is given by a [command on the server](action-types#server-command) the player is on, so VelocityConduit has to be in that server's `plugins` folder too. The rare one is [written to a file](action-types#log): `logs/gifts.log`.

```yaml
commands:
  daily:
    command: /daily
    cooldown: 1d
    actions:
      - type: random
        branches:
          - weight: 6
            actions:
              - type: server_command
                command: "eco give %player_name% 500"
              - type: message
                message: "<green>500 coins for you. See you tomorrow!"
          - weight: 3
            actions:
              - type: server_command
                command: "crate give %player_name% vote 1"
              - type: message
                message: "<aqua>A key for the vote crate!"
          - weight: 1
            actions:
              - type: server_command
                command: "give %player_name% netherite_ingot 1"
              - type: broadcast
                message: "<light_purple>%player_name% has drawn the rare gift of the day!"
              - type: log
                message: "%player_name% drew the rare gift on %server_name%"
                file: gifts
```

## One greeting for each rank

[Choose](action-types#choose) goes through its branches from the top and runs the first one whose conditions hold; `else` is for everybody else. One trigger is enough where you would otherwise need three that exclude each other.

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
                message: "<aqua>Have a good shift, %player_name%."
          - if:
              - permission: network.vip
            actions:
              - type: title
                title: "<gold>Welcome back, %player_name%"
              - type: broadcast
                message: "<gold>%player_name% (VIP) is here!"
        else:
          - type: message
            message: "<gray>Hello, %player_name%."
```

## Calling the staff

[For each player](action-types#for-each) runs its actions once for every staff member who is online, wherever they are. Inside it `%player_name%` is that staff member, and `%started_by%` the player who called. A click takes them there. The call also goes into `logs/help.log`.

```yaml
commands:
  helpme:
    command: /helpme [reason:greedy_string]
    cooldown: 1m
    actions:
      - type: for_each
        players: "permission:network.staff"
        actions:
          - type: message
            message: "<yellow>%started_by% needs help: <white>%reason%</white> <click:run_command:'/server %server_name%'><aqua>[%server_name%]</aqua></click>"
          - type: sound
            sound: block.note_block.bell
      - type: log
        message: "%player_name% on %server_name%: %reason%"
        file: help
      - type: message
        message: "<gray>The staff have been told."
```

## Going somewhere first, then getting something

`/starter` moves the player to `survival` and gives them the kit there. [Wait until](action-types#wait-for) holds the list until the player has arrived; if that takes more than 30 seconds, `otherwise` runs and the rest does not. The first two actions have a condition of their own (`if`), and [stop](action-types#stop) ends the command there: who already has the kit gets no further.

```yaml
commands:
  starter:
    command: /starter
    actions:
      - type: message
        message: "<red>You have had your starter kit."
        if:
          - var: "starter = yes"
      - type: stop
        if:
          - var: "starter = yes"
      - type: connect
        server: survival
      - type: wait_for
        until:
          - server: survival
        within: 30s
        otherwise:
          - type: message
            message: "<red>Survival did not answer. Try again later."
      - type: server_command
        server: survival
        command: "give %player_name% iron_pickaxe 1"
      - type: set_var
        name: starter
        value: "yes"
      - type: message
        message: "<green>Your pickaxe is in your inventory. Have fun!"
```

## An event server that opens for an evening

`/event open` makes the proxy know one more server and [repeats](action-types#repeat) an invitation five times, a minute apart. `/event close` brings everybody back and makes the proxy [forget the server](action-types#remove-server) again. Nothing has to be written into `velocity.toml`.

```yaml
commands:
  event:
    command: /event
    permission: network.staff
    actions:
      - type: message
        message: "<gray>/event open, /event close"
    subcommands:
      open:
        actions:
          - type: add_server
            name: event
            address: "10.0.0.5:25566"
          - type: repeat
            times: 5
            every: 1m
            actions:
              - type: broadcast
                message: "<gold>The event is open! <click:run_command:'/server event'><aqua>[Join]</aqua></click> <gray>Said %turns_left% more times."
      close:
        confirm: 15s
        actions:
          - type: for_each
            players: "server:event"
            actions:
              - type: connect
                server: lobby
              - type: message
                message: "<yellow>The event is over. Thank you for coming!"
          - delay: 5s
          - type: remove_server
            name: event
```

## Votes counted for the whole network

[Set a network variable](action-types#set-global) keeps one number for everybody, also when the proxy restarts. Every text shows it with `%global:votes%`.

```yaml
triggers:
  count-votes:
    on: nuvotifier_vote
    actions:
      - type: set_global
        name: votes
        op: add
      - type: broadcast
        message: "<green>%vote_player% has voted. That makes <white>%global:votes%</white> votes!"
```

## A quiet screen

`/quiet` takes away what stands on the player's screen: the [chat](action-types#clear-chat), the [boss bars](action-types#clear-bossbar), the title and the [sounds](action-types#stop-sound).

```yaml
commands:
  quiet:
    command: /quiet
    actions:
      - type: clear_chat
      - type: clear_bossbar
      - type: clear_title
      - type: stop_sound
```

## Links in the pause menu and words in the chat

When a player joins, their pause menu gets [your links](action-types#server-links) (Minecraft 1.21 and newer) and the chat offers [some words](action-types#suggestions) with Tab (1.19.1 and newer). Players with an older game notice nothing.

```yaml
triggers:
  extras:
    on: join
    actions:
      - type: server_links
        links:
          - "website | https://example.com"
          - "<aqua>Our Discord | https://example.com/discord"
      - type: suggestions
        words: [":heart:", ":star:", "gg"]
        op: add
```

## To another network, with a note, and a menu from another plugin

`/partner` puts a [cookie](action-types#set-cookie) into the player's game and [transfers](action-types#transfer) them; the other network can read where they came from (Minecraft 1.20.5 and newer). `/menu` sends a [plugin message](action-types#plugin-message) to the server the player is on: channel and data are what the plugin there expects.

```yaml
commands:
  partner:
    command: /partner
    confirm: 15s
    actions:
      - type: set_cookie
        key: "mynetwork:origin"
        value: "%server_name%"
      - type: transfer
        host: play.example.net
        port: 25565
  menu:
    command: /menu
    actions:
      - type: plugin_message
        channel: "myplugin:main"
        data:
          - open-menu
          - "%player_name%"
```

## What another network, a plugin or a command leaves behind

The other side of the example above. [cookie](trigger-events#cookie) reads the note as somebody joins, and [transferred](trigger-events#transferred) greets those who come from another address. [plugin_message](trigger-events#plugin-message) hears a plugin on a server, and [command_done](trigger-events#command-done) runs after a command, here when a server took care of it.

```yaml
triggers:
  back-where-they-were:
    on: cookie
    cookie: "mynetwork:origin"
    conditions:
      - compare: "%cookie_value% = survival"
    actions:
      - type: connect
        server: survival
  from-afar:
    on: transferred
    actions:
      - type: message
        message: "<green>Welcome over here, %player_name%!"
  arena-won:
    on: plugin_message
    channel: "myplugin:events"
    conditions:
      - compare: "%plugin_data_1% = arena_won"
    actions:
      - type: broadcast
        message: "<gold>%player_name% has won on %plugin_data_2%!"
  after-the-vote:
    on: command_done
    commands: [vote]
    conditions:
      - compare: "%command_result% = server"
    actions:
      - type: message
        message: "<gray>Thank you for supporting us!"
```
