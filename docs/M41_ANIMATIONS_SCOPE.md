# M41 — Animations: Scope

**Status:** Asked for on 2026-12-27. The owner turned down a first mockup the same day, approved the second one and asked
for more examples and the three ideas of section 2. Built, checked ([section 9](#9-what-was-run)) and released as 1.12.0
the same day.
**Milestone:** M41.
**Audience:** Project owner, contributors.
**Primary outcome:** a server owner makes a title that types itself, a countdown or a news line that runs across the
screen in a minute, sees it exactly as the game will show it, and never writes a frame by hand unless they want to.

| Part | What it is |
|---|---|
| The action | `animation`: a text that moves on the action bar, as a title or subtitle, or on a boss bar |
| The creator | a dialog in Weditor with a game screen, 79 examples, and a time bar for every line |
| **Show me** | plays a whole command or trigger on the same game screen, with nobody online, and in the game as before |
| Presets | three new ones (*Welcome back*, *Big announcement*, *Event countdown*), and three that move now (*First-join welcome*, *Restart warning*, *Rank-up announcement*) |

## 1. How a text moves

A line has three parts that go together in any way: how it **appears**, what it does while it **stays**, and how it
**leaves**. Each part has ten kinds, *none* included. That is a thousand combinations out of three short lists, so nobody
has to search one long one.

- Every kind keeps each letter where it will stand in the end: a letter that is not there yet leaves a gap of its width.
  The game has only spaces of four pixels (five when bold) to make a gap with, so the plugin knows how wide every letter of
  the default font is. The table was measured; no picture of the game is in the repository.
- Several lines are several entries of the list with `wait: false`. There is no second kind of list, so everything else
  works on them: moving, copying, presets, the chat editor, YAML.
- A countdown is `<count>` in the text. It goes with every kind.
- Those who want every frame draw it: *Draw it frame by frame* starts from the frames of what is there.

## 2. Decisions (the owner, 2026-12-27)

1. **The screen has to match the game**: its default window of 854 × 480, the sizes and places of a title, a subtitle, an
   action bar, boss bars and the chat, and the widths of its letters.
2. **Show me** plays on that screen too.
3. **Values stay alive:** a placeholder in the text is read again every second.
4. **Two animations for one place:** the later one takes it, as in the game. `if-busy` can say *wait* or *skip*.
5. **Presets that move.**
6. **More examples:** 79 in nine groups, up from 12 in the mockup.

Taken while building:

- `to: player | server | everyone` with `view_permission`, because a countdown to a restart or an event is for everyone, and
  such a trigger runs for no player in particular. There it is always *everyone*.
- An animation that waits gives up after a minute. Something that comes faster than it can be shown would otherwise be
  further behind with every one.
- A preview in the game is always for the one player who asked, whatever `to` says, and stops after a minute.
- What is for one server ends for a player as they leave it, before the next server says anything. In the first version it
  was still shown there for up to a second, and then took that server's own greeting away with it. A run on a real proxy
  noticed.
- An animation has 28 fields. In chat, those that are not set are one row of buttons; as lines they would fill the screen.
- Plain titles and action bars know about animations: one of them takes the place of an animation, as it does in the game.
- **A new server's `/showcase` moves**, asked for by the owner after trying the test build: big letters, a line below
  them, a bar that counts down, and the train. Its lines in chat come when these are over: the game draws chat over the
  action bar for ten seconds, and the train would pass behind it. It is still one command. A `/train` on the proxy would
  take that command away from a plugin on a backend that has it, and a new server would have more to clear away. The
  four lines are one animation, so whoever opens it in Weditor sees what the creator can do. Servers that have their
  files already keep them.

## 3. One look, written twice

The page draws with `js/animation.js`, the plugin with the package `animation`. Both have to show the same letter in the
same colour at the same place in every one of the 20 moments of a second, so:

- both count with whole numbers and one table of chances, never with a random number;
- `tools/check/fixtures/animation.json` has made-up lines, and `animation-examples.json` every example in both languages.
  `animation-runtime.cjs` plays them as the page does and `M41AnimationCheck` as the plugin does, and both must come to the
  number in the file;
- `animation-groups.json` has 300 made-up lists: which entries play together is found twice as well.

## 4. What the game does by itself

| Place | What the game does | What the plugin does about it |
|---|---|---|
| Title | goes out when its time is over; a new title begins that time again, a new subtitle does not | sends it again before the time is over |
| Subtitle | is not shown without a title | sends an empty title with it |
| Action bar | stays for three seconds and fades in the last one | sends it again every one and a half seconds, and lets the game fade it at the end |
| Boss bar | none before 1.9 | nothing is sent to 1.8 |
| Colours | 16 before 1.16 | the nearest of the 16; the movement stays |
| A move to another server | titles and boss bars are cleared | shows it again on the new server |

## 5. Many players

A moment is worked out once, however many see it. Only what changed is sent, and to a player only what is new for them. A
text that stands still is sent again every one and a half seconds (action bar) or three and a half (title).

What costs is a text that changes all the time. The dearest there is, a title whose letters all change their colour 20 times
a second, shown to real connections on a real Velocity 3.5.1 (`real-proxy-acceptance.cjs audience`, the laptop of
[what VelocityConduit costs](M39_COST.md), once Java has warmed up):

| Players who see it | Moments each gets in a second | What the proxy needs |
|---|---|---|
| 300 | 20 | 113 % of one core, 6 % of the processor |
| 1,000 | 15 | 324 % of one core, 18 % of the processor |

- **The first design guessed.** It gave each message a price, 6 µs and one more for each piece of its text, and stopped at
  20 ms in each tick. The measurement showed 190 to 230 µs for a message, with the threads of the network, whatever its length.
  The same message also costs one machine several times what it costs another.
- **So nothing is guessed any more.** In each tick of 50 ms the plugin looks at the time that sending takes. All animations
  together get 1 ms for every core of the machine, 20 ms at most. With 1,000 players the threads of the network needed about
  eight times as long again, so it is a fifth of the processor at most, and less of a large one.
- **When that is not enough, they take turns.** Everyone sees fewer moments, always the present one, and nobody fewer than
  the others. The words and the times stay the same.
- **50 players a tick are always served,** so nobody misses anything on a small network, however slow the machine. After
  something that took long, such as a pause of Java, it goes on within half a second.
- One clock runs while anything plays, and none when nothing does.

So there is no limit on animations, lines, viewers or their length (a time is at most 7 days, as everywhere).

## 6. Light that flashes

Light that flashes more than three times a second can harm people with photosensitive epilepsy. *Blink* takes a second,
none of the examples flashes faster than that rule allows (`animation-runtime.cjs` looks at every moment of each), and the
plugin warns when `blink` is set to less than 334 ms. In Weditor nothing moves by itself for those whose system asks for
less motion: the screen shows the text when it is all there.

## 7. Not in it

- A boss bar that stays until another action ends it.
- Animations in the tab list: they would run for everyone without an end, which needs a measurement of its own.
- Keeping one's own look for the next animation. The examples keep the words that are typed, so this would be useful.
- One server by its name in `to`.

## 8. How it is checked

| Check | What it proves |
|---|---|
| `animation-runtime.cjs` | the page's drawing against the fixtures; every example fits on the screen, has a picture for each sign and does not flash; what *Show me* has on its screen |
| `M41AnimationCheck` | the plugin's drawing against the same fixtures; what is sent, when and to whom; busy places; many viewers; reading and refusing the YAML |
| `web-animation-acceptance.cjs` | the creator in a real browser: laptop, desktop, phone and 320 px, both languages and themes, and with letters as wide as those of Linux |
| `web-show-acceptance.cjs` | *Show me* on the game screen, for oneself and for another player |
| `real-proxy-acceptance.cjs animation` | five versions of the game from 1.8 to 1.21 on a real Velocity: what arrives, when, and that a title never goes out in between; and `/showcase` as a new server has it |
| `M38aDefaultsCheck` | `/showcase` has an animation at every place, all of them play together, only who types it sees them, and its lines in chat come last |
| `real-proxy-acceptance.cjs audience` | 300 players and more who see the same animation: that each gets the same moments, and what it costs |
| `real-proxy-acceptance.cjs show`, `presets`, `pictures` | *Show me* in the game, the presets that move with a player who joins, and the pictures of the README |

## 9. What was run

On 2026-12-27, on Windows 11 with Java 25:

| | Result |
|---|---|
| The Java checks | 133 programs, more than 8,000 checks, all passed |
| `animation-runtime.cjs` | 876 checks passed |
| The browser checks (Chromium) | 16 programs, 3,028 checks, all passed. One of them makes an animation through the relay |
| The same with Linux line ends, in UTC and on a processor half as fast | all passed, after one check that measured too narrowly was corrected |
| The first run on GitHub, whose Linux has wider letters | a name beside the time was cut in the creator. Its column now grows with the name, and the check has a run with such letters |
| Real Velocity 3.5.1 | `animation` 52 checks, `show` 26, `presets` 22, `pictures` 12, `audience` 10 with 300 players and 10 with 1,000: all passed |
| Real Velocity 4.4.1 | `animation` 52 checks, all passed |
| The real game | the owner tried a test build on a proxy of their own and found it in order. The sizes, the times and the widths of the letters on Weditor's screen were taken from the game before |
| From 1.11.1 to this version and back, in one folder | nothing is lost. 1.11.1 leaves out a definition that has an animation, names it in the log, and loads the others |

**Not tried yet:**

- What it costs on Linux. The plugin measures its own time, so it stays within its share there too.
- Browsers other than Chromium.
