# M17g — "When it runs" UI/UX: Scope

**Status:** Proposed on 2026-11-10 from the owner's screenshot of the Weditor trigger page, accepted the same day as a whole ("write it as M17g and do it") and **implemented the same day** (section 6). Ships in `1.2.0-beta.8` with the rest of M17 and M17F.
**Milestone:** M17g, a sub-milestone of M17 (polish), made necessary by M17F: the trigger page now lists 15 events.
**Audience:** Project owner, Developer, QA.
**Primary outcome:** The "When it runs" step of a trigger is short when nothing about it needs to change, quick to search when it does, and says exactly what the chosen events provide.

## 1. Findings (Weditor, Vietnamese, 1076px wide, trigger `welcome`)

| # | Finding | Where |
|---|---|---|
| F1 | The event grid is the whole page: 15 cards, about 1300px tall, before the limits and the actions. Most edits never change the event. | `renderTriggerSettings` (`app.js`) |
| F2 | Each card repeats its name, id, a 3–6 line description and an "In the Wiki" link (15 links). Descriptions show `%kicked_from%` and `'cancel: true'` as plain words. | same; event texts in `TriggerEventRegistry` |
| F3 | Events that cannot be combined with the selection stay on screen, greyed, each repeating "Not available together with…". | `lockIncompatibleEvents` |
| F4 | "Player activity" holds 9 events. | event groups in `TriggerEventRegistry` |
| F5 | The empty limit fields show `3` and `30m`: example placeholders that read like values, while the step's summary says "no limits or conditions". | `TriggerSchema` placeholders |
| F6 | An event's own settings (`commands` / `cancel` / `arguments`, `pack_status`, `from` / `to`, `every`, `at`) sit under the full grid, far from the choice they depend on. | `placement: event` groups |
| F7 | Nothing says which values an event provides. `%kick_reason%` in a `join` trigger loads without a word and is always empty. | `ActionSlotRegistry.TRIGGER_VARIABLES` |
| F8 | With several events ticked it is not said that *any* of them starts the trigger; `join` + `first_join` (twice on a first join) is only reported at Review. | — |

## 2. Goals and non-goals

**Goals:** the eight proposals below, in the web editor, with the texts in English and Vietnamese and browser checks.

**Non-goals:** no change to the YAML a trigger is saved as; no change to which events exist or how they run; the Chat editor keeps its layout (it only gains the new warning of E, which comes from the shared validator).

## 3. Proposals

**A. Collapse once chosen.** A trigger that already has events shows one row: a chip per chosen event (its name, ✕ to remove it while another one stays), and a "Change events" button that opens the picker. A new trigger, or one without events, opens the picker. Whether it is open is remembered per trigger, like the other folds.

**B. A searchable list instead of cards.** One line per event: tick box, name, id, one short sentence. A "Find an event" box filters by name, id and description. The groups are split: *Joining and leaving* (join, first_join, auth_success, disconnect), *While playing* (server_switch, kicked, command, resource_pack, locale_change), *The network*, *On a timer*, *Started by another trigger*. The Wiki link shows on the chosen events and when a row has the pointer or focus.

**C. Hide what cannot be combined.** Events that the selection locks are hidden; one line under the list says how many and why ("4 events run once for the whole proxy and cannot be combined with *A player joins for the first time*") with a "Show" toggle that lists them, still locked.

**D. An event's settings next to it.** The event-dependent settings (`placement: event`) render right under the chips of A, under their own group heading ("Where it runs", "Timing"), so `/spawn`'s `commands` and `cancel` sit next to "A player runs a command".

**E. Values an event provides.** Each event declares the values it fills (`kicked` → `%kicked_from%` `%kick_reason%`, `command` → `%command%` `%command_args%`, `resource_pack` → `%pack_status%`, `locale_change` → `%previous_locale%`). Under the chips: "Values for the actions:" with a copy button per value. Loading a trigger (both editors, files, Review) warns when an action uses one of these values and none of the trigger's events provides it ("%kick_reason% is only filled for triggers on: kicked"). A trigger that listens to `chain` is not warned: a chain carries the values of the event that started it. The older values (`%trigger%`, `%first_join%`, `%previous_server%`, `%auth_method%`) keep their current meaning everywhere.

**F. Shorter, clearer texts.** One short sentence per event in the list; the longer explanation moves to the Wiki entry and the row's tooltip. Placeholders and YAML keys in a description render as code chips.

**G. Limits read correctly.** An empty limit field shows "e.g. 3" / "e.g. 30m" in the placeholder style instead of a bare value.

**H. Several events.** With two or more events chosen the chips say "Runs when any of these happens". Choosing two events that fire at the same moment (`join` with `first_join`) shows the warning right there.

## 4. Checks

- `web-browser-acceptance.cjs`: the collapsed row on an existing trigger and the open picker on a new one; search narrows the list; locked events hidden behind one note; the event's settings under the chips; the values line for `kicked`; the "any of these" note and the same-moment warning; no page wider than the window at 390 and 1440px; axe-core on the open picker.
- `M17GCheck` (Java): every event declares its values; the warning for a value no event provides, none for `chain` triggers and none for the older values; the event groups.
- The vocabulary goldens follow the new groups; `M17ReferenceCheck` keeps every new text translated.

## 5. Acceptance (owner, real browser)

- [ ] Open an existing trigger: "When it runs" is one row; "Change events" opens the list; ✕ removes an event.
- [ ] Type "kick" in the search box: only *A server kicks a player* stays.
- [ ] A `schedule` trigger: the player events are hidden behind one note.
- [ ] A `command` trigger: `commands` and `cancel` sit right under the chips; the values line shows `%command%` and `%command_args%`.
- [ ] Put `%kick_reason%` into a `join` trigger's message: a warning names `kicked`.
- [ ] On a phone (390px) the row, the list and the search box fit the screen.

## 6. What was built (2026-11-10)

- **A.** `renderTriggerSettings` shows the chosen events as chips (icon, name, id, the Wiki link, × while another event stays) with "Change events" / "Done"; the list is folded once a trigger has an event, open while it has none, and the choice is remembered per trigger. The folded step of a trigger is under 400px (it was about 1300px at 1076px wide).
- **B.** One line per event (tick box, icon, name, id, first sentence); a "Find an event" box (Esc clears) filters by name, id and description and says when nothing matches. The registry's player events are now in *Joining and leaving* (join, first_join, disconnect, auth_success) and *While playing* (server_switch, kicked, command, resource_pack, locale_change). The Wiki link shows on a chosen row and on hover or focus.
- **C.** Locked events are hidden; one line says how many and why, with Show / Hide. They stay disabled when shown.
- **D.** The `placement: event` groups follow the chips directly when the list is folded.
- **E.** `TriggerEventRegistry.Event.provides` (`kicked` → `kicked_from`, `kick_reason`; `command` → `command`, `command_args`; `resource_pack` → `pack_status`; `locale_change` → `previous_locale`; the server events → `server`), sent to the browser as `eventInfo.provides`. Under the chips: "Values for the actions:" with a copy button per value. `TriggerFactory` warns (code `placeholder.wrong_event`) once per value when an action list (actions, on_failure, on_error) uses an event value that none of the trigger's events fills; triggers that listen to `chain` are exempt, and the older shared values are not event values. The warning reaches files, Review and both editors through the shared validator; it never blocks a save.
- **F.** A row shows the description's first sentence; the full text is the row's tooltip. Placeholders and quoted keys in it render as code.
- **G.** Example placeholders read "e.g. 3" / "e.g. 30m", in italics.
- **H.** Two or more events: "Runs when any of these happens."; two events with the same-moment capability (`join` + `first_join`): the warning under the chips.

**Checks.** `M17GCheck` (17): the declared values, the browser data, the groups, the warning (join with `%kick_reason%`, own values, several events, chain exempt, older values, one warning per value, handler lists, `%server%` on schedule, through `DraftValidator`). `web-browser-acceptance.cjs` (151, 21 new for M17g): folded chips, the toggle and the search focus, the two groups, search and no match, short rows, hidden locked events and their note, the "any" note and the same-moment warning, × on a chip, axe-core with the list open, the values of `command`, the event settings right under the chip, "e.g. 3", no overflow at 390px. The dev mock now has every event, its group and values, and an `on-command` trigger.

## 7. Follow-up after the owner's first look (2026-11-10)

| # | Report | Fix | Check |
|---|---|---|---|
| R1 | With several events, a setting of one of them (`from` / `to` of a server switch) reads as if it filtered all of them. | A settings group that only some of the chosen events read starts with "Only for *A player changes server*. *A player joins*: these settings are ignored." | browser: join + server_switch |
| R2 | Many chosen events make the chips wrap over several lines. | With two or more events the chips drop the id and the Wiki link (both return on hover or focus); "Change events" is a light pill button. | browser: two events fit one row |
| R3 | Editing, then opening the Wiki, then Review & apply drew the review inside the Wiki page. | The review (and the console confirmation) closes the Wiki, Backups or Configs page first. | browser: fails without the fix |
| R4 | "Unsaved text … kept for 1 field" — Restore seemed to do nothing. The kept field was the event search box (a filter, not a setting) or an event tick restored into the folded list. | The search box is never unsaved input; a restored event tick is sent on like a click, so its chip appears and the choice is saved. | browser: search text not recorded; restored tick shows as a chip || R5 | The owner asked for *Per-player limits* to be hidden and optional. | The group folds like *Only when*: "Per-player limits (optional)", closed while the trigger has no limit, open by itself when one is set, its values listed in the summary. (`TriggerSchema`: `once`, `max_times`, `cooldown` are advanced.) | browser: folded, "(optional)", opens on demand || R6 | After R5, "Only when (optional) · Cooldown: 10s": a folded group's summary listed the settings of every optional group, and a group also opened because another group had a value. | A folded group's summary and its opening use only its own settings. | browser: a cooldown shows on Per-player limits only; fails without the fix |

## 8. Follow-up: the chip is the picker (2026-11-11)

The owner was not satisfied with the folded row: "Change events" sat at the far right, away from the chip; the event name showed in the step header and again in the chip; the open list pushed the rest of the page far down; the folded optional groups looked like separate ruled sections.

- A chip is a button: it opens the list to replace its event (single choice: one pick swaps and closes). While an event is being replaced it does not lock other events. "+ Add event" beside the chips opens the list to add; "Change events" is gone.
- The list is a floating panel under the chips (at most 440px, scrolling inside; Esc, "Done" or a click outside closes it). A trigger with no event keeps the list in the page and closes it after the first pick.
- The open step's header hides the event name (the chip shows it); folded optional groups have no rule between them.
- Checks: `web-browser-acceptance.cjs`, 11 new ("picker: …").
