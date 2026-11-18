import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftInspector;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftSessionManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * M8a-2 pure-logic checks: permissions, session lifecycle (timeout/disconnect/replay), draft isolation, validation
 * through the real parsers, unknown-field survival, and the safe writer with backup/rollback. No proxy, no Velocity
 * runtime. Design: docs/M8A_EDITOR_FOUNDATION_DESIGN.md
 */
public class M8a2Check {
   private static int passed;
   private static int failed;

   private static final String TRIGGER_FILE = """
      welcome:
        on: join
        x-owner: ops-team
        x-meta:
          ticket: 4711
          tags: [a, b]
        actions:
          - type: message
            message: "Hello %player%"
            x-future: keep-me
      other:
        on: join
        actions:
          - type: broadcast
            message: "hi"
      """;

   public static void main(String[] args) throws Exception {
      section("permissions", M8a2Check::permissions);
      section("session lifecycle: binding, revision, replay", M8a2Check::sessions);
      section("session timeout and disconnect discard drafts", M8a2Check::timeouts);
      section("draft never mutates the active document", M8a2Check::draftIsolation);
      section("unknown fields survive an edit", M8a2Check::unknownFields);
      section("validation uses the real parsers in context", M8a2Check::validation);
      section("writer: validate first, then backup + atomic write", M8a2Check::writerSuccess);
      section("writer: failed validation leaves the file untouched", M8a2Check::writerRejectsInvalid);
      section("writer: rejected reload rolls back the file", M8a2Check::writerRollback);
      section("writer: stale fingerprint aborts", M8a2Check::writerStale);
      section("privileged action detection", M8a2Check::privileged);
      section("end-to-end: open, validate, save", M8a2Check::endToEnd);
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

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   private static DraftSession openTriggerDraft(DraftSessionManager manager, UUID admin, String text) throws Exception {
      return manager.open(admin, new DraftTarget(DraftTarget.Kind.TRIGGER, "welcome", Path.of("triggers/_editor.yml")),
         DraftDocuments.load(text), ManagedFileWriter.sha256(text.getBytes(StandardCharsets.UTF_8)));
   }

   private static ConfigManager.Source source(String file, String yaml, String wrapper) throws Exception {
      YamlDocument document = DraftDocuments.load(yaml);
      Section definitions = wrapper != null && document.isSection(wrapper) ? document.getSection(wrapper) : document;
      return new ConfigManager.Source(file, definitions);
   }

   private static DraftValidator.Context emptyContext() {
      return new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS);
   }

   private static ManagedFileWriter.Reloader reloader(boolean applied) {
      return () -> new LoadReport(applied, 0, 0, 0, 0, 0, new Problems());
   }

   // ---- checks ---------------------------------------------------------------------------------------------------

   private static void permissions() {
      Actor none = actor();
      check(!EditorPermission.canBrowse(none) && !EditorPermission.canEdit(none), "no permission: nothing allowed");
      Actor browse = actor(EditorPermission.BROWSE);
      check(EditorPermission.canBrowse(browse) && !EditorPermission.canEdit(browse), "browse only: edit denied");
      Actor edit = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      check(EditorPermission.canEdit(edit) && !EditorPermission.canUsePrivileged(edit), "edit without privileged");
      Actor full = actor(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED);
      check(EditorPermission.canUsePrivileged(full), "privileged granted");
   }

   private static void sessions() throws Exception {
      AtomicLong clock = new AtomicLong(1_000);
      DraftSessionManager manager = new DraftSessionManager(60_000, clock::get);
      UUID admin = UUID.randomUUID();
      DraftSession session = openTriggerDraft(manager, admin, TRIGGER_FILE);
      check(session.admin().equals(admin) && session.revision() == 0, "new draft bound to its admin, revision 0");
      check(manager.find(admin).isPresent(), "the owning admin can find the draft");
      check(manager.find(UUID.randomUUID()).isEmpty(), "another admin cannot see this draft");

      DraftSession.Confirmation stale = session.newConfirmation();
      session.set("welcome.cooldown", "5m", clock.incrementAndGet());
      check(session.revision() == 1, "edit bumps the revision");
      check(!session.accept(stale), "a confirmation for the old revision is stale and rejected");

      DraftSession.Confirmation fresh = session.newConfirmation();
      check(session.accept(fresh), "a fresh confirmation is accepted");
      check(!session.accept(fresh), "the same confirmation cannot be replayed");

      manager.open(admin, new DraftTarget(DraftTarget.Kind.TRIGGER, "x", Path.of("triggers/_editor.yml")), DraftDocuments.load(""), null);
      check(manager.size() == 1, "one draft per admin: opening again replaces the old one");
   }

   private static void timeouts() throws Exception {
      AtomicLong clock = new AtomicLong(1_000);
      DraftSessionManager manager = new DraftSessionManager(60_000, clock::get);
      UUID admin = UUID.randomUUID();
      openTriggerDraft(manager, admin, TRIGGER_FILE);
      check(manager.size() == 1, "draft present before timeout");

      clock.set(1_000 + 60_001);
      check(manager.find(admin).isEmpty(), "idle draft is discarded after the timeout");

      UUID other = UUID.randomUUID();
      openTriggerDraft(manager, other, TRIGGER_FILE);
      manager.touch(other);
      check(manager.find(other).isPresent(), "touch keeps a draft alive");
      check(manager.disconnect(other), "disconnect discards the draft");
      check(manager.find(other).isEmpty(), "disconnected draft is gone");
   }

   private static void draftIsolation() throws Exception {
      YamlDocument active = DraftDocuments.load(TRIGGER_FILE);
      String snapshot = active.dump();
      YamlDocument draft = DraftDocuments.load(snapshot);
      draft.set("welcome.enabled", false);
      check(active.dump().equals(snapshot), "editing the draft does not touch the active document");
      check(!active.getSection("welcome").contains("enabled"), "the active tree has no draft change");
   }

   private static void unknownFields() throws Exception {
      YamlDocument draft = DraftDocuments.load(TRIGGER_FILE);
      draft.getSection("welcome").set("cooldown", "5m");
      Section welcome = draft.getSection("welcome");
      @SuppressWarnings("unchecked")
      List<Object> actions = (List<Object>)welcome.getList("actions");
      @SuppressWarnings("unchecked")
      java.util.Map<Object, Object> first = (java.util.Map<Object, Object>)actions.get(0);
      first.put("message", "Welcome %player%!");

      YamlDocument back = DraftDocuments.load(draft.dump());
      Section w = back.getSection("welcome");
      check("ops-team".equals(w.getString("x-owner")), "unknown scalar kept");
      check(w.getInt("x-meta.ticket") == 4711, "unknown nested section kept");
      check(List.of("a", "b").equals(w.getList("x-meta.tags")), "unknown list kept");
      @SuppressWarnings("unchecked")
      java.util.Map<Object, Object> firstBack = (java.util.Map<Object, Object>)((List<?>)w.getList("actions")).get(0);
      check("keep-me".equals(firstBack.get("x-future")), "unknown action field kept");
      check("Welcome %player%!".equals(firstBack.get("message")), "known field edited");
      check("5m".equals(w.getString("cooldown")), "known field added");
      check(back.getSection("other") != null, "unrelated definition kept");
   }

   private static void validation() throws Exception {
      ConfigManager.Source manual = source(
         "triggers/manual.yml", "manual_trigger:\n  on: join\n  actions:\n    - type: broadcast\n      message: hi\n", null
      );
      DraftValidator.Context base = new DraftValidator.Context(List.of(), List.of(manual), ChainSettings.DEFAULTS);

      DraftSession valid = openTriggerDraft(new DraftSessionManager(), UUID.randomUUID(), TRIGGER_FILE);
      DraftValidator.Result ok = DraftValidator.validate(valid, base);
      check(ok.ok(), "a valid draft passes (errors=" + ok.errors() + ")");

      DraftSession invalid = openTriggerDraft(new DraftSessionManager(), UUID.randomUUID(), TRIGGER_FILE);
      invalid.set("welcome.cooldown", "banana", 0);
      DraftValidator.Result bad = DraftValidator.validate(invalid, base);
      check(bad.errors() > 0, "an invalid edit is rejected by the real parser");
      check(bad.feedback().stream().anyMatch(row -> row.detail().contains("cooldown")), "feedback points at the offending field");

      String duplicateText = "manual_trigger:\n  on: join\n  actions:\n    - type: broadcast\n      message: hi\n";
      DraftSession duplicate = openTriggerDraft(new DraftSessionManager(), UUID.randomUUID(), duplicateText);
      DraftValidator.Result duplicated = DraftValidator.validate(duplicate, base);
      check(duplicated.feedback().stream().anyMatch(row -> row.detail().contains("duplicate trigger name")),
         "a name already used in another file is reported as a duplicate");

      ConfigManager.Source previous = source(
         "triggers/_editor.yml", "welcome:\n  on: join\n  actions:\n    - type: broadcast\n      message: old\n", null
      );
      DraftValidator.Context replacement = new DraftValidator.Context(List.of(), List.of(previous), ChainSettings.DEFAULTS);
      DraftSession one = openTriggerDraft(new DraftSessionManager(), UUID.randomUUID(), TRIGGER_FILE);
      DraftValidator.Result sameFile = DraftValidator.validate(one, replacement);
      check(sameFile.ok(), "the draft replaces its own file rather than duplicating it");
   }

   private static void writerSuccess() throws Exception {
      Path dir = Files.createTempDirectory("m8a2-writer");
      Path target = dir.resolve("_editor.yml");
      Files.writeString(target, TRIGGER_FILE, StandardCharsets.UTF_8);
      String fingerprint = ManagedFileWriter.fingerprint(target);

      byte[] next = TRIGGER_FILE.replace("Hello %player%", "Welcome back %player%").getBytes(StandardCharsets.UTF_8);
      ManagedFileWriter writer = new ManagedFileWriter(reloader(true));
      ManagedFileWriter.Outcome outcome = writer.save(target, next, fingerprint, bytes -> new Problems());

      check(outcome.saved(), "the save succeeds when validation and reload pass");
      check(new String(Files.readAllBytes(target), StandardCharsets.UTF_8).contains("Welcome back %player%"), "the new bytes are on disk");
      check(outcome.backup() != null && Files.exists(dir.resolve(".editor-backups").resolve(outcome.backup())), "a backup was kept");
   }

   private static void writerRejectsInvalid() throws Exception {
      Path dir = Files.createTempDirectory("m8a2-invalid");
      Path target = dir.resolve("_editor.yml");
      Files.writeString(target, TRIGGER_FILE, StandardCharsets.UTF_8);
      String before = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
      String fingerprint = ManagedFileWriter.fingerprint(target);

      ManagedFileWriter writer = new ManagedFileWriter(reloader(true));
      ManagedFileWriter.Outcome outcome = writer.save(
         target, "changed".getBytes(StandardCharsets.UTF_8), fingerprint,
         bytes -> {
            Problems problems = new Problems();
            problems.error("triggers/_editor.yml > welcome", "bad");
            return problems;
         }
      );

      check(!outcome.saved(), "a validation error blocks the save");
      check(new String(Files.readAllBytes(target), StandardCharsets.UTF_8).equals(before), "the file on disk is unchanged");
      check(!Files.exists(dir.resolve(".editor-backups")) || Files.list(dir.resolve(".editor-backups")).findAny().isEmpty(), "nothing was backed up");
   }

   private static void writerRollback() throws Exception {
      Path dir = Files.createTempDirectory("m8a2-rollback");
      Path target = dir.resolve("_editor.yml");
      Files.writeString(target, TRIGGER_FILE, StandardCharsets.UTF_8);
      String before = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
      String fingerprint = ManagedFileWriter.fingerprint(target);

      ManagedFileWriter writer = new ManagedFileWriter(reloader(false));
      ManagedFileWriter.Outcome outcome = writer.save(target, "new-content".getBytes(StandardCharsets.UTF_8), fingerprint, bytes -> new Problems());

      check(!outcome.saved(), "a rejected reload does not report success");
      check(new String(Files.readAllBytes(target), StandardCharsets.UTF_8).equals(before), "the previous file was restored");
   }

   private static void writerStale() throws Exception {
      Path dir = Files.createTempDirectory("m8a2-stale");
      Path target = dir.resolve("_editor.yml");
      Files.writeString(target, TRIGGER_FILE, StandardCharsets.UTF_8);

      ManagedFileWriter writer = new ManagedFileWriter(reloader(true));
      ManagedFileWriter.Outcome outcome = writer.save(target, "x".getBytes(StandardCharsets.UTF_8), "not-the-current-fingerprint", bytes -> new Problems());
      check(!outcome.saved(), "a fingerprint mismatch aborts the save");
      check(outcome.error() != null && outcome.error().contains("changed on disk"), "the error explains the stale draft");
   }

   private static void privileged() throws Exception {
      YamlDocument broadcast = DraftDocuments.load(TRIGGER_FILE);
      check(!DraftInspector.hasPrivilegedActions(broadcast), "a message/broadcast draft is not privileged");
      YamlDocument console = DraftDocuments.load("welcome:\n  on: join\n  actions:\n    - type: console_command\n      command: \"say hi\"\n");
      check(DraftInspector.hasPrivilegedActions(console), "console_command is privileged");
      YamlDocument backend = DraftDocuments.load("welcome:\n  on: join\n  actions:\n    - type: player_command\n      command: \"/spawn\"\n      runs-on: backend\n");
      check(DraftInspector.hasPrivilegedActions(backend), "backend player_command is privileged");
      YamlDocument velocity = DraftDocuments.load("welcome:\n  on: join\n  actions:\n    - type: player_command\n      command: \"/spawn\"\n      runs-on: velocity\n");
      check(!DraftInspector.hasPrivilegedActions(velocity), "velocity player_command is not privileged");
   }

   private static void endToEnd() throws Exception {
      Path dataDirectory = Files.createTempDirectory("m8a2-e2e");
      Path target = dataDirectory.resolve("triggers").resolve("_editor.yml");
      Files.createDirectories(target.getParent());
      Files.writeString(target, TRIGGER_FILE, StandardCharsets.UTF_8);

      DraftSessionManager sessions = new DraftSessionManager(60_000, () -> 1_000L);
      ManagedFileWriter writer = new ManagedFileWriter(reloader(true));
      EditorService service = new EditorService(dataDirectory, M8a2Check::emptyContext, sessions, writer);

      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      DraftSession session = service.open(editor, new DraftTarget(DraftTarget.Kind.TRIGGER, "welcome", Path.of("triggers/_editor.yml")));

      // Saving before validating is refused.
      ManagedFileWriter.Outcome tooEarly = service.save(editor, session, session.newConfirmation());
      check(!tooEarly.saved(), "an unvalidated draft cannot be saved");

      session.set("welcome.cooldown", "10m", 1_000L);
      service.validate(editor, session);
      DraftSession.Confirmation stale = new DraftSession.Confirmation(session.revision() - 1, UUID.randomUUID());
      check(!service.save(editor, session, stale).saved(), "a confirmation from a stale revision is rejected");
      check(session.state() == DraftSession.State.VALIDATED, "a rejected confirm keeps the validated draft available");

      service.validate(editor, session);
      DraftSession.Confirmation confirmation = session.newConfirmation();
      ManagedFileWriter.Outcome outcome = service.save(editor, session, confirmation);
      check(outcome.saved(), "end-to-end save succeeds: " + outcome.error());
      check(session.state() == DraftSession.State.CLOSED, "a successful save closes the draft");
      check(new String(Files.readAllBytes(target), StandardCharsets.UTF_8).contains("10m"), "the edited value is on disk");

      boolean denied = false;
      try {
         service.open(actor(), new DraftTarget(DraftTarget.Kind.TRIGGER, "welcome", Path.of("triggers/_editor.yml")));
      } catch (EditorService.EditorPermissionException e) {
         denied = true;
      }

      check(denied, "opening a draft without the edit permission is denied");
   }
}
