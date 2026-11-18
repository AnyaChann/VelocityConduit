# M14 — Chat Editor Overhaul: Scope

**Status:** Implemented at code level for players (menu, lists, forms, action/step/subcommand screens, review and apply, flow, drafts, backups); real-proxy acceptance pending. The open questions in section 6 were settled by owner review during implementation.
**Milestone:** M14, following M13/M13F.
**Audience:** Project owner, Tech Lead, Developer, QA.
**Primary outcome:** Make the in-game Chat editor (`/velocityconduit editor ...`) as approachable as Weditor, so an admin can create and change Commands and Triggers without memorising command syntax.

## 1. Why

Weditor is visual: the admin clicks, picks from lists and sees the result. The Chat editor is a typed command language with a long syntax to remember. The owner's assessment is that it is very hard to use and not friendly. The current implementation supports that:

- `editor` with no arguments prints a single ~30-line syntax reference (`EditorCommand.usage`). It is a manual, not a starting point.
- Most work is done by typing, not clicking: `set <command|trigger> <name> <field> <value>`, `change command <name> [type] key=value ...`, `action add|edit|delete|move command <name> <index> ...`, `trigger <name> condition|proxy add|remove|group|clear ...`, `dryrun [event <e>] [player <name>] ...`. The admin must know kinds, field names, indexes and the order of arguments.
- The form view (`form command <name>`) lists fields as plain text and ends with "edit with `set command <name> <field> <value>`". Fields are not clickable.
- Navigation is flat. There is no persistent "where am I" state, so every command repeats `<kind> <name>`.
- Confirmation uses `confirm <token>` / `cancel <token>` and `drafts`. The concepts (draft, token, revision) are exposed to the admin.
- Console and player share the same text-heavy output. Click targets exist in some places (`button` / `prompt` in `EditorCommand`) but are not the main path.

M13F already unified the editor core (drafts, codecs, registries, Chat/Web parity). That means M14 can be a **presentation and interaction** milestone over the existing core, not a rewrite of editing semantics.

## 2. Goals

- A new admin can create, edit, enable/disable and delete a Command or Trigger by following on-screen prompts, with no need to read a syntax list first.
- Every Chat screen shows its next valid actions as clickable controls. Typing remains possible but is never the only way to reach a function.
- Reduce what an admin has to know: no tokens, revisions, field-name spellings or list indexes in the normal flow.
- Keep full parity with the current capabilities (Commands, Triggers, Conditions, Action Lists, Steps, Subcommands, Backups, diff, preview, dry run). Nothing available today may become unreachable.
- Keep the safety model unchanged: drafts, validation through the shared parsers, review and confirm, backups, rollback, permission nodes, console support.

## 3. Proposed workstreams (to be confirmed)

These are directions, not commitments. Each needs a short design note before implementation.

1. **Guided entry point.** `editor` opens a menu screen (Commands, Triggers, Backups, Drafts, Help) instead of a syntax dump. The full syntax list moves to an explicit `help` page.
2. **Editing session ("current target").** Opening an item makes it the current one for that admin. Follow-up controls and commands act on it without repeating `<kind> <name>`. A clear header always shows the target, draft state and unsaved changes.
3. **Clickable forms.** Each field in a form is a control: boolean and enum fields cycle or offer choices; text/number fields prefill the chat input with the correct command (`suggestCommand`); required/invalid fields are marked inline using the existing field-level validation.
4. **Guided builders** for Action Lists, Steps, Subcommands and trigger Conditions: pick the type from a list, then fill fields one at a time, with a visible preview of the result. Reorder and delete are buttons, not index arguments.
5. **Friendlier save flow.** Replace the visible token flow with a plain "Review changes → Apply / Discard" screen (diff, validation problems and destructive/privileged warnings shown together). Tokens stay as an internal safety mechanism; the typed `confirm <token>` fallback stays for console.
6. **Better feedback.** Consistent, short, translated messages that say what changed and what to do next, replacing raw validation text where a clearer message is possible.
7. **Tab completion and discoverability.** Suggestions for kinds, names, fields, types, enum values and event ids on every typed command, so the command language is also learnable.
8. **Simple visualised flow (first version implemented).** `editor flow <kind> <name>` draws the stages of a definition (`WHEN -> IF -> DO` for a trigger, `TYPES -> DO` for a command) and its chain links (`FROM` / `NEXT`), read from the stored YAML. Weditor's full chain map (several levels in both directions) is not reproduced; each link opens the next flow with one click.
9. **Console parity.** The console gets the same flow expressed as explicit commands (no click events), as today.

### 3.1 UI principles (modelled on LuckPerms' in-game output)

The current Chat editor prints text, mostly grey, with no obvious thing to click (the `editor` usage screen is a ~30-line syntax list). M14 screens follow these rules. LuckPerms is the reference for the feel; these rules are written from its observed behaviour, not from its source.

1. **Show controls, not a manual.** The first screen is a row of buttons (`[Commands] [Triggers] [Backups] [Drafts] [Help]`). The full syntax list lives only on `help`, and `help` shows just the group being asked about.
2. **Actions sit on the row they act on.** Each list row carries its own buttons, for example `● welcome  chat  [Edit] [Copy] [Off] [✕]`. No screen requires typing `<kind> <name>` for something that is already on screen.
3. **Explanations go in hover.** Field help, full syntax and the reason a button is disabled are `HoverEvent` text. The visible line holds the name, the value and the buttons.
4. **Fixed visual hierarchy.** One colour for titles, grey for labels, white for values, aqua `[bracketed]` buttons, yellow/red for warnings and destructive actions. Titles and footers use a consistent separator line; long lists are paged.
5. **Show only what is relevant.** Hide controls the actor has no permission for (`EditorPermission`) and fields the active Command Type does not use. A disabled control explains why in its hover.
6. **Buttons prefill typing.** Where text is needed, the button uses `suggestCommand` (as `prompt()` already does) so the chat box opens with the correct command and the admin only types the value. Nothing with a placeholder is ever executed by a click.
7. **Self-contained screens.** Chat scrolls, so every screen re-sent after an action shows its header (target, draft state) and its next controls. Target card layout:
   ```
   ── welcome ── [chat] ● enabled ──────────
    message      "Hello {player}"      [Edit]
    permission   (unset)               [Set]
    Actions (3)  [View] [+ Add]
   ──────────────────────────────────────────
    [Preview] [Dry run] [Diff]   [Apply] [Discard]
   ```
8. **Hand off to Weditor for heavy input.** Long messages and many-field edits offer a link to Weditor (`/velocityconduit web`) instead of forcing them through chat.
9. **Console stays explicit.** The console cannot click, so each control renders as its equivalent command line, as `control()` does today.

## 4. Non-goals

- Changing what the editor can edit, the YAML schema or the shared editor core semantics.
- Weakening drafts, validation, review/confirm, backups, rollback or permission checks.
- A free-form chat-based raw YAML editor.
- Replacing Weditor, or porting Weditor-only features (Configs tab, Wiki) into Chat.
- Dropping the existing typed commands. They are kept (for scripts, console and muscle memory) even if the guided flow becomes the main path.

## 5. Constraints and risks

- **Chat is not a GUI.** Minecraft chat has no inputs, popups or in-place updates. Ideas must be expressed with click events, `suggestCommand`, hover text, paging and message cleanup. Re-sent screens will scroll previous output away, so each screen must be self-contained and short.
- **Client differences.** Click/hover behaviour must degrade sensibly. The console cannot click at all.
- **Keep Chat/Web parity.** Any new interaction must still go through the shared editor core (`EditorBrowser`, `OperationRegistry`, forms and schema) so the M13F parity matrix stays true.
- **i18n.** All new text goes through the existing language catalog (`lang/en.yml`, `lang/vi.yml`); command syntax and identifiers are not translated.
- **Size.** `EditorCommand` is already ~2,600 lines. M14 should split rendering (screens, components) from Brigadier wiring rather than grow that file further.

## 6. Open questions for the owner

1. Which tasks are the worst today (creating a command, editing actions, building trigger conditions, confirming/applying, something else)? That decides workstream order.
2. Is the main audience players with an operator/admin permission in game, or admins who mostly use the console? This changes how far to go on click-based flows.
3. Should the guided flow replace the typed syntax as the documented default, with the syntax moved to `help`?
4. Should chat dialogs (Minecraft 1.21.6+ dialog screens) be considered for text input, given Velocity support and the project's compatibility range, or is chat-only a hard constraint?
5. Is a "wizard" for creating a first command (type → name → key fields → review) in scope for M14, or a follow-up?

## 7. Acceptance (draft)

- A tester who has never used the editor can create and apply a working command and a working trigger using only on-screen controls.
- Every existing capability in the M13F parity matrix is still reachable, by click and by typed command.
- Existing Chat/Web regression checks still pass; new checks cover the menu, current-target flow, clickable form fields, builders and the review/apply screen.
- Real-proxy QA covers a player session and the console.
