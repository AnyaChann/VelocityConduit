# M8g — Operation tokens and the editor threading model

This note covers the two M8-hardening work items from issue #7: item 1 (bind Confirm/Cancel to the
exact operation) and item 4 (audit and harden concurrency/session state). It is the design rationale for the change
and the evidence that the automated suite `tools/check/M8gCheck.java` checks.

## 1. Bind confirmation and cancellation to the exact operation (item 1)

### 1.1 The problem

Before this change the chat adapter kept one anonymous `Pending` per admin and the rendered buttons ran the generic
commands `... editor confirm` and `... editor cancel` with no argument. The callback therefore acted on whatever
operation happened to be current when the button was pressed, not the one the button was rendered for. A stale
`[Confirm]` from an abandoned operation could save a later draft, and a stale `[Cancel]` could discard a newer draft.

### 1.2 The design — `OperationRegistry`

`com.bachcter.velocityconduit.editor.OperationRegistry` is the single authority for "what is waiting to be confirmed".

* Every operation gets a **fresh 192-bit token** from `SecureRandom`, rendered as 48 hex characters (a single
  Brigadier `word`). It is not derived from anything an admin can predict.
* The token is **bound to** `actor`, `session` (draft), `revision` and `stage` (`FIRST`/`SECOND`) — the
  `OperationRegistry.Token` record. Only the registry knows these bindings; the rendered command carries just the
  opaque token, so a forged revision/stage argument cannot help an attacker.
* `begin(...)` registers the pending operation and **replaces** any earlier one, invalidating its token.
* `confirm(actor, token)` accepts a callback only when the token matches the live pending operation **and** the bound
  session still belongs to the actor, is not `CLOSED`, and is still at the same `revision`. Otherwise it is refused;
  when the draft moved on (changed, closed, foreign) the stale pending is discarded.
* `cancel(actor, token)` accepts a callback only when the token matches. A mismatched token is refused **without
  touching** the current draft, so a stale cancel can never discard a newer one.
* The two-step flow **rotates the token** when it advances from stage `FIRST` to `SECOND`. The step-one token can
  therefore never be replayed as the step-two confirmation.

### 1.3 The command surface

The route now takes the token:

```
/velocityconduit editor confirm <token>
/velocityconduit editor cancel <token>
```

Both reject a missing token (`confirm`/`cancel` without the argument print a "use the button" error). The
`[Confirm]`, `[Review]`, `[Confirm and save]` and `[Cancel]` buttons render `ROOT + " confirm " + token` /
`ROOT + " cancel " + token`. The `drafts` view cancels an open draft with the draft's own revision-bound
`DraftSession.cancelToken()`, which rotates on every edit.

### 1.4 Permissions and ownership per callback

Every callback re-resolves the acting player and re-checks, in order: the browse permission, the edit permission, and
(for a draft containing a privileged `console_command`/backend action) the privileged permission. Authority is the
actor id and the draft's owner, never the token or the button. `EditorService.save` re-checks ownership, the
privileged permission and the confirmation again, and `DraftSession.beginSave` consumes the confirmation atomically.

### 1.5 Invalidation matrix

| Event | Effect on the token | Where |
|---|---|---|
| draft edited (revision changes) | next callback refused, pending discarded | `validateLive` revision check |
| operation replaced by a new one | old token no longer matches | `begin` replaces the pending |
| step one → step two | new token issued, step-one token refused | `confirm` stage rotation |
| saved | pending removed before the save | `confirm` `Confirmed` branch |
| cancelled | pending removed | `cancel` `Cancelled` branch |
| expired / timeout sweep | session `CLOSED`; callback refused and pending discarded | `validateLive` closed check |
| disconnected | session discarded and pending cleared | `VelocityConduit.onPlayerDisconnect` |

## 2. Threading model and concurrency hardening (item 4)

### 2.1 Entry points and the actual threading guarantees

The editor state is touched from these entry points:

| Entry point | Thread |
|---|---|
| Player chat command callbacks (Brigadier `executes`) | Velocity's command-processing thread(s) |
| `/velocityconduit reload` (also runs command callbacks) | Velocity's command-processing thread |
| `DisconnectEvent` (draft cleanup) | Velocity's event-manager thread |
| The periodic idle-timeout sweep task | Velocity's scheduler thread |

Velocity does not contractually promise that player commands, disconnect events and scheduled tasks all run on the
same thread, and it runs commands asynchronously relative to the network threads. **We therefore do not rely on
thread confinement**; instead the compound state transitions are made atomic. This is the option issue #7 item 4
allows ("add appropriate concurrency protection and atomic state transitions"), and it avoids the trap the issue warns
about: a blanket `ConcurrentHashMap` would leave the multi-step read-modify-write sequences racy.

### 2.2 What is now atomic

* **`OperationRegistry`** guards its map with one monitor, so a `begin`/`confirm`/`cancel` sequence cannot interleave
  with another callback for the same (or any) admin. A concurrent double-confirm of one token yields exactly one
  winner.
* **`DraftSession`** state transitions are `synchronized`, and `beginSave(confirmation, now)` performs the
  VALIDATED check, the single-use confirmation consumption and the `SAVING` transition in one critical section. A
  second concurrent save start loses.
* **`DraftSessionManager`** guards the session map with a `ReentrantLock`: `open`, `find`, `touch`, `disconnect`,
  `discard` and `sweep` are each atomic, so a sweep cannot expire a draft between a `find` and a `touch`, and two
  `open`s cannot race.
* **Save vs sweep/disconnect.** A `SAVING` session is skipped by `sweep` and by `disconnect`/`discard`; the writer
  owns the session until it finishes, then closes it (or returns it to `EDITING`). This is the concrete guarantee
  that timeout sweeps and disconnect cleanup cannot race a save.
* **Stale cancel vs newer draft.** `discard(admin, expected)` removes a session only when it is the actor's *current*
  one by identity, so the identity-checked cancel callback can never discard a newer draft that replaced it.

### 2.3 Production wiring

The lifecycle cleanup promised by the usage text is now actually wired in `VelocityConduit`:
`onPlayerDisconnect` discards the player's draft and clears their pending operation, and a scheduled task sweeps idle
drafts once a minute and clears the matching pending tokens. Both go through the atomic manager/registry.

## 3. Test coverage (`tools/check/M8gCheck.java`, 56 checks)

Chat-adapter / Brigadier level (the actual `CommandDispatcher` route, captured click components and their
`RUN_COMMAND` values):

* a bare `confirm`/`cancel` without a token is refused and nothing is written;
* the rendered buttons carry a 48-hex token and the confirm/cancel pair shares it;
* a token-bound confirm saves; a replayed token does not;
* a stale confirm from a superseded operation is refused; the current one saves;
* a destructive two-step operation rotates the token and the step-one token is refused as the second confirm;
* a stale cancel cannot discard a newer draft; the current cancel does;
* another admin's token finds no operation of their own;
* the edit permission and the privileged permission are re-checked on the callback.

Pure-logic / registry: revision change, close and replacement all invalidate the token.

Concurrency: a deterministic barrier race for "exactly one confirm wins" and "exactly one save start wins"; a
deterministic sweep/disconnect-vs-save test; and stress runs of the session lifecycle (8 threads) and of a
concurrent confirm of one token (12 threads) that must save exactly once.
