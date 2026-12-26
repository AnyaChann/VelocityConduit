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
   /** M40e: the backend server a player was on has stopped, and they are about to be sent somewhere else. */
   SERVER_STOPPED("server_stopped"),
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
   /**
    * Not an event: runs for a player who is online each time the trigger's conditions become true for them (or are
    * already true when they join). Looked at about once a second. It needs conditions and is listed alone in 'on'.
    */
   CONDITIONS_MET("conditions_met"),
   /** Not an event: the trigger is started by another trigger ('then' or 'run_trigger'). */
   CHAIN("chain"),
   /** M33b: LuckPerms added a group to an online player (directly; %luckperms_changed_group% is the group). Needs LuckPerms. */
   LUCKPERMS_GROUP_ADDED("luckperms_group_added"),
   /** M33b: LuckPerms removed a group from an online player. Needs LuckPerms. */
   LUCKPERMS_GROUP_REMOVED("luckperms_group_removed"),
   /** M33e: Maintenance turned maintenance mode on or off for the network (a proxy event). Needs Maintenance. */
   MAINTENANCE_CHANGED("maintenance_changed"),
   /** M33e: Maintenance turned maintenance on or off for one backend server (a proxy event). Needs Maintenance. */
   MAINTENANCE_SERVER_CHANGED("maintenance_server_changed"),
   /** M33f: LimboAuth reports a login or a registration (its own event). Needs LimboAuth. */
   LIMBOAUTH_AUTH_SUCCESS("limboauth_auth_success"),
   /** M33f: AuthMeVelocity reports a login or a registration that AuthMe made on a backend. Needs AuthMeVelocity. */
   AUTHMEVELOCITY_AUTH_SUCCESS("authmevelocity_auth_success"),
   /** M33g: LibertyBans issued a punishment (a proxy event: the player may be offline). Needs LibertyBans. */
   LIBERTYBANS_PUNISHED("libertybans_punished"),
   /** M33g: LibertyBans lifted a punishment (a proxy event). Needs LibertyBans. */
   LIBERTYBANS_PARDONED("libertybans_pardoned"),
   /** M38c: LibreLogin let a player in (its own event). Needs LibreLogin. */
   LIBRELOGIN_AUTH_SUCCESS("librelogin_auth_success"),
   /** M38c: a voting site told NuVotifier about a vote (a proxy event: the voter may be offline). Needs NuVotifier. */
   NUVOTIFIER_VOTE("nuvotifier_vote"),
   /** M38c: ajQueue moved a player to the server they waited for. Needs ajQueue. */
   AJQUEUE_SENT("ajqueue_sent"),
   /** M38c: a player who is online became hidden. Needs SayanVanish. */
   VANISH_STARTED("vanish_started"),
   /** M38c: a hidden player who is online is visible again. Needs SayanVanish. */
   VANISH_ENDED("vanish_ended"),
   /*
    * M32c: spare tags for the events other plugins declare through the API. The registries give every event a tag of its
    * own, so each plugin event takes one of these when it is registered, and the tag takes the event's id (see
    * bindPluginEvent). An unbound one is never parsed or listed.
    */
   PLUGIN_EVENT_01("plugin_event_01"),
   PLUGIN_EVENT_02("plugin_event_02"),
   PLUGIN_EVENT_03("plugin_event_03"),
   PLUGIN_EVENT_04("plugin_event_04"),
   PLUGIN_EVENT_05("plugin_event_05"),
   PLUGIN_EVENT_06("plugin_event_06"),
   PLUGIN_EVENT_07("plugin_event_07"),
   PLUGIN_EVENT_08("plugin_event_08"),
   PLUGIN_EVENT_09("plugin_event_09"),
   PLUGIN_EVENT_10("plugin_event_10"),
   PLUGIN_EVENT_11("plugin_event_11"),
   PLUGIN_EVENT_12("plugin_event_12"),
   PLUGIN_EVENT_13("plugin_event_13"),
   PLUGIN_EVENT_14("plugin_event_14"),
   PLUGIN_EVENT_15("plugin_event_15"),
   PLUGIN_EVENT_16("plugin_event_16"),
   PLUGIN_EVENT_17("plugin_event_17"),
   PLUGIN_EVENT_18("plugin_event_18"),
   PLUGIN_EVENT_19("plugin_event_19"),
   PLUGIN_EVENT_20("plugin_event_20"),
   PLUGIN_EVENT_21("plugin_event_21"),
   PLUGIN_EVENT_22("plugin_event_22"),
   PLUGIN_EVENT_23("plugin_event_23"),
   PLUGIN_EVENT_24("plugin_event_24"),
   PLUGIN_EVENT_25("plugin_event_25"),
   PLUGIN_EVENT_26("plugin_event_26"),
   PLUGIN_EVENT_27("plugin_event_27"),
   PLUGIN_EVENT_28("plugin_event_28"),
   PLUGIN_EVENT_29("plugin_event_29"),
   PLUGIN_EVENT_30("plugin_event_30"),
   PLUGIN_EVENT_31("plugin_event_31"),
   PLUGIN_EVENT_32("plugin_event_32"),
   PLUGIN_EVENT_33("plugin_event_33"),
   PLUGIN_EVENT_34("plugin_event_34"),
   PLUGIN_EVENT_35("plugin_event_35"),
   PLUGIN_EVENT_36("plugin_event_36"),
   PLUGIN_EVENT_37("plugin_event_37"),
   PLUGIN_EVENT_38("plugin_event_38"),
   PLUGIN_EVENT_39("plugin_event_39"),
   PLUGIN_EVENT_40("plugin_event_40"),
   PLUGIN_EVENT_41("plugin_event_41"),
   PLUGIN_EVENT_42("plugin_event_42"),
   PLUGIN_EVENT_43("plugin_event_43"),
   PLUGIN_EVENT_44("plugin_event_44"),
   PLUGIN_EVENT_45("plugin_event_45"),
   PLUGIN_EVENT_46("plugin_event_46"),
   PLUGIN_EVENT_47("plugin_event_47"),
   PLUGIN_EVENT_48("plugin_event_48"),
   PLUGIN_EVENT_49("plugin_event_49"),
   PLUGIN_EVENT_50("plugin_event_50"),
   PLUGIN_EVENT_51("plugin_event_51"),
   PLUGIN_EVENT_52("plugin_event_52"),
   PLUGIN_EVENT_53("plugin_event_53"),
   PLUGIN_EVENT_54("plugin_event_54"),
   PLUGIN_EVENT_55("plugin_event_55"),
   PLUGIN_EVENT_56("plugin_event_56"),
   PLUGIN_EVENT_57("plugin_event_57"),
   PLUGIN_EVENT_58("plugin_event_58"),
   PLUGIN_EVENT_59("plugin_event_59"),
   PLUGIN_EVENT_60("plugin_event_60"),
   PLUGIN_EVENT_61("plugin_event_61"),
   PLUGIN_EVENT_62("plugin_event_62"),
   PLUGIN_EVENT_63("plugin_event_63"),
   PLUGIN_EVENT_64("plugin_event_64");

   /**
    * The event's id, as written after {@code on:}. Fixed for the built-in events; a spare tag (M32c) gets the id of the
    * plugin event it is bound to, once, for the life of the proxy.
    */
   public volatile String id;

   TriggerType(String id) {
      this.id = id;
   }

   private static final String PLUGIN_PREFIX = "PLUGIN_EVENT_";
   /** M32c: the plugin event ids bound so far, and their tags. */
   private static final java.util.Map<String, TriggerType> BOUND = new java.util.concurrent.ConcurrentHashMap<>();

   /** M32c: whether this is a spare tag for another plugin's event. */
   public boolean isPluginEvent() {
      return this.name().startsWith(PLUGIN_PREFIX);
   }

   /** M32c: whether this is a spare tag that no plugin event has taken. */
   public boolean isUnboundPluginEvent() {
      return this.isPluginEvent() && !BOUND.containsValue(this);
   }

   /**
    * M32c: the tag of a plugin event: the one it already has, or a free spare one that takes its id.
    *
    * @throws IllegalStateException when every spare tag is taken
    */
   public static synchronized TriggerType bindPluginEvent(String eventId) {
      TriggerType bound = BOUND.get(eventId);
      if (bound != null) {
         return bound;
      }

      for (TriggerType candidate : values()) {
         if (candidate.isPluginEvent() && !BOUND.containsValue(candidate)) {
            candidate.id = eventId;
            BOUND.put(eventId, candidate);
            return candidate;
         }
      }

      throw new IllegalStateException("there is no room for more events from other plugins (" + pluginEventCapacity() + " at most)");
   }

   /** M32c: how many events other plugins can declare in all. */
   public static int pluginEventCapacity() {
      return (int) Arrays.stream(values()).filter(TriggerType::isPluginEvent).count();
   }

   /** Case-insensitive; accepts '-' or ' ' in place of '_'. Returns null if the value is not a known trigger. */
   public static TriggerType parse(String value) {
      if (value == null) {
         return null;
      }

      String normalised = value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');

      for (TriggerType candidate : values()) {
         if (candidate.id.equals(normalised) && !candidate.isUnboundPluginEvent()) {
            return candidate;
         }
      }

      return null;
   }

   public static String validValues() {
      return Arrays.stream(values()).filter(candidate -> !candidate.isUnboundPluginEvent()).map(candidate -> candidate.id).collect(Collectors.joining(", "));
   }
}