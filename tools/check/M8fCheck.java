import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDiff;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.FlowPreview;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * M8-F1 pure-logic checks: the configuration diff view and the static Execution Flow Preview. No proxy, no Velocity
 * runtime, and no action is ever executed.
 *
 * <p>Covers the M8-F1 acceptance criteria: a draft can be previewed without executing actions; action order, delays,
 * trigger links, condition branches and failure/error handlers are shown; runtime-dependent branches are UNKNOWN;
 * command actions are NOT SIMULATED (backend player_command specifically); chains are walked as a bounded graph;
 * unresolved references and loops are flagged; and a destructive/privileged change needs a second confirmation.
 */
public class M8fCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("diff: added, removed, changed paths", M8fCheck::diffBasics);
      section("diff: unknown fields are never a spurious change", M8fCheck::diffPreservesUnknown);
      section("diff: key reordering is not a change", M8fCheck::diffIgnoresOrder);
      section("flow: command sequence order, delays and usage", M8fCheck::flowCommandSequence);
      section("flow: trigger events, scope, conditions and UNKNOWN", M8fCheck::flowTriggerConditions);
      section("flow: action order, delays, then/run_trigger links", M8fCheck::flowTriggerActions);
      section("flow: on_failure / on_error handlers", M8fCheck::flowHandlers);
      section("flow: backend player_command is NOT SIMULATED", M8fCheck::flowBackendCommand);
      section("flow: proxy-wide proxy_conditions and NOT SIMULATED console", M8fCheck::flowProxyWide);
      section("flow: unresolved references and loops are flagged", M8fCheck::flowRefsAndLoops);
      section("flow: bounded chain stops at max-runs", M8fCheck::flowBounded);
      section("flow: invalid draft shows errors, not a flow", M8fCheck::flowInvalid);
      section("preview never executes: no proxy is available", M8fCheck::neverExecutes);
      section("second confirmation for destructive/privileged changes", M8fCheck::secondConfirmation);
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
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   // ---- diffs -----------------------------------------------------------------------------------------

   private static void diffBasics() throws Exception {
      String base = "welcome:\n  enabled: true\n  actions:\n    - type: message\n      message: hi\n";
      String draft = "welcome:\n  enabled: false\n  actions:\n    - type: message\n      message: hello\n    - delay: 3s\n";
      DraftDiff.Diff diff = DraftDiff.between(base, DraftDocuments.load(draft));
      check(found(diff, DraftDiff.Kind.CHANGED, "welcome.enabled"), "changed boolean is reported");
      check(found(diff, DraftDiff.Kind.CHANGED, "welcome.actions[0].message"), "changed nested value is reported");
      check(found(diff, DraftDiff.Kind.ADDED, "welcome.actions[1]"), "added list entry is reported");
      check(diff.added() == 1 && diff.changed() == 2 && diff.removed() == 0, "change counts are exact");

      DraftDiff.Diff removed = DraftDiff.between("a: 1\nb: 2\n", DraftDocuments.load("a: 1\n"));
      check(found(removed, DraftDiff.Kind.REMOVED, "b"), "removed key is reported");
      check(DraftDiff.between("a: 1\n", DraftDocuments.load("a: 1\n")).empty(), "no change yields an empty diff");
   }

   private static void diffPreservesUnknown() throws Exception {
      String base = "welcome:\n  enabled: true\n  x-owner: ops\n  actions:\n    - type: message\n      message: hi\n      x-note: keep\n";
      DraftDiff.Diff diff = DraftDiff.between(base, DraftDocuments.load(base));
      check(diff.empty(), "an unedited draft shows no change (unknown fields included)");

      String edited = "welcome:\n  enabled: true\n  x-owner: ops\n  actions:\n    - type: message\n      message: bye\n      x-note: keep\n";
      DraftDiff.Diff editedDiff = DraftDiff.between(base, DraftDocuments.load(edited));
      check(!found(editedDiff, DraftDiff.Kind.REMOVED, "welcome.x-owner"), "an untouched unknown field is not reported removed");
      check(!found(editedDiff, DraftDiff.Kind.REMOVED, "welcome.actions[0].x-note"), "an untouched unknown action field is not removed");
      check(found(editedDiff, DraftDiff.Kind.CHANGED, "welcome.actions[0].message"), "the real change is still seen");
   }

   private static void diffIgnoresOrder() throws Exception {
      String base = "a: 1\nb: 2\n";
      String reordered = "b: 2\na: 1\n";
      check(DraftDiff.between(base, DraftDocuments.load(reordered)).empty(), "key reordering is not a change");
   }

   // ---- flow: command ---------------------------------------------------------------------------------

   private static void flowCommandSequence() throws Exception {
      Path dir = fresh();
      String text = "announce:\n  type: sequence\n  command: /announce [text:greedy_string]\n  enabled: true\n  actions:\n"
         + "    - type: message\n      message: hi\n"
         + "    - delay: 2s\n"
         + "    - type: sound\n      sound: ui.toast.in\n";
      FlowPreview.Preview preview = previewCommand(dir, "announce", text);
      check(preview.validated(), "a valid command previews");
      check(joined(preview).contains("type: sequence"), "the command type is shown");
      check(joined(preview).contains("usage: /announce"), "the usage is shown");
      check(!joined(preview).contains("usage: //"), "and has one slash, whether or not the file wrote one");
      check(joined(preview).contains("delay 2s"), "the delay is shown");
      List<Integer> order = actionOrder(preview);
      check(order.size() == 3 && order.get(0) < order.get(1) && order.get(1) < order.get(2), "actions keep execution order");
   }

   // ---- flow: trigger ---------------------------------------------------------------------------------

   private static void flowTriggerConditions() throws Exception {
      Path dir = fresh();
      String text = "welcome:\n  on: join\n  enabled: true\n  conditions:\n    - all:\n        - server: lobby\n        - permission: vc.welcome\n"
         + "  actions:\n    - type: message\n      message: hi\n";
      FlowPreview.Preview preview = previewTrigger(dir, "welcome", text, ChainSettings.DEFAULTS);
      String all = joined(preview);
      check(all.contains("events: join"), "the trigger event is shown");
      check(all.contains("scope: player"), "the player scope is shown");
      check(all.contains("[UNKNOWN] conditions:"), "runtime-dependent conditions are UNKNOWN");
      check(all.toLowerCase().contains("server: lobby"), "the condition shape is shown");
   }

   private static void flowTriggerActions() throws Exception {
      Path dir = fresh();
      String text = "welcome:\n  on: join\n  enabled: true\n  actions:\n"
         + "    - type: message\n      message: hi\n"
         + "    - delay: 1s\n"
         + "    - type: run_trigger\n      trigger: followup\n"
         + "  then: announce\n"
         + "followup:\n  on: chain\n  enabled: true\n  actions:\n    - type: broadcast\n      message: done\n"
         + "announce:\n  on: chain\n  enabled: true\n  actions:\n    - type: broadcast\n      message: boo\n";
      FlowPreview.Preview preview = previewTrigger(dir, "welcome", text, ChainSettings.DEFAULTS);
      String all = joined(preview);
      check(all.contains("run_trigger -> 'followup'"), "run_trigger link is shown");
      check(all.contains("delay 1s"), "delay is shown");
      check(all.contains("-> 'announce'"), "a 'then' link is shown as a chain edge");
      check(
         indexOf(preview, "3. run_trigger -> 'followup'") < indexOf(preview, "4. run_trigger -> 'announce'"),
         "'then' runs after the listed actions"
      );
   }

   private static void flowHandlers() throws Exception {
      Path dir = fresh();
      String text = "welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: hi\n"
         + "  on_failure:\n    - type: message\n      message: failed\n"
         + "  on_error:\n    - type: message\n      message: errored\n";
      FlowPreview.Preview preview = previewTrigger(dir, "welcome", text, ChainSettings.DEFAULTS);
      String all = joined(preview);
      check(all.contains("on_failure handler:"), "on_failure branch is shown");
      check(all.contains("on_error handler:"), "on_error branch is shown");
      check(all.indexOf("on_failure handler:") < all.indexOf("on_error handler:"), "handlers keep their order");
   }

   private static void flowBackendCommand() throws Exception {
      Path dir = fresh();
      String text = "welcome:\n  on: join\n  enabled: true\n  actions:\n"
         + "    - type: player_command\n      command: say hi\n      runs-on: backend\n"
         + "    - type: console_command\n      command: broadcast hi\n";
      FlowPreview.Preview preview = previewTrigger(dir, "welcome", text, ChainSettings.DEFAULTS);
      String all = joined(preview);
      check(all.contains("player_command (backend)") && all.contains("NOT SIMULATED"), "backend player_command is NOT SIMULATED");
      check(all.contains("console_command") && all.contains("NOT SIMULATED"), "console_command is NOT SIMULATED");
      boolean anyNotSimulated = preview.lines().stream().anyMatch(line -> line.result() == FlowPreview.Result.NOT_SIMULATED);
      check(anyNotSimulated, "the NOT_SIMULATED state is attached to command steps");
   }

   private static void flowProxyWide() throws Exception {
      Path dir = fresh();
      String text = "scheduler:\n  on: schedule\n  scope: proxy\n  enabled: true\n  at: \"12:00\"\n  timezone: UTC\n"
         + "  proxy_conditions:\n    - online_players: {min: 10}\n"
         + "  actions:\n    - type: broadcast\n      message: hello everyone\n";
      FlowPreview.Preview preview = previewTrigger(dir, "scheduler", text, ChainSettings.DEFAULTS);
      String all = joined(preview);
      check(all.contains("scope: proxy"), "proxy scope is shown");
      check(all.contains("proxy_conditions:") && all.contains("[UNKNOWN]"), "proxy_conditions are shown as UNKNOWN");
      check(all.contains("schedule"), "the schedule is shown");
   }

   private static void flowRefsAndLoops() throws Exception {
      Path dir = fresh();
      String text = "a:\n  on: [join, chain]\n  enabled: true\n  actions:\n    - type: run_trigger\n      trigger: missing_one\n    - type: run_trigger\n      trigger: b\n"
         + "b:\n  on: chain\n  enabled: true\n  actions:\n    - type: run_trigger\n      trigger: a\n";
      FlowPreview.Preview preview = previewTrigger(dir, "a", text, ChainSettings.DEFAULTS);
      String all = joined(preview);
      check(all.contains("UNRESOLVED"), "an unresolved reference is flagged");
      check(!preview.warnings().isEmpty(), "the unresolved reference raises a warning");
      check(all.contains("loop"), "a loop is explained rather than expanded forever");
   }

   private static void flowBounded() throws Exception {
      Path dir = fresh();
      StringBuilder text = new StringBuilder();
      text.append("root:\n  on: join\n  enabled: true\n  actions:\n");
      for (String target : List.of("c1", "c2", "c3")) {
         text.append("    - type: run_trigger\n      trigger: ").append(target).append("\n");
      }

      for (String name : List.of("c1", "c2", "c3")) {
         text.append(name).append(":\n  on: chain\n  enabled: true\n  actions:\n    - type: broadcast\n      message: ").append(name).append("\n");
      }

      ChainSettings tight = new ChainSettings(8, 2, 3, 1000L);
      FlowPreview.Preview preview = previewTrigger(dir, "root", text.toString(), tight);
      String all = joined(preview);
      check(all.contains("max-runs 2"), "the chain reports its configured bound");
      check(all.contains("stopped at max-runs"), "chain expansion stops at max-runs instead of expanding forever");
   }

   private static void flowInvalid() throws Exception {
      Path dir = fresh();
      String text = "broken:\n  on: join\n  enabled: true\n"; // no actions
      FlowPreview.Preview preview = previewTrigger(dir, "broken", text, ChainSettings.DEFAULTS);
      check(!preview.validated(), "an invalid draft is not claimed to be valid");
      check(joined(preview).contains("does not validate"), "the invalid state is explained");
   }

   private static void neverExecutes() throws Exception {
      Path dir = fresh();
      // A console_command would throw on a live proxy because no runtime is present; previewing it must not run it.
      String text = "danger:\n  on: join\n  enabled: true\n  actions:\n    - type: console_command\n      command: op %player%\n";
      FlowPreview.Preview preview = previewTrigger(dir, "danger", text, ChainSettings.DEFAULTS);
      check(preview.validated() && joined(preview).contains("console_command"), "a command action is described, not executed");
   }

   // ---- second confirmation --------------------------------------------------------------------------

   private static void secondConfirmation() throws Exception {
      DraftSession plain = sessionWith("welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: hi\n");
      check(!DraftSessionSupport.needsSecond(plain, false), "a plain change needs no second confirmation");
      check(DraftSessionSupport.needsSecond(plain, true), "a destructive change needs a second confirmation");

      DraftSession console = sessionWith("welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: console_command\n      command: say hi\n");
      check(DraftSessionSupport.needsSecond(console, false), "a privileged console action needs a second confirmation");

      DraftSession backend = sessionWith("welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: player_command\n      command: say hi\n      runs-on: backend\n");
      check(DraftSessionSupport.needsSecond(backend, false), "a backend player_command needs a second confirmation");

      DraftSession proxyPlayer = sessionWith("welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: player_command\n      command: say hi\n      runs-on: velocity\n");
      check(!DraftSessionSupport.needsSecond(proxyPlayer, false), "a velocity player_command alone needs no second confirmation");
   }

   // ---- helpers ---------------------------------------------------------------------------------------

   /** Mirrors {@code EditorBrowser.needsSecondConfirmation} without dragging the browse permission check in. */
   private static final class DraftSessionSupport {
      static boolean needsSecond(DraftSession session, boolean destructive) {
         return com.bachcter.velocityconduit.editor.EditorBrowser.needsSecondConfirmation(session, destructive);
      }
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static DraftSession sessionWith(String text) throws Exception {
      com.bachcter.velocityconduit.editor.DraftSessionManager manager = new com.bachcter.velocityconduit.editor.DraftSessionManager(60_000, () -> 1_000L);
      Actor actor = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
      return manager.open(actor.id(), new DraftTarget(DraftTarget.Kind.TRIGGER, "welcome", Path.of("triggers/_editor.yml")), DraftDocuments.load(text), null);
   }

   private static FlowPreview.Preview previewTrigger(Path dir, String name, String text, ChainSettings chain) throws Exception {
      write(dir.resolve("triggers/_editor.yml"), text);
      DraftValidator.Context context = context(dir, chain);
      return FlowPreview.preview(context, new DraftTarget(DraftTarget.Kind.TRIGGER, name, Path.of("triggers/_editor.yml")), DraftDocuments.load(text), 1, null);
   }

   private static FlowPreview.Preview previewCommand(Path dir, String name, String text) throws Exception {
      write(dir.resolve("commands/_editor.yml"), text);
      DraftValidator.Context context = context(dir, ChainSettings.DEFAULTS);
      return FlowPreview.preview(context, new DraftTarget(DraftTarget.Kind.COMMAND, name, Path.of("commands/_editor.yml")), DraftDocuments.load(text), 1, null);
   }

   private static List<Integer> actionOrder(FlowPreview.Preview preview) {
      List<Integer> order = new ArrayList<>();
      for (FlowPreview.Line line : preview.lines()) {
         if (line.text().matches("\\d+\\. .*")) {
            order.add(Integer.parseInt(line.text().substring(0, line.text().indexOf('.'))));
         }
      }

      return order;
   }

   private static int indexOf(FlowPreview.Preview preview, String needle) {
      List<String> lines = preview.render();
      for (int index = 0; index < lines.size(); index++) {
         if (lines.get(index).contains(needle)) {
            return index;
         }
      }

      return -1;
   }

   private static String joined(FlowPreview.Preview preview) {
      return String.join("\n", preview.render());
   }

   private static boolean found(DraftDiff.Diff diff, DraftDiff.Kind kind, String path) {
      for (DraftDiff.Change change : diff.changes()) {
         if (change.kind() == kind && change.path().equals(path)) {
            return true;
         }
      }

      return false;
   }

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m8f-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      return dir;
   }

   private static void write(Path file, String text) throws Exception {
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      Section definitions = document.contains(rel.startsWith("commands") ? "commands" : "triggers")
         ? document.getSection(rel.startsWith("commands") ? "commands" : "triggers")
         : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      Path directory = dir.resolve(kind);
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(directory)) {
         List<Path> files = listing
            .filter(Files::isRegularFile)
            .filter(path -> {
               String name = path.getFileName().toString().toLowerCase();
               return (name.endsWith(".yml") || name.endsWith(".yaml")) && !name.startsWith(".");
            })
            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
            .toList();
         for (Path file : files) {
            result.add(source(dir, file));
         }
      }

      return result;
   }

   private static DraftValidator.Context context(Path dir, ChainSettings chain) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), chain);
   }
}
