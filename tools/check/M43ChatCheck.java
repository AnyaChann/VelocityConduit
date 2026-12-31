import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ShowPlan;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.LiveFacts;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M43d, actions inside actions where no page draws them: the editor in chat and console (its path to a list inside an
 * action, the buttons of a branch, the conditions and weights one types), and the plan of Show me, in which one branch is
 * played and another can be chosen.
 */
public class M43ChatCheck {
   private static final String FILE = """
      triggers:
        greet:
          on: join
          actions:
          - type: message
            message: hello
          - type: choose
            branches:
            - if:
              - permission: network.staff
              actions:
              - type: message
                message: staff
              - type: random
                branches:
                - weight: 3
                  actions:
                  - {type: message, message: often}
                - actions:
                  - {type: message, message: seldom}
            - if:
              - server: lobby
              actions:
              - {type: message, message: in the lobby}
            else:
            - {type: message, message: somewhere}
          - type: repeat
            times: 3
            actions:
            - {type: message, message: "turn %turn%"}
      """;
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      section("the list inside an action", M43ChatCheck::lists);
      section("changing the branches", M43ChatCheck::branches);
      section("changing what is in them", M43ChatCheck::inside);
      section("what the console reads", M43ChatCheck::console);
      section("Show me: which branch is played", M43ChatCheck::shown);
      System.out.println("\nM43ChatCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- chat

   private static void lists() throws Exception {
      Env env = new Env();
      Reader admin = new Reader();
      env.run(admin, "action show trigger.actions greet 1");
      String said = admin.plain();
      check(said.contains("Branch 1: ") && said.contains("network.staff") && said.contains("Branch 2: ") && said.contains("lobby") && said.contains("When none of them holds"),
         "an action shows its branches, each with what has to hold " + said);
      List<String> open = admin.clicks("run_command", " actions ");
      check(open.contains("/velocityconduit editor actions trigger.actions.2.branches.1.actions greet") && open.contains("/velocityconduit editor actions trigger.actions.2.else greet"),
         "and a button for each of its lists " + open);
      check(admin.clicks("run_command", " up 1").isEmpty() && admin.clicks("run_command", " down 1").size() == 1 && admin.clicks("run_command", " down 2").isEmpty(), "the first cannot go up and the last not down");

      String into = open.stream().filter(one -> one.contains("branches.1")).findFirst().orElse("");
      admin.clear();
      env.run(admin, into.substring("/velocityconduit editor ".length()));
      check(admin.plain().contains("staff") && !admin.plain().contains("somewhere"), "the button opens that list alone " + admin.plain());

      admin.clear();
      env.run(admin, "action show trigger.actions.2.branches.1.actions greet 1");
      check(admin.plain().contains("weight 3") && admin.plain().contains("weight 1"), "a branch by chance says its weight, also inside another " + admin.plain());
      check(admin.clicks("run_command", " actions ").contains("/velocityconduit editor actions trigger.actions.2.branches.1.actions.2.branches.2.actions greet"), "and the way goes on into it " + admin.clicks("run_command", " actions "));
      admin.clear();
      env.run(admin, "actions trigger.actions.2.branches.9.actions greet");
      check(!admin.plain().isBlank() && !admin.plain().contains("Exception"), "a branch that is not there is said " + admin.plain());
   }

   private static void branches() throws Exception {
      Env env = new Env();
      Reader admin = new Reader();
      String at = "action branch trigger.actions greet 1 ";
      env.run(admin, at + "add");
      check(env.count("$.actions.2.branches") == 3, "add: one more branch " + env.draft());
      env.run(admin, at + "if 3 server: survival, permission: network.vip");
      check(String.valueOf(env.at("$.actions.2.branches.3.if")).equals("[{server=survival}, {permission=network.vip}]"), "if: several conditions with commas between them " + env.at("$.actions.2.branches.3.if"));
      env.run(admin, at + "up 3");
      check(String.valueOf(env.at("$.actions.2.branches.2.if")).contains("survival") && String.valueOf(env.at("$.actions.2.branches.3.if")).contains("lobby"), "up: it changes places");
      env.run(admin, at + "copy 1");
      check(env.count("$.actions.2.branches") == 4 && String.valueOf(env.at("$.actions.2.branches.2.if")).equals(String.valueOf(env.at("$.actions.2.branches.1.if"))), "copy: the same beside it");
      env.run(admin, at + "delete 2");
      env.run(admin, at + "delete 2");
      check(env.count("$.actions.2.branches") == 2 && String.valueOf(env.at("$.actions.2.branches.2.if")).contains("lobby"), "delete: the others move up");
      env.run(admin, "action branch trigger.actions.2.branches.1.actions greet 1 weight 2 5");
      check("5".equals(String.valueOf(env.at("$.actions.2.branches.1.actions.2.branches.2.weight"))), "weight: of a branch inside a branch " + env.at("$.actions.2.branches.1.actions.2.branches.2"));

      String before = env.draft();
      for (String wrong : List.of("", "up", "delete 9", "weight 1 many", "if 1 nosuch: thing", "sideways 1")) {
         admin.clear();
         env.run(admin, (at + wrong).trim());
         check((wrong.isEmpty() || !admin.plain().isBlank()) && !admin.plain().contains("Exception"), "'" + wrong + "': an answer, no break");
      }
      check(env.draft().equals(before) || env.draft().contains("nosuch") || env.draft().contains("many"), "a line that makes no sense changes nothing else");
   }

   private static void inside() throws Exception {
      Env env = new Env();
      Reader admin = new Reader();
      env.run(admin, "action add trigger.actions.2.else greet sound sound=\"ui.toast.in\"");
      check(env.count("$.actions.2.else") == 2 && "ui.toast.in".equals(String.valueOf(env.at("$.actions.2.else.2.sound"))), "an action is added inside " + admin.plain());
      env.run(admin, "action move trigger.actions.2.else greet 1 up");
      check("sound".equals(String.valueOf(env.at("$.actions.2.else.1.type"))), "and moved there");
      env.run(admin, "action edit trigger.actions.2.else greet 0 if=\"server: lobby\" to=\"everyone\"");
      check(String.valueOf(env.at("$.actions.2.else.1.if")).equals("[{server=lobby}]") && "everyone".equals(env.at("$.actions.2.else.1.to")), "if and to are typed like any other field " + env.at("$.actions.2.else.1") + admin.plain());
      env.run(admin, "action delete trigger.actions.2.else greet 0");
      check(env.count("$.actions.2.else") == 1 && "message".equals(String.valueOf(env.at("$.actions.2.else.1.type"))), "and deleted");
      env.run(admin, "action add trigger.actions.3.actions greet stop what=turn");
      check(env.count("$.actions.3.actions") == 2, "a repeat takes a stop for its turn " + admin.plain());
   }

   private static void console() throws Exception {
      Env env = new Env();
      Reader console = new Console();
      env.run(console, "action show trigger.actions greet 1");
      check(console.plain().contains("velocityconduit editor actions trigger.actions.2.branches.1.actions greet") && console.clicks("run_command", "").isEmpty(), "a console, which has no buttons, reads what to type " + console.plain());
      console.clear();
      env.run(console, "actions trigger.actions.2.branches.2.actions greet");
      check(console.plain().contains("in the lobby"), "and the list it leads to");
   }

   // ---------------------------------------------------------------- Show me

   private static void shown() throws Exception {
      ShowPlan plan = plan(Map.of());
      check(texts(plan).equals(List.of("hello", "staff", "often", "turn %turn%", "turn %turn%", "turn %turn%")), "the first branch, the likeliest one, and every turn " + texts(plan));
      check(plan.choices().stream().map(one -> one.at() + " " + one.type() + " " + one.taken()).toList().equals(List.of("2 choose 0", "2.branches.1.actions.2 random 0")), "which one is played, and where each stands " + plan.choices());
      ShowPlan.Choice choose = plan.choices().get(0);
      check(choose.branches().stream().map(ShowPlan.Branch::key).toList().equals(List.of("branches", "branches", "else")) && choose.branches().get(1).conditions().toString().contains("lobby") && choose.branches().get(2).conditions() == null,
         "what one can choose from, with its conditions " + choose.branches());
      check("3".equals(plan.choices().get(1).branches().get(0).weight()), "or its weight " + plan.choices().get(1).branches());
      check(plan.steps().get(3).values().get("turn").equals("1") && plan.steps().get(5).values().get("turns_left").equals("0"), "each turn knows its number " + plan.steps().get(5).values());
      check(texts(plan(Map.of("2", 1))).get(1).equals("in the lobby") && plan(Map.of("2", 1)).choices().size() == 1, "another branch, chosen: what stood in the first is gone");
      check(texts(plan(Map.of("2", 2))).get(1).equals("somewhere"), "else can be chosen too");
      check(texts(plan(Map.of("2.branches.1.actions.2", 1))).get(2).equals("seldom"), "a branch inside a branch");
      check(texts(plan(Map.of("2", 77, "nothing", 1))).get(1).equals("staff"), "a choice that is not there plays the usual one");
   }

   private static List<String> texts(ShowPlan plan) {
      return plan.steps().stream().map(one -> one.fields().get("message")).toList();
   }

   private static ShowPlan plan(Map<String, Integer> taken) throws Exception {
      String text = FILE.substring(FILE.indexOf('\n') + 1).replaceAll("(?m)^  ", "");
      YamlDocument document = DraftDocuments.load(text);
      DraftValidator.Context context = new DraftValidator.Context(List.of(), List.of(new ConfigManager.Source("triggers/greet.yml", document)), ChainSettings.DEFAULTS);
      return ShowPlan.of(context, new DraftTarget(DraftTarget.Kind.TRIGGER, "greet", Path.of("triggers/greet.yml")), document, text, "", taken, item -> {
         Map<String, String> fields = new LinkedHashMap<>();
         item.forEach((key, value) -> fields.put(key, String.valueOf(value)));
         return new ShowPlan.Written("", fields);
      });
   }

   // ---------------------------------------------------------------- helpers

   private static final class Env {
      private final EditorService service;
      private final CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();

      Env() throws Exception {
         Path dir = Files.createTempDirectory("vc-chat-");
         Files.createDirectories(dir.resolve("commands"));
         Files.writeString(Files.createDirectories(dir.resolve("triggers")).resolve("greet.yml"), FILE, StandardCharsets.UTF_8);
         YamlDocument document = DraftDocuments.load(FILE);
         DraftValidator.Context context = new DraftValidator.Context(List.of(), List.of(new ConfigManager.Source("triggers/greet.yml", document.getSection("triggers"))), ChainSettings.DEFAULTS);
         this.service = new EditorService(dir, () -> context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         Supplier<DefinitionCatalog> catalog = () -> new DefinitionCatalog(context.commandSources(), context.triggerSources(), this.service.sources());
         this.dispatcher.register(LiteralArgumentBuilder.<CommandSource>literal("velocityconduit").then(new EditorCommand(new EditorBrowser(this.service, catalog), null).withLiveFacts(LiveFacts.NONE).build()));
      }

      void run(CommandSource source, String line) {
         try {
            this.dispatcher.execute("velocityconduit editor " + line, source);
         } catch (com.mojang.brigadier.exceptions.CommandSyntaxException unfinished) {
            // the game says that itself
         }
      }

      /** The draft as it stands now. */
      String draft() throws Exception {
         return this.service.sessions().find(new java.util.UUID(0L, 0L)).orElseThrow().document().dump();
      }

      /** What stands at a place such as {@code $.actions.2.branches.1.if}; numbers count from 1. */
      Object at(String place) throws Exception {
         Object now = new LinkedHashMap<>(DraftDocuments.load(this.draft()).getSection("triggers.greet").getStringRouteMappedValues(false));
         for (String key : place.substring(2).split("\\.")) {
            if (now instanceof dev.dejvokep.boostedyaml.block.implementation.Section section) now = section.getStringRouteMappedValues(false);
            now = now instanceof List<?> list ? (Integer.parseInt(key) <= list.size() ? list.get(Integer.parseInt(key) - 1) : null) : now instanceof Map<?, ?> map ? map.get(key) : null;
         }
         return now;
      }

      int count(String place) throws Exception {
         return this.at(place) instanceof List<?> list ? list.size() : 0;
      }
   }

   private static class Reader implements CommandSource {
      final List<Component> messages = new ArrayList<>();

      @Override
      public Tristate getPermissionValue(String permission) {
         return Tristate.TRUE;
      }

      @Override
      public void sendMessage(Component message) {
         this.messages.add(message);
      }

      void clear() {
         this.messages.clear();
      }

      String plain() {
         return String.join("\n", this.messages.stream().map(PlainTextComponentSerializer.plainText()::serialize).toList());
      }

      /** What its buttons do that have this word in it. */
      List<String> clicks(String action, String with) {
         List<String> all = new ArrayList<>();
         this.messages.forEach(one -> collect(one, action, all));
         return all.stream().filter(one -> (one + " ").contains(with)).toList();
      }

      private static void collect(Component component, String action, List<String> all) {
         ClickEvent click = component.clickEvent();
         if (click != null && Clicks.is(click, action)) all.add(Clicks.value(click));
         component.children().forEach(child -> collect(child, action, all));
      }
   }

   private static final class Console extends Reader implements ConsoleCommandSource {
   }

   private interface Part {
      void run() throws Exception;
   }

   private static void section(String name, Part part) throws Exception {
      System.out.println("-- " + name);
      part.run();
   }

   private static void check(boolean ok, String what) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + (what.length() > 100 ? what.substring(0, 100) : what));
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }
}
