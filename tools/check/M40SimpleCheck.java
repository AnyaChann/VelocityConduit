import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftJournal;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftSessionManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.editor.schema.CommandSchema;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * M40d: simple first. A definition as YAML is what its file holds, letter by letter with its comments, and with an open draft
 * exactly what a save writes; reading it opens and changes nothing, and who may look may read it. Typed anew, it is saved as it
 * was typed, and nothing else of the file moves; what cannot be read is refused with its line. Every part that Weditor puts
 * under More options has its own line that says when it is wanted, in English and Vietnamese.
 */
public final class M40SimpleCheck {
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   private static int passed;
   private static int failed;
   private static Path directory;

   private interface Body {
      void run() throws Exception;
   }

   public static void main(String[] args) throws Exception {
      directory = Files.createTempDirectory("m40simple");
      try {
         section("a definition as it is saved", M40SimpleCheck::saved);
         section("the open draft", M40SimpleCheck::draft);
         section("the shipped files", M40SimpleCheck::shipped);
         section("over the web", M40SimpleCheck::web);
         section("typed anew", M40SimpleCheck::typed);
         section("comments and layout", M40SimpleCheck::layout);
         section("a form after it, and before it", M40SimpleCheck::mixed);
         section("after a restart", M40SimpleCheck::restart);
         section("what is refused, and where", M40SimpleCheck::refusals);
         section("odd values", M40SimpleCheck::odd);
         section("typed over the web", M40SimpleCheck::typedOverTheWeb);
         section("the words of More options", M40SimpleCheck::words);
      } finally {
         try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
         }
      }

      System.out.println("\nM40 simple first check: " + passed + " passed, " + failed + " failed");
      if (failed > 0) System.exit(1);
   }

   private static final String COMMANDS = """
      # my commands
      commands:

        # said to everybody who asks
        rules:
          type: message_self # the simplest one
          command: /rules
          message: |
            be: kind

            # to all
          subcommands:
            chat: {type: message_self, command: /chat, message: "no spam"}

        flat: {type: message_self, command: /flat, message: x}
        shared: &one
          type: message_self
          # lost on its own
          command: /shared
          message: y
        copy: *one
      """;
   private static final String TRIGGERS = "hello:\n    on: join\n    # first\n    actions:\n    - type: message\n      message: 'hi \"there\"'\n";

   private static void saved() throws Exception {
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         EditorBrowser.Source rules = it.source(DraftTarget.Kind.COMMAND, "rules");
         String file = COMMANDS.substring(COMMANDS.indexOf("  # said"), COMMANDS.indexOf("\n  flat:"));
         check(rules.yaml().equals("commands:\n" + file) && rules.comments() && !rules.fromDraft(), "it is the text of the file, comments and all\n" + rules.yaml());
         check(rules.file().equals("commands/mine.yml"), "with the file it is in " + rules.file());
         EditorBrowser.Source flat = it.source(DraftTarget.Kind.COMMAND, "flat");
         check(same(flat.yaml(), "commands", "flat", COMMANDS), "one that is written on a single line " + flat);
         EditorBrowser.Source shared = it.source(DraftTarget.Kind.COMMAND, "shared");
         check(!shared.comments() && same(shared.yaml(), "commands", "shared", COMMANDS) && !shared.yaml().contains("&one"), "one with an anchor stands alone, and says that its comments are left out " + shared);
         EditorBrowser.Source hello = it.source(DraftTarget.Kind.TRIGGER, "hello");
         check(hello.yaml().startsWith("triggers:\n  hello:\n") && hello.yaml().contains("# first") && same(hello.yaml(), "triggers", "hello", "triggers:\n" + TRIGGERS.indent(2)), "a file without 'triggers:' at its top " + hello.yaml());
         check(refused(it, "nobody"), "one that is not there");
      }
      try (Editor windows = new Editor(COMMANDS.replace("\n", "\r\n"), TRIGGERS)) {
         check(!windows.source(DraftTarget.Kind.COMMAND, "rules").yaml().contains("\r"), "the line ends of Windows are no part of it");
      }
   }

   private static void draft() throws Exception {
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         byte[] before = Files.readAllBytes(it.folder.resolve("commands/mine.yml"));
         DraftSession draft = it.service.open(it.actor, new DraftTarget(DraftTarget.Kind.COMMAND, "rules", Path.of("commands/mine.yml")));
         draft.document().set("commands.rules.cooldown", "5m");
         String dump = draft.document().dump();
         int revision = draft.revision();
         EditorBrowser.Source open = it.source(DraftTarget.Kind.COMMAND, "rules");
         check(open.fromDraft() && open.yaml().contains("    cooldown: 5m\n") && open.yaml().contains("# the simplest one"), "the change is in it, and the rest as it was " + open.yaml());
         check(!it.source(DraftTarget.Kind.COMMAND, "flat").fromDraft() && !it.source(DraftTarget.Kind.TRIGGER, "hello").fromDraft(), "the others are read as saved");
         check(!it.browser.source(new Person(Set.of(EditorPermission.BROWSE)), DraftTarget.Kind.COMMAND, "rules").fromDraft(), "nobody sees the draft of another");
         check(draft.document().dump().equals(dump) && draft.revision() == revision && Arrays.equals(before, Files.readAllBytes(it.folder.resolve("commands/mine.yml"))), "neither the draft nor the file is touched");

         it.service.validate(it.actor, draft);
         var written = it.service.save(it.actor, draft, draft.newConfirmation());
         String now = Files.readString(it.folder.resolve("commands/mine.yml"));
         check(written.saved() && now.contains(open.yaml().substring("commands:\n".length())), "and it is what the save writes " + written.error());
      }
   }

   /** Every definition of the files the plugin brings, and of the longer ones from before 1.10. */
   private static void shipped() throws Exception {
      for (String[] pair : new String[][] {{"src/main/resources/default-commands.yaml", "src/main/resources/default-triggers.yaml"},
         {"tools/check/fixtures/example-commands.yaml", "tools/check/fixtures/example-triggers.yaml"}}) {
         String commands = Files.readString(Path.of(pair[0])), triggers = Files.readString(Path.of(pair[1]));
         try (Editor it = new Editor(commands, triggers)) {
            int count = 0;
            Set<String> wrong = new TreeSet<>();
            for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
               for (var entry : it.browser.catalog().all(kind)) {
                  EditorBrowser.Source one = it.source(kind, entry.name());
                  count++;
                  if (!one.comments() || !same(one.yaml(), kind.directory(), entry.name(), kind == DraftTarget.Kind.COMMAND ? commands : triggers)) wrong.add(entry.name());
               }
            }
            check(count > 0 && wrong.isEmpty(), count + " definitions of " + pair[0] + " and its triggers " + wrong);
         }
      }
   }

   private static void web() throws Exception {
      for (Set<String> permissions : List.of(Set.of(EditorPermission.BROWSE), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         try (Editor it = new Editor(COMMANDS, TRIGGERS, permissions)) {
            it.serve();
            JsonObject answer = it.json("GET", "/api/commands/rules/yaml", 200);
            check(answer.keySet().equals(Set.of("file", "yaml", "comments", "fromDraft", "editable", "stamp")) && answer.get("editable").getAsBoolean() == permissions.contains(EditorPermission.EDIT) && answer.get("yaml").getAsString().equals(it.source(DraftTarget.Kind.COMMAND, "rules").yaml()), "who may look may read it " + permissions);
            check(it.json("GET", "/api/commands/nobody/yaml", 404).toString().contains("noNamed2") && it.json("GET", "/api/triggers/rules/yaml", 404) != null, "one that is not there, or is of the other kind");
            check(it.send("PUT", "/api/commands/rules/yaml").statusCode() == 405, "nothing but reading and typing");
            Files.writeString(it.folder.resolve("commands/mine.yml"), "commands: [broken");
            check(it.json("GET", "/api/commands/rules/yaml", 422).toString().contains("diag.export.cannotShow"), "a file that broke meanwhile is said, not an error of the server");
         }
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS, Set.of(EditorPermission.BROWSE))) {
         it.serve();
         it.actor.permissions = Set.of();
         int status = it.send("GET", "/api/commands/rules/yaml").statusCode();
         check(status == 401 || status == 403, "who may no longer look reads nothing " + status);
      }
   }

   private static final DraftTarget.Kind COMMAND = DraftTarget.Kind.COMMAND, TRIGGER = DraftTarget.Kind.TRIGGER;

   private static void typed() throws Exception {
      for (String end : List.of("\n", "\r\n")) {
         try (Editor it = new Editor(COMMANDS.replace("\n", end), TRIGGERS.replace("\n", end))) {
            String before = it.file("commands"), was = it.source(COMMAND, "rules").yaml();
            String now = was.replace("command: /rules\n", "command: /rules\n    aliases: [law,   'regel']   # two more\n").replace("no spam", "no spam: ever");
            var step = it.type(COMMAND, "rules", now);
            check(step.validation().ok() && step.session().changed() && it.browser.diffOf(step.session()).changes().size() == 2, "it is an edit of the draft " + it.browser.diffOf(step.session()));
            check(it.source(COMMAND, "rules").yaml().equals(now) && it.source(COMMAND, "rules").fromDraft() && it.file("commands").equals(before), "shown as typed, and the file waits");
            it.save(COMMAND);
            String old = was.substring("commands:\n".length()).replace("\n", end), typed = now.substring("commands:\n".length()).replace("\n", end);
            check(it.file("commands").equals(before.replace(old, typed)) && before.contains(old), "saved letter by letter, and nothing else moved\n" + it.file("commands"));
         }
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         String before = it.file("triggers");
         it.type(TRIGGER, "hello", "triggers:\n      hello:\n          on: [join, server_switch]\n          # first\n          actions:\n          - {type: message, message: hi}\n");
         check(it.source(TRIGGER, "hello").yaml().startsWith("triggers:\n  hello:\n      on: [join, server_switch]\n      # first\n"), "another indentation is taken as it is " + it.source(TRIGGER, "hello").yaml());
         it.save(TRIGGER);
         check(it.file("triggers").equals("hello:\n    on: [join, server_switch]\n    # first\n    actions:\n    - {type: message, message: hi}\n") && !before.equals(it.file("triggers")), "in a file without 'triggers:' " + it.file("triggers"));
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         var same = it.type(COMMAND, "rules", it.source(COMMAND, "rules").yaml());
         check(!same.session().changed(), "typed as it was, it is no change");
         String was = it.source(COMMAND, "rules").yaml();
         it.type(COMMAND, "rules", was.replace("be: kind", "be: brief"));
         var back = it.type(COMMAND, "rules", was);
         check(!back.session().changed(), "and typed back it is none either");
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         it.browser.create(it.actor, COMMAND, "fresh", java.util.Map.of("type", "message_self"), null);
         it.type(COMMAND, "fresh", "commands:\n  # brand new\n  fresh:\n    type: message_self\n    command: /fresh\n    message: hi\n    enabled: true\n");
         check(it.source(COMMAND, "fresh").yaml().contains("  # brand new\n  fresh:\n"), "one that is only in the draft so far");
      }
   }

   private static void layout() throws Exception {
      String[][] cases = {
         {"above, apart, below", "# top\ncommands:\n\n  # one\n\n  # two\n  rules: # beside\n    type: message_self\n\n    # inside\n    command: /rules\n    message: hi\n    # under it\n\n  # far under it\n\n\n",
            "commands:\n  # top\n  # one\n  # two\n  rules: # beside\n    type: message_self\n\n    # inside\n    command: /rules\n    message: hi\n    # under it\n\n    # far under it\n"},
         {"a text block at the end", "commands:\n  rules:\n    type: message_self\n    command: /rules\n    message: |\n      one\n\n      # no comment\n", null},
         {"a text block, then a comment", "commands:\n  rules:\n    type: message_self\n    command: /rules\n    message: |-\n      one\n    # a comment\n", null},
         {"a folded text", "commands:\n  rules:\n    type: message_self\n    command: /rules\n    message: >\n      one\n      two\n\n      three\n", null},
         {"on one line", "commands:\n  rules: {type: message_self, command: /rules, message: 'a # b'}  # short\n", null},
         {"a list over lines", "commands:\n  rules:\n    type: message_self\n    message: hi\n    command: /rules\n    aliases: [\n      one, # first\n      two\n    ]\n", null},
         {"Vietnamese and signs beyond", "commands:\n  # \uD83C\uDF89 chào mừng\n  rules:\n    type: message_self\n    command: /rules\n    message: \"Xin chào \uD83D\uDE00 bạn\" # \uD83D\uDE00\n", null},
      };
      for (String name : List.of("rules", "last")) {
         String file = "commands:\n  first: {type: message_self, command: /first, message: x}\n" + (name.equals("rules")
            ? "  rules:\n    type: message_self\n    command: /rules\n    message: hi\n  # of the next\n  next: {type: message_self, command: /next, message: x}\n"
            : "  last:\n    type: message_self\n    command: /last\n    message: hi");
         for (String[] one : cases) {
            String typed = one[1].replace("rules", name), expected = (one[2] == null ? one[1] : one[2]).replace("rules", name);
            try (Editor it = new Editor(file, TRIGGERS)) {
               var step = it.type(COMMAND, name, typed);
               String shown = it.source(COMMAND, name).yaml();
               it.save(COMMAND);
               String now = it.file("commands");
               boolean rest = now.startsWith("commands:\n  first: {type: message_self, command: /first, message: x}\n") && (name.equals("last") || now.endsWith("\n  # of the next\n  next: {type: message_self, command: /next, message: x}\n"));
               check(step.validation().ok() && shown.equals(expected) && rest && now.contains(expected.substring("commands:\n".length()).stripTrailing()), one[0] + " (" + name + ")\n" + shown + "\n---\n" + now);
               Editor again = new Editor(now, TRIGGERS);
               check(again.source(COMMAND, name).yaml().equals(expected), "  and read again from the file\n" + again.source(COMMAND, name).yaml());
            }
         }
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         var step = it.type(COMMAND, "rules", it.source(COMMAND, "rules").yaml().replace("# said to everybody", "# told to everybody"));
         var diff = it.browser.diffOf(step.session());
         check(step.session().changed() && diff.changes().size() == 1 && diff.changes().get(0).after().contains("comments"), "a comment alone is a change that can be reviewed " + diff);
         it.save(COMMAND);
         check(it.file("commands").equals(COMMANDS.replace("# said to everybody", "# told to everybody")), "and saved");
      }
   }

   private static void mixed() throws Exception {
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         String now = it.source(COMMAND, "rules").yaml().replace("type: message_self # the simplest one", "type:   message_self # mine");
         it.type(COMMAND, "rules", now);
         it.browser.setCommandField(it.actor, COMMAND, "rules", "cooldown", "5m");
         String shown = it.source(COMMAND, "rules").yaml();
         check(shown.contains("# mine") && shown.contains("cooldown: 5m"), "a field of the form after it " + shown);
         it.save(COMMAND);
         String rest = COMMANDS.substring(COMMANDS.indexOf("\n  flat:"));
         check(it.file("commands").startsWith("# my commands\ncommands:\n\n  # said") && it.file("commands").endsWith(rest), "the rest of the file stays as it was, one-line and anchored ones too\n" + it.file("commands"));
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         it.browser.setEnabled(it.actor, COMMAND, "rules", false);
         String shown = it.source(COMMAND, "rules").yaml();
         var step = it.type(COMMAND, "rules", shown.replace("enabled: false", "enabled: true"));
         check(step.session().document().getBoolean("commands.rules.enabled") && step.session().revision() >= 2, "typed over what a form changed");
      }
   }

   /** The proxy restarts while a typed text is still a draft. */
   private static void restart() throws Exception {
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         String now = it.source(COMMAND, "rules").yaml().replace("# said to everybody who asks", "# mine").replace("command: /rules", "command:   /rules");
         it.type(COMMAND, "rules", now);
         DraftJournal journal = new DraftJournal(it.folder, it.service.sessions(), () -> true, System::currentTimeMillis, text -> { });
         journal.tick();
         it.service.sessions().find(it.actor.id()).orElseThrow();
         DraftSessionManager later = new DraftSessionManager();
         check(new DraftJournal(it.folder, later, () -> true, System::currentTimeMillis, text -> { }).restoreAll() == 1, "a change of nothing but layout is noted and comes back");
         DraftSession back = later.find(it.actor.id()).orElseThrow();
         check(back.changed() && back.typed() && back.textToSave().contains(now.substring("commands:\n".length())), "with every sign as it was typed " + back.textToSave());
      }
   }

   private static void refusals() throws Exception {
      String good = "commands:\n  rules:\n    type: message_self\n    command: /rules\n    message: hi\n";
      Object[][] cases = {
         {"nothing", "", 1, "firstLine"}, {"no wrapper", "rules:\n  type: message_self\n", 1, "firstLine"}, {"the other kind", good.replace("commands:", "triggers:"), 1, "firstLine"},
         {"the wrapper on one line", "commands: {rules: {type: message_self}}\n", 1, "firstLine"}, {"just words", "hello there", 1, "firstLine"},
         {"another name", good.replace("  rules:", "  laws:"), 2, "sameName"}, {"a second one", good + "  more:\n    type: message_self\n", 6, "onlyThis"}, {"another part of the file", good + "extra: 1\n", 6, "onlyThis"},
         {"no fields", "commands:\n  rules:\n", 2, "noFields"}, {"a text instead", "commands:\n  rules: hello\n", 2, "noFields"},
         {"a tab", good.replace("    command", "\tcommand"), 4, "tab"}, {"a colon in a text", good.replace("message: hi", "message: note: this"), 5, "colon"},
         {"an open quote", good.replace("message: hi", "message: \"hi"), 0, "quote"}, {"out of line", good.replace("    command", "   command"), 4, "indent"},
         {"a sign", good.replace("message: hi", "message: @all"), 5, "sign"}, {"a percent sign", good.replace("message: hi", "message: %player%"), 5, "sign"},
         {"a key twice", good + "    message: again\n", 6, "twice"}, {"a key twice, deeper", good + "    subcommands:\n      a: {type: x, type: y}\n", 7, "twice"},
         {"an anchor", good.replace("message: hi", "message: &a hi"), 5, "anchor"}, {"an alias", good.replace("message: hi", "message: &a hi\n    note: *a"), 5, "anchor"},
         {"two documents", good + "---\na: 1\n", 0, null}, {"a control sign", good.replace("hi", "h\u0007i"), 0, null}, {"too long", good.replace("hi", "hh ".repeat(1_100_000)), 0, "tooLong"}, {"a word without an end", good.replace("hi", "h".repeat(300_000)), 0, null},
         {"too deep", good.replace("hi", "[".repeat(200) + "]".repeat(200)), 5, "tooDeep"}, {"an unknown tag", good.replace("hi", "!mine hi"), 0, null},
      };
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         String before = it.source(COMMAND, "rules").yaml();
         for (Object[] one : cases) {
            String said = it.refusal(COMMAND, "rules", (String) one[1]);
            int line = (int) one[2];
            check(said != null && (line == 0 || said.startsWith(line + " ")) && (one[3] == null || said.contains("diag.yamlEdit." + one[3])), one[0] + ": " + said);
         }
         check(it.service.sessions().find(it.actor.id()).isEmpty() && it.source(COMMAND, "rules").yaml().equals(before), "none of them opened a draft");
         it.type(COMMAND, "rules", before.replace("be: kind", "be: brief"));
         int revision = it.service.sessions().find(it.actor.id()).orElseThrow().revision();
         String open = it.source(COMMAND, "rules").yaml();
         for (Object[] one : cases) it.refusal(COMMAND, "rules", (String) one[1]);
         check(it.source(COMMAND, "rules").yaml().equals(open) && it.service.sessions().find(it.actor.id()).orElseThrow().revision() == revision, "and none of them touched an open one");
         check(!it.source(COMMAND, "shared").editable() && it.source(COMMAND, "flat").editable(), "one with an anchor in its file cannot be typed here, one on a single line can");
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS, Set.of(EditorPermission.BROWSE))) {
         boolean refused = false;
         try {
            it.browser.editSource(it.actor, COMMAND, "rules", good, null);
         } catch (EditorService.EditorPermissionException expected) {
            refused = true;
         }
         check(refused && !it.source(COMMAND, "rules").editable(), "who may only look types nothing");
      }
   }

   /** Whatever is typed, the draft says what is wrong with it, and every view of it can still be opened. */
   private static void odd() throws Exception {
      List<String> values = List.of("5", "true", "''", "[]", "{}", "~", "[1, [2]]", "{a: {b: c}}", "[{type: 3}]", "[~]", "[{}]", "[{type: message}]", "[{type: nothing, message: x}]", "[[]]", "'x'", "[{delay: {a: 1}}]", "-1", "1e400", "2026-12-26", "[{type: message, message: [a]}]", "[{type: message, message: {a: 1}}]");
      Set<String> broken = new TreeSet<>();
      int count = 0, refused = 0;
      List<String> commandKeys = List.of("type", "command", "message", "aliases", "actions", "subcommands", "to-run", "cooldown", "enabled", "sound", "permission", "server", "made_up");
      List<String> triggerKeys = List.of("on", "actions", "conditions", "proxy_conditions", "on_failure", "on_error", "then", "from", "to", "every", "at", "days", "timezone", "scope", "cooldown", "once", "max_times", "enabled", "commands", "cancel", "made_up");
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
            String name = kind == COMMAND ? "rules" : "hello";
            for (String base : kind == COMMAND ? List.of("message_self", "sequence", "console_command", "server") : List.of("join", "schedule", "interval", "command")) {
               for (String key : kind == COMMAND ? commandKeys : triggerKeys) {
                  for (String value : values) {
                     String first = kind == COMMAND ? "type" : "on";
                     String typed = kind.directory() + ":\n  " + name + ":\n" + (key.equals(first) ? "" : "    " + first + ": " + base + "\n") + "    " + key + ": " + value + "\n";
                     count++;
                     String at = "";
                     try {
                        at = "typing";
                        String said = it.refusal(kind, name, typed);
                        if (said != null) { // an action list that is none cannot be drawn; everything else can
                           if (!said.contains("diag.actionLists.") || said.startsWith("0 ")) broken.add("refused: " + typed + said);
                           refused++;
                           continue;
                        }
                        DraftSession step = it.service.sessions().find(it.actor.id(), kind).orElse(null);
                        if (step == null) continue; // typed as it was
                        at = "diff";
                        it.browser.diffOf(step);
                        at = "preview";
                        it.browser.previewOf(step);
                        at = "detail";
                        it.browser.detail(it.actor, kind, name);
                        at = "actions";
                        it.browser.draftActionList(it.actor, kind, name);
                        at = "form";
                        if (kind == COMMAND) it.browser.draftCommandForm(it.actor, kind, name); else it.browser.draftTriggerSettings(it.actor, name);
                        at = "source";
                        if (!it.source(kind, name).yaml().equals(typed)) broken.add("shown otherwise: " + typed);
                     } catch (Throwable error) {
                        broken.add(at + ": " + base + " " + key + ": " + value + " -> " + error);
                     }
                  }
               }
            }
         }
      }
      check(broken.isEmpty(), count + " odd definitions, " + refused + " of them refused\n" + String.join("\n", broken.stream().limit(40).toList()) + "\n" + broken.size());
   }

   private static void typedOverTheWeb() throws Exception {
      try (Editor it = new Editor(COMMANDS, TRIGGERS, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         it.serve();
         JsonObject shown = it.json("GET", "/api/commands/rules/yaml", 200);
         String was = shown.get("yaml").getAsString(), stamp = shown.get("stamp").getAsString();
         JsonObject wrong = it.post("/api/commands/rules/yaml", was.replace("message: |", "message: a: |"), stamp, 422);
         check(wrong.get("line").getAsInt() == 6 && wrong.toString().contains("diag.yamlEdit.colon"), "a slip is answered with its line " + wrong);
         JsonObject taken = it.post("/api/commands/rules/yaml", was.replace("be: kind", "be: brief"), stamp, 200);
         check(taken.getAsJsonObject("validation").get("ok").getAsBoolean() && taken.getAsJsonObject("draft").get("name").getAsString().equals("rules"), "the draft and what is said about it " + taken);
         check(it.post("/api/commands/rules/yaml", was, stamp, 409).get("code").getAsString().equals("SOURCE_CHANGED"), "typed over an older text it is refused");
         JsonObject changed = it.json("GET", "/api/commands/rules/yaml", 200);
         check(changed.get("fromDraft").getAsBoolean() && !changed.get("stamp").getAsString().equals(stamp) && changed.get("yaml").getAsString().contains("be: brief"), "and the newer one is there to read");
         JsonObject odd = it.post("/api/commands/rules/yaml", "commands:\n  rules:\n    type: nothing\n", changed.get("stamp").getAsString(), 200);
         check(!odd.getAsJsonObject("validation").get("ok").getAsBoolean() && it.json("GET", "/api/commands/rules", 200) != null, "a type that is not there goes into the draft, with what is wrong " + odd);
         check(it.json("POST", "/api/commands/rules/yaml", 400) != null, "a request without a text");
         String console = "commands:\n  rules:\n    type: sequence\n    command: /rules\n    actions:\n    - {type: console_command, command: stop}\n    enabled: true\n";
         it.post("/api/commands/rules/yaml", console, null, 200);
         var session = it.service.sessions().find(it.actor.id()).orElseThrow();
         it.service.validate(it.actor, session);
         String file = it.file("commands");
         check(!it.service.save(it.actor, session, session.newConfirmation()).saved() && it.file("commands").equals(file), "a console command typed here needs its permission, as in the form");
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS, Set.of(EditorPermission.BROWSE))) {
         it.serve();
         check(it.post("/api/commands/rules/yaml", COMMANDS, null, 403) != null, "who may only look is refused");
      }
   }

   private static void words() throws Exception {
      Set<String> parts = new LinkedHashSet<>(List.of("subcommands"));
      for (String type : REGISTRIES.commands().ids()) {
         CommandSchema.form(REGISTRIES.commands(), type).fields().stream().filter(field -> !field.required() && !field.key().equals("enabled") && !field.key().equals("actions") && !field.key().equals("to-run")
            // M40e: comes and goes with the list it is about, never under More options
            && field.offer().several().isEmpty()).forEach(field -> parts.add(field.key()));
      }
      TriggerSchema schema = new TriggerSchema(REGISTRIES);
      for (String[] scene : new String[][] {{"join", null}, {"schedule", "proxy"}}) {
         Set<String> groups = new LinkedHashSet<>();
         for (TriggerSchema.FieldView view : schema.fieldViews(Set.of(scene[0]), scene[1])) {
            if (!schema.rule(TriggerSchema.Field.of(view.key()), Set.of(scene[0]), scene[1]).shown()) continue;
            if ((view.advanced() || view.group().equals(TriggerSchema.GROUP_AFTER_ACTIONS)) && groups.add(view.group())) parts.add(view.key());
         }
      }
      REGISTRIES.slots().all().stream().filter(slot -> slot.owner() == ActionSlotRegistry.Owner.TRIGGER && !slot.required()).forEach(slot -> parts.add(slot.key()));
      check(parts.containsAll(List.of("aliases", "view_permission", "message", "conditions", "proxy_conditions", "on_failure", "on_error", "then")), "the parts that can be empty " + parts);
      for (String language : List.of("en", "vi")) {
         YamlDocument words = DraftDocuments.load(Files.readString(Path.of("src/main/resources/lang/" + language + ".yml")));
         var why = words.getSection("ui.optionWhy");
         Set<String> have = new TreeSet<>(why.getRoutesAsStrings(false)), want = new TreeSet<>();
         parts.forEach(part -> want.add(part.replace('-', '_')));
         want.add("block_message"); // the words of one type alone
         check(have.equals(want), language + ": each has its line, and no line is left over " + have + " " + want);
         check(have.stream().allMatch(key -> why.getString(key).length() <= 100 && !why.getString(key).endsWith(".")), language + ": a line is short");
      }

      // M43c: the search for an action knows every kind of the plugin itself; "From other plugins" is for those of add-ons
      String pick = Files.readString(Path.of("src/main/resources/web/js/pick.js"));
      YamlDocument english = DraftDocuments.load(Files.readString(Path.of("src/main/resources/lang/en.yml"))), vietnamese = DraftDocuments.load(Files.readString(Path.of("src/main/resources/lang/vi.yml")));
      String grouped = pick.substring(pick.indexOf("var ACT_GROUPS"), pick.indexOf("function actTypeIcon"));
      Set<String> kinds = new TreeSet<>();
      for (var scope : com.bachcter.velocityconduit.actions.ActionTypeRegistry.Scope.values()) kinds.addAll(REGISTRIES.actions().types(scope));
      for (String type : kinds) {
         check(java.util.regex.Pattern.compile("[{ ]" + type + ": \"").matcher(grouped).find(), "the search shows " + type + " in a group, with an icon");
         check(english.contains("ui.pick.find." + type) && vietnamese.contains("ui.pick.find." + type), "and has words to look for " + type + " in both languages");
      }
   }

   // ---- helpers ------------------------------------------------------------------------------------------------------------

   private static boolean same(String yaml, String wrapper, String name, String file) throws Exception {
      YamlDocument whole = DraftDocuments.load(file), alone = DraftDocuments.load(yaml);
      var one = alone.getSection(wrapper);
      var expected = whole.isSection(wrapper) ? whole.getSection(wrapper) : whole;
      if (one == null || one.getSection(name) == null) return false;
      return alone.getKeys().size() == 1 && one.getKeys().size() == 1 && plain(one.getSection(name)).equals(plain(expected.getSection(name)));
   }

   private static String plain(dev.dejvokep.boostedyaml.block.implementation.Section section) {
      return section.getStringRouteMappedValues(true).entrySet().stream().filter(entry -> !(entry.getValue() instanceof dev.dejvokep.boostedyaml.block.implementation.Section)).toList().toString();
   }

   private static boolean refused(Editor it, String name) throws Exception {
      try {
         it.source(DraftTarget.Kind.COMMAND, name);
         return false;
      } catch (EditorBrowser.EditorOperationException expected) {
         return true;
      }
   }

   private static final class Person implements EditorActor {
      private final UUID id = UUID.randomUUID();
      private volatile Set<String> permissions;

      Person(Set<String> permissions) {
         this.permissions = permissions;
      }

      @Override
      public UUID id() {
         return this.id;
      }

      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   /** One file of commands and one of triggers in a folder of their own, with the editor on top. */
   private static final class Editor implements AutoCloseable {
      final Path folder;
      final EditorService service;
      final EditorBrowser browser;
      final Person actor;
      private final HttpClient client = HttpClient.newHttpClient();
      private WebServer server;
      private String cookie;
      private String token;

      Editor(String commands, String triggers) throws Exception {
         this(commands, triggers, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
      }

      Editor(String commands, String triggers, Set<String> permissions) throws Exception {
         this.folder = Files.createTempDirectory(directory, "one");
         for (String kind : List.of("commands", "triggers")) {
            Files.createDirectories(this.folder.resolve(kind));
            Files.writeString(this.folder.resolve(kind + "/mine.yml"), kind.equals("commands") ? commands : triggers);
         }
         YamlDocument first = DraftDocuments.read(this.folder.resolve("commands/mine.yml")), second = DraftDocuments.read(this.folder.resolve("triggers/mine.yml"));
         ConfigManager.Source one = new ConfigManager.Source("commands/mine.yml", first.getSection("commands"));
         ConfigManager.Source two = new ConfigManager.Source("triggers/mine.yml", second.isSection("triggers") ? second.getSection("triggers") : second);
         DraftValidator.Context context = new DraftValidator.Context(List.of(one), List.of(two), ChainSettings.DEFAULTS, REGISTRIES);
         this.service = new EditorService(this.folder, () -> context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         this.browser = new EditorBrowser(this.service, () -> new DefinitionCatalog(context.commandSources(), context.triggerSources(), this.service.sources()));
         this.actor = new Person(permissions);
      }

      EditorBrowser.Source source(DraftTarget.Kind kind, String name) throws Exception {
         return this.browser.source(this.actor, kind, name);
      }

      void serve() throws Exception {
         WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
         WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 900_000L);
         this.server = new WebServer(this.browser, sessions, id -> this.actor, () -> config, message -> { }, message -> { }, System::currentTimeMillis);
         if (!this.server.start()) throw new IllegalStateException("the web server did not start");
         HttpRequest redeem = HttpRequest.newBuilder(this.uri("/api/session/redeem")).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + sessions.startPairing(this.actor.id()) + "\"}")).build();
         HttpResponse<String> signedIn = this.client.send(redeem, HttpResponse.BodyHandlers.ofString());
         this.cookie = signedIn.headers().firstValue("set-cookie").orElse("").split(";")[0];
         this.token = JsonParser.parseString(signedIn.body()).getAsJsonObject().get("csrfToken").getAsString();
      }

      String file(String kind) throws Exception {
         return Files.readString(this.folder.resolve(kind + "/mine.yml"));
      }

      EditorBrowser.Operation type(DraftTarget.Kind kind, String name, String text) throws Exception {
         return this.browser.editSource(this.actor, kind, name, text, this.source(kind, name).stamp());
      }

      /** The line and the message of the refusal, null when it was taken. */
      String refusal(DraftTarget.Kind kind, String name, String text) throws Exception {
         try {
            this.type(kind, name, text);
            return null;
         } catch (EditorBrowser.EditorOperationException refused) {
            return EditorBrowser.refusedLine(refused) + " " + refused.text().toJson();
         }
      }

      void save(DraftTarget.Kind kind) throws Exception {
         DraftSession session = this.service.sessions().find(this.actor.id(), kind).orElseThrow();
         this.service.validate(this.actor, session);
         var written = this.service.save(this.actor, session, session.newConfirmation());
         if (!written.saved()) throw new IllegalStateException("not saved: " + written.error() + " " + this.service.validate(this.actor, session).problems().entries());
      }

      JsonObject post(String path, String yaml, String stamp, int status) throws Exception {
         JsonObject body = new JsonObject();
         body.addProperty("yaml", yaml);
         if (stamp != null) body.addProperty("stamp", stamp);
         HttpRequest.Builder request = HttpRequest.newBuilder(this.uri(path)).header("Cookie", this.cookie).header("X-CSRF-Token", this.token).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString()));
         HttpResponse<String> answer = this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
         if (answer.statusCode() != status) throw new IllegalStateException("POST " + path + " " + answer.statusCode() + " " + answer.body());
         return JsonParser.parseString(answer.body()).getAsJsonObject();
      }

      private URI uri(String path) {
         return URI.create("http://127.0.0.1:" + this.server.port() + path);
      }

      HttpResponse<String> send(String method, String path) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(this.uri(path)).header("Cookie", this.cookie).header("X-CSRF-Token", this.token).header("Content-Type", "application/json")
            .method(method, method.equals("GET") ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString("{}"));
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      JsonObject json(String method, String path, int status) throws Exception {
         HttpResponse<String> answer = this.send(method, path);
         if (answer.statusCode() != status) throw new IllegalStateException(method + " " + path + " " + answer.statusCode() + " " + answer.body());
         return JsonParser.parseString(answer.body()).getAsJsonObject();
      }

      @Override
      public void close() {
         if (this.server != null) this.server.stop();
      }
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable error) {
         error.printStackTrace(System.out);
         failed++;
         System.out.println("  FAIL stopped by " + error);
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok   " : "  FAIL ") + name.lines().findFirst().orElse(""));
      if (!ok) System.out.println(name);
      if (ok) passed++; else failed++;
   }
}
