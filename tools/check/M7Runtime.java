import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.OutcomeAction;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import java.util.List;
import com.velocitypowered.api.proxy.Player;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import net.kyori.adventure.text.Component;

/**
 * M7 on Adventure 4.x and 5.x: a proxy condition gates a run, and the failure and error handlers run end to end, against
 * fake players and a virtual clock. Compiled once and run unchanged on both Adventures.
 */
public class M7Runtime {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      try {
         System.out.println("Adventure on the classpath: " + M1Runtime.jarOf(Component.class));
         proxyConditionGatesRuns();
         actionHandlersRunEndToEnd();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void proxyConditionGatesRuns() {
      List<String> runs = new ArrayList<>();
      ActionSequence actions = new ActionSequence(
         "m7-runtime",
         List.of(ActionSequence.Step.of(context -> runs.add("run"))),
         (delay, task) -> task.run(),
         (message, error) -> failed++
      );

      Trigger trigger = new Trigger(
         "proxy-interval",
         "triggers/test.yml",
         Set.of(TriggerType.INTERVAL),
         Set.of(),
         Set.of(),
         Condition.ALWAYS,
         0L,
         0,
         actions,
         5000L,
         false,
         true,
         null,
         context -> context.onlinePlayers() >= 2,
         null,
         null
      );

      TriggerSet set = new TriggerSet(List.of(trigger), 0, 0);
      TriggerManager manager = new TriggerManager(
         new EmptyStateStore(),
         (message, error) -> failed++,
         (delay, task) -> task.run(),
         () -> 0L
      );
      manager.apply(set);

      manager.tick(List.of(), 0L);
      manager.tick(List.of(), 5000L);
      check(runs.isEmpty(), "proxy condition blocks an occurrence with too few players");

      manager.tick(java.util.Collections.nCopies(2, (Player)null), 10000L);
      check(runs.equals(List.of("run")), "proxy condition allows the next eligible occurrence");

      manager.tick(java.util.Collections.nCopies(1, (Player)null), 15000L);
      check(runs.equals(List.of("run")), "a blocked occurrence is not replayed later");
   }


   private static void actionHandlersRunEndToEnd() {
      List<String> events = new ArrayList<>();

      OutcomeAction failure = context ->
         java.util.concurrent.CompletableFuture.completedFuture(
            com.bachcter.velocityconduit.actions.ActionOutcome.failure("expected failure")
         );
      OutcomeAction error = context ->
         java.util.concurrent.CompletableFuture.completedFuture(
            com.bachcter.velocityconduit.actions.ActionOutcome.error(new IllegalStateException("expected error"))
         );

      ActionSequence failureActions = new ActionSequence(
         "m7-failure",
         List.of(ActionSequence.Step.of(failure)),
         (delay, task) -> task.run(),
         (message, throwable) -> events.add("log")
      );
      ActionSequence failureHandler = new ActionSequence(
         "m7-failure-handler",
         List.of(ActionSequence.Step.of(context -> events.add("failure-handler"))),
         (delay, task) -> task.run(),
         (message, throwable) -> events.add("log")
      );
      ActionSequence errorActions = new ActionSequence(
         "m7-error",
         List.of(ActionSequence.Step.of(error)),
         (delay, task) -> task.run(),
         (message, throwable) -> events.add("log")
      );
      ActionSequence errorHandler = new ActionSequence(
         "m7-error-handler",
         List.of(ActionSequence.Step.of(context -> events.add("error-handler"))),
         (delay, task) -> task.run(),
         (message, throwable) -> events.add("log")
      );

      Trigger failureTrigger = new Trigger(
         "failure",
         "triggers/test.yml",
         Set.of(TriggerType.INTERVAL),
         Set.of(),
         Set.of(),
         Condition.ALWAYS,
         0L,
         0,
         failureActions,
         5000L,
         false,
         true,
         null,
         context -> true,
         failureHandler,
         null
      );
      Trigger errorTrigger = new Trigger(
         "error",
         "triggers/test.yml",
         Set.of(TriggerType.INTERVAL),
         Set.of(),
         Set.of(),
         Condition.ALWAYS,
         0L,
         0,
         errorActions,
         5000L,
         false,
         true,
         null,
         context -> true,
         null,
         errorHandler
      );

      TriggerManager manager = new TriggerManager(
         new EmptyStateStore(),
         (message, errorValue) -> events.add("manager-log"),
         (delay, task) -> task.run(),
         () -> 0L
      );
      manager.apply(new TriggerSet(List.of(failureTrigger, errorTrigger), 0, 0));
      manager.tick(List.of(), 0L);
      manager.tick(List.of(), 5000L);

      check(events.contains("failure-handler"), "on_failure handler runs for a normal action failure");
      check(events.contains("error-handler"), "on_error handler runs for an action error");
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
         if (!element.getClassName().equals(M7Runtime.class.getName())
            && !element.getClassName().equals(Thread.class.getName())) {
            return element;
         }
      }
      return null;
   }

   private static final class EmptyStateStore implements StateStore {
      public boolean markSeen(UUID id) { return false; }
      public boolean hasSeen(UUID id) { return false; }
      public int seenCount() { return 0; }
      public void touch(UUID id) {}
      public void rememberName(UUID id, String name) {}
      public List<UUID> findByName(String name) { return List.of(); }
      public long lastSeen(UUID id) { return -1; }
      public boolean tryClaim(UUID id, String trigger, long cooldownMillis, int maxTimes) { return true; }
      public int runCount(UUID id, String trigger) { return 0; }
      public boolean resetTriggers(UUID id, String trigger) { return false; }
      public boolean forget(UUID id) { return false; }
      public int prune(long cutoffMillis, java.util.function.Predicate<UUID> online) { return 0; }
      public void flush() {}
      public void close() {}
   }
}
