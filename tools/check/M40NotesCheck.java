import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.configs.EmptiedFolders;
import com.bachcter.velocityconduit.editor.DefinitionFileManager;
import com.bachcter.velocityconduit.editor.DraftJournal;
import com.bachcter.velocityconduit.editor.DraftSessionManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorSourceRegistry;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.state.Notes;
import com.bachcter.velocityconduit.state.StateFiles;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.util.Problems;
import com.google.gson.JsonObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * M40f: what VelocityConduit notes for itself is in the database with the players, no longer in hidden files among the
 * operator's own. Both forms of the notes answer alike; what was noted survives a killed process and a while without
 * the database; every hidden file of an older version is taken over, also when that version ran again; and notes that
 * cannot be read never cost anybody a file.
 */
public final class M40NotesCheck {
   private static final ActionSequence.Scheduler NEVER = (delay, task) -> { };
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      if (args.length > 0) {
         noteForEver(Path.of(args[0]));
         return;
      }

      Path root = Files.createTempDirectory("vc-m40-notes-");
      try {
         section("the same answers from the database and from the file", root, M40NotesCheck::sameAnswers);
         section("a while without the database", root, M40NotesCheck::without);
         section("a damaged file", root, M40NotesCheck::damaged);
         section("killed while noting", root, M40NotesCheck::killed);
         section("the hidden files of an older version", root, M40NotesCheck::olderVersion);
         section("notes that cannot be read", root, M40NotesCheck::unreadable);
         section("who may read them", root, M40NotesCheck::rights);
      } finally {
         try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
         }
      }

      System.out.println("\nM40NotesCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private interface Part {
      void run(Path dir) throws Exception;
   }

   private static void section(String name, Path root, Part part) throws Exception {
      System.out.println("-- " + name);
      try {
         part.run(Files.createDirectories(root.resolve(name.replace(' ', '-'))));
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         check(false, "stopped by " + t);
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok   " : "  FAIL ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   /** One run of the proxy, as far as the notes go. */
   private static final class Run implements AutoCloseable, StateFiles.Report {
      final List<String> said = new ArrayList<>();
      final StateStore store;
      final Notes notes;

      Run(Path data) {
         this.store = StateFiles.open(data.resolve(".internal").resolve("state.json"), NEVER, this);
         this.notes = StateFiles.notes(this.store, data);
         Notes.install(data, this.notes);
      }

      /** With the players in state.json, whatever else there is. */
      static Run withoutDatabase(Path data) {
         System.setProperty(StateFiles.PROPERTY, "json");
         try {
            return new Run(data);
         } finally {
            System.clearProperty(StateFiles.PROPERTY);
         }
      }

      boolean isDatabase() {
         return this.store.getClass().getSimpleName().equals("SqliteStateStore");
      }

      @Override
      public void info(String message) {
         this.said.add(message);
      }

      @Override
      public void warning(String message) {
         this.said.add(message);
      }

      @Override
      public void error(String message, Throwable cause) {
         this.said.add(message);
      }

      @Override
      public void close() {
         this.store.close();
      }
   }

   private interface Question {
      Object ask() throws IOException;
   }

   private static boolean cannotTell(Question question) {
      try {
         question.ask();
         return false;
      } catch (IOException e) {
         return true;
      }
   }

   private static List<String> hidden(Path data) throws IOException {
      try (Stream<Path> files = Files.walk(data)) {
         return files.filter(file -> file.getFileName().toString().startsWith(".")).map(file -> data.relativize(file).toString().replace('\\', '/')).sorted().toList();
      }
   }

   private static String sha256(byte[] bytes) throws Exception {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
   }

   // ---------------------------------------------------------------- both forms

   private static void sameAnswers(Path dir) throws Exception {
      Path a = dir.resolve("database");
      Path b = dir.resolve("file");
      Map<String, String> model = new TreeMap<>();
      String[] names = {"a", "a/b", "a/B", "a/b_c", "a/bxc", "a/b%", "a/'quoted'", "a/tên", "a/😀", "drafts/1", "drafts/2", "Drafts/3", ""};
      String[] texts = {"", "x", "two\nlines\ttab", "\"quoted\" \\ and 'so'", "tiếng Việt 😀", "null", "x".repeat(300_000)};
      String[] beginnings = {"", "a", "a/", "a/b", "a/b_", "a/b%", "a/'", "drafts/", "none"};
      Random random = new Random(40);
      Run database = new Run(a);
      Run file = Run.withoutDatabase(b);
      check(database.isDatabase() && !file.isDatabase(), "(one is a database, the other a file)");
      String wrong = null;
      int restarts = 0;
      for (int step = 0; step < 400 && wrong == null; step++) {
         String name = names[random.nextInt(names.length)];
         if (random.nextInt(3) == 0) {
            model.remove(name);
            database.notes.write(name, null);
            file.notes.write(name, null);
         } else {
            String text = texts[random.nextInt(texts.length)];
            model.put(name, text);
            database.notes.write(name, text);
            file.notes.write(name, text);
         }

         if (random.nextInt(25) == 0) {
            database.close();
            file.close();
            database = new Run(a);
            file = Run.withoutDatabase(b);
            restarts++;
         }

         for (Notes notes : List.of(database.notes, file.notes)) {
            String asked = names[random.nextInt(names.length)];
            String beginning = beginnings[random.nextInt(beginnings.length)];
            List<String> expected = model.keySet().stream().filter(key -> key.startsWith(beginning)).toList();
            if (!Objects.equals(notes.read(asked), model.get(asked))) {
               wrong = "step " + step + ": " + asked + " in " + notes.getClass();
            } else if (!new TreeSet<>(notes.names(beginning)).equals(new TreeSet<>(expected)) || notes.names(beginning).size() != expected.size()) {
               wrong = "step " + step + ": names " + beginning + " " + notes.names(beginning) + " instead of " + expected;
            }
         }
      }

      check(wrong == null && restarts > 5, "400 random steps with " + restarts + " restarts give the same answers" + (wrong == null ? "" : ": " + wrong));
      check(!Files.exists(a.resolve(".internal/notes.json")), "beside a database there is no second file");
      for (String name : model.keySet()) {
         file.notes.write(name, null);
      }

      check(!Files.exists(b.resolve(".internal/notes.json")), "a file with nothing in it is not kept");
      database.close();
      file.close();
      Run after = new Run(a);
      after.close();
      check(cannotTell(() -> after.notes.read("a")) && cannotTell(() -> after.notes.names("")) && cannotTell(() -> { after.notes.write("a", "b"); return null; }), "after the proxy has stopped nothing is answered and nothing noted");
   }

   // ---------------------------------------------------------------- without the database

   private static void without(Path data) throws Exception {
      try (Run first = new Run(data)) {
         first.notes.write("kept", "1");
         first.notes.write("changed", "1");
         try (Run second = new Run(data)) { // as another process would while this one has the file
            check(!second.isDatabase() && cannotTell(() -> second.notes.read("kept")), "a second proxy in the same folder cannot tell what the first one has noted");
         }
      }

      try (Run fallback = Run.withoutDatabase(data)) {
         check(cannotTell(() -> fallback.notes.read("kept")) && cannotTell(() -> fallback.notes.read("never there")), "what is only in the database cannot be told, which is not the same as nothing noted");
         fallback.notes.write("changed", "2");
         fallback.notes.write("new", "2");
         check("2".equals(fallback.notes.read("changed")) && "2".equals(fallback.notes.read("new")) && fallback.notes.names("").equals(List.of("changed", "new")), "what is noted meanwhile is in notes.json");
      }

      try (Run back = new Run(data)) {
         check(back.isDatabase() && "1".equals(back.notes.read("kept")) && "2".equals(back.notes.read("changed")) && "2".equals(back.notes.read("new")) && !Files.exists(data.resolve(".internal/notes.json")),
            "back in the database everything is together, the later text counts, and the file is gone");
      }

      Path never = data.resolveSibling("never-a-database");
      try (Run fallback = Run.withoutDatabase(never)) {
         check(fallback.notes.read("anything") == null, "where there never was a database, not noted means not noted");
      }
   }

   private static void damaged(Path dir) throws Exception {
      for (String text : List.of("{\"a\": \"1\", \"b", "", "[1, 2]", "{\"a\": {}}")) {
         Path data = dir.resolve("file" + text.hashCode());
         Files.writeString(Files.createDirectories(data.resolve(".internal")).resolve("notes.json"), text);
         try (Run run = Run.withoutDatabase(data)) {
            boolean said = cannotTell(() -> run.notes.read("a"));
            check(said && run.notes.read("a") == null && !Files.exists(data.resolve(".internal/notes.json")), "\"" + text + "\": the first question is not answered, then the file is out of the way");
            run.notes.write("a", "2");
            check("2".equals(run.notes.read("a")), "  and notes are taken again");
         }

         Files.writeString(data.resolve(".internal/notes.json"), text);
         try (Run run = new Run(data)) {
            check(run.isDatabase() && run.said.stream().filter(line -> line.contains("notes.json could not be taken into the database") && line.contains("renamed to notes.json.corrupt-")).count() == 1 && run.notes.read("a") == null, "  taking it into the database says so " + run.said);
         }

         try (Run run = new Run(data)) {
            check(run.said.stream().noneMatch(line -> line.contains("notes.json")), "  once");
         }

         try (Stream<Path> files = Files.list(data.resolve(".internal"))) {
            check(files.anyMatch(file -> file.getFileName().toString().startsWith("notes.json.corrupt-")), "  what was in it is kept aside");
         }
      }
   }

   // ---------------------------------------------------------------- killed

   private static void noteForEver(Path data) throws Exception {
      Run run = new Run(data);
      String text = "x".repeat(20_000);
      for (int number = 1; ; number++) {
         run.notes.write("a", number + " " + text);
         run.notes.write("only/" + number, "yes");
         run.notes.write("only/" + (number - 1), null);
         System.out.println("noted " + number);
      }
   }

   private static void killed(Path data) throws Exception {
      Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp", System.getProperty("java.class.path"), "M40NotesCheck", data.toString())
         .redirectErrorStream(true).start();
      long confirmed = 0;
      try (BufferedReader out = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
         for (String line; (line = out.readLine()) != null; ) {
            if (line.startsWith("noted ")) {
               confirmed = Long.parseLong(line.substring(6));
               if (confirmed == 300) {
                  // not process.destroyForcibly(): on Linux that also closes the output, with its last lines still unread
                  process.toHandle().destroyForcibly();
               }
            }
         }
      }

      process.waitFor();
      try (Run run = new Run(data)) {
         String text = run.notes.read("a");
         long found = Long.parseLong(text.substring(0, text.indexOf(' ')));
         List<String> only = run.notes.names("only/");
         check(confirmed >= 300 && (found == confirmed || found == confirmed + 1) && text.length() > 20_000, confirmed + " notes confirmed before the kill, the last one found is " + found);
         check(only.contains("only/" + confirmed) || only.contains("only/" + (confirmed + 1)), "  and what was removed stays removed " + only);
         check(only.size() <= 2 && run.said.isEmpty(), "  without a word about it " + run.said);
      }
   }

   // ---------------------------------------------------------------- an older version's files

   private static final String ADMIN = "0b8f1c1e-6d0f-4c53-8d0a-0f5a3f0d9a11";

   /** The hidden files as 1.10 leaves them. */
   private static void writeOldFiles(Path data, String mark) throws Exception {
      Files.createDirectories(data.resolve("commands"));
      Files.createDirectories(data.resolve("triggers"));
      Files.createDirectories(data.resolve(".internal"));
      Files.createDirectories(data.resolve("lang"));
      Files.createDirectories(data.resolve(".editor-drafts"));
      Path shop = data.resolve("commands/shop.yml");
      Files.writeString(shop, "shop:\n  type: message\n  message: \"" + mark + "\"\n");
      String fingerprint = ManagedFileWriter.fingerprint(shop);
      Files.writeString(data.resolve(".internal/.editor-owned-sources"), "# velocityconduit-editor-source-registry-v2\n# WARNING: This file is managed automatically by VelocityConduit.\n"
         + "commands/shop.yml\t" + new UUID(7, mark.hashCode()) + "\t" + fingerprint.replace(':', '\t') + "\n");
      Files.writeString(data.resolve("triggers/.editor-no-default-seed"), "intentional-empty\\n");
      Files.writeString(data.resolve("lang/vi.yml"), "installed by " + mark);
      Files.writeString(data.resolve("lang/en.yml"), "installed by " + mark + ", then edited");
      Files.writeString(data.resolve("lang/.bundled-hashes"), "# Maintained by VelocityConduit: the bundled text last installed for each language. Do not edit.\nen=" + sha256("before the edit".getBytes()) + "\nvi=" + sha256(Files.readAllBytes(data.resolve("lang/vi.yml"))) + "\n");
      String text = Files.readString(shop);
      JsonObject draft = new JsonObject();
      draft.addProperty("v", 1);
      draft.addProperty("actor", ADMIN);
      draft.addProperty("kind", "COMMAND");
      draft.addProperty("name", "shop");
      draft.addProperty("file", "shop.yml");
      draft.addProperty("manual", false);
      draft.addProperty("editorManaged", false);
      draft.addProperty("fingerprint", fingerprint);
      draft.addProperty("revision", 3);
      draft.addProperty("savedAt", System.currentTimeMillis());
      draft.addProperty("base", text);
      draft.addProperty("original", text);
      draft.addProperty("draft", text.replace(mark, "edited after " + mark));
      Files.writeString(data.resolve(".editor-drafts/" + ADMIN + ".commands.json"), draft.toString());
   }

   private static void olderVersion(Path dir) throws Exception {
      byte[] bundledVi = LanguageCatalog.class.getResourceAsStream("/lang/vi.yml").readAllBytes();
      for (boolean isDatabase : new boolean[] {true, false}) {
         Path data = dir.resolve(isDatabase ? "database" : "file");
         String form = isDatabase ? "database: " : "file: ";
         for (String version : List.of("1.10.0", "1.10.1 in between")) {
            writeOldFiles(data, version);
            check(hidden(data).equals(List.of(".editor-drafts", ".internal", ".internal/.editor-owned-sources", "lang/.bundled-hashes", "triggers/.editor-no-default-seed")) || !version.equals("1.10.0"), form + "(" + version + " leaves its hidden files)");
            try (Run run = isDatabase ? new Run(data) : Run.withoutDatabase(data)) {
               EditorSourceRegistry sources = new EditorSourceRegistry(data);
               String entry = run.notes.read("editor-files/commands/shop.yml");
               check(sources.hasRecord(DraftTarget.Kind.COMMAND, "shop.yml") && entry != null && entry.startsWith(new UUID(7, version.hashCode()) + "\t"), form + version + ": the file Weditor made is still known as such");
               boolean canTell = Files.readAttributes(data.resolve("commands/shop.yml"), BasicFileAttributes.class).fileKey() != null;
               check(sources.classify(DraftTarget.Kind.COMMAND, "shop.yml") == (canTell ? TargetPolicy.Source.MANAGED : TargetPolicy.Source.MANUAL), form + "  and may be " + (canTell ? "deleted without the console" : "(this system cannot tell files apart, so it asks)"));
               check(EmptiedFolders.contains(data.resolve("triggers")) && !EmptiedFolders.contains(data.resolve("commands")), form + "  the emptied folder stays empty, the other one is none");
               Problems problems = new Problems();
               LanguageCatalog.installBundled(data.resolve("lang"), problems);
               check(Arrays.equals(Files.readAllBytes(data.resolve("lang/vi.yml")), bundledVi) && !Files.exists(data.resolve("lang/vi.yml.new")), form + "  the language file nobody edited is updated");
               check(Files.readString(data.resolve("lang/en.yml")).endsWith("then edited") && Files.exists(data.resolve("lang/en.yml.new")) && problems.warnings() == 0, form + "  the edited one is kept, the new text beside it");
               DraftSessionManager sessions = new DraftSessionManager();
               List<String> warnings = new ArrayList<>();
               DraftJournal journal = new DraftJournal(data, sessions, () -> true, System::currentTimeMillis, text -> warnings.add(text.english()));
               check(journal.restoreAll() == 1 && sessions.find(UUID.fromString(ADMIN)).orElseThrow().document().dump().contains("edited after " + version) && warnings.isEmpty(), form + "  the open draft is back " + warnings);
               check(hidden(data).equals(List.of(".internal")), form + "  and no hidden file is left among the operator's own " + hidden(data));
            }
         }

         try (Run run = isDatabase ? new Run(data) : Run.withoutDatabase(data)) {
            List<String> names = new ArrayList<>(run.notes.names(""));
            check(names.equals(List.of("drafts/" + ADMIN + ".commands", "editor-files/commands/shop.yml", "emptied/triggers", "installed-languages/vi")), form + "the next start still knows all of it " + names);
         }
      }

      // the same with nothing but the players' database taken away
      Path data = dir.resolve("database");
      try (Run run = Run.withoutDatabase(data)) {
         check(EmptiedFolders.contains(data.resolve("triggers")) && EmptiedFolders.contains(data.resolve("commands")), "while the database cannot be used no examples are put into any folder");
         check(new EditorSourceRegistry(data).classify(DraftTarget.Kind.COMMAND, "shop.yml") == TargetPolicy.Source.MANUAL, "and a file Weditor made asks for the console again");
         EmptiedFolders.remove(data.resolve("triggers"));
      }

      try (Run run = new Run(data)) {
         check(run.notes.names("editor-files/").size() == 1 && run.notes.names("drafts/").size() == 1, "afterwards all of it is still there " + run.notes.names(""));
      }
   }

   // ---------------------------------------------------------------- unreadable

   private record Admin(UUID id) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return true;
      }
   }

   private static void unreadable(Path data) throws Exception {
      Files.createDirectories(data.resolve("commands"));
      Files.createDirectories(data.resolve("triggers"));
      Files.createDirectories(data.resolve("lang"));
      Files.writeString(data.resolve("commands/default.yaml"), "a:\n  type: message\n  message: \"a\"\n");
      Files.writeString(data.resolve("lang/en.yml"), "of some version");
      Notes.install(data, new Notes() {
         @Override
         public String read(String name) throws IOException {
            throw new IOException("not now");
         }

         @Override
         public void write(String name, String text) throws IOException {
            throw new IOException("not now");
         }

         @Override
         public List<String> names(String beginning) throws IOException {
            throw new IOException("not now");
         }
      });

      EditorSourceRegistry sources = new EditorSourceRegistry(data);
      check(!sources.hasRecord(DraftTarget.Kind.COMMAND, "x.yml") && sources.classify(DraftTarget.Kind.COMMAND, "x.yml") == TargetPolicy.Source.MANUAL, "a file counts as somebody's own");
      check(EmptiedFolders.contains(data.resolve("triggers")), "a folder without a file stays without the examples");
      LanguageCatalog.installBundled(data.resolve("lang"), new Problems());
      check(Files.readString(data.resolve("lang/en.yml")).equals("of some version") && Files.exists(data.resolve("lang/en.yml.new")) && Files.exists(data.resolve("lang/vi.yml")), "a language file counts as edited and is kept, a missing one is installed");

      Admin admin = new Admin(UUID.randomUUID());
      ManagedFileWriter writer = new ManagedFileWriter(() -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()), 20, Clock.systemUTC());
      DefinitionFileManager files = new DefinitionFileManager(data, writer, sources);
      DefinitionFileManager.Mutation made = files.create(admin, DraftTarget.Kind.COMMAND, "made.yml");
      check(made.changed() && "manual".equals(made.origin()) && Files.exists(data.resolve("commands/made.yml")), "a new file is made, as one that asks for the console " + made.origin());
      DefinitionFileManager.Mutation renamed = files.rename(admin, DraftTarget.Kind.COMMAND, "made.yml", "renamed.yml", ManagedFileWriter.fingerprint(data.resolve("commands/made.yml")), true);
      check(renamed.changed() && Files.exists(data.resolve("commands/renamed.yml")) && !Files.exists(data.resolve("commands/made.yml")), "a file is renamed " + renamed.message());
      DefinitionFileManager.Mutation one = files.delete(admin, DraftTarget.Kind.COMMAND, "renamed.yml", ManagedFileWriter.fingerprint(data.resolve("commands/renamed.yml")), true);
      check(!one.changed() && one.status() == 500 && Files.exists(data.resolve("commands/renamed.yml")), "a file is not deleted while its record stays: one made later under that name would inherit it. " + one.message());
      Files.delete(data.resolve("commands/renamed.yml"));
      DefinitionFileManager.Mutation last = files.delete(admin, DraftTarget.Kind.COMMAND, "default.yaml", ManagedFileWriter.fingerprint(data.resolve("commands/default.yaml")), true);
      check(!last.changed() && Files.exists(data.resolve("commands/default.yaml")), "the last file of a folder is not deleted: the examples would come back unasked. " + last.message());
   }

   // ---------------------------------------------------------------- rights

   private static void rights(Path dir) throws Exception {
      try (Run database = new Run(dir.resolve("database")); Run file = Run.withoutDatabase(dir.resolve("file"))) {
         database.notes.write("a", "b");
         file.notes.write("a", "b");
         for (String name : List.of("database/.internal/state.db", "database/.internal/state.db-wal", "file/.internal/notes.json")) {
            check(Files.exists(dir.resolve(name)), name + " is there");
            try {
               check(Files.getPosixFilePermissions(dir.resolve(name)).equals(PosixFilePermissions.fromString("rw-------")), "  and may be read by nobody but its owner");
            } catch (UnsupportedOperationException e) {
               check(true, "  (this system has no such rights)");
            }
         }
      }
   }
}
