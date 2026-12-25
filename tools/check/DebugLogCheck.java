import com.bachcter.velocityconduit.DebugMonitor;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * /velocityconduit debug (DebugMonitor): off by default; on, it shows each trigger decision (through the run history),
 * each command run and each failed action of a command, for everything or one player, trigger or command; the lines go
 * to the console and to the admin who turned it on; it switches itself off after 30 minutes. Needs no proxy.
 */
public final class DebugLogCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      List<String> console = new ArrayList<>();
      List<String> chat = new ArrayList<>();
      UUID adminId = UUID.randomUUID();
      UUID steveId = UUID.randomUUID();
      CommandSource admin = new CommandSource() {
         @Override public Tristate getPermissionValue(String permission) { return Tristate.TRUE; }
         @Override public void sendMessage(Component message) { chat.add(PlainTextComponentSerializer.plainText().serialize(message)); }
      };
      List<Runnable> scheduled = new ArrayList<>();
      int[] cancelled = {0};
      long[] now = {1_000_000L};
      DebugMonitor debug = new DebugMonitor(console::add, id -> id.equals(adminId) ? Optional.of(admin) : Optional.empty(),
         (delay, task) -> { check(delay == DebugMonitor.AUTO_OFF_MILLIS, "auto-off is scheduled for 30 minutes"); scheduled.add(task); return () -> cancelled[0]++; },
         () -> now[0]);
      RunHistory history = new RunHistory(() -> now[0]);
      history.setListener(debug::trigger);
      Text cooldown = Text.of("runtime.history.skipped.cooldown", "cooldown", "30s");

      check(!debug.isEnabled(), "debug is off by default");
      history.record("on-join", steveId, "Steve", "join", RunHistory.Outcome.SKIPPED, cooldown);
      debug.commandRan("welcome", steveId, "Steve", "");
      debug.editor("editor confirm rejected: stale operation");
      check(console.isEmpty() && chat.isEmpty(), "while off, nothing is written");

      // everything, from the console
      debug.enable(DebugMonitor.Scope.ALL, null, null, null);
      check(debug.isEnabled() && last(console).contains("Debug on for everything") && last(console).contains("30 minutes"), "turning it on says what it watches and for how long " + console);
      history.record("on-join", steveId, "Steve", "join", RunHistory.Outcome.SKIPPED, cooldown);
      check(last(console).equals("[VelocityConduit] DEBUG trigger on-join skipped for Steve (join): on cooldown (30s between runs)"),
         "a trigger decision is written as it is recorded, with the history's reason: " + last(console));
      history.record("on-join", steveId, "Steve", "join", RunHistory.Outcome.SKIPPED, cooldown);
      check(last(console).contains("skipped for Steve") && console.size() == 3, "a repeated decision is written again (the history merges it, the live view does not)");
      history.record("announcement", null, null, "interval", RunHistory.Outcome.RAN, null);
      check(last(console).contains("trigger announcement ran for the proxy (interval)"), "a proxy-wide run names the proxy: " + last(console));
      debug.commandRan("alert", steveId, "Steve", "message=restart soon");
      check(last(console).contains("Steve ran /alert with message=restart soon"), "a command run names the player and the arguments: " + last(console));
      debug.commandIssue("welcomedemo", steveId, "Steve", 3, "console_command", Text.raw("unknown command"));
      check(last(console).contains("command /welcomedemo for Steve: action 3 (console_command) failed: unknown command"), "a failed action of a command says which and why: " + last(console));
      debug.editor("editor confirm rejected: stale operation");
      check(last(console).contains("DEBUG chat editor: editor confirm rejected: stale operation"), "the chat editor's own steps are still written");
      check(chat.isEmpty(), "turned on from the console, nothing goes to chat");

      // one player, from an admin in game: the admin gets the lines too
      int sizeBefore = console.size();
      debug.enable(DebugMonitor.Scope.PLAYER, "steve", adminId, "Admin");
      check(cancelled[0] == 1 && scheduled.size() == 2, "turning it on again replaces the watch and its auto-off");
      history.record("on-join", UUID.randomUUID(), "Alex", "join", RunHistory.Outcome.RAN, null);
      debug.commandRan("alert", UUID.randomUUID(), "Alex", "");
      check(console.size() == sizeBefore + 1, "watching one player leaves the others out");
      history.record("on-join", steveId, "Steve", "join", RunHistory.Outcome.RAN, null);
      check(last(console).contains("trigger on-join ran for Steve") && chat.size() == 1 && chat.get(0).contains("debug: trigger on-join ran for Steve"),
         "the watched player's lines go to the console and to the admin's chat " + chat);

      // one trigger
      debug.enable(DebugMonitor.Scope.TRIGGER, "on-join", adminId, "Admin");
      int chatBefore = chat.size();
      history.record("leave-broadcast", steveId, "Steve", "disconnect", RunHistory.Outcome.RAN, null);
      debug.commandRan("on-join", steveId, "Steve", "");
      check(chat.size() == chatBefore, "watching one trigger leaves other triggers and commands out (even a command of the same name)");
      history.record("ON-JOIN", steveId, "Steve", "join", RunHistory.Outcome.FAILED, Text.of("runtime.history.failed.action", "action", "2", "reason", "offline"));
      check(chat.size() == chatBefore + 1 && last(chat).contains("failed for Steve (join): action 2 failed: offline"), "the trigger is matched without case, a failure says why: " + last(chat));

      // one command
      debug.enable(DebugMonitor.Scope.COMMAND, "welcome", adminId, "Admin");
      chatBefore = chat.size();
      debug.commandRan("alert", steveId, "Steve", "");
      history.record("welcome", steveId, "Steve", "first_join", RunHistory.Outcome.RAN, null);
      debug.commandRan("welcome", steveId, "Steve", "");
      check(chat.size() == chatBefore + 1 && last(chat).contains("Steve ran /welcome"), "watching one command leaves other commands and triggers out");

      // auto-off
      DebugMonitor.Watch watch = debug.watch();
      check(watch.until() == now[0] + DebugMonitor.AUTO_OFF_MILLIS && "command".equals(watch.scope().id()), "the watch says what and until when");
      scheduled.get(0).run();
      check(debug.isEnabled(), "an auto-off left over from an earlier watch does nothing");
      scheduled.get(scheduled.size() - 1).run();
      check(!debug.isEnabled() && last(console).contains("switched itself off after 30 minutes") && last(chat).contains("switched itself off"),
         "after 30 minutes it switches itself off and says so, in the console and to the admin");
      check(!debug.disable(), "turning it off when it is off says so");
      debug.enable(DebugMonitor.Scope.ALL, null, null, null);
      check(debug.disable() && last(console).endsWith("Debug off.") && !debug.isEnabled(), "it can be turned off");
      int afterOff = console.size();
      history.record("on-join", steveId, "Steve", "join", RunHistory.Outcome.RAN, null);
      check(console.size() == afterOff, "off again, nothing is written");

      // M40f: a thousand players at once do not flood the console or the admin's chat
      List<String> busyConsole = new ArrayList<>();
      List<String> busyChat = new ArrayList<>();
      List<Runnable> later = new ArrayList<>();
      CommandSource watcher = new CommandSource() {
         @Override public Tristate getPermissionValue(String permission) { return Tristate.TRUE; }
         @Override public void sendMessage(Component message) { busyChat.add(PlainTextComponentSerializer.plainText().serialize(message)); }
      };
      DebugMonitor busy = new DebugMonitor(busyConsole::add, id -> Optional.of(watcher),
         (delay, task) -> { if (delay == 1000L) later.add(task); return () -> { }; }, () -> now[0]);
      busy.enable(DebugMonitor.Scope.ALL, null, adminId, "Admin");
      busyConsole.clear();
      for (int number = 0; number < 1000; number++) busy.trigger("tip", new UUID(1L, number), "Player" + number, "interval", RunHistory.Outcome.RAN, null);
      check(busyConsole.size() == DebugMonitor.LINES_A_SECOND && busyChat.size() == DebugMonitor.LINES_A_SECOND && later.size() == 1,
         "a thousand decisions in one second write " + busyConsole.size() + " lines");
      now[0] += 1000L;
      later.get(0).run();
      check(last(busyConsole).contains("Not shown: " + (1000 - DebugMonitor.LINES_A_SECOND) + " more in that second") && last(busyChat).contains("Not shown: "),
         "then it says how many were left out, and how to see them all: " + last(busyConsole));
      busy.commandRan("welcome", steveId, "Steve", "");
      check(last(busyConsole).contains("Steve ran /welcome") && busyConsole.size() == DebugMonitor.LINES_A_SECOND + 2, "the next second has room again");

      System.out.println(passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static String last(List<String> lines) {
      return lines.isEmpty() ? "" : lines.get(lines.size() - 1);
   }

   private static void check(boolean ok, String name) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }
}
