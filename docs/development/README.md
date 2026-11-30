# Developer documentation

Design notes, scope documents and acceptance records for each milestone, for people working on VelocityConduit itself.
If you run the plugin on a server, start with the [README](../../README.md) instead.

- [Milestones and validation status](MILESTONES.md): every milestone, what it shipped and how it was checked.
- [Changelog](../../CHANGELOG.md): what each release changed, with upgrade notes.
- [Contributing](../../CONTRIBUTING.md): building, the regression suite and how to cut a release.
- [Extending VelocityConduit](../EXTENDING.md): adding a command type, action, condition, trigger event or trigger setting.

## Design documents by milestone

- [M8: In-game Configuration Editor](../M8_ADMIN_CONFIG_EDITOR.md)
- [M9: Quality-of-Life Scope](../M9_QUALITY_OF_LIFE_SCOPE.md)
- [M10: Visual Configuration Studio](../M10_WEB_EDITOR_SCOPE.md)
- [M10: Web Editor UI/UX Implementation Notes](../M10_UI_UX_IMPLEMENTATION.md) — Explorer navigation, trigger-chain visualization, control hierarchy, validation feedback, and YAML-source consistency.
- [M11: Validation Reliability and Type Extensibility](../M11_VALIDATION_TYPE_EXTENSIBILITY_SCOPE.md)
- [M12: Backup Browser and Safe Restore](../M12_BACKUP_RESTORE_SCOPE.md) — shipped in beta.5 (Chat and Weditor backup browsing and restore, covered by `M12aCheck`–`M12dCheck`); detailed real-proxy restore scenarios are still to be documented.
- [M13: Built-in Wiki, i18n, and Configs](../M13_BUILTIN_WIKI_CONFIGS_SCOPE.md) — English/Vietnamese Weditor localization with a language selector, an offline built-in Wiki with short guides and search ([implementation note](../M13AB_I18N_WIKI.md); detailed Type/Event guides deferred), a Configs tab that keeps all `editor.web.*` settings read-only, and automatic Legacy/Raw/MiniMessage detection.
- [M13F: Editor Core Unification](../M13F_EDITOR_CORE_UNIFICATION_SCOPE.md) — one editor core for Chat and Weditor: registries for command types, events, conditions and actions, nested steps and subcommands, failure handlers, and a reworked Commands/Triggers UI. Automated regression passes; the project owner reports that the integrated build was tested on a real Velocity proxy on 2026-11-07 with no issues observed. Detailed scenario coverage and real-browser acceptance remain to be documented ([acceptance record](../M13F_ACCEPTANCE.md)).
- [M14: Chat Editor Overhaul](../M14_CHAT_EDITOR_OVERHAUL_SCOPE.md) — the in-game editor for players: a button menu, one-row lists, key-value forms, clickable action/step/subcommand screens, a short review and apply screen and a simple visualised flow; the console keeps the typed syntax.
- [M15: Quality of Life — Import/Export, State Recovery and Connection](../M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md) — YAML export ([M15a](../M15A_EXPORT_DESIGN.md)) and import ([M15b](../M15B_IMPORT_DESIGN.md)) through the draft, review and apply path; Weditor workspace and unsaved-input recovery ([M15c](../M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md), [draft tabs and apply](../M15C_DRAFT_TABS_APPLY_DESIGN.md), [opt-in draft journal](../M15C_DRAFT_JOURNAL_DESIGN.md)); easier connecting and reconnecting ([M15d](../M15D_CONNECTION_DESIGN.md), [reconnect and expiry](../M15D_RECONNECT_AND_EXPIRY_DESIGN.md), [opt-in short sign-in code](../M15D_SHORT_CODE_DESIGN.md)). Implemented at code level; real-browser and real-proxy checks are listed in the [acceptance record](../M15_ACCEPTANCE.md).
- [M16: Integration Overhaul](../M16_INTEGRATION_OVERHAUL_SCOPE.md) — an Integration Manager for VeloAuth and the proxy itself ([M16a](../M16A_INTEGRATION_MANAGER_DESIGN.md)), configuration, the `integrations` command and failure isolation ([M16b](../M16B_CONFIG_COMMANDS_ISOLATION_DESIGN.md)), a placeholder registry with integration contributions ([M16c](../M16C_PLACEHOLDERS_AND_CONTRIBUTIONS_DESIGN.md)), proxy facts as placeholders ([M16d](../M16D_PROXY_FACTS_DESIGN.md)) and a read-only Integrations view with docs ([M16f](../M16F_VISIBILITY_AND_DOCS_NOTE.md)). Implemented at code level; see the [acceptance record](../M16_ACCEPTANCE.md).
- [M17F: Command and Trigger Extensions](../M17F_COMMAND_TRIGGER_EXTENSIONS_SCOPE.md) — new vocabulary in waves; M17F.1 done: player variables, command triggers that can stop a command, backend server status, `connect` / `tablist` / `clear_title` / `kick`, `time` / `chance` / `client_version` / `run_count`, clock and random placeholders, the `kicked` event and `/lobby`-style server shortcuts; M17F.2 done: resource packs, `transfer`, server added/removed events, `locale` / `client_brand` / `server_online`, `%run_count:%`, `%proxy_uptime%`, command arguments on request and `alias` commands; M17F.3 done: `run_random`, `last_seen`, `locale_change`.
- [M17: Polishing & Wiki Update](../M17_POLISHING_WIKI_UPDATE_SCOPE.md) — shipped in beta.8: one consolidated Weditor layout, phone and wide-screen fixes, Wiki reference pages generated at run time from the registries, and documentation/tooling upkeep.
- M18: Safe limits on conditions, groups and actions — shipped in beta.9: a trigger's condition tree, action lists and console steps are now capped (and the limits are enforced on load, by the editor and in the web page); no separate scope document, see the [changelog](../../CHANGELOG.md).
- [M19: GitHub-inspired Weditor layout](../M19_WEDITOR_GITHUB_UI_SCOPE.md) — shipped in beta.10: a left navigation rail (a bottom tab bar on phones), an Explorer styled like a code browser with a path breadcrumb, and Review & apply as a side panel with a line-by-line diff, so the Explorer and the editor stay usable while you review.
- [M20: Trigger run history](../M20_TRIGGER_RUN_HISTORY_SCOPE.md) — every trigger decision (ran, skipped and why, failed, chain stopped) kept in memory and shown by `/velocityconduit history` and, in Weditor, in a Recent runs section beside each trigger.
- [M21: Light theme](../M21_LIGHT_THEME_SCOPE.md) — a light theme beside the dark one, automatic or chosen; every colour a theme token.
- [M22: Page script split](../M22_WEDITOR_SCRIPT_SPLIT_SCOPE.md) — `app.js` split into twenty files in `web/js/`; which file holds what, and the load-order rule.
- [M23: APCA palette and icons](../M23_APCA_PALETTE_AND_ICONS.md) — how the text colours were measured and tuned, the targets, and which buttons carry an icon.
- [M24: Conduit identity and comfort](../M24_CONDUIT_IDENTITY_AND_COMFORT.md) — the flow colour, the background motif, the theme animation and the softer light theme.
- [M25: Unified dropdowns](../M25_UNIFIED_DROPDOWNS.md) — every select drawn by one control, and how new ones are picked up.
- [M26: Relay mode](../M26_RELAY_MODE_SCOPE.md) — Weditor without an open port: the proxy connects out to a relay, end-to-end encrypted with a key only the link carries; the relay itself is in [relay/](../../relay/README.md).
- [M27: Settings that follow upgrades, and security reinforcement](../M27_UPGRADES_AND_HARDENING_SCOPE.md) — `config.yaml` migration on start, values inserted and never expanded, no injection into console commands, web headers.
- [M28: Public Wiki](../M28_PUBLIC_WIKI_SCOPE.md) — the Wiki as a static site built from the sources ([wiki-site/](../../wiki-site/README.md)), and the relay's `/wiki`.
- [M29: Floating Wiki](../M29_FLOATING_WIKI_SCOPE.md) — the Wiki in a movable window beside the editor, and how it shares the renderer with the Wiki tab.
- [M30: Chat and Weditor parity](../M30_CHAT_WEDITOR_PARITY_SCOPE.md) — what each editor gained so both do the same, and what stays in one on purpose ([the matrix](../M13F_PARITY_MATRIX.md)).
- [M31: Command dry run](../M31_COMMAND_DRY_RUN_SCOPE.md) — what typing a line does, read by the tree the proxy registers.
- [M32: Public API](../M32_PUBLIC_API_SCOPE.md) — proposed: a small, versioned Java API for other plugins (read, act where the admin allows it, observe, contribute events, placeholders and conditions), its start-up window, safety rules, packaging and the open decisions.
