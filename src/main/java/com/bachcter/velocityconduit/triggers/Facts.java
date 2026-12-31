package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionCheck;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.proxy.Player;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** M43d: what the conditions inside a list of actions look at: how things are at that moment, and what the event said that started it. */
public final class Facts {
   private static volatile Function<Player, ConditionContext> standing;

   private Facts() {
   }

   /** @param where what is known of a player at this moment */
   public static void use(Function<Player, ConditionContext> where) {
      standing = where;
   }

   /** What is known of a player at this moment. */
   public static ConditionContext of(Player player) {
      Function<Player, ConditionContext> asked = standing;
      return asked != null ? asked.apply(player) : new ConditionContext(player.getUsername(),
         player.getCurrentServer().map(connection -> connection.getServerInfo().getName().toLowerCase(Locale.ROOT)).orElse(null), null, false, player::hasPermission, "", player.getUniqueId());
   }

   /** The same for the player a list runs for, with what only the event knows. */
   static ConditionContext of(ExecutionContext context) {
      ConditionContext now = of(context.player());
      ConditionContext event = context.chain() instanceof ChainContext chain ? chain.run().conditions() : null;
      if (event == null || !now.playerId().equals(event.playerId())) {
         return now;
      }

      return new ConditionContext(now.username(), now.server() != null ? now.server() : event.server(), event.previousServer(), event.firstJoin(), now.permission(),
         event.authMethod(), now.playerId(), now.protocol(), now.locale() != null ? now.locale() : event.locale(), now.brand() != null ? now.brand() : event.brand());
   }

   /**
    * Reads conditions that stand in a list of actions.
    *
    * @param raw   a list of conditions as {@code conditions} has them, or only one
    * @param proxy whether the list runs without a player
    * @return null after reporting what is wrong
    */
   public static ActionCheck read(Object raw, String where, boolean proxy, Problems problems, ConditionRegistry registry) {
      Object list = raw instanceof Map<?, ?> one ? List.of(one)
         : raw instanceof dev.dejvokep.boostedyaml.block.implementation.Section section ? List.of(section.getStringRouteMappedValues(false)) : raw;
      if (proxy) {
         ProxyCondition condition = ProxyConditionParser.parse(list, where, problems, registry);
         return condition == null ? null : context -> condition.test(new ProxyConditionContext(VelocityConduit.instance.getProxy().getPlayerCount())) ? null : "if";
      }

      Condition condition = ConditionParser.parse(list, where, problems, registry);
      return condition == null ? null : context -> condition.failure(of(context));
   }
}
