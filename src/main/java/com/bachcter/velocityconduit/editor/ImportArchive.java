package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Text;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.LoadSettings;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.lowlevel.Parse;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.common.Anchor;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.events.AliasEvent;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.events.CollectionEndEvent;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.events.CollectionStartEvent;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.events.Event;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.events.NodeEvent;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * M15b stage 2: turns what was uploaded (one YAML text or an export bundle) into named texts, or refuses it. Pure: bytes
 * in, texts out, nothing read from or written to disk. Every limit is enforced <em>while reading</em>, so a decompression
 * bomb is stopped before it is held in memory. A hostile archive is refused as a whole, never partly accepted.
 */
public final class ImportArchive {
   public static final int MAX_YAML_BYTES = FileSize.MAX_BYTES;
   public static final int MAX_ZIP_BYTES = 8 * 1024 * 1024;
   public static final int MAX_ENTRIES = 5_000;
   public static final int MAX_ENTRY_BYTES = FileSize.MAX_BYTES;
   /** What a plan keeps of it takes about ten times as much memory: 16 MB of a proxy with 512 MB, never more than 32 MB. */
   public static final int MAX_TOTAL_BYTES = (int) Math.max(8L * FileSize.MB, Math.min(32L * FileSize.MB, Runtime.getRuntime().maxMemory() / 32));
   public static final int MAX_NESTING = 64;
   /** How many values a text may hold once its aliases stand for what they repeat. */
   /**
    * The longest text without a space or a line break. The YAML reader copies what it has read of one at every step, so 3 MB of
    * it takes seconds each time the file is read; no message to a player holds more than 65,535 characters.
    */
   static final int MAX_RUN = 256 * 1024;
   private static final int MAX_VALUES = 2_000_000;
   static final int MAX_MANIFEST_BYTES = 2 * 1024 * 1024;

   private static final Pattern ENTRY = Pattern.compile("(commands|triggers)/([A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml))");

   /**
    * One YAML file taken from the upload. {@code folderKind} is the kind of the bundle folder it came from ({@code
    * commands/} or {@code triggers/}), or null for a single uploaded file.
    */
   public record File(String path, DraftTarget.Kind folderKind, String text) {
   }

   /** What was read: the files, the harmless entries that were not read, and warnings (never refusals). */
   public record Result(List<File> files, List<String> ignored, List<Text> warnings) {
   }

   private ImportArchive() {
   }

   public static Result read(byte[] bytes, DraftTarget.Kind forcedKind) {
      if (bytes == null || bytes.length == 0) {
         throw refusal("diag.import.empty");
      }

      boolean zip = bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K' && bytes[2] == 3 && bytes[3] == 4;
      if (zip) {
         if (bytes.length > MAX_ZIP_BYTES) throw refusal("diag.import.tooLarge", "limit", MAX_ZIP_BYTES / FileSize.MB);
         return readZip(bytes);
      }

      if (bytes.length > MAX_YAML_BYTES) throw refusal("diag.import.tooLarge", "limit", MAX_YAML_BYTES / FileSize.MB);
      String text = decode(bytes, "upload");
      checkNesting(text, "upload");
      return new Result(List.of(new File("upload", forcedKind, text)), List.of(), List.of());
   }

   // ---- zip --------------------------------------------------------------------------------------------

   private static Result readZip(byte[] bytes) {
      List<File> files = new ArrayList<>();
      List<String> ignored = new ArrayList<>();
      List<Text> warnings = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      Map<String, byte[]> contents = new java.util.LinkedHashMap<>();
      byte[] manifest = null;
      long total = 0;
      int count = 0;

      try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
         ZipEntry entry;
         while ((entry = zip.getNextEntry()) != null) {
            if (++count > MAX_ENTRIES) throw refusal("diag.import.tooManyEntries", "limit", MAX_ENTRIES);
            String name = entry.getName();
            checkEntryName(name);
            if (!seen.add(name.toLowerCase(Locale.ROOT))) throw refusal("diag.import.duplicateEntry", "name", name);

            boolean directory = entry.isDirectory();
            java.util.regex.Matcher match = ENTRY.matcher(name);
            boolean wanted = match.matches() || name.equals("vc-export.yml");
            // Every entry is read through the same counters, wanted or not, so a bomb hiding in an ignored entry is stopped too.
            java.io.ByteArrayOutputStream keep = wanted ? new java.io.ByteArrayOutputStream() : null;
            byte[] chunk = new byte[8192];
            long entryBytes = 0;
            int read;
            while ((read = zip.read(chunk)) != -1) {
               entryBytes += read;
               total += read;
               if (entryBytes > MAX_ENTRY_BYTES) throw refusal("diag.import.entryTooLarge", "name", name, "limit", MAX_ENTRY_BYTES / FileSize.MB);
               if (total > MAX_TOTAL_BYTES) throw refusal("diag.import.archiveTooLarge", "limit", MAX_TOTAL_BYTES / FileSize.MB);
               if (keep != null) keep.write(chunk, 0, read);
            }

            if (directory) continue;
            if (!wanted) {
               ignored.add(name);
               continue;
            }

            byte[] data = keep.toByteArray();
            if (name.equals("vc-export.yml")) {
               if (data.length > MAX_MANIFEST_BYTES) throw refusal("diag.import.entryTooLarge", "name", name, "limit", MAX_MANIFEST_BYTES / FileSize.MB);
               manifest = data;
            } else {
               DraftTarget.Kind kind = match.group(1).equals("commands") ? DraftTarget.Kind.COMMAND : DraftTarget.Kind.TRIGGER;
               String text = decode(data, name);
               checkNesting(text, name);
               files.add(new File(name, kind, text));
               contents.put(name, data);
            }
         }
      } catch (Text.Refusal refusal) {
         throw refusal;
      } catch (IOException e) {
         // Includes an encrypted entry and a damaged archive.
         throw refusal("diag.import.badArchive", "reason", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
      }

      if (files.isEmpty()) throw refusal("diag.import.noFiles");
      if (manifest != null) checkManifest(manifest, contents, warnings);
      return new Result(List.copyOf(files), List.copyOf(ignored), List.copyOf(warnings));
   }

   /** A name that could escape its folder refuses the whole archive; it is never skipped. */
   private static void checkEntryName(String name) {
      boolean hostile = name == null || name.isEmpty() || name.length() > 200
         || name.indexOf('\\') >= 0 || name.startsWith("/") || name.matches("^[A-Za-z]:.*")
         || name.chars().anyMatch(c -> c < 0x20 || c == 0x7f);
      if (!hostile) {
         for (String segment : name.split("/", -1)) {
            if (segment.equals("..") || segment.equals(".")) {
               hostile = true;
               break;
            }
         }
      }
      if (hostile) throw refusal("diag.import.hostileName", "name", name == null ? "" : name.replaceAll("[\\p{Cntrl}]", "?"));
   }

   private static void checkManifest(byte[] manifest, Map<String, byte[]> contents, List<Text> warnings) {
      try {
         YamlDocument doc = DraftDocuments.load(decode(manifest, "vc-export.yml"));
         Object format = doc.get("format");
         if (!(format instanceof Number number) || number.intValue() != 1) {
            if (format instanceof Number number && number.intValue() > 1) warnings.add(Text.of("diag.import.newerFormat"));
            else warnings.add(Text.of("diag.import.manifestUnreadable"));
         }
         List<?> entries = doc.getList("entries");
         if (entries == null) return;
         for (Object item : entries) {
            if (!(item instanceof Map<?, ?> row)) continue;
            String path = String.valueOf(row.get("path"));
            byte[] data = contents.get(path);
            Object sum = row.get("sha256");
            if (data != null && sum != null && !ManagedFileWriter.sha256(data).equalsIgnoreCase(String.valueOf(sum))) {
               warnings.add(Text.of("diag.import.checksumMismatch", "file", path));
            }
         }
      } catch (Exception e) {
         warnings.add(Text.of("diag.import.manifestUnreadable"));
      }
   }

   // ---- text -------------------------------------------------------------------------------------------

   /** Strict UTF-8: malformed input is an error, never replacement characters. A leading BOM is dropped. */
   public static String decode(byte[] bytes, String label) {
      try {
         String text = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString();
         if (!text.isEmpty() && text.charAt(0) == '﻿') text = text.substring(1);
         for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c < 0x20 && c != '\n' && c != '\r' && c != '\t') || c == 0x7f) {
               throw refusal("diag.import.controlCharacter", "file", label);
            }
         }
         if (text.isBlank()) throw refusal("diag.import.empty");
         return text;
      } catch (CharacterCodingException e) {
         throw refusal("diag.import.notUtf8", "file", label);
      }
   }

   /**
    * A cheap guard that runs before the YAML parser, whose recursion could otherwise be driven deep enough to exhaust the
    * stack: the net depth of flow brackets and the deepest indentation are both bounded.
    */
   static void checkNesting(String text, String label) {
      int depth = 0;
      int maxDepth = 0;
      int lineSpaces = 0;
      boolean lineStart = true;
      if (longRun(text)) throw refusal("diag.import.longRun", "file", label, "limit", MAX_RUN / 1024);
      for (int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);
         if (c == '\n' || c == '\r') {
            lineStart = true;
            lineSpaces = 0;
            continue;
         }
         if (lineStart && c == ' ') {
            lineSpaces++;
            if (lineSpaces > MAX_NESTING * 8) throw refusal("diag.import.tooDeep", "file", label);
            continue;
         }
         lineStart = false;
         if (c == '[' || c == '{') {
            maxDepth = Math.max(maxDepth, ++depth);
            if (maxDepth > MAX_NESTING) throw refusal("diag.import.tooDeep", "file", label);
         } else if (c == ']' || c == '}') {
            depth = Math.max(0, depth - 1);
         }
      }
      if (text.indexOf('&') >= 0 && text.indexOf('*') >= 0) checkRepeats(text, label);
   }

   static boolean longRun(String text) {
      int run = 0;
      for (int i = 0; i < text.length(); i++) {
         run = text.charAt(i) <= ' ' ? 0 : run + 1;
         if (run > MAX_RUN) return true;
      }
      return false;
   }

   /**
    * Refuses a text whose aliases repeat aliases: a few lines of it would fill the memory once they are values. The size is
    * counted from the parser's events, so nothing is built to find it out.
    */
   private static void checkRepeats(String text, String label) {
      Map<Anchor, Long> sizes = new HashMap<>();
      Deque<Anchor> anchors = new ArrayDeque<>();
      Deque<Long> before = new ArrayDeque<>();
      Anchor none = new Anchor("none");
      long total = 0;
      try {
         for (Event event : new Parse(LoadSettings.builder().build()).parseString(text)) {
            if (event instanceof AliasEvent alias) {
               total += sizes.getOrDefault(alias.getAlias(), 1L);
            } else if (event instanceof CollectionStartEvent start) {
               before.push(total++);
               anchors.push(start.getAnchor().orElse(none));
            } else if (event instanceof CollectionEndEvent) {
               Anchor anchor = anchors.pop();
               long size = total - before.pop();
               if (anchor != none) sizes.put(anchor, size);
            } else if (event instanceof NodeEvent) {
               total++;
            }
            if (total > MAX_VALUES) throw refusal("diag.import.repeats", "file", label);
         }
      } catch (Text.Refusal refusal) {
         throw refusal;
      } catch (RuntimeException notYaml) {
         // whoever loads the text says what is wrong with it
      }
   }

   private static Text.Refusal refusal(String key, Object... params) {
      return new Text.Refusal(Text.of(key, params));
   }
}
