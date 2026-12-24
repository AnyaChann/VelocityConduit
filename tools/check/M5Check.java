import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-logic checks for M5 (VeloAuth's veloauth_auth_success): the trigger type, the 'auth_method' condition, the
 * %auth_method% placeholder, the warning for an 'auth_method' condition where it can never pass, and the shipped
 * example. The reflection bridge and the manager's waiting logic are in M5Runtime. Needs no proxy. Prints one line per
 * check, exit code 1 on failure.
 */
public class M5Check {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      try {
         section("trigger type", M5Check::triggerType);
         section("auth_method condition", M5Check::condition);
         section("in trigger files", M5Check::inFiles);
         section("shipped files", M5Check::shipped);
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
      }
   }

   // ---------------------------------------------------------------- trigger type

   private static void triggerType() {
      check(TriggerType.parse("veloauth_auth_success") == TriggerType.VELOAUTH_AUTH_SUCCESS, "veloauth_auth_success is a trigger type");
      check(TriggerType.parse(" Veloauth-Auth-Success ") == TriggerType.VELOAUTH_AUTH_SUCCESS, "case, '-' and spaces are forgiven like for the other types");
      check(TriggerType.VELOAUTH_AUTH_SUCCESS.id.equals("veloauth_auth_success"), "its id is veloauth_auth_success");
      check(TriggerType.validValues().contains("veloauth_auth_success"), "validValues lists it (" + TriggerType.validValues() + ")");
      check(TriggerType.parse("auth") == null && TriggerType.parse("authenticated") == null, "near misses are not accepted");
   }

   // ---------------------------------------------------------------- the condition

   private static ConditionContext with(String method) {
      return new ConditionContext("Steve", "lobby", null, false, node -> false, method);
   }

   private static Condition condition(Object value, Problems problems) {
      return ConditionParser.parse(List.of(Map.of("auth_method", value)), "t", problems);
   }

   private static void condition() {
      check(ConditionParser.NAMES.contains("auth_method"), "auth_method is listed among the valid conditions");

      Problems problems = new Problems();
      Condition login = condition("login", problems);
      check(login != null && problems.size() == 0, "'auth_method: login' is valid and clean");
      check(login.test(with("login")), "login passes for login");
      check(!login.test(with("session")), "login does not pass for session");
      check(!login.test(with("")), "login does not pass when there is no method");

      Condition shouting = condition("LOGIN", new Problems());
      check(shouting.test(with("login")) && shouting.test(with("LOGIN")), "the comparison ignores case on both sides");

      Problems listProblems = new Problems();
      Condition either = condition(List.of("login", "register"), listProblems);
      check(either != null && listProblems.size() == 0, "a list is valid");
      check(either.test(with("login")) && either.test(with("register")) && !either.test(with("totp")), "a list means any of them");

      Problems unknownProblems = new Problems();
      Condition unknown = condition("magic-link", unknownProblems);
      check(unknown != null && unknownProblems.errors() == 0 && has(unknownProblems, Problems.Level.WARN, "magic-link"), "an unknown method is a warning, not an error " + describe(unknownProblems));
      check(unknown.test(with("magic-link")), "and it still works, so a newer VeloAuth method can be used");

      for (String known : ConditionParser.AUTH_METHODS) {
         check(condition(known, new Problems()) != null && describe(problemsFor(known)).equals("(no problems)"), "'" + known + "' is a known method without a warning");
      }

      Problems wrongType = new Problems();
      check(condition(Map.of("x", "y"), wrongType) == null && wrongType.errors() == 1, "a section is not a method " + describe(wrongType));
      Problems empty = new Problems();
      check(condition(List.of(), empty) == null && has(empty, Problems.Level.ERROR, "at least one"), "an empty list is an error " + describe(empty));

      Problems combined = new Problems();
      Condition notSession = ConditionParser.parse(List.of(Map.of("not", List.of(Map.of("auth_method", "session")))), "t", combined);
      check(notSession != null && notSession.test(with("login")) && !notSession.test(with("session")), "it combines with not");
      Condition anyOf = ConditionParser.parse(List.of(Map.of("any", List.of(Map.of("auth_method", "premium"), Map.of("first_join", true)))), "t", new Problems());
      check(anyOf.test(with("premium")) && !anyOf.test(with("login")), "it combines with any");

      ConditionContext old = new ConditionContext("Steve", "lobby", null, false, node -> false);
      check(old.authMethod().isEmpty(), "the five-argument context (every other event) has no method");
      check(!login.test(old), "so an auth_method condition never passes there");
   }

   private static Problems problemsFor(String method) {
      Problems problems = new Problems();
      condition(method, problems);
      return problems;
   }

   // ---------------------------------------------------------------- trigger files

   private static final String MSG = "    actions:\n      - type: message\n        message: hi\n";

   private static TriggerSet load(Problems problems, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems);
   }

   private static void inFiles() throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, "triggers:\n  a:\n    on: veloauth_auth_success\n" + MSG);
      Trigger a = set.find("a");
      check(a != null && problems.size() == 0 && a.on().equals(EnumSet.of(TriggerType.VELOAUTH_AUTH_SUCCESS)), "on: veloauth_auth_success loads clean " + describe(problems));
      check(set.get(TriggerType.VELOAUTH_AUTH_SUCCESS).size() == 1 && set.get(TriggerType.JOIN).isEmpty(), "and is listed under that type only");

      Problems several = new Problems();
      TriggerSet both = load(several, "triggers:\n  a:\n    on: [veloauth_auth_success, server_switch]\n" + MSG);
      check(several.size() == 0 && both.get(TriggerType.VELOAUTH_AUTH_SUCCESS).size() == 1 && both.get(TriggerType.SERVER_SWITCH).size() == 1, "it can be combined with other events " + describe(several));

      Problems placeholder = new Problems();
      load(placeholder, "triggers:\n  a:\n    on: veloauth_auth_success\n    actions:\n      - type: message\n        message: \"%player_name% via %auth_method%\"\n");
      check(placeholder.size() == 0, "%auth_method% is a known placeholder " + describe(placeholder));

      Problems fromAndTo = new Problems();
      load(fromAndTo, "triggers:\n  a:\n    on: veloauth_auth_success\n    from: lobby\n" + MSG);
      check(has(fromAndTo, Problems.Level.WARN, "only apply to server_switch"), "from/to on veloauth_auth_success is ignored with a warning " + describe(fromAndTo));

      Problems misplaced = new Problems();
      load(misplaced, "triggers:\n  a:\n    on: join\n    conditions:\n      - auth_method: login\n" + MSG);
      check(has(misplaced, Problems.Level.WARN, "auth_method") && misplaced.errors() == 0, "an auth_method condition on a join trigger warns (it never passes) " + describe(misplaced));

      Problems chained = new Problems();
      load(chained, "triggers:\n  a:\n    on: veloauth_auth_success\n    then: [b]\n" + MSG + "  b:\n    on: chain\n    conditions:\n      - auth_method: login\n" + MSG);
      check(chained.size() == 0, "a chained trigger may use auth_method (the chain can start from veloauth_auth_success) " + describe(chained));

      Problems own = new Problems();
      load(own, "triggers:\n  a:\n    on: [join, veloauth_auth_success]\n    conditions:\n      - auth_method: login\n" + MSG);
      check(own.size() == 0, "no warning when veloauth_auth_success is among the events " + describe(own));
   }

   // ---------------------------------------------------------------- the example files of the releases up to 1.9.1

   private static void shipped() throws Exception {
      try (InputStream stream = new java.io.FileInputStream("tools/check/fixtures/example-triggers.yaml")) {
         YamlDocument document = YamlDocument.create(stream);
         var triggers = document.getSection("triggers");
         check(triggers.contains("auth-welcome"), "the examples of the releases up to 1.9.1 have the veloauth_auth_success example");
         check(!triggers.getSection("auth-welcome").getBoolean("enabled", true), "and it is switched off");
         triggers.getSection("auth-welcome").set("enabled", true);

         Problems problems = new Problems();
         TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/default.yaml", triggers)), problems);
         Trigger example = set.find("auth-welcome");
         check(example != null && example.on().equals(EnumSet.of(TriggerType.VELOAUTH_AUTH_SUCCESS)), "it is valid when enabled and listens to veloauth_auth_success " + describe(problems));
      }
   }

   private static String describe(Problems problems) {
      return problems.entries().isEmpty() ? "(no problems)" : problems.entries().toString();
   }

   private static boolean has(Problems problems, Problems.Level level, String fragment) {
      return problems.entries().stream().anyMatch(e -> e.level() == level && e.toString().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)));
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