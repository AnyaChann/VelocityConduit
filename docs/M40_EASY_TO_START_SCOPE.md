# M40 — Easy to start, deep to explore: Scope

**Status:** Drafted 2026-12-25. The direction is the owner's, who took every decision of section 10 the same day, asked for
M40f and approved the mockup, with one addition: an *Overview* page, approved as well. M40f is released as `1.10.2`
(2026-12-25), M40a to M40e as `1.11.0` (2026-12-26).
**Milestone:** M40.
**Audience:** Project owner, contributors.
**Primary outcome:** someone who has never written a config file gets something of their own working, and sees it in
game, within five minutes of installing. Someone who likes to dig finds everything that is there today, and loses nothing.

| Stage | Question it answers |
|---|---|
| **M40a The first five minutes** | I installed it. What now? |
| **M40b See it at once** | Did it work, and what does it look like in game? |
| **M40c Text without codes** | How do I make a word gold, or a link clickable? |
| **M40d Simple first, all of it one step away** | Which of these fields matter to me? |
| **M40e Everyday jobs** | How do I send players to one of my lobbies? |
| **M40f Many players** | Does it stay steady with a thousand people online? |

## 1. The rule

**Every screen starts simple, and the next level is one step away.** There are four levels, and each leads to the next:

1. **A preset:** answer two or three questions.
2. **The page of a command or trigger:** what it does, in plain words.
3. **More options:** conditions, limits, what happens on failure, chains.
4. **YAML, chat, the Java API:** everything, for people who prefer files or code.

A new feature has to say which level it belongs to. Nothing is removed from a deeper level to make an upper one simple.

## 2. What a new person meets today

Seen in Weditor as a new server shows it, version 1.10.1, on 2026-12-25.

**Already good:** one jar, one command, no port to open. From the first screen, a preset is three clicks away from working:
**Add**, the preset, **Save**. The preset shows a preview before anything is saved.

**Where they get stuck:**

| Where | What happens |
|---|---|
| The console after the first start | It says the editor is "Enabled for on-demand use" and names a command. It does not say what to do first |
| The first screen | Five examples on the left, four of them off, and a large empty area that says "Select a definition from the list". The helpful part, the presets, is behind **Add** |
| The *First-join welcome* preset | It tells players to type `/rules`, which is switched off on a new server |
| After **Save** | A first-join welcome runs for the next new player. The owner has already joined, so they cannot see it without resetting their own state |
| Any text | Colours are typed as `<aqua>…</aqua>`, and `%player_name%` has to be known |
| The page of a trigger | *On failure*, *On error*, limits and the triggers that follow are on the page of a simple welcome too |

## 3. Goals

1. A new server's first screen offers jobs, not files.
2. The owner sees a message in game before any player does.
3. Nobody has to know a colour code, a placeholder or a YAML key to make a good-looking message.
4. A page shows what the definition uses. The rest is folded, named and easy to find.
5. Weditor and chat can both do it, in English and Vietnamese, on a laptop and a phone.
6. A busy network gets the same steady page and the same light plugin as a small one (section 9 says how busy).

## 4. Non-goals

- No second, smaller editor and no "beginner edition". It would double the documentation and trap people in it.
- Nothing in existing files changes by itself, and no YAML key goes away.
- No new events, conditions or integrations, apart from what M40e needs.
- No account, no telemetry and no AI in the plugin.

## 5. M40a — The first five minutes

- **A start page** in the empty area of Weditor: *What do you want to do?*, with six jobs that open a preset: welcome new
  players, a `/lobby` command, a Discord link, regular announcements, a restart warning, staff chat. Below them: all
  presets, start blank, and import a file.
- It stays the page shown when nothing is open. Once the server has definitions of its own, it is shorter, with what
  needs attention from the check-up.
- **On a phone** there is no empty area, and *Commands* and *Triggers* open with their list. The question is asked on the
  Overview page only, and never stands in the way of the list.
- **An *Overview* page**, added by the owner when approving the mockup on 2026-12-25: the state of the whole server at a
  glance, with a place of its own in the menu. Built; it is described [below](#the-overview-page).
- **The console** ends the first start with one sentence: run `/vc weditor`, open the link, choose what you want to do.
  Later starts keep the short form.
- **A preset never points at something missing.** *First-join welcome* no longer mentions `/rules` unless that command is
  on, and a check looks for the same mistake in the other presets.
- **After Save** the page says what happens next, for example "The next new player will see this", with **Show me**
  (M40b) and **Change more**.

**Built on 2026-12-25.** What was decided on the way, and what was found:

- **The start page is in two places:** on the Overview of a server with nothing of its own, and beside the list of
  *Commands* and *Triggers* on every server while nothing is open. It does not repeat what needs attention, because the
  Overview has that now.
- **A server is new** until it has a command or a trigger of its own, or one of the examples of earlier versions is
  switched on. The sentence in the console stays until then too.
- **A job opens the questions of its preset at once.** *All presets*, *Blank command*, *Blank trigger* and *Import YAML* keep
  the names they have elsewhere.
- **After Save there is a panel** instead of the definition's page. It says who gets it, when it runs next, or which
  permission a player needs. *Show me* joined it with M40b.
- **A server shortcut is called like the server it leads to**, until somebody types another name.
- **A new server gets one command, `/showcase`, and no trigger.** The examples that were there before, switched off, had to be
  found, understood and changed first; now the start page asks. Each file keeps one example in a comment.
  Changed by the owner on 2026-12-28: a new server gets examples again, of what only this plugin does. They hold none of the
  names a preset suggests, and the start page still asks until one of the switched-off ones is on.
- **Found and fixed:**
  - A file that could not be read was named in the console only. It is on the Overview and in `/vc check` now.
  - The console did not know `/vc weditor` with its slash, although every guide writes it that way.
  - On Windows, every new file came with the warning that editing it would need a confirmation. It does not.
- **Measured** by a script on a real proxy: three presses and three answers from the link to a saved welcome, about four
  seconds after the command, and the next new player got it. On a phone, through **Add**: four presses.
- **Proof:** `M40StartCheck`, part of the suite; `web-start-acceptance.cjs`, from a small phone to a wide screen; and
  `real-proxy-acceptance.cjs presets`.

### The Overview page

In the mockup since 2026-12-25 and approved by the owner the same day, in the place of *Check-up*. It is the first screen
after signing in.

| What it shows | Where it comes from | On a busy network |
|---|---|---|
| **Is everything all right?** One line, and under it what needs attention: what the check-up finds, and triggers whose runs failed, each with *Open* | The check-up and the recent runs | Five of them, all on request |
| **Four numbers:** players online, commands on, triggers on, trigger runs since the start | Known already, but for the runs: one counter for each trigger | They change in place |
| **Players by server** | Velocity counts them | The five fullest servers, how many more there are, and all 40 on request |
| **Coming up:** when each schedule runs next, and how often the others repeat | The triggers | The next five |
| **Ran lately:** each trigger with its runs, its failures and its last run | The same counters | The eight latest, all on request. One row for each trigger, not for each run: a trigger on every join runs thousands of times an hour |

- **A new server** is asked *What do you want to do?* first. *Ran lately* is left out until a trigger has run.
- **Nothing moves.** The numbers are brought up to date every few seconds while someone looks at them. The rows keep their
  places until the page is opened again.
- **It takes the place of *Check-up* in the menu**, because everything the check-up finds is on it, and a phone keeps its six
  even tabs. `/vc check` stays, and names failed triggers too.

**Built on 2026-12-25:**

- **Counts that stay right.** Each trigger has counters of its own, so *Ran lately* does not depend on how many lines *Recent
  runs* still holds. They survive a reload and end with the proxy.
- **A failed trigger needs attention** until it is changed, or until it has run well for a day.
- **While the page is open**, it asks for the numbers alone every 5 seconds, through the relay every 15. After a reload, or
  when a server is added, the answer is the whole page again. A page nobody sees asks for nothing, and a page left open
  keeps nobody signed in.
- **With 1,000 players, 40 servers and 100 triggers** the whole page is 10 KB and takes the proxy 13 ms; the numbers alone
  are 2.7 KB and take 2 ms.
- ***Add* on this page** offers a blank command and a blank trigger, because the page belongs to neither kind.
- **Found on the way, in 1.10.2:** a `schedule` with several times in the hour that comes twice when summer time ends ran
  twice at each of them. Fixed.
- **Proof:** `M40OverviewCheck`, part of the suite; `web-overview-acceptance.cjs`, from a small phone to a wide screen, with 2
  and with 1,240 players; and `real-proxy-acceptance.cjs overview`.

## 6. M40b — See it at once

- **Show me** plays the visible part (chat message, title, action bar, boss bar, sound, waits) for the person who pressed
  it, in game, with their own name in the placeholders. It also works from an unsaved draft.
- **It never does anything else:** no commands, moves, kicks, counters or chains. Those are listed as "left out".
- It is sent only to the player who opened Weditor. From a console link the person picks one online player, because the
  console may do anything already.
- The edit permission is required, with a short wait between two uses. In chat: `editor show <command|trigger> <name>`.

**Built on 2026-12-25:**

- **In chat it is `editor play`**, not `editor show`: that name was taken, it prints a definition. The buttons say
  *[Show me]*.
- **It is the plugin's own code that sends**, so a preview looks like a real run. An action says itself how it is shown to one
  player (`VisibleAction`); every other action, those of add-ons too, is left out. An action added later is left out as well
  until it says so.
- **What it does not ask:** whether the definition is switched on, its conditions, its permission, its cooldown and its
  limits. The point is to see it, and *Try it* answers the other question.
- **A broadcast** is shown to that one player, and the page says so.
- **Waits are played**, but at most 5 seconds of each, and a boss bar or title goes away after 10. The page gives the real
  length beside it.
- **What only a real run knows**, such as what somebody typed, stands as `<message>`, and the page says that too.
- **A command with subcommands** has a choice of which one to see.
- **Whoever is signed in from the game sees it themselves**, whatever the request says. Someone the console chose is told first
  that an admin is showing them a preview.
- **After Save**, the panel offers *Show me* first.
- **A second one** takes the place of the first. The wait between two is one second, and the page waits by itself.
- **With 1,000 players online** the list to choose from is 39 KB and takes the proxy 4 ms. The page draws eight rows of it, and
  a field finds the others.
- **Proof:** `M40ShowCheck`, part of the suite: every action and command type goes to a player who fails the check at anything
  but showing. `web-show-acceptance.cjs`, from a small phone to a wide screen, with 2 and with 1,240 players. And
  `real-proxy-acceptance.cjs show`, with two players: only the chosen one sees it, nobody is moved, no command runs, no run
  is counted, and a once-only trigger still runs for them afterwards.

## 7. M40c and M40d — The page itself

**M40c Text without codes**
- Every message field gets a small bar: colours, gradient, bold and the like, a link, hover text, and **Insert** for
  placeholders, listed by what they mean ("the player's name") with an example.
- It writes the same MiniMessage text as today. The text stays visible and editable, so people learn the codes by
  using it, and files stay as they are.
- The questions of a preset use the same field.

**Built on 2026-12-25:**

- **Every field that holds a text players see has the tools**: a command's message, a subcommand's, those of every action, and
  the questions of a preset whose answer becomes one. The server says which fields those are, for add-ons too.
- **For the words that are selected, or for the whole text.** The panel says which. After a change the words stay selected, and
  the browser's own Undo takes it back. Ctrl+B, Ctrl+I and Ctrl+U work as everywhere.
- **Only the chosen words change.** The page reads a text as the server does, so a new colour takes the place of the old one, no
  tag is cut in two, and nothing outside changes its look.
- **A link is changed as a whole**, wherever in it one clicks. A placeholder in an address or a command is refused with a
  reason, because the server does not fill it in there.
- **Insert** lists what makes sense in that place: first what only this event or this command brings, then the player, the
  network and the time, each with an example. Nothing about a player where there is none.
- **A text with & codes** keeps them. *Change to tags* rewrites it with the same look, and the tools need that.
- **Faults of the server found on the way, and fixed:** a placeholder inside a gradient or rainbow was shown as `%player_name%`;
  a link whose address holds `&b` was refused; a text whose only tag was one such as `<!bold>` was shown as written.
- **Proof:** `M40TextCheck` reads what the tools write with the server's own parser, letter by letter, once also for 20,000
  made-up cases. `web-text-acceptance.cjs` uses them from a small phone to a wide screen.

**M40d Simple first**
- A definition shows what it uses. *On failure*, *On error*, limits, conditions and following triggers that are empty move
  under one **More options**, each with a line that says when you would want it.
- A part that is in use is never hidden. Weditor remembers in the browser if someone keeps *More options* open.
- **Show as YAML** on each command and trigger, beside the form, for people who want to go from one to the other.

Built on 2026-12-26:

- **More options is the last card of the page.** Its title line names what is in it. A press puts a part in its usual place,
  open and with the cursor in it. On a trigger these are *Only when*, the per-player limits, *On failure*, *On error* and the
  triggers that follow; on a command the aliases, the permission, the cooldown, the sound, the optional fields of its type and
  the subcommands.
- **Never out of sight:** a part that holds a value, text that is typed and not saved, or an error. One that was added or
  emptied by hand stays until the definition is opened again.
- **With one list of actions** there are no tabs above it.
- **Always show every part** gives back the page of before. The browser remembers that, and whether the card is open.
- **The page knows no list of optional parts.** They come from the server's field specs, so the parts of an add-on's command
  type are there as well.
- **Form | YAML** at the top of *What it does* are two views of one definition, for commands and triggers (first a tab of its
  own; the owner's wish to have them together). YAML shows the lines of the file with their comments, and with an open draft what
  saving it writes. Who may look around may read it.
- **It can be typed there as well** (the owner's wish on seeing it). *Edit* turns the text into a field with line numbers
  and colours; *Put in the draft* hands it to the same draft, review, checks, permissions and backup as a form's change.
  - Only the definition's own lines are replaced, comments and layout as typed. The rest of the file stays letter by letter.
    This now holds for changes of structure made in a form too, where the whole file used to be written anew.
  - What cannot be taken is refused with its line in plain words: a tab, a colon in a text, an open quote, a key written
    twice, another name, a second definition, an anchor. The draft stays as it was and so does the typed text.
  - What can be read but makes no sense goes into the draft with its errors, as from a form.
  - A text typed over an older one is refused, not merged. Typed text survives a redraw and a reload of the page.
  - Not in this version: renaming there, and suggestions while typing.
- **On a phone** the tab *Recent runs* is called *Runs*, so the tabs keep one line, and the switch stands under them.
- **Proof:** `M40SimpleCheck` compares the YAML with the file, letter by letter, and with what a save writes. It types some
  2,800 odd definitions and opens every view of each.
  `web-simple-acceptance.cjs` uses the page from a small phone to a wide screen.

## 8. M40e — Everyday jobs

- **More than one lobby:** a list of servers where one name is allowed today, in `type: server` and in `connect`, with a
  way to choose: the first that answers, the fewest players, or at random.
- **When a server stops:** its players can be sent to one of those servers, with a message, instead of being disconnected.
- **A Wiki page "How do I…?"** in both languages: a question, the preset that does it, and one sentence on how to take it
  further. Weditor's search finds these too.

**As built (2026-12-26):**

- `server` takes a name or up to 50 names; `pick` is `first` (as it was before), `fewest` or `random`. `fewest` counts the
  players on their way as well, so that 300 people who lose their server at once do not all pick the same lobby. A server
  that does not take the player is passed over, for whatever reason; only when none does is it a failure.
- The event is `server_stopped`, with `%stopped_server%`. It needs no setting of its own: the first `connect` action of the
  trigger says where the player goes. A kick is told apart by asking the server whether it still answers, once for
  everybody; nothing is asked while no such trigger is switched on. With `enable-status=false` a server never answers, which
  the reference and the Wiki say.
- Two presets, *Lobby command* and *When a server stops*, with a new kind of question, `servers`.
- The Wiki page answers with every bundled preset, and its links open the preset's questions. On the public Wiki the names
  are plain text. `M13I18nWikiCheck` keeps the page complete.
- Checks: `M40JobsCheck` (1,000 players on a server that stops), `web-jobs-acceptance.cjs`, and a real proxy whose backend
  is stopped (`real-proxy-acceptance.cjs`, scenario `stop`).

## 9. M40f — Many players

Asked for by the owner on 2026-12-25: what Weditor shows and what the plugin does must both stay steady on a server with
many players. This holds for every stage above, and part of it is work of its own.

**How busy:** 1,000 players online on 40 servers, 100,000 players who have ever joined, 100 triggers, and a proxy with
512 MB of memory. Each new part says what it costs at that size.

**Built on 2026-12-25**, all but the two lines below that belong to M40b and M40e. Measured with simulated players, Java 25
and `-Xmx512M`, on the laptop of [what VelocityConduit costs](M39_COST.md):

| What | 1.10.1 | Now |
|---|---|---|
| The look at the triggers every second (10 `conditions_met`, 10 `interval`) | 0.9 ms with 1,000 players, 3.4 ms with 2,000. Good | The same |
| All 10 `interval` triggers due for everyone in the same second | 0.2 s with 1,000 players, 0.5 s with 2,000. Nothing keeps the next look from starting while one still runs. When two overlap, some players get the message twice | The next look waits, and nobody gets a message twice |
| Saving the players | The whole of `state.json`, about every two seconds while people join and leave. With 50,000 known players: 21 MB, 0.5 s and 210 MB of garbage each time. With 100,000: 41 MB, 1 s and 430 MB | Only those who changed: 100 of them in 3 to 4 ms, whatever the number of known players |
| Reading the players at the start | Good up to 150,000 known players, with nothing else in memory; a real proxy has less room. With 200,000 the memory runs out, **the file is taken for a damaged one and put aside, and every player counts as new** | 0.05 s with 100,000 known players, 0.2 s with 500,000, and 5 to 8 MB of memory with either |
| Recent runs | 500 lines for all triggers together. One reminder sent to 600 players pushes every other trigger out | 5,000 lines, 2 to 3 MB when they are used up. Then the trigger with the most lines gives up its oldest |
| Choosing a player in Weditor, to test a condition | 1,240 rows in one list, and no way to search | 50 rows, and a field to search all of them |
| Names offered while typing a command | Every online player, whatever was typed | At most 50, those that begin with what was typed |

**What the plugin does**

- **State:** the players are in a SQLite database, `state.db`, and `state.json` stays beside it as a copy for older
  versions. See [below](#the-players-state).
- **The look every second** never starts while the one before still runs. A late one runs once. A trigger that hangs, usually
  in another plugin's placeholder, is named in the log and left to itself, and the others go on.
- **Recent runs:** a busy trigger cannot push out a quiet one.
- **Names while typing:** only those that begin with what was typed, at most 50.
- **Sending players on (M40e):** when a server with 300 players stops, each target is asked once whether it answers, not
  once for every player. Players on their way count, so they spread over the lobbies instead of all choosing the same one.
- **Show me (M40b)** reaches one person, however many are online.

### The players' state

The first plan was to add the changed players as lines to a small file beside `state.json`. The owner asked for a database
instead, for servers that run for hundreds of hours with many players. That is the better answer, because the memory no
longer grows either. Three were tried, each by killing the process in the middle of saving:

| | What was saved is still there after a kill | Opens after a kill | 100,000 players on disk |
|---|---|---|---|
| **SQLite 3.55** | **always (7 of 7 on Java 17, 21 and 25)** | **at once** | **22 MB** |
| HSQLDB | the last save was lost each time | after about 10 s | not measured further |
| H2 MVStore | not tried further | | 311 MB |

Measured again with the finished code and only 64 MB of memory (Windows 11, Java 25):

| Known players | 100,000 | 500,000 |
|---|---|---|
| The first start, which moves them out of `state.json` | 1.8 s | 6 s |
| Every later start | 0.05 s | 0.2 s |
| Memory for them | 5 to 7 MB | 5 to 8 MB |
| What a join asks and changes | under 0.1 ms; 99 % under 0.3 ms | the same |
| Saving 100 changed players | 3 to 4 ms; 99 % under 60 ms | the same |
| Writing the copy, once a day and at the stop | 0.6 s | 2 s |

- **What it costs:** the jar grows from 2.7 to 7.4 MB, because SQLite is native code: one library each for Linux on
  x86-64 and ARM64 (Alpine included), Windows on x86-64, and macOS. Other systems keep `state.json`.
- **Nobody becomes new by accident.** A file that is locked, or too large for the memory, is no longer taken for a damaged
  one. While the players cannot be read, nobody counts as new and nothing with a limit runs.
- **Going back works both ways.** On real proxies (Velocity 3.5.1 and 4.3.1), three players went from 1.10.1 to this
  build, through a kill, back to 1.10.1 and here again. Each got the once-only message once.
- **Found on the way, in 1.10.1:** a player with more than 32 variables, which plugins using the API can bring about, kept
  only 32 of them after a restart. Fixed.
- **Proof:** `M40StateCheck`, part of the suite, and `real-proxy-acceptance.cjs state`. Not tried on a computer here: the
  Linux and macOS libraries. CI runs the check on Linux.

### What VelocityConduit notes for itself

The owner's next step on the same day: what the plugin keeps for itself in hidden files goes into the database too.

| Up to 1.10 | Now |
|---|---|
| `.internal/.editor-owned-sources`: which files Weditor made | in `state.db` |
| `.editor-no-default-seed` in `commands/` and `triggers/`: this folder was emptied on purpose | in `state.db` |
| `lang/.bundled-hashes`: which language files were installed, to tell an edited one | in `state.db` |
| `.editor-drafts/`: the open drafts, when the journal is on | in `state.db` |
| `.editor-backups/` beside each file | **stays files:** a backup has to open when VelocityConduit does not run |
| `.internal/native/`, new: the database's own library | **stays a file:** the system can only load it from one |

- The old files are taken over at the start and deleted, also after an older version has run in between.
- **Notes that cannot be read never cost anybody a file.** A file then counts as the operator's own, an empty folder stays
  empty, a language file counts as edited, and a draft goes on without the journal.
- Where the database cannot be used, the same notes are in `.internal/notes.json` until it can.
- **Proof:** `M40NotesCheck`, part of the suite. It fails for each of eight versions with one safeguard taken out.

### What Weditor shows

- **One control for every list that can be long**, players, servers, events and kinds of conditions alike. From 13 entries
  on, an open list has a field to type in; capitals and accents make no difference. It draws 50 rows whatever the number,
  and says how many more there are. The mockup drew eight: too few to look through 35 events or 40 servers.
- **Nothing moves by itself.** A list keeps its place and height while someone types, and never lies over its own button.
  A long name is cut with "…" and never pushes anything aside.
- **A page that is drawn again waits for the person using it.** Weditor saves each change to the draft at once and then
  draws the page again. It now waits while a list is open or a condition is being typed. Everywhere else the text, the
  caret and the focus stay as they are.

The third point was not so before M40. These faults of 1.10.1 were seen while the lists were built, and are gone:

| What someone did | What happened |
|---|---|
| changed a condition and went straight on to the text of an action | everything typed was lost |
| typed on in the value of the next condition | it was cut off after about half a second |
| opened a list straight from a changed text | what was chosen in it was lost |
| added a condition and changed another setting before filling it in | the new condition was gone |
| went on with **Tab**, or saved with **Ctrl+S** | the focus was back at the top of the page |
| typed something and went straight to another definition | the question "Discard unsaved input?", although it was being saved |
| left within half a second after a save | the saved text was offered again as unsaved |
| typed a setting of a trigger with a space at its end, as phone keyboards do | "Typed here, not in the draft yet" stayed on the field, although it was saved |
| cleared a field of a command on a slow connection and opened another command | the first command's form was drawn on the second one's page, and what was typed there went to the first |

**Proof:** `M40PlayersCheck` with 1,000 simulated players and `M20HistoryCheck`, part of the suite; `web-m40-acceptance.cjs`
with 1,240 players on 40 servers, at four sizes from a small phone to a laptop at 150 %; and a run with 300 real
connections, 100 triggers and 100,000 known players on a proxy with 512 MB, published in
[what VelocityConduit costs](M39_COST.md#300-players-at-once).

## 10. Decisions

All were taken by the owner on 2026-12-25, each as recommended.

1. **One page that unfolds, or a switch between a simple and a full view?** Recommended: one page that unfolds. With a
   switch, people on the simple side do not find what they need, and every guide has to say which side it means.
2. **The six jobs on the start page.** Recommended: those in section 5.
3. **Show me.** Recommended: only visible actions, only for the person who pressed it, and one chosen player from the
   console. The alternative is to leave it out and explain how to reset one's own state.
4. **M40e in this milestone?** Recommended: yes, last. If the first four take long, it can become M41.
5. **Mockup first?** Recommended: yes, one clickable mockup for the start page, the text bar and *More options*, on a
   laptop and a phone, approved before the code, as in M36 and M38.
6. **M40f first?** Recommended: yes. It does not wait for the mockup, the other stages are then measured against it, and
   the state file concerns servers that run 1.10.1 today. It went out early, as `1.10.2`.
7. **The switched-off examples of a new server.** They hold the names `/lobby`, `/discord` and `/rules`, so a preset has to
   offer others. Recommended: a new server starts with `/showcase` only, since the start page and the presets do what the
   other examples were for. Existing servers keep theirs.

**Order:** f, a, b, c, d, e. M40f has its own release; the others go out together at the end.

### What the mockup taught

It was the real page with a layer on top, in `tools/design/m40/`. A part that was built for real left the layer. With M40d
nothing was left in it, and it was removed.

- Opening a small panel takes the focus from the message field, so the page saves to the draft and draws the form again.
  A panel that still holds the old field then changes nothing. The real one has to look the field up again.
- *More options* uses the page's own names for its parts, so one thing keeps one name.
- On a phone, bold, italic, underline and strikethrough share one *Style* menu, so the text tools stay on one row, and the
  tab *Recent runs* has a short name in Vietnamese, so five tabs do.
- A message with `&` codes gets no buttons but a sentence that says why, and *Change to tags*.

## 11. Acceptance

- A script on a real proxy goes from a fresh jar to a welcome that a player has received, using only the start page, and
  records the clicks and the time. *Done: [section 5](#5-m40a--the-first-five-minutes).*
- One person who has never seen VelocityConduit does the same without help and without the Wiki, in five minutes. The
  owner finds this person; without one, this line stays open and the record says so.
- Every field that 1.10.1 offers can still be reached, and a definition opened and saved without a change leaves its
  file as it was. A check proves both.
- **Show me** cannot run a command, move a player or change a counter, whatever the definition holds.
- Everything holds in both languages and themes, by keyboard, at 150 % scaling and at a phone's width.
- Everything holds at the size named in section 9, and the check with 1,000 simulated players is part of the suite.

## 12. Risks

| Risk | Mitigation |
|---|---|
| Folding hides what an experienced person uses daily | what is in use is always shown, and the open state is remembered |
| *Show me* looks different from the real run | it uses the same code to send, and says what was left out |
| The text bar damages text written by hand | it only inserts and wraps; Legacy and Raw texts are left alone, and the bar says why |
| The database loses or doubles something | moving the players over is one step that happens completely or not at all; checks kill the process in the middle of saving, damage the file, fill the disk, and go back to 1.10 |
| The database cannot run on somebody's server | the players stay in `state.json`, as in 1.10, and the console says why |
| Players sent away from a stopped server arrive at a full one | the choice skips servers that do not answer, and a failure falls back to what Velocity does today |

## 13. Backlog (candidates, not commitments)

- VelocityConduit on a single Paper server, without a proxy: **postponed by the owner on 2026-12-25.**
- A demo of Weditor on the web that needs no proxy.
- A trigger and the ones it starts, drawn as connected boxes that can be edited.
