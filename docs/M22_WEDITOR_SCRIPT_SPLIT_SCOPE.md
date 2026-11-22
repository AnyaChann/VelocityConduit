# M22 — Weditor Page Script Split: Scope

**Status:** Drafted and implemented 2026-11-22.
**Milestone:** M22, following M21 (light theme).
**Primary outcome:** Weditor's page script is no longer one 11,885-line `app.js` but twenty files under `src/main/resources/web/js/`, each holding one part of the page, with no change in behaviour.

## 1. Why

`app.js` had grown to 11,885 lines and 523 functions. Finding the code for one screen meant searching the whole file, every change touched the same file, and M17 and M19 both listed "split app.js" as a future task. The file was already ordered by feature (section comments such as `// ---- M13b: built-in offline Wiki ----`), so it could be cut along those lines.

## 2. Decisions

1. **Plain scripts, no build step.** Each file is a classic script that starts with `"use strict"`, and `index.html` loads them in order with one `<script src="/js/<name>.js">` tag each. Top-level functions and variables stay global, as they were in `app.js`, so no call site changes. The CSP (`script-src 'self'`) allows several same-origin files; there is still no inline script and no bundler.
2. **`index.html` is the one place that lists the files and their order.** `WebServer` serves any `/js/<lower-case name>.js` that exists in the jar (pattern `SCRIPT_PATH`; no other name, no traversal), and the checks read the order from `index.html` (`tools/check/WebSources.java`, `web-validation-runtime.cjs`).
3. **Split by feature, not into "UI" and "logic" halves.** Most of the page is DOM building tied to one screen, so two halves would each still be thousands of lines. Instead, the shared processing (state, translations, the API client, formatters) is `core.js`, loaded first, and every screen has its own file.
4. **A pure move.** Statements were moved whole, comments with the function below them, in their original order inside each file. The one exception: the first of two `formatBytes` declarations was deleted. It was dead code, since the second declaration (the translated one) has always replaced it.

## 3. The files (load order)

| File | Lines | Holds |
|---|---:|---|
| `core.js` | ~880 | Page state, `el()`, translations (`t`, `tn`, server texts), the theme, form field controls, the API client and draft revisions, shared formatters |
| `layout.js` | ~100 | show/hide, reduced motion, compact layout, detail scrolling, back-to-top, banner offsets |
| `session.js` | ~480 | Activity heartbeat, retry when the server is unreachable, the session countdown, expiry warnings, reconnect and sign-in forms |
| `transfer.js` | ~370 | Export and import (M15a, M15b) |
| `workspace.js` | ~720 | Tabs of the same browser, unsaved-input recovery, the saved workspace route (M15c) |
| `shell.js` | ~555 | Toasts and errors, validation marks, boot, session loading, the gate, the top bar session, loading the list |
| `explorer.js` | ~710 | The Explorer: icons, folding, width and resizer, the tree, breadcrumb, selection |
| `detail.js` | ~435 | Loading a definition, `renderDetail`, the Enable switch |
| `flow.js` | ~650 | The flow rail (stages) and the chain map |
| `editors.js` | ~955 | Steps and subcommands, action lists and slots, the command form, the action form |
| `validation.js` | ~270 | Server validation on the page: field marks, locations, toasts |
| `preview.js` | ~690 | Action timelines and cards, the dependency tree, Minecraft text rendering |
| `review.js` | ~685 | The draft bar, the Review & apply panel, line diffs, confirmation, unsaved-input guards |
| `wiki.js` | ~805 | The Wiki and the generated reference pages |
| `configs.js` | ~690 | The Configs tab |
| `history.js` | ~105 | Recent runs (M20b) |
| `backups.js` | ~890 | The backup browser and restore |
| `dialogs.js` | ~335 | Help, file create / rename / delete, the Add dialog |
| `trigger-settings.js` | ~1,395 | The trigger settings editor: events, conditions, limits, the event picker |
| `main.js` | ~160 | `bind()` and the `DOMContentLoaded` start-up |

## 4. The one rule a split adds

Code that **runs while the page loads** may only use names declared in its own file or in a file loaded before it. This covers a top-level `var` initialiser, or a top-level statement such as `state.explorerWidth = readExplorerWidth()`. A function body is not affected: it runs later, after every file has loaded, so it can call anything. When the split was made, a script built on the `acorn` parser checked every top-level statement against this rule. No statement broke it. The same script proved the files, joined in source order, rebuild the old `app.js` byte for byte, except the dead `formatBytes`.

A future break of the rule shows up as a `ReferenceError` while the page loads. The browser checks (`web-browser-acceptance.cjs` and the M15/M16 ones) record page errors and fail on them. In practice: put new code in the file of the screen it belongs to, put shared helpers that run at load time in `core.js`, and leave start-up in `main.js`.

## 5. What changed besides the move

- `index.html`: twenty script tags in place of `/app.js`.
- `WebServer`: serves `/js/<name>.js` (pattern `SCRIPT_PATH`) and no longer serves `/app.js`. The mock server serves the same paths.
- Checks: `WebSources.java` (new helper) gives the checks the script paths and the joined script, in `index.html` order. `M10bCheck`, `M10cCheck` and `M10eCheck` fetch every file from the running server. `M10hCheck` checks the cache headers of `/js/core.js` and `/js/main.js`, and that `/app.js` and other names are 404. `M13ConfigsCheck`, `M13F2Check`, `M13F9Check` and `M13I18nWikiCheck` read the joined script. `web-validation-runtime.cjs` evaluates the files in order in jsdom.

## 6. Acceptance

The browser checks pass with the same counts as before the split: `web-browser-acceptance.cjs` 242, `web-m15-acceptance.cjs` 176, `web-m16-acceptance.cjs` 17 and `web-validation-runtime.cjs` 171. Every Java check passes as well (M15a/M15b excepted on Windows, environment only).
