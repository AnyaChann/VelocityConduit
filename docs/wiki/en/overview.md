# Overview and getting started

Weditor is the built-in web editor of VelocityConduit. It lets an administrator browse, preview and change Commands, Triggers and a few supported `config.yaml` settings from a browser. Everything on these Wiki pages ships inside the plugin, so the Wiki works without Internet access.

## Sign in

1. In the proxy console or in chat, run `/velocityconduit weditor start` (or the shorter `/vc weditor start`).
2. Open the one-time link it prints. A link works once and expires quickly.
3. The browser session is short-lived. A clock next to the language picker shows the time left (press **+** beside it to add 15 minutes); when it has ended, paste the new link into the box on the page to continue where you left off.

If the page cannot be opened or keeps refusing you, run `/velocityconduit weditor check`. [Connecting](connecting) explains expiry, reconnecting, start errors and that check.

> Your session may be read-only. Editing needs the `velocityconduit.editor.edit` permission; browsing only needs the browse permission.

## Edit, review, apply

Every normal change follows the same three steps:

1. **Edit** — change fields, actions or settings. The change is stored in a detached draft. Nothing runs and no file is written.
2. **Review** — open **Review & apply** to see validation results, the list of changes and the exact diff.
3. **Apply** — the server creates a backup, writes the file, reloads the configuration and rolls back if the reload fails.

Two exceptions are immediate: the **Enabled** switch of a definition, and creating, renaming or deleting a YAML file. Both still back up and reload on the server.

## Light and dark

Weditor follows your system's light or dark setting. The button beside the language picker switches between **Automatic**, **Light** and **Dark**; a choice you make is remembered in this browser. Message previews keep the dark background of Minecraft chat in both, so colours look as they will in game.

## Where to go next

- [Commands and Triggers](editor) — a short tour of the editor.
- [Configs tab](configs) — the supported `config.yaml` settings.
- [Message formats](text-formats) — Legacy, Raw and MiniMessage.
- [Export and import](import-export) — move YAML between servers.
- [Connecting](connecting) — expiry, reconnecting and the connection check.
- [Backups and recovery](backups) — undo a change safely.
- [Step-by-step workflows](workflows) — detailed task guides.

The complete reference for every command type, action, trigger event and condition is planned for a later release. Until then, `docs/CONFIGURATION_REFERENCE.md` in the plugin repository is the source of truth.
