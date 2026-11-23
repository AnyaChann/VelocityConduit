# M23 — APCA-Measured Palette and Action Icons

**Status:** Implemented 2026-11-22.
**Milestone:** M23, following M22 (script split).
**Primary outcome:** Weditor's text reads clearly in both themes. The text colours were measured with APCA and tuned to fixed targets. The action buttons that had only a word now carry an icon.

## 1. Why APCA

WCAG 2's contrast ratio overstates the contrast of dark colour pairs, which are exactly the pairs of a dark theme. It also asks the same 4.5:1 of 11px text as of 16px text. The owner reported that both themes looked washed out, even though every pair already passed WCAG 2 AA (axe-core). APCA, the candidate contrast method for WCAG 3, is polarity-aware and asks more of small text. It was used to measure the palette (`apca-w3` 0.1.9).

## 2. Targets (APCA "Bronze" levels)

| Text | Target |
|---|---|
| Main text | Lc ≥ 75 |
| Secondary text people read: labels, hints, metadata, badges, coloured text | Lc ≥ 60 |
| Placeholders and disabled text | Lc ≥ 30 |
| Smallest text size | 11px (9–10.5px text raised; fixed-size glyphs inside a circle, such as step numbers, are icons and keep their size) |

Each colour was checked on the darkest backgrounds it actually sits on in the dark theme: page, panel, badge and selected row. In the light theme, the checks used white, `#f6f8fa` and `#eaeef2`.

## 3. Method

1. **Audit.** A Playwright script read every visible text element (about 800 per theme) on seven screens in both themes: command form, sequence, trigger with Recent runs, review panel, Wiki, Configs and Backups. For each element it took the colour after `opacity`, the background after blending translucent layers, and the size and weight, then grouped identical pairs. Screen-reader-only text was excluded.
2. **Before.** Dark had 66 colour/size groups below Lc 60. Light had none, apart from disabled buttons below Lc 30.
3. **Solve.** For each token, a solver kept the hue and saturation and moved only the lightness until the target was met on every background the token is used on.
4. **After.** Every text group in both themes is at Lc ≥ 60, and placeholders and disabled text are at Lc ≥ 30.

## 4. What changed

- **Text has its own colour tokens.** `--accent-fg`, `--ok-fg`, `--warn-fg` and `--off-fg` now carry text, so a colour can be a readable text colour and a button fill at the same time. All 53 `color: var(--accent|ok|warn|off)` uses moved to them.
- **Dark theme:** `--muted` `#bec5cf`, `--faint` `#b6bec8`, `--accent-fg` `#94bffe`, `--ok-fg` `#73cf80`, `--warn-fg` `#e3b553`, `--danger-text` `#ffa59f`, `--orange` `#f5ac79`. Primary buttons are now white on `#2f6bd6` (Lc 80; dark text on the old light blue was Lc 56), and danger fills are `#da3633`. Text and icons on an accent fill use `--on-accent`. The brand mark and the chain map's "this trigger" tag had used `--bg` there.
- **Light theme:** `--ok-fg` `#176e30`, `--warn-fg` `#835800`, purple `#7138db`, orange `#a34200` and pin `#835800`, all at Lc ≥ 70.
- **Disabled buttons:** opacity .4 → .55, Lc ≥ 30.
- **Fix found on the way:** the phone's bottom bar height was published as `offsetHeight`, which rounds. A 57.5px bar left a half-pixel gap above the draft bar. It now uses `getBoundingClientRect().height`.

## 5. Icons on action buttons

An inventory of every visible clickable element (97 with text and no icon) set out which ones are actions. Those got an icon from the shared stroke set (`explorerActionIcon`, four icons added: refresh, play, check, book), through `withIcon(button, name)` in `core.js`. The text moves into a `.btn-label` span, and `setButtonLabel` changes it later without dropping the icon.

| Button | Icon |
|---|---|
| Add step / Add subcommand / Add action | plus (check while editing: "Save …") |
| Refresh (Recent runs, Configs) | refresh |
| Test (conditions) | play |
| Close (review) | close |
| Confirm & apply, Configs Review & apply | check, review |
| In the Wiki | book |
| Backups: Commands / Triggers | the rail's command / trigger icons |

Some clickable elements stay text-only on purpose: Explorer rows, Wiki navigation, links inside articles, stage headers and `summary` toggles (which have their disclosure marker). Their place and shape already say what they do, and an icon on each would add noise.

## 6. Checks

axe-core passes in both themes (WCAG 2 AA is still met). The browser checks pass with unchanged counts: 242 / 176 / 17 / 171. The Java checks that read the page script and CSS also pass. The APCA audit is not part of the regression suite yet, because it needs the `apca-w3` package, which CI does not install.
