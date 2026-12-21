import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * M34a: the words of the start-up log and of every message that counts something. Plural forms read right for 0, 1 and
 * 2 in both languages; no message keeps a "(s)"; the English console text and the plain separators are ASCII, so a
 * Windows console that is not set to UTF-8 does not print "?". (The line count of a fresh proxy's log is read on a
 * real proxy: see real-proxy-acceptance.cjs.) Pure: no proxy.
 */
public final class M34aLogCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what, Object detail) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what + " [" + detail + "]");
      }
   }

   public static void main(String[] args) throws Exception {
      String one = Messages.format("en", "log.load.loaded", "loaded", 1, "triggers", 1, "files", 1);
      String many = Messages.format("en", "log.load.loaded", "loaded", 2, "triggers", 0, "files", 3);
      check(one.equals("Loaded 1 command, 1 trigger, 1 YAML file"), "the load line in English says one of each", one);
      check(many.equals("Loaded 2 commands, 0 triggers, 3 YAML files"), "and the plural for 2, 0 and 3", many);
      String vi = Messages.format("vi", "log.load.loaded", "loaded", 1, "triggers", 0, "files", 2);
      check(vi.contains("1 ") && vi.contains("0 ") && vi.contains("2 ") && !vi.contains("{") && !vi.contains("|"), "the Vietnamese line has its numbers and no plural syntax left", vi);
      check(Messages.format("en", "log.load.leftOut", "skipped", 1).startsWith("1 definition left out"), "one definition left out, not 'definition(s)'",
         Messages.format("en", "log.load.leftOut", "skipped", 1));
      check(Messages.format("en", "log.load.leftOut", "skipped", 3).startsWith("3 definitions left out"), "three definitions left out",
         Messages.format("en", "log.load.leftOut", "skipped", 3));
      check(Messages.format("en", "log.load.off", "disabled", 22).equals("22 (enabled: false)"), "the switched-off count does not repeat its label",
         Messages.format("en", "log.load.off", "disabled", 22));

      // a plural placeholder that has no value stays as it was written, so a literal like {min: 10} is not touched
      check(Messages.format("en", "diag.proxyConditionParser.containExactlyOneProxyCondition", "validNames", "a, b").contains("{min: 10}"),
         "a literal brace in a message is left alone", "");

      LanguageCatalog catalog = LanguageCatalog.bundled();
      for (String code : List.of("en", "vi")) {
         Map<String, String> messages = catalog.language(code).orElseThrow().messages();
         List<String> leftover = new ArrayList<>();
         List<String> nonAscii = new ArrayList<>();
         for (Map.Entry<String, String> entry : messages.entrySet()) {
            String text = entry.getValue().replace("http(s)", "");
            if (text.contains("(s)") || text.contains("(es)")) {
               leftover.add(entry.getKey());
            }

            // the English console text, and the separators in both, are plain ASCII
            if (entry.getKey().startsWith("log.") && code.equals("en") && !entry.getValue().chars().allMatch(ch -> ch < 128)) {
               nonAscii.add(entry.getKey());
            }
         }

         check(leftover.isEmpty(), code + ": no message writes a plural as '(s)'", leftover);
         check(nonAscii.isEmpty(), code + ": the English log text is ASCII", nonAscii);
      }

      System.out.println("\nM34aLogCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
