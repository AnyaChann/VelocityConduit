package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.i18n.Messages;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * A {@link StateStore} with every player in memory and one JSON file ({@link StateJson}). It was the only one up to 1.10
 * and is what the plugin falls back on where the database cannot be used ({@link StateFiles}).
 *
 * <ul>
 *   <li>Reads never touch the disk. Every save writes the whole file, so the larger it is, the less often that happens.
 *   <li>A damaged file is moved aside (never deleted), with a loud error; what could still be read from it is kept.
 *   <li>A file that cannot be read right now (in use, no access, not enough memory) is <em>not</em> damaged: it is left
 *       alone, nothing is saved over it, and until the next start the state counts as unreadable.
 * </ul>
 */
public final class JsonStateStore extends AbstractStateStore {
   private static final String WARNING =
      "WARNING: This file is managed automatically by VelocityConduit. Do not edit, rename, or delete it manually " +
      "unless you understand the format and consequences. Use /velocityconduit state reset or /velocityconduit " +
      "state forget to manage trigger/player state.";
   /** Saving takes at most this share of the time: a file that needs one second is written every 20 seconds. */
   private static final int REST_PER_SAVE = 20;

   private final Path file;
   private final Map<UUID, PlayerState> players = new ConcurrentHashMap<>();
   private volatile boolean unreadable;
   private volatile long lastSaveMillis;

   private JsonStateStore(Path file, ActionSequence.Scheduler scheduler, BiConsumer<String, Throwable> onError, LongSupplier clock) {
      super(String.valueOf(file.getFileName()), scheduler, onError, clock);
      this.file = file;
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
         StateJson.Found found = StateJson.read(this.file, true, this.players::put,
            (key, e) -> this.onError.accept(Messages.server("log.state.invalidEntry", "fileName", this.file.getFileName(), "key", key), e));
         if (found.damage() != null) {
            moveAside(this.file, found, this.onError);
         } else if (found.version() == 1) {
            keepVersion1(this.file, this.onError);
         }

         // an older file gains the warning, or its new form, without any other change
         if (found.damage() != null && found.players() > 0 || found.damage() == null && (found.version() == 1 || !found.warned())) {
            this.changed();
         }
      } catch (IOException | OutOfMemoryError e) {
         this.players.clear();
         this.unreadable = true;
         this.onError.accept(Messages.server("log.state.unreadable", "fileName", this.file.getFileName(), "error", String.valueOf(e)), e);
      }
   }

   /** Older plugin versions cannot read version 2, so the file as they knew it is kept once. */
   static void keepVersion1(Path file, BiConsumer<String, Throwable> onError) {
      Path backup = file.resolveSibling(file.getFileName() + ".v1-backup");
      try {
         if (!Files.exists(backup)) {
            Files.copy(file, backup);
         }
      } catch (Exception e) {
         onError.accept(Messages.server("log.state.backupFailed", "fileName", backup.getFileName()), e);
      }
   }

   /** Keeps a damaged file for inspection instead of overwriting it on the next save. */
   static void moveAside(Path file, StateJson.Found found, BiConsumer<String, Throwable> onError) {
      Path backup = file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis());
      try {
         Files.move(file, backup);
         onError.accept(
            found.players() == 0
               ? Messages.server("log.state.movedAside", "fileName", file.getFileName(), "backup", backup.getFileName())
               : Messages.server("log.state.movedAsidePartly", "fileName", file.getFileName(), "backup", backup.getFileName(), "count", found.players()),
            found.damage()
         );
      } catch (Exception moveError) {
         onError.accept(Messages.server("log.state.overwrite", "fileName", file.getFileName()), moveError);
      }
   }

   @Override
   public boolean available() {
      return !this.unreadable;
   }

   @Override
   protected PlayerState get(UUID id) {
      this.checkReadable();
      return this.players.get(id);
   }

   @Override
   protected void change(UUID id, UnaryOperator<PlayerState> change) {
      this.checkReadable();
      boolean[] changed = {false};
      this.players.compute(id, (key, before) -> {
         PlayerState after = change.apply(before);
         changed[0] = after != before;
         return after;
      });
      if (changed[0]) {
         this.changed();
      }
   }

   private void checkReadable() {
      if (this.unreadable) {
         throw new StateException(null);
      }
   }

   @Override
   public int seenCount() {
      return this.players.size();
   }

   @Override
   public List<String> namesFrom(String start, int most) {
      return this.players.values().stream().map(PlayerState::name).filter(name -> name != null && name.regionMatches(true, 0, start, 0, start.length()))
         .sorted(String.CASE_INSENSITIVE_ORDER).limit(most).toList();
   }

   @Override
   public List<UUID> findByName(String name) {
      if (name == null || name.isBlank()) {
         return List.of();
      }

      List<Map.Entry<UUID, PlayerState>> matches = new ArrayList<>();
      for (Map.Entry<UUID, PlayerState> entry : this.players.entrySet()) {
         if (name.equalsIgnoreCase(entry.getValue().name())) {
            matches.add(entry);
         }
      }

      matches.sort((a, b) -> Long.compare(b.getValue().last(), a.getValue().last()));
      return matches.stream().map(Map.Entry::getKey).toList();
   }

   @Override
   public int prune(long cutoffMillis, Predicate<UUID> online) {
      int[] removed = {0};
      for (UUID id : this.players.keySet()) {
         if (!online.test(id)) {
            this.players.computeIfPresent(id, (key, state) -> {
               if (state.last() < cutoffMillis) {
                  removed[0]++;
                  return null;
               }

               return state;
            });
         }
      }

      if (removed[0] > 0) {
         this.changed();
      }

      return removed[0];
   }

   @Override
   protected long saveDelay() {
      return Math.max(SAVE_DELAY_MILLIS, this.lastSaveMillis * REST_PER_SAVE);
   }

   @Override
   protected void save() throws Exception {
      long start = System.nanoTime();
      StateJson.write(this.file, null, WARNING, out -> {
         for (Map.Entry<UUID, PlayerState> player : new TreeMap<>(this.players).entrySet()) {
            out.accept(player.getKey(), player.getValue());
         }
      });
      this.lastSaveMillis = (System.nanoTime() - start) / 1_000_000;
   }
}
