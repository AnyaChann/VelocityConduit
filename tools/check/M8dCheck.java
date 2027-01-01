import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.ConditionTree;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.TriggerEditor;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M8d pure-logic checks: the event/scope-aware trigger editor, the recursive condition-tree builder, proxy_conditions,
 * chains and on_failure/on_error handlers. No proxy and no Velocity runtime; the editor layer is deliberately free of
 * Adventure/Velocity types so everything here runs directly.
 *
 * Covers the M8d acceptance criteria: incompatible event/scope/condition combinations are refused with a reason,
 * nested conditions respect the parser's depth limit, proxy-wide triggers use proxy_conditions and reject player-only
 * options, and the existing parser stays the authority. Design: docs/M8_ADMIN_CONFIG_EDITOR.md §8 (M8d).
 */
public class M8dCheck {
   /** A schema over a fresh built-in RegistrySet, private to this check. */
   private static final TriggerSchema SCHEMA = new TriggerSchema(com.bachcter.velocityconduit.registry.RegistrySet.builtIns().build());

   private static int passed;
   private static int failed;

   private static final String MANUAL_TRIGGERS = """
      welcome:
        on: join
        actions:
          - type: message
            message: "Welcome!"
      """;

   public static void main(String[] args) throws Exception {
      section("schema: event/scope context rules", M8dCheck::schemaRules);
      section("condition tree: round-trip, paths, depth", M8dCheck::conditionTree);
      section("trigger editor: events, scope, interval, schedule", M8dCheck::eventAndScope);
      section("trigger editor: conditions and proxy_conditions", M8dCheck::conditions);
      section("trigger editor: depth limit", M8dCheck::depthLimit);
      section("trigger editor: unsupported conditions are kept, never overwritten (M13F F6)", M8dCheck::unsupportedConditions);
      section("action slots: the shared block editor edits actions, on_failure and on_error (M13F F7)", M8dCheck::actionSlots);
      section("trigger editor: chains and handlers", M8dCheck::chainsAndHandlers);
      section("trigger editor: managed-only and unknown-field preservation", M8dCheck::preservation);
      section("trigger editor: end-to-end save and re-validate", M8dCheck::endToEnd);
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

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m8d-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      write(dir.resolve("triggers/editor-manual.yml"), MANUAL_TRIGGERS);
      return dir;
   }

   private static void write(Path file, String text) throws Exception {
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }

   private static String read(Path dir, String rel) throws Exception {
      Path file = dir.resolve(rel);
      return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String root = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(root) ? document.getSection(root) : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      Path directory = dir.resolve(kind);
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(directory)) {
         List<Path> files = listing
            .filter(Files::isRegularFile)
            .filter(path -> {
               String name = path.getFileName().toString().toLowerCase();
               return (name.endsWith(".yml") || name.endsWith(".yaml")) && !name.startsWith(".");
            })
            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
            .toList();
         for (Path file : files) {
            result.add(source(dir, file));
         }
      }

      return result;
   }

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }

   private static EditorService service(Path dir) {
      return new EditorService(
         dir,
         () -> {
            try {
               return context(dir);
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         },
         () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems())
      );
   }

   private static EditorBrowser browser(Path dir, EditorService service) {
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      return new EditorBrowser(service, catalog);
   }

   private static String refusal(Runnable action) {
      try {
         action.run();
         return "";
      } catch (EditorBrowser.EditorOperationException e) {
         return e.getMessage() == null ? "" : e.getMessage();
      }
   }

   private static boolean save(EditorService service, EditorActor actor, EditorBrowser.Operation operation) {
      DraftSession.Confirmation confirmation = operation.session().newConfirmation();
      return service.save(actor, operation.session(), confirmation).saved();
   }

   // ---- sections ----

   private static void schemaRules() throws Exception {
      Set<String> interval = TriggerSchema.events(SCHEMA.event("interval"));
      Set<String> schedule = TriggerSchema.events(SCHEMA.event("schedule"));
      Set<String> join = TriggerSchema.events(SCHEMA.event("join"));

      check(SCHEMA.rule(TriggerSchema.Field.EVERY, interval, null).shown(), "'every' applies to an interval trigger");
      check(!SCHEMA.rule(TriggerSchema.Field.EVERY, join, null).shown(), "'every' is hidden for a join trigger");
      check(SCHEMA.rule(TriggerSchema.Field.AT, schedule, null).shown(), "'at' applies to a schedule trigger");
      check(!SCHEMA.rule(TriggerSchema.Field.AT, join, null).shown(), "'at' is hidden for a join trigger");
      check(!SCHEMA.rule(TriggerSchema.Field.START, interval, "proxy").shown(), "'start' is hidden for a proxy interval");

      check(SCHEMA.isProxyWide(interval, "proxy"), "interval + proxy scope is proxy-wide");
      check(!SCHEMA.isProxyWide(interval, "player"), "interval + player scope is per-player");
      check(SCHEMA.isProxyWide(schedule, null), "schedule is always proxy-wide");
      check(!SCHEMA.isProxyWide(join, null), "join is per-player");

      check(SCHEMA.rule(TriggerSchema.Field.CONDITIONS, schedule, null).shown() == false, "player conditions are hidden for a proxy-wide trigger");
      check(SCHEMA.rule(TriggerSchema.Field.PROXY_CONDITIONS, schedule, null).shown(), "proxy_conditions apply to a proxy-wide trigger");
      check(!SCHEMA.rule(TriggerSchema.Field.PROXY_CONDITIONS, join, null).shown(), "proxy_conditions are hidden for a player trigger");
      check(!SCHEMA.rule(TriggerSchema.Field.THEN, schedule, null).shown(), "'then' is hidden for a proxy-wide trigger");

      check(hasError(SCHEMA.issues(schedule, null, true, false, false), TriggerSchema.Field.CONDITIONS), "conditions on a proxy trigger is an error");
      check(hasError(SCHEMA.issues(join, null, false, true, false), TriggerSchema.Field.PROXY_CONDITIONS), "proxy_conditions on a player trigger is an error");
      check(hasError(SCHEMA.issues(schedule, null, false, false, true), TriggerSchema.Field.THEN), "'then' on a proxy trigger is an error");
      check(hasWarn(SCHEMA.issues(TriggerSchema.events(SCHEMA.event("join"), SCHEMA.event("first_join")), null, false, false, false), TriggerSchema.Field.ON), "join+first_join is a warning");
      check(hasError(SCHEMA.issues(schedule, "player", false, false, false), TriggerSchema.Field.SCOPE), "schedule with scope: player is an error");

      Map<String, String> contexts = SCHEMA.eventContexts();
      check("player".equals(contexts.get("join")) && "proxy".equals(contexts.get("schedule"))
            && "scope".equals(contexts.get("interval")),
         "event execution contexts are declared by TriggerType and exposed as schema metadata");
      check("capability:interval&context:player".equals(
            SCHEMA.rule(TriggerSchema.Field.START, interval, "player").when()),
         "field applicability is expressed as a reusable capability/context predicate");
      check("capability:scope".equals(SCHEMA.rule(TriggerSchema.Field.SCOPE, interval, "player").when())
            && SCHEMA.supportsScope(interval) && !SCHEMA.supportsScope(schedule),
         "selectable scope is inferred as a capability from the event execution context");
      List<TriggerSchema.FieldView> views = SCHEMA.fieldViews(schedule, null);
      TriggerSchema.FieldView scheduleTime = views.stream().filter(view -> view.key().equals("at")).findFirst().orElseThrow();
      check(views.stream().noneMatch(view -> view.key().equals("on_failure") || view.key().equals("on_error") || view.key().equals("actions")),
         "action lists are slots edited with the block editor, not generic field controls (M13F F7)");
      check(scheduleTime.when().equals("capability:schedule") && scheduleTime.required(),
         "schedule fields expose applicability and requiredness through metadata");
      Set<String> scheduleCapabilities = Set.copyOf(SCHEMA.eventCapabilities().get("schedule"));
      check(scheduleCapabilities.contains("schedule"),
         "a new event can opt into schedule settings by declaring the matching capability");
   }

   private static boolean hasError(List<TriggerSchema.Issue> issues, TriggerSchema.Field field) {
      return issues.stream().anyMatch(issue -> issue.isError() && issue.field() == field);
   }

   private static boolean hasWarn(List<TriggerSchema.Issue> issues, TriggerSchema.Field field) {
      return issues.stream().anyMatch(issue -> !issue.isError() && issue.field() == field);
   }

   private static void conditionTree() throws Exception {
      List<ConditionTree> tree = List.of(
         ConditionTree.leaf("server", "lobby"),
         ConditionTree.group("any", List.of(ConditionTree.leaf("first_join", true), ConditionTree.leaf("permission", List.of("a.b", "c.d"))))
      );
      Object yaml = ConditionTree.toList(tree);
      List<ConditionTree> back = ConditionTree.fromList(yaml);
      check(back != null && back.size() == 2, "a condition tree round-trips through YAML");
      check(back.get(1) instanceof ConditionTree.Group group && group.op().equals("any"), "a nested any group survives the round-trip");
      check(back.get(0).describe().equals("server: lobby"), "a leaf describes itself readably");
      check(back.get(1).describe().equals("any[first_join: true, permission: [a.b, c.d]]"), "a group describes its children");

      check(ConditionTree.depth(tree) == 2, "flat + one group is depth 2");
      check(ConditionTree.fromList("not a list") == null, "an unreadable conditions value returns null (field left untouched)");
      check(ConditionTree.fromList(Map.of("server", "lobby", "permission", "x")) == null, "a multi-key condition map returns null");

      List<ConditionTree> added = ConditionTree.add(tree, List.of(1), ConditionTree.leaf("username", "^Admin"));
      check(added != null && ((ConditionTree.Group)added.get(1)).children().size() == 3, "adding into a group works");
      List<ConditionTree> removed = ConditionTree.remove(added, List.of(1, 2));
      check(removed != null && ((ConditionTree.Group)removed.get(1)).children().size() == 2, "removing from a group works");
      check(ConditionTree.remove(tree, List.of()) == null, "the whole tree cannot be removed by an empty path");

      check(ConditionTree.parsePath("0.1").equals(List.of(0, 1)), "a dotted path parses");
      check(ConditionTree.parsePath("root").isEmpty(), "root is the empty path");
      check(ConditionTree.formatPath(List.of(0, 1)).equals("0.1"), "a path formats back to dotted form");
      check(ConditionTree.isGroup(tree, List.of(1)), "index 1 is a group");
      check(!ConditionTree.isGroup(tree, List.of(0)), "index 0 is not a group");
   }

   private static void eventAndScope() throws Exception {
      Path dir = fresh();
      write(dir.resolve("triggers/_editor.yml"), """
         ann:
           enabled: false
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      TriggerEditor trigger = browser.trigger(editor, "ann");
      EditorBrowser.Operation events = trigger.setEvent("interval");
      check(events.validation().ok(), "setting an event validates");
      check(trigger.events().equals(Set.of("interval")), "the event is recorded on the draft");
      check(trigger.setScope("proxy").validation().ok(), "interval proxy scope validates");
      check(trigger.proxyWide(), "the editor knows the trigger is now proxy-wide");
      check(trigger.setEvery("30m").validation().ok(), "every 30m validates for a proxy interval");
      EditorBrowser.TriggerSettings intervalSettings = browser.draftTriggerSettings(editor, "ann");
      check(intervalSettings.events().contains("interval")
            && intervalSettings.shownFields().contains("every")
            && "30m".equals(intervalSettings.values().get("every")),
         "the web settings payload exposes every as an editable interval field");
      check(trigger.setField("every", "45m").validation().ok()
            && "45m".equals(browser.trigger(editor, "ann").form().values().get("every")),
         "the typed web-field dispatcher edits every through the same interval validator");
      check(refusal(() -> trigger.removeField("every")).contains("required"),
         "a required interval duration cannot be removed through the generic clear operation");

      check(refusal(() -> trigger.setStart("join")).contains("does not apply"), "start is refused on a proxy interval");
      check(refusal(() -> trigger.setEvent("nope")).contains("not a known event"), "an unknown event is refused");

      TriggerEditor reopened = browser.trigger(editor, "ann");
      check(reopened.session() == trigger.session(), "re-opening the same trigger reuses the draft (guided multi-step editing)");
      check(reopened.events().equals(Set.of("interval")) && "proxy".equals(reopened.scope()), "the reused draft keeps the earlier edits");

      reopened.setEvent("schedule");
      check(reopened.events().equals(Set.of("schedule")), "switching a single schedule event is accepted");
      check(reopened.scope() == null && reopened.proxyWide(),
         "switching from a proxy interval to schedule removes the inapplicable scope");
      check(refusal(() -> reopened.setEvent("interval")).isEmpty(), "switching back to a single interval is accepted");

      EditorBrowser.Operation proxyInterval = browser.setTriggerSettings(editor, "ann", List.of("interval"), "proxy");
      check(proxyInterval.validation().ok() && browser.trigger(editor, "ann").proxyWide(),
         "the combined settings form can select interval + proxy in one operation");
      EditorBrowser.Operation scheduled = browser.setTriggerSettings(editor, "ann", List.of("schedule"), "proxy");
      TriggerEditor scheduleEditor = browser.trigger(editor, "ann");
      check(scheduled.validation().ok() && scheduleEditor.scope() == null && scheduleEditor.proxyWide(),
         "a stale proxy scope posted by the previous interval form is ignored for schedule");
      EditorBrowser.Operation playerEvent = browser.setTriggerSettings(editor, "ann", List.of("join"), "proxy");
      TriggerEditor playerEditor = browser.trigger(editor, "ann");
      check(playerEvent.validation().ok() && playerEditor.scope() == null && !playerEditor.proxyWide(),
         "leaving interval clears scope instead of persisting an ignored proxy scope");
      EditorBrowser.Operation proxyAgain = browser.setTriggerSettings(editor, "ann", List.of("interval"), "proxy");
      check(proxyAgain.validation().ok() && browser.trigger(editor, "ann").proxyWide(),
         "switching back to interval applies the selected proxy scope atomically");

      browser.setTriggerSettings(editor, "ann", List.of("interval"), "player");
      TriggerEditor playerInterval = browser.trigger(editor, "ann");
      playerInterval.setConditions(List.of(ConditionTree.leaf("server", "lobby")));
      String refusedScope = refusal(() -> browser.setTriggerSettings(editor, "ann", List.of("interval"), "proxy"));
      TriggerEditor afterRefusal = browser.trigger(editor, "ann");
      check(refusedScope.contains("conditions") && afterRefusal.scope().equals("player")
            && afterRefusal.events().equals(Set.of("interval")),
         "an incompatible scope change is refused without partially changing event/scope draft state");
   }

   private static void conditions() throws Exception {
      Path dir = fresh();
      write(dir.resolve("triggers/_editor.yml"), """
         proxy_ann:
           enabled: false
           on: schedule
           at: "12:00"
           actions:
             - type: broadcast
               message: "hi"
         player_ann:
           enabled: false
           on: join
           actions:
             - type: message
               message: "hi"
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      TriggerEditor proxy = browser.trigger(editor, "proxy_ann");
      check(proxy.proxyWide(), "the schedule trigger is proxy-wide");

      String refused = refusal(() -> proxy.setConditions(List.of(ConditionTree.leaf("server", "lobby"))));
      check(refused.contains("proxy_conditions"), "player conditions are refused on a proxy-wide trigger");

      EditorBrowser.Operation proxyConditions = proxy.setProxyConditions(List.of(ConditionTree.leaf("online_players", Map.of("min", 10))));
      check(proxyConditions.validation().ok(), "online_players proxy_conditions validate");
      check(refusal(() -> proxy.setThen(List.of("other"))).contains("need a player"), "'then' is refused on a proxy-wide trigger");

      // M13F F2: opening another target no longer silently replaces unsaved edits; discard them explicitly.
      browser.cancel(editor);
      TriggerEditor player = browser.trigger(editor, "player_ann");
      check(!player.proxyWide(), "the join trigger is per-player");
      String proxyRefused = refusal(() -> player.setProxyConditions(List.of(ConditionTree.leaf("online_players", 5))));
      check(proxyRefused.contains("proxy_conditions"), "proxy_conditions are refused on a player trigger");
      check(player.setConditions(List.of(ConditionTree.leaf("server", "lobby"))).validation().ok(), "player conditions validate on a player trigger");
      check(player.setField("conditions", List.of(Map.of("server", "survival"))).validation().ok()
            && ConditionTree.toList(player.conditions()).equals(List.of(Map.of("server", "survival"))),
         "the typed web-field dispatcher round-trips structured condition JSON");
      Object xor = List.of(Map.of("xor", List.of(Map.of("server", "lobby"), Map.of("one", List.of(Map.of("server", "hub"), Map.of("first_join", true))))));
      check(player.setField("conditions", xor).validation().ok() && xor.equals(ConditionTree.toList(browser.trigger(editor, "player_ann").conditions())),
         "XOR is taken in both words, and stands in the draft as it was sent");
      check(player.addConditionGroup(player.conditions(), List.of(0), "XOR").session() != null && player.conditions().get(0) instanceof ConditionTree.Group group
            && group.children().get(2) instanceof ConditionTree.Group added && added.op().equals("xor"),
         "chat adds one by that name");
      check(player.setField("once", true).validation().ok()
            && "true".equals(browser.trigger(editor, "player_ann").form().values().get("once")),
         "the typed web-field dispatcher preserves boolean settings as booleans");
   }

   private static void depthLimit() throws Exception {
      Path dir = fresh();
      write(dir.resolve("triggers/_editor.yml"), """
         deep:
           enabled: false
           on: join
           actions:
             - type: message
               message: "hi"
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      TriggerEditor trigger = browser.trigger(editor, "deep");

      // The limit counts nested groups, as the parser does: 8 groups around a leaf are accepted, 9 are not.
      ConditionTree at8 = nested(9);
      check(ConditionTree.groupDepth(List.of(at8)) == 8, "the built tree has 8 nested groups");
      check(trigger.setConditions(List.of(at8)).validation().ok(), "a tree with groups nested to the limit (8) is accepted");

      ConditionTree at9 = nested(10);
      String refused = refusal(() -> trigger.setConditions(List.of(at9)));
      check(refused.contains("nested 9 levels") && refused.contains("limit of 8"), "a tree nested 9 deep is refused with the depth limit");
   }

   private static List<Map<String, Object>> list(EditorBrowser.Operation operation, String route) {
      return com.bachcter.velocityconduit.editor.ActionLists.read(operation.session().document(), route);
   }

   private static void actionSlots() throws Exception {
      Path dir = fresh();
      write(dir.resolve("triggers/_editor.yml"), """
         t1:
           enabled: true
           on: join
           actions:
             - type: message
               message: "hi"
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.ActionList primary = (EditorBrowser.ActionList)browser.actionList(editor, DraftTarget.Kind.TRIGGER, "t1");
      check(primary.slot().equals("trigger_actions") && primary.listRoute().equals("t1.actions") && primary.entries().size() == 1, "the primary list is the trigger_actions slot");
      EditorBrowser.ActionList failure = (EditorBrowser.ActionList)browser.actionList(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure");
      check(failure.slot().equals("trigger_on_failure") && failure.listRoute().equals("t1.on_failure") && failure.entries().isEmpty(), "on_failure is its own list, empty when absent");
      check(failure.types().equals(primary.types()) && failure.types().contains("run_trigger"), "a player trigger's handler offers the trigger action vocabulary");
      check(browser.actionList(editor, DraftTarget.Kind.TRIGGER, "t1", "on_banana") instanceof EditorBrowser.Failure, "an unknown list is a failure, not an empty list");
      check(browser.actionList(editor, DraftTarget.Kind.COMMAND, "t1", "on_failure") instanceof EditorBrowser.Failure, "a command has no on_failure list");

      EditorBrowser.Operation added = browser.addAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure", "broadcast", Map.of("message", "failed: %failure_reason%"));
      check(added.validation().ok() && list(added, "t1.on_failure").size() == 1 && list(added, "t1.actions").size() == 1, "an action is added to on_failure and the primary list is untouched");
      check(added.validation().problems().entries().stream().noneMatch(e -> e.message().contains("unknown placeholder")), "the handler may read the failure placeholders");
      EditorBrowser.Operation second = browser.addAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure", "broadcast", Map.of("message", "second"));
      check(list(second, "t1.on_failure").size() == 2, "a second handler action is added");
      EditorBrowser.Operation moved = browser.moveAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure", 1, -1);
      check("second".equals(String.valueOf(list(moved, "t1.on_failure").get(0).get("message"))), "handler actions are reordered by the same engine");
      EditorBrowser.Operation edited = browser.editAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure", 0, null, Map.of("message", "changed"));
      check("changed".equals(String.valueOf(list(edited, "t1.on_failure").get(0).get("message"))), "and edited");
      EditorBrowser.Operation copied = browser.duplicateAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure", 0);
      check(list(copied, "t1.on_failure").size() == 3, "and duplicated");
      browser.deleteAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure", 2);
      browser.deleteAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure", 1);
      EditorBrowser.Operation last = browser.deleteAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_failure", 0);
      check(!last.session().document().contains("t1.on_failure") && last.validation().ok(), "deleting the last handler action removes the optional key instead of leaving an invalid empty list");
      EditorBrowser.Operation requiredLast = browser.deleteAction(editor, DraftTarget.Kind.TRIGGER, "t1", 0);
      check(last.session().document().contains("t1.actions") && !requiredLast.validation().ok(), "the required list keeps an empty list, and the parser reports it");
      check(refusal(() -> browser.addAction(editor, DraftTarget.Kind.TRIGGER, "t1", "on_banana", "message", Map.of("message", "x"))).contains("no action list 'on_banana'"), "adding to an unknown list is refused");

      // A proxy-wide trigger: its handlers are proxy-scoped too.
      Path dir2 = fresh();
      write(dir2.resolve("triggers/_editor.yml"), """
         tick:
           enabled: true
           on: schedule
           at: ["09:00"]
           actions:
             - type: broadcast
               message: "hi"
         """);
      EditorBrowser browser2 = browser(dir2, service(dir2));
      EditorBrowser.ActionList proxyHandler = (EditorBrowser.ActionList)browser2.actionList(editor, DraftTarget.Kind.TRIGGER, "tick", "on_error");
      check(proxyHandler.types().containsAll(List.of("broadcast", "animation", "console_command", "delay", "message", "for_each")) && !proxyHandler.types().contains("run_trigger"),
         "a proxy-wide trigger's handler offers what needs no player, and M43d what can say for whom it is " + proxyHandler.types());
      check(browser2.addAction(editor, DraftTarget.Kind.TRIGGER, "tick", "on_error", "console_command", Map.of("command", "say failed")).validation().ok(), "a player-less action is accepted");
      check(browser2.addAction(editor, DraftTarget.Kind.TRIGGER, "tick", "on_error", "message", Map.of("message", "x", "to", "everyone")).validation().ok(), "so is a message that says for whom it is");
      browser2.addAction(editor, DraftTarget.Kind.TRIGGER, "tick", "on_error", "message", Map.of("message", "x"));
      check("everyone".equals(((EditorBrowser.ActionList)browser2.actionList(editor, DraftTarget.Kind.TRIGGER, "tick", "on_error")).entries().get(2).fields().get("to")),
         "one that does not say so is for everyone, because the run is for nobody in particular");
   }

   private static void unsupportedConditions() throws Exception {
      Path dir = fresh();
      write(dir.resolve("triggers/_editor.yml"), """
         weird:
           enabled: false
           on: join
           conditions:
             - bogus: x
           actions:
             - type: message
               message: "hi"
         sched:
           enabled: false
           on: schedule
           at: ["09:00"]
           proxy_conditions:
             - server: lobby
           actions:
             - type: broadcast
               message: "hi"
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      TriggerEditor weird = browser.trigger(editor, "weird");
      check(weird.conditions() == null && weird.conditionsUnsupported(false), "an unknown condition makes the player tree unsupported");
      ConditionTree server = ConditionTree.leaf("server", "lobby");
      check(refusal(() -> weird.addCondition(weird.conditions(), List.of(), server)).contains("cannot represent"),
         "adding to an unsupported tree is refused instead of writing a partial one over it");
      check(refusal(() -> weird.removeCondition(weird.conditions(), List.of(0))).contains("cannot represent"), "so is removing from it");
      check(refusal(() -> weird.addCondition(List.of(), List.of(), ConditionTree.leaf("online_players", 3))).contains("is not a player condition"),
         "a proxy condition cannot be added to the player tree");

      TriggerEditor sched = browser.trigger(editor, "sched");
      check(sched.proxyConditions() == null && sched.conditionsUnsupported(true), "a player condition under proxy_conditions is unsupported");
      check(refusal(() -> sched.addProxyCondition(sched.proxyConditions(), List.of(), ConditionTree.leaf("online_players", 3))).contains("cannot represent"),
         "the proxy tree is protected the same way");
      check(refusal(() -> sched.addProxyConditionGroup(List.of(), List.of(), "maybe")).contains("a group is one of all, any, xor, not"),
         "a group operator outside the registry is refused");
   }

   /** A tree whose {@link ConditionTree#depth} is exactly {@code depth} (a leaf is depth 1, each group adds one). */
   private static ConditionTree nested(int depth) {
      ConditionTree node = ConditionTree.leaf("server", "lobby");
      for (int i = 1; i < depth; i++) {
         node = ConditionTree.group("all", List.of(node));
      }

      return node;
   }

   private static void chainsAndHandlers() throws Exception {
      Path dir = fresh();
      write(dir.resolve("triggers/_editor.yml"), """
         starter:
           enabled: false
           on: join
           actions:
             - type: message
               message: "hi"
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      TriggerEditor trigger = browser.trigger(editor, "starter");

      check(trigger.setThen(List.of("welcome")).validation().ok(), "a then chain validates");
      List<Map<String, Object>> handler = List.of(action("broadcast", Map.of("message", "failed")));
      check(trigger.setHandler("on_failure", handler).validation().ok(), "an on_failure handler validates");
      check(trigger.setHandler("on_error", handler).validation().ok(), "an on_error handler validates");
      check(refusal(() -> trigger.setHandler("on_banana", handler)).contains("on_failure"), "an unknown handler key is refused");
      check(trigger.setHandler("on_failure", List.of()).validation().ok(), "an empty handler removes the field");
      check(refusal(() -> trigger.removeField("on")).contains("required"), "the required 'on' field cannot be removed");
      check(refusal(() -> trigger.removeField("cooldown")).isEmpty(), "an optional field can be removed");
   }

   private static Map<String, Object> action(String type, Map<String, Object> extra) {
      Map<String, Object> map = new LinkedHashMap<>();
      map.put("type", type);
      map.putAll(extra);
      return map;
   }

   private static void preservation() throws Exception {
      Path dir = fresh();
      write(dir.resolve("triggers/_editor.yml"), """
         tagged:
           enabled: false
           on: join
           x-owner: ops-team
           x-meta:
             ticket: 4711
           actions:
             - type: message
               message: "hi"
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      TriggerEditor trigger = browser.trigger(editor, "tagged");
      check(refusal(() -> trigger.setEvery("1m")).contains("does not apply"), "'every' is refused on a join trigger while editing");

      trigger.setConditions(List.of(ConditionTree.leaf("server", "lobby")));
      check(save(service, editor, browser.trigger(editor, "tagged").setEvent("interval")), "editing and saving a tagged trigger succeeds");
      String managed = read(dir, "triggers/_editor.yml");
      check(managed.contains("x-owner") && managed.contains("ticket"), "unknown fields survive the trigger edit");
      check(managed.contains("interval"), "the edited event is written");

      String manualBefore = read(dir, "triggers/editor-manual.yml");
      TriggerEditor manualTrigger = browser.trigger(editor, "welcome");
      EditorBrowser.Operation manualEdit = manualTrigger.setConditions(List.of(ConditionTree.leaf("server", "lobby")));
      check(manualEdit.validation().ok()
            && manualEdit.session().target().sourceName().equals("triggers/editor-manual.yml"),
         "editing a manual trigger stages changes against its original YAML source");
      check(read(dir, "triggers/editor-manual.yml").equals(manualBefore),
         "editing a manual trigger remains detached until its confirmation token is applied");

      Actor readOnly = actor(EditorPermission.BROWSE);
      boolean denied = false;
      try {
         browser.trigger(readOnly, "tagged");
      } catch (EditorService.EditorPermissionException e) {
         denied = true;
      }

      check(denied, "opening the trigger editor without the edit permission is refused");
   }

   private static void endToEnd() throws Exception {
      Path dir = fresh();
      write(dir.resolve("triggers/_editor.yml"), """
         hello:
           enabled: false
           actions:
             - type: message
               message: "hi"
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      TriggerEditor trigger = browser.trigger(editor, "hello");
      trigger.setEvent("interval");
      trigger.setScope("player");
      trigger.setEvery("10m");
      trigger.setMaxTimes(5);
      trigger.setConditions(List.of(ConditionTree.leaf("server", "lobby")));
      EditorBrowser.Operation built = trigger.setThen(List.of("welcome"));
      check(built.validation().ok(), "a fully built interval trigger validates (disabled)");
      check(save(service, editor, built), "the built trigger saves");

      String managed = read(dir, "triggers/_editor.yml");
      check(managed.contains("- interval") && managed.contains("every: 10m") && managed.contains("max_times: 5"), "the interval fields are written");
      check(managed.contains("scope: player") && managed.contains("server: lobby"), "the scope and condition are written");

      EditorBrowser.Operation enabled = browser.setEnabled(editor, DraftTarget.Kind.TRIGGER, "hello", true);
      check(enabled.validation().ok() && enabled.validation().errors() == 0, "the saved trigger enables and passes the real parser with no errors");
   }
}
