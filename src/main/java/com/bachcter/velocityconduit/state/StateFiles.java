package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.InternalFiles;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.i18n.Messages;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.function.LongSupplier;

/**
 * Opens the players' state: the database {@code state.db}, or {@code state.json} where the database cannot be used (a
 * system without SQLite in the jar, a server that lets no native library run, a file another process holds). Whatever
 * is written to {@code state.json} in the meantime is taken over as soon as the database can be used again.
 */
public final class StateFiles {
   /** {@code -Dvelocityconduit.state=json} on the proxy's command line keeps the players in state.json in any case. */
   public static final String PROPERTY = "velocityconduit.state";
   private static final String DATABASE = "state.db";

   /** Where the store says what happened. */
   public interface Report {
      void info(String message);

      void warning(String message);

      void error(String message, Throwable cause);
   }

   /** {@code state.json} is there and cannot be read, so the database cannot be filled from it. */
   static final class Unreadable extends IOException {
      private static final long serialVersionUID = 1L;

      Unreadable(IOException cause) {
         super(cause);
      }
   }

   private StateFiles() {
   }

   /**
    * Opens the store. Never throws.
    *
    * @param json {@code state.json}; the database lies beside it
    */
   public static StateStore open(Path json, ActionSequence.Scheduler scheduler, Report report) {
      return open(json, scheduler, report, System::currentTimeMillis);
   }

   /** Like {@link #open(Path, ActionSequence.Scheduler, Report)} with a replaceable clock (for tests). */
   public static StateStore open(Path json, ActionSequence.Scheduler scheduler, Report report, LongSupplier clock) {
      Path database = json.resolveSibling(DATABASE);
      boolean isCopy = isFilled(database) && Files.exists(json); // looked at before the attempt, which may create one
      String reason;
      if ("json".equalsIgnoreCase(System.getProperty(PROPERTY, ""))) {
         reason = Messages.server("log.state.reason.property", "property", PROPERTY);
      } else {
         try {
            return SqliteStateStore.open(database, json, scheduler, report, clock, SqliteStateStore.IN_MEMORY);
         } catch (Unreadable e) {
            return JsonStateStore.open(json, scheduler, report::error, clock); // tries again, and says all there is to say
         } catch (SqliteLibrary.Unusable e) {
            reason = e.getMessage();
         } catch (Exception | LinkageError | OutOfMemoryError e) {
            Throwable cause = e instanceof StateException && e.getCause() != null ? e.getCause() : e;
            reason = isBusy(cause) ? Messages.server("log.state.reason.busy") : String.valueOf(cause);
         }
      }

      report.warning(Messages.server(isCopy ? "log.state.fallbackToCopy" : "log.state.fallback",
         "fileName", json.getFileName(), "database", DATABASE, "reason", reason, "time", time(json)));
      return JsonStateStore.open(json, scheduler, report::error, clock);
   }

   /** What VelocityConduit notes for itself: in the same database, or in a small file where there is none. */
   public static Notes notes(StateStore store, Path dataDirectory) {
      return store instanceof SqliteStateStore database ? database.notes()
         : new JsonNotes(dataDirectory, isFilled(InternalFiles.directory(dataDirectory).resolve(DATABASE)));
   }

   /** An attempt that failed at once leaves an empty file. */
   private static boolean isFilled(Path file) {
      try {
         return Files.size(file) > 0;
      } catch (IOException e) {
         return false;
      }
   }

   private static boolean isBusy(Throwable e) {
      return e instanceof java.sql.SQLException sql && (sql.getErrorCode() == 5 || sql.getErrorCode() == 6);
   }

   /** When a file was last written, for a message. */
   static String time(Path file) {
      try {
         return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(Instant.ofEpochMilli(Files.getLastModifiedTime(file).toMillis()).atZone(ZoneId.systemDefault()));
      } catch (IOException e) {
         return "?";
      }
   }
}
