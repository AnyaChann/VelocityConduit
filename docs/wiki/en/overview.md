# Overview and getting started

Weditor is the built-in web editor of VelocityConduit. It lets an administrator browse, preview and change Commands, Triggers and a few supported `config.yaml` settings from a browser. Everything on these Wiki pages ships inside the plugin, so the Wiki works without Internet access.

## Sign in

1. In the proxy console or in chat, run `/velocityconduit weditor` (or the shorter `/vc weditor`). It opens through the relay, with no port to open; `/vc weditor mode local` uses a port on this machine instead.
2. Open the one-time link it prints. A link works once and expires quickly.
3. The browser session is short-lived. A clock next to the language picker shows the time left (press **+** beside it to add 15 minutes); when it has ended, paste the new link into the box on the page to continue where you left off.

If the page cannot be opened or keeps refusing you, run `/velocityconduit weditor check`. [Connecting](connecting) explains expiry, reconnecting, start errors and that check.

> Your session may be read-only. Editing needs the `velocityconduit.editor.edit` permission; browsing only needs the browse permission.

## Edit, review, apply

Every normal change follows the same steps:

1. **Edit** — change fields, actions or settings. The change is stored in a detached draft. Nothing runs and no file is written.
2. **Save** — press **Save** in the draft bar, or `Ctrl+S` (`⌘S` on a Mac). The server checks the draft, creates a backup, writes the file, reloads the configuration and rolls back if the reload fails. A draft with errors is not saved: **Review changes** opens and lists them. Warnings do not stop a save; the message names them.
3. **Review** (optional) — **Review changes** shows the validation, the list of changes and the exact diff, with **Confirm & apply** to save from there.

One draft is open at a time. If you edit another command or trigger while one has unsaved changes, Weditor asks: **Save and continue**, **Discard and continue** or **Stay**.

Two exceptions are immediate: the **Enabled** switch of a definition, and creating, renaming or deleting a YAML file. Both still back up and reload on the server. A definition with console or backend actions (`console_command`, `kick`, `transfer`…) is not switched at once, on or off: Weditor shows the one-time command to confirm it in the console, the same way as saving such a draft.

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
- [Integrations](integrations) — the proxy, the login plugins, LuckPerms, Bedrock players, MiniPlaceholders, Maintenance, LibertyBans, and what happens when one is missing.
- [Language and translations](language) — the interface language and adding a new one.

The reference covers every command type, action, trigger event, condition and placeholder. It is generated from the plugin you are running, so it always matches its version:

- [Command types](command-types) — every command type and its fields.
- [Action types](action-types) — every action, its fields and what it does.
- [Trigger events](trigger-events) — every starting event, its scope and the values it fills.
- [Conditions](conditions) — the conditions and the `all`, `any` and `not` groups.
- [Trigger chains](chains) — `then`, `run_trigger`, `on: chain`, limits and retries.
- [Placeholders and limits](placeholders) — every placeholder and runtime limit.
- [Worked examples](examples) — complete files you can copy.
