# M24 — Conduit Identity and Comfort

**Status:** Implemented 2026-11-22.
**Milestone:** M24, following M23 (APCA palette and icons).
**Primary outcome:** Weditor looks like *VelocityConduit*, not a generic dark/light page, switches theme smoothly, and its light theme is easier on the eyes over a long session.

## 1. Changes

- **A second hue, "flow".** Teal (`--flow`: `#2fb3a3` dark, `#0e8a7d` light) sits beside the blue accent. A conduit carries a flow, so the colour marks the places where something runs through:
  - the brand mark, a gradient from accent to flow;
  - a thin line under the top bar that runs from accent into flow and fades out;
  - the stage rail of a command or trigger (*When it runs → What it does → After it runs*), a gradient from accent to flow instead of grey.
- **Background motif.** A staggered dot grid sits behind the page: every other row is shifted by half a cell, and the dots alternate between accent and flow. It is strongest in the lower right corner and fades out before it reaches text (`body::after`; strength `--dots-alpha`, .42 dark, .30 light). It sits below everything, cannot be clicked, and is hidden below 820px and in print. A first version drew faint pipes there; the owner preferred the dots.
- **Theme switch animation.** Where the browser supports the View Transitions API, the new theme grows as a circle from the theme button (`setTheme(theme, origin)` sets `--vt-x`, `--vt-y` and `--vt-r`; keyframes `vc-theme-reveal`). Without the API, colours fade for 0.3s. With reduced motion the switch is instant.
- **Softer light theme.** There is no pure white surface any more. The page is `#eceff3`, panels `#f7f8fa`, then `#eff2f5` and `#e4e8ed`, which lowers the overall brightness. The APCA audit from M23 still finds every text at Lc ≥ 60 in both themes.
- **Backup timeline alignment.** The nodes were 15px wide (an odd width), so their centre sat half a pixel off the 2px line. They also had a halo ring in the page colour, which showed as a lighter ring on a selected row and made that node look larger and off the line. The nodes are now 16px and have no ring, and every node centre is on the line (x 38 in the measured replica, selected and pinned included).

## 2. Checks

The mock server now serves a file's version history, so the Backups timeline is in the browser checks for the first time. A new check measures that every dot is the same size and centred on the line, with the current, plain, selected and pinned dots in both themes. Run against the old CSS, it reports the half-pixel offset and the halo. The browser checks pass, 244 in `web-browser-acceptance.cjs` and 176 / 17 / 171 in the others; the theme test reads the new light page token. The Java checks that read the page script and CSS pass. The animated switch was also tried without reduced motion: it ends in the right theme, with no page error.
