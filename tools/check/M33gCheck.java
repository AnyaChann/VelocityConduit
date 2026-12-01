import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.LibertyBansIntegration;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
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
import java.util.TreeMap;
import java.util.UUID;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * M33g: LibertyBans' punish and pardon events, read by reflection through its Omnibus event bus. A fake LibertyBans with
 * the real class and method names (as read from LibertyBans 1.1.4) is compiled into its own class loader. No proxy.
 */
public final class M33gCheck {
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

   private static final ClassLoader LOADER = M33gCheck.class.getClassLoader();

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
         throw new IllegalStateException("the fake LibertyBans does not compile");
      }
      return new URLClassLoader(new URL[] {out.toUri().toURL()}, LOADER);
   }

   private static Map<String, String> libertyBans() {
      Map<String, String> files = new LinkedHashMap<>();
      files.put("space/arim/omnibus/events/Event.java", "package space.arim.omnibus.events;\npublic interface Event {}\n");
      files.put("space/arim/omnibus/events/AsyncEvent.java", "package space.arim.omnibus.events;\npublic interface AsyncEvent extends Event {}\n");
      files.put("space/arim/omnibus/events/EventConsumer.java", "package space.arim.omnibus.events;\npublic interface EventConsumer<E extends Event> { void accept(E event); }\n");
      files.put("space/arim/omnibus/events/RegisteredListener.java", "package space.arim.omnibus.events;\npublic interface RegisteredListener {}\n");
      files.put("space/arim/omnibus/events/ListenerPriorities.java", """
         package space.arim.omnibus.events;
         public final class ListenerPriorities { public static final byte NORMAL = (byte)0; private ListenerPriorities() {} }
         """);
      files.put("space/arim/omnibus/events/EventBus.java", """
         package space.arim.omnibus.events;
         public interface EventBus {
           <E extends Event> RegisteredListener registerListener(Class<E> type, byte priority, EventConsumer<? super E> consumer);
           void unregisterListener(RegisteredListener listener);
         }
         """);
      files.put("space/arim/omnibus/Omnibus.java", "package space.arim.omnibus;\npublic interface Omnibus { space.arim.omnibus.events.EventBus getEventBus(); }\n");
      files.put("space/arim/omnibus/OmnibusProvider.java", """
         package space.arim.omnibus;
         public final class OmnibusProvider {
           public static Omnibus getOmnibus() { return space.arim.libertybans.env.velocity.plugin.VelocityPlugin.OMNIBUS; }
         }
         """);
      files.put("space/arim/libertybans/api/PunishmentType.java", "package space.arim.libertybans.api;\npublic enum PunishmentType { BAN, MUTE, WARN, KICK }\n");
      files.put("space/arim/libertybans/api/Victim.java", "package space.arim.libertybans.api;\npublic abstract class Victim {}\n");
      files.put("space/arim/libertybans/api/PlayerVictim.java", """
         package space.arim.libertybans.api;
         public final class PlayerVictim extends Victim {
           private final java.util.UUID id; public PlayerVictim(java.util.UUID id) { this.id = id; }
           public java.util.UUID getUUID() { return id; }
         }
         """);
      files.put("space/arim/libertybans/api/Operator.java", "package space.arim.libertybans.api;\npublic abstract class Operator {}\n");
      files.put("space/arim/libertybans/api/ConsoleOperator.java", "package space.arim.libertybans.api;\npublic final class ConsoleOperator extends Operator {}\n");
      files.put("space/arim/libertybans/api/PlayerOperator.java", """
         package space.arim.libertybans.api;
         public final class PlayerOperator extends Operator {
           private final java.util.UUID id; public PlayerOperator(java.util.UUID id) { this.id = id; }
           public java.util.UUID getUUID() { return id; }
         }
         """);
      files.put("space/arim/libertybans/api/punish/Punishment.java", """
         package space.arim.libertybans.api.punish;
         public interface Punishment {
           space.arim.libertybans.api.PunishmentType getType();
           space.arim.libertybans.api.Victim getVictim();
           space.arim.libertybans.api.Operator getOperator();
           String getReason();
           java.time.Instant getStartDate();
           java.time.Instant getEndDate();
           default boolean isPermanent() { return getEndDate().equals(java.time.Instant.MAX); }
         }
         """);
      files.put("space/arim/libertybans/api/event/PostPunishEvent.java", """
         package space.arim.libertybans.api.event;
         public interface PostPunishEvent extends space.arim.omnibus.events.AsyncEvent {
           space.arim.libertybans.api.punish.Punishment getPunishment();
           default java.util.Optional<String> getTarget() { return java.util.Optional.empty(); }
         }
         """);
      files.put("space/arim/libertybans/api/event/PostPardonEvent.java", """
         package space.arim.libertybans.api.event;
         public interface PostPardonEvent extends space.arim.omnibus.events.AsyncEvent {
           space.arim.libertybans.api.Operator getOperator();
           space.arim.libertybans.api.punish.Punishment getPunishment();
           default java.util.Optional<String> getTarget() { return java.util.Optional.empty(); }
         }
         """);
      // the plugin, with a minimal bus that remembers its listeners and can fire an event at them
      files.put("space/arim/libertybans/env/velocity/plugin/VelocityPlugin.java", """
         package space.arim.libertybans.env.velocity.plugin;
         import java.util.*;
         import space.arim.omnibus.events.*;
         import space.arim.libertybans.api.*;
         import space.arim.libertybans.api.punish.Punishment;
         import space.arim.libertybans.api.event.*;
         public class VelocityPlugin {
           public static final List<Object[]> LISTENERS = new ArrayList<>();
           public static int removed;
           public static final space.arim.omnibus.Omnibus OMNIBUS = () -> new EventBus() {
             public <E extends Event> RegisteredListener registerListener(Class<E> type, byte priority, EventConsumer<? super E> consumer) {
               RegisteredListener handle = new RegisteredListener() {};
               LISTENERS.add(new Object[] {type, consumer, handle});
               return handle;
             }
             public void unregisterListener(RegisteredListener listener) { removed++; LISTENERS.removeIf(l -> l[2] == listener); }
           };
           @SuppressWarnings({"unchecked", "rawtypes"})
           static void fire(Object event) {
             for (Object[] l : new ArrayList<>(LISTENERS)) if (((Class<?>)l[0]).isInstance(event)) ((EventConsumer)l[1]).accept((Event)event);
           }
           static Punishment punishment(PunishmentType type, UUID victim, Operator by, String reason, java.time.Instant end) {
             java.time.Instant start = java.time.Instant.parse("2026-12-01T10:00:00Z");
             return new Punishment() {
               public PunishmentType getType() { return type; }
               public Victim getVictim() { return new PlayerVictim(victim); }
               public Operator getOperator() { return by; }
               public String getReason() { return reason; }
               public java.time.Instant getStartDate() { return start; }
               public java.time.Instant getEndDate() { return end; }
             };
           }
           public static void punish(String type, UUID victim, UUID by, String reason, long seconds, String typed) {
             Punishment p = punishment(PunishmentType.valueOf(type), victim, by == null ? new ConsoleOperator() : new PlayerOperator(by), reason,
               seconds < 0 ? java.time.Instant.MAX : java.time.Instant.parse("2026-12-01T10:00:00Z").plusSeconds(seconds));
             fire(new PostPunishEvent() {
               public Punishment getPunishment() { return p; }
               public Optional<String> getTarget() { return Optional.ofNullable(typed); }
             });
           }
           public static void pardon(String type, UUID victim, UUID by, UUID pardoner) {
             Punishment p = punishment(PunishmentType.valueOf(type), victim, new PlayerOperator(by), "spam", java.time.Instant.MAX);
             fire(new PostPardonEvent() {
               public Operator getOperator() { return new PlayerOperator(pardoner); }
               public Punishment getPunishment() { return p; }
               public Optional<String> getTarget() { return Optional.of("Steve"); }
             });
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

   private static Integration.Context context(Object libertyBans, Map<UUID, Player> online) {
      PluginDescription description = fake(PluginDescription.class, Map.of("getId", "libertybans", "getVersion", Optional.of("1.1.4")));
      PluginContainer container = fake(PluginContainer.class, Map.of("getDescription", description, "getInstance", Optional.ofNullable(libertyBans)));
      PluginManager plugins = (PluginManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {PluginManager.class},
         (p, m, a) -> m.getName().equals("getPlugin") ? (libertyBans != null && "libertybans".equals(a[0]) ? Optional.of(container) : Optional.empty()) : null);
      ProxyServer proxy = (ProxyServer)Proxy.newProxyInstance(LOADER, new Class<?>[] {ProxyServer.class}, (p, m, a) -> switch (m.getName()) {
         case "getPluginManager" -> plugins;
         case "getEventManager" -> fake(EventManager.class, Map.of());
         case "getPlayer" -> a[0] instanceof UUID id ? Optional.ofNullable(online.get(id)) : Optional.empty();
         default -> null;
      });
      return new Integration.Context(new Object(), proxy, null);
   }

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m33g");
      ClassLoader loader = compile(dir.resolve("libertybans"), libertyBans());
      Class<?> plugin = loader.loadClass("space.arim.libertybans.env.velocity.plugin.VelocityPlugin");
      Object libertyBans = plugin.getConstructor().newInstance();
      UUID steve = UUID.randomUUID();
      UUID moderator = UUID.randomUUID();
      UUID admin = UUID.randomUUID();
      Map<UUID, Player> online = Map.of(moderator, fake(Player.class, Map.of("getUsername", "Mod_Anna")), admin, fake(Player.class, Map.of("getUsername", "Admin_Bo")));

      section("binding");
      IntegrationManager absent = new IntegrationManager(context(null, online), List.of(new LibertyBansIntegration()), Set.of());
      absent.discover();
      check(absent.report("libertybans").orElseThrow().state() == IntegrationState.ABSENT, "LibertyBans missing: ABSENT");
      IntegrationManager wrong = new IntegrationManager(context(new Object(), online), List.of(new LibertyBansIntegration()), Set.of());
      wrong.discover();
      check(wrong.report("libertybans").orElseThrow().state() == IntegrationState.INCOMPATIBLE, "a LibertyBans without that API: INCOMPATIBLE");

      IntegrationManager manager = new IntegrationManager(context(libertyBans, online), List.of(new LibertyBansIntegration()), Set.of());
      manager.discover();
      check(manager.isActive("libertybans"), "LibertyBans with its Omnibus API: ACTIVE");
      List<String> heard = new ArrayList<>();
      manager.start(new Integration.Services((p, m, s) -> {
      }, new Integration.Events() {
         public void player(TriggerType type, Player player, Map<String, String> values) {
         }

         public void proxy(TriggerType type, Map<String, String> values) {
            heard.add(type.id + " " + new TreeMap<>(values));
         }
      }));
      List<?> listeners = (List<?>)plugin.getField("LISTENERS").get(null);
      check(listeners.size() == 2, "start registers two Omnibus listeners (punish, pardon)");

      section("its events");
      java.lang.reflect.Method punish = plugin.getMethod("punish", String.class, UUID.class, UUID.class, String.class, long.class, String.class);
      punish.invoke(null, "BAN", steve, moderator, "hacking", -1L, "Steve");
      check(heard.equals(List.of("libertybans_punished {punish_duration=permanent, punish_operator=Mod_Anna, punish_reason=hacking, punish_type=ban, punished_name=Steve}")),
         "a permanent ban of an offline player: type, reason, operator (online, by name), permanent, the name as typed " + heard);
      heard.clear();
      punish.invoke(null, "MUTE", steve, null, "spam", 2 * 3600L + 30 * 60L, null);
      check(heard.equals(List.of("libertybans_punished {punish_duration=2h 30m, punish_operator=console, punish_reason=spam, punish_type=mute, punished_name=" + steve + "}")),
         "a 2h30 mute from the console: duration 2h 30m, operator console, the victim's UUID when no name is known " + heard);
      heard.clear();
      plugin.getMethod("pardon", String.class, UUID.class, UUID.class, UUID.class).invoke(null, "BAN", steve, moderator, admin);
      check(heard.size() == 1 && heard.get(0).startsWith("libertybans_pardoned ") && heard.get(0).contains("punish_operator=Admin_Bo") && heard.get(0).contains("punish_type=ban")
         && heard.get(0).contains("punished_name=Steve"), "a pardon: libertybans_pardoned, %punish_operator% is who lifted it, the name as typed " + heard);
      heard.clear();

      section("stopping and switching off");
      manager.stop();
      check(listeners.isEmpty() && (int)plugin.getField("removed").get(null) == 2, "stopping unregisters both listeners from Omnibus");
      punish.invoke(null, "WARN", steve, moderator, "x", 60L, "Steve");
      check(heard.isEmpty(), "nothing is heard after that");
      IntegrationManager off = new IntegrationManager(context(libertyBans, online), List.of(new LibertyBansIntegration()),
         () -> IntegrationSettings.disabling(Set.of("libertybans")), System::currentTimeMillis);
      off.discover();
      off.start(new Integration.Services((p, m, s) -> {
      }));
      check(off.report("libertybans").orElseThrow().state() == IntegrationState.DISABLED && listeners.isEmpty(), "integrations.libertybans: off: nothing registered");

      section("the vocabulary");
      RegistrySet full = RegistrySet.builtIns().build();
      TriggerEventRegistry.Event punished = full.events().find("libertybans_punished");
      check(punished != null && punished.context() == TriggerEventRegistry.ExecutionContext.PROXY && "libertybans".equals(punished.requires())
         && punished.provides().equals(List.of("punish_type", "punish_reason", "punish_operator", "punish_duration", "punished_name"))
         && full.events().find("libertybans_pardoned") != null, "two proxy events needing LibertyBans, with their five values");
      check(IntegrationManager.CONFIGURABLE_IDS.contains("libertybans"), "config.yaml accepts integrations.libertybans");
      Map<String, String> values = Map.of("punish_reason", "spam and more", "punished_name", "Steve", "punish_type", "ban");
      com.bachcter.velocityconduit.actions.ExecutionContext run = new com.bachcter.velocityconduit.actions.ExecutionContext(null, values::get);
      check("%punish_reason%".equals(run.fillConsole("note %punished_name% %punish_reason% now", com.bachcter.velocityconduit.actions.ActionSlotRegistry.PROXY_TRIGGER_VARIABLES).refused())
         && run.fillConsole("note %punished_name% %punish_type%", com.bachcter.velocityconduit.actions.ActionSlotRegistry.PROXY_TRIGGER_VARIABLES).refused() == null,
         "a reason with spaces may not add arguments to a console line (staff typed it); the type may");

      System.out.println("M33gCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
