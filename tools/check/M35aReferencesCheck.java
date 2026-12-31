import com.bachcter.velocityconduit.commands.AuthCommand;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.commands.HistoryCommand;
import com.bachcter.velocityconduit.commands.IntegrationsCommand;
import com.bachcter.velocityconduit.commands.StateCommand;
import com.bachcter.velocityconduit.commands.WebCommand;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.velocitypowered.api.command.CommandSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M35a: the Wiki and the plugin's messages name only commands and settings that exist. Every /vc or /velocityconduit
 * command written in code formatting in the Wiki, the README or the configuration reference must be a path of the real
 * command tree, and every config.yaml setting they or a message name must be a setting of the bundled config.yaml (or an
 * integration's switch).
 */
public class M35aReferencesCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String name) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }

   /** The /velocityconduit tree, built from the same subcommand classes the plugin registers (their services unused). */
   @SuppressWarnings("unchecked") // the null services are never called: only the tree's shape is read
   private static CommandNode<CommandSource> tree() {
      LiteralArgumentBuilder<CommandSource> root = LiteralArgumentBuilder.<CommandSource>literal("velocityconduit");
      for (String plain : List.of("info", "commands", "reload", "triggers", "help")) {
         root.then(LiteralArgumentBuilder.<CommandSource>literal(plain).executes(c -> 1));
      }
      LiteralArgumentBuilder<CommandSource> debug = LiteralArgumentBuilder.<CommandSource>literal("debug");
      LiteralArgumentBuilder<CommandSource> on = LiteralArgumentBuilder.<CommandSource>literal("on").executes(c -> 1);
      for (String target : List.of("player", "trigger", "command")) {
         on.then(LiteralArgumentBuilder.<CommandSource>literal(target).then(
            com.mojang.brigadier.builder.RequiredArgumentBuilder.<CommandSource, String>argument("name",
               com.mojang.brigadier.arguments.StringArgumentType.word()).executes(c -> 1)));
      }
      debug.then(on).then(LiteralArgumentBuilder.<CommandSource>literal("off").executes(c -> 1));
      root.then(debug);
      root.then(new IntegrationsCommand(null, List::of, () -> null).build());
      root.then(new com.bachcter.velocityconduit.commands.CheckCommand(() -> null, List::of, null).build());
      root.then(new com.bachcter.velocityconduit.commands.LoadCommand(() -> null).build());
      root.then(new StateCommand(null, null, List::of).build());
      root.then(new HistoryCommand(null, null, null, List::of).build());
      root.then(new AuthCommand(null, null).build());
      try {
         java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("m35a-refs");
         com.bachcter.velocityconduit.editor.EditorService service = new com.bachcter.velocityconduit.editor.EditorService(dir, () -> null, () -> null);
         root.then(new EditorCommand(new com.bachcter.velocityconduit.editor.EditorBrowser(service, () -> null), null).build());
      } catch (java.io.IOException e) {
         throw new java.io.UncheckedIOException(e);
      }
      root.then(new WebCommand(null).build());
      root.then(new WebCommand(null).buildLegacy());
      return root.build();
   }

   /** Why a written command is not a path of the tree, or null when it is. */
   static String resolve(CommandNode<CommandSource> root, List<String> words) {
      CommandNode<CommandSource> node = root;
      for (String word : words) {
         if (word.startsWith("<") || word.startsWith("[") || word.startsWith("{") || word.startsWith("%") || word.equals("\u2026") || word.equals("...")) {
            return null; // a placeholder: what follows is an argument
         }
         if (word.contains("|")) {
            // alternatives, such as definition|file|chain|all: each must be a subcommand here (or the node takes a word,
            // such as weditor mode relay|local); the path ends with them
            if (node.getChildren().stream().anyMatch(c -> !(c instanceof LiteralCommandNode<CommandSource>))) {
               return null;
            }
            for (String alternative : word.split("\\|")) {
               if (!(node.getChild(alternative) instanceof LiteralCommandNode<CommandSource>)) {
                  return "'" + alternative + "' is not a subcommand of '" + node.getName() + "'";
               }
            }
            return null;
         }
         CommandNode<CommandSource> child = node.getChild(word);
         if (child instanceof LiteralCommandNode<CommandSource>) {
            node = child;
            continue;
         }
         boolean takesArgument = node.getChildren().stream().anyMatch(c -> !(c instanceof LiteralCommandNode<CommandSource>));
         if (takesArgument) {
            return null; // a name, a code or a number the node accepts
         }
         return "'" + word + "' is not a subcommand of '" + node.getName() + "'";
      }
      return null;
   }

   /** Every setting path of the bundled config.yaml (dotted), read by indentation. */
   static Set<String> settings(String yaml) {
      Set<String> out = new TreeSet<>();
      Deque<int[]> indents = new ArrayDeque<>();
      Deque<String> names = new ArrayDeque<>();
      Pattern key = Pattern.compile("^( *)([a-z][a-z0-9-]*):(.*)$");
      for (String line : yaml.split("\\R")) {
         Matcher m = key.matcher(line);
         if (!m.matches()) {
            continue;
         }
         int indent = m.group(1).length();
         while (!indents.isEmpty() && indents.peek()[0] >= indent) {
            indents.pop();
            names.pop();
         }
         indents.push(new int[] {indent});
         names.push(m.group(2));
         List<String> path = new ArrayList<>(names);
         java.util.Collections.reverse(path);
         out.add(String.join(".", path));
      }
      return out;
   }

   public static void main(String[] args) throws Exception {
      CommandNode<CommandSource> root = tree();
      Set<String> top = new TreeSet<>();
      root.getChildren().forEach(c -> top.add(c.getName()));
      check(top.containsAll(List.of("weditor", "editor", "integrations", "state", "history", "auth", "debug", "reload")),
         "the command tree is built from the plugin's own subcommand classes " + top);

      // the tree here lists the same root subcommands as the plugin's registration
      String main = Files.readString(Path.of("src/main/java/com/bachcter/velocityconduit/VelocityConduit.java"), StandardCharsets.UTF_8);
      Matcher literal = Pattern.compile("literal(?:ArgumentBuilder)?\\(\"([a-z]+)\"\\)").matcher(main.substring(main.indexOf("literalArgumentBuilder(\"velocityconduit\")")));
      Set<String> registeredPlain = new TreeSet<>();
      while (literal.find()) {
         registeredPlain.add(literal.group(1));
      }
      registeredPlain.removeAll(Set.of("velocityconduit", "on", "off", "player", "trigger", "command"));
      check(top.containsAll(registeredPlain), "every subcommand the plugin registers by name is in the tree " + registeredPlain);

      Set<String> settings = settings(Files.readString(Path.of("src/main/resources/config.yaml"), StandardCharsets.UTF_8));
      Matcher ids = Pattern.compile("(?:ID = |new LoginPluginIntegration\\()\"([a-z]+)\"").matcher(String.join("\n",
         Files.readAllLines(Path.of("src/main/java/com/bachcter/velocityconduit/integration/LoginPluginIntegration.java")))
         + readAll(Path.of("src/main/java/com/bachcter/velocityconduit/integration")));
      while (ids.find()) {
         settings.add("integrations." + ids.group(1));
      }
      check(settings.contains("editor.web.relay.url") && settings.contains("integrations.luckperms"),
         "the settings are read from config.yaml, with each integration's switch (" + settings.size() + ")");

      // where commands and settings are written
      Map<String, String> pages = new LinkedHashMap<>();
      try (Stream<Path> wiki = Files.walk(Path.of("docs/wiki"))) {
         for (Path page : wiki.filter(p -> p.toString().endsWith(".md")).sorted().toList()) {
            pages.put(page.toString().replace('\\', '/'), Files.readString(page, StandardCharsets.UTF_8));
         }
      }
      for (String doc : List.of("README.md", "docs/CONFIGURATION_REFERENCE.md", "docs/modrinth/DESCRIPTION.md")) {
         pages.put(doc, Files.readString(Path.of(doc), StandardCharsets.UTF_8));
      }

      Pattern code = Pattern.compile("`(/(?:vc|velocityconduit)(?: [^`]*)?)`");
      Pattern setting = Pattern.compile("(?<![\\w.%{/-])((?:language|state|chain|integrations|editor)\\.[a-z][a-z0-9_-]*(?:\\.[a-z][a-z0-9_-]*)*)(?!\\.(?:json|ya?ml))");
      List<String> wrongCommands = new ArrayList<>();
      List<String> wrongSettings = new ArrayList<>();
      int commands = 0;
      int named = 0;
      for (Map.Entry<String, String> page : pages.entrySet()) {
         Matcher m = code.matcher(page.getValue());
         while (m.find()) {
            commands++;
            List<String> words = new ArrayList<>(List.of(m.group(1).trim().split("\\s+")));
            words.remove(0);
            // M43d: typed on the console of a server behind, whose half of the plugin has this one command
            String why = words.equals(List.of("pair")) ? null : resolve(root, words);
            if (why != null) {
               wrongCommands.add(page.getKey() + ": `" + m.group(1) + "`: " + why);
            }
         }
         named += settingsIn(page.getKey(), page.getValue(), setting, settings, wrongSettings, true);
      }

      for (String lang : List.of("en", "vi")) {
         Path file = Path.of("src/main/resources/lang/" + lang + ".yml");
         named += settingsIn(file.toString().replace('\\', '/'), Files.readString(file, StandardCharsets.UTF_8), setting, settings, wrongSettings, false);
      }

      check(commands > 50, "the commands written in code formatting are read (" + commands + ")");
      wrongCommands.forEach(line -> System.out.println("  wrong command: " + line));
      check(wrongCommands.isEmpty(), "every written command is a path of the command tree (" + wrongCommands.size() + " not)");
      check(named > 50, "the settings named in the Wiki, the documents and the messages are read (" + named + ")");
      wrongSettings.forEach(line -> System.out.println("  wrong setting: " + line));
      check(wrongSettings.isEmpty(), "every named setting is in config.yaml (" + wrongSettings.size() + " not)");

      // the rule itself
      check(resolve(root, List.of("weditor", "stop")) == null, "a real path resolves");
      check(resolve(root, List.of("weditor", "stopp")) != null, "a misspelt subcommand does not");
      check(resolve(root, List.of("debug", "on", "player", "Steve")) == null, "a name where a node takes one is accepted");
      check(resolve(root, List.of("editor", "export", "definition|nothing")) != null, "an alternative that is no subcommand is refused");

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static String readAll(Path dir) throws Exception {
      StringBuilder out = new StringBuilder();
      try (Stream<Path> files = Files.list(dir)) {
         for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
            out.append(Files.readString(file, StandardCharsets.UTF_8)).append('\n');
         }
      }
      return out.toString();
   }

   private static int settingsIn(String where, String text, Pattern setting, Set<String> settings, List<String> wrong, boolean markdown) {
      int found = 0;
      Matcher m = setting.matcher(text);
      while (m.find()) {
         String name = m.group(1).replaceAll("[.-]+$", "");
         if (name.matches(".*\\.(json|ya?ml|corrupt|db)$") || name.startsWith("state.json") || name.startsWith("state.db")) {
            continue; // a file name (state.json, state.db.corrupt-...), not a setting
         }
         if (name.equals("integrations.quests_plus")) {
            continue; // the documented example of another plugin's integration (docs/API.md's quests-plus), not a bundled setting
         }
         // a message key such as editor.web.title or a Java name is not a setting: a setting's first part is followed by a real child
         String first = name.substring(0, name.indexOf('.'));
         String second = name.split("\\.")[1];
         if (!settings.contains(first + "." + second) && !markdown) {
            continue;
         }
         found++;
         if (!settings.contains(name) && settings.stream().noneMatch(s -> s.startsWith(name + "."))) {
            wrong.add(where + ": " + name);
         }
      }
      return found;
   }
}
