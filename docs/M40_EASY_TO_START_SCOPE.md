# M40 — Easy to start, deep to explore: Scope

**Status:** Drafted 2026-12-25. The direction is the owner's, who took decisions 1 to 5 of section 9 the same day, all as
recommended. The mockup comes first; nothing else is built.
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
- **The console** ends the first start with one sentence: run `/vc weditor`, open the link, choose what you want to do.
  Later starts keep the short form.
- **A preset never points at something missing.** *First-join welcome* no longer mentions `/rules` unless that command is
  on, and a check looks for the same mistake in the other presets.
- **After Save** the page says what happens next, for example "The next new player will see this", with **Show me**
  (M40b) and **Change more**.

## 6. M40b — See it at once

- **Show me** plays the visible part (chat message, title, action bar, boss bar, sound, waits) for the person who pressed
  it, in game, with their own name in the placeholders. It also works from an unsaved draft.
- **It never does anything else:** no commands, moves, kicks, counters or chains. Those are listed as "left out".
- It is sent only to the player who opened Weditor. From a console link the person picks one online player, because the
  console may do anything already.
- The edit permission is required, with a short wait between two uses. In chat: `editor show <command|trigger> <name>`.

## 7. M40c and M40d — The page itself

**M40c Text without codes**
- Every message field gets a small bar: colours, gradient, bold and the like, a link, hover text, and **Insert** for
  placeholders, listed by what they mean ("the player's name") with an example.
- It writes the same MiniMessage text as today. The text stays visible and editable, so people learn the codes by
  using it, and files stay as they are.
- The questions of a preset use the same field.

**M40d Simple first**
- A definition shows what it uses. *On failure*, *On error*, limits, conditions and following triggers that are empty move
  under one **More options**, each with a line that says when you would want it.
- A part that is in use is never hidden. Weditor remembers in the browser if someone keeps *More options* open.
- **Show as YAML** on each command and trigger, beside the form, for people who want to go from one to the other.

## 8. M40e — Everyday jobs

- **More than one lobby:** a list of servers where one name is allowed today, in `type: server` and in `connect`, with a
  way to choose: the first that answers, the fewest players, or at random.
- **When a server stops:** its players can be sent to one of those servers, with a message, instead of being disconnected.
- **A Wiki page "How do I…?"** in both languages: a question, the preset that does it, and one sentence on how to take it
  further. Weditor's search finds these too.

## 9. Decisions

Taken by the owner on 2026-12-25, each as recommended.

1. **One page that unfolds, or a switch between a simple and a full view?** Recommended: one page that unfolds. With a
   switch, people on the simple side do not find what they need, and every guide has to say which side it means.
2. **The six jobs on the start page.** Recommended: those in section 5.
3. **Show me.** Recommended: only visible actions, only for the person who pressed it, and one chosen player from the
   console. The alternative is to leave it out and explain how to reset one's own state.
4. **M40e in this milestone?** Recommended: yes, last. If the first four take long, it can become M41.
5. **Mockup first?** Recommended: yes, one clickable mockup for the start page, the text bar and *More options*, on a
   laptop and a phone, approved before the code, as in M36 and M38.

**Order:** a, b, c, d, e, and one release at the end.

## 10. Acceptance

- A script on a real proxy goes from a fresh jar to a welcome that a player has received, using only the start page, and
  records the clicks and the time.
- One person who has never seen VelocityConduit does the same without help and without the Wiki, in five minutes. The
  owner finds this person; without one, this line stays open and the record says so.
- Every field that 1.10.1 offers can still be reached, and a definition opened and saved without a change leaves its
  file as it was. A check proves both.
- **Show me** cannot run a command, move a player or change a counter, whatever the definition holds.
- Everything holds in both languages and themes, by keyboard, at 150 % scaling and at a phone's width.

## 11. Risks

| Risk | Mitigation |
|---|---|
| Folding hides what an experienced person uses daily | what is in use is always shown, and the open state is remembered |
| *Show me* looks different from the real run | it uses the same code to send, and says what was left out |
| The text bar damages text written by hand | it only inserts and wraps; Legacy and Raw texts are left alone, and the bar says why |
| Players sent away from a stopped server arrive at a full one | the choice skips servers that do not answer, and a failure falls back to what Velocity does today |

## 12. Backlog (candidates, not commitments)

- VelocityConduit on a single Paper server, without a proxy: **postponed by the owner on 2026-12-25.**
- A demo of Weditor on the web that needs no proxy.
- A trigger and the ones it starts, drawn as connected boxes that can be edited.
