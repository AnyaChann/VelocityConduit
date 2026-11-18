import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import dev.dejvokep.boostedyaml.settings.updater.UpdaterSettings;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * M8a-1 prototype: proves that the node tree BoostedYAML already gives ConfigManager can be edited by path and dumped
 * again without losing unknown fields or comments, and that the unchanged TriggerFactory is the judge of the result.
 * Pure logic, no proxy. Design: docs/M8A_EDITOR_FOUNDATION_DESIGN.md
 */
public class M8aCheck {
   private static int passed;
   private static int failed;

   private static final String HAND_FILE = """
      # Hand-written by the admin - keep this header
      triggers:
        # welcome everybody
        welcome:
          on: join
          x-owner: ops-team          # unknown scalar field
          x-meta:                    # unknown nested section
            ticket: 4711
            tags: [a, b]
          actions:
            - type: message
              message: "Hello %player%"
              x-future: keep-me      # unknown field on an action
        # keep this one untouched
        other:
          on: join
          actions:
            - type: broadcast
              message: "hi"
      """;

   public static void main(String[] args) throws Exception {
      section("unknown fields and comments survive an edit", M8aCheck::roundTrip);
      section("untouched file is byte-stable when nothing changed", M8aCheck::identity);
      section("parser stays the judge", M8aCheck::parserJudges);
      section("draft isolation", M8aCheck::draftIsolation);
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

   /** Same settings ConfigManager uses to read, so the prototype edits exactly the tree the plugin sees. */
   private static YamlDocument load(String text) throws Exception {
      return YamlDocument.create(
         new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)),
         GeneralSettings.builder().setUseDefaults(false).build(),
         LoaderSettings.builder().setAutoUpdate(false).build(),
         DumperSettings.DEFAULT,
         UpdaterSettings.DEFAULT
      );
   }

   private static TriggerSet parse(String text, Problems problems) throws Exception {
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", load(text).getSection("triggers"))), problems);
   }

   @SuppressWarnings("unchecked")
   private static void roundTrip() throws Exception {
      YamlDocument doc = load(HAND_FILE);
      Section welcome = doc.getSection("triggers").getSection("welcome");
      // The editor's edit: change a known field (the first action's message) and add a known field (cooldown).
      List<Object> actions = (List<Object>)welcome.getList("actions");
      java.util.Map<Object, Object> first = (java.util.Map<Object, Object>)actions.get(0);
      first.put("message", "Welcome %player%!");
      welcome.set("cooldown", "5m");
      String out = doc.dump();

      YamlDocument back = load(out);
      Section w = back.getSection("triggers").getSection("welcome");
      check("ops-team".equals(w.getString("x-owner")), "unknown scalar field kept");
      check(w.getInt("x-meta.ticket") == 4711, "unknown nested section kept");
      check(List.of("a", "b").equals(w.getList("x-meta.tags")), "unknown list kept");
      check("keep-me".equals(((java.util.Map<?, ?>)w.getList("actions").get(0)).get("x-future")), "unknown field inside an action kept");
      check("Welcome %player%!".equals(((java.util.Map<?, ?>)w.getList("actions").get(0)).get("message")), "known field edited");
      check("5m".equals(w.getString("cooldown")), "known field added");
      check(back.getSection("triggers").isSection("other") && "broadcast".equals(
         ((java.util.Map<?, ?>)back.getSection("triggers").getSection("other").getList("actions").get(0)).get("type")), "unrelated definition kept");
      System.out.println("  info  comments after dump: header=" + out.contains("Hand-written by the admin")
         + " welcome=" + out.contains("welcome everybody") + " other=" + out.contains("keep this one untouched")
         + " inline=" + out.contains("unknown scalar field"));
      check(out.contains("Hand-written by the admin") && out.contains("welcome everybody") && out.contains("keep this one untouched"),
         "block comments kept (inline comments are reported above; not guaranteed)");
   }

   private static void identity() throws Exception {
      String out = load(HAND_FILE).dump();
      check(load(out).getSection("triggers").getRoutesAsStrings(true).equals(load(HAND_FILE).getSection("triggers").getRoutesAsStrings(true)),
         "dump(load(x)) has the same routes");
      System.out.println("  info  byte-identical=" + out.equals(HAND_FILE));
   }

   private static void parserJudges() throws Exception {
      Problems before = new Problems();
      TriggerSet set = parse(HAND_FILE, before);
      check(before.errors() == 0 && set.all().size() == 2, "original loads");
      check(before.entries().stream().anyMatch(e -> e.message().contains("unknown field 'x-owner' ignored")),
         "parser only WARNS about unknown fields (editor must not treat the warning as 'remove it')");

      YamlDocument doc = load(HAND_FILE);
      doc.getSection("triggers").getSection("welcome").set("cooldown", "banana");
      Problems bad = new Problems();
      parse(doc.dump(), bad);
      check(bad.hasErrors(), "invalid edit is rejected by the real parser: " + bad.entries().stream().filter(e -> e.level() == Problems.Level.ERROR).findFirst().orElse(null));
   }

   private static void draftIsolation() throws Exception {
      YamlDocument active = load(HAND_FILE);
      String snapshot = active.dump();
      YamlDocument draft = load(snapshot); // draft = independent parse of the saved text, never the active tree
      draft.getSection("triggers").getSection("welcome").set("enabled", false);
      check(active.dump().equals(snapshot), "editing the draft does not touch the active document");
      check(!active.getSection("triggers").getSection("welcome").contains("enabled"), "active tree has no draft change");
   }
}
