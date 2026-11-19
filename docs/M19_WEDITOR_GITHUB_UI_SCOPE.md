# M19 — Weditor GitHub-Inspired UI: Scope

**Status:** Drafted 2026-11-19, proposed for review. All decisions in section 8 taken the same day. **M19a, M19b and M19c implemented 2026-11-19** (left icon rail navigation; Explorer chevron/breadcrumb polish; persistent draft diff panel); M19d not started. Targets `1.2.0-beta.10`, the first milestone proposed after `1.2.0-beta.9` shipped M18.
**Milestone:** M19, following M18.
**Audience:** Project owner, Tech Lead, Developer, QA.
**Primary outcome:** Weditor's navigation and its pending-draft/review flow are restructured to read like a GitHub repository and pull-request screen — a left icon rail instead of a top tab row, an Explorer tree styled like GitHub's code browser, and the draft's diff available as a persistent side panel instead of only a full-page "Review & apply" view it must navigate away to. No new YAML vocabulary, no new settings, no AI/chat assistant.

## 0. Starting point

The reference the owner attached is a GitHub Copilot Workspace screenshot: a left icon rail (Home, Pull requests, Issues, Automations, Customize), a middle session/chat column, and a right pane that live-previews the page a change affects, with a GitHub-styled browser chrome. Weditor has no chat assistant and nothing it could live-render as a web page (it edits YAML served to a Velocity proxy, not a rendered site), so M19 is scoped to the two things from that reference that translate: **icon-rail navigation** and **a persistent, live side panel next to the thing being edited** — here, the pending draft's diff, which is the closest Weditor has to "what this change produces."

## 1. Why — findings from the current code

Read from `main` at `31eb2eb`.

### 1.1 The colour palette already is GitHub's; the structure is not

`:root` in `style.css` (line ~1) already uses GitHub Dark's values verbatim: `--bg: #0d1117` (GitHub `canvas-default`), `--ok: #3fb950`, `--danger: #f85149`, `--accent: #6ea8fe`, and the diff view (`.diff-add`/`.diff-del`, lines 1110–1113) already colours added/removed lines `#7ee787`/`#ff9b95` on a tinted background — GitHub's own diff colours. M13's "Seamless layout" and M17's polish never touched colour; there is nothing to recolour. What GitHub's screens do that Weditor's don't is structural:

- GitHub puts primary navigation in a narrow icon rail at the left edge, not a horizontal tab row competing with page content for the top of the viewport.
- GitHub's code browser is a collapsible file tree with per-row type icons and a breadcrumb above it, not a flat/grouped list under a search box.
- A GitHub pull request shows its diff beside the conversation, and the "Files changed" tab is reachable without losing the PR description; Weditor's draft diff only exists behind "Review & apply" (`#review-host`), which replaces `.columns` outright (`index.html` lines 51–58; `renderReview`, `app.js` line 6645) — editing and reviewing are mutually exclusive views.

### 1.2 Current navigation is a six-item top tab row

`index.html` lines 33–39: `.tabs` holds Commands, Triggers, Configs, Backups, Wiki as flex-row buttons, styled at `style.css` line 138. M17b already found this row runs out of width on a phone (fixed at 560px by dropping icons and fading the overflow edge, `syncTabsOverflow`). Moving navigation to a left rail removes that problem at the cost of a new one: GitHub itself collapses its left sidebar below a phone width, so M19a needs its own narrow-viewport answer, not reuse of M17b's fix.

### 1.3 The Explorer is already a tree; it isn't styled like one

`renderList` (`app.js` line 3205) and the recursive `renderList(list, path, depth)` at line 10197 already build `<ul class="explorer-children">` nesting (`style.css` line 320: a 12px indent with a left rule) for chain-grouped triggers and nested action steps. There's a real tree to style — M19 doesn't need to build one, only to give it GitHub's code-browser chrome (disclosure chevrons, per-kind icons, a breadcrumb reflecting the open path).

### 1.4 The draft/review split

`#draft-panel` (`index.html` line 47) is the floating bar that appears once a draft has pending changes (fixed to the bottom edge in M17a); its "Review & apply" button swaps `.columns` for `#review-host`, which renders validation, a changes list and the exact diff (`renderReview`, `app.js` lines 6645–6718) and is closed with `hideReview` to get back to editing. There is no way to see the diff while still editing another field in the same draft.

## 2. Goals

- Primary navigation (Commands, Triggers, Configs, Backups, Wiki) moves to a left icon rail, collapsible to icons-only, consistent from 1280px down to a phone-appropriate collapsed state.
- The Explorer list reads as a GitHub-style file tree: disclosure chevrons, a type icon per row, a breadcrumb above it that reflects the open path, built on the existing `renderList`/`explorer-children` structure.
- A pending draft's diff is viewable as a persistent, collapsible right-hand panel while the Explorer/Detail columns stay interactive, built from the same data `renderReview` already fetches; the current full-page `#review-host` stays as the place that finishes an apply (validation errors, the confirm step, privileged-console warnings), reached by expanding the panel.
- Buttons, badges and the top bar read as one system modelled on GitHub Primer (`btn`/`btn-primary`, a repo-style breadcrumb replacing part of the current top bar), without changing colour tokens that already match.
- Every screen keeps the M15–M17 bar: usable from 360px to 1920px, English and Vietnamese, axe-core clean, no new horizontal scroll.

## 3. Non-goals

- **No chat or AI assistant.** The screenshot's middle chat column has no equivalent in Weditor (there is no model in the loop editing YAML) and building one is a separate initiative with its own review, far outside a UI milestone.
- **No colour redesign.** Section 1.1: the palette is already GitHub's; M19 touches layout, iconography and chrome, not `--bg`/`--accent`/`--ok`/`--danger` and friends.
- **No new YAML vocabulary, settings, or API routes.** The diff side panel is read from data `renderReview` already requests; if a new endpoint turns out to be necessary to avoid re-fetching on every keystroke, that is a decision for section 8, not an assumed goal.
- **No change to what a draft contains or how apply/validation/privileged-console confirmation works.** M19 changes where the diff is shown, not the apply pipeline (`DraftInspector`, `ManagedFileWriter`, the confirm-code flow) underneath it.
- **No splitting of `app.js` (11.3k lines).** Flagged as its own future refactor in M17's non-goals and still true here; M19 edits within the existing file structure.
- Changes to the Chat (in-game) editor (M14) — out of scope; this is Weditor (the web page) only.

## 4. Workstreams

Each part ships separately and keeps every existing check (`tools/check/run.sh` / `run.ps1`, `web-browser-acceptance.cjs`, axe-core) green; `web-layout-snapshot.cjs` (built for M17a) is the before/after gate for any rule that moves.

### M19a — Left icon rail navigation — implemented 2026-11-19

1. Replace `.tabs` (`index.html` lines 33–39) with a left rail: one icon button per section (Commands, Triggers, Configs, Backups, Wiki), active state and `aria-current`, label visible on hover/focus and at wide enough widths, icon-only once collapsed.
2. **Narrow-viewport behaviour (decision 1):** at 1280px and above the rail shows icon + label; from 821–1279px it narrows to icon-only (no label, same five items, same order); at 820px and below — the breakpoint M17b already uses for the Configs sheet — the rail folds into a fixed bottom tab bar instead of staying a vertical rail, because five destinations fit one row without a menu and this is the convention GitHub's own mobile app uses for the same five-or-fewer-items case. This is new ground M17b's horizontal-scroll-with-fade fix (built for a *row* that could overflow) doesn't answer and isn't reused here. **Interaction with the draft bar:** `#draft-panel` already docks to the bottom edge (M17a); once a bottom nav bar exists it would sit at the same edge and collide. Below 820px the draft bar docks immediately above the bottom nav bar instead of the viewport edge — stacked, not overlapping — and its height is folded into the same `--draft-bar-h`/`syncBannerOffset` mechanism (`app.js` lines 1691–1711) that already publishes the draft bar's real height as a CSS variable, extended with a `--nav-bar-h` for the new bottom bar so both can be accounted for in one offset calculation.
3. The top bar (`.topbar`, brand + language + session) loses the row the tabs used to occupy; `main`'s padding and `.columns`' top offset are recomputed once, not patched per screen.
4. Check: `web-browser-acceptance.cjs` keyboard-navigates the rail (arrow keys or tab order) and confirms `aria-current`/focus order; axe-core on the icon-only, bottom-bar and expanded states; a check that the draft bar and the bottom nav bar never overlap at 390px with both present.

**Result.** `index.html` wraps `.nav-rail` and a new `.workspace-main` (search, draft bar, Commands/Triggers/Configs/Backups/Wiki content, unchanged otherwise) in a `.workspace-body` flex row. The five buttons keep their exact classes, ids, `data-kind` and click handlers (`.tab`, `#configs-tab`, `#backups-tab`, `#help-tab`), so none of `app.js`'s existing routing, `aria-current` sync (`syncWorkspaceTabs`) or state logic changed — only their markup (each now wraps its text in a `.tab-label` span, to style it independently of the icon) and their CSS. Three tiers, desktop-first like the rest of the sheet: ≥1280px icon+label (180px rail); 821–1279px icon-only (56px rail, the label visually hidden off-screen but still in the accessible tree, plus a `title` tooltip on every item, not just Wiki as before); ≤820px a fixed bottom tab bar (icon over a small label), `.workspace-body` switching to a column layout. The selected item's cue is an inset left accent bar (the same idiom as the Explorer's own selected row), dropped in the bottom-bar tier in favour of the icon/label colour change, since there's no edge to put it on at that size.

Removed as dead code once the row could no longer overflow: `syncTabsOverflow` and its two listeners (`app.js`), the `.tabs.more-before`/`.more-after` fade masks and the 560px icon-hiding rule (`style.css`). Extended `syncBannerOffset` with `--nav-bar-h` (the rail's real height, published only while its computed `position` is `fixed`, i.e. only in the bottom-bar tier), used to: dock the draft bar above the bottom bar instead of the viewport edge (`.draft-panel { bottom: var(--nav-bar-h) }`), reserve room below the content (`.workspace-main { padding-bottom: var(--nav-bar-h) }`), and keep `#back-to-top` clear of both bars. Corrected three viewport-height magic numbers that assumed the old tabs row was still part of the stack above them: `.columns` 190px→148px, `.review` 210px→168px, `.backups-columns`'s flat 96px replaced with `var(--topbar-h)` (the only thing left above it, since the searchbar is already hidden there and the tabs row is gone). Fixed a selector that depended on `.searchbar` being a direct child of `.workspace` (`.workspace-main > .searchbar` now, both in `style.css` and in `web-browser-acceptance.cjs`).

`tools/check/web-browser-acceptance.cjs`: replaced the M17b overflow-fade assertions (selector and behaviour both gone) with checks for the new design — the draft-bar/bottom-nav-bar non-overlap, all five bottom-bar items on screen with no overlap in English and Vietnamese, and a new standalone block at a 1000px viewport covering the icon-only tier (rail width, label off-screen but present, `title` tooltip, `aria-current` after a click, keyboard tab order through all five items, axe-core). Not run in this environment — no Playwright here; the owner's regression run (`tools/check/run.ps1`) is the first real execution, including `web-layout-snapshot.cjs`'s before/after screenshots, which will show a difference on every screen since the nav moved globally (expected and not a regression by itself — M19b–M19d and a real-browser/phone pass are still outstanding for the rest of M19).

### M19b — Explorer as a GitHub-style tree — implemented 2026-11-19

1. Add a disclosure chevron and a per-kind icon (command/trigger/group/chain-step) to each Explorer row, built on the existing `renderList`/`explorer-children` nesting (section 1.3) — no change to what the tree contains or how search filters it.
2. A breadcrumb above the list reflects the open path (e.g. `Triggers / welcome-chain / step 2`), replacing or supplementing the current `#count` live-region text.
3. Keep the existing resizer (`#explorer-resizer`) and the Explorer/Detail split; this workstream restyles rows, it does not change the two-pane split.
4. Check: existing Explorer search and keyboard-navigation checks keep passing unchanged; new assertions cover the breadcrumb text at a few tree depths.

**Correction found while implementing.** Item 1's "group/chain-step" came from conflating two different functions that happen to share a name: `renderList(body)` (`app.js`, the real Explorer, `#list`) and an unrelated local `renderList(list, path, depth)` used only by the nested action-step editor inside the Detail pane, not the Explorer. The real Explorer tree is exactly folder → file → definition (`appendFolder`/`appendFile`/`listItem`); there is no "chain-step" level in it. Re-scoped to that real shape; nothing about what the tree contains changed.

**Result.** The Explorer already had most of item 1: a real chevron-and-icon tree (`appendFolder`/`appendFile`), per-kind icons for files (`explorerDefinitionIcon`, accent blue for commands/warn orange for triggers), and `explorer-children` nesting — M17/M13F built it, not this milestone. What GitHub's own chrome was missing: the disclosure indicator was two swapped Unicode glyphs ("▸"/"▾"), not an icon from the shared system. Added `chevron` to `explorerActionIcon`'s path registry (one inline-SVG path, the same registry used by the rail's own icons — see M19d for unifying the two icon systems) and a shared `explorerCaret()` builder used by both `appendFolder` and `appendFile`; CSS rotates it 90° from the toggle button's own `aria-expanded`, so the row's JS no longer re-renders a different glyph on every collapse/expand, just toggles the attribute it already set.

The breadcrumb (item 2) replaces the static, kind-less "Explorer" label in the sticky `.explorer-header` with `#explorer-breadcrumb`: kind, then any real sub-folders (a single folder matching the kind's own root is skipped — `ensureFile` always makes one, and showing "Commands / commands" would just repeat the rail section you're already on), the open file, and the selected definition, each a plain-text segment (not a link — no new navigation mechanics, matching item 1's "no change to what the tree contains"). `#count` keeps its own job (the `aria-live` match-count announcement) unchanged. Selecting a definition updates the Explorer display through the existing lightweight `markSelected()` path, not a full `renderList` rebuild (performance comment at `foldableFileKeys`), so the breadcrumb update is folded into `markSelected()` itself rather than added as a new call site — one line covers all three of its callers.

Removed the now-orphaned `ui.renderList.explorer` ("Explorer") key from both `en.yml` and `vi.yml`; `M13I18nWikiCheck`'s "no English key is unused" rule would otherwise fail the build. Ran `M13I18nWikiCheck` directly in this environment (JDK and Maven are available here, unlike Playwright): `mvn -o -q clean package`, then compiled and ran the check against `target/classes` plus the Maven dependency classpath — **366 passed, 0 failed**, including that key-coverage rule. The `.cjs` browser checks still were not run (no Playwright here); nothing in them references the old caret glyphs or the static heading text, so none are known to break, but the owner's `tools/check/run.ps1` / `run.sh` is the first real execution including those.

### M19c — Persistent draft diff panel — implemented 2026-11-19

1. A collapsible right-hand panel, shown whenever `#draft-panel` would show its bar today, rendering the same diff `renderReview` builds (`app.js` lines 6679–6708: changes list, exact diff with `.diff-add`/`.diff-del`) without leaving the Explorer/Detail columns.
2. The existing full `#review-host` page stays as where validation results, the privileged-console warning and the confirm step are reached — the panel's own "Review & apply" affordance opens it, as today's bar does; M19c does not move validation or confirmation into the side panel.
3. **Refresh rule (decision 2):** the diff shown is always `GET /api/draft/review`'s result (the same request `review()` already makes, `app.js` line 6634 — no new route), but it is only fetched while the panel is actually open, not while collapsed. A timer is rejected outright (pure polling cost for a low-traffic admin page, against the no-new-load spirit of M18's own limits work). Fetching on every draft-mutating save regardless of panel state is also rejected: each field save is already its own server round trip (the "detached draft" the panel comment at line 6568 describes), and adding a diff computation to every one of them even while the panel is collapsed charges the server for a view no one is looking at. Instead: opening the panel fetches once immediately (covers the former "on open" option with no staleness), and each subsequent draft-mutating save, while the panel stays open, triggers the same fetch again (covers "on draft save" for exactly the window where it's visible); closing the panel stops the refreshes until it's reopened. This hooks into the same place `renderDraftPanel()` is already called after a draft mutation (`app.js` line 6570 on), not a new event system.
4. Check: opening the panel while a field is focused doesn't lose the field's in-progress edit; the panel's diff matches `#review-host`'s for the same draft (shared rendering code, not a second implementation); a check that collapsing the panel and saving a field does not fire `/api/draft/review`, and reopening it does.

**Found while implementing (corrects a premise of decision 2).** `restoreValidationMarks()` (`app.js`) already called `GET /api/draft/review` on its own, before M19c existed — it reapplies field marks whenever the detail form of the definition that owns the open draft redraws, independent of Review. Decision 2's framing ("each field save is already its own server round trip... adding a diff computation to every one of them... charges the server for a view no one is looking at") was written as if the only existing caller were `review()`; this endpoint was already being hit opportunistically. It doesn't change the panel's own design — still on-open and on-save-while-open, never while collapsed, never on a timer — only the claim that no other caller existed. Noted here rather than silently left wrong.

**Result.** `renderReviewHead(review)` and `renderReviewDiff(review)` were extracted from `renderReview` (`app.js`) — same DOM, same order, used by both the full page and the new panel, so check 4's "not a second implementation" is structural, not just a promise. The panel (`#draft-diff-panel`, `index.html`) is a fixed right-edge drawer, not a third grid column: it overlaps the right side of `.columns` rather than resizing the Explorer or Detail, so opening it never reflows either pane and never touches `#detail`'s own DOM, which is what keeps an in-progress field edit intact (check 4, first part) without any special-casing — it falls out of not touching that subtree at all. Hidden via `transform: translateX(100%)` + `visibility: hidden` with a transition (not the shared `.hidden`/`display:none !important` rule, which can't be transitioned), so it slides rather than pops; its `bottom` offset adds `--draft-bar-h` and (on a phone) `--nav-bar-h` so neither the status bar nor the M19a bottom nav bar ever covers its footer.

Reached from a third button in the draft bar ("View diff" / "Hide diff", `aria-expanded`/`aria-controls`) that sits beside the unchanged Discard and Review & apply buttons — existing behaviour for both of those was left untouched rather than repurposing either, so no existing test or muscle memory for them changes. `state.draftDiffOpen`/`state.draftDiffSeq` are new, unpersisted (the panel starts closed on reload, like a typical drawer). `refreshDraftDiffPanel()` is a no-op whenever the panel is closed or there's no draft, and is called from exactly one place — the end of `renderDraftPanel()`, which already runs after every draft mutation (15 call sites, all server-round-trip-driven, never per keystroke) — so no new event wiring was needed to get the decision-2 cadence. Opening the full Review & apply page (`leavePanelsForReview()`) and opening Backups/Configs/Wiki (`hideColumns(true)`) both close the panel, so it's never shown alongside a screen it would visually clash with.

**Caught while wiring the static HTML:** the panel's "Review & apply" footer button was first written with an inline `onclick="review()"` attribute — the only one anywhere in `index.html`, everything else uses `addEventListener` in `app.js`. `WebServer.java`'s CSP (`script-src 'self'`, no `'unsafe-inline'`) would have silently blocked it, making the button a dead click with no console error pointing at why. Fixed to an id + `addEventListener` in `bind()`, matching every other static control.

New keys: `ui.renderDraftPanel.viewDiff`/`.hideDiff`, `ui.draftDiffPanel.title`/`.close`/`.couldNotLoad`, in both `en.yml` and `vi.yml`. Ran `M13I18nWikiCheck` again after this change: 366 passed, 0 failed. Added a standalone `web-browser-acceptance.cjs` block (desktop viewport, request-counting via `page.on('request', …)`) covering: no fetch before first open; exactly one fetch on open; the in-progress-edit-preserved check; axe-core with the panel open; the panel's changes list textually identical to the full page's; opening the full page closes the panel; no fetch while collapsed after a save; exactly one fetch on reopen; exactly one more fetch on a save while open; the close button collapses it. Not run in this environment (no Playwright here) — the owner's `tools/check/run.ps1` / `run.sh` is the first real execution.

### M19d — Chrome and iconography

1. A consistent icon set for the rail, Explorer rows and buttons — audit the existing `--ic-*` custom-property icons (`style.css`, the `:root` block after the colour tokens) against what M19a/b now need; add missing ones in the same feather-style stroke set already used, not a mixed set.
2. Buttons follow a GitHub Primer-like two-tier system (`btn` / `btn-primary`) for the existing primary actions (Review & apply, Apply, Discard, Restore) — a naming/class pass over what's already styled close to this, not new visual language.
3. Top bar: a repo-style breadcrumb (`VelocityConduit / <section>`) replacing the current static brand text once the tab row is gone (depends on M19a).

## 5. Order and release

| Step | Part | Depends on |
| --- | --- | --- |
| 1 | M19a.1–3 icon rail | nothing |
| 2 | M19d.3 breadcrumb in the top bar | step 1 |
| 3 | M19b Explorer tree styling | nothing (parallel with 1–2) |
| 4 | M19c draft diff panel | nothing structurally, but should land after step 1 so its docking position is decided against the final rail, not the old tab row |
| 5 | M19d.1–2 icon/button audit | after 1, 3, 4 so it covers every new element in one pass |

## 6. Acceptance

- `tools/check/run.sh` / `run.ps1` pass in full; `web-browser-acceptance.cjs` and axe-core cover the rail, the restyled Explorer and the diff panel at 390/820/1440/1920px, English and Vietnamese.
- Before/after `web-layout-snapshot.cjs` screenshots for every unchanged screen (Configs, Backups, Wiki body) match exactly; only Commands/Triggers Explorer, the top bar and the draft/review flow are expected to differ.
- A user can open the diff panel, keep the Explorer/Detail columns interactive, edit a different field, and see the panel's diff update per the rule decided in M19c.3 — without navigating away from the columns.
- Real-browser pass (one desktop browser, one phone) recorded by the owner, as for M15–M17.

## 7. Risks

- **Rail collapse on a phone is new ground, and stacking the draft bar above a new bottom nav bar is untested.** Mitigation: decision 1 (section 8) specifies the stacking order and reuses the existing `syncBannerOffset` height-publishing mechanism rather than a second one; M19a.4's overlap check is the guard.
- **A persistent diff panel duplicates `renderReview`'s diff code if built carelessly.** Mitigation: the panel and `#review-host` must share one diff-rendering function; M19c.4's check is the guard.
- **Breadcrumb and rail both compete for the top bar's width in Vietnamese** (longer section names). Mitigation: the Vietnamese sweep this workstream needs mirrors M17b's phone/Vietnamese pass.
- **Scope pull toward the screenshot's chat panel.** Mitigation: section 3 rules it out explicitly; anyone proposing an AI assistant for Weditor opens a new milestone, not an M19 sub-item.

## 8. Decisions

1. **Decided 2026-11-19 — rail behaviour below a phone width.** Icon-only rail from 821–1279px; at 820px and below (M17b's own Configs breakpoint) it folds into a fixed bottom tab bar, five icons, no overflow menu. The draft bar docks above the bottom nav bar rather than the viewport edge once one exists, so the two never share the bottom edge (M19a.2).
2. **Decided 2026-11-19 — diff panel refresh rule.** Reuse `GET /api/draft/review` (no new route); fetch once when the panel opens and again after each draft-mutating save while it stays open; no fetch at all while it's collapsed; no timer (M19c.3).
3. **Decided 2026-11-19 — release target.** `1.2.0-beta.10` alone: nothing else is proposed for after `1.2.0-beta.9` at the time of this draft, so there is nothing to bundle with. Revisit only if other post-beta.9 work is proposed before M19 ships.
