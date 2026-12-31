package com.bachcter.velocityconduit.backend;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * M43d: VelocityConduit on a server behind the proxy (Paper, its forks, Folia, Spigot): the same jar in that server's
 * {@code plugins}. All it does is run the console commands the proxy sends with {@code server_command}.
 *
 * <p>Bukkit looks at all methods of this class, so none may name (not even in a lambda) what Spigot does not have.
 */
public final class ServerPlugin extends JavaPlugin implements Listener {
   private final ServerEnd end = new ServerEnd(this::secrets, this::take);
   private volatile List<String> allowed = List.of();
   private volatile boolean log = true;
   private volatile List<String> secrets = List.of();

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.read();
      Bukkit.getPluginManager().registerEvents(this, this);
      this.getLogger().info(this.secrets.isEmpty()
         ? "This server and the proxy share no secret yet. Type 'vcserver key' here and follow what it says."
         : "Ready for the proxy's server_command.");
   }

   private void read() {
      this.reloadConfig();
      this.allowed = this.getConfig().getStringList("allow").stream().map(ServerPlugin::words).filter(line -> !line.isEmpty()).toList();
      this.log = this.getConfig().getBoolean("log", true);
      List<String> found = new ArrayList<>();
      String forwarding = forwardingSecret();
      if (forwarding != null && !forwarding.isBlank()) {
         found.add(forwarding);
      }

      try {
         if (Files.isRegularFile(this.keyFile())) {
            found.add(Files.readString(this.keyFile(), StandardCharsets.UTF_8).trim());
         }
      } catch (IOException e) {
         this.getLogger().warning("key.txt could not be read: " + e);
      }

      this.secrets = List.copyOf(found);
   }

   private List<String> secrets() {
      return this.secrets;
   }

   private Path keyFile() {
      return this.getDataFolder().toPath().resolve("key.txt");
   }

   /** The secret of modern forwarding as Paper has it, or null. */
   private static String forwardingSecret() {
      String secret = System.getenv("PAPER_VELOCITY_SECRET");
      if (secret != null && !secret.isBlank()) {
         return secret;
      }

      File now = new File("config/paper-global.yml"), before = new File("paper.yml");
      return now.isFile() ? YamlConfiguration.loadConfiguration(now).getString("proxies.velocity.secret")
         : before.isFile() ? YamlConfiguration.loadConfiguration(before).getString("settings.velocity-support.secret") : null;
   }

   @EventHandler(priority = EventPriority.MONITOR)
   @SuppressWarnings("deprecation") // the description as a text: Spigot knows no other
   public void onPing(ServerListPingEvent event) {
      String said = address(event);
      String answer = Wire.kind(said) == 0 ? null : this.end.answer(said);
      if (answer != null) {
         event.setMotd(answer);
         try {
            event.setServerIcon(null); // the answer needs the room
         } catch (RuntimeException ignored) {
            // this server insists on an icon
         }
      }
   }

   private static String address(ServerListPingEvent event) {
      try {
         if (event instanceof PaperServerListPingEvent paper) {
            InetSocketAddress at = paper.getClient().getVirtualHost();
            return at == null ? null : at.getHostString();
         }
      } catch (NoClassDefFoundError spigot) {
         // it has none of Paper's classes
      }

      try {
         String said = (String)ServerListPingEvent.class.getMethod("getHostname").invoke(event);
         return said == null ? null : said.replaceFirst(":\\d+$", ""); // Spigot writes the port behind it
      } catch (ReflectiveOperationException old) {
         return null; // Spigot before 1.19
      }
   }

   private void take(String command, Consumer<ServerEnd.Result> done) {
      if (!this.isAllowed(command)) {
         done.accept(new ServerEnd.Result("not-allowed", ""));
         return;
      }

      Runnable task = () -> done.accept(this.run(command));
      try {
         Bukkit.getScheduler().runTask(this, task);
      } catch (UnsupportedOperationException folia) {
         Bukkit.getGlobalRegionScheduler().execute(this, task);
      }
   }

   private boolean isAllowed(String command) {
      String line = words(command) + " ";
      return this.allowed.isEmpty() || this.allowed.stream().anyMatch(one -> line.startsWith(one + " "));
   }

   private static String words(String line) {
      String one = line.trim();
      return (one.startsWith("/") ? one.substring(1) : one).trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
   }

   private ServerEnd.Result run(String command) {
      if (this.log) {
         this.getLogger().info("The proxy runs: " + command);
      }

      List<String> said = new CopyOnWriteArrayList<>();
      AtomicBoolean red = new AtomicBoolean();
      try {
         boolean known = Ear.run(command, (isRed, text) -> {
            if (isRed) {
               red.set(true);
            }

            said.add(text);
         });
         return new ServerEnd.Result(!known ? "unknown" : red.get() ? "failed" : "ran", String.join(" / ", said));
      } catch (RuntimeException | LinkageError e) {
         return new ServerEnd.Result("error", String.valueOf(e.getCause() == null ? e : e.getCause()));
      }
   }

   @Override
   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
      if (what.equals("reload")) {
         this.read();
         sender.sendMessage("config.yml was read again.");
      } else if (what.equals("key")) {
         if (sender != Bukkit.getConsoleSender()) {
            sender.sendMessage("Type it in the console: it shows a secret.");
            return true;
         }

         try {
            if (!Files.isRegularFile(this.keyFile())) {
               Files.createDirectories(this.keyFile().getParent());
               Files.writeString(this.keyFile(), HexFormat.of().formatHex(Wire.random(24)), StandardCharsets.UTF_8);
               this.read();
            }

            sender.sendMessage("In the console of the proxy, with this server's name there:");
            sender.sendMessage("velocityconduit pair <server> " + Files.readString(this.keyFile(), StandardCharsets.UTF_8).trim());
         } catch (IOException e) {
            sender.sendMessage("key.txt could not be written: " + e);
         }
      } else {
         sender.sendMessage(this.secrets.isEmpty() ? "This server and the proxy share no secret yet: vcserver key" : "Ready for the proxy's server_command.");
         sender.sendMessage(this.allowed.isEmpty() ? "Every command may run (see 'allow' in config.yml)." : "Commands that may run: " + String.join(", ", this.allowed));
         sender.sendMessage("vcserver key: pairs it with the proxy. vcserver reload: reads config.yml again.");
      }

      return true;
   }
}
