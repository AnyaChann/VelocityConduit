package com.bachcter.velocityconduit;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.velocitypowered.api.command.CommandSource;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * {@code /velocityconduit debug}: what VelocityConduit decides, live, while an admin looks for why something did or did
 * not happen. Each trigger decision as it is made (ran, or skipped / failed / stopped and why: the same reasons as
 * {@code /velocityconduit history}), each command run (who, with which arguments) and each action of a command that
 * fails. It can watch everything or one player, trigger or command. Lines go to the console in the server's language
 * and to the admin who turned it on, in theirs. A second with more than {@link #LINES_A_SECOND} of them says how many it
 * left out. It switches itself off after {@link #AUTO_OFF_MILLIS}, and is off after a restart.
 *
 * <p>Commands and action sequences are built by factories with no reference to the plugin, so they reach the monitor
 * through {@link #active()}; the regression harnesses run them with none installed.
 */
public final class DebugMonitor {
   /** Debug switches itself off after this long, so it is never left on by accident. */
   public static final long AUTO_OFF_MILLIS = 30L * 60_000L;
   /** M40f: the most lines shown in one second. With a thousand players online, one reminder would write a thousand. */
   public static final int LINES_A_SECOND = 50;

   public enum Scope {
      ALL, PLAYER, TRIGGER, COMMAND;

      public String id() {
         return this.name().toLowerCase(Locale.ROOT);
      }
   }

   /** What is watched, by whom ({@code watcher} null: the console only), and until when. */
   public record Watch(Scope scope, String name, UUID watcher, String watcherName, long until) {
      /** What is watched, in words: "everything", "player Steve", "trigger on-join", "command welcome". */
      public Text what() {
         return switch (this.scope) {
            case ALL -> Text.of("log.debug.what.all");
            case PLAYER -> Text.of("log.debug.what.player", "name", this.name);
            case TRIGGER -> Text.of("log.debug.what.trigger", "name", this.name);
            case COMMAND -> Text.of("log.debug.what.command", "name", this.name);
         };
      }

      boolean sees(Scope kind, String target, UUID playerId, String player) {
         return switch (this.scope) {
            case ALL -> true;
            case PLAYER -> player != null && player.equalsIgnoreCase(this.name)
               || playerId != null && playerId.toString().equalsIgnoreCase(this.name);
            case TRIGGER, COMMAND -> this.scope == kind && target != null && target.equalsIgnoreCase(this.name);
         };
      }
   }

   /** Runs a task once after a delay; the returned action cancels it. */
   public interface Timer {
      Runnable schedule(long delayMillis, Runnable task);
   }

   private static volatile DebugMonitor active;

   private final Consumer<String> console;
   private final Function<UUID, Optional<? extends CommandSource>> players;
   private final Timer timer;
   private final LongSupplier clock;
   private volatile Watch watch;
   private Runnable cancelAutoOff;
   /** The second the last line belongs to, how many it has had, and how many were left out since that was last said. */
   private long second;
   private int lines;
   private int leftOut;

   public DebugMonitor(Consumer<String> console, Function<UUID, Optional<? extends CommandSource>> players, Timer timer, LongSupplier clock) {
      this.console = Objects.requireNonNull(console, "console");
      this.players = Objects.requireNonNull(players, "players");
      this.timer = Objects.requireNonNull(timer, "timer");
      this.clock = Objects.requireNonNull(clock, "clock");
   }

   /** The monitor commands and sequences report to; null when none is installed. */
   public static DebugMonitor active() {
      return active;
   }

   public static void install(DebugMonitor monitor) {
      active = monitor;
   }

   public boolean isEnabled() {
      return this.watch != null;
   }

   public Watch watch() {
      return this.watch;
   }

   /**
    * Turns debug on, or changes what it watches, for {@link #AUTO_OFF_MILLIS} from now. {@code watcher} also gets the
    * lines in chat; null for the console.
    */
   public synchronized Watch enable(Scope scope, String name, UUID watcher, String watcherName) {
      Scope chosen = scope == null ? Scope.ALL : scope;
      String target = chosen == Scope.ALL ? "" : Objects.requireNonNullElse(name, "").trim();
      if (this.cancelAutoOff != null) {
         this.cancelAutoOff.run();
      }

      Watch next = new Watch(chosen, target, watcher, watcherName, this.clock.getAsLong() + AUTO_OFF_MILLIS);
      this.watch = next;
      this.cancelAutoOff = this.timer.schedule(AUTO_OFF_MILLIS, () -> this.expire(next));
      this.console.accept(Messages.server("log.debug.on", "what", next.what(), "who", watcherName == null ? Text.of("log.debug.console") : watcherName,
         "minutes", AUTO_OFF_MILLIS / 60_000L));
      return next;
   }

   /** Turns debug off; false when it was already off. */
   public synchronized boolean disable() {
      if (this.watch == null) {
         return false;
      }

      this.stop();
      this.console.accept(Messages.server("log.debug.off"));
      return true;
   }

   private synchronized void expire(Watch expected) {
      if (this.watch != expected) {
         return;
      }

      this.stop();
      Text line = Text.of("log.debug.expired", "minutes", AUTO_OFF_MILLIS / 60_000L);
      this.console.accept(Messages.server(line));
      if (expected.watcher() != null) {
         this.players.apply(expected.watcher()).ifPresent(source -> source.sendMessage(chatLine(source, line)));
      }
   }

   private void stop() {
      this.watch = null;
      if (this.cancelAutoOff != null) {
         this.cancelAutoOff.run();
         this.cancelAutoOff = null;
      }
   }

   /** A trigger decision, as recorded in the run history. */
   public void trigger(String trigger, UUID playerId, String player, String event, RunHistory.Outcome outcome, Text detail) {
      if (!this.sees(Scope.TRIGGER, trigger, playerId, player) || outcome == null) {
         return;
      }

      Object who = player == null ? Text.of("log.debug.proxy") : player;
      Object on = event == null || event.isEmpty() ? "-" : event;
      Text line = switch (outcome) {
         case RAN -> detail == null
            ? Text.of("log.debug.trigger.ran", "trigger", trigger, "player", who, "event", on)
            : Text.of("log.debug.trigger.ranBecause", "trigger", trigger, "player", who, "event", on, "detail", detail);
         case SKIPPED -> Text.of("log.debug.trigger.skipped", "trigger", trigger, "player", who, "event", on, "detail", orDash(detail));
         case FAILED -> Text.of("log.debug.trigger.failed", "trigger", trigger, "player", who, "event", on, "detail", orDash(detail));
         case STOPPED -> Text.of("log.debug.trigger.stopped", "trigger", trigger, "player", who, "event", on, "detail", orDash(detail));
      };
      this.emit(line);
   }

   /** A player ran a command; {@code arguments} is "name=value, …" or empty. */
   public void commandRan(String command, UUID playerId, String player, String arguments) {
      if (!this.sees(Scope.COMMAND, command, playerId, player)) {
         return;
      }

      this.emit(arguments == null || arguments.isEmpty()
         ? Text.of("log.debug.command.ran", "player", player == null ? Text.of("log.debug.proxy") : player, "command", command)
         : Text.of("log.debug.command.ranWith", "player", player == null ? Text.of("log.debug.proxy") : player, "command", command, "arguments", arguments));
   }

   /** An action of a command failed or threw; {@code reason} says why. */
   public void commandIssue(String command, UUID playerId, String player, int index, String action, Text reason) {
      if (!this.sees(Scope.COMMAND, command, playerId, player)) {
         return;
      }

      this.emit(Text.of("log.debug.command.failed", "command", command, "player", player == null ? Text.of("log.debug.proxy") : player,
         "index", index, "action", action, "reason", orDash(reason)));
   }

   /** A step of the chat editor's confirmation flow (never pass a confirmation token). */
   public void editor(String message) {
      if (this.watch == null) {
         return;
      }

      this.emit(Text.of("log.debug.editor", "message", Objects.requireNonNull(message, "message")));
   }

   private boolean sees(Scope kind, String target, UUID playerId, String player) {
      Watch current = this.watch;
      return current != null && current.sees(kind, target, playerId, player);
   }

   private void emit(Text line) {
      synchronized (this) {
         long now = Math.floorDiv(this.clock.getAsLong(), 1000L);
         if (now != this.second) {
            this.second = now;
            this.lines = 0;
         }

         if (++this.lines > LINES_A_SECOND) {
            if (this.leftOut++ == 0) {
               this.timer.schedule(1000L, this::sayLeftOut);
            }
            return;
         }
      }

      this.say(line);
   }

   private void sayLeftOut() {
      int count;
      synchronized (this) {
         count = this.leftOut;
         this.leftOut = 0;
      }

      if (this.watch != null) {
         this.say(Text.of("log.debug.leftOut", "count", count, "most", LINES_A_SECOND));
      }
   }

   private void say(Text line) {
      Watch current = this.watch;
      this.console.accept(Messages.server(Text.of("log.debug.line", "message", line)));
      if (current != null && current.watcher() != null) {
         this.players.apply(current.watcher()).ifPresent(source -> source.sendMessage(chatLine(source, line)));
      }
   }

   private static net.kyori.adventure.text.Component chatLine(CommandSource source, Text line) {
      return com.bachcter.velocityconduit.util.Usefuls.PREFIX
         .append(net.kyori.adventure.text.Component.text(Messages.render(source, Text.of("log.debug.chat", "message", line)),
            net.kyori.adventure.text.format.NamedTextColor.GRAY));
   }

   private static Object orDash(Text text) {
      return text == null ? "-" : text;
   }
}
