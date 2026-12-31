import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-logic checks for M4 (trigger chains): the 'then' field and the run_trigger action (syntax, errors, where they
 * are reported), the 'chain' event, the load-time graph checks (loops are allowed and count as one level, a chain
 * deeper than chain.max-depth is an error, calls that cannot work are warnings) and the 'chain' settings of
 * config.yaml. Needs no proxy. Prints one line per check, exit code 1 on failure.
 */
public class M4Check {
   private static int passed;
   private static int failed;
   private static final String MSG = "      - type: message\n        message: hi\n";
   private static final ChainSettings DEFAULTS = ChainSettings.DEFAULTS;

   public static void main(String[] args) {
      try {
         section("settings record", M4Check::settingsRecord);
         section("then and run_trigger: syntax", M4Check::syntax);
         section("then and run_trigger: errors", M4Check::errors);
         section("loops are allowed", M4Check::loops);
         section("depth", M4Check::depth);
         section("calls that cannot work", M4Check::references);
         section("chain settings in config.yaml", M4Check::configSettings);
         section("shipped files", M4Check::shipped);
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private interface Body {
      void run() throws Exception;
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
         System.out.println("  FAIL  section '" + name + "' threw " + t);
      }
   }

   // ---------------------------------------------------------------- helpers

   /** One trigger that sends a message; 'then' lists the triggers it calls afterwards. */
   private static String trig(String name, String on, String... then) {
      String thenLine = then.length == 0 ? "" : "    then: [" + String.join(", ", then) + "]\n";
      return "  " + name + ":\n    on: " + on + "\n    actions:\n" + MSG + thenLine;
   }

   private static String doc(String... blocks) {
      return "triggers:\n" + String.join("", blocks);
   }

   /** Each string is one file; the files are loaded together, as the plugin does. */
   private static TriggerSet load(Problems problems, ChainSettings chain, String... files) throws Exception {
      List<ConfigManager.Source> sources = new ArrayList<>();

      for (int index = 0; index < files.length; index++) {
         YamlDocument document = YamlDocument.create(new ByteArrayInputStream(files[index].getBytes(StandardCharsets.UTF_8)));
         Section root = document.contains("triggers") ? document.getSection("triggers") : document;
         sources.add(new ConfigManager.Source("triggers/t" + (index + 1) + ".yml", root));
      }

      return TriggerFactory.parse(sources, problems, chain);
   }

   private static TriggerSet load(Problems problems, String... files) throws Exception {
      return load(problems, DEFAULTS, files);
   }

   private static String describe(Problems problems) {
      return problems.entries().isEmpty() ? "(no problems)" : problems.entries().toString();
   }

   private static boolean has(Problems problems, Problems.Level level, String fragment) {
      return problems.entries().stream().anyMatch(e -> e.level() == level && e.toString().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)));
   }

   private static void expectClean(String name, int triggers, ChainSettings chain, String... files) throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, chain, files);
      boolean ok = set.all().size() == triggers && problems.size() == 0;
      check(ok, name + (ok ? "" : "  -> loaded=" + set.all().size() + " " + describe(problems)));
   }

   private static void expectError(String name, String fragment, String... files) throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, files);
      boolean ok = set.skipped() >= 1 && has(problems, Problems.Level.ERROR, fragment);
      check(ok, "error: " + name + (ok ? "" : "  -> skipped=" + set.skipped() + " " + describe(problems)));
   }

   /** A load that must give warnings but no errors, and keep every trigger that is enabled and valid. */
   private static void expectWarning(String name, int triggers, String fragment, String... files) throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, files);
      boolean ok = set.all().size() == triggers && !problems.hasErrors() && has(problems, Problems.Level.WARN, fragment);
      check(ok, "warning: " + name + (ok ? "" : "  -> loaded=" + set.all().size() + " " + describe(problems)));
   }

   private static List<String> targets(Trigger trigger) {
      List<String> result = new ArrayList<>();
      for (ActionSequence.Step step : trigger.actions().steps()) {
         if (step.action() instanceof RunTriggerAction call) {
            result.add(call.target());
         }
      }

      return result;
   }

   /** t1 (join) calls t2 (chain) calls t3 ... tN: a chain that is N levels deep. */
   private static String chainOf(int levels) {
      StringBuilder blocks = new StringBuilder();
      for (int i = 1; i <= levels; i++) {
         blocks.append(i < levels ? trig("t" + i, i == 1 ? "join" : "chain", "t" + (i + 1)) : trig("t" + i, i == 1 ? "join" : "chain"));
      }

      return doc(blocks.toString());
   }

   private static ChainSettings depthLimit(int maxDepth) {
      return new ChainSettings(maxDepth, DEFAULTS.maxRuns(), DEFAULTS.retries(), DEFAULTS.retryDelayMillis());
   }

   // ---------------------------------------------------------------- the settings record

   private static void settingsRecord() {
      check(DEFAULTS.maxDepth() == 100 && DEFAULTS.maxRuns() == 100 && DEFAULTS.retries() == 3 && DEFAULTS.retryDelayMillis() == 1000L, "defaults: depth 100, 100 runs, 3 retries, 1s apart");
      check(TriggerType.parse("chain") == TriggerType.CHAIN && TriggerType.parse("Chain") == TriggerType.CHAIN, "TriggerType parses 'chain'");
      check(TriggerType.validValues().contains("chain"), "validValues lists chain (" + TriggerType.validValues() + ")");
   }

   // ---------------------------------------------------------------- syntax

   private static void syntax() throws Exception {
      expectClean("then with one name", 2, DEFAULTS, doc(trig("a", "join", "b"), trig("b", "chain")));
      expectClean("then with a list", 3, DEFAULTS, doc(trig("a", "join", "b", "c"), trig("b", "chain"), trig("c", "chain")));
      expectClean("a trigger can listen to an event and to chain", 2, DEFAULTS, doc(trig("a", "join", "b"), trig("b", "[server_switch, chain]")));
      expectClean("the target name is case-insensitive", 2, DEFAULTS, doc(trig("a", "join", "B"), trig("b", "chain")));
      expectClean("an empty then list is nothing", 1, DEFAULTS, doc("  a:\n    on: join\n    then: []\n    actions:\n" + MSG));
      expectClean("run_trigger as an action", 2, DEFAULTS, doc("  a:\n    on: join\n    actions:\n" + MSG + "      - type: run_trigger\n        trigger: b\n" + MSG, trig("b", "chain")));
      expectClean("run_trigger type is case-insensitive and accepts '-'", 2, DEFAULTS, doc("  a:\n    on: join\n    actions:\n      - type: Run-Trigger\n        trigger: b\n", trig("b", "chain")));
      expectClean("triggers in different files call each other", 2, DEFAULTS, doc(trig("a", "join", "b")), doc(trig("b", "chain")));
      expectClean("a disabled trigger is not validated, even with a bad then", 1, DEFAULTS, doc(trig("a", "join"), "  off:\n    on: join\n    enabled: false\n    then: {x: y}\n"));

      Problems problems = new Problems();
      TriggerSet set = load(problems, doc(trig("a", "join", "b", "c"), trig("b", "chain"), trig("c", "chain")));
      Trigger a = set.find("a");
      check(a != null && targets(a).equals(List.of("b", "c")), "then becomes calls at the end of the steps, in order " + (a == null ? "" : targets(a)));
      check(a != null && a.actions().steps().size() == 3 && a.actions().steps().get(0).action() != null && !(a.actions().steps().get(0).action() instanceof RunTriggerAction), "the listed actions stay in front of the then calls");

      Problems mixed = new Problems();
      TriggerSet both = load(
         mixed, doc("  a:\n    on: join\n    actions:\n      - type: run_trigger\n        trigger: b\n" + MSG + "    then: [c]\n", trig("b", "chain"), trig("c", "chain"))
      );
      check(both.find("a") != null && targets(both.find("a")).equals(List.of("b", "c")), "run_trigger steps keep their place and then comes last " + (both.find("a") == null ? "" : targets(both.find("a"))));

      check(set.find("A") == a && set.find("nope") == null && set.find(null) == null, "TriggerSet.find is case-insensitive and null-safe");
      check(set.find("b").on().equals(java.util.EnumSet.of(TriggerType.CHAIN)), "on: chain is stored as the CHAIN event");
      check(set.get(TriggerType.CHAIN).size() == 2 && set.get(TriggerType.JOIN).size() == 1, "chain-only triggers are indexed under CHAIN, never under a real event");

      // a delay at the end only does nothing when no then follows it
      Problems tail = new Problems();
      load(tail, doc("  a:\n    on: join\n    actions:\n" + MSG + "      - delay: 2s\n", trig("keep", "join")));
      check(has(tail, Problems.Level.WARN, "delay at the end"), "a trailing delay without then still warns " + describe(tail));
      Problems tailThen = new Problems();
      TriggerSet delayed = load(tailThen, doc("  a:\n    on: join\n    actions:\n" + MSG + "      - delay: 2s\n    then: [b]\n", trig("b", "chain")));
      check(delayed.all().size() == 2 && tailThen.size() == 0, "a trailing delay before then is meaningful: no warning " + describe(tailThen));
   }

   // ---------------------------------------------------------------- errors

   private static void errors() throws Exception {
      expectError("run_trigger without a trigger", "needs a 'trigger'", doc("  a:\n    on: join\n    actions:\n      - type: run_trigger\n"));
      expectError("run_trigger with a bad name", "must be a trigger name", doc("  a:\n    on: join\n    actions:\n      - type: run_trigger\n        trigger: \"bad name\"\n"));
      expectError("run_trigger with a list", "must be a trigger name", doc("  a:\n    on: join\n    actions:\n      - type: run_trigger\n        trigger: [b, c]\n"));
      expectError("the error names file, trigger and action", "triggers/t1.yml > a > action 2", doc("  a:\n    on: join\n    actions:\n" + MSG + "      - type: run_trigger\n"));
      expectError("then as a section", "'then' must be the name of a trigger", doc("  a:\n    on: join\n    then:\n      x: y\n    actions:\n" + MSG));
      expectError("then with a bad name", "'then' must be the name of a trigger", doc("  a:\n    on: join\n    then: [\"bad name\"]\n    actions:\n" + MSG));
      expectError("the then error names file and trigger", "triggers/t1.yml > a > then", doc("  a:\n    on: join\n    then: [[x]]\n    actions:\n" + MSG));
      expectError("then without actions is still an error for the missing actions", "missing required field 'actions'", doc("  a:\n    on: join\n    then: [b]\n"));

      Problems unknown = new Problems();
      load(unknown, doc("  a:\n    on: join\n    actions:\n      - type: run_trigger\n        trigger: b\n        delay_after: 2\n", trig("b", "chain")));
      check(has(unknown, Problems.Level.WARN, "unknown field 'delay_after'") && !unknown.hasErrors(), "run_trigger warns about an unknown field " + describe(unknown));

      // M43d: a typed command starts a chain of its own with run_trigger
      Problems command = new Problems();
      List<Object> entries = List.of(Map.of("type", "run_trigger", "trigger", "x"));
      check(ActionParser.parse("cmd", entries, List.of(), "commands/c.yml > go", command) != null && !command.hasErrors(), "a command's actions can use run_trigger " + describe(command));
      Problems commandOk = new Problems();
      check(ActionParser.parse("cmd", List.of(Map.of("type", "message", "message", "hi")), List.of(), "commands/c.yml > go", commandOk) != null && commandOk.size() == 0, "a command's actions are parsed as before");

      Problems valid = new Problems();
      check(ActionParser.parse("t", entries, List.of(), "triggers/t.yml > a", valid, true, List.of()) != null && valid.size() == 0, "the trigger flavour of the parser accepts run_trigger " + describe(valid));
   }

   // ---------------------------------------------------------------- loops

   private static void loops() throws Exception {
      expectClean("a trigger that calls itself", 1, DEFAULTS, doc(trig("a", "[join, chain]", "a")));
      expectClean("two triggers that call each other", 2, DEFAULTS, doc(trig("a", "[join, chain]", "b"), trig("b", "chain", "a")));
      expectClean("a loop over several files", 3, DEFAULTS, doc(trig("a", "[join, chain]", "b")), doc(trig("b", "chain", "c")), doc(trig("c", "chain", "a")));
      expectClean("a loop with a way out", 3, DEFAULTS, doc(trig("a", "[join, chain]", "b"), trig("b", "chain", "a", "out"), trig("out", "chain")));
   }

   // ---------------------------------------------------------------- depth

   private static void depth() throws Exception {
      expectClean("a chain exactly as deep as max-depth loads", 5, depthLimit(5), chainOf(5));
      expectClean("a single trigger is one level", 1, depthLimit(1), doc(trig("a", "join")));

      Problems tooDeep = new Problems();
      TriggerSet set = load(tooDeep, depthLimit(4), chainOf(5));
      boolean named = has(tooDeep, Problems.Level.ERROR, "5 levels deep") && has(tooDeep, Problems.Level.ERROR, "t1 -> t2 -> t3 -> t4 -> t5") && has(tooDeep, Problems.Level.ERROR, "chain.max-depth (4)") && has(tooDeep, Problems.Level.ERROR, "triggers/t1.yml > t1");
      check(named, "one level too deep: an error with the longest path and the limit " + describe(tooDeep));
      check(set.find("t1") == null && set.find("t2") != null && set.skipped() == 1 && tooDeep.errors() == 1, "only the trigger that starts the deep chain is dropped (" + set.all().size() + " loaded, " + set.skipped() + " skipped)");

      // chain-only triggers are not where a chain starts: only a trigger with a real event is dropped
      Problems deepChainOnly = new Problems();
      TriggerSet noRoot = load(deepChainOnly, depthLimit(2), doc(trig("a", "join", "b"), trig("b", "chain", "c"), trig("c", "chain")));
      check(noRoot.find("a") == null && noRoot.find("b") != null && deepChainOnly.errors() == 1, "a deep chain drops its starting trigger, not the chain-only ones behind it " + describe(deepChainOnly));

      // a trigger that listens to an event AND chain is a start too
      Problems both = new Problems();
      TriggerSet mixed = load(both, depthLimit(1), doc(trig("a", "join", "b"), trig("b", "[server_switch, chain]", "c"), trig("c", "chain")));
      check(mixed.find("a") == null && mixed.find("b") == null && both.errors() == 2, "every trigger an event can start is checked, also one that is called by others " + describe(both));

      // loops count as one level, however large
      String loop = doc(trig("t1", "join", "a"), trig("a", "chain", "b"), trig("b", "chain", "a", "c"), trig("c", "chain"));
      expectClean("a loop is one level: t1, loop(a b), c is 3 levels", 4, depthLimit(3), loop);
      Problems loopTooDeep = new Problems();
      TriggerSet loopSet = load(loopTooDeep, depthLimit(2), loop);
      check(loopSet.find("t1") == null && has(loopTooDeep, Problems.Level.ERROR, "loop(a, b)") && has(loopTooDeep, Problems.Level.ERROR, "3 levels deep"), "the path shows a loop as one level " + describe(loopTooDeep));

      String ring = doc(trig("t1", "join", "r1"), trig("r1", "chain", "r2"), trig("r2", "chain", "r3"), trig("r3", "chain", "r4"), trig("r4", "chain", "r5"), trig("r5", "chain", "r6"), trig("r6", "chain", "r1"));
      expectClean("a ring of six triggers is one level", 7, depthLimit(2), ring);

      // diamonds and shared targets are fine: depth is the longest path, not the number of paths
      String diamond = doc(trig("a", "join", "b", "c"), trig("b", "chain", "d"), trig("c", "chain", "d"), trig("d", "chain"));
      expectClean("a diamond is three levels", 4, depthLimit(3), diamond);
      Problems diamondTooDeep = new Problems();
      load(diamondTooDeep, depthLimit(2), diamond);
      check(diamondTooDeep.errors() == 1, "a diamond is an error one level lower " + describe(diamondTooDeep));

      String stacked = doc(trig("a", "join", "b1", "b2"), trig("b1", "chain", "c"), trig("b2", "chain", "c"), trig("c", "chain", "d1", "d2"), trig("d1", "chain", "e"), trig("d2", "chain", "e"), trig("e", "chain"));
      expectClean("stacked diamonds are as deep as their longest path (5)", 7, depthLimit(5), stacked);

      // calls that cannot work are no edges, so they never add depth
      expectWarning("a call to a trigger without 'chain' adds no depth", 3, "does not listen to 'chain'", doc(trig("a", "join", "b"), trig("b", "join", "c"), trig("c", "chain")));
      Problems limitOne = new Problems();
      TriggerSet plain = load(limitOne, depthLimit(1), doc(trig("a", "join", "b"), trig("b", "join")));
      check(plain.all().size() == 2 && !limitOne.hasErrors(), "max-depth 1 allows triggers that call nothing that works " + describe(limitOne));

      // the limit of the load is the one passed in
      Problems defaults = new Problems();
      TriggerSet deepDefault = load(defaults, chainOf(101));
      check(deepDefault.find("t1") == null && has(defaults, Problems.Level.ERROR, "chain.max-depth (100)"), "without settings the default limit of 100 applies " + describe(defaults));
      check(has(defaults, Problems.Level.ERROR, "t1 -> t2 -> t3 -> t4 -> t5 -> t6 -> t7 -> t8 -> ... -> t99 -> t100 -> t101 "), "a long way is told by its beginning and its end");
      expectClean("the default limit allows a hundred levels", 100, DEFAULTS, chainOf(100));
   }

   // ---------------------------------------------------------------- warnings

   private static void references() throws Exception {
      expectWarning("a trigger that does not exist", 1, "calls trigger 'ghost', which does not exist", doc(trig("a", "join", "ghost")));
      expectWarning("the then warning names file, trigger and 'then'", 1, "triggers/t1.yml > a > then", doc(trig("a", "join", "ghost")));
      expectWarning("a run_trigger action names its step", 1, "triggers/t1.yml > a > action 2", doc("  a:\n    on: join\n    actions:\n" + MSG + "      - type: run_trigger\n        trigger: ghost\n"));
      expectWarning("a disabled trigger", 1, "which is disabled", doc(trig("a", "join", "off"), "  off:\n    on: chain\n    enabled: false\n    actions:\n" + MSG));
      expectWarning("a trigger without chain in its on", 2, "does not listen to 'chain'", doc(trig("a", "join", "b"), trig("b", "join")));
      expectWarning("a trigger nobody calls", 2, "only listens to 'chain', but no trigger and no command calls it", doc(trig("a", "join"), trig("lonely", "chain")));

      Problems broken = new Problems();
      TriggerSet set = load(broken, doc(trig("a", "join", "bad"), "  bad:\n    on: nope\n    actions:\n" + MSG));
      boolean ok = set.all().size() == 1 && has(broken, Problems.Level.ERROR, "invalid trigger 'nope'") && has(broken, Problems.Level.WARN, "was skipped because of errors");
      check(ok, "a call to a trigger that was skipped because of errors is a warning on top of that error " + describe(broken));

      Problems clean = new Problems();
      load(clean, doc(trig("a", "join", "b"), trig("b", "chain")));
      check(clean.size() == 0, "a working call and a called chain trigger give no warning " + describe(clean));

      Problems repeated = new Problems();
      load(repeated, doc("  a:\n    on: join\n    actions:\n" + MSG + "      - type: run_trigger\n        trigger: ghost\n" + MSG + "    then: [ghost]\n"));
      check(repeated.warnings() == 2 && !repeated.hasErrors(), "every place that calls a missing trigger is reported (2) " + describe(repeated));
   }

   // ---------------------------------------------------------------- config.yaml

   private static ChainSettings parse(String yaml, Problems problems) throws Exception {
      return ConfigManager.parseChain(YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8))), problems);
   }

   private static void expectSetting(String name, String yaml, ChainSettings expected) throws Exception {
      Problems problems = new Problems();
      ChainSettings actual = parse(yaml, problems);
      boolean ok = problems.size() == 0 && expected.equals(actual);
      check(ok, "setting: " + name + (ok ? "" : "  -> " + actual + " " + describe(problems)));
   }

   private static void expectBad(String name, String yaml, String fragment, ChainSettings expected) throws Exception {
      Problems problems = new Problems();
      ChainSettings actual = parse(yaml, problems);
      boolean ok = problems.errors() == 1 && has(problems, Problems.Level.ERROR, fragment) && expected.equals(actual);
      check(ok, "setting error: " + name + (ok ? "" : "  -> " + actual + " " + describe(problems)));
   }

   private static void configSettings() throws Exception {
      expectSetting("no chain section means the defaults", "settings:\n  useLegacyColours: false\n", DEFAULTS);
      expectSetting("an empty chain section means the defaults", "chain: {}\n", DEFAULTS);
      expectSetting("everything set", "chain:\n  max-depth: 4\n  max-runs: 100\n  retries: 5\n  retry-delay: 2s\n", new ChainSettings(4, 100, 5, 2000L));
      expectSetting("one setting set, the rest default", "chain:\n  max-runs: 10\n", new ChainSettings(100, 10, 3, 1000L));
      expectSetting("lowest values", "chain:\n  max-depth: 1\n  max-runs: 1\n  retries: 0\n  retry-delay: 100ms\n", new ChainSettings(1, 1, 0, 100L));
      expectSetting("highest values", "chain:\n  max-depth: 1000\n  max-runs: 100000\n  retries: 100\n  retry-delay: 1h\n", new ChainSettings(1_000, 100_000, 100, 3_600_000L));
      expectSetting("numbers written as text", "chain:\n  max-depth: \"6\"\n", new ChainSettings(6, 100, 3, 1000L));
      expectSetting("retry-delay in milliseconds", "chain:\n  retry-delay: 250ms\n", new ChainSettings(100, 100, 3, 250L));

      expectBad("max-depth 0", "chain:\n  max-depth: 0\n", "chain.max-depth", DEFAULTS);
      expectBad("max-depth 1001", "chain:\n  max-depth: 1001\n", "chain.max-depth", DEFAULTS);
      expectBad("max-depth as a word", "chain:\n  max-depth: deep\n", "chain.max-depth", DEFAULTS);
      expectBad("max-depth with a fraction", "chain:\n  max-depth: 2.5\n", "chain.max-depth", DEFAULTS);
      expectBad("max-depth true", "chain:\n  max-depth: true\n", "chain.max-depth", DEFAULTS);
      expectBad("max-depth as a list", "chain:\n  max-depth: [1, 2]\n", "chain.max-depth", DEFAULTS);
      expectSetting("max-runs 0 is no limit", "chain:\n  max-runs: 0\n", new ChainSettings(100, ChainSettings.NO_LIMIT, 3, 1000L));
      expectBad("max-runs -1", "chain:\n  max-runs: -1\n", "chain.max-runs", DEFAULTS);
      expectBad("max-runs 100001", "chain:\n  max-runs: 100001\n", "chain.max-runs", DEFAULTS);
      expectBad("retries -1", "chain:\n  retries: -1\n", "chain.retries", DEFAULTS);
      expectBad("retries 101", "chain:\n  retries: 101\n", "chain.retries", DEFAULTS);
      expectBad("retry-delay without a unit", "chain:\n  retry-delay: 1\n", "chain.retry-delay", DEFAULTS);
      expectBad("retry-delay below 100ms", "chain:\n  retry-delay: 50ms\n", "chain.retry-delay", DEFAULTS);
      expectBad("retry-delay above 1h", "chain:\n  retry-delay: 61m\n", "between 100ms and 1h", DEFAULTS);
      expectBad("retry-delay true", "chain:\n  retry-delay: true\n", "chain.retry-delay", DEFAULTS);
      expectBad("chain is not a section", "chain: 5\n", "'chain' must be a section", DEFAULTS);

      // a wrong value only replaces itself with the default; the other settings are kept
      Problems partial = new Problems();
      ChainSettings kept = parse("chain:\n  max-depth: 0\n  max-runs: 50\n  retries: 1\n  retry-delay: 3s\n", partial);
      check(kept.equals(new ChainSettings(100, 50, 1, 3000L)) && partial.errors() == 1, "a wrong value does not spoil the others " + kept + " " + describe(partial));

      Problems several = new Problems();
      parse("chain:\n  max-depth: 0\n  max-runs: -1\n  retries: 999\n  retry-delay: x\n", several);
      check(several.errors() == 4, "every wrong value is reported (4) " + describe(several));

      Problems unknownKey = new Problems();
      ChainSettings unknownResult = parse("chain:\n  max-deph: 3\n  max-runs: 9\n", unknownKey);
      check(unknownResult.maxRuns() == 9 && unknownKey.errors() == 0 && has(unknownKey, Problems.Level.WARN, "chain.max-deph"), "an unknown setting is a warning, not an error " + describe(unknownKey));
   }

   // ---------------------------------------------------------------- shipped files

   private static void shipped() throws Exception {
      try (InputStream stream = M4Check.class.getResourceAsStream("/config.yaml")) {
         check(stream != null, "config.yaml is on the classpath");
         if (stream != null) {
            YamlDocument document = YamlDocument.create(stream);
            Problems problems = new Problems();
            ChainSettings settings = ConfigManager.parseChain(document, problems);
            check(document.contains("chain.max-depth") && document.contains("chain.max-runs") && document.contains("chain.retries") && document.contains("chain.retry-delay"), "config.yaml lists all four chain settings");
            check(DEFAULTS.equals(settings) && problems.size() == 0, "config.yaml ships the default chain settings " + settings + " " + describe(problems));
         }
      }

      try (InputStream stream = new java.io.FileInputStream("tools/check/fixtures/example-triggers.yaml")) {
         YamlDocument document = YamlDocument.create(stream);
         Section triggers = document.getSection("triggers");
         check(triggers.contains("welcome-tour") && triggers.contains("show-rules"), "the examples of the releases up to 1.9.1 have the basic then example");
         for (Object key : triggers.getKeys()) {
            triggers.getSection(String.valueOf(key)).set("enabled", true);
         }

         Problems problems = new Problems();
         TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/default.yaml", triggers)), problems);
         Trigger tour = set.find("welcome-tour");
         check(problems.size() == 0 && tour != null && targets(tour).equals(List.of("show-rules")), "the basic chain example is valid when enabled and calls show-rules " + describe(problems));
         check(set.find("show-rules") != null && set.find("show-rules").on().equals(java.util.EnumSet.of(TriggerType.CHAIN)), "show-rules only listens to chain");

      }

      // The nested, multi-target and looping chain examples used to ship in default-triggers.yaml; they are a test
      // fixture now, so the defaults stay short.
      try (InputStream stream = java.nio.file.Files.newInputStream(java.nio.file.Path.of("tools/check/fixtures/chain-explorer.yaml"))) {
         YamlDocument document = YamlDocument.create(stream);
         Section triggers = document.getSection("triggers");
         check(
            triggers.contains("chain-explorer-root")
               && triggers.contains("chain-explorer-nested-leaf")
               && triggers.contains("chain-explorer-audit")
               && triggers.contains("chain-loop-root")
               && triggers.contains("chain-loop-a")
               && triggers.contains("chain-loop-b"),
            "the Explorer fixture has nested, multi-target, and bounded-loop chains"
         );
         for (Object key : triggers.getKeys()) {
            triggers.getSection(String.valueOf(key)).set("enabled", true);
         }

         Problems problems = new Problems();
         TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/explorer.yaml", triggers)), problems);
         check(problems.size() == 0, "the Explorer fixture is valid when enabled " + describe(problems));
         Trigger explorerRoot = set.find("chain-explorer-root");
         Trigger explorerImmediate = set.find("chain-explorer-immediate");
         Trigger explorerNested = set.find("chain-explorer-nested");
         check(
            explorerRoot != null
               && targets(explorerRoot).equals(List.of("chain-explorer-immediate", "chain-explorer-after", "chain-explorer-audit"))
               && explorerImmediate != null
               && targets(explorerImmediate).equals(List.of("chain-explorer-nested", "chain-explorer-immediate-finish"))
               && explorerNested != null
               && targets(explorerNested).equals(List.of("chain-explorer-nested-leaf")),
            "the Explorer example preserves run_trigger order, then target order, and multiple nesting levels"
         );
         check(
            set.find("chain-loop-a") != null
               && targets(set.find("chain-loop-a")).equals(List.of("chain-loop-b"))
               && set.find("chain-loop-b") != null
               && targets(set.find("chain-loop-b")).equals(List.of("chain-loop-a")),
            "the bounded loop example has reciprocal run_trigger links"
         );
      }
   }

   private static void check(boolean condition, String name) {
      if (condition) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }
}
