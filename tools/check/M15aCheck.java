import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftRoutes;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ExportService;
import com.bachcter.velocityconduit.editor.YamlSourcePatcher;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M15a checks: the export core (file, definition, chain, bundle), the comment-preserving extraction, the write to the
 * fixed exports directory, and the read-only HTTP routes. Pure logic and loopback HTTP over temp files; no proxy and no
 * browser.
 */
public class M15aCheck {
   private static int passed;
   private static int failed;

   private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-08T12:00:00Z"), ZoneOffset.UTC);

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
            - type: console_command
              command: say hi
      """;

   private static final String EDITOR_COMMANDS = """
      alert:
        type: sequence
        command: alert
        actions:
          - type: message
            message: |
              line one
              line two
      # a note for shout
      shout: {type: alias, command: shout, target: lobby}
      """;

   private static final String ANCHORED = """
      shared:
        type: sequence
        command: shared
        actions: &acts
          - type: message
            message: hi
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
          - type: run_trigger
            trigger: c
      c:
        on: chain
        actions:
          - type: message
            message: end
      d:
        on: chain
        actions:
          - type: run_trigger
            trigger: a
      """;

   public static void main(String[] args) throws Exception {
      section("extract: a definition keeps its comments and loads back identically", M15aCheck::extraction);
      section("definition: wrapped, root-level, block scalar, flow style and CRLF sources", M15aCheck::definitions);
      section("definition: an anchor takes the labelled fallback", M15aCheck::fallback);
      section("file: exported byte for byte, and refuses anything unsafe", M15aCheck::files);
      section("chain: downstream, upstream, filtering and cycles", M15aCheck::chains);
      section("bundle: the allow-listed files, a manifest first, matching checksums and limits", M15aCheck::bundle);
      section("summary: privileged flags and read-only behaviour", M15aCheck::privilegedAndReadOnly);
      section("write: generated names, never overwrite, retention and a safe directory", M15aCheck::writing);
      section("http: guarded read-only routes with correct headers", M15aCheck::http);
      section("command: export from Chat and the console writes into exports/ only", M15aCheck::command);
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

   // ---- fixture ------------------------------------------------------------------------------------

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("m15a-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/_editor.yml"), EDITOR_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/anchors.yml"), ANCHORED, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/crlf.yml"),
         "# crlf file\r\ncrlfcmd:\r\n  type: sequence\r\n  command: crlfcmd\r\n  # inside\r\n  actions:\r\n    - type: message\r\n      message: hi\r\n", StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/chain.yml"), TRIGGERS, StandardCharsets.UTF_8);
      return dir;
   }

   private static ExportService service(Path dir) {
      return new ExportService(dir, () -> catalog(dir), "1.2.0-test", CLOCK);
   }

   private static DefinitionCatalog catalog(Path dir) {
      try {
         return new DefinitionCatalog(sources(dir, "commands"), sources(dir, "triggers"));
      } catch (Exception e) {
         throw new RuntimeException(e);
      }
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(dir.resolve(kind))) {
         List<Path> files = listing.filter(Files::isRegularFile)
            .filter(path -> path.getFileName().toString().matches("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)"))
            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase())).toList();
         for (Path file : files) {
            YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
            String rel = dir.relativize(file).toString().replace('\\', '/');
            Section definitions = document.contains(kind) ? document.getSection(kind) : document;
            result.add(new ConfigManager.Source(rel, definitions));
         }
      }
      return result;
   }

   private static String text(ExportService.Export export) {
      return new String(export.bytes(), StandardCharsets.UTF_8);
   }

   private static YamlDocument load(String text) throws Exception {
      return DraftDocuments.load(text);
   }

   private static String refusalKey(Runnable action) {
      try {
         action.run();
         return null;
      } catch (Text.Refusal refusal) {
         return refusal.text().english();
      }
   }

   // ---- extraction ---------------------------------------------------------------------------------

   private static void extraction() throws Exception {
      var body = YamlSourcePatcher.extractDefinition(DEFAULT_COMMANDS, "commands", "welcome");
      check(body.isPresent(), "a wrapped definition is extracted");
      String out = body.orElse("");
      check(out.startsWith("  # greet the player\n  welcome:\n"), "the comment directly above the key comes with it, indented under the wrapper");
      check(out.contains("    # keep this note\n"), "a comment inside the definition is kept");
      check(out.contains("# trailing comment"), "a trailing comment is kept");
      check(!out.contains("other:") && !out.contains("Built-in commands"), "nothing of the neighbouring definition or the file header is included");
      YamlDocument doc = load("commands:\n" + out);
      Section welcome = DraftRoutes.section(doc, DraftTarget.Kind.COMMAND, "welcome");
      check(welcome != null && "welcome".equals(welcome.getString("command")) && welcome.getList("actions").size() == 1, "the extract loads back to the same definition");
      check(YamlSourcePatcher.extractDefinition(DEFAULT_COMMANDS, "commands", "missing").isEmpty(), "an unknown name gives nothing");
      check(YamlSourcePatcher.extractDefinition("not: [valid", "commands", "x").isEmpty(), "a broken source gives nothing");
      check(YamlSourcePatcher.extractDefinition(DEFAULT_COMMANDS, "commands", "other").orElse("").startsWith("  other:\n"), "a definition with no comment above it starts at its key");
   }

   private static void definitions() throws Exception {
      Path dir = fixture();
      ExportService service = service(dir);

      ExportService.Export welcome = service.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "welcome"));
      String t = text(welcome);
      check(t.startsWith("# Exported from VelocityConduit Fork 1.2.0-test | command \"welcome\" | from commands/default.yaml | 2026-11-08\ncommands:\n"), "the header names the plugin, the definition, its file and the date");
      check(t.contains("# greet the player") && t.contains("# keep this note"), "definition export keeps comments");
      check(welcome.summary().commentsKept() && welcome.summary().definitions() == 1 && welcome.summary().filename().equals("command-welcome.yml"), "the summary reports comments kept, one definition and a safe file name");
      check(welcome.summary().contentType().startsWith("application/x-yaml"), "a definition is YAML");
      check(load(t).getSection("commands").contains("welcome"), "the export is loadable and wrapped");

      ExportService.Export alert = service.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "alert"));
      YamlDocument alertDoc = load(text(alert));
      Section alertSection = alertDoc.getSection("commands").getSection("alert");
      List<?> actions = alertSection.getList("actions");
      check(actions != null && actions.size() == 1 && String.valueOf(((Map<?, ?>) actions.get(0)).get("message")).equals("line one\nline two\n"), "a block scalar survives with its exact text");
      check(text(alert).contains("  alert:\n"), "a root-level definition is indented under the wrapper");

      ExportService.Export shout = service.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "shout"));
      check(text(shout).contains("# a note for shout") && text(shout).contains("shout: {type: alias, command: shout, target: lobby}"), "a flow-style definition keeps its comment and form");
      check(shout.summary().commentsKept(), "a flow-style definition keeps comments");

      ExportService.Export crlf = service.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "crlfcmd"));
      String crlfText = text(crlf);
      check(crlfText.contains("\r\n") && !crlfText.replace("\r\n", "").contains("\n"), "a CRLF source stays CRLF throughout");
      check(crlfText.contains("# inside") && load(crlfText).getSection("commands").contains("crlfcmd"), "a CRLF definition keeps its comment and loads");

      check(refusalKey(() -> service.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "nope"))) != null, "an unknown definition is refused");
      check(refusalKey(() -> service.export(ExportService.Request.definition(null, "welcome"))) != null, "a missing kind is refused");
   }

   private static void fallback() throws Exception {
      Path dir = fixture();
      ExportService.Export shared = service(dir).export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "shared"));
      check(!shared.summary().commentsKept(), "an anchored definition is re-serialised and the summary says comments were not kept");
      check(shared.summary().notes().stream().anyMatch(note -> note.english().contains("comments were not kept")), "a note explains it");
      Section section = load(text(shared)).getSection("commands").getSection("shared");
      check(section != null && "shared".equals(section.getString("command")) && section.getList("actions").size() == 1, "the fallback still loads to the same definition");
   }

   // ---- file ---------------------------------------------------------------------------------------

   private static void files() throws Exception {
      Path dir = fixture();
      ExportService service = service(dir);
      byte[] original = Files.readAllBytes(dir.resolve("commands/crlf.yml"));
      ExportService.Export crlf = service.export(ExportService.Request.file(DraftTarget.Kind.COMMAND, "crlf.yml"));
      check(java.util.Arrays.equals(crlf.bytes(), original), "a file is exported byte for byte (comments and CRLF intact)");
      check(crlf.summary().filename().equals("crlf.yml") && crlf.summary().definitions() == 1, "the file keeps its name and its definitions are counted");

      for (String bad : new String[] {"../x.yml", "a/b.yml", "x.txt", "", ".hidden.yml", "a b.yml", "x.yml\u0000", "..\\x.yml"}) {
         check(refusalKey(() -> service.export(ExportService.Request.file(DraftTarget.Kind.COMMAND, bad))) != null, "a bad file name is refused: " + bad.replace("\u0000", "\\0"));
      }
      check(refusalKey(() -> service.export(ExportService.Request.file(DraftTarget.Kind.COMMAND, "absent.yml"))) != null, "a file that does not exist is refused");

      Path link = dir.resolve("commands/link.yml");
      boolean linked = false;
      try {
         Files.createSymbolicLink(link, dir.resolve("commands/default.yaml"));
         linked = true;
      } catch (Exception | Error e) {
         System.out.println("  note  symbolic links are not available here; the symlink check is skipped");
      }
      if (linked) {
         check(refusalKey(() -> service.export(ExportService.Request.file(DraftTarget.Kind.COMMAND, "link.yml"))) != null, "a symbolic link is refused");
         Files.delete(link);
      }

      Files.write(dir.resolve("commands/big.yml"), new byte[(int) ExportService.MAX_FILE_BYTES + 1]);
      check(refusalKey(() -> service.export(ExportService.Request.file(DraftTarget.Kind.COMMAND, "big.yml"))) != null, "a file over the size limit is refused");
      Files.delete(dir.resolve("commands/big.yml"));

      Files.writeString(dir.resolve("commands/broken.yml"), "x: [unterminated\n", StandardCharsets.UTF_8);
      ExportService.Export broken = service.export(ExportService.Request.file(DraftTarget.Kind.COMMAND, "broken.yml"));
      check(broken.summary().definitions() == 0 && !broken.summary().notes().isEmpty(), "an unparseable file is still exported as stored, with a note");
   }

   // ---- chain --------------------------------------------------------------------------------------

   private static Set<String> names(ExportService.Export export) {
      return export.summary().members().stream().map(ExportService.Member::name).collect(Collectors.toCollection(LinkedHashSet::new));
   }

   private static void chains() throws Exception {
      Path dir = fixture();
      ExportService service = service(dir);
      ExportService.Export down = service.export(ExportService.Request.chain("a", ExportService.Direction.DOWN, null));
      check(names(down).equals(Set.of("a", "b", "c")) && down.summary().members().get(0).name().equals("a"), "downstream from a is a, b and c, a first");
      YamlDocument downDoc = load(text(down));
      check(downDoc.getSection("triggers").getKeys().size() == 3, "the chain is one file with the three triggers under triggers:");
      check(down.summary().dangling().isEmpty(), "a complete chain has no dangling link");
      check(down.summary().notes().stream().anyMatch(note -> note.english().contains("Commands are not part of a chain")), "a note says commands are not part of a chain");

      ExportService.Export up = service.export(ExportService.Request.chain("a", ExportService.Direction.UP, null));
      check(names(up).equals(Set.of("a", "d")), "upstream from a is a and d");

      ExportService.Export both = service.export(ExportService.Request.chain("a", ExportService.Direction.BOTH, null));
      check(names(both).equals(Set.of("a", "b", "c", "d")), "both directions reach all four (the d to a loop terminates)");

      ExportService.Export filtered = service.export(ExportService.Request.chain("a", ExportService.Direction.DOWN, Set.of("a", "b")));
      check(names(filtered).equals(Set.of("a", "b")), "an unticked member is left out");
      check(filtered.summary().dangling().contains("b -> c"), "a kept trigger that still points at a left-out one is reported as a dangling link");
      check(names(service.export(ExportService.Request.chain("a", ExportService.Direction.DOWN, Set.of("c")))).equals(Set.of("a", "c")), "the starting trigger is always included");

      check(refusalKey(() -> service.export(ExportService.Request.chain("zzz", ExportService.Direction.DOWN, null))) != null, "an unknown trigger is refused");

      // a long chain is capped, and the cap is reported
      StringBuilder many = new StringBuilder();
      int last = ExportService.MAX_CHAIN_MEMBERS + 10;
      for (int i = 0; i < last; i++) {
         many.append("t").append(i).append(":\n  on: ").append(i == 0 ? "join" : "chain").append("\n  then: [t").append(i + 1).append("]\n  actions:\n    - type: message\n      message: x\n");
      }
      many.append("t" + last + ":\n  on: chain\n  actions:\n    - type: message\n      message: x\n");
      Files.writeString(dir.resolve("triggers/long.yml"), many.toString(), StandardCharsets.UTF_8);
      ExportService.Export capped = service.export(ExportService.Request.chain("t0", ExportService.Direction.DOWN, null));
      check(capped.summary().definitions() == ExportService.MAX_CHAIN_MEMBERS, "a chain is followed up to the limit, however long (" + capped.summary().definitions() + ")");
      check(capped.summary().notes().stream().anyMatch(note -> note.english().contains("cut at")), "the cut is reported, not silent");
   }

   // ---- bundle -------------------------------------------------------------------------------------

   private static Map<String, byte[]> unzip(byte[] bytes) throws Exception {
      Map<String, byte[]> entries = new java.util.LinkedHashMap<>();
      try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
         ZipEntry entry;
         while ((entry = zip.getNextEntry()) != null) {
            entries.put(entry.getName(), zip.readAllBytes());
         }
      }
      return entries;
   }

   private static String sha(byte[] bytes) throws Exception {
      StringBuilder out = new StringBuilder();
      for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) out.append(String.format("%02x", b));
      return out.toString();
   }

   private static void bundle() throws Exception {
      Path dir = fixture();
      Files.writeString(dir.resolve("commands/notes.txt"), "not yaml", StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/.hidden.yml"), "x: 1\n", StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/a b.yml"), "x: 1\n", StandardCharsets.UTF_8);
      Files.createDirectories(dir.resolve("commands/sub"));
      Files.writeString(dir.resolve("commands/sub/inner.yml"), "x: 1\n", StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("config.yaml"), "secret: 1\n", StandardCharsets.UTF_8);
      ExportService service = service(dir);

      ExportService.Export all = service.export(ExportService.Request.all(true, true));
      check(all.summary().contentType().equals("application/zip") && all.summary().filename().equals("velocityconduit-export-both-20261108-120000.zip"), "a bundle is a zip with a generated name");
      Map<String, byte[]> entries = unzip(all.bytes());
      List<String> order = new ArrayList<>(entries.keySet());
      check(order.get(0).equals("vc-export.yml"), "the manifest is the first entry");
      Set<String> expected = Set.of("vc-export.yml", "commands/_editor.yml", "commands/anchors.yml", "commands/crlf.yml", "commands/default.yaml", "triggers/chain.yml");
      check(entries.keySet().equals(expected), "the entries are exactly the allow-listed files " + entries.keySet());
      check(entries.keySet().stream().noneMatch(name -> name.contains("..") || name.startsWith("/") || name.contains("\\")), "no entry name has a traversal, an absolute path or a backslash");
      String manifest = new String(entries.get("vc-export.yml"), StandardCharsets.UTF_8);
      YamlDocument manifestDoc = load(manifest);
      check(manifestDoc.getInt("format") == 1 && "1.2.0-test".equals(manifestDoc.getString("plugin-version")), "the manifest names its format and the plugin version");
      boolean sums = true;
      for (Object item : manifestDoc.getList("entries")) {
         Map<?, ?> row = (Map<?, ?>) item;
         String path = String.valueOf(row.get("path"));
         sums &= entries.containsKey(path) && sha(entries.get(path)).equals(String.valueOf(row.get("sha256")));
      }
      check(sums && manifestDoc.getList("entries").size() == 5, "every manifest checksum matches its entry");
      check(java.util.Arrays.equals(entries.get("commands/crlf.yml"), Files.readAllBytes(dir.resolve("commands/crlf.yml"))), "the entries are the stored files byte for byte");
      check(manifest.contains("origin: default") && manifest.contains("origin: manual"), "the manifest records each file's origin");

      ExportService.Export commandsOnly = service.export(ExportService.Request.all(true, false));
      check(unzip(commandsOnly.bytes()).keySet().stream().noneMatch(name -> name.startsWith("triggers/")), "commands only leaves out triggers");
      check(refusalKey(() -> service.export(ExportService.Request.all(false, false))) != null, "a bundle of nothing is refused");

      Path empty = Files.createTempDirectory("m15a-empty");
      Files.createDirectories(empty.resolve("commands"));
      Files.createDirectories(empty.resolve("triggers"));
      check(refusalKey(() -> service(empty).export(ExportService.Request.all(true, true))) != null, "an empty data directory has nothing to export");

      byte[] filler = ("k: " + "word ".repeat((int) ExportService.MAX_FILE_BYTES / 5 - 1) + "\n").getBytes(StandardCharsets.UTF_8);
      for (int i = 0; i <= ExportService.MAX_BUNDLE_BYTES / filler.length; i++) Files.write(dir.resolve("commands/huge" + i + ".yml"), filler);
      check(refusalKey(() -> service.export(ExportService.Request.all(true, false))) != null, "a bundle over the total size limit is refused");
   }

   // ---- privileged and read-only -------------------------------------------------------------------

   private static String treeHash(Path dir) throws Exception {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (Stream<Path> walk = Files.walk(dir)) {
         for (Path path : walk.filter(Files::isRegularFile).sorted().toList()) {
            digest.update(dir.relativize(path).toString().getBytes(StandardCharsets.UTF_8));
            digest.update(Files.readAllBytes(path));
         }
      }
      StringBuilder out = new StringBuilder();
      for (byte b : digest.digest()) out.append(String.format("%02x", b));
      return out.toString();
   }

   private static void privilegedAndReadOnly() throws Exception {
      Path dir = fixture();
      ExportService service = service(dir);
      String before = treeHash(dir);

      ExportService.Export other = service.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "other"));
      check(other.summary().privileged() == 1 && other.summary().members().get(0).privileged(), "a definition with a console action is flagged privileged");
      check(service.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "welcome")).summary().privileged() == 0, "a definition without one is not");
      ExportService.Export file = service.export(ExportService.Request.file(DraftTarget.Kind.COMMAND, "default.yaml"));
      check(file.summary().privileged() == 1 && file.summary().definitions() == 2, "a file counts its definitions and the privileged ones");
      check(service.export(ExportService.Request.all(true, true)).summary().privileged() == 1, "a bundle sums the privileged definitions");

      service.export(ExportService.Request.chain("a", ExportService.Direction.BOTH, null));
      check(before.equals(treeHash(dir)), "no export changed any stored file");
   }

   // ---- writing ------------------------------------------------------------------------------------

   private static void writing() throws Exception {
      Path dir = fixture();
      ExportService service = service(dir);
      ExportService.Export export = service.export(ExportService.Request.definition(DraftTarget.Kind.COMMAND, "welcome"));
      String first = service.writeExport(export);
      String second = service.writeExport(export);
      check(first.equals("exports/export-command-welcome-20261108-120000.yml"), "the file gets a generated, sanitised name under exports/");
      check(!first.equals(second) && Files.exists(dir.resolve(second)), "a second export in the same second never overwrites the first");
      check(java.util.Arrays.equals(Files.readAllBytes(dir.resolve(first)), export.bytes()), "the written file holds the export");

      Path exports = dir.resolve("exports");
      Files.writeString(exports.resolve("keep-me.txt"), "mine", StandardCharsets.UTF_8);
      for (int i = 0; i < 25; i++) {
         Path old = exports.resolve(String.format("export-old-%02d.yml", i));
         Files.writeString(old, "x", StandardCharsets.UTF_8);
         Files.setLastModifiedTime(old, FileTime.fromMillis(1_000_000L + i));
      }
      service.writeExport(export);
      long generated;
      try (Stream<Path> listing = Files.list(exports)) {
         generated = listing.filter(path -> path.getFileName().toString().startsWith("export-")).count();
      }
      check(generated == ExportService.KEEP_EXPORTS, "only the newest " + ExportService.KEEP_EXPORTS + " generated exports are kept");
      check(Files.exists(exports.resolve("keep-me.txt")), "a file that does not look generated is never removed");
      check(!Files.exists(exports.resolve("export-old-00.yml")) && Files.exists(exports.resolve("export-old-24.yml")), "the oldest are removed first");

      ExportService.Export bundle = service.export(ExportService.Request.all(true, true));
      check(service.writeExport(bundle).endsWith(".zip"), "a bundle is written as a .zip");

      Path elsewhere = Files.createTempDirectory("m15a-target");
      Path unsafe = Files.createTempDirectory("m15a-unsafe");
      try {
         Files.createSymbolicLink(unsafe.resolve("exports"), elsewhere);
      } catch (java.io.IOException | UnsupportedOperationException | SecurityException e) {
         // M35b: Windows without the symbolic-link privilege: this case cannot be set up here
         System.out.println("  note  symbolic links are not available here; the symlinked exports folder check is skipped");
         return;
      }
      Files.createDirectories(unsafe.resolve("commands"));
      Files.createDirectories(unsafe.resolve("triggers"));
      Files.writeString(unsafe.resolve("commands/x.yml"), "x:\n  type: sequence\n  command: x\n  actions: []\n", StandardCharsets.UTF_8);
      ExportService unsafeService = service(unsafe);
      ExportService.Export small = unsafeService.export(ExportService.Request.file(DraftTarget.Kind.COMMAND, "x.yml"));
      check(refusalKey(() -> unsafeService.writeExport(small)) != null, "an exports folder that is a symbolic link is refused");
      try (Stream<Path> listing = Files.list(elsewhere)) {
         check(listing.findAny().isEmpty(), "nothing was written through the symbolic link");
      }
   }

   // ---- http ---------------------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static EditorBrowser browser(Path dir) {
      EditorService editor = new EditorService(dir, () -> {
         try {
            return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
      Supplier<DefinitionCatalog> catalog = () -> catalog(dir);
      return new EditorBrowser(editor, catalog);
   }

   private static void http() throws Exception {
      Path dir = fixture();
      long[] clock = {1_000_000L};
      WebSessions sessions = new WebSessions(600_000L, 300_000L, () -> clock[0]);
      Actor viewer = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE));
      Actor nobody = new Actor(UUID.randomUUID(), Set.of());
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      actors.put(viewer.id(), viewer);
      actors.put(nobody.id(), nobody);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 900_000L);
      WebServer server = new WebServer(browser(dir), sessions, actors::get, () -> config, m -> { }, m -> { }, () -> clock[0]);
      try {
         check(server.start(), "the listener starts");
         HttpClient client = HttpClient.newHttpClient();
         URI base = URI.create("http://127.0.0.1:" + server.port());

         HttpResponse<String> anonymous = client.send(HttpRequest.newBuilder(base.resolve("/api/export?scope=file&kind=command&file=crlf.yml")).GET().build(), HttpResponse.BodyHandlers.ofString());
         check(anonymous.statusCode() == 401, "an export without a session is refused");

         String cookie = login(client, base, sessions, viewer);
         HttpResponse<byte[]> file = get(client, base, cookie, "/api/export?scope=file&kind=command&file=crlf.yml");
         check(file.statusCode() == 200 && java.util.Arrays.equals(file.body(), Files.readAllBytes(dir.resolve("commands/crlf.yml"))), "a file is downloaded byte for byte");
         String disposition = file.headers().firstValue("content-disposition").orElse("");
         check(disposition.startsWith("attachment;") && disposition.contains("filename=\"crlf.yml\""), "the file is an attachment with a safe name");
         check(file.headers().firstValue("content-type").orElse("").startsWith("application/x-yaml"), "the content type is YAML");
         check("nosniff".equals(file.headers().firstValue("x-content-type-options").orElse("")), "the response is nosniff");
         check(file.headers().firstValue("cache-control").orElse("").contains("no-store"), "the response is not cached");

         HttpResponse<byte[]> definition = get(client, base, cookie, "/api/export?scope=definition&kind=command&name=welcome");
         check(definition.statusCode() == 200 && new String(definition.body(), StandardCharsets.UTF_8).contains("# greet the player"), "a definition is downloaded with its comments");
         HttpResponse<byte[]> zip = get(client, base, cookie, "/api/export?scope=all&kind=both");
         check(zip.statusCode() == 200 && zip.headers().firstValue("content-type").orElse("").equals("application/zip") && unzip(zip.body()).containsKey("vc-export.yml"), "a bundle is downloaded as a zip");
         HttpResponse<byte[]> chain = get(client, base, cookie, "/api/export?scope=chain&name=a&direction=down&include=a,b");
         check(chain.statusCode() == 200 && load(new String(chain.body(), StandardCharsets.UTF_8)).getSection("triggers").getKeys().size() == 2, "a chain honours the include list");

         HttpResponse<byte[]> plan = get(client, base, cookie, "/api/export/plan?scope=chain&name=a&direction=down");
         String planBody = new String(plan.body(), StandardCharsets.UTF_8);
         check(plan.statusCode() == 200 && planBody.contains("\"members\"") && planBody.contains("\"commentsKept\"") && planBody.contains("\"filename\""), "the plan lists members and the summary as JSON");

         for (String bad : new String[] {
            "/api/export?scope=file&kind=command&file=../config.yaml", "/api/export?scope=file&kind=command&file=%2e%2e%2fconfig.yaml",
            "/api/export?scope=file&kind=command&file=a%2Fb.yml", "/api/export?scope=nope&kind=command", "/api/export?scope=file&kind=widget&file=x.yml",
            "/api/export?scope=definition&kind=command&name=missing", "/api/export?scope=file&kind=command", "/api/export?scope=chain&name=missing"}) {
            HttpResponse<byte[]> refused = get(client, base, cookie, bad);
            check(refused.statusCode() >= 400 && refused.statusCode() < 500, "a bad request is refused: " + bad);
         }

         String nobodyCookie = login(client, base, sessions, nobody);
         check(get(client, base, nobodyCookie, "/api/export?scope=file&kind=command&file=crlf.yml").statusCode() == 403, "an actor without the browse permission is refused");

         String before = treeHash(dir);
         for (int i = 0; i < 5; i++) get(client, base, cookie, "/api/export?scope=all&kind=both");
         check(before.equals(treeHash(dir)), "exports over HTTP change nothing on disk");

         int limited = 0;
         for (int i = 0; i < 40; i++) {
            if (get(client, base, cookie, "/api/export?scope=file&kind=command&file=crlf.yml").statusCode() == 429) limited++;
         }
         check(limited > 0, "the export routes are rate limited");
         HttpResponse<byte[]> post = client.send(HttpRequest.newBuilder(base.resolve("/api/export?scope=file&kind=command&file=crlf.yml")).header("Cookie", cookie)
            .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofByteArray());
         check(post.statusCode() >= 400, "only GET is accepted");
      } finally {
         server.stop();
      }
   }


   // ---- the Chat and console command ---------------------------------------------------------------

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

      boolean hasCopyClick() {
         for (Component message : this.messages) {
            if (hasCopy(message)) return true;
         }
         return false;
      }

      private static boolean hasCopy(Component component) {
         ClickEvent click = component.clickEvent();
         if (click != null && Clicks.is(click, Clicks.COPY_TO_CLIPBOARD)) return true;
         for (Component child : component.children()) if (hasCopy(child)) return true;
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
      EditorBrowser browser = browser(dir);
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(LiteralArgumentBuilder.<CommandSource>literal("velocityconduit")
         .requires(source -> source.hasPermission("velocityconduit.admin")).then(new EditorCommand(browser, null).build()));
      String before = treeHash(dir.resolve("commands")) + treeHash(dir.resolve("triggers"));

      FakeSource admin = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, admin, "velocityconduit editor export definition command welcome") == 1, "an editor can export a definition");
      check(admin.plain().contains("Exported 1 definition to plugins/velocityconduit/exports/export-command-welcome-"), "the reply names the file in the exports folder");
      check(admin.hasCopyClick(), "a player gets a copy-path button");
      List<Path> written;
      try (Stream<Path> listing = Files.list(dir.resolve("exports"))) {
         written = listing.toList();
      }
      check(written.size() == 1 && new String(Files.readAllBytes(written.get(0)), StandardCharsets.UTF_8).contains("# greet the player"), "the file is in exports/ and keeps the comments");

      FakeConsole console = new FakeConsole("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, console, "velocityconduit editor export definition command other") == 1, "the console can export too");
      check(console.plain().contains("exports/export-command-other-") && !console.hasCopyClick(), "the console gets plain text, no click events");
      check(console.plain().contains("console or backend actions"), "a privileged definition is flagged in the reply");

      FakeSource chain = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, chain, "velocityconduit editor export chain a up") == 1 && chain.plain().contains("Exported 2 definitions"), "a chain can be exported upstream");
      check(chain.plain().contains("Commands are not part of a chain"), "the chain note is shown");
      check(run(dispatcher, chain, "velocityconduit editor export file command crlf.yml") == 1, "a file can be exported");
      FakeSource all = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, all, "velocityconduit editor export all") == 1 && all.plain().contains(".zip"), "a bundle is written as a zip");
      FakeSource commandsOnly = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, commandsOnly, "velocityconduit editor export all commands") == 1, "a bundle of one kind can be exported");

      FakeSource missing = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      int writtenBefore;
      try (Stream<Path> listing = Files.list(dir.resolve("exports"))) {
         writtenBefore = (int) listing.count();
      }
      check(run(dispatcher, missing, "velocityconduit editor export definition command zzz") == 1 && missing.plain().contains("There is no command named 'zzz'"), "an unknown definition is reported");
      check(run(dispatcher, missing, "velocityconduit editor export file command x.txt") == 1 && missing.plain().contains("not a valid YAML file name"), "a bad file name is reported");
      try (Stream<Path> listing = Files.list(dir.resolve("exports"))) {
         check(listing.count() == writtenBefore, "a refused export writes nothing");
      }

      FakeSource browseOnly = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE);
      check(run(dispatcher, browseOnly, "velocityconduit editor export definition command welcome") == -1, "a browse-only actor does not even have the export command");

      FakeSource usage = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT);
      check(run(dispatcher, usage, "velocityconduit editor export") == 1 && usage.plain().contains("export definition") && usage.plain().contains("export all"), "the bare command prints its usage");

      var parsed = dispatcher.parse("velocityconduit editor export definition command w", admin);
      var suggestions = dispatcher.getCompletionSuggestions(parsed).get();
      check(suggestions.getList().stream().anyMatch(item -> item.getText().equals("welcome")), "definition names are suggested");
      var fileParsed = dispatcher.parse("velocityconduit editor export file command ", admin);
      check(dispatcher.getCompletionSuggestions(fileParsed).get().getList().stream().anyMatch(item -> item.getText().equals("default.yaml")), "file names are suggested");

      check(before.equals(treeHash(dir.resolve("commands")) + treeHash(dir.resolve("triggers"))), "no export changed a command or trigger file");
   }

   private static String login(HttpClient client, URI base, WebSessions sessions, Actor actor) throws Exception {
      String token = sessions.startPairing(actor.id());
      HttpResponse<String> response = client.send(HttpRequest.newBuilder(base.resolve("/api/session/redeem"))
         .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + token + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
      return response.headers().firstValue("set-cookie").orElse("").split(";", 2)[0];
   }

   private static HttpResponse<byte[]> get(HttpClient client, URI base, String cookie, String path) throws Exception {
      return client.send(HttpRequest.newBuilder(base.resolve(path)).header("Cookie", cookie).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
   }
}
