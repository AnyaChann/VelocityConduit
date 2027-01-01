import com.bachcter.velocityconduit.commands.WindowPeek;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.game.MenuLook.Click;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.i18n.Messages;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** M44c, a menu changed on the chest itself: every press does what it says, one step at a time, and nothing of the menu gets lost. */
public class M44ChestCheck {
   private static final String EDITOR = "/velocityconduit editor", OPEN = EDITOR + " action chest command menu 0";
   private static final Pattern RAW = Pattern.compile("\\b(?:chat|ui|diag|preview|runtime)\\.[a-zA-Z]+\\.[a-zA-Z.]+|\\{[a-z]+}");
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      for (String language : List.of("vi", "en")) {
         Messages.install(LanguageCatalog::bundled, () -> new Messages.Settings(language, true));
         words(language);
      }
      moving();
      sheet();
      tools();
      choosing();
      guards();
      older();
      fresh();
      System.out.println("\nM44ChestCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void check(boolean good, String what) {
      if (good) {
         passed++;
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }

   private static final EditorActor ACTOR = new EditorActor() {
      @Override
      public java.util.UUID id() {
         return new java.util.UUID(0L, 0L);
      }

      @Override
      public boolean hasPermission(String node) {
         return true;
      }
   };

   private static Map<?, ?> menu(M44PagesCheck.Env env) {
      return (Map<?, ?>)((List<?>)env.browser.written(ACTOR, DraftTarget.Kind.COMMAND, "menu", "").get("actions")).get(0);
   }

   private static List<?> items(M44PagesCheck.Env env) {
      return (List<?>)menu(env).get("items");
   }

   /** What is written for the item at a place of the file. */
   private static String at(M44PagesCheck.Env env, String slot) {
      return items(env).stream().filter(one -> String.valueOf(((Map<?, ?>)one).get("slot")).equals(slot)).map(String::valueOf).findFirst().orElse("");
   }

   private static int steps(M44PagesCheck.Env env) {
      var pending = env.browser.pending(ACTOR, DraftTarget.Kind.COMMAND, "menu");
      return pending == null ? 0 : pending.session().steps();
   }

   /** Slots as one counts them, from 1. */
   private static void left(WindowPeek screen, int slot) {
      screen.click(slot - 1, Click.LEFT);
   }

   private static void right(WindowPeek screen, int slot) {
      screen.click(slot - 1, Click.RIGHT);
   }

   private static void tool(WindowPeek screen, String name) {
      int slot = screen.chest.slots() + 27;
      while (!screen.says(slot).contains(": " + name + "\n")) {
         if (++slot >= screen.chest.slots() + 36) {
            throw new IllegalStateException("no tool " + name);
         }
      }
      screen.click(slot, Click.LEFT);
   }

   private static void words(String language) throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      env.press(OPEN);
      StringBuilder all = new StringBuilder();
      for (int slot = 0; slot < screen.chest.slots() + 36; slot++) {
         all.append(screen.says(slot)).append('\n');
      }
      left(screen, 1);
      if (screen.dialog == null) {
         for (int slot = 0; slot < screen.chest.slots() + 36; slot++) {
            all.append(screen.says(slot)).append('\n');
         }
      }
      env.press(OPEN);
      left(screen, 11);
      all.append(screen.words());
      var raw = RAW.matcher(all.toString().replace("{language}", ""));
      check(!raw.find() && all.length() > 800, language + ": every word of it is there");
      if (language.equals("vi")) {
         System.out.println(all.substring(0, 900));
      }
   }

   private static void moving() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      check(env.press(EDITOR + " show command menu").runs.contains(OPEN), "a menu in a list of actions opens as a chest");
      env.player.sheet = new M44PagesCheck.Sheet();
      env.press(OPEN);
      check(screen.chest != null && screen.chest.rows() == 4 && screen.chest.tray().size() == 36 && env.player.sheet.messages == 0, "the chest stands there with its tray, and nothing is written in the chat");
      check(screen.says(10).contains("The show") && screen.says(10).contains("When clicked: 1 action") && screen.says(10).contains("Left: change"), "an item as players see it, and what one can do with it: " + screen.says(10));
      String show = at(env, "11");
      right(screen, 11);
      check(screen.item(10) == null && screen.chest.hand() != null && WindowPeek.plain(screen.chest.hand().name()).equals("The show") && steps(env) == 0, "picked up it hangs on the mouse, and nothing has changed yet");
      check(screen.says(14).contains("change places"), "the others say what a click does then: " + screen.says(14));
      String book = at(env, "15");
      left(screen, 15);
      check(at(env, "15").equals(show.replace("slot=11", "slot=15")) && at(env, "11").equals(book.replace("slot=15", "slot=11")) && steps(env) == 1 && screen.chest.hand() == null, "two items change places in one step: " + at(env, "15"));
      right(screen, 15);
      left(screen, 20);
      check(at(env, "20").equals(show.replace("slot=11", "slot=20")) && at(env, "15").isEmpty() && screen.says(19).contains("The show"), "and go to an empty slot, or to one the border fills");
      right(screen, 20);
      left(screen, 20);
      check(steps(env) == 2 && screen.chest.hand() == null, "put back where it was, it changes nothing");
      right(screen, 1);
      check(screen.chest.hand() != null && screen.chest.hand().names().get(0).contains("glass") && screen.item(0) != null, "of what fills the border one takes one like it: " + screen.chest.hand());
      left(screen, 2);
      check(at(env, "2").contains("glass") && at(env, "border").contains("glass") && steps(env) == 3, "and it lies in front of the border");

      // an item in several slots
      env.press(EDITOR + " action branch command menu 0 set 2 slot 19-22");
      env.press(OPEN);
      right(screen, 20);
      left(screen, 30);
      check(at(env, "19, 21, 22, 30").contains("The show"), "one of many slots moves by itself: " + items(env));
      check(items(env).size() == 9, "and no item is lost: " + items(env).size());
   }

   private static void sheet() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      env.press(OPEN);
      left(screen, 11);
      check(screen.chest == null && screen.words().startsWith("Item in slot 11") && screen.words().contains("<name=") && screen.words().contains("<slot=11>") && screen.words().contains("<amount=1>") && screen.words().contains("<glint=true>"), "a click opens all of an item: " + screen.words());
      int steps = steps(env);
      screen.press("Done");
      check(screen.chest != null && steps(env) == steps, "Done without a change goes back to the chest and changes nothing");
      left(screen, 11);
      screen.press("Done", "name", "<red>New", "lines", "<gray>one\n\n<gray>two", "amount", "5", "glint", "false", "slot", "12-13");
      String now = at(env, "12-13");
      check(now.contains("name=<red>New") && now.contains("amount=5") && !now.contains("glint") && now.contains("two") && now.indexOf("actions=") > now.indexOf("amount=") && steps(env) == steps + 1, "everything that was written is one step: " + now);
      check(screen.says(11).contains("New\none\n\ntwo") && screen.item(11).amount() == 5, "and is seen at once: " + screen.says(11));
      left(screen, 12);
      screen.press("Done", "slot", "twelve");
      check(screen.dialog != null && screen.words().contains("twelve") && screen.words().contains("<slot=twelve>"), "what is no slot is said so in the window: " + screen.words());
      screen.press("Never mind");
      check(screen.chest != null && screen.dialog == null, "never mind leads back to the chest");
      left(screen, 12);
      screen.press("Remove it");
      check(at(env, "12-13").isEmpty() && screen.chest != null, "an item can be removed there");
      tool(screen, "Undo");
      check(!at(env, "12-13").isEmpty() && screen.says(11).contains("New"), "and comes back with Undo");

      left(screen, 12);
      screen.press("Another picture", "name", "<red>Newer");
      check(screen.chest != null && screen.chest.rows() == 6 && at(env, "12-13").contains("Newer"), "what was written before another picture is kept");
      screen.click(screen.find("Back\n"), Click.LEFT);
      check(screen.says(11).contains("Newer"), "one can go back without one");

      left(screen, 12);
      screen.press("When clicked \u00b7 1");
      check(screen.chest == null && env.player.sheet.text().contains("Newer") && env.player.sheet.text().contains("Add an action"), "what it does is a list in the chat: " + env.player.sheet.text());
      env.press(OPEN);
      left(screen, 12);
      screen.press("More settings");
      check(screen.chest == null && env.player.sheet.text().contains("Which click".toLowerCase()) && env.player.sheet.runs.contains(OPEN), "and the rest stands on its page, from where one gets back: " + env.player.sheet.text());

      // two in one slot
      env.press(EDITOR + " action branch command menu 0 copy 2");
      env.press(EDITOR + " action branch command menu 0 set 9 slot 12");
      env.press(OPEN);
      check(screen.says(11).contains("2 items lie here"), "several in one slot are told: " + screen.says(11));
      left(screen, 12);
      screen.press("The next one in this slot");
      check(screen.dialog != null && screen.words().contains("<slot=12>"), "and each can be reached: " + screen.words());
   }

   private static void tools() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      env.press(OPEN);
      tool(screen, "One row more");
      tool(screen, "One row more");
      tool(screen, "One row more");
      check(screen.chest.rows() == 6 && String.valueOf(menu(env).get("rows")).equals("6") && steps(env) == 2, "six rows are the most");
      tool(screen, "One row less");
      tool(screen, "One row less");
      check(at(env, "32").contains("Close") && steps(env) == 0, "rows with nothing in them go alone, and it is as it was");
      tool(screen, "One row less");
      check(at(env, "32").isEmpty() && screen.chest.rows() == 3 && steps(env) == 5, "what lies in the last row goes with it");
      tool(screen, "Undo");
      check(at(env, "32").contains("Close") && screen.chest.rows() == 4, "and comes back with it, in one step");
      tool(screen, "No border");
      check(at(env, "border").isEmpty() && screen.item(0) == null, "the border goes");
      tool(screen, "Border");
      check(at(env, "border").contains("glass") && screen.item(0) != null, "and comes");
      tool(screen, "Title");
      screen.press("Done", "text", "<aqua>Where to?");
      check(menu(env).get("title").equals("<aqua>Where to?") && WindowPeek.plain(screen.chest.title()).equals("Where to?"), "the title is written in a window");
      right(screen, 11);
      tool(screen, "Away with it");
      check(at(env, "11").isEmpty() && screen.chest.hand() == null, "what is held can be thrown away");
      int steps = steps(env);
      tool(screen, "Away with it");
      check(steps(env) == steps, "with nothing in the hand nothing happens");
      screen.click(screen.chest.slots(), Click.LEFT);
      tool(screen, "See it");
      check(screen.looked != null && screen.looked.items().size() == items(env).size() && screen.chest != null, "it can be looked at as its players see it, and one is back then");
      env.player.sheet = new M44PagesCheck.Sheet();
      tool(screen, "Done");
      check(screen.chest == null && env.player.sheet.text().contains("Where to?") && env.player.sheet.text().contains("Save"), "Done leads to the page, where it is saved: " + env.player.sheet.text());
      env.press(OPEN);
      env.player.sheet = new M44PagesCheck.Sheet();
      screen.leave();
      check(env.player.sheet.text().contains("Where to?") && env.player.sheet.runs.contains(OPEN), "and so does closing it");
   }

   private static void choosing() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      env.press(OPEN);
      screen.click(screen.chest.slots() + 5, Click.LEFT);
      String first = screen.chest.hand().names().get(0);
      check(first.equals("compass"), "what lies below the menu can be taken: " + first);
      right(screen, 21);
      right(screen, 22);
      left(screen, 23);
      check(at(env, "21").contains("compass") && at(env, "22").contains("compass") && at(env, "23").contains("compass") && at(env, "23").contains("Tell us") && screen.chest.hand() == null,
         "the right button puts down one after another, and on an item it is its picture that changes: " + at(env, "23"));
      check(screen.says(20).contains("Nothing happens on a click") && at(env, "21").equals("{slot=21, item=compass}"), "a new item has the name of the game: " + at(env, "21"));

      left(screen, 10 + 9 * 2);
      if (screen.chest == null || screen.chest.rows() != 6) { // the border lies there
         env.press(OPEN);
         tool(screen, "No border");
         left(screen, 28);
      }
      check(screen.chest.rows() == 6 && screen.says(0).contains("put it into slot 28"), "a click on an empty slot asks for an item: " + screen.says(0));
      tool(screen, "Find an item");
      screen.press("Done", "text", "diamond sword");
      check(screen.item(0).names().get(0).equals("diamond_sword") && screen.item(1) == null, "a search finds it by its words");
      left(screen, 1);
      check(screen.dialog != null && at(env, "28").contains("diamond_sword") && screen.words().contains("<slot=28>"), "it lies there then, and one can write on it at once");
      screen.press("Never mind");
      tool(screen, "All items");
      check(screen.find("1 / ") > 0 || screen.item(0).names().get(0).equals("diamond_sword"), "all items have pages");
      tool(screen, "Find an item");
      screen.press("Done", "text", "");
      int page = screen.find("1 / ");
      check(page > 0, "without words everything is there");
      String before = screen.says(0);
      screen.click(screen.find("Further"), Click.LEFT);
      check(!screen.says(0).equals(before) && screen.find("2 / ") > 0, "the next page");
      left(screen, 3);
      check(screen.chest.hand() != null && screen.chest.rows() == 4, "taken from there it hangs on the mouse");

      Messages.install(LanguageCatalog::bundled, () -> new Messages.Settings("vi", true));
      env.press(OPEN);
      env.press(EDITOR + " chest find ki\u1ebfm kim c\u01b0\u01a1ng");
      check(screen.item(0) != null && screen.item(0).names().get(0).equals("diamond_sword"), "also by the words of one's own language: " + screen.says(0));
      Messages.install(LanguageCatalog::bundled, () -> new Messages.Settings("en", true));
   }

   private static void guards() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      env.press(OPEN);
      right(screen, 11);
      env.press(EDITOR + " action branch command menu 0 delete 2");
      int steps = steps(env);
      left(screen, 15);
      check(steps(env) == steps && screen.chest.hand() == null && at(env, "15").contains("Handbook"), "a menu that was changed elsewhere is shown, not changed by a press meant for another");
      left(screen, 15);
      env.press(EDITOR + " action branch command menu 0 delete 1");
      screen.press("Done", "name", "Mine");
      check(screen.words().contains("changed elsewhere") && screen.words().contains("<name=Mine>") && !items(env).toString().contains("Mine"), "what was written into a window is not written over it either: " + screen.words());

      env = new M44PagesCheck.Env();
      screen = WindowPeek.on(env.editor);
      env.press(OPEN);
      env.player.looksOnly = true;
      right(screen, 11);
      left(screen, 20);
      check(steps(env) == 0, "who may not change it any more cannot do it on a chest that is still open");
      env.player.sheet = new M44PagesCheck.Sheet();
      screen = WindowPeek.on(env.editor);
      env.press(OPEN);
      check(screen.chest == null && env.player.sheet.text().contains("Our network"), "and gets a page to look at");

      env = new M44PagesCheck.Env();
      screen = WindowPeek.on(env.editor);
      env.press(OPEN);
      env.press(EDITOR + " action delete command menu 0");
      env.player.sheet = new M44PagesCheck.Sheet();
      left(screen, 15);
      check(screen.chest == null && env.player.sheet.messages > 0, "a menu that is gone closes");

      env = new M44PagesCheck.Env();
      screen = WindowPeek.on(env.editor);
      env.press(EDITOR + " set command feedback cooldown 9s");
      env.press(OPEN);
      env.player.sheet = new M44PagesCheck.Sheet();
      right(screen, 11);
      left(screen, 20);
      check(screen.chest == null && env.player.sheet.text().contains("changes of feedback are not saved"), "changes of something else that wait are said, with a way to them: " + env.player.sheet.text());
   }

   /** Games with chests and without dialogs, and a proxy that cannot show either. */
   private static void older() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      screen.dialogs = false;
      env.press(OPEN);
      right(screen, 11);
      left(screen, 20);
      check(at(env, "20").contains("The show"), "moving works in every game");
      env.player.sheet = new M44PagesCheck.Sheet();
      left(screen, 20);
      check(screen.chest == null && env.player.sheet.text().contains("Slot 20: The show") && env.player.sheet.faults().isEmpty(), "one item is a page in the chat there: " + env.player.sheet.text());
      env.press(OPEN);
      tool(screen, "All items");
      env.player.sheet = new M44PagesCheck.Sheet();
      tool(screen, "Find an item");
      check(screen.chest == null && env.player.sheet.types.stream().anyMatch(one -> one.equals(EDITOR + " chest find ")), "a search is typed: " + env.player.sheet.types);
      env.press(EDITOR + " chest find golden apple");
      check(screen.chest != null && screen.item(0).names().get(0).equals("golden_apple"), "and the chest opens again with it");

      screen.chests = false;
      env.player.sheet = new M44PagesCheck.Sheet();
      check(env.press(EDITOR + " show command menu").runs.stream().noneMatch(one -> one.contains(" chest ")), "where there are no chests none is offered");
      check(env.press(OPEN).text().contains("Our network"), "and the page opens in its place");
   }

   /** A menu and a dialog made from nothing. */
   private static void fresh() throws Exception {
      M44PagesCheck.Env env = new M44PagesCheck.Env();
      WindowPeek screen = WindowPeek.on(env.editor);
      env.press(EDITOR + " new command games");
      M44PagesCheck.Sheet sheet = env.press(EDITOR + " add command games show");
      env.press(sheet.runs.stream().filter(one -> one.contains("write action add command games menu")).findFirst().orElseThrow());
      screen.press("Done", "title", "<gold>Games");
      check(screen.chest != null && WindowPeek.plain(screen.chest.title()).equals("Games") && screen.chest.items().isEmpty(), "a new menu asks for its title and opens empty");
      screen.click(screen.chest.slots() + 8, Click.LEFT);
      left(screen, 14);
      String file = String.valueOf(env.browser.written(ACTOR, DraftTarget.Kind.COMMAND, "games", ""));
      check(file.contains("items=[{slot=14, item=paper}]"), "its first item is two clicks: " + file);

      env.press(EDITOR + " new trigger ask");
      env.press(EDITOR + " action add trigger ask dialog A question");
      check(env.player.sheet.text().contains("Dialog") && env.player.sheet.text().contains("button"), "a new dialog goes on with what it is made of: " + env.player.sheet.text());
      String add = " action branch trigger ask 0 add ";
      env.press(EDITOR + add + "field What is it?");
      check(env.player.sheet.text().contains("what_is_it"), "a field gets a name of its own, out of its words: " + env.player.sheet.text());
      env.press(EDITOR + " action show trigger ask 0");
      env.press(env.player.sheet.runs.stream().filter(one -> one.contains("write action branch trigger ask 0 add choice")).findFirst().orElseThrow());
      screen.press("Done", "text", "What is it?", "options", "This\nThat");
      env.press(EDITOR + add + "button <green>Send");
      file = String.valueOf(env.browser.written(ACTOR, DraftTarget.Kind.TRIGGER, "ask", ""));
      check(file.contains("field=what_is_it") && file.contains("choice=what_is_it_2") && file.contains("options=[This, That]") && file.contains("button=<green>Send"), "parts of every kind: " + file);
      check(env.browser.pending(ACTOR, DraftTarget.Kind.TRIGGER, "ask") != null && env.press(EDITOR + " review trigger").text().contains("Save"), "and it can be saved");
      env.press(EDITOR + " action if trigger ask 0 parts.1.if");
      check(env.press(EDITOR + " action part trigger ask 0 parts.9").text().contains("Dialog"), "a part that is not there leads to the dialog");
   }
}
