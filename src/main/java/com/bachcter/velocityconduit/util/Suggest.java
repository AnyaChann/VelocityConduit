package com.bachcter.velocityconduit.util;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * M40f: names offered while somebody types one: only those that begin with what is there already, in alphabetical order,
 * and not more than {@link #MOST}. With a thousand players online every key would otherwise send a thousand names.
 */
public final class Suggest {
   /** The most names offered at once; one more letter brings the others. */
   public static final int MOST = 50;

   private Suggest() {
   }

   public static CompletableFuture<Suggestions> names(SuggestionsBuilder builder, Stream<String> names) {
      String typed = builder.getRemaining();
      names.filter(name -> name.regionMatches(true, 0, typed, 0, typed.length()))
         .distinct()
         .sorted(String.CASE_INSENSITIVE_ORDER)
         .limit(MOST)
         .forEach(builder::suggest);
      return builder.buildFuture();
   }

   /** The players who are online. */
   public static CompletableFuture<Suggestions> players(SuggestionsBuilder builder, ProxyServer proxy) {
      return names(builder, proxy.getAllPlayers().stream().map(Player::getUsername));
   }
}
