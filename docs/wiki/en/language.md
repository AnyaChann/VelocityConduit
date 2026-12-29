# Language and translations

The letters in the top bar, **EN** or **VI**, are the language of Weditor. Press them to choose another one. English and Vietnamese are included.

## How the language is chosen

1. A language you picked before is used again.
2. Otherwise the first supported language of your browser is used.
3. Otherwise the interface falls back to English.

The choice is only a display preference stored in this browser. It never contains your session or any code. Switching language does not reload data, discard a draft or change the server.

## What is translated

- **Weditor:** the navigation, the Configs tab, this Wiki and the shared interface text.
- **Server log:** startup, reload and runtime messages use `language.default`. Lines printed before `config.yaml` is read are in English.
- **Chat editor and console:** the replies of `/velocityconduit` and its `editor`, `weditor`, `reload`, `state` and `debug` commands. A player sees their Minecraft client language when it is available; the console uses `language.default` from `config.yaml`. Set `language.follow-client: false` to show `language.default` to everyone.

Never translated: your own command and trigger messages, YAML keys, event and action identifiers, file names, command syntax and configuration values. The names and help of events, conditions, actions and trigger settings are translated too. Validation and error messages, every Weditor screen, the diff, flow and dry-run previews, the step-by-step guides, `%failure_reason%` and the server log (in `language.default`) are translated too. A missing translation always falls back to English.

## Adding a language

No code change and no rebuild are needed.

1. Copy `plugins/velocityconduit/lang/en.yml` to `plugins/velocityconduit/lang/<code>.yml`, for example `de.yml` or `pt-br.yml`. The plugin keeps a real copy of every bundled language there. On upgrade it refreshes a file only while you have not edited it; an edited file is kept and the new text is offered beside it as `<code>.yml.new` (never loaded) for you to merge. (The same text is in the plugin repository at `src/main/resources/lang/en.yml`.)
2. Set `meta.name` to the language's own name, for example `Deutsch`, and translate the values. Keep the keys and every `{placeholder}` unchanged. Messages you leave out show in English.
3. Run `/velocityconduit reload`. The language appears in the selector the next time the page loads.
4. Optional: translate Wiki pages as `plugins/velocityconduit/lang/wiki/<code>/<page>.md`, for example `wiki/de/overview.md`. A page you do not translate shows in English.

To change only a few texts of a bundled language, create `en.yml` or `vi.yml` in the same folder with just those keys. Do not copy a whole bundled file under its own name: it would override the plugin's text and keep old wording after an upgrade.

The reload prints a warning for a file it cannot read, for a message whose `{placeholders}` differ from English (that message stays English) and for a key that does not exist. To ship a language with the plugin itself, add the file to `src/main/resources/lang/` and the pages to `docs/wiki/<code>/`; the build finds them automatically.
