# Backups and recovery

Every save made by the editor first copies the target file into a `.editor-backups/` folder next to it. If the reload after a save fails, the previous bytes are restored automatically. Switching commands and triggers on and off shares one backup: when the file differs from its newest backup only in `enabled:` lines, that backup already holds the state before the switches, so no new one is taken.

## The Backups tab

- Pick a file to see its timeline of snapshots, newest first.
- Open a snapshot to preview its content and compare it with the current file.
- **Pin** a snapshot to keep it from automatic cleanup. Unpinned snapshots beyond `editor.backups.max-per-file` are pruned, oldest first, per file. From chat or the console: `/velocityconduit editor backups pin <id>` and `unpin <id>`.

## Restoring

A restore is never applied from the browser. The page asks the server for a one-time code, and you confirm it in the proxy console or chat with the command shown. The current file is backed up before the restore, so a restore can itself be undone.

## Related settings

`editor.backups.max-per-file` (default 20, allowed 1–100) can be changed in the [Configs tab](configs).
