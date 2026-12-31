package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToLongFunction;

/**
 * M43f: finds, about once a second, who has just gone away from the keyboard and who is back. It only remembers for how long
 * each player had done nothing at the look before, so a reload changes nothing: who is away already does not go away again.
 */
final class AwayWatch {
   /** One start: the trigger's event, whom it is about and for how long they did nothing. */
   record Start(Trigger trigger, TriggerType type, Player player, long idle) {
   }

   private final Map<Player, Long> before = new ConcurrentHashMap<>();

   void left(Player player) {
      this.before.remove(player);
   }

   /** @param idle for how long somebody has done nothing, in milliseconds; negative when nobody knows */
   synchronized List<Start> look(TriggerSet set, Collection<? extends Player> players, ToLongFunction<Player> idle) {
      List<Trigger> away = set.get(TriggerType.AFK), back = set.get(TriggerType.BACK);
      if (away.isEmpty() && back.isEmpty()) {
         this.before.clear();
         return List.of();
      }

      List<Start> starts = new ArrayList<>();
      for (Player player : players) {
         long now = idle.applyAsLong(player);
         if (now < 0L || !player.isActive() || player.getCurrentServer().isEmpty()) {
            this.before.remove(player);
            continue;
         }

         Long last = this.before.put(player, now);
         if (last == null) {
            continue; // from here on we know
         }

         long was = last;
         if (now < was) { // they did something in between
            for (Trigger trigger : back) {
               if (was >= trigger.wants().after()) {
                  starts.add(new Start(trigger, TriggerType.BACK, player, was));
               }
            }
            was = 0L;
         }

         for (Trigger trigger : away) {
            if (was < trigger.wants().after() && now >= trigger.wants().after()) {
               starts.add(new Start(trigger, TriggerType.AFK, player, now));
            }
         }
      }
      return starts;
   }
}
