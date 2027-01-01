import com.bachcter.velocityconduit.commands.WindowPeek;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.i18n.Messages;
import java.util.List;
import java.util.regex.Pattern;

/** M44c, the chat editor in windows of the game: what is written arrives whole, and nothing gets lost without a word. */
public class M44WindowsCheck {
   private static final String EDITOR = "/velocityconduit editor";
   private static final Pattern RAW = Pattern.compile("\\b(?:chat|ui|diag|preview|runtime)\\.[a-zA-Z]+\\.[a-zA-Z.]+|\\{[a-z]+}");
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      for (String language : List.of("en", "vi")) {
         Messages.install(LanguageCatalog::bundled, () -> new Messages.Settings(language, true));
         everyWindow(language);
      }
      Messages.install(LanguageCatalog::bundled, () -> new Messages.Settings("en", true));
      writing();
      refusals();
      without();
      System.out.println("\nM44WindowsCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   static void check(boolean good, String what) {
      if (good) {
         passed++;
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }

   private static String write(M44PagesCheck.Sheet sheet, String words) {
      return sheet.runs.stream().filter(one -> one.startsWith(EDITOR + " write ") && one.contains(words)).findFirst().orElseThrow(() -> new IllegalStateException("nothing to write \"" + words + "\" on: " + sheet.text() + "\n" + sheet.runs));
   }

   private static String file(M44PagesCheck.Env env, String command) {
      return String.valueOf(env.browser.written(actor(), DraftTarget.Kind.COMMAND, command, ""));
   }

   private static EditorActor actor() {
      return new EditorActor() {
         @Override
         public java.util.UUID id() {
            return new java.util.UUID(0L, 0L);
         }

         @Override
         public boolean hasPermission(String node) {
            return true;
         }
      };
   }

   /** Each window there is on the pages of the default files: it opens, says nothing raw, and asks for something. */
   private static void everyWindow(String language) throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      java.util.Set<String> seen = new java.util.LinkedHashSet<>(List.of(EDITOR)), asked = new java.util.LinkedHashSet<>();
      java.util.Deque<String> open = new java.util.ArrayDeque<>(seen);
      java.util.List<String> faults = new java.util.ArrayList<>();
      while (!open.isEmpty() && seen.size() < 1500) {
         String page = open.poll();
         M44PagesCheck.Sheet sheet = env.press(page);
         sheet.faults().forEach(one -> faults.add(page + ": " + one));
         sheet.types.stream().filter(one -> !page.contains(" help")).forEach(one -> faults.add(page + " types " + one));
         for (String run : sheet.runs) {
            String rest = run.startsWith(EDITOR + " ") ? run.substring(EDITOR.length() + 1) : "";
            if (rest.startsWith("write ") && asked.add(rest)) {
               env.press(page);
               int before = screen.opened;
               M44PagesCheck.Sheet said = env.press(run);
               String words = screen.words();
               if (screen.opened != before + 1 || said.messages > 0) {
                  faults.add(page + " > " + run + ": no window, but " + said.text().strip());
               } else if (RAW.matcher(words.replaceAll("<[a-z-]+=(?s:.*?)>", "")).find() || screen.inputs().isEmpty() || screen.buttons().size() < 2) {
                  faults.add(page + " > " + run + ": " + words);
               }
            } else if (rest.matches("(commands|triggers|show|more|tools|actions|subcommands|choose|new|add|if|help|action (show|part|choose|fields)) ?.*") && !rest.matches("if \\S+ \\S+ \\S+ (?!pick).*|choose .* on\\..*") && seen.add(run)) {
               open.add(run);
            }
         }
      }
      check(asked.size() > 150, language + ": many things can be written (" + asked.size() + ", on " + seen.size() + " pages)");
      check(faults.isEmpty(), language + ": each in a window of its own: " + faults.size() + " " + faults.stream().limit(6).toList());
   }

   private static void writing() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      env.press(write(env.press(EDITOR + " new command"), "new command"));
      screen.press("Done", "text", "hello");
      check(env.player.sheet.text().contains("/hello"), "a name is asked for in a window, and the page comes behind it: " + env.player.sheet.text());

      env.press(write(env.press(EDITOR + " add command hello"), "action add command hello message"));
      check(screen.inputs().get(0) instanceof DialogLook.Field field && field.lines() > 1 && field.wide() > 200, "a message has several lines to write in");
      String text = "<gold>Hello \"you\"\n\nC:\\temp = [fine]\n<gray>  two spaces, \u00fc and \u4f60\u597d";
      screen.press("Look at it", "message", text);
      check(screen.words().contains("Hello \"you\"") && !screen.words().split("<message=")[0].contains("<gold>") && screen.inputs().get(0).start().equals(text), "it can be looked at first, and is still there then: " + screen.words());
      screen.press("Done");
      check(file(env, "hello").contains(text), "every line and letter of it arrives: " + file(env, "hello"));

      env.press(write(env.press(EDITOR + " action show command hello 0"), "message="));
      check(screen.inputs().get(0).start().equals(text), "and is there again the next time");
      int steps = env.browser.pending(actor(), DraftTarget.Kind.COMMAND, "hello").session().steps();
      screen.press("Done");
      check(env.browser.pending(actor(), DraftTarget.Kind.COMMAND, "hello").session().steps() == steps, "Done without a change changes nothing");

      env.press(write(env.press(EDITOR + " show command hello"), "set command hello cooldown"));
      check(screen.inputs().size() == 2, "a cooldown is a slider and a unit: " + screen.words());
      screen.press("Done", "count", "3", "unit", "m");
      check(file(env, "hello").contains("cooldown=3m"), "which make one time: " + file(env, "hello"));
      env.press(write(env.press(EDITOR + " show command hello"), "set command hello cooldown"));
      check(screen.words().contains("<count=3>") && screen.words().contains("<unit=m>"), "and are taken apart again: " + screen.words());
      screen.press("Done", "count", "0");
      check(!file(env, "hello").contains("cooldown"), "0 takes it away");
      env.press(EDITOR + " set command hello cooldown 1h30m");
      env.press(write(env.press(EDITOR + " show command hello"), "set command hello cooldown"));
      check(screen.words().contains("<text=1h30m>"), "what the slider cannot say stays a text: " + screen.words());
      screen.press("Done", "text", "");
      check(!file(env, "hello").contains("cooldown"), "an empty field takes a setting away");

      env.press(write(env.press(EDITOR + " if command hello conditions pick root"), "add root permission"));
      screen.press("Done", "text", "network.vip", "not", "true");
      check(file(env, "hello").contains("not") && file(env, "hello").contains("network.vip"), "a condition can be turned round at once: " + file(env, "hello"));
      env.press(EDITOR + " undo command");
      check(!file(env, "hello").contains("network.vip"), "as one step");

      env.press(write(env.press(EDITOR), "find"));
      screen.press("Done", "text", "hello");
      check(env.player.sheet.text().contains("hello"), "a search is a window too");
   }

   private static void refusals() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      env.press(write(env.press(EDITOR + " new command"), "new command"));
      env.player.sheet = new M44PagesCheck.Sheet();
      screen.press("Done", "text", "two words/x");
      check(screen.words().contains("<text=two words/x>") && env.player.sheet.messages == 0, "a name that cannot be comes back with why: " + screen.words());
      screen.press("Done", "text", "menu");
      check(screen.words().contains("menu") && screen.dialog != null, "and so does one that is taken: " + screen.words());
      screen.press("Never mind");
      check(screen.dialog == null, "until one leaves it");

      env.press(write(env.press(EDITOR + " show command menu"), "set command menu cooldown"));
      env.browser.setCommandField(actor(), DraftTarget.Kind.COMMAND, "menu", "permission", "network.menu");
      screen.press("Done", "count", "9");
      check(screen.words().contains("changed elsewhere") && screen.words().contains("<count=9>") && !file(env, "menu").contains("cooldown"), "a change from elsewhere is not written over unseen: " + screen.words());
      screen.press("Done");
      check(file(env, "menu").contains("cooldown=9s") && file(env, "menu").contains("network.menu"), "both are kept when one says so: " + file(env, "menu"));

      env.press(write(env.press(EDITOR + " show command menu"), "set command menu cooldown"));
      env.player.looksOnly = true;
      screen.press("Done", "count", "20");
      check(!file(env, "menu").contains("20s"), "who may not change it any more cannot do it with a window that is still open");
   }

   /** Games without dialogs, and people who want none. */
   private static void without() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      check(env.press(EDITOR).text().contains("Windows"), "the first page says how one writes");
      M44PagesCheck.Sheet sheet = env.press(EDITOR + " windows off");
      check(sheet.text().contains("chat box") && sheet.types.stream().anyMatch(one -> one.contains(" find ")), "windows can be switched off: " + sheet.text());
      env.press(EDITOR + " windows on");
      check(env.press(EDITOR).types.isEmpty(), "and on again");

      screen.dialogs = false;
      check(!env.press(EDITOR).text().contains("Windows"), "an older game has nothing to switch");
      env.press(EDITOR + " new command hello");
      env.press(EDITOR + " action add command hello message message=\"one\ntwo\"");
      sheet = env.press(EDITOR + " action show command hello 0");
      sheet = env.press(write(sheet, "message="));
      check(sheet.text().contains("cannot hold") && sheet.faults().isEmpty() && sheet.runs.contains("/velocityconduit weditor at command hello") && sheet.types.stream().anyMatch(one -> one.endsWith("message=")),
         "a text of two lines is not put into its chat box but explained: " + sheet.text() + sheet.types);
      check(env.press(EDITOR + " write set command nobody cooldown").text().contains("not there any more"), "and what is gone is said to be gone");
   }
}
