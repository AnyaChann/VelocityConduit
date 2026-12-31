package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.ServerChoice;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.DurationParser;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.Dump;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.DumpSettings;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.common.FlowStyle;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M38b: one preset file: a {@code preset:} header (name, description, questions) and ordinary definitions with
 * <code>${question}</code> marks. Pure: text in, definitions out; {@link PresetService} owns the files.
 *
 * <p>An answer is put into the <em>parsed values</em>, never into the file's text, so no answer can add a key, an action
 * or a line of YAML. A mark is refused in a key, in {@code type} and in the header.
 */
public final class PresetFile {
   public static final int FORMAT = 1;
   public static final int MAX_INPUTS = 50;
   public static final int MAX_DEFINITIONS = 500;
   public static final int MAX_BYTES = FileSize.MAX_BYTES;
   public static final int MAX_NAME_CHARS = 60;
   public static final int MAX_DESCRIPTION_CHARS = 200;
   public static final int MAX_LABEL_CHARS = 80;
   public static final int MAX_ANSWER_CHARS = 1_000;
   /** The mark for the name that the person gives to what the preset makes. */
   public static final String NAME_MARK = "name";
   /** Kept for the chat command's own answer, {@code enabled=no}. */
   public static final String ENABLED = "enabled";
   private static final int MAX_OPTIONS = 500;
   private static final Pattern INPUT_ID = Pattern.compile("[a-z][a-z0-9_]{0,31}");
   private static final Pattern MARK = Pattern.compile("\\$\\{([a-z][a-z0-9_]{0,31})\\}");
   private static final Pattern NEED = Pattern.compile("[a-z0-9_-]{1,40}");
   private static final Pattern TIME = Pattern.compile("([01]?\\d|2[0-3]):[0-5]\\d");
   private static final Pattern PERMISSION = Pattern.compile("[^\\s$]{1,200}");

   public enum InputType { TEXT, NUMBER, DURATION, TIME, SERVER, SERVERS, PERMISSION, CHOICE }

   public record Option(String value, String label) {
   }

   /** One question. {@code help} and {@code fallback} (the default answer) are empty when the file has none. */
   public record Input(String id, InputType type, String label, String help, String fallback, List<Option> options) {
   }

   /** One definition with its marks still in it. {@code part} is its name inside the preset. */
   public record Part(DraftTarget.Kind kind, String part, Map<String, Object> body) {
   }

   /** One definition with the answers in it, under the name it will have. */
   public record Filled(DraftTarget.Kind kind, String name, String part, Map<String, Object> body) {
   }

   private final String name;
   private final String description;
   private final String base;
   private final List<Input> inputs;
   private final List<String> needs;
   private final List<Part> parts;

   PresetFile(String name, String description, String base, List<Input> inputs, List<String> needs, List<Part> parts) {
      this.name = name;
      this.description = description;
      this.base = base;
      this.inputs = List.copyOf(inputs);
      this.needs = List.copyOf(needs);
      this.parts = List.copyOf(parts);
   }

   public String name() {
      return this.name;
   }

   public String description() {
      return this.description;
   }

   /** {@code base} as the file writes it; empty when it has none. */
   String rawBase() {
      return this.base;
   }

   /**
    * The name suggested for what these answers make; empty when the file leaves it to its own name. With {@code base:
    * ${server}} it is the server someone chose, written as a name: the command that leads to {@code Sky Block} is
    * {@code sky-block}.
    */
   public String base(Map<String, String> answers) {
      Matcher mark = MARK.matcher(this.base);
      if (!mark.matches()) return this.base;
      String made = String.valueOf(answers.getOrDefault(mark.group(1), "")).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "-").replaceAll("^-+|-+$", "");
      return made.substring(0, Math.min(made.length(), EditorBrowser.MAX_NAME_LENGTH));
   }

   public List<Input> inputs() {
      return this.inputs;
   }

   /** The integrations it uses, by id. */
   public List<String> needs() {
      return this.needs;
   }

   public List<Part> parts() {
      return this.parts;
   }

   public int count(DraftTarget.Kind kind) {
      return (int) this.parts.stream().filter(part -> part.kind() == kind).count();
   }

   public Input input(String id) {
      for (Input input : this.inputs) {
         if (input.id().equals(id)) return input;
      }
      return null;
   }

   // ---- reading --------------------------------------------------------------------------------------

   /** Whether a YAML text is a preset rather than a file of definitions: it has a {@code preset:} mapping at its root. */
   public static boolean isPreset(String text) {
      if (text == null || !text.contains("preset")) return false;
      try {
         ImportArchive.checkNesting(text, "preset");
         YamlDocument document = DraftDocuments.load(text);
         return document.isSection("preset") && document.getSection("preset").contains("format");
      } catch (Exception | StackOverflowError e) {
         return false;
      }
   }

   /** The same for an upload, which may be a zip or no text at all. */
   public static boolean isPreset(byte[] bytes) {
      if (bytes == null || bytes.length == 0 || bytes.length > ImportArchive.MAX_YAML_BYTES || bytes[0] == 'P' && bytes.length > 1 && bytes[1] == 'K') return false;
      try {
         return isPreset(ImportArchive.decode(bytes, "upload"));
      } catch (Text.Refusal notText) {
         return false;
      }
   }

   /** Reads one preset, or refuses it with the reason a person can act on. */
   public static PresetFile read(byte[] bytes, String label) {
      if (bytes.length > MAX_BYTES) throw refusal("diag.preset.tooLarge", "limit", FileSize.MAX_MB);
      String text = ImportArchive.decode(bytes, label);
      ImportArchive.checkNesting(text, label);
      Map<String, Object> root;
      try {
         root = plain(DraftDocuments.load(text));
      } catch (Text.Refusal refusal) {
         throw refusal;
      } catch (Exception | StackOverflowError e) {
         throw refusal("diag.import.fileNotYaml", "file", label);
      }
      return read(root);
   }

   private static PresetFile read(Map<String, Object> root) {
      if (!(root.get("preset") instanceof Map<?, ?> raw)) throw refusal("diag.preset.noHeader");
      Map<String, Object> header = map(raw);
      Object format = header.get("format");
      if (!(format instanceof Number number) || number.intValue() < 1) throw refusal("diag.preset.badFormat");
      if (number.intValue() > FORMAT) throw refusal("diag.preset.newerFormat");
      for (String key : root.keySet()) {
         if (!Set.of("preset", "commands", "triggers").contains(key)) throw refusal("diag.preset.unknownKey", "key", key);
      }

      String name = line(header.get("name"), "name", MAX_NAME_CHARS);
      if (name.isEmpty()) throw refusal("diag.preset.noName");
      String description = line(header.get("description"), "description", MAX_DESCRIPTION_CHARS);
      List<String> needs = new ArrayList<>();
      Object rawNeeds = header.get("needs");
      for (Object need : rawNeeds instanceof List<?> list ? list : rawNeeds == null ? List.of() : List.of(rawNeeds)) {
         String id = String.valueOf(need).trim().toLowerCase(Locale.ROOT);
         if (!NEED.matcher(id).matches()) throw refusal("diag.preset.badNeed", "need", id);
         needs.add(id);
      }

      List<Input> inputs = new ArrayList<>();
      Object rawInputs = header.get("inputs");
      if (rawInputs != null && !(rawInputs instanceof Map<?, ?>)) throw refusal("diag.preset.badInputs");
      if (rawInputs != null) {
         Map<String, Object> all = map((Map<?, ?>) rawInputs);
         if (all.size() > MAX_INPUTS) throw refusal("diag.preset.tooManyInputs", "limit", MAX_INPUTS);
         for (Map.Entry<String, Object> entry : all.entrySet()) inputs.add(input(entry.getKey(), entry.getValue()));
      }
      String base = base(header.get("base"), inputs);

      List<Part> parts = new ArrayList<>();
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         Object group = root.get(kind.directory());
         if (group == null) continue;
         if (!(group instanceof Map<?, ?> definitions)) throw refusal("diag.preset.notDefinitions", "kind", kind.directory());
         Set<String> seen = new LinkedHashSet<>();
         for (Map.Entry<String, Object> entry : map(definitions).entrySet()) {
            if (!CommandValidator.isValidName(entry.getKey())) throw refusal("diag.import.badName", "name", entry.getKey());
            if (!seen.add(entry.getKey().toLowerCase(Locale.ROOT))) throw refusal("diag.import.duplicateInUpload", "name", entry.getKey());
            if (!(entry.getValue() instanceof Map<?, ?> body)) throw refusal("diag.preset.notADefinition", "name", entry.getKey());
            parts.add(new Part(kind, entry.getKey(), map(body)));
         }
      }
      if (parts.isEmpty()) throw refusal("diag.import.noDefinitions");
      if (parts.size() > MAX_DEFINITIONS) throw refusal("diag.import.tooManyDefinitions", "limit", MAX_DEFINITIONS);

      Set<String> known = new LinkedHashSet<>();
      known.add(NAME_MARK);
      for (Input input : inputs) known.add(input.id());
      for (Part part : parts) checkMarks(part.body(), "", known);
      return new PresetFile(name, description, base, inputs, needs, parts);
   }

   /** A name, or the mark of a question that asks for a server: the only mark that means something in the header. */
   private static String base(Object raw, List<Input> inputs) {
      for (Input input : inputs) {
         if (input.type() == InputType.SERVER && ("${" + input.id() + "}").equals(String.valueOf(raw).trim())) return "${" + input.id() + "}";
      }
      String base = line(raw, "base", EditorBrowser.MAX_NAME_LENGTH);
      if (!base.isEmpty() && !CommandValidator.isValidName(base)) throw refusal("diag.import.badName", "name", base);
      return base;
   }

   private static Input input(String id, Object raw) {
      if (!INPUT_ID.matcher(id).matches() || id.equals(NAME_MARK) || id.equals(ENABLED)) throw refusal("diag.preset.badInputId", "id", id);
      if (!(raw instanceof Map<?, ?> fields)) throw refusal("diag.preset.badInput", "id", id);
      Map<String, Object> row = map(fields);
      InputType type;
      try {
         type = InputType.valueOf(String.valueOf(row.getOrDefault("type", "text")).trim().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException e) {
         throw refusal("diag.preset.badInputType", "id", id, "type", String.valueOf(row.get("type")));
      }

      String label = line(row.get("label"), id + ".label", MAX_LABEL_CHARS);
      String help = line(row.get("help"), id + ".help", MAX_DESCRIPTION_CHARS);
      String fallback = row.get("default") == null ? "" : line(row.get("default"), id + ".default", MAX_ANSWER_CHARS);
      List<Option> options = new ArrayList<>();
      if (type == InputType.CHOICE) {
         Object list = row.get("options");
         if (list instanceof Map<?, ?> named) {
            map(named).forEach((value, words) -> options.add(new Option(value, line(words, id + ".options", MAX_LABEL_CHARS))));
         } else if (list instanceof List<?> values) {
            for (Object value : values) options.add(new Option(line(value, id + ".options", MAX_LABEL_CHARS), line(value, id + ".options", MAX_LABEL_CHARS)));
         }
         if (options.isEmpty() || options.size() > MAX_OPTIONS) throw refusal("diag.preset.badOptions", "id", id, "limit", MAX_OPTIONS);
      }
      Input input = new Input(id, type, label.isEmpty() ? id : label, help, fallback, List.copyOf(options));
      if (!fallback.isEmpty()) {
         Text wrong = problem(input, fallback);
         if (wrong != null) throw refusal("diag.preset.badDefault", "id", id);
      }
      return input;
   }

   /** A one-line text of the header. A mark has no meaning there, so it is refused rather than shown as it is. */
   private static String line(Object raw, String field, int limit) {
      if (raw == null) return "";
      if (raw instanceof Map<?, ?> || raw instanceof List<?>) throw refusal("diag.preset.headerNotText", "field", field);
      String value = String.valueOf(raw).trim();
      if (value.length() > limit) throw refusal("diag.preset.headerTooLong", "field", field, "limit", limit);
      if (value.chars().anyMatch(c -> c < 0x20 || c == 0x7f)) throw refusal("diag.preset.headerNotText", "field", field);
      if (MARK.matcher(value).find()) throw refusal("diag.preset.markInHeader", "field", field);
      return value;
   }

   private static void checkMarks(Object value, String key, Set<String> known) {
      if (value instanceof Map<?, ?> nested) {
         for (Map.Entry<?, ?> entry : nested.entrySet()) {
            String name = String.valueOf(entry.getKey());
            if (MARK.matcher(name).find()) throw refusal("diag.preset.markInKey", "key", name);
            checkMarks(entry.getValue(), name, known);
         }
      } else if (value instanceof List<?> list) {
         for (Object item : list) checkMarks(item, key, known);
      } else if (value instanceof String text) {
         Matcher marks = MARK.matcher(text);
         while (marks.find()) {
            if (key.equals("type")) throw refusal("diag.preset.markInType");
            if (!known.contains(marks.group(1))) throw refusal("diag.preset.unknownMark", "mark", marks.group());
         }
      }
   }

   /** Where a text uses the answer to a question. */
   record Mark(String id, int at) {
   }

   static List<Mark> marks(String text) {
      List<Mark> found = new ArrayList<>();
      Matcher marks = MARK.matcher(text);
      while (marks.find()) found.add(new Mark(marks.group(1), marks.start()));
      return found;
   }

   /** Whether a text of an ordinary definition would be read as a question mark if it became a preset. */
   static boolean hasMark(String text) {
      return MARK.matcher(text).find();
   }

   // ---- answers --------------------------------------------------------------------------------------

   /** What is wrong with an answer, or null. A server is not checked against the proxy: one can be added later. */
   public static Text problem(Input input, String answer) {
      String value = answer == null ? "" : answer.trim();
      if (value.isEmpty()) return Text.of("diag.preset.answer.required");
      if (value.length() > MAX_ANSWER_CHARS || value.chars().anyMatch(c -> c < 0x20 || c == 0x7f)) return Text.of("diag.preset.answer.tooLong", "limit", MAX_ANSWER_CHARS);
      return switch (input.type()) {
         case TEXT -> null;
         case NUMBER -> value.matches("[1-9]\\d{0,8}") ? null : Text.of("diag.preset.answer.number");
         case DURATION -> DurationParser.parse(value) != null ? null : Text.of("diag.preset.answer.duration");
         case TIME -> TIME.matcher(value).matches() ? null : Text.of("diag.preset.answer.time");
         case SERVER -> PERMISSION.matcher(value).matches() ? null : Text.of("diag.preset.answer.server");
         case SERVERS -> {
            List<String> names = servers(value);
            yield !names.isEmpty() && names.size() <= ServerChoice.MAX_SERVERS && names.stream().allMatch(name -> PERMISSION.matcher(name).matches())
               ? null : Text.of("diag.preset.answer.servers", "max", ServerChoice.MAX_SERVERS);
         }
         case PERMISSION -> PERMISSION.matcher(value).matches() ? null : Text.of("diag.preset.answer.permission");
         case CHOICE -> input.options().stream().anyMatch(option -> option.value().equals(value)) ? null : Text.of("diag.preset.answer.choice");
      };
   }

   /** The names in an answer such as {@code lobby-1, lobby-2}. */
   static List<String> servers(String answer) {
      return Arrays.stream(answer.split(",")).map(String::trim).filter(name -> !name.isEmpty()).distinct().toList();
   }

   /** The answers for every question: what was given, else the default. Unknown ids are left out. */
   public Map<String, String> answers(Map<String, String> given) {
      Map<String, String> out = new LinkedHashMap<>();
      for (Input input : this.inputs) {
         String value = given == null ? null : given.get(input.id());
         out.put(input.id(), value == null ? input.fallback() : value.trim());
      }
      return out;
   }

   /** The names its definitions get under {@code name}: the name itself for one, {@code name-part} for several. */
   public String nameOf(Part part, String name) {
      return this.parts.size() == 1 ? name : name + "-" + part.part();
   }

   /** The definitions with the answers in them, under {@code name}, with every reference to each other rewritten. */
   public List<Filled> fill(Map<String, String> answers, String name) {
      Map<String, String> renamed = new LinkedHashMap<>();
      for (Part part : this.parts) {
         if (part.kind() == DraftTarget.Kind.TRIGGER) renamed.put(part.part().toLowerCase(Locale.ROOT), this.nameOf(part, name));
      }
      UnaryOperator<String> rename = target -> renamed.getOrDefault(target.trim().toLowerCase(Locale.ROOT), target);

      List<Filled> out = new ArrayList<>();
      for (Part part : this.parts) {
         String target = this.nameOf(part, name);
         // The references first, while they still hold the names of the file: an answer can never be taken for one.
         Map<String, Object> body = map((Map<?, ?>) FlowMap.renameTargets(part.body(), rename));
         body = map((Map<?, ?>) this.put(body, answers, name));
         if (part.kind() == DraftTarget.Kind.COMMAND && part.body().get("command") instanceof String typed) {
            // What players type: its first word is the command's own name.
            String rest = typed.strip().replaceFirst("^/?[^\\s\\[<]*", "");
            String word = typed.strip().substring(0, typed.strip().length() - rest.length());
            body.put("command", (word.startsWith("/") ? "/" : "") + target + this.put(rest, answers, name));
            withoutParent(body, "/" + (word.isEmpty() || word.equals("/") ? part.part() : word.replaceFirst("^/", "")));
         }
         out.add(new Filled(part.kind(), target, part.part(), body));
      }
      return out;
   }

   /** A subcommand written with the old words before it ("/rules general", "/island home set [name:word]") keeps only its own ("/general"). */
   @SuppressWarnings("unchecked") // the values were built by put(), which makes String-keyed maps
   private static void withoutParent(Map<String, Object> body, String word) {
      if (!(body.get("subcommands") instanceof Map<?, ?> children)) return;
      for (Object child : children.values()) {
         if (!(child instanceof Map<?, ?>)) continue;
         Map<String, Object> own = (Map<String, Object>) child;
         if (own.get("command") instanceof String typed && typed.toLowerCase(Locale.ROOT).startsWith(word.toLowerCase(Locale.ROOT) + " ")) {
            String rest = typed.substring(word.length()).strip();
            String words = rest.replaceFirst("(?s)\\s*[\\[<].*", "");
            if (!words.isEmpty()) own.put("command", "/" + words.substring(words.lastIndexOf(' ') + 1) + rest.substring(words.length()));
         }
         withoutParent(own, word);
      }
   }

   private Object put(Object value, Map<String, String> answers, String name) {
      if (value instanceof Map<?, ?> nested) {
         Map<String, Object> out = new LinkedHashMap<>();
         nested.forEach((key, item) -> out.put(String.valueOf(key), this.put(item, answers, name)));
         return out;
      }
      if (value instanceof List<?> list) {
         List<Object> out = new ArrayList<>();
         for (Object item : list) out.add(this.put(item, answers, name));
         return out;
      }
      if (!(value instanceof String text)) return value;

      Matcher whole = MARK.matcher(text);
      if (whole.matches() && !whole.group(1).equals(NAME_MARK)) {
         Input input = this.input(whole.group(1));
         String answer = answers.get(whole.group(1));
         if (input != null && input.type() == InputType.NUMBER && answer != null && answer.matches("\\d{1,9}")) return Integer.valueOf(answer);
         if (input != null && input.type() == InputType.SERVERS && answer != null) {
            // one name is written as one name, as a person would
            List<String> names = servers(answer);
            if (names.size() > 1) return new ArrayList<Object>(names);
            if (names.size() == 1) return names.get(0);
         }
      }
      // One pass over the text of the file: an answer that looks like a mark stays what the person typed.
      return MARK.matcher(text).replaceAll(match -> {
         String id = match.group(1);
         String answer = id.equals(NAME_MARK) ? name : answers.get(id);
         return Matcher.quoteReplacement(answer == null ? match.group() : answer);
      });
   }

   // ---- writing --------------------------------------------------------------------------------------

   /** The YAML of one kind's definitions, {@code enabled: false} first when they are added switched off; the person's choice wins over the file's. */
   public static String yaml(DraftTarget.Kind kind, List<Filled> definitions, boolean enabled) {
      Map<String, Object> group = new LinkedHashMap<>();
      for (Filled definition : definitions) {
         if (definition.kind() != kind) continue;
         Map<String, Object> body = new LinkedHashMap<>();
         if (!enabled) body.put("enabled", false);
         definition.body().forEach((key, value) -> {
            if (!key.equals("enabled")) body.put(key, value);
         });
         group.put(definition.name(), body);
      }
      return group.isEmpty() ? "" : dump(Map.of(kind.directory(), group));
   }

   /** The preset as its own file. Reading it back gives the same preset. */
   public String toYaml() {
      Map<String, Object> header = new LinkedHashMap<>();
      header.put("format", FORMAT);
      header.put("name", this.name);
      if (!this.description.isEmpty()) header.put("description", this.description);
      if (!this.base.isEmpty()) header.put("base", this.base);
      if (!this.needs.isEmpty()) header.put("needs", this.needs);
      if (!this.inputs.isEmpty()) {
         Map<String, Object> all = new LinkedHashMap<>();
         for (Input input : this.inputs) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", input.type().name().toLowerCase(Locale.ROOT));
            row.put("label", input.label());
            if (!input.help().isEmpty()) row.put("help", input.help());
            if (!input.fallback().isEmpty()) row.put("default", input.type() == InputType.NUMBER ? (Object) Integer.valueOf(input.fallback()) : input.fallback());
            if (!input.options().isEmpty()) {
               Map<String, Object> options = new LinkedHashMap<>();
               for (Option option : input.options()) options.put(option.value(), option.label());
               row.put("options", options);
            }
            all.put(input.id(), row);
         }
         header.put("inputs", all);
      }
      StringBuilder out = new StringBuilder(dump(Map.of("preset", header)));
      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         Map<String, Object> group = new LinkedHashMap<>();
         for (Part part : this.parts) {
            if (part.kind() == kind) group.put(part.part(), part.body());
         }
         if (!group.isEmpty()) out.append('\n').append(dump(Map.of(kind.directory(), group)));
      }
      return out.toString();
   }

   /** Block style and no folded lines, as the editor's own files are written. */
   static String dump(Object value) {
      return new Dump(DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).setWidth(10_000).setIndent(2).setDereferenceAliases(true).build()).dumpToString(value);
   }

   public byte[] toBytes() {
      return this.toYaml().getBytes(StandardCharsets.UTF_8);
   }

   // ---- helpers --------------------------------------------------------------------------------------

   /** Parsed YAML as ordinary maps and lists with text keys, in the order of the file. */
   static Map<String, Object> plain(Section section) {
      Map<String, Object> out = new LinkedHashMap<>();
      section.getStoredValue().forEach((key, block) -> out.put(String.valueOf(key), value(block instanceof Section nested ? nested : block.getStoredValue())));
      return out;
   }

   private static Object value(Object raw) {
      if (raw instanceof Section section) return plain(section);
      if (raw instanceof Map<?, ?> nested) return map(nested);
      if (raw instanceof List<?> list) {
         List<Object> out = new ArrayList<>();
         for (Object item : list) out.add(value(item));
         return out;
      }
      return raw;
   }

   static Map<String, Object> map(Map<?, ?> raw) {
      Map<String, Object> out = new LinkedHashMap<>();
      raw.forEach((key, item) -> out.put(String.valueOf(key), value(item)));
      return out;
   }

   private static Text.Refusal refusal(String key, Object... params) {
      return new Text.Refusal(Text.of(key, params));
   }
}
