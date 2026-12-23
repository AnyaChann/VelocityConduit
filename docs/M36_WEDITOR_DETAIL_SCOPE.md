# M36 — Weditor, redesigned where people work: Scope

**Status:** Drafted 2026-12-22, after the owner said Weditor still feels off and chose, out of the findings of section 1,
all four groups and a redesign of the detail page. On 2026-12-22 the owner took decisions 1 to 4 of section 9 (all
four as recommended) and M36a began. The same day the owner approved the mockup's direction, with one condition: the
real page is held to a higher finish than the mockup ("as professional as possible"), section 5.
**Milestone:** M36. It follows M35 (`1.8.6`). Like M34 and M35 it adds **no vocabulary** and changes **no YAML, no API
and no chat command**: the same files are read and written the same way. Only Weditor's page changes.
**Audience:** Project owner, contributors, QA.
**Primary outcome:** someone who opens a command or a trigger in Weditor sees what it does at once, changes it without
wondering which button saves, and can do the same on a phone.

The stages, each shippable alone, in the order they are built:

| Stage | Question it answers | Looks at |
|---|---|---|
| **M36a Design** | What should it look like? | a clickable mockup of the new detail page, laptop and phone, approved before code |
| **M36b The detail page** | What does this definition do? | the header, the sections, the action list, the words |
| **M36c Saving** | How do I save, and what will happen? | the draft bar, Review, the console code |
| **M36d The phone** | Can I do it on a phone? | list and detail as two screens, the action rows |
| **M36e The rest** | What else reads wrong? | Configs, the list pane, the words across the other screens |

## 1. Why: what was found

On 2026-12-22 every screen was captured with `web-layout-snapshot.cjs` (390, 820, 1440 and 1920 px; editor and viewer;
English and Vietnamese) and read. What follows was seen on those screens. One thing that looked wrong is not on the list:
Review's "Exact diff" showed `+ 4 actions`, but that text comes from the dev mock server, not from the plugin.

**Noise and repetition (detail page).**
- A sequence command names its type four times: a badge by the name (`sequence`), the section heading (`type sequence`),
  the type picker (`Sequence of actions` with a `sequence` badge), and the heading `FIELDS FOR SEQUENCE`.
- `enabled` is a badge by the name and a switch just below it. `source: editor` is a third badge.
- `6 of 100 actions used` sits above every action list, though the limit matters only near 100.
- File names, action values, keys and event ids are all in a monospace font, so the page reads like a code listing.
- Action cards carry a coloured left edge (blue, green, brown) that nothing explains, and dashed connectors between them.
- A timeline rail with icons runs down the left of the sections and says nothing the headings do not.

**Saving is three buttons for one thing.** The draft bar has **Save** and **Review changes**; Review has **Confirm &
apply**. A draft with a console action says, in Review, that it cannot be applied from the browser, and that is the
first time the person learns it.

**Words that need the Wiki to read.** "missing on: chain · runtime chain stops here · descendants are configuration only";
"kept: legacy-id"; "Other fields (kept as-is)"; "6 of 100 actions used".

**Things that matter, hidden.** **Dry run** and **Recent runs** are small disclosure lines under everything else; Preview
is folded.

**The phone.** The list sits above the detail, so reaching the definition means scrolling past the whole list. Each
action card is three rows tall (number and type, value, then six buttons).

**The rest.** Configs opens with the sign-in session, which is not a setting. Section headings mix "Trigger Chains" and
"Language". The input column ends short of the dividing lines.

## 2. Goals

1. One place says each thing once: the type, the state, the source.
2. The action list reads like a list of steps, not like a form: one line each, details on demand.
3. One way to save, which says before you press it what it will do (including "this needs the console").
4. What it does, testing it (dry run) and what it did (recent runs) are equals, not footnotes.
5. On a phone: pick from the list, edit on its own screen, go back.
6. Every word on the detail page can be read without the Wiki; the Vietnamese follows [GLOSSARY.md](GLOSSARY.md).

## 3. Non-goals

- No change to YAML or to any command. (The HTTP API and the draft sessions change for one reason only: decision 5,
  a draft for Commands and one for Triggers.)
- No new feature: what can be done today can be done after, and nothing more.
- Out of scope: a blank event for triggers. The owner asked for it on 2026-12-23; it is new YAML vocabulary, so it waits
  in the backlog (section 11).
- No new framework or build step. The page stays plain scripts and one stylesheet (M22).
- Not the Wiki, the relay's own pages, or Backups' layout (only their words, in M36e).

## 4. M36a — Design first

A static, clickable mockup of the detail page for a command and for a trigger, at laptop and phone width, in both themes,
built from the real stylesheet's colours and type. It lives in `tools/design/m36/` and is served by the mock server, so
it is opened the same way as Weditor. The owner approves it, or changes it, before M36b starts. The screenshots of the
mockup and of today's page go in the acceptance record side by side.

The direction the mockup starts from (the owner can change any of it):
- **Header:** name; one line under it with the file path and the source in plain words; the switch on the right with
  the state as its label; Rename, Delete and Export in one menu.
- **The type** shown once, as the picker itself, at the top of the first section.
- **Tabs** under the header: *What it does* (the editor), *Try it* (dry run), *Recent runs* (triggers), *Links* (what it
  starts and what starts it). The map and the list of links move to *Links*.
- **Actions:** one line per action (icon, type in words, the value cut to one line); a click opens it in place;
  move, copy and delete appear on hover or focus, and in a menu on a phone. The limit shows only past 80.
- **Monospace** only for what a person types into YAML: values, ids, file names in the path line.

## 5. M36b — The detail page

**The finish.** The mockup fixed the layout and the behaviour, not the finish. The built page uses Weditor's own icon
set (no emoji), one type scale and one spacing scale, and each control has its hover, focus, pressed and disabled state.
Every state is captured at 390, 820, 1440 and 1920 px, in both themes and both languages, and read before it is shown;
nothing is clipped, nothing jumps when a row opens or a toolbar appears.

Build what M36a approved, for commands and triggers, in `detail.js`, `editors.js`, `flow.js`, `trigger-settings.js`,
`preview.js` and the stylesheet. Each word that changes changes in `lang/en.yml` and `lang/vi.yml` together. The
keyboard order follows the reading order; axe-core finds nothing.

**Added after testing on a real proxy (2026-12-22).**
- *When it runs.* The conditions read like the action list: one plain sentence says what must hold (muted while there
  are none), the conditions are rows that share their borders with the remove button on hover, the count shows only
  near the limit, and "Would it run for …?" appears only once there is a condition to test. The section head says
  "only if its 2 conditions are met", not "Player conditions: 2 rules".
- *Steps and subcommands* are rows like the actions, opened in place for editing, with labels in words.
- *The folded Actions section* names its handler lists in one quiet line (no tree lines, no warning sign for an empty list).
- *An empty Links tab* says that the command links to nothing, with a way back to What it does.
- *The folded Explorer* is a 14px strip with a grip (three dots) in its middle; the strip is the button that brings it back.

## 6. M36c — Saving

One flow:
- The draft bar says what is waiting ("2 changes in welcome.yml") and has **one** primary button.
- When nothing in the draft needs the console, the button is **Save**, and Review is a secondary link to read the diff
  first.
- When the draft needs the console, the bar says so before anything is pressed, and the button is **Get the console
  code**; Review shows the code and the command.
- When the draft has errors, the button is disabled with the reason beside it, and the first error is one click away.

The plugin's side does not change; only what the page shows and in what order.

## 7. M36d — The phone

Up to 820 px (where the bottom bar already replaces the side rail, so there is one breakpoint, not two) the list and the
detail are two screens: a definition opens over the list, and back (the bar at the top, "‹ Commands", or the browser's
back) returns to the list at the same scroll position. The top bar's own Back arrow is hidden on that screen, so there
is one way back. The bottom bar stays, and each tab keeps its open definition, as a phone's tab bar keeps each tab's
screen. An action row is the kind over its value (one line, cut short), with one menu for move, copy and remove.

## 8. M36e — The rest

- Configs: the sign-in session moves to the account menu (the name at the top right); headings in one case; the input
  column lines up with the dividers.
- The list pane: the type of each definition in words where it fits, the full name on hover when it is cut.
- A word sweep of the other screens with the same rule as M36b.

**As built (2026-12-23).** The three points above, and what reading every state of every screen brought up.

*The rest of the page.*
- Export, Import, Backups, Review and Try it follow the same rules as the detail page: names in words, ids only in
  tooltips or in small code, one way to say each thing. The import is a table of definitions, each with a status, what to
  do with it and its difference. The dry run answers in sentences with a mark, and shows a started trigger inside the
  action that starts it.
- All dialogs share one layer: the page behind rests (no focus, no keys), Tab stays inside, **Esc** and the browser's
  **Back** close the one on top, and the focus returns to where it was. When the session ends, an open dialog makes room
  for the sign-in form and comes back, with what was typed in it, after signing in again.
- On a phone a step and a subcommand have the action's **⋯** menu, and the tabs of the page and of the action lists keep
  one line down to 320 px.
- Nothing moves when a tab changes: the page keeps the scrollbar's lane, titles start at one height, icons come in fixed
  sizes on whole pixels at 100, 125, 150 and 175 % scaling, and texts beside each other share a baseline.
- A read-only session sees values, not disabled fields.
- The Wiki's step-by-step page (`help.api.*` in the language files) and the pages about the editor, connecting, Configs,
  backups and import describe this page.

*Faults of 1.8.6 found on the way, and fixed.* Each has a check.
- Emptying an optional field was never saved.
- In a sequence command the action form and the command's own form shared field ids, so adding a console action saved the
  command's own text, and a Sound action overwrote the command's sound.
- Saving a tab list, a resource pack's prompt or a subcommand's message joined its lines into one when another field of
  the same form changed.
- The form of a command that is not a sequence showed a second "enabled" field.
- Links and the chain map left out the targets of `run_random` and every link from the failure lists.
- An empty `commands/` or `triggers/` folder offered no way to make the first YAML file.
- A dry run could not read the conditions of a chained trigger in another file, and "No event, only the conditions" never
  checked the conditions.
- The dry run, the flow in chat and the log named some actions by their Java class.
- Opening another trigger while the first chain map was loading left "Mapping how triggers connect…" forever.
- With the Import dialog or a saved version open, the page's keys (`/`, Ctrl+S, F1) still acted on the page behind it.
- The chat editor's help for the fields of an action, and the import's statuses and warnings, were English in every language.
- The words in a Wiki table never wrapped, so 6 to 11 of the 37 tables hid a column on a desktop screen and 32 of them
  on a phone. Now all of them fit on a desktop screen, and on a phone all but five, which show that they scroll.
- A list item written over two lines in a Wiki page was cut in two, which broke the English page for plugin developers.
- After the session had ended, a dialog that was still open covered the sign-in form, the Import dialog closed and lost
  the pasted text, the top bar went on naming the person, and the page could clear a link that was being typed.

*Outside the page.* The non-goals of section 3 hold for YAML and commands. The HTTP API gained what the page needs: the
list takes `types` (type ids that match the search), the flow map carries the routes the page used to guess, the import
plan names each definition's type and problems in the reader's language, and the dry run says what each check found.

## 9. Decisions

1. **The stages and the order.** *Decided 2026-12-22: all five, in order, one release `1.9.0`.* Recommended was: all five, in the order a, b, c, d, e, released together as `1.9.0` (a
   large update by the project's rule). The alternative is a release after M36c, then M36d and M36e as a patch.
2. **The mockup (M36a).** *Decided 2026-12-22: a clickable HTML mockup.* Recommended was: a clickable HTML mockup in `tools/design/m36/`, approved before code. The
   alternative is screenshots only, which is quicker but cannot be clicked on a phone.
3. **Saving (M36c).** *Decided 2026-12-22: one primary button that says what it will do.* Recommended was: one primary button whose name says what it will do, as in section 6. The alternative
   is to always pass through Review before saving (one more click every time, but never a surprise).
4. **Tabs (section 4).** *Decided 2026-12-22: tabs.* Recommended was: tabs for *What it does*, *Try it*, *Recent runs*, *Links*. The alternative is one
   long page with the same order and a short table of contents at the top.
5. **Drafts (added 2026-12-22, after testing on a real proxy).** *Decided: in M36.* Each person may hold two drafts at
   once, one for Commands and one for Triggers, and neither blocks the other. The draft bar shows the draft of the kind
   on screen; the other kind's tab carries a dot while its draft has unsaved changes. This changes the plugin's draft
   sessions, the `/api/draft/*` routes (they name the kind) and the chat editor, with checks. The alternatives were a
   page-only change (one draft, the bar shown only on its kind) or a later milestone.
6. **Only when (added 2026-12-22).** *Decided: readable sentences.* One builder, no "advanced groups" mode: each
   condition is a sentence row, the word between rows ("and" / "or") is the group's own and changes with a click, and a
   group is an indented block titled in words ("one of these is true"). The YAML does not change. The alternatives were
   two modes kept and restyled, or a read-first list with one row opened for editing.
7. **Explorer (added 2026-12-22).** *Decided: indentation and guide lines.* The tree's indentation, guide lines and
   row heights follow one grid, as a professional file tree does.
8. **The phone's breakpoint (M36d, 2026-12-23).** The two screens start at 820 px, the width where the layout already
   stacks and the bottom bar appears, instead of the 700 px first written here: between 700 and 820 px the list would
   otherwise sit above the detail, the problem this stage removes.

## 10. Acceptance and risks

**Acceptance:**
- The owner approved the mockup, and the built page matches it (screenshots side by side in `docs/M36_ACCEPTANCE.md`).
- On the detail page, the type, the state and the source each appear once.
- Every browser check passes; a check that asserted on the old page is changed to assert the same behaviour on the new
  one, never deleted. `web-polish-sweep.cjs` finds nothing at any width, in both themes and languages.
- The chat editor checks, the API checks and the real-proxy scenarios pass unchanged: nothing outside the page moved.
- A person can create a command, add three actions, dry-run it and save it on a 390 px screen without scrolling sideways.

**Risks:**
- *The browser checks are tied to today's page* (eight scripts, about 640 selectors). Mitigation: each stage moves the
  checks it touches in the same change, with the behaviour they prove written down first; a selector is replaced, an
  assertion is not dropped.
- *A redesign never ends.* Mitigation: the mockup is the list. What is not in the approved mockup goes to the backlog.
- *Hiding things behind tabs and menus.* Mitigation: nothing that is one click away today becomes more than two, and
  the keyboard reaches all of it.
- *Two languages, twice the text to fit.* Mitigation: the mockup is checked in Vietnamese too, the longer of the two.

## 11. Backlog (candidates, not commitments)

- Drag to reorder actions (today: the arrows).
- A side-by-side YAML view of the definition being edited.
- The same redesign for Backups.
- **A blank event** (asked for by the owner on 2026-12-23, out of scope for M36). A trigger without an event of its own:
  only its *Per-player limits* (`once`, `max_times`, `cooldown`) and *Only when* (`conditions`) decide whether it runs
  for a player.
  - It stands alone: it cannot be listed together with another event, in YAML, in Weditor or in the chat editor. It has
    no event details and no timing.
  - Why not here: today `on` must name at least one event, so this is new vocabulary for the parser, the runtime, both
    editors, the dry run and the documents.
  - To decide first: what makes the plugin look at the conditions (a fixed pace, or a change in what they ask about),
    whether the trigger runs again while they stay true, and whether it may have no condition at all.
  - The nearest thing today is `on: interval`, which looks at the same limits and conditions each time `every` has passed.
