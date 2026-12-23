# M35 acceptance

What each stage of [M35_REPO_POLISH_SCOPE.md](M35_REPO_POLISH_SCOPE.md) did, and the proof. The stages ran in the order
b, a, c (owner's decision of 2026-12-21).

## M35b: what a contributor changes

| Section | What was done | Proof |
|---|---|---|
| 5.1 The suite passes on Windows | `M15aCheck` and `M15bCheck` skip the cases that need a symbolic link when Windows will not create one (it says so), and `M15bCheck` no longer expects a new file to be recorded as editor-owned on a filesystem with no stable file identity (see "Found on the way"). `run.ps1` runs every check to the end, prints one list of what failed and exits non-zero. | `M15aCheck` 117 passed, `M15bCheck` 194 passed, on Windows |
| 5.2 A map of the checks | [tools/check/README.md](../tools/check/README.md) is generated from the header every check program opens with. `ChecksMapCheck` fails when a program has no header or the page is out of date. `M7Check` and `M7Runtime` had no header; they have one now. | `ChecksMapCheck`: 128 programs, 3 checks |
| 5.3 Dependabot and pinning | `.github/dependabot.yml` (Maven and GitHub Actions, weekly, three pull requests at most, each ecosystem grouped). The five GitHub-owned actions are pinned by commit SHA with the tag in a comment. `LinkCheck` proves that a relative link, and a link to a heading, in the live documents leads somewhere. | `LinkCheck`: 22 pages, 258 links, none broken; a planted broken link makes it fail |
| 5.4 The big files | See below. | `ApiBoundaryCheck` and the whole suite unchanged |
| 5.5 Warnings | The build had no warning. `-Werror` is on, so it stays that way, and each of the 11 `@SuppressWarnings` now says why on its own line. `WarningsCheck` fails on one that does not. | `WarningsCheck` 5 checks; `mvn clean package` with `-Werror` |

### 5.4 The big files

Read first, split only where the edge is clear, and only as a pure move.

| File | Lines | Decision |
|---|---|---|
| `WebServer.java` | 3,509 | **Split.** The definition and file routes (listing, creating, renaming and deleting files and definitions, the detail view, and every mutation of a form, action, step or subcommand) are one block that already sat between two section headings, and its only callers were the request router and itself. They moved to `DefinitionRoutes.java` (760 lines), the way the export, import and backup routes were moved before; `WebServer.java` is 2,791 lines. The move changed only qualifiers (`this.owner.`, `WebServer.`) and widened a few `private` members to package access; a line-by-line comparison of the moved text with the qualifiers removed finds no other difference. The public `confirmFileDelete` stays on `WebServer` and delegates. |
| `EditorBrowser.java` | 1,945 | **Stays.** The two blocks that look separable are not. The backup browser uses fifteen of the class's own guards and openers (`requireEdit`, `open`, `section`, `validated`, `managedFile` and others). The action, step and subcommand builder holds 39 public methods that the rest of the class and its callers use, shares the nested types (`ActionList`, `StepList`, `Failure`, `Operation`) with everything else, and about thirty of the class's other methods call into it. A split would be a rewrite of the class's seams, not a move. |
| `TriggerManager.java` | 1,441 | **Stays.** The interval, no-player, plugin-started and chain sections all read and write the manager's own state (`clock`, `live`, `intervals`, `onError`) and call its run path; the interval block alone calls ten of the class's other methods. It is one scheduler, and its size is its job. |
| `ActionStepRoutes.java` | 1,430 | **Stays.** It is already a carve-out of `EditorCommand` (its header: the action, step and subcommand chat UI, carved out together with the tree's own leaves, which call straight into these handlers). Cutting it again would separate handlers from the leaves that call them. |
| `EditorCommand.java` | 1,360 | **Stays.** What is left after that carve-out is the chat editor's command tree and its drafts, flow, backup, import and export views. Its header says it only renders what `EditorBrowser` returns and turns clicks into commands, so the logic is already elsewhere; the remaining size is rendering, and the parts share the permission re-check on every callback. |
| `style.css` | 3,079 | **Stays.** It is one stylesheet served as one asset, and the relay and the Wiki site embed it as one. Splitting it would add requests and an order to keep, for the same rules. |

### Found on the way: a file on Windows has no identity

Java's `BasicFileAttributes.fileKey()` is always `null` on Windows. `EditorSourceRegistry` uses it to tell a file the
editor created (or imported) from one a person wrote, and when there is none it refuses to record the file ("the
filesystem does not expose a stable file identity; this source will remain manual"). So on a Windows server a file the
editor creates is never classified as editor-owned; it stays manual, which is the safe side. The check now says so
instead of failing. Whether the plugin should do better on Windows (a file index in place of `fileKey()`) is a design
and security decision, and it is the owner's. *Decided 2026-12-22: it stays as it is, and the Wiki's editor page says so (a
creation time is no substitute: Windows keeps the old one for a file recreated under the same name within seconds).*

## M35a: what an owner reads and sees

| Section | What was done | Proof |
|---|---|---|
| 4.1 One sweep of the documents | The README named 1.8.3 as the current version through 1.8.4 and 1.8.5; it names the release now, and `ReleaseVersionCheck` and the release workflow fail when the README, `pom.xml`, the plugin's `VERSION` and the newest changelog heading disagree. `docs/modrinth/README.md` and `docs/API.md` no longer name an old version (a placeholder, said once). *Current State* in `MILESTONES.md` is one short paragraph. `MILESTONE.md` is deleted; only this milestone's scope linked to it. `CONTRIBUTING.md`'s release steps say to tag only once CI on `master` is green (the lesson of 1.8.4). The Modrinth page says the relay's and the Wiki's addresses are temporary. | `ReleaseVersionCheck` 5 checks; `LinkCheck` |
| 4.2 A fresh proxy, read line by line | Velocity 3.5.1 with only the jar, then with the example add-on, VeloAuth and LuckPerms (the real-proxy scenarios below). Found and fixed: `/vc reload` printed "Registering commands..." and "Successfully registered N commands!" before its one summary line (both gone; failures are still printed, and three unused language keys went with them); the start-up hint said `/velocityconduit weditor start` where `/velocityconduit weditor` is the command people use; `/vc weditor status` showed the listener's `url=` while nothing listened there (relay mode). Read and kept: the JVM's and Velocity's own warnings (not ours); the relay link in both the log and the reply (the console may be the only place it is seen); the console form of a hint without a slash (that is how a console command is typed). | `M34bReloadCheck` 20, `StartupConsoleCheck`, `M34aLogCheck` 11, `M13I18nWikiCheck` 404 |
| 4.3 Language keys | `M13I18nWikiCheck` already fails on a key missing in one language or used nowhere. New: `M35aReferencesCheck` builds the real `/velocityconduit` tree from the subcommand classes and checks every backticked command in the Wiki (both languages), the README, the configuration reference and the Modrinth page, and every setting name in them and in the language files, against the tree and the bundled `config.yaml`. | `M35aReferencesCheck` 11 checks: 140 commands and 233 setting names, none wrong |
| 4.4 Weditor screens since M30 | Covered by M34b's `web-polish-sweep.cjs`: every screen, phone, laptop and wide, both themes, both languages, axe-core, read-only, empty and error states. It ran again in the full run below. | `web-polish-sweep.cjs`, no layout or axe finding |

The real-proxy script itself had three stale patterns (the messages changed in M34b); they match today's messages.

## M35c: the evidence

### 6.1 What was tried, by whom

The table is in the README and on the Wiki's *Integrations* page (English and Vietnamese). VeloAuth and LuckPerms were
tried by the owner on a real proxy before 1.8.6 (decision 5); the plugin versions they used were not recorded. The
"not tried" cells are [M33_ACCEPTANCE.md](M33_ACCEPTANCE.md)'s "still for a person" column.

### 6.2 One full run

On 2026-12-22, on `4d6e380` with the 1.8.6 changes on top (the revision released as 1.8.6), on Windows:

- `tools/check/run.ps1`, every part: 335 results, 20,481 checks passed, 0 failed. `wiki-site-acceptance.cjs` timed out
  once opening its first page (`page.goto`, 30 s) while the machine ran the other parts; run again alone it passed,
  46 of 46.
- `real-proxy-acceptance.cjs`, all nine scenarios with VelocityConduit 1.8.6, each plugin at its newest version:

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

  121 checks, none failed. The first pass found two things, both in the script, not the plugin: seven scenarios
  still looked for the start-up line of before M34a (`[OK] LuckPerms 5.5.95: active`; it is now one
  `Installed: LuckPerms 5.5.95` line, with the detail in brackets), and the newest LimboAPI refuses Velocity 4.3.1
  ("Please update Velocity"), so that scenario runs on 4.4.1 now. The VeloAuth and LuckPerms start-up lines were read:
  `Installed: VeloAuth 1.6.4 (through its auth server: …)` and `Installed: LuckPerms 5.5.95`, no warning from us.

### 6.3 Field tests

`.github/ISSUE_TEMPLATE/field_test.md`, "I tried an integration": the integration and its version, VelocityConduit's
version, Velocity's, what was tried and what happened. A report moves a cell of the table in 6.1.

### 6.4 The ends that are not code

- The relay and the Wiki stay on `relay.2c2tmc.io.vn` and `wiki.2c2tmc.io.vn`, and the page says they are temporary
  (decision 6).
- No Hangar page in M35 (decision 7).
- Modrinth: the project is published and each release is uploaded by the release workflow as a beta.

### 7. The rule for the end of the beta, as it stands

1. M35a and M35b are done and released (1.8.5, 1.8.6). **Met.**
2. One full run passed on the revision released (6.2). **Met.**
3. VeloAuth and LuckPerms tried by a person. **Met** (the owner).
4. No bug issue open more than 14 days without an answer: no issue is open. **Met.**
5. The domains: kept, and the page says they are temporary. **Met.**

The owner chose to keep the beta for 1.8.6 (decision 4). The rule is met, so ending it is a release decision alone:
remove the *Open beta* lines and set `MODRINTH_VERSION_TYPE` to `release`.
