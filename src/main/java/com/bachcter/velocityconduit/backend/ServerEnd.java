package com.bachcter.velocityconduit.backend;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * M43d: the server's side of {@link Wire}, without anything of the game in it. Each line that arrives is given to
 * {@link Runner} once, also when the proxy had to send it again, and what became of it is kept until the proxy has read it.
 */
public final class ServerEnd {
   /** More than one proxy may write to a server; one that was not heard for longest makes room. */
   static final int SESSIONS = 64;
   /** Answers nobody comes for. A proxy that is there reads them within a second. */
   private static final int MOST_KEPT = 20_000;
   private static final int LONGEST_ANSWER = 500;

   /** Runs a line, later on the thread the game wants, and tells its state and what was said. */
   public interface Runner {
      void run(String command, Consumer<Result> done);
   }

   /** @param state one of {@code ran}, {@code failed}, {@code unknown}, {@code not-allowed} and {@code error} */
   public record Result(String state, String said) {
   }

   private static final class Session {
      final byte[] key;
      long counter;
      long highest;
      final Map<Long, Result> results = new LinkedHashMap<>();
      int open;

      Session(byte[] key) {
         this.key = key;
      }
   }

   private final Supplier<List<String>> secrets;
   private final Runner runner;
   private final Map<Long, Session> sessions = new LinkedHashMap<>(16, 0.75F, true) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<Long, Session> eldest) {
         return this.size() > SESSIONS;
      }
   };

   /** @param secrets those that count here */
   public ServerEnd(Supplier<List<String>> secrets, Runner runner) {
      this.secrets = secrets;
      this.runner = runner;
   }

   /** The answer to what a ping says as its address, or null when that ping is not for us. */
   public synchronized String answer(String said) {
      try {
         return switch (Wire.kind(said)) {
            case Wire.HELLO -> this.hello(Wire.body(said));
            case Wire.LINES -> this.lines(Wire.body(said));
            default -> null;
         };
      } catch (GeneralSecurityException | RuntimeException e) {
         return null; // damaged, or written by somebody who does not know the secret
      }
   }

   private String hello(byte[] body) {
      if (body.length != 32) {
         return null;
      }

      byte[] theirs = Arrays.copyOf(body, 16), proof = Arrays.copyOfRange(body, 16, 32);
      for (String secret : this.secrets.get()) {
         byte[] key = Wire.key(secret);
         if (Wire.same(proof, Arrays.copyOf(Wire.mac(key, "hello", theirs), 16))) {
            byte[] ours = Wire.random(16);
            this.sessions.put(ByteBuffer.wrap(ours).getLong(), new Session(Wire.mac(key, "session", theirs, ours)));
            return Wire.write(Wire.SESSION, ours, Arrays.copyOf(Wire.mac(key, "welcome", theirs, ours), 16));
         }
      }

      return Wire.write(Wire.OTHER_SECRET);
   }

   private String lines(byte[] body) throws GeneralSecurityException {
      ByteBuffer read = ByteBuffer.wrap(body);
      Session session = this.sessions.get(read.getLong());
      if (session == null) {
         return Wire.write(Wire.NO_SESSION);
      }

      long counter = read.getLong();
      if (counter <= session.counter) {
         return null; // seen before
      }

      String text = Wire.open(session.key, Wire.FROM_PROXY, counter, Arrays.copyOfRange(body, 16, body.length));
      session.counter = counter;
      String[] lines = text.split("\n", -1);
      if (!lines[0].isEmpty()) {
         for (String read1 : lines[0].split(",")) {
            session.results.remove(Long.parseLong(read1));
         }
      }

      for (int i = 1; i < lines.length; i++) {
         int tab = lines[i].indexOf('\t');
         long number = Long.parseLong(lines[i].substring(0, tab));
         if (number > session.highest) {
            session.highest = number;
            session.open++;
            this.runner.run(lines[i].substring(tab + 1), result -> this.done(session, number, result));
         }
      }

      StringBuilder back = new StringBuilder().append(session.open);
      int size = 0;
      for (Map.Entry<Long, Result> one : session.results.entrySet()) {
         String line = "\n" + one.getKey() + "\t" + one.getValue().state() + "\t" + one.getValue().said();
         size += line.getBytes(StandardCharsets.UTF_8).length;
         if (size > Wire.MOST_ANSWERS) {
            break; // the others with the next one
         }

         back.append(line);
      }

      return Wire.write(Wire.ANSWERS, Wire.seal(session.key, Wire.FROM_SERVER, counter, back.toString()));
   }

   private synchronized void done(Session session, long number, Result result) {
      session.open--;
      String said = result.said() == null ? "" : Wire.flat(result.said());
      session.results.put(number, new Result(result.state(), said.length() > LONGEST_ANSWER ? said.substring(0, LONGEST_ANSWER) + "…" : said));
      if (session.results.size() > MOST_KEPT) {
         session.results.remove(session.results.keySet().iterator().next());
      }
   }
}
