# M34 — Polish, Polishing, Polished: Scope

**Status:** Drafted 2026-12-19. Every decision in section 10 was taken the same day: the owner agreed to each
recommendation. Not started.
**Milestone:** M34, following M33 (`1.8.0`). It polishes **VelocityConduit itself**: what a server owner reads, types
and sees. The repository's own upkeep (documents, checks, Dependabot) was drafted first and is set aside as
[M35](M35_REPO_POLISH_SCOPE.md).
Like [M17](M17_POLISHING_WIKI_UPDATE_SCOPE.md), it adds **no vocabulary**: no new action, event, condition,
placeholder or integration, and no change to the YAML format.
**Audience:** Project owner, contributors, QA, documentation writer.
**Primary outcome:** The plugin behaves the same on the hundredth minute as it promises on the first: nothing it
prints is noisy, garbled or misleading, a mistake is answered with the fix, and the same thing is called the same
thing everywhere.

The three words are three stages, each a sub-milestone, each shippable alone:

| Stage | The time it covers | Question |
|---|---|---|
| **M34a Polish** | the first minutes: install, first start, first command, first mistake | Does it make a good first impression? |
| **M34b Polishing** | every day: Weditor, chat, what players see, reloads, upgrades | Is it smooth and consistent where it is used most? |
| **M34c Polished** | the bad day: a broken file, a closed port, an unreachable relay, a rollback | Is it calm when something is wrong? |

## 1. Why — what a fresh proxy shows

Method (2026-12-19): the released `1.8.0` jar on a clean Velocity 3.5.1 (Java 25, a Windows console), nothing else
installed, then the same proxy with a deliberately mistyped command file and trigger file, then `reload`, `commands`
and `triggers` from the console. Every line below was printed by the plugin. Stage a is built on this run; stages b and
c have their own sweeps (sections 5 and 6), because nothing of their kind has been looked at since M17.

### 1.1 The start-up log

- **Eight lines of nothing.** Since M33 each plugin that is not installed prints a line:
  `LuckPerms: Not installed; what it adds stays valid but has no data`, the same text for LuckPerms, Bedrock,
  MiniPlaceholders, Maintenance, LimboAuth, AuthMeVelocity and LibertyBans, and a seventh, different one for VeloAuth.
  On a proxy with none of them, eight of the nine integration lines say the same thing and none needs action. The one
  line that matters (a plugin *is* there but incompatible) would be lost among them.
- **Characters that did not survive.** On a Windows console the banner prints as `???   ???  ???????` and the separator
  in `Loaded 1 commands  ·  0 triggers` as `�`. The plugin writes Unicode (block characters, the middle dot) to a
  console that may not read it. A server owner on Windows sees a broken banner and a broken status line on every start.
- **"1 commands".** `Loaded {loaded} commands` is always plural: `Loaded 1 commands`. The same in
  `Kept the 1 command(s) and 0 trigger(s)`, `9 error(s)`.
- **"Skipped: 22 disabled".** These are the shipped examples, switched off on purpose. The word "Skipped" next to
  "N skipped due to errors" reads like a problem. Nothing says they are examples.
- **Two stacked headings with nothing under them.** `Definition loading:` and `Command registration:` each hold one
  `->` line; the sections add height, not information.

### 1.2 Asking for help

- `vc` prints `Available commands: <info | commands | triggers | …>`: good.
- `vc help`, `vc list`, `vc nonsense` all print `Incorrect argument for command at position 3: vc <--[HERE]`, Brigadier's
  raw sentence, without the word that was wrong and without what would have worked. `help` and `list` are the two
  words a newcomer types first.
- `vc info` prints `[VelocityConduit] VelocityConduit` on its first line (the name twice).
- `vc triggers` with none prints `Loaded Triggers (0): ` and a trailing space; there is no hint that triggers live in
  `triggers/` and that the examples are switched off.

### 1.3 A mistake in a YAML file

The most common support moment. The same run, errors only:

- `invalid trigger 'joinn' in 'on' (valid triggers: join, first_join, … libertybans_pardoned)`: **29 names on one line,
  about 600 characters**, and no suggestion. The right answer is one edit away from what was typed.
- `invalid type 'sequnce' (valid types: …)`: the same, and the next line is a second error for the same definition
  (`missing required field 'command'`) caused by the first.
- `a condition has exactly one key but this one has 2; put each condition on its own list line`: the author wrote
  `type: permission` and `value: vip`, the form most other plugins use. The message says what is wrong, not what a
  condition looks like here.
- `unknown field 'text' ignored`, followed by `missing required field 'message'`, for the same action: they are one
  mistake (`text` was meant as `message`), reported as a warning and an error three lines apart.
- **Everything twice.** On `reload` each error is printed in the log (`--> ERROR …`), and again in the summary
  (` - commands/mine.yml > …`), and in game the summary stops at five (`... and 4 more (see console)`).
- Nine errors for what is, in this file, four mistakes.

What is already good, and stays: the file and the definition are named in every line; a broken reload keeps what was
loaded (`Configuration was not applied; keeping 1 previously loaded command(s)`); the whole thing never crashed.

## 2. Goals

1. **A quiet first start.** The log of a fresh proxy fits on one screen, says only what an owner can act on, and is
   readable on a Windows console.
2. **Every mistake gets its answer.** A misspelt name offers the near match; a known pitfall shows the right form; one
   mistake is one message.
3. **Help is never a dead end.** A wrong or missing subcommand says which word was wrong and lists what works.
4. **One name for one thing.** The same words in the log, in chat, in Weditor, in the Wiki, in English and in
   Vietnamese; singular and plural right in both.
5. **Calm on a bad day.** Every failure the plugin can meet says what happened, what it did about it, and what to do.
6. **Nothing regresses.** The sweeps leave a written list and a check for each class of problem, so the next release
   cannot bring them back.

## 3. Non-goals

- No new vocabulary, and no change to the YAML format. Messages change; what is valid does not.
- No change to the public API (`ApiBoundaryCheck` passes unchanged). Error texts are not part of it; a plugin that
  parses them was never promised anything.
- No redesign of Weditor or of the chat editor. A finding that needs one goes to the backlog (section 11).
- No new language. Vietnamese and English are polished together; a third would be a separate milestone.
- No repository upkeep: that is [M35](M35_REPO_POLISH_SCOPE.md).

## 4. M34a — Polish (the first minutes)

### 4.1 The start-up log

- **Two lines for the plugins, not nine.** The integration lines collapse into the owner's two:
  `Installed: LuckPerms 5.5.71, VeloAuth 1.6.3, …` and `Not installed: Bedrock, MiniPlaceholders, Maintenance, …`
  (a name with the version where it is known, and a state in brackets only when it is not `active`: `Maintenance 5.1.1
  (incompatible)`). An integration that is incompatible, switched off, or switched off after errors **also** keeps
  its own warning line with the reason, because those need a look. The proxy's own `[OK] Velocity …: active` line stays.
  `/vc integrations` still lists all nine, with their states and reasons.
- **Plain characters in the console.** Banner and separators use ASCII when the console cannot show the rest. How to
  decide is part of the work: the output charset of the console is not always known from inside a plugin, so the
  recommendation (decision 3) is ASCII for the console always, and the richer characters only in chat and Weditor,
  where the client reads UTF-8 for certain.
- **Plural by language.** One helper in `Messages` that picks the form for a count (`1 command`, `2 commands`); Vietnamese
  has one form. The messages that carry a count move to it (`loaded`, `kept … previously loaded`, `error(s)`, the
  history and state lines), found by a search for a count next to a plural noun, with the result written down.
- **Switched-off definitions named plainly:** `Switched off: 22 (enabled: false)`. Telling the shipped examples from the
  owner's own disabled ones would need a record of what was shipped, so the line says what is true of both.
- **Fewer headings.** Sections that hold one line become one line each. The result is measured: the target is a log
  of about 25 lines for a fresh proxy (today about 40; 15 was the first guess, the banner and the three sections that
  stay take 25), and the same facts.

### 4.2 Help that helps

- A wrong or missing subcommand under `/vc`: `Unknown subcommand 'help'. Try: info, commands, triggers, history,
  reload, state, auth, editor, weditor, debug`, with the nearest match first when there is one. The permission check
  stays as it is: a player without the permission sees nothing new.
- `/vc help` exists and prints that list with one line on what each does. The Wiki already has the text.
- `/vc info` loses the doubled name, and says where the configuration, the Wiki and the editor are.
- `commands` and `triggers` with nothing loaded say where the files are and that the examples are off by default.

### 4.3 Errors that answer

- **Did you mean.** For every closed list the loader checks against (trigger events, command types, action types,
  condition names, placeholder names, sound and server names), a near match (edit distance up to 2, or a shared
  prefix) is offered: `invalid trigger 'joinn' in 'on'. Did you mean 'join'?`. With no near match, the full list is
  not printed on the line; the line points to the Wiki page for that list, and `/vc debug` can still print it.
- **One mistake, one message.** A definition whose type is invalid reports that, not also the fields its type would
  have needed. `unknown field 'text'` and `missing required field 'message'` on the same action become one message when
  the unknown field is a near match of the missing one: `'text' is not an option of 'message'; use 'message'`.
- **The shape, when the shape is the mistake.** A short table of pitfalls found in the wild (see 4.5): `type:` + `value:`
  in a condition shows `conditions: - permission: velocityconduit.vip`; a list where a map is expected shows the map.
  Each is a message with an example, written once, tested once.
- **Said once.** On `reload`, an error is printed once in the console, and the in-game summary says how many and shows
  the first few, with a way to read the rest (`/vc history` or the Weditor review) rather than "see console".

### 4.4 The first definition

A newcomer's first real edit is a command or a trigger. Walk it end to end on a fresh proxy with only the README open:
install, `/vc weditor`, switch on an example, save, use it; then again by YAML only. Every stumble is a finding. The
README's *Your first command and trigger* section is read as a tutorial and corrected where it does not match what the
plugin prints.

### 4.5 A list of real mistakes

Section 1.3 was written from mistakes one person made in ten minutes. Before building 4.3, collect more: the mistakes
that the Wiki's examples, the other command plugins' syntax (VelocityCommands and the like) and the owner's own
experience suggest. The list is a fixture the check reads: each entry is a bad file and the message it must produce.

## 5. M34b — Polishing (every day)

Nothing here is known to be broken; each item is a sweep whose result is a written list, in the way M17 did it, so
the size of the work is found by looking. Items are done in this order, each with its own list.

### 5.1 Weditor, screen by screen

M17 swept the screens that existed in November. Since then M29 (floating Wiki), M30 (chat parity), M31 (command dry run)
and M33 (integrations and their badges) added screens and states. The sweep:
- every screen on a phone, a laptop and a wide monitor, in both themes and both languages;
- every empty state, loading state, error state and the read-only (viewer) role;
- axe-core clean, keyboard-only (every action reachable, focus visible, focus returns after a dialog), reduced motion;
- the wording of every button and message against the glossary of 5.4.

### 5.2 The chat editor and what players see

- The in-game editor (M14) read as a player with the lowest permission that can open it: what is shown, what is
  refused, and how the refusal reads.
- What a **player** sees from the plugin's own commands (`/showcase`, the dry run, a refused command, a cooldown): the
  words, the colours, the click targets. A cooldown message that says nothing about how long is a finding.
- Tab completion: every `/vc` branch completes what it accepts, and only what the sender may use.

### 5.3 Reloads, history and counts

- A reload with nothing changed says so (`Nothing changed`), and one that did says what (`+1 command, 2 triggers
  changed`). Today it lists totals.
- `/vc history` and Weditor's *Recent runs* use the same words for the same outcomes (ran, skipped and why, failed).
- Reload time and memory with a large configuration (a thousand definitions) are measured once and written down, so a
  later change that doubles them is noticed. This is a measurement, not an optimisation target.

### 5.4 One glossary

A short list of the terms the product uses: *command*, *trigger*, *action*, *condition*, *step*, *definition*,
*draft*, *apply*, *integration*, *placeholder*, *player variable*, *dry run*, *recent runs*. For each: the English word,
the Vietnamese word, where it appears. A check scans `lang/*.yml` and the Wiki for a second word for the same thing
(`apply`, `save`, `commit` for the same button, say), and for the Vietnamese terms that differ between files. The
glossary lives in the Wiki's contributor material, and in `docs/` for developers.
The Vietnamese column is not written from my own guess: see 5.6.

### 5.5 Upgrades

An upgrade from the previous three releases, on a configuration that was edited by hand, with comments: the file is
kept, new settings are added with their comments (M27 promised this), and what the plugin says about it is read once
as a person would read it.

### 5.6 Vietnamese, read closely

The Vietnamese texts are about 4,100 lines in `lang/vi.yml`, 1,060 lines in the Vietnamese Wiki (12 pages) and
everything Weditor shows in Vietnamese. They grew with every milestone, written next to the English, and a first
improvement of the Wiki's wording was merged on 2026-11-30. Nobody has read the whole of it since. The owner's request:
review it closely for spelling (chính tả) and for localisation that reads as Vietnamese, not as translated English.

- **A full read, text by text, against the English.** Every string of `lang/vi.yml` and every Vietnamese Wiki page, in
  the order a server owner meets them: the log lines, the errors, the chat editor, Weditor's main screens, then the
  Wiki's overview, editor, examples and integrations pages, then the rest. The result is a list of corrections with
  the reason for each, applied in small commits so a wrong one is easy to undo.
- **What the read looks for.** Spelling and missing or wrong diacritics; wording that is a word-for-word copy of the
  English (*thực hiện* for every verb, an English word order); a mixed register (formal and casual in one screen) and a
  mixed way of addressing the reader; terms left in English that Vietnamese server owners would not leave, and terms
  translated that they would not translate; sentences that only fit in English's plural (see 4.1); lengths that no
  longer fit a button or a phone screen.
- **Taste goes to the owner.** Where two forms are both correct (the position of the tone mark in *hòa* / *hoà*, whether
  to say *trigger* or a Vietnamese word, *lệnh* for *command*), I propose one with an example and the owner decides; the
  decision is written in the glossary of 5.4 and kept.
- **What can be checked by a program.** There is no Vietnamese spell-checker bundled, and one will not be added to
  the build. A check can still catch the mechanical part: every string is NFC-normalised, no double spaces or trailing
  spaces, one convention for the tone mark, the same `{placeholders}` as the English, no English sentence left
  untranslated (a list of allowed English terms and command names), and the second-word scan of 5.4. What a program
  cannot judge (is it natural?) is the read above.
- **Where it starts.** In M34a every message that changes is written in Vietnamese with the same care, in the same
  commit as the English (and read once more before release). The full read of this section is M34b's.

## 6. M34c — Polished (the bad day)

A table of failures. For each: provoke it on a real proxy (or with the same local harness as the integration
scenarios), read the log and the in-game message, and fix what is unclear. The table below is the starting list; more
are added as the sweep finds them.

| Failure | What to check |
|---|---|
| `config.yaml` unreadable, or a value of the wrong type | the plugin still starts with defaults, says which key, and does not overwrite the file |
| The editor's port is busy | the message names the port and the setting; the plugin keeps running |
| The relay is unreachable or answers an error | `/vc weditor` says so within a few seconds, offers `mode local`, and does not retry in a loop |
| `commands/` holds a file that is not YAML, or is empty, or has a byte-order mark | skipped with the file name; the rest load |
| Two files define the same command | which one won, and a message naming both |
| A command name clashes with another plugin's | which one is registered, and a message |
| A definition refers to an integration that is not installed | one warning at load (M16), a "Needs X" badge in Weditor; nothing in the log per run |
| A reload while players are using a command | no command fails halfway; the old set runs until the new one is ready |
| The jar is replaced while the proxy runs, or a second copy is in `plugins/` | what Velocity prints, and whether the plugin helps |
| A disk that is full or read-only at save or backup time | the draft is kept, the file is not truncated, the message names the folder |
| An integration throws repeatedly | switched off after errors (M16), said once, and `integrations check` turns it on |
| Downgrading to an older version | what happens to `state.json` and the configuration, and what the Wiki says |
| Uninstalling | which folders remain, and a sentence in the Wiki on removing them |

Every row ends as a line in `docs/M34_ACCEPTANCE.md` (provoked, what was printed, fixed or accepted), and every fix gets
a check.

## 7. Order and release

1. **M34a first.** It is the part with evidence, and the part every owner meets. Its changes are messages and one
   helper; no behaviour moves.
2. **M34c next,** before M34b: the failure table is shorter than the screen sweep and finds bugs, not wording.
3. **M34b last,** because its glossary (5.4) is easiest to apply after the messages of a and c have settled.

Releases follow the project's rule (a patch for fixes and small changes, a minor only for a large update):
- Each stage is mostly wording and small fixes, so a patch each (`1.8.1`, `1.8.2`, `1.8.3`), the first carrying the
  licence change already on `master`.
- If the sweeps find that something of M34c needs a change in what is stored or configured, that part is held for a
  minor, and the owner is asked first.

## 8. Checks

Most existing checks assert exact message text, so changed messages mean updated expectations. The rule: a check that
asserts a sentence is rewritten to assert the **fact** (the key, the near match, the count) where it can, and the
sentence only where the sentence is the point.

New checks:
- **`M34aMistakesCheck`**: reads the fixture of 4.5 (a bad file and the message it must produce) and runs each through
  the real loader.
- **`M34aLogCheck`**: the words of the log and of every counted message: the plural forms for 0, 1 and 2 in both
  languages, no `(s)` left, the English log text in ASCII. The line count of a fresh proxy's log (about 25, plugins on
  two lines) is read on a real proxy, not asserted by a pure check.
- **`M34aHelpCheck`**: every wrong subcommand under `/vc` gives the message with the list, and a sender without
  permission gets nothing more than before.
- **`M34bGlossaryCheck`**: the second-word scan of 5.4.
- **`M34cFailureCheck`**: the rows of section 6 that can run without a proxy.
- The browser suites gain the sweeps' assertions of 5.1 as they find problems.

## 9. Acceptance and risks

**Acceptance:**
- A fresh proxy's log is about 25 lines, readable on a Windows console, with the plugins on two lines (installed, not installed).
- Every wrong `/vc` word gets a message that names it and lists what works; `/vc help` exists.
- The mistakes of the 4.5 fixture each produce the near-match or the example, once.
- On `reload` an error is printed once.
- Singular and plural are right in English; Vietnamese has no leftover `(s)`.
- The failure table of section 6 is recorded, each row provoked, and each fix has a check.
- The glossary exists and the scan finds no second word for a term.
- The full regression suite passes on the release commit; `ApiBoundaryCheck` is unchanged.

**Risks:**
- *Messages are checked by text, in many places.* Mitigation: section 8's rule, and one stage at a time so a failing
  suite points at a small change.
- *A near match can be wrong, or embarrassing.* Mitigation: only for closed lists, only within a small distance, shown
  as a question ("Did you mean"), never applied.
- *ASCII-only console text loses character.* Mitigation: it is the console only; chat and Weditor keep their look.
  If the charset can be read reliably, decision 3 can be revisited.
- *Polish never ends.* Mitigation: each sweep has a written list first, and the stage ends when the list is done; new
  findings go to the backlog unless they make a message false.
- *Collapsing the plugin lines hides a problem.* Mitigation: a state other than `active` is shown in brackets on the
  *Installed* line and also keeps its own warning line with the reason; `/vc integrations` shows all.
- *Vietnamese gets less care than English.* Mitigation: every message change lands in both files in the same commit,
  and the key check of M13 already fails otherwise; 5.6 adds a full read and the mechanical checks.
- *A wrong "correction" of Vietnamese.* Mitigation: small commits, a reason beside each change, and the owner decides
  every matter of taste; nothing is changed only because it looks unusual to me.

## 10. Decisions (taken 2026-12-19)

The owner agreed to every recommendation below.

1. **Order and scope of the stages.** Decided: a, c, b as in section 7. The alternative is to stop after a, which
   already holds everything with evidence, and decide on the others later.
2. **Did-you-mean (4.3).** Decided: yes, for the closed lists listed there. It is the largest single improvement to
   the most common support moment.
3. **The console and Unicode (4.1).** Decided: ASCII in the console always. Alternative: detect the console's
   charset, which is unreliable from inside a plugin, and keep Unicode when it is UTF-8.
4. **The plugin lines (4.1).** Decided by the owner: two lines, `Installed: a, b, c` and `Not installed: a, b, c`.
   Added in the draft, for the owner to confirm: a plugin that is installed but not `active` is marked in brackets and
   also keeps its own warning line.
5. **Reload output (4.3).** Decided: print an error once in the console, and in game show the first five with a
   pointer (`/vc history`) instead of "see console".
6. **Releases.** Decided: a patch per stage. The alternative is one minor (`1.9.0`) at the end, which suits ending
   the open beta at the same time (see M35 section 7).
7. **The glossary (5.4) and Vietnamese (5.6).** Decided: write the glossary from the current texts first, then change
   the texts. The Vietnamese texts get a close read for spelling and for natural wording (5.6); a matter of taste is
   proposed to the owner, who decides.

## 11. Backlog (candidates, not commitments)

- A "fix it for me" button in Weditor for a near-match error (the editor already shows the same errors).
- Colour in the console messages (Velocity's console renders it, but not every host's does).
- Sound and server names offered as a list in the chat editor, from what the proxy has.
- A `/vc doctor` that runs the checks of section 6 on the running proxy and prints one report.
- Findings from the sweeps of section 5 that need more than a fix.
