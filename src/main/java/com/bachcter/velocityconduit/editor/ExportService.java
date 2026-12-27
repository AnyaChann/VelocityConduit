package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Text;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.route.Route;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * M15a: read-only export of Commands and Triggers as plain YAML (or a zip of YAML). It reads the stored files under the
 * server's own {@code commands/} and {@code triggers/} directories and never changes any of them; the only thing it can
 * create is a file in the one fixed {@code exports/} directory, through {@link #writeExport}. The web adapter and the Chat
 * command share this class so there is one implementation and one set of tests.
 *
 * <p>A file is exported byte for byte. A definition is exported with its own comments (see {@link
 * YamlSourcePatcher#extractDefinition}); only when that is impossible is it re-serialised, and the summary then says its
 * comments were not kept. The actor's open draft is never exported: this reads what is stored.
 */
public final class ExportService {
   public static final long MAX_FILE_BYTES = FileSize.MAX_BYTES;
   public static final int MAX_FILES_PER_KIND = 2_000;
   public static final long MAX_BUNDLE_BYTES = ImportArchive.MAX_TOTAL_BYTES - (long) ImportArchive.MAX_MANIFEST_BYTES;
   public static final int MAX_CHAIN_MEMBERS = 1_000;
   public static final int MAX_CHAIN_DEPTH = 1_000;
   public static final int KEEP_EXPORTS = 20;
   public static final String EXPORT_DIRECTORY = "exports";

   private static final Pattern YAML_NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)");
   private static final Pattern GENERATED = Pattern.compile("export-[A-Za-z0-9._-]{1,160}\\.(?:yml|zip)");
   private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);

   public enum Scope {
      FILE, DEFINITION, CHAIN, ALL;

      public static Scope parse(String text) {
         if (text == null) return null;
         return switch (text.trim().toLowerCase(Locale.ROOT)) {
            case "file" -> FILE;
            case "definition", "def" -> DEFINITION;
            case "chain" -> CHAIN;
            case "all", "bundle" -> ALL;
            default -> null;
         };
      }
   }

   public enum Direction {
      DOWN, UP, BOTH;

      public static Direction parse(String text) {
         if (text == null) return DOWN;
         return switch (text.trim().toLowerCase(Locale.ROOT)) {
            case "up" -> UP;
            case "both" -> BOTH;
            default -> DOWN;
         };
      }
   }

   /** What to export. Only the fields a scope needs are read. */
   public record Request(
      Scope scope, DraftTarget.Kind kind, String name, String file, Direction direction, Set<String> include,
      boolean commands, boolean triggers
   ) {
      public static Request definition(DraftTarget.Kind kind, String name) {
         return new Request(Scope.DEFINITION, kind, name, null, Direction.DOWN, null, false, false);
      }

      public static Request file(DraftTarget.Kind kind, String file) {
         return new Request(Scope.FILE, kind, null, file, Direction.DOWN, null, false, false);
      }

      public static Request chain(String name, Direction direction, Set<String> include) {
         return new Request(Scope.CHAIN, DraftTarget.Kind.TRIGGER, name, null, direction, include, false, false);
      }

      public static Request all(boolean commands, boolean triggers) {
         return new Request(Scope.ALL, null, null, null, Direction.DOWN, null, commands, triggers);
      }
   }

   public record Member(DraftTarget.Kind kind, String name, String file, boolean enabled, boolean privileged) {
   }

   /** What the person sees before a download or in the command's reply. */
   public record Summary(
      Scope scope, String filename, String contentType, long size, int definitions, int privileged, boolean commentsKept,
      List<Member> members, List<String> dangling, List<Text> notes
   ) {
   }

   public record Export(Summary summary, byte[] bytes) {
   }

   private final Path dataDirectory;
   private final Supplier<DefinitionCatalog> catalog;
   private final String version;
   private final Clock clock;

   public ExportService(Path dataDirectory, Supplier<DefinitionCatalog> catalog, String version) {
      this(dataDirectory, catalog, version, Clock.systemUTC());
   }

   public ExportService(Path dataDirectory, Supplier<DefinitionCatalog> catalog, String version, Clock clock) {
      this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
      this.catalog = catalog;
      this.version = version == null ? "unknown" : version;
      this.clock = clock;
   }

   // ---- entry point ----------------------------------------------------------------------------------

   /** Builds the export or throws {@link Text.Refusal} with a translatable reason. Nothing is written. */
   public Export export(Request request) {
      if (request == null || request.scope() == null) {
         throw refusal("diag.export.unknownScope", "scope", "");
      }

      return switch (request.scope()) {
         case FILE -> this.exportFile(request.kind(), request.file());
         case DEFINITION -> this.exportDefinition(request.kind(), request.name());
         case CHAIN -> this.exportChain(request.name(), request.direction(), request.include());
         case ALL -> this.exportAll(request.commands(), request.triggers());
      };
   }

   // ---- file -----------------------------------------------------------------------------------------

   private Export exportFile(DraftTarget.Kind kind, String fileName) {
      requireKind(kind);
      byte[] bytes = this.readFile(kind, fileName);
      List<Text> notes = new ArrayList<>();
      FileFacts facts = this.facts(kind, fileName, bytes, notes);
      Summary summary = new Summary(Scope.FILE, fileName, "application/x-yaml; charset=utf-8", bytes.length, facts.members.size(),
         facts.privileged(), true, List.copyOf(facts.members), List.of(), List.copyOf(notes));
      return new Export(summary, bytes);
   }

   // ---- definition -----------------------------------------------------------------------------------

   private Export exportDefinition(DraftTarget.Kind kind, String name) {
      requireKind(kind);
      DefinitionEntry entry = this.entry(kind, name);
      String fileName = baseName(entry.file());
      String text = this.readText(kind, fileName);
      List<Text> notes = new ArrayList<>();
      Body body = this.body(kind, name, new YamlSourcePatcher.Source(text), text, notes);
      String eol = lineEnding(text);
      String out = this.header(kind, name, entry.file(), eol) + kind.directory() + ":" + eol + body.text();
      byte[] bytes = out.getBytes(StandardCharsets.UTF_8);
      Member member = new Member(kind, entry.name(), entry.file(), entry.enabled(), this.privileged(kind, fileName, text, entry.name()));
      Summary summary = new Summary(Scope.DEFINITION, safeName(kind.directory().substring(0, kind.directory().length() - 1) + "-" + entry.name()) + ".yml",
         "application/x-yaml; charset=utf-8", bytes.length, 1, member.privileged() ? 1 : 0, body.commentsKept(), List.of(member), List.of(), List.copyOf(notes));
      return new Export(summary, bytes);
   }

   // ---- chain ----------------------------------------------------------------------------------------

   private Export exportChain(String name, Direction direction, Set<String> include) {
      DefinitionEntry start = this.entry(DraftTarget.Kind.TRIGGER, name);
      List<Text> notes = new ArrayList<>();
      Map<String, YamlDocument> docs = new HashMap<>();
      DefinitionCatalog known = this.catalog.get();
      FlowMap.Definitions definitions = this.definitions(known, docs);
      Map<String, FlowMap.Neighbours> neighbours = FlowMap.neighbours(definitions);

      Map<String, Integer> depth = new LinkedHashMap<>();
      Deque<String> queue = new ArrayDeque<>();
      depth.put(start.name().toLowerCase(Locale.ROOT), 0);
      List<String> order = new ArrayList<>();
      order.add(start.name());
      queue.add(start.name());
      boolean capped = false;
      while (!queue.isEmpty()) {
         String current = queue.poll();
         int level = depth.get(current.toLowerCase(Locale.ROOT));
         FlowMap.Neighbours near = neighbours.get(current.toLowerCase(Locale.ROOT));
         if (near == null) continue;
         List<String> links = new ArrayList<>();
         if (direction != Direction.UP) links.addAll(near.starts());
         if (direction != Direction.DOWN) links.addAll(near.startedBy());
         for (String link : links) {
            String key = link.toLowerCase(Locale.ROOT);
            if (depth.containsKey(key)) continue;
            if (level + 1 > MAX_CHAIN_DEPTH || order.size() >= MAX_CHAIN_MEMBERS) {
               capped = true;
               continue;
            }
            depth.put(key, level + 1);
            order.add(link);
            queue.add(link);
         }
      }

      if (capped) notes.add(Text.of("diag.export.noteChainCap", "limit", MAX_CHAIN_MEMBERS));
      notes.add(Text.of("diag.export.noteChainNoCommands"));

      Set<String> wanted = null;
      if (include != null && !include.isEmpty()) {
         wanted = new LinkedHashSet<>();
         for (String item : include) wanted.add(item.toLowerCase(Locale.ROOT));
         wanted.add(start.name().toLowerCase(Locale.ROOT));
      }

      List<String> kept = new ArrayList<>();
      for (String member : order) {
         if (wanted == null || wanted.contains(member.toLowerCase(Locale.ROOT))) kept.add(member);
      }

      List<Member> members = new ArrayList<>();
      List<String> dangling = new ArrayList<>();
      StringBuilder joined = new StringBuilder();
      boolean commentsKept = true;
      String eol = "\n";
      int privileged = 0;
      Set<String> inside = new java.util.HashSet<>();
      for (String member : kept) inside.add(member.toLowerCase(Locale.ROOT));
      Map<String, String> texts = new HashMap<>();
      Map<String, YamlSourcePatcher.Source> sources = new HashMap<>();
      for (String member : kept) {
         DefinitionEntry entry = known.find(DraftTarget.Kind.TRIGGER, member)
            .orElseThrow(() -> refusal("diag.export.noDefinition", "kind", "trigger", "name", member));
         String fileName = baseName(entry.file());
         String text = texts.computeIfAbsent(fileName, file -> this.readText(DraftTarget.Kind.TRIGGER, file));
         Body body = this.body(DraftTarget.Kind.TRIGGER, member, sources.computeIfAbsent(fileName, file -> new YamlSourcePatcher.Source(text)), text, notes);
         if (!body.commentsKept()) commentsKept = false;
         joined.append(body.text().replace("\r\n", "\n"));
         Section section = definitions.section(DraftTarget.Kind.TRIGGER, member);
         boolean isPrivileged = section != null && DraftInspector.hasPrivilegedActions(section);
         if (isPrivileged) privileged++;
         members.add(new Member(DraftTarget.Kind.TRIGGER, entry.name(), entry.file(), entry.enabled(), isPrivileged));
         for (String target : section == null ? List.<String>of() : FlowMap.named(section).stream().map(FlowMap.Link::name).toList()) {
            if (!inside.contains(target.toLowerCase(Locale.ROOT))) dangling.add(member + " -> " + target);
         }
      }

      String out = this.header(DraftTarget.Kind.TRIGGER, start.name() + " (chain of " + kept.size() + ")", start.file(), eol)
         + "triggers:" + eol + joined;
      byte[] bytes = out.getBytes(StandardCharsets.UTF_8);
      Summary summary = new Summary(Scope.CHAIN, safeName("triggers-chain-" + start.name()) + ".yml", "application/x-yaml; charset=utf-8",
         bytes.length, kept.size(), privileged, commentsKept, List.copyOf(members), List.copyOf(dangling), List.copyOf(notes));
      return new Export(summary, bytes);
   }

   private FlowMap.Definitions definitions(DefinitionCatalog known, Map<String, YamlDocument> docs) {
      return new FlowMap.Definitions() {
         @Override
         public List<String> names(DraftTarget.Kind of) {
            return known.all(of).stream().map(DefinitionEntry::name).distinct().toList();
         }

         @Override
         public Section section(DraftTarget.Kind of, String named) {
            DefinitionEntry found = known.find(of, named).orElse(null);
            if (found == null) return null;
            try {
               String fileName = baseName(found.file());
               String key = of + "/" + fileName;
               YamlDocument doc = docs.get(key);
               if (doc == null) {
                  doc = DraftDocuments.load(readFile(of, fileName));
                  docs.put(key, doc);
               }
               return DraftRoutes.section(doc, of, found.name());
            } catch (Exception e) {
               return null;
            }
         }
      };
   }

   // ---- bundle ---------------------------------------------------------------------------------------

   private Export exportAll(boolean commands, boolean triggers) {
      List<DraftTarget.Kind> kinds = new ArrayList<>();
      if (commands) kinds.add(DraftTarget.Kind.COMMAND);
      if (triggers) kinds.add(DraftTarget.Kind.TRIGGER);
      if (kinds.isEmpty()) throw refusal("diag.export.nothing");

      List<Text> notes = new ArrayList<>();
      List<Member> members = new ArrayList<>();
      List<String> names = new ArrayList<>();
      List<byte[]> contents = new ArrayList<>();
      StringBuilder entries = new StringBuilder();
      long total = 0;
      int privileged = 0;
      for (DraftTarget.Kind kind : kinds) {
         List<String> files = this.listFiles(kind);
         for (String fileName : files) {
            byte[] bytes = this.readFile(kind, fileName);
            total += bytes.length;
            if (total > MAX_BUNDLE_BYTES) throw refusal("diag.export.bundleTooLarge", "limit", MAX_BUNDLE_BYTES / FileSize.MB);
            FileFacts facts = this.facts(kind, fileName, bytes, notes);
            members.addAll(facts.members);
            privileged += facts.privileged();
            String path = kind.directory() + "/" + fileName;
            names.add(path);
            contents.add(bytes);
            entries.append("  - path: ").append(path).append('\n')
               .append("    origin: ").append(this.origin(kind, fileName)).append('\n')
               .append("    definitions: ").append(facts.members.size()).append('\n')
               .append("    privileged: ").append(facts.privileged()).append('\n')
               .append("    sha256: ").append(sha256(bytes)).append('\n');
         }
      }

      if (names.isEmpty()) throw refusal("diag.export.nothing");

      String manifest = "format: 1\nplugin-version: " + this.version + "\ncreated: "
         + ZonedDateTime.now(this.clock.withZone(ZoneOffset.UTC)).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME) + "\nentries:\n" + entries;
      ByteArrayOutputStream buffer = new ByteArrayOutputStream();
      long stamp = this.clock.millis();
      try (ZipOutputStream zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
         putEntry(zip, "vc-export.yml", manifest.getBytes(StandardCharsets.UTF_8), stamp);
         for (int i = 0; i < names.size(); i++) putEntry(zip, names.get(i), contents.get(i), stamp);
      } catch (IOException e) {
         throw refusal("diag.export.nothing");
      }

      byte[] bytes = buffer.toByteArray();
      String which = commands && triggers ? "both" : commands ? "commands" : "triggers";
      String filename = "velocityconduit-export-" + which + "-" + ZonedDateTime.now(this.clock.withZone(ZoneOffset.UTC)).format(STAMP) + ".zip";
      Summary summary = new Summary(Scope.ALL, filename, "application/zip", bytes.length, members.size(), privileged, true,
         List.copyOf(members), List.of(), List.copyOf(notes));
      return new Export(summary, bytes);
   }

   private static void putEntry(ZipOutputStream zip, String name, byte[] bytes, long time) throws IOException {
      ZipEntry entry = new ZipEntry(name);
      entry.setTime(time);
      zip.putNextEntry(entry);
      zip.write(bytes);
      zip.closeEntry();
   }

   // ---- writing to the exports directory (Chat and console) -------------------------------------------

   /**
    * Writes the export into the one fixed {@code exports/} directory under a generated name, never overwriting, and keeps
    * only the newest {@link #KEEP_EXPORTS} generated files. Returns the path relative to the data directory.
    */
   public String writeExport(Export export) {
      Path directory = this.dataDirectory.resolve(EXPORT_DIRECTORY);
      try {
         if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
               throw refusal("diag.export.dirUnsafe");
            }
         } else {
            Files.createDirectory(directory);
         }

         String original = export.summary().filename();
         int dot = original.lastIndexOf('.');
         String base = safeName(dot < 0 ? original : original.substring(0, dot));
         String extension = dot < 0 ? ".yml" : original.substring(dot).toLowerCase(Locale.ROOT);
         if (!extension.equals(".zip")) extension = ".yml";
         String stamp = ZonedDateTime.now(this.clock.withZone(ZoneOffset.UTC)).format(STAMP);
         Path target = null;
         for (int attempt = 0; attempt < 100; attempt++) {
            String name = "export-" + base + "-" + stamp + (attempt == 0 ? "" : "-" + attempt) + extension;
            if (!GENERATED.matcher(name).matches()) {
               name = "export-export-" + stamp + (attempt == 0 ? "" : "-" + attempt) + extension;
            }
            Path candidate = directory.resolve(name).normalize();
            if (!candidate.getParent().equals(directory)) throw refusal("diag.export.dirUnsafe");
            try {
               Files.write(candidate, export.bytes(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
               target = candidate;
               break;
            } catch (java.nio.file.FileAlreadyExistsException exists) {
               // try the next suffix
            }
         }
         if (target == null) throw refusal("diag.export.dirUnsafe");
         this.prune(directory);
         return EXPORT_DIRECTORY + "/" + target.getFileName();
      } catch (IOException e) {
         throw refusal("diag.export.writeFailed", "reason", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
      }
   }

   private void prune(Path directory) throws IOException {
      List<Path> generated;
      try (Stream<Path> listing = Files.list(directory)) {
         generated = listing
            .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            .filter(path -> GENERATED.matcher(path.getFileName().toString()).matches())
            .sorted(Comparator.comparingLong((Path path) -> modified(path)).reversed().thenComparing(path -> path.getFileName().toString(), Comparator.reverseOrder()))
            .toList();
      }
      for (int i = KEEP_EXPORTS; i < generated.size(); i++) {
         Files.deleteIfExists(generated.get(i));
      }
   }

   private static long modified(Path path) {
      try {
         return Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis();
      } catch (IOException e) {
         return 0L;
      }
   }

   // ---- helpers --------------------------------------------------------------------------------------

   record Body(String text, boolean commentsKept) {
   }

   private record FileFacts(List<Member> members) {
      int privileged() {
         return (int) this.members.stream().filter(Member::privileged).count();
      }
   }

   /** One definition's body block (indented under its wrapper), with comments when they can be kept. */
   private Body body(DraftTarget.Kind kind, String name, YamlSourcePatcher.Source from, String text, List<Text> notes) {
      Body body = bodyOf(kind, name, from, text);
      if (!body.commentsKept()) {
         notes.add(Text.of("diag.export.noteCommentsDropped", "kind", kind.name().toLowerCase(Locale.ROOT), "name", name));
      }
      return body;
   }

   /** The same without a note: what an export writes, and what Weditor shows as YAML. */
   static Body bodyOf(DraftTarget.Kind kind, String name, String text) {
      return bodyOf(kind, name, new YamlSourcePatcher.Source(text), text);
   }

   private static Body bodyOf(DraftTarget.Kind kind, String name, YamlSourcePatcher.Source from, String text) {
      java.util.Optional<String> extracted = YamlSourcePatcher.extractDefinition(from, kind.directory(), name);
      if (extracted.isPresent()) return new Body(extracted.get(), true);
      try {
         YamlDocument source = DraftDocuments.load(text);
         Section definition = DraftRoutes.section(source, kind, name);
         if (definition == null) throw refusal("diag.export.cannotExtract", "name", name);
         YamlDocument out = YamlDocument.create(new ByteArrayInputStream((kind.directory() + ": {}\n").getBytes(StandardCharsets.UTF_8)));
         Section wrapper = out.getSection(kind.directory());
         if (wrapper == null) wrapper = out.createSection(kind.directory());
         copy(definition, wrapper.createSection(Route.from(name)));
         String dumped = out.dump();
         int newline = dumped.indexOf('\n');
         String bodyText = newline < 0 ? "" : dumped.substring(newline + 1);
         if (bodyText.isBlank()) throw refusal("diag.export.cannotExtract", "name", name);
         return new Body(bodyText, false);
      } catch (Text.Refusal refusal) {
         throw refusal;
      } catch (Exception e) {
         throw refusal("diag.export.cannotExtract", "name", name);
      }
   }

   private static void copy(Section from, Section to) {
      for (Object key : from.getKeys()) {
         Object value = from.get(Route.from(key));
         if (value instanceof Section nested) copy(nested, to.createSection(Route.from(key)));
         else to.set(Route.from(key), value);
      }
   }

   private FileFacts facts(DraftTarget.Kind kind, String fileName, byte[] bytes, List<Text> notes) {
      List<Member> members = new ArrayList<>();
      try {
         YamlDocument doc = DraftDocuments.load(bytes);
         Section definitions = DraftRoutes.definitions(doc, kind);
         String relative = kind.directory() + "/" + fileName;
         for (String key : definitions.getRoutesAsStrings(false)) {
            if (!definitions.isSection(key)) continue;
            Section section = definitions.getSection(key);
            members.add(new Member(kind, key, relative, DefinitionCatalog.isEnabled(section), DraftInspector.hasPrivilegedActions(section)));
         }
      } catch (Exception e) {
         notes.add(Text.of("diag.export.noteUnreadable", "file", fileName));
      }
      return new FileFacts(members);
   }

   private boolean privileged(DraftTarget.Kind kind, String fileName, String text, String name) {
      try {
         Section section = DraftRoutes.section(DraftDocuments.load(text), kind, name);
         return section != null && DraftInspector.hasPrivilegedActions(section);
      } catch (Exception e) {
         return false;
      }
   }

   private String origin(DraftTarget.Kind kind, String fileName) {
      String relative = kind.directory() + "/" + fileName;
      for (DefinitionEntry entry : this.catalog.get().all(kind)) {
         if (entry.file().equals(relative)) return entry.origin();
      }
      return "manual";
   }

   private DefinitionEntry entry(DraftTarget.Kind kind, String name) {
      if (name == null || name.isBlank()) throw refusal("diag.export.noDefinition", "kind", kind.name().toLowerCase(Locale.ROOT), "name", "");
      return this.catalog.get().find(kind, name.trim())
         .orElseThrow(() -> refusal("diag.export.noDefinition", "kind", kind.name().toLowerCase(Locale.ROOT), "name", name));
   }

   private static void requireKind(DraftTarget.Kind kind) {
      if (kind == null) throw refusal("diag.export.unknownKind", "kind", "");
   }

   private Path directory(DraftTarget.Kind kind) {
      return this.dataDirectory.resolve(kind.directory()).normalize();
   }

   private List<String> listFiles(DraftTarget.Kind kind) {
      Path directory = this.directory(kind);
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return List.of();
      try (Stream<Path> listing = Files.list(directory)) {
         List<String> names = listing
            .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            .map(path -> path.getFileName().toString())
            .filter(name -> YAML_NAME.matcher(name).matches())
            .sorted(Comparator.comparing(name -> name.toLowerCase(Locale.ROOT)))
            .toList();
         if (names.size() > MAX_FILES_PER_KIND) {
            throw refusal("diag.export.tooManyFiles", "limit", MAX_FILES_PER_KIND, "kind", kind.directory());
         }
         return names;
      } catch (IOException e) {
         throw refusal("diag.export.unreadableFile", "file", kind.directory());
      }
   }

   /** The stored file's bytes after every safety check: valid basename, regular file, no symlink, size limit. */
   private byte[] readFile(DraftTarget.Kind kind, String fileName) {
      if (fileName == null || !YAML_NAME.matcher(fileName).matches()) {
         throw refusal("diag.export.badFileName", "file", fileName == null ? "" : fileName);
      }

      Path directory = this.directory(kind);
      Path path = directory.resolve(fileName).normalize();
      if (!directory.equals(path.getParent()) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
         throw refusal("diag.export.noFile", "kind", kind.directory(), "file", fileName);
      }

      try {
         if (Files.size(path) > MAX_FILE_BYTES) throw refusal("diag.export.fileTooLarge", "file", fileName, "limit", FileSize.MAX_MB);
         return Files.readAllBytes(path);
      } catch (IOException e) {
         throw refusal("diag.export.unreadableFile", "file", fileName);
      }
   }

   private String readText(DraftTarget.Kind kind, String fileName) {
      return new String(this.readFile(kind, fileName), StandardCharsets.UTF_8);
   }

   private String header(DraftTarget.Kind kind, String label, String file, String eol) {
      String date = ZonedDateTime.now(this.clock.withZone(ZoneOffset.UTC)).format(DateTimeFormatter.ISO_LOCAL_DATE);
      return "# Exported from VelocityConduit Fork " + this.version + " | " + kind.name().toLowerCase(Locale.ROOT) + " \""
         + label.replace("\"", "'").replace("\n", " ").replace("\r", " ") + "\" | from " + file + " | " + date + eol;
   }

   static String baseName(String file) {
      int slash = file.lastIndexOf('/');
      return slash < 0 ? file : file.substring(slash + 1);
   }

   private static String lineEnding(String text) {
      if (text.contains("\r\n")) return "\r\n";
      return "\n";
   }

   /** A file-name-safe version of a label: letters, digits, dot, underscore and dash only, at most 80 characters. */
   static String safeName(String text) {
      String clean = text == null ? "" : text.replaceAll("[^A-Za-z0-9._-]", "_");
      clean = clean.replaceAll("^[._-]+", "");
      if (clean.length() > 80) clean = clean.substring(0, 80);
      return clean.isEmpty() ? "export" : clean;
   }

   private static String sha256(byte[] bytes) {
      try {
         byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
         StringBuilder out = new StringBuilder();
         for (byte b : digest) out.append(String.format("%02x", b));
         return out.toString();
      } catch (java.security.NoSuchAlgorithmException e) {
         throw new IllegalStateException(e);
      }
   }

   private static Text.Refusal refusal(String key, Object... params) {
      return new Text.Refusal(Text.of(key, params));
   }
}
