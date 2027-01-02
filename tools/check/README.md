# The checks

What each program in `tools/check/` proves, one line each. This page is generated from the header every program opens
with, by `ChecksMapCheck`, which fails when a program has no header or when this page is out of date. After changing a
header, refresh it with `VC_UPDATE_FIXTURES=1` (see the [contributing guide](../../CONTRIBUTING.md)).

`run.ps1` and `run.sh` run all of these; `run.sh` can run a part of them (`VC_STEPS`, see the guide), and
the programs marked *not run by the suite* are started by hand.

## Logic checks

Java, no proxy. Each prints one `ok` or `FAIL` line per assertion and exits non-zero on a failure.

| Program | What it proves | Needs |
| --- | --- | --- |
| `ApiBoundaryCheck.java` | M32a: the public API's boundary. The package com.bachcter.velocityconduit.api (and api.event) is the whole contract other plugins compile against, so: its sources import only the API itself, java.*, the Velocity API and Adventure, and... | Java only |
| `ChecksMapCheck.java` | M35b: the map of the checks, tools/check/README.md, is generated from the one-line header each check program opens with, and this check fails when a program has no header or when the page is not what the headers say. | Java only |
| `ConfigMigrationCheck.java` | M27a: config.yaml follows upgrades (docs/M27_UPGRADES_AND_HARDENING_SCOPE.md). | Java only |
| `ConnectAnywhereCheck.java` | Weditor can be reached in the usual hosting setups (feat/connect-anywhere): a port forward to another local port (ssh -L 8080:127.0.0.1:38123, docker -p 127.0.0.1:8080:38123): a loopback Host with any port is served, and its own origin... | Java only |
| `DebugLogCheck.java` | /velocityconduit debug (DebugMonitor): off by default; on, it shows each trigger decision (through the run history), each command run and each failed action of a command, for everything or one player, trigger or command; the lines go to... | Java only |
| `DefaultsFormatCheck.java` | The shipped examples (default-commands.yaml, default-triggers.yaml, copied to commands/default.yaml and triggers/default.yaml on a first start) are written in the editor's own format: exactly what the editor writes when it serialises a... | Java only |
| `GamePicturesCheck.java` | The game's own pictures in Weditor (editor.look.game-pictures): nothing is fetched unless it is wanted, only from Mojang, and only the file the list names is used; every kind of model lands on the sheet as a slot shows it, and what... | Java only |
| `GuardsCheck.java` | What an owner makes may be as large as they like; what must hold then is checked here. | Java only |
| `InjectionGuardCheck.java` | M27b and M27c (docs/M27_UPGRADES_AND_HARDENING_SCOPE.md): what a player types, or their client sends, is put into a line as it is, never expanded again; and in a line the proxy console runs, such a value may not hold whitespace (it would... | Java only |
| `LinkCheck.java` | M35b: every link in the live documents leads somewhere. | Java only |
| `M10aCheck.java` | M10a pure-logic checks: configurable, bounded backup retention (editor.backups.max-per-file, default 20, range 1-100) in the shared core, its config parsing/fallback, pruning order, per-file isolation and the retention-1 rollback case. | Java only |
| `M10bCheck.java` | M10b checks: the web session lifecycle and the read-only visual browser adapter. | Java only |
| `M10cCheck.java` | M10c checks: the shared write-target policy (editor-managed + built-in default sources), the action block editor (add/copy/remove/reorder/edit) on a detached draft, unknown-field preservation, and the web draft-mutation routes. | Java only |
| `M10dCheck.java` | M10d checks: the review DTO (semantic diff + validation mapping), the one-time apply code store, minting an apply code over HTTP, apply bound to session/target/revision with replay and stale refusal, the default-target confirmation, and... | Java only |
| `M10eCheck.java` | M10e checks: the web/API hardening boundary (CSRF, same-origin, Host header, body size, rate limits, security headers, static-asset traversal) and the M10e built-in help endpoint. | Java only |
| `M10fCheck.java` | M10 fix F1 regression: the web editor must edit the shipped commands/default.yaml and triggers/default.yaml definitions, which nest their definitions under a commands:/triggers: wrapper. | Java only |
| `M10gCheck.java` | M10g checks: the security hardening of a freshly started web listener on main. | Java only |
| `M10hCheck.java` | M10h checks: the Add Definition workflow (GitHub issue #35). | Java only |
| `M10iCheck.java` | File-level YAML CRUD checks: allow-listed names, confirmation, fingerprints, backup and rejected-reload rollback. | Java only |
| `M11aCheck.java` | M11a pure-logic checks: the structured Diagnostic a producer attaches to a Problems.Entry. | Java only |
| `M11bCheck.java` | M11-T2 acceptance checks: the transport/DTO layer exposes the structured identity the M11-T1 Diagnostic carries, without touching the existing keys or the parser's prose. | Java only |
| `M11cCheck.java` | M11-C (task M11-T4) pure-logic checks: the ActionTypeRegistry is the single source for action id, scope, fields and parser handler, and ActionParser, ActionSchema and WebViews.actionList all derive from it. | Java only |
| `M12aCheck.java` | M12a: shared backup inventory and safe restore (docs/M12_BACKUP_RESTORE_SCOPE.md sections 4, 5 and 8). | Java only |
| `M12bCheck.java` | M12b checks: the chat backup browser on top of the M12a shared backup service. | Java only |
| `M12cCheck.java` | M12c: the Weditor backup browser and deliberate restore handoff (docs/M12_BACKUP_RESTORE_SCOPE.md sections 4, 5 and 8, plus the M12c slice). | Java only |
| `M12dCheck.java` | M12d: hardening and verification for the shared backup/restore slice (docs/M12_BACKUP_RESTORE_SCOPE.md sections 4, 5 and 8, plus the M12d slice). | Java only |
| `M13ConfigsCheck.java` | M13 Configs service checks: allow-list, draft/review/apply, source fidelity, backup, and reload rollback. | Java only |
| `M13F2Check.java` | M13F F2 pure-logic and loopback-HTTP checks for the Draft application boundary: compare-and-set revision: a stale expected revision is refused with a structured conflict and changes nothing; target switch: a Draft with unsaved edits is... | Java only |
| `M13F3Check.java` | M13F F3 checks for the Command Form value codec: a no-op edit must not change the meaning or the storage shape of a field, a List must never be replaced by its comma-joined display text, and a structured node must never be written from... | Java only |
| `M13F4Check.java` | M13F F4.1: the CommandTypeRegistry is the single source for Command Type ids, form order, fields and handlers, and the factory, BaseCommand.from and CommandSchema agree with it. | Java only |
| `M13F4StepCheck.java` | M13F F4.2 (Gate C): console_command.to-run stays an ordered mapping through every Step List operation. | Java only |
| `M13F4SubCheck.java` | M13F F4.3: the one-level subcommand builder. | Java only |
| `M13F4WebCheck.java` | M13F F4.2/F4.3: the web DTOs for the step list and the subcommand list carry stored keys, order and inactive keys. | Java only |
| `M13F5Check.java` | M13F F5: the TriggerEventRegistry and TriggerFieldRegistry are the one source for trigger events and top-level fields, and the parser and the editor schema agree with them. | Java only |
| `M13F6Check.java` | M13F F6: the ConditionRegistry is the one source for the PLAYER and PROXY condition vocabularies, value shapes, group operators and depth limits. | Java only |
| `M13F7Check.java` | M13F F7: action field contracts and Action List Slots. | Java only |
| `M13F8Check.java` | M13F F8: problems inside a nested part of a definition are addressed by where they are. | Java only |
| `M13F9Check.java` | M13F F9 drift suite. The adapters are metadata-driven renderers: they must not keep their own lists of what a Command Type owns, which Action Types are previewed, or which ids exist (design 12.2). | Java only |
| `M13FormatDetectionCheck.java` | M13 format detection checks; this is a pure-logic test with no proxy or running plugin. | Java only |
| `M13GateBCheck.java` | M13F Gate B pure-logic checks: one logical form save is one atomic Draft batch. | Java only |
| `M13I18nWikiCheck.java` | M13a/M13b and the shared language catalog. | Java only |
| `M14FlowMapCheck.java` | M14: the Chat editor's simple flow map is read from stored YAML only. | Java only |
| `M15aCheck.java` | M15a checks: the export core (file, definition, chain, bundle), the comment-preserving extraction, the write to the fixed exports directory, and the read-only HTTP routes. | Java only |
| `M15bCheck.java` | M15b checks: hostile-input defences of the archive reader, the plan (classification, resolution, replace-in-place, privileged handling), the two-stage token protocol, the all-or-nothing batch writer and the export → import round trip. | Java only |
| `M15c5Check.java` | M15c.5 checks: the optional draft journal. | Java only |
| `M15cCheck.java` | M15c.4 / M15c.7 checks: the draft's remaining idle time, the activity heartbeat that keeps a person's own draft alive (and nobody else's), and the pending console apply code a reloaded page can read back (same session only). | Java only |
| `M15d6Check.java` | M15d.6 checks: the short sign-in code. Entropy and format, single use, expiry, one code per actor, the burn after five wrong guesses (guessing is bounded per minted code), the opt-in switch, the HTTP route with its generic answers and... | Java only |
| `M15dCheck.java` | M15d.2 checks: the timing object of GET /api/session that powers the expiry warning. | Java only |
| `M16aCheck.java` | M16a: the Integration Manager and the VeloAuth integration, with fake plugins only (no proxy). | Java only |
| `M16bCheck.java` | M16b: integrations settings, error limit, rate-limited logging, call timeout, delivery gate and check(). | Java only |
| `M16cCheck.java` | M16c: the placeholder registry and what integrations contribute to the registries. | Java only |
| `M16cGoldenCheck.java` | M16c golden test: what the six built-in placeholders produce through ExecutionContext.fill and format. | Java only |
| `M16dCheck.java` | M16d.1: parameterised placeholders and the proxy's own facts. | Java only |
| `M16DependencyCheck.java` | M16 follow-up: load warnings for conditions and placeholders that need an integration which is not active. | Java only |
| `M16VocabularyCheck.java` | M16 follow-up: VeloAuth's login event and login-method condition are declared by the VeloAuth integration, not by the core registries, and the production composition (core + contributions) is identical to the full built-in set. | Java only |
| `M17FCheck.java` | M17F.1: per-player variables (set_var, var, %var:%), the command event with cancel, the cached backend status (%proxy_server_status:%, %proxy_server_players:%, %proxy_server_max:%, server_up), the actions connect, tablist, clear_title... | Java only |
| `M17GCheck.java` | M17g: what the "When it runs" step needs from the server: each event declares the values it fills, the browser gets them, a trigger that uses a value none of its events fills is warned (in files and in the editors' validation), and the... | Java only |
| `M17ICheck.java` | M17i: what Velocity offers, brought in. Logins from three sources (VeloAuth, the console command, online mode) with one login per source per visit; server_connect that can stop a move; brand_received; proxy_start / proxy_reload /... | Java only |
| `M17ReferenceCheck.java` | M17c: the Wiki reference is generated from the registries, so it can only be as good as what they declare. | Java only |
| `M18LimitsCheck.java` | Safe limits: conditions and groups, values per condition, value length, actions per list and console steps. | Java only |
| `M1Check.java` | Pure-logic checks for M1: DurationParser, the ActionSequence runner (with a manual scheduler), ActionParser validation and CommandFactory for type 'sequence'. | Java only |
| `M20HistoryCheck.java` | M20: the trigger run history. The real TriggerManager, driven with fake players (as M17ICheck does), records every decision: ran, skipped with the reason (server filter, the failing condition as written, cooldown, once / max_times, proxy... | Java only |
| `M2Check.java` | Pure-logic checks for M2: TriggerType, TriggerFactory (validation, filters), the shipped and the earlier example triggers and JsonStateStore. | Java only |
| `M30ParityCheck.java` | M30 checks: chat and Weditor do the same things. | Java only |
| `M31CommandDryRunCheck.java` | M31 checks: a dry run of a command. The line a player types is parsed by the very Brigadier tree the proxy registers, so the arguments (word, string, greedy, optional), the aliases and the subcommands come out as on the proxy; the... | Java only |
| `M32ApiCheck.java` | M32a: the public API's foundation. The provider (before, during and after a run; its class-loader guard), the API before it is ready, the registration window (plugin lookup, namespace, refusals, closing), the read-only snapshots against... | Java only |
| `M32bCheck.java` | M32b: acting and observing through the API, on the real trigger runtime and the real state store (as M20HistoryCheck drives them). | Java only |
| `M32cCheck.java` | M32c: other plugins contribute events, placeholders and conditions. | Java only |
| `M32dCheck.java` | M32d: actions from other plugins. The builder's refusals and limits; the type in the registries (scopes, fields, needs, a preview that is never simulated, the example) and in the Integrations view; privileged in DraftInspector whatever... | Java only |
| `M32eCheck.java` | M32e: the example plugin in tools/example-addon, as another plugin's developer would build and run it. | Java only |
| `M33aCheck.java` | M33a: VeloAuth as it is published (no login event) is followed through its auth server; the fork's event is still preferred; anything else is incompatible. | Java only |
| `M33bCheck.java` | M33b: the LuckPerms integration with its real hook against a fake LuckPerms (the API's own interfaces, faked with java.lang.reflect.Proxy and registered through LuckPermsProvider as LuckPerms does). | Java only |
| `M33cCheck.java` | M33c: Bedrock players from Floodgate or Geyser. | Java only |
| `M33dCheck.java` | M33d: MiniPlaceholders both ways, with its real API (its static expansion registry works without the proxy): its tags in this plugin's texts, for the receiving player; this plugin's placeholders as the expansion velocityconduit. | Java only |
| `M33eCheck.java` | M33e: kennytv's Maintenance with its real API (maintenance-api-proxy 5.0.0): a fake MaintenanceProxy set through MaintenanceProvider as Maintenance does, its events delivered to the listeners the integration registered. | Java only |
| `M33fCheck.java` | M33f: LimboAuth and AuthMeVelocity as login sources, read from their own Velocity events by reflection. | Java only |
| `M33gCheck.java` | M33g: LibertyBans' punish and pardon events, read by reflection through its Omnibus event bus. | Java only |
| `M34aHelpCheck.java` | M34a: /velocityconduit help and the answers to a wrong word. | Java only |
| `M34aLogCheck.java` | M34a: the words of the start-up log and of every message that counts something. | Java only |
| `M34aMistakesCheck.java` | M34a: the mistakes people really make in a file, and the one message each must produce. | Java only |
| `M34bGlossaryCheck.java` | M34b: the second-word scan of docs/GLOSSARY.md. | Java only |
| `M34bReloadCheck.java` | M34b: a reload says what it changed, or that it changed nothing. | Java only |
| `M34cFailureCheck.java` | M34c: the failures of docs/M34_ACCEPTANCE.md that can be provoked without a proxy: what an unreadable config.yaml says, and the words of the messages added for it. | Java only |
| `M35aReferencesCheck.java` | M35a: the Wiki and the plugin's messages name only commands and settings that exist. | Java only |
| `M37BlankEventCheck.java` | M37: the blank event, on: conditions_met. | Java only |
| `M38aDefaultsCheck.java` | M38a checks: what a fresh install gets. A handful of examples of what only this plugin does: commands that are switched on and seen by nobody but who types them, and triggers that are switched off. | Java only |
| `M38bPresetCheck.java` | M38b checks: the preset file (format, questions, marks), hostile answers that stay plain text, names and references rewritten together, names in use found and a free one offered, every bundled preset loading in both languages with its... | Java only |
| `M38cCheck.java` | M38c: LibreLogin, NuVotifier, ajQueue, SayanVanish and TAB, read by reflection. | Java only |
| `M38dCheck.java` | M38d checks: the cooldown of a command (what is accepted, who waits, what a wait is counted for, what the player is told, the bypass permission, a clock that is moved) and the check-up (every kind of finding, what it must stay quiet... | Java only |
| `M39bPagesCheck.java` | M39b: the two pages that introduce the plugin, README.md and docs/modrinth/DESCRIPTION.md, say what this version does: the numbers of events, conditions, actions and presets, the names of presets and Weditor's buttons, the integrations,... | Java only |
| `M3Check.java` | Pure-logic checks for M3: durations in days, trigger conditions, once / cooldown / max_times validation, state.prune-after, and the version 2 JsonStateStore (atomic claims, cooldowns on a virtual clock, reading version 1 files, pruning). | Java only |
| `M40JobsCheck.java` | M40e: everyday jobs. One of several lobbies (the first, the emptiest, any), and what becomes of the players of a server that stops. | Java only |
| `M40NotesCheck.java` | M40f: what VelocityConduit notes for itself is in the database with the players, no longer in hidden files among the operator's own. | Java only |
| `M40OverviewCheck.java` | M40a: what the Overview page is told. How often each trigger ran and failed, however long the history is; when a failure is worth a look and when it no longer is; when the clock starts a trigger next, also where it changes for summer... | Java only |
| `M40PlayersCheck.java` | M40f: a proxy with a thousand players online. | Java only |
| `M40ShowCheck.java` | M40b: Show me. Whatever a definition holds, the one who looks at it is sent texts, titles, bars and sounds and nothing else: no command, no move, no counter, nobody else. | Java only |
| `M40SimpleCheck.java` | M40d: simple first. A definition as YAML is what its file holds, letter by letter with its comments, and with an open draft exactly what a save writes; reading it opens and changes nothing, and who may look may read it. | Java only |
| `M40StartCheck.java` | M40a: the way into the plugin. Which server has nothing of its own yet, so that Weditor asks what it wants to do; that a file nobody could read is named in the check-up; that the console takes the plugin's command with its slash; that a... | Java only |
| `M40StateCheck.java` | M40f: how the players' state is kept. The database (SqliteStateStore) answers exactly like the JSON file it replaces, whatever is asked in whatever order and however few players fit into memory; it takes state.json over, leaves a copy an... | Java only |
| `M40TextCheck.java` | M40c: text without codes. What Weditor's text tools write is read here by the server's own parser, letter by letter: only the chosen words change, in the way that was asked, and a text whose & codes became tags looks as it did. | Java only |
| `M41AnimationCheck.java` | M41: the animation action. The plugin's engine draws what Weditor's does, moment by moment (fixtures/animation.json and every example of the creator in animation-examples.json, both written by animation-runtime.cjs), and what is sent to... | Java only |
| `M43ActionsCheck.java` | M43d, the actions: lists inside actions (choose, random, repeat, for_each, wait_for, stop), and what every action can say: if, to and wait. | Java only |
| `M43BranchesCheck.java` | M43d, actions inside actions in the editor: the lists of a choice, a draw or a repeat are read, edited, tried and shown like any other list, in the core and over HTTP. | Java only |
| `M43ChatCheck.java` | M43d, actions inside actions where no page draws them: the editor in chat and console (its path to a list inside an action, the buttons of a branch, the conditions and weights one types), and the plan of Show me, in which one branch is... | Java only |
| `M43CommandPartsCheck.java` | M43c, the commands in the editor: the parts of a command (its usages, its subcommands and theirs) are read, edited and tried like a command, in the core and over HTTP; a line is tried with everything a command asks before it runs. | Java only |
| `M43CommandsCheck.java` | M43c, the commands: what an argument takes, several ways to type one command, subcommands of subcommands, what a command asks before it runs, the five short forms for players, and commands that are kept from players. | Java only |
| `M43ConditionsCheck.java` | M43e: the conditions compare, online_for, playtime, ping, hostname, online_mode, date, global, online and online_with. | Java only |
| `M43EngineCheck.java` | M43b, the engine: the one clock and its lanes, lists inside lists, while-running of triggers and commands, chains without a limit on their runs, the look at everybody spread over its second, and the book that says what all of it costs. | Java only |
| `M43EventsCheck.java` | M43e: login, first_server, transferred, cookie, chat, command_done, plugin_message, server_list, dates, and conditions_met for the proxy. | Java only |
| `M43PlainCheck.java` | M43d, the plain actions (stop_sound, clear_chat, clear_bossbar, suggestions, server_links, set_cookie, set_global, log, plugin_message, add_server, remove_server, server_command), and both ends of what the proxy and a server write to... | Java only |
| `M43ScreensCheck.java` | M43f, what VelocityConduit puts on the screen itself: menus, dialogs, sidebars and books. | Java only |
| `M44ChatCheck.java` | M44a, the chat editor says what is there and brings it into the chat box: the editor itself, run with the default files as a player and as the console. | Java only |
| `M44ChestCheck.java` | M44c, a menu changed on the chest itself: every press does what it says, one step at a time, and nothing of the menu gets lost. | Java only |
| `M44CountsCheck.java` | M44d: how often the triggers ran in the last 24 hours, 7 days and 30 days: what is counted and when it gets too old, compared with a list of every single run; that the numbers are still there after a restart, in the database and in the... | Java only |
| `M44PagesCheck.java` | M44b, the chat editor as pages: everything a player can reach from the first page by clicking, in both languages, with the default files. | Java only |
| `M44WindowsCheck.java` | M44c, the chat editor in windows of the game: what is written arrives whole, and nothing gets lost without a word. | Java only |
| `M4Check.java` | Pure-logic checks for M4 (trigger chains): the 'then' field and the run_trigger action (syntax, errors, where they are reported), the 'chain' event, the load-time graph checks (loops are allowed and count as one level, a chain deeper... | Java only |
| `M5Check.java` | Pure-logic checks for M5 (VeloAuth's veloauth_auth_success): the trigger type, the 'auth_method' condition, the %auth_method% placeholder, the warning for an 'auth_method' condition where it can never pass, and the shipped example. | Java only |
| `M6bCheck.java` | Pure-logic checks for M6b: the 'schedule' trigger type, TriggerSchedule (times, weekdays, time zones, daylight saving time), the 'at' / 'days' / 'timezone' / 'scope' fields, what a trigger that runs for the proxy cannot have (it has no... | Java only |
| `M6Check.java` | Pure-logic checks for M6: the 'interval' trigger type and its 'every' / 'start' fields, the 'console_command' and 'player_command' actions (syntax, errors, warnings), that typed commands do not accept them, and the shipped examples. | Java only |
| `M7Check.java` | M7: proxy conditions on triggers (what gates a run on the proxy's own state), how a trigger's failure and error handlers are parsed, and how an action's outcome decides whether the sequence continues. | Java only |
| `M8a2Check.java` | M8a-2 pure-logic checks: permissions, session lifecycle (timeout/disconnect/replay), draft isolation, validation through the real parsers, unknown-field survival, and the safe writer with backup/rollback. | Java only |
| `M8aCheck.java` | M8a-1 prototype: proves that the node tree BoostedYAML already gives ConfigManager can be edited by path and dumped again without losing unknown fields or comments, and that the unchanged TriggerFactory is the judge of the result. | Java only |
| `M8aQaCheck.java` | M8a-QA independent test foundation. Written by DEV (QA was rate limited) as an adversarial, independent pass over the M8a editor foundation, on top of the feature-authored M8a2Check. | Java only |
| `M8bCheck.java` | M8b pure-logic checks: the permission-gated chat browser and basic CRUD on top of the M8a foundation. | Java only |
| `M8cCheck.java` | M8c pure-logic checks: the type-specific command forms and the action-list builder. | Java only |
| `M8dCheck.java` | M8d pure-logic checks: the event/scope-aware trigger editor, the recursive condition-tree builder, proxy_conditions, chains and on_failure/on_error handlers. | Java only |
| `M8eCheck.java` | M8e end-to-end hardening suite: cross-milestone negative and recovery tests over the whole editor surface (M8a foundation, M8b CRUD, M8c/M8d builders, M8f diff/flow), the way an administrator actually hits them. | Java only |
| `M8fCheck.java` | M8-F1 pure-logic checks: the configuration diff view and the static Execution Flow Preview. | Java only |
| `M8gCheck.java` | M8 hardening suite for GitHub issue #7 items 1 and 4. | Java only |
| `M8hCheck.java` | M8 hardening B (GitHub issue #7 items 2, 3 and 6): the chat-adapter level tests the pure editor suites cannot cover. | Java only |
| `M9aCheck.java` | M9-F2 S1 pure-logic checks: the hypothetical DryRunContext and the three-valued DryRunConditions evaluator. | Java only |
| `M9bCheck.java` | M9-F2 S2 pure-logic checks: the contextual DryRun trace. | Java only |
| `M9cCheck.java` | M9-F2 S3 pure-logic checks: the editor integration of the contextual dry run. | Java only |
| `M9dCheck.java` | M9-F2 R2 pure-logic checks: the review fixes for the contextual dry run. | Java only |
| `RelayTunnelCheck.java` | M26a: Weditor through a relay channel, with no listener (docs/M26_RELAY_MODE_SCOPE.md). | Java only |
| `ReleaseVersionCheck.java` | M35a: the version is written the same everywhere a release reads it. pom.xml, VelocityConduit.VERSION, the README's "Current version" line and jar name, and the newest CHANGELOG section all name one version, so a release cannot go out... | Java only |
| `StartupConsoleCheck.java` | Small regression check for the VC startup mark, palette, and non-colour fallback. | Java only |
| `ToggleBackupCheck.java` | The Enabled switch and backups: a run of switches shares one backup (the state before the first of them), so switching back and forth no longer pushes the backups of real edits out of retention. | Java only |
| `WarningsCheck.java` | M35b: the build says nothing it does not mean. | Java only |
| `YamlSourcePatcherCheck.java` | Pure-logic regression checks for source-preserving YAML saves. | Java only |

## Runtime checks

Java, run unchanged on Adventure 4.x and 5.x (and on the oldest and newest supported Velocity), so a method that moved between them fails here and not on a server.

| Program | What it proves | Needs |
| --- | --- | --- |
| `M1Runtime.java` | Runs the real Title / ActionBar / BossBar / Sound / Message code paths of M1 against a recording fake Player and a fake proxy scheduler with a virtual clock. | Java only |
| `M2Runtime.java` | M2 end to end without a proxy: real TriggerManager + TriggerFactory + JsonStateStore + the M1 actions, driven with the fake players / scheduler / clock of M1Runtime. | Java only |
| `M3Runtime.java` | M3 end to end without a proxy: real TriggerManager + TriggerFactory + JsonStateStore + PruneTask + ConfigManager, driven with the fake players / scheduler of M1Runtime. | Java only |
| `M4Runtime.java` | M4 end to end without a proxy: trigger chains ('then', 'run_trigger', 'on: chain') through the real TriggerManager, TriggerFactory and JsonStateStore, driven with the fake players and the virtual clock of M1Runtime. | Java only |
| `M5Runtime.java` | M5 end to end without a proxy: veloauth_auth_success through the real TriggerManager, TriggerFactory and JsonStateStore (the report that waits for the player to reach the server it names, first_join knowledge, conditions, once, chains,... | Java only |
| `M6bRuntime.java` | M6b end to end without a proxy: the triggers that run for the proxy and have no player ('on: schedule', and 'on: interval' with 'scope: proxy') through the real TriggerManager, TriggerFactory and JsonStateStore, driven by tick with real... | Java only |
| `M6Runtime.java` | M6 end to end without a proxy: the 'console_command' / 'player_command' actions against a recording command manager, and 'on: interval' through the real TriggerManager, TriggerFactory and JsonStateStore, driven by tick with a virtual... | Java only |
| `M7Runtime.java` | M7 on Adventure 4.x and 5.x: a proxy condition gates a run, and the failure and error handlers run end to end, against fake players and a virtual clock. | Java only |

## Browser and Wiki checks

Node. They drive the real Weditor page, or the public Wiki, in a real Chromium against the dev mock server. With the tools missing they print `SKIP` and exit 0.

| Program | What it proves | Needs |
| --- | --- | --- |
| `web-browser-acceptance.cjs` | M13F F9 browser acceptance (optional tool, like web-validation-runtime.cjs): drives the real Weditor page (src/main/resources/web) in a real Chromium against the dev mock server, which answers the same routes in the same shapes as the... | Node, playwright with Chromium, axe-core |
| `web-details-acceptance.cjs` | Small details browser acceptance (optional tool, like web-many-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-jobs-acceptance.cjs` | Everyday jobs browser acceptance (optional tool, like web-simple-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-long-acceptance.cjs` | Weditor with contents as large as an owner may make them: a list of 3,000 actions (sent in parts, drawn as it comes into sight), its preview and its test run, the same as YAML, and an import of 1,000 definitions. | Node, playwright with Chromium |
| `web-m15-acceptance.cjs` | M15 browser acceptance (optional tool, like web-browser-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-m16-acceptance.cjs` | M16 browser acceptance (optional tool, like web-m15-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-m38-acceptance.cjs` | M38 browser acceptance (optional tool, like web-m16-acceptance.cjs): drives the preset screens of the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-m40-acceptance.cjs` | M40 browser acceptance (optional tool, like web-m38-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-many-acceptance.cjs` | Many definitions browser acceptance (optional tool, like web-overview-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server with a thousand commands and a thousand triggers. | Node, playwright with Chromium |
| `web-overview-acceptance.cjs` | Overview browser acceptance (optional tool, like web-m40-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-parts-acceptance.cjs` | M43c browser acceptance (optional tool, like web-m16-acceptance.cjs): drives the parts of a command in the real Weditor page in a real Chromium against the dev mock server: several ways to type it, subcommands at any depth, what follows... | Node, playwright with Chromium, axe-core |
| `web-polish-sweep.cjs` | M34b browser sweep (optional tool, like the other web-*.cjs checks): every Weditor screen at a phone, a laptop and a wide monitor width, in both themes and both languages, against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-relay-acceptance.cjs` | M26c relay acceptance (optional tool, like web-m16-acceptance.cjs): the real Weditor page in a real Chromium, opened through the local copy of the relay (relay/test/local-relay.mjs), against a real plugin web server with no listener... | Node, playwright with Chromium, the compiled checks |
| `web-show-acceptance.cjs` | Show me browser acceptance (optional tool, like web-start-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-simple-acceptance.cjs` | Simple first browser acceptance (optional tool, like web-text-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-start-acceptance.cjs` | Start page browser acceptance (optional tool, like web-overview-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-text-acceptance.cjs` | Text tools browser acceptance (optional tool, like web-show-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node, playwright with Chromium, axe-core |
| `web-validation-runtime.cjs` | M11-F1 runtime check (not a static string scan): loads the real page script (src/main/resources/web/js/*.js, in index.html order) into a jsdom document and drives the editor's validation and confirmation UI as a browser would. | Node, jsdom |
| `wiki-site-acceptance.cjs` | M28 public Wiki acceptance (optional tool, like web-relay-acceptance.cjs). | Node, playwright with Chromium |

## Tools and helpers

Not checks: measurements, shared helpers and readers the checks use.

| Program | What it proves | Needs |
| --- | --- | --- |
| `animation-runtime.cjs` | The engine of the `animation` action without a browser (optional tool, like text-tools-runtime.cjs): runs js/animation.js in Node. | Node |
| `AnimationPeek.java` | For M41AnimationCheck: what a moment of an animation looks like, as animation-runtime.cjs writes it down. | Java only |
| `Clicks.java` | Reads a click event the same way on every Adventure the plugin meets: 4.x (Velocity 3.x) and 5.x (Velocity 4.x). | Java only |
| `example-yaml.cjs` | Development-only reader for example files (tools/check/fixtures/example-*.yaml and the plugin's own default-commands.yaml and default-triggers.yaml), used by the dev mock server to list them. | Node |
| `lang-yaml.cjs` | Development-only reader for the plugin's language files (src/main/resources/lang/ .yml and the server's lang/ .yml overrides), used by the dev mock server and the Node check harnesses. | Node |
| `line-pixels.cjs` | The line of the page, pixel by pixel (used by web-line-acceptance.cjs and wiki-site-acceptance.cjs). | Node |
| `M34bReloadSize.java` | M34b, section 5.3: how long it takes, and how much memory it needs, to read and validate a large configuration. | Java only |
| `real-proxy-acceptance.cjs` | Real-proxy acceptance: the plugin as built on a real Velocity, with real backends (NanoLimbo) and a bot player (mineflayer). | a real Velocity proxy and the plugin jar (not run by the suite) |
| `text-tools-runtime.cjs` | The text tools without a browser (optional tool, like web-validation-runtime.cjs): runs js/text-format.js in Node. | Node |
| `timed.cjs` | Two rules for what depends on how fast the computer is (used by web-line-acceptance.cjs and real-proxy-acceptance.cjs). | Node |
| `web-animation-acceptance.cjs` | Animation creator browser acceptance (optional tool, like web-show-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node |
| `web-branches-acceptance.cjs` | M43d browser acceptance (optional tool, like web-parts-acceptance.cjs): drives the actions that hold lists of their own in the real Weditor page in a real Chromium against the dev mock server: a choice, a draw, a repeat and "for each... | Node |
| `web-events-acceptance.cjs` | M43e browser acceptance (optional tool, like web-m16-acceptance.cjs): drives the events, conditions and settings of M43e in the real Weditor page in a real Chromium against the dev mock server, whose definitions are... | Node |
| `web-layout-snapshot.cjs` | M17a: layout snapshots of Weditor, to prove that a stylesheet change moves nothing it did not mean to move. | Node, playwright with Chromium (not run by the suite) |
| `web-line-acceptance.cjs` | One surface and one line, browser acceptance (optional tool, like web-show-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node |
| `web-screens-acceptance.cjs` | Menu, dialog and sidebar creator browser acceptance (optional tool, like web-animation-acceptance.cjs): drives the real Weditor page in a real Chromium against the dev mock server. | Node |
| `web-style.cjs` | M42: Weditor's stylesheet as the browser gets it. web/style.css lists the files of web/css as @import lines, and the plugin (StyleSheet.java) sends them as one; the mock server, the public Wiki's build and the checks do the same here. | Node |
| `WebSources.java` | M22: Weditor's page script is split into src/main/resources/web/js/*.js, loaded by index.html in a fixed order. | Java only |
| `WindowPeek.java` | M44c, for the checks: the screen of a player who uses the chat editor, with what is open on it and ways to press it. | Java only |

