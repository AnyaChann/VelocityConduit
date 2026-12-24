# M36 acceptance

What [M36_WEDITOR_DETAIL_SCOPE.md](M36_WEDITOR_DETAIL_SCOPE.md) asked for, and the proof. What was built beyond it, and the
faults of 1.8.6 that were fixed, are in its section 8.

| Asked for | Proof |
|---|---|
| The mockup approved before code (M36a) | Approved by the owner on 2026-12-22, with a higher finish asked of the real page. It is in `tools/design/m36/`. |
| The type, the state and the source each appear once (M36b) | `web-browser-acceptance.cjs`, the detail page's sections. |
| One button that says what it will do (M36c) | The same script: Save, Get the console code, and disabled with the number of problems. |
| The phone: two screens, one way back (M36d) | The same script at 390 px: the list's scroll place, the browser's Back, one menu per action row, nothing wider than the screen. |
| The rest of the page (M36e) | `web-m15-acceptance.cjs` (import, export, dialogs, signing in again), `web-polish-sweep.cjs` (every width, both themes and languages), `M13I18nWikiCheck` (a name in words for every type and field). |
| A draft of each kind (decision 5) | `M13F2Check`, `M15c5Check` and the browser script. |

## Runs on 2026-12-23, on Windows

On the revision released as 1.9.0:

- `mvn package` and the 108 pure Java check programs: 6,279 checks passed, 0 failed. The runs on Adventure 5.2.0, on
  Velocity 3.3.0 and on Velocity 4.3.1 (steps 5 and 7 of `run.ps1`) were left to CI, which has to be green before the tag.
- The seven browser checks: 1,123 passed, 0 failed.

| Script | Passed |
|---|---|
| `web-browser-acceptance.cjs` | 460 |
| `web-polish-sweep.cjs` | 219 |
| `web-m15-acceptance.cjs` | 191 |
| `web-validation-runtime.cjs` | 173 |
| `wiki-site-acceptance.cjs` | 46 |
| `web-m16-acceptance.cjs` | 17 |
| `web-relay-acceptance.cjs` | 17 |

- `real-proxy-acceptance.cjs`, all nine scenarios with the 1.9.0 jar, each plugin at its newest version: 121 passed, 0
  failed.

| Scenario | Plugin | Velocity | Result |
|---|---|---|---|
| `example` | the example add-on 1.0.0 | 3.5.1 | 21 passed |
| `veloauth` | VeloAuth 1.6.4 | 4.3.1 | 20 passed |
| `luckperms` | LuckPerms 5.5.95 | 3.5.1 | 16 passed |
| `bedrock` | Floodgate 2.2.5 | 3.5.1 | 9 passed |
| `miniplaceholders` | MiniPlaceholders 3.2.0 | 3.5.1 | 9 passed |
| `maintenance` | Maintenance 5.1.1 | 4.3.1 | 12 passed |
| `limboauth` | LimboAuth 1.1.14, LimboAPI 1.2.0 | 4.4.1 | 17 passed |
| `authmevelocity` | AuthMeVelocity 4.3.0 | 3.5.1 | 6 passed |
| `libertybans` | LibertyBans 1.1.4 | 3.5.1 | 11 passed |

- The same jar on a Velocity 3.5.1, opened in Chromium at 150 % scale: signing in, the icons on all six tabs, a new
  command in a draft, and a session that ended while the Import dialog held pasted text.
- CI on Linux found what Windows could not: with a font as wide as Verdana the detail page's four tabs ran past a phone's
  screen in Vietnamese. The longest name now takes a second line there, the check tries a wide font on every machine, and
  the browser checks this touches ran again.

## Settled afterwards

- **The black strip above the page on one of the owner's screenshots** (settled for 1.9.1) was not part of the page. The
  picture is 1931 × 962 px and the page in it 1913 × 901, the size it has in the owner's other screenshots, with nothing
  cut off. The black is the rest: 61 px at the top and 18 px on the right, on just the two sides where the red circle
  drawn on the picture runs past the page, and the circle ends at the picture's edge. So the drawing tool most likely
  enlarged the picture to hold the circle. The owner has only seen the strip in that picture. The browser check now holds
  the top bar to the window's upper edge, over its whole width.

## Not proven

- The screenshots of the mockup and the built page side by side, which the scope asked for, are not in the repository.
- The scenarios drive the plugin without a person. What nobody has tried yet is in the integrations table of the
  [README](../README.md).
