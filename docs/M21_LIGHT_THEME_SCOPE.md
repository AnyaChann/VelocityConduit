# M21 — Weditor Light Theme: Scope

**Status:** Drafted and implemented 2026-11-22.
**Milestone:** M21, following M20 (`1.2.0-beta.11`).
**Primary outcome:** Weditor has a light theme next to its dark one, chosen automatically from the system or by hand, with every screen passing WCAG 2 AA in both.

## Decisions

1. **Automatic by default.** `prefers-color-scheme` decides until the person chooses; the top-bar button cycles Automatic → Light → Dark and stores an explicit choice under `vc-weditor-theme` in `localStorage` (like the language). Automatic stores nothing.
2. **GitHub Light values**, mirroring the dark theme's GitHub Dark ones. The light accent is Primer's darker blue (`#0550ae`) so links on the soft accent tint reach 4.5:1.
3. **Minecraft previews stay dark** (`--game-bg`, `--game-field-bg`, `--game-text` do not change): MiniMessage and legacy colours are designed for the game's dark chat.
4. **No build step and no inline script** (the CSP is `script-src 'self'`): the stored choice is applied as the first thing `app.js` does.

## What changed

- `style.css`: the 122 hard-coded colours outside `:root` became tokens. Translucent tints use channel tokens (`rgba(var(--accent-rgb), .14)`), so the light theme redefines the channels instead of each tint. The light values sit in two identical blocks: `@media (prefers-color-scheme: light) { :root:not([data-theme="dark"]) }` and `:root[data-theme="light"]`. The dark theme's values are unchanged.
- `app.js`: `storedTheme` / `applyTheme` / `setTheme`, the `#theme-toggle` button (label names the current and the next theme, in the active language), and the chain map's SVG strokes read the theme through `style` (SVG attributes cannot read `var()`).
- `index.html`: `color-scheme: dark light` and the button. Strings `shell.theme*` (en, vi); a Wiki paragraph on the Overview page.

## Checks

`web-browser-acceptance.cjs` (M21 block): Automatic follows a light system, the three-state cycle, storage, reload, Dark winning over a light system, the Minecraft preview staying dark, the label's language, and axe-core on a trigger (light and dark) and a Wiki page (light). Because Playwright pages prefer light, every other browser check now runs the light theme; that found three contrast issues (the diff text colour, links on a selected event chip, the integration "off" badge), fixed in the light palette. All four web checks pass locally (242 / 176 / 17 / 171).
