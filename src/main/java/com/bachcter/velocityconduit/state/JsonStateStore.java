package com.bachcter.velocityconduit.state;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.i18n.Messages;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * {@link StateStore} kept in memory and mirrored to one JSON file:
 * <pre>
 * { "version": 2,
 *   "players": { "&lt;uuid&gt;": { "first": &lt;epoch millis&gt;, "last": &lt;epoch millis&gt;, "name": "&lt;last known name, optional&gt;",
 *                              "triggers": { "&lt;name&gt;": { "count": 2, "last": &lt;epoch millis&gt; } },
 *                              "vars": { "&lt;name&gt;": "&lt;text&gt;" } } } }
 * </pre>
 * Version 1 files ({@code "seen": { "<uuid>": <first seen> }}) are still read; the old file is copied to
 * {@code state.json.v1-backup} once, because older plugin versions cannot read version 2.
 *
 * <ul>
 *   <li>Reads never touch the disk; every change is a single atomic map operation on one player.
 *   <li>Writes are debounced and run on the scheduler (the proxy's async pool), not on an event thread.
 *   <li>Each write goes to a temporary file that then replaces the real one, so a crash cannot leave half a file.
 *   <li>An unreadable file is moved aside (never deleted) and the store starts empty, with a loud error.
 * </ul>
 */
public final class JsonStateStore implements StateStore {
   /** After the first change, wait this long so a burst of joins results in one write. */
   static final long FLUSH_DELAY_MILLIS = 2000L;
   private static final int VERSION = 2;
   private static final String WARNING =
      "WARNING: This file is managed automatically by VelocityConduit. Do not edit, rename, or delete it manually " +
      "unless you understand the format and consequences. Use /velocityconduit state reset or /velocityconduit " +
      "state forget to manage trigger/player state.";
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

   /** How often a trigger ran for one player, and when it last did. */
   private record Run(int count, long last) {
   }

   /** Immutable, so a write can read a snapshot while a change replaces the entry. The name may be null. */
   /** @param vars M17F: the player's variables (an optional key in the file: older versions ignore it) */
   private record PlayerState(long first, long last, String name, Map<String, Run> runs, Map<String, String> vars) {
      PlayerState(long first, long last, String name, Map<String, Run> runs) {
         this(first, last, name, runs, Map.of());
      }

   }

   private final Path file;
   private final ActionSequence.Scheduler scheduler;
   private final BiConsumer<String, Throwable> onError;
   private final LongSupplier clock;
   private final Map<UUID, PlayerState> players = new ConcurrentHashMap<>();
   private final AtomicBoolean dirty = new AtomicBoolean();
   private final AtomicBoolean flushScheduled = new AtomicBoolean();
   private final Object writeLock = new Object();
   private volatile boolean closed;

   private JsonStateStore(Path file, ActionSequence.Scheduler scheduler, BiConsumer<String, Throwable> onError, LongSupplier clock) {
      this.file = file;
      this.scheduler = scheduler;
      this.onError = onError;
      this.clock = clock;
   }

   /** Opens the store and reads the file if there is one. Never throws; problems go to onError. */
   public static JsonStateStore open(Path file, ActionSequence.Scheduler scheduler, BiConsumer<String, Throwable> onError) {
      return open(file, scheduler, onError, System::currentTimeMillis);
   }

   /** Like {@link #open(Path, ActionSequence.Scheduler, BiConsumer)} with a replaceable clock (for tests). */
   public static JsonStateStore open(Path file, ActionSequence.Scheduler scheduler, BiConsumer<String, Throwable> onError, LongSupplier clock) {
      JsonStateStore store = new JsonStateStore(file, scheduler, onError, clock);
      store.load();
      return store;
   }

   private void load() {
      if (!Files.exists(this.file)) {
         return;
      }

      try {
         String text = Files.readString(this.file, StandardCharsets.UTF_8);
         JsonObject root = JsonParser.parseString(text).getAsJsonObject();
         if (root.has("players")) {
            this.loadPlayers(root.getAsJsonObject("players"));
         } else if (root.has("seen")) {
            this.loadVersion1(root.getAsJsonObject("seen"));
         } else {
            throw new IllegalStateException("missing 'players' object");
         }
         // Upgrade existing state files with the embedded warning without changing their player data.
         if (!root.has("_warning")) {
            this.markDirty();
         }
      } catch (Exception e) {
         this.players.clear();
         this.moveAside(e);
      }
   }

   private void loadPlayers(JsonObject entries) {
      for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
         try {
            UUID id = UUID.fromString(entry.getKey());
            JsonObject object = entry.getValue().getAsJsonObject();
            long first = object.get("first").getAsLong();
            long last = object.has("last") ? object.get("last").getAsLong() : first;
            Map<String, Run> runs = new HashMap<>();
            if (object.has("triggers")) {
               for (Map.Entry<String, JsonElement> run : object.getAsJsonObject("triggers").entrySet()) {
                  JsonObject details = run.getValue().getAsJsonObject();
                  runs.put(run.getKey(), new Run(details.get("count").getAsInt(), details.get("last").getAsLong()));
               }
            }

            this.players.put(id, new PlayerState(first, last, readName(object), Map.copyOf(runs), readVars(object)));
         } catch (RuntimeException e) {
            this.onError.accept(Messages.server("log.state.invalidEntry", "fileName", this.file.getFileName(), "key", entry.getKey()), e);
         }
      }
   }

   /** M17F: the optional "vars" of an entry; a bad name or value is skipped, never the whole entry. */
   private static Map<String, String> readVars(JsonObject object) {
      if (!object.has("vars") || !object.get("vars").isJsonObject()) {
         return Map.of();
      }

      Map<String, String> vars = new HashMap<>();
      for (Map.Entry<String, JsonElement> var : object.getAsJsonObject("vars").entrySet()) {
         if (vars.size() >= PlayerVars.MAX_PER_PLAYER) {
            break;
         }

         JsonElement value = var.getValue();
         if (PlayerVars.validName(var.getKey()) && value.isJsonPrimitive()) {
            String text = value.getAsString();
            vars.put(var.getKey(), text.length() > PlayerVars.MAX_VALUE ? text.substring(0, PlayerVars.MAX_VALUE) : text);
         }
      }

      return Map.copyOf(vars);
   }

   /** The optional "name" of an entry; a missing or odd value must not cost the whole entry. */
   private static String readName(JsonObject object) {
      try {
         JsonElement element = object.get("name");
         return element == null || element.isJsonNull() ? null : element.getAsString();
      } catch (RuntimeException e) {
         return null;
      }
   }

   /** Version 1 only knew when a player was first seen; that time is also used as "last seen". */
   private void loadVersion1(JsonObject entries) {
      for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
         try {
            long first = entry.getValue().getAsLong();
            this.players.put(UUID.fromString(entry.getKey()), new PlayerState(first, first, null, Map.of()));
         } catch (RuntimeException e) {
            this.onError.accept(Messages.server("log.state.invalidEntry", "fileName", this.file.getFileName(), "key", entry.getKey()), e);
         }
      }

      Path backup = this.file.resolveSibling(this.file.getFileName() + ".v1-backup");
      try {
         if (!Files.exists(backup)) {
            Files.copy(this.file, backup);
         }
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.state.backupFailed", "fileName", backup.getFileName()), e);
      }

      this.markDirty();
   }

   /** Keeps the unreadable file for inspection instead of overwriting it on the next write. */
   private void moveAside(Exception cause) {
      Path backup = this.file.resolveSibling(this.file.getFileName() + ".corrupt-" + System.currentTimeMillis());
      try {
         Files.move(this.file, backup);
         this.onError.accept(
            Messages.server("log.state.movedAside", "fileName", this.file.getFileName(), "backup", backup.getFileName()),
            cause
         );
      } catch (Exception moveError) {
         this.onError.accept(Messages.server("log.state.overwrite", "fileName", this.file.getFileName()), moveError);
      }
   }

   private void markDirty() {
      this.dirty.set(true);
      this.scheduleFlush();
   }

   @Override
   public boolean markSeen(UUID id) {
      long now = this.clock.getAsLong();
      boolean added = this.players.putIfAbsent(id, new PlayerState(now, now, null, Map.of())) == null;
      if (added) {
         this.markDirty();
      }

      return added;
   }

   @Override
   public boolean hasSeen(UUID id) {
      return this.players.containsKey(id);
   }

   @Override
   public int seenCount() {
      return this.players.size();
   }

   @Override
   public void touch(UUID id) {
      long now = this.clock.getAsLong();
      this.players.compute(id, (key, state) -> state == null ? new PlayerState(now, now, null, Map.of()) : new PlayerState(state.first(), now, state.name(), state.runs(), state.vars()));
      this.markDirty();
   }

   @Override
   public void rememberName(UUID id, String name) {
      if (name == null || name.isBlank()) {
         return;
      }

      boolean[] changed = {false};
      this.players.computeIfPresent(id, (key, state) -> {
         if (name.equals(state.name())) {
            return state;
         }

         changed[0] = true;
         return new PlayerState(state.first(), state.last(), name, state.runs(), state.vars());
      });
      if (changed[0]) {
         this.markDirty();
      }
   }

   @Override
   public List<UUID> findByName(String name) {
      if (name == null || name.isBlank()) {
         return List.of();
      }

      List<Map.Entry<UUID, PlayerState>> matches = new ArrayList<>();
      for (Map.Entry<UUID, PlayerState> entry : this.players.entrySet()) {
         String stored = entry.getValue().name();
         if (stored != null && stored.equalsIgnoreCase(name)) {
            matches.add(entry);
         }
      }

      matches.sort((a, b) -> Long.compare(b.getValue().last(), a.getValue().last()));
      return matches.stream().map(Map.Entry::getKey).toList();
   }

   @Override
   public long lastSeen(UUID id) {
      PlayerState state = this.players.get(id);
      return state == null ? -1L : state.last();
   }

   @Override
   public String var(UUID id, String name) {
      PlayerState state = this.players.get(id);
      return state == null ? null : state.vars().get(name);
   }

   @Override
   public Map<String, String> vars(UUID id) {
      PlayerState state = this.players.get(id);
      return state == null ? Map.of() : state.vars();
   }

   @Override
   public PlayerVars.Change changeVar(UUID id, String name, PlayerVars.Op op, String value) {
      long now = this.clock.getAsLong();
      PlayerVars.Change[] result = new PlayerVars.Change[1];
      this.players.compute(id, (key, state) -> {
         PlayerState current = state == null ? new PlayerState(now, now, null, Map.of()) : state;
         PlayerVars.Change change = PlayerVars.apply(current.vars(), name, op, value);
         result[0] = change;
         if (!change.ok() || change.vars().equals(current.vars())) {
            return state == null && !change.ok() ? null : current;
         }

         return new PlayerState(current.first(), current.last(), current.name(), current.runs(), change.vars());
      });
      if (result[0].ok()) {
         this.markDirty();
      }

      return result[0];
   }

   @Override
   public boolean tryClaim(UUID id, String trigger, long cooldownMillis, int maxTimes) {
      long now = this.clock.getAsLong();
      boolean[] allowed = {false};
      this.players.compute(id, (key, state) -> {
         PlayerState current = state == null ? new PlayerState(now, now, null, Map.of()) : state;
         Run previous = current.runs().get(trigger);
         int count = previous == null ? 0 : previous.count();
         if (maxTimes > 0 && count >= maxTimes) {
            return current;
         }

         if (cooldownMillis > 0 && previous != null && now - previous.last() < cooldownMillis) {
            return current;
         }

         Map<String, Run> runs = new HashMap<>(current.runs());
         runs.put(trigger, new Run(count + 1, now));
         allowed[0] = true;
         return new PlayerState(current.first(), current.last(), current.name(), Map.copyOf(runs), current.vars());
      });
      if (allowed[0]) {
         this.markDirty();
      }

      return allowed[0];
   }

   @Override
   public int runCount(UUID id, String trigger) {
      PlayerState state = this.players.get(id);
      Run run = state == null ? null : state.runs().get(trigger);
      return run == null ? 0 : run.count();
   }

   @Override
   public boolean resetTriggers(UUID id, String trigger) {
      boolean[] changed = {false};
      this.players.computeIfPresent(id, (key, state) -> {
         if (trigger == null) {
            if (state.runs().isEmpty()) {
               return state;
            }

            changed[0] = true;
            return new PlayerState(state.first(), state.last(), state.name(), Map.of(), state.vars());
         }

         if (!state.runs().containsKey(trigger)) {
            return state;
         }

         Map<String, Run> runs = new HashMap<>(state.runs());
         runs.remove(trigger);
         changed[0] = true;
         return new PlayerState(state.first(), state.last(), state.name(), Map.copyOf(runs), state.vars());
      });
      if (changed[0]) {
         this.markDirty();
      }

      return changed[0];
   }

   @Override
   public boolean forget(UUID id) {
      boolean removed = this.players.remove(id) != null;
      if (removed) {
         this.markDirty();
      }

      return removed;
   }

   @Override
   public int prune(long cutoffMillis, Predicate<UUID> online) {
      int[] removed = {0};

      for (UUID id : this.players.keySet()) {
         if (online.test(id)) {
            continue;
         }

         this.players.computeIfPresent(id, (key, state) -> {
            if (state.last() < cutoffMillis) {
               removed[0]++;
               return null;
            }

            return state;
         });
      }

      if (removed[0] > 0) {
         this.markDirty();
      }

      return removed[0];
   }

   private void scheduleFlush() {
      if (!this.closed && this.flushScheduled.compareAndSet(false, true)) {
         this.scheduler.schedule(FLUSH_DELAY_MILLIS, () -> {
            this.flushScheduled.set(false);
            this.flush();
         });
      }
   }

   @Override
   public void flush() {
      synchronized (this.writeLock) {
         if (!this.dirty.compareAndSet(true, false)) {
            return;
         }

         try {
            this.write(new TreeMap<>(this.players));
         } catch (Exception e) {
            this.dirty.set(true);
            this.onError.accept(Messages.server("log.state.saveFailed", "fileName", this.file.getFileName()), e);
            this.scheduleFlush();
         }
      }
   }

   private void write(Map<UUID, PlayerState> snapshot) throws Exception {
      JsonObject entries = new JsonObject();
      snapshot.forEach((id, state) -> {
         JsonObject object = new JsonObject();
         object.addProperty("first", state.first());
         object.addProperty("last", state.last());
         if (state.name() != null) {
            object.addProperty("name", state.name());
         }

         if (!state.runs().isEmpty()) {
            JsonObject triggers = new JsonObject();
            new TreeMap<>(state.runs()).forEach((name, run) -> {
               JsonObject details = new JsonObject();
               details.addProperty("count", run.count());
               details.addProperty("last", run.last());
               triggers.add(name, details);
            });
            object.add("triggers", triggers);
         }

         if (!state.vars().isEmpty()) {
            JsonObject vars = new JsonObject();
            new TreeMap<>(state.vars()).forEach(vars::addProperty);
            object.add("vars", vars);
         }

         entries.add(id.toString(), object);
      });
      JsonObject root = new JsonObject();
      root.addProperty("version", VERSION);
      root.addProperty("_warning", WARNING);
      root.add("players", entries);

      Path parent = this.file.toAbsolutePath().getParent();
      if (parent != null) {
         Files.createDirectories(parent);
      }

      Path temporary = this.file.resolveSibling(this.file.getFileName() + ".tmp");
      Files.writeString(temporary, GSON.toJson(root), StandardCharsets.UTF_8);
      try {
         Files.move(temporary, this.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
         Files.move(temporary, this.file, StandardCopyOption.REPLACE_EXISTING);
      }
   }

   @Override
   public void close() {
      this.closed = true;
      this.flush();
   }
}
