package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.i18n.Messages;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import org.sqlite.SQLiteJDBCLoader;
import org.sqlite.util.LibraryLoaderUtil;

/**
 * Loads SQLite's native library from a file in the plugin's own folder, unpacked once and used again on every start.
 * Left to itself the driver unpacks a new one into the system's temporary folder each time, where some servers do not
 * let code run, and leaves it there when the proxy is killed.
 */
final class SqliteLibrary {
   private static final String PREFIX = "sqlitejdbc-";
   private static boolean loaded;

   private SqliteLibrary() {
   }

   /** @throws Unusable when this system has no library in the jar, or does not let it run */
   static synchronized void load(Path folder) throws Unusable {
      if (loaded) {
         return;
      }

      String resources = LibraryLoaderUtil.getNativeLibResourcePath();
      String system = resources.substring(resources.lastIndexOf("/native/") + "/native/".length());
      URL packed = SQLiteJDBCLoader.class.getResource(resources + "/" + LibraryLoaderUtil.getNativeLibName());
      if (packed == null) {
         throw new Unusable(Messages.server("log.state.reason.system", "system", system), null);
      }

      String name = PREFIX + SQLiteJDBCLoader.getVersion() + "-" + system.replace('/', '-') + "-" + LibraryLoaderUtil.getNativeLibName();
      Throwable first = null;
      try {
         byte[] library = read(packed);
         // the second place is for a data folder on a disk that runs no code, or with a name Java cannot hand to the system
         for (boolean temporary : new boolean[] {false, true}) {
            try {
               Path file = unpack(library, temporary ? temporary() : folder, name);
               if (temporary) {
                  file.toFile().deleteOnExit();
               }

               System.load(file.toAbsolutePath().toString());
               driverHasLibrary();
               loaded = true;
               return;
            } catch (IOException | LinkageError | RuntimeException e) {
               first = first == null ? e : first;
            }
         }
      } catch (IOException | ReflectiveOperationException e) {
         first = first == null ? e : first;
      }

      throw new Unusable(Messages.server("log.state.reason.library", "error", String.valueOf(first)), first);
   }

   private static byte[] read(URL packed) throws IOException {
      URLConnection connection = packed.openConnection();
      connection.setUseCaches(false); // a shared jar file may be closed under us (JDK-8205976)
      try (InputStream in = connection.getInputStream()) {
         return in.readAllBytes();
      }
   }

   private static Path temporary() throws IOException {
      Path folder = Files.createTempDirectory("velocityconduit-");
      folder.toFile().deleteOnExit();
      return folder;
   }

   private static Path unpack(byte[] library, Path folder, String name) throws IOException {
      Files.createDirectories(folder);
      Path file = folder.resolve(name);
      if (!Files.isRegularFile(file) || !Arrays.equals(Files.readAllBytes(file), library)) {
         Path part = Files.createTempFile(folder, name, ".tmp");
         Files.write(part, library);
         Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
      }

      // what an earlier version of the plugin unpacked; one that is still in use stays
      try (DirectoryStream<Path> others = Files.newDirectoryStream(folder, PREFIX + "*")) {
         for (Path other : others) {
            if (!other.equals(file)) {
               try {
                  Files.deleteIfExists(other);
               } catch (IOException inUse) {
                  // next time
               }
            }
         }
      }

      return file;
   }

   /**
    * The driver asks its loader before the first connection, and would load a second library of its own. Its settings for
    * that are system properties, which every other plugin with a SQLite driver would hear as well; so it is told directly.
    */
   private static void driverHasLibrary() throws ReflectiveOperationException {
      Field extracted = SQLiteJDBCLoader.class.getDeclaredField("extracted");
      extracted.setAccessible(true);
      extracted.setBoolean(null, true);
   }

   /** Why the database cannot be used here and now, in words for the log. */
   static final class Unusable extends Exception {
      private static final long serialVersionUID = 1L;

      Unusable(String reason, Throwable cause) {
         super(reason, cause);
      }
   }
}
