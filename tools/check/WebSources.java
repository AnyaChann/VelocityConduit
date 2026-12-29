import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M22: Weditor's page script is split into src/main/resources/web/js/*.js, loaded by index.html in a fixed order. The
 * checks that used to read app.js read the same files, in the same order, through here: index.html is the one place
 * that lists them.
 */
final class WebSources {
   private static final Path WEB = Path.of("src", "main", "resources", "web");
   private static final Pattern SCRIPT = Pattern.compile("<script src=\"(/js/[a-z][a-z0-9-]*\\.js)\"></script>");

   private WebSources() {
   }

   /** The script paths index.html loads, in order: /js/core.js, … */
   static List<String> scriptPaths(String indexHtml) {
      List<String> paths = new ArrayList<>();
      Matcher matcher = SCRIPT.matcher(indexHtml);
      while (matcher.find()) {
         paths.add(matcher.group(1));
      }

      if (paths.isEmpty()) {
         throw new IllegalStateException("index.html loads no /js/*.js script");
      }

      return paths;
   }

   /** The script paths of the index.html in the source tree. */
   static List<String> scriptPaths() {
      return scriptPaths(read(WEB.resolve("index.html")));
   }

   /** The whole page script as the browser runs it: every file of the source tree, in load order. */
   static String app() {
      StringBuilder all = new StringBuilder();
      for (String path : scriptPaths()) {
         all.append(read(WEB.resolve(path.substring(1)))).append('\n');
      }

      return all.toString();
   }

   /** The same, from the class path (what the build packaged): resources under {@code /web}. */
   static String appFromClasspath() {
      StringBuilder all = new StringBuilder();
      for (String path : scriptPaths(resource("/web/index.html"))) {
         all.append(resource("/web" + path)).append('\n');
      }

      return all.toString();
   }

   /** The stylesheet as the browser gets it: style.css with every file of web/css that it lists in its place (M42). */
   static String style() {
      Matcher line = Pattern.compile("(?m)^@import \"(css/[a-z][a-z0-9-]*\\.css)\";\\n?").matcher(read(WEB.resolve("style.css")));
      StringBuilder all = new StringBuilder();
      while (line.find()) {
         line.appendReplacement(all, Matcher.quoteReplacement(read(WEB.resolve(line.group(1)))));
      }

      return line.appendTail(all).toString();
   }

   private static String resource(String name) {
      try (InputStream in = WebSources.class.getResourceAsStream(name)) {
         if (in == null) {
            throw new IllegalStateException("missing resource " + name);
         }

         return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
      } catch (IOException e) {
         throw new UncheckedIOException(e);
      }
   }

   private static String read(Path path) {
      try {
         return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
      } catch (IOException e) {
         throw new UncheckedIOException(e);
      }
   }
}
