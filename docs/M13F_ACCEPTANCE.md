# M13F acceptance (F9)

Design 15 (F9) asks for the integration commit to be verified three ways and reported separately: automated checks, a
real browser, and a real Velocity proxy. No phase is accepted because UI metadata or a registry exists. This page says
what each kind of verification covered, what it did not, and how to run the part that still needs a person.

## 1. Automated checks (`tools/check/run.ps1`)

**Status (2026-11-06): passing.** The owner ran the script on the branch head and every step passed: the Maven build,
the recompile against Adventure 5.2.0, and every Java check on Adventure 4.26.1 and 5.2.0. The failures found along
the way were all in checks that still described the old UI or defaults (`M10eCheck`, `M13F6Check`, `M2Runtime`), and
were fixed in the checks; no product code had to change for them.

The script builds with Maven, recompiles every source against Adventure 5.2.0, compiles the check programs and runs
them on Adventure 4.26.1 and 5.2.0. The M13F checks added in this work, and what each proves:

| Check | Proves |
|---|---|
| `M13GateBCheck` | One logical form save is one atomic Draft batch: one revision, no change on a failed batch. |
| `M13F2Check` | Revision protocol and Draft switching: `REVISION_CONFLICT`, `DRAFT_SWITCH_REQUIRED`, stale writes change nothing; the guard covers form, field, actions, trigger, steps and subcommands. |
| `M13F3Check` | Value codec: every field shape of the shipped defaults round-trips with the Draft untouched. |
| `M13F4Check`, `M13F4StepCheck`, `M13F4SubCheck`, `M13F4WebCheck` | Command Type registry, mapping-backed step list (keys and order kept, never a sequence), one-level subcommand builder, web DTOs. |
| `M13F5Check` | Trigger event and field registries; sweep of every event combination and scope: a field the editor offers is honoured by the real parser, a hidden one is ignored or rejected; runtime capability agreement. |
| `M13F6Check` | Condition registry; parser agreement per leaf and scope, nested groups, value shapes, unknown nodes, depth. |
| `M13F7Check` | Action field contracts; for every slot and context the offered action types are exactly the ones the parser accepts. |
| `M13F8Check`, `M8hCheck` (parity sections) | Nested problems are addressed (`to-run.5.command`, `subcommands.help.message`); equivalent Chat and Web operation sequences produce the same canonical Draft tree. |
| `M13F9Check` | Drift suite: command capabilities and action previews live in the registries; neither the page nor the Java adapters hold a list of registry ids or compare a command type id. |
| `web-validation-runtime.cjs` (jsdom, optional) | Unsaved-input preservation, guarded routes, list-addressed diagnostic targets, backup dialog and validation marking. |

Coverage of the F9 list in the design:

| F9 item | Where it is covered |
|---|---|
| Regression checks, Maven build/test/package | `run.ps1` steps 1 to 5. The repository ships only a PowerShell runner; there is no separate shell script to run. |
| Parser/registry drift suites | `M11cCheck`, `M13F4Check`, `M13F5Check`, `M13F6Check`, `M13F7Check`, `M13F9Check`. |
| Legacy YAML and Backup restore fixtures | `M13F3Check` (shipped defaults), `M13ConfigsCheck`, `M13FormatDetectionCheck`, `M12aCheck` to `M12dCheck` (byte-exact CRLF, comments, unknown fields). |
| Source provenance, writer, Configs, state migration | `M10*`, `M12*`, `M13ConfigsCheck`; M13F does not touch these, and the checks still pass. |

What automated checks do not show: behaviour on a real proxy, behaviour in a real browser against the real plugin.

## 2. Real browser (`tools/check/web-browser-acceptance.cjs`, optional)

**Status: passing against the dev mock server** (48 checks, axe-core: no WCAG 2 A/AA violations), extended after F9 for
the post-M13F rework: numbered sections, autosave of settings, folded Add forms, event cards and the locking of proxy-wide
events, the condition sentence, is / is not, match all / any, value suggestions and the "Would it run for…" test.

Drives the real `app.js` in Chromium (Playwright) against the dev mock server, which answers the same routes in the
same shapes as the plugin's web adapter, and runs an axe-core WCAG 2 A/AA scan. It needs `playwright` and `axe-core`
(through `NODE_PATH`); otherwise it prints SKIP. Screenshots and `results.json` go to `$VC_ACCEPTANCE_DIR`.

Result on the integration commit: 33 checks, 0 failed; axe-core: no violations on the trigger and the console
command screens. It covers: the three action list tabs of a trigger (mouse and keyboard, pressed state, visible focus),
adding an `on_failure` action with the right slot and revision, the primary list untouched; steps (stored keys shown,
invalid step refused, unsaved text kept and marked across a redraw, submitted form reset); subcommand rename in place
with ignored aliases shown; a Draft held on one definition refusing edits to another until Discard; a stale write
refused with the "changed elsewhere" message and the other client's version reloaded; no script errors.

Defects this run found and F9 fixed: the mock reported the Draft kind as `commands` instead of `command`, so the page
sent revision 0; untouched selects of the step form read as unsaved edits; the nested forms had no layout; the
`--faint` colour and the type hint failed WCAG AA contrast.

Not covered: the real plugin's responses (the mock imitates them), Firefox or Safari, a screen reader, narrow viewports,
and a long editing session.

## 3. Real Velocity proxy

**Status: owner-reported smoke test passed (2026-11-07).** The project owner reports testing the integrated build on a
real Velocity proxy with no issues observed. This supersedes the earlier "not run" status. The individual scenarios
below have not been reported one by one, so this is recorded as a successful smoke test rather than a completed,
scenario-by-scenario acceptance matrix.

The checklist below is optional follow-up coverage that can turn the smoke-test report into a detailed acceptance
record. In particular, it checks value suggestions against registered servers, the condition test for an online
player (and "Test now" for proxy conditions), and that saving an unchanged field leaves no pending draft. Record the
proxy version, Java version, exact jar/commit, and a pass/fail result for each scenario.

For a controlled comparison, build the integration candidate with `mvn -o clean package` and compare it with a
baseline jar built from commit `754b21c` (the last commit before F4). Use a disposable Velocity 3.4.x test proxy with
a backend or two, the shipped defaults, and a copy of your real configuration. Keep separate data directories for
the two jars unless data migration itself is the scenario being tested.

| # | Scenario | Expected |
|---|---|---|
| 1 | Start with the shipped defaults and with your own files, compare the startup report of both jars | The same loaded, disabled and skipped counts, and the same warnings (Command Types, Events, Conditions, Actions all go through the registries now). |
| 2 | Run each shipped command and a trigger per event (join, first_join, server_switch, disconnect, interval, schedule, chain, auth_success if VeloAuth is present) | The same messages, sounds, delays and chains as with the old jar. |
| 3 | A trigger with `on_failure` and `on_error`: make an action fail and one throw | The handlers run and read `%failure_reason%`, `%error%`, `%failed_action%`; the primary list cannot read them. |
| 4 | A `console_command` command with numbered steps (keys such as `10`, `2`, `first`) and a command with `subcommands` | Steps run in file order; subcommands register under the parent; child aliases are ignored with the warning. |
| 5 | Edit through Chat (`/velocityconduit editor ...`) and through Weditor: change a field, reorder steps, add a subcommand, edit `on_failure`, build a nested condition | Both adapters show the same Draft; Review shows the YAML diff; comments and unknown fields survive. |
| 6 | Apply a valid change, then a change that fails validation, then one that the reload rejects | The first is written with a backup and reloaded; the second is refused with the Draft kept; the third is rolled back to the old file and the old runtime. |
| 7 | A privileged change (`console_command`, backend `player_command`) | Apply needs the console confirmation; Weditor cannot self-confirm. |
| 8 | Restore a backup of a pre-M13F file, with CRLF, comments and unknown fields | The bytes are restored exactly and the parser accepts them. |
| 9 | Change a Command Type with populated fields, then switch back | The old fields stay in the file as inactive and come back; removing one is an explicit action. |
| 10 | Compare `.internal/state.json` before and after a session that only edits and discards | Byte-identical; trigger counters unchanged. |

Report each scenario as pass or fail with the proxy version, the Java version, the jar commit and the log lines for a
failure. Report automated, browser and proxy results separately; a pass in one does not stand in for another.

## Known deviations and limits

- `ConditionTree.depth()` still counts a leaf as a level for the preview and tools that used it; the editor's limit uses
  `groupDepth()` and equals the parser's.
- `DraftInspector` (privileged action recognition) keeps its own fail-closed list of type ids on purpose; the registries
  must not weaken it.
- The Weditor mock server is a development tool and is not part of the plugin.
