import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * M34b, section 5.3: how long it takes, and how much memory it needs, to read and validate a large configuration.
 * A measurement to write down, not a check (no pass or fail, so run.ps1 and run.sh do not run it): rerun it when a change
 * could make a reload slower, and compare with docs/M34_ACCEPTANCE.md. Usage:
 * {@code java -cp <classpath> M34bReloadSize [definitions per kind]} (default 1000).
 */
public final class M34bReloadSize {
   private static ConfigManager.Source commands(int from, int to) throws Exception {
      StringBuilder yaml = new StringBuilder();
      for (int i = from; i < to; i++) {
         yaml.append("cmd").append(i).append(":\n  type: sequence\n  command: cmd").append(i)
            .append("\n  actions:\n  - type: message\n    message: \"hello there ").append(i)
            .append("\"\n  - delay: 1s\n  - type: title\n    title: \"<gold>Hi\"\n    subtitle: \"<gray>there\"\n");
      }
      return new ConfigManager.Source("commands/bulk-" + from + ".yaml", YamlDocument.create(new ByteArrayInputStream(yaml.toString().getBytes(StandardCharsets.UTF_8))));
   }

   private static ConfigManager.Source triggers(int from, int to) throws Exception {
      StringBuilder yaml = new StringBuilder();
      for (int i = from; i < to; i++) {
         yaml.append("trg").append(i).append(":\n  on: join\n  cooldown: 5s\n  conditions:\n  - permission: vip\n  actions:\n  - type: message\n    message: \"welcome back ")
            .append(i).append("\"\n  - type: sound\n    sound: entity.player.levelup\n");
      }
      return new ConfigManager.Source("triggers/bulk-" + from + ".yaml", YamlDocument.create(new ByteArrayInputStream(yaml.toString().getBytes(StandardCharsets.UTF_8))));
   }

   private static long usedMb() {
      System.gc();
      System.gc();
      Runtime rt = Runtime.getRuntime();
      return (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
   }

   public static void main(String[] args) throws Exception {
      int n = args.length > 0 ? Integer.parseInt(args[0]) : 1000;
      int perFile = 50;
      List<ConfigManager.Source> commandSources = new ArrayList<>();
      List<ConfigManager.Source> triggerSources = new ArrayList<>();
      long t0 = System.nanoTime();
      for (int i = 0; i < n; i += perFile) {
         commandSources.add(commands(i, Math.min(n, i + perFile)));
         triggerSources.add(triggers(i, Math.min(n, i + perFile)));
      }
      System.out.printf("built %d commands and %d triggers in %d files: %d ms (YAML parsing, as the loader's file read%n", n, n, commandSources.size() * 2, (System.nanoTime() - t0) / 1_000_000);

      Path dir = Files.createTempDirectory("m34b-size");
      ActionSequence.Scheduler now = (delay, task) -> task.run();
      JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), now, (message, error) -> { });
      TriggerManager manager = new TriggerManager(store, (message, error) -> { }, now, System::currentTimeMillis, RegistrySet.builtIns().build());

      long before = usedMb();
      long best = Long.MAX_VALUE;
      for (int run = 1; run <= 5; run++) {
         Problems problems = new Problems();
         long start = System.nanoTime();
         CommandsManager.ParsedCommands parsed = CommandsManager.parseCommands(commandSources, problems, RegistrySet.builtIns().build());
         var set = manager.parse(triggerSources, problems, ChainSettings.DEFAULTS);
         var signatures = CommandsManager.signatures(commandSources, triggerSources);
         long ms = (System.nanoTime() - start) / 1_000_000;
         best = Math.min(best, ms);
         if (run == 1) {
            problems.entries().stream().limit(6).forEach(e -> System.out.println("   problem: " + e));
         }
         System.out.printf("run %d: %d ms, %d commands, %d triggers, %d signatures, %d problems%n", run, ms, parsed.commands().size(), set.all().size(), signatures.size(), problems.size());
      }
      long after = usedMb();
      System.out.printf("best of 5: %d ms for %d definitions; heap after: %d MB (before: %d MB)%n", best, n * 2, after, before);
   }
}
