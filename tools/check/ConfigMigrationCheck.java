import com.bachcter.velocityconduit.configs.ConfigMigrator;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * M27a: config.yaml follows upgrades (docs/M27_UPGRADES_AND_HARDENING_SCOPE.md). Real config.yaml files of earlier
 * releases (fixtures/config-history) and hand-made ones are brought up to date with the bundled file: every new
 * setting arrives with its comment at the right place, in the owner's indentation; nothing the owner wrote changes; a
 * second run changes nothing; and anything that cannot be done safely is refused instead of guessed.
 */
public final class ConfigMigrationCheck {
   private static int passed;
   private static int failed;
   private static String bundled;

   public static void main(String[] args) throws Exception {
      try (InputStream stream = ConfigMigrator.class.getResourceAsStream("/config.yaml")) {
         bundled = new String(Objects.requireNonNull(stream).readAllBytes(), StandardCharsets.UTF_8);
      }
      section("the bundled file carries its version", ConfigMigrationCheck::bundledVersion);
      section("earlier releases' config.yaml", ConfigMigrationCheck::history);
      section("where a new setting goes", ConfigMigrationCheck::placement);
      section("the owner's file stays the owner's", ConfigMigrationCheck::ownerText);
      section("indentation and line endings", ConfigMigrationCheck::formatting);
      section("migrations: renamed and retired keys", ConfigMigrationCheck::migrations);
      section("what cannot be done safely", ConfigMigrationCheck::refusals);
      section("the backup", ConfigMigrationCheck::backup);
      System.out.println();
      System.out.println("ConfigMigrationCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void bundledVersion() throws Exception {
      check(bundled.contains("\nconfig-version: 4\n") || bundled.contains("\r\nconfig-version: 4\r\n"), "config.yaml starts with config-version: 4");
      ConfigMigrator.Result same = ConfigMigrator.migrate(bundled, bundled);
      check(!same.changed() && same.refusal() == null, "the bundled file itself needs nothing");
   }

   private static void history() throws Exception {
      for (String name : List.of("initial", "1.2.0", "1.3.1", "1.9.1", "1.12.1", "1.16.3", "1.17.0")) {
         String old = Files.readString(Path.of("tools/check/fixtures/config-history/" + name + ".yaml"), StandardCharsets.UTF_8);
         ConfigMigrator.Result result = ConfigMigrator.migrate(old, bundled);
         check(result.changed() && result.refusal() == null && result.fromVersion() == (name.equals("1.16.3") || name.equals("1.17.0") ? 4 : name.equals("1.12.1") ? 3 : name.equals("1.9.1") ? 2 : 1) && result.toVersion() == 4,
            name + ": brought from version " + result.fromVersion() + " to 4 (added " + result.added() + ")");
         check(missing(result.text()).isEmpty(), name + ": every bundled setting is now in the file " + missing(result.text()));
         check(sameValues(old, result.text()), name + ": every value it had is unchanged");
         check(result.text().startsWith(old.substring(0, old.indexOf('\n'))), name + ": its own first lines stay first");
         ConfigMigrator.Result again = ConfigMigrator.migrate(result.text(), bundled);
         check(!again.changed() && again.refusal() == null, name + ": a second run changes nothing");
      }
      String initial = Files.readString(Path.of("tools/check/fixtures/config-history/initial.yaml"), StandardCharsets.UTF_8);
      ConfigMigrator.Result result = ConfigMigrator.migrate(initial, bundled);
      check(result.added().equals(List.of("config-version", "state.keep-runs", "integrations.luckperms", "integrations.bedrock", "integrations.miniplaceholders", "integrations.maintenance",
         "integrations.limboauth", "integrations.authmevelocity", "integrations.libertybans", "integrations.librelogin", "integrations.nuvotifier",
         "integrations.ajqueue", "integrations.vanish", "integrations.tab", "editor.look", "editor.web.mode", "editor.web.lan-hosts", "editor.web.allow-insecure-http", "editor.web.relay")),
         "the first release's file gets exactly what it lacks, outermost keys only: " + result.added());
      check(result.text().contains("# Weditor without a port") || result.text().contains("Weditor without a port"),
         "a new setting arrives with the comment that explains it");
      String last = Files.readString(Path.of("tools/check/fixtures/config-history/1.9.1.yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n");
      ConfigMigrator.Result switches = ConfigMigrator.migrate(last, bundled);
      check(switches.added().equals(List.of("state.keep-runs", "integrations.luckperms", "integrations.bedrock", "integrations.miniplaceholders", "integrations.maintenance",
         "integrations.limboauth", "integrations.authmevelocity", "integrations.libertybans", "integrations.librelogin", "integrations.nuvotifier",
         "integrations.ajqueue", "integrations.vanish", "integrations.tab", "editor.look")),
         "a file from 1.9.1 gets the switch of every other integration, how Weditor looks, how long runs are counted, and nothing else: " + switches.added());
      ConfigMigrator.Result look = ConfigMigrator.migrate(Files.readString(Path.of("tools/check/fixtures/config-history/1.12.1.yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n"), bundled);
      int looks = look.text().indexOf("\n  look:\n"), web = look.text().indexOf("\n  web:\n");
      check(look.added().equals(List.of("state.keep-runs", "editor.look")) && looks > look.text().indexOf("journal: false") && looks < web && look.text().contains("      normal: auto\n") && look.text().contains("The quotes are needed"),
         "a file from 1.12.1 gets how Weditor looks, with its comments, between the drafts and the web editor: " + look.added());
      ConfigMigrator.Result pictures = ConfigMigrator.migrate(Files.readString(Path.of("tools/check/fixtures/config-history/1.16.3.yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n").replace("    sliding: true\n", "    sliding: false # mine\n"), bundled);
      int picture = pictures.text().indexOf("\n    game-pictures: true\n");
      check(pictures.added().equals(List.of("state.keep-runs", "editor.look.game-pictures")) && picture > pictures.text().indexOf("    sliding: false # mine\n") && picture < pictures.text().indexOf("\n  web:\n"),
         "a file from 1.16.3 gets the switch of the game's own pictures, on, inside what it says about the look: " + pictures.added());
      ConfigMigrator.Result kept = ConfigMigrator.migrate(last.replace("  veloauth: auto\n", "  veloauth: off\n  luckperms: off\n"), bundled);
      check(kept.refusal() == null && kept.text().contains("  veloauth: off\n  luckperms: off\n") && !kept.added().contains("integrations.luckperms") && !kept.text().contains("luckperms: auto"),
         "a switch the owner had already written stays as it was: " + kept.added());
   }

   private static void placement() throws Exception {
      String old = Files.readString(Path.of("tools/check/fixtures/config-history/1.3.1.yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n");
      String text = ConfigMigrator.migrate(old, bundled).text();
      int insecure = text.indexOf("allow-insecure-http: false");
      int relay = text.indexOf("    relay:");
      int proxies = text.indexOf("trusted-proxies:");
      check(insecure > 0 && insecure < relay && relay < proxies, "relay goes after allow-insecure-http and before trusted-proxies, as in the bundled file");
      check(text.contains("    relay:\n      enabled: true\n      url: \"\""), "and keeps its own children, indented under it");
      int version = text.indexOf("config-version: 4");
      int language = text.indexOf("\nlanguage:");
      check(version > 0 && version < language, "config-version goes before the first section");
      check(text.contains("\n\nlanguage:"), "with a blank line between it and the first section");
   }

   private static void ownerText() throws Exception {
      String owner = String.join("\n",
         "# my own header",
         "language:",
         "  default: vi   # Vietnamese for everyone",
         "  follow-client: false",
         "chain:",
         "  max-depth: 4",
         "my-notes:",
         "  owner: alice",
         "editor:",
         "  web:",
         "    port: 40000",
         "    lan-hosts:",
         "      - mypc.local",
         "      - other.local",
         "");
      ConfigMigrator.Result result = ConfigMigrator.migrate(owner, bundled);
      String text = result.text();
      check(result.changed() && result.refusal() == null, "an owner's hand-written file is brought up to date");
      check(text.contains("  default: vi   # Vietnamese for everyone") && text.contains("  follow-client: false"),
         "the owner's values and inline comment stay exactly as written");
      check(text.contains("my-notes:\n  owner: alice"), "a key the owner added stays");
      check(text.startsWith("# my own header"), "the owner's header stays on top");
      check(text.contains("    lan-hosts:\n      - mypc.local\n      - other.local"), "a block list stays a block list");
      check(missing(text).isEmpty(), "everything bundled is present " + missing(text));
      check(sameValues(owner, text), "no value changed");
      check(!result.added().contains("editor.web.lan-hosts") && !result.added().contains("editor.web.port"), "present keys are not added again");
   }

   private static void formatting() throws Exception {
      String four = String.join("\n",
         "editor:",
         "    web:",
         "        enabled: true",
         "        allow-insecure-http: false",
         "        trusted-proxies: []",
         "");
      String text = ConfigMigrator.migrate(four, bundled).text();
      check(text.contains("        relay:\n            enabled: true\n            url: \"\""), "a file indented by 4 gets new keys indented by 4");
      check(sameValues(four, text) && missing(text).isEmpty(), "and still parses with every value and every setting");

      String crlf = "language:\r\n  default: en\r\n  follow-client: true\r\n";
      String out = ConfigMigrator.migrate(crlf, bundled).text();
      check(out.contains("\r\n") && !out.replace("\r\n", "").contains("\n"), "Windows line endings stay Windows line endings");

      String versioned = bundled.replace("config-version: 4", "config-version: 1");
      ConfigMigrator.Result bumped = ConfigMigrator.migrate(versioned, bundled);
      check(bumped.changed() && bumped.text().contains("config-version: 4") && bumped.added().isEmpty(), "an older config-version is raised");
   }

   private static void migrations() throws Exception {
      String legacy = "settings:\n  useLegacyColours: true\nlanguage:\n  default: en\n";
      ConfigMigrator.Result result = ConfigMigrator.migrate(legacy, bundled);
      check(result.marked().equals(List.of("settings.useLegacyColours"))
         && result.text().contains("  # Not used since config-version 2: each message picks MiniMessage, Legacy or plain text by itself\n  useLegacyColours: true"),
         "a retired key is marked, and kept");
      check(!ConfigMigrator.migrate(result.text(), bundled).changed(), "and marked once");

      List<ConfigMigrator.Migration> renames = List.of(new ConfigMigrator.Rename(2, "editor.web.short-codes", "editor.web.short-code"));
      String old = "editor:\n  web:\n    short-codes: false  # mine\n";
      ConfigMigrator.Result renamed = ConfigMigrator.migrate(old, bundled, renames);
      check(renamed.renamed().equals(List.of("editor.web.short-codes -> editor.web.short-code"))
         && renamed.text().contains("    short-code: false  # mine") && !renamed.text().contains("short-codes"),
         "a renamed key takes its new name and keeps its value and comment");
      check(!renamed.added().contains("editor.web.short-code"), "the bundled default does not replace it");
      String both = "editor:\n  web:\n    short-codes: false\n    short-code: true\n";
      ConfigMigrator.Result kept = ConfigMigrator.migrate(both, bundled, renames);
      check(kept.renamed().isEmpty() && kept.text().contains("short-codes: false"), "with the new name already there, the old one is left alone");
      String current = bundled.replace("short-code: true", "short-codes: false\n    short-code: true");
      check(ConfigMigrator.migrate(current, bundled, renames).renamed().isEmpty(), "a file already at the new version is not migrated again");
   }

   private static void refusals() throws Exception {
      String scalar = "editor:\n  web:\n    relay: off\n";
      ConfigMigrator.Result result = ConfigMigrator.migrate(scalar, bundled);
      check(result.skipped().contains("editor.web.relay.enabled") && result.text().contains("    relay: off"),
         "a section the owner made a plain value is left alone and reported: " + result.skipped());
      check(result.refusal() == null && result.changed(), "the rest is still added");
      ConfigMigrator.Result broken = ConfigMigrator.migrate("language:\n  default: en\n", "language: [\nextra: 1\n");
      check(!broken.changed() && broken.refusal() != null, "a bundled text that does not parse changes nothing: " + broken.refusal());
      String tabs = "language:\n\tdefault: en\n";
      ConfigMigrator.Result tabbed = ConfigMigrator.migrate(tabs, bundled);
      check(!tabbed.changed() && tabbed.refusal() != null, "a file YAML cannot read is left as it is: " + tabbed.refusal());
   }

   private static void backup() throws Exception {
      Path dir = Files.createTempDirectory("config-migration");
      Path file = dir.resolve("config.yaml");
      Files.writeString(file, "language:\n  default: en\n", StandardCharsets.UTF_8);
      String name = new ManagedFileWriter(() -> null, 20, java.time.Clock.systemDefaultZone()).snapshot(file);
      Path copy = dir.resolve(".editor-backups").resolve(name);
      check(name != null && name.startsWith("config.yaml.") && name.endsWith(".bak") && Files.readString(copy).equals("language:\n  default: en\n"),
         "the previous file is kept as .editor-backups/" + name + ", like an editor save");
   }

   // ---- plumbing -------------------------------------------------------------------------------------

   private static YamlDocument load(String text) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
   }

   /** Bundled routes the text lacks. */
   private static List<String> missing(String text) throws Exception {
      YamlDocument expected = load(bundled);
      YamlDocument doc = load(text);
      return expected.getRoutesAsStrings(true).stream().filter(route -> !doc.contains(route)).sorted().toList();
   }

   private static boolean sameValues(String before, String after) throws Exception {
      YamlDocument a = load(before);
      YamlDocument b = load(after);
      Set<String> routes = a.getRoutesAsStrings(true);
      for (String route : routes) {
         Object value = a.get(route);
         if (value instanceof Section || route.equals(ConfigMigrator.VERSION_KEY)) continue;
         if (!b.contains(route) || !String.valueOf(value).equals(String.valueOf(b.get(route)))) {
            System.out.println("    changed: " + route + " " + value + " -> " + b.get(route));
            return false;
         }
      }
      return true;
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
}
