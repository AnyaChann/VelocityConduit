# M15c.1–2 — Richer Workspace Route and Unsaved-Input Recovery: Design Note

**Status:** Design, implemented (client side; verified by jsdom and Chromium against the mock server, not against a real plugin).
**Scope:** [M15 scope](M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md), workstream M15c items 1 and 2; decisions 1 and 2 (build early; unsaved text may use per-tab `sessionStorage` under the stated limits).
**Builds on:** the M10 workspace snapshot, the M13F F8 dirty-input preservation, and [the M15d.1–2 design note](M15D_RECONNECT_AND_EXPIRY_DESIGN.md) (the gate round trip depends on this note, section 6).
**Audience:** Developer, QA, Tech Lead.

This is a **client-only change**. No server route, field, permission or file is added or changed.

## 1. What actually happens today

Read from the current `app.js`.

| Fact | Where |
|---|---|
| The workspace snapshot (`velocityconduit:m10-workspace:v1`, `sessionStorage`) stores kind, search query, selected definition, Help/Wiki page, Review, Configs, the Backups route, list scroll and page scroll. The URL hash carries only kind and selection. | `saveWorkspace`, `readWorkspaceSnapshot` |
| A typed-but-unsaved control is "dirty" when its value differs from its own baseline (`defaultValue`, `defaultChecked`, `defaultSelected`). `fillForm` sets `defaultValue` to the committed value, so the baseline is the committed draft value everywhere. | `syncUnsavedInputMarker`, `fillForm` |
| Dirty text survives an **in-page** rebuild of the same definition: `renderDetail` captures it per editor host (`command-form`, `trigger-settings`, `trigger-after`, `nested-steps`, `nested-subcommands`) and each host puts it back when it is drawn (`mergeCarriedInputs`, `restoreUnsavedInputs`). Control ids repeat across hosts (the command form and the action form both have `field-message`), so everything is keyed per host. | `renderDetail` |
| The **Add / Edit action** form (`#action-fields`) is separate: only the *Add* form is carried across a redraw (`captureActionFormDraft`), and only when something was typed. Text typed while *editing* an existing action is not carried. | `captureActionFormDraft` |
| Nothing typed survives a **reload**. `beforeunload` shows the browser's "leave site?" prompt when `hasUnsavedInput()` is true. | `bind()` |
| Configs edits live in `state.configValues` (key → value) against `configSnapshot.fields` (the saved values) and are lost on reload. A *saved* Configs draft lives on the server and is read back. | `renderConfigField`, `showConfigs` |
| Not remembered across a reload: the open action editor, which action is being edited, the active trigger action list (`actions` / `on_failure` / `on_error`), expanded folds (`state.openFolds`), collapsed files in the Explorer (`state.collapsedFiles`), the condition-test player. | in-memory `state` only |
| **Weditor has no dry-run screen** (that is the Chat editor). Its counterpart is the condition test (`state.conditionTestPlayer` and a few checkboxes). | `app.js` |
| Review scroll is part of page scroll, which the snapshot already stores. | `pageScrollY` |

Two corrections to the scope text follow from this table: C.1 should say "condition-test player and Explorer folds" instead of "dry-run inputs", and "Review scroll" is already covered.

**Finding that affects M15d.** On a gate round trip (session expired, person pastes a new link in the same tab) the old tab's DOM is still there, including dirty controls. `loadSession` sets `state.selected = null` and re-selects the saved definition through `select()`, which calls `guardUnsaved`. With a dirty control present the person gets the "Discard unsaved input?" dialog in the middle of signing back in, and "Keep editing" leaves the old detail on screen with `state.selected` unset. So the d-note's assumption that the text simply survives was wrong; section 6 fixes this properly with the recovery record.

## 2. Goals and non-goals

**Goals**

1. After a reload, a tab crash, or a re-pair in the same tab, the person is back on the same definition with the same editor open, the same lists open and the same Explorer tree.
2. Text typed but not yet saved is **offered back** (Restore / Discard), never silently applied, and never applied over content that changed in the meantime.
3. Nothing is lost silently: whatever cannot be restored is shown to the person and can be copied.

**Non-goals**

- No server storage, no new API, no change to the draft model, revisions, review or apply.
- The server draft contents, credentials, CSRF/pairing tokens and cookies are never written to browser storage (the M10 rule stays for them; only typed-unsaved text is the approved exception).
- No cross-tab or cross-device recovery; `sessionStorage` is per tab by design.
- The transient "Add definition" / rename dialogs and the Wiki/Backups search boxes are not recovered (the search text is already in the snapshot).
- No change to `hasUnsavedInput`, `guardUnsaved` or the `beforeunload` prompt. The prompt stays: closing the tab still loses the text, and the prompt is the only warning for that.

## 3. M15c.1 — Richer route (navigation state only)

### 3.1 Snapshot v2

Same storage key. The payload gains `version: 2`; the reader accepts 1 and 2 (a v1 snapshot simply has no `detail`). A build that only knows v1 ignores a v2 snapshot and falls back to the URL route, which is today's behaviour, so rollback is safe.

```json
{
  "version": 2,
  "...": "all v1 fields unchanged",
  "collapsedFiles": ["commands/default.yaml"],
  "detail": {
    "kind": "triggers", "name": "welcome",
    "slot": "on_failure",
    "edit": { "slot": "actions", "index": 2, "type": "message" },
    "folds": { "preview-fold": true, "action-add-fold": true },
    "testPlayer": "Steve"
  }
}
```

| Field | Source | Restored by | Validation on read |
|---|---|---|---|
| `collapsedFiles` | `state.collapsedFiles` | assigned before `renderList` | array of strings ≤ 256 chars, at most 200 |
| `detail.kind`, `detail.name` | `state.kind`, `state.detail.name` | decides whether `detail` applies | must equal the restored kind and selection, or the whole `detail` is dropped |
| `detail.slot` | `state.actionSlot` | set before the actions are requested, through the existing slot-tab path | must be one of `actions`, `on_failure`, `on_error`, **and** present in the rendered definition's `actionSlots`; else ignored |
| `detail.edit` | `formState.editIndex` plus the slot and the type of that action | after the action editor draws: `fillForm(item)` | index is an integer in range; the action at that index must exist **and have the same type**; else ignored, silently |
| `detail.folds` | `state.openFolds` | merged into `state.openFolds` before the detail draws | ids match `^[a-z0-9-]{1,64}$`, booleans only, at most 64 entries |
| `detail.testPlayer` | `state.conditionTestPlayer` | existing guard (`players.indexOf(...) >= 0`) | string ≤ 64 chars matching a Minecraft name pattern; ignored when that player is not online |

The URL hash stays `kind` + `selected` only. Editor-internal state is not put in a URL that can be copied, bookmarked or pasted into a chat.

### 3.2 When it is written and applied

- `saveWorkspace()` already runs on navigation, `pagehide` and many edits. It also writes `detail` and `collapsedFiles` (a few hundred bytes).
- On `loadSession` the sanitised `detail` becomes `state.restoreDetail`. It is consumed once, by the first `renderDetail` whose kind and name match, and is then cleared. If the saved selection no longer exists, or a different definition is shown first, it is dropped.
- The edit form is reopened **before** recovered text is applied, so section 4.5 can fill its fields.
- An index that moved (an action was inserted or removed meanwhile) is not "corrected". The type check protects against landing on a different action; a mismatch just leaves the editor closed.

## 4. M15c.2 — Unsaved-input recovery

### 4.1 What is stored

A separate key, `velocityconduit:m15-recovery:v1`, so it can be cleared independently of the workspace.

```json
{
  "version": 1,
  "actor": "069f3c1a-…",
  "scopes": {
    "triggers:welcome": {
      "savedAt": 1762600000000,
      "hosts": {
        "trigger-settings": {
          "trigger-field-cooldown": { "v": "30s", "b": "10s", "l": "Cooldown" }
        },
        "action-fields": { "field-message": { "v": "Hello {player}", "b": "", "l": "Message" } }
      },
      "action": { "mode": "add", "type": "message" }
    },
    "configs": { "savedAt": 1762600000000, "hosts": { "configs": { "chain.max-depth": { "v": 12, "b": 8, "l": "Maximum chain depth" } } } }
  }
}
```

- **Scope** is `kind:name` of the open definition, or `configs`.
- **Host** is the editor host id, the same namespace `renderDetail` already uses, plus `action-fields` and `configs`.
- Each entry holds `v` (the typed value; a string, or a boolean for a checkbox), `b` (the **baseline** the control had when the text was captured) and `l` (the control's visible label, so a field can be named even when its form is gone).
- `action` records the Add/Edit action form's mode and type (index, slot and type for Edit come from `detail.edit`).

### 4.2 Capture

- One delegated `input`/`change` listener on `#detail` (and the Configs host), debounced 400 ms, plus a flush on `pagehide` and when the tab becomes hidden. Controls that stop propagation on purpose (the condition-test box) are not recorded.
- It reuses what exists: only controls marked dirty by a real input event are read (`syncUnsavedInputMarker`), by id, per host. A new sibling of `captureUnsavedInputs` returns `{ v, b, l }` instead of only the value, and the existing function keeps its signature.
- Each capture **replaces** the scope's dirty set with the current one. A field that was saved (no longer dirty) drops out; an empty set deletes the scope.
- Not recorded: controls without an id, `type=password|file|hidden`, anything marked `data-no-recovery` (none today; the hook exists for a future sensitive field), and the Explorer/Wiki/Backups search boxes.
- **Pending offer rule.** While an offer for a scope is waiting (section 4.3), a capture merges the waiting entries with the current dirty set (current wins) instead of replacing them, so typing elsewhere before deciding never destroys the offered text.

### 4.3 Offer, restore, discard

After the first render of a definition that has a record, and only when the freshly drawn page has no dirty input of its own, a banner is placed under the definition header:

```
Unsaved text from before the reload was kept for 3 fields.        [Restore]  [Discard]
```

Nothing is applied until **Restore**. The banner is a labelled group in the page flow, does not take focus and is not a modal. Restore:

1. Puts the entries into `state.recovered[hostId]` (values and baselines) and redraws the definition in place (`refreshDetail`; `state.selected` is set, so it is the in-place path). Each host already calls `mergeCarriedInputs` / `restoreUnsavedInputs` when it draws, including the hosts that fetch their list lazily (actions, steps, subcommands). Text the person typed after the reload (captured from the DOM) wins over a recovered value for the same control.
2. `restoreUnsavedInputs` gains an optional baseline map. For each control it checks the **per-field baseline rule** (4.4). Restorable fields are filled, marked dirty and shown with the existing "typed here, not in the draft" styling; the `<details>` around them is opened.
3. The result is announced once: "Restored 3 fields." or "Restored 2 fields. 1 field changed in the meantime and was not restored. [Show]".
4. The record is re-captured immediately (the restored fields are dirty again), so a second reload is still safe.

**Discard** deletes the scope. The banner never reappears for it.

### 4.4 The per-field baseline rule (refines decision 2)

Decision 2 said "bound to draft revision and source fingerprint". Binding to the whole draft revision is too coarse: saving an unrelated field bumps the revision and would invalidate text that is still perfectly valid. A source fingerprint is no finer: the client only holds a per-**file** fingerprint from the Explorer listing, which changes whenever any definition in that file is saved and can be stale. The precise question is whether **this field's committed value** is still what the person was editing from, and the baseline gives exactly that:

| Condition at restore time | Result |
|---|---|
| Control exists and its current baseline equals the stored `b` | **Restore** |
| Control exists and its baseline differs | **Conflict**: not applied. The cause can be another tab, the Chat editor, a console apply or a manual edit of the file |
| Control no longer exists (the form for that type has changed, the definition lost the field) | **Conflict**: "no longer in this form" |
| A `<select>` that has no option equal to the stored value | **Conflict** |
| The definition itself no longer exists | The record is dropped and the person is told once: "Unsaved text for *name* could not be recovered because it no longer exists." |

Conflicts are never discarded silently. They appear in a panel opened by **Show**: for each field its label, the stored text in a read-only box, and **Copy**. The conflicts stay in the record (so a further reload offers them again) until the person presses **Dismiss**, **Discard**, or the scope is cleared.

For an action form the same rule applies: Add mode has an empty baseline; Edit mode has the committed values `fillForm` wrote into `defaultValue`. The action type is applied first, and an unknown type is a conflict.

For Configs, `b` is the saved value of that key (`configSnapshot.fields[key]`). A key that is no longer editable, or whose saved value changed (the file was edited, or a draft was applied), is a conflict. Recovered values go through `setConfigValue` and the existing `validateConfigField`, so range checks still run before anything can be reviewed.

### 4.5 Limits and lifetime

| Limit | Value |
|---|---|
| Scopes kept | 5, least recently saved dropped first (Configs counts as one) |
| Fields per scope | 40 |
| One value | 16 384 characters. A longer value is **not stored** (never truncated) and the offer mentions "1 field was too large to keep" |
| Whole record | 128 K characters |
| Age | 4 hours from `savedAt`, checked on read |
| Debounce | 400 ms |

Storage errors (quota, access denied, private mode) are caught: drop the oldest scope and retry once, then give up. The page works exactly as it does today without storage.

### 4.6 When a record is cleared

Cleared for the affected scope: a successful **Apply** (including a console-confirmed apply reconciled by the heartbeat), **Discard draft**, **Discard & continue** in the `guardUnsaved` dialog, deletion or rename of the definition, Configs **Undo all** or a successful Configs apply. Cleared entirely: **sign out**, and an **actor mismatch** (the record stores the actor id; if a different admin signs in in the same tab, the record is purged without being offered).

A 401 does **not** clear anything. Expiry is the very case the record exists for.

### 4.7 Reading it back safely

The record is untrusted input like any browser storage. On read: parse in a `try`, require `version`, require `actor` to match, drop expired scopes, and rebuild every entry through a sanitiser that accepts only `{ v: string|boolean|number, b: same, l: string }` with a host id in the allowed set, a control id matching `^[A-Za-z0-9_.:-]{1,128}$`, and the limits above. A value is only ever assigned to an input's `value` or `checked` property or shown in a read-only box through `textContent`; it is never parsed as HTML or evaluated.

## 5. i18n

Plural keys use the existing `.one` / `.other` convention. Both `lang/en.yml` and `lang/vi.yml`.

| Key | English | Vietnamese (proposed) |
|---|---|---|
| `ui.recovery.offer.one` | "Unsaved text from before the reload was kept for {count} field." | "Đã giữ lại nội dung chưa lưu trước khi tải lại cho {count} trường." |
| `ui.recovery.offer.other` | "Unsaved text from before the reload was kept for {count} fields." | (same, plural-neutral in Vietnamese) |
| `ui.recovery.restore` / `.discard` | "Restore" / "Discard" | "Khôi phục" / "Bỏ" |
| `ui.recovery.restored.one` / `.other` | "Restored {count} field." / "Restored {count} fields." | "Đã khôi phục {count} trường." |
| `ui.recovery.conflicts.one` / `.other` | "{count} field changed in the meantime and was not restored." | "{count} trường đã thay đổi trong lúc đó nên không được khôi phục." |
| `ui.recovery.show` / `.dismiss` / `.copy` | "Show" / "Dismiss" / "Copy" | "Xem" / "Ẩn" / "Sao chép" |
| `ui.recovery.yourText` | "Your text" | "Nội dung của bạn" |
| `ui.recovery.gone` | "No longer in this form" | "Không còn trong biểu mẫu này" |
| `ui.recovery.tooLarge` | "{count} field was too large to keep." | "{count} trường quá lớn nên không được giữ." |
| `ui.recovery.definitionGone` | "Unsaved text for {name} could not be recovered because it no longer exists." | "Không thể khôi phục nội dung chưa lưu của {name} vì nó không còn tồn tại." |
| `ui.recovery.region` | "Recovered unsaved text" | "Nội dung chưa lưu được khôi phục" |

## 6. Interaction with M15d (gate round trip)

The reconnect path must stop depending on the dirty DOM surviving. Proposed rule, implemented here and used by M15d:

1. When a 401 puts the page behind the gate, the debounce has already written the record; the gate calls a synchronous flush as well.
2. On `loadSession` after a re-pair or a focus-resume, **before** the definition is re-selected, the page discards its dirty markers and values (`discardUnsavedInputs`) so `guardUnsaved` has nothing to ask about. This replaces the stray "Discard unsaved input?" dialog.
3. The definition then renders, finds the record, and offers **Restore / Discard** exactly as after a reload. One code path serves reload, crash, re-pair and focus-resume.

The same step applies to the route (`detail`) since the in-memory `formState`/`openFolds` are rebuilt from the snapshot.

## 7. Alternatives considered

| Alternative | Why not |
|---|---|
| Restore automatically after reload | Can overwrite newer content without the person noticing; decision 2 requires Restore/Discard |
| Bind to draft revision and source fingerprint only | Too coarse (section 4.4): both change on unrelated saves, and the fingerprint is per file and may be stale |
| `localStorage` | Survives tab close and is shared between tabs and between admins on a shared browser; `sessionStorage` is the approved scope |
| Server-side scratch storage | A new server surface and an expiry model for text that is not part of the draft; excluded by the "client-only" choice |
| Serialising the whole form DOM | Fragile across schema changes; per-control values with baselines are explicit and checkable |
| Putting editor state in the URL hash | Bookmarkable and pasteable into chat; editor internals should not travel |
| Warn-only (no recovery) | The fallback chosen only if decision 2 is revoked |

## 8. Security and privacy

- Stored: typed-unsaved field text, labels, baselines, the actor id, editor navigation. Not stored: credentials, cookies, CSRF or pairing tokens, the server draft, revisions.
- `console_command` and other text fields can occasionally contain something sensitive that an admin typed. It stays in that tab's `sessionStorage`, is never sent anywhere, is removed on sign-out, on apply, on discard, after 4 hours and when the tab closes. This is the exception the owner approved; `data-no-recovery` is the opt-out for any field added later that should never be recorded.
- Per-tab storage means a second tab, another browser profile or another device cannot see the record. An actor mismatch purges it.
- The `app.js` comment that says draft content is "deliberately never copied into browser storage" must be updated to describe this exception precisely.

## 9. Files (best estimate)

| File | Change |
|---|---|
| `resources/web/app.js` | one delimited recovery block (record, capture, offer, restore); `saveWorkspace`/`readWorkspaceSnapshot` for v2; small hooks in `loadSession`, `renderDetail`, the host draw paths, `restoreUnsavedInputs` (optional baseline map), `fillForm`/action form, Configs render, apply/discard/logout paths; update the storage-policy comment |
| `resources/web/index.html` | none expected (the banner is created in JS) |
| `resources/web/style.css` | banner and conflicts panel, both themes, narrow screens |
| `resources/lang/en.yml`, `vi.yml` | keys in section 5 |
| `resources/web/mock-server.js` | a way for a test to change a committed value behind the page's back (to produce a conflict) |
| `docs/wiki/en|vi` (editor page) | short "Recovered text" section |
| `docs/M15D_RECONNECT_AND_EXPIRY_DESIGN.md` | correct section 5.4 (done with this note) |
| `docs/M15_QOL_IMPORT_EXPORT_SESSION_SCOPE.md` | correct the C.1 wording (done with this note) |

No Java, no `run.sh`/`run.ps1` change: the new checks are browser-side (jsdom and Chromium). They go into the existing optional JS check steps.

## 10. Test plan

**jsdom**
- Sanitiser: wrong version, wrong actor, expired scope, oversize value, hostile ids and labels, non-string values, a prototype-pollution key (`__proto__`), a very large JSON.
- Limits: 5-scope LRU, 40 fields, 16 K value not stored and counted, 128 K total, quota error then retry, storage that throws on every call.
- Baseline rule for each row of the table in 4.4, including a `<select>` without the stored option.
- Capture: only dirty controls, replace semantics, empty set deletes the scope, the pending-offer merge, no password/hidden/`data-no-recovery`.
- Clearing: apply, discard draft, guard discard, rename/delete, Configs undo/apply, sign-out, actor change; a 401 clears nothing.
- Route v2: v1 snapshot still read; `slot`/`edit`/`folds` validation; an edit whose index now holds a different type is ignored.

**Chromium + axe (mock server)**
- Type in the command form, in trigger settings, in an Add-action form, in an Edit-action form, in a step and in a subcommand; reload; Restore returns each text. Without Restore nothing is applied.
- Reload with the trigger on `on_failure` and an action open for edit: same slot, same editor, same fold state, same Explorer collapse.
- Conflict: change the committed value through the mock after typing; reload; the field is not restored and its text can be copied from the panel.
- Offer then type elsewhere before deciding: offered text survives.
- Configs: edit two settings, reload, Restore; an out-of-range value is rejected by the existing validation.
- Gate round trip with M15d: expire with dirty text, paste the link, no discard dialog, offer appears, Restore works.
- Apply clears the record; sign-out clears it; a second reload after Restore still offers the text.
- Storage disabled: no errors, no banner, today's behaviour.
- Keyboard-only, both themes, narrow width, axe: no new violations; the banner does not steal focus.

**Real proxy (reported separately)**
- Reload mid-edit on a real server in a player-owned session and in the console-owned session; confirm the restored text is not in the draft until saved.

## 11. Decisions made in this note (small, reversible)

1. Per-field baseline instead of whole-draft revision as the validity rule.
2. Recovery key separate from the workspace key; snapshot payload bumped to v2 with v1 still readable.
3. Conflicts stay in the record until dismissed; a vanished definition is the one case reported once and dropped.
4. One code path for reload, crash, re-pair and focus-resume.
5. Age limit 4 hours; limits as in 4.5. All are constants.

## 12. Open points to verify during implementation

- Whether every dirty control that matters has a stable `id` (the Add-definition dialogs and some condition-editor controls may not); controls without an id are skipped, so this decides the coverage, not the correctness.
- The exact draw order of the lazily loaded hosts when Restore redraws in place; the hosts already merge carried text when drawn, but the order should be exercised by the Chromium test.
- Whether the condition-editor controls (`trigger-after`) should be marked dirty through the same marker, or need a small adapter.
- Whether to keep the Edit-action index restore at all if real use shows indexes shift often; it is guarded and can be dropped without affecting the rest.
