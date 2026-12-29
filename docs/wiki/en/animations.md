# Animations

Text that types itself, shines, counts down or runs across the screen. An animation is an [action](action-types#animation) like a message: it stands in the list of a command or a trigger, and shows on the action bar, as a title, as a subtitle or on a boss bar. A new installation has one at each of these places: type `/showcase` in game.

## Make one

1. Open a command or a trigger, press **Add action** and choose **Animation**. To move a text that is there already, open its title, action bar or boss bar and press **Make it move**.
2. Choose one of the 79 **Examples**: greetings, events, countdowns, news, rewards, warnings and more. Search them by a word, or press the name of a group. Rest the mouse on one to play it on the screen.
3. Press **Edit this one**, and write your words under **Text**. They stay when you choose another example, and take on its colours.
4. Change what you like. **Appears**, **Stays** and **Leaves** are three parts that go together in any way.
5. Press **Show me**. It plays in the game for you, or for a player you choose, and again after every change. A second press stops it.
6. Press **Add**, and then **Save** as always.

The screen in the creator has the letters, the places and the size of the game's default window. It says when a text is too wide for that window. **Surprise me** tries another look for the same words, and **Ctrl+Z** takes a step back.

## Several texts at once

**Add a text at another place** adds a line. A title, its subtitle, the action bar and a boss bar can all play together. The settings are those of one text at a time: press its name beside the settings or under the screen, or press the text on the screen itself, and it is framed there.

Under the screen every line has a block for each of its parts: pull the edge of a block to give that part more time, or the whole block to let the line begin later. **+** and **−** beside the time draw it larger or smaller, as does the mouse wheel with **Ctrl**. From the keyboard the left and right arrows change a block, the up and down arrows go to the next line, **Space** plays and **Delete** leaves the line out.

In the file every line is an `animation` of its own:

```yaml
- type: animation
  show: title
  text: "<gold><b>TOURNAMENT</b></gold>"
  in: unfold
  while: shine
  stay: 5s
  wait: false
- type: animation
  show: subtitle
  text: "<gray>Type <white>/event</white> to join"
  after: 500ms
  stay: 4s
```

Those that follow one another play together when all but the last say `wait: false`, all are for the same players (`to`, `view_permission` and `if-busy` are the same), and each has a place of its own. The next action comes when the last line is over, or at once when the last one says `wait: false` as well.

## Who sees it

The button with the person on it says who sees the animation. It opens what holds for all its lines together: who sees it, whether the next action waits for the end, and what happens when the place is taken.

- **This player** (`to: player`): the one the trigger runs for, or who typed the command.
- **Their server** (`to: server`): everyone on the server that player is on.
- **Everyone** (`to: everyone`): the whole network. A trigger that runs for no player in particular, such as one at a set time, always shows it to everyone.

**Only with permission** leaves out those who do not have it. Whoever joins, or comes to that server, while it plays sees it from then on, and for whoever leaves that server it ends.

## When the place is taken

A player has one title with its subtitle, and one action bar. Boss bars stand under each other. **If the place is taken** says what to do while another animation is there:

| Choice | In the file | What happens |
|---|---|---|
| **Take its place** | `replace` | The other one is gone at once. This is the usual. |
| **Wait for its turn** | `wait` | It comes when the other one is over, if that is within a minute. |
| **Do not show it** | `skip` | The other one plays on. |

An ordinary title or action bar always takes the place. The plugins on your game servers know nothing of this: a player sees what was sent last.

## Countdowns and changing values

- `<count>` in the text is the time that is left, and `<bar>` a bar that runs out. **Countdown** under **Stays** puts the number in. The text counts for as long as it stays.
- Placeholders such as `%proxy_total_players%` or `%player_ping%` are looked up again every second while the text is there. What a player typed stays as it was.

## Frame by frame

**Draw it frame by frame** turns the animation into single frames. Change, copy, move or remove each of them. With **Shift** or **Ctrl** you choose several at once, on a phone with **Choose several frames**, and what you press then is done to all of them. **Show the frame before** draws the last picture faintly under the one you work on; players never see it. Or press **As text** to write them as lines: one for each frame, with `300ms | ` in front of one that lasts longer. **Use the ready kinds** leads back.

## What the game can do

- A text changes 20 times a second at most.
- Chat lies over the action bar: in the game's usual window, a message of several lines covers it for ten seconds. Let such a message come after the animation, as in `/showcase`.
- Colours such as `#ff8800` need Minecraft 1.16; older games show the nearest of the 16 colours. Boss bars need 1.9.
- Text that flashes more than three times a second can harm people with photosensitive epilepsy. None of the examples does, and the plugin warns about a **Blink** that is too fast.
- There is no limit on how many play, or on how many players see them. When several hundred players see a text whose letters all change colour, the plugin sends fewer moments of it, so that the proxy stays quick. The words and the times stay the same.

Whole definitions to copy are among the [worked examples](examples#a-title-that-moves).
