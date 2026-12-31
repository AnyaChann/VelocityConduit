import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * M17g: what the "When it runs" step needs from the server: each event declares the values it fills, the browser gets
 * them, a trigger that uses a value none of its events fills is warned (in files and in the editors' validation), and
 * the player events are split into two groups.
 */
public final class M17GCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }

   private static void section(String name) {
      System.out.println("-- " + name);
   }

   public static void main(String[] args) throws Exception {
      TriggerEventRegistry events = RegistrySet.builtIns().build().events();

      section("events declare the values they fill");
      check(events.find("kicked").provides().equals(List.of("kicked_from", "kick_reason")) && events.find("command").provides().equals(List.of("command", "command_args"))
            && events.find("resource_pack").provides().equals(List.of("pack_status")) && events.find("locale_change").provides().equals(List.of("previous_locale"))
            && events.find("server_registered").provides().equals(List.of("server")) && events.find("join").provides().isEmpty(),
         "kicked, command, resource_pack, locale_change and the server events declare their values; join none");
      check(events.eventValues().equals(Set.of("kicked_from", "kick_reason", "stopped_server", "command", "command_args", "pack_status", "previous_locale", "server", "target_server", "luckperms_changed_group", "maintenance_server", "maintenance_state", "punish_type", "punish_reason", "punish_operator", "punish_duration", "punished_name", "vote_player", "vote_site",
            "cookie_value", "command_result", "chat_message", "plugin_data", "plugin_data_1", "plugin_data_2", "plugin_data_3", "plugin_data_4", "plugin_data_5", "hostname", "afk_for")),
         "the older shared values (trigger, first_join, previous_server, auth_method) are not event values");
      check(events.valuesOf(Set.of(TriggerType.KICKED, TriggerType.COMMAND)).containsAll(List.of("kick_reason", "command_args")), "a trigger with two events gets the values of both");
      check("kicked".equals(events.providerOf("kick_reason")) && events.providerOf("player_name") == null, "the event that fills a value can be named");
      Map<String, String> kicked = events.presentations().get("kicked");
      check("kicked_from,kick_reason".equals(kicked.get("provides")) && "".equals(events.presentations().get("join").get("provides")), "the browser gets the values with each event");

      section("the event groups");
      check(events.find("join").presentation().group().equals("Joining and leaving") && events.find("disconnect").presentation().group().equals("Joining and leaving")
            && events.find("online_mode_auth_success").presentation().group().equals("Joining and leaving"), "joining, leaving and logging in are one group");
      check(List.of("server_switch", "kicked", "server_stopped", "command", "resource_pack", "locale_change").stream().allMatch(id -> events.find(id).presentation().group().equals("While playing")),
         "what happens while playing is the other");

      section("a value no event of the trigger fills");
      check(warnings("on: join", "%kick_reason%").stream().anyMatch(w -> w.contains("%kick_reason% is only filled for triggers on: kicked")), "join with %kick_reason% is warned, naming kicked");
      check(warnings("on: kicked", "%kicked_from% %kick_reason%").isEmpty(), "kicked with its own values is not");
      check(warnings("on: [join, command]", "%command_args%").isEmpty(), "a trigger with several events may use the values of any of them");
      check(warnings("on: chain", "%kick_reason%").isEmpty(), "a chain trigger is not warned: a chain carries the values of the event that started it");
      check(warnings("on: join", "%previous_server% %first_join% %trigger% %auth_method%").isEmpty(), "the older shared values keep working everywhere");
      List<String> once = warnings("on: join", "%command% and %command% again");
      check(once.size() == 1, "one warning per value, not per use " + once);
      check(warnings("on: join\n    on_failure:\n      - type: message\n        message: \"%pack_status%\"", "hi").stream().anyMatch(w -> w.contains("pack_status")),
         "the handler lists are checked too");
      check(warnings("on: schedule\n    at: \"10:00\"", "%server%", "broadcast").stream().anyMatch(w -> w.contains("server_registered")),
         "a schedule trigger using %server% is told which events fill it");
      check(warnings("on: server_registered", "%server%", "broadcast").isEmpty(), "server_registered with %server% is not warned");

      DraftValidator.Context context = new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS, RegistrySet.builtIns().build());
      YamlDocument draft = YamlDocument.create(new ByteArrayInputStream("t:\n  on: join\n  actions:\n    - type: message\n      message: \"%kick_reason%\"\n".getBytes(StandardCharsets.UTF_8)));
      var result = DraftValidator.validateAll(context, List.of(new DraftValidator.SourceChange(DraftTarget.Kind.TRIGGER, "triggers/t.yml", draft)));
      check(result.ok() && result.problems().entries().stream().anyMatch(e -> e.toString().contains("only filled for triggers on: kicked")),
         "the editors' validation (Weditor and Chat) shows the same warning, and it does not block saving");

      System.out.println();
      System.out.println("M17GCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static List<String> warnings(String head, String message) throws Exception {
      return warnings(head, message, "message");
   }

   private static List<String> warnings(String head, String message, String type) throws Exception {
      String yaml = "triggers:\n  t:\n    " + head + "\n    actions:\n      - type: " + type + "\n        message: \"" + message + "\"\n";
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
      if (problems.hasErrors()) {
         throw new IllegalStateException(yaml + problems.entries());
      }

      return problems.entries().stream().map(Object::toString).filter(text -> text.contains("only filled")).toList();
   }
}
