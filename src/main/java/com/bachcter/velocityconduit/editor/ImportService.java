package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.route.Route;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * M15b: turns uploaded YAML into Commands and Triggers through a visible plan. Nothing is written until a person has
 * reviewed the exact plan and confirmed it with a second token; the write is one all-or-nothing batch
 * ({@link ManagedFileWriter#applyBatch}). A plan is held in memory, one per actor, and is recomputed from the files on
 * disk every time it is shown or applied, so a plan can never be applied to files that changed after it was reviewed.
 *
 * <p>The protocol (review token, then confirm token, actor and stage and expiry checks, fingerprint re-checks, a write
 * with rollback) is the one {@link BackupService} uses for a restore.
 */
public final class ImportService {
   public static final int MAX_DEFINITIONS = 5_000;
   public static final int MAX_DEFINITION_BYTES = FileSize.MAX_BYTES;
   public static final long PLAN_IDLE_MILLIS = 15L * 60 * 1000;
   public static final long TOKEN_TTL_MILLIS = 2L * 60 * 1000;
   public static final int MAX_DIFF_LINES = 200;
   private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT);

   public enum Status { NEW, IDENTICAL, CONFLICT, INVALID, RESERVED, BADNAME, BLOCKED }

   public enum Action { SKIP, IMPORT, REPLACE, RENAME }

   public enum Stage { REVIEW, CONFIRM }

   public record Choice(Action action, String name) {
   }

   /**
    * One definition of the upload as the admin sees it. {@code id} counts from 1. What it is comes as ids and numbers, for
    * the web editor and the chat to say in the reader's language: {@code type} is a command's type or a trigger's events
    * (null when the definition could not be read), {@code command} a command's own text and {@code actions} the length of
    * its action list, each null without one.
    */
   public record Item(
      int id, DraftTarget.Kind kind, String name, String source, Status status, Action action, String targetName, boolean privileged,
      boolean accepted, List<Text> reasons, List<Text> errors, List<EditorFeedback> problems, String type, String command, Integer actions
   ) {
      public boolean hasErrors() {
         return !this.errors.isEmpty() || this.problems.stream().anyMatch(EditorFeedback::isError);
      }
   }

   public record FileChange(String path, boolean created, int definitions) {
   }

   public record Counts(int imported, int replaced, int skipped, int privileged, int warnings, int invalid) {
   }

   public record Plan(
      String id, List<Item> items, List<Text> fileNotes, List<Text> warnings, List<FileChange> files, Counts counts,
      boolean privileged, boolean hasErrors, List<EditorFeedback> problems, List<EditorFeedback> warningRows, Text block,
      boolean canReview, String hash
   ) {
      public Item item(int id) {
         for (Item item : this.items) {
            if (item.id() == id) return item;
         }
         return null;
      }
   }

   public record DiffLine(char op, String text) {
   }

   public record Ticket(String token, UUID actor, String planId, String hash, Stage stage, long expiresAt) {
   }

   public record ApplyResult(
      boolean applied, int status, Text text, List<String> created, List<String> replaced, Map<String, String> backups, Text warning
   ) {
      static ApplyResult refused(int status, Text text) {
         return new ApplyResult(false, status, text, List.of(), List.of(), Map.of(), null);
      }
   }

   private record Incoming(
      int id, DraftTarget.Kind kind, String name, String source, String body, Text invalid, boolean privileged, boolean reserved,
      Section section
   ) {
   }

   /**
    * M38b: definitions made from a preset: one new file {@code <fileName>.yml} for each kind, with the text it holds. Such a
    * plan is all or nothing: a name in use is an error of the plan, never a definition that is left out, as the names and
    * the references between them were made together.
    */
   public record Made(String fileName, String label, Map<DraftTarget.Kind, String> yaml) {
   }

   private static final class Pending {
      final String id;
      final List<Incoming> incoming;
      final List<Text> fileNotes;
      final String label;
      final Map<Integer, Choice> choices = new HashMap<>();
      /** When it was read. A new file is named after this, not after the moment it is written: the review binds the name. */
      final long created;
      Made made;
      long touched;
      Ticket ticket;

      Pending(UUID actor, String id, List<Incoming> incoming, List<Text> fileNotes, String label, long now) {
         this.id = id;
         this.incoming = incoming;
         this.fileNotes = fileNotes;
         this.label = label;
         this.created = now;
         this.touched = now;
      }
   }

   private record Built(Plan plan, List<ManagedFileWriter.Change> changes, Map<Path, DraftValidator.SourceChange> sources) {
   }

   private final Path dataDirectory;
   private final Supplier<DefinitionCatalog> catalog;
   private final Supplier<DraftValidator.Context> context;
   private final ManagedFileWriter writer;
   private final DraftSessionManager sessions;
   private final EditorSourceRegistry registry;
   private final Clock clock;
   private final SecureRandom random = new SecureRandom();
   private final Map<UUID, Pending> pending = new HashMap<>();

   public ImportService(
      Path dataDirectory, Supplier<DefinitionCatalog> catalog, Supplier<DraftValidator.Context> context, ManagedFileWriter writer,
      DraftSessionManager sessions, EditorSourceRegistry registry, Clock clock
   ) {
      this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
      this.catalog = catalog;
      this.context = context;
      this.writer = writer;
      this.sessions = sessions;
      this.registry = registry;
      this.clock = clock;
   }

   // ---- plan creation --------------------------------------------------------------------------------

   /** Parses an upload into a plan and holds it for the actor, replacing any plan they had. Nothing is written. */
   public synchronized Plan create(EditorActor actor, byte[] bytes, String label, DraftTarget.Kind forcedKind) {
      requireEdit(actor);
      ImportArchive.Result archive = ImportArchive.read(bytes, forcedKind);
      for (ImportArchive.File file : archive.files()) {
         if (PresetFile.isPreset(file.text())) throw refusal("diag.preset.notAnImport");
      }
      List<Text> notes = new ArrayList<>(archive.warnings());
      for (String ignored : archive.ignored()) notes.add(Text.of("diag.import.ignoredEntry", "name", ignored));

      List<Incoming> incoming;
      try {
         incoming = this.parse(archive, notes, forcedKind);
      } catch (StackOverflowError deep) {
         throw refusal("diag.import.tooDeep", "file", label == null ? "upload" : label);
      }
      if (incoming.size() > MAX_DEFINITIONS) throw refusal("diag.import.tooManyDefinitions", "limit", MAX_DEFINITIONS);
      if (incoming.isEmpty()) throw refusal("diag.import.noDefinitions");

      Pending created = new Pending(actor.id(), newId(), incoming, notes, label == null ? "upload" : label, this.now());
      this.pending.put(actor.id(), created);
      return this.rebuild(created, actor).plan();
   }

   /** M38b: holds the plan of what a preset makes. It is reviewed and applied exactly like an upload's. */
   public synchronized Plan create(EditorActor actor, Made made) {
      requireEdit(actor);
      Pending created = this.pendingOf(actor, made);
      this.pending.put(actor.id(), created);
      return this.rebuild(created, actor).plan();
   }

   /** M38b: the same plan, only to look at: nothing is held, and a plan that waits stays as it is. */
   public synchronized Plan preview(EditorActor actor, Made made) {
      requireEdit(actor);
      return this.rebuild(this.pendingOf(actor, made), actor).plan();
   }

   private Pending pendingOf(EditorActor actor, Made made) {
      List<ImportArchive.File> files = new ArrayList<>();
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         String text = made.yaml().getOrDefault(kind, "");
         if (!text.isEmpty()) files.add(new ImportArchive.File(kind.directory() + "/" + made.fileName() + ".yml", kind, text));
      }
      List<Text> notes = new ArrayList<>();
      List<Incoming> incoming = this.parse(new ImportArchive.Result(files, List.of(), List.of()), notes, null);
      if (incoming.isEmpty()) throw refusal("diag.import.noDefinitions");
      Pending created = new Pending(actor.id(), newId(), incoming, notes, made.label(), this.now());
      created.made = made;
      return created;
   }

   public synchronized Optional<Plan> current(EditorActor actor) {
      Pending found = this.find(actor);
      return found == null ? Optional.empty() : Optional.of(this.rebuild(found, actor).plan());
   }

   public synchronized boolean cancel(EditorActor actor) {
      return this.pending.remove(actor.id()) != null;
   }

   private Pending find(EditorActor actor) {
      Pending found = this.pending.get(actor.id());
      if (found == null) return null;
      if (this.now() - found.touched > PLAN_IDLE_MILLIS) {
         this.pending.remove(actor.id());
         return null;
      }
      found.touched = this.now();
      return found;
   }

   private Pending require(EditorActor actor, String planId) {
      Pending found = this.find(actor);
      if (found == null || planId == null || !found.id.equals(planId)) throw refusal("diag.import.noPlan");
      return found;
   }

   // ---- parsing --------------------------------------------------------------------------------------

   private List<Incoming> parse(ImportArchive.Result archive, List<Text> notes, DraftTarget.Kind forced) {
      List<Incoming> out = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      int id = 1;
      for (ImportArchive.File file : archive.files()) {
         Optional<Map<String, List<String>>> layout = YamlSourcePatcher.definitionLayout(file.text());
         if (layout.isEmpty()) {
            notes.add(Text.of("diag.import.fileNotYaml", "file", file.path()));
            continue;
         }

         // A file with the same name twice among its definitions is refused as a whole: the loader would keep only one.
         Set<String> inFile = new HashSet<>();
         boolean duplicate = false;
         for (Map.Entry<String, List<String>> group : layout.get().entrySet()) {
            for (String name : group.getValue()) {
               String key = (group.getKey().isEmpty() ? "*" : group.getKey()) + ":" + name.toLowerCase(Locale.ROOT);
               String bare = name.toLowerCase(Locale.ROOT);
               if (!inFile.add(key) || (!group.getKey().isEmpty() && inFile.contains("*:" + bare)) || (group.getKey().isEmpty() && (inFile.contains("commands:" + bare) || inFile.contains("triggers:" + bare)))) {
                  notes.add(Text.of("diag.import.duplicateKey", "file", file.path(), "name", name));
                  duplicate = true;
               }
            }
         }
         if (duplicate) continue;

         YamlDocument document;
         try {
            document = DraftDocuments.load(file.text());
         } catch (Exception e) {
            notes.add(Text.of("diag.import.fileNotYaml", "file", file.path()));
            continue;
         }

         YamlSourcePatcher.Source source = new YamlSourcePatcher.Source(file.text());
         for (Map.Entry<String, List<String>> group : layout.get().entrySet()) {
            for (String name : group.getValue()) {
               DraftTarget.Kind kind = this.kindOf(group.getKey(), file, forced, document, name);
               Text bad = null;
               String body = null;
               Section section = null;
               if (kind == null) {
                  bad = Text.of("diag.import.cannotTellKind");
               } else if (!group.getKey().isEmpty() && file.folderKind() != null && !kind.directory().equals(file.folderKind().directory())) {
                  bad = Text.of("diag.import.wrongFolder", "kind", kind.directory(), "folder", file.folderKind().directory());
               } else if (!YamlSourcePatcher.isDefinitionMapping(source, kind.directory(), name)) {
                  bad = Text.of("diag.import.notADefinition");
               } else {
                  Optional<String> extracted = YamlSourcePatcher.extractDefinition(source, kind.directory(), name);
                  if (extracted.isEmpty()) {
                     bad = Text.of("diag.import.cannotRead");
                  } else if (extracted.get().getBytes(StandardCharsets.UTF_8).length > MAX_DEFINITION_BYTES) {
                     bad = Text.of("diag.import.definitionTooLarge", "limit", FileSize.MAX_MB);
                  } else {
                     body = extracted.get();
                     try {
                        section = DraftRoutes.section(DraftDocuments.load(kind.directory() + ":\n" + body), kind, name);
                     } catch (Exception e) {
                        bad = Text.of("diag.import.cannotRead");
                     }
                     if (section == null && bad == null) bad = Text.of("diag.import.cannotRead");
                  }
               }

               if (bad == null && kind != null && !seen.add(kind.name() + ":" + name.toLowerCase(Locale.ROOT))) {
                  bad = Text.of("diag.import.duplicateInUpload", "name", name);
               }

               boolean privileged = bad == null && DraftInspector.hasPrivilegedActions(section);
               boolean reserved = bad == null && kind == DraftTarget.Kind.COMMAND && reservedCommand(name, section);
               out.add(new Incoming(id++, kind == null ? DraftTarget.Kind.COMMAND : kind, name, file.path(), bad == null ? body : null, bad, privileged, reserved, section));
               if (out.size() > MAX_DEFINITIONS) return out;
            }
         }
      }
      return out;
   }

   /** The kind of one definition: the wrapper decides; a root-level one is told apart by its keys unless the caller forced it. */
   private DraftTarget.Kind kindOf(String wrapper, ImportArchive.File file, DraftTarget.Kind forced, YamlDocument document, String name) {
      if (wrapper.equals("commands")) return DraftTarget.Kind.COMMAND;
      if (wrapper.equals("triggers")) return DraftTarget.Kind.TRIGGER;
      if (forced != null) return forced;
      if (file.folderKind() != null) return file.folderKind();
      try {
         Section section = document.getSection(Route.from(name));
         if (section == null) return DraftTarget.Kind.COMMAND;
         boolean trigger = section.contains("on");
         boolean command = section.contains("command") || section.contains("type");
         if (trigger && command) return null;
         if (trigger) return DraftTarget.Kind.TRIGGER;
         if (command) return DraftTarget.Kind.COMMAND;
         return null;
      } catch (Exception e) {
         return null;
      }
   }

   private static boolean reservedCommand(String name, Section section) {
      if (CommandValidator.isReservedCommandName(name)) return true;
      Object invocation = section.get("command");
      if (invocation != null && CommandValidator.isReservedCommandName(String.valueOf(invocation).trim())) return true;
      Object aliases = section.get("aliases");
      if (aliases instanceof List<?> list) {
         for (Object alias : list) {
            if (alias != null && CommandValidator.isReservedCommandName(String.valueOf(alias).trim())) return true;
         }
      } else if (aliases != null && CommandValidator.isReservedCommandName(String.valueOf(aliases).trim())) {
         return true;
      }
      return false;
   }

   // ---- resolving ------------------------------------------------------------------------------------

   /** Applies the admin's choices. A choice the item does not allow is refused; the recomputed plan is returned. */
   public synchronized Plan resolve(EditorActor actor, String planId, Map<Integer, Choice> choices) {
      requireEdit(actor);
      Pending found = this.require(actor, planId);
      if (found.made != null) throw refusal("diag.preset.planIsWhole");
      Plan before = this.rebuild(found, actor).plan();
      for (Map.Entry<Integer, Choice> entry : choices.entrySet()) {
         Item item = before.item(entry.getKey());
         if (item == null) throw refusal("diag.import.noSuchItem", "item", entry.getKey());
         Choice choice = entry.getValue();
         if (choice == null || choice.action() == null) throw refusal("diag.import.badChoice", "item", item.id());
         if (!allowed(item.status(), choice.action())) throw refusal("diag.import.choiceNotAllowed", "item", item.id(), "status", item.status().name().toLowerCase(Locale.ROOT));
         if (choice.action() == Action.RENAME) this.checkRename(item, choice.name(), before);
      }
      // Validated as a whole first, so a refused choice leaves every earlier choice untouched.
      for (Map.Entry<Integer, Choice> entry : choices.entrySet()) {
         found.choices.put(entry.getKey(), entry.getValue());
      }
      found.ticket = null;
      return this.rebuild(found, actor).plan();
   }

   private static boolean allowed(Status status, Action action) {
      if (action == Action.SKIP) return true;
      return switch (status) {
         case NEW -> action == Action.IMPORT || action == Action.RENAME;
         case CONFLICT -> action == Action.REPLACE || action == Action.RENAME;
         case RESERVED, BADNAME -> action == Action.RENAME;
         default -> false;
      };
   }

   private void checkRename(Item item, String name, Plan plan) {
      if (name == null || !CommandValidator.isValidName(name) || name.length() > EditorBrowser.MAX_NAME_LENGTH) {
         throw refusal("diag.import.badName", "name", String.valueOf(name));
      }
      if (item.kind() == DraftTarget.Kind.COMMAND && CommandValidator.isReservedCommandName(name)) {
         throw refusal("diag.import.reservedName", "name", name);
      }
      if (this.catalog.get().nameTaken(item.kind(), name)) {
         throw refusal("diag.import.nameTaken", "name", name);
      }
      for (Item other : plan.items()) {
         if (other.id() != item.id() && other.accepted() && other.kind() == item.kind() && other.targetName().equalsIgnoreCase(name)) {
            throw refusal("diag.import.nameInPlan", "name", name);
         }
      }
   }

   // ---- building the plan ----------------------------------------------------------------------------

   /** Recomputes the whole plan from the incoming definitions, the choices and the files on disk right now. */
   private Built rebuild(Pending p, EditorActor actor) {
      DefinitionCatalog catalog = this.catalog.get();
      boolean canPrivileged = EditorPermission.canUsePrivileged(actor);
      Map<String, YamlDocument> existingDocs = new HashMap<>();
      Map<String, String> existingText = new HashMap<>();

      List<MutableItem> items = new ArrayList<>();
      for (Incoming in : p.incoming) {
         MutableItem item = new MutableItem(in);
         if (in.invalid() != null) {
            item.status = Status.INVALID;
            item.reasons.add(in.invalid());
         } else if (!CommandValidator.isValidName(in.name()) || in.name().length() > EditorBrowser.MAX_NAME_LENGTH) {
            item.status = Status.BADNAME;
            item.reasons.add(Text.of("diag.import.badName", "name", in.name()));
         } else if (in.reserved()) {
            item.status = Status.RESERVED;
            item.reasons.add(Text.of("diag.import.reservedName", "name", in.name()));
         } else {
            Optional<DefinitionEntry> existing = catalog.find(in.kind(), in.name());
            if (existing.isEmpty()) {
               item.status = Status.NEW;
            } else {
               item.entry = existing.get();
               item.status = this.sameAsStored(in, existing.get(), existingDocs, existingText) ? Status.IDENTICAL : Status.CONFLICT;
            }
            if (in.privileged() && !canPrivileged && item.status != Status.IDENTICAL) {
               item.status = Status.BLOCKED;
               item.reasons.add(Text.of("diag.import.privilegedBlocked", "permission", EditorPermission.PRIVILEGED));
            }
         }
         item.privileged = in.privileged();
         item.action = this.effectiveAction(item, p.choices.get(in.id()));
         item.target = item.action == Action.RENAME ? p.choices.get(in.id()).name() : in.name();
         item.accepted = item.action != Action.SKIP;
         if (p.made != null && !item.accepted && item.reasons.isEmpty()) item.reasons.add(Text.of("diag.import.nameTaken", "name", in.name()));
         items.add(item);
      }

      // Renames must still be free now (the catalog may have changed since the choice was made).
      Set<String> taken = new HashSet<>();
      for (MutableItem item : items) {
         if (!item.accepted) continue;
         String key = item.in.kind().name() + ":" + item.target.toLowerCase(Locale.ROOT);
         if (!taken.add(key)) item.errors.add(Text.of("diag.import.nameInPlan", "name", item.target));
         if (item.action == Action.RENAME && catalog.nameTaken(item.in.kind(), item.target)) item.errors.add(Text.of("diag.import.nameTaken", "name", item.target));
      }

      List<ManagedFileWriter.Change> changes = new ArrayList<>();
      List<FileChange> files = new ArrayList<>();
      Map<Path, DraftValidator.SourceChange> sources = new LinkedHashMap<>();
      List<Text> planWarnings = new ArrayList<>();
      Text block = null;

      // New and renamed definitions: one new file per kind, and another one whenever a file would grow past what can be read.
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         ZonedDateTime read = Instant.ofEpochMilli(p.created).atZone(this.clock.withZone(ZoneId.systemDefault()).getZone());
         String head = (p.made == null ? "# Imported on " : "# Made on ") + read.format(DateTimeFormatter.ISO_LOCAL_DATE)
            + (p.made == null ? " from " : " from the preset ") + p.label.replaceAll("[\\p{Cntrl}]", " ") + '\n' + kind.directory() + ":\n";
         StringBuilder text = new StringBuilder();
         int size = 0;
         List<MutableItem> fresh = new ArrayList<>();
         for (MutableItem item : items) {
            if (!item.accepted || item.in.kind() != kind || item.action != Action.IMPORT && item.action != Action.RENAME) continue;
            String body = item.in.body();
            if (item.action == Action.RENAME) {
               Optional<String> renamed = YamlSourcePatcher.renameKey(body, kind.directory(), item.in.name(), item.target);
               if (renamed.isEmpty()) {
                  item.errors.add(Text.of("diag.import.cannotRename", "name", item.in.name()));
                  continue;
               }
               body = renamed.get();
            }
            body = body.replace("\r\n", "\n");
            if (!body.endsWith("\n")) body += '\n';
            int bytes = body.getBytes(StandardCharsets.UTF_8).length;
            if (p.made == null && !fresh.isEmpty() && size + bytes > FileSize.MAX_BYTES) {
               this.addFresh(p, kind, read, head + text, fresh, changes, files, sources, planWarnings);
               fresh = new ArrayList<>();
               text.setLength(0);
            }
            if (fresh.isEmpty()) size = head.getBytes(StandardCharsets.UTF_8).length;
            text.append(body);
            size += bytes;
            fresh.add(item);
         }
         if (!fresh.isEmpty()) this.addFresh(p, kind, read, head + text, fresh, changes, files, sources, planWarnings);
      }

      // Replaced definitions: edit the file that holds the stored one, in place.
      Map<String, List<MutableItem>> byFile = new LinkedHashMap<>();
      for (MutableItem item : items) {
         if (item.accepted && item.action == Action.REPLACE && item.entry != null) {
            byFile.computeIfAbsent(item.entry.file(), ignored -> new ArrayList<>()).add(item);
         }
      }
      for (Map.Entry<String, List<MutableItem>> group : byFile.entrySet()) {
         String relative = group.getKey();
         DraftTarget.Kind kind = group.getValue().get(0).in.kind();
         Path path = this.dataDirectory.resolve(relative).normalize();
         String fingerprint;
         String text;
         try {
            if (!path.getParent().equals(this.dataDirectory.resolve(kind.directory())) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("not a managed file");
            fingerprint = ManagedFileWriter.fingerprint(path);
            text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
         } catch (IOException e) {
            for (MutableItem item : group.getValue()) item.errors.add(Text.of("diag.import.cannotReplaceInPlace", "name", item.in.name()));
            continue;
         }

         text = replaceAll(text, kind.directory(), group.getValue());
         int replaced = (int) group.getValue().stream().filter(item -> item.placed).count();
         for (MutableItem item : group.getValue()) {
            if (!item.placed) item.errors.add(Text.of("diag.import.cannotReplaceInPlace", "name", item.in.name()));
         }
         if (replaced == 0) continue;
         byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
         changes.add(new ManagedFileWriter.Change(path, bytes, fingerprint));
         files.add(new FileChange(relative, false, replaced));
         this.addSource(sources, path, kind, bytes, planWarnings);
      }

      // A changed open draft on a touched file blocks the plan, as it blocks a hot toggle.
      for (ManagedFileWriter.Change change : changes) {
         if (change.expectedFingerprint() == null) continue;
         DraftValidator.SourceChange source = sources.get(change.path());
         if (source != null && this.sessions.findBySource(source.kind(), source.sourceName()).filter(DraftSession::changed).isPresent()) {
            block = Text.of("diag.import.draftOpen", "file", source.sourceName());
         }
      }

      for (ManagedFileWriter.Change change : changes) {
         if (change.bytes().length > FileSize.MAX_BYTES) {
            block = Text.of("diag.import.resultTooLarge", "file", change.path().getParent().getFileName() + "/" + change.path().getFileName(), "limit", FileSize.MAX_MB);
         }
      }

      // Validate the whole result together and attach each row to the item it is about.
      List<EditorFeedback> unattributedErrors = new ArrayList<>();
      List<EditorFeedback> warningRows = new ArrayList<>();
      if (!sources.isEmpty()) {
         DraftValidator.Result result;
         try {
            result = DraftValidator.validateAll(this.context.get(), new ArrayList<>(sources.values()));
         } catch (RuntimeException e) {
            Problems problems = new Problems();
            problems.error("import", Text.of("diag.import.validationFailed", "message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            result = new DraftValidator.Result(problems, EditorFeedback.from(problems));
         }
         for (EditorFeedback row : result.feedback()) {
            MutableItem owner = null;
            if (row.definition() != null) {
               for (MutableItem item : items) {
                  if (item.accepted && item.target.equalsIgnoreCase(row.definition())) {
                     owner = item;
                     break;
                  }
               }
            }
            if (owner != null) {
               owner.problems.add(row);
            } else if (row.isError()) {
               unattributedErrors.add(row);
            } else {
               warningRows.add(row);
            }
         }
      }

      boolean hasErrors = !unattributedErrors.isEmpty();
      int imported = 0, replacedCount = 0, skipped = 0, privileged = 0, invalid = 0, warnings = warningRows.size();
      List<Item> out = new ArrayList<>();
      for (MutableItem item : items) {
         Item built = item.freeze();
         out.add(built);
         if (built.status() == Status.INVALID || built.status() == Status.RESERVED || built.status() == Status.BADNAME) invalid++;
         if (!built.accepted()) {
            skipped++;
            if (p.made != null) hasErrors = true;
            continue;
         }
         if (built.privileged()) privileged++;
         if (built.hasErrors()) hasErrors = true;
         warnings += (int) built.problems().stream().filter(row -> !row.isError()).count();
         if (built.action() == Action.REPLACE) replacedCount++;
         else imported++;
      }

      boolean accepted = imported + replacedCount > 0;
      boolean canReview = accepted && !hasErrors && block == null && !changes.isEmpty();
      String hash = canReview ? this.hash(changes) : null;
      Plan plan = new Plan(p.id, List.copyOf(out), List.copyOf(p.fileNotes), List.copyOf(planWarnings), List.copyOf(files),
         new Counts(imported, replacedCount, skipped, privileged, warnings, invalid), privileged > 0, hasErrors,
         List.copyOf(unattributedErrors), List.copyOf(warningRows), block, canReview, hash);
      return new Built(plan, List.copyOf(changes), sources);
   }

   /**
    * The text with every item's definition in place of the stored one; {@code placed} says which could be. All at once, as
    * each try reads the whole file: only when that fails are they tried in halves, down to the one that cannot be placed.
    */
   private static String replaceAll(String text, String wrapper, List<MutableItem> items) {
      Map<String, String> bodies = new LinkedHashMap<>();
      for (MutableItem item : items) bodies.put(item.in.name(), item.in.body());
      Optional<String> all = YamlSourcePatcher.replaceDefinitions(text, wrapper, bodies);
      if (all.isPresent()) {
         for (MutableItem item : items) item.placed = true;
         return all.get();
      }
      if (items.size() == 1) return text;
      int half = items.size() / 2;
      return replaceAll(replaceAll(text, wrapper, items.subList(0, half)), wrapper, items.subList(half, items.size()));
   }

   private static final class MutableItem {
      final Incoming in;
      Status status;
      Action action = Action.SKIP;
      String target;
      boolean accepted;
      boolean privileged;
      boolean placed;
      DefinitionEntry entry;
      final List<Text> reasons = new ArrayList<>();
      final List<Text> errors = new ArrayList<>();
      final List<EditorFeedback> problems = new ArrayList<>();

      MutableItem(Incoming in) {
         this.in = in;
      }

      Item freeze() {
         String type = null, command = null;
         Integer actions = null;
         Section section = this.in.section();
         if (section != null) {
            try {
               boolean isCommand = this.in.kind() == DraftTarget.Kind.COMMAND;
               type = isCommand ? DefinitionCatalog.commandType(section) : DefinitionCatalog.triggerEvents(section);
               command = isCommand && section.get("command") != null ? String.valueOf(section.get("command")) : null;
               actions = section.get("actions") instanceof List<?> list ? list.size() : null;
            } catch (RuntimeException e) {
               type = null;
            }
         }
         return new Item(this.in.id(), this.in.kind(), this.in.name(), this.in.source(), this.status, this.action, this.target,
            this.privileged, this.accepted, List.copyOf(this.reasons), List.copyOf(this.errors), List.copyOf(this.problems), type, command, actions);
      }
   }

   /** The admin's choice if the item allows it, otherwise the safe default: import what is new, skip everything else. */
   private Action effectiveAction(MutableItem item, Choice choice) {
      Action wanted = choice == null || choice.action() == null ? null : choice.action();
      if (wanted != null && !allowed(item.status, wanted)) wanted = null;
      if (wanted == Action.RENAME && (choice.name() == null || choice.name().isBlank())) wanted = null;
      if (wanted != null) return wanted;
      return item.status == Status.NEW ? Action.IMPORT : Action.SKIP;
   }

   private boolean sameAsStored(Incoming in, DefinitionEntry entry, Map<String, YamlDocument> docs, Map<String, String> texts) {
      try {
         Path path = this.dataDirectory.resolve(entry.file()).normalize();
         YamlDocument doc = docs.get(entry.file());
         if (doc == null) {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return false;
            doc = DraftDocuments.load(Files.readAllBytes(path));
            docs.put(entry.file(), doc);
         }
         Section stored = DraftRoutes.section(doc, in.kind(), entry.name());
         return stored != null && in.section().getStringRouteMappedValues(true).equals(stored.getStringRouteMappedValues(true));
      } catch (Exception e) {
         return false;
      }
   }

   /** Whether a file of this name exists in any letter case, with either YAML ending: only one of them could be told apart. */
   static boolean fileTaken(Path path) {
      String stem = path.getFileName().toString().replaceFirst("(?i)\\.ya?ml$", "");
      try (java.util.stream.Stream<Path> listing = Files.list(path.getParent())) {
         return listing.anyMatch(file -> file.getFileName().toString().equalsIgnoreCase(stem + ".yml") || file.getFileName().toString().equalsIgnoreCase(stem + ".yaml"));
      } catch (IOException noFolder) {
         return false;
      }
   }

   private Path freshFile(DraftTarget.Kind kind, ZonedDateTime read, List<ManagedFileWriter.Change> planned) {
      Path directory = this.dataDirectory.resolve(kind.directory());
      String stamp = read.format(FILE_STAMP);
      for (int n = 1; n < 1000; n++) {
         String name = "_imported-" + stamp + (n == 1 ? "" : "-" + n) + ".yml";
         Path candidate = directory.resolve(name);
         boolean clash = Files.exists(candidate, LinkOption.NOFOLLOW_LINKS) || planned.stream().anyMatch(change -> change.path().equals(candidate));
         if (!clash) return candidate;
      }
      return directory.resolve("_imported-" + stamp + "-" + UUID.randomUUID().toString().substring(0, 8) + ".yml");
   }

   /** Plans one new file. A preset's file has the name it was given; an upload's is named after the time it was read. */
   private void addFresh(
      Pending p, DraftTarget.Kind kind, ZonedDateTime read, String text, List<MutableItem> items, List<ManagedFileWriter.Change> changes,
      List<FileChange> files, Map<Path, DraftValidator.SourceChange> sources, List<Text> notes
   ) {
      Path path = p.made == null ? this.freshFile(kind, read, changes) : this.dataDirectory.resolve(kind.directory()).resolve(p.made.fileName() + ".yml");
      if (p.made != null && fileTaken(path)) {
         for (MutableItem item : items) item.errors.add(Text.of("diag.preset.clash.file", "file", kind.directory() + "/" + path.getFileName()));
      }
      byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
      changes.add(new ManagedFileWriter.Change(path, bytes, null));
      files.add(new FileChange(kind.directory() + "/" + path.getFileName(), true, items.size()));
      this.addSource(sources, path, kind, bytes, notes);
   }

   private void addSource(Map<Path, DraftValidator.SourceChange> sources, Path path, DraftTarget.Kind kind, byte[] bytes, List<Text> notes) {
      try {
         sources.put(path, new DraftValidator.SourceChange(kind, kind.directory() + "/" + path.getFileName(), DraftDocuments.load(bytes)));
      } catch (Exception e) {
         notes.add(Text.of("diag.import.validationFailed", "message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
      }
   }

   private String hash(List<ManagedFileWriter.Change> changes) {
      List<ManagedFileWriter.Change> sorted = new ArrayList<>(changes);
      sorted.sort(Comparator.comparing(change -> change.path().toString()));
      StringBuilder all = new StringBuilder();
      for (ManagedFileWriter.Change change : sorted) {
         all.append(change.path().getFileName()).append('|').append(change.expectedFingerprint() == null ? "-" : change.expectedFingerprint())
            .append('|').append(ManagedFileWriter.sha256(change.bytes())).append('\n');
      }
      return ManagedFileWriter.sha256(all.toString().getBytes(StandardCharsets.UTF_8));
   }

   // ---- diff for one replacement ---------------------------------------------------------------------

   /** A bounded line diff of what a replacement would change, or empty when the item is not a replaceable conflict. */
   public synchronized Optional<List<DiffLine>> diff(EditorActor actor, String planId, int itemId) {
      Pending found = this.require(actor, planId);
      for (Incoming in : found.incoming) {
         if (in.id() != itemId || in.body() == null) continue;
         Optional<DefinitionEntry> entry = this.catalog.get().find(in.kind(), in.name());
         if (entry.isEmpty()) return Optional.empty();
         try {
            Path path = this.dataDirectory.resolve(entry.get().file()).normalize();
            String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            Optional<String> stored = YamlSourcePatcher.extractDefinition(text, in.kind().directory(), entry.get().name());
            if (stored.isEmpty()) return Optional.empty();
            return Optional.of(diffLines(lines(stored.get()), lines(in.body())));
         } catch (IOException e) {
            return Optional.empty();
         }
      }
      return Optional.empty();
   }

   private static List<String> lines(String text) {
      return List.of(text.replace("\r\n", "\n").split("\n", -1));
   }

   /** What a replacement changes, at most {@link #MAX_DIFF_LINES} lines. Of texts too different to compare, their first lines. */
   static List<DiffLine> diffLines(List<String> before, List<String> after) {
      int most = (int) Math.sqrt(LineDiff.MAX_CELLS);
      return LineDiff.rows(before, after)
         .orElseGet(() -> LineDiff.rows(before.subList(0, Math.min(before.size(), most)), after.subList(0, Math.min(after.size(), most))).orElse(List.of()))
         .stream().filter(row -> row.op() != ' ').limit(MAX_DIFF_LINES).map(row -> new DiffLine(row.op(), row.text())).toList();
   }

   // ---- review, confirm, apply -----------------------------------------------------------------------

   public sealed interface TicketResult permits Issued, Refused {
   }

   public record Issued(Ticket ticket, Plan plan) implements TicketResult {
   }

   public record Refused(int status, Text text) implements TicketResult {
   }

   /** Stage one: the plan must currently be applicable. Issues a review token bound to this exact plan. */
   public synchronized TicketResult review(EditorActor actor, String planId) {
      requireEdit(actor);
      Pending found = this.find(actor);
      if (found == null || !found.id.equals(planId)) return new Refused(404, Text.of("diag.import.noPlan"));
      Built built = this.rebuild(found, actor);
      Plan plan = built.plan();
      if (!plan.canReview()) return new Refused(409, plan.block() != null ? plan.block() : Text.of("diag.import.notReady"));
      if (plan.privileged() && !EditorPermission.canUsePrivileged(actor)) return new Refused(403, Text.of("diag.import.privilegedBlocked", "permission", EditorPermission.PRIVILEGED));
      Ticket ticket = new Ticket(newToken(), actor.id(), found.id, plan.hash(), Stage.REVIEW, this.now() + TOKEN_TTL_MILLIS);
      found.ticket = ticket;
      return new Issued(ticket, plan);
   }

   /** Stage two: the review token is spent; only the returned confirm token can write. */
   public synchronized TicketResult advance(EditorActor actor, String planId, String token) {
      requireEdit(actor);
      Pending found = this.find(actor);
      Text problem = this.check(found, actor, planId, token, Stage.REVIEW);
      if (problem != null) return new Refused(409, problem);
      Ticket next = new Ticket(newToken(), actor.id(), found.id, found.ticket.hash(), Stage.CONFIRM, this.now() + TOKEN_TTL_MILLIS);
      found.ticket = next;
      return new Issued(next, null);
   }

   /**
    * Consumes a confirm token and writes. {@code fromBrowser} refuses a plan with privileged content: those are applied
    * only from the console or chat. The token is spent whether or not the write succeeds.
    */
   public synchronized ApplyResult apply(EditorActor actor, String planId, String token, boolean fromBrowser) {
      requireEdit(actor);
      Pending found = this.find(actor);
      Text problem = this.check(found, actor, planId, token, Stage.CONFIRM);
      if (problem != null) return ApplyResult.refused(409, problem);
      Ticket ticket = found.ticket;
      found.ticket = null;

      Built built = this.rebuild(found, actor);
      Plan plan = built.plan();
      if (plan.privileged() && !EditorPermission.canUsePrivileged(actor)) return ApplyResult.refused(403, Text.of("diag.import.privilegedBlocked", "permission", EditorPermission.PRIVILEGED));
      if (fromBrowser && plan.privileged()) return ApplyResult.refused(409, Text.of("diag.import.needsConsole"));
      if (!plan.canReview() || plan.hash() == null || !plan.hash().equals(ticket.hash())) {
         return ApplyResult.refused(409, Text.of("diag.import.changedSinceReview"));
      }

      ManagedFileWriter.BatchOutcome outcome = this.writer.applyBatch(built.changes(), changes -> {
         List<DraftValidator.SourceChange> list = new ArrayList<>();
         Problems problems = new Problems();
         for (ManagedFileWriter.Change change : changes) {
            DraftValidator.SourceChange source = built.sources().get(change.path());
            if (source == null) {
               problems.error(change.path().getFileName().toString(), Text.of("diag.import.validationFailed", "message", "unreadable"));
               continue;
            }
            list.add(source);
         }
         if (problems.hasErrors()) return problems;
         return DraftValidator.validateAll(this.context.get(), list).problems();
      });

      if (!outcome.applied()) {
         int status = outcome.problems() != null && outcome.problems().hasErrors() ? 422 : 500;
         return ApplyResult.refused(status, outcome.errorText() == null ? Text.of("diag.import.applyFailed") : outcome.errorText());
      }

      List<String> created = new ArrayList<>();
      Text warning = null;
      for (Path path : outcome.created()) {
         String name = path.getFileName().toString();
         DraftTarget.Kind kind = path.getParent().getFileName().toString().equals("triggers") ? DraftTarget.Kind.TRIGGER : DraftTarget.Kind.COMMAND;
         created.add(kind.directory() + "/" + name);
         try {
            this.registry.markEditor(kind, name);
         } catch (Exception e) {
            warning = Text.of("diag.import.provenanceWarning");
         }
      }
      List<String> replaced = new ArrayList<>();
      Map<String, String> backups = new LinkedHashMap<>();
      for (Map.Entry<Path, String> backup : outcome.backups().entrySet()) {
         String relative = backup.getKey().getParent().getFileName() + "/" + backup.getKey().getFileName();
         replaced.add(relative);
         if (backup.getValue() != null) backups.put(relative, backup.getValue());
      }
      this.pending.remove(actor.id());
      return new ApplyResult(true, 200, Text.of("diag.import.applied", "created", created.size(), "replaced", replaced.size()), created, replaced, backups, warning);
   }

   /**
    * The console/chat path for a privileged plan: runs review, confirm and apply in one call for the initiating actor, but
    * only if the plan is still exactly the one whose hash the browser showed.
    */
   public synchronized ApplyResult applyReviewed(EditorActor initiating, String planId, String expectedHash) {
      TicketResult first = this.review(initiating, planId);
      if (first instanceof Refused refused) return ApplyResult.refused(refused.status(), refused.text());
      Issued reviewed = (Issued) first;
      if (expectedHash == null || !expectedHash.equals(reviewed.plan().hash())) {
         this.pending.computeIfPresent(initiating.id(), (id, p) -> {
            p.ticket = null;
            return p;
         });
         return ApplyResult.refused(409, Text.of("diag.import.changedSinceReview"));
      }
      TicketResult second = this.advance(initiating, planId, reviewed.ticket().token());
      if (second instanceof Refused refused) return ApplyResult.refused(refused.status(), refused.text());
      return this.apply(initiating, planId, ((Issued) second).ticket().token(), false);
   }

   private Text check(Pending found, EditorActor actor, String planId, String token, Stage stage) {
      if (found == null || planId == null || !found.id.equals(planId) || found.ticket == null) return Text.of("diag.import.noPending");
      Ticket current = found.ticket;
      if (token == null || !token.equals(current.token())) return Text.of("diag.import.staleToken");
      if (!current.actor().equals(actor.id())) {
         this.pending.remove(actor.id());
         return Text.of("diag.import.otherAdmin");
      }
      if (this.now() >= current.expiresAt()) {
         found.ticket = null;
         return Text.of("diag.import.expired");
      }
      if (current.stage() != stage) return Text.of(stage == Stage.CONFIRM ? "diag.import.wrongStageReview" : "diag.import.wrongStageReviewed");
      return null;
   }

   // ---- small helpers --------------------------------------------------------------------------------

   private long now() {
      return this.clock.millis();
   }

   private String newToken() {
      byte[] bytes = new byte[16];
      this.random.nextBytes(bytes);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
   }

   private String newId() {
      byte[] bytes = new byte[16];
      this.random.nextBytes(bytes);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
   }

   private static void requireEdit(EditorActor actor) {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(Text.of("diag.import.noPermission", "edit", EditorPermission.EDIT));
      }
   }

   private static Text.Refusal refusal(String key, Object... params) {
      return new Text.Refusal(Text.of(key, params));
   }
}
