import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.MiniPlaceholdersIntegration;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import io.github.miniplaceholders.api.Expansion;
import io.github.miniplaceholders.api.MiniPlaceholders;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.pointer.Pointers;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M33d: MiniPlaceholders both ways, with its real API (its static expansion registry works without the proxy): its
 * tags in this plugin's texts, for the receiving player; this plugin's placeholders as the expansion velocityconduit.
 */
public final class M33dCheck {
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

   private static final ClassLoader LOADER = M33dCheck.class.getClassLoader();

   private static String plain(Component component) {
      return PlainTextComponentSerializer.plainText().serialize(component);
   }

   @SuppressWarnings("unchecked")
   private static <T> T fake(Class<T> type, Map<String, Object> answers) {
      return (T)Proxy.newProxyInstance(LOADER, new Class<?>[] {type}, (p, m, a) -> answers.containsKey(m.getName()) ? answers.get(m.getName())
         : switch (m.getName()) {
            case "equals" -> p == a[0];
            case "hashCode" -> System.identityHashCode(p);
            case "pointers" -> Pointers.empty();
            case "getCurrentServer" -> Optional.empty();
            default -> m.getReturnType() == boolean.class ? Boolean.FALSE : null;
         });
   }

   private static Player player(String name) {
      return fake(Player.class, Map.of("getUsername", name, "getUniqueId", UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8))));
   }

   private static Integration.Context context(boolean installed) {
      PluginDescription description = fake(PluginDescription.class, Map.of("getId", "miniplaceholders", "getVersion", Optional.of("3.1.0")));
      PluginContainer container = fake(PluginContainer.class, Map.of("getDescription", description, "getInstance", Optional.of(new Object())));
      PluginManager plugins = (PluginManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {PluginManager.class},
         (p, m, a) -> m.getName().equals("getPlugin") ? (installed && "miniplaceholders".equals(a[0]) ? Optional.of(container) : Optional.empty()) : null);
      ProxyServer proxy = fake(ProxyServer.class, Map.of("getPluginManager", plugins, "getEventManager", fake(EventManager.class, Map.of())));
      return new Integration.Context(new Object(), proxy, null);
   }

   public static void main(String[] args) throws Exception {
      Player alex = player("Alex");

      section("the class that is loaded without MiniPlaceholders never names it");
      byte[] integrationClass;
      try (var in = LOADER.getResourceAsStream("com/bachcter/velocityconduit/integration/MiniPlaceholdersIntegration.class")) {
         integrationClass = in.readAllBytes();
      }
      check(!new String(integrationClass, StandardCharsets.ISO_8859_1).contains("io/github/miniplaceholders"),
         "MiniPlaceholdersIntegration has no reference to io.github.miniplaceholders (only MiniPlaceholdersHook does)");

      section("another plugin's tags in this plugin's texts (the parser)");
      TagResolver theirs = TagResolver.resolver("rank_tag", Tag.selfClosingInserting(Component.text("VIP")));
      MessageFormatParser.extraTags(() -> theirs);
      check(plain(MessageFormatParser.deserialize("<rank_tag> Alex joined", alex)).equals("VIP Alex joined"),
         "a text whose only tag is theirs is MiniMessage, and the tag is resolved for the receiving player");
      check(plain(MessageFormatParser.deserialize("<gold><rank_tag></gold> hi", alex)).equals("VIP hi"), "with MiniMessage's own tags too");
      check(plain(MessageFormatParser.deserialize("<rank_tag> Alex joined", null)).equals("<rank_tag> Alex joined"),
         "without a receiver (a broadcast, the console): left as written");
      check(MessageFormatParser.detect("<rank_tag> Alex").format() == MessageFormatParser.Format.RAW, "Weditor's detection (no receiver) is unchanged");
      check(plain(MessageFormatParser.deserialize("&6Gold <rank_tag>", alex)).equals("Gold <rank_tag>"),
         "a legacy text that happens to hold one of their tags stays legacy (and keeps working)");
      check(plain(MessageFormatParser.deserialize("<unknown_tag> text", alex)).equals("<unknown_tag> text"), "a tag nobody knows stays text");

      ExecutionContext context = new ExecutionContext(player("<rank_tag>"), name -> null);
      check(plain(context.format("<rank_tag> %player_name%", List.of())).equals("VIP <rank_tag>"),
         "a placeholder value that looks like their tag is inserted as text afterwards, never resolved");

      MessageFormatParser.extraTags(() -> TagResolver.resolver("boom", (queue, ctx) -> {
         throw new IllegalStateException("their tag failed");
      }));
      check(plain(MessageFormatParser.deserialize("<boom> still sent", alex)).equals("<boom> still sent"),
         "a tag of theirs that throws: the text as if it were not there, never a failed message");
      MessageFormatParser.extraTags(null);

      section("not installed");
      IntegrationManager absent = new IntegrationManager(context(false), List.of(new MiniPlaceholdersIntegration()), Set.of());
      absent.discover();
      check(absent.report("miniplaceholders").orElseThrow().state() == IntegrationState.ABSENT, "MiniPlaceholders missing: ABSENT");
      check(plain(MessageFormatParser.deserialize("<velocityconduit_player_name>", alex)).equals("<velocityconduit_player_name>"), "and no tags are resolved");

      section("both ways, through MiniPlaceholders' own registry");
      IntegrationManager manager = new IntegrationManager(context(true), List.of(new MiniPlaceholdersIntegration()), Set.of());
      manager.discover();
      check(manager.isActive("miniplaceholders")
         && manager.report("miniplaceholders").orElseThrow().reason().equals(Messages.server("log.integration.miniplaceholders.both", "expansion", "velocityconduit")),
         "installed: ACTIVE, and the report says it works both ways");
      manager.start(new Integration.Services((p, m, s) -> {
      }));
      Expansion expansion = MiniPlaceholders.expansionByName("velocityconduit");
      check(expansion != null && expansion.registered(), "start registers the expansion velocityconduit with MiniPlaceholders");
      check(expansion != null && expansion.hasAudiencePlaceholder("player_name") && expansion.hasGlobalPlaceholder("time"),
         "player placeholders are audience placeholders, proxy ones global");
      Component theirText = MiniMessage.miniMessage().deserialize("Hi <velocityconduit_player_name>", alex, MiniPlaceholders.audienceGlobalPlaceholders());
      check(plain(theirText).equals("Hi Alex"), "another plugin's MiniMessage text reads <velocityconduit_player_name> for its player");
      Component injected = MiniMessage.miniMessage().deserialize("<velocityconduit_player_name>", player("<red>evil"), MiniPlaceholders.audienceGlobalPlaceholders());
      check(plain(injected).equals("<red>evil"), "our values reach them as plain text: a name with tags in it stays text");
      check(plain(MessageFormatParser.deserialize("<velocityconduit_player_name> is here", alex)).equals("Alex is here"),
         "and this plugin's own texts read MiniPlaceholders' tags (here our expansion's) for the receiving player");

      manager.stop();
      check(MiniPlaceholders.expansionByName("velocityconduit") == null || !MiniPlaceholders.expansionByName("velocityconduit").registered(),
         "stopping withdraws the expansion");
      check(plain(MessageFormatParser.deserialize("<velocityconduit_player_name> is here", alex)).equals("<velocityconduit_player_name> is here"),
         "and their tags are no longer resolved");

      IntegrationManager off = new IntegrationManager(context(true), List.of(new MiniPlaceholdersIntegration()),
         () -> IntegrationSettings.disabling(Set.of("miniplaceholders")), System::currentTimeMillis);
      off.discover();
      off.start(new Integration.Services((p, m, s) -> {
      }));
      check(off.report("miniplaceholders").orElseThrow().state() == IntegrationState.DISABLED && MiniPlaceholders.expansionByName("velocityconduit") == null,
         "integrations.miniplaceholders: off: DISABLED, nothing registered");
      check(IntegrationManager.CONFIGURABLE_IDS.contains("miniplaceholders"), "config.yaml accepts integrations.miniplaceholders");

      System.out.println("M33dCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
