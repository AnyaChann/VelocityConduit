import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M39b: the two pages that introduce the plugin, README.md and docs/modrinth/DESCRIPTION.md, say what this version does:
 * the numbers of events, conditions, actions and presets, the names of presets and Weditor's buttons, the integrations,
 * and pictures that exist in both themes. Both open with the same sentence, give the same cost, and say who should use something else.
 */
public final class M39bPagesCheck {
   private static final String RAW = "https://raw.githubusercontent.com/AnyaChann/VelocityConduit/master/";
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

   private static Set<String> all(String regex, String text) {
      Set<String> found = new LinkedHashSet<>();
      Matcher m = Pattern.compile(regex, Pattern.MULTILINE).matcher(text);
      while (m.find()) {
         found.add(m.group(1));
      }
      return found;
   }

   /** The text of the section under a heading, up to the next heading of the same level; empty when there is none. */
   private static String section(String page, String heading) {
      Matcher m = Pattern.compile("(?ms)^## " + Pattern.quote(heading) + "$(.*?)(?=^## |\\z)").matcher(page);
      return m.find() ? m.group(1) : "";
   }

   /** The names a page may write in bold for an integration, by the id it has in config.yaml. */
   private static final Map<String, List<String>> NAMES = Map.ofEntries(
      Map.entry("veloauth", List.of("VeloAuth")), Map.entry("limboauth", List.of("LimboAuth")),
      Map.entry("authmevelocity", List.of("AuthMeVelocity")), Map.entry("librelogin", List.of("LibreLogin")),
      Map.entry("luckperms", List.of("LuckPerms")), Map.entry("bedrock", List.of("Floodgate", "Geyser")),
      Map.entry("miniplaceholders", List.of("MiniPlaceholders")), Map.entry("maintenance", List.of("Maintenance")),
      Map.entry("libertybans", List.of("LibertyBans")), Map.entry("nuvotifier", List.of("NuVotifier")),
      Map.entry("ajqueue", List.of("ajQueue")), Map.entry("vanish", List.of("SayanVanish")),
      Map.entry("tab", List.of("TAB")));

   public static void main(String[] args) throws Exception {
      RegistrySet set = IntegrationManager.documentedVocabulary();
      Set<String> conditions = new LinkedHashSet<>();
      for (ConditionRegistry.Scope scope : ConditionRegistry.Scope.values()) {
         set.conditions().leaves(scope).forEach(leaf -> conditions.add(leaf.id()));
      }

      Set<String> presets = new LinkedHashSet<>();
      try (Stream<Path> files = Files.list(Path.of("src/main/resources/presets"))) {
         for (Path file : files.filter(f -> !f.endsWith("index.yml")).sorted().toList()) {
            presets.add(DraftDocuments.load(Files.readString(file, StandardCharsets.UTF_8)).getString("preset.name"));
         }
      }

      Section words = DraftDocuments.load(Files.readString(Path.of("src/main/resources/lang/en.yml"), StandardCharsets.UTF_8)).getSection("ui");
      List<String> jobs = words.getSection("start").getStringRouteMappedValues(false).values().stream().map(String::valueOf).toList();
      Set<String> buttons = new LinkedHashSet<>();
      words.getStringRouteMappedValues(true).values().forEach(text -> buttons.add(String.valueOf(text)));

      Map<String, Integer> counts = new LinkedHashMap<>();
      counts.put("events", set.events().all().size());
      counts.put("conditions", conditions.size());
      Set<String> actions = new LinkedHashSet<>();
      for (ActionTypeRegistry.Scope scope : ActionTypeRegistry.Scope.values()) {
         actions.addAll(set.actions().types(scope));
      }
      counts.put("actions", actions.size());
      counts.put("presets", presets.size());
      System.out.println("  note  this version has " + counts);

      Map<String, String> pages = new LinkedHashMap<>();
      for (String file : List.of("README.md", "docs/modrinth/DESCRIPTION.md")) {
         pages.put(file, Files.readString(Path.of(file), StandardCharsets.UTF_8).replace("\r\n", "\n"));
      }

      List<String> leads = new ArrayList<>();
      List<String> costs = new ArrayList<>();
      for (Map.Entry<String, String> entry : pages.entrySet()) {
         String name = entry.getKey();
         String page = entry.getValue();
         Matcher lead = Pattern.compile("^\\*\\*(Make [^\\n]*)\\*\\*$", Pattern.MULTILINE).matcher(page);
         leads.add(lead.find() ? lead.group(1) : name + " has no opening sentence");

         for (Map.Entry<String, Integer> count : counts.entrySet()) {
            Set<String> said = all("\\b(\\d+) (?:ready-made |trigger )?" + count.getKey() + "\\b", page);
            check(said.equals(Set.of(String.valueOf(count.getValue()))), name + " says " + count.getValue() + " " + count.getKey() + " " + said);
         }

         Set<String> named = all("\\*\\*([^*\\n]+)\\*\\* preset", page);
         check(presets.containsAll(named), name + " names only presets that are there " + named);

         // the numbered steps press buttons that are there, and the first is a job of the start page (M40a)
         String steps = String.join("\n", section(page, "Get started").lines().filter(line -> line.matches("\\d\\. .*")).toList());
         List<String> pressed = List.copyOf(all("\\*\\*([^*\\n]+)\\*\\*", steps));
         check(!pressed.isEmpty() && buttons.containsAll(pressed) && jobs.contains(pressed.get(0)), name + " begins with a job of the start page, and names buttons that are there " + pressed);

         costs.add(section(page, "What it costs your proxy").replaceAll("\\]\\([^)]*M39_COST\\.md\\)", "]"));
         String works = section(page, "Works with the plugins you already run");
         List<String> missing = new ArrayList<>();
         for (String id : IntegrationManager.CONFIGURABLE_IDS) {
            List<String> names = NAMES.get(id);
            if (names == null || !names.stream().allMatch(n -> works.contains("**" + n + "**"))) {
               missing.add(id);
            }
         }
         check(missing.isEmpty(), name + " names every plugin with a switch in config.yaml " + missing);

         String fit = section(page, "Is it for you?").toLowerCase(Locale.ROOT);
         check(fit.contains("use something else"), name + " also says who should use something else");

         Set<String> pictures = new LinkedHashSet<>(all("(?:src|srcset)=\"(docs/images/[^\"]+)\"", page));
         pictures.addAll(all("[(\"]" + Pattern.quote(RAW) + "(docs/images/[^)\"]+)[)\"]", page));
         List<String> gone = pictures.stream().filter(p -> !Files.isRegularFile(Path.of(p))
            || p.endsWith(".png") && !Files.isRegularFile(Path.of(p.contains("-light") ? p.replace("-light", "") : p.replace(".png", "-light.png")))).toList();
         check(pictures.size() >= 3 && gone.isEmpty(), name + " shows " + pictures.size() + " pictures, each there in both themes " + gone);
      }

      check(leads.get(0).equals(leads.get(1)), "both pages open with the same sentence " + leads);
      check(!costs.get(0).isBlank() && costs.get(0).equals(costs.get(1)), "both pages give the same cost, with a link to how it was measured");

      System.out.println("\nM39bPagesCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }
}
