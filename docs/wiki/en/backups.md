# Backups and recovery

Every save made by the editor first copies the target file into a `.editor-backups/` folder next to it. If the reload after a save fails, the previous bytes are restored automatically. Switching commands and triggers on and off shares one backup: when the file differs from its newest backup only in `enabled:` lines, that backup already holds the state before the switches, so no new one is taken.

## The Backups tab

- Choose a file to see its history: the file as it is now, then its saved versions, newest first.
- Choose a version to see what restoring it would change. Looking changes nothing.
- **Pin** a version to keep it from the automatic cleanup. When a file has more versions than `editor.backups.max-per-file`, pinned ones counted, the oldest versions without a pin are deleted. A pinned one never is. From chat or the console: `/velocityconduit editor backups pin <id>` and `unpin <id>`.
- **Delete** removes one saved version for good. The current file does not change, and a pinned version has to be unpinned first.

## Restoring

**Restore version** writes nothing from the browser. The page shows a one-time command, and you confirm the restore by running it in the proxy console or in chat. The current file is backed up before the restore, so a restore can itself be undone.

## Backups of presets

When you delete or replace one of your [presets](editor#presets), its file is copied to `plugins/velocityconduit/presets/.editor-backups/` first. The **Backups** tab does not list these. To bring one back, copy it into the `presets` folder and take the date and `.bak` off the end of its name.

## Related settings

`editor.backups.max-per-file` (default 20, allowed 1–100) can be changed in the [Configs tab](configs).
