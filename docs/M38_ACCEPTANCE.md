# M38 acceptance

What [M38_PRESETS_AND_DEFAULTS_SCOPE.md](M38_PRESETS_AND_DEFAULTS_SCOPE.md) asked for, kept apart: what a script proved,
what a person tried, and what is open. Built by Claude for `1.10.0`, which is not released yet.

## Proven by a script

| Asked for | Proof |
|---|---|
| A first-join welcome from a preset, without opening a file, on a laptop, on a phone and from chat | `web-m38-acceptance.cjs` (choose, answer, preview, save; at 1280, 390 and other widths), `M30ParityCheck` (the same presets in chat and over the web), `M38bPresetCheck` (what is written, and that it goes through the import) |
| A chain saved as a preset and used again does not touch the first one | `M38bPresetCheck`: `tour` is saved, then used as `tour2`; the new chain starts its own triggers |
| An upgrade from `1.9.1` leaves every file in `commands/` and `triggers/` byte for byte as it was | Velocity 3.5.1, started once with the new jar on the files `1.9.1` ships: both folders identical. `config.yaml` gained the integration switches and `config-version: 3`, nothing else |
| No default that is switched on can reach another player | `M38aDefaultsCheck` |
| A check and a real-proxy scenario for each new integration | `M38cCheck`, and the scenarios below |
| The check-up and the cooldown for commands | `M38dCheck`, `web-m38-acceptance.cjs` (the *Check-up* tab) |

### Runs on 2026-12-24, on Windows

- `mvn package`, and 371 runs of the Java check programs: all of them on Velocity's current API, on 3.3.0 and on 4.3.1,
  and the runtime checks on Adventure 5.2.0. One check failed in that run: `M30ParityCheck` still expected 22 presets, and
  there are 23. It was corrected and passed on all three versions (157 checks each).
- The browser checks: 1,405 passed, 0 failed.

| Script | Passed |
|---|---|
| `web-browser-acceptance.cjs` | 467 |
| `web-m38-acceptance.cjs`, all its runs | 251 |
| `web-polish-sweep.cjs` | 243 |
| `web-m15-acceptance.cjs` | 191 |
| `web-validation-runtime.cjs` | 173 |
| `wiki-site-acceptance.cjs` | 46 |
| `web-m16-acceptance.cjs` | 17 |
| `web-relay-acceptance.cjs` | 17 |

- `real-proxy-acceptance.cjs` on a real proxy, with the released plugins: 79 passed, 0 failed. The last two are older
  integrations whose code M38c touched; the other seven older scenarios were not run again.

| Scenario | Passed |
|---|---|
| `librelogin` | 17 |
| `vanish` | 14 |
| `ajqueue` | 10 |
| `tab` | 9 |
| `nuvotifier` | 8 |
| `maintenance` | 12 |
| `bedrock` | 9 |

## Tried by a person

Nothing yet. The owner approved the preset mockup and has not used the built screens.

## Open

- A person adding a first-join welcome from a preset and seeing it in game. The scripts stop at the saved file; what a
  loaded trigger does is covered by the older checks.
- The plugins: what only a person can try is at the end of the [M38c plugin notes](M38C_PLUGIN_NOTES.md).
- The seven older real-proxy scenarios, with the released jar.
- The whole suite in CI, on the revision that is released. It has to be green before the tag.
