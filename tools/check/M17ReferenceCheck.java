import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftInspector;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ReferenceCatalog;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.i18n.RegistryText;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.Json;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M17c: the Wiki reference is generated from the registries, so it can only be as good as what they declare. This check
 * keeps it complete: every entry has its name, sentence and example, in English and Vietnamese; every example loads
 * through the real parsers and editor validation without a single problem; the catalogue lists exactly what the
 * registries hold, in order; the hand-written examples page loads too; and {@code GET /api/reference} is read-only,
 * needs the browse permission and answers 304 to its own ETag. It also keeps the dev mock's fixture equal to the real
 * catalogue (rerun with VC_UPDATE_FIXTURES=1 to refresh it).
 */
public final class M17ReferenceCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }

   private static void section(String name) {
      System.out.println("-- " + name);
   }

   /** M17i: every integration active except the proxy one, which is in {@code state}. */
   private static Function<String, Optional<IntegrationReport>> proxyIn(IntegrationState state) {
      return id -> Optional.of(new IntegrationReport(id, id.equals("veloauth") ? "VeloAuth" : "Velocity",
         id.equals("proxy") ? Integration.Kind.PROXY : Integration.Kind.PLUGIN, id.equals("proxy") ? state : IntegrationState.ACTIVE, "", "", 0, ""));
   }

   private static Function<String, Optional<IntegrationReport>> veloauth(IntegrationState state) {
      return id -> Optional.of(new IntegrationReport(id, id.equals("veloauth") ? "VeloAuth" : "Velocity",
         id.equals("proxy") ? Integration.Kind.PROXY : Integration.Kind.PLUGIN, id.equals("proxy") ? IntegrationState.ACTIVE : state, "", "", 0, ""));
   }

   public static void main(String[] args) throws Exception {
      RegistrySet set = IntegrationManager.documentedVocabulary();
      completeness(set);
      runValues(set);
      translations(set);
      examples(set);
      catalogue(set);
      examplesPage(set);
      route();
      System.out.println();
      System.out.println("M17ReferenceCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- every entry documents itself ----

   /** M17h: every value a trigger run fills is documented, and only those are. */
   private static void runValues(RegistrySet set) {
      section("values: every value a trigger run fills is documented");
      java.util.Set<String> used = new java.util.LinkedHashSet<>();
      for (var list : List.of(com.bachcter.velocityconduit.actions.ActionSlotRegistry.TRIGGER_VARIABLES, com.bachcter.velocityconduit.actions.ActionSlotRegistry.PROXY_TRIGGER_VARIABLES,
            com.bachcter.velocityconduit.actions.ActionSlotRegistry.FAILURE_VARIABLES)) {
         list.forEach(parameter -> used.add(parameter.name));
      }

      List<String> missing = used.stream().filter(name -> {
         var value = com.bachcter.velocityconduit.actions.RunValues.find(name);
         return value == null || value.description().isBlank() || !value.example().contains("%" + name + "%");
      }).toList();
      check(missing.isEmpty(), "every value of the action slots has a sentence and an example that uses it " + missing);
      List<String> stray = com.bachcter.velocityconduit.actions.RunValues.ALL.stream().map(v -> v.name()).filter(name -> !used.contains(name)).toList();
      check(stray.isEmpty(), "no documented value is unknown to the action slots " + stray);
      List<String> eventValues = new java.util.ArrayList<>();
      set.events().all().forEach(event -> eventValues.addAll(event.provides()));
      check(eventValues.stream().allMatch(name -> {
            var value = com.bachcter.velocityconduit.actions.RunValues.find(name);
            return value != null && value.group() == com.bachcter.velocityconduit.actions.RunValues.Group.EVENT;
         }) && com.bachcter.velocityconduit.actions.RunValues.ALL.stream().filter(v -> v.group() == com.bachcter.velocityconduit.actions.RunValues.Group.EVENT).allMatch(v -> eventValues.contains(v.name())),
         "the event values are exactly the values events declare");
      java.util.Set<String> placeholders = set.placeholders().names();
      check(com.bachcter.velocityconduit.actions.RunValues.ALL.stream().noneMatch(v -> placeholders.contains(v.name())), "no value has the name of a placeholder");
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> exported = (List<Map<String, Object>>) ReferenceCatalog.build(set, null).get("values");
      check(exported != null && exported.size() == com.bachcter.velocityconduit.actions.RunValues.ALL.size()
            && exported.stream().filter(v -> "kick_reason".equals(v.get("id"))).allMatch(v -> List.of("kicked").equals(v.get("events"))),
         "the catalogue lists every value, an event value with the events that fill it");
   }

   private static void completeness(RegistrySet set) {
      section("completeness: every entry has its name, sentence and example");
      List<String> missing = new ArrayList<>();
      for (String id : set.commands().ids()) {
         CommandTypeRegistry.Type type = set.commands().find(id);
         need(missing, "command type " + id, type.label(), type.description(), type.example());
      }

      for (String id : actionIds(set)) {
         ActionTypeRegistry.Type type = set.actions().find(id);
         need(missing, "action type " + id, type.label(), type.description(), type.example());
      }

      for (TriggerEventRegistry.Event event : set.events().all()) {
         need(missing, "event " + event.id(), event.presentation().label().equals(event.id()) ? "" : event.presentation().label(),
            event.presentation().description(), event.example());
      }

      for (ConditionRegistry.Scope scope : ConditionRegistry.Scope.values()) {
         for (ConditionRegistry.Leaf leaf : set.conditions().leaves(scope)) {
            need(missing, "condition " + leaf.id(), set.conditions().leafLabel(leaf.id(), false), leaf.help(), leaf.example());
         }
      }

      for (PlaceholderRegistry.Entry entry : set.placeholders().all()) {
         need(missing, "placeholder " + entry.name(), entry.name(), entry.description(), entry.example());
      }

      check(missing.isEmpty(), "no entry lacks a label, description or example " + missing);
      check(set.events().find("veloauth_auth_success") != null && set.conditions().find(ConditionRegistry.Scope.PLAYER, "auth_method") != null
            && set.placeholders().isKnown("proxy_server_online"),
         "the documented vocabulary includes what the shipped integrations declare, whatever their state");
   }

   private static void need(List<String> missing, String what, String label, String description, String example) {
      if (label == null || label.isBlank()) missing.add(what + ": label");
      if (description == null || description.isBlank()) missing.add(what + ": description");
      if (example == null || example.isBlank()) missing.add(what + ": example");
   }

   private static List<String> actionIds(RegistrySet set) {
      List<String> ids = new ArrayList<>();
      for (ActionTypeRegistry.Scope scope : ActionTypeRegistry.Scope.values()) {
         for (String id : set.actions().types(scope)) {
            if (!ids.contains(id)) ids.add(id);
         }
      }

      return ids;
   }

   // ---- English and Vietnamese ----

   private static void translations(RegistrySet set) {
      section("translations: every registry text has a key in both bundled languages");
      Map<String, String> english = RegistryText.defaults(set);
      LanguageCatalog catalog = LanguageCatalog.bundled();
      List<String> untranslated = new ArrayList<>();
      for (String key : english.keySet()) {
         if (!catalog.language("vi").orElseThrow().messages().containsKey(key)) {
            untranslated.add(key);
         }
      }

      check(untranslated.isEmpty(), "every registry key has a Vietnamese message " + untranslated);
      for (String prefix : List.of("registry.actionType.", "registry.commandType.", "registry.placeholder.")) {
         check(english.keySet().stream().anyMatch(key -> key.startsWith(prefix)), "the names and sentences under " + prefix + " are translatable");
      }

      check("Tin nhắn chat".equals(catalog.message("vi", "registry.actionType.message.label").orElse(null))
            && catalog.registryKey("Chat message").orElse("").equals("registry.actionType.message.label"),
         "an action type's name is found by its English text and read in Vietnamese, as the editors read registry text");
   }

   // ---- the examples are real ----

   private static final String SHOW_RULES = "triggers:\n  show-rules:\n    on: chain\n    actions:\n      - type: message\n        message: \"rules\"\n";
   /** M17F.3: the chain triggers run_random's example draws from. */
   private static final String GIFTS = "triggers:\n" + String.join("", java.util.stream.Stream.of("gift-coins", "gift-key", "gift-title")
      .map(name -> "  " + name + ":\n    on: chain\n    actions:\n      - type: message\n        message: \"" + name + "\"\n").toList());

   private static String chainsOf(String action) {
      return "run_trigger".equals(action) ? SHOW_RULES : "run_random".equals(action) ? GIFTS : null;
   }

   private static void examples(RegistrySet set) throws Exception {
      section("examples: each one loads through the parsers and editor validation without a problem");
      for (String id : set.commands().ids()) {
         validate(set, "command type " + id, DraftTarget.Kind.COMMAND, "commands:\n" + indent(set.commands().find(id).example(), 2), null);
      }

      for (String id : actionIds(set)) {
         ActionTypeRegistry.Type type = set.actions().find(id);
         String item = indent(type.example(), 6);
         if (type.scopes().contains(ActionTypeRegistry.Scope.COMMAND)) {
            validate(set, "action type " + id, DraftTarget.Kind.COMMAND,
               "commands:\n  example:\n    type: sequence\n    command: /example\n    actions:\n" + item + "\n", chainsOf(id));
         } else {
            validate(set, "action type " + id, DraftTarget.Kind.TRIGGER,
               "triggers:\n  example:\n    on: " + (id.equals("motd") ? "server_list" : "join") + "\n    actions:\n" + item + "\n", chainsOf(id));
         }
      }

      for (TriggerEventRegistry.Event event : set.events().all()) {
         validate(set, "event " + event.id(), DraftTarget.Kind.TRIGGER, "triggers:\n" + indent(event.example(), 2), null);
      }

      for (ConditionRegistry.Scope scope : ConditionRegistry.Scope.values()) {
         for (ConditionRegistry.Leaf leaf : set.conditions().leaves(scope)) {
            String head = scope == ConditionRegistry.Scope.PROXY
               ? "triggers:\n  example:\n    on: interval\n    scope: proxy\n    every: 5m\n    actions:\n      - type: broadcast\n        message: \"hi\"\n"
               : "triggers:\n  example:\n    on: " + (leaf.id().equals("auth_method") ? "online_mode_auth_success" : "join")
                 + "\n    actions:\n      - type: message\n        message: \"hi\"\n";
            validate(set, "condition " + leaf.id(), DraftTarget.Kind.TRIGGER, head + indent(leaf.example(), 4), null);
         }
      }

      for (PlaceholderRegistry.Entry entry : set.placeholders().all()) {
         String yaml = entry.scope() == PlaceholderRegistry.Scope.PROXY
            ? "triggers:\n  example:\n    on: interval\n    scope: proxy\n    every: 5m\n    actions:\n      - type: broadcast\n" + indent(entry.example(), 8)
            : "triggers:\n  example:\n    on: join\n    actions:\n      - type: message\n" + indent(entry.example(), 8);
         validate(set, "placeholder " + entry.name(), DraftTarget.Kind.TRIGGER, yaml, null);
         check(entry.example().contains("%" + entry.name() + (entry.parameterised() ? ":" : "%")), "the example of placeholder " + entry.name() + " uses it");
      }
   }

   private static String indent(String text, int spaces) {
      String pad = " ".repeat(spaces);
      StringBuilder out = new StringBuilder();
      for (String line : text.split("\n", -1)) {
         out.append(line.isEmpty() ? "" : pad + line).append('\n');
      }

      return out.toString();
   }

   private static void validate(RegistrySet set, String what, DraftTarget.Kind kind, String yaml, String baseTriggers) throws Exception {
      List<ConfigManager.Source> triggers = new ArrayList<>();
      if (baseTriggers != null) {
         YamlDocument base = YamlDocument.create(new ByteArrayInputStream(baseTriggers.getBytes(StandardCharsets.UTF_8)));
         triggers.add(new ConfigManager.Source("triggers/base.yml", base.getSection("triggers")));
      }

      DraftValidator.Context context = new DraftValidator.Context(List.of(), triggers, ChainSettings.DEFAULTS, set);
      YamlDocument draft = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      String file = (kind == DraftTarget.Kind.COMMAND ? "commands" : "triggers") + "/example.yml";
      DraftValidator.Result result = DraftValidator.validateAll(context, List.of(new DraftValidator.SourceChange(kind, file, draft)));
      // The text check reads the placeholders of the running plugin (Usefuls.placeholders()), which in a check without a
      // plugin are the built-ins only. An integration's placeholder that this set knows is known on a real proxy, so that
      // one warning is not a problem of the example.
      List<Object> problems = new ArrayList<>();
      for (var entry : result.problems().entries()) {
         Matcher unknown = Pattern.compile("unknown placeholder %([a-z0-9_]+)%").matcher(entry.toString());
         if (!(unknown.find() && set.placeholders().isKnown(unknown.group(1)))) {
            problems.add(entry);
         }
      }

      check(result.ok() && problems.isEmpty(), "the example of " + what + " loads without a problem"
         + (problems.isEmpty() ? "" : " " + problems + "\n" + yaml));
   }

   // ---- the catalogue is the registries ----

   @SuppressWarnings("unchecked")
   private static void catalogue(RegistrySet set) throws Exception {
      section("catalogue: exactly the registries, in order, with the integration facts");
      Map<String, Object> absent = ReferenceCatalog.build(set, veloauth(IntegrationState.ABSENT));
      check(ids((List<Map<String, Object>>) absent.get("commandTypes")).equals(set.commands().ids()), "command types, in registry order");
      check(ids((List<Map<String, Object>>) absent.get("actionTypes")).equals(actionIds(set)), "action types, in registry order");
      check(ids((List<Map<String, Object>>) absent.get("events")).equals(set.events().all().stream().map(TriggerEventRegistry.Event::id).toList()), "events, in registry order, VeloAuth's login event included while VeloAuth is absent");
      List<String> leaves = new ArrayList<>();
      for (ConditionRegistry.Scope scope : ConditionRegistry.Scope.values()) leaves.addAll(set.conditions().leafIds(scope));
      Map<String, Object> conditions = (Map<String, Object>) absent.get("conditions");
      check(ids((List<Map<String, Object>>) conditions.get("leaves")).equals(leaves), "condition leaves, player then proxy");
      check(ids((List<Map<String, Object>>) conditions.get("groups")).equals(set.conditions().groups()), "condition groups");
      check(ids((List<Map<String, Object>>) absent.get("placeholders")).equals(List.copyOf(set.placeholders().names())), "placeholders, integration ones included");

      // VeloAuth's login event needs VeloAuth; the proxy's and the command's do not
      Map<String, Object> auth = find((List<Map<String, Object>>) absent.get("events"), "veloauth_auth_success");
      check("veloauth".equals(auth.get("requires")) && "VeloAuth".equals(auth.get("needsName")) && "absent".equals(auth.get("needsState")), "veloauth_auth_success says it needs VeloAuth while VeloAuth is absent");
      Map<String, Object> premiumAuth = find((List<Map<String, Object>>) absent.get("events"), "online_mode_auth_success");
      check("".equals(premiumAuth.get("requires")) && !premiumAuth.containsKey("needsName"), "online_mode_auth_success needs no integration");
      Map<String, Object> proxyOff = ReferenceCatalog.build(set, proxyIn(IntegrationState.ABSENT));
      Map<String, Object> count = find((List<Map<String, Object>>) proxyOff.get("placeholders"), "proxy_server_count");
      check("Velocity".equals(count.get("needsName")) && "absent".equals(count.get("needsState")) && "proxy".equals(count.get("requires")),
         "an entry of an absent integration says so, in the editors' Needs X wording");
      Map<String, Object> active = ReferenceCatalog.build(set, proxyIn(IntegrationState.ACTIVE));
      check(!find((List<Map<String, Object>>) active.get("placeholders"), "proxy_server_count").containsKey("needsName")
            && "Velocity".equals(find((List<Map<String, Object>>) active.get("placeholders"), "proxy_server_count").get("requiresName")),
         "an active integration adds no warning, only where the entry comes from");
      check(!find((List<Map<String, Object>>) absent.get("placeholders"), "proxy_protocol").containsKey("needsName"), "the always-on proxy needs nothing");

      Map<String, Object> console = find((List<Map<String, Object>>) absent.get("actionTypes"), "console_command");
      Map<String, Object> player = find((List<Map<String, Object>>) absent.get("actionTypes"), "player_command");
      Map<String, Object> message = find((List<Map<String, Object>>) absent.get("actionTypes"), "message");
      check("always".equals(console.get("privileged")) && "on_backend".equals(player.get("privileged")) && "never".equals(message.get("privileged")),
         "privileged is what the save rule says (console always, player command on the backend)");
      check(DraftInspector.privilegeOf("console_command") == DraftInspector.Privilege.ALWAYS
            && "always".equals(find((List<Map<String, Object>>) absent.get("commandTypes"), "console_command").get("privileged")),
         "a console_command command type is privileged too");
      Map<String, Object> server = find((List<Map<String, Object>>) absent.get("events"), "server_switch");
      Map<String, Object> interval = find((List<Map<String, Object>>) absent.get("events"), "interval");
      Map<String, Object> schedule = find((List<Map<String, Object>>) absent.get("events"), "schedule");
      check(((List<String>) server.get("settings")).containsAll(List.of("from", "to")) && !((List<String>) server.get("settings")).contains("every"),
         "server_switch accepts from/to and not every");
      check(((List<String>) interval.get("settings")).containsAll(List.of("scope", "every", "proxy_conditions", "conditions")),
         "interval accepts scope and every, and both condition lists (by scope)");
      check(((List<String>) schedule.get("settings")).containsAll(List.of("at", "days", "timezone")) && !((List<String>) schedule.get("settings")).contains("conditions"),
         "schedule accepts at/days/timezone and no player conditions");
      // M43: a field that takes placeholders is either a text players see or marked, or the page would not offer them
      List<String> unmarked = new ArrayList<>();
      for (String types : List.of("actionTypes", "commandTypes")) {
         for (Map<String, Object> type : (List<Map<String, Object>>) absent.get(types)) {
            for (Map<String, Object> field : (List<Map<String, Object>>) type.get("fields")) {
               boolean takes = String.valueOf(field.get("help")).contains("placeholders allowed") || String.valueOf(type.get("id")).endsWith("_command") && "actionTypes".equals(types) && "command".equals(field.get("key"));
               if (takes && !Boolean.TRUE.equals(field.get("formatted")) && !Boolean.TRUE.equals(field.get("placeholders"))) {
                  unmarked.add(type.get("id") + "." + field.get("key"));
               }
            }
         }
      }
      check(unmarked.isEmpty(), "every field that takes placeholders offers them " + unmarked);
      check(!Json.write(absent).contains("Path") && !Json.write(absent).contains(".yml\""), "the catalogue names no file");

      // The dev mock serves this, so browser checks render the real catalogue.
      fixture("reference-catalog", absent, "the catalogue");

      // M43e: the mock's form of a trigger comes from here too: the events, their settings and the conditions
      var schema = new com.bachcter.velocityconduit.editor.TriggerSchema(RegistrySet.builtIns().build());
      Map<String, Object> form = com.bachcter.velocityconduit.web.WebViews.triggerSettings(new com.bachcter.velocityconduit.editor.EditorBrowser.TriggerSettings(
         null, List.of(), null, false, schema.eventIds(), List.of(), List.of(), Map.of(), List.of(),
         schema.rule(com.bachcter.velocityconduit.editor.TriggerSchema.Field.SCOPE, Set.of(), null).when(), schema.eventContexts(), schema.eventCapabilities(), schema.fieldViews(Set.of(), null),
         schema.conditionSchema(), List.of(), List.of(), schema.eventPresentation()));
      form.keySet().retainAll(Set.of("options", "scopeWhen", "eventContexts", "eventCapabilities", "eventInfo", "conditionSchema", "fieldSpecs"));
      fixture("trigger-form", form, "the form of a trigger");

      // M28: the public Wiki's step-by-step page is this body, so it is exported and kept current the same way.
      Map<String, Object> help = com.bachcter.velocityconduit.web.WebServer.helpPayload();
      check(!((List<?>) help.get("workflows")).isEmpty() && !Json.write(help).contains("help.api."), "the help body is English text, not message keys");
      fixture("help", help, "the help body");
   }

   /** A file as the repository stores it: a Windows checkout (core.autocrlf) turns its line ends into CRLF. */
   /** Compares a file the mock reads with what the plugin says today, and writes it anew when that is asked for. */
   private static void fixture(String name, Map<String, Object> content, String what) throws Exception {
      Path file = Path.of("tools/check/fixtures/" + name + ".json");
      String expected = new com.google.gson.GsonBuilder().disableHtmlEscaping().setPrettyPrinting().serializeNulls().create()
         .toJson(com.google.gson.JsonParser.parseString(Json.write(content))) + "\n";
      // by content: the order of the keys of an object means nothing, and differs from run to run for some of them
      boolean same = Files.isRegularFile(file) && com.google.gson.JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).equals(com.google.gson.JsonParser.parseString(expected));
      if (!same && "1".equals(System.getenv("VC_UPDATE_FIXTURES"))) {
         Files.writeString(file, expected, StandardCharsets.UTF_8);
         same = true;
      }

      check(same, "tools/check/fixtures/" + name + ".json matches " + what + " (rerun with VC_UPDATE_FIXTURES=1 to refresh it)");
   }

   private static String lf(String text) {
      return text.replace("\r\n", "\n");
   }

   private static List<String> ids(List<Map<String, Object>> items) {
      return items.stream().map(item -> String.valueOf(item.get("id"))).toList();
   }

   private static Map<String, Object> find(List<Map<String, Object>> items, String id) {
      return items.stream().filter(item -> id.equals(item.get("id"))).findFirst().orElse(Map.of());
   }

   // ---- the hand-written examples page ----

   private static void examplesPage(RegistrySet set) throws Exception {
      section("examples page: every YAML block on it loads without a problem");
      Pattern block = Pattern.compile("```yaml\\n(.*?)```", Pattern.DOTALL);
      for (String locale : List.of("en", "vi")) {
         Path page = Path.of("docs/wiki/" + locale + "/examples.md");
         check(Files.isRegularFile(page), locale + "/examples.md exists");
         if (!Files.isRegularFile(page)) continue;
         Matcher matcher = block.matcher(lf(Files.readString(page, StandardCharsets.UTF_8)));
         int blocks = 0;
         while (matcher.find()) {
            blocks++;
            String yaml = matcher.group(1);
            DraftTarget.Kind kind = yaml.startsWith("commands:") ? DraftTarget.Kind.COMMAND : DraftTarget.Kind.TRIGGER;
            validate(set, locale + "/examples.md block " + blocks, kind, yaml, null);
         }

         check(blocks >= 4, locale + "/examples.md has at least four complete examples (" + blocks + ")");
      }
   }

   // ---- GET /api/reference ----

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static void route() throws Exception {
      section("route: GET /api/reference is read-only, needs browse, and revalidates with its ETag");
      Path dir = Files.createTempDirectory("m17-reference");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      EditorService service = new EditorService(dir, () -> new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS),
         () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
      EditorBrowser browser = new EditorBrowser(service, () -> new DefinitionCatalog(List.of(), List.of(), service.sources()));
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor reader = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE));
      Actor nobody = new Actor(UUID.randomUUID(), Set.of());
      actors.put(reader.id(), reader);
      actors.put(nobody.id(), nobody);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      check(server.start(), "the web server starts");
      HttpClient client = HttpClient.newHttpClient();
      String base = "http://127.0.0.1:" + server.port();
      try {
         check(client.send(HttpRequest.newBuilder(URI.create(base + "/api/reference")).build(), HttpResponse.BodyHandlers.ofString()).statusCode() == 401,
            "without a session it is refused");
         String readerCookie = signIn(client, base, sessions, reader);
         HttpResponse<String> ok = client.send(HttpRequest.newBuilder(URI.create(base + "/api/reference")).header("Cookie", readerCookie).build(), HttpResponse.BodyHandlers.ofString());
         check(ok.statusCode() == 200 && ok.body().contains("\"actionTypes\"") && ok.body().contains("\"placeholders\""), "a browse session gets the catalogue");
         String etag = ok.headers().firstValue("etag").orElse("");
         check(etag.startsWith("\"ref-") && ok.headers().firstValue("cache-control").orElse("").contains("no-cache"), "it carries an ETag and must be revalidated");
         HttpResponse<String> again = client.send(HttpRequest.newBuilder(URI.create(base + "/api/reference")).header("Cookie", readerCookie).header("If-None-Match", etag).build(), HttpResponse.BodyHandlers.ofString());
         check(again.statusCode() == 304 && again.body().isEmpty(), "a matching If-None-Match gets 304 and no body");
         HttpResponse<String> post = client.send(HttpRequest.newBuilder(URI.create(base + "/api/reference")).header("Cookie", readerCookie)
            .POST(HttpRequest.BodyPublishers.ofString("{}")).header("Content-Type", "application/json").build(), HttpResponse.BodyHandlers.ofString());
         check(post.statusCode() == 405 || post.statusCode() == 403, "it is GET only (" + post.statusCode() + ")");
         String nobodyCookie = signIn(client, base, sessions, nobody);
         check(client.send(HttpRequest.newBuilder(URI.create(base + "/api/reference")).header("Cookie", nobodyCookie).build(), HttpResponse.BodyHandlers.ofString()).statusCode() == 403,
            "a session without the browse permission is refused");
         check(raw(server.port(), "GET /api/reference", "evil.example.com", readerCookie).startsWith("HTTP/1.1 400"), "a forged Host is refused like on every other route");

         // The About tab's facts: the plugin version (a "-" makes it a pre-release, as for the release workflow), the
         // proxy it runs on and the Java runtime. Read-only and behind the same session and browse permission.
         server.setProxyVersion("Velocity", "3.4.0-TEST");
         String version = com.bachcter.velocityconduit.VelocityConduit.VERSION;
         check(client.send(HttpRequest.newBuilder(URI.create(base + "/api/about")).build(), HttpResponse.BodyHandlers.ofString()).statusCode() == 401,
            "GET /api/about: without a session it is refused");
         HttpResponse<String> about = client.send(HttpRequest.newBuilder(URI.create(base + "/api/about")).header("Cookie", readerCookie).build(), HttpResponse.BodyHandlers.ofString());
         check(about.statusCode() == 200 && about.body().contains("\"" + version + "\"")
               && about.body().matches("(?s).*\"prerelease\"\\s*:\\s*" + version.contains("-") + ".*")
               && about.body().contains("3.4.0-TEST") && about.body().contains(System.getProperty("java.version")),
            "GET /api/about: a browse session gets the version, whether it is a pre-release, the proxy and Java " + about.body());
         check(client.send(HttpRequest.newBuilder(URI.create(base + "/api/about")).header("Cookie", nobodyCookie).build(), HttpResponse.BodyHandlers.ofString()).statusCode() == 403,
            "GET /api/about: a session without the browse permission is refused");
      } finally {
         server.stop();
      }
   }

   private static String signIn(HttpClient client, String base, WebSessions sessions, Actor actor) throws Exception {
      HttpResponse<String> redeem = client.send(HttpRequest.newBuilder(URI.create(base + "/api/session/redeem"))
         .header("Content-Type", "application/json")
         .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + sessions.startPairing(actor.id()) + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
      String cookie = redeem.headers().firstValue("set-cookie").orElse("");
      return cookie.contains(";") ? cookie.substring(0, cookie.indexOf(';')) : cookie;
   }

   private static String raw(int port, String requestLine, String host, String cookie) throws Exception {
      try (Socket socket = new Socket("127.0.0.1", port)) {
         OutputStream out = socket.getOutputStream();
         out.write((requestLine + " HTTP/1.1\r\nHost: " + host + "\r\nCookie: " + cookie + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
         out.flush();
         return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}
