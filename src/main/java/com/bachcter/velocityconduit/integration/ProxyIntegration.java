package com.bachcter.velocityconduit.integration;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry.Entry;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry.Scope;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Optional;

/**
 * The Velocity proxy itself, modelled like any other integration so it appears in the same list. Always present and
 * cannot be disabled. It offers read-only facts from the proxy API as placeholders (M16d.1); every value is plain text
 * and is read from data the proxy already holds in memory, so none of them blocks.
 *
 * <ul>
 *   <li>{@code %proxy_server_count%}: how many backend servers are registered</li>
 *   <li>{@code %proxy_server_online:<server>%}: players on that server ({@code Unknown} for a name the proxy does not know)</li>
 *   <li>{@code %proxy_client_brand%}: the player's client brand, or {@code Unknown}</li>
 *   <li>{@code %proxy_client_version%}: the newest Minecraft version the player's protocol covers</li>
 *   <li>{@code %proxy_protocol%}: the player's protocol number</li>
 *   <li>{@code %proxy_virtual_host%}: the host name the player typed to connect, or {@code Unknown}</li>
 * </ul>
 */
public final class ProxyIntegration implements Integration {
   public static final String ID = "proxy";
   static final String UNKNOWN = "Unknown";

   private volatile ProxyServer proxy;
   /** M17F: the background ping interval, read before every round so a reload changes it; 0 = off. */
   private final java.util.function.LongSupplier statusInterval;
   private volatile Object plugin;
   private volatile boolean stopped;
   /** M43e: how often the servers are asked when a trigger waits for one of them and nobody has set it. */
   private static final long WHEN_NEEDED_MILLIS = 10_000L;
   private volatile Services services;
   private final ServerWatch watch = new ServerWatch();

   public ProxyIntegration() {
      this(() -> 0L);
   }

   public ProxyIntegration(java.util.function.LongSupplier statusInterval) {
      this.statusInterval = statusInterval == null ? () -> 0L : statusInterval;
   }

   /** M17F: the server_up condition, for players and for proxy-wide triggers; placed after var and online_players. */
   public static ConditionRegistry.Leaf serverUpLeaf(ConditionRegistry.Scope scope) {
      ConditionRegistry.Leaf leaf = new ConditionRegistry.Leaf("server_up", scope, ConditionRegistry.ValueKind.TEXT_OR_LIST, "",
         "a backend server (or every server in a list) answered the last status ping", List.of());
      leaf = scope == ConditionRegistry.Scope.PLAYER
         ? leaf.checkedBy((ConditionRegistry.PlayerHandler)ProxyIntegration::serverUp, ConditionRegistry.Fact.NONE)
         : leaf.checkedBy((ConditionRegistry.ProxyHandler)ProxyIntegration::serverUpProxy, ConditionRegistry.Fact.NONE);
      return leaf.needing(ID).withExample(scope == ConditionRegistry.Scope.PLAYER
         ? "conditions:\n  - server_up: survival"
         : "proxy_conditions:\n  - server_up: [survival, creative]");
   }

   /** For a standalone condition registry that wants the shipped vocabulary ({@code addBuiltIns}). */
   public static void declareConditions(ConditionRegistry.Builder builder) {
      builder.addAfter("last_seen", serverUpLeaf(ConditionRegistry.Scope.PLAYER));
      builder.addAfter("server_online", serverUpLeaf(ConditionRegistry.Scope.PROXY));
      builder.leafLabel("server_up", "server is up", "server is not up");
   }

   @Override
   public void contribute(RegistrySet.Builder builder) {
      builder.conditionAfter("last_seen", serverUpLeaf(ConditionRegistry.Scope.PLAYER), "server is up", "server is not up");
      builder.conditionAfter("server_online", serverUpLeaf(ConditionRegistry.Scope.PROXY), "server is up", "server is not up");
   }

   private static List<String> servers(Object raw, String at, com.bachcter.velocityconduit.util.Problems problems) {
      List<String> names = new java.util.ArrayList<>();
      for (Object item : raw instanceof List<?> list ? list : java.util.Collections.singletonList(raw)) {
         String name = item == null || item instanceof java.util.Map || item instanceof List ? "" : String.valueOf(item).trim();
         if (name.isEmpty()) {
            problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.serverStatus.badValue"));
            return null;
         }

         names.add(name);
      }

      return names.isEmpty() ? null : List.copyOf(names);
   }

   static com.bachcter.velocityconduit.triggers.Condition serverUp(Object raw, String at, com.bachcter.velocityconduit.util.Problems problems) {
      List<String> names = servers(raw, at, problems);
      return names == null ? null : context -> names.stream().allMatch(ServerStatus::up);
   }

   static com.bachcter.velocityconduit.triggers.ProxyCondition serverUpProxy(Object raw, String at, com.bachcter.velocityconduit.util.Problems problems) {
      List<String> names = servers(raw, at, problems);
      return names == null ? null : context -> names.stream().allMatch(ServerStatus::up);
   }

   @Override
   public void start(Context context, Services services, java.util.function.BiConsumer<String, Throwable> errors) {
      this.plugin = context.plugin();
      this.services = services;
      this.stopped = false;
      this.schedule(0L);
   }

   @Override
   public void stop() {
      this.stopped = true;
      ServerStatus.setEnabled(false);
   }

   private void schedule(long delayMillis) {
      ProxyServer current = this.proxy;
      Object owner = this.plugin;
      if (this.stopped || current == null || owner == null) {
         return;
      }

      current.getScheduler().buildTask(owner, this::pingRound).delay(delayMillis, java.util.concurrent.TimeUnit.MILLISECONDS).schedule();
   }

   /** One round: ping every registered server (each answer lands on its own), then plan the next round. */
   private void pingRound() {
      long set = this.statusInterval.getAsLong();
      long interval = set > 0 ? set : ServerStatus.isNeeded() ? WHEN_NEEDED_MILLIS : 0L;
      if (interval <= 0) {
         ServerStatus.setEnabled(false);
         this.watch.forget();
         this.schedule(WHEN_NEEDED_MILLIS);
         return;
      }

      ServerStatus.setEnabled(true);
      List<String> names = new java.util.ArrayList<>();
      for (RegisteredServer server : this.proxy().getAllServers()) {
         String name = server.getServerInfo().getName();
         names.add(name);
         try {
            server.ping().orTimeout(5, java.util.concurrent.TimeUnit.SECONDS).whenComplete((ping, error) -> {
               long now = System.currentTimeMillis();
               if (error == null && ping != null) {
                  int online = ping.getPlayers().map(players -> players.getOnline()).orElse(0);
                  int max = ping.getPlayers().map(players -> players.getMax()).orElse(0);
                  ServerStatus.update(name, new ServerStatus.Status(true, online, max, now));
                  this.seen(name, true);
               } else {
                  ServerStatus.update(name, new ServerStatus.Status(false, 0, 0, now));
                  this.seen(name, false);
               }
            });
         } catch (RuntimeException e) {
            ServerStatus.update(name, new ServerStatus.Status(false, 0, 0, System.currentTimeMillis()));
            this.seen(name, false);
         }
      }

      ServerStatus.retain(names);
      this.watch.retain(names);
      this.schedule(interval);
   }

   private void seen(String server, boolean answers) {
      com.bachcter.velocityconduit.triggers.TriggerType event = this.watch.seen(server, answers);
      if (event != null && !this.stopped) {
         this.services.events().proxy(event, java.util.Map.of("server", server));
      }
   }

   @Override
   public String id() {
      return ID;
   }

   @Override
   public String displayName() {
      return "Velocity";
   }

   @Override
   public Kind kind() {
      return Kind.PROXY;
   }

   @Override
   public Discovery discover(Context context) {
      this.proxy = context.proxy();
      return Discovery.active(context.proxy().getVersion().getVersion());
   }

   @Override
   public List<Entry> placeholders() {
      return List.of(
         new Entry("proxy_server_count", Scope.PROXY, "how many backend servers the proxy has registered",
            player -> String.valueOf(this.proxy().getAllServers().size())).withExample("message: \"The network has %proxy_server_count% servers\"").called("Number of servers", "5"),
         // M17h: the rest of what the proxy knows about itself
         new Entry("proxy_servers", Scope.PROXY, "the names of the registered backend servers, separated by commas",
            player -> String.join(", ", this.proxy().getAllServers().stream().map(server -> server.getServerInfo().getName()).sorted().toList()))
            .withExample("message: \"Servers: %proxy_servers%\"").called("Names of the servers", "lobby, survival"),
         new Entry("proxy_max_players", Scope.PROXY, "the player limit the proxy shows in the server list (show-max-players)",
            player -> String.valueOf(this.proxy().getConfiguration().getShowMaxPlayers()))
            .withExample("message: \"%proxy_total_players%/%proxy_max_players% players online\"").called("Player limit of the network", "500"),
         new Entry("proxy_version", Scope.PROXY, "the proxy software and its version, for example Velocity 3.4.0",
            player -> this.proxy().getVersion().getName() + " " + this.proxy().getVersion().getVersion())
            .withExample("message: \"Running %proxy_version%\"").called("The proxy's version", "Velocity 3.4.0"),
         new Entry("proxy_default_server", Scope.PROXY, "the first server of the proxy's try list, where joining players are sent",
            player -> {
               List<String> order = this.proxy().getConfiguration().getAttemptConnectionOrder();
               return order == null || order.isEmpty() ? UNKNOWN : order.get(0);
            }).withExample("message: \"New players start on %proxy_default_server%\"").called("The server players join first", "lobby"),
         Entry.parameterised("proxy_server_status", Scope.PROXY, "online, offline or unknown: the named backend server's answer to the last status ping, written %proxy_server_status:survival%",
            (player, name) -> ServerStatus.state(name)).withExample("message: \"Survival is %proxy_server_status:survival%\"").called("Whether a server is online", "online"),
         Entry.parameterised("proxy_server_players", Scope.PROXY, "players the named backend server reported in the last status ping",
            (player, name) -> { ServerStatus.Status status = ServerStatus.get(name); return status == null ? "" : String.valueOf(status.players()); })
            .withExample("message: \"Survival: %proxy_server_players:survival%/%proxy_server_max:survival%\"").called("Players a server reports", "42"),
         Entry.parameterised("proxy_server_max", Scope.PROXY, "the player limit the named backend server reported in the last status ping",
            (player, name) -> { ServerStatus.Status status = ServerStatus.get(name); return status == null ? "" : String.valueOf(status.max()); })
            .withExample("message: \"Survival holds %proxy_server_max:survival% players\"").called("Player limit of a server", "100"),
         Entry.parameterised("proxy_server_online", Scope.PROXY, "players on the named backend server, written %proxy_server_online:lobby%",
            (player, name) -> this.proxy().getServer(name).map(ProxyIntegration::online).orElse(UNKNOWN)).withExample("message: \"Lobby: %proxy_server_online:lobby% players\"").called("Players on one server", "42"),
         new Entry("proxy_client_brand", Scope.PLAYER, "the player's client brand, for example vanilla or fabric",
            player -> clean(player.getClientBrand())).withExample("message: \"You play with %proxy_client_brand%\"").called("Their client", "fabric"),
         new Entry("proxy_client_version", Scope.PLAYER, "the newest Minecraft version the player's protocol covers",
            player -> clean(player.getProtocolVersion().getMostRecentSupportedVersion())).withExample("message: \"Your client speaks %proxy_client_version%\"").called("Their Minecraft version", "1.21.4"),
         new Entry("proxy_protocol", Scope.PLAYER, "the player's protocol number",
            player -> String.valueOf(player.getProtocolVersion().getProtocol())).withExample("message: \"Protocol %proxy_protocol%\"").called("Their protocol number", "769"),
         new Entry("proxy_virtual_host", Scope.PLAYER, "the host name the player typed to connect",
            player -> virtualHost(player)).withExample("message: \"You joined through %proxy_virtual_host%\"").called("The address they joined with", "play.example.com"),
         new Entry("proxy_online_mode", Scope.PLAYER, "true when the player signed in with a Mojang/Microsoft account, false for an offline-mode player",
            player -> String.valueOf(player.isOnlineMode())).withExample("message: \"Premium account: %proxy_online_mode%\"").called("Whether their account is premium", "true"),
         new Entry("proxy_view_distance", Scope.PLAYER, "the view distance set in the player's client, in chunks",
            player -> String.valueOf(player.getPlayerSettings().getViewDistance())).withExample("message: \"Your view distance is %proxy_view_distance%\"").called("Their view distance", "12"),
         new Entry("proxy_main_hand", Scope.PLAYER, "the player's main hand: left or right",
            player -> player.getPlayerSettings().getMainHand().name().toLowerCase(java.util.Locale.ROOT)).withExample("message: \"Main hand: %proxy_main_hand%\"").called("Their main hand", "right"),
         new Entry("proxy_chat_mode", Scope.PLAYER, "the player's chat setting: shown, commands_only or hidden",
            player -> player.getPlayerSettings().getChatMode().name().toLowerCase(java.util.Locale.ROOT)).withExample("message: \"Chat: %proxy_chat_mode%\"").called("Their chat setting", "shown"),
         new Entry("proxy_mods", Scope.PLAYER, "the mod ids a Forge client reported, separated by commas; empty for other clients",
            player -> player.getModInfo().map(info -> String.join(", ", info.getMods().stream().map(com.velocitypowered.api.util.ModInfo.Mod::getId).toList())).orElse(""))
            .withExample("message: \"Mods: %proxy_mods%\"").called("Their mods (Forge)", "jei, journeymap")
      );
   }

   private ProxyServer proxy() {
      ProxyServer current = this.proxy;
      if (current == null) {
         throw new IllegalStateException("the proxy integration has not been discovered");
      }

      return current;
   }

   private static String online(RegisteredServer server) {
      return String.valueOf(server.getPlayersConnected().size());
   }

   private static String virtualHost(Player player) {
      Optional<InetSocketAddress> host = player.getVirtualHost();
      return host.map(InetSocketAddress::getHostString).map(ProxyIntegration::clean).orElse(UNKNOWN);
   }

   private static String clean(String value) {
      return value == null || value.isBlank() ? UNKNOWN : value;
   }
}
