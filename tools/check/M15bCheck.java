import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.commands.WebCommand;
import com.bachcter.velocityconduit.web.WebActors;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftRoutes;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ExportService;
import com.bachcter.velocityconduit.editor.ImportArchive;
import com.bachcter.velocityconduit.editor.ImportService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.YamlSourcePatcher;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * M15b checks: hostile-input defences of the archive reader, the plan (classification, resolution, replace-in-place,
 * privileged handling), the two-stage token protocol, the all-or-nothing batch writer and the export → import round trip.
 * Pure logic over temp directories; no proxy, no browser.
 */
public class M15bCheck {
   private static int passed;
   private static int failed;

   private static final String DEFAULT_COMMANDS = """
      # Built-in commands
      commands:
        # greet the player
        welcome:
          type: sequence
          command: welcome
          # keep this note
          actions:
            - type: message
              message: "Hello {player}"   # trailing comment
        other:
          type: sequence
          command: other
          actions:
            - type: message
              message: "other"
      """;

   private static final String TRIGGERS = """
      a:
        on: join
        then: [b]
        actions:
          - type: message
            message: hi
      b:
        on: chain
        actions:
          - type: message
            message: end
      """;

   public static void main(String[] args) throws Exception {
      section("archive: hostile text and zip input is refused with nothing kept", M15bCheck::archiveHostile);
      section("archive: a good bundle, ignored extras and manifest warnings", M15bCheck::archiveGood);
      section("yaml: bombs, depth, duplicate keys, shape and kind detection", M15bCheck::yamlShapes);
      section("patcher: replace in place proves the rest of the file is untouched", M15bCheck::patcher);
      section("plan: classification, defaults and resolution", M15bCheck::planBasics);
      section("plan: new definitions, apply and provenance", M15bCheck::applyNew);
      section("plan: replace in place with a diff, backups and untouched neighbours", M15bCheck::applyReplace);
      section("plan: privileged items", M15bCheck::privileged);
      section("plan: invalid content is attributed to its item and blocks apply", M15bCheck::invalidContent);
      section("tokens: stage, actor, replay, expiry and tampering", M15bCheck::tokens);
      section("apply: time that passes while an admin reads changes nothing", M15bCheck::timePasses);
      section("apply: files that change after review refuse the apply", M15bCheck::staleFiles);
      section("apply: an open draft blocks the plan; nothing is written before confirm", M15bCheck::draftsAndReadOnly);
      section("writer: applyBatch is all or nothing", M15bCheck::writerBatch);
      section("round trip: export then import", M15bCheck::roundTrip);
      section("http: guarded routes, size limit, console code for privileged plans", M15bCheck::http);
      section("command: import from Chat and the console", M15bCheck::command);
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

   // ---- helpers ------------------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor editor() {
      return new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
   }

   private static Actor privilegedEditor() {
      return new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
   }

   private static byte[] utf8(String text) {
      return text.getBytes(StandardCharsets.UTF_8);
   }

   private static String refusal(Runnable action) {
      try {
         action.run();
         return null;
      } catch (Text.Refusal refusal) {
         return refusal.text().english();
      } catch (EditorService.EditorPermissionException denied) {
         return "permission: " + denied.getMessage();
      }
   }

   private static String zipRefusal(Object... pairs) throws Exception {
      byte[] bytes = zip(pairs);
      return refusal(() -> ImportArchive.read(bytes, null));
   }

   private static byte[] zip(Object... pairs) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
         for (int i = 0; i < pairs.length; i += 2) {
            zip.putNextEntry(new ZipEntry(String.valueOf(pairs[i])));
            zip.write(pairs[i + 1] instanceof byte[] bytes ? bytes : utf8(String.valueOf(pairs[i + 1])));
            zip.closeEntry();
         }
      }
      return out.toByteArray();
   }

   private static String treeHash(Path dir) throws Exception {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (Stream<Path> walk = Files.walk(dir)) {
         for (Path path : walk.filter(Files::isRegularFile).filter(p -> !p.toString().contains(".editor-backups")).sorted().toList()) {
            digest.update(dir.relativize(path).toString().getBytes(StandardCharsets.UTF_8));
            digest.update(Files.readAllBytes(path));
         }
      }
      StringBuilder out = new StringBuilder();
      for (byte b : digest.digest()) out.append(String.format("%02x", b));
      return out.toString();
   }

   private static final class Env {
      final Path dir;
      final AtomicBoolean accept = new AtomicBoolean(true);
      final EditorService service;
      final EditorBrowser browser;
      final AtomicLong clock = new AtomicLong(1_000_000L);
      final ImportService imports;

      Env(Path dir) {
         this.dir = dir;
         this.service = new EditorService(dir, () -> {
            try {
               return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         }, () -> new LoadReport(this.accept.get(), 0, 0, 0, 0, 0, new Problems()));
         Supplier<DefinitionCatalog> catalog = () -> catalog(dir, this.service);
         this.browser = new EditorBrowser(this.service, catalog);
         this.imports = new ImportService(dir, catalog, this.service::context, this.service.writer(), this.service.sessions(),
            this.service.sources(), new Clock() {
               @Override
               public java.time.ZoneId getZone() {
                  return ZoneOffset.UTC;
               }

               @Override
               public Clock withZone(java.time.ZoneId zone) {
                  return this;
               }

               @Override
               public Instant instant() {
                  return Instant.ofEpochMilli(Env.this.clock.get());
               }
            });
      }
   }

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("m15b-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/chain.yml"), TRIGGERS, StandardCharsets.UTF_8);
      return dir;
   }

   private static Path emptyDir() throws Exception {
      Path dir = Files.createTempDirectory("m15b-empty");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      return dir;
   }

   private static DefinitionCatalog catalog(Path dir, EditorService service) {
      try {
         return new DefinitionCatalog(sources(dir, "commands"), sources(dir, "triggers"), service == null ? null : service.sources());
      } catch (Exception e) {
         throw new RuntimeException(e);
      }
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(dir.resolve(kind))) {
         for (Path file : listing.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().matches("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)"))
            .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase())).toList()) {
            YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
            Section definitions = document.contains(kind) ? document.getSection(kind) : document;
            result.add(new ConfigManager.Source(dir.relativize(file).toString().replace('\\', '/'), definitions));
         }
      }
      return result;
   }

   private static ImportService.Plan plan(Env env, Actor actor, String yaml) {
      return env.imports.create(actor, utf8(yaml), "test.yml", null);
   }

   private static ImportService.Item item(ImportService.Plan plan, String name) {
      for (ImportService.Item item : plan.items()) {
         if (item.name().equals(name)) return item;
      }
      return null;
   }

   private static ImportService.ApplyResult applyAll(Env env, Actor actor, ImportService.Plan plan, boolean fromBrowser) {
      var review = env.imports.review(actor, plan.id());
      if (!(review instanceof ImportService.Issued reviewed)) return ImportService.ApplyResult.class.cast(null);
      var advanced = env.imports.advance(actor, plan.id(), reviewed.ticket().token());
      if (!(advanced instanceof ImportService.Issued confirm)) return null;
      return env.imports.apply(actor, plan.id(), confirm.ticket().token(), fromBrowser);
   }

   private static List<String> files(Path dir, String kind) throws Exception {
      try (Stream<Path> listing = Files.list(dir.resolve(kind))) {
         return listing.filter(Files::isRegularFile).map(p -> p.getFileName().toString()).sorted().toList();
      }
   }

   // ---- archive ------------------------------------------------------------------------------------

   private static void archiveHostile() throws Exception {
      check(refusal(() -> ImportArchive.read(new byte[0], null)) != null, "empty input is refused");
      check(refusal(() -> ImportArchive.read(new byte[ImportArchive.MAX_YAML_BYTES + 1], null)) != null, "text over the size limit is refused");
      check(refusal(() -> ImportArchive.read(new byte[] {(byte) 0xC3, (byte) 0x28, 'a', ':', ' ', '1'}, null)) != null, "invalid UTF-8 is refused, never replaced");
      check(refusal(() -> ImportArchive.read(utf8("a:\u0000 1\n"), null)) != null, "a NUL character is refused");
      check(refusal(() -> ImportArchive.read(utf8("a:\u0007 1\n"), null)) != null, "a control character is refused");
      check(ImportArchive.read(utf8("\uFEFFa:\n  type: x\n"), null).files().get(0).text().startsWith("a:"), "a leading BOM is dropped");
      check(ImportArchive.read(utf8("a:\r\n  type: x\r\n"), null).files().size() == 1, "CRLF text is accepted");
      check(refusal(() -> ImportArchive.read(utf8("a: " + "[".repeat(200) + "\n"), null)) != null, "deeply nested flow brackets are refused before parsing");
      check(refusal(() -> ImportArchive.read(utf8("a:\n" + " ".repeat(600) + "b: 1\n"), null)) != null, "an extreme indentation is refused");

      for (String bad : new String[] {"../x.yml", "commands/../../x.yml", "/etc/x.yml", "C:\\x.yml", "commands\\a.yml", "commands/a\u0000.yml", "./commands/a.yml", "commands//..//x"}) {
         check(zipRefusal("commands/ok.yml", "a: 1\n", bad, "x: 1\n") != null, "a hostile entry name refuses the whole archive: " + bad.replace("\u0000", "\\0"));
      }
      check(zipRefusal("commands/a.yml", "a: 1\n", "COMMANDS/A.YML", "a: 2\n") != null, "a case-insensitive duplicate refuses the archive");

      Object[] many = new Object[(ImportArchive.MAX_ENTRIES + 1) * 2];
      for (int i = 0; i <= ImportArchive.MAX_ENTRIES; i++) {
         many[i * 2] = "commands/f" + i + ".yml";
         many[i * 2 + 1] = "a: 1\n";
      }
      byte[] manyZip = zip(many);
      check(manyZip.length < ImportArchive.MAX_ZIP_BYTES && refusal(() -> ImportArchive.read(manyZip, null)) != null, "too many entries are refused");
      byte[] oneBig = zip("commands/a.yml", "k: " + "x".repeat(ImportArchive.MAX_ENTRY_BYTES));
      check(refusal(() -> ImportArchive.read(oneBig, null)) != null, "an entry over the per-entry limit is refused");
      int parts = ImportArchive.MAX_TOTAL_BYTES / (ImportArchive.MAX_ENTRY_BYTES - 8) + 1;
      Object[] spread = new Object[parts * 2];
      for (int i = 0; i < parts; i++) {
         spread[i * 2] = "commands/s" + i + ".yml";
         spread[i * 2 + 1] = ("k: " + "word ".repeat(ImportArchive.MAX_ENTRY_BYTES / 5 - 2)).getBytes(StandardCharsets.UTF_8);
      }
      byte[] spreadZip = zip(spread);
      check(spreadZip.length < ImportArchive.MAX_ZIP_BYTES && refusal(() -> ImportArchive.read(spreadZip, null)) != null, "entries that together exceed the total limit are refused");
      byte[] bomb = zip("commands/a.yml", "k: x\n", "README.txt", new byte[64 * 1024 * 1024]);
      long started = System.nanoTime();
      check(bomb.length < ImportArchive.MAX_ZIP_BYTES && refusal(() -> ImportArchive.read(bomb, null)) != null, "a compression bomb hiding in an ignored entry is refused");
      check((System.nanoTime() - started) / 1_000_000 < 15_000, "and it is stopped quickly, not after expanding everything");
      check(zipRefusal("README.txt", "hello") != null, "an archive with no commands or triggers files is refused");
      byte[] broken = zip("commands/a.yml", "a: 1\n");
      byte[] truncated = java.util.Arrays.copyOf(broken, broken.length / 2);
      boolean orderly;
      try {
         ImportArchive.read(truncated, null);
         orderly = true;
      } catch (Text.Refusal refusal) {
         orderly = true;
      } catch (RuntimeException other) {
         orderly = false;
      }
      check(orderly, "a truncated archive is read or refused in an orderly way, never a crash");
   }

   private static void archiveGood() throws Exception {
      Path dir = fixture();
      ExportService exports = new ExportService(dir, () -> catalog(dir, null), "1.2.0-test");
      byte[] bundle = exports.export(ExportService.Request.all(true, true)).bytes();
      ImportArchive.Result result = ImportArchive.read(bundle, null);
      check(result.files().size() == 2 && result.warnings().isEmpty() && result.ignored().isEmpty(), "a bundle exported by M15a reads cleanly");
      check(result.files().stream().anyMatch(f -> f.path().equals("commands/default.yaml") && f.folderKind() == DraftTarget.Kind.COMMAND), "each file keeps its folder kind");

      ImportArchive.Result extras = ImportArchive.read(zip("commands/a.yml", "a: 1\n", "README.md", "hi", "docs/notes.txt", "x", "commands/", ""), null);
      check(extras.files().size() == 1 && extras.ignored().containsAll(List.of("README.md", "docs/notes.txt")), "harmless extras are not read and are listed");

      ImportArchive.Result wrong = ImportArchive.read(zip("commands/a.yml", "a: 1\n", "vc-export.yml",
         "format: 1\nentries:\n  - path: commands/a.yml\n    sha256: 0000\n"), null);
      check(wrong.warnings().stream().anyMatch(t -> t.english().contains("checksum")), "a manifest checksum mismatch is a warning, not a refusal");
      ImportArchive.Result newer = ImportArchive.read(zip("commands/a.yml", "a: 1\n", "vc-export.yml", "format: 7\nentries: []\n"), null);
      check(newer.warnings().stream().anyMatch(t -> t.english().contains("newer version")), "a newer manifest format is a warning");
      ImportArchive.Result garbled = ImportArchive.read(zip("commands/a.yml", "a: 1\n", "vc-export.yml", "x: [unterminated"), null);
      check(garbled.files().size() == 1 && !garbled.warnings().isEmpty(), "an unreadable manifest is ignored with a warning");
   }

   private static void yamlShapes() throws Exception {
      Env env = new Env(emptyDir());
      Actor editor = editor();

      // billion laughs: must finish quickly and must not import anything harmful
      StringBuilder laughs = new StringBuilder("a: &a [x,x,x,x,x,x,x,x,x]\n");
      String prev = "a";
      for (char c = 'b'; c <= 'l'; c++) {
         laughs.append(c).append(": &").append(c).append(" [");
         for (int i = 0; i < 9; i++) laughs.append(i == 0 ? "" : ",").append('*').append(prev);
         laughs.append("]\n");
         prev = String.valueOf(c);
      }
      long started = System.nanoTime();
      String reason = null;
      try {
         env.imports.create(editor, utf8(laughs.toString()), "bomb.yml", DraftTarget.Kind.COMMAND);
      } catch (Text.Refusal refusal) {
         reason = refusal.text().english();
      } catch (RuntimeException e) {
         reason = "runtime " + e.getClass().getSimpleName();
      }
      check((System.nanoTime() - started) / 1_000_000 < 30_000, "an alias bomb is handled quickly");
      check(reason != null, "an alias bomb produces no importable definition");

      check(refusal(() -> plan(env, editor, "[1, 2, 3]\n")) != null, "a non-mapping root is refused");
      check(refusal(() -> env.imports.create(editor, utf8("just text"), "x", null)) != null, "plain text is not a definition");
      String duplicates = "alpha:\n  type: sequence\n  command: alpha\n  actions: []\nALPHA:\n  type: sequence\n  command: alpha2\n  actions: []\n";
      check(refusal(() -> plan(env, editor, duplicates)) != null, "duplicate names (case-insensitive) refuse the file");
      boolean tagSafe;
      try {
         ImportService.Plan tagged = plan(env, editor, "x:\n  type: !!java.lang.Runtime sequence\n  command: x\n  actions: []\n");
         tagSafe = tagged.items().stream().noneMatch(i -> i.status() == ImportService.Status.NEW && i.accepted() && !i.hasErrors());
      } catch (Text.Refusal refusal) {
         tagSafe = true;
      } catch (RuntimeException other) {
         tagSafe = false;
      }
      check(tagSafe, "a custom YAML tag is never constructed and never imported as valid");

      ImportService.Plan root = plan(env, editor, "alert:\n  type: sequence\n  command: alert\n  actions: []\nping:\n  on: join\n  actions: []\n");
      check(item(root, "alert").kind() == DraftTarget.Kind.COMMAND && item(root, "ping").kind() == DraftTarget.Kind.TRIGGER, "a root-level file is told apart per definition");
      ImportService.Plan ambiguous = plan(env, editor, "weird:\n  note: nothing\nok:\n  type: sequence\n  command: ok\n  actions: []\n");
      check(item(ambiguous, "weird").status() == ImportService.Status.INVALID, "a definition that is neither command nor trigger is invalid");
      ImportService.Plan forced = env.imports.create(editor, utf8("weird:\n  note: nothing\n"), "x.yml", DraftTarget.Kind.TRIGGER);
      check(item(forced, "weird").kind() == DraftTarget.Kind.TRIGGER && item(forced, "weird").status() == ImportService.Status.NEW, "the caller can force a kind");
      ImportService.Plan wrapped = plan(env, editor, "commands:\n  w:\n    type: sequence\n    command: w\n    actions: []\ntriggers:\n  t:\n    on: join\n    actions: []\n");
      check(item(wrapped, "w").kind() == DraftTarget.Kind.COMMAND && item(wrapped, "t").kind() == DraftTarget.Kind.TRIGGER, "a wrapped file with both wrappers gives both kinds");
      ImportService.Plan notDefinition = plan(env, editor, "commands:\n  w: just-a-string\n  ok:\n    type: sequence\n    command: ok\n    actions: []\n");
      check(item(notDefinition, "w").status() == ImportService.Status.INVALID, "a value that is not a mapping is not a definition");
      ImportService.Plan anchored = plan(env, editor, "shared:\n  type: sequence\n  command: shared\n  actions: &acts\n    - type: message\n      message: hi\n");
      check(item(anchored, "shared").status() == ImportService.Status.INVALID, "a definition with an anchor cannot be read on its own and is invalid");

      StringBuilder big = new StringBuilder();
      for (int i = 0; i < ImportService.MAX_DEFINITIONS + 1; i++) big.append("c").append(i).append(":\n  type: sequence\n  command: c").append(i).append("\n  actions: []\n");
      check(refusal(() -> plan(env, editor, big.toString())) != null, "more than the definition limit is refused");
      String longBody = "huge:\n  type: sequence\n  command: huge\n  actions:\n" + "    - type: message\n      message: \"" + "word ".repeat(200_000) + "\"\n";
      check(item(plan(env, editor, longBody), "huge").status() == ImportService.Status.NEW, "a definition of 1 MB is one like any other");
      check(refusal(() -> plan(env, editor, "a:\n  type: sequence\n  command: a\n  note: " + "z".repeat(300_000) + "\n")).contains("without a single space"), "300 KB without a space, which would take seconds to read, is refused at once");
   }

   // ---- patcher ------------------------------------------------------------------------------------

   private static void patcher() throws Exception {
      String replaced = YamlSourcePatcher.replaceDefinition(DEFAULT_COMMANDS, "commands", "welcome",
         "  welcome:\n    type: sequence\n    command: welcome\n    actions:\n      - type: message\n        message: \"changed\"\n").orElse("");
      check(replaced.contains("message: \"changed\"") && replaced.contains("other:") && replaced.contains("# Built-in commands"), "replace swaps one definition and keeps the rest");
      check(!replaced.contains("# keep this note") && replaced.contains("message: \"other\""), "the old definition's text is gone; neighbours are byte for byte");
      check(YamlSourcePatcher.replaceDefinition(DEFAULT_COMMANDS, "commands", "missing", "  missing:\n    type: x\n").isEmpty(), "an unknown name gives nothing");
      check(YamlSourcePatcher.replaceDefinition(DEFAULT_COMMANDS, "commands", "welcome", "  welcome:\n    type: [unterminated\n").isEmpty(), "a broken body gives nothing");
      String rootFile = "alert:\n  type: sequence\n  command: alert\n  actions: []\nshout:\n  type: sequence\n  command: shout\n  actions: []\n";
      String rootResult = YamlSourcePatcher.replaceDefinition(rootFile, "commands", "alert", "  alert:\n    type: sequence\n    command: alert2\n    actions: []\n").orElse("");
      check(rootResult.startsWith("alert:\n  type: sequence\n  command: alert2\n") && rootResult.contains("shout:\n  type: sequence\n  command: shout"), "a root-level definition is replaced and re-indented to the root");
      String crlf = rootFile.replace("\n", "\r\n");
      String crlfResult = YamlSourcePatcher.replaceDefinition(crlf, "commands", "alert", "  alert:\n    type: sequence\n    command: alert2\n    actions: []\n").orElse("");
      check(crlfResult.contains("command: alert2\r\n") && !crlfResult.replace("\r\n", "").contains("\n"), "a CRLF file stays CRLF");

      check(YamlSourcePatcher.renameKey("  welcome:\n    type: sequence\n", "commands", "welcome", "greet").orElse("").startsWith("  greet:\n    type: sequence"), "a key is renamed and nothing else changes");
      check(YamlSourcePatcher.renameKey("  # note\n  welcome:\n    type: sequence\n", "commands", "welcome", "greet").orElse("").contains("# note"), "a comment above the key is kept");
      check(YamlSourcePatcher.renameKey("  welcome:\n    type: sequence\n", "commands", "welcome", "bad name").isEmpty(), "a bad new name is refused");
      var layout = YamlSourcePatcher.definitionLayout("commands:\n  a: {}\n  b: {}\ntriggers:\n  t: {}\nloose:\n  x: 1\n").orElseThrow();
      check(layout.get("commands").equals(List.of("a", "b")) && layout.get("triggers").equals(List.of("t")) && layout.get("").equals(List.of("loose")), "the layout lists wrapped and root names in order");
   }

   // ---- plan ---------------------------------------------------------------------------------------

   private static void planBasics() throws Exception {
      Path dir = fixture();
      Env env = new Env(dir);
      Actor editor = editor();
      String upload = """
         commands:
           welcome:
             type: sequence
             command: welcome
             actions:
               - type: message
                 message: "different"
           other:
             type: sequence
             command: other
             actions:
               - type: message
                 message: "other"
           fresh:
             type: sequence
             command: fresh
             actions:
               - type: message
                 message: x
           vc:
             type: sequence
             command: vcx
             actions: []
           sneaky:
             type: sequence
             command: sneaky
             aliases: [velocityconduit]
             actions: []
           "bad name here":
             type: sequence
             command: bad
             actions: []
         """;
      ImportService.Plan plan = plan(env, editor, upload);
      check(item(plan, "fresh").status() == ImportService.Status.NEW && item(plan, "fresh").action() == ImportService.Action.IMPORT, "a free name is NEW and imported by default");
      check(item(plan, "other").status() == ImportService.Status.IDENTICAL && item(plan, "other").action() == ImportService.Action.SKIP, "an equal definition is IDENTICAL and skipped");
      check(item(plan, "welcome").status() == ImportService.Status.CONFLICT && item(plan, "welcome").action() == ImportService.Action.SKIP, "a different definition with a used name is a CONFLICT, skipped by default");
      check(item(plan, "vc").status() == ImportService.Status.RESERVED, "a reserved name is RESERVED");
      check(item(plan, "sneaky").status() == ImportService.Status.RESERVED, "a reserved alias is RESERVED");
      check(item(plan, "bad name here").status() == ImportService.Status.BADNAME, "a bad name is BADNAME");
      check(plan.items().stream().map(ImportService.Item::id).toList().equals(List.of(1, 2, 3, 4, 5, 6)), "items are numbered from 1 in file order");
      check(plan.counts().imported() == 1 && plan.counts().skipped() == 5 && plan.counts().invalid() == 3, "the counts match");
      check(plan.files().size() == 1 && plan.files().get(0).created() && plan.files().get(0).path().startsWith("commands/_imported-"), "new definitions go to one new _imported file");

      check(refusal(() -> env.imports.resolve(editor, plan.id(), Map.of(2, new ImportService.Choice(ImportService.Action.REPLACE, null)))) != null, "an identical item cannot be replaced");
      check(refusal(() -> env.imports.resolve(editor, plan.id(), Map.of(4, new ImportService.Choice(ImportService.Action.IMPORT, null)))) != null, "a reserved item cannot be imported as it is");
      env.imports.resolve(editor, plan.id(), Map.of(1, new ImportService.Choice(ImportService.Action.RENAME, "dup")));
      check(refusal(() -> env.imports.resolve(editor, plan.id(), Map.of(3, new ImportService.Choice(ImportService.Action.RENAME, "dup")))) != null, "a rename to a name already in the plan is refused");
      env.imports.resolve(editor, plan.id(), Map.of(1, new ImportService.Choice(ImportService.Action.SKIP, null)));
      check(refusal(() -> env.imports.resolve(editor, plan.id(), Map.of(3, new ImportService.Choice(ImportService.Action.RENAME, "other")))) != null, "a rename to a name already on the server is refused");
      check(refusal(() -> env.imports.resolve(editor, plan.id(), Map.of(3, new ImportService.Choice(ImportService.Action.RENAME, "vc")))) != null, "a rename to a reserved name is refused");
      check(refusal(() -> env.imports.resolve(editor, plan.id(), Map.of(3, new ImportService.Choice(ImportService.Action.RENAME, "bad name")))) != null, "a rename to an invalid name is refused");
      check(refusal(() -> env.imports.resolve(editor, plan.id(), Map.of(99, new ImportService.Choice(ImportService.Action.SKIP, null)))) != null, "an unknown item is refused");
      check(item(env.imports.current(editor).orElseThrow(), "fresh").action() == ImportService.Action.IMPORT, "a refused choice leaves the plan unchanged");

      ImportService.Plan resolved = env.imports.resolve(editor, plan.id(), Map.of(
         1, new ImportService.Choice(ImportService.Action.RENAME, "welcome2"), 4, new ImportService.Choice(ImportService.Action.RENAME, "vc2"),
         3, new ImportService.Choice(ImportService.Action.SKIP, null)));
      check(item(resolved, "welcome").targetName().equals("welcome2") && item(resolved, "vc").targetName().equals("vc2") && item(resolved, "fresh").action() == ImportService.Action.SKIP, "renames and skips are recorded");
      check(resolved.files().size() == 1 && resolved.files().get(0).definitions() == 2, "the new file now holds the two renamed definitions");

      Actor other = editor();
      check(env.imports.current(other).isEmpty(), "another admin cannot see the plan");
      ImportService.Plan second = plan(env, editor, "x1:\n  type: sequence\n  command: x1\n  actions: []\n");
      check(!second.id().equals(plan.id()) && refusal(() -> env.imports.resolve(editor, plan.id(), Map.of())) != null, "a new upload replaces the actor's earlier plan");
      check(refusal(() -> env.imports.create(new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE)), utf8("x:\n  type: sequence\n"), "x", null)) != null, "importing needs the edit permission");
   }

   // ---- apply new ----------------------------------------------------------------------------------

   private static void applyNew() throws Exception {
      Env env = new Env(emptyDir());
      Actor editor = editor();
      String upload = "# a note\nfresh:\n  type: sequence\n  command: fresh\n  # inner\n  actions:\n    - type: message\n      message: hi\n";
      ImportService.Plan plan = plan(env, editor, upload);
      String before = treeHash(env.dir);
      ImportService.ApplyResult result = applyAll(env, editor, plan, true);
      check(result != null && result.applied() && result.created().size() == 1 && result.warning() == null, "a new definition is applied, without a warning");
      List<String> created = files(env.dir, "commands");
      check(created.size() == 1 && created.get(0).startsWith("_imported-") && created.get(0).endsWith(".yml"), "one _imported file was created");
      String written = Files.readString(env.dir.resolve("commands").resolve(created.get(0)), StandardCharsets.UTF_8);
      check(written.contains("# inner") && written.contains("  fresh:") && written.startsWith("# Imported on"), "the file is wrapped and keeps the comments");
      check(catalog(env.dir, env.service).nameTaken(DraftTarget.Kind.COMMAND, "fresh"), "the definition is loadable");
      // M35b: a filesystem that gives no stable file identity (Java on Windows: fileKey() is always null) cannot prove ownership, so the
      // registry fails closed and the file stays manual. That is the design (EditorSourceRegistry.entry), so this assertion follows it.
      boolean stableFileKey = Files.readAttributes(env.dir.resolve("commands").resolve(created.get(0)), java.nio.file.attribute.BasicFileAttributes.class).fileKey() != null;
      if (stableFileKey) {
         check(env.service.sources().hasRecord(DraftTarget.Kind.COMMAND, created.get(0)), "the new file is recorded as editor-owned");
      } else {
         check(!env.service.sources().hasRecord(DraftTarget.Kind.COMMAND, created.get(0)), "this filesystem has no stable file identity: the new file is not recorded as editor-owned (it stays manual, by design)");
      }
      check(!before.equals(treeHash(env.dir)) && env.imports.current(editor).isEmpty(), "the plan is dropped after a successful apply");
   }

   private static void applyReplace() throws Exception {
      Path dir = fixture();
      Env env = new Env(dir);
      Actor editor = editor();
      String upload = "commands:\n  welcome:\n    type: sequence\n    command: welcome\n    actions:\n      - type: message\n        message: \"changed\"\n";
      ImportService.Plan plan = plan(env, editor, upload);
      ImportService.Plan resolved = env.imports.resolve(editor, plan.id(), Map.of(1, new ImportService.Choice(ImportService.Action.REPLACE, null)));
      check(resolved.counts().replaced() == 1 && resolved.files().get(0).path().equals("commands/default.yaml") && !resolved.files().get(0).created(), "replace targets the file that holds the stored definition");
      var diff = env.imports.diff(editor, plan.id(), 1).orElse(List.of());
      check(diff.stream().anyMatch(l -> l.op() == '-' && l.text().contains("Hello")) && diff.stream().anyMatch(l -> l.op() == '+' && l.text().contains("changed")), "the diff shows what changes");
      ImportService.ApplyResult result = applyAll(env, editor, resolved, true);
      check(result != null && result.applied() && result.replaced().contains("commands/default.yaml"), "the replacement is applied");
      String now = Files.readString(dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8);
      check(now.contains("message: \"changed\"") && !now.contains("Hello {player}"), "the definition is replaced");
      check(now.contains("# Built-in commands") && now.contains("other:\n    type: sequence") && now.contains("message: \"other\""), "the file header and the neighbouring definition are untouched");
      try (Stream<Path> backups = Files.list(dir.resolve("commands/.editor-backups"))) {
         check(backups.anyMatch(p -> p.getFileName().toString().startsWith("default.yaml.")), "a backup of the replaced file exists");
      }
   }

   private static void privileged() throws Exception {
      Env env = new Env(emptyDir());
      // console_command is a trigger action, so the privileged definition is a trigger.
      String upload = "danger:\n  on: join\n  actions:\n    - type: console_command\n      command: say hi\nsafe:\n  on: join\n  actions:\n    - type: message\n      message: x\n";
      Actor plain = editor();
      ImportService.Plan blocked = plan(env, plain, upload);
      check(item(blocked, "danger").status() == ImportService.Status.BLOCKED && item(blocked, "danger").privileged(), "a privileged item is BLOCKED without the permission");
      check(item(blocked, "safe").status() == ImportService.Status.NEW && blocked.canReview() && !blocked.privileged(), "the rest of the plan can still be applied");
      check(refusal(() -> env.imports.resolve(plain, blocked.id(), Map.of(1, new ImportService.Choice(ImportService.Action.IMPORT, null)))) != null, "a blocked item cannot be selected");

      Actor admin = privilegedEditor();
      ImportService.Plan allowed = plan(env, admin, upload);
      check(item(allowed, "danger").status() == ImportService.Status.NEW && allowed.privileged() && allowed.counts().privileged() == 1, "with the permission it is importable and the plan is marked privileged");
      ImportService.ApplyResult browser = applyAll(env, admin, allowed, true);
      check(browser != null && !browser.applied() && browser.text().english().contains("console"), "a privileged plan is refused when applied from the browser");
      check(files(env.dir, "triggers").isEmpty(), "and nothing was written");
      ImportService.Plan again = plan(env, admin, upload);
      ImportService.ApplyResult console = env.imports.applyReviewed(admin, again.id(), again.hash());
      check(console.applied(), "the console path applies the same plan");
      ImportService.Plan third = plan(env, admin, upload.replace("danger", "danger2").replace("safe", "safe2"));
      check(!env.imports.applyReviewed(admin, third.id(), "not-the-hash").applied(), "the console path refuses a plan whose hash is not the one shown");
   }

   private static void invalidContent() throws Exception {
      Env env = new Env(emptyDir());
      Actor editor = editor();
      String upload = "good:\n  type: sequence\n  command: good\n  actions:\n    - type: message\n      message: x\nbroken:\n  type: no_such_type\n  command: broken\n  actions: []\n";
      ImportService.Plan plan = plan(env, editor, upload);
      check(item(plan, "broken").hasErrors() && !item(plan, "good").hasErrors(), "validation errors are attached to the item they are about");
      check(plan.hasErrors() && !plan.canReview(), "a plan with an erroring accepted item cannot be reviewed");
      ImportService.Plan fixed = env.imports.resolve(editor, plan.id(), Map.of(2, new ImportService.Choice(ImportService.Action.SKIP, null)));
      check(!fixed.hasErrors() && fixed.canReview(), "skipping the broken item makes the plan applicable");
      check(applyAll(env, editor, fixed, true).applied(), "and the good one is imported");
   }

   // ---- tokens -------------------------------------------------------------------------------------

   private static void tokens() throws Exception {
      Env env = new Env(emptyDir());
      Actor editor = editor();
      ImportService.Plan plan = plan(env, editor, "a1:\n  type: sequence\n  command: a1\n  actions:\n    - type: message\n      message: x\n");
      var review = (ImportService.Issued) env.imports.review(editor, plan.id());
      check(env.imports.apply(editor, plan.id(), review.ticket().token(), true).applied() == false, "a review token cannot write");
      var again = (ImportService.Issued) env.imports.review(editor, plan.id());
      check(env.imports.advance(editor, plan.id(), "wrong") instanceof ImportService.Refused, "a wrong token is refused");
      Actor intruder = editor();
      check(env.imports.advance(intruder, plan.id(), again.ticket().token()) instanceof ImportService.Refused, "another admin cannot use the token");
      var confirm = (ImportService.Issued) env.imports.advance(editor, plan.id(), again.ticket().token());
      check(env.imports.advance(editor, plan.id(), again.ticket().token()) instanceof ImportService.Refused, "a spent review token cannot be replayed");
      env.clock.addAndGet(ImportService.TOKEN_TTL_MILLIS + 1);
      check(!env.imports.apply(editor, plan.id(), confirm.ticket().token(), true).applied(), "an expired confirm token is refused");
      check(files(env.dir, "commands").isEmpty(), "and nothing was written");

      ImportService.Plan fresh = plan(env, editor, "a2:\n  type: sequence\n  command: a2\n  actions:\n    - type: message\n      message: x\n");
      var r1 = (ImportService.Issued) env.imports.review(editor, fresh.id());
      var c1 = (ImportService.Issued) env.imports.advance(editor, fresh.id(), r1.ticket().token());
      check(env.imports.apply(editor, fresh.id(), c1.ticket().token(), true).applied(), "a fresh review and confirm applies");
      check(!env.imports.apply(editor, fresh.id(), c1.ticket().token(), true).applied(), "a spent confirm token cannot be replayed");

      ImportService.Plan swap = plan(env, editor, "a3:\n  type: sequence\n  command: a3\n  actions:\n    - type: message\n      message: x\n");
      var r2 = (ImportService.Issued) env.imports.review(editor, swap.id());
      env.imports.resolve(editor, swap.id(), Map.of(1, new ImportService.Choice(ImportService.Action.SKIP, null)));
      check(env.imports.advance(editor, swap.id(), r2.ticket().token()) instanceof ImportService.Refused, "changing a choice invalidates the review token");
      check(env.imports.review(editor, "not-the-plan") instanceof ImportService.Refused, "an unknown plan id is refused");
   }

   // ---- time passes while an admin reads the plan ----------------------------------------------------

   /**
    * 1.10.2: the name of a new file holds the minute and its first line holds the day. Both came from the clock each time the
    * plan was put together, so a plan read in one minute and applied in the next was refused as "changed".
    */
   private static void timePasses() throws Exception {
      Env env = new Env(emptyDir());
      env.clock.set(java.time.OffsetDateTime.parse("2026-12-24T23:57:59.900Z").toInstant().toEpochMilli());
      Actor editor = editor();
      ImportService.Plan plan = plan(env, editor, "t1:\n  type: sequence\n  command: t1\n  actions:\n    - type: message\n      message: x\n");
      String named = plan.files().get(0).path();
      check(named.equals("commands/_imported-20261224-2357.yml"), "the plan names the file it will make, with the time it was read");
      var review = (ImportService.Issued) env.imports.review(editor, plan.id());
      env.clock.addAndGet(200);
      var confirm = (ImportService.Issued) env.imports.advance(editor, plan.id(), review.ticket().token());
      env.clock.addAndGet(60_000);
      ImportService.ApplyResult applied = env.imports.apply(editor, plan.id(), confirm.ticket().token(), true);
      check(applied.applied(), "a plan read in one minute can be applied in the next");
      check(applied.created().equals(List.of(named)), "and it writes the file it named");

      Actor admin = privilegedEditor();
      ImportService.Plan shown = plan(env, admin, "danger:\n  on: join\n  actions:\n    - type: console_command\n      command: say hi\n");
      env.clock.addAndGet(5 * 60_000);
      check(env.imports.applyReviewed(admin, shown.id(), shown.hash()).applied(), "and the console may confirm one minutes later, on the next day");
      check(Files.readString(env.dir.resolve(shown.files().get(0).path())).startsWith("# Imported on 2026-12-24 "), "its first line keeps the day it was read");
   }

   // ---- stale files and drafts ---------------------------------------------------------------------

   private static void staleFiles() throws Exception {
      Path dir = fixture();
      Env env = new Env(dir);
      Actor editor = editor();
      String upload = "commands:\n  welcome:\n    type: sequence\n    command: welcome\n    actions:\n      - type: message\n        message: x\n";
      ImportService.Plan plan = plan(env, editor, upload);
      plan = env.imports.resolve(editor, plan.id(), Map.of(1, new ImportService.Choice(ImportService.Action.REPLACE, null)));
      var review = (ImportService.Issued) env.imports.review(editor, plan.id());
      var confirm = (ImportService.Issued) env.imports.advance(editor, plan.id(), review.ticket().token());
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS + "# edited by hand\n", StandardCharsets.UTF_8);
      String after = treeHash(dir);
      var result = env.imports.apply(editor, plan.id(), confirm.ticket().token(), true);
      check(!result.applied() && result.text().english().contains("changed since you reviewed"), "a touched file edited after review refuses the apply");
      check(after.equals(treeHash(dir)), "and nothing was written");

      Env fresh = new Env(emptyDir());
      ImportService.Plan p2 = plan(fresh, editor, "n1:\n  type: sequence\n  command: n1\n  actions:\n    - type: message\n      message: x\n");
      var r2 = (ImportService.Issued) fresh.imports.review(editor, p2.id());
      var c2 = (ImportService.Issued) fresh.imports.advance(editor, p2.id(), r2.ticket().token());
      fresh.clock.addAndGet(0);
      // the new definition's name becomes taken by someone else in the meantime
      Files.writeString(fresh.dir.resolve("commands/other.yml"), "n1:\n  type: sequence\n  command: n1b\n  actions:\n    - type: message\n      message: x\n", StandardCharsets.UTF_8);
      var result2 = fresh.imports.apply(editor, p2.id(), c2.ticket().token(), true);
      check(!result2.applied(), "a name that became taken after review refuses the apply");
      check(files(fresh.dir, "commands").equals(List.of("other.yml")), "and no file was created");
   }

   private static void draftsAndReadOnly() throws Exception {
      Path dir = fixture();
      Env env = new Env(dir);
      Actor editor = editor();
      Actor other = editor();
      String before = treeHash(dir);
      String upload = "commands:\n  welcome:\n    type: sequence\n    command: welcome\n    actions:\n      - type: message\n        message: x\n  extra:\n    type: sequence\n    command: extra\n    actions:\n      - type: message\n        message: x\n";
      ImportService.Plan plan = plan(env, editor, upload);
      plan = env.imports.resolve(editor, plan.id(), Map.of(1, new ImportService.Choice(ImportService.Action.REPLACE, null)));
      env.imports.review(editor, plan.id());
      env.imports.diff(editor, plan.id(), 1);
      check(before.equals(treeHash(dir)), "uploading, resolving, diffing and reviewing write nothing");

      DraftTarget target = new DraftTarget(DraftTarget.Kind.COMMAND, "other", dir.resolve("commands/default.yaml"));
      DraftSession draft = env.service.open(other, target);
      draft.set("commands.other.command", "othered", System.currentTimeMillis());
      var blocked = env.imports.current(editor).orElseThrow();
      check(!blocked.canReview() && blocked.block() != null && blocked.block().english().contains("open draft"), "a changed open draft on a touched file blocks the plan");
      check(env.imports.review(editor, plan.id()) instanceof ImportService.Refused, "and it cannot be reviewed");
      env.service.sessions().find(other.id()).ifPresent(DraftSession::close);
      env.service.sessions().releaseIfUnchanged(other.id());
   }

   // ---- writer -------------------------------------------------------------------------------------

   private static void writerBatch() throws Exception {
      Path dir = Files.createTempDirectory("m15b-writer");
      Files.createDirectories(dir.resolve("commands"));
      Path a = dir.resolve("commands/a.yml");
      Path b = dir.resolve("commands/b.yml");
      Path c = dir.resolve("commands/c.yml");
      Files.writeString(a, "a: 1\n", StandardCharsets.UTF_8);
      Files.writeString(b, "b: 1\n", StandardCharsets.UTF_8);
      byte[] aBefore = Files.readAllBytes(a);
      byte[] bBefore = Files.readAllBytes(b);
      AtomicBoolean accept = new AtomicBoolean(true);
      AtomicBoolean throwOnReload = new AtomicBoolean(false);
      AtomicLong reloads = new AtomicLong();
      Path failOn[] = new Path[1];
      ManagedFileWriter writer = new ManagedFileWriter(() -> {
         reloads.incrementAndGet();
         if (throwOnReload.get()) throw new IllegalStateException("boom");
         return new LoadReport(accept.get(), 0, 0, 0, 0, 0, new Problems());
      }, () -> 20, Clock.systemDefaultZone(), (target, bytes) -> {
         if (failOn[0] != null && target.equals(failOn[0])) throw new java.io.IOException("disk full");
         ManagedFileWriter.writeAtomically(target, bytes);
      });
      ManagedFileWriter.BatchValidator ok = changes -> new Problems();

      List<ManagedFileWriter.Change> changes = List.of(
         new ManagedFileWriter.Change(a, utf8("a: 2\n"), ManagedFileWriter.fingerprint(a)),
         new ManagedFileWriter.Change(b, utf8("b: 2\n"), ManagedFileWriter.fingerprint(b)),
         new ManagedFileWriter.Change(c, utf8("c: 1\n"), null));
      long before = reloads.get();
      ManagedFileWriter.BatchOutcome good = writer.applyBatch(changes, ok);
      check(good.applied() && Files.readString(a).equals("a: 2\n") && Files.readString(b).equals("b: 2\n") && Files.readString(c).equals("c: 1\n"), "a batch writes every file");
      check(reloads.get() - before == 1, "and reloads exactly once");
      check(good.backups().size() == 2 && good.created().equals(List.of(c)), "backups exist for the replaced files only, and the created file is reported");

      Files.writeString(a, "a: 1\n", StandardCharsets.UTF_8);
      Files.writeString(b, "b: 1\n", StandardCharsets.UTF_8);
      Files.deleteIfExists(c);
      List<ManagedFileWriter.Change> second = List.of(
         new ManagedFileWriter.Change(a, utf8("a: 3\n"), ManagedFileWriter.fingerprint(a)),
         new ManagedFileWriter.Change(b, utf8("b: 3\n"), ManagedFileWriter.fingerprint(b)),
         new ManagedFileWriter.Change(c, utf8("c: 3\n"), null));
      failOn[0] = b;
      ManagedFileWriter.BatchOutcome failed = writer.applyBatch(second, ok);
      check(!failed.applied() && Files.readString(a).equals("a: 1\n") && Files.readString(b).equals("b: 1\n") && !Files.exists(c), "a write failure on the second file restores the first and creates nothing");
      failOn[0] = c;
      ManagedFileWriter.BatchOutcome failedLast = writer.applyBatch(second, ok);
      check(!failedLast.applied() && Files.readString(a).equals("a: 1\n") && Files.readString(b).equals("b: 1\n") && !Files.exists(c), "a write failure on the created file restores both existing files");
      failOn[0] = null;

      accept.set(false);
      ManagedFileWriter.BatchOutcome rejected = writer.applyBatch(second, ok);
      accept.set(true);
      check(!rejected.applied() && Files.readString(a).equals("a: 1\n") && Files.readString(b).equals("b: 1\n") && !Files.exists(c), "a reload that rejects the configuration restores everything");
      throwOnReload.set(true);
      ManagedFileWriter.BatchOutcome threw = writer.applyBatch(second, ok);
      throwOnReload.set(false);
      check(!threw.applied() && Files.readString(a).equals("a: 1\n") && !Files.exists(c), "a reload that throws restores everything");

      Problems bad = new Problems();
      bad.error("x", Text.raw("invalid"));
      long writes = reloads.get();
      ManagedFileWriter.BatchOutcome invalid = writer.applyBatch(second, changes2 -> bad);
      check(!invalid.applied() && Files.readString(a).equals("a: 1\n") && reloads.get() == writes, "a validation error writes and reloads nothing");

      Files.writeString(b, "b: changed\n", StandardCharsets.UTF_8);
      ManagedFileWriter.BatchOutcome stale = writer.applyBatch(second, ok);
      check(!stale.applied() && Files.readString(a).equals("a: 1\n") && !Files.exists(c), "a stale fingerprint refuses the batch before anything is written");
      Files.writeString(b, "b: 1\n", StandardCharsets.UTF_8);
      Files.writeString(c, "someone created me\n", StandardCharsets.UTF_8);
      check(!writer.applyBatch(second, ok).applied() && Files.readString(c).equals("someone created me\n"), "a file that must not exist but does is never overwritten");
      Files.delete(c);

      check(!writer.applyBatch(List.of(new ManagedFileWriter.Change(a, utf8("x"), ManagedFileWriter.fingerprint(a)), new ManagedFileWriter.Change(a, utf8("y"), ManagedFileWriter.fingerprint(a))), ok).applied(), "the same file twice is refused");
      check(!writer.applyBatch(List.of(), ok).applied(), "an empty batch is refused");

      java.util.concurrent.CountDownLatch inside = new java.util.concurrent.CountDownLatch(1);
      java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
      Thread slow = new Thread(() -> writer.applyBatch(List.of(new ManagedFileWriter.Change(a, utf8("a: slow\n"), null == null ? safeFingerprint(a) : null)), changes3 -> {
         inside.countDown();
         try {
            release.await();
         } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
         }
         return new Problems();
      }));
      slow.start();
      inside.await();
      check(!writer.applyBatch(List.of(new ManagedFileWriter.Change(b, utf8("b: 9\n"), safeFingerprint(b))), ok).applied(), "a concurrent batch is refused while another save holds the lock");
      release.countDown();
      slow.join();
      check(writer.applyBatch(List.of(new ManagedFileWriter.Change(b, utf8("b: 9\n"), safeFingerprint(b))), ok).applied() && Files.readString(b).equals("b: 9\n"), "the lock is released afterwards");
      check(aBefore.length > 0 && bBefore.length > 0, "the fixtures were non-empty");
   }

   private static String safeFingerprint(Path path) {
      try {
         return ManagedFileWriter.fingerprint(path);
      } catch (Exception e) {
         throw new RuntimeException(e);
      }
   }


   // ---- http ---------------------------------------------------------------------------------------

   private static final String FRESH_YAML = "fresh:\n  type: sequence\n  command: fresh\n  actions:\n    - type: message\n      message: x\n";
   private static final String DANGER_YAML = "danger:\n  on: join\n  actions:\n    - type: console_command\n      command: say hi\n";

   private static final class Web implements AutoCloseable {
      final Env env;
      final WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      final WebServer server;
      final Actor admin = privilegedEditor();
      final Actor plain = editor();
      final Actor console = new Actor(WebActors.CONSOLE_ID, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
      final HttpClient client = HttpClient.newHttpClient();
      final URI base;

      Web(Path dir) throws Exception {
         this.env = new Env(dir);
         Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
         actors.put(this.admin.id(), this.admin);
         actors.put(this.plain.id(), this.plain);
         actors.put(this.console.id(), this.console);
         WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 900_000L);
         this.server = new WebServer(this.env.browser, this.sessions, actors::get, () -> config, m -> { }, m -> { }, System::currentTimeMillis);
         if (!this.server.start()) throw new IllegalStateException("listener did not start");
         this.base = URI.create("http://127.0.0.1:" + this.server.port());
      }

      record Login(String cookie, String csrf) {
      }

      Login login(Actor actor) throws Exception {
         String token = this.sessions.startPairing(actor.id());
         HttpResponse<String> response = this.client.send(HttpRequest.newBuilder(this.base.resolve("/api/session/redeem"))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + token + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
         String csrf = String.valueOf(((Map<?, ?>) com.bachcter.velocityconduit.web.Json.read(response.body())).get("csrfToken"));
         return new Login(response.headers().firstValue("set-cookie").orElse("").split(";", 2)[0], csrf);
      }

      HttpResponse<String> post(Login login, String path, byte[] body, String type, boolean csrf) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(this.base.resolve(path)).header("Cookie", login.cookie()).header("Content-Type", type)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body));
         if (csrf) request.header("X-CSRF-Token", login.csrf());
         try {
            return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
         } catch (java.io.IOException reset) {
            // The JDK client may reuse a keep-alive connection the server has just closed ("fixed content-length: N, bytes
            // received: 0", "header parser received no bytes", "Connection reset"; seen on the code before M16 too). The
            // server answered nothing, so one more try is safe; a second failure is a real one and is thrown.
            return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
         }
      }

      HttpResponse<String> json(Login login, String path, String body) throws Exception {
         return this.post(login, path, utf8(body), "application/json", true);
      }

      HttpResponse<String> get(Login login, String path) throws Exception {
         return this.client.send(HttpRequest.newBuilder(this.base.resolve(path)).header("Cookie", login.cookie()).GET().build(), HttpResponse.BodyHandlers.ofString());
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static Map<?, ?> map(HttpResponse<String> response) {
      return (Map<?, ?>) com.bachcter.velocityconduit.web.Json.read(response.body());
   }

   private static void http() throws Exception {
      try (Web web = new Web(emptyDir())) {
         HttpResponse<String> anonymous = web.client.send(HttpRequest.newBuilder(web.base.resolve("/api/import/plan")).GET().build(), HttpResponse.BodyHandlers.ofString());
         check(anonymous.statusCode() == 401, "an import route without a session is refused");
         Web.Login admin = web.login(web.admin);
         check(web.post(admin, "/api/import/plan?name=x.yml", utf8(FRESH_YAML), "application/x-yaml", false).statusCode() == 403, "an upload without the CSRF header is refused");
         String before = treeHash(web.env.dir);

         HttpResponse<String> planResponse = web.post(admin, "/api/import/plan?name=x.yml", utf8(FRESH_YAML), "application/x-yaml", true);
         check(planResponse.statusCode() == 200 && map(planResponse).get("planId") != null, "an upload creates a plan");
         Map<?, ?> plan = map(planResponse);
         check(!planResponse.body().contains("hash") && ((List<?>) plan.get("items")).size() == 1, "the plan lists its items and never exposes the plan hash");
         Map<?, ?> listed = (Map<?, ?>) ((List<?>) plan.get("items")).get(0);
         check("sequence".equals(listed.get("type")) && "fresh".equals(listed.get("command")) && ((Number) listed.get("actions")).intValue() == 1,
            "an item says what it is in ids and numbers, for the page to word: " + listed);
         String planId = String.valueOf(plan.get("planId"));
         check(map(web.get(admin, "/api/import/plan")).get("plan") != null, "the page can read its current plan again after a reload");
         Web.Login plain = web.login(web.plain);
         check(map(web.get(plain, "/api/import/plan")).get("plan") == null, "another admin's session does not see it");
         check(web.json(plain, "/api/import/review", "{\"planId\":\"" + planId + "\"}").statusCode() == 404, "and cannot review it");

         HttpResponse<String> resolve = web.json(admin, "/api/import/resolve", "{\"planId\":\"" + planId + "\",\"items\":[{\"id\":1,\"action\":\"rename\",\"name\":\"fresh2\"}]}");
         check(resolve.statusCode() == 200 && resolve.body().contains("fresh2"), "a rename is recorded");
         check(web.json(admin, "/api/import/resolve", "{\"planId\":\"" + planId + "\",\"items\":[{\"id\":1,\"action\":\"rename\",\"name\":\"bad name\"}]}").statusCode() == 400, "a bad rename is a 400");
         check(web.json(admin, "/api/import/resolve", "{\"planId\":\"" + planId + "\",\"items\":[{\"id\":1,\"action\":\"explode\"}]}").statusCode() == 400, "an unknown action is a 400");
         web.json(admin, "/api/import/resolve", "{\"planId\":\"" + planId + "\",\"items\":[{\"id\":1,\"action\":\"import\"}]}");
         HttpResponse<String> review = web.json(admin, "/api/import/review", "{\"planId\":\"" + planId + "\"}");
         check(review.statusCode() == 200 && map(review).get("token") != null, "review issues a token");
         check(before.equals(treeHash(web.env.dir)), "upload, resolve, diff and review wrote nothing");
         check(web.json(admin, "/api/import/apply", "{\"planId\":\"" + planId + "\",\"token\":\"nope\"}").statusCode() == 409, "a wrong token cannot apply");
         HttpResponse<String> applied = web.json(admin, "/api/import/apply", "{\"planId\":\"" + planId + "\",\"token\":\"" + map(review).get("token") + "\"}");
         check(applied.statusCode() == 200 && Boolean.TRUE.equals(map(applied).get("applied")) && !files(web.env.dir, "commands").isEmpty(), "applying with the review token writes the file");
         check(map(applied).containsKey("warning") && map(applied).containsKey("warningText"), "a warning comes with the text the page can translate");
         check(web.json(admin, "/api/import/apply", "{\"planId\":\"" + planId + "\",\"token\":\"" + map(review).get("token") + "\"}").statusCode() >= 400, "the token cannot be replayed");

         // privileged: never from the browser, only through the console code
         HttpResponse<String> priv = web.post(admin, "/api/import/plan?name=d.yml", utf8(DANGER_YAML), "application/x-yaml", true);
         String privId = String.valueOf(map(priv).get("planId"));
         check(Boolean.TRUE.equals(map(priv).get("privileged")), "a plan with a console action is marked privileged");
         Map<?, ?> trigger = (Map<?, ?>) ((List<?>) map(priv).get("items")).get(0);
         check("join".equals(trigger.get("type")) && trigger.get("command") == null && ((Number) trigger.get("actions")).intValue() == 1, "a trigger's item has its events for a type and no command");
         HttpResponse<String> privReview = web.json(admin, "/api/import/review", "{\"planId\":\"" + privId + "\"}");
         HttpResponse<String> privApply = web.json(admin, "/api/import/apply", "{\"planId\":\"" + privId + "\",\"token\":\"" + map(privReview).get("token") + "\"}");
         check(privApply.statusCode() == 409 && privApply.body().contains("NEEDS_CONSOLE") && files(web.env.dir, "triggers").isEmpty(), "applying a privileged plan from the browser is refused and writes nothing");
         HttpResponse<String> codeResponse = web.json(admin, "/api/import/apply-code", "{\"planId\":\"" + privId + "\"}");
         String code = String.valueOf(map(codeResponse).get("code"));
         check(codeResponse.statusCode() == 200 && code.length() == 32 && String.valueOf(map(codeResponse).get("command")).contains("weditor import " + code + " confirm"), "a privileged plan gets a one-time code and the exact console command");
         check("waiting".equals(map(web.get(admin, "/api/import/apply-code/" + code)).get("status")), "the page can poll the code while it waits");
         check(!web.server.confirmImport(web.plain, code).applied(), "another admin cannot use the code");
         check(web.server.confirmImport(null, code).applied() == false, "a missing actor cannot use the code");
         WebServer.ImportConfirmResult done = web.server.confirmImport(web.console, code);
         check(done.applied() && !files(web.env.dir, "triggers").isEmpty(), "the console confirms and the file is written");
         check("confirmed".equals(map(web.get(admin, "/api/import/apply-code/" + code)).get("status")) && Boolean.TRUE.equals(map(web.get(admin, "/api/import/apply-code/" + code)).get("applied")), "the page can read the outcome");
         check(!web.server.confirmImport(web.console, code).applied(), "the code cannot be used twice");
         Web.Login plainLogin = web.login(web.plain);
         HttpResponse<String> plainPlan = web.post(plainLogin, "/api/import/plan?name=d.yml", utf8(DANGER_YAML.replace("danger", "danger3")), "application/x-yaml", true);
         check(web.json(plainLogin, "/api/import/apply-code", "{\"planId\":\"" + map(plainPlan).get("planId") + "\"}").statusCode() >= 400, "an admin without the privileged permission gets no code");

         // the console command, as an operator would type it
         HttpResponse<String> second = web.post(admin, "/api/import/plan?name=d2.yml", utf8(DANGER_YAML.replace("danger", "danger4")), "application/x-yaml", true);
         String secondCode = String.valueOf(map(web.json(admin, "/api/import/apply-code", "{\"planId\":\"" + map(second).get("planId") + "\"}")).get("code"));
         CommandDispatcher<CommandSource> web$ = new CommandDispatcher<>();
         web$.register(new WebCommand(web.server).build());
         FakeConsole operator = new FakeConsole(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED);
         check(run(web$, operator, "weditor import " + secondCode) == 0 && operator.plain().contains("confirm"), "without confirm the console command only shows how to confirm");
         check(run(web$, operator, "weditor import " + secondCode + " confirm") == 1 && operator.plain().contains("Imported:"), "weditor import <code> confirm applies it");
         check(run(web$, operator, "weditor import " + secondCode + " confirm") == 0 && operator.plain().contains("invalid"), "and the code is spent");

         // size limit: a 413 the client can read, and nothing stored
         byte[] huge = new byte[ImportArchive.MAX_ZIP_BYTES + 1024];
         HttpResponse<String> tooBig = web.post(admin, "/api/import/plan?name=big.zip", huge, "application/zip", true);
         check(tooBig.statusCode() == 413, "an oversize upload is a readable 413");
         HttpResponse<String> hostile = web.post(admin, "/api/import/plan?name=h.zip", zip("../evil.yml", "a: 1\n", "commands/ok.yml", "a: 1\n"), "application/zip", true);
         check(hostile.statusCode() == 400 && hostile.body().contains("not allowed"), "a hostile archive is a 400 that says why");
         check(web.post(admin, "/api/import/plan?kind=widget", utf8(FRESH_YAML), "application/x-yaml", true).statusCode() == 400, "an unknown kind is a 400");
         check(web.json(admin, "/api/import/cancel", "{}").statusCode() == 200, "a plan can be cancelled");
         int limited = 0;
         for (int i = 0; i < 20; i++) {
            if (web.post(admin, "/api/import/plan?name=r.yml", utf8(FRESH_YAML.replace("fresh", "r" + i)), "application/x-yaml", true).statusCode() == 429) limited++;
         }
         check(limited > 0, "plan uploads are rate limited");
      }
   }

   // ---- command ------------------------------------------------------------------------------------

   private static class FakeSource implements CommandSource {
      private final Set<String> permissions;
      final List<Component> messages = new ArrayList<>();

      FakeSource(String... permissions) {
         this.permissions = Set.of(permissions);
      }

      @Override
      public Tristate getPermissionValue(String permission) {
         return Tristate.fromBoolean(this.permissions.contains(permission));
      }

      @Override
      public void sendMessage(Component message) {
         this.messages.add(message);
      }

      String plain() {
         StringBuilder out = new StringBuilder();
         for (Component message : this.messages) out.append(PlainTextComponentSerializer.plainText().serialize(message)).append('\n');
         return out.toString();
      }

      boolean click(String action) {
         for (Component message : this.messages) {
            if (hasClick(message, action)) return true;
         }
         return false;
      }

      private static boolean hasClick(Component component, String action) {
         ClickEvent click = component.clickEvent();
         if (click != null && Clicks.is(click, action)) return true;
         for (Component child : component.children()) if (hasClick(child, action)) return true;
         return false;
      }
   }

   private static final class FakeConsole extends FakeSource implements ConsoleCommandSource {
      FakeConsole(String... permissions) {
         super(permissions);
      }
   }

   private static int run(CommandDispatcher<CommandSource> dispatcher, FakeSource source, String command) {
      try {
         return dispatcher.execute(command, source);
      } catch (Exception e) {
         return -1;
      }
   }

   private static void command() throws Exception {
      Path dir = fixture();
      Files.createDirectories(dir.resolve("imports"));
      Files.writeString(dir.resolve("imports/up.yml"), "commands:\n  welcome:\n    type: sequence\n    command: welcome\n    actions:\n      - type: message\n        message: changed\n  fresh:\n    type: sequence\n    command: fresh\n    actions:\n      - type: message\n        message: x\n", StandardCharsets.UTF_8);
      Env env = new Env(dir);
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(LiteralArgumentBuilder.<CommandSource>literal("velocityconduit")
         .requires(source -> source.hasPermission("velocityconduit.admin")).then(new EditorCommand(env.browser, null).build()));
      String before = treeHash(dir);

      FakeSource player = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, player, "velocityconduit editor import up.yml") == 1, "a file in imports/ becomes a plan");
      String out = player.plain();
      check(out.contains("Import plan: 2 definitions") && out.contains("1. [conflict]") && out.contains("2. [new]"), "the plan lists the items counted from 1");
      check(player.click(Clicks.RUN_COMMAND) && player.click(Clicks.SUGGEST_COMMAND), "a player gets buttons, and Rename fills the chat box");
      check(before.equals(treeHash(dir)), "reading the file wrote nothing");

      FakeConsole console = new FakeConsole("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, console, "velocityconduit editor import up.yml") == 1 && !console.click(Clicks.RUN_COMMAND), "the console gets plain text and no click events");

      FakeSource resolve = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, resolve, "velocityconduit editor import resolve 1 replace") == 1 && resolve.plain().contains("1. [conflict]") && resolve.plain().contains("-> replace"), "choosing replace updates the plan");
      FakeSource bad = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, bad, "velocityconduit editor import resolve 2 replace") == 1 && bad.plain().contains("not available"), "a choice the item does not allow is refused in words");
      check(run(dispatcher, bad, "velocityconduit editor import resolve 9 skip") == 1 && bad.plain().contains("no item 9"), "an unknown item is reported");
      FakeSource show = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, show, "velocityconduit editor import show 1") == 1 && show.plain().contains("Hello {player}") && show.plain().contains("message: changed"), "show prints the diff of a replacement");

      FakeSource review = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, review, "velocityconduit editor import review") == 1 && review.plain().contains("Plan reviewed"), "review prints the totals and the confirmation");
      java.util.regex.Matcher tokenMatch = java.util.regex.Pattern.compile("import confirm ([A-Za-z0-9_-]+)").matcher(review.plain() + commandsOf(review));
      String token = tokenMatch.find() ? tokenMatch.group(1) : "";
      FakeSource wrong = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, wrong, "velocityconduit editor import confirm nope") == 1 && wrong.plain().contains("out of date"), "a wrong token is refused");
      FakeSource apply = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(!token.isEmpty() && run(dispatcher, apply, "velocityconduit editor import confirm " + token) == 1 && apply.plain().contains("Imported:"), "the confirm token applies the plan");
      check(Files.readString(dir.resolve("commands/default.yaml")).contains("message: changed") && !files(dir, "commands").stream().noneMatch(n -> n.startsWith("_imported-")), "the replacement and the new file are on disk");
      FakeSource again = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, again, "velocityconduit editor import confirm " + token) == 1 && again.plain().contains("no import plan"), "the plan is gone after it was applied");

      FakeSource traversal = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, traversal, "velocityconduit editor import ..") == 1 && traversal.plain().contains("not a valid file name"), "a path-like name is refused");
      check(run(dispatcher, traversal, "velocityconduit editor import missing.yml") == 1 && traversal.plain().contains("There is no file"), "a missing file is reported");
      FakeSource browseOnly = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE);
      check(run(dispatcher, browseOnly, "velocityconduit editor import up.yml") == -1, "a browse-only actor does not have the import command");
      FakeSource cancel = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      run(dispatcher, cancel, "velocityconduit editor import up.yml");
      check(run(dispatcher, cancel, "velocityconduit editor import cancel") == 1 && cancel.plain().contains("discarded"), "cancel drops the plan");
      // M36e: what an item is, and what is wrong with it, in the reader's language
      Files.writeString(dir.resolve("imports/odd.yml"), "odd:\n  on: join\n  actions:\n    - type: message\n    - type: message\n      message: x\n", StandardCharsets.UTF_8);
      com.bachcter.velocityconduit.i18n.Messages.install(com.bachcter.velocityconduit.i18n.LanguageCatalog::bundled, () -> new com.bachcter.velocityconduit.i18n.Messages.Settings("vi", true));
      try {
         FakeSource reader = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
         run(dispatcher, reader, "velocityconduit editor import odd.yml");
         check(reader.plain().contains("thiếu trường bắt buộc 'message'") && !reader.plain().contains("missing required field"), "a problem of an item is in the reader's language");
         reader = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
         run(dispatcher, reader, "velocityconduit editor import show 1");
         check(reader.plain().contains("join · 2 hành động"), "so is the line that says what the item is");
         run(dispatcher, reader, "velocityconduit editor import cancel");
      } finally {
         com.bachcter.velocityconduit.i18n.Messages.install(null, null);
      }
      FakeSource usage = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, usage, "velocityconduit editor import") == 1 && usage.plain().contains("import resolve"), "the bare command prints its usage");
      var suggestions = dispatcher.getCompletionSuggestions(dispatcher.parse("velocityconduit editor import ", usage)).get();
      check(suggestions.getList().stream().anyMatch(item -> item.getText().equals("up.yml")), "files in imports/ are suggested");

      // a symlinked imports folder is refused
      Path outside = Files.createTempDirectory("m15b-outside");
      Files.writeString(outside.resolve("evil.yml"), FRESH_YAML, StandardCharsets.UTF_8);
      Path linked = fixture();
      try {
         Files.createSymbolicLink(linked.resolve("imports"), outside);
      } catch (java.io.IOException | UnsupportedOperationException | SecurityException e) {
         // M35b: Windows without the symbolic-link privilege, as in M15aCheck
         System.out.println("  note  symbolic links are not available here; the symlinked imports folder check is skipped");
         return;
      }
      Env linkedEnv = new Env(linked);
      CommandDispatcher<CommandSource> linkedDispatcher = new CommandDispatcher<>();
      linkedDispatcher.register(LiteralArgumentBuilder.<CommandSource>literal("velocityconduit").then(new EditorCommand(linkedEnv.browser, null).build()));
      FakeSource viaLink = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
      run(linkedDispatcher, viaLink, "velocityconduit editor import evil.yml");
      check(viaLink.plain().contains("There is no file") && linkedEnv.imports.current(new Actor(new UUID(0L, 0L), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))).isEmpty(), "a symbolic-linked imports folder is not followed");
   }

   private static String commandsOf(FakeSource source) {
      StringBuilder out = new StringBuilder();
      for (Component message : source.messages) collect(message, out);
      return out.toString();
   }

   private static void collect(Component component, StringBuilder out) {
      ClickEvent click = component.clickEvent();
      if (click != null) out.append(' ').append(Clicks.value(click));
      for (Component child : component.children()) collect(child, out);
   }

   // ---- round trip ---------------------------------------------------------------------------------

   private static void roundTrip() throws Exception {
      Path source = fixture();
      ExportService exports = new ExportService(source, () -> catalog(source, null), "1.2.0-test");
      byte[] bundle = exports.export(ExportService.Request.all(true, true)).bytes();

      Env target = new Env(emptyDir());
      Actor editor = editor();
      ImportService.Plan plan = target.imports.create(editor, bundle, "bundle.zip", null);
      check(plan.items().size() == 4 && plan.items().stream().allMatch(i -> i.status() == ImportService.Status.NEW), "a bundle imported into a clean server is all NEW");
      check(plan.files().size() == 2, "one new file per kind");
      ImportService.ApplyResult result = applyAll(target, editor, plan, true);
      check(result != null && result.applied() && result.created().size() == 2, "the bundle is applied");

      DefinitionCatalog imported = catalog(target.dir, target.service);
      boolean same = true;
      for (String name : List.of("welcome", "other")) {
         same &= imported.nameTaken(DraftTarget.Kind.COMMAND, name);
         Section a = DraftRoutes.section(DraftDocuments.load(Files.readAllBytes(source.resolve("commands/default.yaml"))), DraftTarget.Kind.COMMAND, name);
         YamlDocument written = DraftDocuments.load(Files.readAllBytes(target.dir.resolve("commands").resolve(files(target.dir, "commands").get(0))));
         Section b = DraftRoutes.section(written, DraftTarget.Kind.COMMAND, name);
         same &= a != null && b != null && a.getStringRouteMappedValues(true).equals(b.getStringRouteMappedValues(true));
      }
      check(same, "the imported commands equal the exported ones");
      check(imported.nameTaken(DraftTarget.Kind.TRIGGER, "a") && imported.nameTaken(DraftTarget.Kind.TRIGGER, "b"), "the imported triggers are present");

      Env home = new Env(source);
      ImportService.Plan back = home.imports.create(editor, bundle, "bundle.zip", null);
      check(back.items().stream().allMatch(i -> i.status() == ImportService.Status.IDENTICAL) && !back.canReview(), "the same bundle on the server it came from is all IDENTICAL and has nothing to apply");

      ExportService.Export single = exports.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "welcome"));
      Env clean = new Env(emptyDir());
      ImportService.Plan one = clean.imports.create(editor, single.bytes(), "welcome.yml", null);
      check(one.items().size() == 1 && one.items().get(0).status() == ImportService.Status.NEW, "a definition export is a valid single-file import");
      ImportService.ApplyResult oneResult = applyAll(clean, editor, one, true);
      String text = Files.readString(clean.dir.resolve("commands").resolve(files(clean.dir, "commands").get(0)), StandardCharsets.UTF_8);
      check(oneResult.applied() && text.contains("# greet the player") && text.contains("# keep this note"), "and its comments survive the import");
   }
}
