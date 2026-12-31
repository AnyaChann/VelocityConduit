import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M35b: every link in the live documents leads somewhere. A relative link must point at a file or folder that exists,
 * and a link to a heading (a #anchor) must match a heading that is really on that page. Links to other sites are not
 * followed, so the check needs no network.
 *
 * <p>The live documents are every Markdown page of the repository except the milestone history (the files in docs/ whose name starts with M and a
 * number: the scope, design and acceptance documents of each milestone). Those record what was decided on the day and are left as
 * they were written, so a link in them may point at something that has since moved. The pages under docs/wiki/ are
 * left out too: their links name Wiki pages by id (some of them built from the registries), and M13I18nWikiCheck
 * checks those.
 */
public class LinkCheck {
   private static int passed;
   private static int failed;

   private static final Pattern LINK = Pattern.compile("(?<!!)\\[(?:[^\\]\\[]|\\[[^\\]]*\\])*\\]\\(\\s*<?([^)\\s>]+)>?(?:\\s+\"[^\"]*\")?\\s*\\)|!\\[[^\\]]*\\]\\(\\s*<?([^)\\s>]+)>?(?:\\s+\"[^\"]*\")?\\s*\\)");
   private static final Pattern HISTORY = Pattern.compile("docs/M\\d+[A-Z]?_.*\\.md");
   private static final Set<String> SKIPPED_FOLDERS = Set.of(".git", "target", "node_modules", ".idea", ".vscode", "private");

   private static void check(boolean ok, String name) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }

   /** The anchor GitHub gives a heading: lower case, punctuation dropped, spaces to hyphens. */
   static String slug(String heading) {
      String text = heading.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1").replaceAll("[`*_~]", "").trim().toLowerCase(Locale.ROOT);
      StringBuilder out = new StringBuilder();
      for (char c : text.toCharArray()) {
         if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
            out.append(c);
         } else if (c == ' ') {
            out.append('-');
         }
      }
      return out.toString();
   }

   private static String stripCode(String text, boolean inline) {
      StringBuilder out = new StringBuilder();
      boolean fenced = false;
      for (String line : text.split("\\R", -1)) {
         String trimmed = line.stripLeading();
         if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            fenced = !fenced;
            out.append('\n');
            continue;
         }
         out.append(fenced ? "" : inline ? line.replaceAll("`[^`]*`", "``") : line).append('\n');
      }
      return out.toString();
   }

   private static Set<String> anchors(Path file, Map<Path, Set<String>> cache) throws IOException {
      Set<String> known = cache.get(file);
      if (known != null) {
         return known;
      }
      Set<String> found = new HashSet<>();
      Map<String, Integer> seen = new HashMap<>();
      String text = stripCode(Files.readString(file, StandardCharsets.UTF_8), false);
      for (String line : text.split("\\R")) {
         Matcher heading = Pattern.compile("^ {0,3}#{1,6}\\s+(.*?)\\s*#*\\s*$").matcher(line);
         if (heading.matches()) {
            String slug = slug(heading.group(1));
            int n = seen.merge(slug, 1, Integer::sum) - 1;
            found.add(n == 0 ? slug : slug + "-" + n);
         }
         Matcher html = Pattern.compile("<a\\s+(?:name|id)=\"([^\"]+)\"").matcher(line);
         while (html.find()) {
            found.add(html.group(1));
         }
      }
      cache.put(file, found);
      return found;
   }

   private static List<Path> liveDocuments(Path root) throws IOException {
      List<Path> pages = new ArrayList<>();
      try (Stream<Path> walk = Files.walk(root)) {
         walk.filter(Files::isRegularFile).forEach(path -> {
            Path relative = root.relativize(path);
            for (Path part : relative) {
               if (SKIPPED_FOLDERS.contains(part.toString())) {
                  return;
               }
            }
            String name = relative.toString().replace('\\', '/');
            if (name.endsWith(".md") && !HISTORY.matcher(name).matches() && !name.startsWith("docs/wiki/")) {
               pages.add(path);
            }
         });
      }
      pages.sort(null);
      return pages;
   }

   public static void main(String[] args) throws Exception {
      Path root = Path.of(".").toAbsolutePath().normalize();
      List<Path> pages = liveDocuments(root);
      check(pages.size() >= 10, "the live documents are found (" + pages.size() + " pages)");
      check(pages.stream().anyMatch(p -> p.getFileName().toString().equals("README.md")), "the README is one of them");
      check(pages.stream().noneMatch(p -> HISTORY.matcher(root.relativize(p).toString().replace('\\', '/')).matches()),
         "the milestone history is not");

      Map<Path, Set<String>> cache = new HashMap<>();
      List<String> broken = new ArrayList<>();
      int links = 0;
      for (Path page : pages) {
         String shown = root.relativize(page).toString().replace('\\', '/');
         String text = stripCode(Files.readString(page, StandardCharsets.UTF_8), true);
         Matcher m = LINK.matcher(text);
         while (m.find()) {
            String target = m.group(1) != null ? m.group(1) : m.group(2);
            if (target.matches("(?i)^[a-z][a-z0-9+.-]*:.*") || target.startsWith("//")) {
               continue;
            }
            links++;
            String path = target;
            String anchor = null;
            int hash = target.indexOf('#');
            if (hash >= 0) {
               path = target.substring(0, hash);
               anchor = target.substring(hash + 1);
            }
            int query = path.indexOf('?');
            if (query >= 0) {
               path = path.substring(0, query);
            }
            Path destination = path.isEmpty() ? page : page.getParent().resolve(java.net.URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8)).normalize();
            if (!path.isEmpty() && !Files.exists(destination)) {
               broken.add(shown + " -> " + target + " (no such file)");
               continue;
            }
            if (anchor != null && !anchor.isEmpty() && Files.isRegularFile(destination) && destination.toString().endsWith(".md")) {
               String wanted = java.net.URLDecoder.decode(anchor, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
               if (!anchors(destination, cache).contains(wanted) && !wanted.matches("l\\d+(-l\\d+)?")) {
                  broken.add(shown + " -> " + target + " (no such heading)");
               }
            }
         }
      }
      check(links > 50, "the links were read (" + links + " relative links)");
      broken.forEach(line -> System.out.println("  broken: " + line));
      check(broken.isEmpty(), "no relative link or heading link is broken (" + broken.size() + " broken)");

      // the anchor rule, on headings that have caused trouble elsewhere
      check(slug("What it proves").equals("what-it-proves"), "a heading becomes a lower case, hyphenated anchor");
      check(slug("1. Set up (Windows)").equals("1-set-up-windows"), "numbers stay, punctuation goes");
      check(slug("`run.ps1` and **run.sh**").equals("runps1-and-runsh"), "code and emphasis marks are dropped");

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }
}
