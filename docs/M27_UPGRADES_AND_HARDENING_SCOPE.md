# M27: settings that follow upgrades, and security reinforcement

## Why

**Upgrades.** `config.yaml` is written once, when it is missing, and never touched again. Every setting added since
(`short-code`, `allow-insecure-http`, `lan-hosts`, `relay`, `language`, `editor.backups`, …) is absent from an older
file: the plugin silently uses its default, the comment that explains the setting never reaches the owner, and Weditor's
Configs tab cannot edit it (it edits only keys present in the file). Language files already follow upgrades (M13: an
untouched copy is replaced, an edited one gets a `.new` beside it); definition files have never had a field renamed,
and `state.json` carries its own version.

**Security.** A review of where untrusted text goes found two real issues in how an action's text is filled
(`ExecutionContext.fill`, used by `console_command`, `console_steps`, `player_command`, alias, `connect`, `transfer`
and `set_var`; messages use `format`, which is already safe):

1. **Placeholders inside a player's value are expanded.** Parameters are inserted first and the built-in placeholders
   are then replaced in the whole line, so a player who types `%proxy_virtual_host%` as an argument gets it expanded.
2. **A value can add arguments to a console command.** A `string` parameter accepts a quoted phrase with spaces, and a
   `greedy_string` takes the rest of the line, so `lp user %name% parent add vip` run with
   `"Steve parent add admin"` becomes another command for the console. Values the client sends itself (client brand,
   virtual host, mod list, locale) and player variables filled from earlier input travel the same way.

Decisions taken with the owner: migrate `config.yaml` **automatically** at startup and reload, with a backup first; and
**refuse** an untrusted value with whitespace in a console command, except a `greedy_string` at the very end.

## Milestones

| | Milestone | Done when | Status |
|---|---|---|---|
| M27a | `config.yaml` follows upgrades | `config-version` in the file; on start and reload, missing settings are inserted with their comments at the right place, in the owner's indentation, values and formatting untouched; renamed keys are moved and removed ones marked by a table of migrations; a backup is taken first, the result is re-read and compared before it is written, and the console says what was added. `ConfigMigrationCheck` | done: `ConfigMigrationCheck`, with the config.yaml of earlier releases |
| M27b | Values are inserted, never expanded | `fill` resolves every `%token%` of the template in one pass: a parameter's or a placeholder's value is never searched for placeholders again; control characters are stripped from inserted values | done: `InjectionGuardCheck` |
| M27c | No injection into console commands | in a console line (`console_command`, `console_steps`), a value from a player (a parameter, a client-sent placeholder, a player variable) with whitespace is refused, except a `greedy_string` parameter that ends the template; the action fails with the reason, `on_failure` can react; loading and Weditor warn about a template that puts such a value in the middle | done: `InjectionGuardCheck` |
| M27d | Web hardening and docs | `Strict-Transport-Security` on an https public URL, `Permissions-Policy`, `Cross-Origin-Opener-Policy`, `Cross-Origin-Resource-Policy`; Wiki, reference, CHANGELOG | done: `ConnectAnywhereCheck` |

## M27a: how a missing setting is added

- The bundled `config.yaml` starts with `config-version: <n>`. A file without it is version 1.
- **Migrations** (a table in `ConfigMigrator`): `rename(from, to)` moves a value to its new key when the new key is
  absent; `removed(key, reason)` puts a `# Not used since …` line above a key the plugin no longer reads. Each has the
  version it belongs to; only migrations newer than the file's version run.
- **Missing settings**: every key of the bundled file that the owner's file lacks is copied from the bundled text with
  the comment lines just above it and everything under it. It goes after the owner's copy of the key that precedes it
  in the bundled file, or at the end of its section, re-indented to the owner's indentation. A missing section is
  copied whole.
- **Safety**: nothing is written unless the new text parses, every value the owner had is unchanged, and every bundled
  key is now present; otherwise the file is left alone and the console says so once. The previous file is backed up
  like an editor save (`.editor-backups/config.yaml.<time>.bak`, restorable from Weditor's Backups tab). A file the
  owner has not changed is simply brought up to date the same way.
- **Never**: an owner's value is never changed, a key the owner added is never removed, comments the owner wrote stay.
