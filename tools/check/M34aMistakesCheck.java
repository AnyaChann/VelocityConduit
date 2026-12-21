import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * M34a: the mistakes people really make in a file, and the one message each must produce. Each case is a small YAML
 * file with the wrong word in it and the words the message has to contain: what was wrong, and what was probably
 * meant. Also: a mistake is reported once, and no message holds a "(s)" or a "1 errors". Pure: no proxy.
 */
public final class M34aMistakesCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what, Object detail) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what + " [" + detail + "]");
      }
   }

   /** A trigger file: one trigger {@code x} on the given event, one action, and what the case adds. */
   private static String trigger(String on, String actionLines, String extraLines) {
      return "triggers:\n  x:\n    on: " + on + "\n" + extraLines + "    actions:\n" + actionLines;
   }

   private static final String GOOD_ACTION = "      - type: message\n        message: hi\n";

   private static Problems triggers(String yaml) throws Exception {
      Problems problems = new Problems();
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Section root = document.getSection("triggers");
      TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/mine.yml", root)), problems);
      return problems;
   }

   private static Problems command(String yaml) throws Exception {
      Problems problems = new Problems();
      YamlDocument document = DraftDocuments.load(yaml);
      CommandFactory.create(RegistrySet.builtIns().build(), "alpha", document.getSection("alpha"), "commands/mine.yml > alpha", problems);
      return problems;
   }

   private static void mistake(String name, Problems problems, int errors, String... words) {
      String all = problems.entries().toString();
      boolean ok = problems.errors() == errors;
      for (String word : words) {
         ok &= all.contains(word);
      }
      check(ok, name, all);
      // one mistake, one message: no entry is repeated, and none keeps the old "(s)" plurals
      List<String> seen = new ArrayList<>();
      boolean repeated = false;
      for (Problems.Entry entry : problems.entries()) {
         repeated |= seen.contains(entry.toString());
         seen.add(entry.toString());
      }
      check(!repeated && !all.contains("(s)") && !all.contains(" 1 errors") && !all.contains("1 warnings"), name + ": said once, with plain plurals", all);
   }

   public static void main(String[] args) throws Exception {
      mistake("a trigger event with a typo", triggers(trigger("joinn", GOOD_ACTION, "")), 1,
         "invalid trigger 'joinn' in 'on' (did you mean 'join'?)");
      mistake("a trigger event with an underscore typo", triggers(trigger("server_swich", GOOD_ACTION, "")), 1,
         "did you mean 'server_switch'?");
      mistake("an action type with a typo", triggers(trigger("join", "      - type: mesage\n        message: hi\n", "")), 1,
         "invalid type 'mesage' (did you mean 'message'?)");
      Problems wrongName = triggers(trigger("join", "      - type: message\n        text: hi\n", ""));
      mistake("a field with the wrong name that means another", wrongName, 1,
         "missing required field 'message' (there is a 'text'; did you mean 'message'?)");
      check(wrongName.entries().size() == 1, "one mistake, one message: the unknown field is not reported on top of the missing one", wrongName.entries());
      Problems optionalName = triggers(trigger("join", "      - type: title\n        title: hi\n        subtitel: there\n", ""));
      check(optionalName.errors() == 0 && optionalName.entries().toString().contains("unknown field 'subtitel' ignored; did you mean 'subtitle'?"),
         "an unknown field that is only a typo of an optional one is a warning with the guess", optionalName.entries());
      mistake("a condition written as type and value", triggers(trigger("join", GOOD_ACTION,
         "    conditions:\n      - type: permission\n        value: vip\n")), 1,
         "write 'permission: vip' on its own list line");
      mistake("a condition with a typo", triggers(trigger("join", GOOD_ACTION, "    conditions:\n      - servr: lobby\n")), 1,
         "unknown condition 'servr' (did you mean 'server'?)");
      mistake("a trigger event nothing is near names where the list is", triggers(trigger("banana", GOOD_ACTION, "")), 1,
         "invalid trigger 'banana' in 'on' (", "the Wiki's Reference pages list them");
      mistake("an action type nothing is near lists the types, as there are few", triggers(trigger("join", "      - type: teleport\n        message: hi\n", "")), 1,
         "invalid type 'teleport' (valid action types: message, broadcast");
      mistake("a command type with a typo", command("alpha:\n  type: broadcat\n  command: /alpha\n  message: hi\n"), 1,
         "invalid type 'broadcat' (did you mean 'broadcast'?)");
      mistake("a command type nothing is near lists the types", command("alpha:\n  type: nope\n  command: /alpha\n"), 1,
         "invalid type 'nope' (valid command types: message_self");

      System.out.println("\nM34aMistakesCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
