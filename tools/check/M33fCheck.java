import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.LoginPluginIntegration;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.event.EventHandler;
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
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * M33f: LimboAuth and AuthMeVelocity as login sources, read from their own Velocity events by reflection. Fake builds
 * with their real class and accessor names (as checked in LimboAuth 1.1.14 and AuthMeVelocity 4.3.0), each in its own
 * class loader. No proxy.
 */
public final class M33fCheck {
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

   private static final ClassLoader LOADER = M33fCheck.class.getClassLoader();

   private static ClassLoader compile(Path out, Map<String, String> files) throws Exception {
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
      return new URLClassLoader(new URL[] {out.toUri().toURL()}, LOADER);
   }

   private static Map<String, String> limboAuth(boolean broken) {
      Map<String, String> files = new LinkedHashMap<>();
      // broken: the chain still exists, but no longer ends at a Velocity Player
      files.put("net/elytrium/limboapi/api/player/LimboPlayer.java", broken ? """
         package net.elytrium.limboapi.api.player;
         public interface LimboPlayer { String getProxyPlayer(); }
         """ : """
         package net.elytrium.limboapi.api.player;
         public interface LimboPlayer { com.velocitypowered.api.proxy.Player getProxyPlayer(); }
         """);
      files.put("net/elytrium/limboauth/event/PostEvent.java", """
         package net.elytrium.limboauth.event;
         public abstract class PostEvent {
           private final net.elytrium.limboapi.api.player.LimboPlayer player;
           protected PostEvent(net.elytrium.limboapi.api.player.LimboPlayer player) { this.player = player; }
           public net.elytrium.limboapi.api.player.LimboPlayer getPlayer() { return player; }
         }
         """);
      files.put("net/elytrium/limboauth/event/PostAuthorizationEvent.java", """
         package net.elytrium.limboauth.event;
         public class PostAuthorizationEvent extends PostEvent {
           public PostAuthorizationEvent(net.elytrium.limboapi.api.player.LimboPlayer player) { super(player); }
         }
         """);
      files.put("net/elytrium/limboauth/event/PostRegisterEvent.java", """
         package net.elytrium.limboauth.event;
         public class PostRegisterEvent extends PostEvent {
           public PostRegisterEvent(net.elytrium.limboapi.api.player.LimboPlayer player) { super(player); }
         }
         """);
      files.put("net/elytrium/limboauth/LimboAuth.java", """
         package net.elytrium.limboauth;
         public class LimboAuth {
           public static boolean remembered;
           public boolean needAuth(com.velocitypowered.api.proxy.Player player) { return !remembered; }
         }
         """);
      return files;
   }

   private static Map<String, String> authMe() {
      Map<String, String> files = new LinkedHashMap<>();
      files.put("io/github/_4drian3d/authmevelocity/api/velocity/event/ProxyLoginEvent.java", """
         package io.github._4drian3d.authmevelocity.api.velocity.event;
         public record ProxyLoginEvent(com.velocitypowered.api.proxy.Player player) { }
         """);
      files.put("io/github/_4drian3d/authmevelocity/api/velocity/event/ProxyRegisterEvent.java", """
         package io.github._4drian3d.authmevelocity.api.velocity.event;
         public record ProxyRegisterEvent(com.velocitypowered.api.proxy.Player player) { }
         """);
      files.put("io/github/_4drian3d/authmevelocity/velocity/AuthMeVelocityPlugin.java",
         "package io.github._4drian3d.authmevelocity.velocity;\npublic class AuthMeVelocityPlugin {}\n");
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

   private static PluginContainer container(String id, Object instance) {
      PluginDescription description = fake(PluginDescription.class, Map.of("getId", id, "getVersion", Optional.of("1.0")));
      return fake(PluginContainer.class, Map.of("getDescription", description, "getInstance", Optional.ofNullable(instance)));
   }

   private static Integration.Context context(Map<String, PluginContainer> plugins, List<Object[]> registered) {
      EventManager events = (EventManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {EventManager.class}, (p, m, a) -> {
         if (m.getName().equals("register") && a.length == 3 && a[2] instanceof EventHandler) {
            registered.add(a);
         }
         return null;
      });
      PluginManager manager = (PluginManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {PluginManager.class},
         (p, m, a) -> m.getName().equals("getPlugin") ? Optional.ofNullable(plugins.get((String)a[0])) : null);
      ProxyServer proxy = fake(ProxyServer.class, Map.of("getPluginManager", manager, "getEventManager", events));
      return new Integration.Context(new Object(), proxy, null);
   }

   @SuppressWarnings("unchecked")
   private static void fire(List<Object[]> registered, Object event) throws Exception {
      for (Object[] registration : registered) {
         if (((Class<?>)registration[1]).isInstance(event)) {
            ((EventHandler<Object>)registration[2]).execute(event);
         }
      }
   }

   private static Integration.Services heard(List<String> into) {
      return new Integration.Services((p, m, s) -> into.add("veloauth?|" + p.getUsername()), new Integration.Events() {
         public void player(TriggerType type, Player player, Map<String, String> values) {
         }

         public void proxy(TriggerType type, Map<String, String> values) {
         }

         @Override
         public void login(TriggerType source, Player player, String method) {
            into.add(source.id + "|" + player.getUsername() + "|" + method);
         }
      });
   }

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m33f");
      Player alex = fake(Player.class, Map.of("getUsername", "Alex"));

      section("LimboAuth");
      ClassLoader limbo = compile(dir.resolve("limboauth"), limboAuth(false));
      Object limboAuth = limbo.loadClass("net.elytrium.limboauth.LimboAuth").getConstructor().newInstance();
      List<Object[]> registered = new ArrayList<>();
      IntegrationManager manager = new IntegrationManager(context(Map.of("limboauth", container("limboauth", limboAuth)), registered),
         List.of(LoginPluginIntegration.limboAuth()), Set.of());
      manager.discover();
      check(manager.isActive("limboauth"), "LimboAuth with its Post events: ACTIVE");
      List<String> got = new ArrayList<>();
      manager.start(heard(got));
      check(registered.size() == 3 && registered.stream().map(r -> ((Class<?>)r[1]).getSimpleName()).toList().equals(List.of("PostAuthorizationEvent", "PostRegisterEvent", "ServerPostConnectEvent")),
         "start listens to PostAuthorizationEvent and PostRegisterEvent (in LimboAuth's class loader), and to arrivals for LimboAuth#needAuth");
      Class<?> limboPlayer = limbo.loadClass("net.elytrium.limboapi.api.player.LimboPlayer");
      Object wrapped = Proxy.newProxyInstance(limbo, new Class<?>[] {limboPlayer}, (p, m, a) -> m.getName().equals("getProxyPlayer") ? alex : null);
      fire(registered, limbo.loadClass("net.elytrium.limboauth.event.PostAuthorizationEvent").getConstructor(limboPlayer).newInstance(wrapped));
      fire(registered, limbo.loadClass("net.elytrium.limboauth.event.PostRegisterEvent").getConstructor(limboPlayer).newInstance(wrapped));
      check(got.equals(List.of("limboauth_auth_success|Alex|login", "limboauth_auth_success|Alex|register")),
         "a login and a registration reach limboauth_auth_success, through LimboPlayer.getProxyPlayer(), with login and register " + got);
      Object nobody = Proxy.newProxyInstance(limbo, new Class<?>[] {limboPlayer}, (p, m, a) -> null);
      got.clear();
      fire(registered, limbo.loadClass("net.elytrium.limboauth.event.PostAuthorizationEvent").getConstructor(limboPlayer).newInstance(nobody));
      check(got.isEmpty() && manager.report("limboauth").orElseThrow().errors() == 0, "an event without a player: nothing, and no error");
      Player bob = fake(Player.class, Map.of("getUsername", "Bob"));
      Player notch = fake(Player.class, Map.of("getUsername", "Notch", "isOnlineMode", true));
      fire(registered, new com.velocitypowered.api.event.player.ServerPostConnectEvent(bob, null));
      check(got.isEmpty(), "reaching a server while LimboAuth still wants a login: nothing");
      limboAuth.getClass().getField("remembered").set(null, true);
      fire(registered, new com.velocitypowered.api.event.player.ServerPostConnectEvent(bob, null));
      fire(registered, new com.velocitypowered.api.event.player.ServerPostConnectEvent(notch, null));
      check(got.equals(List.of("limboauth_auth_success|Bob|session", "limboauth_auth_success|Notch|premium")),
         "let through without a password (needAuth false): session, or premium for an online-mode account " + got);
      limboAuth.getClass().getField("remembered").set(null, false);
      got.clear();

      ClassLoader brokenLimbo = compile(dir.resolve("limboauth-broken"), limboAuth(true));
      Object brokenInstance = brokenLimbo.loadClass("net.elytrium.limboauth.LimboAuth").getConstructor().newInstance();
      IntegrationManager broken = new IntegrationManager(context(Map.of("limboauth", container("limboauth", brokenInstance)), new ArrayList<>()),
         List.of(LoginPluginIntegration.limboAuth()), Set.of());
      broken.discover();
      check(broken.report("limboauth").orElseThrow().state() == IntegrationState.INCOMPATIBLE
         && broken.report("limboauth").orElseThrow().reason().equals(Messages.server("log.integration.login.noPlayer", "event", "PostAuthorizationEvent")),
         "a LimboAuth whose event no longer leads to a player: INCOMPATIBLE, saying which");
      IntegrationManager missing = new IntegrationManager(context(Map.of("limboauth", container("limboauth", new Object())), new ArrayList<>()),
         List.of(LoginPluginIntegration.limboAuth()), Set.of());
      missing.discover();
      check(missing.report("limboauth").orElseThrow().state() == IntegrationState.INCOMPATIBLE, "a LimboAuth without those events: INCOMPATIBLE");

      section("AuthMeVelocity");
      ClassLoader authMeLoader = compile(dir.resolve("authme"), authMe());
      Object authMe = authMeLoader.loadClass("io.github._4drian3d.authmevelocity.velocity.AuthMeVelocityPlugin").getConstructor().newInstance();
      List<Object[]> authMeRegistered = new ArrayList<>();
      IntegrationManager authMeManager = new IntegrationManager(context(Map.of("authmevelocity", container("authmevelocity", authMe)), authMeRegistered),
         List.of(LoginPluginIntegration.authMeVelocity()), Set.of());
      authMeManager.discover();
      List<String> authMeGot = new ArrayList<>();
      authMeManager.start(heard(authMeGot));
      fire(authMeRegistered, authMeLoader.loadClass("io.github._4drian3d.authmevelocity.api.velocity.event.ProxyLoginEvent").getConstructor(Player.class).newInstance(alex));
      check(authMeManager.isActive("authmevelocity") && authMeGot.equals(List.of("authmevelocity_auth_success|Alex|login")),
         "AuthMeVelocity's ProxyLoginEvent reaches authmevelocity_auth_success, through the record's player() " + authMeGot);

      section("switched off, and the vocabulary");
      List<Object[]> offRegistered = new ArrayList<>();
      IntegrationManager off = new IntegrationManager(context(Map.of("limboauth", container("limboauth", limboAuth)), offRegistered),
         List.of(LoginPluginIntegration.limboAuth()), () -> IntegrationSettings.disabling(Set.of("limboauth")), System::currentTimeMillis);
      off.discover();
      off.start(heard(new ArrayList<>()));
      check(off.report("limboauth").orElseThrow().state() == IntegrationState.DISABLED && offRegistered.isEmpty(), "integrations.limboauth: off: DISABLED, nothing listened to");
      RegistrySet full = RegistrySet.builtIns().build();
      TriggerEventRegistry.Event event = full.events().find("limboauth_auth_success");
      check(event != null && "limboauth".equals(event.requires()) && event.capabilities().contains(TriggerEventRegistry.Capability.AUTH_METHOD_VALUE)
         && full.events().find("authmevelocity_auth_success") != null, "each is a login event of its own, needing its plugin, with %auth_method%");
      check(ConditionParser.AUTH_METHODS.containsAll(List.of("login", "register")), "auth_method: login / register already known");
      java.lang.reflect.Field logins = com.bachcter.velocityconduit.triggers.TriggerManager.class.getDeclaredField("LOGIN_EVENTS");
      logins.setAccessible(true);
      @SuppressWarnings("unchecked")
      Set<TriggerType> loginEvents = (Set<TriggerType>)logins.get(null);
      check(loginEvents.containsAll(List.of(TriggerType.LIMBOAUTH_AUTH_SUCCESS, TriggerType.AUTHMEVELOCITY_AUTH_SUCCESS)),
         "TriggerManager counts them as login sources (once per visit each)");
      check(IntegrationManager.CONFIGURABLE_IDS.containsAll(List.of("limboauth", "authmevelocity")), "config.yaml accepts integrations.limboauth and authmevelocity");

      System.out.println("M33fCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
