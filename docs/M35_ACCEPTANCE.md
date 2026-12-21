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
and security decision, and it is the owner's.
