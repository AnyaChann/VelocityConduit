import com.bachcter.velocityconduit.DebugLog;
import java.util.ArrayList;
import java.util.List;

public final class DebugLogCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      List<String> messages = new ArrayList<>();
      DebugLog log = new DebugLog(messages::add);

      check(!log.isEnabled(), "debug logging is disabled by default");
      log.log("must not be written");
      check(messages.isEmpty(), "diagnostics are suppressed while debug is off");

      check(log.setEnabled(true), "debug can be enabled");
      check(log.isEnabled(), "enabled state is observable");
      log.log("editor confirm rejected: stale operation");
      check(messages.size() == 2 && messages.get(1).contains("DEBUG editor confirm rejected: stale operation"),
         "enabled diagnostics reach the log sink");

      int beforeDisable = messages.size();
      check(log.setEnabled(false), "debug can be disabled");
      check(!log.isEnabled(), "disabled state is observable");
      log.log("must not be written after off");
      check(messages.size() == beforeDisable + 1 && messages.get(messages.size() - 1).endsWith("Debug logging disabled."),
         "off writes one transition line and suppresses later diagnostics");

      int beforeRepeatedOff = messages.size();
      check(!log.setEnabled(false) && messages.size() == beforeRepeatedOff, "repeating the current state does not add noise");

      System.out.println(passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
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
