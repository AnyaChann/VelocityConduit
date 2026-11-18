import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationDependencies;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** M16 follow-up: load warnings for conditions and placeholders that need an integration which is not active. */
public final class M16DependencyCheck {
   private static int checks;

   private static void check(boolean ok, String what) {
      checks++;
      if (!ok) {
         System.out.println("FAIL: " + what);
         System.exit(1);
      }
   }

   private static List<ConfigManager.Source> source(String root, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      return List.of(new ConfigManager.Source(root + "/test.yml", document.getSection(root)));
   }

   private static Function<String, Optional<IntegrationReport>> view(IntegrationState veloauth, IntegrationState fake) {
      return id -> Optional.of(new IntegrationReport(id, id.equals("veloauth") ? "VeloAuth" : "Fake", Integration.Kind.PLUGIN,
         id.equals("veloauth") ? veloauth : fake, "", "", 0, ""));
   }

   private static RegistrySet registries() {
      Integration fake = new Integration() {
         public String id() { return "fake"; }
         public String displayName() { return "Fake"; }
         public Kind kind() { return Kind.PLUGIN; }
         public Discovery discover(Context context) { return Discovery.active("1"); }
         public List<PlaceholderRegistry.Entry> placeholders() {
            return List.of(new PlaceholderRegistry.Entry("fake_value", PlaceholderRegistry.Scope.PROXY, "", p -> "v"),
               PlaceholderRegistry.Entry.parameterised("fake_lookup", PlaceholderRegistry.Scope.PROXY, "", (p, a) -> a));
         }
      };
      // M17i: auth_method is core now; a stand-in under VeloAuth's id contributes the condition an integration provides
      Integration login = new Integration() {
         public String id() { return "veloauth"; }
         public String displayName() { return "VeloAuth"; }
         public Kind kind() { return Kind.PLUGIN; }
         public Discovery discover(Context context) { return Discovery.active("1"); }
         public void contribute(RegistrySet.Builder builder) {
            builder.condition(new com.bachcter.velocityconduit.triggers.ConditionRegistry.Leaf("login_check", com.bachcter.velocityconduit.triggers.ConditionRegistry.Scope.PLAYER,
               com.bachcter.velocityconduit.triggers.ConditionRegistry.ValueKind.TEXT_OR_LIST, "", "test", List.of())
               .checkedBy((com.bachcter.velocityconduit.triggers.ConditionRegistry.PlayerHandler)com.bachcter.velocityconduit.triggers.ConditionParser::authMethod,
                  com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.AUTH_METHOD).needing("veloauth"));
         }
      };
      com.bachcter.velocityconduit.integration.IntegrationManager manager = new com.bachcter.velocityconduit.integration.IntegrationManager(
         new Integration.Context(new Object(), null, null), List.of(fake, login), java.util.Set.of());
      manager.discover();
      RegistrySet.Builder builder = RegistrySet.builtIns();
      manager.contribute(builder);
      return builder.build();
   }

   public static void main(String[] args) throws Exception {
      RegistrySet set = registries();
      String triggers = String.join("\n",
         "triggers:",
         "  welcome:",
         "    on: join",
         "    conditions:",
         "      all:",
         "        - login_check: login",
         "        - server: lobby",
         "      any:",
         "        - login_check: [register]",
         "    actions:",
         "      - type: message",
         "        message: \"hi %player_name% %fake_value% and %fake_value% again, %fake_lookup:x%\"",
         "  plain:",
         "    on: join",
         "    conditions:",
         "      server: lobby",
         "    actions:",
         "      - type: message",
         "        message: \"hi %player_name% 100% sure %fake_lookup% %unknown%\"",
         "  off:",
         "    enabled: false",
         "    on: join",
         "    conditions:",
         "      login_check: login",
         "    actions:",
         "      - type: message",
         "        message: \"%fake_value%\"");
      List<ConfigManager.Source> t = source("triggers", triggers);

      Problems active = new Problems();
      IntegrationDependencies.warn(t, set, view(IntegrationState.ACTIVE, IntegrationState.ACTIVE), active);
      check(active.size() == 0, "nothing to say while every integration is active " + active.entries());

      Problems absent = new Problems();
      IntegrationDependencies.warn(t, set, view(IntegrationState.ABSENT, IntegrationState.ACTIVE), absent);
      check(absent.warnings() == 1 && absent.entries().get(0).toString().contains("triggers/test.yml > welcome")
         && absent.entries().get(0).toString().contains("login_check") && absent.entries().get(0).toString().contains("not installed"),
         "an absent integration: one warning for its condition, used twice in the definition " + absent.entries());
      check("integration.unavailable".equals(absent.entries().get(0).diagnostic().code()) && "conditions".equals(absent.entries().get(0).diagnostic().fieldPath()),
         "with a stable code pointing at the conditions");

      Problems states = new Problems();
      IntegrationDependencies.warn(t, set, view(IntegrationState.INCOMPATIBLE, IntegrationState.FAILED), states);
      check(states.warnings() == 3, "incompatible VeloAuth and a failed placeholder provider: condition + two placeholders " + states.entries());
      check(states.entries().stream().anyMatch(e -> e.toString().contains("cannot read") || e.toString().contains("not one this plugin can read")), "the incompatible text is used");
      check(states.entries().stream().anyMatch(e -> e.toString().contains("%fake_value%") && e.toString().contains("switched off after repeated errors")), "the failed text is used for a placeholder");
      check(states.entries().stream().anyMatch(e -> e.toString().contains("%fake_lookup%") && "integration.failed".equals(e.diagnostic().code())), "a parameterised placeholder is reported once, by name");

      Problems disabled = new Problems();
      IntegrationDependencies.warn(t, set, view(IntegrationState.DISABLED, IntegrationState.DISABLED), disabled);
      check(disabled.entries().stream().anyMatch(e -> e.toString().contains("integrations.veloauth: off")), "a switched-off integration names the setting");
      check(disabled.entries().stream().noneMatch(e -> e.toString().contains("> plain") || e.toString().contains("> off")),
         "a definition without those items, and a disabled definition, get nothing");

      Problems unknownIntegration = new Problems();
      IntegrationDependencies.warn(t, set, id -> Optional.empty(), unknownIntegration);
      check(unknownIntegration.warnings() == 3, "an integration the manager does not know counts as not installed " + unknownIntegration.entries());

      String commands = String.join("\n",
         "commands:",
         "  hello:",
         "    type: message_self",
         "    message: \"Hi %player_name%, %fake_value%\"");
      Problems commandProblems = new Problems();
      IntegrationDependencies.warn(source("commands", commands), set, view(IntegrationState.ACTIVE, IntegrationState.ABSENT), commandProblems);
      check(commandProblems.warnings() == 1 && commandProblems.entries().get(0).toString().contains("commands/test.yml > hello") && commandProblems.entries().get(0).diagnostic().fieldPath() == null,
         "commands are covered too, with no field for a placeholder " + commandProblems.entries());
      // ---- the same warnings while a draft is edited (DraftValidator) ----
      String before = String.join("\n", "triggers:", "  welcome:", "    on: join", "    actions:", "      - type: message", "        message: \"hi\"");
      String legacy = String.join("\n", "triggers:", "  old-login:", "    on: join", "    conditions:", "      - login_check: login", "    actions:", "      - type: message", "        message: \"%fake_value%\"");
      List<ConfigManager.Source> base = new java.util.ArrayList<>(source("triggers", before));
      YamlDocument legacyDocument = YamlDocument.create(new ByteArrayInputStream(legacy.getBytes(StandardCharsets.UTF_8)));
      base.add(new ConfigManager.Source("triggers/legacy.yml", legacyDocument.getSection("triggers")));
      Function<String, Optional<IntegrationReport>> inactive = view(IntegrationState.ABSENT, IntegrationState.ABSENT);
      com.bachcter.velocityconduit.editor.DraftValidator.Context ctx = new com.bachcter.velocityconduit.editor.DraftValidator.Context(
         List.of(), base, com.bachcter.velocityconduit.actions.ChainSettings.DEFAULTS, set, inactive);
      String edited = String.join("\n", "triggers:", "  welcome:", "    on: join", "    conditions:", "      - login_check: login", "    actions:", "      - type: message", "        message: \"hi %fake_value%\"");
      YamlDocument draft = YamlDocument.create(new ByteArrayInputStream(edited.getBytes(StandardCharsets.UTF_8)));
      var changes = List.of(new com.bachcter.velocityconduit.editor.DraftValidator.SourceChange(
         com.bachcter.velocityconduit.editor.DraftTarget.Kind.TRIGGER, "triggers/test.yml", draft));
      var result = com.bachcter.velocityconduit.editor.DraftValidator.validateAll(ctx, changes);
      String shown = result.feedback().stream().map(Object::toString).reduce("", (a, b) -> a + "\n" + b);
      check(result.ok(), "integration warnings are only warnings: the draft still validates " + shown);
      check(result.problems().warnings() >= 2, "the edited file reports the condition and the placeholder (the join event itself needs no integration) " + result.problems().entries());
      check(result.feedback().stream().anyMatch(f -> "welcome".equals(f.definition()) && "integration.unavailable".equals(f.code())), "the Review feedback carries them, with their code and definition " + shown);
      check(result.feedback().stream().noneMatch(f -> "old-login".equals(f.definition())), "a warning that was already there in an untouched file is not repeated in the Review " + shown);
      var noView = new com.bachcter.velocityconduit.editor.DraftValidator.Context(List.of(), base, com.bachcter.velocityconduit.actions.ChainSettings.DEFAULTS, set);
      check(com.bachcter.velocityconduit.editor.DraftValidator.validateAll(noView, changes).problems().entries().stream().noneMatch(e -> e.diagnostic() != null && String.valueOf(e.diagnostic().code()).startsWith("integration.")), "with no integration view no integration warning is added");
      var singleTarget = new com.bachcter.velocityconduit.editor.DraftTarget(com.bachcter.velocityconduit.editor.DraftTarget.Kind.TRIGGER, "welcome", java.nio.file.Path.of("test.yml"));
      var single = com.bachcter.velocityconduit.editor.DraftValidator.validate(ctx, singleTarget, draft);
      check(single.feedback().stream().anyMatch(f -> "welcome".equals(f.definition()) && "integration.unavailable".equals(f.code())), "the single-definition check gives them too");
      check(single.feedback().stream().noneMatch(f -> "old-login".equals(f.definition())), "and still leaves out the one from the other file");

      System.out.println("M16DependencyCheck: " + checks + " checks passed");
   }
}
