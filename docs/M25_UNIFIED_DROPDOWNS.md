# M25 — One Kind of Dropdown

**Status:** Implemented 2026-11-23.
**Milestone:** M25, following M24.
**Primary outcome:** Every dropdown in Weditor looks and opens the same way, and reads as part of the same design as the rest of the page.

## 1. Why

Two kinds of dropdown sat side by side:

- **Native `<select>`**, with the browser's arrow and the operating system's menu: the language picker, the Configs fields, the trigger condition rows (type, value, mode, how conditions combine), and the Export and Import dialogs.
- **The page's own control** (`decorateSelect`) in the editors.

They also had different backgrounds: `#1d2530` for the native ones and `#0d1117` for the decorated ones, which match the inputs. The decorated control's arrow was a small "▾" glyph, unlike the stroke chevrons used everywhere else. Its menu marked the chosen option only with a faint tint.

## 2. Changes

- **Every `<select>` is decorated.** `watchSelects()` (core.js, started from `main.js`) decorates the selects already on the page. A `MutationObserver` then decorates each new select as it appears, so a future screen needs no `decorateSelect` call of its own. Selects that are deliberately hidden (`aria-hidden="true"`, `.visually-hidden`, such as `#trigger-scope`) are left alone.
- **Layout kept.** When a select sits in a flex row, as in a condition row, its wrapper takes the select's `flex` value, so it keeps the width it had.
- **State followed.** A `MutationObserver` on each select's `disabled` and `aria-invalid` keeps the trigger in step, for example when Configs locks while a draft is open.
- **Chevron.** The arrow is the shared stroke chevron. It points down, turns up while the menu is open, and takes the accent colour.
- **Chosen option.** In the menu, the chosen option shows a check mark at its end, in the accent text colour and bold.
- **Language picker.** It uses the same control, with the globe inside. It is as tall as the top bar's tools and shares their background. It shrinks on a phone so it stays on one row with the countdown and Sign out. When the language list arrives its options are rebuilt, and the trigger's label is re-synced and translated.

## 3. Checks

The native select stays the source of truth: it is hidden but holds the value, so `selectOption` in the browser checks works as before. One check had measured the hidden native `#locale-select` instead of the visible picker. `web-m15-acceptance.cjs` now measures `.locale-picker` to check that the picker shares a row with the countdown at 375px and 320px. Browser checks: 244 / 176 / 17 / 171. Java checks that read the page script and CSS: pass.
