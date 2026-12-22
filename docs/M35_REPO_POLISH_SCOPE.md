# M35 — Keeping the repository polished: Scope

**Status:** Drafted 2026-12-19. On 2026-12-21 the owner took decisions 1 to 3 of section 10 and M35 began, in the order
M35b, M35a, M35c. On 2026-12-22 the owner took decisions 4 to 7; M35b was released as 1.8.5, M35a and M35c as
1.8.6, and the beta goes on.
**Milestone:** M35, set aside on 2026-12-19 while [M34](M34_POLISH_SCOPE.md) polishes the product itself. It follows M33 (`1.8.0`)
and the repository rules set on 2026-12-05. Like [M17](M17_POLISHING_WIKI_UPDATE_SCOPE.md), it adds **no vocabulary**: no new action, event, condition, placeholder or
integration.
**Audience:** Project owner, contributors, QA, documentation writer.
**Primary outcome:** VelocityConduit is easy to adopt, easy to contribute to, and honest about what has and has not
been tried, so that the open beta can end on evidence rather than on a date.

The three stages, each a sub-milestone, each shippable alone:

| Stage | Question it answers | Looks at |
|---|---|---|
| **M35a Docs** | What is rough for someone using it today? | what a server owner reads and sees: docs, first start, messages, screens |
| **M35b Tooling** | What is rough for someone changing it? | the checks, the tooling, the largest files, the repository's own upkeep |
| **M35c Evidence** | Is it finished enough to say so? | the evidence: what a person has tried, what is still open, then the beta's end |

## 1. Why

Since `1.2.0` the project shipped about thirty milestones in a month, most of them vocabulary (M17F, M31, M32, M33).
Each came with its own checks and notes, but nobody has looked at the whole since. What is known today, from the
repository on 2026-12-19:

**Documents that drifted.**
- [docs/modrinth/README.md](modrinth/README.md) still tells the maintainer to publish tag `v1.6.1`, twice.
- [docs/API.md](API.md) shows `v1.7.0` as the version to depend on, although the API is stable since `1.8.0`.
- [MILESTONES.md](development/MILESTONES.md) has a *Current State* section that is one paragraph of about 4,400
  characters listing every release from `1.2.0`; the table above it says the same in rows.
- [docs/development/README.md](development/README.md), the index of the scope documents, has no entry for M33 (found
  while drafting this; added with this draft).
- [MILESTONE.md](../MILESTONE.md) at the root is a one-line pointer kept "for existing links".
- A SECURITY.md that named a branch the repository does not have was found and fixed on 2026-12-05. The same kind of
  slip may be elsewhere.

**Checks that do not pass everywhere.**
- `M15aCheck` (a symlink: "A required privilege is not held by the client") and `M15bCheck` fail on every Windows
  machine without that privilege. They are environment failures, but they stop `tools/check/run.ps1` at the first
  failure, so the rest of the suite does not run there. A contributor on Windows cannot tell their change from the
  environment.
- There are 107 check programs and no summary of what each proves, beyond the milestone each belongs to.

**Files that grew.**

| File | Lines |
|---|---|
| `web/WebServer.java` | 3,478 |
| `editor/EditorBrowser.java` | 1,927 |
| `triggers/TriggerManager.java` | 1,441 |
| `commands/ActionStepRoutes.java` | 1,430 |
| `commands/EditorCommand.java` | 1,360 |
| `web/style.css` | 3,079 |

M22 split `app.js` (11,885 lines) into twenty files as a pure move, proven byte for byte. The same was never done for
the Java side.

**Repository upkeep.**
- Dependabot alerts are on, but there is no `dependabot.yml`, so nothing proposes updates: Maven plugins, the Actions
  (pinned by tag, not by commit) and the check tools in `checks.yml` are updated by hand.
- No check says that `docs/` links still point at files that exist.

**Claims without evidence.** [M33_ACCEPTANCE.md](M33_ACCEPTANCE.md) lists, per integration, what only a person can try:
a Bedrock client, premium accounts, AuthMe on a Paper backend, a mute, VeloAuth's `embedded` mode, LuckPerms contexts,
Maintenance timers. The README and the Modrinth page say the integrations work. The truth is "worked on a real proxy
with a script"; nothing tells a server owner which parts a person has not tried.

**The beta has no end.** README, the Modrinth page and the changelog say *Open beta*. No document says what ends it.

## 2. Goals

1. **A first-time owner never meets a stale sentence.** Every document a server owner reads says what is true of
   `1.8.x`.
2. **A first start is quiet and clear.** On a fresh proxy the log, `/vc`, the first command and the first trigger read
   plainly; every line was looked at once, on purpose.
3. **A contributor can trust a red check.** The suite passes on Windows, Linux and CI, or says why it skipped.
4. **The repository keeps itself up to date.** Updates are proposed, links are checked.
5. **Nothing is claimed that nobody tried.** A table states, per integration, what a script proved, what a person
   proved, and what is open.
6. **The beta ends by a rule.** Section 7 says which.

## 3. Non-goals

- No new action, event, condition, placeholder, integration or API method. The API stays as stable as promised.
- No change to the YAML format, and nothing that makes existing YAML or settings need editing.
- No self-hosted runner. The decision of 2026-12-05 stands: CI stays on GitHub's runners.
- Nothing proposed to the VeloAuth repository (M33 decision 1).
- nLogin, JPremium and LiteBans stay out (M33): the reasons have not changed.
- No redesign of Weditor. Findings that need one go to the backlog.
- No rewrite for its own sake. A file is split only as a pure move (section 5.4).

## 4. M35a — Polish (what an owner reads and sees)

### 4.1 One sweep of the documents

Read every document a server owner or a developer meets, in this order, and fix what is no longer true:
`README.md`, Modrinth's `DESCRIPTION.md`, the Wiki (English and Vietnamese), `docs/CONFIGURATION_REFERENCE.md`,
`docs/API.md`, `docs/EXTENDING.md`, `CONTRIBUTING.md`, `SECURITY.md`, `docs/modrinth/README.md`.

Known corrections:
- `v1.6.1` in [docs/modrinth/README.md](modrinth/README.md) becomes a placeholder or the current tag.
- The API example's version, once, in one place.
- `MILESTONES.md`: *Current State* shrinks to the current release and one sentence on how to read the table; the long
  history moves to the changelog, which already has it.
- `MILESTONE.md` at the root is deleted if nothing links to it; if something does, the link is updated first.

The rule for what stays untouched: a milestone's own scope, design and acceptance documents are history. They keep what
was true when they were written (a note saying `main` in a 2026-10 document is not a bug).

### 4.2 A fresh proxy, read line by line

On a clean Velocity, with only the jar:
1. start it, and read the whole log;
2. run `/vc`, `/vc help`, `/vc weditor`;
3. use the shipped `/showcase`, switch on one example command and one example trigger;
4. do it again with VeloAuth, and with LuckPerms, in the log and in `/vc integrations`.

Every line that is noisy, unclear, wrong in Vietnamese, or says "error" for something that is not one is written down
and fixed. The list of what was found goes in the acceptance record, so the next sweep starts from it.

### 4.3 Language keys

`lang/en.yml` and `lang/vi.yml` grew with every milestone. A check lists keys present in one language and not the
other, keys used nowhere, and messages in the Wiki that name a command or setting that does not exist. The list is
read once by a person; what is wrong is fixed.

### 4.4 Weditor screens added since M30

M17 swept the screens that existed in November. Since then M30 (chat parity), M31 (command dry run) and M33
(integrations in the Configs tab, "Needs X" badges, nine new integrations' vocabulary) added screens. The same sweep
runs on them, on a phone and a wide screen, in both themes and both languages, with axe-core: overflow, contrast,
empty and error states, and focus order.

## 5. M35b — Polishing (what a contributor changes)

### 5.1 The suite passes on Windows

- `M15aCheck`: it already skips the symlink case when links are "not available here" (line 313), yet on Windows
  without the privilege it fails with "A required privilege is not held by the client". The skip does not catch that
  error; find where it escapes and make the case skip with a message, not fail.
- `M15bCheck`: find why "the new file is recorded as editor-owned" fails on Windows and fix the assumption (a path
  separator or a case rule is likely; to be confirmed first, not guessed).
- `run.ps1` gets the mode `run.sh` has: run everything, print one summary, exit non-zero if anything failed. Today it
  stops at the first failure.

### 5.2 A map of the checks

One page, `tools/check/README.md`: each of the 107 checks in one line (what it proves, how long it takes, whether it
needs Node, a browser or a real proxy). Most check programs open with imports and no description, so each gets a one-line header comment
first; the page is generated from those headers, and a check fails when a check program has none, so the page cannot
rot.

### 5.3 The repository keeps itself up to date

- `.github/dependabot.yml`: Maven and GitHub Actions, weekly, a small limit of open pull requests. Updates arrive as
  pull requests, so the `regression` check and the owner's review decide them (the rules of 2026-12-05).
- Actions pinned by commit SHA with the tag in a comment, and `sha_pinning_required` switched on. Dependabot keeps the
  SHAs current. Only GitHub-owned actions are allowed, which keeps the list short.
- A link check over the live documents (README, Wiki, `docs/*.md` that are not milestone history): every relative link
  must point at a file, and every `#anchor` at a heading. It is a check program like the others.

### 5.4 The big files, only as a pure move

For each of `WebServer`, `EditorBrowser`, `TriggerManager`, `ActionStepRoutes`, `EditorCommand` the first step is a
reading, not a split: what are its parts, and are they used alone? A file is split only if its parts have clear edges
(a group of routes, a family of helpers), and then as M22 did: a move, no behaviour change, proven by the same checks
passing unchanged and by a diff that shows only moved code. A file with no clear edge stays as it is. `style.css`
follows the same rule (by screen, like the scripts).

If a split would change a public signature, it is not done: the API boundary check (`ApiBoundaryCheck`) must pass
unchanged.

### 5.5 Warnings

The build reports `-Xlint:deprecation,unchecked` already. The goal is a build with **no warning**, or a short list of
suppressions each with a reason beside it. The Javadoc build (`doclint all,-missing`) is held to the same.

## 6. M35c — Polished (evidence, then the end of the beta)

### 6.1 What was tried, by whom

The README and the Wiki's *Integrations* page get one table, kept next to [M33_ACCEPTANCE.md](M33_ACCEPTANCE.md):

| Integration | Proven by a script on a real proxy | Tried by a person | Not tried |
|---|---|---|---|

with the plugin version in each cell. It is a plain statement of what is known, and it moves a cell when a person
tries something. An integration with an empty "tried by a person" cell is not hidden; it is labelled.

### 6.2 One full run

Before the end of the milestone, on one revision:
- the whole regression suite (the five CI parts and, locally, the checks CI does not run);
- every scenario of `real-proxy-acceptance.cjs` (nine, with the current versions of the plugins, re-resolved);
- the fresh-proxy sweep of 4.2.

The results go in `docs/M35_ACCEPTANCE.md`, with the date and the commit.

### 6.3 Field tests

M33's open items are the checklist for volunteers (and the owner): a Bedrock client, a premium account, AuthMe on a
Paper backend, a mute, VeloAuth `embedded`, LuckPerms contexts, Maintenance timers. A short issue template ("I tried X
with Y on version Z, it did / did not work") turns reports into table cells. The milestone does not wait for all of
them; it waits for the ones section 7 names.

### 6.4 The ends that are not code

- Modrinth's review, and the page and links as approved.
- The relay and the Wiki sit on a temporary domain (`relay.2c2tmc.io.vn`, `wiki.2c2tmc.io.vn`), said so on the page
  under *Network use*. Moving them means a release (`WebConfig.DEFAULT_RELAY_URL`, the relay's `WIKI_URL`, the page).
  The decision is the owner's (section 10).
- Whether to publish on Hangar as well (section 10).

## 7. When the beta ends

Proposed rule, so the end is not a feeling. The *Open beta* lines go, and `MODRINTH_VERSION_TYPE` goes to `release`,
when **all** of these hold:

1. M35a and M35b are done and released.
2. `docs/M35_ACCEPTANCE.md` records one full run (6.2) that passed, on the revision being released.
3. At least the integrations that are the reason to install the plugin have a "tried by a person" cell filled:
   VeloAuth and LuckPerms (proposed; the owner chooses the list in decision 5).
4. No open issue labelled as a bug in a released feature has been open for more than 14 days without an answer.
5. The relay and the Wiki are on a domain the owner is willing to keep, or the page says plainly that they are not.

## 8. Order and release

1. **M35b first.** Section 5.1 and 5.3 make everything after it safer: a suite that runs to the end on Windows, and
   updates that arrive as pull requests.
2. **M35a**, starting with the fresh-proxy sweep (4.2): it finds the real list; the rest of 4.x is shaped by it.
3. **M35c** last.

Releases follow the project's rule (a patch for fixes and small changes, a minor only for a large update):
- M35a and M35b are fixes and tooling, so a patch each, or one patch (`1.8.1`, which also carries the licence change
  already on `master`).
- M35c's release is the one that ends the beta. Whether that is a minor (`1.9.0`) or a patch is decision 4.

## 9. Acceptance and risks

**Acceptance:**
- No link in the live documents points nowhere; no live document names a version or branch that is out of date.
- `tools/check/run.ps1` runs to the end on Windows and ends in one summary; `run.sh` and CI are unchanged in what they
  prove.
- Every check has a header, and `tools/check/README.md` lists them.
- `dependabot.yml` exists, and the first updates arrived as pull requests.
- Every Weditor screen added since M30 passes the sweep of 4.4 in both themes and languages.
- The table of 6.1 exists, and the numbers in it match [M33_ACCEPTANCE.md](M33_ACCEPTANCE.md).
- `docs/M35_ACCEPTANCE.md` records the full run of 6.2.
- `ApiBoundaryCheck` passes unchanged: the API did not move.

**Risks:**
- *A pure move is not always pure.* Mitigation: M22's method (the checks unchanged, a diff of moved code only); a split
  that needs more than a move is dropped, not forced.
- *Polish never ends.* Mitigation: each sweep has a list written down first (4.1, 4.2, 4.3, 4.4), and the milestone ends
  when the list is done. New findings during the sweep go to the backlog unless they make a document false.
- *Dependabot floods the repository.* Mitigation: weekly, a small limit, grouped by ecosystem; every update passes the
  `regression` check and the owner's review.
- *SHA pinning adds work.* Mitigation: Dependabot updates the SHAs; only GitHub-owned actions are allowed.
- *"Tried by a person" depends on volunteers.* Mitigation: the rule in section 7 names two integrations, not nine, and
  the owner can try those.
- *Ending the beta too early.* Mitigation: section 7's rule is written before it is needed.

## 10. Decisions (to take)

1. **Scope of the three stages.** *Decided 2026-12-21: all three stages, in the order M35b, M35a, M35c.* The alternative
   was M35a and M35b only, with M35c as a separate milestone later.
2. **The big files (5.4).** *Decided 2026-12-21: read first, and split only the files with clear edges, as a pure move
   proven by unchanged checks; the files with no clear edge stay, with the reason written down* (in
   [M35_ACCEPTANCE.md](M35_ACCEPTANCE.md)). The alternative was to leave all of them and write down why.
3. **Dependabot and SHA pinning (5.3).** *Decided 2026-12-21: both.* The cost is a few pull requests a week; the gain is
   that an Action cannot change under the repository, which matters now that outsiders can open pull requests.
4. **The release that ends the beta.** *Decided 2026-12-22: not in M35. 1.8.6 carries M35a and M35c and stays an open
   beta; the rule of section 7 is kept for the release that ends it.* Recommended was: `1.9.0`, because it changes what the project says about itself
   (README, Modrinth page, release channel); the project's own rule reserves the minor for a large update, so the owner
   confirms.
5. **Which integrations must be tried by a person before the beta ends (section 7, rule 3).** *Decided 2026-12-22:
   VeloAuth and LuckPerms, and the owner has tried both on a real proxy.*
6. **The temporary domains.** *Decided 2026-12-22: kept, and said plainly to be temporary.* Recommended was: decide before M35c; the end of the beta is a good moment, but it is not
   required.
7. **Hangar.** *Decided 2026-12-22: not in M35.* Recommended: not in M35. A second place to publish is a second place to keep up to date; revisit after
   Modrinth's review.

## 11. Backlog (candidates, not commitments)

- A project website beyond the Wiki.
- A screenshot set generated by the browser checks, so the README and the Modrinth gallery cannot go stale.
- Reproducible builds (the same jar from the same commit, byte for byte).
- A "what changed" view of the changelog in Weditor's About tab.
- Findings from the sweeps of 4.x that need more than a fix.
