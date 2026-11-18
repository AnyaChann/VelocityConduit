import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M16c golden test: what the six built-in placeholders produce through {@code ExecutionContext.fill} and
 * {@code format}. Written against the code before the placeholder registry existed and kept unchanged after it, so a
 * refactor that changes any output fails here.
 */
public final class M16cGoldenCheck {
   private static int checks;

   private static void check(boolean ok, String what) {
      checks++;
      if (!ok) {
         System.out.println("FAIL: " + what);
         System.exit(1);
      }
   }

   private static <T> T fake(Class<T> type, java.lang.reflect.InvocationHandler handler) {
      return type.cast(Proxy.newProxyInstance(M16cGoldenCheck.class.getClassLoader(), new Class<?>[] {type}, handler));
   }

   public static void main(String[] args) throws Exception {
      ProxyServer proxy = fake(ProxyServer.class, (p, m, a) -> m.getName().equals("getPlayerCount") ? 7 : null);
      VelocityConduit plugin = new VelocityConduit();
      Field field = VelocityConduit.class.getDeclaredField("proxy");
      field.setAccessible(true);
      field.set(plugin, proxy);
      VelocityConduit.instance = plugin;

      RegisteredServer lobbyServer = fake(RegisteredServer.class, (p, m, a) -> m.getName().equals("getPlayersConnected") ? List.of(1, 2, 3) : null);
      ServerConnection lobby = fake(ServerConnection.class, (p, m, a) -> switch (m.getName()) {
         case "getServerInfo" -> new ServerInfo("lobby", new InetSocketAddress("127.0.0.1", 25565));
         case "getServer" -> lobbyServer;
         default -> null;
      });
      UUID id = new UUID(1L, 2L);
      Player steve = fake(Player.class, (p, m, a) -> switch (m.getName()) {
         case "getUsername" -> "Steve";
         case "getUniqueId" -> id;
         case "getPing" -> 42L;
         case "getCurrentServer" -> Optional.of(lobby);
         default -> null;
      });
      Player nowhere = fake(Player.class, (p, m, a) -> switch (m.getName()) {
         case "getUsername" -> "Alex";
         case "getUniqueId" -> id;
         case "getPing" -> 0L;
         case "getCurrentServer" -> Optional.empty();
         default -> null;
      });

      List<CommandParameter> none = List.of();
      ExecutionContext on = ExecutionContext.of(steve);
      check(on.fill("%player_name%|%player_id%|%player_ping%|%proxy_total_players%|%server_name%|%server_online_players%", none)
         .equals("Steve|" + id + "|42|7|lobby|3"), "fill: all six built-ins for a player on a server");
      check(ExecutionContext.of(nowhere).fill("%server_name%/%server_online_players%/%player_name%", none).equals("Unknown/0/Alex"), "fill: a player on no server");
      check(on.fill("no placeholders, 100% sure %unknown% %PLAYER_NAME%", none).equals("no placeholders, 100% sure %unknown% %PLAYER_NAME%"), "fill: unknown and wrong-case tokens stay as written");
      check(ExecutionContext.forProxy(n -> "").fill("%proxy_total_players% %player_name% %server_name%", none).equals("7 %player_name% %server_name%"), "fill: for the proxy only %proxy_total_players% is filled");
      check(on.fill("%player_name%%player_name%", none).equals("SteveSteve"), "fill: repeated tokens are all replaced");

      CommandParameter who = new CommandParameter("who", "string");
      ExecutionContext withArgument = ExecutionContext.of(steve).withValues(java.util.Map.of("who", "Bob"));
      check(withArgument.fill("%who% sees %player_name%", List.of(who)).equals("Bob sees Steve"), "fill: command parameters first, then built-ins");

      String plain = PlainTextComponentSerializer.plainText().serialize(on.format("<red>%player_name%</red> on %server_name% (%server_online_players%) <green>%proxy_total_players%</green>", none));
      check(plain.equals("Steve on lobby (3) 7"), "format: values inserted as text " + plain);
      String proxyPlain = PlainTextComponentSerializer.plainText().serialize(ExecutionContext.forProxy(n -> "").format("online: %proxy_total_players% %player_name%", none));
      check(proxyPlain.equals("online: 7 %player_name%"), "format: proxy context " + proxyPlain);

      Player tricky = fake(Player.class, (p, m, a) -> switch (m.getName()) {
         case "getUsername" -> "<red>&cBob";
         case "getUniqueId" -> id;
         case "getPing" -> 1L;
         case "getCurrentServer" -> Optional.empty();
         default -> null;
      });
      String literal = PlainTextComponentSerializer.plainText().serialize(ExecutionContext.of(tricky).format("hi %player_name%", none));
      check(literal.equals("hi <red>&cBob"), "format: a value with formatting codes stays literal text " + literal);
      System.out.println("M16cGoldenCheck: " + checks + " checks passed");
   }
}
