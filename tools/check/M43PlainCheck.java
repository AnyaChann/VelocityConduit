import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.LogAction;
import com.bachcter.velocityconduit.actions.ShownBars;
import com.bachcter.velocityconduit.backend.ServerEnd;
import com.bachcter.velocityconduit.backend.ServerLines;
import com.bachcter.velocityconduit.backend.ServerLines.State;
import com.bachcter.velocityconduit.state.Globals;
import com.bachcter.velocityconduit.state.Notes;
import com.bachcter.velocityconduit.util.OwnLogs;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import java.net.ConnectException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * M43d, the plain actions ({@code stop_sound}, {@code clear_chat}, {@code clear_bossbar}, {@code suggestions},
 * {@code server_links}, {@code set_cookie}, {@code set_global}, {@code log}, {@code plugin_message}, {@code add_server},
 * {@code remove_server}, {@code server_command}), and both ends of what the proxy and a server write to each other: a line runs
 * once or not at all, whatever is lost on the way. Prints one line per check, exit code 1 on failure.
 */
public class M43PlainCheck extends M43ActionsCheck {
   private static final String WHY = "\n  on_failure:\n    - {type: message, message: \"%failure_reason%\"}";
   private static One steve;

   public static void main(String[] args) throws Exception {
      begin();
      steve = new One("Steve", 1);
      ONLINE.add(steve);
      ready();
      try {
         part("what is seen and heard", M43PlainCheck::seen);
         part("variables of the network", M43PlainCheck::globals);
         part("log", M43PlainCheck::logs);
         part("messages to plugins", M43PlainCheck::messages);
         part("the proxy's servers", M43PlainCheck::servers);
         part("what loading says", M43PlainCheck::loading);
         part("a line to a server", M43PlainCheck::lines);
         part("what gets lost", M43PlainCheck::lost);
         part("who may not", M43PlainCheck::strangers);
         part("many lines", M43PlainCheck::many);
         part("server_command", M43PlainCheck::command);
      } finally {
         end();
      }

      System.out.println("\nM43 plain actions check: " + M1Runtime.passed + " passed, " + M1Runtime.failed + " failed");
      System.exit(M1Runtime.failed == 0 ? 0 : 1);
   }

   private interface Part {
      void run() throws Exception;
   }

   private static void part(String name, Part part) {
      System.out.println("-- " + name);
      try {
         part.run();
      } catch (Throwable error) {
         error.printStackTrace(System.out);
         check(false, name + ": " + error);
      }
   }

   private static void check(boolean condition, String name) {
      M1Runtime.check(condition, name);
   }

   /** /go with one action; what was called on the player, and what they read, among it why it failed. */
   private static List<String> go(String action) throws Exception {
      say("", action, WHY);
      steve.forget();
      go(steve, "go");
      List<String> all = new ArrayList<>(steve.did);
      steve.read().forEach(line -> all.add(line.substring(line.indexOf(' ') + 1)));
      return all;
   }

   private static void seen() throws Exception {
      check(go("- {type: stop_sound}").equals(List.of("stopSound")) && go("- {type: stop_sound, sound: music_disc.cat}").equals(List.of("stopSound")), "stop_sound");
      List<String> cleared = go("- {type: clear_chat}");
      check(cleared.size() == 1 && cleared.get(0).split("\n", -1).length == 100 && cleared.get(0).isBlank(), "clear_chat is one message of 100 empty lines");
      check(go("- {type: clear_chat, lines: 5}").get(0).split("\n", -1).length == 5, "or as many as it says");
      List<String> bars = go("- {type: bossbar, message: a, duration: 10s}\n- {type: animation, show: bossbar, text: b, stay: 10s, wait: false}\n- {type: clear_bossbar}");
      check(bars.contains("showBossBar") && bars.contains("hideBossBar") && ShownBars.size() == 0, "clear_bossbar takes the bars away: " + bars);
      pass(60_000L);
      check(go("- {type: suggestions, words: [a, \"%player_name%\"], op: add}").equals(List.of("addCustomChatCompletions")), "suggestions");
      check(go("- {type: server_links, links: [\"website | https://example.com\", \"<red>Us | https://example.com/%player_name%\"]}").equals(List.of("setServerLinks")), "server_links");
      check(go("- {type: set_cookie, key: \"a:b\", value: \"%player_name%\"}").equals(List.of("storeCookie")), "set_cookie");
   }

   private static void globals() throws Exception {
      Notes notes = new Kept();
      Globals.install(Globals.read(notes));
      go("- {type: set_global, name: total, op: add, value: 2}\n- {type: set_global, name: total, op: add}\n- {type: set_global, name: who, value: \"%player_name% <red>\"}");
      check(go("- {type: message, message: \"%global:total% %global:who% [%global:nothing%]\"}").equals(List.of("3 Steve <red> []")), "set, added to, and shown as it is written");
      check(notes.names("").isEmpty(), "nothing is written while it runs");
      Globals.all().flush();
      check(notes.names("global/").equals(List.of("global/total", "global/who")) && "3".equals(Globals.read(notes).get("total")), "it is there after a restart");
      go("- {type: set_global, name: who, op: remove}");
      Globals.all().flush();
      check(notes.names("").equals(List.of("global/total")), "a removed one is gone from there too");
      Globals.all().change("text", com.bachcter.velocityconduit.state.PlayerVars.Op.SET, "abc");
      check(go("- {type: set_global, name: text, op: add, value: 1}").get(0).contains("not a number"), "adding to a word fails, and says so");
      Globals broken = Globals.read(new Kept() {
         @Override
         public void write(String name, String text) throws java.io.IOException {
            throw new java.io.IOException("disk full");
         }
      });
      broken.change("a", com.bachcter.velocityconduit.state.PlayerVars.Op.SET, "1");
      for (int i = 0; i < 2; i++) {
         try {
            broken.flush();
            check(false, "a write that fails is told");
         } catch (java.io.IOException e) {
            check("1".equals(broken.get("a")), "a write that fails is told, and tried again: " + i);
         }
      }
   }

   /** Notes in memory. */
   private static class Kept extends Notes {
      private final Map<String, String> all = new TreeMap<>();

      @Override
      public String read(String name) {
         return this.all.get(name);
      }

      @Override
      public void write(String name, String text) throws java.io.IOException {
         if (text == null) {
            this.all.remove(name);
         } else {
            this.all.put(name, text);
         }
      }

      @Override
      public List<String> names(String beginning) {
         return this.all.keySet().stream().filter(name -> name.startsWith(beginning)).toList();
      }
   }

   private static void logs() throws Exception {
      List<String> console = new ArrayList<>();
      LogAction.console(console::add);
      Path folder = directory.resolve("logs");
      OwnLogs logs = new OwnLogs(folder, 2_000L, (name, error) -> console.add("! " + name));
      OwnLogs.install(logs);
      go("- {type: log, message: \"%player_name% was here\"}\n- {type: log, message: \"one\\ntwo\", file: Help.log}");
      check(console.equals(List.of("Steve was here")), "a line for the console: " + console);
      logs.flush();
      List<String> read = Files.readAllLines(folder.resolve("help.log"));
      check(read.size() == 1 && read.get(0).matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d one two"), "a line of a file has the time, and stays one line: " + read);
      for (int i = 0; i < 400; i++) {
         logs.write("help", "line " + i);
      }

      logs.flush();
      try (var files = Files.list(folder)) {
         List<Path> all = files.sorted().toList();
         long largest = 0L;
         for (Path file : all) {
            largest = Math.max(largest, Files.size(file));
         }

         check(all.size() == 2 && largest < 2_100L && Files.readString(folder.resolve("help.log")).endsWith("line 399\n"), "it never grows past two files: " + all + " " + largest);
      }

      OwnLogs.install(null);
   }

   private static void messages() throws Exception {
      List<String> sent = new ArrayList<>();
      boolean[] somebody = {true};
      ServerInfo info = new ServerInfo("survival", new java.net.InetSocketAddress("localhost", 1));
      SERVERS.put("survival", fake(RegisteredServer.class, (method, args) -> switch (method) {
         case "getServerInfo" -> info;
         case "sendPluginMessage" -> {
            byte[] bytes = (byte[])args[1];
            sent.add(((com.velocitypowered.api.proxy.messages.ChannelIdentifier)args[0]).getId() + " " + bytes.length + " " + new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            yield somebody[0];
         }
         default -> null;
      }));
      check(go("- {type: plugin_message, channel: \"my:main\", data: [open, \"%player_name%\"], server: survival}").isEmpty() && sent.equals(List.of("my:main 13 \0\4open\0\5Steve")), "each line as readUTF reads it: " + sent);
      sent.clear();
      go("- {type: plugin_message, channel: Old, data: \"{a}\\nb\", format: raw, server: survival}");
      check(sent.equals(List.of("Old 5 {a}\nb")), "or the text as it is: " + sent);
      somebody[0] = false;
      check(go("- {type: plugin_message, channel: \"my:main\", data: x, server: survival}").get(0).contains("nobody is on 'survival'"), "without a player there it says why");
      check(go("- {type: plugin_message, channel: \"my:main\", data: x, server: nowhere}").get(0).contains("no server named"), "an unknown server");
      check(go("- {type: plugin_message, channel: \"my:main\", data: x}").get(0).contains("on no server"), "a server that does not take it");
   }

   private static void servers() throws Exception {
      check(go("- {type: add_server, name: event, address: \"10.0.0.5:25566\"}").isEmpty() && SERVERS.get("event").getServerInfo().getAddress().getPort() == 25566, "add_server");
      check(go("- {type: add_server, name: event, address: \"10.0.0.5:25566\"}").isEmpty(), "the same once more is fine");
      check(go("- {type: add_server, name: event, address: \"10.0.0.6\"}").get(0).contains("another address"), "with another address it is not");
      check(go("- {type: remove_server, name: event}").isEmpty() && !SERVERS.containsKey("event"), "remove_server");
      check(go("- {type: remove_server, name: event}").get(0).contains("no server named 'event'"), "one that is not there");
   }

   private static void loading() throws Exception {
      Map<String, String> wrong = new java.util.LinkedHashMap<>();
      wrong.put("{type: server_links, links: [\"Website https://a.b\"]}", "Website | https://example.com");
      wrong.put("{type: server_links, links: [\"Website | ftp://a.b\"]}", "http://");
      wrong.put("{type: set_cookie, key: origin, value: a}", "a colon between");
      wrong.put("{type: log, message: a, file: \"../x\"}", "cannot be the name of a log file");
      wrong.put("{type: plugin_message, channel: \"My:Main\", data: a}", "is not a channel");
      wrong.put("{type: plugin_message, channel: \"my:main\", data: a, format: json}", "use texts or raw");
      wrong.put("{type: add_server, name: a, address: \"a:99999\"}", "is not an address");
      wrong.put("{type: suggestions, words: a, op: put}", "use set, add or remove");
      wrong.put("{type: stop_sound, sound: \"a b\"}", "sound");
      wrong.put("{type: set_global, name: A, value: 1}", "not a valid variable name");
      for (Map.Entry<String, String> one : wrong.entrySet()) {
         Problems problems = load("- " + one.getKey());
         check(problems.hasErrors() && first(problems).contains(one.getValue()), one.getKey() + ": " + first(problems));
      }

      String hourly = "on: schedule\nat: \"21:30\"\nscope: proxy\nactions:\n  - ";
      check(firstOfTrigger(hourly + "{type: server_command, command: say hi}").contains("needs 'server'"), "without a player it has to say which server");
      check(firstOfTrigger(hourly + "{type: server_command, command: say hi, server: lobby}").isEmpty(), "and then it may");
      check(firstOfTrigger(hourly + "{type: log, message: \"%player_name%\"}").contains("player_name"), "nobody's name cannot be logged");
      check(!first(load("- {type: server_command, command: \"say %var:a%\"}")).isEmpty(), "what a player wrote may hold a space: said when it loads");
   }

   // ---------------------------------------------------------------- the two ends

   /** A server with what was run on it, and a way there that can lose things. */
   private static final class Behind {
      final List<String> ran = new ArrayList<>();
      final List<String> secrets = new ArrayList<>(List.of("secret"));
      final List<Runnable> later = new ArrayList<>();
      ServerEnd end = this.start();
      boolean slow;
      int pings;
      /** What happens to a ping: null for nothing. */
      java.util.function.IntFunction<String> trouble = ping -> null;

      ServerEnd start() {
         return new ServerEnd(() -> this.secrets, (command, done) -> {
            Runnable run = () -> {
               this.ran.add(command);
               done.accept(new ServerEnd.Result(command.startsWith("bad") ? "failed" : command.startsWith("no ") ? "unknown" : "ran", "did\t" + command));
            };
            if (this.slow) {
               this.later.add(run);
            } else {
               run.run();
            }
         });
      }

      CompletionStage<String> ask(String server, String address) {
         String what = this.trouble.apply(++this.pings);
         if ("refused".equals(what)) {
            return CompletableFuture.failedFuture(new java.util.concurrent.CompletionException(new ConnectException("refused")));
         }

         if ("lost".equals(what)) {
            return CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException());
         }

         String answer = this.end.answer(address);
         if ("no answer".equals(what)) {
            return CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException());
         }

         return CompletableFuture.completedFuture(answer == null ? "A Minecraft Server" : answer);
      }

      ServerLines lines(String secret) {
         return new ServerLines(this::ask, server -> secret, com.bachcter.velocityconduit.actions.Later::run, () -> M1Runtime.now);
      }
   }

   private static State state(CompletionStage<ServerLines.Answer> answer) {
      ServerLines.Answer now = answer.toCompletableFuture().getNow(null);
      return now == null ? null : now.state();
   }

   private static void lines() {
      Behind behind = new Behind();
      ServerLines lines = behind.lines("secret");
      var fine = lines.run("Survival", "give Steve diamond\n3");
      check(state(fine) == State.RAN && behind.ran.equals(List.of("give Steve diamond 3")) && behind.pings == 2, "one ping to begin with, one for the line: " + behind.pings);
      check(state(lines.run("survival", "bad thing")) == State.FAILED && state(lines.run("survival", "no such")) == State.UNKNOWN && behind.pings == 4, "failed, unknown");
      check(lines.run("survival", "say é ✔").toCompletableFuture().join().said().equals("did say é ✔"), "what it said");
      behind.slow = true;
      List<CompletionStage<ServerLines.Answer>> three = List.of(lines.run("survival", "a"), lines.run("survival", "b"), lines.run("survival", "c"));
      pass(100L);
      check(three.stream().allMatch(one -> state(one) == null) && behind.later.size() == 3, "it waits until they have run");
      behind.later.forEach(Runnable::run);
      pass(1_000L);
      check(three.stream().allMatch(one -> state(one) == State.RAN), "and hears of it");
      int before = behind.pings;
      pass(60_000L);
      check(behind.pings == before, "with nothing to say it is quiet");
      behind.later.clear();
      var never = lines.run("survival", "hangs");
      pass(29_000L);
      check(state(never) == null, "a slow one is waited for");
      pass(2_000L);
      check(state(never) == State.UNSURE && behind.pings - before < 100, "but not for ever: " + (behind.pings - before) + " pings");
      check(state(lines.look("survival")) == State.RAN, "it is ready");
      check(state(lines.run("survival", "x".repeat(16_001))) == State.TOO_LONG, "too long");
   }

   private static void lost() {
      Behind behind = new Behind();
      ServerLines lines = behind.lines("secret");
      behind.trouble = ping -> ping == 2 ? "lost" : null;
      var first = lines.run("s", "one");
      pass(1_000L);
      check(state(first) == State.RAN && behind.ran.equals(List.of("one")), "a ping that did not arrive is sent again");
      behind.trouble = ping -> ping == 4 || ping == 5 ? "no answer" : null;
      behind.pings = 3;
      var second = lines.run("s", "two");
      pass(2_000L);
      check(state(second) == State.RAN && behind.ran.equals(List.of("one", "two")), "one whose answer got lost does not run twice: " + behind.ran);
      behind.trouble = ping -> null;
      behind.end = behind.start();
      check(state(lines.run("s", "three")) == State.RAN && behind.ran.size() == 3, "a server that was started anew gets a new session, and the line");
      behind.slow = true;
      var fourth = lines.run("s", "four");
      pass(200L);
      behind.end = behind.start();
      pass(2_000L);
      check(state(fourth) == State.UNSURE, "started anew while it ran: nobody knows");
      behind.slow = false;
      behind.trouble = ping -> "refused";
      check(state(lines.run("s", "five")) == State.UNREACHABLE && behind.ran.size() == 3, "a server that is down");
      behind.trouble = ping -> null;
      check(state(lines.run("s", "six")) == State.RAN && behind.ran.get(3).equals("six"), "and up again: what failed before is not made up for");
   }

   private static void strangers() {
      Behind behind = new Behind();
      check(state(behind.lines("other").run("s", "a")) == State.OTHER_SECRET && state(behind.lines(null).run("s", "a")) == State.NO_SECRET, "another secret, or none");
      behind.secrets.add("other");
      check(state(behind.lines("other").run("s", "a")) == State.RAN, "the server may know two");
      ServerLines plain = new ServerLines((server, address) -> CompletableFuture.completedFuture("A Minecraft Server"), server -> "secret", com.bachcter.velocityconduit.actions.Later::run, () -> M1Runtime.now);
      check(state(plain.run("s", "a")) == State.NOT_THERE, "a server without VelocityConduit");
      List<String> heard = new ArrayList<>();
      ServerLines spied = new ServerLines((server, address) -> {
         heard.add(address);
         return behind.ask(server, address);
      }, server -> "secret", com.bachcter.velocityconduit.actions.Later::run, () -> M1Runtime.now);
      spied.run("s", "op Mallory");
      int ran = behind.ran.size();
      check(heard.size() == 2 && heard.stream().noneMatch(line -> line.contains("Mallory")), "a line cannot be read on its way");
      heard.forEach(behind.end::answer);
      check(behind.ran.size() == ran, "nor be sent once more");
      String last = heard.get(1);
      char[] changed = last.toCharArray();
      changed[40] = changed[40] == 'A' ? 'B' : 'A';
      check(behind.end.answer(new String(changed)) == null && behind.end.answer("vc1m") == null && behind.end.answer("vc1h!!") == null && behind.end.answer("play.example.com") == null && behind.end.answer(null) == null, "nor changed; and an ordinary ping is left alone");
      for (int i = 0; i < 200; i++) {
         behind.end.answer("vc1h" + "A".repeat(43));
      }

      check(state(spied.run("s", "again")) == State.RAN, "whoever does not know the secret cannot push a session out");
   }

   private static void many() {
      Behind behind = new Behind();
      ServerLines lines = behind.lines("secret");
      behind.slow = true;
      List<CompletionStage<ServerLines.Answer>> all = new ArrayList<>();
      for (int i = 0; i < 5_000; i++) {
         all.add(lines.run("s", "give Player" + i + " diamond 1"));
      }

      int begun = behind.pings; // here a ping is answered at once, so each of the first thousand had one of its own
      for (int i = 0; i < 40 && all.stream().anyMatch(one -> state(one) == null); i++) {
         pass(500L);
         List<Runnable> now = List.copyOf(behind.later);
         behind.later.clear();
         now.forEach(Runnable::run);
      }

      pass(2_000L);
      check(all.stream().allMatch(one -> state(one) == State.RAN) && behind.ran.size() == 5_000 && behind.pings - begun < 200, "5,000 lines, each once, in their order: " + (behind.pings - begun) + " pings");
      check(behind.ran.get(4_999).equals("give Player4999 diamond 1"), "the last one last");
      ServerLines dead = new ServerLines((server, address) -> new CompletableFuture<>(), server -> "secret", com.bachcter.velocityconduit.actions.Later::run, () -> M1Runtime.now);
      for (int i = 0; i < 50_000; i++) {
         dead.run("s", "a");
      }

      check(state(dead.run("s", "a")) == State.TOO_MANY, "what piles up for a server has an end");
   }

   private static void command() throws Exception {
      Behind behind = new Behind();
      ServerLines.install(behind.lines("secret"));
      check(go("- {type: server_command, command: \"give %player_name% diamond\", server: survival}\n- {type: message, message: after}").equals(List.of("after")) && behind.ran.equals(List.of("give Steve diamond")), "server_command: " + behind.ran);
      go("- {type: server_command, command: \"/spawn\"}");
      check(behind.ran.get(1).equals("spawn"), "without a server: where the player is");
      List<String> failed = go("- {type: server_command, command: bad, server: survival}\n- {type: message, message: after}");
      check(failed.get(0).contains("'bad' failed on 'survival': did bad"), "what went wrong is told: " + failed);
      Globals.install(Globals.inMemory());
      Globals.all().change("word", com.bachcter.velocityconduit.state.PlayerVars.Op.SET, "a b");
      check(go("- {type: server_command, command: \"kick %global:word%\", server: survival}").get(0).contains("holds a space") && behind.ran.size() == 3, "what a player wrote adds no words");
      check(go("- {type: server_command, command: a, server: nowhere}").get(0).contains("no server named 'nowhere'"), "an unknown server");
      ServerLines.install(null);
      check(go("- {type: server_command, command: a, server: survival}").get(0).contains("3.4.0"), "an old proxy");
   }
}
