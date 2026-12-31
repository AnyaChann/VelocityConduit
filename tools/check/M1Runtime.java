import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.Scheduler;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.title.Title;
import org.slf4j.Logger;

/**
 * Runs the real Title / ActionBar / BossBar / Sound / Message code paths of M1 against a recording fake Player and a
 * fake proxy scheduler with a virtual clock. The same compiled classes are run on Adventure 4.x and 5.x, so a
 * NoSuchMethodError / NoSuchFieldError like the OPEN_URL crash shows up here instead of on the server.
 * Prints one line per check, exit code 1 on failure.
 */
public class M1Runtime {
   static int passed;
   static int failed;

   // ---- the fake world ----
   static long now;
   static long sequence;
   static boolean active;
   static String failOn;
   /** Name of the server every fake player is "on"; null means no current server (placeholder shows Unknown). */
   static String currentServer;
   static final List<String> events = new ArrayList<>();
   static final List<String> warnings = new ArrayList<>();
   static final Set<String> permissions = new HashSet<>();
   static final List<Player> online = new ArrayList<>();
   static final PriorityQueue<Task> queue = new PriorityQueue<>(Comparator.comparingLong(Task::due).thenComparingLong(Task::order));
   static Player player;

   private record Task(long due, long order, Runnable job) {
   }

   public static void main(String[] args) {
      try {
         System.out.println("Adventure on the classpath: " + jarOf(Component.class));
         installFakePlugin();
         player = newPlayer();
         scenarios();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- scenarios

   static void scenarios() throws Exception {
      // 1. the shipped welcomedemo: title+sound, 3s, actionbar+bossbar, 2s, message; the bossbar is removed 8s after it was shown
      reset(true);
      BaseCommand demo = buildFromExamples("welcomedemo");
      demo.run(ExecutionContext.of(player));
      runClock();
      expect(
         "welcomedemo plays in order and on time",
         "t=0 title:Welcome Steve|Sequence demo|500/3500/1000",
         "t=0 sound:minecraft:ui.toast.in|1.0|1.0|MASTER",
         "t=3000 actionbar:Ping: 42ms",
         "t=3000 bossbar-show:Enjoy your stay|YELLOW|PROGRESS|1.0",
         "t=5000 message:Done! This demo ran on Unknown.",
         "t=11000 bossbar-hide:Enjoy your stay"
      );

      // 2. the player leaves while the bar is up: rest of the sequence dropped, the bar is still taken down
      reset(true);
      demo.run(ExecutionContext.of(player));
      runUntil(3000);
      active = false;
      runClock();
      expect(
         "player leaves mid-sequence",
         "t=0 title:Welcome Steve|Sequence demo|500/3500/1000",
         "t=0 sound:minecraft:ui.toast.in|1.0|1.0|MASTER",
         "t=3000 actionbar:Ping: 42ms",
         "t=3000 bossbar-show:Enjoy your stay|YELLOW|PROGRESS|1.0",
         "t=11000 bossbar-hide:Enjoy your stay"
      );

      // 3. already gone when it starts (disconnect trigger): the first segment still runs, nothing after the delay
      reset(false);
      demo.run(ExecutionContext.of(player));
      runClock();
      expect(
         "player already gone",
         "t=0 title:Welcome Steve|Sequence demo|500/3500/1000",
         "t=0 sound:minecraft:ui.toast.in|1.0|1.0|MASTER"
      );

      // 4. command arguments and built-in placeholders reach every action, title times are ticks
      reset(true);
      BaseCommand greet = build(
         """
         type: sequence
         command: /greet [who:string]
         actions:
           - type: message
             message: "Hi %who% from %server_name%"
           - type: title
             subtitle: "<gray>for %who%"
             fade-in: 5
             stay: 40
             fade-out: 10
           - type: actionbar
             message: "%player_name%: %who%"
         """
      );
      greet.run(new ExecutionContext(player, name -> name.equals("who") ? "Alex" : ""));
      runClock();
      expect(
         "placeholders and title ticks",
         "t=0 message:Hi Alex from Unknown",
         "t=0 title:|for Alex|250/2000/500",
         "t=0 actionbar:Steve: Alex"
      );

      // 5. sound volume / pitch
      reset(true);
      build(
         """
         type: sequence
         command: /s
         actions:
           - type: sound
             sound: ui.toast.in
             volume: 0.5
             pitch: 1.5
           - type: sound
             sound: entity.player.levelup
         """
      ).run(ExecutionContext.of(player));
      runClock();
      expect(
         "sound volume and pitch",
         "t=0 sound:minecraft:ui.toast.in|0.5|1.5|MASTER",
         "t=0 sound:minecraft:entity.player.levelup|1.0|1.0|MASTER"
      );

      // 6. boss bar attributes and its own timer
      reset(true);
      build(
         """
         type: sequence
         command: /b
         actions:
           - type: bossbar
             message: "<red>Boss"
             color: red
             overlay: notched-10
             progress: 0.5
             duration: 2s
         """
      ).run(ExecutionContext.of(player));
      runClock();
      expect("boss bar attributes", "t=0 bossbar-show:Boss|RED|NOTCHED_10|0.5", "t=2000 bossbar-hide:Boss");

      // 7. delays in milliseconds and fractions of a second
      reset(true);
      build(
         """
         type: sequence
         command: /d
         actions:
           - type: message
             message: A
           - delay: 500ms
           - type: message
             message: B
           - delay: 1.5s
           - type: message
             message: C
         """
      ).run(ExecutionContext.of(player));
      runClock();
      expect("delays", "t=0 message:A", "t=500 message:B", "t=2000 message:C");

      // 8. the command-level sound is played after the first segment
      reset(true);
      build(
         """
         type: sequence
         command: /ss
         sound: ui.toast.in
         actions:
           - type: message
             message: hi
         """
      ).run(ExecutionContext.of(player));
      runClock();
      expect("command-level sound", "t=0 message:hi", "t=0 sound:minecraft:ui.toast.in|1.0|1.0|MASTER");

      // 9. broadcast with view_permission only reaches players who have it
      reset(true);
      BaseCommand broadcast = build(
         """
         type: sequence
         command: /bc
         actions:
           - type: broadcast
             message: news
             view_permission: vc.view
         """
      );
      broadcast.run(ExecutionContext.of(player));
      expect("broadcast without the permission reaches nobody");
      permissions.add("vc.view");
      broadcast.run(ExecutionContext.of(player));
      expect("broadcast with the permission", "t=0 message:news");

      // 10. a step that throws is logged and the next one still runs
      reset(true);
      failOn = "sendActionBar";
      build(
         """
         type: sequence
         command: /f
         actions:
           - type: actionbar
             message: x
           - type: message
             message: still here
         """
      ).run(ExecutionContext.of(player));
      failOn = null;
      expect("a failing step does not stop the sequence", "t=0 message:still here");
      check(warnings.size() == 1 && warnings.get(0).contains("action 1"), "the failure is logged with the step number " + warnings);
   }

   // ---------------------------------------------------------------- building commands from yaml

   static BaseCommand build(String body) throws Exception {
      String indented = body.lines().map(line -> "    " + line).collect(Collectors.joining("\n"));
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(("commands:\n  t:\n" + indented + "\n").getBytes(StandardCharsets.UTF_8)));
      return create("t", document.getSection("commands.t"));
   }

   static BaseCommand buildFromExamples(String name) throws Exception {
      try (InputStream stream = new java.io.FileInputStream("tools/check/fixtures/example-commands.yaml")) {
         YamlDocument document = YamlDocument.create(stream);
         document.getSection("commands." + name).set("enabled", true);
         return create(name, document.getSection("commands." + name));
      }
   }

   static BaseCommand create(String name, dev.dejvokep.boostedyaml.block.implementation.Section section) {
      Problems problems = new Problems();
      BaseCommand command = CommandFactory.create(name, section, "runtime > " + name, problems);
      if (command == null || problems.hasErrors()) {
         throw new IllegalStateException("could not build '" + name + "': " + problems.entries());
      }

      return command;
   }

   // ---------------------------------------------------------------- fake world plumbing

   static void reset(boolean playerActive) {
      now = 0;
      sequence = 0;
      active = playerActive;
      failOn = null;
      currentServer = null;
      events.clear();
      warnings.clear();
      permissions.clear();
      queue.clear();
   }

   static void runClock() {
      runUntil(Long.MAX_VALUE);
   }

   static void runUntil(long time) {
      while (!queue.isEmpty() && queue.peek().due() <= time) {
         Task task = queue.poll();
         now = task.due();
         task.job().run();
      }
   }

   static void event(String text) {
      events.add("t=" + now + " " + text);
   }

   static void expect(String name, String... expected) {
      List<String> want = List.of(expected);
      boolean ok = events.equals(want);
      check(ok, name + (ok ? "" : "\n          expected: " + want + "\n          actual:   " + events));
   }

   static void installFakePlugin() throws Exception {
      // The plugin as Velocity makes it (it has no constructor of its own), with the fields Velocity injects set by hand,
      // and a real ConfigManager on a data directory of its own: no Velocity needed, and no internal JDK API either.
      VelocityConduit plugin = new VelocityConduit();
      setField(plugin, "proxy", newProxy());
      setField(plugin, "logger", newLogger());
      setField(plugin, "dataDirectory", newDataDirectory());
      VelocityConduit.instance = plugin;
      setField(plugin, "configManager", new ConfigManager(plugin));
      // M43b: what waits goes by the clock of this check
      com.bachcter.velocityconduit.actions.Later.use((delay, task) -> queue.add(new Task(now + delay, sequence++, task)), () -> now);
   }

   /** A fresh, empty data directory, removed with everything in it when the check ends. */
   static java.nio.file.Path newDataDirectory() throws Exception {
      java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("vc-runtime-");
      Runtime.getRuntime().addShutdownHook(new Thread(() -> {
         try (java.util.stream.Stream<java.nio.file.Path> paths = java.nio.file.Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         } catch (Exception ignored) {
            // best effort: it is a temporary directory
         }
      }));
      return directory;
   }

   static void setField(Object target, String name, Object value) throws Exception {
      Field field = target.getClass().getDeclaredField(name);
      field.setAccessible(true);
      field.set(target, value);
   }

   static ClassLoader loader() {
      return M1Runtime.class.getClassLoader();
   }

   static Logger newLogger() {
      return (Logger)Proxy.newProxyInstance(loader(), new Class<?>[]{Logger.class}, (proxy, method, args) -> {
         if ((method.getName().equals("warn") || method.getName().equals("error")) && args != null && args.length > 0) {
            warnings.add(String.valueOf(args[0]));
            if (System.getProperty("vc.debug") != null && args.length > 1 && args[1] instanceof Throwable cause) {
               cause.printStackTrace(System.out);
            }
         }

         return neutral(method.getReturnType());
      });
   }

   static ProxyServer newProxy() {
      Object scheduler = Proxy.newProxyInstance(loader(), new Class<?>[]{Scheduler.class}, (proxy, method, args) ->
         method.getName().equals("buildTask") ? newTaskBuilder(args[1]) : neutral(method.getReturnType())
      );
      return (ProxyServer)Proxy.newProxyInstance(loader(), new Class<?>[]{ProxyServer.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getPlayerCount":
               return online.size();
            case "getAllPlayers":
               return online;
            case "getScheduler":
               return scheduler;
            default:
               return neutral(method.getReturnType());
         }
      });
   }

   @SuppressWarnings("unchecked")
   static Object newTaskBuilder(Object job) {
      long[] delayMillis = {0L};
      Object[] self = new Object[1];
      self[0] = Proxy.newProxyInstance(loader(), new Class<?>[]{Scheduler.TaskBuilder.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "delay":
               delayMillis[0] = args[0] instanceof Duration duration ? duration.toMillis() : ((TimeUnit)args[1]).toMillis((Long)args[0]);
               return self[0];
            case "schedule":
               Runnable run = job instanceof Runnable runnable ? runnable : () -> ((Consumer<Object>)job).accept(null);
               queue.add(new Task(now + delayMillis[0], sequence++, run));
               return null;
            default:
               return method.getReturnType().isInstance(self[0]) ? self[0] : neutral(method.getReturnType());
         }
      });
      return self[0];
   }

   static Player newPlayer() {
      return newPlayer("Steve", UUID.fromString("00000000-0000-0000-0000-000000000042"));
   }

   static Player newPlayer(String username, UUID id) {
      Player created = (Player)Proxy.newProxyInstance(loader(), new Class<?>[]{Player.class}, (proxy, method, args) -> {
         String name = method.getName();
         if (name.equals(failOn)) {
            throw new IllegalStateException("simulated failure in " + name);
         }

         switch (name) {
            case "isActive":
               return active;
            case "getUsername":
               return username;
            case "getUniqueId":
               return id;
            case "getPing":
               return 42L;
            case "getCurrentServer":
               if (currentServer == null) {
                  return Optional.empty();
               }

               ServerInfo info = new ServerInfo(currentServer, new InetSocketAddress("localhost", 25565));
               Object registered = Proxy.newProxyInstance(loader(), new Class<?>[]{RegisteredServer.class}, (p, m, a) -> {
                  switch (m.getName()) {
                     case "getServerInfo":
                        return info;
                     case "getPlayersConnected":
                        return List.copyOf(online);
                     default:
                        return neutral(m.getReturnType());
                  }
               });
               return Optional.of(
                  Proxy.newProxyInstance(loader(), new Class<?>[]{ServerConnection.class}, (p, m, a) -> {
                     switch (m.getName()) {
                        case "getServerInfo":
                           return info;
                        case "getServer":
                           return registered;
                        default:
                           return neutral(m.getReturnType());
                     }
                  })
               );
            case "spoofChatInput":
               event("chat:" + args[0]);
               return null;
            case "hasPermission":
               return permissions.contains((String)args[0]);
            case "showTitle":
               event("title:" + describe((Title)args[0]));
               return null;
            case "sendActionBar":
               event("actionbar:" + text(firstComponent(args)));
               return null;
            case "sendMessage":
               event("message:" + text(firstComponent(args)));
               return null;
            case "showBossBar":
               BossBar shown = (BossBar)args[0];
               event("bossbar-show:" + text(shown.name()) + "|" + shown.color() + "|" + shown.overlay() + "|" + shown.progress());
               return null;
            case "hideBossBar":
               event("bossbar-hide:" + text(((BossBar)args[0]).name()));
               return null;
            case "playSound":
               Sound sound = (Sound)args[0];
               event("sound:" + sound.name().asString() + "|" + sound.volume() + "|" + sound.pitch() + "|" + sound.source());
               return null;
            case "hashCode":
               return System.identityHashCode(proxy);
            case "equals":
               return proxy == args[0];
            case "toString":
               return "FakePlayer(" + username + ")";
            default:
               return neutral(method.getReturnType());
         }
      });
      online.add(created);
      return created;
   }

   static String describe(Title title) {
      Title.Times times = title.times();
      String fades = times == null ? "default" : times.fadeIn().toMillis() + "/" + times.stay().toMillis() + "/" + times.fadeOut().toMillis();
      return text(title.title()) + "|" + text(title.subtitle()) + "|" + fades;
   }

   static Component firstComponent(Object[] args) {
      for (Object argument : args) {
         if (argument instanceof ComponentLike like) {
            return like.asComponent();
         }
      }

      return Component.empty();
   }

   static String text(Component component) {
      StringBuilder builder = new StringBuilder();
      append(component, builder);
      return builder.toString();
   }

   static void append(Component component, StringBuilder builder) {
      if (component instanceof TextComponent text) {
         builder.append(text.content());
      }

      for (Component child : component.children()) {
         append(child, builder);
      }
   }

   static Object neutral(Class<?> type) {
      if (type == boolean.class) {
         return false;
      } else if (type == int.class) {
         return 0;
      } else if (type == long.class) {
         return 0L;
      } else if (type == double.class) {
         return 0.0;
      } else if (type == float.class) {
         return 0.0F;
      } else if (type == short.class) {
         return (short)0;
      } else if (type == byte.class) {
         return (byte)0;
      } else if (type == char.class) {
         return (char)0;
      } else {
         return type == Optional.class ? Optional.empty() : null;
      }
   }

   static String jarOf(Class<?> type) {
      try {
         String path = type.getProtectionDomain().getCodeSource().getLocation().getPath();
         return path.substring(path.lastIndexOf('/') + 1);
      } catch (Exception e) {
         return "unknown";
      }
   }

   static void check(boolean condition, String name) {
      if (condition) {
         passed++;
         System.out.println("  ok    " + name);
         return;
      }

      failed++;
      String[] detail = name.split("\\n", -1);
      System.out.println("  FAIL  " + detail[0]);
      for (int i = 1; i < detail.length; i++) {
         System.out.println("          " + detail[i]);
      }
      StackTraceElement location = failureLocation();
      if (location != null) {
         System.out.println("          at " + location.getClassName() + "."
            + location.getMethodName() + "(" + location.getFileName() + ":" + location.getLineNumber() + ")");
      }
   }

   private static StackTraceElement failureLocation() {
      for (StackTraceElement element : Thread.currentThread().getStackTrace()) {
         if (!element.getClassName().equals(M1Runtime.class.getName())
            && !element.getClassName().equals(Thread.class.getName())) {
            return element;
         }
      }
      return null;
   }
}
