package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.state.PlayerState.Run;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.MalformedJsonException;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * The players' state as JSON, one player to a line:
 * <pre>
 * { "version": 2,
 *   "copy_of": "state.db",        (only in the copy that {@link SqliteStateStore} leaves for older versions)
 *   "_warning": "...",
 *   "players": {
 *     "&lt;uuid&gt;": {"first": &lt;epoch millis&gt;, "last": &lt;epoch millis&gt;, "name": "&lt;last known name, optional&gt;",
 *                "triggers": {"&lt;name&gt;": {"count": 2, "last": &lt;epoch millis&gt;}}, "vars": {"&lt;name&gt;": "&lt;text&gt;"}, "played": &lt;millis&gt;}
 *   } }
 * </pre>
 * Version 1 files ({@code "seen": { "<uuid>": <first seen> }}) are still read. Files are read and written one player
 * after the other, so a large one never has to fit into memory as a whole.
 */
final class StateJson {
   private static final int VERSION = 2;

   /**
    * What a file turned out to be.
    *
    * @param version 1 or 2
    * @param copyOf  the database it is a copy of, or null when it is the original
    * @param warned  whether it carries the warning for people who open it
    * @param players how many players were read from it
    * @param damage  why the rest could not be read, or null; the players before the damage have been handed over
    */
   record Found(int version, String copyOf, boolean warned, int players, Exception damage) {
   }

   /** Hands every player over, one after the other. */
   interface Source {
      void forEach(Sink sink) throws Exception;
   }

   interface Sink {
      void accept(UUID id, PlayerState state) throws IOException;
   }

   private StateJson() {
   }

   /**
    * Reads a file.
    *
    * @param copiesToo whether the players of a file that is a copy are wanted; if not, reading stops at that mark
    * @param invalid   hears of every entry that makes no sense; it is skipped
    * @throws IOException when the file cannot be read right now (no access, in use): that says nothing about its content
    */
   static Found read(Path file, boolean copiesToo, BiConsumer<UUID, PlayerState> player, BiConsumer<String, Exception> invalid) throws IOException {
      int version = VERSION;
      String copyOf = null;
      boolean warned = false;
      int[] players = {0};
      try (JsonReader json = new JsonReader(Files.newBufferedReader(file, StandardCharsets.UTF_8))) {
         json.setLenient(true);
         json.beginObject();
         boolean found = false;
         while (json.hasNext()) {
            String key = json.nextName();
            switch (key) {
               case "copy_of" -> {
                  copyOf = json.nextString();
                  if (!copiesToo) {
                     return new Found(version, copyOf, warned, 0, null);
                  }
               }
               case "_warning" -> {
                  warned = true;
                  json.skipValue();
               }
               case "players", "seen" -> {
                  found = true;
                  version = key.equals("seen") ? 1 : VERSION;
                  json.beginObject();
                  while (json.hasNext()) {
                     String id = json.nextName();
                     JsonElement entry = JsonParser.parseReader(json);
                     try {
                        player.accept(UUID.fromString(id), version == 1 ? firstSeen(entry.getAsLong()) : state(entry.getAsJsonObject()));
                        players[0]++;
                     } catch (StateException e) {
                        throw e;
                     } catch (RuntimeException e) {
                        invalid.accept(id, e);
                     }
                  }
                  json.endObject();
               }
               default -> json.skipValue();
            }
         }

         json.endObject();
         if (!found) {
            throw new IllegalStateException("missing 'players' object");
         }

         return new Found(version, copyOf, warned, players[0], null);
      } catch (StateException e) {
         throw e;
      } catch (IOException | RuntimeException e) {
         throwUnlessDamaged(e);
         return new Found(version, copyOf, warned, players[0], e);
      }
   }

   /** Only broken text means a broken file. No access or no memory left says nothing about it, whoever wrapped the reason. */
   private static void throwUnlessDamaged(Exception e) throws IOException {
      for (Throwable cause = e; cause != null; cause = cause.getCause()) {
         if (cause instanceof OutOfMemoryError memory) {
            throw memory;
         }

         if (cause instanceof IOException access
               && !(cause instanceof MalformedJsonException || cause instanceof EOFException || cause instanceof CharacterCodingException)) {
            throw access;
         }
      }
   }

   /** Version 1 only knew when a player was first seen; that time is also used as "last seen". */
   private static PlayerState firstSeen(long first) {
      return PlayerState.metAt(first);
   }

   private static PlayerState state(JsonObject entry) {
      long first = entry.get("first").getAsLong();
      return new PlayerState(
         first,
         entry.has("last") ? entry.get("last").getAsLong() : first,
         name(entry),
         entry.has("triggers") ? runs(entry.getAsJsonObject("triggers")) : Map.of(),
         vars(entry.get("vars")),
         played(entry.get("played"))
      );
   }

   /** The optional "name" of an entry; a missing or odd value must not cost the whole entry. */
   private static String name(JsonObject entry) {
      try {
         JsonElement name = entry.get("name");
         return name == null || name.isJsonNull() ? null : name.getAsString();
      } catch (RuntimeException e) {
         return null;
      }
   }

   private static long played(JsonElement entry) {
      try {
         return entry == null ? 0L : Math.max(0L, entry.getAsLong());
      } catch (RuntimeException e) {
         return 0L;
      }
   }

   static Map<String, Run> runs(JsonObject triggers) {
      Map<String, Run> runs = new HashMap<>();
      for (Map.Entry<String, JsonElement> trigger : triggers.entrySet()) {
         JsonObject run = trigger.getValue().getAsJsonObject();
         runs.put(trigger.getKey(), new Run(run.get("count").getAsInt(), run.get("last").getAsLong()));
      }

      return Map.copyOf(runs);
   }

   /** M17F: a player's variables; a bad name or value is skipped, never the whole entry. */
   static Map<String, String> vars(JsonElement entry) {
      if (entry == null || !entry.isJsonObject()) {
         return Map.of();
      }

      Map<String, String> vars = new HashMap<>();
      for (Map.Entry<String, JsonElement> var : entry.getAsJsonObject().entrySet()) {
         if (vars.size() >= PlayerVars.MAX_KEPT) {
            break;
         }

         if (PlayerVars.validName(var.getKey()) && var.getValue().isJsonPrimitive()) {
            String text = var.getValue().getAsString();
            vars.put(var.getKey(), text.length() > PlayerVars.MAX_VALUE ? text.substring(0, PlayerVars.MAX_VALUE) : text);
         }
      }

      return Map.copyOf(vars);
   }

   /** The counters as one JSON object, or null when there are none. */
   static String text(Map<String, Run> runs) {
      return object(runs, (out, run) -> out.append("{\"count\": ").append(run.count()).append(", \"last\": ").append(run.last()).append('}'));
   }

   /** The variables as one JSON object, or null when there are none. */
   static String varsText(Map<String, String> vars) {
      return object(vars, (out, value) -> out.append(quoted(value)));
   }

   private static <T> String object(Map<String, T> entries, BiConsumer<StringBuilder, T> value) {
      if (entries.isEmpty()) {
         return null;
      }

      StringBuilder out = new StringBuilder("{");
      new TreeMap<>(entries).forEach((name, entry) -> {
         out.append(out.length() == 1 ? "" : ", ").append(quoted(name)).append(": ");
         value.accept(out, entry);
      });
      return out.append('}').toString();
   }

   private static String quoted(String text) {
      return new JsonPrimitive(text).toString();
   }

   private static String line(UUID id, PlayerState state) {
      String runs = text(state.runs());
      String vars = varsText(state.vars());
      return "    \"" + id + "\": {\"first\": " + state.first() + ", \"last\": " + state.last()
         + (state.name() == null ? "" : ", \"name\": " + quoted(state.name()))
         + (runs == null ? "" : ", \"triggers\": " + runs)
         + (vars == null ? "" : ", \"vars\": " + vars)
         + (state.played() == 0L ? "" : ", \"played\": " + state.played()) + "}";
   }

   /** Writes a file: first beside the old one, then in its place, so a crash never leaves half a file. */
   static void write(Path file, String copyOf, String warning, Source players) throws Exception {
      Path parent = file.toAbsolutePath().getParent();
      if (parent != null) {
         Files.createDirectories(parent);
      }

      Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
      try (BufferedWriter out = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
         out.write("{\n  \"version\": " + VERSION + ",\n");
         if (copyOf != null) {
            out.write("  \"copy_of\": " + quoted(copyOf) + ",\n");
         }

         out.write("  \"_warning\": " + quoted(warning) + ",\n  \"players\": {");
         String[] before = {"\n"};
         players.forEach((id, state) -> {
            out.write(before[0]);
            out.write(line(id, state));
            before[0] = ",\n";
         });
         out.write("\n  }\n}\n");
      }

      // on the disk before it takes the old one's place: a power cut must not leave an empty file under the real name
      try (FileChannel written = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
         written.force(true);
      }

      try {
         Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
         Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
      }
   }
}
