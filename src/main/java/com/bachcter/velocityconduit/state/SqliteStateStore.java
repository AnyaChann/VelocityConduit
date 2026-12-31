package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.i18n.Messages;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * A {@link StateStore} in a SQLite database with one row per player. Made for a proxy that runs for years and knows
 * hundreds of thousands of players (M40f). The same file holds the {@link Notes}.
 *
 * <ul>
 *   <li>Only players somebody asked about lately are in memory, so neither memory nor the start grows with the number of
 *       known players.
 *   <li>A change is made in memory and saved a moment later, all of them in one transaction. Whenever the proxy is
 *       killed, the file holds everything up to the last save.
 *   <li>{@code state.json} stays beside it as a copy in the form older versions know, written once a day and when the
 *       proxy stops. An older version goes on from it, and so does this one when the database is lost, damaged or cannot
 *       be used here. If anything else has written it since, its players are taken over on the next start.
 *   <li>One connection for one thread at a time, each time for a moment. No other process can open the file meanwhile.
 * </ul>
 */
public final class SqliteStateStore extends AbstractStateStore {
   /** How many players stay in memory: more than are on one proxy at a time, at about 500 bytes each. */
   static final int IN_MEMORY = 10_000;
   /** And fewer when they have many variables: together they take an eighth of the proxy's memory at most, 64 MB of 512. */
   private static final long ROOM = Math.max(32L << 20, Math.min(256L << 20, Runtime.getRuntime().maxMemory() / 8L));
   private static final int SCHEMA = 1;
   private static final int PAGE = 500;
   private static final int BUSY_MILLIS = 5000;
   private static final long COPY_EVERY = Duration.ofDays(1).toMillis();
   private static final long COPY_AFTER_REMOVAL = Duration.ofMinutes(1).toMillis();
   private static final long COPY_RETRY = Duration.ofMinutes(10).toMillis();
   private static final long REPORT_READ_FAILURE_EVERY = Duration.ofMinutes(1).toMillis();
   private static final String COPY_WARNING =
      "This is a copy of state.db, for reading and for older versions of VelocityConduit. It is written once a day and " +
      "when the proxy stops. Changing it here changes nothing: use /velocityconduit state reset or forget.";

   /** A player in memory. {@code state} is null for one who was forgotten while the file does not know it yet. */
   private static final class Kept {
      final PlayerState state;
      final boolean saved;
      final int bytes;
      volatile boolean used = true;

      Kept(PlayerState state, boolean saved) {
         this.state = state;
         this.saved = saved;
         this.bytes = state == null ? 0 : state.bytes();
      }
   }

   /** One row; its JSON columns are only looked into when somebody needs them. */
   private record Row(UUID id, long first, long last, String name, String runs, String vars, long played) {
      PlayerState state() {
         return new PlayerState(this.first, this.last, this.name,
            this.runs == null ? Map.of() : StateJson.runs(JsonParser.parseString(this.runs).getAsJsonObject()),
            this.vars == null ? Map.of() : StateJson.vars(JsonParser.parseString(this.vars)), this.played);
      }
   }

   private interface Work {
      void run() throws Exception;
   }

   private interface Question<T> {
      T ask() throws SQLException;
   }

   private static final String SELECT = "SELECT id, first, last, name, runs, vars, played FROM players WHERE id = ?";
   private static final String SELECT_PAGE = "SELECT id, first, last, name, runs, vars, played FROM players WHERE id >= ? ORDER BY id LIMIT " + PAGE;
   private static final String SELECT_NAME = "SELECT id, last FROM players WHERE name = ?";
   private static final String SELECT_NAMES = "SELECT name FROM players WHERE name >= ?1 AND name < ?2 ORDER BY name LIMIT ?3";
   private static final String DELETE = "DELETE FROM players WHERE id = ?";
   private static final String SELECT_NOTE = "SELECT text FROM notes WHERE name = ?";
   private static final String SELECT_NOTE_NAMES = "SELECT name FROM notes WHERE substr(name, 1, length(?1)) = ?1 ORDER BY name";
   private static final String DELETE_NOTE = "DELETE FROM notes WHERE name = ?";
   private static final String UPSERT_NOTE = "INSERT INTO notes(name, text) VALUES(?, ?) ON CONFLICT(name) DO UPDATE SET text = excluded.text";
   private static final String UPSERT = "INSERT INTO players(id, first, last, name, runs, vars, played) VALUES(?, ?, ?, ?, ?, ?, ?)"
      + " ON CONFLICT(id) DO UPDATE SET first = excluded.first, last = excluded.last, name = excluded.name, runs = excluded.runs, vars = excluded.vars, played = excluded.played";

   private final Path file;
   private final Path json;
   private final StateFiles.Report report;
   private final int inMemory;
   private final long room;
   private final ConcurrentHashMap<UUID, Kept> players = new ConcurrentHashMap<>();
   /** What {@link #players} take together, by {@link PlayerState#bytes}. */
   private final AtomicLong bytes = new AtomicLong();
   private final AtomicInteger known = new AtomicInteger();
   /** Also the lock of everything that uses it. Never touch {@link #players} while holding it. */
   private final Connection db;
   private final Map<String, PreparedStatement> statements = new HashMap<>();
   private volatile boolean readable = true;
   private volatile long readFailureReported;
   private long copiedAt;
   private long copyDue;
   private boolean changedSinceCopy;

   private SqliteStateStore(Path file, Path json, Connection db, ActionSequence.Scheduler scheduler, StateFiles.Report report, LongSupplier clock, int inMemory) {
      super(String.valueOf(file.getFileName()), scheduler, report::error, clock);
      this.file = file;
      this.json = json;
      this.db = db;
      this.report = report;
      this.inMemory = inMemory;
      this.room = ROOM / IN_MEMORY * inMemory;
   }

   // ---------------------------------------------------------------- opening

   /**
    * Opens the database, creating it from {@code json} when there is none yet.
    *
    * @param inMemory how many players may stay in memory
    * @throws Exception when it cannot be used here and now; nothing was changed then
    */
   public static SqliteStateStore open(Path file, Path json, ActionSequence.Scheduler scheduler, StateFiles.Report report, LongSupplier clock, int inMemory) throws Exception {
      SqliteLibrary.load(file.resolveSibling("native"));
      Files.createDirectories(file.toAbsolutePath().getParent());
      boolean killed = Files.exists(beside(file, "-wal"));
      Connection db;
      try {
         db = connect(file);
      } catch (SQLException e) {
         if (!isDamage(e)) {
            throw e;
         }

         moveAside(file, e, report);
         db = connect(file);
      }

      try {
         SqliteStateStore store = new SqliteStateStore(file, json, db, scheduler, report, clock, inMemory);
         store.changedSinceCopy = killed;
         store.prepare();
         return store;
      } catch (Exception | LinkageError | OutOfMemoryError e) {
         quietly(db::close);
         throw e;
      }
   }

   /** A new file may only be read by whoever runs the proxy; SQLite gives the files beside it the same rights. */
   private static void forOwnerOnly(Path file) {
      try {
         if (!Files.exists(file)) {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
         }
      } catch (UnsupportedOperationException | IOException e) {
         // no such rights here (Windows), or nothing can be written at all, which opening it will tell
      }
   }

   private static Path beside(Path file, String suffix) {
      return file.resolveSibling(file.getFileName() + suffix);
   }

   /** Opens the file, takes it for this process alone and makes sure that all of it can be read. */
   private static Connection connect(Path file) throws SQLException {
      forOwnerOnly(file);
      Properties settings = new Properties();
      settings.setProperty("busy_timeout", String.valueOf(BUSY_MILLIS)); // a proxy that is still stopping lets go of it
      Connection db = org.sqlite.JDBC.createConnection("jdbc:sqlite:" + file.toAbsolutePath(), settings);
      try (Statement statement = db.createStatement()) {
         // exclusive before the first use: then the write-ahead log needs no memory shared through a second file, which
         // not every disk can do (network folders, some containers)
         statement.execute("PRAGMA locking_mode=EXCLUSIVE");
         statement.execute("PRAGMA journal_mode=WAL");
         statement.execute("PRAGMA synchronous=NORMAL");
         statement.execute("PRAGMA secure_delete=ON"); // a forgotten player is overwritten, not only unlinked
         try (ResultSet result = statement.executeQuery("PRAGMA quick_check(1)")) {
            String verdict = result.next() ? result.getString(1) : "no answer";
            if (!"ok".equals(verdict)) {
               throw new SQLException(verdict, null, CORRUPT);
            }
         }

         return db;
      } catch (SQLException e) {
         quietly(db::close);
         throw e;
      }
   }

   private static final int CORRUPT = 11;
   private static final int NOT_A_DATABASE = 26;

   private static boolean isDamage(SQLException e) {
      return e.getErrorCode() == CORRUPT || e.getErrorCode() == NOT_A_DATABASE;
   }

   private static void moveAside(Path file, SQLException damage, StateFiles.Report report) throws IOException {
      Path backup = beside(file, ".corrupt-" + System.currentTimeMillis());
      Files.move(file, backup);
      Path log = beside(file, "-wal");
      if (Files.exists(log)) {
         Files.move(log, beside(backup, "-wal")); // SQLite's own tools need both to rescue what is left
      }

      report.error(Messages.server("log.state.databaseMovedAside", "fileName", file.getFileName(), "backup", backup.getFileName()), damage);
   }

   private void prepare() throws Exception {
      int schema = (int) this.number("PRAGMA user_version");
      if (schema > SCHEMA) {
         throw new SqliteLibrary.Unusable(Messages.server("log.state.reason.newer"), null);
      }

      boolean isNew = schema == 0;
      StateJson.Found[] found = {null};
      int[] taken = {0};
      String time = StateFiles.time(this.json);
      // one transaction: a start that is cut short leaves an empty file, and the next one begins again
      this.transaction(() -> {
         if (isNew) {
            this.execute("CREATE TABLE players(id BLOB PRIMARY KEY, first INTEGER NOT NULL, last INTEGER NOT NULL, name TEXT COLLATE NOCASE, runs TEXT, vars TEXT) WITHOUT ROWID");
            this.execute("CREATE TABLE meta(name TEXT PRIMARY KEY, value INTEGER) WITHOUT ROWID");
         }

         this.execute("CREATE TABLE IF NOT EXISTS notes(name TEXT PRIMARY KEY, text TEXT NOT NULL)");
         if (this.number("SELECT count(*) FROM pragma_table_info('players') WHERE name = 'played'") == 0L) {
            // M43e: an older version names the columns it knows, so it can go on with this file and leaves this one alone
            this.execute("ALTER TABLE players ADD COLUMN played INTEGER NOT NULL DEFAULT 0");
         }

         this.copiedAt = this.number("SELECT max(value) FROM meta WHERE name = 'copied_at'");
         found[0] = this.takeOver(isNew, taken);
         if (isNew) {
            this.execute("CREATE INDEX players_name ON players(name)"); // after the players: much faster
            this.execute("PRAGMA user_version = " + SCHEMA);
         }
      });
      this.known.set((int) this.number("SELECT count(*) FROM players"));
      this.execute("PRAGMA wal_checkpoint(TRUNCATE)");
      this.copyDue = this.copiedAt + COPY_EVERY;
      if (found[0] != null) {
         this.tookOver(found[0], isNew, taken[0], time);
      }

      this.takeNotesOver();
   }

   /** The notes made while the database could not be used. */
   private void takeNotesOver() {
      Path file = this.json.resolveSibling(JsonNotes.FILE);
      try {
         Map<String, String> notes = JsonNotes.readAll(file);
         for (Map.Entry<String, String> note : notes.entrySet()) {
            this.notes.write(note.getKey(), note.getValue());
         }

         Files.deleteIfExists(file);
      } catch (IOException e) {
         this.report.error(Messages.server("log.state.notesNotTakenOver", "fileName", file.getFileName(), "error", String.valueOf(e)), null);
      }
   }

   /**
    * Players from state.json: all of them for a new database, later only what another version has made of our copy.
    *
    * @return what the file was, or null when there was nothing to take
    */
   private StateJson.Found takeOver(boolean isNew, int[] taken) throws Exception {
      if (!Files.exists(this.json)) {
         return null;
      }

      try {
         StateJson.Found found = StateJson.read(this.json, isNew, (id, theirs) -> {
            try {
               PlayerState ours = isNew ? null : this.row(id);
               PlayerState merged = ours == null ? theirs : PlayerState.merge(ours, theirs, this.copiedAt);
               if (!merged.equals(ours)) {
                  this.write(id, merged);
                  taken[0]++;
               }
            } catch (SQLException e) {
               throw new StateException(e);
            }
         }, (key, e) -> this.report.error(Messages.server("log.state.invalidEntry", "fileName", this.json.getFileName(), "key", key), e));
         return isNew || found.copyOf() == null ? found : null; // else it is our own copy
      } catch (IOException e) {
         if (isNew) {
            throw new StateFiles.Unreadable(e); // going on without them would make everyone a new player
         }

         this.report.error(Messages.server("log.state.notTakenOver", "fileName", this.json.getFileName(), "error", String.valueOf(e)), null);
         return null;
      }
   }

   /** The players of state.json are safe in the database: say so, and write the file again, now marked as a copy. */
   private void tookOver(StateJson.Found found, boolean isNew, int taken, String time) {
      if (found.damage() != null) {
         JsonStateStore.moveAside(this.json, found, this.report::error);
      } else if (found.version() == 1) {
         JsonStateStore.keepVersion1(this.json, this.report::error);
      }

      if (taken > 0) {
         Path json = this.json.getFileName();
         Path database = this.file.getFileName();
         if (!isNew) {
            this.report.info(Messages.server("log.state.merged", "fileName", json, "database", database, "count", taken));
         } else if (found.copyOf() == null) {
            this.report.info(Messages.server("log.state.imported", "fileName", json, "database", database, "count", taken));
         } else {
            this.report.warning(Messages.server("log.state.recovered", "fileName", json, "database", database, "count", taken, "time", time));
         }
      }

      this.copyDue = 0;
      this.changedSinceCopy = true;
      this.changed();
   }

   // ---------------------------------------------------------------- the database

   /** One use of the database, by one thread at a time. */
   private <T> T use(Question<T> question) throws SQLException {
      synchronized (this.db) {
         try {
            return question.ask();
         } catch (SQLException e) {
            this.forgetStatements();
            throw e;
         }
      }
   }

   private PreparedStatement prepared(String sql) throws SQLException {
      PreparedStatement statement = this.statements.get(sql);
      if (statement == null) {
         statement = this.db.prepareStatement(sql);
         this.statements.put(sql, statement);
      }

      return statement;
   }

   /** After an error (a full disk, a failed read) the driver has closed the statement for good: the next use needs new ones. */
   private void forgetStatements() {
      this.statements.values().forEach(statement -> quietly(statement::close));
      this.statements.clear();
   }

   private void execute(String sql) throws SQLException {
      this.use(() -> {
         try (Statement statement = this.db.createStatement()) {
            return statement.execute(sql);
         }
      });
   }

   private long number(String sql) throws SQLException {
      return this.use(() -> {
         try (Statement statement = this.db.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getLong(1) : 0L;
         }
      });
   }

   /** All of it or nothing. */
   private void transaction(Work work) throws Exception {
      synchronized (this.db) {
         try {
            this.db.setAutoCommit(false);
            work.run();
            this.db.commit();
         } catch (Exception | Error e) {
            this.forgetStatements();
            quietly(this.db::rollback); // SQLite has done it already after some errors, such as a full disk
            throw e;
         } finally {
            quietly(() -> this.db.setAutoCommit(true)); // nothing is open any more, whatever this says
         }
      }
   }

   private static void quietly(Work work) {
      try {
         work.run();
      } catch (Exception e) {
         // what matters was thrown before
      }
   }

   private static byte[] bytes(UUID id) {
      return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
   }

   private static UUID uuid(byte[] bytes) {
      ByteBuffer buffer = ByteBuffer.wrap(bytes);
      return new UUID(buffer.getLong(), buffer.getLong());
   }

   private static Row row(ResultSet row) throws SQLException {
      return new Row(uuid(row.getBytes(1)), row.getLong(2), row.getLong(3), row.getString(4), row.getString(5), row.getString(6), row.getLong(7));
   }

   private PlayerState row(UUID id) throws SQLException {
      Row row = this.use(() -> {
         PreparedStatement select = this.prepared(SELECT);
         select.setBytes(1, bytes(id));
         try (ResultSet result = select.executeQuery()) {
            return result.next() ? row(result) : null;
         }
      });
      return row == null ? null : row.state();
   }

   /** The players after {@code after} (null: from the first), in the file's own order; a few, so nobody waits long for the file. */
   private List<Row> page(UUID after) throws SQLException {
      return this.use(() -> {
         List<Row> rows = new ArrayList<>(PAGE);
         PreparedStatement select = this.prepared(SELECT_PAGE);
         // one zero more than a key is the smallest value behind it
         select.setBytes(1, after == null ? new byte[16] : Arrays.copyOf(bytes(after), 17));
         try (ResultSet result = select.executeQuery()) {
            while (result.next()) {
               rows.add(row(result));
            }
         }

         return rows;
      });
   }

   /** Only inside a {@link #transaction}. */
   private void write(UUID id, PlayerState state) throws SQLException {
      PreparedStatement statement = this.prepared(state == null ? DELETE : UPSERT);
      statement.setBytes(1, bytes(id));
      if (state != null) {
         statement.setLong(2, state.first());
         statement.setLong(3, state.last());
         text(statement, 4, state.name());
         text(statement, 5, StateJson.text(state.runs()));
         text(statement, 6, StateJson.varsText(state.vars()));
         statement.setLong(7, state.played());
      }

      statement.executeUpdate();
   }

   private static void text(PreparedStatement statement, int column, String text) throws SQLException {
      if (text == null) {
         statement.setNull(column, Types.VARCHAR);
      } else {
         statement.setString(column, text);
      }
   }

   // ---------------------------------------------------------------- notes

   private final Notes notes = new Notes() {
      @Override
      public String read(String name) throws IOException {
         return this.ask(() -> {
            PreparedStatement select = SqliteStateStore.this.prepared(SELECT_NOTE);
            select.setString(1, name);
            try (ResultSet result = select.executeQuery()) {
               return result.next() ? result.getString(1) : null;
            }
         });
      }

      @Override
      public void write(String name, String text) throws IOException {
         this.ask(() -> {
            PreparedStatement statement = SqliteStateStore.this.prepared(text == null ? DELETE_NOTE : UPSERT_NOTE);
            statement.setString(1, name);
            if (text != null) {
               statement.setString(2, text);
            }

            return statement.executeUpdate();
         });
      }

      @Override
      public List<String> names(String beginning) throws IOException {
         return this.ask(() -> {
            List<String> names = new ArrayList<>();
            PreparedStatement select = SqliteStateStore.this.prepared(SELECT_NOTE_NAMES);
            select.setString(1, beginning);
            try (ResultSet result = select.executeQuery()) {
               while (result.next()) {
                  names.add(result.getString(1));
               }
            }

            return names;
         });
      }

      private <T> T ask(Question<T> question) throws IOException {
         try {
            return SqliteStateStore.this.use(question);
         } catch (SQLException e) {
            throw new IOException(e);
         }
      }
   };

   /** What VelocityConduit notes for itself, in the same file. */
   Notes notes() {
      return this.notes;
   }

   // ---------------------------------------------------------------- players

   @Override
   public boolean available() {
      return this.readable;
   }

   /** The player as the file knows them. */
   private PlayerState read(UUID id) {
      if (this.isClosed()) {
         throw new StateException(null);
      }

      try {
         PlayerState state = this.row(id);
         this.readable = true;
         return state;
      } catch (SQLException | RuntimeException e) {
         throw this.unreadable(e);
      }
   }

   /** The file could not be read: true until it can be again, and said once a minute at most. */
   private StateException unreadable(Exception e) {
      this.readable = false;
      long now = System.nanoTime() / 1_000_000;
      if (!this.isClosed() && (this.readFailureReported == 0 || now - this.readFailureReported > REPORT_READ_FAILURE_EVERY)) {
         this.readFailureReported = now;
         this.onError.accept(Messages.server("log.state.readFailed", "fileName", this.file.getFileName()), e);
      }

      return new StateException(e);
   }

   @Override
   protected PlayerState get(UUID id) {
      Kept kept = this.players.get(id);
      if (kept == null) {
         kept = this.players.computeIfAbsent(id, key -> {
            PlayerState state = this.read(key);
            return state == null ? null : this.keep(null, new Kept(state, true));
         });
         if (kept == null) {
            return null;
         }

         this.trim();
      }

      kept.used = true;
      return kept.state;
   }

   @Override
   protected void change(UUID id, UnaryOperator<PlayerState> change) {
      boolean[] changed = {false};
      this.players.compute(id, (key, kept) -> {
         PlayerState before = kept == null ? this.read(key) : kept.state;
         PlayerState after = change.apply(before);
         if (after == before) {
            if (kept != null) {
               kept.used = true;
            }

            return kept != null || before == null ? kept : this.keep(null, new Kept(before, true));
         }

         changed[0] = true;
         if (before == null) {
            this.known.incrementAndGet();
         } else if (after == null) {
            this.known.decrementAndGet();
         }

         return this.keep(kept, new Kept(after, false));
      });
      if (changed[0]) {
         this.changed();
      }
   }

   /** Counts what the new one takes more or less than the one in its place (null: none). */
   private Kept keep(Kept before, Kept now) {
      this.bytes.addAndGet((now == null ? 0 : now.bytes) - (before == null ? 0 : before.bytes));
      return now;
   }

   /** Lets go of saved players nobody has asked about since the last time, once there are more than planned. */
   private void trim() {
      if (this.players.size() <= this.inMemory && this.bytes.get() <= this.room) {
         return;
      }

      int enough = this.inMemory * 3 / 4;
      for (boolean evenIfUsed : new boolean[] {false, true}) {
         for (Map.Entry<UUID, Kept> entry : this.players.entrySet()) {
            if (this.players.size() <= enough && this.bytes.get() <= this.room * 3 / 4) {
               return;
            }

            Kept kept = entry.getValue();
            if (kept.used && !evenIfUsed) {
               kept.used = false;
            } else if (kept.saved && this.players.remove(entry.getKey(), kept)) { // only this very object: never one that changed meanwhile
               this.keep(kept, null);
            }
         }
      }
   }

   @Override
   public int seenCount() {
      return this.known.get();
   }

   @Override
   public List<String> namesFrom(String start, int most) {
      if (start == null || start.isEmpty()) {
         return List.of();
      }

      java.util.TreeSet<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      this.players.values().forEach(kept -> {
         String name = kept.state == null ? null : kept.state.name();
         if (name != null && name.regionMatches(true, 0, start, 0, start.length())) {
            names.add(name);
         }
      });
      try {
         this.use(() -> {
            PreparedStatement select = this.prepared(SELECT_NAMES);
            select.setString(1, start);
            select.setString(2, start + Character.MAX_VALUE);
            select.setInt(3, most);
            try (ResultSet result = select.executeQuery()) {
               while (result.next()) {
                  names.add(result.getString(1));
               }
            }

            return names;
         });
         this.readable = true;
      } catch (SQLException e) {
         this.unreadable(e);
      }

      return names.stream().limit(most).toList();
   }

   @Override
   public List<UUID> findByName(String name) {
      if (name == null || name.isBlank()) {
         return List.of();
      }

      Map<UUID, Long> found = new HashMap<>();
      this.players.forEach((id, kept) -> {
         if (kept.state != null && name.equalsIgnoreCase(kept.state.name())) {
            found.put(id, kept.state.last());
         }
      });
      Map<UUID, Long> stored = new HashMap<>();
      try {
         this.use(() -> {
            PreparedStatement select = this.prepared(SELECT_NAME);
            select.setString(1, name);
            try (ResultSet result = select.executeQuery()) {
               while (result.next()) {
                  stored.put(uuid(result.getBytes(1)), result.getLong(2));
               }
            }

            return stored;
         });
         this.readable = true;
      } catch (SQLException e) {
         this.unreadable(e);
      }

      // one who is in memory was looked at above: the file may still have an old name
      stored.forEach((id, last) -> {
         if (!this.players.containsKey(id)) {
            found.putIfAbsent(id, last);
         }
      });
      return found.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).map(Map.Entry::getKey).toList();
   }

   @Override
   public int prune(long cutoffMillis, Predicate<UUID> online) {
      this.flush();
      int[] removed = {0};
      try {
         UUID after = null;
         for (List<Row> page = this.page(null); !page.isEmpty(); page = this.page(after)) {
            for (Row row : page) {
               after = row.id();
               if (row.last() < cutoffMillis && !online.test(row.id())) {
                  // asked again on the player themselves: they may have joined in this moment
                  this.change(row.id(), state -> {
                     if (state == null || state.last() >= cutoffMillis) {
                        return state;
                     }

                     removed[0]++;
                     return null;
                  });
               }
            }

            if (!this.saveNow()) {
               break; // the removed ones would only pile up in memory; the rest waits for the next time
            }
         }
      } catch (SQLException | StateException e) {
         if (!this.isClosed()) {
            this.onError.accept(Messages.server("log.state.pruneFailed"), e);
         }
      }

      return removed[0];
   }

   // ---------------------------------------------------------------- saving

   @Override
   protected void save() throws Exception {
      Map<UUID, Kept> changes = new HashMap<>();
      this.players.forEach((id, kept) -> {
         if (!kept.saved) {
            changes.put(id, kept);
         }
      });
      this.transaction(() -> {
         for (Map.Entry<UUID, Kept> change : changes.entrySet()) {
            this.write(change.getKey(), change.getValue().state);
         }
      });
      boolean[] removed = {false};
      changes.forEach((id, saved) -> {
         removed[0] |= saved.state == null;
         // one that changed again while it was written stays as it is, for the next save
         this.players.computeIfPresent(id, (key, now) -> now != saved ? now : this.keep(saved, saved.state == null ? null : new Kept(saved.state, true)));
      });
      this.trim();

      this.changedSinceCopy |= !changes.isEmpty();
      if (removed[0]) {
         this.copySoon();
      }

      this.copyWhenDue();
   }

   /** Who was forgotten must not live on in the copy until tomorrow. */
   private void copySoon() {
      long soon = this.clock.getAsLong() + COPY_AFTER_REMOVAL;
      if (soon < this.copyDue) {
         this.copyDue = soon;
         if (!this.isClosed()) {
            this.scheduler.schedule(COPY_AFTER_REMOVAL, this::copyWhenDue);
         }
      }
   }

   private synchronized void copyWhenDue() {
      if (!this.isClosed() && this.changedSinceCopy && this.clock.getAsLong() >= this.copyDue) {
         this.copy();
      }
   }

   /** Writes state.json. Players who change meanwhile are in it as they were before or after, both are right. */
   private void copy() {
      long now = this.clock.getAsLong();
      try {
         StateJson.write(this.json, String.valueOf(this.file.getFileName()), COPY_WARNING, out -> {
            UUID after = null;
            for (List<Row> page = this.page(null); !page.isEmpty(); page = this.page(after)) {
               for (Row row : page) {
                  after = row.id();
                  PlayerState state = null;
                  try {
                     state = row.state();
                  } catch (RuntimeException e) {
                     this.onError.accept(Messages.server("log.state.invalidEntry", "fileName", this.file.getFileName(), "key", after), e);
                  }

                  if (state != null) {
                     out.accept(after, state);
                  }
               }
            }
         });
         this.execute("INSERT OR REPLACE INTO meta(name, value) VALUES('copied_at', " + now + ")");
         this.copiedAt = now;
         this.copyDue = now + COPY_EVERY;
         this.changedSinceCopy = false;
      } catch (Exception | OutOfMemoryError e) {
         this.copyDue = now + COPY_RETRY;
         this.onError.accept(Messages.server("log.state.copyFailed", "fileName", this.json.getFileName(), "database", this.file.getFileName()), e);
      }
   }

   @Override
   public synchronized void close() {
      super.close();
      try {
         synchronized (this.db) {
            if (this.db.isClosed()) {
               return;
            }
         }

         if (this.changedSinceCopy) {
            this.copy();
         }

         synchronized (this.db) {
            this.db.close();
         }
      } catch (SQLException e) {
         this.onError.accept(Messages.server("log.state.saveFailed", "fileName", this.file.getFileName()), e);
      }
   }
}
