import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.AnimationAction;
import com.bachcter.velocityconduit.animation.LineSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.PresetFile;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.commands.SequenceCommand;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M38a checks: what a fresh install gets. A handful of examples of what only this plugin does: commands that are switched
 * on and seen by nobody but who types them, and triggers that are switched off. Each of them loads without a warning when
 * it is switched on, and so does the one in the comments of the commands file. M41: /showcase is a little show, one
 * animation at every place a text can have. Nothing that ships switched on can reach another player;
 * every command type, action type and core event is in a default file, a bundled preset or the Wiki's worked examples, or is
 * listed here with the reason why not; no preset suggests a name the default files already use; config.yaml has the switch
 * of every integration.
 */
public final class M38aDefaultsCheck {
   private static int passed;
   private static int failed;

   /** What the default files, the presets and the Wiki's worked examples do not show, and why. New vocabulary goes into one of them, or here. */
   private static final Map<String, String> NOT_SHOWN = new TreeMap<>(Map.ofEntries(
      Map.entry("event brand_received", "for finding out about clients; there is nothing to show the player"),
      Map.entry("event locale_change", "for servers with their own translations"),
      Map.entry("event proxy_reload", "fires on Velocity's own reload, which few networks use"),
      Map.entry("event proxy_shutdown", "players are already leaving; it needs a command of another plugin to be useful")
   ));

   /** Command types and actions that only the player who sets them off notices. */
   private static final Set<String> SELF_ONLY = Set.of("message_self", "server", "sequence", "list", "set_var", "delay", "message", "title", "actionbar", "bossbar", "sound", "animation", "repeat", "random",
      "menu", "close_menu", "dialog", "sidebar", "clear_sidebar", "book", "player_command");

   private static final Set<String> USED = new TreeSet<>();

   public static void main(String[] args) throws Exception {
      Section commands = document("/default-commands.yaml").getSection("commands");
      Section triggers = document("/default-triggers.yaml").getSection("triggers");
      Set<String> commandNames = names(commands);
      Set<String> triggerNames = names(triggers);

      System.out.println("-- the default files");
      check(commandNames.equals(Set.of("menu", "handbook", "feedback", "panel", "showcase", "train", "liftoff", "fortune", "chest", "network", "note", "online", "callstaff", "celebrate")) && triggerNames.size() == 15, "a new server has fourteen commands and fifteen triggers to look at " + commandNames + " " + triggerNames);
      check(enabled(commands).size() == 12 && !enabled(commands).contains("celebrate") && !enabled(commands).contains("callstaff") && enabled(triggers).isEmpty(), "the commands for who types them are switched on, the ones that reach others and the triggers are not " + enabled(commands) + " " + enabled(triggers));
      List<String> reaching = new ArrayList<>();
      for (String name : enabled(commands)) {
         Map<String, Object> body = plain(commands.getSection(name));
         Set<String> inside = new TreeSet<>();
         collect(body, "type", inside);
         Set<String> runs = new TreeSet<>(), where = new TreeSet<>();
         if (inside.contains("player_command")) { // only those of this file, on the proxy: what a menu opens
            collect(body, "command", runs);
            collect(body, "runs-on", where);
            runs.removeIf(run -> run.startsWith("/") || commandNames.contains(run));
            runs.forEach(run -> inside.add("runs " + run));
            where.stream().filter(place -> !place.equals("velocity")).forEach(inside::add);
         }
         inside.removeAll(SELF_ONLY);
         collect(body, "to", inside); // an animation is for the player alone unless it says something else
         inside.removeIf(end -> end.matches("\\d+")); // the end of a range
         if (!inside.isEmpty()) reaching.add(name + " " + inside);
      }
      check(reaching.isEmpty(), "nothing that is switched on can reach another player, run a command or change anything " + reaching);
      example("lobby");
      switchedOn("commands");
      switchedOn("triggers");
      show(commands);

      System.out.println("-- everything is shown somewhere");
      RegistrySet registries = RegistrySet.builtIns().build();
      gather(DraftTarget.Kind.COMMAND, plain(commands));
      gather(DraftTarget.Kind.TRIGGER, plain(triggers));
      int presets = 0;
      List<String> clashes = new ArrayList<>();
      for (Object ids : plain(document("/presets/index.yml")).values()) {
         for (Object id : (Collection<?>) ids) {
            PresetFile file = PresetFile.read(bytes("/presets/" + id + ".yml"), id + ".yml");
            presets++;
            for (PresetFile.Input input : file.inputs()) {
               if (input.type() == PresetFile.InputType.CHOICE) input.options().forEach(option -> USED.add("event " + option.value()));
            }
            String named = file.base(file.answers(Map.of())), base = !named.isEmpty() ? named : file.parts().size() == 1 ? file.parts().get(0).part() : String.valueOf(id);
            for (PresetFile.Filled filled : file.fill(Map.of(), base)) {
               gather(filled.kind(), Map.of(filled.name(), filled.body()));
               if ((filled.kind() == DraftTarget.Kind.COMMAND ? commandNames : triggerNames).contains(filled.name().toLowerCase(Locale.ROOT))) clashes.add(id + " makes " + filled.name());
            }
         }
      }
      check(presets >= 22 && clashes.isEmpty(), "none of the " + presets + " presets suggests a name the default files use " + clashes);

      Matcher blocks = Pattern.compile("```yaml\\R(.*?)```", Pattern.DOTALL).matcher(Files.readString(Path.of("docs/wiki/en/examples.md"), StandardCharsets.UTF_8));
      while (blocks.find()) {
         YamlDocument example = DraftDocuments.load(blocks.group(1));
         if (example.contains("commands")) gather(DraftTarget.Kind.COMMAND, plain(example.getSection("commands")));
         if (example.contains("triggers")) gather(DraftTarget.Kind.TRIGGER, plain(example.getSection("triggers")));
      }

      Set<String> wanted = new TreeSet<>();
      registries.commands().ids().forEach(id -> wanted.add("command " + id));
      for (ActionTypeRegistry.Scope scope : ActionTypeRegistry.Scope.values()) registries.actions().types(scope).forEach(id -> wanted.add("action " + id));
      TriggerEventRegistry.builder().addCore().build().ids().forEach(id -> wanted.add("event " + id));
      Set<String> missing = new TreeSet<>(wanted);
      missing.removeAll(USED);
      missing.removeAll(NOT_SHOWN.keySet());
      check(wanted.size() >= 35 && missing.isEmpty(), "every command type, action and core event (" + wanted.size() + ") is in a default file, a preset or the worked examples, or is excused here " + missing);
      Set<String> stale = new TreeSet<>(NOT_SHOWN.keySet());
      stale.removeIf(id -> wanted.contains(id) && !USED.contains(id));
      check(stale.isEmpty(), "nothing is excused that is shown, or that does not exist " + stale);

      System.out.println("-- config.yaml");
      Section switches = document("/config.yaml").getSection("integrations");
      List<String> unlisted = new ArrayList<>();
      List<String> all = new ArrayList<>(List.of("veloauth"));
      IntegrationManager.pluginIntegrations().stream().map(Integration::id).forEach(all::add);
      for (String id : all) if (!"auto".equals(String.valueOf(switches.get(id)))) unlisted.add(id);
      check(all.size() >= 8 && unlisted.isEmpty(), "each of the " + all.size() + " integrations with another plugin has its switch, on auto " + unlisted);

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   /** The command in the comments of the default file, put where the comment says: it loads, switched on and without a warning. */
   private static void example(String name) throws Exception {
      String file = new String(bytes("/default-commands.yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n");
      Matcher shown = Pattern.compile("(?m)(?:^#  .*\\n)+").matcher(file); // the lines that are set in
      boolean found = shown.find();
      loads("commands", file + (found ? shown.group() : "").replaceAll("(?m)^# ", ""), "the example in the comments of commands/default.yaml works when it is copied");
      check(found && shown.group().contains(name + ":"), "and it is /" + name);
   }

   /** Every definition of the file as somebody has it who switches all of them on. */
   private static void switchedOn(String kind) throws Exception {
      loads(kind, new String(bytes("/default-" + kind + ".yaml"), StandardCharsets.UTF_8), "all of " + kind + "/default.yaml works when it is switched on");
   }

   private static void loads(String kind, String text, String what) throws Exception {
      Section definitions = DraftDocuments.load(text.replace("enabled: false", "enabled: true")).getSection(kind);
      Problems problems = new Problems();
      List<ConfigManager.Source> sources = List.of(new ConfigManager.Source(kind + "/default.yaml", definitions));
      int loaded = kind.equals("commands") ? CommandsManager.parseCommands(sources, problems).commands().size() : TriggerFactory.parse(sources, problems).all().size();
      check(loaded == names(definitions).size() && problems.size() == 0, what + ": " + names(definitions) + " " + problems.entries());
   }

   /** /showcase plays one animation at each of the four places, all of them together. */
   private static void show(Section commands) {
      Problems problems = new Problems();
      SequenceCommand command = (SequenceCommand) CommandFactory.create("showcase", commands.getSection("showcase"), "commands/default.yaml > showcase", problems);
      List<AnimationAction> lines = ((ActionSequence) command.action()).steps().stream().map(ActionSequence.Step::action).filter(AnimationAction.class::isInstance).map(AnimationAction.class::cast).toList();
      Set<LineSettings.Place> places = EnumSet.noneOf(LineSettings.Place.class);
      lines.forEach(line -> places.add(line.line().show()));
      List<AnimationAction> starts = lines.stream().filter(line -> line.animation() != null).toList();
      check(problems.size() == 0 && places.size() == LineSettings.Place.values().length && lines.size() == places.size(), "/showcase has an animation at every place a text can have " + places + " " + problems.entries());
      check(starts.equals(lines.subList(lines.size() - 1, lines.size())), "all of them play together: typed again, the show begins again as a whole");
      check(lines.stream().noneMatch(AnimationAction::forOthers), "and only who types it sees them");
      List<Map<?, ?>> written = commands.getMapList("showcase.actions");
      check("message".equals(written.get(written.size() - 1).get("type")) && !written.get(written.size() - 2).containsKey("wait"), "its lines in chat come when they are over: the game draws chat over the train");
   }

   private static void gather(DraftTarget.Kind kind, Map<String, ?> definitions) {
      for (Object body : definitions.values()) {
         Map<?, ?> map = (Map<?, ?>) body;
         if (kind == DraftTarget.Kind.COMMAND) {
            if (map.get("type") != null) USED.add("command " + map.get("type"));
         } else {
            Object on = map.get("on");
            (on instanceof Collection<?> list ? list : List.of(String.valueOf(on))).forEach(event -> USED.add("event " + event));
         }
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (kind == DraftTarget.Kind.COMMAND && "subcommands".equals(entry.getKey())) {
               ((Map<?, ?>) entry.getValue()).forEach((name, child) -> gather(kind, Map.of(String.valueOf(name), child)));
            } else if (entry.getValue() instanceof Collection<?>) {
               Set<String> types = new TreeSet<>();
               collect(entry.getValue(), "type", types);
               types.forEach(type -> USED.add("action " + type));
               Set<String> delays = new TreeSet<>();
               collect(entry.getValue(), "delay", delays);
               if (!delays.isEmpty()) USED.add("action delay");
            }
         }
      }
   }

   /** The values of {@code key}, at any depth. */
   private static void collect(Object value, String key, Set<String> into) {
      if (value instanceof Map<?, ?> map) {
         if (map.get(key) != null && !(map.get(key) instanceof Map<?, ?>)) into.add(String.valueOf(map.get(key)));
         map.values().forEach(child -> collect(child, key, into));
      } else if (value instanceof Collection<?> list) {
         list.forEach(child -> collect(child, key, into));
      }
   }

   /** The section as plain maps and lists. */
   private static Map<String, Object> plain(Section section) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (String key : section.getRoutesAsStrings(false)) {
         Object value = section.get(key);
         out.put(key, value instanceof Section child ? plain(child) : value);
      }
      return out;
   }

   private static Set<String> names(Section section) {
      return new TreeSet<>(section.getRoutesAsStrings(false));
   }

   private static List<String> enabled(Section section) {
      return section.getRoutesAsStrings(false).stream().filter(name -> section.getSection(name).getBoolean("enabled", true)).sorted().toList();
   }

   private static YamlDocument document(String resource) throws Exception {
      return DraftDocuments.load(bytes(resource));
   }

   private static byte[] bytes(String resource) throws Exception {
      try (InputStream in = M38aDefaultsCheck.class.getResourceAsStream(resource)) {
         if (in == null) throw new IllegalStateException(resource + " is not on the classpath");
         return in.readAllBytes();
      }
   }

   private static void check(boolean condition, String name) {
      if (condition) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }
}
