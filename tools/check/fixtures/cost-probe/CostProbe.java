package costprobe;

import com.google.inject.Inject;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ListenerBoundEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.minimessage.MiniMessage;

/**
 * M39c: a plugin of its own that measures, from inside the proxy, what the others cost. The `cost` scenario of
 * real-proxy-acceptance.cjs compiles it and puts it on the proxy with and without VelocityConduit. It listens to the join
 * event first and last, so the time between the two is what the plugins in between took, without the network.
 *
 * <p>Console: {@code costprobe memory} (after a full collection), {@code costprobe cpu}, {@code costprobe joins} (prints
 * the joins since the last call and forgets them), {@code costprobe tell 10} (ten lines to everybody, as the smallest plugin
 * would send them). Each answers with one line that starts with PROBE.
 */
public final class CostProbe {
   private final ProxyServer proxy;
   private final Map<Player, Long> started = new ConcurrentHashMap<>();
   private final List<Long> joins = new ArrayList<>();

   @Inject
   public CostProbe(ProxyServer proxy) {
      this.proxy = proxy;
   }

   private static void say(String line) {
      System.out.println("PROBE " + line);
   }

   @Subscribe
   public void bound(ListenerBoundEvent event) {
      say("start ms=" + ManagementFactory.getRuntimeMXBean().getUptime());
      this.proxy.getCommandManager().register("costprobe", (SimpleCommand) invocation -> {
         String what = invocation.arguments().length == 0 ? "" : invocation.arguments()[0];
         switch (what) {
            case "memory" -> memory();
            case "cpu" -> say("cpu ms=" + ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime() / 1_000_000L);
            case "joins" -> this.joins();
            case "tell" -> this.tell(Integer.parseInt(invocation.arguments()[1]));
            default -> say("unknown");
         }
      });
   }

   private static void memory() {
      for (int i = 0; i < 3; i++) {
         System.gc();
      }

      long code = 0;
      for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
         if (pool.getType() == MemoryType.NON_HEAP) {
            code += pool.getUsage().getUsed();
         }
      }

      say("memory heapKb=" + ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / 1024 + " codeKb=" + code / 1024);
   }

   private void tell(int lines) {
      for (Player player : this.proxy.getAllPlayers()) {
         for (int i = 0; i < lines; i++) {
            player.sendMessage(MiniMessage.miniMessage().deserialize("<gray>crowd probe " + i + " for " + player.getUsername() + ", one of " + this.proxy.getPlayerCount()));
         }
      }

      say("tell lines=" + lines * this.proxy.getPlayerCount());
   }

   private void joins() {
      synchronized (this.joins) {
         long[] sorted = this.joins.stream().mapToLong(Long::longValue).sorted().toArray();
         say("joins n=" + sorted.length + (sorted.length == 0 ? "" : " medianUs=" + sorted[sorted.length / 2] / 1000 + " p95Us=" + sorted[(int) (sorted.length * 0.95)] / 1000
            + " maxUs=" + sorted[sorted.length - 1] / 1000 + " firstUs=" + this.joins.get(0) / 1000));
         this.joins.clear();
      }
   }

   @Subscribe(order = PostOrder.FIRST)
   public void before(ServerPostConnectEvent event) {
      this.started.put(event.getPlayer(), System.nanoTime());
   }

   @Subscribe(order = PostOrder.LAST)
   public void after(ServerPostConnectEvent event) {
      long now = System.nanoTime();
      Long from = this.started.remove(event.getPlayer());
      if (from != null && event.getPreviousServer() == null) {
         synchronized (this.joins) {
            this.joins.add(now - from);
         }
      }
   }
}
