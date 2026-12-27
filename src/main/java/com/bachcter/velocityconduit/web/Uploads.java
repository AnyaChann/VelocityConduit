package com.bachcter.velocityconduit.web;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * What a page sends that is too large for one message: the relay takes at most 1 MiB in one frame and drops what is larger
 * without a word. The page sends it in parts of {@link #PART_BYTES}, one after another, and then names it in the header
 * {@link #HEADER} of the request it belongs to, which is then handled as if it had carried the whole body itself.
 *
 * <p>A session has one at a time. It is kept in memory only, until it is used or nothing came for {@link #IDLE_MILLIS}, and
 * all sessions together may announce at most {@link #MAX_ALL_BYTES}.
 */
final class Uploads {
   static final String PATH = "/api/upload";
   static final String HEADER = "X-VC-Upload";
   static final int PART_BYTES = 512 * 1024;
   static final int MAX_BYTES = 12 * 1024 * 1024;
   static final int MAX_ALL_BYTES = 3 * MAX_BYTES;
   static final long IDLE_MILLIS = 120_000L;

   private static final class Upload {
      private final String id = UUID.randomUUID().toString();
      private final int size;
      private final ByteArrayOutputStream data = new ByteArrayOutputStream();
      private long touched;

      Upload(int size) {
         this.size = size;
      }
   }

   private final LongSupplier clock;
   private final Map<String, Upload> bySession = new HashMap<>();

   Uploads(LongSupplier clock) {
      this.clock = clock;
   }

   /** A new upload of {@code size} bytes in place of the session's last one; empty while the others need the room. */
   synchronized Optional<String> begin(String session, int size) {
      long now = this.clock.getAsLong();
      long announced = size;
      for (Iterator<Map.Entry<String, Upload>> all = this.bySession.entrySet().iterator(); all.hasNext(); ) {
         Map.Entry<String, Upload> entry = all.next();
         if (entry.getKey().equals(session) || now - entry.getValue().touched > IDLE_MILLIS) all.remove();
         else announced += entry.getValue().size;
      }
      if (announced > MAX_ALL_BYTES) return Optional.empty();
      Upload upload = new Upload(size);
      upload.touched = now;
      this.bySession.put(session, upload);
      return Optional.of(upload.id);
   }

   /** Adds the part that starts at {@code at}. A part that is already there (its answer was lost) is taken as sent. */
   synchronized boolean add(String session, String id, int at, byte[] part) {
      Upload upload = this.find(session, id);
      if (upload == null || part.length == 0 || at < 0) return false;
      int have = upload.data.size();
      if ((long) at + part.length == have) return true;
      if (at != have || (long) have + part.length > upload.size) return false;
      upload.data.writeBytes(part);
      return true;
   }

   /** The whole content, once: it is forgotten here. Empty when a part is missing or it is gone. */
   synchronized Optional<byte[]> take(String session, String id) {
      Upload upload = this.find(session, id);
      if (upload == null || upload.data.size() != upload.size) return Optional.empty();
      this.bySession.remove(session);
      return Optional.of(upload.data.toByteArray());
   }

   synchronized void forget(String session) {
      this.bySession.remove(session);
   }

   synchronized void clear() {
      this.bySession.clear();
   }

   private Upload find(String session, String id) {
      Upload upload = this.bySession.get(session);
      if (upload == null || !upload.id.equals(id)) return null;
      long now = this.clock.getAsLong();
      if (now - upload.touched > IDLE_MILLIS) {
         this.bySession.remove(session);
         return null;
      }
      upload.touched = now;
      return upload;
   }
}
