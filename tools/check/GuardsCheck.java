import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.WaitingRuns;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.editor.BackupService;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunContext;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.bachcter.velocityconduit.util.SafeText;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * What an owner makes may be as large as they like; what must hold then is checked here. A text never throws a player out, a
 * file that cannot be read never stops the others, a wait never keeps a player who left, and nothing takes longer with the
 * square of its size. Needs no proxy. Prints one line per check, exit code 1 on failure.
 */
public class GuardsCheck {
   private static int passed;
   private static int failed;
   private static final String SAY = "    actions:\n      - type: message\n        message: hi\n";

   private interface Body {
      void run() throws Exception;
   }

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      section("texts: every client reads what it is sent", GuardsCheck::texts);
      section("texts: a long one in an old client's chat", GuardsCheck::parts);
      section("waiting: no player is kept, and there is always room for the others", GuardsCheck::waiting);
      section("files: one that cannot be read does not stop the others", GuardsCheck::files);
      section("chains: thousands of triggers in a row", GuardsCheck::chains);
      section("comparing: only what changed counts", GuardsCheck::comparing);
      section("words: times and long values", GuardsCheck::words);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- texts

   private static int depth(Component text) {
      record At(Component text, int depth) {
      }
      ArrayDeque<At> open = new ArrayDeque<>(List.of(new At(text, 1)));
      int deepest = 0;
      while (!open.isEmpty()) {
         At at = open.pop();
         deepest = Math.max(deepest, at.depth());
         for (Component child : at.text().children()) open.push(new At(child, at.depth() + 1));
      }
      return deepest;
   }

   private static String plain(Component text) {
      return PlainTextComponentSerializer.plainText().serialize(text);
   }

   private static int json(Component text) {
      return GsonComponentSerializer.gson().serialize(text).length();
   }

   private static void texts() {
      int tags = 8_192;
      StringBuilder picture = new StringBuilder();
      StringBuilder letters = new StringBuilder();
      for (int i = 0; i < tags; i++) {
         picture.append(String.format("<#%06x>", i * 97 % 0xffffff)).append((char)('a' + i % 26));
         letters.append((char)('a' + i % 26));
      }

      Component drawn = SafeText.flat(MessageFormatParser.deserialize(picture.toString())); // Java is warm after this one
      long at = System.nanoTime();
      SafeText.flat(MessageFormatParser.deserialize(picture + "!"));
      long took = millis(at);
      check(depth(drawn) <= 60, "8,192 colours that are never closed reach the client nested " + depth(drawn) + " deep, not 8,192");
      check(plain(drawn).contentEquals(letters), "with every letter in its place");
      check(took < 10_000, "in " + took + " ms");

      Component greeting = MessageFormatParser.deserialize("<gold>Hello <bold>Steve</bold></gold>, welcome");
      check(SafeText.flat(greeting) == greeting && SafeText.fit(greeting, player(ProtocolVersion.MINECRAFT_1_8, true)) == greeting, "an ordinary text is sent as it is");

      Component title = Component.text("é".repeat(40_000));
      Component flat = SafeText.flat(title);
      int longest = flat.children().stream().mapToInt(piece -> plain(piece).getBytes(StandardCharsets.UTF_8).length).max().orElse(Integer.MAX_VALUE);
      check(longest <= 65_535 && plain(flat).equals(plain(title)), "a title of 80,000 bytes goes in pieces of at most 65,535 (" + longest + ")");

      StringBuilder pairs = new StringBuilder();
      for (int i = 0; i < 20_000; i++) pairs.append("\uD83D\uDE00");
      Component faces = SafeText.flat(Component.text("x" + pairs));
      check(faces.children().stream().map(GuardsCheck::plain).noneMatch(piece -> Character.isHighSurrogate(piece.charAt(piece.length() - 1))), "no picture character is cut in half");

      Component long1 = Component.text("word \"quoted\" ".repeat(50_000));
      for (Map.Entry<ProtocolVersion, Integer> client : Map.of(ProtocolVersion.MINECRAFT_1_8, 32_767, ProtocolVersion.MINECRAFT_1_13, 262_144, ProtocolVersion.MINECRAFT_1_20_2, 262_144).entrySet()) {
         Component fitted = SafeText.fit(long1, player(client.getKey(), true));
         check(json(fitted) <= client.getValue() && !plain(fitted).isEmpty(), "where there is room for one text, " + client.getKey() + " gets " + json(fitted) + " of the " + client.getValue() + " letters it reads");
      }
   }

   private static void parts() {
      StringBuilder lines = new StringBuilder();
      for (int i = 0; i < 6_000; i++) lines.append("line ").append(i).append(i < 5_999 ? "\n" : "");
      Component text = Component.text(lines.toString());
      SafeText.Chat chat = new SafeText.Chat(text);
      List<Component> now = chat.forPlayer(player(ProtocolVersion.MINECRAFT_1_21, true));
      check(now.size() == 1 && now.get(0) == text, "a client that reads it gets one message");
      List<Component> old = chat.forPlayer(player(ProtocolVersion.MINECRAFT_1_8, true));
      check(old.size() > 1 && old.stream().allMatch(part -> json(part) <= 32_767), "an old client gets it in " + old.size() + " messages it can read");
      check(String.join("\n", old.stream().map(GuardsCheck::plain).toList()).contentEquals(lines), "parted at the ends of lines, with nothing lost");
      check(chat.forPlayer(player(ProtocolVersion.MINECRAFT_1_8, true)) == old, "and it is parted once for all of them");
   }

   private static Player player(ProtocolVersion version, boolean active) {
      return player(version, new boolean[] {active});
   }

   private static Player player(ProtocolVersion version, boolean[] active) {
      return (Player)Proxy.newProxyInstance(GuardsCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> switch (method.getName()) {
         case "getProtocolVersion" -> version;
         case "isActive" -> active[0];
         case "hashCode" -> System.identityHashCode(proxy);
         case "equals" -> proxy == args[0];
         case "toString" -> "player";
         default -> null;
      });
   }

   // ---------------------------------------------------------------- waiting

   private static void waiting() {
      List<Runnable> clock = new ArrayList<>();
      List<String> ran = new ArrayList<>();
      WaitingRuns runs = new WaitingRuns(100);
      boolean[] here = {true};
      Player alex = player(ProtocolVersion.MINECRAFT_1_21, here);
      Player steve = player(ProtocolVersion.MINECRAFT_1_21, true);
      Object list = new Object();
      check(runs.start(list, alex, 1000L, (delay, task) -> clock.add(task), () -> ran.add("alex")) && runs.size() == 1, "a list waits at its delay");
      runs.start(list, steve, 1000L, (delay, task) -> clock.add(task), () -> ran.add("steve"));
      here[0] = false;
      runs.left(alex);
      check(runs.size() == 1, "nothing waits for a player who left");
      clock.forEach(Runnable::run);
      check(ran.equals(List.of("steve")) && runs.size() == 0, "when the time comes, only those who stayed go on " + ran);
      clock.clear();
      check(runs.start(list, alex, 1000L, (delay, task) -> clock.add(task), () -> ran.add("late")) && clock.isEmpty(), "for one who has left already nothing is even started");

      int same = 0;
      while (same < 1_000 && runs.start(list, steve, 1000L, (delay, task) -> clock.add(task), () -> { })) same++;
      check(same == 50, "one list may pile up for one player until half of the room is taken (" + same + " of 100)");
      int others = 0;
      while (others < 1_000 && runs.start(new Object(), player(ProtocolVersion.MINECRAFT_1_21, true), 1000L, (delay, task) -> clock.add(task), () -> { })) others++;
      check(others == 50, "the other half is kept for everybody else (" + others + ")");
      check(runs.say(1_000_000L) && !runs.say(1_030_000L) && runs.say(1_061_000L), "that there is no room is said once a minute");
      clock.forEach(Runnable::run);
      check(runs.size() == 0, "and it is all free again afterwards");
      boolean threw = false;
      try {
         runs.start(list, steve, 1000L, (delay, task) -> { throw new IllegalStateException("closing"); }, () -> { });
      } catch (IllegalStateException e) {
         threw = true;
      }
      check(threw && runs.size() == 0, "a proxy that is stopping takes no more, and nothing is left behind");
   }

   // ---------------------------------------------------------------- files

   private static void files() throws Exception {
      Path data = Files.createTempDirectory("guards");
      Files.createDirectories(data.resolve("commands"));
      Files.createDirectories(data.resolve("triggers"));
      String good = "commands:\n  good:\n    type: message_self\n    command: /good\n    message: hi\n";
      Files.writeString(data.resolve("commands/good.yml"), good);
      Files.writeString(data.resolve("commands/itself.yml"), "commands:\n  round: &a\n    type: sequence\n    command: round\n    actions: [*a]\n    more: *a\n");
      Files.writeString(data.resolve("commands/deep.yml"), "commands:\n  deep: " + "[".repeat(20_000) + "]".repeat(20_000) + "\n");
      Files.writeString(data.resolve("commands/large.yml"), "commands:\n  large:\n    type: sequence\n    command: large\n    actions:\n" + ("      - type: message\n        message: " + "word ".repeat(200) + "\n").repeat(3_300));
      Files.writeString(data.resolve("triggers/t.yml"), "triggers:\n  welcome:\n    on: join\n" + SAY);
      M1Runtime.setField(VelocityConduit.instance, "dataDirectory", data);
      long at = System.nanoTime();
      Problems problems = new Problems();
      ConfigManager config = new ConfigManager(VelocityConduit.instance);
      config.reload(problems, true);
      check(config.getSources().stream().anyMatch(source -> source.file().equals("commands/good.yml")) && !config.getTriggerSources().isEmpty(), "the files that are in order are loaded");
      for (String name : List.of("deep", "large")) {
         List<Problems.Entry> about = problems.entries().stream().filter(entry -> entry.where().startsWith("commands/" + name + ".yml")).toList();
         check(about.size() == 1 && about.get(0).level() == Problems.Level.ERROR, name + ".yml: " + about);
      }
      check(problems.entries().stream().anyMatch(entry -> entry.where().startsWith("commands/large.yml") && entry.message().contains("3 MB")), "one that is too large is told how large it may be");
      check(problems.entries().stream().anyMatch(entry -> entry.where().startsWith("commands/itself.yml") && entry.level() == Problems.Level.ERROR), "one whose value holds itself is an error of its own: "
         + problems.entries().stream().filter(entry -> entry.where().startsWith("commands/itself.yml")).toList());
      check(millis(at) < 30_000, "all of it in " + millis(at) + " ms");
      try (Stream<Path> all = Files.walk(data)) {
         for (Path file : all.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
      }
   }

   // ---------------------------------------------------------------- chains

   private static TriggerSet load(Problems problems, ChainSettings chain, String text) throws Exception {
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", DraftDocuments.load(text).getSection("triggers"))), problems, chain);
   }

   private static void chains() throws Exception {
      int many = 5_000;
      StringBuilder row = new StringBuilder("triggers:\n");
      for (int i = 0; i < many; i++) row.append("  t").append(i).append(":\n    on: ").append(i == 0 ? "join" : "chain").append('\n').append(SAY).append("    then: [t").append((i + 1) % many).append("]\n");
      long at = System.nanoTime();
      Problems problems = new Problems();
      TriggerSet ring = load(problems, ChainSettings.DEFAULTS, row.toString());
      check(ring.all().size() > 0 && millis(at) < 30_000, "a ring of 5,000 triggers is read in " + millis(at) + " ms: " + problems.entries().stream().limit(1).toList());

      StringBuilder fan = new StringBuilder("triggers:\n");
      for (int i = 0; i < 12; i++) {
         for (int j = 0; j < (i == 0 ? 1 : 4); j++) {
            fan.append("  f").append(i).append('_').append(j).append(":\n    on: ").append(i == 0 ? "join" : "chain").append('\n').append(SAY);
            if (i < 11) fan.append(String.format("    then: [f%1$d_0, f%1$d_1, f%1$d_2, f%1$d_3]\n", i + 1));
         }
      }
      ChainSettings wide = new ChainSettings(1_000, 100_000, 3, 1000L);
      TriggerSet set = load(new Problems(), wide, fan.toString());
      at = System.nanoTime();
      DryRun.Trace trace = DryRun.run(set, wide, set.find("f0_0"), DryRunContext.builder().event("join").playerName("Steve").server("lobby").build(), DryRun.Conditions.NONE);
      check(trace.lines().size() > 1_000 && trace.lines().size() < 6_000 && millis(at) < 30_000, "a preview of four million runs stops after " + trace.lines().size() + " lines, in " + millis(at) + " ms");
      check(trace.noteTexts().stream().anyMatch(note -> note.key().equals("preview.chain.warnNotFollowed")), "and says that it did");
   }

   // ---------------------------------------------------------------- comparing

   private static void comparing() throws Exception {
      List<String> before = new ArrayList<>();
      for (int i = 0; i < 60_000; i++) before.add("line " + i);
      List<String> after = new ArrayList<>(before);
      after.set(30_000, "changed");
      after.add(40_000, "added");
      long at = System.nanoTime();
      Class<?> diff = Class.forName("com.bachcter.velocityconduit.editor.LineDiff");
      Method rows = diff.getDeclaredMethod("rows", List.class, List.class);
      rows.setAccessible(true);
      Optional<?> far = (Optional<?>)rows.invoke(null, before, after);
      check(far.isEmpty(), "two changes 10,000 lines apart are too much to compare line by line, and that is said");
      after.remove(40_000);
      after.add(30_500, "added");
      Optional<?> near = (Optional<?>)rows.invoke(null, before, after);
      long changed = near.map(value -> ((List<?>)value).stream().filter(line -> !line.toString().contains("op= ")).count()).orElse(-1L);
      check(changed == 3 && millis(at) < 20_000, "a file of 60,000 lines with three that differ is compared in " + millis(at) + " ms (" + changed + ")");
      check(BackupService.MAX_SNAPSHOT_BYTES == 3 * 1024 * 1024, "a backup may be as large as a file");
   }

   // ---------------------------------------------------------------- words

   private static void words() {
      Map<Long, String> times = Map.of(0L, "0ms", 1L, "1ms", 1_500L, "1500ms", 90_000L, "90s", 120_000L, "2m", 3_600_000L, "1h", 604_800_000L, "7d", 5_400_000L, "90m");
      times.forEach((millis, text) -> check(DurationParser.write(millis).equals(text) && DurationParser.parse(text).toMillis() == millis, millis + " ms is written " + DurationParser.write(millis)));
      String face = "\uD83D\uDE00";
      String cut = PlaceholderRegistry.cut(face.repeat(400) + "x" + face.repeat(400));
      check(cut.length() <= 1_000 && !Character.isHighSurrogate(cut.charAt(cut.length() - 1)), "a value is cut at 1,000 letters (" + cut.length() + "), never within a picture character");
      check(PlaceholderRegistry.cut("short").equals("short"), "a short one stays");
   }

   private static long millis(long since) {
      return (System.nanoTime() - since) / 1_000_000L;
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable t) {
         Throwable cause = t instanceof InvocationTargetException wrapped ? wrapped.getCause() : t;
         cause.printStackTrace(System.out);
         failed++;
         System.out.println("  FAIL  section '" + name + "' threw " + cause);
      }
   }

   private static void check(boolean ok, String name) {
      if (ok) passed++;
      else failed++;
      System.out.println((ok ? "  ok    " : "  FAIL  ") + (name.length() > 400 ? name.substring(0, 400) : name));
   }
}
