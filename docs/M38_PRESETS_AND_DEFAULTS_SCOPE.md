# M38 — Presets, new default files, more plugins, and Claude's own pick: Scope

**Status:** Drafted 2026-12-24 by Claude. The owner took decisions 1 to 6 of section 10 the same day, all as recommended.
The owner approved the preset mockup the same day, and **M38b is built** (section 5.5) and so is
**M38a** (end of section 4), **M38d** (section 8.3) and **M38c** (end of section 6), released together as
`1.10.0`. Section 8 was handed to Claude by the owner
("do whatever you think is best for this project") and is decided, though the owner can still strike any of it.
**Milestone:** M38. The owner asked for it as "M37", but that number shipped the same day as
[`on: conditions_met`](M37_BLANK_EVENT_SCOPE.md) (`1.9.1`).
**Audience:** Project owner, contributors, QA.
**Primary outcome:** someone who has just installed VelocityConduit gets a working welcome message, `/lobby` or restart
warning by answering two or three questions, and can keep what they built as a preset for next time.

| Stage | Question it answers | Looks at |
|---|---|---|
| **M38a Default files** | What does a new server start with? | `commands/default.yaml`, `triggers/default.yaml`, `config.yaml` |
| **M38b Presets** | How do I get something useful without writing it, and reuse what I wrote? | bundled presets, your own presets, Weditor and chat |
| **M38c More plugins** | Does it work with what I already run? | LibreLogin, NuVotifier, ajQueue, SayanVanish, TAB, then PAPIProxyBridge |
| **M38d Claude's pick** | What does the project need that nobody asked for? | a cooldown for commands, a check-up |

**Build order: b, a, d, c.** The examples leave the default files only once they have a preset to live in, and the
plugins come last because each stands alone: one that is not ready can wait without holding the rest.

## 1. Why: what was found

Read from the repository at `1.9.1` on 2026-12-24.

**The default files are a manual, not a start.**
- A fresh proxy gets 7 commands and 16 triggers in 400 lines of YAML. All but one are switched off, so the first list a
  person sees in Weditor is 22 things that do nothing.
- Four triggers are first-join welcomes in different clothes (`welcome`, `welcome-tour`, `welcome-kit`,
  `journey-start`). Switching on two of them greets a player twice.
- They stopped growing around M7. They use 8 of the 30 trigger events and 8 of the 17 action types. `server` and `alias`
  commands, `connect`, `set_var`, `run_random`, `kicked`, `proxy_start` and `conditions_met` appear nowhere.
- They assume servers called `lobby`, `survival` and `creative`, and `restart-warning` runs on `Asia/Ho_Chi_Minh` time
  wherever the proxy is.

**The one example that is on can be abused.** `/showcase` is a `broadcast` with no permission, so on a fresh install any
player can send a 15-line message to the whole network, as often as they like. A command has no cooldown to stop it:
`cooldown` exists only for triggers.

**`config.yaml` hides seven switches.** `integrations.luckperms: off` and six others work, but the file only shows
`veloauth`.

**Creating is always from nothing.** Weditor's *Add* asks for a name, a file and an event, then opens an empty
definition. The good examples are in the Wiki, to be copied by hand. The import, the export of a chain and the
reviewed all-or-nothing write already exist (M15), so most of what presets need is built.

**A wrong server name is silent.** `from: loby` loads without a warning and never runs: no code compares the server names
in a definition with the proxy's servers when it loads.

## 2. Goals

1. A new server starts with a few definitions worth switching on, and nothing that a player can abuse.
2. A preset is chosen, answered and reviewed. It is written through the same plan, backup and rollback as an import.
3. Anything a person built can become their own preset, be used again under another name, and be handed to someone else
   as one file.
4. More of the plugins people already run are read, by the rules of [M33](M33_PLUGIN_INTEGRATIONS_SCOPE.md).
5. Weditor and chat can both do it ([parity](M13F_PARITY_MATRIX.md)), in English and Vietnamese.

## 3. Non-goals

- **Existing files are never touched.** The default files are written only into a folder that has no YAML. An upgrade
  changes neither them nor any definition.
- No marketplace, download or link to import from. Presets come in the jar or from the owner's disk.
- **No AI in the plugin.** "Claude's pick" is about who chose the work. The plugin calls no outside service for it, and
  the promise of no telemetry and no update check stays.
- A definition made from a preset keeps no tie to it: a later change to the preset does not reach it.
- No logic in presets (no loops, no "if"). A preset that needs one is two presets.
- Integrations read and react, as in M33. They do not change another plugin's data.

## 4. M38a — Default files

**What a fresh install gets.** Short files, each entry something a real network would switch on:

| File | On | Off, ready to switch on |
|---|---|---|
| `commands/default.yaml` | `/showcase`, now a `message_self`: only the person who types it sees it | `/lobby` (a `server` command with the alias `/hub`), `/discord`, `/rules`, `/alert` (staff) |
| `triggers/default.yaml` | nothing | `welcome` (first join), `switch-notice`, `restart-warning`, `rules-reminder` |

- The comments at the top shrink to what is needed to read the file, and point to presets and to the Wiki.
- `restart-warning` has no `timezone`, so it follows the proxy's clock; the comment shows how to set one.
- Every example taken out becomes a preset (section 5). The five-trigger "welcome journey" becomes one too, and stays
  the showcase for the chain map.
- `config.yaml` lists every integration's switch with one line on what it is. `config-version` goes up, so existing files
  gain the lines through the usual upgrade (M27), with no value changed.

**What it moves.** `DefaultsFormatCheck`, `DebugLogCheck`, `M1Check`, `M1Runtime`, `M4Check`, `M10fCheck`,
`web-browser-acceptance.cjs`, the mock server and the Wiki's *Trigger chains* page use the old examples by name. Those
that need the old content read it from a fixture; the assertions stay.

**New check, `M38aDefaultsCheck`:** no enabled default can reach other players; every command type, action type and core
event is either used in a default file or a bundled preset, or is on a short list in the check with the reason why not
(`transfer`, for example, needs a second network). New vocabulary has to go to one or the other, so the examples cannot
fall behind unnoticed again.

**As built, 2026-12-24.** What differs from the text above, and why:

- **The Wiki counts too.** The check accepts what is shown on the *Worked examples* page (which the checks also load), not
  only the default files and presets. Otherwise twenty-one things would have needed an excuse or a preset nobody asked for.
  Eight are excused, each with its reason.
- **Two examples moved to the Wiki, not into a preset:** the demonstration of every effect (`welcomedemo`) and the command
  that runs other commands (`commandshowcase`). They show how something works; nobody would add them as they are.
- **Seven presets suggest another name,** because a fresh install already has `lobby`, `discord`, `rules`, `alert`,
  `welcome`, `switch-notice` and `restart-warning`: they now offer `/survival`, `/store`, `/rulebook`, `/announce`,
  `first-welcome`, `server-notice` and `restart-notice`. The check keeps the two apart.
- **The earlier files are kept as fixtures** (`tools/check/fixtures/example-*.yaml`). Every server installed before has
  them, so the checks go on loading and editing them. The mock shows them too; `VC_MOCK_FRESH=1` shows a new server.
- Servers that already have the old `/showcase` keep it, and it still writes to everyone. The changelog says how to change it.

## 5. M38b — Presets

### 5.1 What a preset is

One YAML file: a header, then ordinary definitions.

```yaml
preset:
  format: 1
  name: Welcome message
  description: A title and a message the first time a player joins.
  inputs:
    server_name:
      type: text
      label: Your network's name
      default: My Network
    wait:
      type: duration
      label: How long to wait before the message
      default: 3s
triggers:
  welcome:
    on: first_join
    actions:
      - type: title
        title: "<gold>Welcome to ${server_name}"
      - delay: ${wait}
      - type: message
        message: "<white>Have fun, %player_name%!"
```

- **Inputs** are `text`, `number`, `duration`, `time`, `server`, `permission` or `choice`. `server` offers the proxy's own
  servers. Up to 12 for each preset, each with a label and, if it likes, a default.
- **`${name}` is filled in the parsed values, never in the text of the file**, so an answer cannot add a key, an action or
  a line of YAML. It is not allowed in a key, in `type`, or in the header. `%placeholders%` are left for run time.
- `base: welcome` is the name offered for what it makes. Without it that is the definition's own name, or the file's when
  the preset holds several.
- `needs: [luckperms]` names the integrations it uses. The preset stays visible without them and says what is missing.
- Labels and descriptions of the bundled presets are in the language files; your own presets are shown as written.

### 5.2 Bundled presets

| Group | Presets |
|---|---|
| Commands | Server shortcut (`/survival`), Link (`/store`), Rules with subcommands, Staff alert, Staff chat, Private message |
| Welcome | First-join welcome, Welcome after login (choose the login plugin), Welcome journey (a chain of five) |
| Every day | Join and leave messages, Server-switch notice, Reminder for one server, Announcement every so often, Visit counter with a reward |
| Upkeep | Restart warning, Tell staff when a player is kicked, Message when the proxy has started |
| With other plugins | VIP thank-you (`conditions_met`), Rank-up message (LuckPerms), Bedrock tip, Maintenance notice, Punishment notice (LibertyBans), Vote thank-you (NuVotifier, with M38c) |

A preset that runs a console command says so on its card and still needs the privileged permission.

### 5.3 Your own presets

- They live in `plugins/velocityconduit/presets/<id>.yml` (at most 100). The folder is never loaded as definitions, and a
  broken file is listed with its reason and stops nothing.
- **Save as preset** works on any command or trigger in any file, whoever wrote it: from its row in the list, from its
  **⋯** menu once it is open, and from a file's **⋯** menu for everything in that file. It can take the triggers it
  starts along, as the export of a chain does. The page lists the values that look like answers (server names,
  permissions, durations, times, texts) and the person ticks which become inputs, at most 12.
- **A preset's name is checked as it is typed**, against your own presets and the bundled ones. Capitals, accents and
  spaces make no difference, as the name becomes the file's name. A taken name offers a free one, or to replace your own.
- A command's aliases are left out, and the page says so: the copy would clash with the original at once.
- Replacing or deleting one asks first and keeps a backup.
- To share one, download it. The import recognises the `preset:` header and asks: keep it as a preset, or use it now.

### 5.4 Using one

1. **Add**, a new button beside the search, opens with *Blank* and the presets, with a search and the groups. *Blank* is
   today's dialog, one click away. An empty folder offers the same choice. The **+** on a file's row stays as it is, for
   a blank definition in that file: a preset writes a file of its own.
2. One screen with the inputs and a **name** on one side, and the result on the other: the preview or the YAML, and the
   files that will be written. The name prefixes the definitions when the preset holds more than one. A name in use is
   replaced by a free one before anyone sees a clash. In use means, in any letter case: a definition, an alias, the word
   players type for another command, a file, or a name the plugin keeps (`vc`). It is checked again on saving.
3. The same save as an import (M15b), with the console code where one is needed. The import's plan is what the result
   side shows, so it is not a screen of its own.

**One thing the import lacks.** It does not rewrite references when a definition is renamed, so a chain used twice would
start the first copy's triggers. For presets, `then`, `run_trigger`, `run_random` and the failure lists are rewritten
together with the names, through the same reader the chain map uses.

**Chat:** `editor presets` lists them, `editor presets use <id> [input=value …]` makes the plan, and
`editor presets save <id> from command|trigger <name>` keeps one. `editor presets keep <file>` takes a preset file from
`imports/`.

**Design first.** The *Add* screen, the inputs and *Save as preset* had a clickable mockup on the real Weditor page, which
the owner approved on 2026-12-24, before code, as in M36a. The page itself has replaced it; the mockup is in git at
`46b0037`, in `tools/design/m38/`. The finish is held to M36's bar, at 150 % scaling, in both themes and languages.

**Checks:** `M38bPresetCheck` (format, inputs, hostile answers, renamed references, every bundled preset loads with its
defaults and no warning), a section in `M30ParityCheck` for chat, and `web-m38-acceptance.cjs` for the page: five screen sizes, both
languages and themes, with WCAG scans.

### 5.5 As built

Where the build says more than the plan above:

- **`base:`** in the header, the suggested name, was added for presets with several definitions: "journey" is a better
  start than any one of its five names.
- **`presets keep <file>`** was added so that chat can take in a shared file, as Weditor's import does. `import <file>` on a
  preset says what it is and offers it.
- **An empty folder** keeps its *Create a YAML file* button. **Add**, right above it, offers the presets, and its *Blank*
  makes the first file when there is none.
- **A made plan is whole.** `import resolve` is refused for it: leaving out or renaming one definition would break the
  references that were made together.
- `name` and `enabled` cannot be the id of an input: one is the mark for the chosen name, the other the chat's switch.
- A kept or saved preset is written anew from what was read, and read back before it counts as saved. Comments in an
  uploaded file are therefore lost.
- Saving refuses a definition whose text already holds `${word}`, which would turn into a question nobody asked for.
- The Vote thank-you preset waits for NuVotifier (M38c), so 22 presets were bundled with M38b; it came with M38c, the 23rd.
- Code: `PresetFile` (the format), `PresetMaker` (definitions to a preset), `PresetService` (lists, names, files), and
  `PresetRoutes` for the web and for chat. The Wiki has it under *Commands and Triggers* and *Export and import*.

## 6. M38c — More plugins

Looked up on 2026-12-24 in each project's source. Downloads are Modrinth's and include servers without a proxy. Each one
still starts with a research note against its released jar.

| Plugin | Why | What its source offers | What we would add |
|---|---|---|---|
| **LibreLogin** (`librelogin`), 122k, last release 0.24.0 (2025-01) | a login plugin that today only reaches us through `/velocityconduit auth` | `AuthenticatedEvent` on its own event bus, with the reason `LOGIN`, `REGISTER`, `PREMIUM` or `SESSION` | `librelogin_auth_success`; `%auth_method%` has the same four words already |
| **NuVotifier** (`nuvotifier`), last release 2.7.3 (2021-07) | a vote is something to react to, and nothing here sees one | `VotifierEvent`, an ordinary Velocity event with the vote | `nuvotifier_vote` for the proxy, with the voter's name and the site as values; the voter may be offline |
| **ajQueue** (`ajqueue`), 30k, 2.9.1 | say something useful while people wait | `AjQueueAPI.getInstance()`, a player's queue and position, `SuccessfulSendEvent` | `%ajqueue_position%`, `%ajqueue_server%`, the condition `ajqueue_queued`, the event `ajqueue_sent` |
| **SayanVanish** (`sayanvanish`), 37k | a "left the network" broadcast gives hidden staff away | an in-memory cache of vanished users; vanish and unvanish events for Velocity | an integration called `vanish`, like `bedrock`, so another vanish plugin can serve it later: the condition `vanished`, the events `vanish_started` and `vanish_ended` |
| **TAB** (`tab`), 1.47M | the most installed plugin on this list; a tab list could show `%var:coins%` | `registerPlayerPlaceholder` in its API | our placeholders inside TAB. Its proxy build already reads MiniPlaceholders, so this is for servers without that plugin |
| **PAPIProxyBridge**, 57k | PlaceholderAPI values from the backends | `formatPlaceholders(text, player)`, answered later (a future) | `%papi:<placeholder>%`, **only if** the note finds a clean way: our placeholders are read at once, and a call must not hold up an event |

- All follow M33: names start with the plugin's id where they are its own, vocabulary exists without the plugin, every
  value is outside text, `integrations.<id>: off`, a breaker, and a scenario in `real-proxy-acceptance.cjs`.
- `vanished: false` must not quietly stop a leave message on a server without a vanish plugin. The note settles what it
  means there before the condition is added.
- SayanVanish's events are on its main branch; the note checks that the released jar has them.
- **Not taken:** LiteBans and PremiumVanish (paid, so the suite cannot run them), nLogin and JPremium (no public build to
  read, as in M33), SkinsRestorer (its one event says a skin was applied, which no one has asked to react to).

**As built, 2026-12-24:** the first five, each run on a real proxy with its released jar, and the *Vote thank-you* preset.
PAPIProxyBridge is not in: its answers come later than a placeholder can wait. What the jars changed in this plan, what
`vanished: false` means and what is still open for a person are in the [M38c plugin notes](M38C_PLUGIN_NOTES.md).

## 7. What stays the same

No existing YAML, command, permission or API method changes meaning. `cooldown` on commands (8.1), the `presets/` folder
and the new integration switches are additions. A server that upgrades and changes nothing behaves as before.

## 8. M38d — Claude's pick

The owner left this part to me. I looked for what the evidence in section 1 asks for and the other stages do not answer.

### 8.1 A cooldown for commands

```yaml
commands:
  report:
    type: broadcast
    command: /report [message:greedy_string]
    view_permission: network.staff
    cooldown: 30s
```

- For each player and command; the console has none. While it lasts the player is told how long is left, in their
  language. `velocityconduit.cooldown.bypass` skips it.
- It starts when the command runs, not when it is refused for a missing permission or a wrong argument.
- Kept in memory, so a restart clears it. The dry run says that a cooldown applies.
- **Why this one:** triggers have had limits since M3 and commands never did, though a command is what a player can
  repeat at will. Presets will put more public commands on more servers.

### 8.2 A check-up

`/velocityconduit check`, and the same list in Weditor: what is switched on but cannot work as written, each with its
reason and a way to the definition.

- A server name the proxy does not know, with the nearest one that it does (`loby`: did you mean `lobby`?).
- A trigger that waits for a plugin that is missing, off or incompatible.
- A chain whose next trigger is off or does not listen to `chain`.
- Two first-join triggers that would both greet the same player, as a hint and not a fault.
- It is asked for, never run at start-up, because servers can be registered later. It reads what is loaded and changes
  nothing.
- **Why this one:** "it does nothing and there is no error" is the hardest problem for an owner to solve alone. The
  start-up log already knows some of these, once, among other lines. Presets and more plugins will make them more common.

### 8.3 As built

2026-12-24. What the text above left open, or got wrong:

- **The cooldown is on the subcommand too**, and only there: `/kit` with `cooldown: 1h` does not hold back `/kit list`.
- **"The console has none"** needed no code: the console cannot run these commands at all.
- **The time of the last run is kept, not the end of the wait**, so an owner who shortens a cooldown and reloads helps the
  players who are waiting now.
- **A value that cannot be read is an error**, not a warning. A cooldown that silently does nothing would be found by the
  first player who abuses the command.
- **The check-up reads every server name:** the `server` type, `connect`, `from` and `to`, the conditions `server`,
  `server_online` and `server_up`, and the placeholders `%proxy_server_…:name%`. A name filled in when it runs (`%to%`) is
  left alone, and nothing is said while the proxy has no servers.
- **It repeats the warnings of loading**, which is where the missing plugins and broken chains come from: problems when
  something never runs, suggestions otherwise. So a new warning is in the check-up without a line of code.
- **In Weditor it is a page of its own**, one card for each definition. The owner saw on a phone that a seventh tab
  crowded the bottom bar and moved Commands and Triggers out of its middle. So the bar has six even columns there, with
  Check-up beside Triggers, and *About*, the page opened least, is in the account menu.
- **Checks:** `M38dCheck` (51), and the runs `check`, `checkphone`, `checkdark` and `fresh` of `web-m38-acceptance.cjs`.

### 8.4 What I leave alone

- **The end of the open beta.** M35's rule is met, and the owner chose to keep it. That stays the owner's call.
- **Splitting `WebServer.java`** (2,835 lines). It would help contributors, but it helps no server owner and would make
  this milestone's diffs harder to read.
- **Pushing, tagging and publishing.** They wait for the owner's word, as before.

## 9. Credit

At the owner's request, M38 carries Claude's credit in full:
- every commit of M38 has the `Co-Authored-By: Claude Opus 5.6` line, and this document names who drafted it;
- the changelog of the release says that M38d was chosen and designed by Claude, and that the owner decided the rest;
- README's *Credits* and Weditor's *About* page name Claude beside the owner. BachCter stays the author and maintainer.

## 10. Decisions

Taken by the owner on 2026-12-24, each as recommended:

1. **Stages and release.** All four, in the order b, a, d, c, released once as `1.10.0`. A plugin whose note
   or real-proxy run is not finished moves to a patch release. The alternative is `1.10.0` without M38c and `1.11.0` for
   the plugins.
2. **What the default files hold.** The short list of section 4. The alternative is empty default files and
   only presets, which leaves nothing to read for someone who edits by hand.
3. **On or off after using a preset.** On, with a switch on the plan to add it switched off. The person has
   answered, seen the plan and pressed Save. Blank and copied definitions still start switched off.
4. **The mark for an input.** `${name}`. It needs no quotes in YAML and cannot be mistaken for
   `%placeholder%` or a MiniMessage tag.
5. **Plugins.** The first five of section 6, and PAPIProxyBridge only if its note finds a clean way.
6. **A mockup before the preset screens.** Yes, as in M36.

Taken by Claude (section 8), open to the owner's veto: a cooldown for commands, and the check-up.

## 11. Acceptance and risks

**Acceptance:**
- On a fresh proxy, a person adds a first-join welcome from a preset in Weditor and sees it in game without opening a
  file; the same on a 390 px screen, and from chat.
- A chain saved as a preset and used twice gives two chains that do not touch each other.
- An upgrade from `1.9.1` leaves every file in `commands/` and `triggers/` byte for byte as it was.
- No default that is switched on can reach another player.
- Each new integration has a check and a real-proxy scenario. `docs/M38_ACCEPTANCE.md` keeps apart what a script proved,
  what a person tried and what is open.
- The whole suite passes on Windows and in CI, in one run on the released revision.

**Risks:**

| Risk | Mitigation |
|---|---|
| It is four milestones in one | the build order: b and a are the core, each stage can stop the milestone and still ship |
| Presets become a second import with its own bugs | one path: a preset makes an import plan. Only filling in the answers and rewriting references are new |
| A shared preset hides a harmful console command | privileged actions are marked in the plan, need the permission and the console code, as for any import |
| Old examples are used by name in checks | fixtures keep the old content; an assertion is moved, never dropped |
| NuVotifier and LibreLogin release rarely | the real-proxy run uses the released jars, and a changed class shows as *incompatible*, never as wrong behaviour |
| Two languages for more than 20 presets | the texts are written together, and `M34bGlossaryCheck` reads them |

## 12. Backlog (candidates, not commitments)

- Updating definitions when the preset they came from changes.
- Presets offered by other plugins through the API.
- A cooldown shared by several commands, or kept across restarts.
- Vanish plugins other than SayanVanish, network-wide counts.
