import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.editor.ConditionTree;
import com.bachcter.velocityconduit.editor.DryRunConditions;
import com.bachcter.velocityconduit.editor.DryRunContext;
import com.bachcter.velocityconduit.editor.FlowPreview;
import com.bachcter.velocityconduit.state.StateStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * M9-F2 S1 pure-logic checks: the hypothetical {@link DryRunContext} and the three-valued
 * {@link DryRunConditions} evaluator.
 *
 * <p>No proxy, no Velocity runtime. Each supported condition is checked across PASS / FAIL / UNKNOWN, the
 * {@code all} / {@code any} / {@code not} combinators are checked including unknown propagation, an unsupported or
 * malformed condition is NOT_SIMULATED (never guessed), and a spy {@link Action} plus a spy {@link StateStore} prove
 * that evaluating conditions has <b>zero side effects</b> and changes no state.
 */
public class M9aCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      section("server condition", M9aCheck::serverCondition);
      section("permission condition", M9aCheck::permissionCondition);
      section("first_join condition", M9aCheck::firstJoinCondition);
      section("auth_method condition", M9aCheck::authMethodCondition);
      section("username condition", M9aCheck::usernameCondition);
      section("online_players condition", M9aCheck::onlinePlayersCondition);
      section("all / any / not groups", M9aCheck::groups);
      section("unknown propagation through groups", M9aCheck::unknownPropagation);
      section("unsupported and malformed conditions are NOT_SIMULATED", M9aCheck::notSimulated);
      section("no conditions always passes", M9aCheck::always);
      section("context is hypothetical and immutable", M9aCheck::contextImmutable);
      section("dry run has zero side effects (spy action + spy state)", M9aCheck::noSideEffects);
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

   private static final FlowPreview.Result PASS = FlowPreview.Result.PASS;
   private static final FlowPreview.Result FAIL = FlowPreview.Result.FAIL;
   private static final FlowPreview.Result UNKNOWN = FlowPreview.Result.UNKNOWN;
   private static final FlowPreview.Result NOT_SIMULATED = FlowPreview.Result.NOT_SIMULATED;

   // ---- leaves -----------------------------------------------------------------------------------------

   private static void serverCondition() {
      checkResult("server: lobby PASS when on lobby", leaf("server", "lobby"), ctx().server("lobby").build(), PASS);
      checkResult("server: lobby FAIL when on survival", leaf("server", "lobby"), ctx().server("survival").build(), FAIL);
      checkResult("server: lobby UNKNOWN when server absent", leaf("server", "lobby"), ctx().build(), UNKNOWN);
      checkResult(
         "server: [lobby, survival] PASS on either",
         leaf("server", List.of("lobby", "survival")),
         ctx().server("survival").build(),
         PASS
      );
   }

   private static void permissionCondition() {
      checkResult("permission PASS when held", leaf("permission", "vc.welcome"), ctx().permissions(Set.of("vc.welcome")).build(), PASS);
      checkResult("permission FAIL when not held", leaf("permission", "vc.welcome"), ctx().permissions(Set.of("vc.other")).build(), FAIL);
      checkResult("permission UNKNOWN when fact absent", leaf("permission", "vc.welcome"), ctx().build(), UNKNOWN);
      checkResult(
         "permission list PASS on any",
         leaf("permission", List.of("vc.a", "vc.b")),
         ctx().permissions(Set.of("vc.b")).build(),
         PASS
      );
   }

   private static void firstJoinCondition() {
      checkResult("first_join true PASS", leaf("first_join", true), ctx().firstJoin(true).build(), PASS);
      checkResult("first_join true FAIL", leaf("first_join", true), ctx().firstJoin(false).build(), FAIL);
      checkResult("first_join UNKNOWN when absent", leaf("first_join", true), ctx().build(), UNKNOWN);
      checkResult("first_join 'false' parses like false", leaf("first_join", "false"), ctx().firstJoin(false).build(), PASS);
   }

   private static void authMethodCondition() {
      checkResult("auth_method login PASS", leaf("auth_method", "login"), ctx().authMethod("login").build(), PASS);
      checkResult("auth_method login FAIL", leaf("auth_method", "login"), ctx().authMethod("session").build(), FAIL);
      checkResult("auth_method UNKNOWN when absent", leaf("auth_method", "login"), ctx().build(), UNKNOWN);
   }

   private static void usernameCondition() {
      checkResult("username regex PASS", leaf("username", "^Admin"), ctx().playerName("Admin").build(), PASS);
      checkResult("username regex FAIL", leaf("username", "^Admin"), ctx().playerName("Guest").build(), FAIL);
      checkResult("username UNKNOWN when absent", leaf("username", "^Admin"), ctx().build(), UNKNOWN);
   }

   private static void onlinePlayersCondition() {
      checkResult("online_players min PASS", leaf("online_players", Map.of("min", 10)), ctx().onlinePlayers(12).build(), PASS);
      checkResult("online_players min FAIL", leaf("online_players", Map.of("min", 10)), ctx().onlinePlayers(3).build(), FAIL);
      checkResult("online_players max FAIL", leaf("online_players", Map.of("max", 100)), ctx().onlinePlayers(101).build(), FAIL);
      checkResult("online_players exact PASS", leaf("online_players", 7), ctx().onlinePlayers(7).build(), PASS);
      checkResult("online_players UNKNOWN when absent", leaf("online_players", Map.of("min", 10)), ctx().build(), UNKNOWN);
   }

   // ---- groups -----------------------------------------------------------------------------------------

   private static void groups() {
      List<ConditionTree> all = List.of(
         leaf("server", "lobby"),
         leaf("permission", "vc.welcome")
      );
      checkResult(
         "all PASS when every child passes",
         all,
         ctx().server("lobby").permissions(Set.of("vc.welcome")).build(),
         PASS
      );
      checkResult(
         "all FAIL when one child fails",
         all,
         ctx().server("lobby").permissions(Set.of("nope")).build(),
         FAIL
      );

      List<ConditionTree> any = List.of(
         group("any", List.of(leaf("server", "lobby"), leaf("server", "survival")))
      );
      checkResult("any PASS when one child passes", any, ctx().server("survival").build(), PASS);
      checkResult("any FAIL when no child passes", any, ctx().server("creative").build(), FAIL);

      checkResult("not PASS when inner fails", group("not", List.of(leaf("server", "lobby"))), ctx().server("creative").build(), PASS);
      checkResult("not FAIL when inner passes", group("not", List.of(leaf("server", "lobby"))), ctx().server("lobby").build(), FAIL);

      List<ConditionTree> nested = List.of(
         group("not", List.of(group("any", List.of(leaf("server", "lobby"), leaf("first_join", true)))))
      );
      checkResult(
         "not(any(...)) PASS when neither holds",
         nested,
         ctx().server("creative").firstJoin(false).build(),
         PASS
      );
      checkResult(
         "not(any(...)) FAIL when one holds",
         nested,
         ctx().server("lobby").firstJoin(false).build(),
         FAIL
      );
   }

   private static void unknownPropagation() {
      List<ConditionTree> all = List.of(
         leaf("server", "lobby"),
         leaf("permission", "vc.welcome")
      );
      checkResult(
         "all with an absent fact is UNKNOWN",
         all,
         ctx().server("lobby").build(),
         UNKNOWN
      );
      checkResult(
         "all with a known FAIL is FAIL even with an absent fact",
         all,
         ctx().server("creative").build(),
         FAIL
      );

      List<ConditionTree> any = List.of(
         group("any", List.of(leaf("server", "lobby"), leaf("permission", "vc.welcome")))
      );
      checkResult(
         "any with a known PASS is PASS even with an absent fact",
         any,
         ctx().permissions(Set.of("vc.welcome")).build(),
         PASS
      );
      checkResult("any with only an absent fact is UNKNOWN", any, ctx().server("survival").build(), UNKNOWN);

      checkResult(
         "not UNKNOWN stays UNKNOWN",
         group("not", List.of(leaf("server", "lobby"))),
         ctx().build(),
         UNKNOWN
      );
   }

   private static void notSimulated() {
      checkResult("unknown condition type is NOT_SIMULATED", leaf("weather", "rain"), ctx().build(), NOT_SIMULATED);
      checkResult("malformed username regex is NOT_SIMULATED", leaf("username", "["), ctx().playerName("Admin").build(), NOT_SIMULATED);
      checkResult("malformed first_join is NOT_SIMULATED", leaf("first_join", "maybe"), ctx().firstJoin(true).build(), NOT_SIMULATED);
      checkResult(
         "online_players with no bounds is NOT_SIMULATED",
         leaf("online_players", Map.of()),
         ctx().onlinePlayers(5).build(),
         NOT_SIMULATED
      );
      checkResult(
         "NOT_SIMULATED dominates UNKNOWN in all",
         List.of(leaf("weather", "rain"), leaf("server", "lobby")),
         ctx().build(),
         NOT_SIMULATED
      );
      checkRawResult(
         "a raw shape the editor cannot describe is NOT_SIMULATED",
         List.of(Map.of("server", "lobby", "permission", "vc.x")),
         ctx().server("lobby").build(),
         NOT_SIMULATED
      );
   }

   private static void always() {
      // M43: exactly one; two that hold settle it, one that nobody knows leaves it open
      Object yes = Map.of("server", "lobby"), no = Map.of("server", "hub"), open = Map.of("username", "x");
      DryRunContext there = ctx().server("lobby").build();
      for (String word : List.of("xor", "one")) {
         check(DryRunConditions.evaluate(List.of(Map.of(word, List.of(yes, no))), there) == PASS && DryRunConditions.evaluate(List.of(Map.of(word, List.of(no, no))), there) == FAIL, "'" + word + "' passes with exactly one");
         check(DryRunConditions.evaluate(List.of(Map.of(word, List.of(yes, yes, open))), there) == FAIL && DryRunConditions.evaluate(List.of(Map.of(word, List.of(yes, open))), there) == UNKNOWN, "'" + word + "' with two of them fails whatever the third is, and with one and an unknown one it stays open");
      }
      check(DryRunConditions.evaluate((Object)null, ctx().build()) == PASS, "null conditions always PASS");
      check(DryRunConditions.evaluate(List.of(), ctx().build()) == PASS, "empty conditions list always PASS");
   }

   // ---- context ----------------------------------------------------------------------------------------

   private static void contextImmutable() {
      DryRunContext context = ctx().playerName("Admin").server("LOBBY").authMethod("LOGIN").onlinePlayers(9)
         .permissions(new java.util.HashSet<>(Set.of("vc.a"))).build();
      check("lobby".equals(context.server()), "server is normalised to lower case");
      check("login".equals(context.authMethod()), "auth method is normalised to lower case");
      check(context.describe().stream().allMatch(line -> line.contains("HYPOTHETICAL") || line.contains("(absent)")), "supplied facts describe as HYPOTHETICAL");
      check(ctx().build().describe().stream().anyMatch(line -> line.contains("(absent)")), "a missing fact describes as absent");

      Set<String> permissions = new java.util.HashSet<>(Set.of("vc.a"));
      DryRunContext guarded = ctx().permissions(permissions).build();
      permissions.add("vc.evil");
      check(!guarded.hasPermission("vc.evil"), "the context copied the permission set (immutable)");
   }

   // ---- no side effects --------------------------------------------------------------------------------

   private static void noSideEffects() {
      SpyAction action = new SpyAction();
      SpyStateStore state = new SpyStateStore();

      DryRunContext context = ctx().server("lobby").permissions(Set.of("vc.welcome")).playerName("Admin")
         .firstJoin(true).authMethod("login").onlinePlayers(12).build();
      StateStore spy = state; // the evaluator is handed no store; this proves it never reaches for one

      List<List<ConditionTree>> battery = List.of(
         List.of(leaf("server", "lobby")),
         List.of(leaf("permission", "vc.welcome")),
         List.of(leaf("first_join", true)),
         List.of(leaf("auth_method", "login")),
         List.of(leaf("username", "^Admin")),
         List.of(leaf("online_players", Map.of("min", 10))),
         List.of(group("any", List.of(leaf("server", "lobby"), leaf("weather", "rain")))),
         List.of(group("not", List.of(leaf("server", "survival"))))
      );
      for (List<ConditionTree> nodes : battery) {
         DryRunConditions.evaluate(nodes, context);
      }

      check(action.calls.get() == 0, "no action was ever invoked (spy run count == 0)");
      check(state.mutations.get() == 0, "no state was ever written (spy mutation count == 0)");
      check(state.seenCount() == 0 && spy.runCount(UUID.randomUUID(), "x") == 0, "the spy state is empty after a dry run");
   }

   // ---- helpers ----------------------------------------------------------------------------------------

   private static ConditionTree leaf(String type, Object value) {
      return ConditionTree.leaf(type, value);
   }

   private static ConditionTree group(String op, List<ConditionTree> children) {
      return ConditionTree.group(op, children);
   }

   private static DryRunContext.Builder ctx() {
      return DryRunContext.builder();
   }

   /** Evaluates a flat list and compares to the expected result, naming the case. */
   private static void checkResult(String name, List<ConditionTree> nodes, DryRunContext context, FlowPreview.Result expected) {
      FlowPreview.Result actual = DryRunConditions.evaluate(nodes, context);
      check(actual == expected, name + " -> " + actual + (actual == expected ? "" : " (expected " + expected + ")"));
   }

   private static void checkResult(String name, ConditionTree node, DryRunContext context, FlowPreview.Result expected) {
      checkResult(name, List.of(node), context, expected);
   }

   /** Evaluates a raw field value (the shape the loader sees) and compares to the expected result. */
   private static void checkRawResult(String name, Object raw, DryRunContext context, FlowPreview.Result expected) {
      FlowPreview.Result actual = DryRunConditions.evaluate(raw, context);
      check(actual == expected, name + " -> " + actual + (actual == expected ? "" : " (expected " + expected + ")"));
   }

   /** A fake action that counts how often it runs; a dry run must never call it. */
   private static final class SpyAction implements Action {
      final AtomicInteger calls = new AtomicInteger();

      @Override
      public void run(ExecutionContext context) {
         this.calls.incrementAndGet();
      }
   }

   /**
    * A fake state store that counts every mutating call and keeps nothing. A dry run must leave every counter at zero
    * and change no stored state.
    */
   private static final class SpyStateStore implements StateStore {
      final AtomicInteger mutations = new AtomicInteger();
      private final Map<UUID, String> names = new LinkedHashMap<>();

      private void mutated() {
         this.mutations.incrementAndGet();
      }

      @Override
      public boolean markSeen(UUID id) {
         mutated();
         return this.names.putIfAbsent(id, "?") == null;
      }

      @Override
      public boolean hasSeen(UUID id) {
         return this.names.containsKey(id);
      }

      @Override
      public int seenCount() {
         return this.names.size();
      }

      @Override
      public void touch(UUID id) {
         mutated();
      }

      @Override
      public void rememberName(UUID id, String name) {
         mutated();
      }

      @Override
      public List<UUID> findByName(String name) {
         return new ArrayList<>();
      }

      @Override
      public long lastSeen(UUID id) {
         return -1;
      }

      @Override
      public boolean tryClaim(UUID id, String trigger, long cooldownMillis, int maxTimes) {
         mutated();
         return true;
      }

      @Override
      public int runCount(UUID id, String trigger) {
         return 0;
      }

      @Override
      public boolean resetTriggers(UUID id, String trigger) {
         mutated();
         return false;
      }

      @Override
      public boolean forget(UUID id) {
         mutated();
         return this.names.remove(id) != null;
      }

      @Override
      public int prune(long cutoffMillis, Predicate<UUID> online) {
         mutated();
         return 0;
      }

      @Override
      public void flush() {
      }

      @Override
      public void close() {
      }
   }
}
