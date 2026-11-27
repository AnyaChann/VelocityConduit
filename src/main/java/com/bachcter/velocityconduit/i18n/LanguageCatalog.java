package com.bachcter.velocityconduit.i18n;

import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The plugin's interface languages: one catalog of messages per language, shared by every interface.
 *
 * <p>Languages come from two places and need no code change:
 * <ul>
 *   <li><b>Bundled</b> — every {@code /lang/<code>.yml} resource packaged in the plugin JAR is discovered by listing the
 *       folder, so a contributor adds a language by adding one file.</li>
 *   <li><b>Server folder</b> — every {@code <data>/lang/<code>.yml} file. A file whose code is bundled overrides only the
 *       keys it contains; any other code adds a new language. Optional Wiki pages live in
 *       {@code <data>/lang/wiki/<code>/<page>.md}.</li>
 * </ul>
 *
 * <p>Files are nested YAML mappings; nested keys are joined with dots ({@code configs: {title: X}} is
 * {@code configs.title}). {@code meta.name} is the language's own name for the language picker. English is the fallback
 * for every missing message, so a partial translation is usable. A message whose {@code {placeholders}} differ from
 * English is ignored with a warning (it would render broken text). Values are plain text and are never treated as
 * markup by the interfaces. A bad file is skipped with a warning; it never stops a reload.
 */
public final class LanguageCatalog {
   public static final String DEFAULT_LANGUAGE = "en";
   public static final String FOLDER = "lang";
   /** Appended to an edited language file's name for the updated bundled text offered beside it; never loaded. */
   public static final String NEW_SUFFIX = ".new";
   static final String HASH_FILE = ".bundled-hashes";
   public static final Pattern CODE = Pattern.compile("[a-z]{2,3}(?:-[a-z0-9]{2,8})?");
   public static final Pattern WIKI_PAGE = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+){0,7}");
   /** A language file larger than this is skipped. The bundled vi.yml alone is past 256 KiB (diacritics are two bytes). */
   static final int MAX_FILE_BYTES = 1024 * 1024;
   static final int MAX_MESSAGES = 5_000;
   static final int MAX_VALUE_CHARS = 4_000;
   static final int MAX_WIKI_PAGE_BYTES = 64 * 1024;
   private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+){0,9}");
   private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)\\}");
   private static volatile LanguageCatalog bundledOnly;

   /** One language as served: its code, its own name, and its complete message map (without the English fallback). */
   public record Language(String code, String name, Map<String, String> messages, boolean bundled, boolean customized) {
   }

   private final Map<String, Language> languages;
   private final Path folder;
   private volatile Map<String, String> registryKeysByEnglish;
   private static volatile Map<String, String> registryDefaults;

   /** The built-in registries' display text as key → English; see {@link RegistryText}. */
   public static Map<String, String> registryDefaults() {
      Map<String, String> cached = registryDefaults;
      if (cached == null) {
         try {
            cached = Collections.unmodifiableMap(RegistryText.defaults(com.bachcter.velocityconduit.integration.IntegrationManager.documentedVocabulary()));
         } catch (RuntimeException e) {
            cached = Map.of();
         }

         registryDefaults = cached;
      }

      return cached;
   }

   /**
    * The registry key whose English text is {@code english}, if any. The interfaces receive registry text in English
    * (it also drives logic) and translate it where they show it.
    */
   public Optional<String> registryKey(String english) {
      if (english == null) {
         return Optional.empty();
      }

      Map<String, String> index = this.registryKeysByEnglish;
      if (index == null) {
         Map<String, String> built = new java.util.HashMap<>();
         Language en = this.languages.get(DEFAULT_LANGUAGE);
         if (en != null) {
            en.messages().forEach((key, value) -> {
               if (key.startsWith(RegistryText.PREFIX)) {
                  built.putIfAbsent(value, key);
               }
            });
         }

         index = built;
         this.registryKeysByEnglish = index;
      }

      return Optional.ofNullable(index.get(english.trim()));
   }

   private LanguageCatalog(Map<String, Language> languages, Path folder) {
      this.languages = Collections.unmodifiableMap(languages);
      this.folder = folder;
   }

   /** The bundled languages only (no server folder). Cached: the JAR does not change while the plugin runs. */
   public static LanguageCatalog bundled() {
      LanguageCatalog cached = bundledOnly;
      if (cached == null) {
         cached = load(null, new Problems());
         bundledOnly = cached;
      }

      return cached;
   }

   /**
    * Loads the bundled languages, then applies the files of {@code folder} (may be null or missing). Never throws:
    * problems are reported as warnings to {@code problems}.
    */
   public static LanguageCatalog load(Path folder, Problems problems) {
      Map<String, Map<String, String>> bundled = new TreeMap<>();
      for (String code : bundledCodes()) {
         Map<String, String> messages = readBundled(code, problems);
         if (messages != null) {
            bundled.put(code, messages);
         }
      }

      // The registries' own English text (event labels, condition phrases, field help, ...) completes the English
      // catalog under ids-derived keys, so a translation can name them and a new registration needs no language edit.
      if (bundled.containsKey(DEFAULT_LANGUAGE)) {
         Map<String, String> withRegistry = new LinkedHashMap<>(bundled.get(DEFAULT_LANGUAGE));
         registryDefaults().forEach(withRegistry::putIfAbsent);
         bundled.put(DEFAULT_LANGUAGE, withRegistry);
      }

      Map<String, String> english = bundled.getOrDefault(DEFAULT_LANGUAGE, Map.of());
      if (english.isEmpty()) {
         problems.warn(FOLDER + "/", "the bundled English interface text is missing; the interfaces show plain key names", Text.of("log.lang.englishMissing"));
      }

      Map<String, Map<String, String>> merged = new TreeMap<>();
      Set<String> customized = new TreeSet<>();
      bundled.forEach((code, messages) -> merged.put(code, new LinkedHashMap<>(messages)));

      if (folder != null && Files.isDirectory(folder)) {
         for (Path file : folderFiles(folder, problems)) {
            String fileName = file.getFileName().toString();
            String code = fileName.substring(0, fileName.length() - ".yml".length()).toLowerCase(Locale.ROOT);
            Map<String, String> messages = readFile(file, FOLDER + "/" + fileName, problems);
            if (messages == null) {
               continue;
            }

            int unknown = 0;
            int mismatched = 0;
            Map<String, String> target = merged.computeIfAbsent(code, ignored -> new LinkedHashMap<>());
            for (Map.Entry<String, String> entry : messages.entrySet()) {
               String key = entry.getKey();
               String englishValue = english.get(key);
               if (englishValue == null && !key.startsWith("meta.")) {
                  unknown++;
                  continue;
               }

               if (englishValue != null && !placeholders(englishValue).equals(placeholders(entry.getValue()))) {
                  mismatched++;
                  continue;
               }

               target.put(key, entry.getValue());
            }

            Map<String, String> shipped = bundled.get(code);
            if (shipped == null || !messages.entrySet().stream().allMatch(entry -> entry.getValue().equals(shipped.get(entry.getKey())))) {
               customized.add(code);
            }

            String where = FOLDER + "/" + fileName;
            if (mismatched > 0) {
               problems.warn(where, mismatched + " message(s) use different placeholders than English and were ignored; English is shown for them", Text.of("log.lang.mismatched", "count", mismatched));
            }

            if (unknown > 0) {
               problems.warn(where, unknown + " key(s) are not interface messages (misspelled or removed) and were ignored", Text.of("log.lang.unknown", "count", unknown));
            }

            if (!bundled.containsKey(code) && !english.isEmpty()) {
               long missing = english.keySet().stream().filter(key -> !key.startsWith("meta.") && !target.containsKey(key)).count();
               if (missing > 0) {
                  problems.warn(where, missing + " of " + english.size() + " message(s) are not translated yet; English is shown for them", Text.of("log.lang.untranslated", "missing", missing, "total", english.size()));
               }
            }
         }
      }

      Map<String, Language> out = new LinkedHashMap<>();
      // English first, then the rest by code, so the picker order is stable.
      List<String> order = new ArrayList<>(merged.keySet());
      order.sort((a, b) -> a.equals(DEFAULT_LANGUAGE) ? -1 : b.equals(DEFAULT_LANGUAGE) ? 1 : a.compareTo(b));
      for (String code : order) {
         Map<String, String> messages = merged.get(code);
         String name = messages.getOrDefault("meta.name", code);
         out.put(code, new Language(code, name, Collections.unmodifiableMap(messages), bundled.containsKey(code), customized.contains(code)));
      }

      return new LanguageCatalog(out, folder);
   }

   /**
    * Keeps a real, editable {@code <code>.yml} of every bundled language in {@code folder}, updated without ever
    * destroying an edit. A sidecar {@code .bundled-hashes} remembers the text this method last installed for each code:
    * <ul>
    *   <li>no file yet: the bundled file is installed;</li>
    *   <li>the file is identical to the bundled text: nothing to do;</li>
    *   <li>the file is exactly what an earlier version installed (never edited): it is replaced by the new bundled text,
    *       atomically;</li>
    *   <li>the file has local edits (or an unknown origin): it is left untouched and the new bundled text is offered
    *       beside it as {@code <code>.yml.new}, which is never loaded as a language. A file with edits still works after an
    *       upgrade: a message it lacks falls back to the bundled text.</li>
    * </ul>
    * Obsolete {@code <code>.yml.example} copies from earlier versions are removed. Never throws: a failure is a warning.
    */
   public static void installBundled(Path folder, Problems problems) {
      Path hashFile = folder.resolve(HASH_FILE);
      Map<String, String> recorded = readHashes(hashFile);
      Map<String, String> updated = new TreeMap<>(recorded);
      boolean changed = false;
      for (String code : bundledCodes()) {
         String name = code + ".yml";
         try (InputStream stream = LanguageCatalog.class.getResourceAsStream("/" + FOLDER + "/" + name)) {
            if (stream == null) {
               continue;
            }

            byte[] bytes = stream.readAllBytes();
            String bundledHash = sha256(bytes);
            Path target = folder.resolve(name);
            Path offer = folder.resolve(name + NEW_SUFFIX);
            Files.deleteIfExists(folder.resolve(name + ".example"));
            if (!Files.isRegularFile(target)) {
               writeAtomically(target, bytes);
               Files.deleteIfExists(offer);
            } else {
               String current = sha256(Files.readAllBytes(target));
               if (current.equals(bundledHash)) {
                  Files.deleteIfExists(offer);
               } else if (current.equals(recorded.get(code))) {
                  writeAtomically(target, bytes);
                  Files.deleteIfExists(offer);
               } else {
                  Path existing = Files.isRegularFile(offer) ? offer : null;
                  if (existing == null || !sha256(Files.readAllBytes(existing)).equals(bundledHash)) {
                     writeAtomically(offer, bytes);
                  }

                  // The edited file is kept; forget what was installed so a later unedited state is not mistaken for it.
                  if (updated.remove(code) != null) {
                     changed = true;
                  }

                  continue;
               }
            }

            if (!bundledHash.equals(updated.put(code, bundledHash))) {
               changed = true;
            }
         } catch (Exception e) {
            problems.warn(FOLDER + "/" + name, "could not write the language file: " + e.getClass().getSimpleName(), Text.of("log.lang.templateFailed", "error", e.getClass().getSimpleName()));
         }
      }

      if (changed) {
         try {
            StringBuilder out = new StringBuilder("# Maintained by VelocityConduit: the bundled text last installed for each language. Do not edit.\n");
            updated.forEach((code, hash) -> out.append(code).append('=').append(hash).append('\n'));
            writeAtomically(hashFile, out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
         } catch (Exception e) {
            problems.warn(FOLDER + "/" + HASH_FILE, "could not be written: " + e.getClass().getSimpleName(), Text.of("log.lang.templateFailed", "error", e.getClass().getSimpleName()));
         }
      }
   }

   private static Map<String, String> readHashes(Path file) {
      Map<String, String> out = new TreeMap<>();
      try {
         if (Files.isRegularFile(file) && Files.size(file) < 16 * 1024) {
            for (String line : Files.readAllLines(file, java.nio.charset.StandardCharsets.UTF_8)) {
               int eq = line.indexOf('=');
               if (!line.startsWith("#") && eq > 0) {
                  out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
               }
            }
         }
      } catch (Exception e) {
         out.clear();
      }

      return out;
   }

   private static void writeAtomically(Path target, byte[] bytes) throws java.io.IOException {
      Path temp = Files.createTempFile(target.getParent(), "." + target.getFileName() + ".", ".tmp");
      try {
         Files.write(temp, bytes);
         try {
            Files.move(temp, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
         } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(temp);
      }
   }

   private static String sha256(byte[] bytes) {
      try {
         return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
      } catch (java.security.NoSuchAlgorithmException e) {
         throw new IllegalStateException(e);
      }
   }

   public List<Language> languages() {
      return List.copyOf(this.languages.values());
   }

   public Optional<Language> language(String code) {
      return Optional.ofNullable(code == null ? null : this.languages.get(code.toLowerCase(Locale.ROOT)));
   }

   /**
    * The best supported language for a requested tag such as {@code vi-VN}, {@code pt_BR} or {@code de}: the exact code,
    * then its base language, then English.
    */
   public String resolve(String requested) {
      if (requested != null) {
         String code = requested.trim().toLowerCase(Locale.ROOT).replace('_', '-');
         if (this.languages.containsKey(code)) {
            return code;
         }

         int dash = code.indexOf('-');
         if (dash > 0 && this.languages.containsKey(code.substring(0, dash))) {
            return code.substring(0, dash);
         }
      }

      return DEFAULT_LANGUAGE;
   }

   /** A message in {@code code}, falling back to English; empty when neither has it. */
   public Optional<String> message(String code, String key) {
      Language language = this.languages.get(this.resolve(code));
      if (language != null && language.messages().containsKey(key)) {
         return Optional.of(language.messages().get(key));
      }

      Language english = this.languages.get(DEFAULT_LANGUAGE);
      return english == null ? Optional.empty() : Optional.ofNullable(english.messages().get(key));
   }

   /** A Wiki page the server owner added or translated in {@code <data>/lang/wiki/<code>/<page>.md}, if any. */
   public Optional<byte[]> serverWikiPage(String code, String page) {
      if (this.folder == null || code == null || page == null || !CODE.matcher(code).matches() || !WIKI_PAGE.matcher(page).matches()) {
         return Optional.empty();
      }

      Path file = this.folder.resolve("wiki").resolve(code).resolve(page + ".md");
      try {
         if (!Files.isRegularFile(file) || Files.size(file) > MAX_WIKI_PAGE_BYTES) {
            return Optional.empty();
         }

         Path real = file.toRealPath();
         if (!real.startsWith(this.folder.toRealPath())) {
            return Optional.empty();
         }

         return Optional.of(Files.readAllBytes(real));
      } catch (Exception e) {
         return Optional.empty();
      }
   }

   static Set<String> placeholders(String value) {
      Set<String> out = new TreeSet<>();
      Matcher matcher = PLACEHOLDER.matcher(value);
      while (matcher.find()) {
         out.add(matcher.group(1));
      }

      return out;
   }

   // ---- loading -------------------------------------------------------------------------------------

   /** Lists the bundled /lang/*.yml resources, whether the plugin runs from its JAR or from a classes folder. */
   static List<String> bundledCodes() {
      Set<String> codes = new TreeSet<>();
      try {
         URL anchor = LanguageCatalog.class.getResource("/" + FOLDER + "/" + DEFAULT_LANGUAGE + ".yml");
         if (anchor == null) {
            return List.of();
         }

         URI uri = anchor.toURI();
         if ("jar".equals(uri.getScheme())) {
            FileSystem fileSystem;
            boolean opened = false;
            try {
               fileSystem = FileSystems.newFileSystem(uri, Map.of());
               opened = true;
            } catch (FileSystemAlreadyExistsException alreadyOpen) {
               fileSystem = FileSystems.getFileSystem(uri);
            }

            try {
               collectCodes(fileSystem.getPath("/" + FOLDER), codes);
            } finally {
               if (opened) {
                  fileSystem.close();
               }
            }
         } else {
            collectCodes(Path.of(uri).getParent(), codes);
         }
      } catch (Exception e) {
         // Listing failed (an unusual class loader): English is still found directly below.
         codes.add(DEFAULT_LANGUAGE);
      }

      return List.copyOf(codes);
   }

   private static void collectCodes(Path directory, Set<String> codes) throws Exception {
      try (Stream<Path> listing = Files.list(directory)) {
         listing.map(path -> path.getFileName().toString())
            .filter(name -> name.endsWith(".yml"))
            .map(name -> name.substring(0, name.length() - ".yml".length()))
            .filter(code -> CODE.matcher(code).matches())
            .forEach(codes::add);
      }
   }

   private static List<Path> folderFiles(Path folder, Problems problems) {
      List<Path> files = new ArrayList<>();
      try (Stream<Path> listing = Files.list(folder)) {
         listing.filter(Files::isRegularFile).sorted().forEach(path -> {
            String name = path.getFileName().toString();
            if (name.startsWith(".") || !(name.endsWith(".yml") || name.endsWith(".yaml"))) {
               return;
            }

            String code = name.substring(0, name.lastIndexOf('.'));
            if (name.endsWith(".yaml") || !CODE.matcher(code).matches()) {
               problems.warn(FOLDER + "/" + name, "ignored: a language file is named after a lower-case language code, such as de.yml or pt-br.yml", Text.of("log.lang.badName"));
               return;
            }

            files.add(path);
         });
      } catch (Exception e) {
         problems.warn(FOLDER + "/", "could not list the language folder: " + e.getClass().getSimpleName(), Text.of("log.lang.listFailed", "error", e.getClass().getSimpleName()));
      }

      return files;
   }

   private static Map<String, String> readBundled(String code, Problems problems) {
      try (InputStream stream = LanguageCatalog.class.getResourceAsStream("/" + FOLDER + "/" + code + ".yml")) {
         if (stream == null) {
            return null;
         }

         return parse(stream.readNBytes(MAX_FILE_BYTES + 1), "bundled " + code + ".yml", problems);
      } catch (Exception e) {
         problems.warn("bundled " + code + ".yml", "could not be read: " + e.getClass().getSimpleName(), Text.of("log.lang.unreadable", "error", e.getClass().getSimpleName()));
         return null;
      }
   }

   private static Map<String, String> readFile(Path file, String where, Problems problems) {
      try {
         if (Files.size(file) > MAX_FILE_BYTES) {
            problems.warn(where, "ignored: larger than " + (MAX_FILE_BYTES / 1024) + " KiB", Text.of("log.lang.tooLarge", "size", MAX_FILE_BYTES / 1024));
            return null;
         }

         return parse(Files.readAllBytes(file), where, problems);
      } catch (Exception e) {
         problems.warn(where, "could not be read: " + e.getClass().getSimpleName(), Text.of("log.lang.unreadable", "error", e.getClass().getSimpleName()));
         return null;
      }
   }

   /** Parses one language file into a flat dotted-key map of plain-text values. */
   static Map<String, String> parse(byte[] bytes, String where, Problems problems) {
      if (bytes.length > MAX_FILE_BYTES) {
         problems.warn(where, "ignored: larger than " + (MAX_FILE_BYTES / 1024) + " KiB", Text.of("log.lang.tooLarge", "size", MAX_FILE_BYTES / 1024));
         return null;
      }

      YamlDocument document;
      try {
         document = DraftDocuments.load(bytes);
      } catch (Exception e) {
         String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().split("\n")[0];
         problems.warn(where, "ignored: not valid YAML (" + detail + ")", Text.of("log.lang.badYaml", "detail", detail));
         return null;
      }

      Map<String, String> out = new LinkedHashMap<>();
      int skipped = 0;
      for (String route : document.getRoutesAsStrings(true)) {
         Object value = document.get(route);
         if (value instanceof dev.dejvokep.boostedyaml.block.implementation.Section) {
            continue;
         }

         boolean scalar = value instanceof String || value instanceof Number || value instanceof Boolean;
         String text = scalar ? String.valueOf(value) : null;
         if (!KEY.matcher(route).matches() || text == null || text.length() > MAX_VALUE_CHARS) {
            skipped++;
            continue;
         }

         if (out.size() >= MAX_MESSAGES) {
            problems.warn(where, "only the first " + MAX_MESSAGES + " messages were read", Text.of("log.lang.tooMany", "count", MAX_MESSAGES));
            break;
         }

         out.put(route, text);
      }

      if (skipped > 0) {
         problems.warn(where, skipped + " entry(ies) were ignored: a message is a short text under a simple key", Text.of("log.lang.skipped", "count", skipped));
      }

      return out;
   }
}
