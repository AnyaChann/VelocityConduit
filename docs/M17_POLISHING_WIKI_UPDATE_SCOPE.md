# M17 — Polishing & Wiki Update: Scope

**Status:** Proposed on 2026-11-10; M17c revised the same day to generate the reference pages at run time from the registries. All decisions in section 8 taken on 2026-11-10. **M17a–M17d implemented on 2026-11-10** (results in [M17_ACCEPTANCE.md](M17_ACCEPTANCE.md)); the owner's real-browser and real-proxy checks are still to do.
**Milestone:** M17, following M16.
**Audience:** Project owner, Tech Lead, Developer, QA, documentation writer.
**Primary outcome:** No new features. Weditor's seamless layout stops being an experiment layered on top of the old card layout and becomes the one layout, correct on a phone and readable on a wide screen; the seven Wiki reference pages that are still **Coming later** become real pages, five of them generated at run time from the registries so they cannot fall behind the code, two written by hand in English and Vietnamese; and the project documents and check tooling say what the code does today.

## 1. Why — findings from the current code

Read from `main` at `34d5b65` (merge of the seamless-UI experiment). The Weditor findings come from running the pages against `src/main/resources/web/mock-server.js` in Chromium at 1440×900 and 390×800, on the Commands, Triggers, Configs, Backups and Wiki tabs. The Review & apply, Import, session-expired and Vietnamese screens were **not** looked at; M17b starts by covering them (section 4).

### 1.1 The seamless layout is an override block, and it broke Configs on a phone

- `style.css` ends with a block headed *Seamless layout (experiment)* (from line 2114) whose own comment says "Everything here overrides earlier rules; delete this block to return to the card layout". It is now on `main`, so the page is styled by two layouts at once: the card rules and the rules that undo them.
- The block contradicts itself: `.configs > *` is given `max-width: 980px` and, fifteen lines later, `max-width: none`; `.backups-columns` is declared three times with different margins and heights.
- **Regression.** `.config-field { grid-template-columns: minmax(0, 1fr) minmax(220px, 320px); }` (line 2173) is unconditional and comes after the phone rule at line 1635 that makes a Configs field one column. The block's own `@media (max-width: 820px)` section does not restore it. At 390px the label is squeezed into a narrow column and the control overlaps the description.
- **Regression (found while doing M17a).** The draft bar is docked with `left: 0; right: 0; transform: none`, but its entrance animation `vc-bar-in` still ends at `translate(-50%, 0)` (written for the old centred floating bar) and keeps that end state (`fill-mode: both`). Animations win over ordinary declarations, so the bar sits half its width off the left edge at every screen size: "Pending draft" and the file name are off screen, and only Discard and Review & apply show, in the middle.

### 1.2 Wide screens and phones need a second look

- **Configs on a wide screen.** With the width cap removed, a field's label is at the left edge and its control at the right edge: about 600px apart at 1440px and more on a larger monitor. Matching a control to its label needs a long eye movement.
- **Wiki on a phone.** The navigation (about twenty entries) is printed before the article, so every page opens on a screen of links.
- No console errors and no horizontal overflow were seen on the tabs listed above.

### 1.3 Seven Wiki pages are placeholders

- `docs/wiki/index.json` lists `command-types`, `action-types`, `trigger-events`, `conditions`, `chains`, `placeholders` and `examples` with `"status": "planned"`. They fill almost half of the Wiki navigation, each with a **Coming later** badge, under a group titled *Reference (coming later)*.
- M13 deferred them on purpose (`M13_BUILTIN_WIKI_CONFIGS_SCOPE.md` section on deferred content; `M13AB_I18N_WIKI.md`). Since then M13F, M14 and M16 added or reshaped vocabulary (nested steps, failure handlers, `auth_success` owned by an integration, parameterised `%proxy_…%` placeholders), so the reference is now the largest gap between what the plugin does and what it explains.
- `M13I18nWikiCheck` asserts that at least five pages are `planned` and that each reserved id is still `planned`. Filling the pages requires changing that check, not only adding content.

### 1.4 Most of the reference already exists as registry metadata

- `RegistrySet` is the single source of the vocabulary, including what integrations contribute. Each entry already carries most of what a reference page would say:

  | Registry | Has today | Missing for a reference |
  | --- | --- | --- |
  | `TriggerEventRegistry.Event` | label, description, group, note, capabilities, `requires` | example |
  | `ConditionRegistry.Leaf` | label / negated label, help, scope, value kind, default, options, `requires` | example |
  | `PlaceholderRegistry.Entry` | name, scope, description, `requires`, `parameterised` | example |
  | `ActionTypeRegistry.Type` | id, scopes, fields (key, required, help, kind, formatted) | **label and description of the type itself**, example |
  | `CommandTypeRegistry.Type` | id, fields (key, required, help, kind), capabilities | **label and description of the type itself**, example |
  | `TriggerFieldRegistry.Field` | key, `when` (the applicability expression), note, required; label, help and group as `registry.triggerField.*` texts | nothing; today the result is shown only per trigger |

- Whether an action or command is **privileged** is not registry metadata: the rule lives in the editor (`DraftInspector`). The catalogue has to take it from that one place, not restate it.
- The texts are already translated: `registry.*` keys in `lang/en.yml` and `lang/vi.yml` (documented in `RegistryText`), and they are the hover help of both editors.
- The browser never receives this as a catalogue. It arrives piecemeal with one definition (`WebViews.triggerSettings`, `commandForm`, `actionList`), so today a page cannot list "every action type" without opening a definition of each.
- The Wiki already renders one page that is not Markdown: `workflows` has `"source": "builtin-help"` in the index and is drawn from `GET /api/help`. Pages that are not Markdown contribute no text to the Wiki search (`renderWikiSearch` uses an empty string for them).

### 1.5 Documents and tooling have drifted

- `README.md` still describes M12 as "implemented for beta.5; … in QA".
- The header comment of `tools/check/run.sh` lists the checks as "M1Check .. M10hCheck"; the script itself runs through M16.
- There is no CI. The whole regression suite is run by hand (`run.ps1` / `run.sh`), and the tracker asks for it to be rerun "on the exact release commit".

## 2. Goals

- One layout. The seamless rules are merged into the rules they override, the card rules they replaced are deleted, and nothing is labelled an experiment.
- Every tab is usable from 360px to 1920px wide, in English and Vietnamese, with no horizontal scrolling and no overlapping text.
- Every page in the Wiki index is `ready`. The reference for command types, action types, trigger events, conditions and placeholders is generated from the running plugin's registries, so adding or changing a registry entry updates the Wiki with no documentation edit, in every installed language.
- README, the milestone tracker and the check scripts describe the current state.

## 3. Non-goals

- New features, new YAML vocabulary or new settings. The only new API route is the read-only `GET /api/reference` of M17c.
- A visual redesign. Colours, type, icons and the seamless structure stay; M17 fixes and consolidates.
- Splitting the large files (`app.js` 10.4k lines, `EditorCommand.java` 4.2k, `WebServer.java` 3.7k). That is a refactor with its own risk and belongs in its own milestone.
- Changes to the Chat editor's screens (M14) beyond text corrections found while writing the Wiki.
- A public documentation site. The Wiki stays offline, inside the JAR, authored in `docs/wiki`.

## 4. Workstreams

Each part ships separately and keeps every existing check green.

### M17a — One layout (CSS consolidation) — implemented 2026-11-10

1. **Fix first.** Restore the one-column Configs field below 820px. This is a one-rule fix and may ship ahead of the rest (section 8, decision 1).
2. **Fold the block in.** Move each rule of the seamless block to the rule it overrides (`main`, `.tabs`, `.searchbar`, `.columns`, `.list`, `.detail`, `.draft-panel`, `.configs*`, `.config-group`, `.backups*`, `.wiki*`, `.review`, `.help`), resolving the internal contradictions to the value that is in effect today. Merge its phone section into the existing media queries.
3. **Delete what it replaced:** card borders, radii, shadows and the floating draft bar's positioning that no longer apply; `!important` on `.configs-dock` if it is no longer needed.
4. **Proof of no change.** Screenshots of every tab at 390, 820, 1440 and 1920px before and after must match, except Configs at 390px, which is the fix.
5. **Check.** Extend `web-browser-acceptance.cjs`: at 390px and 1440px, on every tab, the document is not wider than the viewport, and at 390px a Configs field's control starts below its description.

**Result.** The block is gone; each of its rules now lives in the rule it used to override, and `--pane-line` (an alias of `--line`) is dropped. Three changes are intended, everything else keeps its exact computed layout (68 of 88 screens identical, checked with the new `tools/check/web-layout-snapshot.cjs`):

- Configs on a phone: one column again (the regression in 1.1).
- The draft bar: fully on screen, docked to the bottom edge (the second regression in 1.1). `vc-bar-in` now rises from 14px below instead of translating by -50%.
- Backups at 820px and below: the file list uses the Explorer's own padding (12px on both sides) instead of 14px left, 0 right and a further 14px inside its search box, so the search box lines up with the rows under it.

Quirks kept on purpose, because they are today's behaviour and not part of a pure consolidation; candidates for M17b: the Explorer and the detail pane still carry a drop shadow from the card layout; the Configs dock uses a -20px margin while the sheet has 14px padding below 820px (the bar is 6px wider than the screen on each side, clipped and visually symmetric); between 761 and 820px the Wiki navigation is a sticky, internally scrolling list above the article; on a phone it is static but still capped to one screen height. `M10eCheck` checked for the card layout's `min-height: 200px` on `.detail`, which the seamless layout had already replaced; it now checks for `min-height: 0`.

### M17b — Layout polish — implemented 2026-11-10

1. **Sweep the screens not yet reviewed:** Review & apply, validation errors, Import review, console-wait, session-expired and reconnect, the read-only (viewer) role, empty and error states, and all of them in Vietnamese (longer strings). Findings are added to this section before they are fixed, so the scope stays visible.
2. **Configs on wide screens.** Keep the sheet full width, cap a field row (decision 2) so label and control stay within one glance.
3. **Wiki on a phone.** The navigation becomes a collapsed "Pages" control above the article; the current page's title is visible without scrolling.
4. **Small consistency items** found in the first pass: the search box is wider than the Explorer pane it filters; the Backups tab opens on the kind last used in the editor rather than Commands.
5. **Check.** axe-core on each changed screen, as the M15 and M16 acceptance scripts already do.

**Sweep findings (2026-11-10).** Screens: Review & apply, the apply confirmation, the console wait, Import (empty, plan with a diff, review), empty and error lists, the session warning and 8-hour limit banners, the expired-session gate, the retry countdown, and the viewer's command, trigger and Configs screens; at 390 and 1440px in English and at 390px in Vietnamese, on the dev mock server. No screen makes the page wider than the window and no Vietnamese string breaks a layout. Found:

| # | Finding | Decision |
|---|---|---|
| F1 | On a phone the top bar (two rows, about 100px) stays pinned while scrolling. Before the seamless layout it scrolled away below 720px on purpose; the experiment's unconditional `position: sticky` undid that. | Fix: static again below 720px. |
| F2 | At 390px the tab row is 528px wide in a 390px window: Backups is cut to "Bac" and Wiki is off screen, with nothing showing that the row scrolls. | Fix: below 560px the tabs drop their icons and tighten, and the row fades at its edge while more tabs are hidden. |
| F3 | Import uses the browser's own file picker and selects (light "Choose File" button, small native drop-downs), unlike every other control. | Fix: style them like the other inputs and selects. |
| F4 | Review shows the change kind as the server's raw enum, `ADDED` / `CHANGED` / `REMOVED`, in every language. | Fix: translate it (`ui.renderReview.kind.*`, English and Vietnamese). |
| F5 | The search box is 560px wide and runs past the Explorer (310px) it filters into the detail pane. | Fix (M17b.4): on wide screens it spans the Explorer column exactly. |
| F6 | Mock only: `/api/configs` answers `canEdit: true` for a viewer, so the viewer's Configs looks editable on the mock. The real server sends `canEdit: false` and the page then shows its read-only banner. | Fix the mock so screens and checks show what the plugin does. |
| F7 | Backups opens on the kind of the tab you came from (Triggers after Triggers). | Keep: it follows what you were working on; listed in the first pass as a question, not a defect. |
| F8 | The Explorer and detail pane still cast the card layout's drop shadow (kept in M17a). | Fix: remove; the panes are split by a hairline. |
| F9 | Below 820px the Configs dock uses a -20px margin inside a 14px padding (6px wider than the screen on each side, clipped). | Fix: margins follow the padding. |
| F10 | Between 761 and 820px the Wiki navigation is a sticky, internally scrolling list above the article; on a phone it is capped to one screen height. | Fixed by M17b.3. |
| — | Validation errors in Review could not be reached on the mock: it refuses an action with a blank required field before it reaches the draft. | Not checked here; the owner's real-browser pass covers it. |

**Result.** F1–F6 and F8–F10 are fixed, plus M17b.2 (Configs rows at most 980px) and M17b.3:

- **Wiki on a narrow screen (820px and below):** the search box, then one button, "Pages · <open page>", that folds the page list away (`aria-expanded`, `aria-controls`). The list opens on a click and folds again when a page is chosen, so the article title is on the first screen. On a wide screen the button is hidden and the list is always shown, as before. New message `wiki.pagesToggle` (English, Vietnamese).
- **Tabs on a phone (560px and below):** no icons, tighter padding; all five tabs fit at 390px in English and Vietnamese. Narrower screens can still scroll the row, which then fades on the side that hides tabs (`syncTabsOverflow`, re-run after a language change).
- **Search box (821px and wider):** 281px, the Explorer's width, with an ellipsis in a placeholder that no longer fits; the full sentence stays in its tooltip.
- **Review:** the change kind reads `added` / `changed` / `removed` (`thêm` / `sửa` / `xoá`).

Checks: 15 more in `web-browser-acceptance.cjs` (118 in all), including axe-core on the folded Wiki and the Import dialog at 390px; each new layout check fails on the M17a code.

### M17c — Wiki reference, generated at run time — implemented 2026-11-10

Five of the seven pages are not files. The browser draws them from a catalogue the server builds from the same `RegistrySet` the parsers and editors use. Two pages stay hand-written because they explain ideas rather than list vocabulary.

| Page | Source | Content |
| --- | --- | --- |
| `command-types` | `registry` | Every command type: description, fields (required, kind, help), capabilities (subcommands, nested actions), example. A hand-written lead covers what all commands share and the reserved names `velocityconduit` / `vc`. |
| `action-types` | `registry` | Every action type: description, where it may be used, fields, whether it is privileged, example. |
| `trigger-events` | `registry` | Every event, by group: description, note, whether it runs for a player or the proxy, the settings it accepts, the integration it needs and that integration's current state, example. |
| `conditions` | `registry` | Every condition: positive and negated wording, value kind, default, options, player or proxy scope, the integration it needs, example; then the groups `all` / `any` / `not`. |
| `placeholders` | `registry` | Every placeholder: name, argument form, scope, description, the integration it needs. A hand-written lead covers the 256-character cut and empty values. |
| `chains` | `markdown` | `then` and `run_trigger`, the `chain` event, depth and retry limits, `on_failure` / `on_error`, why a link may not carry a run, reading the flow view. |
| `examples` | `markdown` | Four or five complete, copyable definitions (welcome sequence, first-join chain, scheduled broadcast, per-server switch message, an auth-gated trigger). |

1. **Fill the metadata gaps (section 1.4).**
   - Action types and command types get a label and a description (`registry.actionType.<id>.label | .description`, `registry.commandType.<id>.label | .description`), in English and Vietnamese. The editors' type pickers show the same text, so the Wiki and the pickers cannot disagree.
   - Every command type, action type, event, condition and placeholder gets one short YAML **example**, declared beside its registry entry. Examples are code, not prose: they are not translated.
   - An integration's contributions carry the same metadata, so a future integration documents itself by registering.
2. **`ReferenceCatalog` (server).** One immutable view built from the production `RegistrySet` and the integration reports: for each of the five kinds, the entries in registry order with the fields in the table above, plus `requires` and the integration's state. "Privileged" is asked of the editor's existing rule (section 1.4), so the Wiki and the apply path cannot disagree. Texts go out as the English registry text and are translated in the browser by the existing `RegistryText` mechanism, exactly as the editors do; nothing is translated twice.
3. **`GET /api/reference`.** Read-only, needs a session with the browse permission, returns the whole catalogue (it is small and changes only on restart; the response carries an `ETag`). It reads memory only: no file access, no definition content, nothing privileged. It is covered by the same Host, Origin and rate-limit rules as the other read routes and by `M10gCheck`-style tests.
4. **Wiki renderer (browser).** A third page source, `"registry"`, beside `markdown` and `builtin-help`, with a `kind` naming the catalogue section. The page is drawn with the existing Wiki elements (headings, tables, code blocks), so it looks like a written page. Each entry's heading gets the anchor `#<id>`, and the page gets the usual "On this page" list.
   - An optional lead paragraph comes from a message key (`wiki.page.<id>.lead`), for the few sentences that are not per-entry.
   - An entry whose integration is not active shows the same "Needs X: state" wording as the editors' pickers.
5. **Search.** Generated pages are searchable: the search builds each page's text from the catalogue (labels, ids, descriptions, field keys) instead of the empty string used for non-Markdown pages today, and a hit links to the entry's anchor.
6. **Links from the editors.** A type, event, condition or placeholder shown in Weditor can link to its Wiki entry (`wikiLink(label, page, id)` already supports anchors). Scope for M17: the event picker and the action type picker; the rest when it costs nothing.
7. **Hand-written pages.** `chains` and `examples` are authored in `docs/wiki/en` and `docs/wiki/vi` like the existing pages, and link to generated entries by anchor instead of repeating them.
8. **Index and shell.** All seven pages become `ready`; the *Reference (coming later)* group title loses its suffix in `en.yml` and `vi.yml`; `M13I18nWikiCheck` changes from "reserved pages are planned" to "no page is planned, and every `registry` page names a known kind". The **Coming later** badge code stays for future pages.
9. **Checks (`M17ReferenceCheck`, plus jsdom and browser checks).**
   - *Completeness:* every entry of the production registry set has a non-empty label, description and example, and every `registry.*` key it uses exists in both bundled languages. A new entry without them fails the build, which is what keeps the reference complete from now on.
   - *Examples are real:* every example is loaded through the real parser for its kind and produces no problem; an example that needs a player or an integration is validated in the matching context.
   - *Catalogue equals registry:* `ReferenceCatalog` lists exactly the ids of the registry set, in order, including integration contributions when the integration is absent.
   - *Hand-written examples:* every YAML block on `examples` loads without a problem.
   - *Rendering:* jsdom renders each generated page from a fixture catalogue; the browser acceptance script opens each page in English and Vietnamese, checks anchors and search hits, and runs axe-core.
10. **Fallbacks.** If `/api/reference` fails, the page shows the Wiki's existing "could not be loaded" state; a 401 goes through the normal sign-in-again path. A language file that lacks a new key falls back to the bundled English text, as everywhere else.

**Result.** As planned, with these choices made while building it:

- **Where the metadata lives.** Examples are a component of each record (`Type`, `Event`, `Leaf`, placeholder `Entry`), set with `.withExample(yaml)` in the registration; command and action types also got `.shown(label, description)`. The old constructors are kept, so nothing else had to change, and an integration's contributions carry their documentation with them.
- **Which vocabulary is documented.** `IntegrationManager.documentedVocabulary()`: the core plus everything the shipped integrations declare, whatever is installed. The language files are now checked against it too, which made the always-on proxy integration's six placeholders translatable (they were English in every language before).
- **Anchors** are `wikiSlug(id)`, so `first_join` is `#first-join`; Markdown pages link to generated entries that way.
- **The type picker** keeps its option values (the ids), and the line under it now names the chosen type and links to its Wiki entry; event cards link to theirs.
- **The examples are tested as written.** Every example and every YAML block of the examples page is loaded through `DraftValidator`; this caught three examples of the first draft (a leading `/` on a player command, a `chain` trigger shown without the trigger that starts it, units in a page lead).
- **Found on the way:** the Wiki's code blocks drew a box around every line (the global `code` style reached the code inside `pre`), on the existing pages as well; fixed. The jsdom check found that `"constructor"` counted as a known catalogue section (an inherited key); kinds are now looked up by own key only.
- `docs/CONFIGURATION_REFERENCE.md` points to the generated pages and lists the proxy placeholders allowed in proxy-wide triggers, which it had missed since M16.

What this deliberately gives up: generated pages cannot be read on GitHub or outside Weditor. `docs/CONFIGURATION_REFERENCE.md` remains the document for reading outside the plugin; M17c corrects it where the registries disagree with it and does not try to generate it.

### M17d — Documents and tooling — implemented 2026-11-10

1. `README.md`: correct the M12 line, add M17, remove the "deferred to a follow-up milestone" sentence when M17c lands.
2. `tools/check/run.sh` and `run.ps1`: header comments match the checks they run; add `M17ReferenceCheck`.
3. `docs/development/MILESTONES.md` and `CHANGELOG.md` entries; `docs/M17_ACCEPTANCE.md` separating automated results from real-browser checks, in the form used for M15 and M16.
4. **CI (decision 3).** A GitHub Actions workflow that runs `tools/check/run.sh` and the Node browser checks on every push to `main` and on pull requests.

**Result.**

- **`run.sh` had been running 13 fewer checks than `run.ps1`.** `M10iCheck`, `M13GateBCheck` and `M13F2Check` to `M13F9Check` were in the Windows runner only, so every "ALL CHECKS PASSED" from `run.sh` (including M17a–c's, until this step) left them out. All 13 pass on the current code. Both runners now hold the same list in the same order, and both refuse to start when a `*Check.java` is missing from it, so they cannot drift apart again.
- Both runners' header comments describe the steps they run (4: every Java check up to `M17ReferenceCheck`, 4b jsdom, 4c Chromium + axe-core, 5–6 runtime on two Adventure versions), and the Adventure 5.2.0 download shares one connection and is retried (a fresh run in this container met HTTP 429 from Maven Central's CDN several times).
- `VC_REQUIRE_NODE_CHECKS=1` turns a skipped Node check into a failure, so CI cannot pass because a tool was missing.
- **CI:** `.github/workflows/checks.yml` runs on every push to `main`, every pull request, and by hand (`workflow_dispatch`): JDK 21, Maven (cached), Node 22 with Playwright 1.63.0 + Chromium, axe-core 4.14.0 and jsdom 31.0.0 installed outside the repository, then `run.sh` with the Node checks required; the browser screenshots are kept for a week when a run fails. Read-only token, one run per branch at a time.
- `run.ps1` received the same list, guard and retry but could not be run here (no PowerShell in this container); the owner's next Windows run is its check. CI covers Linux only.
- README: the M12 line says what shipped and what is still to be documented; the status names M17 and CI.

### M17F — Command and trigger extensions

New actions, conditions, placeholders, trigger events and command types, built on the registries and documented by M17c's generated reference. Scoped separately: [M17F Command and Trigger Extensions](M17F_COMMAND_TRIGGER_EXTENSIONS_SCOPE.md). Ships in beta.8 together with M17 (decided 2026-11-10).

## 5. Order and release

| Step | Part | Size | Depends on |
| --- | --- | --- | --- |
| 1 | M17a.1 phone Configs fix | one rule | nothing |
| 2 | M17a.2–5 consolidation | one CSS file, screenshot comparison | step 1 |
| 3 | M17d.1–2, M17d.4 | small | nothing |
| 4 | M17b | medium; grows with the sweep | step 2 |
| 5a | M17c.1 metadata: type labels/descriptions and one example per entry | about 40 entries, two languages for the texts | nothing |
| 5b | M17c.2–3 `ReferenceCatalog` and `GET /api/reference` | one class, one route, checks | 5a |
| 5c | M17c.4–6 Wiki source `registry`, search, editor links | `app.js`, mock server, jsdom and browser checks | 5b |
| 5d | M17c.7–8 `chains` and `examples` (4 Markdown files), index, `M13I18nWikiCheck` | small | 5a for the links |
| 6 | M17d.3 acceptance record | small | steps 1–5 |

Steps 3 and 5a–5b do not touch the CSS and can run beside steps 2 and 4. Step 5c adds Wiki styles and should land after step 2 so it is written once, against the consolidated rules.

## 6. Acceptance

- `tools/check/run.sh` passes in full, including the changed `M13I18nWikiCheck` and the new `M17ReferenceCheck`.
- `style.css` contains no block that overrides an earlier layout wholesale and no mention of "experiment".
- Before/after screenshots at 390, 820, 1440 and 1920px are attached to the acceptance record; the only intended differences are the ones listed in M17a.1 and M17b.
- The Wiki index has no `planned` page. The five generated pages list every entry of the production registry set in English and Vietnamese; `chains` and `examples` exist in `en` and `vi`; every example, generated or hand-written, loads without a problem.
- Proof of the outcome: adding a throw-away action type to a test registry set, with its texts and example and no other change, makes it appear on `action-types` and in the Wiki search; adding it without a description or example fails `M17ReferenceCheck`.
- A real-browser pass (one desktop browser, one phone) is recorded by the owner, as for M15 and M16.

## 7. Risks

- **Consolidating CSS changes the cascade.** A rule moved earlier can lose to a rule it used to beat. Mitigation: the screenshot comparison in M17a.4 is the gate, and the move is one commit that can be reverted alone.
- **A generated page reads like a table dump.** It is only as good as the registry texts, which were written as hover help. Mitigation: M17c.1 reviews every description as a sentence a newcomer can read, adds the examples, and allows a hand-written lead per page; the two concept pages stay prose.
- **Changing a registry text changes the editors too.** That is the intent, but a text lengthened for the Wiki may not fit a hover or a picker. Mitigation: keep `help` short for the editors and put the longer sentence in `description`; the Vietnamese sweep of M17b covers the pickers.
- **A new route is new attack surface.** Mitigation: read-only, session and browse permission required, memory only, no definition content; covered by the hardening checks.
- **The mock server drifts from the real catalogue.** Mitigation: the mock serves a fixture exported from the real `ReferenceCatalog` by the check run, not a hand-written copy.
- **Vietnamese lags English.** Mitigation: the completeness check requires every key in both bundled languages; the two hand-written pages land in both languages in one change.
- **M17b is open-ended.** Mitigation: findings are listed before they are fixed, and anything that is a redesign rather than a fix is moved to a later milestone.

## 8. Decisions

1. **Decided 2026-11-10 — release.** The phone fix goes into `1.2.0-beta.7` before it is published; the rest of M17 ships as beta.8. M17a as a whole went into beta.7, because apart from its two regression fixes and the Backups alignment it changes no layout.
2. **Decided 2026-11-10 — Configs row width.** Cap a field row at about 980px while the sheet and its section rules stay full width (M17b.2).
3. **Decided 2026-11-10 — CI.** Yes: a GitHub Actions workflow runs the suite (M17d.4).
4. **Decided 2026-11-10 — the reference is generated at run time.** One page per category, one anchored section per entry, drawn from `GET /api/reference`. The alternative of generating Markdown into `docs/wiki` at build time (readable on GitHub, but a committed artifact that knows nothing about integration state or added languages) was not chosen.
5. **Decided 2026-11-10 — the seamless layout stays.** M17a folded it into the base rules.
