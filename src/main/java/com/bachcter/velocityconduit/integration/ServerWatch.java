package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.triggers.TriggerType;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * M43e: when a server comes up and when it goes down, as its answers to the background ping tell. One answer that is missing
 * says nothing yet: a server that saves its world may be late once. What is found at the first question is no news either.
 */
final class ServerWatch {
   private static final int MISSES = 2;

   /** For each server, how many answers have been missing in a row; MISSES when it is down. */
   private final Map<String, Integer> missing = new HashMap<>();

   /** @return {@code server_started}, {@code server_down}, or null when nothing has changed */
   synchronized TriggerType seen(String server, boolean answers) {
      Integer before = this.missing.get(server);
      if (before == null) {
         this.missing.put(server, answers ? 0 : MISSES);
         return null;
      }

      if (answers) {
         this.missing.put(server, 0);
         return before >= MISSES ? TriggerType.SERVER_STARTED : null;
      }

      this.missing.put(server, Math.min(MISSES, before + 1));
      return before + 1 == MISSES ? TriggerType.SERVER_DOWN : null;
   }

   synchronized void retain(Collection<String> servers) {
      this.missing.keySet().retainAll(java.util.Set.copyOf(servers));
   }

   /** Nobody asks any more: what they were like is not known when it begins again. */
   synchronized void forget() {
      this.missing.clear();
   }
}
