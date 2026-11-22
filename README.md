# VelocityConduit

**Current pre-release:** `1.2.0-beta.10`

VelocityConduit is a Velocity proxy plugin for configurable commands and event-driven triggers. It supports YAML-defined actions, conditions, sequences, scheduled/event triggers, and in-game and web-based configuration editors.

## Highlights

- Define custom commands and event-driven triggers using YAML.
- Compose actions into sequences and control execution with conditions, limits, and trigger chains.
- Configure and review changes through the in-game editor or the visual web editor.
- Validate configuration and apply edits through guarded workflows with backups and rollback protections.

## Quick start

Download the jar (and its `.sha256` checksum) from the [Releases page](https://github.com/AnyaChann/VelocityConduit/releases), or build it yourself with JDK 17+ and Maven 3.9+:

```bash
mvn clean package
```

The jar is created at `target/velocity-conduit-1.2.0-beta.10.jar`. Install it in the Velocity proxy's plugins directory and start the proxy to create its data directory at `plugins/velocityconduit/`.

For configuration details, command usage, editor setup, and operational safety, start with the [Configuration and Administration Reference](docs/CONFIGURATION_REFERENCE.md).

## Documentation

- **Using the plugin**
  - [Configuration and Administration Reference](docs/CONFIGURATION_REFERENCE.md) — YAML structure, actions, conditions, triggers, chains, commands, editor setup, and safety notes.
  - [Extending VelocityConduit](docs/EXTENDING.md) — developer checklist for adding a command type, action, condition, trigger event or trigger setting.
- **Design and implementation**
  - [M8: In-game Configuration Editor](docs/M8_ADMIN_CONFIG_EDITOR.md)
  - [M9: Quality-of-Life Scope](docs/M9_QUALITY_OF_LIFE_SCOPE.md)
  - [M10: Visual Configuration Studio](docs/M10_WEB_EDITOR_SCOPE.md)
  - [M10: Web Editor UI/UX Implementation Notes](docs/M10_UI_UX_IMPLEMENTATION.md) — Explorer navigation, trigger-chain visualization, control hierarchy, validation feedback, and YAML-source consistency.
  - [M11: Validation Reliability and Type Extensibility](docs/M11_VALIDATION_TYPE_EXTENSIBILITY_SCOPE.md)
  - [M12: Backup Browser and Safe Restore](docs/M12_BACKUP_RESTORE_SCOPE.md) — shipped in beta.5 (Chat and Weditor backup browsing and restore, covered by `M12aCheck`–`M12dCheck`); detailed real-proxy restore scenarios are still to be documented.
  - [M13: Built-in Wiki, i18n, and Configs](docs/M13_BUILTIN_WIKI_CONFIGS_SCOPE.md) — English/Vietnamese Weditor localization with a language selector, an offline built-in Wiki with short guides and search ([implementation note](docs/M13AB_I18N_WIKI.md); detailed Type/Event guides deferred), a Configs tab that keeps all `editor.web.*` settings read-only, and automatic Legacy/Raw/MiniMessage detection.
  - [M13F: Editor Core Unification](docs/M13F_EDITOR_CORE_UNIFICATION_SCOPE.md) — one editor core for Chat and Weditor: registries for command types, events, conditions and actions, nested steps and subcommands, failure handlers, and a reworked Commands/Triggers UI. Automated regression passes; the project owner reports that the integrated build was tested on a real Velocity proxy on 2026-11-07 with no issues observed. Detailed scenario coverage and real-browser acceptance remain to be documented ([acceptance record](docs/M13F_ACCEPTANCE.md)).
  - [M14: Chat Editor Overhaul](docs/M14_CHAT_EDITOR_OVERHAUL_SCOPE.md) — the in-game editor for players: a button menu, one-row lists, key-value forms, clickable action/step/subcommand screens, a short review and apply screen and a simple visualised flow; the console keeps the typed syntax.
  - [M15: Quality of Life — Import/Export, State Recovery and Connection](docs/M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md) — YAML export ([M15a](docs/M15A_EXPORT_DESIGN.md)) and import ([M15b](docs/M15B_IMPORT_DESIGN.md)) through the draft, review and apply path; Weditor workspace and unsaved-input recovery ([M15c](docs/M15C_WORKSPACE_AND_INPUT_RECOVERY_DESIGN.md), [draft tabs and apply](docs/M15C_DRAFT_TABS_APPLY_DESIGN.md), [opt-in draft journal](docs/M15C_DRAFT_JOURNAL_DESIGN.md)); easier connecting and reconnecting ([M15d](docs/M15D_CONNECTION_DESIGN.md), [reconnect and expiry](docs/M15D_RECONNECT_AND_EXPIRY_DESIGN.md), [opt-in short sign-in code](docs/M15D_SHORT_CODE_DESIGN.md)). Implemented at code level; real-browser and real-proxy checks are listed in the [acceptance record](docs/M15_ACCEPTANCE.md).
  - [M16: Integration Overhaul](docs/M16_INTEGRATION_OVERHAUL_SCOPE.md) — an Integration Manager for VeloAuth and the proxy itself ([M16a](docs/M16A_INTEGRATION_MANAGER_DESIGN.md)), configuration, the `integrations` command and failure isolation ([M16b](docs/M16B_CONFIG_COMMANDS_ISOLATION_DESIGN.md)), a placeholder registry with integration contributions ([M16c](docs/M16C_PLACEHOLDERS_AND_CONTRIBUTIONS_DESIGN.md)), proxy facts as placeholders ([M16d](docs/M16D_PROXY_FACTS_DESIGN.md)) and a read-only Integrations view with docs ([M16f](docs/M16F_VISIBILITY_AND_DOCS_NOTE.md)). Implemented at code level; see the [acceptance record](docs/M16_ACCEPTANCE.md).
  - [M17F: Command and Trigger Extensions](docs/M17F_COMMAND_TRIGGER_EXTENSIONS_SCOPE.md) — new vocabulary in waves; M17F.1 done: player variables, command triggers that can stop a command, backend server status, `connect` / `tablist` / `clear_title` / `kick`, `time` / `chance` / `client_version` / `run_count`, clock and random placeholders, the `kicked` event and `/lobby`-style server shortcuts; M17F.2 done: resource packs, `transfer`, server added/removed events, `locale` / `client_brand` / `server_online`, `%run_count:%`, `%proxy_uptime%`, command arguments on request and `alias` commands; M17F.3 done: `run_random`, `last_seen`, `locale_change`.
  - [M17: Polishing & Wiki Update](docs/M17_POLISHING_WIKI_UPDATE_SCOPE.md) — shipped in beta.8: one consolidated Weditor layout, phone and wide-screen fixes, Wiki reference pages generated at run time from the registries, and documentation/tooling upkeep.
  - M18: Safe limits on conditions, groups and actions — shipped in beta.9: a trigger's condition tree, action lists and console steps are now capped (and the limits are enforced on load, by the editor and in the web page); no separate scope document, see the [changelog](CHANGELOG.md).
  - [M19: GitHub-inspired Weditor layout](docs/M19_WEDITOR_GITHUB_UI_SCOPE.md) — shipped in beta.10: a left navigation rail (a bottom tab bar on phones), an Explorer styled like a code browser with a path breadcrumb, and Review & apply as a side panel with a line-by-line diff, so the Explorer and the editor stay usable while you review.
- **Project tracking**
  - [Milestones and validation status](docs/development/MILESTONES.md)
  - [Changelog](CHANGELOG.md)

## Project status

`master` contains M13 (Weditor languages, the offline Wiki, the Configs tab and per-message format detection), M13F (one editor core for Chat and Weditor), M14 (the Chat editor overhaul), M15 (export/import, workspace recovery, easier connecting) and M16 (the integration overhaul), the Web Editor polish of beta.7, M17 and M17F from the `1.2.0-beta.8` pre-release (one consolidated layout, layout polish, the generated Wiki reference, CI, the "When it runs" step, every placeholder on the Wiki, logins from any login plugin, and new actions/conditions/placeholders/events), and, for the `1.2.0-beta.9` pre-release, M18 (safe limits on conditions, groups and actions) plus a **breaking change**: `auth_success` is replaced by three per-source login events (`veloauth_auth_success`, `online_mode_auth_success`, `external_auth_success`), and a chip-based "Starts when" event picker, events grouped by source, a back-to-top button and a foldable Explorer, and, for the `1.2.0-beta.10` pre-release, M19 (Weditor's GitHub-inspired layout: navigation rail, code-browser Explorer, Review & apply side panel with a line diff) and the first release published by the release workflow.

The full automated regression suite passes (`tools/check/run.ps1` on Windows, `tools/check/run.sh` elsewhere; both run the same checks). From M17d it also runs in GitHub Actions on every push to `master` and every pull request (`.github/workflows/checks.yml`). The project owner reports that the integrated build was tested on a real Velocity proxy on 2026-11-07 with no issues observed. This is a general smoke-test report rather than a documented, exhaustive scenario matrix; real-browser acceptance and real VeloAuth integration testing remain outstanding. See the [milestone tracker](docs/development/MILESTONES.md).

Upgrading from beta.9 needs no changes (beta.10 changes only the web editor). Upgrading from beta.8 (or older): see the upgrade notes of each version in the [changelog](CHANGELOG.md) — beta.9 has a breaking change for `on: auth_success` triggers. The Wiki's reference pages for command types, actions, events, conditions and placeholders are generated from the plugin's registries (M17c).

## Credits

VelocityConduit's original command/trigger vocabulary and plugin concept were inspired by **VelocityCommands** by **Daniel Banks (Dann)** ([website](https://danielbanks.me/)). VelocityConduit is an independent project with its own package namespace, architecture, and codebase, maintained by **BachCter** with development and coding-agent workflow assistance from **Claude (Anthropic)**, **OpenAI Codex**, and **Paperclip** (self-hosted). It is not affiliated with or endorsed by the original author.

## License

[MIT](LICENSE)
