import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.util.Problems;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * The Enabled switch and backups: a run of switches shares one backup (the state before the first of them), so switching
 * back and forth no longer pushes the backups of real edits out of retention. A real edit still backs up as before, and a
 * rejected reload still restores the file exactly, from memory when no backup was taken.
 */
public final class ToggleBackupCheck {
   private static int passed;
   private static int failed;

   private static final String FILE = "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n"
      + "bye:\n  type: broadcast\n  command: bye\n  message: bye\n  enabled: false\n";

   public static void main(String[] args) throws Exception {
      section("a run of switches shares one backup", ToggleBackupCheck::runOfSwitches);
      section("a real edit between switches gets its own backup", ToggleBackupCheck::realEditInBetween);
      section("a rejected reload restores the file without a new backup", ToggleBackupCheck::rejectedReload);
      section("only enabled lines count as a switch", ToggleBackupCheck::onlyEnabledLines);
      System.out.println();
      System.out.println(passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }

   private interface Body {
      void run() throws Exception;
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Exception e) {
         check(false, name + " threw " + e);
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   private static ManagedFileWriter.Reloader reloader(boolean applied) {
      return () -> new LoadReport(applied, 0, 0, 0, 0, 0, new Problems());
   }

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("vc-toggle-backup");
      Path target = dir.resolve("_editor.yml");
      Files.writeString(target, FILE, StandardCharsets.UTF_8);
      return target;
   }

   private static long backups(Path target) throws Exception {
      Path directory = target.getParent().resolve(".editor-backups");
      if (!Files.isDirectory(directory)) {
         return 0;
      }
      String base = target.getFileName().toString();
      try (Stream<Path> listing = Files.list(directory)) {
         return listing.filter(path -> path.getFileName().toString().startsWith(base) && path.getFileName().toString().endsWith(".bak")).count();
      }
   }

   private static ManagedFileWriter.Outcome toggle(ManagedFileWriter writer, Path target, String name, boolean from, boolean to) throws Exception {
      String text = Files.readString(target, StandardCharsets.UTF_8);
      String marker = "command: " + name + "\n  message: " + (name.equals("greet") ? "hi" : "bye") + "\n  enabled: ";
      String next = text.replace(marker + from, marker + to);
      return writer.saveToggle(target, next.getBytes(StandardCharsets.UTF_8), ManagedFileWriter.fingerprint(target), bytes -> new Problems());
   }

   private static void runOfSwitches() throws Exception {
      Path target = fixture();
      ManagedFileWriter writer = new ManagedFileWriter(reloader(true));
      ManagedFileWriter.Outcome first = toggle(writer, target, "greet", true, false);
      check(first.saved() && first.backup() != null && backups(target) == 1, "the first switch backs the file up");
      String beforeRun = FILE;
      ManagedFileWriter.Outcome second = toggle(writer, target, "greet", false, true);
      ManagedFileWriter.Outcome third = toggle(writer, target, "bye", false, true);
      ManagedFileWriter.Outcome fourth = toggle(writer, target, "greet", true, false);
      check(second.saved() && third.saved() && fourth.saved(), "the next switches are saved");
      check(second.backup() == null && third.backup() == null && fourth.backup() == null && backups(target) == 1,
         "they take no backup: the one from before the run still holds that state");
      check(Files.readString(target, StandardCharsets.UTF_8).contains("message: bye\n  enabled: true"), "the file has every switch");
      Path snapshot;
      try (Stream<Path> listing = Files.list(target.getParent().resolve(".editor-backups"))) {
         snapshot = listing.filter(path -> path.getFileName().toString().endsWith(".bak")).findFirst().orElseThrow();
      }
      check(Files.readString(snapshot, StandardCharsets.UTF_8).equals(beforeRun), "the one backup is the file before the run");
   }

   private static void realEditInBetween() throws Exception {
      Path target = fixture();
      ManagedFileWriter writer = new ManagedFileWriter(reloader(true));
      toggle(writer, target, "greet", true, false);
      String edited = Files.readString(target, StandardCharsets.UTF_8).replace("message: hi", "message: hello");
      ManagedFileWriter.Outcome edit = writer.save(target, edited.getBytes(StandardCharsets.UTF_8), ManagedFileWriter.fingerprint(target), bytes -> new Problems());
      check(edit.saved() && edit.backup() != null && backups(target) == 2, "a real edit backs up as always");
      String afterEdit = Files.readString(target, StandardCharsets.UTF_8);
      String marker = "message: hello\n  enabled: ";
      ManagedFileWriter.Outcome next = writer.saveToggle(target, afterEdit.replace(marker + "false", marker + "true").getBytes(StandardCharsets.UTF_8),
         ManagedFileWriter.fingerprint(target), bytes -> new Problems());
      check(next.saved() && next.backup() != null && backups(target) == 3,
         "the first switch after a real edit backs up again: the newest backup no longer holds the file");
   }

   private static void rejectedReload() throws Exception {
      Path target = fixture();
      toggle(new ManagedFileWriter(reloader(true)), target, "greet", true, false);
      String before = Files.readString(target, StandardCharsets.UTF_8);
      ManagedFileWriter refusing = new ManagedFileWriter(reloader(false));
      ManagedFileWriter.Outcome outcome = toggle(refusing, target, "greet", false, true);
      check(!outcome.saved() && outcome.backup() == null, "a rejected reload reports failure, and no backup was taken");
      check(Files.readString(target, StandardCharsets.UTF_8).equals(before) && backups(target) == 1,
         "the file is restored exactly, from memory");
   }

   private static void onlyEnabledLines() throws Exception {
      Path target = fixture();
      ManagedFileWriter writer = new ManagedFileWriter(reloader(true));
      toggle(writer, target, "greet", true, false);
      // A "switch" whose bytes also change something else is backed up like any other save.
      String sneaky = Files.readString(target, StandardCharsets.UTF_8).replace("message: hi\n  enabled: false", "message: changed\n  enabled: true");
      ManagedFileWriter.Outcome outcome = writer.saveToggle(target, sneaky.getBytes(StandardCharsets.UTF_8), ManagedFileWriter.fingerprint(target), bytes -> new Problems());
      check(outcome.saved() && backups(target) == 1,
         "the check compares the file before the write with the newest backup, not the bytes being written");
      String withCrlf = Files.readString(target, StandardCharsets.UTF_8).replace("\n", "\r\n");
      Files.writeString(target, withCrlf, StandardCharsets.UTF_8);
      ManagedFileWriter.Outcome afterManualEdit = writer.saveToggle(target, withCrlf.replace("enabled: true\r\nbye", "enabled: false\r\nbye").getBytes(StandardCharsets.UTF_8),
         ManagedFileWriter.fingerprint(target), bytes -> new Problems());
      check(afterManualEdit.saved() && afterManualEdit.backup() != null && backups(target) == 2,
         "a file changed by hand since the newest backup (here its message) is backed up before a switch");
   }
}
