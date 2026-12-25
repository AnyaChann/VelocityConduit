import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.configs.EmptiedFolders;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M2 end to end without a proxy: real TriggerManager + TriggerFactory + JsonStateStore + the M1 actions, driven with
 * the fake players / scheduler / clock of {@link M1Runtime}. Runs on Adventure 4.x and 5.x like M1Runtime.
 * Prints one line per check, exit code 1 on failure.
 */
public class M2Runtime {
   private static final String TRIGGERS = """
      triggers:
        welcome:
          on: first_join
          actions:
            - type: message
              message: "welcome %player_name% first=%first_join% on=%trigger%"
        hello:
          on: join
          actions:
            - type: message
              message: "hello %player_name% first=%first_join% from=[%previous_server%]"
        moved:
          on: server_switch
          from: lobby
          to: [survival, creative]
          actions:
            - type: message
              message: "moved from %previous_server% to %server_name% (%trigger%)"
        bye:
          on: disconnect
          actions:
            - type: broadcast
              message: "bye %player_name%"
      """;

   private static final List<String> storeErrors = new ArrayList<>();
   private static final List<String> managerErrors = new ArrayList<>();
   private static final List<Runnable> storeTasks = new ArrayList<>();
   private static final ActionSequence.Scheduler storeScheduler = (delay, task) -> storeTasks.add(task);
   private static Player steve;
   private static Player alex;

   public static void main(String[] args) {
      Path directory = null;
      try {
         System.out.println("Adventure on the classpath: " + M1Runtime.jarOf(Component.class));
         M1Runtime.installFakePlugin();
         M1Runtime.online.clear();
         steve = M1Runtime.newPlayer("Steve", UUID.fromString("00000000-0000-0000-0000-000000000001"));
         alex = M1Runtime.newPlayer("Alex", UUID.fromString("00000000-0000-0000-0000-000000000002"));
         directory = Files.createTempDirectory("m2runtime");
         scenarios(directory);
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         M1Runtime.failed++;
      } finally {
         deleteRecursively(directory);
      }

      System.out.println("\n" + M1Runtime.passed + " passed, " + M1Runtime.failed + " failed");
      System.exit(M1Runtime.failed == 0 ? 0 : 1);
   }

   private static void scenarios(Path directory) throws Exception {
      Path stateFile = directory.resolve("state.json");
      JsonStateStore store = JsonStateStore.open(stateFile, storeScheduler, (message, error) -> storeErrors.add(message));
      TriggerManager manager = new TriggerManager(store, (message, error) -> managerErrors.add(message));
      apply(manager, TRIGGERS);

      // 1. first ever join: first_join runs before join, with the right variables
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect(
         "first join: first_join then join",
         "t=0 message:welcome Steve first=true on=first_join",
         "t=0 message:hello Steve first=true from=[]"
      );

      // 2. same player again: only join, first=false
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("second join of the same player is not a first join", "t=0 message:hello Steve first=false from=[]");

      // 3. a different player is new
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.expect(
         "another player has their own first join",
         "t=0 message:welcome Alex first=true on=first_join",
         "t=0 message:hello Alex first=true from=[]"
      );

      // 4. server_switch with from/to filters (case-insensitive names)
      start("survival");
      manager.connected(steve, "lobby");
      M1Runtime.expect("switch lobby -> survival matches", "t=0 message:moved from lobby to survival (server_switch)");
      start("creative");
      manager.connected(steve, "Lobby");
      M1Runtime.expect("switch Lobby -> creative matches (case-insensitive)", "t=0 message:moved from Lobby to creative (server_switch)");
      start("lobby");
      manager.connected(steve, "survival");
      M1Runtime.expect("switch survival -> lobby does not match");
      start("hub");
      manager.connected(steve, "lobby");
      M1Runtime.expect("switch lobby -> hub does not match");
      check(store.seenCount() == 2, "server switches never mark a player as seen (" + store.seenCount() + " players known)");

      // 5. disconnect: the broadcast reaches everyone online
      start("survival");
      manager.disconnected(steve);
      M1Runtime.expect("disconnect broadcast reaches both online players", "t=0 message:bye Steve", "t=0 message:bye Steve");

      // 6. delays inside a trigger, and the player leaving during one
      apply(
         manager,
         """
         triggers:
           slow:
             on: join
             actions:
               - type: message
                 message: "now"
               - delay: 3s
               - type: message
                 message: "later"
         """
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("trigger delays use the scheduler", "t=0 message:now", "t=3000 message:later");
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.active = false;
      M1Runtime.runClock();
      M1Runtime.expect("player leaves during a trigger delay: the rest is dropped", "t=0 message:now");

      // 7. a failing step inside one trigger does not stop the next trigger
      apply(
         manager,
         """
         triggers:
           a:
             on: join
             actions:
               - type: actionbar
                 message: "x"
           b:
             on: join
             actions:
               - type: message
                 message: "b ran"
         """
      );
      start("lobby");
      M1Runtime.failOn = "sendActionBar";
      manager.connected(steve, null);
      M1Runtime.failOn = null;
      M1Runtime.expect("trigger b still runs when trigger a fails", "t=0 message:b ran");
      check(M1Runtime.warnings.size() == 1 && M1Runtime.warnings.get(0).contains("action 1") && M1Runtime.warnings.get(0).contains("trigger a"), "the failure is logged with trigger and step " + M1Runtime.warnings);

      // 8. nothing escapes into the event system when the state store breaks
      StateStore broken = new StateStore() {
         public boolean markSeen(UUID id) {
            throw new IllegalStateException("disk on fire");
         }

         public boolean hasSeen(UUID id) {
            return false;
         }

         public int seenCount() {
            return 0;
         }

         public void touch(UUID id) {
         }

         public void rememberName(UUID id, String name) {
         }

         public List<UUID> findByName(String name) {
            return List.of();
         }

         public long lastSeen(UUID id) {
            return -1L;
         }

         public boolean tryClaim(UUID id, String trigger, long cooldownMillis, int maxTimes) {
            return true;
         }

         public int runCount(UUID id, String trigger) {
            return 0;
         }

         public boolean resetTriggers(UUID id, String trigger) {
            return false;
         }

         public boolean forget(UUID id) {
            return false;
         }

         public int prune(long cutoffMillis, java.util.function.Predicate<UUID> online) {
            return 0;
         }

         public void flush() {
         }

         public void close() {
         }
      };
      List<String> errors = new ArrayList<>();
      TriggerManager fragile = new TriggerManager(broken, (message, error) -> errors.add(message));
      apply(fragile, TRIGGERS);
      boolean threw = false;
      try {
         fragile.connected(steve, null);
      } catch (Throwable t) {
         threw = true;
      }

      check(!threw && errors.size() == 1 && errors.get(0).contains("Steve"), "a failing store is reported, not thrown " + errors);

      // 9. reload: replacing the set takes effect at once, an empty set silences everything
      apply(manager, TRIGGERS);
      start("lobby");
      manager.connected(steve, null);
      check(M1Runtime.events.size() == 1, "after applying the full set, join triggers run again");
      manager.apply(TriggerSet.EMPTY);
      start("lobby");
      manager.connected(steve, null);
      manager.disconnected(steve);
      M1Runtime.expect("an empty trigger set runs nothing");
      apply(manager, TRIGGERS);

      // 10. persistence: after a restart the same players are still known, new ones are not
      store.flush();
      check(Files.exists(stateFile) && storeErrors.isEmpty(), "state.json was written " + storeErrors);
      JsonStateStore restarted = JsonStateStore.open(stateFile, storeScheduler, (message, error) -> storeErrors.add(message));
      TriggerManager manager2 = new TriggerManager(restarted, (message, error) -> managerErrors.add(message));
      apply(manager2, TRIGGERS);
      start("lobby");
      manager2.connected(steve, null);
      M1Runtime.expect("after a restart a known player is not a first join", "t=0 message:hello Steve first=false from=[]");
      Player zed = M1Runtime.newPlayer("Zed", UUID.fromString("00000000-0000-0000-0000-000000000003"));
      start("lobby");
      manager2.connected(zed, null);
      M1Runtime.expect(
         "after a restart a new player still gets first_join",
         "t=0 message:welcome Zed first=true on=first_join",
         "t=0 message:hello Zed first=true from=[]"
      );
      check(managerErrors.isEmpty(), "no unexpected manager errors " + managerErrors);

      configFiles(directory.resolve("plugin"));
   }

   /** The real ConfigManager on a real directory: default files, reading triggers/, and an all-or-nothing reload. */
   private static void configFiles(Path data) throws Exception {
      M1Runtime.setField(VelocityConduit.instance, "dataDirectory", data);
      ConfigManager config = new ConfigManager(VelocityConduit.instance);
      check(
         Files.exists(data.resolve("config.yaml")) && Files.exists(data.resolve("commands").resolve("default.yaml")) && Files.exists(data.resolve("triggers").resolve("default.yaml")),
         "first start creates config.yaml, commands/default.yaml and triggers/default.yaml"
      );

      Problems first = new Problems();
      boolean loaded = config.reload(first, true);
      check(loaded && first.size() == 0 && config.getTriggerFileCount() == 1 && config.getTriggerSources().size() == 1, "default trigger file is read cleanly " + first.entries());

      Files.writeString(data.resolve("triggers").resolve("broken.yml"), "triggers: [");
      Problems broken = new Problems();
      boolean applied = config.reload(broken, false);
      boolean keptOld = config.getTriggerSources().size() == 1 && config.getTriggerFileCount() == 1;
      boolean named = broken.entries().stream().anyMatch(e -> e.toString().contains("triggers/broken.yml"));
      check(!applied && keptOld && named, "a broken trigger file aborts the reload, names the file and keeps the old sources " + broken.entries());

      Files.writeString(data.resolve("triggers").resolve("broken.yml"), "triggers:\n  extra:\n    on: join\n    actions:\n      - type: message\n        message: hi\n");
      Files.writeString(data.resolve("triggers").resolve("ignored.txt"), "not yaml, not read");
      Problems fixed = new Problems();
      boolean reloaded = config.reload(fixed, false);
      check(reloaded && config.getTriggerFileCount() == 2 && config.getTriggerSources().size() == 2 && fixed.size() == 0, "after fixing the file the reload applies and other files are ignored " + fixed.entries());

      Problems parsed = new Problems();
      TriggerSet set = TriggerFactory.parse(config.getTriggerSources(), parsed);
      // Count the shipped examples instead of hard-coding them, so refreshing the defaults does not break this check.
      int shippedExamples;
      try (var stream = M2Runtime.class.getResourceAsStream("/default-triggers.yaml")) {
         shippedExamples = YamlDocument.create(stream).getSection("triggers").getKeys().size();
      }
      check(set.all().size() == 1 && set.disabled() == shippedExamples && parsed.size() == 0,
         "loaded sources parse to the extra trigger plus the " + shippedExamples + " disabled examples " + parsed.entries());

      // Removing default.yaml while another YAML source remains is intentional: reload must not restore it beside that file.
      Files.delete(data.resolve("triggers").resolve("default.yaml"));
      Problems noSeedBesideCustom = new Problems();
      boolean customOnly = config.reload(noSeedBesideCustom, false);
      check(
         customOnly && !Files.exists(data.resolve("triggers").resolve("default.yaml"))
            && config.getTriggerFileCount() == 1 && config.getTriggerSources().size() == 1 && noSeedBesideCustom.size() == 0,
         "a missing default is not recreated while another trigger YAML file remains " + noSeedBesideCustom.entries()
      );

      deleteRecursively(data.resolve("triggers"));
      Problems recreated = new Problems();
      boolean again = config.reload(recreated, false);
      check(
         again && Files.isDirectory(data.resolve("triggers"))
            && Files.isRegularFile(data.resolve("triggers").resolve("default.yaml"))
            && config.getTriggerFileCount() == 1 && config.getTriggerSources().size() == 1 && recreated.size() == 0,
         "a deleted/empty triggers folder gets the bundled default recreated on reload (reload=" + again
            + ", dir=" + Files.isDirectory(data.resolve("triggers")) + ", files=" + config.getTriggerFileCount() + ") " + recreated.entries()
      );
      Path triggerDirectory = data.resolve("triggers");
      Path bundledTrigger = triggerDirectory.resolve("default.yaml");
      Files.deleteIfExists(bundledTrigger);
      Path noSeedMarker = triggerDirectory.resolve(".editor-no-default-seed");
      Files.writeString(noSeedMarker, "intentional-empty\\n", StandardCharsets.UTF_8); // as an older version left it

      Problems explicitEmpty = new Problems();
      boolean remainsEmpty = config.reload(explicitEmpty, false);
      check(remainsEmpty && !Files.exists(bundledTrigger)
            && config.getTriggerFileCount() == 0 && config.getTriggerSources().isEmpty() && explicitEmpty.size() == 0,
         "an explicit last-file deletion stays empty on reload instead of restoring default.yaml");
      check(!Files.exists(noSeedMarker), "the hidden file that said so in an older version is taken over");

      ConfigManager restarted = new ConfigManager(VelocityConduit.instance);
      Problems afterRestart = new Problems();
      boolean restartedEmpty = restarted.reload(afterRestart, false);
      check(restartedEmpty && !Files.exists(bundledTrigger)
            && restarted.getTriggerFileCount() == 0 && restarted.getTriggerSources().isEmpty() && afterRestart.size() == 0,
         "the intentional empty-folder choice survives ConfigManager reinitialization");

      EmptiedFolders.remove(triggerDirectory);
      Problems seedAgain = new Problems();
      boolean restored = config.reload(seedAgain, false);
      check(restored && Files.isRegularFile(bundledTrigger) && config.getTriggerFileCount() == 1
            && config.getTriggerSources().size() == 1 && seedAgain.size() == 0,
         "without that note a folder without a file gets the bundled default again");
   }

   private static void start(String server) {
      M1Runtime.reset(true);
      M1Runtime.currentServer = server;
   }

   private static void apply(TriggerManager manager, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems);
      if (problems.size() > 0) {
         throw new IllegalStateException("test triggers are not clean: " + problems.entries());
      }

      manager.apply(set);
   }

   private static void check(boolean condition, String name) {
      M1Runtime.check(condition, name);
   }

   private static void deleteRecursively(Path root) {
      if (root == null) {
         return;
      }

      try (Stream<Path> walk = Files.walk(root)) {
         walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
      } catch (Exception ignored) {
      }
   }
}
