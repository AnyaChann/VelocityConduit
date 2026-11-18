# M10d — Review, Apply, and Safe Persistence

**Status:** Implemented. Browser edits use the shared, revision-bound one-time apply-code pipeline and safe writer.
Ordinary managed edits can be applied from the editor after Review; built-in defaults and privileged actions require the
one-time console/chat confirmation command. The browser never supplies a file path or configuration payload to write.
**Design:** [`docs/M10A_DESIGN.md`](M10A_DESIGN.md) (D4 apply model) and [`docs/M10_WEB_EDITOR_SCOPE.md`](M10_WEB_EDITOR_SCOPE.md) §5.4, §7, §8.
**Reuses:** `EditorService.save`, `ManagedFileWriter` (backup/atomic write/reload/rollback), `DraftSession.Confirmation`,
`DraftValidator`, `DraftDiff`, `EditorBrowser`, `EditorPermission`, `TargetPolicy`, and the `WebCommand` layer.

## 1. What M10d adds

- A **review step** in the web UI: the semantic diff, the exact text diff, and the draft validation with each parser
  message mapped to its definition/route where the loader provides one.
- One-time **apply codes** bound to `{ proxy run instance, browser session, actor, target source, draft revision,
  base fingerprint, confirmation }`.
- The `/velocityconduit weditor apply <code> [confirm]` command: the only path that writes a file from a web edit.
- **Stale / replay refusal**: a consumed code is gone; a changed revision, an ended session, a replaced draft or an
  external file change is refused.
- **Backup, atomic write, reload and rollback** via the existing `ManagedFileWriter` save protocol.
- No direct write path from any web route.

## 2. Flow (M10a D4 steps 4–6)

1. `POST /api/draft/apply-code` — the web adapter validates the detached draft (`DraftValidator`, marking it
   `VALIDATED`) and mints a one-time code. It writes nothing. Response:
   `{ code, target, revision, defaultTarget, needsConfirmation, expiresAt }`.
2. `POST /api/draft/review` — the read-only review DTO (`{ file, origin, revision, defaultTarget, needsConfirmation,
   validation, diff { changes, summary, lines } }`).
3. For an ordinary managed target, the browser's explicit `Confirm & apply` request passes the reviewed revision
   to the server; the server internally mints and consumes the same one-time code before calling `EditorService.save`.
   For built-in defaults or privileged actions, the browser receives `409` with the one-time code instead, and the
   operator must run `/velocityconduit weditor apply <code> confirm` in chat/console. The server re-checks the instance,
   actor, permission, live session, target allow-list, draft revision and in-core confirmation before saving.
4. A **built-in default target** or a **privileged console action** requires the explicit
   `/velocityconduit weditor apply <code> confirm` form first.
5. Success consumes the one-time code and closes the draft but keeps the authenticated browser session active. Return to the same editor tab; it detects the closed draft and refreshes so another edit can begin without a new pairing link. A replayed code and a stale/revoked session are still refused.

`DraftSession.Confirmation` remains the in-core single-use token; the apply code wraps it.

## 3. Security properties

- Every apply re-checks permission, session, target allow-list, revision and confirmation **server-side**; the code is
  one-time and time-limited (`editor.web.apply-ttl`, default 5m).
- A code is bound to the exact proxy run (`instanceId`) and the actor that minted it, so it cannot be replayed after a
  reload or used by another operator.
- Nothing about a code, cookie or secret is logged.
- No web route calls `EditorService.save`; the command layer is the only caller.

## 4. Configuration

```yaml
editor:
  web:
    apply-ttl: 5m   # how long a one-time apply code stays usable
```

Invalid or missing values fall back to the 5-minute default with a startup warning (same rule as the other `editor.web`
durations).

## 5. Frontend

A pending-draft banner shows whenever the server reports an open draft. **Review & apply** renders validation, the
semantic change list, and the exact text diff. Ordinary managed changes can be applied from that screen; built-in defaults
or privileged actions show the one-time command to run with ` confirm`. After a successful console confirmation, the
draft closes but the authenticated browser session stays active, and the tab refreshes when the operator returns. Vanilla
JS/CSS, no build step, no CDN.

## 6. Tests

`tools/check/M10dCheck.java` — **40 checks, 0 failed**, covering:

- the apply-code store (32-char alnum token, peek/consume, single-use, TTL boundary, purge);
- core rollback: a reload-rejected save restores the previous bytes and keeps a backup;
- the review DTO (resolved target, `defaultTarget`, `needsConfirmation`, changes, lines, validation);
- mint-then-apply writing through the shared writer, with the on-disk file unchanged until the apply and a backup taken;
- the built-in default requiring explicit confirmation (an unconfirmed apply writes nothing and the code stays usable);
- replay refusal and stale-revision refusal with an explanatory message;
- refusals for a wrong operator, an ended browser session, an unknown code and a browse-only session;
- an invalid draft cannot mint a code.

Run the whole suite with `bash tools/check/run.sh` (JDK 21 + Maven). The final line must be `ALL CHECKS PASSED`.
Unit/loopback checks do not claim a real-proxy or real-browser result; M10e performs that validation.

## 7. Out of scope for M10d (owned by M10e)

Real-proxy + real-browser remote-deployment validation, responsive/keyboard/empty-state UX review, and release docs.
