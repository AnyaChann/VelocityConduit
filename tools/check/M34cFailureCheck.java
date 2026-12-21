import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Text;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/**
 * M34c: the failures of docs/M34_ACCEPTANCE.md that can be provoked without a proxy: what an unreadable config.yaml
 * says, and the words of the messages added for it. The rest of that table was provoked on a real Velocity.
 */
public final class M34cFailureCheck {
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
      String reason = "";
      try {
         YamlDocument.create(new ByteArrayInputStream("settings: [unclosed\n  : :\n".getBytes(StandardCharsets.UTF_8)));
      } catch (Exception e) {
         reason = ConfigManager.describe(e);
      }

      check(!reason.isEmpty() && !reason.contains("\n") && reason.contains("line 1, column 11"),
         "a config.yaml that does not parse is described on one line, with where it stopped", reason);
      String message = Text.of("diag.configManager.configUnreadable", "reason", reason).english();
      check(message.contains("built-in defaults") && message.contains("left as it is") && message.contains("/vc reload"),
         "and the message says what is used meanwhile, that the file is untouched, and what to do", message);
      check(Text.of("log.startup.webConfigUnreadable").english().contains("cannot be read"),
         "the web editor's status line does not claim it was switched off in config.yaml", Text.of("log.startup.webConfigUnreadable").english());
      String taken = com.bachcter.velocityconduit.i18n.Messages.format("en", "log.load.nameTaken", "command", "server");
      check(taken.startsWith("/server is already a command of Velocity or another plugin"), "a command name that another plugin has says so", taken);
      check(Text.of("diag.configManager.configUnreadable", "reason", reason).render("vi").contains("/vc reload"), "in Vietnamese too", "");

      System.out.println("\nM34cFailureCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
