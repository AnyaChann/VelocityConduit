import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.FieldCodec;
import com.bachcter.velocityconduit.editor.TriggerEditor;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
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
 * M13F F3 checks for the Command Form value codec: a no-op edit must not change the meaning or the storage shape of a
 * field, a List must never be replaced by its comma-joined display text, and a structured node must never be written
 * from text. Design: docs/M13F_EDITOR_CORE_DESIGN.md section 6 (Typed YAML values and the Value Codec).
 */
public class M13F3Check {
   private static int passed;
   private static int failed;

   private static final String COMMANDS = """
      alist:
        type: message_self
        command: /alist
        aliases: [one, two]
        message:
          - "line one"
          - "line two"
        enabled: true
      ascalar:
        type: broadcast
        command: /ascalar
        aliases: solo
        message: "just text"
        enabled: false
      guarded:
        type: message_self
        command: /guarded
        aliases: [one, two]
        permission: a.b
        enabled: true
        message: hi
        x-owner: ops
        subcommands:
          child:
            type: message_self
            command: /child
            permission: c.d
            message: hey
      blank:
        type: message_self
        command: /blank
        permission: ""
        message: hi
      seq:
        type: sequence
        command: /seq
        actions:
          - type: message
            message:
              - "line one"
              - "line two"
          - type: title
            title: "T"
            stay: 70
            fade-in: 10
          - type: sound
            sound: ui.toast.in
            volume: 0.5
      """;

   private static final String TRIGGERS = """
      welcome:
        on: join
        then: other
        actions:
          - type: message
            message: hi
      other:
        on: chain
        actions:
          - type: message
            message: hi
      sw:
        on: server_switch
        from: lobby
        to: [survival, creative]
        actions:
          - type: message
            message: hi
      daily:
        on: schedule
        at: "21:30"
        days: mon
        actions:
          - type: message
            message: hi
      """;

   public static void main(String[] args) throws Exception {
      section("codec: display text per kind", M13F3Check::codecDisplay);
      section("codec: encode keeps shape and treats unchanged text as a no-op", M13F3Check::codecEncode);
      section("codec: numbers", M13F3Check::codecNumbers);
      section("form: submitting exactly what the form shows changes nothing", M13F3Check::noOpRoundTrip);
      section("form: edits keep the stored shape", M13F3Check::editsKeepShape);
      section("form: typed values (Chat) and structured fields", M13F3Check::typedAndStructured);
      section("actions: submitting exactly what a block shows changes nothing", M13F3Check::actionNoOp);
      section("actions: edits and new blocks keep or choose the right shape", M13F3Check::actionEdits);
      section("form: an optional field that was emptied is taken out", M13F3Check::emptiedFields);
      section("actions and subcommands: an optional field that was emptied is taken out", M13F3Check::emptiedNestedFields);
      section("triggers: scalar-or-list fields keep their stored shape", M13F3Check::triggerShapes);
      section("shipped configuration: every command, block and trigger round-trips untouched", M13F3Check::shippedRoundTrip);

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void codecDisplay() {
      check(FieldCodec.display(FieldKind.STRING_LIST, List.of("a", "b")).equals("a, b"), "a string list shows comma separated");
      check(FieldCodec.display(FieldKind.MULTILINE_TEXT, List.of("a", "b")).equals("a\nb"), "a line list shows one line per item, not comma joined");
      check(FieldCodec.display(FieldKind.BOOLEAN, Boolean.FALSE).equals("false"), "a boolean shows true/false");
      check(FieldCodec.display(FieldKind.STRING, null).isEmpty(), "an absent value shows empty");
      check(FieldCodec.display(FieldKind.KEYED_STEP_MAP, new LinkedHashMap<>(Map.of("1", "x"))).isEmpty(), "a mapping never shows a summary that could be written back");
   }

   private static void codecNumbers() {
      check(FieldCodec.display(FieldKind.NUMBER, 70).equals("70") && FieldCodec.display(FieldKind.NUMBER, 0.5).equals("0.5"), "numbers show as plain text");
      check(FieldCodec.encode("stay", FieldKind.NUMBER, 70, "70").isEmpty(), "an unchanged whole number is a no-op");
      check(FieldCodec.encode("volume", FieldKind.NUMBER, 0.5, "0.5").isEmpty(), "an unchanged decimal is a no-op");
      check(FieldCodec.encode("stay", FieldKind.NUMBER, 70, "80").orElse(null).equals(80), "whole-number text is stored as a number");
      check(FieldCodec.encode("volume", FieldKind.NUMBER, 0.5, "1").orElse(null).equals(1.0), "a whole number over a stored decimal stays a decimal");
      check(FieldCodec.encode("volume", FieldKind.NUMBER, 0.5, "0.75").orElse(null).equals(0.75), "decimal text is stored as a decimal");
      check(FieldCodec.encode("stay", FieldKind.NUMBER, null, "100").orElse(null).equals(100), "a new whole number is an integer");
      check("soon".equals(FieldCodec.encode("stay", FieldKind.NUMBER, 70, "soon").orElse(null)), "text that is not a number is left for the parser to reject");
   }

   private static void codecEncode() {
      check(FieldCodec.encode("aliases", FieldKind.STRING_LIST, List.of("a", "b"), "a, b").isEmpty(), "unchanged list text is a no-op");
      check(FieldCodec.encode("aliases", FieldKind.STRING_LIST, "solo", "solo").isEmpty(), "unchanged scalar text is a no-op");
      check(FieldCodec.encode("aliases", FieldKind.STRING_LIST, "solo", "other").orElse(null).equals("other"), "one item over a scalar stays a scalar");
      check(FieldCodec.encode("aliases", FieldKind.STRING_LIST, "solo", "a, b").orElse(null).equals(List.of("a", "b")), "several items over a scalar become a list");
      check(FieldCodec.encode("aliases", FieldKind.STRING_LIST, List.of("a", "b"), "z").orElse(null).equals(List.of("z")), "one item over a list stays a list");
      check(FieldCodec.encode("aliases", FieldKind.STRING_LIST, null, "z").orElse(null).equals(List.of("z")), "a new aliases field is a list");
      check(FieldCodec.encode("message", FieldKind.MULTILINE_TEXT, List.of("a", "b"), "a\nc").orElse(null).equals(List.of("a", "c")), "multiline text over a line list stays a line list");
      check(FieldCodec.encode("message", FieldKind.MULTILINE_TEXT, "a", "a\nb").orElse(null).equals("a\nb"), "multiline text over a scalar stays one scalar");
      check(FieldCodec.encode("message", FieldKind.MULTILINE_TEXT, List.of("a", "b"), "a\r\nb").isEmpty(), "CRLF from a browser does not make a line list look edited");
      check(FieldCodec.encode("enabled", FieldKind.BOOLEAN, Boolean.TRUE, "false").orElse(null).equals(Boolean.FALSE), "boolean text becomes a boolean");
      check(FieldCodec.encode("enabled", FieldKind.BOOLEAN, Boolean.TRUE, "true").isEmpty(), "unchanged boolean is a no-op");
      check(FieldCodec.encode("enabled", FieldKind.BOOLEAN, Boolean.TRUE, "maybe").orElse(null).equals("maybe"), "non-boolean text is left for the parser to reject, not coerced");
      check(FieldCodec.encode("permission", FieldKind.STRING, "a.b", "  spaced  ").orElse(null).equals("  spaced  "), "plain text is never trimmed or coerced");
      check(FieldCodec.encode("x", FieldKind.STRING, "a", null).isEmpty(), "a null submission changes nothing");
      boolean refused = false;
      try {
         FieldCodec.encode("actions", FieldKind.ORDERED_LIST, List.of(), "junk");
      } catch (EditorBrowser.EditorOperationException e) {
         refused = true;
      }
      check(refused, "text for a structured field is refused");
      check(FieldCodec.encode("actions", FieldKind.ORDERED_LIST, List.of(), "").isEmpty(), "an empty submission for a structured field is ignored");
   }

   private static Map<String, Object> shown(Fixture f, String name) {
      EditorBrowser.CommandForm form = (EditorBrowser.CommandForm)f.browser.commandForm(f.editor, DraftTarget.Kind.COMMAND, name);
      Map<String, Object> fields = new LinkedHashMap<>();
      for (EditorBrowser.FormField field : form.fields()) {
         if (!field.key().equals("type") && !field.value().isEmpty()) {
            fields.put(field.key(), field.value());
         }
      }

      return fields;
   }

   private static void noOpRoundTrip() throws Exception {
      Fixture f = fixture();
      Map<String, Object> shownList = shown(f, "alist");
      check("one, two".equals(shownList.get("aliases")) && "line one\nline two".equals(shownList.get("message")) && "true".equals(shownList.get("enabled")),
         "the form shows aliases, a line-list message and the boolean as text");

      EditorBrowser.Operation list = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "alist", "message_self", shownList);
      DraftSession session = list.session();
      check(session.revision() == 0, "submitting exactly what is shown does not change the Draft");
      check(session.document().getList("alist.aliases").equals(List.of("one", "two")), "aliases is still a List");
      check(session.document().getList("alist.message").equals(List.of("line one", "line two")), "the message is still a List of lines");
      check(Boolean.TRUE.equals(session.document().get("alist.enabled")), "enabled is still a boolean");

      f.browser.cancel(f.editor);
      Map<String, Object> shownScalar = shown(f, "ascalar");
      EditorBrowser.Operation scalar = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "ascalar", "broadcast", shownScalar);
      check(scalar.session().revision() == 0, "a scalar aliases / scalar message / false boolean also round-trips untouched");
      check("solo".equals(scalar.session().document().get("ascalar.aliases")), "a scalar alias is still a scalar");
      check(Boolean.FALSE.equals(scalar.session().document().get("ascalar.enabled")), "enabled false is still a boolean");
   }

   private static void editsKeepShape() throws Exception {
      Fixture f = fixture();
      Map<String, Object> fields = new LinkedHashMap<>();
      fields.put("message", "line one\nline two edited");
      EditorBrowser.Operation message = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "alist", "message_self", fields);
      DraftSession session = message.session();
      check(session.document().getList("alist.message").equals(List.of("line one", "line two edited")), "editing one line keeps the message a List of lines");
      check(session.document().getList("alist.aliases").equals(List.of("one", "two")), "an untouched field is not rewritten");

      f.browser.setCommandField(f.editor, DraftTarget.Kind.COMMAND, "alist", "enabled", "false");
      check(Boolean.FALSE.equals(session.document().get("alist.enabled")), "enabled text false is stored as a boolean");
      f.browser.setCommandField(f.editor, DraftTarget.Kind.COMMAND, "alist", "aliases", "solo");
      check(session.document().getList("alist.aliases").equals(List.of("solo")), "one alias over a list stays a list");
      f.browser.setCommandField(f.editor, DraftTarget.Kind.COMMAND, "alist", "aliases", "");
      check(!session.document().getSection("alist").contains("aliases"), "blank aliases text takes the field out");

      f.browser.cancel(f.editor);
      Map<String, Object> scalarFields = new LinkedHashMap<>();
      scalarFields.put("aliases", "a, b");
      scalarFields.put("message", "first\nsecond");
      DraftSession scalar = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "ascalar", "broadcast", scalarFields).session();
      check(scalar.document().get("ascalar.aliases") instanceof List<?> l && l.equals(List.of("a", "b")),
         "several aliases over a scalar become a List, not the string 'a, b'");
      check("first\nsecond".equals(scalar.document().get("ascalar.message")), "multiline text over a scalar message stays one scalar");

      f.browser.setCommandField(f.editor, DraftTarget.Kind.COMMAND, "ascalar", "enabled", "maybe");
      check("maybe".equals(scalar.document().get("ascalar.enabled")), "non-boolean text reaches the parser instead of being coerced");
   }

   private static void typedAndStructured() throws Exception {
      Fixture f = fixture();
      Map<String, Object> fields = new LinkedHashMap<>();
      fields.put("aliases", List.of("x", "y"));
      fields.put("enabled", Boolean.FALSE);
      DraftSession session = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "alist", "message_self", fields).session();
      check(session.document().getList("alist.aliases").equals(List.of("x", "y")), "a typed List (Chat) is written as a List");
      check(Boolean.FALSE.equals(session.document().get("alist.enabled")), "a typed Boolean (Chat) is written as a boolean");
      int revision = session.revision();
      f.browser.setCommandField(f.editor, DraftTarget.Kind.COMMAND, "alist", "aliases", List.of("x", "y"));
      check(session.revision() == revision, "re-submitting the same typed List is a no-op");

      f.browser.cancel(f.editor);
      boolean refused = false;
      try {
         f.browser.setCommandField(f.editor, DraftTarget.Kind.COMMAND, "seq", "actions", "junk");
      } catch (EditorBrowser.EditorOperationException e) {
         refused = true;
      }
      check(refused, "text cannot overwrite a sequence's actions");
   }

   private static List<Map<String, Object>> actions(DraftSession session) {
      return ActionLists.read(session.document(), "seq.actions");
   }

   private static Map<String, Object> shownBlock(Fixture f, int index) {
      EditorBrowser.ActionList list = (EditorBrowser.ActionList)f.browser.actionList(f.editor, DraftTarget.Kind.COMMAND, "seq");
      return new LinkedHashMap<>(list.entries().get(index).fields());
   }

   private static void actionNoOp() throws Exception {
      Fixture f = fixture();
      DraftSession session = null;
      for (int index = 0; index < 3; index++) {
         Map<String, Object> shown = shownBlock(f, index);
         shown.remove("type");
         session = f.browser.editAction(f.editor, DraftTarget.Kind.COMMAND, "seq", index, null, shown).session();
      }

      check(shownBlock(f, 0).get("message").equals("line one\nline two"), "a line-list message shows one line per row");
      check(session.revision() == 0, "submitting exactly what each block shows does not change the Draft");
      List<Map<String, Object>> blocks = actions(session);
      check(blocks.get(0).get("message").equals(List.of("line one", "line two")), "the message is still a List of lines");
      check(Integer.valueOf(70).equals(blocks.get(1).get("stay")) && Integer.valueOf(10).equals(blocks.get(1).get("fade-in")), "whole numbers are still numbers");
      check(Double.valueOf(0.5).equals(blocks.get(2).get("volume")), "a decimal is still a number");
   }

   private static void actionEdits() throws Exception {
      Fixture f = fixture();
      DraftSession session = f.browser.editAction(f.editor, DraftTarget.Kind.COMMAND, "seq", 1, null, Map.of("stay", "80")).session();
      check(Integer.valueOf(80).equals(actions(session).get(1).get("stay")), "an edited whole number is stored as a number");
      check(Integer.valueOf(10).equals(actions(session).get(1).get("fade-in")), "an untouched number is not rewritten");

      f.browser.editAction(f.editor, DraftTarget.Kind.COMMAND, "seq", 2, null, Map.of("volume", "1"));
      check(Double.valueOf(1.0).equals(actions(session).get(2).get("volume")), "a whole number over a stored decimal stays a decimal");

      f.browser.editAction(f.editor, DraftTarget.Kind.COMMAND, "seq", 0, null, Map.of("message", "line one\nline 2"));
      check(actions(session).get(0).get("message").equals(List.of("line one", "line 2")), "editing one line keeps the message a List of lines");

      f.browser.editAction(f.editor, DraftTarget.Kind.COMMAND, "seq", 1, null, Map.of("stay", "soon"));
      check("soon".equals(actions(session).get(1).get("stay")), "text that is not a number reaches the parser instead of being coerced");

      f.browser.addAction(f.editor, DraftTarget.Kind.COMMAND, "seq", "title", Map.of("title", "New", "stay", "100"));
      Map<String, Object> added = actions(session).get(3);
      check(Integer.valueOf(100).equals(added.get("stay")) && "New".equals(added.get("title")), "a new block stores a number as a number");

      f.browser.addAction(f.editor, DraftTarget.Kind.COMMAND, "seq", "message", Map.of("message", "a\nb"));
      check("a\nb".equals(actions(session).get(4).get("message")), "a new multiline message is one scalar");
   }

   /** M36: the parser reads a blank optional text as absent and refuses a blank number or switch, so "" is never stored for one. */
   private static void emptiedFields() throws Exception {
      Fixture f = fixture();
      Map<String, Object> emptied = new LinkedHashMap<>();
      emptied.put("permission", "");
      emptied.put("aliases", "");
      emptied.put("enabled", "");
      DraftSession session = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "guarded", "message_self", emptied).session();
      Section guarded = session.document().getSection("guarded");
      check(!guarded.contains("permission") && !guarded.contains("aliases") && !guarded.contains("enabled"),
         "an emptied permission, aliases and enabled leave the definition");
      check(guarded.contains("x-owner") && "/guarded".equals(guarded.get("command")) && "hi".equals(guarded.get("message")),
         "every other field stays, an unknown one included");
      int revision = session.revision();
      f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "guarded", "message_self", emptied);
      check(session.revision() == revision, "a blank for a field the definition does not have changes nothing");

      f.browser.cancel(f.editor);
      session = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "blank", "message_self", Map.of("permission", "")).session();
      check(session.revision() == 0 && "".equals(session.document().get("blank.permission")), "a blank that is stored as a blank is not touched");

      f.browser.cancel(f.editor);
      EditorBrowser.Operation required = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "guarded", "message_self", Map.of("message", ""));
      check("".equals(required.session().document().get("guarded.message")) && !required.validation().ok(),
         "a required field that was emptied is kept as an empty value, and the parser reports it");

      f.browser.cancel(f.editor);
      session = f.browser.setCommandField(f.editor, DraftTarget.Kind.COMMAND, "guarded", "permission", "").session();
      check(!session.document().getSection("guarded").contains("permission"), "setting one field to a blank takes it out as well");
   }

   private static void emptiedNestedFields() throws Exception {
      Fixture f = fixture();
      Map<String, Object> title = new LinkedHashMap<>();
      title.put("title", "T");
      title.put("stay", "");
      title.put("fade-in", " ");
      title.put("subtitle", "");
      DraftSession session = f.browser.editAction(f.editor, DraftTarget.Kind.COMMAND, "seq", 1, "title", title).session();
      Map<String, Object> stored = actions(session).get(1);
      check(!stored.containsKey("stay") && !stored.containsKey("fade-in") && "T".equals(stored.get("title")), "emptied numbers leave the action, its title stays");
      check(!stored.containsKey("subtitle"), "a blank for a field the action does not have adds nothing");

      f.browser.addAction(f.editor, DraftTarget.Kind.COMMAND, "seq", "title", Map.of("title", "New", "subtitle", ""));
      check(!actions(session).get(3).containsKey("subtitle"), "a new action does not store its empty optional fields");

      f.browser.cancel(f.editor);
      session = f.browser.editSubcommand(f.editor, DraftTarget.Kind.COMMAND, "guarded", "child", "message_self",
         Map.of("command", "/child", "message", "yo", "permission", "")).session();
      Section child = session.document().getSection("guarded.subcommands.child");
      check(!child.contains("permission") && "yo".equals(child.get("message")), "an emptied field leaves a subcommand too");
   }

   private static void triggerShapes() throws Exception {
      Fixture f = fixture();
      TriggerEditor sw = f.browser.trigger(f.editor, "sw");
      DraftSession session = sw.session();
      sw.setField("from", List.of("lobby"));
      sw.setField("to", List.of("survival", "creative"));
      check(session.revision() == 0, "re-submitting the same server lists does not change the Draft");
      check("lobby".equals(session.document().get("sw.from")), "a scalar from stays a scalar");
      check(session.document().getList("sw.to").equals(List.of("survival", "creative")), "a list to stays a list");

      sw.setField("from", List.of("hub"));
      check("hub".equals(session.document().get("sw.from")), "one server over a scalar stays a scalar");
      sw.setField("from", List.of("a", "b"));
      check(session.document().getList("sw.from").equals(List.of("a", "b")), "several servers become a list");
      sw.setField("to", List.of("survival"));
      check(session.document().getList("sw.to").equals(List.of("survival")), "one server over a list stays a list");

      f.browser.cancel(f.editor);
      TriggerEditor welcome = f.browser.trigger(f.editor, "welcome");
      DraftSession chain = welcome.session();
      welcome.setField("then", List.of("other"));
      check(chain.revision() == 0 && "other".equals(chain.document().get("welcome.then")), "an unchanged scalar then is not rewritten as a list");
      welcome.setSettings(new ArrayList<>(welcome.events()), welcome.scope());
      check(chain.revision() == 0 && "join".equals(chain.document().get("welcome.on")), "an unchanged scalar on is not rewritten as a list");
      welcome.setField("then", List.of("other", "welcome"));
      check(chain.document().getList("welcome.then").equals(List.of("other", "welcome")), "two targets become a list");

      f.browser.cancel(f.editor);
      TriggerEditor daily = f.browser.trigger(f.editor, "daily");
      DraftSession schedule = daily.session();
      daily.setField("at", List.of("21:30"));
      daily.setField("days", List.of("mon"));
      daily.setField("days", List.of("MON"));
      check(schedule.revision() == 0, "the same time and day (in any case) is a no-op");
      check("21:30".equals(schedule.document().get("daily.at")) && "mon".equals(schedule.document().get("daily.days")), "scalar at and days are untouched");
      daily.setField("days", List.of("mon", "tue"));
      check(schedule.document().getList("daily.days").equals(List.of("mon", "tue")), "two days become a list");
   }

   private static byte[] resource(String name) throws Exception {
      try (java.io.InputStream in = M13F3Check.class.getClassLoader().getResourceAsStream(name)) {
         return in.readAllBytes();
      }
   }

   private static List<String> asStrings(Object value) {
      List<String> out = new ArrayList<>();
      if (value instanceof List<?> list) {
         for (Object item : list) {
            out.add(String.valueOf(item));
         }
      } else {
         out.add(String.valueOf(value));
      }

      return out;
   }

   private static void noOpActions(Fixture f, DraftTarget.Kind kind, String name, String label) {
      EditorBrowser.ActionList list = (EditorBrowser.ActionList)f.browser.actionList(f.editor, kind, name);
      for (EditorBrowser.ActionRow row : list.entries()) {
         Map<String, Object> shown = new LinkedHashMap<>(row.fields());
         shown.remove("type");
         f.browser.editAction(f.editor, kind, name, row.index(), null, shown);
      }

      check(true, label + ": " + list.entries().size() + " block(s) submitted as shown");
   }

   private static void shippedRoundTrip() throws Exception {
      roundTrip(resource("default-commands.yaml"), resource("default-triggers.yaml"));
      // the longer example files a server from 1.9.1 or before still has
      roundTrip(Files.readAllBytes(Path.of("tools/check/fixtures/example-commands.yaml")), Files.readAllBytes(Path.of("tools/check/fixtures/example-triggers.yaml")));
   }

   private static void roundTrip(byte[] commandFile, byte[] triggerFile) throws Exception {
      Path dir = Files.createTempDirectory("m13f3-shipped");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.write(dir.resolve("commands/default-commands.yaml"), commandFile);
      Files.write(dir.resolve("triggers/default-triggers.yaml"), triggerFile);
      EditorService service = service(dir);
      Fixture f = new Fixture(browser(dir, service), actor(EditorPermission.BROWSE, EditorPermission.EDIT));

      YamlDocument commands = DraftDocuments.load(commandFile);
      for (String name : commands.getSection("commands").getRoutesAsStrings(false)) {
         String type = CommandFactory.typeOf(commands.getSection("commands." + name)); // M43c: one with actions needs no type
         DraftSession session = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, name, type, shown(f, name)).session();
         if (type.equals("sequence")) {
            noOpActions(f, DraftTarget.Kind.COMMAND, name, "command '" + name + "'");
         }

         check(session.revision() == 0, "command '" + name + "' (" + type + ") round-trips untouched");
         f.browser.cancel(f.editor);
      }

      YamlDocument triggers = DraftDocuments.load(triggerFile);
      for (String name : triggers.getSection("triggers").getRoutesAsStrings(false)) {
         TriggerEditor trigger = f.browser.trigger(f.editor, name);
         DraftSession session = trigger.session();
         trigger.setSettings(new ArrayList<>(trigger.events()), trigger.scope());
         Section stored = session.document().getSection("triggers." + name);
         for (String key : List.of("from", "to", "at", "days", "then")) {
            if (stored.get(key) != null) {
               trigger.setField(key, asStrings(stored.get(key)));
            }
         }

         for (String key : List.of("once", "max_times", "cooldown", "every", "start", "timezone")) {
            if (stored.get(key) != null) {
               trigger.setField(key, stored.get(key));
            }
         }

         noOpActions(f, DraftTarget.Kind.TRIGGER, name, "trigger '" + name + "'");
         check(session.revision() == 0, "trigger '" + name + "' round-trips untouched");
         f.browser.cancel(f.editor);
      }
   }

   // ---- fixture ----

   private record Fixture(EditorBrowser browser, Actor editor) {
   }

   private static Fixture fixture() throws Exception {
      Path dir = Files.createTempDirectory("m13f3-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/_editor.yml"), COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/editor-manual.yml"), TRIGGERS, StandardCharsets.UTF_8);
      EditorService service = service(dir);
      return new Fixture(browser(dir, service), actor(EditorPermission.BROWSE, EditorPermission.EDIT));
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

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String key = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(key) ? document.getSection(key) : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(dir.resolve(kind))) {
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
      return new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
   }

   private static EditorBrowser browser(Path dir, EditorService service) {
      Supplier<DefinitionCatalog> catalog = () -> new DefinitionCatalog(
         ConfigManager.readSourcesForEditor(dir, DraftTarget.Kind.COMMAND),
         ConfigManager.readSourcesForEditor(dir, DraftTarget.Kind.TRIGGER),
         service.sources()
      );
      return new EditorBrowser(service, catalog);
   }
}
