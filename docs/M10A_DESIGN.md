# M10a — Source Policy, Web Auth/Session, and Minimal Decisions

**Status:** Accepted design for the M10a slice.  
**Scope:** Resolves every open item in [`docs/M10_WEB_EDITOR_SCOPE.md`](M10_WEB_EDITOR_SCOPE.md) §8 so M10b–M10e can be implemented without an ambiguous write or auth model.  
**Reuses:** `EditorBrowser`, `DraftSession`/`DraftSessionManager`, `DraftValidator`, `DraftDiff`, `FlowPreview`, `DryRun`, `EditorService`, `ManagedFileWriter`, the Brigadier `EditorCommand`, and `EditorPermission`.

Owner direction applied: minimal, function-first, least code, smart code; web is a thin adapter over the M8/M9 core, JDK built-ins only, dependency-free static frontend.

---

## 0. Decisions at a glance

| # | Item | Decision |
|---|---|---|
| D1 | Browser on another machine in the first release | Supported but **not default**. Default is loopback-only. Remote access is opt-in through explicit `editor.web.public-base-url` + non-loopback `bind`; the URL is never derived from the `Host` header. |
| D2 | Source allow-list | Three classes: `managed` (`_*.yml`), `default` (shipped `commands/default.yaml`, `triggers/default.yaml`), `manual` (everything else). M10c writes `managed` + `default`; `manual` stays read-only. Logical source id → server-owned path. |
| D3 | Comment/format preservation | **Option 2**: warn + exact diff + backups. A cheap round-trip test proved dumping is *not* byte-faithful (inline comments duplicated, list indentation changed, quotes dropped), so comment preservation is **not** promised. |
| D4 | Auth/session/apply | Server-command pairing token → single-use server-side session cookie → detached draft → one-time, expiring apply code for protected changes. Web routes remain draft-only except the narrow `/enabled` hot-toggle route, which writes through the shared backup, validation, atomic-write, reload and rollback path. |
| D5 | Bind / public URL | `editor.web.enabled` off by default; `bind` loopback default; `public-base-url` required for remote browsers; refuse-and-warn instead of printing an unreachable URL. |
| D6 | Preview DTOs | Typed, read-only DTOs mirroring existing `EditorBrowser` views; unknown/context-dependent behavior marked `static` / `not_simulated`. |
| D7 | Backup retention | `editor.backups.max-per-file` (default 20, 1–100, invalid → default + warning) implemented in `ManagedFileWriter` and tested (M10aCheck). |

---

## 1. Deployment decision and web configuration (D1, D5)

First-release browser reachability is confirmed as a **supported but opt-in** path, not a default. This keeps the plugin safe-by-default (scope §7 "no default internet-facing bind") while not shipping a feature that can only ever run on localhost.

```yaml
editor:
  web:
    enabled: false              # off switch; disabled unless explicitly turned on
    bind: 127.0.0.1             # loopback default; a non-loopback address must be written down explicitly
    port: 8123
    public-base-url: ""         # e.g. https://mc.example.com (required for a remote browser; must be a root URL)
    session-ttl: 10m            # matches DraftSessionManager's 10-minute idle timeout
    pairing-ttl: 5m
    apply-ttl: 5m
```

Rules:
- `enabled: false` (default) → no listener, no commands beyond a status line; fully inert.
- Printed URL = `public-base-url` when set, else `http://<bind>:<port>`. A `bind` that is loopback **with** a non-loopback `public-base-url` is allowed (reverse-proxy/HTTPS case). A remote-browser request with no `public-base-url` is refused at startup with a warning; the plugin never invents a URL from `127.0.0.1` or from an untrusted `Host` header.
- `public-base-url` must be a root URL with no path, query or fragment (`https://mc.example.com`, not `https://mc.example.com/editor`). The UI loads root-absolute assets and `/api` routes, so a path prefix cannot work; a value with a path is refused with a warning and the default empty base URL is kept rather than half-working.
- HTTPS is required for any non-loopback bind: the session cookie is `Secure` only when the configured base URL is `https`. Starting a remote bind without HTTPS logs a hard warning.
- `/velocityconduit web status` reports enabled/bind/base URL/session count; `/velocityconduit web off` disables the feature and drops sessions for the current runtime.

## 2. Source allow-list (D2)

Every write resolves a **logical source id** to a path the server already knows; a client-supplied filesystem path is never trusted (scope §6, guardrails). Classification is data-driven, not from the draft:

| Class | Identified by | M10 read | M10 write (M10c) |
|---|---|---|---|
| `managed` | file name starts with `_` (`commands/_editor.yml`) | yes | **yes** |
| `default` | exact resolved path equals the shipped `commands/default.yaml` / `triggers/default.yaml` | yes | **yes** (built-in defaults become editable from all three interfaces) |
| `manual` | any other `commands/*.yml` / `triggers/*.yaml` | yes | **no** — read-only, copy-to-edit only |

`EditorBrowser.requireManaged` and `DraftTarget.isManaged()` gain a source-class parameter; the resolved allow-listed path is produced by the core (a new `TargetPolicy`), so `ManagedFileWriter` keeps receiving a server-resolved `Path`. A write to `manual` is refused with the existing "copy it into an editor file" message. `default` writes are the only new writable class, and they carry the extra confirmation described in §3/§4.

## 3. Formatting and comment preservation (D3)

A cheap round-trip test was run against the exact production load settings (`DraftDocuments.load`, which uses the same `DumperSettings.DEFAULT` as `ConfigManager`):

```
input : # top comment / inline comments / quoted strings / nested list indent
dump  : # top comment retained, but "# inline welcome" duplicated, inline comments moved to their own
        line, list indent normalised, "hi" unquoted; input != dump
```

The command used and its output are recorded in the M10a PR body. It shows comments are *retained* but not *faithful*, so scope §6's condition for promising preservation is not met.

**Decision: Option 2.** No structural comment-preserving writer in M10. For `managed` and `default` targets: show a "formatting may change; comments are kept but may be re-flowed" warning, render the exact text diff (`DraftDiff` plus the raw base/draft text), always take a backup (bounded, §7), and keep `manual` files read-only. Unknown fields are still preserved as values (`EditorBrowser` extra fields, `DraftDiff`); only formatting is at risk. A round-trip warning is surfaced in the review step, not hidden.

## 4. Pairing, session, and apply model (D4)

All state is server-side and in-memory, keyed by opaque random ids (`SecureRandom`, ≥ 256 bits). Nothing is authenticated by a URL alone.

1. **Start:** authorized actor runs `/velocityconduit web`. The actor's live permissions are snapshotted as the session scope. A **pairing token** is created: single-use, `pairing-ttl`, bound to that actor and this proxy instance. Only the token is printed; it is never logged.
2. **Redeem:** `POST /api/session/redeem {pairingToken}` consumes the token atomically (second use fails generically) and issues a **session cookie**: opaque id, `HttpOnly`, `SameSite=Strict`, `Secure` when HTTPS, `Path=/`. The server stores `WebSession { id, actorId, scope, csrfToken, draftId, expiresAt }`.
3. **Browse/edit:** every API call re-resolves the session and **re-checks `EditorPermission` against current permissions**; a lost permission or expired session blocks reads of restricted data and all mutations. Frontend visibility is never a control. Mutations touch only the detached `DraftSession`.
4. **Prepare apply:** `POST /api/draft/apply-code` validates the draft (`DraftValidator`), then mints a one-time **apply code** bound to `{ instanceId, sessionId, actorId, target source id, draft revision, base fingerprint, expiresAt }`. No file is written.
5. **Apply:** the user runs `/velocityconduit web apply <code>` in chat/console. The server re-checks permission, target allow-list, session validity, draft revision and fingerprint freshness, consumes the code atomically, requires the extra confirmation for `default` targets and privileged/destructive changes (`EditorBrowser.needsSecondConfirmation`), then calls the shared `EditorService.save` path. `DraftSession.Confirmation` remains the in-core single-use token; the apply code wraps it.
6. **Close:** success invalidates the session's write capability; replay/stale codes are refused. A new edit needs a new session or draft.

Transport hardening (scope §7): same-origin check on every state-changing request, CSRF double-submit token plus a required custom header, no permissive CORS, restrictive CSP with no remote scripts, `Host`/port checks, bounded body size, generic auth failures, and rate-limited `redeem`/`apply` endpoints. Tokens, codes, and cookie values are never logged.

## 5. Preview DTOs (D6)

Read-only, typed, inert. Unknown or context-dependent behavior is labelled, never presented as a guaranteed runtime result. Each DTO maps 1:1 to an existing `EditorBrowser` view so the adapter adds serialization only:

| DTO | Source view | Notes |
|---|---|---|
| `DefinitionSummary { kind, name, file, origin, state, type, summary }` | `Listing` / `DefinitionEntry` | `origin` = editor/manual/default |
| `DefinitionDetail { entry, fields[], extraFields[], canEdit, canEditHere }` | `Detail` | `extraFields` = preserved-but-unknown |
| `DraftView { kind, name, file, revision, state }` | `DraftView` | |
| `ValidationView { ok, errors, feedback[] { where, detail } }` | `DraftValidator.Result` | verbatim parser messages |
| `DiffView { file, revision, changes[] { kind, path, before, after }, lines[] }` | `DiffView` | exact visible diff |
| `FlowView { lines[] { depth, text, result }, warnings[] }` | `FlowPreview.Preview` | `result` = KNOWN / STATIC / NOT_SIMULATED |
| `DryRunView { facts, lines[] { depth, state, text }, notes[], matched }` | `DryRunView` | facts are hypothetical, never live |
| `Failure { message }` | `Failure` | generic where auth is involved |

Preview endpoints are read-only and must not send messages, play sounds, run commands, mutate counters, call external endpoints, or persist anything.

## 6. API route list (D6/D4)

JDK `com.sun.net.httpserver`; JSON via a minimal hand-rolled writer (values are scalars/lists/maps only). All `/api/*` require a valid session except `redeem` and `health`.

| Method | Route | Permission | Request → Response |
|---|---|---|---|
| GET | `/api/health` | none (loopback-safe) | → `{status, enabled, version}` |
| POST | `/api/session/redeem` | pairing token | `{pairingToken}` → sets cookie, `{actor, permissions}` |
| GET | `/api/session` | session | → `{actor, permissions, draft: DraftView?, csrfToken}` |
| POST | `/api/session/logout` | session | → `{}` (drops session) |
| GET | `/api/commands?query&types&page&pageSize` | BROWSE | → `{page, canEdit, items: DefinitionSummary[]}` |
| GET | `/api/commands/{name}` | BROWSE | → `DefinitionDetail` |
| GET | `/api/triggers?query&types&page&pageSize` | BROWSE | → `{...DefinitionSummary[]}` |
| GET | `/api/triggers/{name}` | BROWSE | → `DefinitionDetail` |
| GET | `/api/draft` | BROWSE | → `DraftView` / `Failure` |
| GET | `/api/draft/diff` | BROWSE | → `DiffView` |
| GET | `/api/draft/flow` | BROWSE | → `FlowView` |
| POST | `/api/draft/dryrun` | BROWSE | `{facts}` → `DryRunView` |
| POST | `/api/draft/discard` | BROWSE | → `{discarded}` |
| POST | `/api/draft/apply-code` | EDIT | → `{code, expiresAt}` (no write) |

M10c adds draft-mutation routes (`POST /api/commands/{name}/form`, `/actions`, `/triggers/{name}/conditions`, …) that edit only the detached draft and return the refreshed `DraftView` + `ValidationView`. No route writes a file or reloads configuration; that only happens through `web apply`.

## 7. Backup retention in the shared core (D7)

Implemented in this slice. Config:

```yaml
editor:
  backups:
    max-per-file: 20   # 1-100, per target file; invalid/missing → 20 with a startup warning
```

`ManagedFileWriter` now takes a live retention source, exposes `DEFAULT/MIN/MAX_KEEP_BACKUPS`, `sanitizeKeepBackups`, and `keepBackups()`, and prunes only backups whose name starts with the exact target file name (oldest first). `ConfigManager.parseBackupRetention` reads `editor.backups.max-per-file` (whole numbers only) and falls back to the default with one warning for anything outside 1–100 or non-numeric. Zero is never accepted, so the just-created backup is always available for immediate rollback.

Evidence: `tools/check/M10aCheck.java` — **39 checks, 0 failed**, covering defaults, both bounds, invalid fallbacks (+ exactly one warning), sanitize bounds, default/custom pruning order, per-file isolation (unrelated backups untouched), the retention-1 rejected-reload rollback case, and live retention changes. Exact command and the full regression result are in the M10a PR body; unit checks do not claim real-proxy or real-browser security.

## 8. Threat-model acceptance tests (carried to M10b–M10e)

- Pairing token cannot be redeemed twice; a second redeem fails generically.
- Expired/revoked session cannot read restricted data or mutate a draft.
- Every write path checks permission, target allow-list, session, revision and fingerprint server-side.
- CSRF/origin/host/path-traversal/body-size/rate-limit tests on the web boundary.
- No token, code, cookie, or secret-bearing config value appears in logs.
- No default public bind; remote config documented and validated by a real reverse-proxy smoke test (reported separately from fake-source tests).

## 9. Exit mapping

D1–D7 resolve scope §8; M10b implements §4–§6 read-only, M10c the allow-list/block editor, M10d the apply path, M10e hardening and real-proxy/real-browser validation. No further product, source-policy, or auth decision is required before those slices start.
