import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M35a: the version is written the same everywhere a release reads it. pom.xml, VelocityConduit.VERSION, the README's
 * "Current version" line and jar name, and the newest CHANGELOG section all name one version, so a release cannot go
 * out with the README still naming the one before (as 1.8.4 and 1.8.5 did).
 */
public class ReleaseVersionCheck {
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

   private static String find(String text, String regex) {
      Matcher m = Pattern.compile(regex, Pattern.MULTILINE).matcher(text);
      return m.find() ? m.group(1) : "";
   }

   public static void main(String[] args) throws Exception {
      String pom = Files.readString(Path.of("pom.xml"), StandardCharsets.UTF_8);
      String main = Files.readString(Path.of("src/main/java/com/bachcter/velocityconduit/VelocityConduit.java"), StandardCharsets.UTF_8);
      String readme = Files.readString(Path.of("README.md"), StandardCharsets.UTF_8);
      String changelog = Files.readString(Path.of("CHANGELOG.md"), StandardCharsets.UTF_8);

      String version = find(pom, "<artifactId>velocity-conduit</artifactId>\\s*<version>([^<]+)</version>");
      check(version.matches("\\d+\\.\\d+\\.\\d+(-[0-9A-Za-z.]+)?"), "pom.xml names a version (" + version + ")");
      check(version.equals(find(main, "public static final String VERSION = \"([^\"]+)\";")), "VelocityConduit.VERSION is the same");
      check(version.equals(find(readme, "^\\*\\*Current version:\\*\\* `([^`]+)`")), "the README's Current version line is the same");
      check(version.equals(find(readme, "target/velocity-conduit-([0-9][^`]*?)\\.jar")), "the README's jar name is the same");
      check(version.equals(find(changelog, "^## (\\S+) ")), "the newest CHANGELOG section is for this version");

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }
}
