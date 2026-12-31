package com.bachcter.velocityconduit.backend;

import com.bachcter.velocityconduit.actions.ActionSequence;
import java.net.ConnectException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * M43d: the proxy's side of {@link Wire}: the console lines for the servers behind ({@code server_command}). Each server has a
 * line of its own; what comes in while a ping is on its way goes with the next one, up to a thousand commands in one.
 *
 * <p>A command runs once or not at all. When that cannot be told, because the server stopped in between, the answer says so
 * ({@link State#UNSURE}) and it is not sent again.
 */
public final class ServerLines {
   public enum State {
      RAN,
      /** It ran, and said in red what went wrong. */
      FAILED,
      /** That server has no such command. */
      UNKNOWN,
      /** The server's own list does not allow it. */
      NOT_ALLOWED,
      ERROR,
      /** VelocityConduit is not on that server. */
      NOT_THERE,
      OTHER_SECRET,
      /** The proxy knows no secret for it. */
      NO_SECRET,
      UNREACHABLE,
      UNSURE,
      TOO_LONG,
      TOO_MANY
   }

   public record Answer(State state, String said) {
      static final Answer FINE = new Answer(State.RAN, "");
   }

   /** One ping: the address that stands in it, answered with the server's description. */
   public interface Ping {
      CompletionStage<String> ask(String server, String address);
   }

   /** The longest command that fits, in bytes. */
   public static final int LONGEST = 16_000;
   private static final int MOST_WAITING = 50_000;
   private static final int MOST_AT_ONCE = 1_000;
   private static final long PATIENCE_MILLIS = 30_000L;
   private static final long SOONEST_MILLIS = 25L;
   private static final long LATEST_MILLIS = 500L;
   private static volatile ServerLines installed;

   private final Ping ping;
   private final Function<String, String> secrets;
   private final ActionSequence.Scheduler scheduler;
   private final LongSupplier clock;
   private final Map<String, Line> lines = new ConcurrentHashMap<>();

   /** @param secrets the secret shared with a server, or null */
   public ServerLines(Ping ping, Function<String, String> secrets, ActionSequence.Scheduler scheduler, LongSupplier clock) {
      this.ping = ping;
      this.secrets = secrets;
      this.scheduler = scheduler;
      this.clock = clock;
   }

   public static void install(ServerLines lines) {
      installed = lines;
   }

   /** Those in use, or null before the plugin has started. */
   public static ServerLines all() {
      return installed;
   }

   /** Runs a command on the console of a server; the answer never fails. */
   public CompletionStage<Answer> run(String server, String command) {
      return this.of(server).add(Wire.flat(command));
   }

   /** Whether a server takes commands from here: {@link State#RAN}, or what is in the way. */
   public CompletionStage<Answer> look(String server) {
      return this.of(server).add(null);
   }

   /** The secret has changed, or the server is another one now. */
   public void forget(String server) {
      this.lines.remove(server.toLowerCase(Locale.ROOT));
   }

   private Line of(String server) {
      return this.lines.computeIfAbsent(server.toLowerCase(Locale.ROOT), one -> new Line(server));
   }

   /** @param command null when only the session is wanted */
   private static final class Item {
      final String command;
      final CompletableFuture<Answer> answer = new CompletableFuture<>();
      long number;
      /** The server has it: it is not sent again. */
      boolean taken;
      /** It was in a ping nobody answered: the server may have it. */
      boolean maybe;
      long since;

      Item(String command) {
         this.command = command;
      }
   }

   private final class Line {
      private final String server;
      private final ArrayDeque<Item> waiting = new ArrayDeque<>();
      private final Map<Long, Item> sent = new TreeMap<>();
      private final List<Long> read = new ArrayList<>();
      private byte[] secret;
      private byte[] hello;
      private byte[] id;
      private byte[] key;
      private long counter;
      private long numbers;
      private boolean busy;
      /** Somebody wants to know how it stands now. */
      private boolean renew;
      private long pause = SOONEST_MILLIS;
      /** Goes up with every ping, so that one that was planned before it is not sent as well. */
      private long pings;

      Line(String server) {
         this.server = server;
      }

      CompletionStage<Answer> add(String command) {
         Item item = new Item(command);
         if (command != null && command.getBytes(StandardCharsets.UTF_8).length > LONGEST) {
            item.answer.complete(new Answer(State.TOO_LONG, ""));
            return item.answer;
         }

         synchronized (this) {
            if (this.waiting.size() + this.sent.size() >= MOST_WAITING) {
               item.answer.complete(new Answer(State.TOO_MANY, ""));
               return item.answer;
            }

            if (command == null) {
               this.renew = true;
            }

            this.waiting.add(item);
            if (this.sent.size() >= MOST_AT_ONCE) {
               return item.answer; // no room for it yet: it goes with the ping that is planned
            }
         }

         this.go();
         return item.answer;
      }

      /** Sends the next ping, unless one is on its way. */
      private void go() {
         String address = null;
         List<Runnable> told = new ArrayList<>();
         synchronized (this) {
            if (this.busy) {
               return;
            }

            this.late(told);
            if (this.renew && this.sent.isEmpty()) {
               this.key = null;
            }

            this.renew = false;
            if (!this.waiting.isEmpty() || !this.sent.isEmpty()) {
               address = this.key == null ? this.hello(told) : this.message(told);
               this.busy = address != null;
               this.pings++;
            }
         }

         told.forEach(Runnable::run);
         if (address != null) {
            CompletionStage<String> asked;
            try {
               asked = ServerLines.this.ping.ask(this.server, address);
            } catch (RuntimeException e) {
               asked = CompletableFuture.failedFuture(e);
            }

            asked.whenComplete(this::answered);
         }
      }

      private String hello(List<Runnable> told) {
         String shared = ServerLines.this.secrets.apply(this.server);
         if (shared == null || shared.isEmpty()) {
            this.all(new Answer(State.NO_SECRET, ""), told);
            return null;
         }

         this.secret = Wire.key(shared);
         this.hello = Wire.random(16);
         return Wire.write(Wire.HELLO, this.hello, Arrays.copyOf(Wire.mac(this.secret, "hello", this.hello), 16));
      }

      private String message(List<Runnable> told) {
         StringBuilder text = new StringBuilder(String.join(",", this.read.stream().map(String::valueOf).toList()));
         int size = text.length();
         for (Item item : this.sent.values()) {
            if (!item.taken) {
               String line = "\n" + item.number + "\t" + item.command;
               size += line.getBytes(StandardCharsets.UTF_8).length;
               text.append(line);
            }
         }

         while (!this.waiting.isEmpty() && this.sent.size() < MOST_AT_ONCE) {
            Item item = this.waiting.peek();
            if (item.command == null) {
               this.waiting.poll();
               told.add(() -> item.answer.complete(Answer.FINE));
               continue;
            }

            String line = "\n" + (this.numbers + 1L) + "\t" + item.command;
            size += line.getBytes(StandardCharsets.UTF_8).length;
            if (size > Wire.MOST_LINES) {
               break;
            }

            this.waiting.poll();
            item.number = ++this.numbers;
            item.since = ServerLines.this.clock.getAsLong();
            this.sent.put(item.number, item);
            text.append(line);
         }

         if (this.sent.isEmpty()) {
            return null;
         }

         this.counter++;
         try {
            return Wire.write(Wire.LINES, this.id, Wire.number(this.counter), Wire.seal(this.key, Wire.FROM_PROXY, this.counter, text.toString()));
         } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e); // every Java has it
         }
      }

      private void answered(String said, Throwable error) {
         List<Runnable> told = new ArrayList<>();
         long wait, ping;
         synchronized (this) {
            ping = this.pings;
            this.busy = false;
            wait = this.key == null ? this.welcome(said, error, told) : this.results(said, error, told);
         }

         told.forEach(Runnable::run);
         if (wait <= 0L) {
            this.go();
         } else {
            ServerLines.this.scheduler.schedule(wait, () -> this.again(ping));
         }
      }

      private void again(long ping) {
         synchronized (this) {
            if (this.pings != ping) {
               return;
            }
         }

         this.go();
      }

      private long welcome(String said, Throwable error, List<Runnable> told) {
         if (error != null) {
            this.all(new Answer(State.UNREACHABLE, ""), told);
            return 0L;
         }

         if (Wire.kind(said) == Wire.SESSION) {
            try {
               byte[] body = Wire.body(said), theirs = Arrays.copyOf(body, 16);
               if (body.length == 32 && Wire.same(Arrays.copyOfRange(body, 16, 32), Arrays.copyOf(Wire.mac(this.secret, "welcome", this.hello, theirs), 16))) {
                  this.key = Wire.mac(this.secret, "session", this.hello, theirs);
                  this.id = Wire.number(ByteBuffer.wrap(theirs).getLong());
                  this.counter = 0L;
                  this.numbers = 0L;
                  this.read.clear();
                  this.pause = SOONEST_MILLIS;
                  return 0L;
               }
            } catch (IllegalArgumentException damaged) {
               // as if it had said nothing
            }
         }

         this.all(new Answer(Wire.kind(said) == Wire.OTHER_SECRET ? State.OTHER_SECRET : State.NOT_THERE, ""), told);
         return 0L;
      }

      private long results(String said, Throwable error, List<Runnable> told) {
         if (Wire.kind(said) == Wire.NO_SESSION) {
            this.orphans(told); // it was started anew
            this.key = null;
            return 0L;
         }

         String text = null;
         if (Wire.kind(said) == Wire.ANSWERS) {
            try {
               text = Wire.open(this.key, Wire.FROM_SERVER, this.counter, Wire.body(said));
            } catch (GeneralSecurityException | IllegalArgumentException damaged) {
               // as if it had said nothing
            }
         }

         if (text == null) {
            if (refused(error)) { // nobody was there to take it
               this.orphans(told);
               this.key = null;
               this.all(new Answer(State.UNREACHABLE, ""), told);
               return 0L;
            }

            this.sent.values().forEach(item -> item.maybe = true);
            this.pause = Math.min(LATEST_MILLIS, this.pause * 2L);
            return this.pause;
         }

         this.read.clear();
         this.sent.values().forEach(item -> item.taken = true);
         String[] lines = text.split("\n", -1);
         for (int i = 1; i < lines.length; i++) {
            String[] parts = lines[i].split("\t", 3);
            long number = Long.parseLong(parts[0]);
            this.read.add(number);
            Item item = this.sent.remove(number);
            if (item != null) {
               Answer answer = new Answer(state(parts[1]), parts[2]);
               told.add(() -> item.answer.complete(answer));
            }
         }

         boolean more = !this.waiting.isEmpty() && this.sent.size() < MOST_AT_ONCE;
         this.pause = more || lines.length > 1 ? SOONEST_MILLIS : Math.min(LATEST_MILLIS, this.pause * 2L);
         return more ? 0L : this.pause;
      }

      /** The session is over: what the server may have taken is not sent again, the rest is. */
      private void orphans(List<Runnable> told) {
         List<Item> again = new ArrayList<>();
         for (Item item : this.sent.values()) {
            if (item.taken || item.maybe) {
               told.add(() -> item.answer.complete(new Answer(State.UNSURE, "")));
            } else {
               again.add(item);
            }
         }

         this.sent.clear();
         for (int i = again.size() - 1; i >= 0; i--) {
            this.waiting.addFirst(again.get(i));
         }
      }

      /** Those nobody answered in time. */
      private void late(List<Runnable> told) {
         long now = ServerLines.this.clock.getAsLong();
         for (Iterator<Item> items = this.sent.values().iterator(); items.hasNext(); ) {
            Item item = items.next();
            if (now - item.since >= PATIENCE_MILLIS) {
               items.remove();
               told.add(() -> item.answer.complete(new Answer(State.UNSURE, "")));
            }
         }
      }

      private void all(Answer answer, List<Runnable> told) {
         this.waiting.forEach(item -> told.add(() -> item.answer.complete(answer)));
         this.waiting.clear();
      }
   }

   private static State state(String word) {
      return switch (word) {
         case "ran" -> State.RAN;
         case "failed" -> State.FAILED;
         case "unknown" -> State.UNKNOWN;
         case "not-allowed" -> State.NOT_ALLOWED;
         default -> State.ERROR;
      };
   }

   private static boolean refused(Throwable error) {
      for (Throwable one = error; one != null; one = one.getCause()) {
         if (one instanceof ConnectException) {
            return true;
         }
      }

      return false;
   }
}
