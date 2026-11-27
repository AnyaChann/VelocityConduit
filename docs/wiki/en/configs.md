# Configs tab

The **Configs** tab edits a fixed list of settings in the plugin's `config.yaml`. It exists only in Weditor; the in-game chat editor and the console do not offer it.

## Sign-in

The tab opens with who is using Weditor and how long this session lasts. It is read only: nothing there is written to `config.yaml`.

| Row | Shows |
|---|---|
| Signed in as | the proxy console, or a player (with their UUID) |
| Permissions | view, edit, privileged actions |
| Connection | through the relay (its address, encrypted end to end), or to this proxy's listener (its address) |
| Signed in | when, and how long ago |
| Session ends | how long is left if the page is not used; any use renews it |
| Sign-in limit | 8 hours after sign-in, and how long is left |

**+15 minutes** extends the session like the **+** beside the clock; **Sign out** ends it at once.

## Supported settings

| YAML path | Allowed values | Default |
|---|---|---|
| `state.prune-after` | `off`, or a duration of at least `1d` | `off` |
| `chain.max-depth` | 1–32 | 8 |
| `chain.max-runs` | 1–500 | 32 |
| `chain.retries` | 0–10 | 3 |
| `chain.retry-delay` | 100ms–5m | 1s |
| `editor.backups.max-per-file` | 1–100 (zero is not allowed) | 20 |

Each field shows its description, the current value, the default and the allowed range. A key that is absent from the file uses its default; the tab says so instead of pretending the default is written in the file.

After an upgrade the plugin adds the settings the new version brings to your `config.yaml` when it starts, each with its comment, without changing your values; the old file is kept in Backups. So a setting introduced later shows up here, editable, like the others.

## How a change is saved

1. Type a new value. The change stays in the page until you press **Review & apply**.
2. Review lists every changed path with its old and new value.
3. **Confirm & apply** patches only those values. Comments, key order and unknown keys are kept. A backup is created first, the configuration is reloaded, and a rejected reload restores the previous file.

If `config.yaml` changed on disk after you opened the tab, the review is refused. Refresh and repeat the edit.

## Why editor.web.* is read-only

The **Web editor connection & security** group shows every `editor.web.*` value for reference only. Changing the bind address, port, public URL, session timings or trusted proxies from the browser could cut off the very session making the change or weaken its security. The server rejects such changes even when the request does not come from this page.

To change these values:

1. Edit `config.yaml` directly on the server.
2. Run `/velocityconduit reload`. A change to the bind address or port stops the running listener.
3. Run `/velocityconduit weditor` for a new link.

## Not here on purpose

- `settings.useLegacyColours` is deprecated and ignored. Message format is detected per message; see [Message formats](text-formats).
- Commands and triggers are edited in their own tabs, never from Configs.
