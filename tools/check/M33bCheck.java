import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.LuckPermsIntegration;
import com.bachcter.velocityconduit.integration.PluginApiIntegration;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedDataManager;
import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.cacheddata.CachedPermissionData;
import net.luckperms.api.event.EventBus;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.node.NodeAddEvent;
import net.luckperms.api.event.node.NodeClearEvent;
import net.luckperms.api.event.node.NodeMutateEvent;
import net.luckperms.api.event.node.NodeRemoveEvent;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.util.Tristate;

/**
 * M33b: the LuckPerms integration with its real hook against a fake LuckPerms (the API's own interfaces, faked with
 * java.lang.reflect.Proxy and registered through LuckPermsProvider as LuckPerms does). No proxy.
 */
public final class M33bCheck {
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

   private static final ClassLoader LOADER = M33bCheck.class.getClassLoader();

   @SuppressWarnings("unchecked")
   private static <T> T fake(Class<T> type, Map<String, Object> answers) {
      InvocationHandler handler = (proxy, method, args) -> {
         String name = method.getName();
         if (answers.containsKey(name)) {
            Object answer = answers.get(name);
            return answer instanceof Answer a ? a.answer(args) : answer;
         }

         return switch (name) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> type.getSimpleName();
            default -> method.getReturnType() == boolean.class ? Boolean.FALSE : null;
         };
      };
      return (T)Proxy.newProxyInstance(LOADER, new Class<?>[] {type}, handler);
   }

   @FunctionalInterface
   private interface Answer {
      Object answer(Object[] args) throws Exception;
   }

   // ------------------------------------------------------------ a fake LuckPerms

   private static final Map<UUID, User> USERS = new HashMap<>();
   private static final Map<Class<?>, List<Consumer<Object>>> SUBSCRIBERS = new HashMap<>();
   private static final List<String> CLOSED = new ArrayList<>();
   private static RuntimeException userManagerThrows;

   private static User user(UUID id, String primary, String prefix, Map<String, String> meta, Set<String> permissions) {
      CachedMetaData metaData = fake(CachedMetaData.class, Map.of(
         "getPrefix", prefix == null ? (Answer)args -> null : prefix,
         "getSuffix", "&7 the great",
         "getMetaValue", (Answer)args -> meta.get((String)args[0])));
      CachedPermissionData permissionData = fake(CachedPermissionData.class, Map.of(
         "checkPermission", (Answer)args -> permissions.contains((String)args[0]) ? Tristate.TRUE : Tristate.UNDEFINED));
      CachedDataManager cached = fake(CachedDataManager.class, Map.of("getMetaData", metaData, "getPermissionData", permissionData));
      return fake(User.class, Map.of("getUniqueId", id, "getPrimaryGroup", primary, "getCachedData", cached));
   }

   private static LuckPerms luckPerms() {
      UserManager users = fake(UserManager.class, Map.of("getUser", (Answer)args -> {
         if (userManagerThrows != null) {
            throw userManagerThrows;
         }
         return args[0] instanceof UUID id ? USERS.get(id) : null;
      }));
      EventBus bus = fake(EventBus.class, Map.of("subscribe", (Answer)args -> {
         Class<?> type = (Class<?>)args[args.length - 2];
         @SuppressWarnings("unchecked")
         Consumer<Object> consumer = (Consumer<Object>)args[args.length - 1];
         SUBSCRIBERS.computeIfAbsent(type, key -> new ArrayList<>()).add(consumer);
         return fake(EventSubscription.class, Map.of("close", (Answer)a -> {
            CLOSED.add(type.getSimpleName());
            return null;
         }));
      }));
      return fake(LuckPerms.class, Map.of("getUserManager", users, "getEventBus", bus));
   }

   private static InheritanceNode parent(String group, boolean value) {
      return fake(InheritanceNode.class, Map.of("getGroupName", group, "getValue", value));
   }

   private static Node other() {
      return fake(Node.class, Map.of("getKey", "some.permission", "getValue", true));
   }

   private static <T extends NodeMutateEvent> T change(Class<T> type, Object target, boolean user, Set<Node> before, Set<Node> after) {
      return fake(type, Map.of("isUser", user, "getTarget", target, "getDataBefore", before, "getDataAfter", after));
   }

   private static void publish(Class<?> type, Object event) {
      SUBSCRIBERS.getOrDefault(type, List.of()).forEach(consumer -> consumer.accept(event));
   }

   private static void register(LuckPerms api) throws Exception {
      Method register = LuckPermsProvider.class.getDeclaredMethod(api == null ? "unregister" : "register", api == null ? new Class<?>[0] : new Class<?>[] {LuckPerms.class});
      register.setAccessible(true);
      register.invoke(null, api == null ? new Object[0] : new Object[] {api});
   }

   // ------------------------------------------------------------ a fake proxy

   private static final Map<UUID, Player> ONLINE = new HashMap<>();

   private static Player player(String name, UUID id) {
      return fake(Player.class, Map.of("getUsername", name, "getUniqueId", id));
   }

   private static Integration.Context context(boolean installed) {
      PluginDescription description = fake(PluginDescription.class, Map.of("getVersion", Optional.of("5.5.17")));
      PluginContainer container = fake(PluginContainer.class, Map.of("getDescription", description, "getInstance", Optional.of(new Object())));
      PluginManager plugins = fake(PluginManager.class, Map.of("getPlugin", (Answer)args -> installed && "luckperms".equals(args[0]) ? Optional.of(container) : Optional.empty()));
      EventManager events = fake(EventManager.class, Map.of());
      ProxyServer proxy = fake(ProxyServer.class, Map.of("getPluginManager", plugins, "getEventManager", events,
         "getPlayer", (Answer)args -> args[0] instanceof UUID id ? Optional.ofNullable(ONLINE.get(id)) : Optional.empty()));
      return new Integration.Context(new Object(), proxy, null);
   }

   private static RegistrySet registries(IntegrationManager manager) {
      RegistrySet.Builder builder = RegistrySet.coreBuilder();
      manager.contribute(builder);
      return builder.build();
   }

   private static boolean met(RegistrySet registries, String condition, Object value, UUID player) {
      ConditionRegistry.Leaf leaf = registries.conditions().find(ConditionRegistry.Scope.PLAYER, condition);
      Problems problems = new Problems();
      Condition parsed = leaf.player().parse(value, "test", problems);
      return parsed != null && parsed.test(new ConditionContext("Alex", "lobby", null, false, node -> false, "", player));
   }

   public static void main(String[] args) throws Exception {
      UUID alexId = UUID.randomUUID();
      UUID bobId = UUID.randomUUID();
      UUID offlineId = UUID.randomUUID();
      Player alex = player("Alex", alexId);
      Player bob = player("Bob", bobId);
      ONLINE.put(alexId, alex);
      ONLINE.put(bobId, bob);
      USERS.put(alexId, user(alexId, "vip", "&6[VIP] <bold>Gold</bold>&r", Map.of("rank-color", "&agreen"),
         Set.of("group.vip", "group.default", "network.fly")));
      USERS.put(bobId, user(bobId, "default", null, Map.of(), Set.of("group.default")));

      section("the class that is loaded without LuckPerms never names it");
      byte[] integrationClass;
      try (var in = LOADER.getResourceAsStream("com/bachcter/velocityconduit/integration/LuckPermsIntegration.class")) {
         integrationClass = in.readAllBytes();
      }
      check(!new String(integrationClass, StandardCharsets.ISO_8859_1).contains("net/luckperms"),
         "LuckPermsIntegration has no reference to net.luckperms (only LuckPermsHook does)");

      section("not installed, or not ready");
      IntegrationManager absent = new IntegrationManager(context(false), List.of(new LuckPermsIntegration()), Set.of());
      absent.discover();
      check(absent.report("luckperms").orElseThrow().state() == IntegrationState.ABSENT
         && absent.report("luckperms").orElseThrow().reason().equals(Messages.server("log.integration.plugin.notInstalled")), "LuckPerms missing: ABSENT, saying so");
      RegistrySet without = registries(absent);
      check(com.bachcter.velocityconduit.integration.IntegrationView.describe(absent.report("luckperms").orElseThrow(), without, List.of()).get("text").equals(Map.of("key", "log.integration.plugin.notInstalled", "params", Map.of())),
         "the web gets the key of it, so that each reader sees it in their own language");
      check(without.events().find("luckperms_group_added") != null && without.conditions().find(ConditionRegistry.Scope.PLAYER, "luckperms_group") != null
         && without.placeholders().isKnown("luckperms_prefix"), "its vocabulary is declared anyway, so definitions that use it stay valid");
      check(without.placeholders().find("luckperms_group").value(alex).isEmpty() && !met(without, "luckperms_group", "vip", alexId),
         "while it is missing: placeholders empty, conditions not met");
      check("luckperms".equals(without.events().find("luckperms_group_added").requires())
         && "luckperms".equals(without.conditions().find(ConditionRegistry.Scope.PLAYER, "luckperms_group").requires()), "each item says it needs LuckPerms");

      register(null);
      IntegrationManager notReady = new IntegrationManager(context(true), List.of(new LuckPermsIntegration()), Set.of());
      notReady.discover();
      check(notReady.report("luckperms").orElseThrow().state() == IntegrationState.INCOMPATIBLE
         && notReady.report("luckperms").orElseThrow().reason().equals(Messages.server("log.integration.plugin.apiNotReady"))
         && notReady.report("luckperms").orElseThrow().version().equals("5.5.17"), "installed but its API not registered yet: INCOMPATIBLE, with the version");

      section("placeholders, from LuckPerms' cache");
      register(luckPerms());
      IntegrationManager manager = new IntegrationManager(context(true), List.of(new LuckPermsIntegration()), Set.of());
      manager.discover();
      check(manager.isActive("luckperms") && manager.report("luckperms").orElseThrow().version().equals("5.5.17"), "installed and registered: ACTIVE");
      List<String> heard = new ArrayList<>();
      manager.start(new Integration.Services((p, m, s) -> {
      }, new Integration.Events() {
         public void player(TriggerType type, Player player, Map<String, String> values) {
            heard.add(type.id + "|" + player.getUsername() + "|" + values);
         }

         public void proxy(TriggerType type, Map<String, String> values) {
            heard.add(type.id + "|proxy|" + values);
         }
      }));
      RegistrySet registries = registries(manager);
      check(registries.placeholders().find("luckperms_group").value(alex).equals("vip"), "%luckperms_group% is the primary group");
      check(registries.placeholders().find("luckperms_prefix").value(alex).equals("[VIP] Gold"),
         "%luckperms_prefix% is plain text: legacy codes and MiniMessage tags removed (" + registries.placeholders().find("luckperms_prefix").value(alex) + ")");
      check(registries.placeholders().find("luckperms_suffix").value(alex).equals(" the great"), "%luckperms_suffix% likewise");
      check(registries.placeholders().find("luckperms_prefix").value(bob).isEmpty(), "no prefix: empty, not \"null\"");
      check(registries.placeholders().find("luckperms_meta").value(alex, "rank-color").equals("green")
         && registries.placeholders().find("luckperms_meta").value(alex, "nothing").isEmpty(), "%luckperms_meta:<key>% reads a meta value");
      check(registries.placeholders().find("luckperms_group").value(player("Ghost", offlineId)).isEmpty() && registries.placeholders().find("luckperms_group").value(null).isEmpty(),
         "a player LuckPerms has not loaded, or no player: empty (never a lookup)");
      check(registries.placeholders().outsideText("luckperms_prefix") && registries.placeholders().outsideText("luckperms_meta"),
         "its values count as outside text (a console line refuses one with a space)");

      section("conditions");
      check(met(registries, "luckperms_group", "vip", alexId) && met(registries, "luckperms_group", List.of("mvp", "VIP"), alexId)
         && !met(registries, "luckperms_group", "vip", bobId), "luckperms_group: a group or any of a list, through LuckPerms' group.<name>");
      check(met(registries, "luckperms_group", "default", alexId), "an inherited group counts");
      check(met(registries, "luckperms_permission", "network.fly", alexId) && !met(registries, "luckperms_permission", "network.fly", bobId),
         "luckperms_permission: as LuckPerms resolves it");
      check(!met(registries, "luckperms_group", "vip", null), "no player (a dry run without one): not met");
      Problems problems = new Problems();
      check(registries.conditions().find(ConditionRegistry.Scope.PLAYER, "luckperms_group").player().parse(Map.of("a", 1), "here", problems) == null
         && problems.errors() == 1, "a value that is not a text or a list is an error");

      section("events: a group added or removed for an online player");
      User alexUser = USERS.get(alexId);
      Set<Node> before = new LinkedHashSet<>(List.of(parent("default", true), other()));
      Set<Node> withVip = new LinkedHashSet<>(List.of(parent("default", true), parent("vip", true), other()));
      publish(NodeAddEvent.class, change(NodeAddEvent.class, alexUser, true, before, withVip));
      check(heard.equals(List.of("luckperms_group_added|Alex|{luckperms_changed_group=vip}")), "lp user Alex parent add vip: luckperms_group_added with the group " + heard);
      heard.clear();
      publish(NodeRemoveEvent.class, change(NodeRemoveEvent.class, alexUser, true, withVip, before));
      check(heard.equals(List.of("luckperms_group_removed|Alex|{luckperms_changed_group=vip}")), "parent remove: luckperms_group_removed " + heard);
      heard.clear();
      publish(NodeClearEvent.class, change(NodeClearEvent.class, alexUser, true, withVip, Set.of(parent("mvp", true))));
      check(heard.size() == 3 && heard.contains("luckperms_group_added|Alex|{luckperms_changed_group=mvp}")
         && heard.contains("luckperms_group_removed|Alex|{luckperms_changed_group=vip}") && heard.contains("luckperms_group_removed|Alex|{luckperms_changed_group=default}"),
         "parent set (a clear): one event per group that came and went " + heard);
      heard.clear();
      publish(NodeAddEvent.class, change(NodeAddEvent.class, alexUser, true, before, new LinkedHashSet<>(List.of(parent("default", true), other(), fake(Node.class, Map.of("getKey", "x", "getValue", true))))));
      check(heard.isEmpty(), "a change that is not a parent: no event");
      publish(NodeAddEvent.class, change(NodeAddEvent.class, alexUser, true, before, new LinkedHashSet<>(List.of(parent("default", true), parent("banned", false)))));
      check(heard.isEmpty(), "a negated parent (value false) is not a group the player is in");
      USERS.put(offlineId, user(offlineId, "default", null, Map.of(), Set.of()));
      publish(NodeAddEvent.class, change(NodeAddEvent.class, USERS.get(offlineId), true, before, withVip));
      check(heard.isEmpty(), "a player who is not online: no event");
      Group groupTarget = fake(Group.class, Map.of("getName", "vip"));
      publish(NodeAddEvent.class, change(NodeAddEvent.class, groupTarget, false, before, withVip));
      check(heard.isEmpty(), "a change to a group itself (not a user): no event");

      section("failures and switching off");
      userManagerThrows = new IllegalStateException("storage down");
      check(registries.placeholders().find("luckperms_group").value(alex).isEmpty() && !met(registries, "luckperms_group", "vip", alexId),
         "LuckPerms throwing: empty and not met, never thrown on");
      check(manager.report("luckperms").orElseThrow().errors() == 2, "and each failure is counted against the integration (" + manager.report("luckperms").orElseThrow().errors() + ")");
      userManagerThrows = null;
      manager.stop();
      check(CLOSED.containsAll(List.of("NodeAddEvent", "NodeRemoveEvent", "NodeClearEvent")), "stopping it closes its LuckPerms subscriptions " + CLOSED);

      IntegrationManager off = new IntegrationManager(context(true), List.of(new LuckPermsIntegration()), () -> IntegrationSettings.disabling(Set.of("luckperms")), System::currentTimeMillis);
      off.discover();
      RegistrySet offRegistries = registries(off);
      check(off.report("luckperms").orElseThrow().state() == IntegrationState.DISABLED && offRegistries.placeholders().find("luckperms_group").value(alex).isEmpty()
         && !met(offRegistries, "luckperms_group", "vip", alexId), "integrations.luckperms: off: DISABLED, placeholders empty, conditions not met");
      check(IntegrationManager.CONFIGURABLE_IDS.contains("luckperms"), "config.yaml accepts integrations.luckperms");

      section("the full vocabulary");
      RegistrySet full = RegistrySet.builtIns().build();
      check(full.events().find("luckperms_group_removed") != null && full.placeholders().isKnown("luckperms_meta")
         && full.conditions().find(ConditionRegistry.Scope.PLAYER, "luckperms_permission") != null, "RegistrySet.builtIns() (the Wiki's) includes LuckPerms");
      check(PluginApiIntegration.plain("&#ff0000Red §lbold &x&1&2&3&4&5&6hex <gradient:red:blue>tags</gradient>").equals("Red bold hex tags"),
         "plain(): hex and legacy codes and MiniMessage tags all go");

      System.out.println("M33bCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
