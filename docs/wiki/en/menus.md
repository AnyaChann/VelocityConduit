# Menus, dialogs and sidebars

VelocityConduit can put things of its own on a player's screen: a chest with items to click, a window with fields to fill in, a book, and lines at the right side. They work on every server of your network, and nothing has to be installed there. Each is an [action](actions) like a message, so a command or a trigger can open it.

| | What it is | From which version of the game |
| --- | --- | --- |
| [menu](action-types#menu) | a chest of one to six rows | 1.8 |
| [dialog](action-types#dialog) | texts, fields and buttons | 1.21.6; older games get its texts and buttons in chat |
| [book](action-types#book) | pages to read | 1.8 |
| [sidebar](action-types#sidebar) | up to 15 lines | 1.8 |

A new installation has one of each: type `/menu`, `/feedback`, `/handbook` and `/panel`.

## Make one

1. Open a command or a trigger, press **Add action** and choose **Menu**, **Dialog** or **Sidebar**.
2. Choose an example, or begin with an empty one. The examples for choosing a server already hold the servers of your network.
3. The game's screen is on the left. Click a slot to give it an item, and pull an item to move it. In a dialog, click the part you want to change.
4. **Item** has its name and lines, **When clicked** what it does, and **Who sees it** the conditions. The actions in it are made like all others, and one of them can be another menu.
5. **Try it** lets you click as a player does and says what would happen. **Show me** opens it in your own game.
6. Press **Add**, and then **Save** as always.

A menu can also be made in the game, on the chest itself: see [A menu on the chest itself](editor#a-menu-on-the-chest-itself).

- **Quick to fill.** Take an item from **Often used** and pull it over several slots. **Border** and **Fill the rest** lay glass panes, and **Spread evenly** gives the items equal distances. The arrow keys go from slot to slot, **Delete** empties one, and **Ctrl+Z** takes a step back.
- **Every item of every version.** The search knows the items of each game from 1.8 on, and says since when there is one. Set **Oldest game of your players**, and only items that this game has are offered. For an item that is newer, **Another item for older games** gives the others something fitting.
- **The version that counts is the player's own.** Your servers may run different ones: everybody sees the items their own game has. It is the same with ViaVersion on the proxy.
- **The items look as in the game.** The proxy fetches the pictures from Mojang when somebody first signs in to Weditor. Until they are there, for an item that is not among them, and where **The game's own pictures** is off in [Configs](configs), you see drawings made for VelocityConduit that follow the shapes and colours of the game. Players see the pictures of the game or of their resource pack.

## A menu

```yaml
commands:
  servers:
    command: /servers
    actions:
      - type: menu
        title: "<dark_aqua><bold>Where to?"
        rows: 3
        items:
          - slot: 12
            item: diamond_sword
            name: "<aqua>Survival"
            lines:
              - "<gray>Playing now: <white>%proxy_server_online:survival%"
            actions:
              - type: connect
                server: survival
          - slot: 16
            item: netherite_pickaxe, diamond_pickaxe
            name: "<red>Staff only"
            if:
              - permission: network.staff
            click: right
            close: false
            actions:
              - type: message
                message: "You clicked with the %click% button."
          - slot: border
            item: black_stained_glass_pane
            name: " "
        on_close:
          - type: message
            message: "<gray>Until next time."
```

- **Places** count from 1 at the top left, nine in a row. `slot` also takes a span (`10-17`), several (`1, 3, 5`), `border` for the edge of the chest and `rest` for all that is free. `border` and `rest` never cover another item.
- **Items** have the names of the game, for example `diamond_sword`. Write several with a comma between them, and each player sees the first one their game knows: `copper_golem_statue, lightning_rod`. A game that knows none of them shows a sheet of paper with the same name and lines, so the button can still be clicked; `air` keeps a place empty.
- **How it looks**: `name`, `lines`, `amount` (1 to 99), `glint: true` for the shine of an enchantment, `head` for a player's head (a name, or the text of a skin), and `model` for a resource pack.
- **Who sees it**: with `if` an item is only there for players for whom the [conditions](conditions) hold. Two items at the same place are allowed: the first that holds is shown.
- **A click** runs the `actions` of the item, and `%click%` says how it was: `left`, `right`, `shift` or `other`. `click: right` lets only that one count. The menu closes; `close: false` keeps it open.
- **Values** such as `%player_ping%` are read again every second. Another time goes into `refresh`, or `never`.
- `on_close` runs when the player closes the menu without a click. With `wait: true` the next action waits until it is closed.

An action inside an item can open another menu, so menus with several pages are only menus that open each other.

Nothing in the menu belongs to the player: they cannot take an item out, and their own stay where they are.

## A dialog

```yaml
commands:
  report:
    command: /report
    actions:
      - type: dialog
        title: "<gold>What is wrong?"
        parts:
          - text: "<gray>Our staff read this at once."
          - field: who
            label: Who is it about?
          - field: reason
            label: What happened?
            lines: 4
          - choice: kind
            label: What kind?
            options: [Chat, Griefing, Cheating]
          - range: sure
            label: How sure are you?
            from: 1
            to: 5
          - switch: answer
            label: Send me an answer
          - button: "<green>Send"
            actions:
              - type: message
                to: permission:network.staff
                message: "%player_name% reports %who% (%kind%, %sure%/5): %reason%"
          - button: "<gray>Cancel"
```

- Every part is one of `text`, `field`, `switch`, `range`, `choice` or `button`. The word after `field`, `switch`, `range` and `choice` is a name: in the actions of a button, `%who%` is what stands there.
- A `field` takes 256 characters unless `long` says otherwise, and has as many `lines` as you give it. `start` is what a part holds at the beginning.
- The game puts texts first, then the fields, then the buttons.
- `esc: false` leaves only the buttons to close it.
- A game before 1.21.6 has no dialogs. Its player reads the texts in chat and clicks the buttons there; the fields then keep what they begin with. For those players, [ask in chat](commands#several-ways-to-type-it) is the better way to get an answer.

What a player writes is only text: colours and clicks in it do nothing, and it never becomes part of a command by itself.

## A book

```yaml
- type: book
  text:
    - "<dark_blue><bold>Rules"
    - ""
    - "1. Be kind."
    - "---"
    - "2. No griefing."
```

A line with only `---` begins a new page. The book opens at once; the player does not get an item. Links and hover texts work in it.

## A sidebar

```yaml
triggers:
  panel:
    on: join
    actions:
      - type: sidebar
        title: "<gold><bold>MY NETWORK"
        lines:
          - ""
          - "<gray>Server: <white>%server_name%"
          - "<gray>Online: <aqua>%proxy_total_players%"
          - ""
          - "<yellow>play.example.com"
```

- It stays until [clear_sidebar](action-types#clear-sidebar), until its `duration` is over, or until the player leaves. A change of server does not take it away.
- The values in it are read again every second, or as `refresh` says.
- A second sidebar takes the place of the first.
- A server can have a sidebar of its own, and so can another plugin on the proxy, such as TAB. Yours is shown in its place, and the other one comes back when yours goes. With `if-busy: skip` the other one stays instead.

For a sidebar on some servers only, start it with `on: server_switch` and a condition, and take it away on the others:

```yaml
triggers:
  panel-in-lobby:
    on: server_switch
    actions:
      - type: choose
        branches:
          - if:
              - server: lobby
            actions:
              - type: sidebar
                title: "<gold>Lobby"
                lines: ["<gray>Choose a game with <white>/servers"]
        else:
          - type: clear_sidebar
```

## Away and back

`on: afk` starts when a player has done nothing for the time in `after` (5 minutes if there is none): not moved, not looked around, not clicked, not written. `on: back` starts when they do something again after at least that time. `%afk_for%` is how long it was.

```yaml
triggers:
  away:
    on: afk
    after: 10m
    conditions:
      - not:
          - server: lobby
    actions:
      - type: close_menu
      - type: connect
        server: lobby
  back:
    on: back
    after: 10m
    actions:
      - type: message
        message: "<gray>You were away for <white>%afk_for%</white>."
```

A player whom a server moves is still away. Somebody whom a machine pushes around, with water for example, is not: use the condition below together with your own rules when that matters.

## What the game knows about a player

Four [conditions](conditions) read what goes on in the player's game:

- `afk: "> 10m"`, or `afk: true` for five minutes;
- `world: nether`, or the name of any world as its server calls it;
- `game_mode: creative`, or several;
- `health: "< 6"`, where 20 is full.

They work without anything on your servers, and cost nothing while no command and no trigger uses them.

## When something is not shown

- **A menu of the server is open.** Yours takes its place, as if the player had closed the other one. `if-busy: skip` leaves the server's open.
- **The server's own sidebar does not come back** right after you wrote your first one: VelocityConduit did not look for it before. It does from the next change of server or the next join on.
- **The version of the game is newer than VelocityConduit knows.** Nothing is shown to those players, and the console says so once; everything else works. A new version of VelocityConduit brings the new game.
- **Bedrock players** see menus and forms as Geyser draws them.
- **Show me** shows a menu, a dialog, a book or a sidebar to you alone. Clicks in it do nothing; to try those, use the command yourself.
