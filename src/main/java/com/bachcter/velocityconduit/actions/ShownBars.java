package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.bossbar.BossBar;

/** M43d: the boss bars that VelocityConduit shows now, by player, so that {@code clear_bossbar} can take them away. Those of the servers behind are not among them. */
public final class ShownBars {
   private static final Map<Player, Set<BossBar>> SHOWN = new IdentityHashMap<>();

   private ShownBars() {
   }

   public static void show(Player player, BossBar bar) {
      if (player.isActive()) {
         synchronized (SHOWN) {
            SHOWN.computeIfAbsent(player, one -> new LinkedHashSet<>(2)).add(bar);
         }
      }

      player.showBossBar(bar);
   }

   public static void hide(Player player, BossBar bar) {
      synchronized (SHOWN) {
         Set<BossBar> own = SHOWN.get(player);
         if (own != null && own.remove(bar) && own.isEmpty()) {
            SHOWN.remove(player);
         }
      }

      try {
         player.hideBossBar(bar);
      } catch (RuntimeException ignored) {
         // the player is gone, so the bar is gone too
      }
   }

   /** Takes all of them away from a player. */
   public static void clear(Player player) {
      List<BossBar> bars;
      synchronized (SHOWN) {
         Set<BossBar> own = SHOWN.remove(player);
         bars = own == null ? List.of() : List.copyOf(own);
      }

      bars.forEach(player::hideBossBar);
   }

   /** The player has left the proxy. */
   public static void left(Player player) {
      synchronized (SHOWN) {
         SHOWN.remove(player);
      }
   }

   /** How many players see one now. */
   public static int size() {
      synchronized (SHOWN) {
         return SHOWN.size();
      }
   }
}
