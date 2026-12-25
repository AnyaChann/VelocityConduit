package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.util.CommandValidator;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M38b: the presets a person can start from: the ones in the plugin and the server's own in {@code presets/}. Weditor and
 * the Chat/console command share this class.
 *
 * <p>Using a preset fills its answers in ({@link PresetFile#fill}) and hands the result to {@link ImportService} as a plan,
 * so it is validated, confirmed and written like any import. This class itself writes only inside {@code presets/}, and
 * keeps a backup of whatever it replaces or deletes there. That folder is never loaded as definitions.
 */
public final class PresetService {
   public static final String FOLDER = "presets";
   public static final int MAX_OWN = 100;
   private static final Pattern OWN_FILE = Pattern.compile("([A-Za-z0-9_-]{1,64})\\.(?i:yml|yaml)");
   /** Names Windows keeps for devices, with any ending. */
   private static final Pattern DEVICE = Pattern.compile("con|prn|aux|nul|com\\d|lpt\\d");

   /** An integration a preset uses: {@code present} says whether it is active on this proxy. */
   public record Need(String id, String label, boolean present) {
   }

   /** One preset as the lists show it. {@code broken} is set, and {@code file} null, for an own file that cannot be read. */
   public record Preset(String id, boolean own, String group, PresetFile file, String base, List<Need> needs, boolean privileged, Text broken) {
      public String name() {
         return this.file == null ? this.id : this.file.name();
      }

      /** The name offered for what these answers make; {@code base} is the one for its own answers. */
      public String base(Map<String, String> answers) {
         return PresetService.base(this.id, this.file, answers);
      }
   }

   /** What a person chose: a preset, a name for what it makes, the answers and whether it starts switched on. */
   public record Use(Preset preset, String name, Map<String, String> answers, boolean enabled) {
   }

   /** What stands in the way: the name (with a free one to offer, or null) and each wrong answer, by question. */
   public record Problems(Text name, String free, Map<String, Text> answers) {
      public boolean none() {
         return this.name == null && this.answers.isEmpty();
      }
   }

   /** What a use would make. {@code plan} is null while something stands in the way. */
   public record Result(Problems problems, String fileName, List<PresetFile.Filled> definitions, Map<DraftTarget.Kind, String> yaml, ImportService.Plan plan) {
   }

   private final Path directory;
   private final Path dataDirectory;
   private final Supplier<DraftValidator.Context> context;
   private final ManagedFileWriter writer;
   private final Supplier<ImportService> imports;
   private final Function<String, Optional<IntegrationReport>> integrations;
   private final BiFunction<Integer, Map<String, Object>, EditorBrowser.ActionRow> actionRow;
   private volatile List<Preset> bundled;

   PresetService(
      Path dataDirectory, Supplier<DraftValidator.Context> context, ManagedFileWriter writer, Supplier<ImportService> imports,
      Function<String, Optional<IntegrationReport>> integrations, BiFunction<Integer, Map<String, Object>, EditorBrowser.ActionRow> actionRow
   ) {
      this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
      this.directory = this.dataDirectory.resolve(FOLDER);
      this.context = context;
      this.writer = writer;
      this.imports = imports;
      this.integrations = integrations;
      this.actionRow = actionRow;
   }

   // ---- lists ----------------------------------------------------------------------------------------

   /** The server's own presets by name, then the bundled ones by group, in the reader's language. */
   public List<Preset> list(String language) {
      List<Preset> out = new ArrayList<>(this.own());
      for (Preset preset : this.bundled()) out.add(this.spoken(preset, language));
      return out;
   }

   /** One preset; an own one wins over a bundled one with the same id. */
   public Preset find(String id, Boolean own, String language) {
      if (id != null && !Boolean.FALSE.equals(own)) {
         for (Preset preset : this.own()) {
            if (preset.id().equalsIgnoreCase(id)) return preset;
         }
      }
      if (id != null && !Boolean.TRUE.equals(own)) {
         for (Preset preset : this.bundled()) {
            if (preset.id().equalsIgnoreCase(id)) return this.spoken(preset, language);
         }
      }
      throw refusal("diag.preset.unknown", "id", String.valueOf(id));
   }

   /** A preset that is not stored anywhere: an upload the person wants to use at once. */
   public Preset uploaded(byte[] bytes) {
      PresetFile file = PresetFile.read(bytes, "upload");
      return this.preset(fileId(file.name()), true, "", file);
   }

   private List<Preset> bundled() {
      List<Preset> known = this.bundled;
      if (known != null) return known.stream().map(preset -> new Preset(preset.id(), false, preset.group(), preset.file(), preset.base(), this.needs(preset.file()), preset.privileged(), null)).toList();
      List<Preset> read = new ArrayList<>();
      try {
         for (Map.Entry<String, Object> group : PresetFile.plain(DraftDocuments.load(resource("index.yml"))).entrySet()) {
            for (Object id : (List<?>) group.getValue()) {
               PresetFile file = PresetFile.read(resource(id + ".yml"), id + ".yml");
               read.add(this.preset(String.valueOf(id), false, group.getKey(), file));
            }
         }
      } catch (Exception e) {
         // The files are in the JAR and M38bPresetCheck reads each of them, so this is a broken build.
         throw new IllegalStateException("bundled presets", e);
      }
      this.bundled = List.copyOf(read);
      return this.bundled;
   }

   private static byte[] resource(String name) throws IOException {
      try (InputStream in = PresetService.class.getResourceAsStream("/" + FOLDER + "/" + name)) {
         if (in == null) throw new IOException("missing resource " + FOLDER + "/" + name);
         return in.readAllBytes();
      }
   }

   private List<Preset> own() {
      List<Preset> out = new ArrayList<>();
      for (Path path : this.ownFiles()) {
         String id = path.getFileName().toString().replaceFirst("\\.[^.]+$", "");
         try {
            if (Files.size(path) > PresetFile.MAX_BYTES) throw refusal("diag.preset.tooLarge", "limit", PresetFile.MAX_BYTES / 1024);
            out.add(this.preset(id, true, "", PresetFile.read(Files.readAllBytes(path), path.getFileName().toString())));
         } catch (Text.Refusal refusal) {
            out.add(new Preset(id, true, "", null, "", List.of(), false, refusal.text()));
         } catch (IOException e) {
            out.add(new Preset(id, true, "", null, "", List.of(), false, Text.of("diag.export.unreadableFile", "file", FOLDER + "/" + path.getFileName())));
         }
      }
      out.sort(Comparator.comparing((Preset preset) -> fold(preset.name())).thenComparing(Preset::id));
      return out;
   }

   private List<Path> ownFiles() {
      if (!Files.isDirectory(this.directory, LinkOption.NOFOLLOW_LINKS)) return List.of();
      Set<String> seen = new HashSet<>();
      try (Stream<Path> listing = Files.list(this.directory)) {
         return listing.filter(path -> OWN_FILE.matcher(path.getFileName().toString()).matches() && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)))
            .filter(path -> seen.add(path.getFileName().toString().replaceFirst("\\.[^.]+$", "").toLowerCase(Locale.ROOT)))
            .limit(MAX_OWN).toList();
      } catch (IOException e) {
         return List.of();
      }
   }

   private Path ownFile(String id) {
      for (Path path : this.ownFiles()) {
         if (path.getFileName().toString().replaceFirst("\\.[^.]+$", "").equalsIgnoreCase(id)) return path;
      }
      throw refusal("diag.preset.unknown", "id", String.valueOf(id));
   }

   private Preset preset(String id, boolean own, String group, PresetFile file) {
      String base = base(id, file, Map.of());
      return new Preset(id, own, group, file, base, this.needs(file), privileged(file, base), null);
   }

   private static String base(String id, PresetFile file, Map<String, String> answers) {
      String base = file.base(file.answers(answers));
      return !base.isEmpty() ? base : file.parts().size() == 1 ? file.parts().get(0).part() : id;
   }

   private List<Need> needs(PresetFile file) {
      List<Need> out = new ArrayList<>();
      for (String id : file.needs()) {
         Optional<IntegrationReport> report = this.integrations.apply(id);
         out.add(new Need(id, report.map(IntegrationReport::displayName).orElse(id), report.map(IntegrationReport::active).orElse(false)));
      }
      return List.copyOf(out);
   }

   /** Whether what it makes with its default answers holds a console or backend action. */
   private static boolean privileged(PresetFile file, String name) {
      List<PresetFile.Filled> filled = file.fill(file.answers(Map.of()), name);
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         String yaml = PresetFile.yaml(kind, filled, true);
         try {
            if (!yaml.isEmpty() && DraftInspector.hasPrivilegedActions(DraftDocuments.load(yaml))) return true;
         } catch (Exception e) {
            return true;
         }
      }
      return false;
   }

   // ---- the bundled presets' language ----------------------------------------------------------------

   /**
    * A bundled preset in {@code language}. Its file is plain English and complete; the language files hold its words under
    * {@code preset.<id>.}, and the texts players see under {@code t1}, {@code t2}…, found by their English.
    */
   private Preset spoken(Preset preset, String language) {
      String key = "preset." + preset.id() + ".";
      Map<String, String> texts = new HashMap<>();
      for (int n = 1; ; n++) {
         String english = word(LanguageCatalog.DEFAULT_LANGUAGE, key + "t" + n, null);
         if (english == null) break;
         texts.put(english, word(language, key + "t" + n, english));
      }
      PresetFile file = preset.file();
      List<PresetFile.Input> inputs = new ArrayList<>();
      for (PresetFile.Input input : file.inputs()) {
         String own = key + input.id() + ".";
         List<PresetFile.Option> options = new ArrayList<>();
         for (PresetFile.Option option : input.options()) options.add(new PresetFile.Option(option.value(), word(language, own + option.value(), option.label())));
         inputs.add(new PresetFile.Input(input.id(), input.type(), word(language, own + "label", input.label()), word(language, own + "help", input.help()),
            word(language, own + "default", input.fallback()), List.copyOf(options)));
      }
      List<PresetFile.Part> parts = new ArrayList<>();
      for (PresetFile.Part part : file.parts()) parts.add(new PresetFile.Part(part.kind(), part.part(), PresetFile.map((Map<?, ?>) speak(part.body(), texts))));
      PresetFile spoken = new PresetFile(word(language, key + "name", file.name()), word(language, key + "description", file.description()), file.rawBase(), inputs, file.needs(), parts);
      return new Preset(preset.id(), false, preset.group(), spoken, preset.base(), preset.needs(), preset.privileged(), null);
   }

   private static String word(String language, String key, String otherwise) {
      String found = Messages.format(language, key);
      return found.equals(key) ? otherwise : found;
   }

   private static Object speak(Object value, Map<String, String> texts) {
      if (value instanceof Map<?, ?> nested) {
         Map<String, Object> out = new LinkedHashMap<>();
         nested.forEach((key, item) -> out.put(String.valueOf(key), speak(item, texts)));
         return out;
      }
      if (value instanceof List<?> list) return list.stream().map(item -> speak(item, texts)).toList();
      return value instanceof String text ? texts.getOrDefault(text, text) : value;
   }

   // ---- using one ------------------------------------------------------------------------------------

   /** Every name in use, in lower case, with what uses it. */
   private record Used(Map<String, Text> commands, Map<String, Text> triggers) {
   }

   private Used used() {
      Map<String, Text> commands = new HashMap<>();
      Map<String, Text> triggers = new HashMap<>();
      DraftValidator.Context now = this.context.get();
      for (ConfigManager.Source source : now.triggerSources()) {
         for (String name : names(source)) triggers.putIfAbsent(name.toLowerCase(Locale.ROOT), Text.of("diag.preset.clash.definition", "name", name, "file", source.file()));
      }
      for (ConfigManager.Source source : now.commandSources()) {
         for (String name : names(source)) commands.putIfAbsent(name.toLowerCase(Locale.ROOT), Text.of("diag.preset.clash.definition", "name", name, "file", source.file()));
      }
      // After every definition's own name, so that the message names the closest reason.
      for (ConfigManager.Source source : now.commandSources()) {
         for (String name : names(source)) {
            Map<String, Object> body = PresetFile.plain(source.definitions().getSection(name));
            String word = typedWord(body);
            if (!word.isEmpty()) commands.putIfAbsent(word.toLowerCase(Locale.ROOT), Text.of("diag.preset.clash.word", "name", word, "owner", name));
            for (String alias : aliases(body)) commands.putIfAbsent(alias.toLowerCase(Locale.ROOT), Text.of("diag.preset.clash.alias", "name", alias, "owner", name));
         }
      }
      return new Used(commands, triggers);
   }

   private static List<String> names(ConfigManager.Source source) {
      Section root = source.definitions();
      if (root == null) return List.of();
      return root.getRoutesAsStrings(false).stream().filter(root::isSection).toList();
   }

   /** The first word of what players type for a command, without its slash. */
   private static String typedWord(Map<String, Object> body) {
      return body.get("command") instanceof String typed ? typed.strip().replaceFirst("^/", "").replaceFirst("[\\s\\[<].*$", "") : "";
   }

   static List<String> aliases(Map<String, Object> body) {
      List<String> out = new ArrayList<>();
      Object raw = body.get("aliases");
      for (Object item : raw instanceof List<?> list ? list : raw == null ? List.of() : List.of(raw)) {
         for (String alias : String.valueOf(item).split("[\\s,]+")) {
            if (!alias.isBlank()) out.add(alias.replaceFirst("^/", ""));
         }
      }
      return out;
   }

   private Text clash(PresetFile file, String name, Used used) {
      if (name.isEmpty()) return Text.of("diag.preset.answer.required");
      if (!CommandValidator.isValidName(name)) return Text.of("diag.preset.badName");
      Set<DraftTarget.Kind> kinds = new java.util.LinkedHashSet<>();
      for (PresetFile.Part part : file.parts()) {
         kinds.add(part.kind());
         String target = file.nameOf(part, name);
         if (target.length() > EditorBrowser.MAX_NAME_LENGTH) return Text.of("diag.preset.nameTooLong", "name", target, "limit", EditorBrowser.MAX_NAME_LENGTH);
         boolean command = part.kind() == DraftTarget.Kind.COMMAND;
         if (command && CommandValidator.isReservedCommandName(target)) return Text.of("diag.preset.clash.reserved", "name", target);
         Text taken = (command ? used.commands() : used.triggers()).get(target.toLowerCase(Locale.ROOT));
         if (taken != null) return taken;
         if (command) {
            for (String alias : aliases(part.body())) {
               Text other = used.commands().get(alias.toLowerCase(Locale.ROOT));
               if (other != null) return other;
            }
         }
      }
      for (DraftTarget.Kind kind : kinds) {
         Path path = this.dataDirectory.resolve(kind.directory()).resolve(name + ".yml");
         if (ImportService.fileTaken(path)) return Text.of("diag.preset.clash.file", "file", kind.directory() + "/" + name + ".yml");
      }
      return null;
   }

   /** The name to offer for what these answers make, a free one; null when there is none. */
   public String freeName(Preset preset, Map<String, String> answers) {
      return this.freeName(preset.file(), preset.base(answers), this.used());
   }

   /** {@code name} when nothing uses it, else the first of {@code name-2}, {@code name-3}… that is free; null when none is. */
   private String freeName(PresetFile file, String name, Used used) {
      if (!CommandValidator.isValidName(name)) return null;
      if (this.clash(file, name, used) == null) return name;
      String stem = name.replaceFirst("-\\d+$", "");
      for (int n = 2; n < 1000; n++) {
         if (this.clash(file, stem + "-" + n, used) == null) return stem + "-" + n;
      }
      return null;
   }

   public Problems check(Use use) {
      PresetFile file = readable(use.preset());
      Used used = this.used();
      Text name = this.clash(file, use.name(), used);
      Map<String, Text> answers = new LinkedHashMap<>();
      Map<String, String> given = file.answers(use.answers());
      for (PresetFile.Input input : file.inputs()) {
         Text wrong = PresetFile.problem(input, given.get(input.id()));
         if (wrong != null) answers.put(input.id(), wrong);
      }
      return new Problems(name, name == null ? null : this.freeName(file, use.name(), used), answers);
   }

   /** What it would make, without holding a plan. A name that cannot be written falls back to the preset's own. */
   public Result preview(EditorActor actor, Use use) {
      return this.result(actor, use, false);
   }

   /** Makes the plan and holds it for the actor: {@link ImportService#review} and {@code apply} take it from there. */
   public Result plan(EditorActor actor, Use use) {
      return this.result(actor, use, true);
   }

   private Result result(EditorActor actor, Use use, boolean hold) {
      requireEdit(actor);
      PresetFile file = readable(use.preset());
      Problems problems = this.check(use);
      String name = CommandValidator.isValidName(use.name()) ? use.name() : use.preset().base(use.answers());
      List<PresetFile.Filled> filled = file.fill(file.answers(use.answers()), name);
      Map<DraftTarget.Kind, String> yaml = new EnumMap<>(DraftTarget.Kind.class);
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         String text = PresetFile.yaml(kind, filled, use.enabled());
         if (!text.isEmpty()) yaml.put(kind, text);
      }
      ImportService.Plan plan = null;
      if (problems.none()) {
         ImportService.Made made = new ImportService.Made(name, use.preset().name(), yaml);
         plan = hold ? this.imports.get().create(actor, made) : this.imports.get().preview(actor, made);
      }
      return new Result(problems, name, filled, yaml, plan);
   }

   private static PresetFile readable(Preset preset) {
      if (preset.file() == null) throw new Text.Refusal(preset.broken());
      return preset.file();
   }

   /** What a trigger waits for besides its event: how often and at what time. The editors word its conditions themselves. */
   public static List<String> details(PresetFile.Filled definition) {
      List<String> out = new ArrayList<>();
      for (String key : List.of("every", "at")) {
         if (definition.body().get(key) != null) out.add(String.valueOf(definition.body().get(key)));
      }
      return out;
   }

   /** What a filled definition does, as rows the editors draw: its action list, or the one thing a typed command does. */
   public List<EditorBrowser.ActionRow> rows(PresetFile.Filled definition) {
      Map<String, Object> body = definition.body();
      List<Map<String, Object>> actions = new ArrayList<>();
      if (body.get("actions") instanceof List<?> list) {
         for (Object item : list) if (item instanceof Map<?, ?> action) actions.add(PresetFile.map(action));
      } else if (body.get("to-run") instanceof Map<?, ?> steps) {
         for (Object step : steps.values()) {
            actions.add(new LinkedHashMap<>(Map.of("type", "console_command", "command", String.valueOf(step instanceof Map<?, ?> row ? row.get("command") : step))));
         }
      } else {
         String type = String.valueOf(body.get("type"));
         if (body.get("message") != null) actions.add(new LinkedHashMap<>(Map.of("type", type.equals("broadcast") ? "broadcast" : "message", "message", body.get("message"))));
         if (body.get("sound") != null) actions.add(new LinkedHashMap<>(Map.of("type", "sound", "sound", body.get("sound"))));
         if (body.get("server") != null) actions.add(new LinkedHashMap<>(Map.of("type", "connect", "server", body.get("server"))));
      }
      List<EditorBrowser.ActionRow> rows = new ArrayList<>();
      for (int index = 0; index < actions.size(); index++) rows.add(this.actionRow.apply(index, actions.get(index)));
      return rows;
   }

   // ---- the server's own presets -----------------------------------------------------------------------

   /** The preset that has this name already, as a file name sees it: capitals, accents and spaces make no difference. */
   public Optional<Preset> sameName(String name, String language) {
      String wanted = fold(name);
      for (Preset preset : this.own()) {
         if (fold(preset.name()).equals(wanted) || fold(preset.id()).equals(wanted) || preset.id().equalsIgnoreCase(fileId(name))) return Optional.of(preset);
      }
      for (Preset preset : this.bundled()) {
         if (fold(preset.id()).equals(wanted) || fold(preset.name()).equals(wanted) || fold(this.spoken(preset, language).name()).equals(wanted)) return Optional.of(this.spoken(preset, language));
      }
      return Optional.empty();
   }

   /** Without accents, capitals, spaces and signs: what two names are compared by. Empty when nothing is left. */
   public static String fold(String name) {
      return Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace('đ', 'd').replace('Đ', 'D')
         .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-").replaceAll("^-|-$", "");
   }

   /** The file name of a preset. Letters outside a-z cannot be written on every system, so a short code stands for them. */
   static String fileId(String name) {
      String folded = fold(name);
      String plain = folded.replaceAll("[^a-z0-9-]+", "").replaceAll("-{2,}", "-").replaceAll("^-|-$", "");
      if (!plain.equals(folded) || plain.isEmpty()) plain = (plain.isEmpty() ? "preset" : plain) + "-" + ManagedFileWriter.sha256(folded.getBytes(StandardCharsets.UTF_8)).substring(0, 8);
      return DEVICE.matcher(plain).matches() ? "preset-" + plain : plain;
   }

   /** Keeps an uploaded preset, written the way this plugin writes one: comments in the file are not kept. */
   public synchronized Preset keep(EditorActor actor, byte[] bytes, String replaces, String language) {
      requireEdit(actor);
      return this.store(PresetFile.read(bytes, "upload"), replaces, language);
   }

   public synchronized Preset save(EditorActor actor, PresetMaker.Request request, String language) {
      requireEdit(actor);
      return this.store(this.maker().make(request), request.replaces(), language);
   }

   /** Everything the save dialog needs to know about a definition, or a file, that is to become a preset. */
   public PresetMaker.Source source(EditorActor actor, DraftTarget.Kind kind, String name, String file) {
      requireEdit(actor);
      return this.maker().source(kind, name, file);
   }

   private PresetMaker maker() {
      return new PresetMaker(this.context.get());
   }

   /** {@code replaces}: the id of the own preset whose place this one takes, or null. A taken name is refused otherwise. */
   private Preset store(PresetFile file, String replaces, String language) {
      if (fold(file.name()).isEmpty()) throw refusal("diag.preset.nameNeedsLetter");
      Path old = replaces == null ? null : this.ownFile(replaces);
      Optional<Preset> same = this.sameName(file.name(), language);
      if (same.isPresent() && !(same.get().own() && old != null && same.get().id().equalsIgnoreCase(replaces))) {
         throw refusal(same.get().own() ? "diag.preset.ownTaken" : "diag.preset.bundledTaken", "name", same.get().name());
      }
      if (old == null && this.ownFiles().size() >= MAX_OWN) throw refusal("diag.preset.tooMany", "limit", MAX_OWN);

      Path target = old != null ? old : this.directory.resolve(fileId(file.name()) + ".yml");
      try {
         this.safeDirectory();
         // What is written is read back first: a preset that could not be used is never kept.
         byte[] bytes = file.toBytes();
         PresetFile written = PresetFile.read(bytes, target.getFileName().toString());
         if (old != null) this.writer.snapshot(old);
         ManagedFileWriter.writeAtomically(target, bytes);
         return this.preset(target.getFileName().toString().replaceFirst("\\.[^.]+$", ""), true, "", written);
      } catch (IOException e) {
         throw refusal("diag.preset.cannotWrite", "file", FOLDER + "/" + target.getFileName(), "error", String.valueOf(e.getMessage()));
      }
   }

   /** Deletes an own preset. What was made from it stays, and a backup of the file is kept. */
   public synchronized String delete(EditorActor actor, String id) {
      requireEdit(actor);
      Path path = this.ownFile(id);
      try {
         this.safeDirectory();
         String backup = this.writer.snapshot(path);
         Files.delete(path);
         return backup;
      } catch (IOException e) {
         throw refusal("diag.preset.cannotWrite", "file", FOLDER + "/" + path.getFileName(), "error", String.valueOf(e.getMessage()));
      }
   }

   /** An own preset's file as it is stored. */
   public byte[] download(EditorActor actor, String id) {
      requireEdit(actor);
      Path path = this.ownFile(id);
      try {
         if (Files.size(path) > PresetFile.MAX_BYTES) throw refusal("diag.preset.tooLarge", "limit", PresetFile.MAX_BYTES / 1024);
         return Files.readAllBytes(path);
      } catch (IOException e) {
         throw refusal("diag.export.unreadableFile", "file", FOLDER + "/" + path.getFileName());
      }
   }

   private void safeDirectory() throws IOException {
      if (!Files.exists(this.directory, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(this.directory);
      if (Files.isSymbolicLink(this.directory) || !Files.isDirectory(this.directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException(FOLDER + "/ is not a folder");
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
