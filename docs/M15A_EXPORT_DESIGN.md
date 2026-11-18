# M15a — YAML Export: Design Note

**Status:** Design, implemented (M15a export; verified by `M15aCheck` and the Chromium suite, not on a real proxy).
**Scope:** [M15 scope](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md), workstream M15a; decisions 5 (keep comments), 8 (Chat/console are file-based) and 9 (no new permission nodes, with the one refinement in section 5).
**Builds on:** `DefinitionFileManager`, `DefinitionCatalog`, `FlowMap`, `YamlSourcePatcher`, `DraftInspector`, `EditorSourceRegistry`, [M10b web sessions](M10B_WEB_SESSIONS.md).
**Audience:** Developer, QA, Tech Lead.

Export is read-only on the plugin's configuration. It never changes a definition, a draft, a backup or `config.yaml`. The only thing it can create is a file in one fixed `exports/` directory (Chat/console) or a browser download (Weditor).

## 1. What exists today

| Fact | Where |
|---|---|
| Definitions live in `commands/*.yml|yaml` and `triggers/*.yml|yaml` under the plugin data directory. A file name matches `[A-Za-z0-9_-]{1,64}\.(yml|yaml)`; requests carry a basename, never a path. | `DefinitionFileManager` |
| A file is either **wrapped** (`commands:` / `triggers:` key holding the definitions, like the shipped `default.yaml`) or has the definitions at the **root**. The editor handles both. | `YamlSourcePatcher.definitionsMapping` |
| `YamlSourcePatcher` already composes source with SnakeYAML Engine's marks (start/end index per node) and converts code-point offsets to String offsets. Comments are not nodes, but they sit between marks, so a definition's source text can be sliced exactly. | `YamlSourcePatcher` |
| The catalog lists every definition with its file, kind, enabled state and origin (`editor` / `default` / `manual`). | `DefinitionCatalog` |
| `FlowMap` already computes `startedBy` and `starts` links between triggers (`then`, `run_trigger`, `on: chain`) from stored YAML. | `FlowMap.build` |
| `DraftInspector.hasPrivilegedActions(Section)` already tells whether a definition contains a `console_command` or a backend `player_command`. | `DraftInspector` |
| Browse permission is `velocityconduit.editor`; edit is `.edit`; privileged is `.privileged`. | `EditorPermission` |
| A snapshot cap of 1 MiB already exists as precedent. | `BackupService.MAX_SNAPSHOT_BYTES` |
| The web layer has an explicit route table, security headers (`nosniff`, CSP, no-store), an Origin/Host check and rate limiters. | `WebServer` |

## 2. Goals and non-goals

**Goals**

1. Export one definition, one YAML file, a trigger with its chain, or everything, as plain YAML (or a zip of YAML) that a person can read, edit and share.
2. File-level export is **byte-exact**; definition-level export **keeps comments** and formatting (decision 5).
3. The same capability from Weditor (download or copy) and from Chat/console (a file in `exports/`).
4. The exported YAML is directly loadable by the loader and is the exact shape M15b will import.

**Non-goals**

- No import (M15b), no change of any stored file, no write outside `exports/`.
- Never exported: `config.yaml`, `state.json`, `.editor-backups/`, the provenance manifest, language files, anything outside `commands/` and `triggers/`.
- No export of the actor's **draft**. Export reflects what is stored. Weditor says so when the actor has an open draft on that definition.
- No remote destinations, no email, no clipboard from the server.

## 3. Scopes and formats

| Scope | Content | Output |
|---|---|---|
| `file` | the file exactly as stored | `.yml` / `.yaml`, same bytes, same name |
| `definition` | one definition | `.yml`, wrapped, comments kept |
| `chain` | a trigger plus the triggers it reaches (optionally the ones that reach it), minus any the admin unticked | one `.yml` with every selected definition, wrapped under `triggers:` |
| `all` | every file of `commands`, `triggers` or both | `.zip` |

### 3.1 Definition export (comment-preserving)

Output shape:

```yaml
# Exported from VelocityConduit Fork 1.2.0-beta.6 · command "welcome" · from commands/default.yaml · 2026-11-08
commands:
  welcome:
    type: message
    # greet the player
    message: "Hello {player}"
```

Method (new `YamlSourcePatcher.extractDefinition`):

1. Compose the source, find the definitions mapping the same way the existing helpers do (wrapped or root), find the tuple for the name.
2. Slice from the start of the key's line to the end of the last content node of its value (`lastContentEndIndex`, then to the line break). Include the contiguous run of `#` comment lines **directly above** the key (no blank line between), because that is how people document a definition.
3. Re-indent the slice so the key sits at two spaces: strip the key line's indent from every line and add two spaces. Relative indentation, block scalars and comments inside the slice are unchanged.
4. Prepend `kind:` and the header comment; use the source's line ending.
5. **Verify.** Compose the result and require that the definition's node tree equals the original node tree (`sameTree`). Anchors (`&x`) or aliases (`*x`) in the slice, flow-style blocks whose marks are ambiguous, or any mismatch make the extraction refuse.
6. **Fallback** when extraction refuses: re-serialise that one definition from its parsed section through BoostedYAML into a wrapped document. The response says plainly that comments could not be kept ("the definition was re-formatted; comments were not kept"), and the manifest/summary carries `commentsKept: false`. If even that fails, the export refuses with a message that names the file export as the alternative. Nothing is guessed.

### 3.2 File export

The file bytes are returned unchanged after these checks: valid basename, regular file, **not a symlink** (`NOFOLLOW_LINKS`), inside the allow-listed directory, not larger than 1 MiB. The name is kept.

### 3.3 Chain export

`FlowMap.build` is run from the starting trigger. The default closure follows `starts` (what the trigger runs next: `then`, `run_trigger`, `on: chain`). The admin may add `startedBy` (what runs it). The closure is breadth-first with a visited set, so a cycle terminates; it is capped at 50 definitions and depth 16, and a cap hit is reported, not silent.

The plan step returns the members so the admin can untick some (an unticked member that a kept member still points to is reported as a **dangling link** in the summary, not blocked). Commands are not part of a chain: triggers refer to commands only through `player_command` text, which is not tracked, and the summary says so.

The selected definitions come from different files; each is extracted as in 3.1 (so comments stay) and joined under one `triggers:` mapping. Two members with the same name cannot exist in one kind (the catalog keeps names unique per kind); a conflict is reported and refused.

### 3.4 Bundle

A zip written with `java.util.zip` (no dependency):

```
vc-export.yml        (first entry; informational)
commands/default.yaml
commands/_editor.yml
triggers/...
```

`vc-export.yml`:

```yaml
format: 1
plugin-version: 1.2.0-beta.6
created: 2026-11-08T12:00:00Z
entries:
  - path: commands/default.yaml
    origin: default
    definitions: 12
    privileged: 2
    sha256: 9f2c…
```

It is informational: every YAML entry is valid on its own, and M15b will not require the manifest. Limits: at most 200 files per kind, 1 MiB per file, 8 MiB in total; over a limit the export refuses with the limit named. Entry names are rebuilt from the validated basename, never copied from anything else.

### 3.5 Summary and warnings (every scope)

Each export has a summary that Weditor shows before the download and Chat/console print: file name, size, number of definitions, how many are **privileged** (`DraftInspector`), whether comments were kept, dangling chain links, and whether the actor has an open draft touching the same definition. A privileged definition is allowed to export; the summary reminds that importing it elsewhere needs the privileged permission.

## 4. Interfaces

### 4.1 Core

A new `editor/ExportService` (pure Java, no Velocity or HTTP types), constructed with the data directory, the catalog supplier and a version string. It returns a small result record (`filename`, `contentType`, `bytes`, `summary`, or a `Failure` with a message key) so the web layer and the command share one implementation and one set of tests.

### 4.2 Weditor (HTTP, read-only)

| Method | Route | Purpose |
|---|---|---|
| GET | `/api/export/plan?scope=&kind=&name=&file=&direction=` | JSON: members, summary, warnings, suggested file name |
| GET | `/api/export?scope=&kind=&name=&file=&include=&direction=` | the bytes, as an attachment |

- Same guards as every `/api/*` route: Host check, session cookie, per-request permission re-check (`browse`), same-origin, generic errors, plus a dedicated rate limiter (20 per minute).
- Response headers: `Content-Disposition: attachment; filename="…"` (ASCII only, `[A-Za-z0-9._-]`), `Content-Type: application/x-yaml; charset=utf-8` or `application/zip`, `Cache-Control: no-store`, and the existing `nosniff`/CSP headers.
- Parameters are validated: `scope` and `kind` from fixed sets; `name` must exist in the catalog; `file` must be a valid basename that exists; `include` is a comma list of names that must be in the plan. Nothing is used as a path.
- The client downloads with `fetch` and a `Blob` (the cookie and CSRF-free GET both work) and offers **Copy** for a single YAML text. The response size is bounded by section 3.

UI placement: **Export** on a definition's detail header (Download YAML, Copy YAML, and for triggers *Export with chain…*), **Export file** on each file row of the Explorer, and **Export all** in the Explorer toolbar (a bundle of the current kind or both). The chain dialog lists the members with checkboxes and the summary.

### 4.3 Chat and console

```
/velocityconduit editor export definition <command|trigger> <name>
/velocityconduit editor export file <command|trigger> <file>
/velocityconduit editor export chain <trigger> [up]
/velocityconduit editor export all [commands|triggers|both]
```

- Output goes to `plugins/velocityconduit/exports/` only. The file name is generated (`export-<kind>-<name>-<yyyyMMdd-HHmmss>.yml|zip`, sanitised), created with `CREATE_NEW` (never overwrites), after checking that `exports` is a real directory and not a symlink.
- Retention: the 20 newest files are kept; older ones are removed by the same call, and only files that match the generated-name pattern are ever removed.
- The reply prints the summary and the relative path. For a player it also offers a `[Copy path]` click.
- Tab completion offers kinds, existing names and files, as the other editor commands do. Console output stays plain.

## 5. Permissions (refines decision 9)

- Weditor download and plan: `velocityconduit.editor` (browse). It shows nothing the actor cannot already see, and it writes nothing on the server.
- Chat/console export **writes a file on the server**, so it requires `velocityconduit.editor.edit` (the console has every node). This adds no node; it only avoids giving a read-only role a disk write. If the owner prefers browse for this too, it is a one-line change in the command's `requires`.
- `privileged` is never needed to export.

## 6. Security and safety

- Only the two allow-listed directories are read; every file is opened without following symlinks and size-checked before it is read into memory.
- The write target is one fixed directory with generated names, `CREATE_NEW`, and a retention rule that only touches generated names.
- Zip entries are rebuilt names, so a zip written here can never contain `..`, separators or absolute paths. This also gives M15b a clean format to validate.
- The download is `attachment` with `nosniff`; no HTML is produced; text responses are YAML only.
- The tool reads stored files, so it exposes exactly what is already visible in Weditor's file views; the privileged flag is informational.
- Rate-limited and logged only as a count/size (never content).

## 7. Files (best estimate)

| File | Change |
|---|---|
| `editor/ExportService.java` | new: scopes, plan, bundle, limits, result records |
| `editor/YamlSourcePatcher.java` | new `extractDefinition` (and a fallback hook) |
| `web/WebServer.java` | two routes, limiter, binary `sendBytes` |
| `commands/EditorCommand.java` | `export` subtree, console/player rendering, `exports/` writer |
| `resources/web/app.js`, `style.css`, `index.html` | Export controls, chain dialog, download/copy helpers |
| `resources/lang/en.yml`, `vi.yml` | new text |
| `resources/web/mock-server.js` | `/api/export*` stand-ins |
| `docs/wiki/en|vi` | short "Exporting" section (editor page) |
| `docs/M13F_PARITY_MATRIX.md` | export row: Weditor and Chat/console both present; clipboard/download are Weditor conveniences |
| `tools/check/M15aCheck.java` + `run.sh` / `run.ps1` | new check, registered in **both** runners |

## 8. Test plan

**`M15aCheck` (pure logic + loopback HTTP + command)**

- File: bytes identical; comments, CRLF and BOM-free UTF-8 preserved; refuses a symlink, an over-size file, a bad name and a name with separators or `..`.
- Definition: wrapped and root-level sources; the leading comment block and inline comments survive; block scalars (`|`), flow lists and quoted strings survive; the result loads and its definition tree equals the original; indentation is normalised to the wrapped form; CRLF source stays CRLF; an anchor/alias definition refuses extraction and takes the fallback with `commentsKept: false`; an unknown name fails cleanly.
- Chain: a chain, a cycle, a diamond, the 50-member cap and depth cap, `include` filtering with a dangling link reported, a missing target reported, `up` direction.
- Bundle: entries are exactly the allow-listed files, the manifest is first and its SHA-256 values match the entries, limits refuse, a stray file or a non-matching name in the directory is skipped.
- Privileged flag matches `DraftInspector`; the summary reports an open draft on the same definition.
- HTTP: 401 without a session, 403 without browse, parameter validation (traversal, bad scope, unknown name), correct headers (`Content-Disposition`, type, `no-store`, `nosniff`), the rate limiter, a read-only guarantee (files and backups unchanged after any export).
- Chat/console: permission required, file written with a generated name and `CREATE_NEW`, retention keeps 20 and removes only generated names, `exports` as a symlink is refused, output never overwrites.

**Browser (mock server)**

- Export from the detail, the file row and the toolbar; the chain dialog with unticking; the open-draft warning; Copy; axe: no new violations; keyboard-only use; both themes.

**Real proxy (reported separately)**

- Download a definition, a file and a bundle from a real server, import them by hand on a clean server (until M15b exists) and confirm they load.

## 9. Decisions made in this note

1. One core service shared by Weditor and the command.
2. Extraction keeps comments; the labelled re-serialise fallback is allowed; a refusal names the file export as the alternative.
3. Chain exports default to downstream only; upstream is opt-in.
4. Chat/console export requires `.edit` because it writes to disk (the only refinement of decision 9).
5. Limits: 1 MiB per file, 200 files per kind, 8 MiB per bundle, 50 definitions / depth 16 per chain, 20 retained exports.

## 10. Open points to verify during implementation

- How BoostedYAML serialises a single `Section` into a fresh wrapped document for the fallback; if it proves unreliable the fallback becomes "refuse and name the file export".
- Whether a `.yml`/`.yaml` extension mix inside one bundle needs any special handling on Windows (case-insensitive names).
- The exact plugin-version accessor to pass into the service.
