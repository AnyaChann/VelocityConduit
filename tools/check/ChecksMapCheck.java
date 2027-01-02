import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M35b: the map of the checks, tools/check/README.md, is generated from the one-line header each check program opens
 * with, and this check fails when a program has no header or when the page is not what the headers say. Refresh the
 * page after changing a header with {@code VC_UPDATE_FIXTURES=1}. It also fails when run.sh or run.ps1 leaves a program
 * out: a new check that only one's own machine runs would stop every part of CI, as it did for 1.11.0.
 */
public final class ChecksMapCheck {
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

   /** What a Node program needs, by file name; a program not listed needs Node alone. */
   private static final Map<String, String> NEEDS = Map.ofEntries(
      Map.entry("web-validation-runtime.cjs", "Node, jsdom"),
      Map.entry("web-browser-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-m15-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-m16-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-m38-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-m40-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-overview-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-start-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-parts-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-show-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-text-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-jobs-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-long-acceptance.cjs", "Node, playwright with Chromium"),
      Map.entry("web-many-acceptance.cjs", "Node, playwright with Chromium"),
      Map.entry("web-details-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-simple-acceptance.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-polish-sweep.cjs", "Node, playwright with Chromium, axe-core"),
      Map.entry("web-relay-acceptance.cjs", "Node, playwright with Chromium, the compiled checks"),
      Map.entry("wiki-site-acceptance.cjs", "Node, playwright with Chromium"),
      Map.entry("real-proxy-acceptance.cjs", "a real Velocity proxy and the plugin jar (not run by the suite)"),
      Map.entry("web-layout-snapshot.cjs", "Node, playwright with Chromium (not run by the suite)"));

   private static String clean(String text) {
      String out = text
         .replaceAll("\\{@(?:code|link|linkplain)\\s+([^}]*)\\}", "$1")
         .replaceAll("</?[a-zA-Z][^>]*>", " ")
         .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
         .replaceAll("\\s+", " ")
         .trim();
      return out.replaceAll("^#\\s*", "");
   }

   /** The first sentence of a header, at most 240 characters. */
   private static String firstSentence(String text) {
      String cleaned = clean(text);
      Matcher end = Pattern.compile("(?<![A-Za-z]\\.[a-z])(?<!e\\.g)(?<!i\\.e)(?<=[a-z0-9)`'\"])\\.(?=\\s+[A-Z(]|$)").matcher(cleaned);
      String sentence = end.find() ? cleaned.substring(0, end.start() + 1) : cleaned;
      if (sentence.length() < 40 && end.find()) {
         // a label such as "M13F F9 drift suite." says nothing alone: take the next sentence too
         sentence = cleaned.substring(0, end.start() + 1);
      }
      if (sentence.length() > 240) {
         int cut = sentence.lastIndexOf(' ', 237);
         sentence = sentence.substring(0, cut > 100 ? cut : 237) + "...";
      }
      return sentence;
   }

   private static String javaHeader(String source, String className) {
      Matcher m = Pattern.compile("/\\*\\*(.*?)\\*/\\s*(?:@\\w+(?:\\([^)]*\\))?\\s*)*(?:public\\s+)?(?:final\\s+)?(?:abstract\\s+)?class\\s+" + className + "\\b", Pattern.DOTALL).matcher(source);
      if (!m.find()) {
         return "";
      }
      StringBuilder out = new StringBuilder();
      for (String line : m.group(1).split("\\R")) {
         out.append(line.replaceFirst("^\\s*\\*\\s?", "")).append(' ');
      }
      return firstSentence(out.toString());
   }

   private static String nodeHeader(String source) {
      StringBuilder out = new StringBuilder();
      boolean started = false;
      for (String line : source.split("\\R")) {
         String trimmed = line.trim();
         if (trimmed.startsWith("//")) {
            started = true;
            String text = trimmed.replaceFirst("^//\\s?", "");
            if (text.isEmpty() && out.length() > 0) {
               break;
            }
            out.append(text).append(' ');
         } else if (started) {
            break;
         }
      }
      return firstSentence(out.toString());
   }

   private record Program(String file, String summary, String needs) {
   }

   private static String row(Program program) {
      return "| `" + program.file() + "` | " + program.summary().replace("|", "\\|") + " | " + program.needs() + " |\n";
   }

   private static void table(StringBuilder page, String title, String intro, List<Program> programs) {
      if (programs.isEmpty()) {
         return;
      }
      page.append("## ").append(title).append("\n\n").append(intro).append("\n\n");
      page.append("| Program | What it proves | Needs |\n| --- | --- | --- |\n");
      programs.forEach(program -> page.append(row(program)));
      page.append('\n');
   }

   public static void main(String[] args) throws Exception {
      Path dir = Path.of("tools/check");
      List<Program> pure = new ArrayList<>();
      List<Program> runtime = new ArrayList<>();
      List<Program> web = new ArrayList<>();
      List<Program> tools = new ArrayList<>();
      List<String> withoutHeader = new ArrayList<>();
      int programs = 0;

      List<Path> files;
      try (Stream<Path> listing = Files.list(dir)) {
         files = listing.filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".cjs")).sorted(java.util.Comparator.comparing((Path p) -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT)).thenComparing(p -> p.getFileName().toString())).toList(); // the same order on Windows (which ignores case) and Linux
      }

      for (Path file : files) {
         String name = file.getFileName().toString();
         String source = Files.readString(file, StandardCharsets.UTF_8);
         programs++;
         String summary = name.endsWith(".java") ? javaHeader(source, name.substring(0, name.length() - 5)) : nodeHeader(source);
         if (summary.length() < 25) {
            withoutHeader.add(name);
            continue;
         }
         if (name.endsWith("Check.java")) {
            pure.add(new Program(name, summary, "Java only"));
         } else if (name.endsWith("Runtime.java")) {
            runtime.add(new Program(name, summary, "Java only"));
         } else if (name.endsWith(".cjs") && NEEDS.containsKey(name)) {
            (NEEDS.get(name).contains("not run by the suite") ? tools : web).add(new Program(name, summary, NEEDS.get(name)));
         } else {
            tools.add(new Program(name, summary, name.endsWith(".cjs") ? "Node" : "Java only"));
         }
      }

      check(withoutHeader.isEmpty(), "every check program opens with a header that says what it proves (" + programs + " programs)", withoutHeader);

      StringBuilder page = new StringBuilder();
      page.append("# The checks\n\n");
      page.append("What each program in `tools/check/` proves, one line each. This page is generated from the header every program opens\n");
      page.append("with, by `ChecksMapCheck`, which fails when a program has no header or when this page is out of date. After changing a\n");
      page.append("header, refresh it with `VC_UPDATE_FIXTURES=1` (see the [contributing guide](../../CONTRIBUTING.md)).\n\n");
      page.append("`run.ps1` and `run.sh` run all of these; `run.sh` can run a part of them (`VC_STEPS`, see the guide), and\n");
      page.append("the programs marked *not run by the suite* are started by hand.\n\n");
      table(page, "Logic checks", "Java, no proxy. Each prints one `ok` or `FAIL` line per assertion and exits non-zero on a failure.", pure);
      table(page, "Runtime checks", "Java, run unchanged on Adventure 4.x and 5.x (and on the oldest and newest supported Velocity), so a method that moved between them fails here and not on a server.", runtime);
      table(page, "Browser and Wiki checks", "Node. They drive the real Weditor page, or the public Wiki, in a real Chromium against the dev mock server. With the tools missing they print `SKIP` and exit 0.", web);
      table(page, "Tools and helpers", "Not checks: measurements, shared helpers and readers the checks use.", tools);
      String expected = page.toString();

      Path readme = dir.resolve("README.md");
      if ("1".equals(System.getenv("VC_UPDATE_FIXTURES"))) {
         Files.writeString(readme, expected, StandardCharsets.UTF_8);
         System.out.println("  note  tools/check/README.md refreshed");
      }

      String current = Files.exists(readme) ? Files.readString(readme, StandardCharsets.UTF_8).replace("\r\n", "\n") : "";
      check(current.equals(expected), "tools/check/README.md is what the headers say (refresh it with VC_UPDATE_FIXTURES=1 after changing a header)", current.isEmpty() ? "the page does not exist" : "the page differs");
      check(pure.size() + runtime.size() + web.size() + tools.size() == programs - withoutHeader.size(), "every program is on the page exactly once", "");

      for (String script : List.of("run.sh", "run.ps1")) {
         StringBuilder commands = new StringBuilder();
         for (String line : Files.readString(dir.resolve(script), StandardCharsets.UTF_8).split("\\R")) {
            if (!line.trim().startsWith("#")) {
               commands.append(line).append('\n');
            }
         }
         List<String> leftOut = Stream.of(pure, runtime, web).flatMap(List::stream).map(program -> program.file().replaceFirst("\\.java$", ""))
            .filter(name -> !Pattern.compile("(?<![\\w-])" + Pattern.quote(name) + "(?![\\w-])").matcher(commands).find()).toList();
         check(leftOut.isEmpty(), script + " runs every one of them", leftOut);
      }

      System.out.println("\nChecksMapCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
