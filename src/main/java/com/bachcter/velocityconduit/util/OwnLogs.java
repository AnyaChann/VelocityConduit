package com.bachcter.velocityconduit.util;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

/**
 * M43d: the files the {@code log} action writes: {@code logs/<name>.log} in the plugin's folder. A line waits in memory for
 * {@link #flush}, so nobody waits for the disk. A file that has grown to {@link #LARGEST} becomes {@code <name>.1.log} in
 * place of the one before: no more than two of that size are ever there.
 */
public final class OwnLogs {
   public static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
   public static final long LARGEST = 10L * 1024L * 1024L;
   /** Lines of one file that wait for the disk; it takes them all every second, so more only pile up while it takes none. */
   private static final int MOST_WAITING = 100_000;
   private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
   private static volatile OwnLogs installed;

   private final Path folder;
   private final long largest;
   private final BiConsumer<String, Throwable> onError;
   private final Map<String, ArrayDeque<String>> waiting = new LinkedHashMap<>();
   private boolean failing;

   public OwnLogs(Path folder, long largest, BiConsumer<String, Throwable> onError) {
      this.folder = folder;
      this.largest = largest;
      this.onError = onError;
   }

   public static void install(OwnLogs logs) {
      installed = logs;
   }

   /** Those in use, or null before the plugin has started. */
   public static OwnLogs all() {
      return installed;
   }

   /** One line for a file; what would break it into two is a space. */
   public void write(String name, String line) {
      String whole = TIME.format(LocalDateTime.now()) + " " + oneLine(line);
      synchronized (this.waiting) {
         ArrayDeque<String> lines = this.waiting.computeIfAbsent(name, one -> new ArrayDeque<>());
         if (lines.size() >= MOST_WAITING) {
            lines.poll();
         }

         lines.add(whole);
      }
   }

   public static String oneLine(String text) {
      return text.replaceAll("\\R", " ").replace('\t', ' ');
   }

   /** Writes what waits. */
   public synchronized void flush() {
      Map<String, List<String>> now = new LinkedHashMap<>();
      synchronized (this.waiting) {
         this.waiting.forEach((name, lines) -> now.put(name, new ArrayList<>(lines)));
         this.waiting.clear();
      }

      for (Map.Entry<String, List<String>> one : now.entrySet()) {
         try {
            this.append(one.getKey(), one.getValue());
            this.failing = false;
         } catch (IOException | RuntimeException e) {
            if (!this.failing) {
               this.failing = true;
               this.onError.accept(one.getKey(), e);
            }
         }
      }
   }

   private void append(String name, List<String> lines) throws IOException {
      Files.createDirectories(this.folder);
      Path file = this.folder.resolve(name + ".log");
      int next = 0;
      while (next < lines.size()) {
         long size = Files.exists(file) ? Files.size(file) : 0L;
         if (size >= this.largest) {
            Files.move(file, this.folder.resolve(name + ".1.log"), StandardCopyOption.REPLACE_EXISTING);
            size = 0L;
         }

         try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            while (next < lines.size() && size < this.largest) {
               String line = lines.get(next++);
               out.write(line);
               out.write('\n');
               size += line.getBytes(StandardCharsets.UTF_8).length + 1L;
            }
         }
      }
   }
}
