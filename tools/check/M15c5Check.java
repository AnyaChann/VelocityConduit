import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftJournal;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftSessionManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.state.Notes;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.ApplyCodes;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M15c.5 checks: the optional draft journal. Off by default and then silent; when on, a changed draft is written
 * atomically, restored after a "restart" as an ordinary pending draft that must still be validated and saved through the
 * normal path, and removed whenever the draft ends. Hostile or stale entries are deleted unread.
 */
public class M15c5Check {
   private static int passed;
   private static int failed;

   private static final String DEFAULT_COMMANDS = """
      builtin:
        type: sequence
        command: builtin
        enabled: true
        actions:
          - type: message
            message: "built in"
            x-note: keep-default
      """;

   private static final String MANAGED_COMMANDS = """
      alpha:
        type: sequence
        command: alpha
        enabled: true
        actions:
          - type: message
            message: "first"
      """;

   public static void main(String[] args) throws Exception {
      section("journal: off by default writes nothing and clears leftovers", M15c5Check::off);
      section("journal: a changed draft is written, an unchanged one is not", M15c5Check::writes);
      section("journal: a restart brings the draft back as an ordinary pending draft", M15c5Check::restart);
      section("journal: a file that changed meanwhile still refuses the save", M15c5Check::stale);
      section("journal: every way a draft ends removes its entry", M15c5Check::endings);
      section("journal: hostile, old or malformed entries are deleted unread", M15c5Check::hostile);
      section("journal: shutdown flush and freeze", M15c5Check::freeze);
      section("M36: a draft of each kind, side by side, each with its own entry", M15c5Check::kinds);
      section("web: a restored draft is shown as such; a listener restart keeps the draft", M15c5Check::web);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private interface Body {
      void run() throws Exception;
   }
   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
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

   // ---- actors -------------------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   // ---- helpers ------------------------------------------------------------------------------------

   private static final String MUTATION = cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}");

   private static final class Journaled {
      final AtomicBoolean enabled = new AtomicBoolean(true);
      final long[] clock = {1_000_000L};
      final List<String> warnings = new ArrayList<>();
      final DraftJournal journal;

      Journaled(Path dir, DraftSessionManager sessions) {
         this.journal = new DraftJournal(dir, sessions, this.enabled::get, () -> this.clock[0], text -> this.warnings.add(text.english()));
      }
   }

   /** The entry for an admin's draft of a command, or null. */
   private static String entry(Path dir, UUID admin) throws Exception {
      return Notes.of(dir).read(DraftJournal.NOTES + admin + ".commands");
   }

   private static void put(Path dir, UUID admin, String text) throws Exception {
      Notes.of(dir).write(DraftJournal.NOTES + admin + ".commands", text);
   }

   /** Where an older version kept an entry: a file of its own. */
   private static Path oldFile(Path dir, String name) throws Exception {
      return Files.createDirectories(dir.resolve(DraftJournal.OLD_DIRECTORY)).resolve(name);
   }

   private static DraftSession openManual(DraftSessionManager manager, Path dir, UUID admin, boolean edit) throws Exception {
      Path file = dir.resolve("commands/default.yaml");
      DraftTarget target = new DraftTarget(DraftTarget.Kind.COMMAND, "builtin", file);
      byte[] bytes = Files.readAllBytes(file);
      DraftSession session = manager.open(admin, target, DraftDocuments.load(bytes), ManagedFileWriter.sha256(bytes), new String(bytes, StandardCharsets.UTF_8));
      if (edit) {
         session.set("builtin.command", "changed", manager.now());
      }
      return session;
   }

   // ---- tests --------------------------------------------------------------------------------------

   private static void off() throws Exception {
      try (Harness web = harness()) {
         web.login();
         web.mutate(MUTATION);
         Journaled j = new Journaled(web.dir, web.browser.service().sessions());
         j.enabled.set(false);
         j.journal.tick();
         check(j.journal.entries().isEmpty(), "with the journal off a changed draft writes nothing");
         check(j.journal.restoreAll() == 0, "restoring with the journal off does nothing");
         j.enabled.set(true);
         j.journal.tick();
         check(j.journal.entries().size() == 1, "(turned on while the proxy runs, it is written)");
         j.enabled.set(false);
         j.journal.tick();
         check(j.journal.entries().isEmpty(), "turning it off deletes what was written");
      }

      Path dir = fixture();
      put(dir, UUID.randomUUID(), "{}");
      UUID leftover = UUID.randomUUID();
      Files.writeString(oldFile(dir, leftover + ".json"), "{}", StandardCharsets.UTF_8);
      Files.writeString(oldFile(dir, leftover + ".triggers.json"), "{}", StandardCharsets.UTF_8);
      Files.writeString(oldFile(dir, "note.txt"), "keep", StandardCharsets.UTF_8);
      Journaled j = new Journaled(dir, new DraftSessionManager());
      j.enabled.set(false);
      j.journal.tick();
      check(j.journal.entries().isEmpty() && names(dir.resolve(DraftJournal.OLD_DIRECTORY)).equals(List.of("note.txt")), "a start with it off deletes leftover entries, also those of an older version, and nothing that is not an entry");
      Path other = fixture();
      Files.writeString(oldFile(other, leftover + ".json"), "{}", StandardCharsets.UTF_8);
      j = new Journaled(other, new DraftSessionManager());
      j.enabled.set(false);
      j.journal.tick();
      check(!Files.exists(other.resolve(DraftJournal.OLD_DIRECTORY)), "and the folder when nothing else is in it");
   }

   private static void writes() throws Exception {
      try (Harness web = harness()) {
         web.login();
         Journaled j = new Journaled(web.dir, web.browser.service().sessions());
         j.journal.tick();
         check(j.journal.entries().isEmpty(), "no draft, no entry");
         web.mutate(MUTATION);
         j.journal.tick();
         String text = entry(web.dir, web.editor.id());
         check(text != null && j.journal.entries().equals(List.of(web.editor.id())) && !Files.exists(web.dir.resolve(DraftJournal.OLD_DIRECTORY)), "a changed draft is noted under <uuid>.commands (M36: one entry per kind), without a hidden folder");
         check(text.contains("\"kind\":\"COMMAND\"") && text.contains("builtin") && text.contains("\"revision\":1") && text.contains("\"fingerprint\""), "it records the target, the revision and the file fingerprint");
         check(!text.toLowerCase().contains("csrf") && !text.toLowerCase().contains("cookie") && !text.toLowerCase().contains("token") && !text.contains(web.sessionId), "it holds no session, cookie, token or confirmation");
         j.clock[0] += 5_000L;
         j.journal.tick();
         check(entry(web.dir, web.editor.id()).equals(text), "an unchanged draft is not rewritten");
         web.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"7s\"}"));
         j.journal.tick();
         String second = entry(web.dir, web.editor.id());
         check(!second.equals(text) && second.contains("7s") && second.contains("\"revision\":2"), "the next edit is written");

         UUID idle = UUID.randomUUID();
         openManual(web.browser.service().sessions(), web.dir, idle, false);
         j.journal.tick();
         check(entry(web.dir, idle) == null, "a draft that changes nothing is not journaled");
      }
   }

   private static void restart() throws Exception {
      Path dir = fixture();
      UUID admin = UUID.randomUUID();
      String dump;
      int revision;
      String fingerprint;
      try (Harness first = harness(dir, admin)) {
         first.login();
         first.mutate(MUTATION);
         first.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"2s\"}"));
         DraftSession live = first.browser.service().sessions().find(admin).orElseThrow();
         dump = live.document().dump();
         revision = live.revision();
         fingerprint = live.baseFingerprint();
         Journaled j = new Journaled(dir, first.browser.service().sessions());
         j.journal.tick();
      }

      try (Harness second = harness(dir, admin)) {
         check(second.browser.service().sessions().find(admin).isEmpty(), "a fresh process starts with no draft");
         Journaled j = new Journaled(dir, second.browser.service().sessions());
         check(j.journal.restoreAll() == 1, "the journal brings one draft back");
         DraftSession back = second.browser.service().sessions().find(admin).orElseThrow();
         check(back.restored() && back.revision() == revision && back.document().dump().equals(dump), "same text, same revision, marked as restored");
         check(back.changed() && back.state() == DraftSession.State.EDITING, "it is a pending draft that changes the file");
         check(fingerprint.equals(back.baseFingerprint()) && back.target().sourceName().equals("commands/default.yaml"), "same target and base fingerprint");
         check(!back.baseText().equals(back.document().dump()), "the baseline is the file as opened, so the diff still shows the edits");

         second.login();
         String view = second.get("/api/draft").body();
         check(view.contains("\"restored\":true") && view.contains("\"name\":\"builtin\""), "the page is told it is a restored draft");
         second.postJson("/api/commands/builtin/actions", cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"9s\"}"));
         check(!back.restored() && second.get("/api/draft").body().contains("\"restored\":false"), "once the person edits it again it is no longer flagged as restored");
         check(second.browser.service().sessions().find(admin).orElseThrow() == back && back.revision() == revision + 1, "(the same draft carries on from its old revision)");
         String before = second.read("commands/default.yaml");
         check(!before.contains("2s"), "nothing was written to the config by restoring");
         String code = second.mint();
         check(code != null, "a restored draft validates and mints an apply code like any other");
         WebServer.ApplyResult done = second.server.apply(second.editor, code, false);
         check(done.applied() && second.read("commands/default.yaml").contains("2s"), "and saves through the normal path");
         j.journal.tick();
         check(j.journal.entries().isEmpty(), "a saved draft leaves no journal entry");

         Journaled again = new Journaled(dir, new DraftSessionManager());
         check(again.journal.restoreAll() == 0, "nothing comes back after it was saved");
      }
   }

   private static void stale() throws Exception {
      Path dir = fixture();
      UUID admin = UUID.randomUUID();
      try (Harness first = harness(dir, admin)) {
         first.login();
         first.mutate(MUTATION);
         new Journaled(dir, first.browser.service().sessions()).journal.tick();
      }

      Files.writeString(dir.resolve("commands/default.yaml"), Files.readString(dir.resolve("commands/default.yaml")) + "\n# edited by hand meanwhile\n", StandardCharsets.UTF_8);
      try (Harness second = harness(dir, admin)) {
         Journaled j = new Journaled(dir, second.browser.service().sessions());
         check(j.journal.restoreAll() == 1, "a draft is restored even if its file changed (the person decides what to do)");
         second.login();
         String code = second.mint();
         String before = second.read("commands/default.yaml");
         WebServer.ApplyResult done = code == null ? null : second.server.apply(second.editor, code, false);
         check(done != null && !done.applied(), "but saving it is refused because the file changed since the draft was opened");
         check(second.read("commands/default.yaml").equals(before) && before.contains("edited by hand"), "and the hand edit is untouched");
      }
   }

   private static void endings() throws Exception {
      Path dir = fixture();
      long[] clock = {5_000L};
      DraftSessionManager manager = new DraftSessionManager(600_000L, () -> clock[0]);
      Journaled j = new Journaled(dir, manager);
      UUID u = UUID.randomUUID();

      DraftSession s = openManual(manager, dir, u, true);
      j.journal.tick();
      check(entry(dir, u) != null, "(a draft is journaled)");
      manager.discard(u, s);
      j.journal.tick();
      check(entry(dir, u) == null, "discarding the draft removes its entry");

      openManual(manager, dir, u, true);
      j.journal.tick();
      manager.disconnect(u);
      j.journal.tick();
      check(entry(dir, u) == null, "a disconnect removes it");

      openManual(manager, dir, u, true);
      j.journal.tick();
      clock[0] += 601_000L;
      manager.sweep(clock[0]);
      j.journal.tick();
      check(entry(dir, u) == null, "idle expiry removes it");

      DraftSession reverted = openManual(manager, dir, u, true);
      j.journal.tick();
      reverted.set("builtin.command", "builtin", manager.now());
      check(manager.releaseIfUnchanged(u), "(an undone draft is released)");
      j.journal.tick();
      check(entry(dir, u) == null, "a draft released because it changes nothing removes it");

      DraftSession saved = openManual(manager, dir, u, true);
      j.journal.tick();
      saved.close();
      manager.closed(saved);
      j.journal.tick();
      check(entry(dir, u) == null, "a successful save removes it");

      DraftSession undone = openManual(manager, dir, u, true);
      j.journal.tick();
      undone.set("builtin.command", "builtin", manager.now());
      j.journal.tick();
      check(entry(dir, u) == null, "a draft edited back to the original removes its entry even if it is still open");

      openManual(manager, dir, u, true);
      j.journal.tick();
      String first = entry(dir, u);
      DraftSession replacement = openManual(manager, dir, u, true);
      replacement.set("builtin.command", "other", manager.now());
      j.journal.tick();
      String second = entry(dir, u);
      check(!first.equals(second) && second.contains("other"), "opening another draft replaces the entry");

      put(dir, UUID.randomUUID(), "{}");
      j.journal.tick();
      check(j.journal.entries().equals(List.of(u)), "an entry whose admin has no draft is removed");
   }

   private static DraftSession openTrigger(DraftSessionManager manager, Path dir, UUID admin) throws Exception {
      Path file = dir.resolve("triggers/default.yaml");
      DraftTarget target = new DraftTarget(DraftTarget.Kind.TRIGGER, "builtin_welcome", file);
      byte[] bytes = Files.readAllBytes(file);
      DraftSession session = manager.open(admin, target, DraftDocuments.load(bytes), ManagedFileWriter.sha256(bytes), new String(bytes, StandardCharsets.UTF_8));
      session.set("builtin_welcome.on", "server_switch", manager.now());
      return session;
   }

   private static void kinds() throws Exception {
      Path dir = fixture();
      long[] clock = {5_000L};
      DraftSessionManager manager = new DraftSessionManager(600_000L, () -> clock[0]);
      Journaled j = new Journaled(dir, manager);
      UUID u = UUID.randomUUID();
      String triggerNote = DraftJournal.NOTES + u + ".triggers";

      DraftSession command = openManual(manager, dir, u, true);
      DraftSession trigger = openTrigger(manager, dir, u);
      check(manager.find(u, DraftTarget.Kind.COMMAND).orElse(null) == command && manager.find(u, DraftTarget.Kind.TRIGGER).orElse(null) == trigger
         && command.state() != DraftSession.State.CLOSED && manager.size() == 2, "opening a trigger draft keeps the command draft open beside it");
      check(manager.find(u).orElse(null) == trigger, "outside a request the admin's draft is the kind they opened last");
      try (DraftSessionManager.Scope ignored = manager.scope(DraftTarget.Kind.COMMAND)) {
         check(manager.find(u).orElse(null) == command, "inside a request scope it is the request's kind");
      }
      check(manager.find(u).orElse(null) == trigger, "and the scope ends with the request");
      manager.focus(u, DraftTarget.Kind.COMMAND);
      check(manager.find(u).orElse(null) == command, "browsing the other kind in chat points at its draft");

      DraftSession second = openManual(manager, dir, u, true);
      check(command.state() == DraftSession.State.CLOSED && manager.find(u, DraftTarget.Kind.COMMAND).orElse(null) == second
         && manager.find(u, DraftTarget.Kind.TRIGGER).orElse(null) == trigger, "a new command draft replaces only the command draft");

      j.journal.tick();
      check(entry(dir, u) != null && Notes.of(dir).read(triggerNote) != null && j.journal.entries().size() == 2, "each kind has its own entry");

      clock[0] += 400_000L;
      manager.touchAll(u);
      clock[0] += 400_000L;
      manager.sweep(clock[0]);
      check(manager.size() == 2, "the page's activity keeps both drafts alive, whichever kind is on screen");

      try (DraftSessionManager.Scope ignored = manager.scope(DraftTarget.Kind.TRIGGER)) {
         check(manager.disconnect(u), "(Discard on the Triggers page)");
      }
      j.journal.tick();
      check(manager.find(u, DraftTarget.Kind.TRIGGER).isEmpty() && manager.find(u, DraftTarget.Kind.COMMAND).orElse(null) == second
         && Notes.of(dir).read(triggerNote) == null && entry(dir, u) != null, "discarding one kind leaves the other and its entry");

      DraftSession again = openTrigger(manager, dir, u);
      check(manager.disconnectAll(u) && manager.size() == 0 && again.state() == DraftSession.State.CLOSED, "leaving the proxy discards both");
      j.journal.tick();
      check(j.journal.entries().isEmpty(), "and both entries");

      // the files of an older version: <uuid>.json up to M36, then one per kind
      openManual(manager, dir, u, true);
      openTrigger(manager, dir, u);
      j.journal.tick();
      Files.writeString(oldFile(dir, u + ".json"), entry(dir, u), StandardCharsets.UTF_8);
      Files.writeString(oldFile(dir, u + ".triggers.json"), Notes.of(dir).read(triggerNote), StandardCharsets.UTF_8);
      manager.disconnectAll(u);
      j.journal.tick();
      DraftSessionManager fresh = new DraftSessionManager();
      Journaled k = new Journaled(dir, fresh);
      check(j.journal.entries().isEmpty() && k.journal.restoreAll() == 2 && fresh.find(u, DraftTarget.Kind.COMMAND).isPresent() && fresh.find(u, DraftTarget.Kind.TRIGGER).isPresent(), "the entries of an older version, each in a file of its own, are restored");
      check(!Files.exists(dir.resolve(DraftJournal.OLD_DIRECTORY)), "and their folder is gone");
      k.journal.tick();
      check(entry(dir, u) != null && Notes.of(dir).names(DraftJournal.NOTES).size() == 2, "the one under the oldest name, without a kind, is written again under its kind");
   }

   private static String validEntry(Path dir, UUID admin) throws Exception {
      DraftSessionManager manager = new DraftSessionManager();
      Journaled j = new Journaled(dir, manager);
      openManual(manager, dir, admin, true);
      j.journal.tick();
      return entry(dir, admin);
   }

   private static void hostile() throws Exception {
      Path template = fixture();
      UUID admin = UUID.randomUUID();
      String valid = validEntry(template, admin);
      java.util.function.BiFunction<String, String, Boolean> restores = (name, text) -> {
         try {
            int restored = 0;
            for (boolean file : new boolean[] {false, true}) {
               Path dir = fixture();
               if (file) {
                  Files.writeString(oldFile(dir, admin + ".commands.json"), text, StandardCharsets.UTF_8);
               } else {
                  put(dir, admin, text);
               }

               DraftSessionManager manager = new DraftSessionManager();
               Journaled j = new Journaled(dir, manager);
               int count = j.journal.restoreAll();
               boolean deleted = j.journal.entries().isEmpty() && !Files.exists(dir.resolve(DraftJournal.OLD_DIRECTORY));
               check(count == 0 && deleted && manager.find(admin).isEmpty(), name + (file ? ", in a file of an older version," : "") + " is deleted and not restored");
               restored += count;
            }

            return restored == 0;
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };

      Path good = fixture();
      put(good, admin, valid);
      DraftSessionManager goodManager = new DraftSessionManager();
      check(new Journaled(good, goodManager).journal.restoreAll() == 1 && goodManager.find(admin).isPresent(), "(the unmodified entry restores)");

      restores.apply("an entry that is not JSON", "not json");
      restores.apply("an entry of another version", valid.replace("\"v\":1", "\"v\":2"));
      restores.apply("an entry that names another admin", valid.replace(admin.toString(), UUID.randomUUID().toString()));
      restores.apply("an entry for a file outside commands/", valid.replace("\"file\":\"default.yaml\"", "\"file\":\"../config.yaml\""));
      restores.apply("an entry for a file with a path", valid.replace("\"file\":\"default.yaml\"", "\"file\":\"sub/default.yaml\""));
      restores.apply("an entry for a non-YAML file", valid.replace("\"file\":\"default.yaml\"", "\"file\":\"default.txt\""));
      restores.apply("an entry of an unknown kind", valid.replace("\"kind\":\"COMMAND\"", "\"kind\":\"WIDGET\""));
      restores.apply("an entry whose name has a slash", valid.replace("\"name\":\"builtin\"", "\"name\":\"a/b\""));
      restores.apply("an entry with unreadable draft text", valid.replaceFirst("\"draft\":\"[^\"]*", "\"draft\":\"a: [unclosed"));
      restores.apply("an entry dated in the far future", valid.replaceFirst("\"savedAt\":\\d+", "\"savedAt\":99999999999999"));
      restores.apply("an entry with a negative revision", valid.replace("\"revision\":1", "\"revision\":-5"));
      restores.apply("an oversize entry", valid + " ".repeat(DraftJournal.MAX_CHARS));

      Path old = fixture();
      put(old, admin, valid);
      Journaled aged = new Journaled(old, new DraftSessionManager());
      aged.clock[0] += DraftJournal.MAX_AGE_MILLIS + 60_000L;
      check(aged.journal.restoreAll() == 0 && entry(old, admin) == null, "an entry older than 24 hours is deleted and not restored");

      Path odd = fixture();
      Notes.of(odd).write(DraftJournal.NOTES + "../../config", valid);
      Files.writeString(oldFile(odd, "notes.json"), valid, StandardCharsets.UTF_8);
      Files.writeString(oldFile(odd, admin + ".json.tmp"), "half written", StandardCharsets.UTF_8);
      Files.createDirectories(oldFile(odd, admin + ".json"));
      DraftSessionManager oddManager = new DraftSessionManager();
      check(new Journaled(odd, oddManager).journal.restoreAll() == 0 && oddManager.find(admin).isEmpty() && Notes.of(odd).names(DraftJournal.NOTES).isEmpty(), "an entry without an admin's id is not restored");
      check(names(odd.resolve(DraftJournal.OLD_DIRECTORY)).equals(List.of(admin + ".json", "notes.json")), "(in the old folder only a leftover temporary file is cleaned up)");

      // one that cannot be read does not cost the others
      Path mixed = fixture();
      UUID second = UUID.randomUUID();
      Files.write(oldFile(mixed, admin + ".commands.json"), new byte[] {(byte)0xC3, (byte)0x28, (byte)0xFF});
      Files.writeString(oldFile(mixed, second + ".commands.json"), valid.replace(admin.toString(), second.toString()), StandardCharsets.UTF_8);
      DraftSessionManager mixedManager = new DraftSessionManager();
      Journaled some = new Journaled(mixed, mixedManager);
      check(some.journal.restoreAll() == 1 && mixedManager.find(second).isPresent() && some.warnings.size() == 1 && some.warnings.get(0).contains(admin.toString()) && !Files.exists(mixed.resolve(DraftJournal.OLD_DIRECTORY)),
         "a file of an older version that is no text is said and deleted, the others are restored " + some.warnings);

      // notes that cannot be read or written now
      Path broken = fixture();
      Notes.install(broken, new Notes() {
         @Override
         public String read(String name) throws java.io.IOException {
            throw new java.io.IOException("not now");
         }

         @Override
         public void write(String name, String text) throws java.io.IOException {
            throw new java.io.IOException("not now");
         }

         @Override
         public List<String> names(String beginning) throws java.io.IOException {
            throw new java.io.IOException("not now");
         }
      });
      Files.writeString(oldFile(broken, admin + ".commands.json"), valid, StandardCharsets.UTF_8);
      DraftSessionManager brokenManager = new DraftSessionManager();
      Journaled without = new Journaled(broken, brokenManager);
      check(without.journal.restoreAll() == 0 && Files.exists(oldFile(broken, admin + ".commands.json")), "where nothing can be noted an older version's file stays for the next start");
      openManual(brokenManager, broken, second, true);
      without.warnings.clear();
      without.journal.tick();
      without.journal.flushAndFreeze();
      check(brokenManager.find(second).isPresent() && !without.warnings.isEmpty() && without.warnings.get(0).contains("not now"), "a draft goes on without the journal, and why is said " + without.warnings);

      Path link = fixture();
      Path outside = Files.createTempFile("m15c5-outside", ".json");
      Files.writeString(outside, valid, StandardCharsets.UTF_8);
      try {
         Files.createSymbolicLink(oldFile(link, admin + ".commands.json"), outside);
         DraftSessionManager linkManager = new DraftSessionManager();
         check(new Journaled(link, linkManager).journal.restoreAll() == 0 && linkManager.find(admin).isEmpty() && Files.readString(outside, StandardCharsets.UTF_8).equals(valid), "a symbolic link is not followed");
      } catch (UnsupportedOperationException | java.io.IOException e) {
         check(true, "(symbolic links unavailable here: skipped)");
      }

      Path busy = fixture();
      DraftSessionManager busyManager = new DraftSessionManager();
      DraftSession existing = openManual(busyManager, busy, admin, true);
      put(busy, admin, valid);
      check(new Journaled(busy, busyManager).journal.restoreAll() == 0 && busyManager.find(admin).orElseThrow() == existing, "an admin's live draft is never replaced by a restored one");
   }

   private static void freeze() throws Exception {
      Path dir = fixture();
      UUID u = UUID.randomUUID();
      DraftSessionManager manager = new DraftSessionManager();
      Journaled j = new Journaled(dir, manager);
      openManual(manager, dir, u, true);
      check(entry(dir, u) == null, "(not yet written: no pass has run)");
      j.journal.flushAndFreeze();
      check(entry(dir, u) != null, "flushing writes the open drafts at once");
      manager.disconnect(u);
      j.journal.tick();
      check(entry(dir, u) != null, "the disconnects of a shutdown do not erase the journal");

      DraftSessionManager next = new DraftSessionManager();
      check(new Journaled(dir, next).journal.restoreAll() == 1 && next.find(u).isPresent(), "and the next run gets the draft back");

      Path off = fixture();
      DraftSessionManager offManager = new DraftSessionManager();
      Journaled disabled = new Journaled(off, offManager);
      disabled.enabled.set(false);
      openManual(offManager, off, u, true);
      disabled.journal.flushAndFreeze();
      check(disabled.journal.entries().isEmpty(), "with the journal off even the shutdown flush writes nothing");
   }

   private static void web() throws Exception {
      Path dir = fixture();
      UUID admin = UUID.randomUUID();
      try (Harness first = harness(dir, admin)) {
         first.login();
         first.mutate(MUTATION);
         new Journaled(dir, first.browser.service().sessions()).journal.tick();
         check(!first.get("/api/draft").body().contains("\"restored\":true"), "an ordinary draft is not marked restored");
         first.server.stop();
         check(first.server.start(), "(the listener restarts)");
         first.login();
         check(first.get("/api/session").body().contains("\"name\":\"builtin\""), "stopping and starting the listener keeps the draft: only a proxy restart loses it");
      }

      try (Harness second = harness(dir, admin)) {
         new Journaled(dir, second.browser.service().sessions()).journal.restoreAll();
         second.login();
         String session = second.get("/api/session").body();
         check(session.contains("\"restored\":true") && session.contains("\"draftRemainingMs\""), "after a restart the session view marks the draft as restored and gives it a fresh idle time");
      }
   }

   // ---- apply codes --------------------------------------------------------------------------------

   private static String cmd(String json) {
      return "{" + json + "}";
   }

   private static int backups(Path dir, String fileName) throws Exception {
      Path backups = dir.resolve("commands/.editor-backups");
      if (!Files.isDirectory(backups)) {
         return 0;
      }

      try (Stream<Path> listing = Files.list(backups)) {
         return (int)listing.filter(path -> path.getFileName().toString().startsWith(fileName + ".")).count();
      }
   }

   private static List<String> names(Path folder) throws Exception {
      try (Stream<Path> files = Files.list(folder)) {
         return files.map(file -> file.getFileName().toString()).sorted().toList();
      }
   }

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("m10d-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/_editor.yml"), MANAGED_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/default.yaml"), """
         builtin_welcome:
           on: join
           actions:
             - type: message
               message: "Built-in welcome"
         """, StandardCharsets.UTF_8);
      return dir;
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String key = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(key) ? document.getSection(key) : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      Path directory = dir.resolve(kind);
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(directory)) {
         List<Path> files = listing
            .filter(Files::isRegularFile)
            .filter(path -> {
               String name = path.getFileName().toString().toLowerCase();
               return (name.endsWith(".yml") || name.endsWith(".yaml")) && !name.startsWith(".");
            })
            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
            .toList();
         for (Path file : files) {
            result.add(source(dir, file));
         }
      }

      return result;
   }

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }

   private static EditorService service(Path dir, ManagedFileWriter.Reloader reloader) {
      return new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, reloader);
   }

   private static EditorBrowser browser(Path dir) {
      return browser(dir, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
   }

   private static EditorBrowser browser(Path dir, ManagedFileWriter.Reloader reloader) {
      EditorService service = service(dir, reloader);
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      return new EditorBrowser(service, catalog);
   }

   // ---- web harness --------------------------------------------------------------------------------

   private record Clock(long[] value) implements LongSupplier {
      @Override
      public long getAsLong() {
         return this.value[0];
      }
   }

   private static final class Harness implements AutoCloseable {
      private final Path dir;
      private final Map<UUID, EditorActor> actors;
      private final WebSessions sessions;
      private final WebServer server;
      private final EditorBrowser browser;
      private final HttpClient client;
      private final Actor editor;
      private String csrf;
      private String cookie;
      private String sessionId;

      private Harness(
         Path dir, Map<UUID, EditorActor> actors, WebSessions sessions, WebServer server, EditorBrowser browser, Actor editor
      ) {
         this.dir = dir;
         this.actors = actors;
         this.sessions = sessions;
         this.server = server;
         this.browser = browser;
         this.editor = editor;
         this.client = HttpClient.newHttpClient();
      }

      private String base() {
         return "http://127.0.0.1:" + this.server.port();
      }

      private String read(String relative) throws Exception {
         return Files.readString(this.dir.resolve(relative), StandardCharsets.UTF_8);
      }

      private int backups(String fileName) throws Exception {
         return M15c5Check.backups(this.dir, fileName);
      }

      private void login() throws Exception {
         HttpResponse<String> redeem = this.postJson("/api/session/redeem", "{\"pairingToken\":\"" + this.sessions.startPairing(this.editor.id()) + "\"}");
         this.csrf = field(redeem.body(), "csrfToken");
         String setCookie = redeem.headers().firstValue("set-cookie").orElse(null);
         if (setCookie != null) {
            int semicolon = setCookie.indexOf(';');
            this.cookie = semicolon < 0 ? setCookie : setCookie.substring(0, semicolon);
            int equals = this.cookie.indexOf('=');
            this.sessionId = equals < 0 ? null : this.cookie.substring(equals + 1);
         }
      }

      private void mutate(String json) throws Exception {
         HttpResponse<String> response = this.postJson("/api/commands/builtin/actions", json);
         if (response.statusCode() != 200) {
            throw new IllegalStateException("mutation failed: " + response.statusCode() + " " + response.body());
         }
      }

      private HttpResponse<String> mintResponse() throws Exception {
         return this.postJson("/api/draft/apply-code", "{}");
      }

      private String mint() throws Exception {
         HttpResponse<String> response = this.mintResponse();
         return response.statusCode() == 200 ? field(response.body(), "code") : null;
      }

      private HttpResponse<String> get(String path) throws Exception {
         return this.send("GET", path, null);
      }

      private HttpResponse<String> postJson(String path, String body) throws Exception {
         return this.send("POST", path, body);
      }

      private HttpResponse<String> send(String method, String path, String body) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.base() + path));
         if (body != null) {
            request.header("Content-Type", "application/json");
         }

         if (this.csrf != null) {
            request.header("X-CSRF-Token", this.csrf);
         }

         if (this.cookie != null) {
            request.header("Cookie", this.cookie);
         }

         request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static Harness harness(String... permissions) throws Exception {
      return harness(fixture(), null, permissions);
   }

   private static Harness harness(Path dir, UUID editorId, String... permissions) throws Exception {
      EditorBrowser browser = browser(dir);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = new Actor(editorId == null ? UUID.randomUUID() : editorId,
         Set.of(permissions.length == 0 ? new String[] {EditorPermission.BROWSE, EditorPermission.EDIT} : permissions));
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      return new Harness(dir, actors, sessions, server, browser, editor);
   }

   private static String field(String json, String key) {
      if (json == null) {
         return null;
      }

      String needle = "\"" + key + "\":\"";
      int start = json.indexOf(needle);
      return start < 0 ? null : json.substring(start + needle.length(), json.indexOf('"', start + needle.length()));
   }
}
