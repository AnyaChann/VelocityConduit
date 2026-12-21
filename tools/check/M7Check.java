import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionOutcome;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.OutcomeAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.triggers.ProxyConditionContext;
import com.bachcter.velocityconduit.triggers.ProxyConditionParser;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * M7: proxy conditions on triggers (what gates a run on the proxy's own state), how a trigger's failure and error handlers are
 * parsed, and how an action's outcome decides whether the sequence continues. Pure: no proxy.
 */
public class M7Check {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      section("proxy conditions", M7Check::proxyConditions);
      section("trigger handler parsing", M7Check::handlerParsing);
      section("action outcomes and continuation", M7Check::actionOutcomes);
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

   private static TriggerSet load(Problems problems, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", document.getSection("triggers"))), problems);
   }

   private static void proxyConditions() throws Exception {
      Problems exactProblems = new Problems();
      var exact = ProxyConditionParser.parse(List.of(java.util.Map.of("online_players", 5)), "proxy", exactProblems);
      check(exact != null && exactProblems.errors() == 0 && exact.test(new ProxyConditionContext(5))
         && !exact.test(new ProxyConditionContext(4)), "exact online_players");

      Problems boundsProblems = new Problems();
      var bounded = ProxyConditionParser.parse(
         List.of(java.util.Map.of("online_players", java.util.Map.of("min", 5, "max", 10))),
         "proxy", boundsProblems
      );
      check(bounded != null && boundsProblems.errors() == 0
         && !bounded.test(new ProxyConditionContext(4))
         && bounded.test(new ProxyConditionContext(5))
         && bounded.test(new ProxyConditionContext(10))
         && !bounded.test(new ProxyConditionContext(11)), "min/max online_players");

      Problems groupProblems = new Problems();
      var grouped = ProxyConditionParser.parse(
         List.of(java.util.Map.of("all", List.of(
            java.util.Map.of("online_players", java.util.Map.of("min", 5)),
            java.util.Map.of("not", java.util.Map.of("online_players", 20))
         ))),
         "proxy", groupProblems
      );
      check(grouped != null && groupProblems.errors() == 0
         && grouped.test(new ProxyConditionContext(7))
         && !grouped.test(new ProxyConditionContext(20))
         && !grouped.test(new ProxyConditionContext(3)), "all/not grouping");

      Problems invalid = new Problems();
      var bad = ProxyConditionParser.parse(
         List.of(java.util.Map.of("online_players", java.util.Map.of("min", 9, "max", 4))),
         "proxy", invalid
      );
      check(bad == null && invalid.errors() > 0, "invalid range is rejected");
      Problems unknown = new Problems();
      var unknownField = ProxyConditionParser.parse(
         List.of(java.util.Map.of("online_players", java.util.Map.of("min", 1, "maximum", 5))),
         "proxy", unknown
      );
      check(unknownField == null && unknown.errors() > 0, "unknown proxy condition fields are rejected");

      Problems playerProblems = new Problems();
      TriggerSet playerSet = load(playerProblems, """
         triggers:
           player:
             on: join
             proxy_conditions:
               - online_players: {min: 5}
             actions:
               - type: message
                 message: hi
         """);
      check(playerSet.find("player") == null && playerProblems.errors() > 0, "proxy_conditions rejected on player trigger");

      Problems proxyProblems = new Problems();
      TriggerSet proxySet = load(proxyProblems, """
         triggers:
           proxy:
             on: schedule
             at: "12:00"
             conditions:
               - first_join: true
             actions:
               - type: broadcast
                 message: hi
         """);
      check(proxySet.find("proxy") == null && proxyProblems.errors() > 0, "player conditions rejected on proxy trigger");

      Problems validProblems = new Problems();
      TriggerSet validSet = load(validProblems, """
         triggers:
           proxy:
             on: schedule
             at: "12:00"
             proxy_conditions:
               - online_players: {min: 5, max: 20}
             actions:
               - type: broadcast
                 message: "%proxy_total_players%"
         """);
      Trigger valid = validSet.find("proxy");
      check(valid != null && validProblems.errors() == 0 && valid.proxyCondition().test(new ProxyConditionContext(8)),
         "proxy trigger accepts proxy_conditions");
   }

   private static void handlerParsing() throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, """
         triggers:
           welcome:
             on: join
             on_failure:
               - type: message
                 message: "failed %failed_action% %failed_command% %failure_reason%"
             on_error:
               - type: message
                 message: "error %error%"
             actions:
               - type: message
                 message: hi
         """);
      Trigger trigger = set.find("welcome");
      check(trigger != null && problems.errors() == 0
         && trigger.onFailure() != null
         && trigger.onError() != null
         && trigger.onFailure().steps().size() == 1
         && trigger.onError().steps().size() == 1, "on_failure/on_error are parsed");

      Problems proxy = new Problems();
      TriggerSet proxySet = load(proxy, """
         triggers:
           scheduled:
             on: schedule
             at: "12:00"
             on_failure:
               - type: broadcast
                 message: "proxy failure: %failed_action%"
             on_error:
               - type: console_command
                 command: "reload"
             actions:
               - type: broadcast
                 message: hi
         """);
      Trigger scheduled = proxySet.find("scheduled");
      check(scheduled != null && proxy.errors() == 0
         && scheduled.onFailure() != null && scheduled.onError() != null, "proxy handlers use proxy-safe actions");

      Problems bad = new Problems();
      TriggerSet badSet = load(bad, """
         triggers:
           welcome:
             on: join
             on_error:
               - type: message
                 message: "%player_name%"
             actions:
               - type: message
                 message: hi
         """);
      check(badSet.find("welcome") != null && bad.errors() == 0, "player handler can use player placeholders");
   }

   private static void actionOutcomes() {
      List<String> events = new ArrayList<>();
      Action success = ctx -> events.add("success");
      OutcomeAction failure = outcome(ActionOutcome.failure("nope"), () -> events.add("failure"));
      OutcomeAction error = outcome(ActionOutcome.error(new IllegalStateException("boom")), () -> events.add("error"));
      Action after = ctx -> events.add("after");

      ActionSequence sequence = new ActionSequence("m7", List.of(
         ActionSequence.Step.of(success),
         ActionSequence.Step.of(failure),
         ActionSequence.Step.of(error),
         ActionSequence.Step.of(after)
      ), (delay, task) -> task.run(), (message, throwable) -> events.add("logged"));

      List<String> failures = new ArrayList<>();
      List<String> errors = new ArrayList<>();
      sequence.run(ExecutionContext.of(null),
         (issue, context) -> failures.add(issue.outcome().message()),
         (issue, context) -> errors.add(issue.outcome().error().getMessage())
      );

      check(events.equals(List.of("success", "failure", "error", "after")), "main sequence continues after failure/error");
      check(failures.equals(List.of("nope")), "failure callback receives only normal failures");
      check(errors.equals(List.of("boom")), "error callback receives only errors");
   }

   private static OutcomeAction outcome(ActionOutcome result, Runnable observed) {
      return context -> {
         observed.run();
         return CompletableFuture.completedFuture(result);
      };
   }

   private static void check(boolean condition, String name) {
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
         if (!element.getClassName().equals(M7Check.class.getName())
            && !element.getClassName().equals(Thread.class.getName())) {
            return element;
         }
      }
      return null;
   }
}
