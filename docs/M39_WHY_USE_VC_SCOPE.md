# M39 — Why would anyone use VelocityConduit?: Scope

**Status:** Drafted 2026-12-24. The owner took decisions 1 to 7 of section 9 the same day, all as recommended.
**Postponed by the owner on 2026-12-25:** the clip, Hangar and M39d. The Modrinth page has been submitted for review.
**M39b and M39c are built** and released as `1.10.1`, except the clip, which the owner records (end of sections 6 and
7). Decision 8, raised by the owner on the way, was taken the same day: a version for a single server becomes M40
(section 12).
**Milestone:** M39.
**Audience:** Project owner, contributors.
**Primary outcome:** a network owner who has never heard of VelocityConduit can find it, understands within ten seconds
what it does for them, and at least one of them runs it and tells us how it went.

| Stage | Question it answers | Looks at |
|---|---|---|
| **M39a Be found** | Where would I come across it? | Modrinth, Hangar, GitHub, the domain |
| **M39b Say why** | What does it do for me, and is it for me? | README, the Modrinth page, pictures |
| **M39c Prove it** | What does it cost my proxy, and can I trust it? | measurements on a real proxy |
| **M39d Listen** | Does it hold up for someone else? | the first outside users, the end of the beta |

## 1. The short answer

**Today nobody does.** They cannot find it, and the page does not lead with the best reason to use it.

**The best reason:** things happen by themselves across the whole network (a welcome, a restart warning, a reaction to a
vote or a rank change), set up without writing a plugin, and when one does not happen, VelocityConduit says why.

**Who it is for:** someone who runs several servers behind Velocity, wants more than one or two of these things, and does
not write Java.

**Who should use something else:**
- Someone who only wants `/lobby` or `/discord`. A one-purpose plugin is smaller and has nothing to learn.
- Someone with a single server and no proxy.
- Someone who cannot accept a beta on a busy network yet.

## 2. What was found

Collected on 2026-12-24 from GitHub, the public Modrinth and Hangar APIs, and web searches. Other plugins were judged by
their public pages, not installed.

**Nobody can find it.**
- The Modrinth page is not public: its address answers 404. The jar and the text are uploaded; the project still has to
  be submitted for review, or is waiting for it.
- It is not on Hangar. A web search for its name finds nothing.
- On GitHub: 0 stars, 0 forks, no topics, 1 unique visitor in 14 days. Each release's jar was downloaded 1 to 6 times,
  and some of those downloads are our own workflow and checks.

**Nobody else has tested it.** There were 28 releases in about five weeks, and every report so far came from the owner.
In the README's table of 13 integrations, 11 say "Tried by a person: no".

**The need is real, but the audience on proxies is modest.**

| Plugin | Downloads (Modrinth) | What it covers |
|---|---|---|
| ConditionalEvents | 80,325 | events, conditions and actions, on backend servers only |
| VelocityTools | 13,159 | ready-made `/alert`, `/find`, `/send`, `/hub` |
| Velocity-Skript | 4,060 | scripts on the proxy; no update since 2024-08 |
| CustomCommands | 2,700 | custom commands |
| NetworkJoinMessages | 2,452 | join, leave and switch messages |
| Velocity Commands | 458 | custom commands |
| AutoStartStop | 299 | triggers, conditions and actions, to start and stop servers |

- Modrinth lists 1,008 Velocity plugins. The 100 newest, all from the last three months, have a median of 73 downloads.
- ConditionalEvents shows that people want "when this happens, do that". No general version of it for the proxy was found.
- A search for network-wide scheduled messages found no plugin to recommend.

**What none of the pages we read offers:**
1. General triggers, conditions and chains for the whole network, not one server.
2. An answer to "why did it not run?": Recent runs, the dry run and the check-up.
3. Editing a live network in a browser or in chat, with a diff, a backup and a rollback.

Custom commands, which our texts name first, are the part that others already do.

**Our own page is out of date and promises too much.** In [DESCRIPTION.md](modrinth/DESCRIPTION.md):
- Presets, the check-up and the command cooldown are missing. They are the news of `1.10.0`.
- "Pick one of the examples" and "full of commented examples" describe the default files from before M38.
- "Never able to break what is running" is more than we can promise. A file with an error is refused, but a valid
  definition can still do the wrong thing.
- The pictures were taken before M38 and show only the editor. Nothing shows what a player sees.
- It never says who should not use it.

**Questions a careful owner would ask, with no answer today:** how much start-up time and memory it takes, what an event
costs, and what happens if the relay or its author disappears. The jar is 2.7 MB.

## 3. Goals

1. VelocityConduit is public in the places where people look for Velocity plugins.
2. The first screen of the README and of the Modrinth page answers "why" without scrolling.
3. Every claim on those pages is true for the released version, and the cost of running it is a measured number.
4. Someone other than the owner runs it, and what they say decides what comes next.

## 4. Non-goals

- **No new features.** No new events, actions, integrations or editor screens. Faults found on the way are fixed.
- No bought or invented downloads, stars or reviews, and no posting under another name.
- No telemetry to count users. The public download numbers and what people tell us are enough.
- No attack on other plugins.

## 5. M39a — Be found

| Step | Who |
|---|---|
| Press **Submit for review** on Modrinth, and answer the reviewers | owner |
| GitHub topics: `velocity`, `velocity-plugin`, `minecraft`, `minecraft-plugin`, `automation`, `custom-commands` | done 2026-12-24 |
| A Hangar page with the same text, and an upload step in the release workflow | owner makes the project and the key, Claude the rest |
| A lasting domain for the relay and the Wiki, with the old addresses kept working | owner chooses, Claude changes the code and texts |

The domain matters most before people arrive: the relay's address is built into the jar, so every server installed
before a move keeps the old one until it is updated.

**Said by the owner, 2026-12-24:** `2c2tmc.io.vn` stays in use for now and is still temporary, so `1.10.1` goes out on it
and the pages go on saying so. This differs from decision 4: a later move has to keep the old addresses working, or servers
that are not updated lose the default way to open Weditor.

## 6. M39b — Say why

- **First line:** what it does for the network, not what it is made of. Proposal: *"Make things happen across your whole
  Velocity network: welcomes, restart warnings, vote and rank announcements, your own commands. No plugin to write, and
  when something does not run, it tells you why."*
- **Then the three points of section 2,** each with one picture: a trigger, Recent runs with a reason, the diff before
  saving.
- **What a player sees:** one short clip of a real client joining and getting the welcome made from a preset. It needs a
  real Minecraft client, so the owner records it from a shot list that Claude writes.
- **"Is it for you?":** the two lists of section 1, on both pages.
- **Get started** goes through a preset: install, `/vc weditor`, **Add**, answer the questions, **Save**.
- **The README gets shorter at the top.** The integration table and the connection details move below the first example
  or to the Wiki.
- New pictures from `1.10.0`, in both themes. The Modrinth summary and gallery follow, and the Wiki's overview in both
  languages.
- **A check** compares the pages with the code: the number of events, conditions and actions, the preset names used, and
  the integrations listed. Stale text then fails the suite instead of waiting for a reader to notice.

**As built, 2026-12-24.** What differs from the text above, and why:

- **The pictures come from a real proxy.** A new scenario, `real-proxy-acceptance.cjs pictures`, starts two servers and
  LuckPerms, lets Alex and Steve join, and photographs Weditor. The old pictures showed test data (`empty_seq`).
- **The numbers were too low.** The Modrinth page said 20+ events and 15+ conditions; the plugin has 35 and 24, with
  those that need another plugin. The pages now give exact numbers and `M39bPagesCheck` compares them with the code.
- **The README contradicted itself:** it said the editor listens on a port by default, although the relay has been the
  default for some time. Only one short paragraph on connecting is left, with links to the Wiki.
- **"What has been tried" stays in the README,** folded, because the *I tried an integration* form refers to it.
- **The clip** has its shot list in [modrinth/README.md](modrinth/README.md#the-clip). The pages do not mention it until
  it exists.

## 7. M39c — Prove it

Measured on a real proxy with a script kept in the repository, with the machine and versions written next to the numbers:

- Start-up time and memory with and without VelocityConduit.
- The time one join takes with 0, 10 and 100 triggers.
- The time from a fresh jar to the first welcome in game, through a preset.

The result is published whatever it says. A bad number is fixed first if the fix is small, and named if it is not. The
page also gets a short "If the relay is gone" answer: local mode and the files keep working, and anyone can run a relay.

**As built, 2026-12-24.** The numbers are in [What VelocityConduit costs the proxy](M39_COST.md): 0.7 seconds of start-up,
about 10 MB, and 0.5 ms for a join on which 10 triggers run. Nothing in them needed fixing first.

- **How:** the scenario `real-proxy-acceptance.cjs cost` puts a small measuring plugin on the proxy
  (`tools/check/fixtures/cost-probe`). It listens to the join event before and after VelocityConduit, so the network is
  not in the number.
- **The third measurement is only half an answer.** A script needs 4.6 seconds from the command to the saved welcome. How
  long a person needs is left to M39d.
- **"If the relay is gone"** is on both pages and on the Wiki's *Connecting* page.

## 8. M39d — Listen

- Ask a few network owners the owner knows, in the owner's own words, to try it for a week. Claude prepares a one-page
  guide and three questions: what did you want to do, where did you stop, would you keep it?
- Slow down: at most one release every two weeks while people try it, except for urgent fixes. 28 releases in five weeks
  look unstable from outside.
- **The beta ends when** three networks other than the owner's have run it for two weeks each, with no open fault that
  loses data or stops the proxy.
- What they say becomes the scope of M40.

## 9. Decisions

Decisions 1 to 7 were taken by the owner on 2026-12-24, each as recommended. Decision 8 was
added and taken later the same day, as recommended.

1. **What we lead with.** Recommended: automation for the whole network, with custom commands second. The alternative is
   to keep commands first, where others are already established.
2. **No new features in M39.** Recommended: yes. More features do not help while nobody can find the plugin.
3. **Naming other plugins.** Recommended: public pages describe kinds of plugin ("a one-purpose plugin"), without names.
   The alternative is a comparison table, which goes stale and invites arguments.
4. **The domain.** Recommended: choose a lasting one before the Modrinth page is public. The alternative is to go public
   on the temporary one and move later.
5. **Hangar.** Recommended: yes, after Modrinth is approved.
6. **The clip.** Recommended: the owner records about 15 seconds in game. The alternative is editor pictures only.
7. **Release.** Recommended: M39a to M39c together as `1.10.1`, since nothing new is added. M39d has no release of its own.
8. **A version for a single server, without a proxy** (section 12). Recommended: study it as M40, starting with a small
   trial, and keep M39 as it is. The alternatives are to stop M39 and start now, or to stay on the proxy only.

## 10. Acceptance and risks

**Acceptance:**
- The Modrinth page opens for someone who is not signed in.
- A person who does not know the project reads the first screen for ten seconds and can say what it does.
- No sentence on the README or the Modrinth page is untrue for the released version, and the new check guards the numbers.
- The cost is published with the script that measured it.
- **Three months after the page is public:** at least 73 downloads, the median found above, and at least one report from
  someone we do not know. If neither happens, the honest conclusion is that VelocityConduit is a good tool for the
  owner's own network, and M40 is planned for that.

**Risks:**

| Risk | Mitigation |
|---|---|
| Modrinth refuses the page or asks for changes | the page stays true about network use; answers go into the repository, since a release overwrites the page |
| The numbers of M39c are bad | they are known before the public is; small fixes belong to this milestone |
| Nobody answers in M39d | the three-month mark decides, not a feeling |
| First users find serious faults | that is the purpose of the beta; fixes are released at once |
| "Built with AI help" puts people off | it stays stated openly; the tests, the measurements and the source are the answer |

## 11. Backlog (candidates, not commitments)

- Reading the files of Velocity Commands or CustomCommands, for people who switch.
- Presets shared between users, once there are users.
- A public demo of Weditor that needs no proxy.

## 12. Raised during M39: running on the server itself

> **2026-12-25:** the version for a single server is postponed by the owner, and [M40](M40_EASY_TO_START_SCOPE.md) is now
> about making VelocityConduit easy to start with. The 70 % below is also too high, because most of those files reach
> Velocity through others.

The owner's point: not everyone needs this on a proxy; sometimes it only has to run on the one server they have. Today
the page has to send those people away.

**Why it is worth studying:**
- Modrinth lists 19,509 plugins for Paper and 1,008 for Velocity. Far more people have a server than a network.
- ConditionalEvents, the closest plugin in idea, has about 80,300 downloads, all on servers.
- Weditor, Recent runs, the dry run and presets would be as useful there. A search for Paper plugins with a web editor
  found 13. We read the first eight: each has one purpose (a tab list, a shop, join messages), none is general.

**Why it is not a small step:**
- Of 264 Java files (58,468 lines), 76 (18,033 lines) import Velocity's classes. The other 70 % of the lines, with the
  whole web editor, the state and nearly all of the chat editor's logic, do not. That is the most that could be shared:
  some of those files still depend on the 76.
- Commands, events, players, permissions and scheduling need a second implementation. On a server most of it must run
  on the main thread, which a proxy does not have.
- Events mean something else there. `server_switch` and `kicked` between servers lose their sense, and people would
  expect a death, a block, a region or a menu, which is where ConditionalEvents is already strong.
- Every integration, check and release would exist twice, and so would the support, before the first outside user of
  the proxy version is known. The name says Velocity.

**Recommended:** a study as M40, in this order, each step able to end it:
1. Write down what a server version would do that ConditionalEvents does not. Without a clear answer, stop.
2. Put an interface between the logic and Velocity in one small area (a player, a message, a join) and see how much of
   the 70 % is really shared. This also makes the proxy version easier to test.
3. A trial on Paper with `join`, `first_join`, `interval`, `schedule` and commands, with Weditor, for the first users of
   M39d who have a single server.

Until then the pages go on saying "VelocityConduit runs on Velocity only".
