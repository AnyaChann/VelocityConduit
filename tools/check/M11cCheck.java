import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry.Scope;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.actions.MessageSelfAction;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.EditOp;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.editor.schema.NodeSpec;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebViews;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/**
 * M11-C (task M11-T4) pure-logic checks: the {@link ActionTypeRegistry} is the single source for action id, scope,
 * fields and parser handler, and {@code ActionParser}, {@code ActionSchema} and {@code WebViews.actionList} all derive
 * from it.
 *
 * <p>The acceptance bar is proven by building one independent {@link RegistrySet} that holds a test-only Type: it must appear through {@code ActionSchema} and
 * {@code WebViews.actionList}, and validate and serialise through the parser and the action-list builder, with no
 * switch-chain or {@code app.js} edit. The same run also checks that every built-in type still behaves identically and
 * that an unknown type is still rejected, so the seam did not widen the vocabulary.
 */
public class M11cCheck {
   private static int passed;
   private static int failed;

   // M17F added set_var, connect, tablist, clear_title, kick, resource_pack and transfer after sound, M41 animation before it. M43d added those from stop_sound on, M43f those from menu on, and gave run_trigger to commands
   // and the actions for a player ('to') to triggers that run for the proxy.
   private static final List<String> TRIGGER_TYPES = List.of(
      "message", "broadcast", "title", "actionbar", "bossbar", "animation", "sound", "set_var", "connect", "tablist", "clear_title", "kick", "resource_pack", "transfer", "run_trigger", "run_random", "console_command", "player_command",
      "stop_sound", "clear_chat", "clear_bossbar", "suggestions", "server_links", "set_cookie", "set_global", "log", "server_command", "plugin_message", "add_server", "remove_server", "choose", "random", "repeat", "for_each", "wait_for", "stop", "menu", "close_menu", "dialog", "sidebar", "clear_sidebar", "book", "delay"
   );
   private static final List<String> COMMAND_TYPES = TRIGGER_TYPES;
   private static final List<String> PROXY_TYPES = TRIGGER_TYPES.stream().filter(type -> !type.equals("run_trigger") && !type.equals("run_random") && !type.equals("menu") && !type.equals("dialog"))
      .flatMap(type -> type.equals("choose") ? java.util.stream.Stream.of("motd", type) : java.util.stream.Stream.of(type)).toList();

   /** The one test-only type registered for the proof. */
   private static final String TEST_TYPE = "tts_note";

   /** A set private to this check: the built-ins plus the test-only Type. Nothing else in the process sees it. */
   private static RegistrySet testSet() {
      return RegistrySet.builtIns().action(testType()).build();
   }

   public static void main(String[] args) throws Exception {
      section("backwards compatibility: the built-in vocabulary is unchanged", M11cCheck::backwardsCompatible);
      section("registry: a test-only Type appears through ActionSchema and WebViews.actionList", M11cCheck::registeredTypeAppears);
      section("registry: the test-only Type validates and serialises", M11cCheck::registeredTypeWorks);
      section("registry: unknown types stay rejected", M11cCheck::unknownRejected);
      section("Gate A: a built set is immutable, rejects duplicates and is independent of other sets", M11cCheck::gateA);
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

   // ---- sections ------------------------------------------------------------------------------------

   private static void backwardsCompatible() throws Exception {
      check(ActionSchema.types(ActionTypeRegistry.builtIn(), Scope.COMMAND).equals(COMMAND_TYPES), "a command sequence offers every built-in action and delay");
      check(ActionSchema.types(ActionTypeRegistry.builtIn(), Scope.TRIGGER).equals(TRIGGER_TYPES), "a trigger offers the same");
      check(ActionSchema.types(ActionTypeRegistry.builtIn(), Scope.PROXY_TRIGGER).equals(PROXY_TYPES), "a proxy-wide trigger offers all but those that start a trigger for the player or open a window for them, and motd (M43e)");

      // Representative YAML: several existing types plus a bare delay parse identically through the registry dispatch.
      Problems problems = parseSequence("""
         - type: message
           message: hello
         - type: broadcast
           message: hi
           view_permission: vc.view
         - type: sound
           sound: ui.toast.in
           volume: 1.0
         - delay: 2s
         - type: title
           title: big
         """);
      check(!problems.hasErrors(), "a representative action list parses without errors");

      Problems emptyTitle = parseSequence("- type: title\n  title: \"\"\n  subtitle: \"\"\n");
      check(emptyTitle.hasErrors() && mentions(emptyTitle, "needs a 'title' and/or a 'subtitle'"),
         "empty title and subtitle strings are rejected rather than accepted as a valid title action");

      check(!parseSequence("- type: run_trigger\n  trigger: other\n").hasErrors(), "a command starts a trigger too (M43d)");
   }

   private static void registeredTypeAppears() {
      ActionTypeRegistry registry = testSet().actions();

      check(ActionSchema.types(registry, Scope.COMMAND).contains(TEST_TYPE), "the registered Type is offered for a command sequence");
      check(ActionSchema.types(registry, Scope.TRIGGER).contains(TEST_TYPE), "the registered Type is offered for a trigger");
      check(!ActionSchema.types(registry, Scope.PROXY_TRIGGER).contains(TEST_TYPE), "the registered Type is not offered for a proxy-wide trigger");
      check(ActionSchema.isKnown(registry, TEST_TYPE, Scope.COMMAND), "ActionSchema knows the registered Type");

      List<FieldSpec> fields = ActionSchema.fieldsOf(registry, TEST_TYPE);
      check(fields.size() == 3 && fields.get(2).key().equals("if"), "fieldsOf returns the registered Type's two fields, and 'if', which every action has");
      check(fields.get(0).key().equals("message") && fields.get(0).required()
            && fields.get(0).help().equals("text of the note"), "the first field carries its registry key, requiredness and help");
      check(fields.get(1).key().equals("channel") && !fields.get(1).required(), "the second field is the optional channel");

      NodeSpec form = ActionSchema.form(registry, TEST_TYPE);
      check(form.id().equals(TEST_TYPE) && form.keys().equals(new java.util.LinkedHashSet<>(List.of("message", "channel", "if"))),
         "the guided form exposes the registered Type's fields");
      check(ActionSchema.allowedKeys(registry, TEST_TYPE).contains("message") && ActionSchema.allowedKeys(registry, TEST_TYPE).contains("channel"),
         "the registered Type's fields are valid keys");
      check(ActionSchema.allKnownKeys(registry).contains("channel"), "the editor knows the new field as a known (non-foreign) key");

      // The WebViews DTO builds its types and per-type schemas straight from the registry; no app.js or switch edit.
      EditorBrowser.ActionList list = new EditorBrowser.ActionList(
         null, "sequence", "alpha.actions", List.of(), ActionSchema.types(registry, Scope.COMMAND), true
      );
      Map<String, Object> dto = WebViews.actionList(list, registry);
      List<String> dtoTypes = castList(dto.get("types"));
      check(dtoTypes.contains(TEST_TYPE), "WebViews.actionList offers the registered Type");
      Map<String, Object> schemas = castMap(dto.get("schemas"));
      List<Map<String, Object>> specs = castList(schemas.get(TEST_TYPE));
      check(specs != null && specs.size() == 3 && "message".equals(specs.get(0).get("key")) && Boolean.TRUE.equals(specs.get(0).get("required")),
         "WebViews.actionList ships the registered Type's field schema without a UI change");

      check(!registry.types(Scope.PROXY_TRIGGER).contains(TEST_TYPE), "the registry excludes the Type from the proxy scope");
   }

   private static void registeredTypeWorks() throws Exception {
      ActionTypeRegistry registry = testSet().actions();

      Problems problems = parseSequence(registry, "- type: tts_note\n  message: hi\n  channel: ops\n");
      check(!problems.hasErrors(), "the parser accepts the registered Type through its handler");

      Problems missing = parseSequence(registry, "- type: tts_note\n  channel: ops\n");
      check(mentions(missing, "missing required field 'message'"), "the registered Type's handler reports its own required field");

      // Serialise through the shared action-list builder: the built entry keeps the registered fields.
      YamlDocument document = DraftDocuments.load("""
         alpha:
           type: sequence
           command: /alpha
           actions: []
         """);
      EditOp op = ActionLists.add(registry, document, "alpha.actions", TEST_TYPE, Map.of("message", "hi", "channel", "ops"), Scope.COMMAND);
      check(op.apply(document), "the action-list builder writes the registered Type");
      List<Map<String, Object>> entries = ActionLists.read(document, "alpha.actions");
      check(entries.size() == 1 && ActionLists.typeOf(entries.get(0)).equals(TEST_TYPE), "the serialised entry keeps the registered Type");
      check("ops".equals(entries.get(0).get("channel")), "the serialised entry keeps the registered Type's field");

      // Unknown ids/fields are still refused by the builder.
      YamlDocument other = DraftDocuments.load("alpha:\n  type: sequence\n  command: /alpha\n  actions: []\n");
      check(expectMessage(() -> ActionLists.add(registry, other, "alpha.actions", "not_a_type", Map.of(), Scope.COMMAND)).contains("not a valid action type"),
         "the builder still refuses an unregistered Type");
      check(expectMessage(() -> ActionLists.add(registry, other, "alpha.actions", TEST_TYPE, Map.of("nope", "x"), Scope.COMMAND)).contains("not valid for a tts_note"),
         "the builder still refuses a field the registered Type does not support");
   }

   private static void unknownRejected() throws Exception {
      Problems unknown = parseSequence("- type: totally_unknown\n  message: hi\n");
      check(unknown.hasErrors() && mentions(unknown, "invalid type 'totally_unknown'"), "an unknown type is still rejected");
      check(mentions(unknown, "Reference pages list them"), "the rejection says where the valid types are listed");
      check(!ActionSchema.isKnown(ActionTypeRegistry.builtIn(), "totally_unknown", Scope.COMMAND), "ActionSchema does not know the unknown type");
   }

   private static void gateA() throws Exception {
      ActionTypeRegistry mine = testSet().actions();
      ActionTypeRegistry other = RegistrySet.builtIns().build().actions();

      // The test-only Type is invisible to another independently built set, to the facade and to the production path.
      check(mine.isKnown(TEST_TYPE), "the set that registered the Type knows it");
      check(!other.isKnown(TEST_TYPE), "an independently built set does not observe the Type");
      check(!ActionSchema.types(other, Scope.COMMAND).contains(TEST_TYPE), "another set's editor vocabulary does not offer the Type");
      check(ActionSchema.types(ActionTypeRegistry.builtIn(), Scope.COMMAND).equals(COMMAND_TYPES), "the default command vocabulary is unchanged");
      check(ActionSchema.types(ActionTypeRegistry.builtIn(), Scope.TRIGGER).equals(TRIGGER_TYPES), "the default trigger vocabulary is unchanged");
      check(ActionSchema.types(ActionTypeRegistry.builtIn(), Scope.PROXY_TRIGGER).equals(PROXY_TYPES), "the default proxy vocabulary is unchanged");
      check(parseSequence("- type: tts_note\n  message: hi\n").hasErrors(), "the production parse path still rejects the Type");

      // A duplicate id fails construction instead of replacing the built-in module.
      String duplicate = expectMessage(() -> RegistrySet.builtIns().action(new ActionTypeRegistry.Type(
         "message", EnumSet.of(Scope.COMMAND), List.of(), (f, p, r, w, a, pr) -> null)).build());
      check(duplicate.contains("duplicate action type id 'message'"), "a duplicate built-in id fails when the set is built");
      String twice = expectMessage(() -> RegistrySet.empty().action(testType()).action(testType()).build());
      check(twice.contains("duplicate action type id 'tts_note'"), "two registrations of one new id fail when the set is built");
      check(other.find("message").scopes().contains(Scope.TRIGGER), "the failed builds left the built-in registry intact");

      // Built registries expose no mutator and hand out immutable collections.
      check(java.util.Arrays.stream(ActionTypeRegistry.class.getMethods()).noneMatch(m ->
            List.of("register", "unregister", "reset").contains(m.getName())), "a published registry has no register, unregister or reset");
      check(throwsUnsupported(() -> mine.types(Scope.COMMAND).add("x")),
         "the type list of a built registry cannot be modified");
      mine.allFieldKeys().add("leak");
      check(!mine.allFieldKeys().contains("leak"), "the field key set of a built registry cannot leak a mutation");

      // Registration order is deterministic.
      check(mine.types(Scope.COMMAND).equals(java.util.stream.Stream.concat(COMMAND_TYPES.stream().filter(type -> !type.equals("delay")), java.util.stream.Stream.of(TEST_TYPE)).toList()),
         "registration order is kept, the added Type last");
      check(RegistrySet.builtIns().build().actions().types(Scope.TRIGGER).equals(TRIGGER_TYPES.subList(0, TRIGGER_TYPES.size() - 1)),
         "two builds of the built-in set have identical order");
   }

   // ---- helpers -------------------------------------------------------------------------------------

   private static ActionTypeRegistry.Type testType() {
      return new ActionTypeRegistry.Type(
         TEST_TYPE,
         EnumSet.of(Scope.COMMAND, Scope.TRIGGER),
         List.of(
            ActionTypeRegistry.Field.required("message", "text of the note"),
            ActionTypeRegistry.Field.optional("channel", "where the note goes")
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> {
            Object message = fields.get("message");
            if (message == null || String.valueOf(message).isBlank()) {
               problems.error(at.where(), "missing required field 'message'");
               return null;
            }

            return new MessageSelfAction(String.valueOf(message), parameters);
         }
      );
   }

   private static boolean throwsUnsupported(Runnable body) {
      try {
         body.run();
         return false;
      } catch (UnsupportedOperationException e) {
         return true;
      }
   }

   private static Problems parseSequence(ActionTypeRegistry registry, String actions) throws Exception {
      YamlDocument document = DraftDocuments.load("alpha:\n  actions:\n" + indent(actions, "    "));
      List<Object> entries = new java.util.ArrayList<>(ActionLists.read(document, "alpha.actions"));
      Problems problems = new Problems();
      ActionParser.parse("alpha", entries, List.of(), "check > alpha", problems, false, List.of(), false, registry);
      return problems;
   }

   private static Problems parseSequence(String actions) throws Exception {
      String yaml = "alpha:\n  type: sequence\n  command: /alpha\n  enabled: true\n  actions:\n" + indent(actions, "    ");
      Problems problems = new Problems();
      YamlDocument document = DraftDocuments.load(yaml);
      Section section = document.getSection("alpha");
      CommandFactory.create("alpha", section, "check > alpha", problems);
      return problems;
   }

   private static boolean mentions(Problems problems, String fragment) {
      return problems.entries().stream().anyMatch(entry -> entry.message().contains(fragment));
   }

   private static String expectMessage(Runnable body) {
      try {
         body.run();
         return "";
      } catch (RuntimeException e) {
         return e.getMessage() == null ? "" : e.getMessage();
      }
   }

   private static String indent(String text, String prefix) {
      StringBuilder out = new StringBuilder();
      for (String line : text.split("\n", -1)) {
         if (line.isEmpty()) {
            continue;
         }

         out.append(prefix).append(line).append('\n');
      }

      return out.toString();
   }

   @SuppressWarnings("unchecked")
   private static <T> List<T> castList(Object raw) {
      return (List<T>)raw;
   }

   @SuppressWarnings("unchecked")
   private static Map<String, Object> castMap(Object raw) {
      return (Map<String, Object>)raw;
   }
}
