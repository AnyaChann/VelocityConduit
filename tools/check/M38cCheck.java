import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.integration.AjQueueIntegration;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationDependencies;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.LibreLoginIntegration;
import com.bachcter.velocityconduit.integration.NuVotifierIntegration;
import com.bachcter.velocityconduit.integration.PluginApiIntegration;
import com.bachcter.velocityconduit.integration.TabIntegration;
import com.bachcter.velocityconduit.integration.VanishIntegration;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.tools.ToolProvider;

/**
 * M38c: LibreLogin, NuVotifier, ajQueue, SayanVanish and TAB, read by reflection. Fake builds with their real class and
 * method names (as checked in 0.24.0, 2.7.3, 2.9.1, 1.7.2 and 6.3.0), each in its own class loader. No proxy.
 */
public final class M38cCheck {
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

   private static final ClassLoader LOADER = M38cCheck.class.getClassLoader();
   private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
   private static final UUID AWAY = UUID.fromString("00000000-0000-0000-0000-00000000000b");

   /** Each part is one top-level public type; its package and name are read from the source. */
   private static ClassLoader compile(Path out, String... sources) throws Exception {
      List<String> args = new ArrayList<>(List.of("-proc:none", "-nowarn", "-cp", System.getProperty("java.class.path"), "-d", out.toString()));
      for (String source : sources) {
         Matcher pack = Pattern.compile("package ([\\w.]+);").matcher(source);
         Matcher name = Pattern.compile("public (?:final |abstract )?(?:class|interface|enum|record) (\\w+)").matcher(source);
         if (!pack.find() || !name.find()) {
            throw new IllegalStateException("no package or public type in: " + source);
         }
         Path path = out.resolve("src").resolve(pack.group(1).replace('.', '/')).resolve(name.group(1) + ".java");
         Files.createDirectories(path.getParent());
         Files.writeString(path, source);
         args.add(path.toString());
      }
      if (ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)) != 0) {
         throw new IllegalStateException("the fake plugin in " + out + " does not compile");
      }
      return new URLClassLoader(new URL[] {out.toUri().toURL()}, LOADER);
   }

   @SuppressWarnings("unchecked")
   private static <T> T fake(Class<T> type, Map<String, Object> answers) {
      return (T)Proxy.newProxyInstance(LOADER, new Class<?>[] {type}, (p, m, a) -> answers.containsKey(m.getName()) ? answers.get(m.getName())
         : switch (m.getName()) {
            case "equals" -> p == a[0];
            case "hashCode" -> System.identityHashCode(p);
            case "toString" -> type.getSimpleName();
            default -> m.getReturnType() == boolean.class ? Boolean.FALSE : null;
         });
   }

   private static final Player PLAYER = fake(Player.class, Map.of("getUsername", "Alex", "getUniqueId", ALEX));

   /** A proxy with one plugin, and what was registered on its event manager. */
   private static final class World {
      final List<Object[]> registered = new ArrayList<>();
      final List<String> got = new ArrayList<>();
      final Integration.Context context;

      World(String id, Object instance) {
         EventManager events = (EventManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {EventManager.class}, (p, m, a) -> {
            if (m.getName().equals("register") && a.length == 3 && a[2] instanceof EventHandler) {
               this.registered.add(a);
            }
            return null;
         });
         PluginDescription description = fake(PluginDescription.class, Map.of("getId", String.valueOf(id), "getVersion", Optional.of("1.0")));
         PluginContainer container = fake(PluginContainer.class, Map.of("getDescription", description, "getInstance", Optional.ofNullable(instance)));
         PluginManager manager = (PluginManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {PluginManager.class},
            (p, m, a) -> m.getName().equals("getPlugin") ? Optional.ofNullable(a[0].equals(id) ? container : null) : null);
         ProxyServer proxy = (ProxyServer)Proxy.newProxyInstance(LOADER, new Class<?>[] {ProxyServer.class}, (p, m, a) -> switch (m.getName()) {
            case "getPluginManager" -> manager;
            case "getEventManager" -> events;
            case "getPlayer" -> Optional.ofNullable(ALEX.equals(a[0]) ? PLAYER : null);
            default -> null;
         });
         this.context = new Integration.Context(new Object(), proxy, null);
      }

      IntegrationManager start(Integration integration, Set<String> off) {
         IntegrationManager manager = new IntegrationManager(this.context, List.of(integration), off);
         manager.discover();
         manager.start(new Integration.Services((p, m, s) -> { }, new Integration.Events() {
            @Override
            public void player(TriggerType type, Player player, Map<String, String> values) {
               World.this.got.add(type.id + "|" + player.getUsername() + (values.isEmpty() ? "" : "|" + new java.util.TreeMap<>(values)));
            }

            @Override
            public void proxy(TriggerType type, Map<String, String> values) {
               World.this.got.add(type.id + "|" + new java.util.TreeMap<>(values));
            }

            @Override
            public void login(TriggerType source, Player player, String method) {
               World.this.got.add(source.id + "|" + player.getUsername() + "|" + method);
            }
         }));
         return manager;
      }

      @SuppressWarnings("unchecked")
      void fire(Object event) throws Exception {
         for (Object[] registration : List.copyOf(this.registered)) {
            if (((Class<?>)registration[1]).isInstance(event)) {
               ((EventHandler<Object>)registration[2]).execute(event);
            }
         }
      }

      List<String> taken() {
         List<String> now = List.copyOf(this.got);
         this.got.clear();
         return now;
      }
   }

   private static IntegrationReport report(IntegrationManager manager, String id) {
      return manager.reports().stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
   }

   // ---- LibreLogin -----------------------------------------------------------------------------------------------------

   private static String[] libreLogin(boolean broken) {
      String api = "package xyz.kyngs.librelogin.api";
      return new String[] {
         api + ".event; public interface Event<P, S> {}",
         api + ".event; public class EventType<P, S, E extends Event<P, S>> {}",
         api + ".event; public class EventTypes<P, S> { public EventType<P, S, xyz.kyngs.librelogin.api.event.events.AuthenticatedEvent<P, S>> authenticated = new EventType<>(); }",
         api + ".event; public interface EventProvider<P, S> { EventTypes<P, S> getTypes(); <E extends Event<P, S>> java.util.function.Consumer<E> subscribe(EventType<P, S, E> t, java.util.function.Consumer<E> c); void unsubscribe(java.util.function.Consumer<? extends Event<P, S>> c); }",
         api + ".event.events; public interface AuthenticatedEvent<P, S> extends xyz.kyngs.librelogin.api.event.Event<P, S> { P getPlayer(); "
            + (broken ? "" : "AuthenticationReason getReason(); ") + "enum AuthenticationReason { LOGIN, REGISTER, PREMIUM, SESSION } }",
         api + "; public interface LibreLoginPlugin<P, S> { xyz.kyngs.librelogin.api.event.EventProvider<P, S> getEventProvider(); }",
         api + ".provider; public interface LibreLoginProvider<P, S> { xyz.kyngs.librelogin.api.LibreLoginPlugin<P, S> getLibreLogin(); }",
         // not public in its package, as a plugin's own classes may be: only the API's types are asked
         """
         package xyz.kyngs.librelogin.velocity;
         import java.util.function.Consumer;
         import xyz.kyngs.librelogin.api.event.*;
         public class VelocityBootstrap implements xyz.kyngs.librelogin.api.provider.LibreLoginProvider<Object, Object> {
           public final java.util.List<Consumer<?>> heard = new java.util.ArrayList<>();
           public boolean ready = true;
           public xyz.kyngs.librelogin.api.LibreLoginPlugin<Object, Object> getLibreLogin() { return ready ? () -> new Bus(heard) : null; }
         }
         class Bus implements EventProvider<Object, Object> {
           private final java.util.List<Consumer<?>> heard; Bus(java.util.List<Consumer<?>> heard) { this.heard = heard; }
           public EventTypes<Object, Object> getTypes() { return new EventTypes<>(); }
           public <E extends Event<Object, Object>> Consumer<E> subscribe(EventType<Object, Object, E> t, Consumer<E> c) { heard.add(c); return c; }
           public void unsubscribe(Consumer<? extends Event<Object, Object>> c) { heard.remove(c); }
         }
         """};
   }

   @SuppressWarnings({"unchecked", "rawtypes"})
   private static void libreLoginChecks(Path dir) throws Exception {
      section("LibreLogin");
      ClassLoader loader = compile(dir.resolve("librelogin"), libreLogin(false));
      Object plugin = loader.loadClass("xyz.kyngs.librelogin.velocity.VelocityBootstrap").getConstructor().newInstance();
      World world = new World("librelogin", plugin);
      IntegrationManager manager = world.start(new LibreLoginIntegration(), Set.of());
      List<java.util.function.Consumer> heard = (List<java.util.function.Consumer>)plugin.getClass().getField("heard").get(plugin);
      check(manager.isActive("librelogin") && heard.size() == 1, "ACTIVE, one listener on LibreLogin's own event bus");
      Class<?> event = loader.loadClass("xyz.kyngs.librelogin.api.event.events.AuthenticatedEvent");
      Object[] reasons = loader.loadClass(event.getName() + "$AuthenticationReason").getEnumConstants();
      for (Object reason : reasons) {
         heard.get(0).accept(Proxy.newProxyInstance(loader, new Class<?>[] {event}, (p, m, a) -> m.getName().equals("getPlayer") ? PLAYER : reason));
      }
      List<String> got = world.taken();
      check(got.equals(List.of("librelogin_auth_success|Alex|login", "librelogin_auth_success|Alex|register", "librelogin_auth_success|Alex|premium", "librelogin_auth_success|Alex|session")),
         "its four reasons are the methods login, register, premium and session " + got);
      heard.get(0).accept(Proxy.newProxyInstance(loader, new Class<?>[] {event}, (p, m, a) -> null));
      check(world.taken().isEmpty() && report(manager, "librelogin").errors() == 0, "an event without a player is passed over quietly");
      heard.get(0).accept(Proxy.newProxyInstance(loader, new Class<?>[] {event}, (p, m, a) -> { throw new IllegalStateException("boom"); }));
      check(report(manager, "librelogin").errors() == 1, "an event that throws is counted, and nothing is thrown back at LibreLogin");
      manager.stop();
      check(heard.isEmpty(), "stop takes the listener away");

      plugin.getClass().getField("ready").set(plugin, false);
      IntegrationManager early = new World("librelogin", plugin).start(new LibreLoginIntegration(), Set.of());
      check(report(early, "librelogin").state() == IntegrationState.INCOMPATIBLE, "LibreLogin that did not start: said, not guessed (" + report(early, "librelogin").reason() + ")");
      Object old = compile(dir.resolve("librelogin-broken"), libreLogin(true)).loadClass("xyz.kyngs.librelogin.velocity.VelocityBootstrap").getConstructor().newInstance();
      check(report(new World("librelogin", old).start(new LibreLoginIntegration(), Set.of()), "librelogin").state() == IntegrationState.INCOMPATIBLE, "without getReason: INCOMPATIBLE");
   }

   // ---- NuVotifier -----------------------------------------------------------------------------------------------------

   private static void nuVotifierChecks(Path dir) throws Exception {
      section("NuVotifier");
      ClassLoader loader = compile(dir.resolve("nuvotifier"),
         "package com.vexsoftware.votifier.model; public class Vote { private final String n, s; public Vote(String n, String s) { this.n = n; this.s = s; } public String getUsername() { return n; } public String getServiceName() { return s; } }",
         "package com.vexsoftware.votifier.velocity.event; public class VotifierEvent { private final com.vexsoftware.votifier.model.Vote v; public VotifierEvent(com.vexsoftware.votifier.model.Vote v) { this.v = v; } public com.vexsoftware.votifier.model.Vote getVote() { return v; } }",
         "package com.vexsoftware.votifier.velocity; public class VotifierPlugin {}");
      Object plugin = loader.loadClass("com.vexsoftware.votifier.velocity.VotifierPlugin").getConstructor().newInstance();
      World world = new World("nuvotifier", plugin);
      IntegrationManager manager = world.start(new NuVotifierIntegration(), Set.of());
      check(manager.isActive("nuvotifier") && world.registered.size() == 1, "ACTIVE, listening to VotifierEvent");
      Class<?> vote = loader.loadClass("com.vexsoftware.votifier.model.Vote");
      Class<?> event = loader.loadClass("com.vexsoftware.votifier.velocity.event.VotifierEvent");
      world.fire(event.getConstructor(vote).newInstance(vote.getConstructor(String.class, String.class).newInstance(" Steve ", "example-votes.org")));
      world.fire(event.getConstructor(vote).newInstance(vote.getConstructor(String.class, String.class).newInstance(null, null)));
      world.fire(event.getConstructor(vote).newInstance((Object)null));
      List<String> got = world.taken();
      check(got.equals(List.of("nuvotifier_vote|{vote_player=Steve, vote_site=example-votes.org}", "nuvotifier_vote|{vote_player=, vote_site=}")),
         "a vote runs the proxy event with the voter's name and the site; a missing name is empty, a missing vote nothing " + got);
      check(manager.isActive("nuvotifier") && report(manager, "nuvotifier").errors() == 0, "and none of them is an error");
      World off = new World("nuvotifier", plugin);
      off.start(new NuVotifierIntegration(), Set.of("nuvotifier"));
      check(off.registered.isEmpty(), "integrations.nuvotifier: off listens to nothing");
   }

   // ---- ajQueue --------------------------------------------------------------------------------------------------------

   private static void ajQueueChecks(Path dir) throws Exception {
      section("ajQueue");
      String api = "package us.ajg0702.queue.api";
      ClassLoader loader = compile(dir.resolve("ajqueue"),
         api + ".util; public interface Handle { Object getHandle(); }",
         api + ".players; public interface AdaptedPlayer extends us.ajg0702.queue.api.util.Handle {}",
         api + ".players; public interface QueuePlayer { default int getPosition() { return 3; } us.ajg0702.queue.api.queues.QueueServer getQueueServer(); AdaptedPlayer getPlayer(); }",
         api + ".queues; public interface QueueServer { String getName(); }",
         api + ".events.utils; public interface EventReceiver<E> { void execute(E event); }",
         api + ".events; public class SuccessfulSendEvent { private final us.ajg0702.queue.api.players.AdaptedPlayer p; public SuccessfulSendEvent(us.ajg0702.queue.api.players.AdaptedPlayer p) { this.p = p; } public us.ajg0702.queue.api.players.AdaptedPlayer getPlayer() { return p; } }",
         api + "; public interface PlatformMethods { us.ajg0702.queue.api.players.AdaptedPlayer getPlayer(java.util.UUID id); }",
         api + "; public interface QueueManager { us.ajg0702.queue.api.players.QueuePlayer getSingleQueuePlayer(us.ajg0702.queue.api.players.AdaptedPlayer p); }",
         """
         package us.ajg0702.queue.api;
         public abstract class AjQueueAPI {
           public static AjQueueAPI INSTANCE;
           public static AjQueueAPI getInstance() { return INSTANCE; }
           public abstract PlatformMethods getPlatformMethods();
           public abstract QueueManager getQueueManager();
           public abstract <E> void listen(Class<E> type, us.ajg0702.queue.api.events.utils.EventReceiver<E> receiver);
         }
         """,
         """
         package us.ajg0702.queue.platforms.velocity;
         import us.ajg0702.queue.api.*;
         import us.ajg0702.queue.api.players.*;
         public class VelocityQueue extends AjQueueAPI {
           public static Object player; public static java.util.UUID id; public static boolean queued, broken;
           public final java.util.List<us.ajg0702.queue.api.events.utils.EventReceiver<?>> heard = new java.util.ArrayList<>();
           public static AdaptedPlayer adapted() { return () -> player; }
           public PlatformMethods getPlatformMethods() { return asked -> asked.equals(id) ? adapted() : null; }
           public QueueManager getQueueManager() {
             if (broken) throw new IllegalStateException("boom");
             return p -> !queued ? null : new QueuePlayer() {
               public us.ajg0702.queue.api.queues.QueueServer getQueueServer() { return () -> "survival"; }
               public AdaptedPlayer getPlayer() { return p; }
             };
           }
           public <E> void listen(Class<E> type, us.ajg0702.queue.api.events.utils.EventReceiver<E> receiver) { heard.add(receiver); }
         }
         """);
      Class<?> type = loader.loadClass("us.ajg0702.queue.platforms.velocity.VelocityQueue");
      Object plugin = type.getConstructor().newInstance();
      type.getField("player").set(null, PLAYER);
      type.getField("id").set(null, ALEX);
      check(report(new World("ajqueue", plugin).start(new AjQueueIntegration(), Set.of()), "ajqueue").state() == IntegrationState.INCOMPATIBLE, "ajQueue that did not start (no API yet): said, not guessed");

      type.getField("INSTANCE").set(null, plugin);
      World world = new World("ajqueue", plugin);
      AjQueueIntegration ours = new AjQueueIntegration();
      IntegrationManager manager = world.start(ours, Set.of());
      check(manager.isActive("ajqueue"), "ACTIVE");
      check(values(ours).equals("|") && !holds(ours, "ajqueue_queued", true) && holds(ours, "ajqueue_queued", false), "in no queue: both placeholders empty, ajqueue_queued: false holds");
      type.getField("queued").set(null, true);
      check(values(ours).equals("3|survival") && holds(ours, "ajqueue_queued", true) && !holds(ours, "ajqueue_queued", false), "waiting: the place and the server, ajqueue_queued: true holds " + values(ours));
      List<?> heard = (List<?>)type.getField("heard").get(plugin);
      Class<?> adapted = loader.loadClass("us.ajg0702.queue.api.players.AdaptedPlayer");
      Object sent = loader.loadClass("us.ajg0702.queue.api.events.SuccessfulSendEvent").getConstructor(adapted).newInstance(type.getMethod("adapted").invoke(null));
      Method execute = loader.loadClass("us.ajg0702.queue.api.events.utils.EventReceiver").getMethod("execute", Object.class);
      execute.invoke(heard.get(0), sent);
      check(world.taken().equals(List.of("ajqueue_sent|Alex")), "ajQueue has sent the player: ajqueue_sent runs for them");
      type.getField("broken").set(null, true);
      check(values(ours).equals("|") && report(manager, "ajqueue").errors() == 2, "an ajQueue that throws: empty values, each counted");
   }

   private static String values(PluginApiIntegration integration) {
      return String.join("|", integration.placeholders().stream().map(entry -> entry.value(PLAYER)).toList());
   }

   /** Whether the integration's player condition holds for Alex with this value. */
   private static boolean holds(PluginApiIntegration integration, String id, Object value) {
      var leaf = integration.conditions().stream().map(PluginApiIntegration.LabelledLeaf::leaf).filter(l -> l.id().equals(id)).findFirst().orElseThrow();
      Problems problems = new Problems();
      Condition condition = leaf.player().parse(value, "here", problems);
      if (condition == null) {
         throw new IllegalStateException("refused: " + id + ": " + value);
      }
      return condition.test(new ConditionContext("Alex", "lobby", null, false, node -> false, "", ALEX));
   }

   // ---- SayanVanish ----------------------------------------------------------------------------------------------------

   private static String[] sayanVanish(boolean broken) {
      String root = "package org.sayandev.sayanvanish";
      return new String[] {
         root + ".velocity.api; public class VelocityUser { private final java.util.UUID id; public VelocityUser(java.util.UUID id) { this.id = id; } public java.util.UUID getUniqueId() { return id; } }",
         root + ".velocity.event; public class VelocityUserVanishEvent { private final org.sayandev.sayanvanish.velocity.api.VelocityUser u; public VelocityUserVanishEvent(org.sayandev.sayanvanish.velocity.api.VelocityUser u) { this.u = u; } public org.sayandev.sayanvanish.velocity.api.VelocityUser getUser() { return u; } }",
         root + ".velocity.event; public class VelocityUserUnVanishEvent { private final org.sayandev.sayanvanish.velocity.api.VelocityUser u; public VelocityUserUnVanishEvent(org.sayandev.sayanvanish.velocity.api.VelocityUser u) { this.u = u; } public org.sayandev.sayanvanish.velocity.api.VelocityUser getUser() { return u; } }",
         root + ".api; public class SayanVanishAPI { public static java.util.Set<java.util.UUID> hidden = new java.util.HashSet<>(); public static boolean down, database; "
            + (broken ? "" : "public boolean isVanished(java.util.UUID id, boolean cache) { if (!cache) database = true; if (down) throw new IllegalStateException(\"no database\"); return hidden.contains(id); } ") + "}",
         root + ".velocity.api; public class SayanVanishVelocityAPI extends org.sayandev.sayanvanish.api.SayanVanishAPI { public static org.sayandev.sayanvanish.api.SayanVanishAPI getInstance() { return new SayanVanishVelocityAPI(); } }",
         root + ".velocity; public class SayanVanish {}"};
   }

   private static void vanishChecks(Path dir) throws Exception {
      section("SayanVanish");
      ClassLoader loader = compile(dir.resolve("sayanvanish"), sayanVanish(false));
      Object plugin = loader.loadClass("org.sayandev.sayanvanish.velocity.SayanVanish").getConstructor().newInstance();
      World world = new World("sayanvanish", plugin);
      VanishIntegration ours = new VanishIntegration();
      IntegrationManager manager = world.start(ours, Set.of());
      check(manager.isActive("vanish"), "ACTIVE as vanish, served by sayanvanish");

      Class<?> api = loader.loadClass("org.sayandev.sayanvanish.api.SayanVanishAPI");
      @SuppressWarnings("unchecked")
      Set<UUID> hidden = (Set<UUID>)api.getField("hidden").get(null);
      check(holds(ours, "vanished", false) && !holds(ours, "vanished", true), "a visible player: vanished: false holds");
      hidden.add(ALEX);
      check(!holds(ours, "vanished", false) && holds(ours, "vanished", true), "a hidden player: vanished: true holds");
      check(!api.getField("database").getBoolean(null), "it is asked from its memory, never its database");

      Class<?> user = loader.loadClass("org.sayandev.sayanvanish.velocity.api.VelocityUser");
      Function<UUID, Object> on = id -> event(loader, "VelocityUserVanishEvent", user, id);
      Function<UUID, Object> off = id -> event(loader, "VelocityUserUnVanishEvent", user, id);
      world.fire(off.apply(ALEX));
      world.fire(off.apply(ALEX));
      check(world.taken().isEmpty(), "SayanVanish says 'not hidden' on every server change: nothing happens");
      world.fire(on.apply(ALEX));
      world.fire(on.apply(ALEX));
      world.fire(off.apply(ALEX));
      check(world.taken().equals(List.of("vanish_started|Alex", "vanish_ended|Alex")), "hidden, said twice, then shown: vanish_started and vanish_ended once each");
      world.fire(on.apply(AWAY));
      world.fire(off.apply(AWAY));
      check(world.taken().isEmpty(), "a player who is not on this proxy: nothing");
      world.fire(new DisconnectEvent(PLAYER, DisconnectEvent.LoginStatus.SUCCESSFUL_LOGIN));
      world.fire(on.apply(ALEX));
      check(world.taken().isEmpty(), "who joins hidden has not just vanished");
      world.fire(off.apply(ALEX));
      check(world.taken().equals(List.of("vanish_ended|Alex")), "and shows themselves later: vanish_ended");

      section("What vanished: false means");
      api.getField("down").set(null, true);
      check(!holds(ours, "vanished", false) && !holds(ours, "vanished", true), "a vanish plugin that cannot answer: neither holds, so nobody is given away");
      api.getField("down").set(null, false);
      VanishIntegration none = new VanishIntegration();
      new World("other", null).start(none, Set.of());
      check(holds(none, "vanished", false) && !holds(none, "vanished", true), "no vanish plugin: nobody is hidden, vanished: false holds");
      VanishIntegration switchedOff = new VanishIntegration();
      new World("sayanvanish", plugin).start(switchedOff, Set.of("vanish"));
      check(holds(switchedOff, "vanished", false), "integrations.vanish: off is the same as no vanish plugin");
      Object old = compile(dir.resolve("sayanvanish-broken"), sayanVanish(true)).loadClass("org.sayandev.sayanvanish.velocity.SayanVanish").getConstructor().newInstance();
      VanishIntegration unreadable = new VanishIntegration();
      IntegrationManager other = new World("sayanvanish", old).start(unreadable, Set.of());
      check(report(other, "vanish").state() == IntegrationState.INCOMPATIBLE && !holds(unreadable, "vanished", false) && !holds(unreadable, "vanished", true),
         "a vanish plugin that cannot be read: INCOMPATIBLE, neither holds");

      check(warnings("false", IntegrationState.ABSENT).isEmpty() && warnings("false", IntegrationState.DISABLED).isEmpty(), "vanished: false without the plugin is no problem to report");
      check(warnings("true", IntegrationState.ABSENT).size() == 1 && warnings("false", IntegrationState.INCOMPATIBLE).size() == 1 && warnings("false", IntegrationState.FAILED).size() == 1,
         "vanished: true without it is, and either one when the plugin cannot be read");
   }

   private static Object event(ClassLoader loader, String name, Class<?> user, UUID id) {
      try {
         return loader.loadClass("org.sayandev.sayanvanish.velocity.event." + name).getConstructor(user).newInstance(user.getConstructor(UUID.class).newInstance(id));
      } catch (ReflectiveOperationException e) {
         throw new IllegalStateException(e);
      }
   }

   private static List<?> warnings(String value, IntegrationState state) throws Exception {
      var document = dev.dejvokep.boostedyaml.YamlDocument.create(new java.io.ByteArrayInputStream(
         ("goodbye:\n  on: disconnect\n  conditions:\n    - vanished: " + value + "\n  actions:\n    - type: broadcast\n      message: bye\n").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      IntegrationReport report = new IntegrationReport("vanish", "Vanish", Integration.Kind.PLUGIN, state, "", "", 0L, "");
      IntegrationDependencies.warn(List.of(source(document)), RegistrySet.builtIns().build(), id -> Optional.of(report), problems);
      return problems.entries();
   }

   private static ConfigManager.Source source(dev.dejvokep.boostedyaml.YamlDocument document) {
      return new ConfigManager.Source("triggers/t.yaml", document);
   }

   // ---- TAB ------------------------------------------------------------------------------------------------------------

   @SuppressWarnings("unchecked")
   private static void tabChecks(Path dir) throws Exception {
      section("TAB");
      String api = "package me.neznamy.tab.api";
      ClassLoader loader = compile(dir.resolve("tab"),
         api + "; public interface TabPlayer { Object getPlayer(); }",
         api + ".event; public interface TabEvent {}",
         api + ".event.plugin; public interface TabLoadEvent extends me.neznamy.tab.api.event.TabEvent {}",
         api + ".event; public interface EventHandler<E> { void handle(E event); }",
         api + ".event; public interface EventBus { <E extends TabEvent> void register(Class<E> type, EventHandler<E> handler); <E extends TabEvent> void unregister(EventHandler<E> handler); }",
         api + ".placeholder; public interface PlaceholderManager { void registerPlayerPlaceholder(java.util.regex.Pattern p, int refresh, java.util.function.Function<java.util.regex.Matcher, java.util.function.Function<me.neznamy.tab.api.TabPlayer, String>> f); }",
         """
         package me.neznamy.tab.api;
         public class TabAPI {
           public static TabAPI instance;
           public final java.util.Map<java.util.regex.Pattern, java.util.function.Function<java.util.regex.Matcher, java.util.function.Function<TabPlayer, String>>> placeholders = new java.util.HashMap<>();
           public final java.util.List<me.neznamy.tab.api.event.EventHandler<?>> heard = new java.util.ArrayList<>();
           public int refresh;
           public static TabAPI getInstance() { if (instance == null) throw new IllegalStateException("not loaded"); return instance; }
           public me.neznamy.tab.api.placeholder.PlaceholderManager getPlaceholderManager() { return (p, r, f) -> { refresh = r; placeholders.put(p, f); }; }
           public me.neznamy.tab.api.event.EventBus getEventBus() { return new me.neznamy.tab.api.event.EventBus() {
             public <E extends me.neznamy.tab.api.event.TabEvent> void register(Class<E> type, me.neznamy.tab.api.event.EventHandler<E> h) { heard.add(h); }
             public <E extends me.neznamy.tab.api.event.TabEvent> void unregister(me.neznamy.tab.api.event.EventHandler<E> h) { heard.remove(h); } }; }
         }
         """,
         "package me.neznamy.tab.platforms.velocity; public class VelocityTAB {}");
      Object plugin = loader.loadClass("me.neznamy.tab.platforms.velocity.VelocityTAB").getConstructor().newInstance();
      check(report(new World("tab", plugin).start(new TabIntegration(), Set.of()), "tab").state() == IntegrationState.INCOMPATIBLE, "TAB that has not loaded: said, not guessed");

      Class<?> type = loader.loadClass("me.neznamy.tab.api.TabAPI");
      Object tab = type.getConstructor().newInstance();
      type.getField("instance").set(null, tab);
      World world = new World("tab", plugin);
      IntegrationManager manager = world.start(new TabIntegration(), Set.of());
      Map<Pattern, Function<Matcher, Function<Object, String>>> placeholders = (Map<Pattern, Function<Matcher, Function<Object, String>>>)type.getField("placeholders").get(tab);
      check(manager.isActive("tab") && placeholders.size() == 1 && type.getField("refresh").getInt(tab) % 50 == 0, "ACTIVE, one pattern offered to TAB, refreshed at a rate TAB accepts (a multiple of 50 ms)");
      Object viewer = Proxy.newProxyInstance(loader, new Class<?>[] {loader.loadClass("me.neznamy.tab.api.TabPlayer")}, (p, m, a) -> PLAYER);
      Map<String, String> shown = new HashMap<>();
      for (String token : List.of("%velocityconduit_player_name%", "%velocityconduit_nothing_like_it%", "%velocityconduit_player_name:x%")) {
         Map.Entry<Pattern, Function<Matcher, Function<Object, String>>> only = placeholders.entrySet().iterator().next();
         Matcher matcher = only.getKey().matcher(token);
         shown.put(token, matcher.matches() ? only.getValue().apply(matcher).apply(viewer) : "no match");
      }
      check(shown.get("%velocityconduit_player_name%").equals("Alex"), "%velocityconduit_player_name% inside TAB is the player's name " + shown);
      check(shown.get("%velocityconduit_nothing_like_it%").isEmpty() && shown.get("%velocityconduit_player_name:x%").isEmpty(), "a name this plugin does not have, or an argument it does not take: empty");
      check(placeholders.keySet().stream().noneMatch(p -> p.matcher("%player_name%").matches() || p.matcher("%ping%").matches()), "TAB's own names are left alone");

      List<?> heard = (List<?>)type.getField("heard").get(tab);
      placeholders.clear();
      loader.loadClass("me.neznamy.tab.api.event.EventHandler").getMethod("handle", Object.class).invoke(heard.get(0), (Object)null);
      check(placeholders.size() == 1, "after /tab reload, which forgets them, they are offered again");
      manager.stop();
      check(heard.isEmpty(), "stop takes the listener away");

      Method text = TabIntegration.class.getDeclaredMethod("text", String.class);
      text.setAccessible(true);
      Map<String, String> values = new LinkedHashMap<>();
      for (String value : List.of("&cRed §lbold", "<<red>red>x", "%ping% %player_name%", "50%", "plain")) {
         values.put(value, (String)text.invoke(null, value));
      }
      check(List.copyOf(values.values()).equals(List.of("Red bold", "x", "ping player_name", "50%", "plain")),
         "a value stays text in TAB: no colours, no tags left behind, no other placeholder " + values);
   }

   // ---- the vocabulary -------------------------------------------------------------------------------------------------

   private static void vocabulary() {
      section("Without any of the plugins");
      RegistrySet all = RegistrySet.builtIns().build();
      List<String> events = List.of("librelogin_auth_success", "nuvotifier_vote", "ajqueue_sent", "vanish_started", "vanish_ended");
      check(events.stream().allMatch(id -> all.events().all().stream().anyMatch(e -> e.id().equals(id) && !e.requires().isEmpty())), "the five events exist, each marked as needing its plugin");
      check(IntegrationManager.configurableIds().containsAll(List.of("librelogin", "nuvotifier", "ajqueue", "vanish", "tab")), "each has its integrations.<id> switch");
      check(all.conditions().leaves(ConditionRegistry.Scope.PLAYER).stream().map(l -> l.id()).toList().containsAll(List.of("ajqueue_queued", "vanished")),
         "and so do the two conditions");
   }

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m38c");
      Messages.server("log.integration.plugin.notInstalled");
      libreLoginChecks(dir);
      nuVotifierChecks(dir);
      ajQueueChecks(dir);
      vanishChecks(dir);
      tabChecks(dir);
      vocabulary();
      System.out.println("M38cCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }
}
