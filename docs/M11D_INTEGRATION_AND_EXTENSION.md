# M11-D — Integration seam, diagnostics mapping, and adding a Type

> **Superseded for the how-to.** For adding a command type, action, condition, event or trigger setting today, follow
> [EXTENDING.md](EXTENDING.md). This page is kept as the M11 design record; its "add a Type" steps predate M13F.

**Status:** Implementing document for milestone M11 (M11-D = task M11-T5).
**Audience:** Developer, Tech Lead, QA.
**Scope:** how the M11-A/B/C pieces connect (structured diagnostics and the Action Type registry), how a
diagnostic is mapped to a field, and the exact steps to add a supported Action Type. It documents the code as
integrated from M11-T1..T4; it is not a new design proposal.

## 1. The two seams

M11 adds two connectors between existing layers:

1. **Diagnostic seam** (M11-A + M11-B + M11-T2/T3): the parsers attach a structured `Diagnostic` to each
   `Problems.Entry`; the editor DTO carries it to the browser; the browser maps it to the exact control.
2. **Type registry seam** (M11-C/T4): one `ActionTypeRegistry` supplies the action vocabulary, the per-scope
   type lists, the editor field metadata, and the parser handler. `ActionParser`, `ActionSchema`, `EditorBrowser`
   and `WebViews` all read from it, so adding a Type is one registration instead of edits to several lists and
   switch chains.

The two seams meet in `ActionParser.parseEntry`: a registry handler receives the same
`ActionParser.ActionLocation` the built-in parsers use, so a registered Type reports diagnostics that map to
the same `actions.<index>.<key>` paths as a built-in Type.

## 2. Diagnostic pipeline

```
producer (parser/validator)        Diagnostic.of(code, fieldPath, actionIndex, kind)
        │                                   │
        ▼                                   ▼
Problems.Entry(message, level, where)  +  diagnostic identity
        │
        ▼
EditorFeedback.from(...)  →  field / code / actionIndex   (file + definition split out of `where`)
        │
        ▼
WebViews.feedback(...)    →  JSON row {level, file, definition, detail, where, field, code, actionIndex}
        │
        ▼
browser app.js  →  structuredActionIndex → structuredFieldPath → target → … → none
```

- **Producer.** `CommandValidator`, `ActionParser`, `CommandFactory` and `TriggerFactory` call
  `Problems.error(where, message, Diagnostic.of(...))` / `Problems.warn(...)`. The original human message is
  unchanged; the diagnostic is added next to it.
- **`Problems`** fills severity and copies the message into `detail` when the entry is recorded.
- **`EditorFeedback`** splits the `"<file> > <definition>"` prefix out of `where` and exposes `field`, `code`
  and `actionIndex`. All previous keys (`level`, `file`, `definition`, `detail`, `route`) are unchanged, so old
  consumers keep working.
- **`WebViews`** adds the three keys (`field`, `code`, `actionIndex`) to the JSON row. A problem that cannot be
  mapped carries `null` for all three, and the browser shows it verbatim without highlighting any field.

### 2.1 Field identity rules

- A **top-level** configuration field uses its bare key: `command`, `message`, `to-run`, `on`, `scope`, `every`.
- A field **inside an action list** uses `actions.<index>.<key>`, where `<index>` is the **one-based** action
  position — the same number as the `" > action N"` route and the editor's `action-block-N`.
- `actionIndex` carries that one-based number on its own; both `fieldPath` and `actionIndex` are `null` for a
  problem that is not inside an action list.
- An **unmappable** problem carries `fieldPath == null`. Consumers must then show the message without guessing a
  control. Do not infer a field from words in the prose.

### 2.2 Browser mapping precedence

`app.js` resolves a target in this order and never guesses from prose:

1. `structuredActionIndex(row)` (`row.actionIndex`) → `#action-block-<index>`.
2. `structuredFieldPath(row)` (`row.field`) → leaf key control (`#field-<leafKey>`, `on` → `#trigger-events`,
   `scope` → `#trigger-scope`).
3. an explicit API `targetId`;
4. the request's own `actionIndex`;
5. otherwise no target (verbatim message).

Field state is keyed by `editor area + field path` (`validationStateKey`), and each marked node carries
`data-validation-key`. Updating one field clears only its own key, so a still-invalid field stays marked. Every
invalid row is marked (`rows.forEach`), not just the first few.

### 2.3 Guarantees this mapping protects

- `missing required field 'command'` maps to `command`, never to `message`, even though both words occur in the
  same sentence (`M11aCheck.commandRegression`, `M10eCheck` validation assertions).
- Two simultaneously invalid fields are both marked; fixing one leaves the other (`M11-T3` assertions in
  `M10eCheck`).
- Unknown YAML fields are still preserved and reported as `field.unknown`; they are never dropped.

## 3. Stable diagnostic codes

Codes live in `Diagnostic.Codes` and are part of the identity a consumer may rely on; they must not change
silently. Groups include `field.*` (`field.missing`, `field.empty`, `field.not_text`, `field.not_list`,
`field.invalid_value`, `field.invalid_duration`, `field.invalid_sound`, `field.unknown`, …), `command.*`,
`placeholder.*`, `actions.*` / `action.*`, `trigger.*` and `schedule.*`. The matching `fieldPath` rule is in
§2.1.

## 4. How to add an Action Type

Everything a Type needs lives in `com.bachcter.velocityconduit.actions.ActionTypeRegistry`.

### 4.1 The contract

```java
ActionTypeRegistry.Type type = new ActionTypeRegistry.Type(
   "my_type",                                   // id; normalised (lower case, '-'/' ' → '_'), never empty
   EnumSet.of(ActionTypeRegistry.Scope.COMMAND, // one or more of COMMAND, TRIGGER, PROXY_TRIGGER
              ActionTypeRegistry.Scope.TRIGGER),
   List.of(                                     // editor fields, in form order (never includes `type`)
      ActionTypeRegistry.Field.required("message", "text shown to the player"),
      ActionTypeRegistry.Field.optional("channel", "where the note goes")
   ),
   (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> {
      // read fields, report problems, return an Action or null
   }
);
```

- `Scope.COMMAND` — an action list inside a typed command sequence.
- `Scope.TRIGGER` — the actions of a player-scoped trigger.
- `Scope.PROXY_TRIGGER` — the actions of a proxy-wide trigger (no player available).
- `fields` drives the guided editor form (`ActionSchema.form`), `allowedKeys` and the "known key" set, and the
  `WebViews.actionList` per-type schema — no `app.js` edit is needed.
- The `Handler` is the only place for genuinely type-specific runtime behavior. It runs the same way the
  built-in handlers do; the registry only wires an id to it.

### 4.2 Steps

1. **Add the handler.** If the behavior is new, add a `static Action parseMyType(...)` next to the other
   `parseXxx` methods in `ActionParser` (or reuse an existing one). It receives
   `Map<String,Object> fields, List<CommandParameter> parameters, boolean allowRunTrigger, boolean proxyWide,
   ActionParser.ActionLocation at, Problems problems` and returns `null` after reporting an error.
2. **Report diagnostics.** Use `problems.error(at.where(), "<message>", at.diagnostic(Diagnostic.Codes.X, "<key>"))`
   (or `Diagnostic.of`) so the problem maps to `actions.<index>.<key>` exactly like a built-in handler.
3. **Register the Type.** Add a `register(new Type(...))` line to `ActionTypeRegistry.registerDefaults()` in the
   order the editor should offer it. Registration is additive; a later `register` with the same id replaces the
   earlier one.
4. **Prove it.** Extend `M11cCheck` (or add a check) that registers a test-only Type and asserts it appears
   through `ActionSchema.types`/`fieldsOf`/`form`, through `WebViews.actionList`, and that it validates and
   serialises through `ActionParser` and `ActionLists`. The built-in vocabulary assertions in `M11cCheck` must
   stay byte-for-byte, so a new Type must not silently reorder or rename an existing one.

### 4.3 Rules and compatibility

- Do **not** add a parallel hand-maintained type list. Derive from the registry.
- Do **not** force a Type with distinct semantics into generic fields; keep its rules in its handler.
- An **unknown** type is still rejected with `action.invalid_type` and the valid-type list; an **unknown field**
  on a known type is still `field.unknown`. Do not silently drop fields or rewrite YAML.
- Draft isolation, permissions, Review/apply, confirmation and rollback are unchanged by registering a Type.

## 5. Integration and verification (M11-D)

The integration branch `feature/cte71-m11d-integration` merges T1+T2+T3 (`feature/cte70-m11b-field-lifecycle`)
and T4 (`feature/cte68-m11c-action-registry`). The only real conflict is `ActionParser`:

- T1 replaced the entry's raw `String at` with a structured `ActionParser.ActionLocation` (prose route, one-based
  index, definition kind) so handlers can attach a mapped diagnostic.
- T4 replaced the hand-maintained type lists and dispatch with `ActionTypeRegistry`, whose `Handler` initially
  took a raw `String at`.

The integration keeps **both**: `ActionLocation` is the handler parameter (made public so `ActionTypeRegistry`
and check programs can use it), and the registry supplies the vocabulary and dispatch. Registry-derived scope
checks (`ActionTypeRegistry.isKnown`, `proxyTypes()`) replace the old hard-coded
`run_trigger`/`console_command`/`player_command` checks, and every error keeps its structured diagnostic.

`tools/check/run.sh` is the acceptance gate. It also had two stale, pre-existing assertions on `origin/main`
(`style.css` still expected the removed `.field-help` selector; `M10hCheck` pinned an old
`app.js?v=…` cache-busting value). M11-D updates those checks to assert the current behavior instead of the old
asset text. The static asset checks now verify ETag-based revalidation with stable `/app.js` and `/style.css`
URLs, so UI edits no longer require manually changing query-string version values.
