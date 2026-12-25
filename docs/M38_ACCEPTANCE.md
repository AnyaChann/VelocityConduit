# M38 acceptance

What [M38_PRESETS_AND_DEFAULTS_SCOPE.md](M38_PRESETS_AND_DEFAULTS_SCOPE.md) asked for, kept apart: what a script proved,
what a person tried, and what is open. Built by Claude, released as `1.10.0` on 2026-12-24.

## Proven by a script

| Asked for | Proof |
|---|---|
| On a fresh proxy, a first-join welcome from a preset, seen in game without opening a file: on a laptop, at 390 px and from chat | `real-proxy-acceptance.cjs presets`: the link from chat, the real Weditor in Chromium, three answers and Save; the next new player gets the title and the message, once. Also `web-m38-acceptance.cjs` for every screen, `M30ParityCheck` and `M38bPresetCheck` |
| A chain saved as a preset and used again does not touch the first one | `M38bPresetCheck`: `tour` is saved, then used as `tour2`; the new chain starts its own triggers |
| An upgrade from `1.9.1` leaves every file in `commands/` and `triggers/` byte for byte as it was | Velocity 3.5.1, started once with the new jar on the files `1.9.1` ships: both folders identical. `config.yaml` gained the integration switches and `config-version: 3`, nothing else |
| No default that is switched on can reach another player | `M38aDefaultsCheck` |
| A check and a real-proxy scenario for each new integration | `M38cCheck`, and the scenarios below |
| The check-up and the cooldown for commands | `M38dCheck`, `web-m38-acceptance.cjs`; since M40a the check-up is on the *Overview* page (`web-overview-acceptance.cjs`) |

### Runs on 2026-12-24, on Windows

- `mvn package`, and 371 runs of the Java check programs: all of them on Velocity's current API, on 3.3.0 and on 4.3.1,
  and the runtime checks on Adventure 5.2.0. One check failed in that run: `M30ParityCheck` still expected 22 presets, and
  there are 23. It was corrected and passed on all three versions (157 checks each).
- The browser checks: 1,422 passed, 0 failed.

| Script | Passed |
|---|---|
| `web-browser-acceptance.cjs` | 476 |
| `web-m38-acceptance.cjs`, all its runs | 251 |
| `web-polish-sweep.cjs` | 251 |
| `web-m15-acceptance.cjs` | 191 |
| `web-validation-runtime.cjs` | 173 |
| `wiki-site-acceptance.cjs` | 46 |
| `web-m16-acceptance.cjs` | 17 |
| `web-relay-acceptance.cjs` | 17 |

- `real-proxy-acceptance.cjs`, all fifteen scenarios on a real proxy with the released plugins: 199 passed, 0 failed.

| Scenario | Passed |
|---|---|
| `librelogin` | 17 |
| `vanish` | 14 |
| `ajqueue` | 10 |
| `tab` | 9 |
| `nuvotifier` | 8 |
| `presets` (Weditor and chat, no other plugin tested) | 18 |
| `example` | 21 |
| `veloauth` | 20 |
| `luckperms` | 18 |
| `limboauth` | 17 |
| `maintenance` | 12 |
| `libertybans` | 11 |
| `bedrock` | 9 |
| `miniplaceholders` | 9 |
| `authmevelocity` | 6 |

## Tried by a person

The owner opened Weditor at a phone's width before the release and found two faults, both corrected: the seventh tab crowded
the bottom bar, and a short list ended in a differently coloured page.

## Open

- A person using the built screens on a server of their own. A script has walked the whole way, with a bot as the player.
- The plugins: what only a person can try is at the end of the [M38c plugin notes](M38C_PLUGIN_NOTES.md).

The suite also runs in CI: on the release commit before the tag, and again before anything is published.
