import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.pictures.GamePictures;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * The game's own pictures in Weditor (editor.look.game-pictures): nothing is fetched unless it is wanted, only from Mojang, and only the
 * file the list names is used; every kind of model lands on the sheet as a slot shows it, and what cannot be read keeps Weditor's drawing;
 * the sheet outlives a restart, the game's file does not outlive the painting. A small game of its own stands in for the real one, and a
 * table in memory for the network.
 */
public class GamePicturesCheck {
   private static final String LIST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json", ONE = "https://piston-meta.mojang.com/v1/packages/1.json", GAME = "https://piston-data.mojang.com/v1/objects/client.jar";
   private static final List<String> ITEMS = List.of("flat", "cube", "glass", "dyed", "chest", "bed", "broken", "round", "unknown", "future", "half", "lost", "strange", "odd");
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String name) {
      if (ok) {
         passed++;
      } else {
         failed++;
         System.out.println("FAIL " + name);
      }
   }

   /** In a Java without graphics: what is not wanted is not missed, and what cannot be made says so. */
   private static void plain(Path folder) throws Exception {
      byte[] any = Files.readAllBytes(folder.resolve("game.zip"));
      GamePictures pictures = pictures(folder.resolve("x"), "1.0", ITEMS, new Net(mojang(any)), new ArrayList<>());
      pictures.want(false);
      System.out.println(pictures.status().get("state"));
      enter(pictures);
      System.out.println(settled(pictures) + " " + pictures.status().get("error"));
   }

   public static void main(String[] args) throws Exception {
      if (args.length == 2 && args[0].equals("plain")) {
         plain(Path.of(args[1]));
         return;
      }
      Path root = Files.createTempDirectory("vc-pictures-");
      try {
         byte[] game = game();
         painted(root.resolve("a"), game);
         kept(root.resolve("a"), game);
         refused(root.resolve("b"), game);
         stopped(root.resolve("c"), game);
         fallen(root.resolve("e"), game);
         web(root.resolve("d"), game);
      } finally {
         try (Stream<Path> files = Files.walk(root)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
         }
      }
      System.out.println("Game pictures check: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }

   // ---- a game of our own

   private static byte[] game() throws Exception {
      Map<String, byte[]> files = new LinkedHashMap<>();
      item(files, "flat", "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/flat\"}}");
      model(files, "item/flat", "{\"parent\":\"builtin/generated\",\"textures\":{\"layer0\":\"minecraft:item/flat\"}}");
      files.put("assets/minecraft/textures/item/flat.png", Draw.png(16, 32, (x, y) -> y >= 16 ? 0xFF000000 : x == 0 && y == 0 ? 0xFFFF0000 : x > 7 ? 0 : 0xFF00FF00)); // it moves: only its first half counts
      item(files, "cube", "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:display_context\",\"cases\":[{\"when\":[\"ground\"],\"model\":{\"type\":\"minecraft:model\",\"model\":\"item/flat\"}}],\"fallback\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:block/cube\"}}}");
      model(files, "block/block", "{\"gui_light\":\"side\",\"display\":{\"gui\":{\"rotation\":[30,225,0],\"translation\":[0,0,0],\"scale\":[0.625,0.625,0.625]}}}");
      model(files, "block/cube", "{\"parent\":\"block/block\",\"textures\":{\"all\":\"#deep\",\"deep\":{\"sprite\":\"minecraft:block/white\"}},\"elements\":[" + whole("#all", "") + "]}");
      files.put("assets/minecraft/textures/block/white.png", Draw.png(16, 16, (x, y) -> 0xFFFFFFFF));
      item(files, "glass", "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"block/glass\"}}");
      model(files, "block/glass", "{\"parent\":\"block/cube\",\"textures\":{\"all\":\"block/glass\"}}");
      files.put("assets/minecraft/textures/block/glass.png", Draw.png(16, 16, (x, y) -> 0x800000FF));
      item(files, "dyed", "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"block/dyed\",\"tints\":[{\"type\":\"minecraft:dye\",\"default\":-16744448}]}}"); // 0xFF008000
      model(files, "block/dyed", "{\"parent\":\"block/block\",\"textures\":{\"all\":\"block/white\"},\"elements\":[" + whole("#all", ",\"tintindex\":0") + "]}");
      item(files, "chest", "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/chest\",\"model\":{\"type\":\"minecraft:chest\",\"texture\":\"minecraft:normal\"}}}");
      model(files, "item/chest", "{\"parent\":\"block/block\"}");
      files.put("assets/minecraft/textures/entity/chest/normal.png", Draw.png(64, 64, (x, y) -> 0xFF804000));
      item(files, "bed", "{\"model\":{\"type\":\"minecraft:composite\",\"models\":[{\"type\":\"minecraft:model\",\"model\":\"block/half\"},{\"type\":\"minecraft:model\",\"model\":\"block/half\",\"transformation\":{\"left_rotation\":[0,0,0,1],\"right_rotation\":[0,0,0,1],\"scale\":[1,1,1],\"translation\":[0,0.5,0]}}]}}");
      model(files, "block/half", "{\"textures\":{\"all\":\"block/white\"},\"elements\":[{\"from\":[0,0,0],\"to\":[16,8,16],\"faces\":{\"south\":{\"texture\":\"#all\"}}}]}");
      item(files, "broken", "{\"model\":{\"type\":\"minecraft:model\",\"model\":");
      item(files, "round", "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"item/round\"}}");
      model(files, "item/round", "{\"parent\":\"item/round\",\"textures\":{\"layer0\":\"#a\",\"a\":\"#layer0\"}}");
      item(files, "future", "{\"model\":{\"type\":\"minecraft:hologram\",\"beam\":[1,2]}}");
      // a part of each of these is missing or of a kind nobody knows yet: no half pictures
      item(files, "half", "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"block/torn\"}}");
      model(files, "block/torn", "{\"parent\":\"block/block\",\"textures\":{\"all\":\"block/white\",\"side\":\"block/gone\"},\"elements\":[" + whole("#all", "") + "," + whole("#side", "") + "]}");
      item(files, "lost", "{\"model\":{\"type\":\"minecraft:composite\",\"models\":[{\"type\":\"minecraft:model\",\"model\":\"item/flat\"},{\"type\":\"minecraft:model\",\"model\":\"item/gone\"}]}}");
      item(files, "strange", "{\"model\":{\"type\":\"minecraft:composite\",\"models\":[{\"type\":\"minecraft:model\",\"model\":\"item/flat\"},{\"type\":\"minecraft:hologram\"}]}}");
      item(files, "odd", "{\"model\":{\"type\":\"minecraft:composite\",\"models\":[{\"type\":\"minecraft:model\",\"model\":\"item/flat\"},{\"type\":\"minecraft:special\",\"base\":\"item/chest\",\"model\":{\"type\":\"minecraft:teapot\"}}]}}");
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (ZipOutputStream zip = new ZipOutputStream(out)) {
         for (Map.Entry<String, byte[]> file : files.entrySet()) {
            zip.putNextEntry(new ZipEntry(file.getKey()));
            zip.write(file.getValue());
            zip.closeEntry();
         }
      }
      return out.toByteArray();
   }

   private static String whole(String texture, String more) {
      StringBuilder faces = new StringBuilder();
      for (String side : List.of("up", "down", "north", "south", "east", "west")) {
         faces.append(faces.isEmpty() ? "" : ",").append("\"").append(side).append("\":{\"texture\":\"").append(texture).append("\"").append(more).append("}");
      }
      return "{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{" + faces + "}}";
   }

   private static void item(Map<String, byte[]> files, String name, String json) {
      files.put("assets/minecraft/items/" + name + ".json", json.getBytes(StandardCharsets.UTF_8));
   }

   private static void model(Map<String, byte[]> files, String name, String json) {
      files.put("assets/minecraft/models/" + name + ".json", json.getBytes(StandardCharsets.UTF_8));
   }

   private interface Dots {
      int at(int x, int y);
   }

   /** Of its own, so that a Java without graphics can load this class. */
   private static final class Draw {
      private static byte[] png(int wide, int high, Dots dots) throws IOException {
         BufferedImage image = new BufferedImage(wide, high, BufferedImage.TYPE_INT_ARGB);
         for (int y = 0; y < high; y++) {
            for (int x = 0; x < wide; x++) {
               image.setRGB(x, y, dots.at(x, y));
            }
         }
         ByteArrayOutputStream out = new ByteArrayOutputStream();
         ImageIO.write(image, "png", out);
         return out.toByteArray();
      }
   }

   /** What Mojang answers; a check may change it. */
   private static Map<String, byte[]> mojang(byte[] game) throws Exception {
      Map<String, byte[]> net = new LinkedHashMap<>();
      net.put(LIST, ("{\"latest\":{\"release\":\"9.9\",\"snapshot\":\"x\"},\"versions\":[{\"id\":\"9.9\",\"url\":\"" + ONE + "\"},{\"id\":\"1.0\",\"url\":\"" + ONE + "\"}]}").getBytes(StandardCharsets.UTF_8));
      net.put(ONE, one(GAME, game.length, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(game))));
      net.put(GAME, game);
      return net;
   }

   private static byte[] one(String url, long size, String sha1) {
      return ("{\"downloads\":{\"client\":{\"url\":\"" + url + "\",\"size\":" + size + ",\"sha1\":\"" + sha1 + "\"}}}").getBytes(StandardCharsets.UTF_8);
   }

   private static final class Net implements GamePictures.Line {
      private final Map<String, byte[]> answers;
      private final List<String> asked = java.util.Collections.synchronizedList(new ArrayList<>());

      private Net(Map<String, byte[]> answers) {
         this.answers = answers;
      }

      @Override
      public InputStream open(URI address) throws IOException {
         this.asked.add(address.toString());
         byte[] answer = this.answers.get(address.toString());
         if (answer == null) {
            throw new IOException("HTTP 404");
         }
         return new ByteArrayInputStream(answer);
      }
   }

   private static GamePictures pictures(Path folder, String version, List<String> items, GamePictures.Line line, List<String> said) {
      return new GamePictures(folder, version, () -> items, said::add, said::add, line);
   }

   /** They are wanted, and somebody is in Weditor. */
   private static void enter(GamePictures pictures) {
      pictures.want(true);
      pictures.needed();
   }

   private static String settled(GamePictures pictures) throws InterruptedException {
      for (int i = 0; i < 6000 && "loading".equals(pictures.status().get("state")); i++) {
         Thread.sleep(10);
      }
      return (String)pictures.status().get("state");
   }

   // ---- what is checked

   private static void painted(Path folder, byte[] game) throws Exception {
      Net net = new Net(mojang(game));
      List<String> said = java.util.Collections.synchronizedList(new ArrayList<>());
      GamePictures pictures = pictures(folder, "1.0", ITEMS, net, said);
      pictures.want(false);
      check("off".equals(pictures.status().get("state")) && net.asked.isEmpty() && !Files.exists(folder) && said.isEmpty(), "nothing is fetched and no folder made while it is off");
      check(!pictures.again() && net.asked.isEmpty(), "and trying again does nothing then");
      pictures.needed();
      check("off".equals(pictures.status().get("state")) && net.asked.isEmpty(), "nor does somebody in Weditor");
      pictures.want(true);
      pictures.want(true);
      check("waiting".equals(pictures.status().get("state")) && net.asked.isEmpty() && !Files.exists(folder) && said.isEmpty(), "switched on, nothing is fetched at the start of the proxy or by a reload");
      pictures.needed();
      check(settled(pictures).equals("ready"), "as soon as somebody is in Weditor the pictures are made: " + pictures.status());
      check(net.asked.equals(List.of(LIST, ONE, GAME)), "three addresses are asked: " + net.asked);
      check("1.0".equals(pictures.status().get("game")), "the version the plugin knows is taken, not the newest");
      List<?> names = (List<?>)pictures.status().get("names");
      check(names.equals(List.of("flat", "cube", "glass", "dyed", "chest", "bed")), "what cannot be read or is not there keeps its drawing, and stops nothing: " + names);
      BufferedImage sheet = ImageIO.read(new ByteArrayInputStream(pictures.png()));
      check(sheet.getWidth() == 42 * 32 && sheet.getHeight() == 32, "one sheet, 42 in a row");
      check(sheet.getRGB(0, 0) == 0xFFFF0000 && sheet.getRGB(1, 1) == 0xFFFF0000 && sheet.getRGB(2, 0) == 0xFF00FF00 && sheet.getRGB(5, 31) == 0xFF00FF00 && sheet.getRGB(20, 5) >>> 24 == 0, "a flat item is its picture, two dots for one, the first of a moving one");
      int top = sheet.getRGB(32 + 16, 8) & 255, left = sheet.getRGB(32 + 8, 20) & 255, right = sheet.getRGB(32 + 24, 20) & 255;
      check(top > 250 && left > 190 && left < 220 && right > 145 && right < 172, "a block is light on top, darker at the left, darkest at the right: " + top + ", " + left + ", " + right);
      check(sheet.getRGB(32, 0) >>> 24 == 0 && sheet.getRGB(32 + 16, 1) >>> 24 == 255 && sheet.getRGB(32 + 16, 30) >>> 24 == 255, "and fills its slot from top to bottom");
      int glass = sheet.getRGB(64 + 16, 8);
      check(glass >>> 24 > 110 && glass >>> 24 < 145 && (glass & 255) > 240, "glass can be seen through: " + Integer.toHexString(glass));
      check((sheet.getRGB(96 + 16, 8) & 0xFFFFFF) == 0x008000, "a surface gets the colour its item has: " + Integer.toHexString(sheet.getRGB(96 + 16, 8)));
      int wood = 0;
      for (int y = 0; y < 32; y++) {
         for (int x = 128; x < 160; x++) {
            wood += sheet.getRGB(x, y) >>> 24 == 255 ? 1 : 0;
         }
      }
      check(wood > 420 && wood < 700, "a chest, whose form is in no file, is there: " + wood + " dots");
      check(sheet.getRGB(160 + 5, 2) >>> 24 == 255 && sheet.getRGB(160 + 5, 30) >>> 24 == 255, "an item of two parts has both where they belong");
      try (Stream<Path> files = Files.list(folder)) {
         List<String> there = files.map(file -> file.getFileName().toString()).sorted().toList();
         check(there.equals(List.of("items.json", "items.png")), "the game's own file is gone afterwards: " + there);
      }
      check(said.size() == 2 && said.get(1).contains("6") && said.get(1).contains("1.0"), "the log says what was fetched and how many there are: " + said);
   }

   private static void kept(Path folder, byte[] game) throws Exception {
      Net net = new Net(Map.of());
      GamePictures pictures = pictures(folder, "1.0", ITEMS, net, new ArrayList<>());
      enter(pictures);
      check("ready".equals(pictures.status().get("state")) && net.asked.isEmpty() && pictures.png() != null, "the next start fetches nothing");
      enter(pictures);
      check(net.asked.isEmpty(), "nor does a reload");

      List<String> more = new ArrayList<>(ITEMS);
      more.add("newer");
      Net gone = new Net(Map.of());
      GamePictures later = pictures(folder, "2.0", more, gone, new ArrayList<>());
      enter(later);
      check("ready".equals(later.status().get("state")), "a plugin that knows a newer game shows the old pictures meanwhile");
      for (int i = 0; i < 3000 && gone.asked.isEmpty(); i++) {
         Thread.sleep(5);
      }
      Thread.sleep(50);
      check(!gone.asked.isEmpty() && "ready".equals(later.status().get("state")) && Files.exists(folder.resolve("items.png")), "and keeps them when Mojang cannot be reached");

      GamePictures newest = pictures(folder, "2.0", more, new Net(mojang(game)), new ArrayList<>());
      enter(newest);
      for (int i = 0; i < 6000 && !"9.9".equals(newest.status().get("game")); i++) {
         Thread.sleep(5);
      }
      check("9.9".equals(newest.status().get("game")), "a version Mojang does not list stands for its newest release");

      Files.write(folder.resolve("items.png"), new byte[]{1, 2, 3});
      GamePictures damaged = pictures(folder, "2.0", more, new Net(mojang(game)), new ArrayList<>());
      enter(damaged);
      check(settled(damaged).equals("ready") && damaged.png().length > 3, "a damaged sheet is made anew");

      Files.writeString(folder.resolve("mine.txt"), "x");
      damaged.want(false);
      check(!Files.exists(folder.resolve("items.png")) && !Files.exists(folder.resolve("items.json")) && Files.exists(folder.resolve("mine.txt")) && damaged.png() == null, "switched off, the pictures are deleted and nothing else");
   }

   private static void refused(Path folder, byte[] game) throws Exception {
      String right = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(game));
      Map<String, byte[]> list = new LinkedHashMap<>();
      list.put("another file than the one listed", one(GAME, game.length, "0".repeat(40)));
      list.put("a longer file", one(GAME, game.length - 1, right));
      list.put("a shorter file", one(GAME, game.length + 1, right));
      list.put("an address of somebody else", one("https://example.com/client.jar", game.length, right));
      list.put("an address that only looks like Mojang's", one("https://piston-data.mojang.com.example.com/client.jar", game.length, right));
      list.put("an address without https", one("http://piston-data.mojang.com/v1/objects/client.jar", game.length, right));
      list.put("a file larger than any game", one(GAME, 1L << 40, right));
      list.put("something that is no list", "<html>".getBytes(StandardCharsets.UTF_8));
      for (Map.Entry<String, byte[]> one : list.entrySet()) {
         Map<String, byte[]> answers = mojang(game);
         answers.put(ONE, one.getValue());
         Net net = new Net(answers);
         GamePictures pictures = pictures(folder, "1.0", ITEMS, net, new ArrayList<>());
         enter(pictures);
         check(settled(pictures).equals("failed") && pictures.png() == null && pictures.status().get("error") != null && net.asked.stream().allMatch(asked -> asked.startsWith("https://piston-")), one.getKey() + " is refused: " + pictures.status() + " " + net.asked);
         check(!Files.exists(folder.resolve("game.jar.part")) && !Files.exists(folder.resolve("items.png")), one.getKey() + " leaves nothing behind");
      }
      Map<String, byte[]> answers = mojang(game);
      byte[] first = answers.remove(LIST);
      List<String> said = java.util.Collections.synchronizedList(new ArrayList<>());
      GamePictures pictures = pictures(folder, "1.0", ITEMS, new Net(answers), said);
      enter(pictures);
      check(settled(pictures).equals("failed") && String.valueOf(pictures.status().get("error")).contains("diag.pictures.unreachable") && said.stream().anyMatch(line -> line.contains("piston-meta.mojang.com")), "without a network it says which address could not be reached: " + said);
      answers.put(LIST, first);
      int asked = said.size();
      pictures.needed();
      check("failed".equals(pictures.status().get("state")) && said.size() == asked, "who comes in after that does not ask Mojang again");
      check(pictures.again() && settled(pictures).equals("ready"), "trying again makes them");
      check(!pictures.again(), "then there is nothing to try again");
      pictures.want(false);
   }

   private static void stopped(Path folder, byte[] game) throws Exception {
      CountDownLatch begun = new CountDownLatch(1), go = new CountDownLatch(1);
      Net net = new Net(mojang(game));
      AtomicReference<String> wrong = new AtomicReference<>();
      GamePictures pictures = pictures(folder, "1.0", ITEMS, address -> {
         InputStream in = net.open(address);
         if (!address.toString().equals(GAME)) {
            return in;
         }
         return new InputStream() {
            @Override
            public int read() {
               return -1;
            }

            @Override
            public int read(byte[] into, int from, int many) throws IOException {
               begun.countDown();
               try {
                  go.await();
               } catch (InterruptedException e) {
                  wrong.set("interrupted");
               }
               return in.read(into, from, Math.min(64, many));
            }
         };
      }, new ArrayList<>());
      enter(pictures);
      begun.await();
      Map<String, Object> now = pictures.status();
      check("loading".equals(now.get("state")) && Long.valueOf(game.length).equals(now.get("size")), "while it is fetched the page is told how large it is: " + now);
      pictures.want(false);
      check("off".equals(pictures.status().get("state")), "it can be switched off while it is fetched");
      go.countDown();
      for (int i = 0; i < 3000 && Files.exists(folder.resolve("game.jar.part")); i++) {
         Thread.sleep(5);
      }
      check(!Files.exists(folder.resolve("game.jar.part")) && !Files.exists(folder.resolve("items.png")) && "off".equals(pictures.status().get("state")) && wrong.get() == null, "and then nothing stays");
   }

   /** What goes wrong inside Java or with the disk ends as a failure that can be tried again, never as a wait without end. */
   private static void fallen(Path folder, byte[] game) throws Exception {
      for (Error wrong : List.of(new OutOfMemoryError("Java heap space"), new StackOverflowError(), new NoClassDefFoundError("java/awt/Image"), new UnsatisfiedLinkError("awt"))) {
         boolean[] over = {false};
         Net net = new Net(mojang(game));
         GamePictures pictures = pictures(folder, "1.0", ITEMS, address -> {
            if (!over[0]) {
               throw wrong;
            }
            return net.open(address);
         }, new ArrayList<>());
         enter(pictures);
         check(settled(pictures).equals("failed") && pictures.status().get("error") != null && pictures.png() == null, wrong + " is a failure like any other: " + pictures.status());
         over[0] = true;
         check(pictures.again() && settled(pictures).equals("ready"), "and it can be tried again");
         pictures.want(false);
      }
      byte[] none = "PK no zip".getBytes(StandardCharsets.UTF_8);
      GamePictures strange = pictures(folder, "1.0", ITEMS, new Net(mojang(none)), new ArrayList<>());
      enter(strange);
      check(settled(strange).equals("failed") && String.valueOf(strange.status().get("error")).contains("diag.pictures.notPainted"), "a file that is no game: " + strange.status());
      GamePictures other = pictures(folder, "1.0", List.of("nobody", "knows", "these"), new Net(mojang(game)), new ArrayList<>());
      enter(other);
      check(settled(other).equals("failed"), "a game whose files are made in another way: " + other.status());
      Path file = folder.resolveSibling("a-file");
      Files.writeString(file, "x");
      GamePictures closed = pictures(file.resolve("pictures"), "1.0", ITEMS, new Net(mojang(game)), new ArrayList<>());
      enter(closed);
      check(settled(closed).equals("failed") && String.valueOf(closed.status().get("error")).contains("diag.pictures.noRoom"), "a folder that cannot be written to: " + closed.status());

      Files.createDirectories(folder);
      Files.write(folder.resolve("game.zip"), game);
      Process java = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "--limit-modules", "java.base,java.logging,java.sql,java.net.http,jdk.unsupported,jdk.zipfs", "-cp", System.getProperty("java.class.path"), "GamePicturesCheck", "plain", folder.toString()).redirectErrorStream(true).start();
      String said = new String(java.getInputStream().readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
      check(java.waitFor() == 0 && said.contains("off\nfailed") && said.contains("diag.pictures.notPainted"), "a Java without graphics runs all the same and says why there are none: " + said);
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static void web(Path folder, byte[] game) throws Exception {
      Path data = folder.resolve("data");
      Files.createDirectories(data);
      EditorService service = new EditorService(data, () -> new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS), () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
      EditorBrowser browser = new EditorBrowser(service, () -> new DefinitionCatalog(List.of(), List.of(), service.sources()));
      Map<String, byte[]> answers = mojang(game);
      byte[] first = answers.remove(LIST);
      GamePictures pictures = pictures(folder.resolve("pictures"), "1.0", ITEMS, new Net(answers), new ArrayList<>());
      EditorActor editor = new Actor(new UUID(0L, 1L), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT)), viewer = new Actor(new UUID(0L, 2L), Set.of(EditorPermission.BROWSE));
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(browser, sessions, id -> id.equals(editor.id()) ? editor : id.equals(viewer.id()) ? viewer : null, () -> config, message -> { }, message -> { });
      server.setPictures(pictures);
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }
      try {
         String base = "http://127.0.0.1:" + server.port(), status = base + "/api/game/pictures";
         HttpClient client = HttpClient.newHttpClient();
         String[] may = signIn(client, base, sessions, editor), looks = signIn(client, base, sessions, viewer);
         check(ask(client, status, null, "GET").statusCode() == 401 && ask(client, status + ".png", null, "GET").statusCode() == 401, "nobody gets them without signing in");
         check(text(ask(client, status, looks, "GET")).contains("\"off\"") && ask(client, status + ".png", looks, "GET").statusCode() == 404, "off: the page is told, and there is no sheet");
         pictures.want(true);
         check(ask(client, base + "/", null, "GET").statusCode() == 200 && ask(client, base + "/api/session", null, "GET").statusCode() == 401 && "waiting".equals(pictures.status().get("state")), "the page alone, without signing in, fetches nothing");
         check(ask(client, base + "/api/session", looks, "GET").statusCode() == 200 && !"waiting".equals(pictures.status().get("state")), "signing in does");
         settled(pictures);
         check(text(ask(client, status, looks, "GET")).contains("diag.pictures.unreachable"), "the page is told why they are missing, in words it can translate");
         answers.put(LIST, first);
         check(ask(client, status, looks, "POST").statusCode() == 403 && "failed".equals(pictures.status().get("state")), "who may only look cannot start it again");
         check(ask(client, status, may, "POST").statusCode() == 200 && settled(pictures).equals("ready"), "who may edit can");
         HttpResponse<byte[]> sheet = ask(client, status + ".png", looks, "GET");
         check(sheet.statusCode() == 200 && sheet.headers().firstValue("content-type").orElse("").equals("image/png") && java.util.Arrays.equals(sheet.body(), pictures.png()), "the sheet arrives as it is");
         HttpResponse<byte[]> again = client.send(HttpRequest.newBuilder(URI.create(status + ".png")).header("Cookie", looks[0]).header("If-None-Match", sheet.headers().firstValue("etag").orElse("")).build(), HttpResponse.BodyHandlers.ofByteArray());
         check(again.statusCode() == 304 && again.body().length == 0, "and only once to the same browser");
         var told = JsonParser.parseString(text(ask(client, status, looks, "GET"))).getAsJsonObject();
         check(told.getAsJsonArray("names").size() == 6 && told.get("size").getAsInt() == 32 && told.get("id").getAsString().equals(pictures.id()), "with the items on it: " + told);
      } finally {
         server.stop();
         pictures.want(false);
      }
   }

   private static String[] signIn(HttpClient client, String base, WebSessions sessions, EditorActor actor) throws Exception {
      HttpResponse<String> redeem = client.send(HttpRequest.newBuilder(URI.create(base + "/api/session/redeem")).header("Content-Type", "application/json")
         .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + sessions.startPairing(actor.id()) + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
      return new String[]{redeem.headers().firstValue("set-cookie").orElse("").split(";")[0], JsonParser.parseString(redeem.body()).getAsJsonObject().get("csrfToken").getAsString()};
   }

   private static HttpResponse<byte[]> ask(HttpClient client, String address, String[] who, String method) throws Exception {
      HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address)).header("Content-Type", "application/json");
      if (who != null) {
         request.header("Cookie", who[0]).header("X-CSRF-Token", who[1]);
      }
      return client.send(request.method(method, method.equals("POST") ? HttpRequest.BodyPublishers.ofString("{}") : HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofByteArray());
   }

   private static String text(HttpResponse<byte[]> response) {
      return new String(response.body(), StandardCharsets.UTF_8);
   }
}
