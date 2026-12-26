import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M34b: the second-word scan of docs/GLOSSARY.md. One word for one thing in the language files and the Wiki, in both
 * languages: no word from the glossary's "Not used" column, one tone-mark style in Vietnamese, no leftover "(s)", no
 * Vietnamese text that is not NFC or ends in a space, and the same outcome words in the chat history and in Recent runs.
 * It cannot tell whether a text reads naturally; that is the close read of docs/M34_POLISH_SCOPE.md section 5.6.
 */
public final class M34bGlossaryCheck {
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

   private record Text(String file, int line, String text) {
      String where() {
         return this.file + ":" + this.line + ": " + (this.text.length() > 90 ? this.text.substring(0, 90) : this.text);
      }
   }

   private static List<Text> lines(Path path) throws Exception {
      List<Text> out = new ArrayList<>();
      List<String> all = Files.readAllLines(path, StandardCharsets.UTF_8);
      for (int i = 0; i < all.size(); i++) {
         out.add(new Text(path.toString().replace('\\', '/'), i + 1, all.get(i)));
      }
      return out;
   }

   private static List<Text> wiki(String language) throws Exception {
      List<Text> out = new ArrayList<>();
      try (Stream<Path> files = Files.list(Path.of("docs/wiki/" + language))) {
         for (Path file : files.filter(p -> p.toString().endsWith(".md")).sorted().toList()) {
            out.addAll(lines(file));
         }
      }
      return out;
   }

   /** The lines that contain any of the patterns, as a short list for the failure message. */
   private static List<String> hits(List<Text> texts, Pattern pattern) {
      List<String> out = new ArrayList<>();
      for (Text text : texts) {
         if (pattern.matcher(text.text()).find() && out.size() < 4) {
            out.add(text.where());
         }
      }
      return out;
   }

   private static void forbid(String what, List<Text> texts, String regex) {
      List<String> found = hits(texts, Pattern.compile(regex));
      check(found.isEmpty(), what, found);
   }

   /** The four words under each "outcome:" key, in file order: failed, ran, skipped, stopped. */
   private static List<String> outcomes(List<Text> texts) {
      List<String> out = new ArrayList<>();
      Pattern value = Pattern.compile("^\\s+(failed|ran|skipped|stopped): \"(.*)\"$");
      boolean inside = false;
      for (Text text : texts) {
         if (text.text().trim().equals("outcome:")) {
            inside = true;
            out.add("|");
            continue;
         }
         if (inside) {
            Matcher m = value.matcher(text.text());
            if (m.matches()) {
               out.add(m.group(1) + "=" + m.group(2));
            } else {
               inside = false;
            }
         }
      }
      return out;
   }

   public static void main(String[] args) throws Exception {
      List<Text> en = lines(Path.of("src/main/resources/lang/en.yml"));
      List<Text> vi = lines(Path.of("src/main/resources/lang/vi.yml"));
      List<Text> wikiEn = wiki("en");
      List<Text> wikiVi = wiki("vi");
      List<Text> english = new ArrayList<>(en);
      english.addAll(wikiEn);
      List<Text> vietnamese = new ArrayList<>(vi);
      vietnamese.addAll(wikiVi);

      System.out.println("-- English: one word for one thing");
      forbid("no \"(s)\" plural is left in a language file or a Wiki page (http(s) is an address)", english, "(?<!http)(?<=\\w)\\(s\\)");
      forbid("the button is \"Review & apply\", never \"Review and apply\"", english, "Review and apply");
      forbid("a subcommand is one word", english, "(?i)sub-command|sub command");
      forbid("an addon is \"addon\", never \"add-on\"", english, "(?i)\\badd-on");
      forbid("no line of the English language file ends in whitespace", en, "[ \\t]$");

      System.out.println("-- Vietnamese: the terms of the glossary");
      forbid("a file is \"file\", never \"tệp\" or \"tập tin\"", vietnamese, "(?i)\\btệp\\b|tập tin");
      forbid("a definition is \"định nghĩa\", never \"mục cấu hình\"", vietnamese, "(?i)mục cấu hình");
      forbid("reloading is \"tải lại\", never \"nạp lại\"", vietnamese, "(?i)nạp lại");
      forbid("the button is \"Xem lại & áp dụng\" when it is named", vietnamese, "Xem lại và áp dụng");
      forbid("a Minecraft server is \"server\", and \"máy chủ\" is the host machine (\"máy chủ backend\", \"chuyển máy chủ\" are the wrong way round)", vietnamese,
         "(?i)máy chủ (backend|lobby|đích)|(chuyển|sang|đến) máy chủ (khác|đích)|chuyển máy chủ|\\bserver web\\b");
      forbid("a count of runs is \"lần chạy\", never \"lượt chạy\"", vietnamese, "lượt chạy");
      forbid("a cooldown is \"thời gian chờ\", never \"thời gian hồi\"", vietnamese, "(?i)thời gian hồi");

      System.out.println("-- Vietnamese: one tone-mark style (the old one: xoá, hoà, huỷ, tuỳ)");
      forbid("no open syllable has the tone on the first vowel (hòa, khóa, tùy, hủy ...)", vietnamese,
         "(?i)[\u00f2\u00f3\u1ecf\u00f5\u1ecd][ae](?![\\p{L}])|(?<!q)[\u00f9\u00fa\u1ee7\u0169\u1ee5]y(?![\\p{L}])");

      System.out.println("-- Vietnamese: the text is clean");
      List<String> notNfc = new ArrayList<>();
      List<String> trailing = new ArrayList<>();
      for (Text text : vietnamese) {
         if (!Normalizer.isNormalized(text.text(), Normalizer.Form.NFC)) {
            notNfc.add(text.where());
         }
         if (text.text().endsWith(" ") || text.text().contains("\t")) {
            trailing.add(text.where());
         }
      }
      check(notNfc.isEmpty(), "every Vietnamese text is NFC (one code point per letter)", notNfc.subList(0, Math.min(4, notNfc.size())));
      check(trailing.isEmpty(), "no line ends in whitespace or holds a tab", trailing.subList(0, Math.min(4, trailing.size())));

      System.out.println("-- the same outcome words in chat history and in Recent runs");
      for (String[] pair : new String[][] {{"English", "en"}, {"Vietnamese", "vi"}}) {
         List<String> words = outcomes("en".equals(pair[1]) ? en : vi);
         int split = words.lastIndexOf("|");
         List<String> chat = words.subList(1, split);
         List<String> web = words.subList(split + 1, words.size());
         check(!chat.isEmpty() && chat.equals(web), pair[0] + ": /vc history and Weditor's Recent runs say " + chat, web);
      }

      System.out.println("-- the glossary page and the texts agree");
      String glossary = Files.readString(Path.of("docs/GLOSSARY.md"), StandardCharsets.UTF_8);
      String viYml = String.join("\n", vi.stream().map(Text::text).toList());
      for (String term : new String[] {"Xem lại & áp dụng", "Xem thay đổi", "bản nháp", "định nghĩa", "chạy thử", "lần chạy gần đây", "tải lại"}) {
         check(glossary.toLowerCase().contains(term.toLowerCase()) && viYml.toLowerCase().contains(term.toLowerCase()),
            "\"" + term + "\" is in the glossary and in lang/vi.yml", "");
      }

      System.out.println("\nM34bGlossaryCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
