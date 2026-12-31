import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;

/** M16c: the placeholder registry and what integrations contribute to the registries. Output parity is in M16cGoldenCheck. */
public final class M16cCheck {
   private static int checks;

   private static void check(boolean ok, String what) {
      checks++;
      if (!ok) {
         System.out.println("FAIL: " + what);
         System.exit(1);
      }
   }

   public static void main(String[] args) throws Exception {
      registry();
      metadata();
      contributions();
      System.out.println("M16cCheck: " + checks + " checks passed");
   }

   private static void registry() {
      PlaceholderRegistry builtIn = PlaceholderRegistry.builtIn();
      check(List.copyOf(builtIn.names()).equals(List.of("player_name", "player_id", "player_ping", "proxy_total_players", "server_name", "server_online_players", "var", "global", "time", "date", "datetime", "random", "player_locale", "run_count", "online_for", "playtime", "proxy_uptime")), "the six built-ins, M17F's var, time, date, datetime, random, player_locale, run_count and proxy_uptime, M43d's global, and M43e's online_for and playtime, in order");
      check(!builtIn.needsPlayer("proxy_total_players") && !builtIn.needsPlayer("time") && !builtIn.needsPlayer("random") && builtIn.needsPlayer("player_name") && builtIn.needsPlayer("player_locale") && !builtIn.needsPlayer("nope"), "proxy_total_players and M17F's clock and random placeholders work without a player");
      check(builtIn.all().stream().allMatch(e -> e.requires().isEmpty() && !e.description().isEmpty()), "built-ins need no integration and have a description");

      AtomicInteger calls = new AtomicInteger();
      PlaceholderRegistry registry = PlaceholderRegistry.builder()
         .add(new PlaceholderRegistry.Entry("a", PlaceholderRegistry.Scope.PROXY, "", p -> {
            calls.incrementAndGet();
            return "1";
         }))
         .add(new PlaceholderRegistry.Entry("b", PlaceholderRegistry.Scope.PROXY, "", p -> {
            calls.incrementAndGet();
            return "2";
         }))
         .add(new PlaceholderRegistry.Entry("long", PlaceholderRegistry.Scope.PROXY, "", p -> "x".repeat(1000)))
         .add(new PlaceholderRegistry.Entry("boom", PlaceholderRegistry.Scope.PROXY, "", p -> {
            throw new IllegalStateException("no");
         }))
         .add(new PlaceholderRegistry.Entry("nul", PlaceholderRegistry.Scope.PROXY, "", p -> null))
         .add(new PlaceholderRegistry.Entry("loop", PlaceholderRegistry.Scope.PROXY, "", p -> "%a%"))
         .add(new PlaceholderRegistry.Entry("me", PlaceholderRegistry.Scope.PLAYER, "", p -> "never"))
         .build();
      check(registry.replace("%a% and %a%", null).equals("1 and 1") && calls.get() == 1, "a name used twice is resolved once");
      calls.set(0);
      registry.replace("only %b%", null);
      check(calls.get() == 1, "only the names a text contains are resolved");
      check(registry.replace("%long%", null).length() == PlaceholderRegistry.MAX_VALUE_LENGTH, "a value is cut to the limit");
      check(registry.replace("[%boom%][%nul%]", null).equals("[][]"), "a throwing or null resolver gives an empty value");
      check(registry.replace("%loop%", null).equals("%a%"), "a value containing a token is not expanded again");
      check(registry.replace("%me% %unknown% 100%", null).equals("%me% %unknown% 100%"), "a player placeholder with no player, an unknown name and a lone % stay as written");

      boolean duplicate = false;
      try {
         PlaceholderRegistry.builder().add(new PlaceholderRegistry.Entry("x", PlaceholderRegistry.Scope.PROXY, "", p -> "")).add(new PlaceholderRegistry.Entry("x", PlaceholderRegistry.Scope.PROXY, "", p -> "")).build();
      } catch (IllegalStateException e) {
         duplicate = true;
      }
      check(duplicate, "a duplicate name fails the build");
      boolean badName = false;
      try {
         new PlaceholderRegistry.Entry("Bad Name", PlaceholderRegistry.Scope.PROXY, "", p -> "");
      } catch (IllegalArgumentException e) {
         badName = true;
      }
      check(badName, "a name must be lower-case letters, digits and _");
   }

   private static void metadata() {
      RegistrySet set = RegistrySet.builtIns().build();
      // M17i: the login event and condition are core; VeloAuth is one source of them
      check(set.events().find("online_mode_auth_success").requires().isEmpty() && set.events().find("join").requires().isEmpty(), "online_mode_auth_success and join need no integration");
      check(set.conditions().leaves(ConditionRegistry.Scope.PLAYER).stream().filter(l -> l.id().equals("auth_method")).allMatch(l -> l.requires().isEmpty()), "auth_method needs no integration");
      check(set.conditions().leaves(ConditionRegistry.Scope.PLAYER).stream().filter(l -> l.id().equals("server_up")).allMatch(l -> l.requires().equals("proxy")), "M17F's server_up comes from the proxy integration");
      // M33: the built-in plugin integrations' conditions need their integration
      check(set.conditions().leaves(ConditionRegistry.Scope.PLAYER).stream().filter(l -> l.id().startsWith("luckperms_")).allMatch(l -> l.requires().equals("luckperms"))
         && set.conditions().leaves(ConditionRegistry.Scope.PLAYER).stream().filter(l -> l.id().startsWith("bedrock")).allMatch(l -> l.requires().equals("bedrock"))
         && set.conditions().leaves(ConditionRegistry.Scope.PLAYER).stream().filter(l -> l.id().startsWith("maintenance")).allMatch(l -> l.requires().equals("maintenance")), "M33's LuckPerms, Bedrock and Maintenance conditions need their integration");
      check(set.conditions().find(ConditionRegistry.Scope.PLAYER, "ajqueue_queued").requires().equals("ajqueue") && set.conditions().find(ConditionRegistry.Scope.PLAYER, "vanished").requires().equals("vanish"),
         "M38c's ajqueue_queued and vanished name their integration");
      check(set.conditions().leaves(ConditionRegistry.Scope.PLAYER).stream().filter(l -> !l.id().equals("server_up") && !l.id().startsWith("luckperms_") && !l.id().startsWith("bedrock") && !l.id().startsWith("maintenance") && !l.id().equals("ajqueue_queued") && !l.id().equals("vanished")).allMatch(l -> l.requires().isEmpty()), "the other conditions need nothing");
      check(set.placeholders().names().size() == 17 + 9 + 2, "a built-in set carries the six placeholders, M17F's eight, M43d's global, M43e's two, M33's nine (LuckPerms four, Bedrock three, Maintenance two) and ajQueue's two");
   }

   private static final class Fake implements Integration {
      final String id;
      final List<PlaceholderRegistry.Entry> placeholders = new ArrayList<>();
      TriggerEventRegistry.Event event;
      Discovery found = Discovery.active("1");

      Fake(String id) {
         this.id = id;
      }

      public String id() { return this.id; }
      public String displayName() { return this.id.toUpperCase(); }
      public Kind kind() { return Kind.PLUGIN; }
      public Discovery discover(Context context) { return this.found; }
      public List<PlaceholderRegistry.Entry> placeholders() { return this.placeholders; }

      public void contribute(RegistrySet.Builder builder) {
         if (this.event != null) {
            builder.event(this.event);
         }
      }
   }

   private static PlaceholderRegistry.Entry entry(String name, PlaceholderRegistry.Resolver resolver) {
      return new PlaceholderRegistry.Entry(name, PlaceholderRegistry.Scope.PROXY, "test", resolver);
   }

   private static void contributions() throws Exception {
      List<String> logged = new ArrayList<>();
      Logger logger = (Logger)Proxy.newProxyInstance(M16cCheck.class.getClassLoader(), new Class<?>[] {Logger.class}, (p, m, a) -> {
         if (m.getName().equals("warn") && a != null && a.length > 0 && a[0] instanceof String s) {
            logged.add(s);
         }
         return m.getReturnType() == boolean.class ? Boolean.FALSE : null;
      });
      Fake good = new Fake("good");
      good.placeholders.add(entry("good_greeting", p -> "hello"));
      good.placeholders.add(entry("good_boom", p -> {
         throw new IllegalStateException("provider broke");
      }));
      Fake absent = new Fake("absent");
      absent.found = Integration.Discovery.absent("not installed");
      absent.placeholders.add(entry("absent_value", p -> "never seen"));
      Fake unprefixed = new Fake("unprefixed");
      unprefixed.placeholders.add(entry("player_name", p -> "hijack"));
      Fake clash = new Fake("clash");
      clash.placeholders.add(entry("clash_x", p -> "x"));
      Fake clash2 = new Fake("clash2");
      clash2.event = TriggerEventRegistry.builtIn().find("join");
      Fake fine = new Fake("fine");
      fine.placeholders.add(entry("fine_ok", p -> "ok"));

      Integration.Context context = new Integration.Context(new Object(), null, logger);
      IntegrationManager manager = new IntegrationManager(context, List.of(good, absent, unprefixed, clash, clash2, fine), Set.of());
      manager.discover();
      RegistrySet.Builder builder = RegistrySet.builtIns();
      manager.contribute(builder);
      RegistrySet set = builder.build();

      check(set.placeholders().isKnown("good_greeting") && set.placeholders().find("good_greeting").requires().equals("good"), "a prefixed placeholder is registered and marked with its integration");
      check(set.placeholders().isKnown("absent_value"), "and one of an absent integration too: a text that uses it stays valid");
      check(manager.report("unprefixed").orElseThrow().state() == IntegrationState.INCOMPATIBLE && manager.report("unprefixed").orElseThrow().reason().contains("must start with"), "an unprefixed name is rejected and the integration marked INCOMPATIBLE");
      check(set.placeholders().find("player_name").requires().isEmpty() && set.placeholders().find("player_name").value(null) != "hijack", "so it cannot replace a built-in");
      check(manager.report("clash2").orElseThrow().state() == IntegrationState.INCOMPATIBLE && set.events().find("join").requires().isEmpty(), "an event that duplicates a built-in id is rejected whole");
      check(manager.report("good").orElseThrow().state() == IntegrationState.ACTIVE && manager.report("fine").orElseThrow().state() == IntegrationState.ACTIVE, "the others are untouched");
      check(set.placeholders().isKnown("fine_ok") && set.placeholders().isKnown("clash_x") && !set.placeholders().isKnown("clash2_anything"), "accepted integrations keep all their placeholders");

      check(set.placeholders().replace("%good_greeting%", null).equals("hello"), "an ACTIVE integration's placeholder gives its value");
      check(set.placeholders().replace("[%absent_value%]", null).equals("[]"), "an inactive integration's placeholder gives an empty value");
      long before = manager.report("good").orElseThrow().errors();
      check(set.placeholders().replace("[%good_boom%]", null).equals("[]") && manager.report("good").orElseThrow().errors() == before + 1, "a provider that throws gives an empty value and is counted");

      // the validator and the runtime read the plugin's registries
      VelocityConduit plugin = new VelocityConduit();
      Field registries = VelocityConduit.class.getDeclaredField("registries");
      registries.setAccessible(true);
      registries.set(plugin, set);
      VelocityConduit.instance = plugin;
      Problems problems = new Problems();
      CommandValidator.warnUnknownPlaceholders("hi %good_greeting% %nobody_knows%", List.<CommandParameter>of(), "message", "commands/x.yml > c", problems);
      check(problems.warnings() == 1 && problems.entries().get(0).toString().contains("nobody_knows"), "an integration placeholder is known to the validator; an unknown one still warns " + problems.entries());
      Problems proxyOnly = new Problems();
      CommandValidator.rejectPlayerPlaceholders("%good_greeting% %player_name%", "message", "triggers/x.yml > t", proxyOnly);
      check(proxyOnly.errors() == 1, "a proxy trigger may use a PROXY integration placeholder but not a player one");
      VelocityConduit.instance = null;
   }
}
