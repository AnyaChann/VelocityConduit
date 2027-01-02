# Configs tab

The **Configs** tab edits a fixed list of settings in the plugin's `config.yaml`. It exists only in Weditor; the in-game chat editor and the console do not offer it.

## Supported settings

| Setting | YAML path | Allowed values | Default |
|---|---|---|---|
| Default language | `language.default` | a language the plugin has: `en`, `vi`, or one you added | `en` |
| Follow the player's client language | `language.follow-client` | on or off | on |
| Player-state pruning | `state.prune-after` | `off`, or a duration of at least `1d` | `off` |
| How long runs are counted | `state.keep-runs` | `off`, or 1d–30d | 30d |
| Maximum chain depth | `chain.max-depth` | 1–1000 | 100 |
| Maximum runs per chain | `chain.max-runs` | 0–100000 (0 = no limit) | 100 |
| Chain retries | `chain.retries` | 0–100 | 3 |
| Retry delay | `chain.retry-delay` | 100ms–1h | 1s |
| Backups per file | `editor.backups.max-per-file` | 1–100 (zero is not allowed) | 20 |
| Colour of the line | `editor.look.colors.normal` | `auto`, one colour or two | `auto` |
| Colour of the warning | `editor.look.colors.warning` | `auto`, one colour or two | `auto` |
| Colour at the end | `editor.look.colors.critical` | `auto`, one colour or two | `auto` |
| Time the page takes to grow | `editor.look.grow-time` | 0s–10s | 2.5s |
| Animations | `editor.look.animations` | on or off | on |
| Sliding | `editor.look.sliding` | on or off | on |
| The game's own pictures | `editor.look.game-pictures` | on or off | on |

At the left are the parts of the page, each with the number of changes you have made in it; the search over them finds a setting by its name, its YAML path or what it does. A value that is not the default has the default beneath it, and a button that puts it back. A key that is absent from the file uses its default; the tab says so instead of pretending the default is written in the file.

After an upgrade the plugin adds the settings the new version brings to your `config.yaml` when it starts, each with its comment, without changing your values; the old file is kept in Backups. So a setting introduced later shows up here, editable, like the others.

## How Weditor looks

- **Colours.** The line through the page has a colour for each state of your session's clock: normal, a warning in the last two minutes, and the last 30 seconds. Pick one in the two squares, which are the two ends of the line, or write it: `auto` for Weditor's own, one colour such as `#2fb5ea`, or two that run into each other, `#2fb5ea #3ddc84`. The piece of line above the field shows what becomes of it. Where a colour would be hard to see on the light or the dark theme, a darker or lighter tone of it is used.
- **Time the page takes to grow.** After signing in the page grows out of the name. **Try it** lets the page you are on grow in the time you wrote. `0s` shows everything at once. Whatever the time is, a click, a key or the wheel shows the whole page.
- **Animations** off: nothing in Weditor moves. What it shows of the game, such as **Show me**, still does. A computer that is set to reduce motion has this anyway.
- **Sliding** off: the line, its rings, the search and what opens or closes are at once where they belong.
- **The game's own pictures** on: the items in the menu creator look exactly as in the game. The plugin contains none of these pictures. When somebody signs in to Weditor for the first time, the proxy fetches the game from Mojang once, about 40 MB, makes the pictures from it, about 1 MB, and deletes the game again; below the switch you see how far it is. With this you accept [Minecraft's terms](https://www.minecraft.net/eula). If Mojang cannot be reached, Weditor keeps its own drawings and **Try again** asks once more. Off deletes the pictures.

These hold for everyone who opens Weditor on this proxy. In `config.yaml` a colour needs quotes, `normal: "#2fb5ea"`: without them YAML takes `#` for the start of a comment.

## How a change is saved

1. Type a new value. The change stays in the page until you press **Review changes**.
2. Review lists every changed path with its old and new value.
3. **Save** patches only those values. Comments, key order and unknown keys are kept. A backup is created first, the configuration is reloaded, and a rejected reload restores the previous file.

If `config.yaml` changed on disk after you opened the tab, the review is refused. Refresh and repeat the edit.

## Why editor.web.* is read-only

The **Connection and security** group shows every `editor.web.*` value for reference only. Changing the bind address, port, public URL, session timings or trusted proxies from the browser could cut off the very session making the change or weaken its security. The server rejects such changes even when the request does not come from this page.

To change these values:

1. Edit `config.yaml` directly on the server.
2. Run `/velocityconduit reload`. A change to the bind address or port stops the running listener.
3. Run `/velocityconduit weditor` for a new link.

## Not here on purpose

- The **Integrations** group shows the proxy and the other plugins this one can use, and their state. Whether one is used is set in `config.yaml`; see [Integrations](integrations).
- `settings.useLegacyColours` is deprecated and ignored. Message format is detected per message; see [Message formats](text-formats).
- Commands and triggers are edited in their own tabs, never from Configs.
