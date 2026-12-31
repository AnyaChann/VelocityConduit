package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * M43d: {@code add_server} and {@code remove_server}: a server behind the proxy that comes or goes while it runs. The
 * file {@code velocity.toml} is not changed: after a restart the list is the one that stands there.
 */
public final class ServerListAction implements OutcomeAction {
   private final String name;
   private final String address;
   private final List<CommandParameter> parameters;

   /** @param address null to take the server away */
   public ServerListAction(String name, String address, List<CommandParameter> parameters) {
      this.name = name;
      this.address = address;
      this.parameters = List.copyOf(parameters);
   }

   public boolean adds() {
      return this.address != null;
   }

   /** {@code host}, {@code host:port} or {@code [::1]:port}; null when it is none of them. */
   static InetSocketAddress address(String text) {
      String host = text.trim();
      int port = 25565, colon = host.lastIndexOf(':');
      if (colon >= 0 && (host.indexOf(':') == colon || host.charAt(colon - 1) == ']')) {
         String digits = host.substring(colon + 1);
         port = digits.matches("\\d{1,5}") ? Integer.parseInt(digits) : 0;
         host = host.substring(0, colon);
      }

      if (host.startsWith("[") && host.endsWith("]")) {
         host = host.substring(1, host.length() - 1);
      }

      return host.isEmpty() || port < 1 || port > 65_535 || ExecutionContext.hasWhitespace(host) ? null : InetSocketAddress.createUnresolved(host, port);
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      return CompletableFuture.completedFuture(this.change(context));
   }

   private ActionOutcome change(ExecutionContext context) {
      ProxyServer proxy = VelocityConduit.instance.getProxy();
      String name = context.fill(this.name, this.parameters).trim();
      RegisteredServer there = proxy.getServer(name).orElse(null);
      if (this.address == null) {
         if (there == null) {
            return ActionOutcome.failure(Text.of("runtime.connect.unknownServer", "server", name));
         }

         proxy.unregisterServer(there.getServerInfo());
         return ActionOutcome.success();
      }

      String written = context.fill(this.address, this.parameters);
      InetSocketAddress address = address(written);
      if (name.isEmpty() || ExecutionContext.hasWhitespace(name) || address == null) {
         return ActionOutcome.failure(Text.of("runtime.addServer.badAddress", "name", name, "address", written));
      }

      InetSocketAddress now = there == null ? null : there.getServerInfo().getAddress();
      if (now != null) {
         return now.getPort() == address.getPort() && now.getHostString().equalsIgnoreCase(address.getHostString())
            ? ActionOutcome.success() : ActionOutcome.failure(Text.of("runtime.addServer.taken", "name", name));
      }

      try {
         // looked up now, as Velocity does with those of its file
         proxy.registerServer(new ServerInfo(name, new InetSocketAddress(address.getHostString(), address.getPort())));
         return ActionOutcome.success();
      } catch (RuntimeException e) {
         return ActionOutcome.error(Text.of("runtime.addServer.badAddress", "name", name, "address", written), e);
      }
   }
}
