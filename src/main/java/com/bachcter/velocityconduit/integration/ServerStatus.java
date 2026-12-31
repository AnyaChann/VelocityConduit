package com.bachcter.velocityconduit.integration;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * M17F: the last answer of each backend server to the proxy integration's background ping ({@code integrations.server-status}
 * in config.yaml). Placeholders and the {@code server_up} condition read it from memory and never wait for the network;
 * when the ping is off, every server is "unknown" and {@code server_up} is false.
 */
public final class ServerStatus {
   /**
    * @param online    whether the server answered the last ping
    * @param players   the players it reported (0 when offline)
    * @param max       its player limit (0 when offline)
    * @param checkedAt when the answer came, epoch millis
    */
   public record Status(boolean online, int players, int max, long checkedAt) {
   }

   private static final Map<String, Status> CACHE = new ConcurrentHashMap<>();
   private static volatile boolean enabled;
   /** M43e: whether a trigger waits for a server to start or to go down, so the servers are asked although nobody has set how often. */
   private static volatile boolean needed;

   private ServerStatus() {
   }

   private static String key(String server) {
      return server == null ? "" : server.trim().toLowerCase(Locale.ROOT);
   }

   public static void need(boolean on) {
      needed = on;
   }

   static boolean isNeeded() {
      return needed;
   }

   /** Whether the background ping is on. */
   public static boolean enabled() {
      return enabled;
   }

   /** The last answer of a server, or null when it has not been pinged (or the ping is off). */
   public static Status get(String server) {
      return enabled ? CACHE.get(key(server)) : null;
   }

   /** "online", "offline", or "unknown" before the first answer and while the ping is off. */
   public static String state(String server) {
      Status status = get(server);
      return status == null ? "unknown" : status.online() ? "online" : "offline";
   }

   /** Whether the server answered the last ping; false when unknown. */
   public static boolean up(String server) {
      Status status = get(server);
      return status != null && status.online();
   }

   public static void setEnabled(boolean on) {
      enabled = on;
      if (!on) {
         CACHE.clear();
      }
   }

   public static void update(String server, Status status) {
      CACHE.put(key(server), status);
   }

   /** Forgets servers that are no longer registered. */
   public static void retain(Collection<String> servers) {
      java.util.Set<String> keep = new java.util.HashSet<>();
      servers.forEach(server -> keep.add(key(server)));
      CACHE.keySet().retainAll(keep);
   }
}
