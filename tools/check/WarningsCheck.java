import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M35b: the build says nothing it does not mean. The compiler runs with deprecation and unchecked warnings on and with
 * warnings as errors, so a new warning stops the build instead of piling up, and the one way around that, a
 * SuppressWarnings annotation, has to say why on the same line. The API Javadoc keeps its strict doclint setting.
 */
public class WarningsCheck {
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

   public static void main(String[] args) throws Exception {
      String pom = Files.readString(Path.of("pom.xml"), StandardCharsets.UTF_8);
      check(pom.contains("<arg>-Xlint:deprecation,unchecked</arg>"), "the compiler reports deprecated and unchecked code");
      check(pom.contains("<arg>-Werror</arg>"), "and a warning fails the build");
      check(pom.contains("<doclint>all,-missing</doclint>"), "the API Javadoc is checked with doclint all except missing comments");

      List<Path> sources;
      try (Stream<Path> walk = Files.walk(Path.of("src"))) {
         sources = walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
      }
      Pattern suppression = Pattern.compile("@SuppressWarnings\\s*\\(([^)]*)\\)(.*)");
      int found = 0;
      List<String> unexplained = new ArrayList<>();
      for (Path source : sources) {
         List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
         for (int i = 0; i < lines.size(); i++) {
            Matcher m = suppression.matcher(lines.get(i));
            if (!m.find() || lines.get(i).stripLeading().startsWith("//") || lines.get(i).stripLeading().startsWith("*")) {
               continue;
            }
            found++;
            String rest = m.group(2);
            int comment = rest.indexOf("//");
            if (comment < 0 || rest.substring(comment + 2).trim().length() < 20) {
               unexplained.add(source + ":" + (i + 1));
            }
         }
      }
      check(found > 0, "the suppressions are found (" + found + ")");
      unexplained.forEach(where -> System.out.println("  no reason: " + where));
      check(unexplained.isEmpty(), "every SuppressWarnings says why, on the same line (" + unexplained.size() + " without)");

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }
}
