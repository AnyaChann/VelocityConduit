import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.web.WebViews;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M13F F9 drift suite. The adapters are metadata-driven renderers: they must not keep their own lists of what a
 * Command Type owns, which Action Types are previewed, or which ids exist (design 12.2). This check proves
 * the registries carry that metadata and that neither the page nor the Java adapters compare against it by hand.
 *
 * <p>A synthetic type registered in a private {@link RegistrySet} must behave like a built-in one everywhere a
 * registry feeds an adapter, with no edit outside the registration.
 */
public class M13F9Check {
   private static int passed;
   private static int failed;

   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();

   public static void main(String[] args) throws Exception {
      section("command types declare what they own", M13F9Check::commandCapabilities);
      section("action types declare how they are previewed; the web view uses it", M13F9Check::previews);
      section("the page keeps no list of registry ids and compares no type id", M13F9Check::pageDrift);
      section("the Java adapters compare no type id for what a type owns", M13F9Check::adapterDrift);
      section("a new action type or condition needs only its registration", M13F9Check::registrationOnly);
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

   private static void commandCapabilities() {
      CommandTypeRegistry commands = REGISTRIES.commands();
      check(commands.withCapability(CommandTypeRegistry.Capability.ACTION_LIST).equals(List.of("sequence")), "only a sequence owns an action list");
      check(commands.withCapability(CommandTypeRegistry.Capability.STEP_LIST).equals(List.of("console_command")), "only a console_command owns a step list");
      check(commands.has("SEQUENCE", CommandTypeRegistry.Capability.ACTION_LIST) && !commands.has("broadcast", CommandTypeRegistry.Capability.ACTION_LIST)
            && !commands.has("", CommandTypeRegistry.Capability.STEP_LIST) && !commands.has(null, CommandTypeRegistry.Capability.STEP_LIST) && !commands.has("nope", CommandTypeRegistry.Capability.ACTION_LIST),
         "lookups ignore case and treat a blank or unknown type as owning nothing");

      // A synthetic type that declares a capability gets the editor behaviour for it with no other edit.
      CommandTypeRegistry custom = RegistrySet.builtIns().command(new CommandTypeRegistry.Type("macro", com.bachcter.velocityconduit.types.CommandType.SEQUENCE,
         List.of(), (n, s, b, r, w, p) -> null).withCapabilities(CommandTypeRegistry.Capability.ACTION_LIST)).build().commands();
      check(custom.withCapability(CommandTypeRegistry.Capability.ACTION_LIST).equals(List.of("sequence", "macro")) && commands.find("macro") == null,
         "a synthetic type can own an action list, in its own set only");

      EditorBrowser.CommandForm form = new EditorBrowser.CommandForm(null, "sequence", commands.ids(), List.of(), List.of(), List.of(), List.of(), true, List.of("action_list"), null, Map.of(), List.of());
      check(WebViews.commandForm(form).get("capabilities").equals(List.of("action_list")), "the web form carries the capabilities of the command's type");
   }

   private static void previews() {
      ActionTypeRegistry actions = REGISTRIES.actions();
      Map<String, String> expectedEffect = new LinkedHashMap<>();
      expectedEffect.put("message", "message");
      expectedEffect.put("broadcast", "broadcast");
      expectedEffect.put("title", "title");
      expectedEffect.put("actionbar", "actionbar");
      expectedEffect.put("bossbar", "bossbar");
      expectedEffect.put("sound", "sound");
      expectedEffect.put("run_trigger", "trigger");
      expectedEffect.put("console_command", "command");
      expectedEffect.put("player_command", "command");
      expectedEffect.put("delay", "delay");
      expectedEffect.put("not_registered", "other");
      List<String> renderable = List.of("message", "broadcast", "title", "actionbar", "bossbar", "sound", "delay");
      for (Map.Entry<String, String> entry : expectedEffect.entrySet()) {
         ActionTypeRegistry.Preview preview = actions.previewOf(entry.getKey());
         check(preview.effect().equals(entry.getValue()) && preview.renderable() == renderable.contains(entry.getKey()),
            "'" + entry.getKey() + "' previews as " + entry.getValue() + (renderable.contains(entry.getKey()) ? ", rendered" : ", described only"));
      }

      // The web rows read the classification carried on the row, which the browser fills from the registry.
      EditorBrowser.ActionRow rendered = new EditorBrowser.ActionRow(0, "title", "t", Map.of("title", "x"), List.of(), "title", true);
      EditorBrowser.ActionRow described = new EditorBrowser.ActionRow(1, "console_command", "c", Map.of("command", "say"), List.of(), "command", false);
      EditorBrowser.ActionRow legacy = new EditorBrowser.ActionRow(2, "title", "t", Map.of(), List.of());
      List<Map<String, Object>> rows = WebViews.actionRows(new EditorBrowser.ActionList(null, "sequence", "a.actions", List.of(rendered, described, legacy), List.of(), true));
      check("title".equals(rows.get(0).get("effect")) && "STATIC".equals(rows.get(0).get("result")) && "rendered".equals(rows.get(0).get("previewMode")), "a rendered row is STATIC and rendered");
      check("command".equals(rows.get(1).get("effect")) && "NOT_SIMULATED".equals(rows.get(1).get("result")) && "raw".equals(rows.get(1).get("previewMode")), "a described row is NOT_SIMULATED and raw");
      check("other".equals(rows.get(2).get("effect")) && "NOT_SIMULATED".equals(rows.get(2).get("result")), "a row with no classification is described, never rendered");

      // A synthetic type is previewed as it declares, with no edit in the web layer.
      ActionTypeRegistry custom = RegistrySet.builtIns().action(new ActionTypeRegistry.Type("note", EnumSet.of(ActionTypeRegistry.Scope.COMMAND),
         List.of(ActionTypeRegistry.Field.required("message", "text")), (f, p, a, w, at, pr) -> null).withPreview("message", true)).build().actions();
      check(custom.previewOf("note").renderable() && "message".equals(custom.previewOf("note").effect()) && actions.previewOf("note").equals(ActionTypeRegistry.Preview.OTHER),
         "a synthetic type declares its own preview, in its own set only");
   }

   private static void registrationOnly() {
      // An action type declared with a player-visible text field and nothing else.
      ActionTypeRegistry.Type shout = new ActionTypeRegistry.Type("shout", EnumSet.of(ActionTypeRegistry.Scope.COMMAND, ActionTypeRegistry.Scope.TRIGGER),
         List.of(
            ActionTypeRegistry.Field.required("message", "text").of(com.bachcter.velocityconduit.editor.schema.FieldKind.MULTILINE_TEXT).playerText(),
            ActionTypeRegistry.Field.optional("volume", "how loud")
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> context -> { });
      ActionTypeRegistry actions = RegistrySet.builtIns().action(shout).build().actions();
      com.bachcter.velocityconduit.util.Problems mixed = new com.bachcter.velocityconduit.util.Problems();
      com.bachcter.velocityconduit.actions.ActionParser.parse("t", List.of(Map.of("type", "shout", "message", "&aGreen <gold>gold")), List.of(), "t", mixed,
         false, List.of(), false, actions);
      check(mixed.hasErrors(), "its text gets the MiniMessage / legacy format check when it loads " + mixed.entries());
      com.bachcter.velocityconduit.util.Problems clean = new com.bachcter.velocityconduit.util.Problems();
      com.bachcter.velocityconduit.actions.ActionParser.parse("t", List.of(Map.of("type", "shout", "message", List.of("<gold>one", "<gold>two"))), List.of(), "t", clean,
         false, List.of(), false, actions);
      check(!clean.hasErrors(), "a multi-line text field accepts a list of lines " + clean.entries());
      check(com.bachcter.velocityconduit.editor.ActionLists.describe(new LinkedHashMap<>(Map.of("type", "shout", "message", "hello", "volume", "2")), actions).equals("hello"),
         "the editor's one-line summary shows its text, from the declaration");
      // M36e: the web row says what an action is set to as its form does: no arrows, no words of the chat's summary
      ActionTypeRegistry own = ActionTypeRegistry.builtIn();
      check(com.bachcter.velocityconduit.editor.ActionLists.line(actions, "shout", Map.of("type", "shout", "message", "hello", "volume", "2")).equals("hello")
         && com.bachcter.velocityconduit.editor.ActionLists.line(own, "delay", Map.of("delay", "2s")).equals("2s")
         && com.bachcter.velocityconduit.editor.ActionLists.line(own, "title", Map.of("title", "Hi", "subtitle", " ", "stay", "3s")).equals("Hi")
         && com.bachcter.velocityconduit.editor.ActionLists.line(own, "set_var", Map.of("name", "points", "value", "5", "op", "add")).equals("points = 5")
         && com.bachcter.velocityconduit.editor.ActionLists.line(own, "run_trigger", Map.of("trigger", "rules")).equals("rules")
         && com.bachcter.velocityconduit.editor.ActionLists.line(own, "gone", Map.of("message", "x")).isEmpty(),
         "the web row's line holds the values alone, in field order; an unknown type has none");
      check(actions.formattedKeys("shout").equals(List.of("message")), "the web rows know which of its fields to render");

      // A condition declared with its runtime check and the fact it reads.
      var startsWith = new com.bachcter.velocityconduit.triggers.ConditionRegistry.Leaf("name_starts", com.bachcter.velocityconduit.triggers.ConditionRegistry.Scope.PLAYER,
         com.bachcter.velocityconduit.triggers.ConditionRegistry.ValueKind.TEXT, "", "the name starts with this", List.of())
         .checkedBy((com.bachcter.velocityconduit.triggers.ConditionRegistry.PlayerHandler)(value, at, problems) ->
            context -> context.username() != null && context.username().startsWith(String.valueOf(value)),
            com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.PLAYER_NAME);
      var conditions = com.bachcter.velocityconduit.triggers.ConditionRegistry.builtInBuilder().add(startsWith).build();
      List<Object> tree = List.of(Map.of("name_starts", "St"));
      var steve = new com.bachcter.velocityconduit.triggers.ConditionContext("Steve", "lobby", null, false, node -> false);
      com.bachcter.velocityconduit.util.Problems parsed = new com.bachcter.velocityconduit.util.Problems();
      var runtime = com.bachcter.velocityconduit.triggers.ConditionParser.parse(tree, "c", parsed, conditions);
      check(runtime != null && !parsed.hasErrors() && runtime.test(steve), "the trigger runtime uses its check");
      check(com.bachcter.velocityconduit.editor.DryRunConditions.evaluate(tree, com.bachcter.velocityconduit.editor.DryRunContext.builder().playerName("Steve").build(), conditions)
         == com.bachcter.velocityconduit.editor.FlowPreview.Result.PASS, "the preview uses the same check");
      check(com.bachcter.velocityconduit.editor.DryRunConditions.evaluate(tree, com.bachcter.velocityconduit.editor.DryRunContext.empty(), conditions)
         == com.bachcter.velocityconduit.editor.FlowPreview.Result.UNKNOWN, "and answers unknown when the fact it declared is missing");
      check(com.bachcter.velocityconduit.editor.ConditionProbe.player(conditions, tree, steve).pass(), "the editor's live test uses it too");
   }


   private static void pageDrift() throws Exception {
      // M22: the packaged page script, every web/js file in load order
      String page = WebSources.appFromClasspath();
      // A table of what the built-in ones look like, or which are offered first, is no vocabulary: one that is not in it has a
      // look of its own as well. Such a line says so.
      String[] lines = page.split("\n", -1);
      Map<String, List<String>> groups = new LinkedHashMap<>();
      groups.put("command types", new ArrayList<>(REGISTRIES.commands().ids()));
      groups.put("trigger events", new ArrayList<>(REGISTRIES.events().ids()));
      groups.put("action types", new ArrayList<>(REGISTRIES.actions().types(ActionTypeRegistry.Scope.TRIGGER)));
      groups.put("condition names", new ArrayList<>(REGISTRIES.conditions().names(com.bachcter.velocityconduit.triggers.ConditionRegistry.Scope.PLAYER)));
      groups.put("trigger fields", new ArrayList<>(REGISTRIES.triggerFields().keys()));
      List<String> offenders = new ArrayList<>();
      for (Map.Entry<String, List<String>> group : groups.entrySet()) {
         for (int index = 0; index < lines.length; index++) {
            int hits = 0;
            for (String id : group.getValue()) {
               if (Pattern.compile("[\"']" + Pattern.quote(id) + "[\"']").matcher(lines[index]).find()) {
                  hits++;
               }
            }

            if (lines[index].contains("// ids: looks only")) {
               continue;
            }

            // Three ids of one vocabulary on a line is a list; two inside an array literal is one too.
            if (hits >= 3 || (hits == 2 && lines[index].contains("["))) {
               offenders.add(group.getKey() + " list at line " + (index + 1) + " of the joined page script" + ": " + lines[index].trim());
            }
         }
      }

      offenders.stream().limit(10).forEach(o -> System.out.println("        " + o));
      check(offenders.isEmpty(), "app.js holds no list of registry ids (" + offenders.size() + " found)");

      List<String> comparisons = new ArrayList<>();
      Matcher matcher = Pattern.compile("(===|!==|==|!=)\\s*[\"'](sequence|console_command|message_self|message_other_player|broadcast)[\"']|[\"'](sequence|console_command)[\"']\\s*(===|!==|==|!=)").matcher(page);
      while (matcher.find()) {
         comparisons.add(matcher.group());
      }

      check(comparisons.isEmpty(), "app.js compares no command type id; it asks the form's capabilities " + comparisons);
   }

   private static void adapterDrift() throws Exception {
      List<String> offenders = new ArrayList<>();
      for (String file : List.of("web/WebServer.java", "web/WebViews.java", "editor/EditorBrowser.java", "editor/CommandForms.java", "commands/EditorCommand.java")) {
         Path path = Path.of("src/main/java/com/bachcter/velocityconduit").resolve(file);
         if (!Files.exists(path)) {
            offenders.add("not found: " + path);
            continue;
         }

         String[] lines = Files.readString(path, StandardCharsets.UTF_8).split("\n", -1);
         for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            String code = line.trim();
            if (code.startsWith("//") || code.startsWith("*") || code.startsWith("/*")) {
               continue;
            }

            if (Pattern.compile("(equals|equalsIgnoreCase|contains)\\(\\s*\"(sequence|console_command)\"|\"(sequence|console_command)\"\\.equals").matcher(line).find()) {
               offenders.add(file + ":" + (index + 1) + ": " + code);
            }
         }
      }

      offenders.stream().limit(10).forEach(o -> System.out.println("        " + o));
      check(offenders.isEmpty(), "no adapter compares a command type id for what the type owns (" + offenders.size() + " found)");
   }
}
