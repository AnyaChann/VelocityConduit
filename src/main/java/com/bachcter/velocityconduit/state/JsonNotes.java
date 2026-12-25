package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.InternalFiles;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** {@link Notes} in one small file, read and written as a whole: for a system on which the database cannot be used. */
final class JsonNotes extends Notes {
   static final String FILE = "notes.json";

   private final Path file;
   private final boolean incomplete;

   /** @param incomplete whether there are more in a database that cannot be read now */
   JsonNotes(Path dataDirectory, boolean incomplete) {
      this.file = InternalFiles.directory(dataDirectory).resolve(FILE);
      this.incomplete = incomplete;
   }

   @Override
   public String read(String name) throws IOException {
      String text;
      synchronized (JsonNotes.class) {
         text = readAll(this.file).get(name);
      }

      if (text == null && this.incomplete) {
         throw new IOException("the notes are in a database that cannot be used now");
      }

      return text;
   }

   @Override
   public void write(String name, String text) throws IOException {
      synchronized (JsonNotes.class) {
         Map<String, String> notes = readAll(this.file);
         String before = text == null ? notes.remove(name) : notes.put(name, text);
         if (Objects.equals(before, text)) {
            return;
         }

         if (notes.isEmpty()) {
            Files.deleteIfExists(this.file);
         } else {
            ManagedFileWriter.writeAtomically(this.file, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(notes).getBytes(StandardCharsets.UTF_8));
         }
      }
   }

   @Override
   public List<String> names(String beginning) throws IOException {
      synchronized (JsonNotes.class) {
         return readAll(this.file).keySet().stream().filter(name -> name.startsWith(beginning)).toList();
      }
   }

   /** Everything in the file; nothing when there is none. A damaged one is moved aside, which only this call complains about. */
   static Map<String, String> readAll(Path file) throws IOException {
      Map<String, String> notes = new TreeMap<>();
      if (!Files.exists(file)) {
         return notes;
      }

      String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
      try {
         for (Map.Entry<String, JsonElement> note : JsonParser.parseString(text).getAsJsonObject().entrySet()) {
            notes.put(note.getKey(), note.getValue().getAsString());
         }

         return notes;
      } catch (RuntimeException e) {
         Path aside = file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis());
         Files.move(file, aside);
         throw new IOException(file.getFileName() + " is damaged and was renamed to " + aside.getFileName(), e);
      }
   }
}
