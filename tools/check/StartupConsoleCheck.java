import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.util.StartupConsole;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;

/** Small regression check for the VC startup mark, palette, and non-colour fallback. */
public final class StartupConsoleCheck {
   private static final String COLOR_PROPERTY = "velocityconduit.startup-color";
   private static final String ESC = "\u001B";

   public static void main(String[] args) throws Exception {
      List<String> lines = new ArrayList<>();
      VelocityConduit plugin = new VelocityConduit();
      Logger logger = (Logger)Proxy.newProxyInstance(
         Logger.class.getClassLoader(),
         new Class<?>[]{Logger.class},
         (proxy, method, arguments) -> {
            if ("info".equals(method.getName()) && arguments != null
                  && arguments.length > 0 && arguments[0] instanceof String message) {
               lines.add(message);
            }
            Class<?> returnType = method.getReturnType();
            if (returnType == boolean.class) return false;
            if (returnType == int.class) return 0;
            if (returnType == long.class) return 0L;
            return null;
         }
      );

      Field loggerField = VelocityConduit.class.getDeclaredField("logger");
      loggerField.setAccessible(true);
      loggerField.set(plugin, logger);
      VelocityConduit.instance = plugin;

      String previous = System.getProperty(COLOR_PROPERTY);
      try {
         System.setProperty(COLOR_PROPERTY, "false");
         StartupConsole.begin("test-version");
         check(lines.size() == 6, "the VC banner uses five lines plus one spacer");
         check(lines.get(0).contains("__     __") && lines.get(0).contains("VELOCITYCONDUIT"),
            "the first banner line starts the VC mark and identifies the plugin");
         check(lines.get(1).contains("\\ \\   / /") && lines.get(2).contains("\\ \\ / /"),
            "the V keeps two clear sides before narrowing, instead of reading as a Y");
         check(lines.get(3).contains("\\ V /") && lines.get(4).contains("\\_/"),
            "the V converges only in the lower half and closes as a V");
         check(lines.stream().allMatch(line -> line.chars().allMatch(ch -> ch < 128)),
            "M34a: the banner is ASCII, so a console that is not UTF-8 prints it intact");
         check(lines.get(1).contains("vtest-version"), "the banner shows the supplied version");
         check(lines.stream().noneMatch(line -> line.contains(ESC)), "the plain-text fallback contains no ANSI escapes");

         lines.clear();
         System.setProperty(COLOR_PROPERTY, "true");
         StartupConsole.begin("test-version");
         check(lines.get(0).contains(ESC + "[38;2;85;255;255m"), "the V uses the plugin's cyan brand colour");
         check(lines.get(0).contains(ESC + "[38;2;0;136;255m"), "the C uses the plugin's blue brand colour");
         check(lines.get(0).contains(ESC + "[1;38;2;110;168;254m"), "the plugin name uses the web editor accent");
         check(lines.get(3).contains("| |___"), "the VC C-mark remains present across the banner");
         System.out.println("ok StartupConsole VC banner and colour fallback");
      } finally {
         if (previous == null) System.clearProperty(COLOR_PROPERTY);
         else System.setProperty(COLOR_PROPERTY, previous);
         VelocityConduit.instance = null;
      }
   }

   private static void check(boolean condition, String message) {
      if (!condition) {
         throw new AssertionError(message);
      }
   }
}
