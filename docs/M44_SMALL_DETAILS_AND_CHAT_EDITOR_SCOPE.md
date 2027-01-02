# M44 — Small details in Weditor, and the chat editor brought up to date: Scope

**Status:** Approved by the owner on 2027-01-02, with all recommendations of section 6 and the additions in section 2.3. M44a is
built (1.16.5), and so are M44b and M44c (1.17.0). M44d is
1.18.0, after the mockup approved on 2027-01-02 and with what section 4.1 adds; pictures for presets (W18) come later. Sections 1
and 2 were looked at or measured on 1.16.4.
**Milestone:** M44.
**Audience:** Project owner, contributors.
**Primary outcome:** What M43 added can be edited in the game without knowing a command by heart, and the small differences between
Weditor's pages are gone.

| Part | What it is |
|---|---|
| **M44a** | repairs: what is plainly wrong in the chat editor today |
| **M44b** | chat: shorter screens, and a way of editing that stays in its place |
| **M44c** | chat: windows of the game for long texts and choices, with the chat box where a game has none |
| **M44d** | Weditor: one look for the same thing everywhere, and fewer steps |
| **M44e** | Wiki, pictures and the full run of checks |

Three rules hold for all of it:

- **No file changes its meaning.** Only what is seen and how it is edited changes.
- **Nothing in chat is lost.** Every command typed today goes on working, also in the console, which has no buttons and no windows.
- **The same safety.** A change stays a draft until it is saved, the permissions are the same, and a console action still needs its code.

## 1. The chat editor today

Measured by running the real editor with the default files and wrapping its lines as the game does. An open chat shows 20 lines at
the usual settings, so a longer screen pushes its own heading out of sight.

| Screen | Lines | What fills them |
|---|---|---|
| `help` | 97 | every command, one after another |
| `presets` | 58 | all 47 presets |
| the form of `/menu` | 40 | 16 lines "(unset)", and 20 lines of raw data: `{type=menu, title=…, items=[{slot=5, …` |
| the form of `/network` | 30 | 12 lines "(unset)" |
| the actions of anything | 13 and more | 9 of them are the row of 43 types under **Add** |

### 1.1 What is wrong

| # | What happens | What should happen |
|---|---|---|
| C1 | `new trigger night`, then **[Keep editing]**: "no trigger named 'night'". A new trigger cannot be built before it is saved; a new command can | its page opens |
| C2 | The items of a `menu` and the parts of a `dialog` are listed as "Branch 2: weight", and the ones without actions are left out. **[weight]** and **[+ branch]** there are refused with "This list of actions is no longer there; the page shows what is there now" | "5 Player head", "11 The show", each with what can be done with it |
| C3 | A click on a value puts an empty command in the chat box. To correct one letter, the whole text has to be typed again | the text that is there now comes with it |
| C4 | The chat box takes 256 characters and one line, and the command itself needs 40 to 60 of them. Books, menus in chat and rules have several lines, so they cannot be written there | section 3.2 |
| C5 | `type *: (unset)` for a command that has its type from its actions | `sequence (from its actions)` |
| C6 | The conditions of a command, its ways to type it and its subcommands: "use its dedicated editor", which chat does not have, or "Weditor edits them". A page for subcommands exists, and the form does not lead to it | an editor for the first two, a button to the third |
| C7 | A command without a type takes `cooldown abc` and says "No problems found" | it says that nothing is checked until the command does something |
| C8 | `cancel` without its code, in a player's chat, explains tokens | it asks which draft, with buttons |
| C9 | `1 entries`, `1 item` beside `1 YAML files`; `+ hello: {1 field}`, `on: join -> …` in a list of changes | counted properly, and the change itself in words |
| C10 | **[the action around it]**, in a list inside an action, leads to an error; an action has one number on its screen and another in the heading of its change | the same place and the same number |

### 1.2 What is tiring

- **Every change leads away.** After each field comes the list of changes with **[Apply]** and **[Discard]**, and **[Keep editing]** to
  get back. Five changes are five times out and in.
- **Nothing stands out.** What is set looks almost like what is not, and the three things people change most (the text, who may use
  it, the cooldown) are among fifteen.
- **Names of fields instead of words.** `if-busy`, `while-running`, `view_permission` are explained only when the mouse is on them.
- **No way on to Weditor.** What is easier in the browser has to be looked for there again.

## 2. Weditor today

Looked at on a laptop at 150 % and on a phone, in Vietnamese, dark and light; the sizes were read from the page.

### 2.1 The same thing in different looks

| # | Where | What |
|---|---|---|
| W1 | everywhere | 14 sizes of letters between 11 and 28 px, among them 11, 11.5, 12, 12.5, 13 and 13.5; buttons of nine different heights between 24 and 36 px alone |
| W2 | adding something | four looks: a grey `+` with a word (**Argument**), a blue word with a typed `+` (**Add event**), a ring on the line (**Add action**), and a `+` with no word at all below a way to type a command |
| W3 | a phone | three dots lie beside an action and stand beside a definition |
| W4 | the switch of a definition | it says **On** also while it is off |
| W5 | *Starts when* | its label sinks to the middle of two rows as soon as **Add event** moves below; all other labels stay at the top |
| W6 | Overview and Configs | framed buttons (**Open**, **Check again**, **Refresh**), where the rest of the page has flat ones |
| W7 | Configs | on or off is a list to choose from, everywhere else a switch; **Review & apply**, everywhere else **Review changes** and **Save** |
| W8 | adding from a preset | boxes inside a box, the only ones left since M42 |
| W9 | the tabs | Configs is second on a phone and fourth on a laptop |

### 2.2 Steps and questions that could go

| # | Where | What |
|---|---|---|
| W10 | an open action | **Save action 1** only puts it in the draft; **Save** at the bottom writes the file. Two buttons with the same word; until the first is pressed nothing says that there is a change, and leaving asks whether to throw it away |
| W11 | the whole page | no undo. Only the creators of animations and menus have one |
| W12 | the list | the definition with unsaved changes has no mark |
| W13 | finding something | `/` searches the list that is open. A setting, an article or a trigger from the page of a command needs the right tab first |
| W14 | Configs | 15 settings below each other, a gap of some 350 px between each text and its value on a laptop, no search and no outline |
| W15 | a phone | the first part of a definition begins more than a third of the way down; many buttons are 28 to 34 px high, where a finger wants 44 |
| W16 | a title | its times are asked for in ticks; everything else is in seconds |
| W17 | a clash of two editors | "you saw revision 0, it is now revision 1" says nothing to a reader |
| W18 | presets | 47 of them in words only. What a player will see is shown after choosing one |
| W19 | the search for an item | nothing says there that the game's own pictures can be switched on (since 1.18.0 they are on at first and fetched when somebody first signs in to Weditor, by the owner's choice) |
| W20 | a condition | one cannot say "suppose this is true" to see where the line goes |

### 2.3 What the owner added

Weditor as a whole is good; five places are not there yet.

| # | Where | What |
|---|---|---|
| W21 | Overview | no line at all, and blocks that have nothing to do with each other: numbers, bars, two tables and a list, in columns of uneven width, with framed buttons |
| W22 | **Try it**, **Recent runs**, **Links** | the line runs along the tabs and ends there. Below it stand plain texts and fields, while on **What it does** it goes on through every part |
| W23 | Backups | a second, grey time line with rings of its own beside the line of the page; the list of files has no tree; the right side is empty until a version is chosen |
| W24 | Configs | fifteen settings in five groups below each other, without an outline, and the looks of W7 and W14 |
| W25 | About | stops at two thirds of the width; two buttons copy the same report |

One idea answers all five: **the line goes on.** A page is what the line passes: a ring where something stands or happens, a
branch where a thing has parts, and no second kind of line or frame beside it.

## 3. The chat editor: the plan

### 3.1 Shorter screens that stay (M44b)

- **At most 20 lines** for every screen, with the default files as the measure. A check holds it.
- **What is set comes first, in words.** What is not set is one row of names, as actions have it already:

  ```
  ── menu ── /menu ── on ─────────── 1 unsaved change
   Who        everyone                          [Change]
   Does     1 opens a menu "Our network", 7 items [Open]
   [+ Action]  [+ Way to type it]  [+ Limit]  [More…]
  ────────────────────────────────────────────────────
   [Show me] [Undo]            [Save] [Discard]
  ```

- **A change comes back to the same screen**, with the changed line marked. The list of changes is one click away, and is shown
  before saving when a console action is in it.
- **Add** offers the six types used most and the groups of Weditor behind them, one row for each.
- **Presets and help by topic**, a few lines each.
- **[Weditor]** on each screen opens the same definition in the browser.

### 3.2 Windows of the game (M44c)

M43 taught the plugin to open dialogs and menus on a player's screen. The editor can use both itself. What has already been proven
there: fields of several lines, up to 10,000 characters, with the text that stands there now; choices, switches and sliders; the
answer comes to the proxy and no server behind sees it.

| To do | Game 1.21.6 and newer | Older games |
|---|---|---|
| write a text | a window with the whole text, several lines, and **Preview** | the chat box with the text that is there, when it fits; otherwise **[Weditor]** at that field |
| choose one of many (a type, an event, a server) | a window with buttons | the row of buttons in chat |
| a small form (a cooldown, a limit, a condition) | one window for all of it | one value after another, as today |
| edit a `menu` | the chest itself: a click on a slot changes its item | the same, from 1.8 on |

- The window belongs to the draft it was opened from. When the draft has changed since, the answer is refused and the window comes
  back with what was typed.
- The permission is asked for again with each answer.
- A player can switch windows off for themselves, and a version of Velocity where they do not work falls back to chat on its own.

**As built (1.17.0), after the approved mockup:** choosing one of many stays a page in the chat, where groups, search and a word about
each fit better than a window of buttons; a few short choices are buttons inside the window they belong to. On the chest one picks up
and puts down as in the game, and a click on an item opens one window for all of it. **[Weditor]** opens the browser at the same
definition.

### 3.3 What is missing (M44b)

Conditions of a command, its ways to type it with their arguments, the items of a menu, the parts of a dialog, and the branches of
`choose` in words. The engine has all of it since M43; only the screens are missing.

## 4. Weditor: the plan (M44d)

- **One scale:** six sizes of letters, three heights of controls, 44 px to touch on a phone. Written down as variables, and a check
  reads them from the page (W1, W15).
- **One look for adding,** one for a menu of more, one for a button (W2, W3, W6, W8).
- **An action keeps what is typed,** as the fields of a definition do; **Save action** goes (W10). **Undo** and **Redo** for the whole
  draft, with Ctrl+Z and Ctrl+Y (W11).
- **Search everything** with Ctrl+K: definitions, settings, articles, and things to do (W13).
- **Configs** with an outline like the Wiki's, switches, and a value near its name (W7, W14).
- The smaller ones: W4, W5, W9, W12, W16 (seconds beside the ticks; the file stays as it is), W17, W19.
- **The line goes on** through Overview, Try it, Recent runs, Links, Backups and Configs; About takes the whole width (W21 to W25).
- **Look first:** a mockup for W1, W2, W10 and the five places of section 2.3 before anything is built, as with M42.

### 4.1 A large network

The owner asked for it while looking at the mockup: it has to work with hundreds, even thousands of commands and triggers. It was
tried with 1,000 commands, 1,016 triggers, 40 servers and 1,240 players.

| What | How |
|---|---|
| **Go straight there** | Ctrl+K, or the magnifier in the top bar: any command, trigger or page; the last ones opened when nothing is typed; `/` for commands only |
| **The list in groups** | by file, by event (commands: by type), or by the first word of the name. Above 200 entries one group is open at a time |
| **The list filtered** | only what needs a look, what is off, or what is on and never ran, each with its number |
| **Long lists elsewhere** | a few, then all of them in place, with search, order and 60 at a time; the same finding is said once with a count |
| **A period** | 24 hours, 7 days or 30 days for the numbers of Overview and Recent runs |
| **Data that does not swell** | runs are counted by hour and by day in the state store and removed after 30 days, a setting. Until now they are only in memory and gone with the proxy |
| **All links in one request** | today there is one request for each trigger, and only 30 triggers are shown, without a word about the others |
| **Smooth** | no measuring of every action on every frame while scrolling; a check opens and scrolls the pages with such a network |

## 5. Not part of it

- Animations drawn by hand, the Wiki and Configs in chat: they stay in Weditor.
- YAML typed in chat.
- New actions, events or conditions; `webhook`; a version for a Paper server alone.

## 6. Decided on 2027-01-02

The owner agreed to every recommendation.

| # | Question | Recommendation |
|---|---|---|
| 1 | The repairs (M44a) at once as 1.16.5, or with the rest? | **At once.** C1 and C2 stop people today, and they are small |
| 2 | Windows of the game in the chat editor? | **Yes.** They are the only way to write a long text in the game. Chat remains complete without them, except for texts that do not fit |
| 3 | Edit a `menu` on the chest itself, in the game? | **Yes, as the last step of M44c.** It is what people will expect, and the part with the most work |
| 4 | An action that keeps what is typed, without **Save action**? | **Yes, together with undo.** One without the other would make mistakes harder to take back |
| 5 | Order of the tabs: phone as laptop? | **Yes:** Overview, Commands, Triggers, Configs, Backups, Wiki |
| 6 | W18 (a picture for each preset) and W20 ("suppose this is true") | **W20 now, W18 later.** 47 pictures are a job of their own |
| 7 | One release or two? | **Two:** 1.17.0 with chat (M44b, M44c), 1.18.0 with Weditor (M44d) |

## 7. How it is checked

| Check | What it proves |
|---|---|
| Every chat screen for every default definition and preset | at most 20 lines at the width of the game's chat, no raw data, no button that leads to an error, in both languages |
| Each button of each screen is pressed once | it does what it says; a new command and a new trigger can be built from nothing to saved by clicking |
| The same change in chat and in Weditor | the same file, byte for byte |
| Windows on a real Velocity 3.4, 3.5.1 and 4.4.1, games 1.8 to the newest | what was typed arrives whole; the older ones get the way around it |
| Two people, one definition | nobody's text is lost without a word |
| The sizes read from every page, laptop and phone | six sizes of letters, three heights, 44 px to touch |
| Every page with the large network of section 4.1 | nothing is left out without a word, and opening and scrolling stay smooth |
| All suites of today | nothing else has changed |
| Looked at by hand in the real game | that it reads well, before the release |

## 8. Risks

| Risk | What is done |
|---|---|
| A window depends on the inside of Velocity and on the version of the game | it is never the only way; the editor notices and uses chat |
| People know the screens of today | the typed commands stay; the Wiki shows the new screens |
| Typing straight into the draft saves half a thought | only the draft; the file changes with **Save** alone, and **Undo** takes it back |
| One scale for all sizes moves things by a pixel everywhere | pictures of every page before and after, and the line is measured again |
