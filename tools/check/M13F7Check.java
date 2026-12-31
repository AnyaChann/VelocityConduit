import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry.Owner;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry.Scope;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M13F F7: action field contracts and Action List Slots. The registry's field contract is the parser's accepted-key
 * list, {@code delay} has its own contract, and the four slots (command actions, trigger actions, on_failure, on_error)
 * bind the parser to the scope, {@code run_trigger} permission and placeholders the editor offers.
 *
 * <p>The gate: for every slot and execution context, the action types the slot offers are exactly the ones the real
 * parser accepts there, and each slot's placeholders and player/proxy restrictions are enforced by that same parser.
 */
public class M13F7Check {
   private static int passed;
   private static int failed;

   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();

   public static void main(String[] args) throws Exception {
      section("field contracts: accepted keys, kinds and the delay contract", M13F7Check::contracts);
      section("unknown keys are reported from the contract, for every type", M13F7Check::unknownKeys);
      section("slots: ids, owners, keys, scopes", M13F7Check::slotDefinitions);
      section("a slot offers exactly what the real parser accepts", M13F7Check::slotParity);
      section("slot placeholders and handler context through the real loaders", M13F7Check::placeholders);
      section("Gate A for the slot registry", M13F7Check::gateA);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private interface Body {
      void run() throws Exception;
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   private static String message(Runnable body) {
      try {
         body.run();
         return "";
      } catch (RuntimeException e) {
         return String.valueOf(e.getMessage());
      }
   }

   /** A value that satisfies the parser for a required field. */
   private static String sample(String key) {
      return switch (key) {
         case "sound" -> "ui.toast.in";
         case "trigger" -> "other";
         case "command" -> "say hi";
         case "key", "channel" -> "my:name";
         case "links" -> "Website | https://example.com";
         case "address" -> "localhost:25566";
         case "players" -> "everyone";
         default -> "hi";
      };
   }

   /** A minimal entry the parser accepts for the registered type. */
   private static Map<String, Object> validEntry(ActionTypeRegistry.Type type) {
      return validEntry(type, false);
   }

   private static Map<String, Object> validEntry(ActionTypeRegistry.Type type, boolean proxyWide) {
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("type", type.id());
      for (ActionTypeRegistry.Field field : type.fields()) {
         if (field.required()) {
            List<Object> list = List.of(Map.of("type", "broadcast", "message", "hi")); // M43d: lists inside an action
            List<Object> conditions = List.of(proxyWide ? Map.of("online_players", Map.of("min", 1)) : Map.of("permission", "a.b"));
            entry.put(field.key(), switch (field.kind()) {
               case ACTIONS -> list;
               case CONDITION_TREE -> conditions;
               case BRANCHES -> List.of(type.id().equals("choose") ? Map.of("if", conditions, "actions", list) : Map.of("actions", list));
               default -> sample(field.key());
            });
         }
      }

      // M43f: what a menu and a dialog are made of
      if (type.id().equals("menu")) {
         entry.put("items", List.of(Map.of("slot", 1, "item", "stone")));
      }

      if (type.id().equals("dialog")) {
         entry.put("parts", List.of(Map.of("text", "hi")));
      }

      // M43e: at least one of its fields, whichever
      if (type.id().equals("motd")) {
         entry.put("text", "hi");
      }

      // M43d: without a player it has to be said who gets it, or which server does it
      if (proxyWide && type.acceptedKeys().contains("to") && !type.id().equals("animation")) {
         entry.put("to", "everyone");
      }

      if (proxyWide && (type.id().equals("server_command") || type.id().equals("plugin_message"))) {
         entry.put("server", "lobby");
      }

      if (type.id().equals("title")) {
         entry.put("title", "T");
      }

      // M17F: set_var's value is optional only for op: remove; the default op (set) needs one.
      if (type.id().equals("set_var") || type.id().equals("set_global")) {
         entry.put("value", "1");
      }

      // M17F: tablist's header and footer are each optional, but it needs one of them (or clear: true).
      if (type.id().equals("tablist")) {
         entry.put("header", "H");
      }

      // M41: an animation needs a text, or frames instead of it.
      if (type.id().equals("animation")) {
         entry.put("text", "T");
      }

      // M17F.3: run_random draws from at least two triggers.
      if (type.id().equals("run_random")) {
         entry.put("triggers", List.of("a", "b"));
      }

      // M17F.2: a resource pack's url must be an http(s) address.
      if (type.id().equals("resource_pack")) {
         entry.put("url", "https://example.com/pack.zip");
         entry.put("hash", "2fd4e1c67a2d28fced849ee1bb76e7391b93eb12");
      }

      return entry;
   }

   private static void contracts() {
      ActionTypeRegistry registry = REGISTRIES.actions();
      check(registry.find("broadcast").acceptedKeys().equals(new java.util.LinkedHashSet<>(List.of("type", "message", "view_permission", "if"))), "broadcast accepts type, message, view_permission and if");
      check(registry.find("player_command").acceptedKeys().contains("runs-on") && !registry.find("console_command").acceptedKeys().contains("runs-on"), "runs-on belongs to player_command only");
      check(registry.kindOf("message") == FieldKind.MULTILINE_TEXT && registry.kindOf("volume") == FieldKind.NUMBER && registry.kindOf("sound") == FieldKind.STRING
            && registry.kindOf("fade-in") == FieldKind.NUMBER, "value kinds live in the field contract");
      check(registry.kindOf("not_a_field") == FieldKind.STRING && ActionSchema.kindOf(registry, "pitch") == FieldKind.NUMBER, "unknown keys read as text; the schema asks the registry");

      check(ActionSchema.fieldsOf(registry, "delay").size() == 2 && ActionSchema.fieldsOf(registry, "delay").get(0).key().equals("delay")
            && ActionSchema.fieldsOf(registry, "delay").get(0).required(), "delay has its own field, 'delay', and if");
      check(ActionSchema.allowedKeys(registry, "delay").equals(new java.util.LinkedHashSet<>(List.of("delay", "if"))), "a delay step has no 'type' key");
      check(!registry.isKnown("delay") && ActionSchema.isKnown(registry, "delay", Scope.COMMAND), "delay is offered in every scope but is not a registered type");
   }

   private static Problems parseList(List<Object> entries, ActionTypeRegistry registry) {
      Problems problems = new Problems();
      ActionParser.parse("t", entries, List.of(), "t", problems, true, List.of(), false, registry);
      return problems;
   }

   private static void unknownKeys() {
      ActionTypeRegistry registry = REGISTRIES.actions();
      for (String id : registry.types(Scope.TRIGGER)) {
         var type = registry.find(id);
         Map<String, Object> clean = validEntry(type);
         check(parseList(new ArrayList<>(List.of(clean)), registry).entries().stream().noneMatch(e -> e.message().contains("unknown field")),
            "'" + id + "' with only its own keys has no unknown-field warning");
         Map<String, Object> extra = new LinkedHashMap<>(clean);
         extra.put("bogus", 1);
         check(parseList(new ArrayList<>(List.of(extra)), registry).entries().stream().anyMatch(e -> e.message().equals("unknown field 'bogus' ignored")),
            "'" + id + "' warns about a key outside its contract with the exact old text");
      }

      // A key valid for another type is unknown here: the contract is per type.
      Map<String, Object> wrong = new LinkedHashMap<>(validEntry(registry.find("message")));
      wrong.put("view_permission", "x");
      check(parseList(new ArrayList<>(List.of(wrong)), registry).entries().stream().anyMatch(e -> e.message().equals("unknown field 'view_permission' ignored")),
         "view_permission is unknown on a message action");

      // The delay contract: its own key only.
      Map<String, Object> delay = new LinkedHashMap<>();
      delay.put("delay", "1s");
      delay.put("extra", "x");
      List<Object> entries = new ArrayList<>(List.of(delay, validEntry(registry.find("message"))));
      check(parseList(entries, registry).entries().stream().anyMatch(e -> e.message().equals("unknown field 'extra' ignored")), "a delay step warns about any other key");
      Map<String, Object> both = new LinkedHashMap<>();
      both.put("delay", "1s");
      both.put("type", "message");
      check(parseList(new ArrayList<>(List.of(both)), registry).entries().stream().anyMatch(e -> e.message().contains("either a delay or an action with a type")),
         "a step is a delay or a typed action, never both");

      // The accepted keys are the contract: a registered field is no longer reported unknown.
      ActionTypeRegistry custom = ActionTypeRegistry.builtInBuilder().add(new ActionTypeRegistry.Type("note", EnumSet.of(Scope.TRIGGER),
         List.of(ActionTypeRegistry.Field.required("message", "text"), ActionTypeRegistry.Field.optional("channel", "where")),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> null)).build();
      Map<String, Object> note = new LinkedHashMap<>();
      note.put("type", "note");
      note.put("message", "hi");
      note.put("channel", "ops");
      check(parseList(new ArrayList<>(List.of(note)), custom).entries().stream().noneMatch(e -> e.message().contains("unknown field")),
         "a field the registered contract lists is accepted");
      note.put("nope", 1);
      check(parseList(new ArrayList<>(List.of(note)), custom).entries().stream().anyMatch(e -> e.message().equals("unknown field 'nope' ignored")),
         "one it does not list is reported, with no allow-list in the handler");
   }

   private static void slotDefinitions() {
      ActionSlotRegistry slots = REGISTRIES.slots();
      check(slots.all().stream().map(ActionSlotRegistry.Slot::id).toList().equals(List.of("command_actions", "command_on_failure", "command_on_error", "trigger_actions", "trigger_on_failure", "trigger_on_error")),
         "the slots of commands and of triggers, in display order");
      var command = slots.find(ActionSlotRegistry.COMMAND_ACTIONS);
      var triggerActions = slots.find(ActionSlotRegistry.TRIGGER_ACTIONS);
      var onFailure = slots.find(ActionSlotRegistry.TRIGGER_ON_FAILURE);
      var onError = slots.find(ActionSlotRegistry.TRIGGER_ON_ERROR);
      check(command.owner() == Owner.COMMAND && command.key().equals("actions") && command.required() && !command.allowRunTrigger(), "the command slot: owned by a command, required, with the types of commands");
      check(triggerActions.owner() == Owner.TRIGGER && triggerActions.required() && triggerActions.allowRunTrigger() && triggerActions.withThen(), "trigger actions: required, run_trigger allowed, 'then' follows");
      check(onFailure.key().equals("on_failure") && !onFailure.required() && !onFailure.withThen() && onError.key().equals("on_error") && !onError.required(), "handlers are optional and have no 'then'");
      check(command.scope(false) == Scope.COMMAND && command.scope(true) == Scope.COMMAND, "a command slot is always the command scope");
      check(triggerActions.scope(false) == Scope.TRIGGER && triggerActions.scope(true) == Scope.PROXY_TRIGGER, "a trigger slot follows the player/proxy context");
      check(slots.ofKey(Owner.TRIGGER, "on_error") == onError && slots.ofKey(Owner.COMMAND, "on_error") != onError, "a slot is found by owner and YAML key");
      check(slots.of(Owner.TRIGGER).size() == 3 && slots.of(Owner.COMMAND).size() == 3, "slots by owner");
      check(command.variables(false).isEmpty(), "a command slot's placeholders are the command's own parameters");
      check(TriggerFactory.VARIABLES == ActionSlotRegistry.TRIGGER_VARIABLES && TriggerFactory.PROXY_VARIABLES == ActionSlotRegistry.PROXY_TRIGGER_VARIABLES,
         "the trigger placeholders have one definition");
      check(onFailure.variables(false).stream().anyMatch(p -> p.name.equals("failure_reason")) && onFailure.variables(false).stream().anyMatch(p -> p.name.equals("previous_server"))
            && onFailure.variables(true).stream().noneMatch(p -> p.name.equals("previous_server")) && onFailure.variables(true).stream().anyMatch(p -> p.name.equals("error")),
         "handlers add the failure placeholders to the trigger's, and a proxy run has no player ones");
      check(triggerActions.variables(false).stream().noneMatch(p -> p.name.equals("failure_reason")), "the primary list cannot read the failure placeholders");
   }

   /** Parses a one-entry list bound to the slot, exactly as the loaders do. */
   private static Problems parseSlot(ActionSlotRegistry.Slot slot, boolean proxyWide, Map<String, Object> entry) {
      Problems problems = new Problems();
      ActionParser.parse("t", new ArrayList<>(List.of(entry)), slot.variables(proxyWide), "t", problems, slot.allowRunTrigger(), List.of(), proxyWide, REGISTRIES.actions());
      return problems;
   }

   private static void slotParity() {
      ActionTypeRegistry registry = REGISTRIES.actions();
      List<String> offenders = new ArrayList<>();
      int probes = 0;
      for (ActionSlotRegistry.Slot slot : REGISTRIES.slots().all()) {
         for (boolean proxyWide : slot.owner() == Owner.COMMAND ? new boolean[] {false} : new boolean[] {false, true}) {
            List<String> offered = ActionSchema.types(registry, slot.scope(proxyWide));
            for (String id : registry.types(Scope.TRIGGER).isEmpty() ? List.<String>of() : allTypeIds(registry)) {
               probes++;
               boolean isOffered = offered.contains(id);
               Problems problems = parseSlot(slot, proxyWide, validEntry(registry.find(id), proxyWide));
               boolean rejectedByType = problems.entries().stream().anyMatch(e -> e.level() == Problems.Level.ERROR
                  && (e.message().contains("invalid type") || e.message().contains("only available in triggers") || e.message().contains("needs a player")
                     || e.message().contains("only works in a trigger with on: server_list")));
               if (isOffered && problems.hasErrors()) {
                  offenders.add(slot.id() + (proxyWide ? " [proxy]" : "") + " offers '" + id + "' but the parser rejects it: " + problems.entries().get(0));
               } else if (!isOffered && !rejectedByType) {
                  offenders.add(slot.id() + (proxyWide ? " [proxy]" : "") + " hides '" + id + "' but the parser accepts it");
               }
            }

            // delay is offered everywhere; a list of only delays is the parser's own error, not a type error.
            check(offered.contains("delay"), slot.id() + (proxyWide ? " [proxy]" : "") + " offers delay");
         }
      }

      offenders.stream().limit(20).forEach(o -> System.out.println("        " + o));
      check(probes >= 50, "probed " + probes + " slot/context/type combinations");
      check(offenders.isEmpty(), "every slot offers exactly the action types the parser accepts there (" + offenders.size() + " disagree)");
   }

   private static List<String> allTypeIds(ActionTypeRegistry registry) {
      List<String> ids = new ArrayList<>();
      for (Scope scope : Scope.values()) {
         for (String id : registry.types(scope)) {
            if (!ids.contains(id)) {
               ids.add(id);
            }
         }
      }

      return ids;
   }

   private static Problems loadTrigger(String yaml) throws Exception {
      Problems problems = new Problems();
      TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", DraftDocuments.load(yaml))), problems, ChainSettings.DEFAULTS, REGISTRIES);
      return problems;
   }

   private static boolean warnsPlaceholder(Problems problems, String name) {
      return problems.entries().stream().anyMatch(e -> e.message().contains("unknown placeholder %" + name + "%"));
   }

   private static void placeholders() throws Exception {
      String head = "t:\n  on: join\n";
      Problems primary = loadTrigger(head + "  actions:\n    - type: message\n      message: \"%failure_reason%\"\n");
      check(warnsPlaceholder(primary, "failure_reason"), "the primary trigger list cannot read %failure_reason%");
      Problems handler = loadTrigger(head + "  actions:\n    - type: message\n      message: ok\n  on_failure:\n    - type: message\n      message: \"%failure_reason% %previous_server%\"\n");
      check(!warnsPlaceholder(handler, "failure_reason") && !warnsPlaceholder(handler, "previous_server"), "on_failure reads the failure and player placeholders");
      Problems errorHandler = loadTrigger(head + "  actions:\n    - type: message\n      message: ok\n  on_error:\n    - type: message\n      message: \"%error% %failed_action%\"\n");
      check(!warnsPlaceholder(errorHandler, "error") && !warnsPlaceholder(errorHandler, "failed_action"), "on_error reads the failure placeholders too");
      Problems runTrigger = loadTrigger(head + "  actions:\n    - type: message\n      message: ok\n  on_failure:\n    - type: run_trigger\n      trigger: other\n");
      check(runTrigger.entries().stream().noneMatch(e -> e.message().contains("only available in triggers")), "a handler may start another trigger");

      String schedule = "t:\n  on: schedule\n  at: [\"09:00\"]\n";
      Problems proxyHandler = loadTrigger(schedule + "  actions:\n    - type: broadcast\n      message: ok\n  on_failure:\n    - type: broadcast\n      message: \"%previous_server%\"\n");
      check(warnsPlaceholder(proxyHandler, "previous_server"), "a proxy-wide handler has no player placeholders");
      Problems proxyType = loadTrigger(schedule + "  actions:\n    - type: broadcast\n      message: ok\n  on_error:\n    - type: message\n      message: x\n");
check(proxyType.entries().stream().anyMatch(e -> e.level() == Problems.Level.ERROR && e.message().contains("no player in particular")),
         "a player-only action in a proxy-wide handler is refused like in the primary list");

      var document = DraftDocuments.load("seq:\n  type: sequence\n  command: /seq [who:string]\n  actions:\n    - type: message\n      message: \"%who% %failure_reason%\"\n    - type: run_trigger\n      trigger: x\n");
      Problems command = new Problems();
      CommandFactory.create(REGISTRIES, "seq", document.getSection("seq"), "c > seq", command);
      check(!warnsPlaceholder(command, "who"), "a command list reads the command's own parameters");
      check(warnsPlaceholder(command, "failure_reason"), "but not the trigger failure placeholders");
      check(!command.hasErrors(), "run_trigger may stand in a command list (M43d)");
   }

   private static void gateA() {
      check(message(() -> RegistrySet.builtIns().slot(new ActionSlotRegistry.Slot("trigger_actions", Owner.TRIGGER, "extra", false, true, false, List.of(), List.of(), "", "")).build())
         .contains("duplicate action slot id 'trigger_actions'"), "a duplicate slot id fails the build");
      check(message(() -> RegistrySet.builtIns().slot(new ActionSlotRegistry.Slot("another", Owner.TRIGGER, "on_error", false, true, false, List.of(), List.of(), "", "")).build())
         .contains("two action slots use the key 'on_error'"), "two slots on one YAML key of an owner fail the build");
      RegistrySet extended = RegistrySet.builtIns().slot(new ActionSlotRegistry.Slot("trigger_on_start", Owner.TRIGGER, "on_start", false, true, false, List.of(), List.of(), "On start", "")).build();
      check(extended.slots().find("trigger_on_start") != null && REGISTRIES.slots().find("trigger_on_start") == null && RegistrySet.builtIns().build().slots().find("trigger_on_start") == null,
         "a synthetic slot is visible only in the set that registered it");
      check(Arrays.stream(ActionSlotRegistry.class.getMethods()).noneMatch(m -> List.of("register", "unregister", "reset").contains(m.getName())), "no register, unregister or reset");
      boolean immutable;
      try {
         REGISTRIES.slots().all().add(null);
         immutable = false;
      } catch (UnsupportedOperationException e) {
         immutable = true;
      }

      check(immutable, "the slot list cannot be modified");
   }
}
