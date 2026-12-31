# Extending VelocityConduit: command types, actions, conditions and events

> Writing **another plugin** that adds to VelocityConduit? Use the public API instead: [docs/API.md](API.md). This page
> is for changing VelocityConduit's own code.

This is the developer checklist for adding a new **command type**, **action**, **condition** or **trigger event** to
this fork, as the code stands after M13F. Each section says what you must write, what you get for free, and which
check proves it.

## How the pieces fit

Every vocabulary lives in one immutable registry. The plugin builds one `RegistrySet` at startup
(`VelocityConduit`, `RegistrySet.builtIns().build()`) and passes it to the parsers, the trigger runtime, the Chat editor
(`EditorCommand`) and the web editor (`WebServer` / `WebViews` / the page script in `web/js/`). The editors render from the registry's
metadata, and the parsers ask the registry for each entry's handler. So adding something means registering it once.
You do not add it to a list in an editor.

| Registry | Holds | Built-ins are registered in |
|---|---|---|
| `CommandTypeRegistry` | command `type:` values, their fields and what they own | `CommandFactory.addBuiltIns` |
| `ActionTypeRegistry` | action `type:` values, their fields, scopes, preview | `ActionTypeRegistry.Builder.addBuiltIns` |
| `ConditionRegistry` | condition leaves and groups, their checks, labels | `ConditionRegistry.Builder.addBuiltIns` |
| `TriggerEventRegistry` | `on:` values, context, capabilities, labels | `TriggerEventRegistry.Builder.addBuiltIns` |
| `TriggerFieldRegistry` | trigger settings and when they apply | `TriggerFieldRegistry.Builder.addBuiltIns` |
| `ActionSlotRegistry` | the action lists of a definition (`actions`, `on_failure`, `on_error`) | `ActionSlotRegistry` |
| `PlaceholderRegistry` | the `%name%` placeholders, their scope and (for an integration's) the integration they need | `PlaceholderRegistry.Builder.addBuiltIns`; an integration declares its own through `Integration.placeholders()` (names `<id>_<name>`) |

Rules (Gate A, checked by `M13F*Check`):

- Registries are built with a `Builder`. A duplicate id fails at `build()`. There is no static, mutable registry and
  no `register` / `unregister` at runtime.
- Add a built-in to the `addBuiltIns` of its registry. To try something without touching the built-ins (a test, a
  local fork), use `RegistrySet.builtIns().action(…)` / `.command(…)` / `.condition(…)` / `.event(…)` /
  `.triggerField(…)` before `build()`.
- **Do not** put an id list or an id comparison in the page script (`web/js/*.js`), `WebViews`, `EditorBrowser` or `EditorCommand`.
  `M13F9Check` fails if you do. If an editor needs to know something about a type, add it as metadata on the
  registry entry (a capability, a field flag, a preview) and read that.
- *Other plugins* do not change these registries' code: they add trigger events, placeholders and conditions through
  the public API (`ConduitRegistrar`, M32c), during the proxy's start, before `build()`. Each such plugin becomes an
  integration of kind `ADDON` (`addon/AddonIntegration`), contributed like VeloAuth's vocabulary; its events run under
  spare `TriggerType` tags (`PLUGIN_EVENT_01` … `64`). They may add actions too (M32d), which `DraftInspector` always
  treats as privileged (`DraftInspector.pluginActions`, set at start-up from the action types that `needing()` an
  integration). Adding a command type still means changing this plugin's code. See the [M32 scope](M32_PUBLIC_API_SCOPE.md).

## Add an integration (another plugin, or a part of the proxy)

An integration is one class in `com.bachcter.velocityconduit.integration` that implements `Integration`. VeloAuth (`VeloAuthIntegration` + `VeloAuthBridge`) and the proxy (`ProxyIntegration`) are the two examples. Do **not** add a compile-time dependency on the other plugin: look it up by id and read it by reflection, and make everything optional.

1. **Id and kind.** A stable lower-case `id` (also the key under `integrations:` in `config.yaml`; add it to `IntegrationManager.CONFIGURABLE_IDS` and `IntegrationManager.builtIns`) and `Kind.PLUGIN`.
2. **`discover(Context)`.** Find the other plugin (`proxy.getPluginManager().getPlugin(id)`) and check the exact class and method shape you need. Return `Discovery.active(version)`, `absent(reason)` or `incompatible(version, reason)`. No listeners, no side effects. An exception becomes `FAILED`, never a crash. Give `probe(Context)` (same detection, no console output) if `discover` has side effects, because `integrations check` calls it.
3. **`start(Context, Services, errors)`.** Register listeners only here. Route every foreign call through `errors` so it is counted; throwing is allowed but means `FAILED`. Hand data to the plugin through `Services` (add a field there if you need a new one).
4. **Vocabulary.** (An integration's events are declared in the integration class, as `VeloAuthIntegration.authSuccessEvent()` is (`veloauth_auth_success`, with `.from("VeloAuth")` so the editor lists it under its own source heading), and added with `contribute`; a plugin with a similar login event declares its own, named `<id>_<what>`, and never reuses another source's event; production starts from `RegistrySet.coreBuilder()`. To make it part of `RegistrySet.builtIns()` for tests and defaults, also call your `declare…` helpers from `TriggerEventRegistry.Builder.addBuiltIns` / `ConditionRegistry.Builder.addBuiltIns`.) Override `placeholders()` (names must start with `<id>_`; the value must come from cached data and must not block) and, for events or conditions, `contribute(RegistrySet.Builder)`; mark them `needing("<id>")` (`Event.needing`, `Leaf.needing`, `PlaceholderRegistry.Entry.requiring`). Declarations are registered whatever the state, so a definition that uses them stays valid when the plugin is missing. A blocking read belongs behind `IntegrationManager.call` (`integrations.call-timeout`).
5. **Texts.** Add `log.integration.*` / reason text to `lang/en.yml` and `lang/vi.yml`. The start-up line, `integrations`, `integrations info` and the Configs section need nothing else: they read the report and the `needing` metadata.
6. **Checks.** Add a fake-plugin check like `M16aCheck` (absent, incompatible, active, throwing) and, for vocabulary, one like `M16cCheck`. Real-proxy proof goes in `docs/M16_ACCEPTANCE.md`.

After any change: run `tools/check/run.ps1`. It builds with Maven and runs every check, including the drift suite
(`M13F9Check`), the registry and parser agreement checks (`M13F4Check` to `M13F7Check`) and the optional browser
checks.

---

## 1. A command type

**Example:** a `redirect` type that sends the player to a server.

What to write:

1. **Runtime tag:** add a value to `types/CommandType`.
2. **Command class:** a `BaseCommand` subclass in `types/commands/` (see `MessageSelfCommand`). Its constructor calls
   `super(base.name, CommandType.REDIRECT, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound,
   base.permission)` and sets `this.action`, the `Action` run when the command is used.
3. **Registration** in `CommandFactory.addBuiltIns`:

   ```java
   builder.add(new CommandTypeRegistry.Type("redirect", CommandType.REDIRECT,
      List.of(FieldSpec.required("server", "the server to send the player to")),
      (name, section, base, registries, where, problems) -> {
         String server = CommandValidator.text(section, "server", true, where, problems);
         return server == null ? null : new RedirectCommand(base, server);
      }));
   ```

   - `FieldSpec.required/optional(key, help)`, optionally `.of(FieldKind.MULTILINE_TEXT | BOOLEAN | STRING_LIST | …)`.
     The kind decides the editor control and how a value is written back.
   - Report problems with `problems.error/warn(where, …)`. Pass a `Diagnostic` when it names a field, so the editor
     marks that field.
   - If the type owns an action list or numbered steps, add `.withCapabilities(Capability.ACTION_LIST)` or
     `STEP_LIST`. The editors show the block editor or the step list from that; they never compare type ids.
   - `usages`, `subcommands`, the arguments, `conditions`, `confirm`, `warmup`, `once` and `missing` are common to every type:
     `CommandFactory` reads them, and `CommandUse` asks them before `this.action` runs. Your class gets what was typed as
     placeholders, with the defaults filled in.
   - A new kind of argument is a value of `ArgumentType.Kind`. Its place in the list says which kind gets a word that fits
     several; put the more exact one first.

You get for free: the type in the Chat and web type pickers, its fields with help text and the right controls,
inactive-field preservation when the type changes, subcommands, validation messages on the right field, and parity
between Chat and web.

Also check:

- If the command runs commands with full trust (like `console_command`), add it to `editor/DraftInspector`. That class
  keeps a deliberate, fail-closed list of privileged types: Apply then needs the console confirmation.
- `FlowPreview` describes command types for the dry-run preview; a type with special flow (steps) needs a line there.
- The files a new server gets (`default-commands.yaml`, `default-triggers.yaml`) hold examples of what is special about the
  plugin; those that others would see are switched off. Whatever else helps a beginner is a preset. `M1Check` and `M38aDefaultsCheck`
  load all of it, the comments too, and fail on a warning.
- Both files are kept in the editor's own format, so the first edit made in Weditor changes only the edited lines. Write
  block lists (`- item`), not `[a, b]`; quotes only where the editor puts them. `DefaultsFormatCheck` fails when a file is
  not in that format and writes the editor's version to a temporary file, which you can copy over. Their earlier
  hand-written copies in `tools/check/fixtures/` keep the hand-written style covered; leave those as they are. So do the
  longer example files that shipped up to 1.9.1 (`example-commands.yaml`, `example-triggers.yaml`), which many checks and
  the mock open.
- Something new (a command type, an action, an event) has to be shown in a default file, a bundled preset or the Wiki's
  *Worked examples*, or be excused with a reason in `M38aDefaultsCheck`, which fails otherwise.

## 2. An action

**Example:** a `chat_clear` action, or a `shout` action with a text field.

What to write:

1. **Action class** in `actions/`: implement `Action` (`void run(ExecutionContext context)`). Read placeholders and
   the player from the `ExecutionContext`. If it can fail, report the outcome the way the existing actions do, so
   `on_failure` / `on_error` can react.
2. **Registration** in `ActionTypeRegistry.Builder.addBuiltIns`:

   ```java
   builder.add(new Type("shout", EnumSet.of(Scope.COMMAND, Scope.TRIGGER),
      List.of(
         Field.required("message", "text shown in large letters").of(FieldKind.MULTILINE_TEXT).playerText(),
         Field.optional("volume", "0.0 to 10.0 (default 1.0)").of(FieldKind.NUMBER)
      ),
      (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseShout(fields, parameters, at, problems))
      .withPreview("message", true));
   ```

   - **Scopes:** `COMMAND` (in a `sequence` command), `TRIGGER` (in a per-player trigger), `PROXY_TRIGGER` (in a
     trigger that runs once for the proxy, with no player). Only offer `PROXY_TRIGGER` if it works without a player.
   - **Fields:** `Field.required/optional(key, help)`. The registered fields are the accepted keys; any other key is
     reported as unknown.
     - `.playerText()` marks text a player sees. Its MiniMessage / legacy format is checked when it loads, the editor
       renders it and puts the text tools above it, and it is part of the summary. A `MULTILINE_TEXT` field also accepts a list of lines.
     - `.withPlaceholders()` marks a field that is no such text but whose placeholders are filled when the action runs, such
       as a command or a value to store: the editor puts **Insert** at the end of its line. Fields of an add-on's action
       always are.
     - `.inSummary()` or `.inSummary("-> ")` puts a field in the one-line summary shown in the editor's block list.
   - **Preview:** `.withPreview(effect, renderable)`. `effect` is the kind of card (`message`, `title`, `sound`,
     `command`, `trigger`, …). `renderable` is true when the preview can show the result statically and false for
     anything that runs something (it is then shown as NOT_SIMULATED).
   - **Show me:** an action that only shows something implements `VisibleAction` instead of `Action`: `show(context)` sends it
     to `context.receiver()` and nobody else, changes nothing, and returns what takes it away again, or null. *Show me* leaves
     out every action that does not, so do this only for what a player sees or hears. `M40ShowCheck` tries each of them.
   - **Handler:** turns the YAML fields into an `Action`, or reports problems and returns null. Put the parsing next to
     the others in `ActionParser`, using `requiredText`, `optionalText` and `duration`, and pass `at` so diagnostics
     land on the field.

   - **For others (`to`, M43d):** `.addressed()` gives the type the field `to`. The action then acts on `context.receiver()`, who
     gets it, while `context.player()` stays the one the list runs for and the one its texts are about. It is called once for
     each receiver. If doing it to somebody else is a matter of trust, add the type to `FOR_OTHERS` in `DraftInspector`.
   - **For the next one to wait (`wait`, M43d):** `.awaited()` gives it the field `wait`; the action is an `OutcomeAction`, and
     the list goes on when its stage is complete. `if` comes with every type and needs nothing.
   - **An action that holds actions (M43d)** implements `FlowAction`: `lists()` names its lists, and `begin(context)` gives a
     `Flow` whose `next()` says what runs now, or in how long to ask again. It never waits itself, so it holds no thread. Its
     fields are of the kind `ACTIONS` or `BRANCHES`, read with `ActionParser.inner`, and it is registered in `FlowParser`. Weditor,
     the chat editor, *Try it* and *Show me* read the kinds of the fields; how a branch looks is in `web/js/branches.js`.

   - **Optional parts (M40d):** an optional field of a command, and an optional group of a trigger's settings, waits under
     *More options* in Weditor while it is empty. The line beside it is `ui.optionWhy.<key>` in both language files
     (`M40SimpleCheck` asks for it); a type that comes from an add-on shows its help text instead.

   - **In the searches of Weditor (M43):** events, conditions and command types are chosen the same way. Their icons, and the groups of the
     conditions, are in `web/js/pick-lists.js`; an event stands in the group its registration names. Further words people look for are
     `ui.pick.findEvent.<event>` and `ui.pick.findCondition.<condition>`. Nothing of that is needed: without it a sign for all stands there.
     *Add action* lists the types in groups. Give yours a group and an icon in `web/js/pick.js`;
     one without stands in the last group. The words people look for are `ui.pick.find.<type>` in both language files.

You get for free: the action in every list it is allowed in (and only those: primary, `on_failure`, `on_error`, proxy
triggers), the add/edit form in Chat and web, the format check, the summary, the rendered preview, unknown-key
warnings, and Chat and web parity.

Also check:

- If the action runs a command with full trust, add it to `editor/DraftInspector` (see above).
- `M13F7Check` compares, for every slot and context, the action types the editor offers with the ones the parser
  accepts. `M13F9Check` registers a synthetic action and proves the format check, summary and web rows need no other
  code.

### A new version of the game (M43f)

Menus, dialogs, sidebars and books are packets that the plugin writes itself (package `game`). Their numbers, and those of the items,
are in `src/main/resources/game/packets.txt` and `items.txt`, by protocol version. A version that is not in them gets nothing of the
four and one line in the console; nothing is guessed. To add one:

1. Add it to `VERSIONS` and `NAMES` in `tools/game-table/make.cjs`.
2. Run `tools/game-table/reports.cjs <folder> <version>`, which lets the game's own server write down its numbers, and then `make.cjs`. Where another source knows the
   packets as well the two are compared, and a difference ends the script.
3. Run `M43ScreensCheck` with `VC_UPDATE_FIXTURES=1` for the fixture of Weditor's items, and once more without it.
4. Try a menu, a dialog, a sidebar and a book with a player of that version: a table can be right while the shape of a packet changed.

New items get a picture in Weditor from their name (`web/js/game-items.js`); one that needs a drawing of its own gets it there.

## 3. A condition

**Example:** `world_time` or `name_starts`.

A condition reads **one fact** about the event (`ConditionRegistry.Fact`: `PLAYER_NAME`, `SERVER`, `PERMISSIONS`,
`FIRST_JOIN`, `AUTH_METHOD`, `ONLINE_PLAYERS`).

**If it reads an existing fact**, a registration is all you write, in `ConditionRegistry.Builder.addBuiltIns`:

```java
this.add(new Leaf("name_starts", Scope.PLAYER, ValueKind.TEXT, "", "the player's name starts with this", List.of())
   .checkedBy((PlayerHandler)ConditionParser::nameStarts, Fact.PLAYER_NAME));
this.leafLabel("name_starts", "has a name starting with", "has a name not starting with");
```

- `Scope.PLAYER` conditions get a `PlayerHandler` (value → `Condition` over a `ConditionContext`). `Scope.PROXY`
  conditions get a `ProxyHandler` (value → `ProxyCondition` over a `ProxyConditionContext`).
- `ValueKind` (`TEXT`, `TEXT_OR_LIST`, `BOOLEAN`, `COUNT_OR_RANGE`) decides the editor's value control. `options`
  lists known values, which become suggestions; the parser should only warn about unknown ones.
- `leafLabel(id, positive, negated)` gives the phrase used in the editor's sentence ("The player *is on server* lobby")
  and its "is not" form. A phrase that is a sentence without the player ("today is …") goes into `SPEAK_FOR_THEMSELVES`.
- `leafSuggestions(id, "servers")` offers the proxy's registered servers as values (`"players"` for online players).

You get for free: the runtime check (`ConditionParser` / `ProxyConditionParser` call the leaf's handler), the dry-run
preview (`DryRunConditions` runs the same check and answers UNKNOWN when the fact is missing), the editor's builder,
summary sentence and is/is not choice, the "Would it run for…" test, and Chat editing. A leaf registered without a
handler is reported as unhandled when it is used, never silently accepted.

**If it needs a new fact**, also:

1. Add the fact to `ConditionRegistry.Fact`.
2. Carry it in `triggers/ConditionContext` (the runtime facts) and fill it where `TriggerManager.fire` builds the
   context.
3. Add it to `editor/DryRunContext`: the field, its builder method, `knows(Fact)` and `asConditionContext()`.
4. If the editor's live test should know it, extend `web/LiveFacts` and the `/api/conditions/test` handler.

Checks: `M13F6Check` (parser agreement, labels, the live test) and `M13F9Check` (a synthetic condition works in the
runtime, the preview and the test with no other code).

## 4. A trigger event

**Example:** `kick` (the player was kicked) or `server_ping`.

This is the largest of the four, because something has to fire the event.

1. **Runtime tag:** add a value to `triggers/TriggerType`, with its YAML id.
2. **Registration** in `TriggerEventRegistry.Builder.addBuiltIns`:

   ```java
   this.add(Event.of("kick", TriggerType.KICK, ExecutionContext.PLAYER, Capability.EVENT_SOURCE, Capability.PLAYER_LEAVING)
      .shown("A player is kicked", "When the proxy or a server kicks a player.", "Player activity"));
   ```

   - **Context:** `PLAYER` (runs for one player), `PROXY` (runs once, no player) or `SCOPE` (the trigger's `scope`
     decides).
   - **Capabilities:** these say which settings apply and how the event behaves. `EVENT_SOURCE` means something
     outside the trigger system fires it. `PLAYER_LEAVING` warns that permission and server data may be gone. There
     are also `SERVER_SWITCH`, `INTERVAL`, `SCHEDULE`, `CHAIN_TARGET`, `AUTH_METHOD_VALUE` and
     `SHARED_JOIN_MOMENT`. Settings in `TriggerFieldRegistry` apply through `capability:…` rules, so a new event that
     declares the right capabilities gets the right settings without new rules.
   - **A setting only this event reads** (M43e: `words`, `channel`, `cookie`, `dates`) is a field of its own in
     `TriggerFieldRegistry` and `TriggerSchema`, and a part of `Wants`; a dry run names it (`DryRun.alsoWaitsFor`).
   - **`.shown(label, description, group)`:** how the editor lists it. Without it the event is listed by its id under
     "Other".
3. **Fire it:** listen to the Velocity event (a `@Subscribe` method; see `VelocityConduit` and the
   `integration/VeloAuthBridge` pattern for an optional plugin). Then call a `TriggerManager` method that does what
   `connected` / `disconnected` / `authenticated` do: it ends in `fire(TriggerType.KICK, player, previousServer,
   firstJoin)`. If the event brings a new value for conditions or placeholders, add it as a fact (see section 3) and a
   placeholder variable in `fire`.

You get for free: the event card in the web picker (grouped and described), the settings that apply to it, the lock
against mixing a proxy-wide event with others, the condition builder, Chat editing, and the parity sweep in
`M13F5Check`, which checks every event combination against the real parser.

## 5. A trigger setting

**Example:** a new key such as `world:`.

1. `TriggerFieldRegistry.Builder.addBuiltIns`: `new Field("world", "capability:…", "why it does not apply", false)`.
   The `when` rule (`event:<id>`, `capability:<name>`, `context:player|proxy`, joined with `&`) decides when the
   editor shows it and when the parser accepts it.
2. `editor/TriggerSchema`: add the key to `Field` and give it a presentation in `presentation(...)`: label, control
   kind, placeholder, help and **group**. Use an existing group (`Event details`, `Timing`, `Per-player limits`,
   `Only when`, `If it is still running`, `After it runs`) or add one to `GROUP_ORDER` and `groupHelp`.
3. `triggers/TriggerFactory` and `Trigger`: parse it and use it at runtime.

`M13F5Check` requires the editor and the parser to agree for every event combination, and `M13F5Check.groupHelp`
requires every group to explain itself.

---

## Translations of registry text

The English text you give a registration (an event's `shown(...)` label, description and group, a condition's
`leafLabel` and help, a `groupLabel`, an action or command field's help, an action list's label and help, a trigger
setting's label, help, options and group) is translatable without any extra step:

- `i18n/RegistryText` derives a message key from the id, for example `registry.event.<id>.label`,
  `registry.condition.<id>.negLabel`, `registry.action.<type>.<field>.help`, `registry.slot.<id>.label`,
  `registry.triggerField.<key>.label` or `registry.triggerGroup.<slug>.label`. The English text stays in your
  registration and becomes the key's English value; do **not** copy it into `lang/en.yml`.
- Weditor and the chat editor receive the English text and show it in the reader's language when a language file
  translates the key; until then they show your English.
- Add the translation of each new key to `src/main/resources/lang/vi.yml` (and any other bundled language): the
  localization check requires every bundled language to translate every key. Then refresh the Node mirror with
  `VC_UPDATE_FIXTURES=1` on `M13I18nWikiCheck` (it rewrites `tools/check/fixtures/registry-en.json`).
- Two registrations with the same English text must translate it the same way, because the interfaces find the key
  by its English text; the check reports a conflict.

---

## The Wiki reference documents every registration (M17c)

The Wiki's Command types, Action types, Trigger events, Conditions and Placeholders pages are generated at run time from
the registries (`editor/ReferenceCatalog`, served by `GET /api/reference`). A new registration appears there with no
documentation edit, but only if it carries what a reader needs. `M17ReferenceCheck` fails the build otherwise:

- **A name and a sentence.** Events already have them (`shown(label, description, group)`), conditions too (`leafLabel`
  and the leaf's help), placeholders through their description, and
  through `.called(label, sample)` (a few words and an example) for the Insert list of Weditor. A command type and an action type need
  `.shown("Label", "One sentence on what it does.")` on their `Type`; the keys are `registry.commandType.<id>.*` and
  `registry.actionType.<id>.*`.
- **One example**, declared beside the registration with `.withExample(yaml)`: a whole command definition for a command
  type, one action entry (`- type: …`) for an action type, a whole trigger for an event, the `conditions:` (or
  `proxy_conditions:`) list for a condition, one `message:` line for a placeholder. Examples are code and are not
  translated. The check loads each one through `DraftValidator` and accepts no problem, so write a valid one.
- **Translations** of the name and sentence in every bundled language, as above.
- An integration's event, condition and placeholders carry the same metadata (`VeloAuthIntegration`,
  `ProxyIntegration`); `IntegrationManager.documentedVocabulary()` is the set the Wiki and the language files are
  checked against, whatever is installed.
- Refresh the dev mock's copy with `VC_UPDATE_FIXTURES=1` on `M17ReferenceCheck` (it rewrites
  `tools/check/fixtures/reference-catalog.json`).

---

## Messages from the core (validation problems, refusals, API errors)

Never write a sentence directly into `problems.error/warn`, an `EditorOperationException`, a `Failure` or a web API
error: give it a key and parameters, and put the English text in `src/main/resources/lang/en.yml` (and the
translation in `vi.yml`):

```java
problems.error(where, Text.of("diag.triggerFactory.unknownFieldIgnored", "key", key));
throw new EditorBrowser.EditorOperationException(Text.of("diag.stepLists.noStepRun", "key", key));
```

`Text.english()` is what logs and checks see; the chat editor and Weditor render the key in the reader's language. A
word that must itself be translated (such as "command"/"trigger") goes in as a nested `Text`; identifiers, YAML keys,
file names and values go in as plain parameters. `M13I18nWikiCheck` fails on a literal sentence, a missing key or a
parameter the template names but the caller does not give.

---

## What stays hand-written, on purpose

- **`DraftInspector`** keeps its own list of privileged types (console and player commands). Registering a new type
  must never make it *less* guarded by accident, so a new privileged type is added there explicitly. The Wiki reads
  the same rule (`DraftInspector.privilegeOf`), so it can never call a type safer than the save does.
- **Runtime behaviour** (what an action does, how a command runs, which Velocity event fires a trigger) is code. The
  registries describe and dispatch it; they do not replace it.
