# M37 — A blank event: `on: conditions_met`

Status: built on the branch `feat/blank-event` for release 1.9.1 (2026-12-24).

Asked for by the owner on 2026-12-23, while M36 was finishing: a trigger with no event of its own, for which only the
*Per-player limits* and *Only when* decide whether it runs, and which cannot be combined with another event.

## 1. Decisions (the owner, 2026-12-24)

1. **When it runs:** once each time the conditions of a player become true, or when they join with them already true. It
   runs again only after they were false in between, so a trigger without a limit cannot flood anyone. Running for as
   long as they stay true was the alternative; `on: interval` already does that.
2. **At least one condition is required.** With limits alone it would be `on: join` under another name.
3. **The id is `conditions_met`**, not `blank` or `none`: a reader of the file understands it without the Wiki.

## 2. How it works

- The one-second clock that drives `interval` looks at the conditions of each player who is online, on a server, and whose
  join has been handled (so `first_join` and `last_seen` have their answer).
- What held at the last look is kept in memory, per player and trigger. A reload keeps it; leaving forgets it.
- The limits are asked only when the conditions became true. A refusal is recorded in the history and not made up for.
  Conditions that are not met are **not** recorded: that would be a line a second for each player.
- Conditions that throw are reported once per trigger, not every second, until they work again.
- The event has two new capabilities in the registry, `STANDALONE` and `NEEDS_CONDITIONS`. The parser, both editors and
  the Wiki read those, so none of them knows the event by name.

## 3. Not in it

- Reacting at once. Each condition would need its own source of changes; a second is enough for what it is for.
- A version for the whole proxy (`proxy_conditions` becoming true).
- Running when the conditions stop being true. A second trigger with the opposite conditions does it.

## 4. How it is checked

`tools/check/M37BlankEventCheck.java` drives the real parser and `TriggerManager` with a clock of its own;
`M13F5Check.java` holds the editor and the parser to the same rules; `web-browser-acceptance.cjs` covers the picker and
the *Only when* section. On a real Velocity, the `luckperms` scenario of `real-proxy-acceptance.cjs` gives and takes a
group while the player is online: the trigger runs once each time its `luckperms_group` condition becomes true.
