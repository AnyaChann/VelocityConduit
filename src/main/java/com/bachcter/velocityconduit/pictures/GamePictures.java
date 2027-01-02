package com.bachcter.velocityconduit.pictures;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The game's own pictures of its items for Weditor ({@code editor.look.game-pictures}). The plugin contains none of them and passes none on:
 * when somebody enters Weditor for the first time, the proxy itself fetches the game from Mojang once, paints every item as a slot shows it
 * on one sheet in its own folder, and deletes the game again. Without the sheet, and for an item that is not on it, Weditor shows its own
 * drawings, so nothing waits for this and nothing depends on it.
 */
public final class GamePictures {
   /** Raised when the same file of the game would be painted differently. */
   private static final int PAINTED = 1;
   private static final int ACROSS = 42;
   private static final long LARGEST_ENTRY = 4L << 20;

   private final Path folder;
   private final String version;
   private final Supplier<List<String>> items;
   private final Consumer<String> info;
   private final Consumer<String> warn;
   private final GameFile file;
   private Sheet sheet;
   private boolean wanted;
   private boolean looked;
   private Work work;
   private Text failure;

   /** Opens an address of Mojang. */
   @FunctionalInterface
   public interface Line {
      InputStream open(URI address) throws IOException;
   }

   /** What is there: the picture, the items on it in their order, and the version of the game they are from. */
   private record Sheet(byte[] png, List<String> names, String game, String made, String id) {
   }

   private static final class Work {
      private volatile boolean stopped;
      private volatile long have;
      private volatile long size;
      private volatile boolean painting;
   }

   /** @param version the version the plugin's own table ends with; the items are those of that table */
   public GamePictures(Path folder, String version, Supplier<List<String>> items, Consumer<String> info, Consumer<String> warn) {
      this(folder, version, items, info, warn, GameFile::open);
   }

   /** @param line what opens an address; a check has one of its own */
   public GamePictures(Path folder, String version, Supplier<List<String>> items, Consumer<String> info, Consumer<String> warn, Line line) {
      this.folder = folder;
      this.version = version;
      this.items = items;
      this.info = info;
      this.warn = warn;
      this.file = new GameFile(line);
   }

   /** After each start and reload: whether the pictures are wanted. Nothing is fetched yet ({@link #needed}); off takes away what was. */
   public synchronized void want(boolean on) {
      this.wanted = on;
      if (!on) {
         this.stop();
         this.sheet = null;
         this.failure = null;
         this.looked = false;
         this.clear();
         return;
      }
      if (!this.looked) {
         this.looked = true;
         this.sheet = this.read();
      }
      this.failure = null;
   }

   /** Somebody is in Weditor: fetches them where they are wanted and missing or of an older game. After a failure only {@link #again} does. */
   public synchronized void needed() {
      if (this.wanted && this.work == null && this.failure == null && (this.sheet == null || !this.sheet.made().equals(this.making()))) {
         this.start();
      }
   }

   /** Once more after a failure. */
   public synchronized boolean again() {
      if (!this.wanted || this.work != null || this.failure == null) {
         return false;
      }
      this.start();
      return true;
   }

   public synchronized void stop() {
      if (this.work != null) {
         this.work.stopped = true;
         this.work = null;
      }
   }

   /** What the page is told: {@code state} off, waiting (nobody has needed them yet), loading, ready or failed. */
   public synchronized Map<String, Object> status() {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("state", !this.wanted ? "off" : this.sheet != null ? "ready" : this.work != null ? "loading" : this.failure != null ? "failed" : "waiting");
      if (this.sheet != null) {
         out.put("game", this.sheet.game());
         out.put("id", this.sheet.id());
         out.put("size", Painter.SIZE);
         out.put("names", this.sheet.names());
      } else if (this.work != null) {
         out.put("have", this.work.have);
         out.put("size", this.work.size);
         out.put("painting", this.work.painting);
      } else if (this.failure != null) {
         out.put("error", this.failure.toJson());
      }
      return out;
   }

   /** The sheet itself as a PNG, {@value #ACROSS} items in a row; null when there is none. */
   public synchronized byte[] png() {
      return this.sheet == null ? null : this.sheet.png();
   }

   public synchronized String id() {
      return this.sheet == null ? null : this.sheet.id();
   }

   private String making() {
      return this.version + "/" + PAINTED + "/" + Integer.toHexString(this.items.get().hashCode());
   }

   private void start() {
      Work now = this.work = new Work();
      this.failure = null;
      Thread thread = new Thread(() -> this.run(now), "VelocityConduit game pictures");
      thread.setDaemon(true);
      thread.setPriority(Thread.MIN_PRIORITY);
      try {
         thread.start();
      } catch (OutOfMemoryError full) { // no thread is left
         this.work = null;
         this.failure = Text.of("diag.pictures.notPainted", "error", full.toString());
      }
   }

   private void run(Work now) {
      Path jar = this.folder.resolve("game.jar.part");
      Sheet made = null;
      Text failed = null;
      try {
         this.info.accept(Messages.server("log.pictures.loading", "version", this.version));
         GameFile.Found found = this.file.find(this.version);
         now.size = found.size();
         this.file.fetch(found, jar, have -> now.have = have, () -> !now.stopped);
         now.painting = true;
         made = this.paint(jar, found.version(), now);
      } catch (GameFile.Failure failure) {
         failed = failure.text();
      } catch (InterruptedException stopped) {
         // switched off meanwhile
      } catch (IOException | RuntimeException | Error error) { // a Java without graphics and one without memory too: nothing else depends on this
         failed = Text.of("diag.pictures.notPainted", "error", error.getClass().getSimpleName() + (error.getMessage() == null ? "" : ": " + error.getMessage()));
      } finally {
         try {
            Files.deleteIfExists(jar);
         } catch (IOException left) {
            // it is deleted before the next one is fetched
         }
      }
      synchronized (this) {
         if (this.work != now) {
            return; // stopped, and perhaps started again
         }
         this.work = null;
         if (made != null) {
            try {
               this.write(made);
            } catch (IOException unwritten) { // it serves until the proxy stops
               this.warn.accept(Messages.server("log.pictures.unwritten", "error", String.valueOf(unwritten.getMessage())));
            }
            this.sheet = made;
            this.info.accept(Messages.server("log.pictures.ready", "version", made.game(), "count", made.names().size()));
         } else if (failed != null) {
            this.failure = failed;
            this.warn.accept(Messages.server("log.pictures.failed", "error", Messages.server(failed)));
         }
      }
   }

   private Sheet paint(Path jar, String game, Work now) throws IOException, InterruptedException {
      List<String> names = new ArrayList<>();
      List<int[]> dots = new ArrayList<>();
      try (ZipFile zip = new ZipFile(jar.toFile())) {
         GameModels models = new GameModels(name -> read(zip, name));
         for (String item : this.items.get()) {
            if (now.stopped) {
               throw new InterruptedException();
            }
            int[] picture;
            try {
               picture = models.picture(item);
            } catch (IOException | RuntimeException | StackOverflowError strange) { // one the painter does not understand keeps its drawing
               continue;
            }
            if (picture != null) {
               names.add(item);
               dots.add(picture);
            }
         }
      }
      if (names.isEmpty()) {
         throw new IOException("no item found");
      }
      byte[] png = Png.write(dots, Painter.SIZE, ACROSS);
      return new Sheet(png, List.copyOf(names), game, this.making(), id(png));
   }

   private static byte[] read(ZipFile zip, String name) {
      ZipEntry entry = zip.getEntry(name);
      if (entry == null || entry.isDirectory() || entry.getSize() > LARGEST_ENTRY) {
         return null;
      }
      try (InputStream in = zip.getInputStream(entry)) {
         return in.readNBytes((int)LARGEST_ENTRY);
      } catch (IOException broken) {
         throw new UncheckedIOException(broken);
      }
   }

   private void write(Sheet made) throws IOException {
      JsonObject about = new JsonObject();
      about.addProperty("game", made.game());
      about.addProperty("made", made.made());
      about.addProperty("id", made.id());
      JsonArray names = new JsonArray();
      made.names().forEach(names::add);
      about.add("items", names);
      this.put("items.json", about.toString().getBytes(StandardCharsets.UTF_8));
      this.put("items.png", made.png());
   }

   private void put(String name, byte[] bytes) throws IOException {
      Path part = this.folder.resolve(name + ".part");
      Files.createDirectories(this.folder);
      Files.write(part, bytes);
      Files.move(part, this.folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
   }

   /** The sheet of an earlier start; null when there is none or its two files do not belong together. */
   private Sheet read() {
      try {
         Path about = this.folder.resolve("items.json"), png = this.folder.resolve("items.png");
         if (!Files.isRegularFile(about) || !Files.isRegularFile(png)) {
            return null;
         }
         JsonObject json = JsonParser.parseString(Files.readString(about)).getAsJsonObject();
         byte[] bytes = Files.readAllBytes(png);
         List<String> names = new ArrayList<>();
         json.getAsJsonArray("items").forEach(name -> names.add(name.getAsString()));
         String id = json.get("id").getAsString();
         return id.equals(id(bytes)) ? new Sheet(bytes, List.copyOf(names), json.get("game").getAsString(), json.get("made").getAsString(), id) : null;
      } catch (IOException | RuntimeException unreadable) {
         return null; // it is made anew
      }
   }

   private void clear() {
      if (!Files.isDirectory(this.folder)) {
         return;
      }
      try (DirectoryStream<Path> files = Files.newDirectoryStream(this.folder, "{items.json,items.png,*.part}")) {
         for (Path one : files) {
            Files.deleteIfExists(one);
         }
      } catch (IOException left) {
         // what is open now goes next time
      }
      try {
         Files.deleteIfExists(this.folder);
      } catch (IOException notEmpty) {
         // something of somebody else
      }
   }

   private static String id(byte[] bytes) {
      try {
         return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes), 0, 8);
      } catch (java.security.NoSuchAlgorithmException impossible) {
         throw new IllegalStateException(impossible);
      }
   }
}
