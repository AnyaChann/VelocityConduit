# M13a/M13b — Weditor i18n and the built-in Wiki: implementation note

**Status:** implemented at code level on `claude/fervent-tesla-uv13pj`. Maven build, the Java checks, the jsdom runtime check and the Chromium + axe-core acceptance against the dev mock server pass in the development container. A pass against the plugin running on a real Velocity proxy is still to be done.
**Scope:** [M13 Built-in Wiki and Configs](M13_BUILTIN_WIKI_CONFIGS_SCOPE.md), sections 5, 6 and 11.

## M13a — internationalization

| Part | Where |
|---|---|
| Language files: nested YAML, one per language, shared by the whole plugin (`{name}` parameters, `key.one` / `key.other` plural forms, `meta.name`) | bundled: `src/main/resources/lang/<code>.yml`; server: `plugins/velocityconduit/lang/<code>.yml` |
| Catalog: discovers bundled files, applies the server folder, merge rules and warnings | `com.bachcter.velocityconduit.i18n.LanguageCatalog`, reloaded by `/velocityconduit reload` |
| Helper: `t(key, params)`, `tn(key, count, params)`, number formatting through `Intl`, English fallback | `app.js`, section "M13a: internationalization" |
| Shell text in `index.html` | `data-i18n="key"` (text) and `data-i18n-attr="attr:key;…"` (`aria-*`, `title`, `placeholder`, `alt` only) |
| Language selector | top bar, `#locale-select`; each language is named in its own language |
| Served routes | `GET /i18n/index.json` (default and available languages), `GET /i18n/<code>.json` (one language as a flat map), generated from the catalog by `WebServer.languagePayload` |

Behaviour:

- **First visit** uses the first supported `navigator.languages` entry, otherwise English. An explicit choice is stored as the language code only (`localStorage["vc-weditor-locale"]`) and wins on later visits. No session, pairing, apply or CSRF value is ever stored with it.
- **Fallback.** A key missing in the active locale uses English; a key missing everywhere is shown as readable words (for example `Some missing key`), never as `configs.save`. An unknown or unloadable locale falls back to English. Boot waits for the bundle and still boots if it cannot be fetched.
- **Switching language** re-renders only the localized views from memory: the shell, the session area, the sign-in gate, the open Configs form (the values being edited are kept) and the open Wiki page. It sends nothing to the server and never touches the Commands/Triggers draft.
- **Safety.** Translated text and parameters are only assigned through `textContent` or attributes. YAML keys, event/action ids, file names and configuration values are never translated.

Coverage in this slice: the shell and navigation, the sign-in gate, the session area, the Configs tab (labels, help, groups, read-only connection group, validation messages, review, banners, toasts, plural counters) and the Wiki. The Commands/Triggers/Backups screens and server diagnostics followed in steps 4 and 5 (below). The server's detailed `/api/help` workflows are shown in the Wiki as an English page with a note in other locales.

### Adding a language without code changes (step 1 of the plugin-wide i18n plan)

- **Server owner:** drop `plugins/velocityconduit/lang/<code>.yml` (copy of `en.yml`, translated, `meta.name` set) and run `/velocityconduit reload`. Optional Wiki pages go to `lang/wiki/<code>/<page>.md`. The page lists the language on its next load.
- **Contributor:** add `src/main/resources/lang/<code>.yml` and `docs/wiki/<code>/*.md`; the catalog finds bundled files by listing the folder.
- **Merge rules:** a server file named like a bundled language overrides only the keys it contains; any other code adds a language. Keys English does not know are ignored; a message whose `{placeholders}` differ from English is ignored (English is shown) so a translation cannot render broken text; a file that is not valid YAML, too large (1 MiB; it was 256 KiB) or wrongly named is skipped. Every such case is a reload **warning**, never an error. Untranslated messages fall back to English; a new language's missing count is reported once per reload.
- Wiki page and group titles are messages too (`wiki.page.<id>.title`, `wiki.page.<id>.summary`, `wiki.group.<id>`); `docs/wiki/index.json` holds only structure.
- The page has no language list of its own: `SUPPORTED_LOCALES` was removed and `index.html` lists English only until `/i18n/index.json` loads. With one language the picker is hidden.

### Chat editor and console (step 2)

- `com.bachcter.velocityconduit.i18n.Messages.tr(source, key, name, value, ...)` resolves a message for whoever reads it: a `Player` gets their Minecraft client language (`getEffectiveLocale()`) when `language.follow-client` is true and the language is available, otherwise `language.default`; the console and other sources get `language.default`. A client language the server does not have falls back to `language.default`, while a player who chose English keeps English. `Messages.server(key, ...)` uses `language.default` for text with no single reader.
- `config.yaml` gains `language.default` (default `en`) and `language.follow-client` (default `true`); an unknown language or a non-boolean is a reload warning and the default is used. Older files without the section keep working.
- Converted: every chat/console sentence of `EditorCommand` (lists, detail, forms, steps, subcommands, actions, confirm/cancel, drafts, diff/flow/dry run headings, backups, trigger form, usage), `WebCommand`, `ReloadCommand`, `StateCommand`, the `/velocityconduit` root/info/commands/triggers/debug replies, the command permission and players-only replies, and the `message_other_player` / console-step errors — about 300 `chat.*` messages, in English and Vietnamese. Command syntax, definition names, YAML keys and ids are parameters, never part of a translation.
### Registry text (step 3)

- `com.bachcter.velocityconduit.i18n.RegistryText.defaults(RegistrySet)` turns every display text of the registries into a key derived from the id (124 for the built-ins): event labels, descriptions, notes and groups; condition phrases (`label`, `negLabel`), help, group operators and the subject; trigger setting labels, help, options and groups; action field help; action list labels and help; command field help. The English stays in the registrations; `LanguageCatalog` adds it to the English catalog, so `en.yml` holds no `registry.*` key and a new registration needs no language edit. `vi.yml` translates all of them.
- The server still sends registry text in English, because the same text drives logic (grouping settings, events and conditions). Weditor translates it where it is shown with `tx(text)`, and the chat editor with `Messages.text(source, text)`: both find the key whose English value it is and show its translation, or the English when there is none. Text that is not registry text passes through unchanged.
- Covered in Weditor: event cards and their groups and notes, the settings groups and their help, trigger setting labels, help and options, condition phrases, group names and help and the sentence subject, action and command field help (placeholders and tooltips), action list tabs and the flow view's labels. In chat: the command form's field help.
- Checks: `M13I18nWikiCheck` verifies the keys, that the English catalog holds them, that identical English texts translate identically in every language, that `en.yml` does not copy them, that a new registration gets a key from its id, and that the Node mirror `tools/check/fixtures/registry-en.json` is in sync. The jsdom check covers `tx()`; the browser acceptance opens a trigger in Vietnamese and checks its event labels and settings groups.
- The sentences Weditor builds around the registry text ("Runs only if …", "(optional)", "Settings", flow summaries) were moved to keys in step 5.

### Core messages (step 4)

- `com.bachcter.velocityconduit.i18n.Text` is a message as a stable key plus named parameters. `english()` renders exactly the sentence the code produced before it had a key, so logs, reports and every existing regression check see the same text; `render(language)` renders it for a reader, and a parameter may itself be a `Text` (for example the word "command"/"trigger") rendered in the same language. `Text.raw` carries text without a key (a library's exception message) unchanged.
- Carriers: `Problems.warn/error(where, Text[, identity])` (the entry keeps `message` = English and gains `text`); `EditorOperationException`, `EditorPermissionException` and `ConfigConflictException` take a `Text`; parser refusals throw `Text.Refusal` (an `IllegalArgumentException`); `EditorBrowser.Failure`, `EditorFeedback` and `ManagedFileWriter.Outcome` (`errorText`) carry one; `WebServer.error(exchange, status, Text)` answers `{message, text: {key, params}}`.
- 383 `diag.*` messages, English and Vietnamese: the parsers and validators (`TriggerFactory`, `ActionParser`, `CommandValidator`, `ConditionParser`, `ProxyConditionParser`, `CommandFactory`, `ConsoleCommandType`, `CommandsManager`, `ConfigManager`, `WebConfig`, ...), the editor core's refusals (`TriggerEditor`, `EditorService`, `EditorBrowser`, `SubcommandForms`, `StepLists`, `ActionLists`, `CommandForms`, `BackupService`, `ConditionRegistry`), the file writer's outcomes and every web API error. They were converted by a checked tool that rebuilt each English sentence from the new template and parameters; the full regression suite, which compares many of these sentences, is unchanged.
- Shown in the reader's language: chat (`Messages.render(source, …)` for refusals, validation rows, reload problems and backup problems), Weditor (`diagText()` for API errors, `feedbackDetail()` for validation rows in Review, toasts, backups and the Configs diagnostics and apply errors). The diagnostic `code` from M11 (which field a problem is about) is unchanged and separate from the message key.
- What step 4 left in English (diff, flow and dry-run line bodies, server logs, `%failure_reason%`, writer-outcome messages, the catalog's own warnings) was translated in step 6, below.
- Guard: `M13I18nWikiCheck` fails when a `problems.error/warn`, an editor exception, a `Failure` or a web API error is written as a literal sentence again, when a `diag.*` key is missing, or when a caller does not pass a parameter its template names. `M8hCheck` shows a core refusal in Vietnamese in chat; the jsdom check covers `diagText()` and `feedbackDetail()`.
- Guard: `M13I18nWikiCheck` fails when a `Component.text("…")` or `error(…, "…")` in the Java code holds a sentence, when a `chat.*` key used in Java is missing, or when an English key is unused. `M8hCheck` drives the real chat editor with `language.default: vi`; the existing chat regression checks (M8g, M8h, M9c, M12b) still see the original English text because the default is English.

## M13b — Wiki shell and short content

| Part | Where |
|---|---|
| Authored pages | `docs/wiki/<locale>/<id>.md` (English and Vietnamese) |
| Index: groups, pages, ready/planned status (titles and summaries are messages in the language files) | `docs/wiki/index.json` |
| Packaging | `pom.xml` copies `docs/wiki` to `web/wiki` in the JAR |
| Served routes | `GET /wiki/index.json`, `GET /wiki/<locale>/<id>.md` (allow-listed shapes; a page in the server's `lang/wiki/<locale>/` wins over the bundled one; no traversal) |
| Renderer, navigation and search | `app.js`, section "M13b: built-in offline Wiki" |

The former **Help** tab is now the **Wiki** tab (same `#help-tab` / `#help-host` elements and `state.helpOpen`, so saved workspaces still reopen it). The open page is remembered in the workspace snapshot.

Ready pages: Overview and getting started, Commands and Triggers, Step-by-step workflows (the server's `/api/help` content), Configs tab (including why `editor.web.*` is read-only and how to change it outside the session), Message formats (Legacy/Raw/MiniMessage, escapes, `useLegacyColours` deprecation), Backups and recovery, Language and translations.

Reserved (status `planned`, shown as **Coming later**): Command types, Action types, Trigger events, Conditions, Trigger chains, Placeholders and limits, Worked examples. **The long-form reference articles are not written; the Wiki is not complete.**

Behaviour:

- Works offline: everything is served from the plugin; no CDN, GitHub or documentation site is contacted.
- Markdown subset: `#`–`###` headings with stable anchors, paragraphs, `-` and `1.` lists, `>` notes, fenced code blocks (with a Copy button that only copies text), pipe tables, `` `code` ``, `**bold**`, `*emphasis*` and links. Every node is created with `textContent`; raw HTML in a page is shown as text. Only `https://`/`http://` links (opened with `noopener noreferrer`) and in-Wiki links (`page`, `page#anchor`, `#anchor`) become links; anything else, such as `javascript:`, stays plain text.
- Navigation: a grouped index in the sidebar, an **All pages** overview, an "On this page" list for longer pages, and a link back to the index on every page.
- Search: local, case- and diacritic-insensitive full-text search over titles, summaries and the ready pages of the current locale, with a no-results state.
- A page missing in the active locale shows the English page with a note; a missing or unreadable page, or a missing index, shows a clear message while the rest of Weditor keeps working.

## Checks

- `M13I18nWikiCheck` (in both regression runners): discovery of bundled languages through the real `LanguageCatalog`, the server-folder merge rules (new language, override, broken/misnamed files, placeholder mismatch, unknown keys, Wiki page override, no path escape), bundle key parity and `{parameter}` parity, no markup in values, every key used by `app.js`/`index.html` exists and no key is unused, selector/fallback/persistence wiring, no HTML assignment in the i18n/Wiki code, Wiki index and page completeness per locale, in-Wiki link targets, no active markup in pages, the allow-listed static routes, and the packaged resources.
- `web-validation-runtime.cjs` (jsdom): interpolation, plural forms, Vietnamese lookup, English fallback, no raw keys, locale normalization, and the Markdown renderer's escaping and link allow-list.
- `web-browser-acceptance.cjs` (Chromium + axe-core, dev mock server): Wiki navigation, in-page links, search and no-results, reserved pages, switching to Vietnamese and back without any server request, language and page surviving a reload, only the language code in browser storage, a missing Wiki not breaking the rest of Weditor, and no WCAG 2 A/AA violations on the Wiki in both languages.
- `M10eCheck`'s hostname-rejection source check now looks for the gate key in `app.js` and its English text in the language catalog.
- The dev mock server and Node harnesses read the YAML language files through `tools/check/lang-yaml.cjs` (same merge rules); `VC_MOCK_LANG_DIR` points the mock at a server language folder. The browser acceptance drops a partial `de.yml` and a German Wiki page there and checks they appear with English fallback.

### Weditor screens (step 5)

- Every sentence of the Commands, Triggers and Backups screens in `app.js` is now a `ui.*` message (about 620, English and Vietnamese): the Explorer and its file actions, definition detail, flow stages and chain map, command forms, steps and subcommands, action lists and previews, the trigger settings and condition builder (including the "Runs only if …" sentence and the live test), the dependency tree, Review & apply, the console hand-off, draft and unsaved-input guards, dialogs, the backups browser and restore, relative times and status texts. Counts use plural forms (`tn("ui.count.action", n)`, `ui.backups.savedVersions`, `ui.time.hoursAgo`) instead of adding an English "s".
- Done by a checked JavaScript converter that only touches display positions (`text:`, `title:`, `placeholder:`, `aria-label`, `toast(…)`, button and dialog labels, `textContent =`, …) and rebuilds each English sentence from its template, then by hand for the rest. Strings that drive logic stay as they are: keyboard keys, CSS selectors and classes, editor area identifiers (shown through `areaLabel()`), field keys, cache and grouping keys, wiki status values.
- Two functions keep a local variable named `t` (a trigger); they call `i18nT()`, the same lookup under another name.
- Switching language now also redraws the Explorer and the draft banner from memory, and re-reads the open definition (a GET, no draft change) when nothing typed is waiting to be saved.
- Checks: `M13I18nWikiCheck` fails when a display property, toast or error box in `app.js` holds a literal sentence (a config-value example such as `off / 365d` is allowed) and counts keys named as plain strings (stage kickers, area names). The source-scanning checks in `M10eCheck`/`M10cCheck` now accept a text either in `app.js` or under a key `app.js` uses (`uiText()`). The browser acceptance opens a trigger in Vietnamese and requires its own headings in Vietnamese with no English heading left.

### The rest (step 6)

- **Diff, flow preview and dry run.** `FlowPreview.Line`, `DryRun.Line` and `DraftDiff` produce `Text` (`preview.*`, about 110 messages); `text()`, `render()`, `warnings()` and `notes()` still answer the English, so callers and checks are unchanged. The chat editor renders each line in the reader's language and keeps colouring by the English state tag; the state words themselves (`[PASS]`, `[UNKNOWN]`, ...) are `preview.state.*`. Weditor's Review diff gets `lineTexts` and `beforeText`/`afterText`; the flow view gets `message` and `warningTexts`. `Text.join(separator, parts)` builds a list whose parts may be translated (the dry run's limits).
- **`%failure_reason%` and `%error%`.** `ActionOutcome` carries a `Text`; a command action's failure is `runtime.commandFailed`. The trigger handler inserts the reason in the language of the player it runs for (the server's language without one). `Text.LocalizedState` / `Text.LocalizedIO` are translatable `IllegalStateException` / `IOException`; `%error%` names the standard exception they extend.
- **Server logs.** Startup, reload, registration, web listener, state store, VeloAuth, chain and sequence messages are `log.*` keys rendered with `Messages.server(...)` in `language.default` (about 110). Startup lines printed before `config.yaml` is read are English. The configuration report prints each problem's `Text`.
- **Language-catalog warnings.** They are produced while the catalog loads, so rendering their English through the catalog would loop. `Problems.warn(where, english, text)` stores the English sentence as written and the `log.lang.*` key beside it; the reload report shows the reader's language.
- **Outcome-derived messages.** File create/rename/delete (`DefinitionFileManager.Mutation`), hot toggles, the console apply/restore/delete confirmations (`ApplyResult`, `BackupRestoreResult`, `FileDeleteResult`), backup restore results and refusals (`BackupService`), the writer's own failures (`ManagedFileWriter`), the chat editor's confirm/cancel refusals (`OperationRegistry`), the JSON body parser, `key=value` field parsing, dry-run fact parsing, the condition live test, trigger-setting conflicts (`TriggerSchema`, `TriggerEventRegistry`), the mixed-format warning, the web start refusal and config-apply warnings all carry `Text` and answer `{message, text}` to Weditor (`serverMessage()` in `app.js`).
- **Step-by-step guides.** `/api/help` reads its text from `help.api.*`; Weditor shows the reader's language by looking the English up in the catalog (`helpT()`), so the "English only" note on that Wiki page is gone.
- Not translated on purpose: command syntax and usage lines, YAML keys and values, condition and action summaries written in YAML terms (`server = lobby AND ...`, `delay 2s`), `DEBUG` lines of `/velocityconduit debug`, programming errors raised while registering an extension, exception messages from Java or libraries, and the warning header the plugin writes into `state.json`.
- Check: `M13I18nWikiCheck` counts `log.*`, `preview.*`, `runtime.*` and `help.api.*` keys named in the Java code as used, requires every `{placeholder}` of a `Messages.server(...)` or `Text.of(...)` key to be passed by its caller, and renders a flow line, a dry-run line with a joined list, a diff line, a failure reason, a log line and the loader's warnings in Vietnamese while their English stays exactly as before.

## Remaining

- Real-browser pass against the plugin itself and a real-proxy pass.
- The long-form reference articles (follow-up milestone).
