import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.integration.BedrockIntegration;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * M33c: Bedrock players from Floodgate or Geyser. Fake builds of both, with their real class and method names (their
 * APIs are only published as snapshots, so the integration reads them by reflection), each compiled into its own
 * class loader as a plugin's would be. No proxy.
 */
public final class M33cCheck {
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

   private static final ClassLoader LOADER = M33cCheck.class.getClassLoader();

   /** Compiles the files into their own class loader and returns an instance of the given class (the plugin). */
   private static Object plugin(Path out, String main, Map<String, String> files) throws Exception {
      Path src = out.resolve("src");
      List<String> args = new ArrayList<>(List.of("-proc:none", "-nowarn", "-cp", System.getProperty("java.class.path"), "-d", out.toString()));
      for (Map.Entry<String, String> file : files.entrySet()) {
         Path path = src.resolve(file.getKey());
         Files.createDirectories(path.getParent());
         Files.writeString(path, file.getValue());
         args.add(path.toString());
      }
      JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
      if (compiler.run(null, null, null, args.toArray(String[]::new)) != 0) {
         throw new IllegalStateException("the fake plugin in " + out + " does not compile");
      }
      URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()}, LOADER);
      return loader.loadClass(main).getConstructor().newInstance();
   }

   private static final UUID BEDROCK = UUID.fromString("00000000-0000-0000-0009-01f2c3d4e5f6");
   private static final UUID LINKED = UUID.fromString("00000000-0000-0000-0009-01f2c3d4e5f7");
   private static final UUID JAVA = UUID.fromString("11111111-2222-3333-4444-555555555555");

   private static Map<String, String> floodgate(boolean ready) {
      Map<String, String> files = new LinkedHashMap<>();
      files.put("org/geysermc/floodgate/util/DeviceOs.java", """
         package org.geysermc.floodgate.util;
         public enum DeviceOs {
           GOOGLE("Android"), IOS("iOS"), UWP("Windows 10");
           private final String displayName;
           DeviceOs(String displayName) { this.displayName = displayName; }
           @Override public String toString() { return displayName; }
         }
         """);
      files.put("org/geysermc/floodgate/util/InputMode.java", """
         package org.geysermc.floodgate.util;
         public enum InputMode { UNKNOWN, KEYBOARD_MOUSE, TOUCH, CONTROLLER, VR }
         """);
      files.put("org/geysermc/floodgate/api/player/FloodgatePlayer.java", """
         package org.geysermc.floodgate.api.player;
         public interface FloodgatePlayer {
           String getUsername();
           org.geysermc.floodgate.util.DeviceOs getDeviceOs();
           org.geysermc.floodgate.util.InputMode getInputMode();
           boolean isLinked();
         }
         """);
      files.put("org/geysermc/floodgate/api/FloodgateApi.java", """
         package org.geysermc.floodgate.api;
         public interface FloodgateApi {
           static FloodgateApi getInstance() { return org.geysermc.floodgate.FakeFloodgate.instance; }
           boolean isFloodgatePlayer(java.util.UUID uuid);
           org.geysermc.floodgate.api.player.FloodgatePlayer getPlayer(java.util.UUID uuid);
         }
         """);
      // the implementation is not public, as in Floodgate: methods must be called through the API interfaces
      files.put("org/geysermc/floodgate/FakeFloodgate.java", """
         package org.geysermc.floodgate;
         import java.util.UUID;
         import org.geysermc.floodgate.api.FloodgateApi;
         import org.geysermc.floodgate.api.player.FloodgatePlayer;
         import org.geysermc.floodgate.util.DeviceOs;
         import org.geysermc.floodgate.util.InputMode;
         public class FakeFloodgate {
           public static FloodgateApi instance;
           public static String fail = "";
           public FakeFloodgate() { if (READY) instance = new Api(); }
           static final boolean READY = %s;
           static final UUID BEDROCK = UUID.fromString("00000000-0000-0000-0009-01f2c3d4e5f6");
           static final UUID LINKED = UUID.fromString("00000000-0000-0000-0009-01f2c3d4e5f7");
           static final class Player implements FloodgatePlayer {
             final String name; final DeviceOs os; final InputMode mode; final boolean linked;
             Player(String name, DeviceOs os, InputMode mode, boolean linked) { this.name = name; this.os = os; this.mode = mode; this.linked = linked; }
             public String getUsername() { return name; }
             public DeviceOs getDeviceOs() { if (!fail.isEmpty()) throw new IllegalStateException(fail); return os; }
             public InputMode getInputMode() { return mode; }
             public boolean isLinked() { return linked; }
           }
           static final class Api implements FloodgateApi {
             public boolean isFloodgatePlayer(UUID uuid) { return BEDROCK.equals(uuid) || LINKED.equals(uuid); }
             public FloodgatePlayer getPlayer(UUID uuid) {
               if (BEDROCK.equals(uuid)) return new Player("Steve Phone", DeviceOs.GOOGLE, InputMode.TOUCH, false);
               if (LINKED.equals(uuid)) return new Player("Alex Pad", DeviceOs.IOS, InputMode.CONTROLLER, true);
               return null;
             }
           }
         }
         """.formatted(ready));
      return files;
   }

   private static Map<String, String> geyser() {
      Map<String, String> files = new LinkedHashMap<>();
      files.put("org/geysermc/api/util/BedrockPlatform.java", """
         package org.geysermc.api.util;
         public enum BedrockPlatform {
           UWP("Windows 10"), XBOX("Xbox One");
           private final String displayName;
           BedrockPlatform(String displayName) { this.displayName = displayName; }
           @Override public String toString() { return displayName; }
         }
         """);
      files.put("org/geysermc/api/util/InputMode.java", """
         package org.geysermc.api.util;
         public enum InputMode { UNKNOWN, KEYBOARD_MOUSE, TOUCH, CONTROLLER, VR }
         """);
      files.put("org/geysermc/api/connection/Connection.java", """
         package org.geysermc.api.connection;
         public interface Connection {
           String bedrockUsername();
           org.geysermc.api.util.BedrockPlatform platform();
           org.geysermc.api.util.InputMode inputMode();
           boolean isLinked();
         }
         """);
      files.put("org/geysermc/api/GeyserApiBase.java", """
         package org.geysermc.api;
         public interface GeyserApiBase {
           boolean isBedrockPlayer(java.util.UUID uuid);
           org.geysermc.api.connection.Connection connectionByUuid(java.util.UUID uuid);
         }
         """);
      files.put("org/geysermc/geyser/api/GeyserApi.java", """
         package org.geysermc.geyser.api;
         public interface GeyserApi extends org.geysermc.api.GeyserApiBase {
           static GeyserApi api() { return org.geysermc.geyser.FakeGeyser.instance; }
         }
         """);
      files.put("org/geysermc/geyser/FakeGeyser.java", """
         package org.geysermc.geyser;
         import java.util.UUID;
         import org.geysermc.api.connection.Connection;
         import org.geysermc.api.util.BedrockPlatform;
         import org.geysermc.api.util.InputMode;
         public class FakeGeyser {
           public static org.geysermc.geyser.api.GeyserApi instance;
           public FakeGeyser() { instance = new Api(); }
           static final UUID BEDROCK = UUID.fromString("00000000-0000-0000-0009-01f2c3d4e5f6");
           static final class Api implements org.geysermc.geyser.api.GeyserApi {
             public boolean isBedrockPlayer(UUID uuid) { return BEDROCK.equals(uuid); }
             public Connection connectionByUuid(UUID uuid) {
               return !BEDROCK.equals(uuid) ? null : new Connection() {
                 public String bedrockUsername() { return "Console Kid"; }
                 public BedrockPlatform platform() { return BedrockPlatform.XBOX; }
                 public InputMode inputMode() { return InputMode.CONTROLLER; }
                 public boolean isLinked() { return false; }
               };
             }
           }
         }
         """);
      return files;
   }

   @SuppressWarnings("unchecked")
   private static <T> T fake(Class<T> type, Map<String, Object> answers) {
      return (T)Proxy.newProxyInstance(LOADER, new Class<?>[] {type}, (p, m, a) -> answers.containsKey(m.getName()) ? answers.get(m.getName())
         : switch (m.getName()) {
            case "equals" -> p == a[0];
            case "hashCode" -> System.identityHashCode(p);
            default -> m.getReturnType() == boolean.class ? Boolean.FALSE : null;
         });
   }

   private static PluginContainer container(String id, Object instance, String version) {
      PluginDescription description = fake(PluginDescription.class, Map.of("getId", id, "getVersion", Optional.of(version)));
      return fake(PluginContainer.class, Map.of("getDescription", description, "getInstance", Optional.ofNullable(instance)));
   }

   private static Integration.Context context(Map<String, PluginContainer> plugins) {
      PluginManager manager = (PluginManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {PluginManager.class},
         (p, m, a) -> m.getName().equals("getPlugin") ? Optional.ofNullable(plugins.get((String)a[0])) : null);
      ProxyServer proxy = fake(ProxyServer.class, Map.of("getPluginManager", manager, "getEventManager", fake(EventManager.class, Map.of())));
      return new Integration.Context(new Object(), proxy, null);
   }

   private static Player player(UUID id) {
      return fake(Player.class, Map.of("getUniqueId", id, "getUsername", "p" + id.toString().substring(0, 4)));
   }

   private static RegistrySet registries(IntegrationManager manager) {
      RegistrySet.Builder builder = RegistrySet.coreBuilder();
      manager.contribute(builder);
      return builder.build();
   }

   private static Boolean met(RegistrySet registries, String condition, Object value, UUID player) {
      Problems problems = new Problems();
      Condition parsed = registries.conditions().find(ConditionRegistry.Scope.PLAYER, condition).player().parse(value, "test", problems);
      return parsed == null ? null : parsed.test(new ConditionContext("x", "lobby", null, false, node -> false, "", player));
   }

   private static String value(RegistrySet registries, String placeholder, UUID player) {
      return registries.placeholders().find(placeholder).value(player(player));
   }

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m33c");

      section("which plugin answers");
      IntegrationManager none = new IntegrationManager(context(Map.of()), List.of(new BedrockIntegration()), Set.of());
      none.discover();
      RegistrySet without = registries(none);
      check(none.report("bedrock").orElseThrow().state() == IntegrationState.ABSENT, "neither Floodgate nor Geyser: ABSENT");
      check(without.conditions().find(ConditionRegistry.Scope.PLAYER, "bedrock") != null && without.placeholders().isKnown("bedrock_device")
         && Boolean.FALSE.equals(met(without, "bedrock", true, BEDROCK)) && Boolean.FALSE.equals(met(without, "bedrock", false, JAVA)) && value(without, "bedrock_device", BEDROCK).isEmpty(),
         "its vocabulary is declared anyway; without it nothing is met (bedrock: true or false) and placeholders are empty");

      Object floodgate = plugin(dir.resolve("floodgate"), "org.geysermc.floodgate.FakeFloodgate", floodgate(true));
      Object geyser = plugin(dir.resolve("geyser"), "org.geysermc.geyser.FakeGeyser", geyser());
      IntegrationManager both = new IntegrationManager(context(Map.of("floodgate", container("floodgate", floodgate, "2.2.5"), "geyser", container("geyser", geyser, "2.12.1"))),
         List.of(new BedrockIntegration()), Set.of());
      both.discover();
      check(both.isActive("bedrock") && both.report("bedrock").orElseThrow().version().equals("2.2.5")
         && both.report("bedrock").orElseThrow().reason().equals(Messages.server("log.integration.bedrock.through", "plugin", "Floodgate")),
         "both installed: Floodgate is used, and the report says so " + both.report("bedrock").orElseThrow());

      section("Floodgate");
      RegistrySet registries = registries(both);
      check(Boolean.TRUE.equals(met(registries, "bedrock", true, BEDROCK)) && Boolean.FALSE.equals(met(registries, "bedrock", true, JAVA))
         && Boolean.TRUE.equals(met(registries, "bedrock", false, JAVA)) && Boolean.TRUE.equals(met(registries, "bedrock", "true", LINKED)),
         "bedrock: true picks Bedrock players, bedrock: false Java players (a quoted \"true\" works too)");
      check(value(registries, "bedrock_device", BEDROCK).equals("Android") && value(registries, "bedrock_device", LINKED).equals("iOS"),
         "%bedrock_device% is Floodgate's name for the device");
      check(value(registries, "bedrock_input", BEDROCK).equals("touch") && value(registries, "bedrock_input", LINKED).equals("controller"),
         "%bedrock_input% is the input mode, lower case");
      check(value(registries, "bedrock_username", BEDROCK).equals("Steve Phone"), "%bedrock_username% is the Bedrock name");
      check(value(registries, "bedrock_device", JAVA).isEmpty() && value(registries, "bedrock_username", JAVA).isEmpty(), "a Java player: empty");
      check(Boolean.TRUE.equals(met(registries, "bedrock_linked", true, LINKED)) && Boolean.FALSE.equals(met(registries, "bedrock_linked", true, BEDROCK))
         && Boolean.TRUE.equals(met(registries, "bedrock_linked", false, BEDROCK)), "bedrock_linked reads the linked account");
      check(registries.placeholders().outsideText("bedrock_username"), "its values count as outside text");
      Problems problems = new Problems();
      check(registries.conditions().find(ConditionRegistry.Scope.PLAYER, "bedrock").player().parse("maybe", "here", problems) == null && problems.errors() == 1,
         "bedrock: maybe is an error (true or false)");
      check(Boolean.FALSE.equals(met(registries, "bedrock", true, null)), "no player (a dry run without one): not met");

      both.start(new Integration.Services((p, m, s) -> {
      }));
      floodgate.getClass().getField("fail").set(null, "boom");
      check(value(registries, "bedrock_device", BEDROCK).isEmpty() && both.report("bedrock").orElseThrow().errors() == 1,
         "Floodgate throwing: empty, and counted against the integration");
      floodgate.getClass().getField("fail").set(null, "");

      section("Geyser alone, and Floodgate not ready");
      IntegrationManager geyserOnly = new IntegrationManager(context(Map.of("geyser", container("geyser", geyser, "2.12.1"))), List.of(new BedrockIntegration()), Set.of());
      geyserOnly.discover();
      RegistrySet geyserRegistries = registries(geyserOnly);
      check(geyserOnly.isActive("bedrock") && geyserOnly.report("bedrock").orElseThrow().reason().equals(Messages.server("log.integration.bedrock.through", "plugin", "Geyser")),
         "only Geyser: it is used, and the report says so");
      check(Boolean.TRUE.equals(met(geyserRegistries, "bedrock", true, BEDROCK)) && value(geyserRegistries, "bedrock_device", BEDROCK).equals("Xbox One")
         && value(geyserRegistries, "bedrock_input", BEDROCK).equals("controller") && value(geyserRegistries, "bedrock_username", BEDROCK).equals("Console Kid"),
         "Geyser's connection gives the platform, input and name");

      Object notReady = plugin(dir.resolve("floodgate-not-ready"), "org.geysermc.floodgate.FakeFloodgate", floodgate(false));
      IntegrationManager fallback = new IntegrationManager(context(Map.of("floodgate", container("floodgate", notReady, "2.2.5"), "geyser", container("geyser", geyser, "2.12.1"))),
         List.of(new BedrockIntegration()), Set.of());
      fallback.discover();
      check(fallback.isActive("bedrock") && fallback.report("bedrock").orElseThrow().reason().contains("Geyser"),
         "Floodgate installed but not ready: Geyser is used instead");
      IntegrationManager stuck = new IntegrationManager(context(Map.of("floodgate", container("floodgate", notReady, "2.2.5"))), List.of(new BedrockIntegration()), Set.of());
      stuck.discover();
      check(stuck.report("bedrock").orElseThrow().state() == IntegrationState.INCOMPATIBLE
         && stuck.report("bedrock").orElseThrow().reason().equals(Messages.server("log.integration.plugin.apiNotReady")), "only Floodgate, not ready: INCOMPATIBLE, saying so");
      IntegrationManager wrong = new IntegrationManager(context(Map.of("floodgate", container("floodgate", new Object(), "9.9"))), List.of(new BedrockIntegration()), Set.of());
      wrong.discover();
      check(wrong.report("bedrock").orElseThrow().state() == IntegrationState.INCOMPATIBLE, "a Floodgate without that API: INCOMPATIBLE, never guessed");

      section("switched off");
      IntegrationManager off = new IntegrationManager(context(Map.of("floodgate", container("floodgate", floodgate, "2.2.5"))), List.of(new BedrockIntegration()),
         () -> IntegrationSettings.disabling(Set.of("bedrock")), System::currentTimeMillis);
      off.discover();
      RegistrySet offRegistries = registries(off);
      check(off.report("bedrock").orElseThrow().state() == IntegrationState.DISABLED && Boolean.FALSE.equals(met(offRegistries, "bedrock", true, BEDROCK))
         && value(offRegistries, "bedrock_device", BEDROCK).isEmpty(), "integrations.bedrock: off: DISABLED, nothing met, placeholders empty");
      check(IntegrationManager.CONFIGURABLE_IDS.contains("bedrock"), "config.yaml accepts integrations.bedrock");
      RegistrySet full = RegistrySet.builtIns().build();
      check(full.conditions().find(ConditionRegistry.Scope.PLAYER, "bedrock_linked") != null && full.placeholders().isKnown("bedrock_input"),
         "RegistrySet.builtIns() (the Wiki's) includes it");

      System.out.println("M33cCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
