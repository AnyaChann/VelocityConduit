package com.bachcter.velocityconduit.triggers;

import java.util.List;

/**
 * M43e: what a trigger waits for in its events, beside what {@link Trigger} already says.
 *
 * @param words    {@code chat} only: words or phrases, one of which must be in the message; empty means every message
 * @param channel  {@code plugin_message} only: the channel, or null
 * @param cookie   {@code cookie} only: which one is asked for ({@code name:path}), or null
 * @param byHost   {@code server_list} only: whether something in the trigger depends on the address that was typed
 * @param after    M43f: {@code afk} and {@code back} only: from how many milliseconds on a player is away
 */
public record Wants(List<String> words, String channel, String cookie, boolean byHost, long after) {
   /** M43f: how long nobody has to do anything to be away, where nothing else is said. */
   public static final long AWAY_AFTER = 300_000L;
   public static final Wants NOTHING = new Wants(List.of(), null, null, false, AWAY_AFTER);

   public Wants {
      words = words == null ? List.of() : List.copyOf(words);
   }
}
