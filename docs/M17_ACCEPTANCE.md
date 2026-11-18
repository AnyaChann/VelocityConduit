# M17 acceptance record

Automated results and real-browser results are kept apart, as in [M16_ACCEPTANCE.md](M16_ACCEPTANCE.md). Nothing is called validated in a real browser against the plugin unless it was. Scope: [M17 Polishing & Wiki Update](M17_POLISHING_WIKI_UPDATE_SCOPE.md).

## M17a — One layout (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| Whole regression set | `tools/check/run.sh`: Maven build, Adventure 5.2.0 compile, every Java check, runtime M1–M7 on Adventure 4.26.1 and 5.2.0 | pass (`ALL CHECKS PASSED`) |
| Web runtime | `web-validation-runtime.cjs` (jsdom) | 156 pass |
| Browser acceptance, including the new M17a layout checks | `web-browser-acceptance.cjs` (Chromium + axe-core against the dev mock server) | 103 pass (97 before M17a, plus 6 new) |
| M15 and M16 browser acceptance | `web-m15-acceptance.cjs`, `web-m16-acceptance.cjs` | 176 and 17 pass, unchanged |
| The new checks catch both regressions | `web-browser-acceptance.cjs` run against `main`'s stylesheet | 3 of the 6 new checks fail there (Configs on a phone; the draft bar at 390 and 1440px), as they should |
| No unintended layout change | `tools/check/web-layout-snapshot.cjs`, `main` against M17a: 88 screens (Commands, Triggers, a draft, Review, Configs, edited Configs, Backups, a Backups file, Wiki, and Vietnamese Configs, Wiki and command screens; editor and viewer; 390, 820, 1440 and 1920px), computed layout of every element | 68 identical; the other 20 differ only by the three intended changes below |

`M10eCheck` used to look for the card layout's `min-height: 200px` on `.detail`; the seamless layout had already set it to 0 on `main`, so the check now looks for `min-height: 0`.

### Intended differences

| Screens | Before (`main`) | After (M17a) |
|---|---|---|
| Configs, 390px (5 screens) | Two columns: the name and description squeezed to about 60–115px, the control laid over them | One column: name, description, key, then the control |
| Any screen with a draft (8 screens, every width) | The draft bar at `x = -width/2`: "Pending draft" and the file name off screen | The draft bar from the left edge to the right edge, at the bottom |
| Backups, 820 and 390px (8 screens) | File list padded 14px left and 0 right, search box inset a further 14px | File list padded 12px on both sides like the Explorer, search box aligned with the rows |

Every other element on every screen keeps the same box, spacing, borders, colours, grid and position. Leftover pixel differences on identical-layout screens (at most a few hundred pixels) are anti-aliasing around the masked countdown in the top bar; the same amount shows between two captures of an unchanged page.

### To do in a real browser (owner)

- [ ] Phone (or a desktop browser at about 390px wide): Configs reads top to bottom; nothing overlaps; Review & apply is reachable at the bottom.
- [ ] Make an edit: the draft bar appears along the bottom edge with "Pending draft", the file name, Discard and Review & apply all visible, on a phone and on a desktop.
- [ ] Commands, Triggers, Backups and Wiki look as they did before M17a on a desktop.

## M17b — Layout polish (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| Whole regression set | `tools/check/run.sh` | pass (`ALL CHECKS PASSED`) |
| Web runtime | `web-validation-runtime.cjs` (jsdom) | 156 pass |
| Browser acceptance with the M17b checks | `web-browser-acceptance.cjs` | 118 pass (103 after M17a, plus 15 new: static top bar and fully visible tabs on a phone in English and Vietnamese, the fade on a row that does not fit, the folded Wiki list and its button, the Wiki title on the first screen, the styled Import picker, the search box within the Explorer, 980px Configs rows, no pane shadow, translated Review change kinds, axe-core on the folded Wiki and the Import dialog at 390px) |
| M15 and M16 browser acceptance | `web-m15-acceptance.cjs`, `web-m16-acceptance.cjs` | 176 and 17 pass, unchanged |
| The new checks catch the old behaviour | `web-browser-acceptance.cjs` against the M17a web files | the top-bar and tab checks fail (Backups and Wiki cut off in English, Wiki in Vietnamese), then the run stops at the missing tab-row code |
| Layout change is limited to the fixes | `web-layout-snapshot.cjs`, M17a against M17b, 88 screens | differences are the removed pane shadow, the search box width, the 980px Configs rows, the phone top bar and tabs, the Configs bar margin on a narrow screen, the Wiki list on a narrow screen and the viewer's read-only Configs (mock fix) |

The sweep (findings F1–F10 in the scope) covered Review & apply, the apply confirmation, the console wait, Import, empty and error lists, the session banners, the expired-session gate, the retry countdown and the viewer screens at 390 and 1440px in English and at 390px in Vietnamese. Validation errors in Review could not be reached on the mock.

### To do in a real browser (owner)

- [ ] Phone: the top bar scrolls away; all five tabs are visible; the Wiki opens on the page title, "Pages" opens and folds the list.
- [ ] Import on a phone and a desktop: the file button and the choices match the rest of the page.
- [ ] Review in Vietnamese: the change kind reads `thêm` / `sửa` / `xoá`.
- [ ] A Review with validation errors (not reachable on the mock) reads well at 390px.

## M17c — Wiki reference, generated at run time (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| Whole regression set | `tools/check/run.sh` (now with `M17ReferenceCheck`) | pass (`ALL CHECKS PASSED`) |
| Every entry documents itself; every example is valid; catalogue equals registries; the route | `M17ReferenceCheck` | 99 pass: 40 entries with name, sentence and example; every registry key in Vietnamese; their 40 examples and the 12 examples-page blocks (6 per language) load through `DraftValidator` with no problem; five sections in registry order with VeloAuth's entries while it is absent; privileged levels from `DraftInspector`; `GET /api/reference` refuses no session (401), no browse permission (403), a POST and a forged Host, and answers its ETag with 304 |
| Index and language files | `M13I18nWikiCheck` | 324 pass: no page planned, each generated page names a known kind, every new key in both languages and used |
| Rendering from the exported catalogue | `web-validation-runtime.cjs` (jsdom) | 170 pass: one entry and one valid anchor per catalogue item, examples, groups, the Needs note, a parameterised placeholder; an unknown or inherited kind falls back to Markdown |
| The pages in a browser | `web-browser-acceptance.cjs` | 130 pass: every generated page, anchors, the Needs VeloAuth note, a search hit opening its entry, Vietnamese text, axe-core on a generated page, the event card and type picker links |
| M15 and M16 browser acceptance | `web-m15-acceptance.cjs`, `web-m16-acceptance.cjs` | 176 and 17 pass, unchanged |

The browser checks run on the dev mock, which serves `tools/check/fixtures/reference-catalog.json`, the real catalogue exported by `M17ReferenceCheck`.

### To do on a real proxy (owner)

- [ ] With VeloAuth installed, *A player logs in* and *auth_method* show no Needs note; without it they say "Needs VeloAuth: Not installed".
- [ ] The five Reference pages list what `/velocityconduit editor` offers; each example pasted into a file loads without a warning.
- [ ] In Vietnamese, the Reference pages read in Vietnamese apart from ids, field keys and examples.
- [ ] An event card's "In the Wiki" link and the action type picker's link open the right entry.

## M17d — Documents and tooling (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| The 13 checks `run.sh` had been missing | `M10iCheck`, `M13GateBCheck`, `M13F2Check`, `M13F3Check`, `M13F4Check`, `M13F4StepCheck`, `M13F4SubCheck`, `M13F4WebCheck`, `M13F5Check`, `M13F6Check`, `M13F7Check`, `M13F8Check`, `M13F9Check` | all pass on the M17c code (36, 28, 68, 113, 30, 24, 30, 9, 94, 112, 65, 18, 31) |
| The CI job, rehearsed | the workflow's commands on a fresh clone with an empty temporary folder, `VC_REQUIRE_NODE_CHECKS=1` and the pinned Node tools | pass (`ALL CHECKS PASSED`): all 71 Java checks, jsdom 170, browser 130 / 176 / 17, runtime on both Adventure versions. The first attempts stopped at the Adventure download (HTTP 429 from Maven Central's CDN through this container's egress); the download now shares one connection and retries, and passed |
| The guards | a stray `ZzDummyCheck.java`; a Node check that prints SKIP with `VC_REQUIRE_NODE_CHECKS=1` | the run refuses to start ("ZzDummyCheck is not in the check list"); the skip fails the run, and passes without the flag |
| `run.ps1` | not run: no PowerShell in this container | to do on Windows |
| The first run on GitHub (PR #87) | the **Checks** workflow | failed at step 1: the cache step ran `mvn -DskipTests package`, which never fetches `maven-clean-plugin`, and `run.sh` builds offline with `clean package`. The rehearsal had missed it because this container's Maven repository already held the plugin. Reproduced with an empty local repository; the cache step now runs `mvn clean package`, after which the offline build and the classpath step pass from an empty repository |

### To do (owner)

- [ ] Run `tools/check/run.ps1` on Windows once: it now holds the same list as `run.sh`, refuses a check file missing from it, and retries the Adventure downloads.
- [ ] See the **Checks** workflow run on GitHub: it starts on the first pull request or push to `main` that contains it (GitHub offers the manual start only once the workflow is on the default branch).

## M17F.1 — command and trigger extensions (2026-11-10, planned `1.2.0-beta.8`)

The first three parts (variables, command triggers, backend status) were built first; the actions, conditions, placeholders, the `kicked` event and the `server` command type followed the same day.

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| Actions, conditions, placeholders, `kicked`, `server` | `M17FCheck` | 96 pass in all (50 new): `connect` with a recording player and fake connection requests (success, already there, unknown server, refused with the server's reason, unreachable, cancelled by a plugin, placeholders, no player, bad names); what `tablist`, `clear_title` and `kick` send; `kick` privileged, `connect` and `tablist` not; player-only actions refused in proxy-wide triggers; `time` against a fixed clock (end excluded, past midnight, days, its own time zone, bad forms), `chance` against a fixed draw, both in proxy-wide triggers too; `client_version` by protocol (1.20.4 vs 1.20.5, ranges, unknown and bare versions refused); `run_count` against a real store; `%time%`, `%date%`, `%datetime:%` styles, `%random:%` ranges and `%player_locale%`; a real `KickedFromServerEvent` through the `TriggerListener`; a loaded `server` command telling a player who is already there, in Vietnamese |
| Variables, command event, backend status | `M17FCheck` | the first 46: the variable rules and limits; `state.json` keeps variables through every path that rebuilds a player's record and across a restart, and forgets them with the player; `set_var` (including a failure outcome), `var` and `%var:%` against a real store; command triggers loaded from YAML and run through the real `TriggerManager` and `TriggerListener` with real `CommandExecuteEvent`s: unsigned and signed-without-arguments commands are stopped, signed-with-arguments commands run with one console note, the plugin's own command is never stopped, a command another plugin denied starts nothing; `server-status` settings; the status placeholders and `server_up` for players and proxy-wide triggers |
| Documented, translated, examples valid | `M17ReferenceCheck` (146), `M13I18nWikiCheck` (344) | pass, including the six new Worked examples |
| Vocabulary goldens | `M6Check`, `M8cCheck`, `M11cCheck`, `M13F4Check`, `M13F5Check`, `M13F6Check`, `M13F7Check`, `M16cCheck` | pass, updated for every new action, event, field, condition and placeholder. `M13F5Check` also caught the runtime enum listing `command` in a different order from the registry; the enum now follows the registry |
| Whole regression set | `tools/check/run.sh` with `VC_REQUIRE_NODE_CHECKS=1` | pass (`ALL CHECKS PASSED`), runtime on Adventure 4.26.1 and 5.2.0 |

### To do on a real proxy (owner)

- [ ] `on: command` with `cancel: true`: `/spawn` is stopped on a 1.20+ client; `/msg Alex hi` is not stopped, the player stays connected, the console notes it once.
- [ ] `set_var` / `%var:%` survive a proxy restart.
- [ ] `integrations.server-status: 10s`: stop a backend; `%proxy_server_status:<it>%` turns offline and `server_up` false within one interval.
- [ ] `/lobby` (`type: server`) and a `connect` action: to a running server, to the server the player is on, to a stopped server (the player reads why; `on_failure` runs).
- [ ] `tablist` header and footer on a 1.20+ client; `clear: true` removes them; `clear_title` removes a long title.
- [ ] `kick`: saving a draft with it asks for the privileged permission and the console confirmation; the player sees the message.
- [ ] `on: kicked`: kick a player from a backend (`/kick` on the backend); `%kicked_from%` and `%kick_reason%` are right and Velocity still moves or disconnects them as before.
- [ ] `client_version` and `%player_locale%` with a 1.20.4 and a 1.21 client, one of them in Vietnamese.

## M17F.2 — command and trigger extensions, second wave (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| Arguments, resource packs, transfer, server events, conditions, placeholders, alias | `M17FCheck` | 128 pass in all (32 new): `%command_args%` only with `arguments: true`, through real `CommandExecuteEvent`s; real `PlayerResourcePackStatusEvent`s (accepting runs nothing, `pack_status` filters, Velocity's statuses mapped); real `ServerRegisteredEvent` / `ServerUnregisteredEvent` through their own listener, broadcasting through a fake proxy, `proxy_conditions` applied, never run by the clock; the pack offer through a recording builder (required, hash, prompt, stable id) and its load rules; `transfer` with a 1.20.5 and a 1.20.4 client, port and host rules; `transfer` privileged, `resource_pack` privileged only when required, on real drafts; `locale`, `client_brand`, `server_online` (player and proxy-wide) and their load errors; `%run_count:%` against a real store, `%proxy_uptime%` against a fixed clock; the `alias` type loaded, sent to the backend or kept on the proxy, loops refused |
| Documented, translated, examples valid | `M17ReferenceCheck`, `M13I18nWikiCheck` | pass |
| Vocabulary goldens | `M6Check`, `M8cCheck`, `M11cCheck`, `M13F4Check`, `M13F5Check`, `M13F6Check`, `M13F7Check`, `M16cCheck` | pass, updated for every new entry |
| Whole regression set | `tools/check/run.sh` with `VC_REQUIRE_NODE_CHECKS=1` | pass (`ALL CHECKS PASSED`) |

Not built: `book`, which the scope makes depend on a real-proxy test of `openBook`.

### To do on a real proxy (owner)

- [ ] `resource_pack` on a 1.20+ client: optional pack accepted and declined, a required pack (declining disconnects), a wrong hash; `on: resource_pack` with `pack_status: [declined, failed]`; saving a required pack asks for the privileged confirmation.
- [ ] `transfer` to a server with `accepts-transfers=true` from a 1.21 client; a 1.20.4 client gets the failure; saving it asks for the privileged confirmation.
- [ ] `server_registered` / `server_unregistered` with a plugin that adds and removes servers at run time.
- [ ] An `alias` to a backend command (`/home` of a backend plugin) and to a proxy command (`/server`).
- [ ] `client_brand` with Fabric and vanilla; `locale` with a Vietnamese client; `%command_args%` with a real command.
- [ ] `book`: does `openBook` show a book through Velocity on a 1.20+ client? If yes, the action can be added.

## M17F.3 — command and trigger extensions, third wave (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| `run_random`, `last_seen`, `locale_change` | `M17FCheck` | 140 pass in all (12 new): the weighted draw (6/3/1 and equal weights), the load rules (one trigger, wrong weight count, weight 0, a repeated trigger, a missing target), a draw through a real `TriggerManager` starting only the picked chain trigger; `last_seen` against a fixed clock with a previous visit 8 days and 10 minutes ago and a first visit, the previous time kept on join and forgotten on leave; real `PlayerSettingsChangedEvent`s: the first report and a repeat run nothing, a new language runs the trigger with `%previous_locale%`, a new visit starts over |
| Documented, translated, examples valid; goldens | `M17ReferenceCheck`, `M13I18nWikiCheck`, `M11cCheck`, `M13F5Check`, `M13F6Check`, `M13F7Check` | pass |
| Whole regression set | `tools/check/run.sh` with `VC_REQUIRE_NODE_CHECKS=1` | pass (`ALL CHECKS PASSED`) |

### To do on a real proxy (owner)

- [ ] Change the client's language in the options menu: `on: locale_change` runs once; changing the view distance runs nothing.
- [ ] A player who was away for more than the `last_seen` duration gets the welcome-back trigger; one who left a minute ago does not.
- [ ] `run_random` with three chain triggers over several runs: each of them comes up, roughly as weighted.

## M17g — "When it runs" (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| Values per event, groups, the wrong-event warning | `M17GCheck` | 17 pass |
| The step in a browser | `web-browser-acceptance.cjs` | 159 pass (29 new; 8 for the owner's follow-up R1–R5 in section 7 of the scope, the Review-from-Wiki check fails without its fix): chips and the folded list, search, groups, hidden locked events, notes, × on a chip, values, event settings under the chip, "e.g. 3", 390px, axe-core with the list open (a contrast problem of the chosen row was found and fixed) |
| M15 and M16 browser acceptance | `web-m15-acceptance.cjs`, `web-m16-acceptance.cjs` | 176 and 17 pass (two selectors follow the folded list) |
| Whole regression set | `tools/check/run.sh` with `VC_REQUIRE_NODE_CHECKS=1` | pass (`ALL CHECKS PASSED`) |

### To do in a real browser (owner)

See section 5 of [the M17g scope](M17G_WHEN_IT_RUNS_SCOPE.md): an existing trigger folds to one row; "kick" finds the kicked event; a `schedule` trigger hides the player events behind one note; a `command` trigger shows `commands` / `cancel` and its values under the chip; `%kick_reason%` in a `join` trigger is warned; a phone fits.

## M17h — placeholders and values (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| Nine proxy placeholders documented, translated, with valid examples | `M17ReferenceCheck` | 194 pass |
| Every value of the action slots documented (sentence, example, translation); event values equal what events declare; no value named like a placeholder; the catalogue lists them | `M17ReferenceCheck` (new section) | pass |
| The Placeholders page lists the new placeholders, the three value groups and command parameters; an event value names its event; an event lists its values | `web-browser-acceptance.cjs` | 162 pass |
| Whole regression set | `tools/check/run.sh` with `VC_REQUIRE_NODE_CHECKS=1` | pass (`ALL CHECKS PASSED`) |

### To do on a real proxy (owner)

- [ ] `%proxy_max_players%`, `%proxy_version%`, `%proxy_servers%`, `%proxy_default_server%` match `velocity.toml`.
- [ ] `%proxy_online_mode%` with a premium and an offline player; `%proxy_view_distance%` / `%proxy_main_hand%` / `%proxy_chat_mode%` follow the client's options; `%proxy_mods%` with a Forge client.
- [ ] The Wiki's Placeholders page in Vietnamese reads in Vietnamese.

## M17i — login sources and Velocity events (2026-11-10)

### Automated (development container)

| Part | Check | Result |
|---|---|---|
| Console login command, online-mode-auth, once per visit, server_connect with real `ServerPreConnectEvent`s, brand_received, proxy_start / reload / shutdown with real events | `M17ICheck` | 16 pass |
| Integration marking now shown with the proxy integration (auth_success and auth_method are core) | `M10hCheck`, `M16cCheck`, `M16DependencyCheck`, `M16VocabularyCheck`, `M17ReferenceCheck` | pass |
| New events documented, translated, examples valid; vocabulary goldens | `M17ReferenceCheck`, `M13I18nWikiCheck`, `M13F5Check`, `M17FCheck`, `M17GCheck` | pass |
| Whole regression set | `tools/check/run.sh` with `VC_REQUIRE_NODE_CHECKS=1` | pass (`ALL CHECKS PASSED`) |

### To do on a real proxy (owner)

See section 4 of [the M17i scope](M17I_VELOCITY_EVENTS_SCOPE.md).

