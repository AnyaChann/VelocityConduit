package com.bachcter.velocityconduit.triggers;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The runtime identity of a trigger event: listeners and the dispatcher key on these constants. The event
 * vocabulary (ids, display order, execution context, capabilities) lives in {@link TriggerEventRegistry}.
 */
public enum TriggerType {
   /** The player connected to the proxy and reached their first server. */
   JOIN("join"),
   /** Like JOIN, but only for a player the proxy has never seen before. */
   FIRST_JOIN("first_join"),
   /** The player moved from one backend server to another. */
   SERVER_SWITCH("server_switch"),
   /** M17i: a player is about to move to another server (before it happens; a trigger may stop it). */
   SERVER_CONNECT("server_connect"),
   /** The player left the proxy. */
   DISCONNECT("disconnect"),
   /** VeloAuth authenticated the player and they can actually play (see the VeloAuth bridge). Needs VeloAuth. */
   VELOAUTH_AUTH_SUCCESS("veloauth_auth_success"),
   /**
    * One login event per source, so a source is never mistaken for another and a new login plugin gets an event of its
    * own. The proxy's own online-mode check (Mojang has verified the account) is the proxy's.
    */
   ONLINE_MODE_AUTH_SUCCESS("online_mode_auth_success"),
   /** Another login plugin reported a login through the console command {@code /velocityconduit auth}. */
   EXTERNAL_AUTH_SUCCESS("external_auth_success"),
   /** M17F: a backend server kicked the player (they may be sent to another server or leave the network). */
   KICKED("kicked"),
   /** M17F: a player runs a command (before it runs). Kept in the registry's display order. */
   COMMAND("command"),
   /** M17F.2: a player answered a resource pack offer (loaded, declined, failed, discarded). */
   RESOURCE_PACK("resource_pack"),
   /** M17F.3: a player's client switched to another language. */
   LOCALE_CHANGE("locale_change"),
   /** M17i: a player's client reported its brand (vanilla, fabric …), which happens after the join. */
   BRAND_RECEIVED("brand_received"),
   /** M17F.2: a backend server was added to the proxy (runs for the proxy). */
   SERVER_REGISTERED("server_registered"),
   /** M17F.2: a backend server was removed from the proxy (runs for the proxy). */
   SERVER_UNREGISTERED("server_unregistered"),
   /** M17i: the proxy has started (runs for the proxy, once the plugin is ready). */
   PROXY_START("proxy_start"),
   /** M17i: the proxy reloaded its own configuration (velocity reload). */
   PROXY_RELOAD("proxy_reload"),
   /** M17i: the proxy is about to shut down, while players are still online. */
   PROXY_SHUTDOWN("proxy_shutdown"),
   /**
    * Not an event: runs repeatedly, every 'every', for each player who is online and on a server. The first run comes one
    * 'every' after the player joins (or at once with 'start: join'). The timers live in memory only.
    */
   INTERVAL("interval"),
   /**
    * Not an event: runs for the proxy (no player) at fixed times of day, in a time zone, optionally only on some
    * weekdays. Checked about once a second; a run happens when the clock enters a matching minute while the proxy runs.
    */
   SCHEDULE("schedule"),
   /** Not an event: the trigger is started by another trigger ('then' or 'run_trigger'). */
   CHAIN("chain");

   public final String id;

   TriggerType(String id) {
      this.id = id;
   }

   /** Case-insensitive; accepts '-' or ' ' in place of '_'. Returns null if the value is not a known trigger. */
   public static TriggerType parse(String value) {
      if (value == null) {
         return null;
      }

      String normalised = value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');

      for (TriggerType candidate : values()) {
         if (candidate.id.equals(normalised)) {
            return candidate;
         }
      }

      return null;
   }

   public static String validValues() {
      return Arrays.stream(values()).map(candidate -> candidate.id).collect(Collectors.joining(", "));
   }
}