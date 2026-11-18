# M8e — Hardening, Regression, Recovery, and Real-Proxy Checklist

This is the M8e companion to [docs/M8_ADMIN_CONFIG_EDITOR.md](M8_ADMIN_CONFIG_EDITOR.md) §8 (M8e) and §11
(Definition of Done). It records what is covered automatically, how to reproduce it, and the manual pass that must
still happen on a live Velocity proxy before the editor is trusted with hand-maintained configuration.

The editor never executes an action, never simulates a runtime branch, never adds a backend plugin, and never
rewrites a hand-written file. The existing parser/validator stays the only authority; unknown fields are never
dropped.

## 1. Automated coverage (pure logic, no proxy)

New suite: `tools/check/M8eCheck.java` (**65 checks**). It drives the whole editor through `EditorService` and
`EditorBrowser` — the same entry points the chat command uses — instead of testing each class in isolation.

| M8e testing requirement | Where it is covered |
|---|---|
| Malformed input | `M8eCheck` "malformed input never reaches the file": unparseable YAML and parser-invalid drafts are refused; a refused save leaves the file byte-for-byte unchanged. |
| Duplicate names | "duplicate names are caught by the parser in context": two files defining the same name is a parser error; `create` refuses an existing name. |
| Conflicting drafts | "conflicting drafts: a stale save is refused": two admins on one file, the second save is rejected as stale and the first version is preserved; a file created externally after a draft opened is also refused. |
| Invalid nesting | "invalid nesting": conditions nested past `ConditionParser.MAX_DEPTH` fail with the limit named; `proxy_conditions` on a player trigger fails. |
| Proxy-wide restrictions | "proxy-wide restrictions": `scope: proxy` accepts `proxy_conditions` and rejects player-only options (`once`) and player `conditions`. |
| Privileged actions | "privileged actions": a console/backend action needs the privileged permission and a second confirmation; the refusal names the permission; the privileged admin can save. |
| Failed reload / rollback | "failed reload and rollback": a rejected reload and a throwing reload both restore the previous bytes and re-run the loader; a rejected brand-new file is deleted. |
| Timeouts | "timeouts and disconnects": an idle draft is swept after the timeout and a save on it is refused; nothing was written. |
| Disconnects | same section: `cancel`/disconnect discards the draft and leaves no session behind. |
| Backward compatibility | "backward compatibility with manual M0-M7 YAML": the shipped `default-commands.yaml` / `default-triggers.yaml` parse to the same models with no new errors after a managed write, and both files stay byte-for-byte unchanged. |
| Unknown fields | `M8aCheck`, `M8a2Check`, `M8aQaCheck`, and `M8eCheck` "end-to-end" verify unknown fields survive a real disk round-trip (not only in memory). |

Other M8 suites that back the milestone: `M8aCheck` (14), `M8a2Check` (52), `M8aQaCheck` (32, adversarial),
`M8bCheck` (41), `M8cCheck` (77), `M8dCheck` (73), `M8fCheck` (46), `M8hCheck` (77 after the list-layout regression assertions).

The M8g hardening suite (`tools/check/M8gCheck.java`, 56 checks) covers issue #7 items 1 and 4: it drives the real
Brigadier command tree and the rendered click components (stale/replayed/foreign Confirm and Cancel tokens,
permission re-checks) rather than only `EditorBrowser` calls, and it adds deterministic concurrency races and stress
runs for the session manager and the operation registry. See
[docs/M8G_OPERATION_TOKENS_AND_CONCURRENCY.md](M8G_OPERATION_TOKENS_AND_CONCURRENCY.md).

### How to run

```
# Windows
powershell -File tools/check/run.ps1

# POSIX/Linux mirror (JDK 21 + Maven on PATH)
bash tools/check/run.sh
```

The suite builds, compiles every source against Adventure 5.2.0, then runs the pure-logic checks and the M1–M7
runtime checks against Adventure 4.26.1 and 5.2.0. It prints `ALL CHECKS PASSED` only when every check exits zero.

### Last full regression before the list-layout change

```
M8aCheck 14, M8a2Check 52, M8aQaCheck 32,
M8bCheck 41, M8cCheck 77, M8dCheck 73, M8eCheck 65, M8fCheck 46, M8gCheck 56, M8hCheck 74   -- 0 failed
M1Check 108, M2Check 65, M3Check 150, M4Check 93, M5Check 37,
M6Check 49, M6bCheck 116, M7Check 14
M1..M7 runtime on Adventure 4.26.1 and 5.2.0                     -- 0 failed
ALL CHECKS PASSED
```

## 2. Real-proxy test checklist (manual, on a live Velocity proxy)

These cannot be automated because they depend on a real proxy, real players, and the chat surface. Run them on a
scratch server with a copy of the data directory first. Permission nodes used:
`velocityconduit.editor` (browse), `velocityconduit.editor.edit` (edit/save),
`velocityconduit.editor.privileged` (console/backend actions).

Setup
- [ ] Install the plugin and `/velocityconduit reload`; confirm the editor-managed files
      `commands/_editor.yml`, `triggers/_editor.yml` are created on first save.
- [ ] Give one admin only `velocityconduit.editor` (browse), another browse+edit, a third browse+edit+privileged.

Browse and CRUD (M8b)
- [ ] `/velocityconduit editor commands` lists, pages, and searches; `/... triggers` the same.
- [ ] The `[Show]` button on a listed entry (managed and hand-written) shows its detail view and opens no draft.
- [ ] `show` on a hand-written definition is read-only and shows extra (`x-...`) fields.
- [ ] `[Rename]`/`[Copy]` fill the chat box with the command and a trailing space; the admin types the name, and it is
      validated before any draft is opened.
- [ ] `new`/`copy` create a disabled placeholder; `enable` of an incomplete definition reports the parser errors.
- [ ] `[Copy]` on a hand-written definition copies it into `commands/_editor.yml` and leaves the source file unchanged.
- [ ] `rename`/`delete` only affect managed definitions; a hand-written file is refused with a clear message.
- [ ] Hand-written files are byte-for-byte unchanged after every operation (compare before/after).

Console command path
- [ ] In the Velocity console, run `velocityconduit editor commands`; controls print runnable commands without a leading `/` rather than inert chat buttons.
- [ ] Run a field edit and type the exact tokenized `velocityconduit editor confirm <token>` line printed in the operation prompt; confirm it saves only after validation.
- [ ] Start another edit and type the printed `velocityconduit editor cancel <token>`; confirm the draft is discarded and the prior file bytes remain unchanged.
- [ ] Test a rename/delete or privileged change: the console can perform the first review step, receives a new token for step two, and cannot replay the first token.

Command and action editing (M8c)
- [ ] `form command <name>` offers only the fields valid for that type; switching type removes stale known fields
      but keeps foreign fields.
- [ ] `action add|edit|delete|move` reorders correctly and refuses a type/field that the parser rejects.
- [ ] `action add command seq message message="Welcome to our server"` stores the whole sentence (or the same with
      escaped spaces); a malformed value is rejected without changing the draft or replacing a pending confirmation.

Trigger editing (M8d)
- [ ] `trigger <name> set` for events/scope/limits/`at`/`every`; incompatible combinations are refused with a reason.
- [ ] `condition`/`proxy add|remove|group|clear`; a tree beyond the depth limit is refused.
- [ ] A proxy-wide trigger refuses player conditions/options and accepts `proxy_conditions`.

Diff, preview, confirmation (M8-F1)
- [ ] `diff` shows added/changed/removed paths; re-indentation or key reordering shows no change; an untouched
      `x-` field never appears as removed.
- [ ] `preview` shows action order, delays, `then`/`run_trigger`, handlers, and marks runtime branches `UNKNOWN` and
      command actions `NOT SIMULATED`; **confirm no action runs during preview** (watch for a broadcast/sound).
- [ ] A destructive operation or a privileged console action asks for a **second** confirmation.

Negative and recovery
- [ ] Enter an invalid draft (e.g. a command with no type) and confirm save is blocked with the parser's message.
- [ ] Make a duplicate name across a hand-written file and an editor draft; confirm the save is blocked.
- [ ] Two admins open the same managed file; the first saves; confirm the second is told the file changed on disk and
      its pending draft is kept for re-editing.
- [ ] Force a reload failure (temporarily point `commands/` at a bad file so the reload is rejected); confirm the
      file is restored from `.editor-backups/` and the loader is re-run.
- [ ] While a draft is open, edit the target file on disk by hand; confirm the save is refused as stale.
- [ ] Leave a draft idle for over 10 minutes; confirm it is discarded and a save is refused.
- [ ] Disconnect while a draft is open; reconnect and confirm no draft remains and nothing was written.

Backward compatibility
- [ ] Start from a directory with only hand-written M0–M7 YAML; confirm the editor lists them, edits only managed
      files, and the server still behaves as before after a managed save.
- [ ] `/velocityconduit state reset <player> [trigger]` still works alongside the editor.

## 2.1 M8 hardening B (issue #7 items 2, 3, 6)

Follow-up hardening of the chat adapter, listing layout, and console operation path. `tools/check/M8hCheck.java` drives the real Brigadier command tree built by `EditorCommand` instead of calling `EditorBrowser` directly. The existing fake `CommandSource` checks chat click events; the `FakeConsoleSource` implements Velocity's `ConsoleCommandSource` marker and verifies that list controls and operation tokens are printed as executable console commands. The console section adds 19 assertions on the successful path (96 expected checks including the prior 77), covering list controls, manual Confirm/Cancel, the two-stage destructive flow, and stale-token replay refusal. Rerun the full suite on this exact revision to confirm the actual result.

| Item | Fix | Automated coverage (`M8hCheck`) |
|---|---|---|
| 2. Rename/Copy UX | `[Rename]`/`[Copy]` use `ClickEvent.suggestCommand` (command + trailing space) so the admin types and validates the name; no `NEW_NAME`/`COPY_NAME` placeholder is executed. `[Copy]` is now offered for read-only hand-written definitions; the source file is never modified. Invalid/duplicate names are refused before a draft exists. | "Rename/Copy prompt for the name", "Copy works for read-only definitions", "name validation and conflicts". |
| 3. Multi-word action fields | `parsePairs`' whitespace split is replaced by the `ActionFields` grammar (quotes, backslash escapes, `=`, empty and list values); `action add`/`action edit` go through it. Malformed input is reported before the draft is touched or a pending confirmation is replaced. | "action field grammar", "the Brigadier action path accepts multi-word values", "malformed input never mutates or replaces a pending confirmation". |
| 6. `[Show]` button | Root cause: the `show` and `search` routes were registered as sibling required arguments named `kind` directly under `editor`, so neither literal existed and the rendered `[Show]` command parsed as `editor <kind=show> <name=command>` and failed silently. Both routes are now wrapped in their `show`/`search` literals. `[Show]` reads a definition (managed or hand-written) and never opens or mutates a draft; a failed lookup is a visible error. | "[Show] and search are real routes that only read". |
| Listing readability | Each item now has a compact, numbered metadata row and a separate indented row of clickable actions. Alphabetical order is retained so long names and multiple controls do not wrap into adjacent entries. | New `M8hCheck` assertions verify row separation and order. |

### Real-proxy click pass — completed per project owner (2026-10-20)

The project owner reports completing the following checks on a real Velocity proxy and observing no further issues:

- [x] The `[Show]` button runs in a Minecraft client and shows the detail view.
- [x] The `[Rename]`/`[Copy]` prompts open the chat box with the command and accept the typed name.
- [x] A multi-word action value (`message="Welcome to our server"`) submits and parses in the real chat box.
- [x] `[Copy]` on a hand-written definition copies it into the editor file and leaves the source file unchanged.

This is owner-reported manual validation, not an automated CI result. The M7 real-proxy test and real VeloAuth integration test remain separate outstanding items.

## 3. Recovery, limitations, and the manual fallback

- **Drafts are in memory only.** One draft per admin; it is discarded after 10 idle minutes or on disconnect, and
  never auto-saves. `cancel` abandons it.
- **Writes are safe.** A save validates the exact bytes through the real parser, backs up the current file into
  `.editor-backups/` (last 20 kept), writes atomically, then re-runs the reload. If the reload is rejected or
  throws, the previous file is restored and the loader is re-run.
- **Stale protection.** Every save checks the file fingerprint captured at open, so an external edit (or another
  admin) is never silently overwritten.
- **Privileged actions** (`console_command`, backend `player_command`) require the privileged permission and a second
  confirmation.
- **Known limitation.** Composing an indexed list route through a raw `YamlDocument.set` (for example
  `name.actions[0].message`) does not address list elements in BoostedYAML; the editor itself always edits lists
  through the real list APIs (`ActionLists`, `TriggerEditor`), so this affects only ad-hoc scripting, not the editor.
- **Manual YAML is always supported.** Hand-written files are never rewritten. To change one, copy it into an editor
  file, edit, and save; or edit the YAML by hand and `/velocityconduit reload`.
