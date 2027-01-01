import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.EditOp;
import com.bachcter.velocityconduit.editor.FieldCodec;
import com.bachcter.velocityconduit.editor.StepLists;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M13F F4.2 (Gate C): {@code console_command.to-run} stays an ordered mapping through every Step List operation.
 * Keys are kept and never overwritten, order is the parser's run order, unknown fields inside a step survive, no
 * operation can emit a YAML sequence, and the result still parses.
 */
public class M13F4StepCheck {
   private static int passed;
   private static int failed;

   private static final String ROUTE = "alpha.to-run";
   private static final String YAML = """
      alpha:
        type: console_command
        command: /alpha
        to-run:
          '10':
            executes-on: console
            runs-on: velocity
            command: say ten
            note: keep me
          '2':
            executes-on: player
            runs-on: backend
            command: say two
          first:
            executes-on: player
            runs-on: velocity
            command: say first
      """;

   public static void main(String[] args) throws Exception {
      section("keys and order are retained", M13F4StepCheck::keysAndOrder);
      section("operations", M13F4StepCheck::operations);
      section("validation mirrors the parser", M13F4StepCheck::validation);
      section("no sequence is ever emitted and the result parses", M13F4StepCheck::shape);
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

   private static YamlDocument doc() throws Exception {
      return DraftDocuments.load(YAML);
   }

   private static List<String> keys(YamlDocument document) {
      return List.copyOf(StepLists.read(document, ROUTE).keySet());
   }

   private static Map<String, Object> step(String executes, String runs, String command) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("executes-on", executes);
      out.put("runs-on", runs);
      out.put("command", command);
      return out;
   }

   private static String message(Runnable body) {
      try {
         body.run();
         return "";
      } catch (RuntimeException e) {
         return String.valueOf(e.getMessage());
      }
   }

   private static void keysAndOrder() throws Exception {
      YamlDocument document = doc();
      check(keys(document).equals(List.of("10", "2", "first")), "non-canonical keys keep their stored string form and order");
      check(FieldCodec.encode("to-run", FieldKind.KEYED_STEP_MAP, document.get(ROUTE), "").isEmpty(), "an unchanged submission is a no-op");
      check(message(() -> FieldCodec.encode("to-run", FieldKind.KEYED_STEP_MAP, document.get(ROUTE), "some text")).contains("cannot be typed as text"),
         "text can never overwrite the mapping");
   }

   private static void operations() throws Exception {
      YamlDocument document = doc();

      EditOp add = StepLists.add(document, ROUTE, step("console", "velocity", "say new"));
      add.apply(document);
      check(keys(document).equals(List.of("10", "2", "first", "11")), "a new step gets the next free numeric key and goes last");
      check(StepLists.nextKey(java.util.Set.of("1", "2", "3")).equals("4") && StepLists.nextKey(java.util.Set.of("a")).equals("1"),
         "key generation is deterministic");
      check(StepLists.nextKey(new java.util.LinkedHashSet<>(List.of("x"))).equals("1"), "a map without numeric keys starts at 1");

      EditOp edit = StepLists.update(document, ROUTE, "10", Map.of("command", "say changed"));
      edit.apply(document);
      Map<String, Object> ten = castMap(StepLists.read(document, ROUTE).get("10"));
      check("say changed".equals(ten.get("command")) && "keep me".equals(ten.get("note")), "an edit keeps the step's unknown fields");
      check("console".equals(ten.get("executes-on")) && "velocity".equals(ten.get("runs-on")), "an edit keeps the fields it was not given");

      StepLists.move(document, ROUTE, "first", -2).apply(document);
      check(keys(document).equals(List.of("first", "10", "2", "11")), "a move reorders entries without renaming keys");
      YamlDocument fresh = doc();
      check(message(() -> StepLists.move(fresh, ROUTE, "10", -1)).contains("already at the top"), "moving past the top is refused");

      StepLists.duplicate(document, ROUTE, "10").apply(document);
      check(keys(document).equals(List.of("first", "10", "12", "2", "11")), "a duplicate gets a fresh key directly after the original");
      check("keep me".equals(castMap(StepLists.read(document, ROUTE).get("12")).get("note")), "a duplicate carries unknown fields");

      StepLists.remove(document, ROUTE, "2").apply(document);
      check(keys(document).equals(List.of("first", "10", "12", "11")), "a removal leaves the other keys alone");
      StepLists.add(document, ROUTE, step("console", "velocity", "say again")).apply(document);
      check(keys(document).get(keys(document).size() - 1).equals("13"), "a key freed by removal in the middle is not reused over a live one");
      check(message(() -> StepLists.remove(fresh, ROUTE, "nope")).contains("no step"), "an unknown key is refused");
   }

   private static void validation() throws Exception {
      YamlDocument document = doc();
      check(message(() -> StepLists.add(document, ROUTE, step("console", "backend", "say x"))).contains("only run on the proxy"),
         "console on backend is refused like the parser does");
      check(message(() -> StepLists.add(document, ROUTE, step("nobody", "velocity", "say x"))).contains("invalid executes-on 'nobody' (valid values: console, player)"),
         "an invalid executes-on uses the parser's text");
      check(message(() -> StepLists.add(document, ROUTE, step("player", "moon", "say x"))).contains("invalid runs-on 'moon' (valid values: velocity, backend)"),
         "an invalid runs-on uses the parser's text");
      check(message(() -> StepLists.add(document, ROUTE, Map.of("command", "say x"))).contains("required field 'executes-on'"),
         "a new step needs every field");
      check(message(() -> StepLists.update(document, ROUTE, "10", Map.of("nope", "x"))).contains("not valid for a to-run step"),
         "an unknown field cannot be submitted");
      check(keys(document).equals(List.of("10", "2", "first")), "a refused operation changes nothing");
   }

   private static void shape() throws Exception {
      YamlDocument document = doc();
      StepLists.add(document, ROUTE, step("player", "backend", "say z")).apply(document);
      StepLists.move(document, ROUTE, "11", -3).apply(document);
      check(document.isSection(ROUTE) && !(document.get(ROUTE) instanceof List<?>), "to-run is still a section after edits");
      check(!document.dump().contains("- executes-on") && !document.dump().contains("-   executes-on"), "no YAML sequence is emitted");

      Problems problems = new Problems();
      var command = CommandFactory.create("alpha", document.getSection("alpha"), "check > alpha", problems);
      check(command != null && !problems.hasErrors(), "the edited command still parses");
   }

   @SuppressWarnings("unchecked")
   private static Map<String, Object> castMap(Object raw) {
      return (Map<String, Object>)raw;
   }
}
