# M15 acceptance

M15 is verified three ways and reported separately, as in [M13F](M13F_ACCEPTANCE.md): automated checks, a real browser against
the real plugin, and a real Velocity proxy. Nothing below is called real-proxy or real-browser validated unless it was.

## 1. Automated checks (run on 2026-11-08 in a build container)

| Suite | Result | Covers |
|---|---|---|
| `M15dCheck` | 77 passed | start-failure reasons, `weditor check` hints and self-check, `[Copy link]`, `timing` in `GET /api/session` |
| `M15aCheck` | 120 passed | export of a definition (comments kept), a file (byte for byte), a chain and a bundle; manifest and checksums; Chat/console export; HTTP routes |
| `M15d6Check` | 65 passed | short sign-in code: alphabet and spread, single use, expiry, replacement, burn after 5 wrong guesses, config, HTTP, command |
| `M15c5Check` | 68 passed | draft journal: opt-in, atomic owner-only entries, restore, stale file refusal, every ending, hostile entries, shutdown freeze, web flag, listener restart keeps the draft |
| `M15cCheck` | 33 passed | the draft's remaining idle time, `timing.draftRemainingMs`, `POST /api/draft/touch`, `GET /api/draft/pending-apply` (same session only, never a new code) |
| `M15bCheck` | 195 passed | hostile archives, YAML shapes, `replaceDefinition`, plan statuses, apply (new, replace, privileged), tokens, stale files, open drafts, writer batch with rollback, HTTP (413, CSRF, rate limit, console code), Chat/console commands incl. symlink refusal |
| `M13I18nWikiCheck` | 268 passed | every key used exists in both languages, no unused English key, no HTML-like text, Wiki index and pages (incl. `connecting`, `import-export`) complete and inert |
| every other Java check in `run.sh` (`M1`–`M14`, `M13F*`) | all passed | no regression from the M15 changes |
| `web-m15-acceptance.cjs` (Chromium, mock server) | 152 passed | expiry banner, reconnect gate, recovery offer/Restore/Discard/conflicts, export and import dialogs, automatic retry, draft keep-alive and survival notice, second-tab warning, reload while waiting for the console, axe-core WCAG 2 A/AA on **14** M15 screens |
| `web-browser-acceptance.cjs` (Chromium + axe-core) | 97 passed | existing screens unchanged |
| `web-validation-runtime.cjs` (jsdom) | 151 passed | helpers, retry schedule, unsaved-input preservation, draft minutes, tab message validation |

Notes on how this was run: `tools/check/run.sh` could not finish here (Maven Central answered 429), so every Java check was
compiled with `javac` against the project's dependency jars and run directly. The `M1Runtime`–`M7Runtime` programs need the built
jar and were not run in this pass. The Chromium suites run against `mock-server.js`, not the plugin.

**Not shown by these:** behaviour on a real Velocity proxy, behaviour of a real browser against the real `WebServer`
(cookies with `Secure`, a reverse proxy, a real expiry after minutes), and a person's use of the screens.

## 2. Real browser against the real plugin: to do by a person

Start the proxy with `editor.web.enabled: true`, run `/velocityconduit weditor`, open the link. Tick each row when seen.

| # | Scenario | Expected | Result |
|---|---|---|---|
| 1 | Idle until two minutes before the session ends | the countdown beside the language picker turns amber; the **+** beside it adds 15 minutes (stacking to 1 hour, then "most time"); the web editor does not close at its old 15 idle minutes | not run |
| 2 | Let the session end; paste the new link in the gate | signed in again in the same tab, same place; unsaved text offered back | not run |
| 3 | Type into a field, reload | **Restore** / **Discard** offer; nothing applied automatically | not run |
| 4 | `weditor stop` while the page is open | countdown, then the reconnect form after twelve attempts | not run |
| 5 | Export a definition, a trigger with its chain, a file, everything | downloads open as valid YAML/zip; file is byte-identical to the stored one | not run |
| 6 | Import: new definition, identical, conflict (skip / replace / rename), invalid, reserved name | statuses as documented; only chosen items written; backup exists | not run |
| 7 | Import a plan with a `console_command` | no Apply in the browser; code works in the console only with the privileged permission | not run |
| 8 | Import a zip made by Export everything on another server | round trip with no change on the same server (all identical) | not run |
| 9 | Keep editing a field for longer than 10 minutes with a draft open, without saving | the draft is still there (heartbeat); an abandoned hidden tab's draft expires after 10 minutes | not run |
| 10 | Sign in again from the gate with a draft open | "still open (N min left)" message; N matches the server | not run |
| 11 | Open Weditor in two tabs of one browser | both show the shared-draft note; closing one clears it in the other | not run |
| 12 | Apply a privileged draft, reload the page, then run the console command | the same command is shown after the reload; the page clears the draft once the console confirms | not run |
| 13 | Turn on `editor.web.short-code`; run `weditor code`; type it on another device | signs in; a second use, 5 wrong codes and an expired code are refused; after the burn the code no longer works | not run |
| 14 | Turn on `editor.drafts.journal`; edit; restart the proxy; sign in | the draft is back, flagged restored, still needs review; a file edited by hand meanwhile makes the save refuse | not run |

## 3. Real proxy: to do by a person

| # | Scenario | Expected | Result |
|---|---|---|---|
| 1 | Port already in use, then `weditor start` | "address already in use" reason, no port change | not run |
| 2 | `bind: 0.0.0.0`, `allow-lan-http: false`, open `http://<lan-ip>` | refused; `weditor check` explains it | not run |
| 3 | HTTPS reverse proxy with `public-base-url` and `trusted-proxies` | works over https; `weditor check` has no warning | not run |
| 4 | `editor export all` and `editor import <file>` from the console and as a player | files in `exports/` / read from `imports/`; permissions enforced | not run |
| 5 | Kill the proxy between the two writes of a multi-file import (hard to time; optional) | not atomic, as documented; backups remain | not run |
| 6 | Journal on; a player and the console each have an open draft; stop and start the proxy | the console draft returns; the player's returns too if Velocity delivers `ProxyShutdownEvent` before disconnecting players (unverified, see M15C_DRAFT_JOURNAL_DESIGN.md section 4) | not run |
| 7 | Short code on; `weditor code` from the console; sign in from a second machine over the LAN or an https proxy | works once; the rate-limit and burn behave as documented behind the real proxy address | not run |

Record results here with the date, the browser and proxy versions, and any deviation.
