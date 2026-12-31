import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.web.WebViews;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** M13F F4.2/F4.3: the web DTOs for the step list and the subcommand list carry stored keys, order and inactive keys. */
public class M13F4WebCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      Map<String, String> fields = new LinkedHashMap<>();
      fields.put("executes-on", "console");
      fields.put("runs-on", "velocity");
      fields.put("command", "say hi");
      var steps = new EditorBrowser.StepList(null, List.of(
         new EditorBrowser.StepRow("10", fields, List.of("note")), new EditorBrowser.StepRow("first", fields, List.of())), true);
      Map<String, Object> dto = WebViews.stepList(steps);
      List<Map<String, Object>> rows = cast(dto.get("steps"));
      check(rows.size() == 2 && "10".equals(rows.get(0).get("key")) && "first".equals(rows.get(1).get("key")), "step keys and order are the stored ones");
      check(List.of("note").equals(rows.get(0).get("foreign")), "unknown step keys are listed as kept");
      check(List.of("executes-on", "runs-on", "command").equals(dto.get("fieldKeys")), "the step field keys come from StepLists");

      var subs = new EditorBrowser.SubcommandList(null, List.of("broadcast", "message_self", "message_other_player", "sequence", "console_command"),
         List.of(new EditorBrowser.SubcommandRow("help", "message_self", Map.of("command", "/a help"), List.of("aliases"), List.of())), false, true);
      Map<String, Object> sub = WebViews.subcommandList(subs, com.bachcter.velocityconduit.registry.RegistrySet.builtIns().build().commands());
      List<Map<String, Object>> children = cast(sub.get("children"));
      check(List.of("aliases").equals(children.get(0).get("inactive")), "aliases are reported as inactive");
      Map<String, Object> schemas = cast(sub.get("schemas"));
      List<Map<String, Object>> broadcast = cast(schemas.get("broadcast"));
      check(broadcast.stream().noneMatch(f -> "type".equals(f.get("key"))) && broadcast.stream().anyMatch(f -> "aliases".equals(f.get("key"))), "the child form never offers type; since M43c it offers aliases");
      check(broadcast.stream().anyMatch(f -> "view_permission".equals(f.get("key"))), "the child form offers the type's own fields");
      List<Map<String, Object>> seq = cast(schemas.get("sequence"));
      check(seq.stream().anyMatch(f -> "actions".equals(f.get("key")) && Boolean.TRUE.equals(f.get("structured"))), "structured fields are marked as not editable here");
      var form = new EditorBrowser.CommandForm(null, "message_self", List.of("message_self"), List.of(),
         List.of(), List.of(new EditorBrowser.Field("view_permission", "vc.view")),
         List.of(new EditorBrowser.ParameterRow("message", "greedy_string", true)), true);
      Map<String, Object> formDto = WebViews.commandForm(form);
      List<Map<String, Object>> inactive = cast(formDto.get("inactiveFields"));
      check(inactive.size() == 1 && "view_permission".equals(inactive.get(0).get("key")), "inactive fields reach the form DTO");
      List<Map<String, Object>> params = cast(formDto.get("parameters"));
      check(params.size() == 1 && "message".equals(params.get(0).get("name")) && Boolean.TRUE.equals(params.get(0).get("optional")), "parameters reach the form DTO");
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   @SuppressWarnings("unchecked")
   private static <T> T cast(Object raw) {
      return (T)raw;
   }
}
