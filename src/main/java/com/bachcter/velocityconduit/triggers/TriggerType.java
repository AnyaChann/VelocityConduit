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
   /** M43e: the proxy knows who the player is, and nobody has let them in yet; a {@code kick} turns them away. */
   LOGIN("login"),
   /** M43e: the player's first server of this visit is chosen; a {@code connect} says which one. */
   FIRST_SERVER("first_server"),
   /** M43e: the player joined through a transfer from another address (Minecraft 1.20.5). */
   TRANSFERRED("transferred"),
   /** M43e: the player's game said what the cookie a trigger asks for holds. */
   COOKIE("cookie"),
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
   /** M43e: a player's command has run on the proxy. */
   COMMAND_DONE("command_done"),
   /** M43e: a player wrote in the chat. The message goes on as it is. */
   CHAT("chat"),
   /** M17F.2: a player answered a resource pack offer (loaded, declined, failed, discarded). */
   RESOURCE_PACK("resource_pack"),
   /** M17F.3: a player's client switched to another language. */
   LOCALE_CHANGE("locale_change"),
   /** M17i: a player's client reported its brand (vanilla, fabric …), which happens after the join. */
   BRAND_RECEIVED("brand_received"),
   /** M43f: a player has neither moved nor looked around for a time. */
   AFK("afk"),
   /** M43f: a player who had been away like that does something again. */
   BACK("back"),
   /** M43e: a plugin on a server behind sent a message on a channel. */
   PLUGIN_MESSAGE("plugin_message"),
   /** M17F.2: a backend server was added to the proxy (runs for the proxy). */
   SERVER_REGISTERED("server_registered"),
   /** M17F.2: a backend server was removed from the proxy (runs for the proxy). */
   SERVER_UNREGISTERED("server_unregistered"),
   /** M43e: a backend server answers again (runs for the proxy). */
   SERVER_STARTED("server_started"),
   /** M43e: a backend server does not answer any more (runs for the proxy). */
   SERVER_DOWN("server_down"),
   /** M43e: a game asks what to show in its server list (runs for the proxy; see {@link ServerList}). */
   SERVER_LIST("server_list"),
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
    * M43e: with 'scope: proxy' it runs for the proxy, when its proxy_conditions become true.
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
    * bindPluginEvent). An unbound one is never parsed or listed. There are enough for five plugins that declare as many as
    * one may (ConduitRegistrar.MAX_EVENTS).
    */
   PLUGIN_EVENT_001, PLUGIN_EVENT_002, PLUGIN_EVENT_003, PLUGIN_EVENT_004, PLUGIN_EVENT_005, PLUGIN_EVENT_006,
   PLUGIN_EVENT_007, PLUGIN_EVENT_008, PLUGIN_EVENT_009, PLUGIN_EVENT_010, PLUGIN_EVENT_011, PLUGIN_EVENT_012,
   PLUGIN_EVENT_013, PLUGIN_EVENT_014, PLUGIN_EVENT_015, PLUGIN_EVENT_016, PLUGIN_EVENT_017, PLUGIN_EVENT_018,
   PLUGIN_EVENT_019, PLUGIN_EVENT_020, PLUGIN_EVENT_021, PLUGIN_EVENT_022, PLUGIN_EVENT_023, PLUGIN_EVENT_024,
   PLUGIN_EVENT_025, PLUGIN_EVENT_026, PLUGIN_EVENT_027, PLUGIN_EVENT_028, PLUGIN_EVENT_029, PLUGIN_EVENT_030,
   PLUGIN_EVENT_031, PLUGIN_EVENT_032, PLUGIN_EVENT_033, PLUGIN_EVENT_034, PLUGIN_EVENT_035, PLUGIN_EVENT_036,
   PLUGIN_EVENT_037, PLUGIN_EVENT_038, PLUGIN_EVENT_039, PLUGIN_EVENT_040, PLUGIN_EVENT_041, PLUGIN_EVENT_042,
   PLUGIN_EVENT_043, PLUGIN_EVENT_044, PLUGIN_EVENT_045, PLUGIN_EVENT_046, PLUGIN_EVENT_047, PLUGIN_EVENT_048,
   PLUGIN_EVENT_049, PLUGIN_EVENT_050, PLUGIN_EVENT_051, PLUGIN_EVENT_052, PLUGIN_EVENT_053, PLUGIN_EVENT_054,
   PLUGIN_EVENT_055, PLUGIN_EVENT_056, PLUGIN_EVENT_057, PLUGIN_EVENT_058, PLUGIN_EVENT_059, PLUGIN_EVENT_060,
   PLUGIN_EVENT_061, PLUGIN_EVENT_062, PLUGIN_EVENT_063, PLUGIN_EVENT_064, PLUGIN_EVENT_065, PLUGIN_EVENT_066,
   PLUGIN_EVENT_067, PLUGIN_EVENT_068, PLUGIN_EVENT_069, PLUGIN_EVENT_070, PLUGIN_EVENT_071, PLUGIN_EVENT_072,
   PLUGIN_EVENT_073, PLUGIN_EVENT_074, PLUGIN_EVENT_075, PLUGIN_EVENT_076, PLUGIN_EVENT_077, PLUGIN_EVENT_078,
   PLUGIN_EVENT_079, PLUGIN_EVENT_080, PLUGIN_EVENT_081, PLUGIN_EVENT_082, PLUGIN_EVENT_083, PLUGIN_EVENT_084,
   PLUGIN_EVENT_085, PLUGIN_EVENT_086, PLUGIN_EVENT_087, PLUGIN_EVENT_088, PLUGIN_EVENT_089, PLUGIN_EVENT_090,
   PLUGIN_EVENT_091, PLUGIN_EVENT_092, PLUGIN_EVENT_093, PLUGIN_EVENT_094, PLUGIN_EVENT_095, PLUGIN_EVENT_096,
   PLUGIN_EVENT_097, PLUGIN_EVENT_098, PLUGIN_EVENT_099, PLUGIN_EVENT_100, PLUGIN_EVENT_101, PLUGIN_EVENT_102,
   PLUGIN_EVENT_103, PLUGIN_EVENT_104, PLUGIN_EVENT_105, PLUGIN_EVENT_106, PLUGIN_EVENT_107, PLUGIN_EVENT_108,
   PLUGIN_EVENT_109, PLUGIN_EVENT_110, PLUGIN_EVENT_111, PLUGIN_EVENT_112, PLUGIN_EVENT_113, PLUGIN_EVENT_114,
   PLUGIN_EVENT_115, PLUGIN_EVENT_116, PLUGIN_EVENT_117, PLUGIN_EVENT_118, PLUGIN_EVENT_119, PLUGIN_EVENT_120,
   PLUGIN_EVENT_121, PLUGIN_EVENT_122, PLUGIN_EVENT_123, PLUGIN_EVENT_124, PLUGIN_EVENT_125, PLUGIN_EVENT_126,
   PLUGIN_EVENT_127, PLUGIN_EVENT_128, PLUGIN_EVENT_129, PLUGIN_EVENT_130, PLUGIN_EVENT_131, PLUGIN_EVENT_132,
   PLUGIN_EVENT_133, PLUGIN_EVENT_134, PLUGIN_EVENT_135, PLUGIN_EVENT_136, PLUGIN_EVENT_137, PLUGIN_EVENT_138,
   PLUGIN_EVENT_139, PLUGIN_EVENT_140, PLUGIN_EVENT_141, PLUGIN_EVENT_142, PLUGIN_EVENT_143, PLUGIN_EVENT_144,
   PLUGIN_EVENT_145, PLUGIN_EVENT_146, PLUGIN_EVENT_147, PLUGIN_EVENT_148, PLUGIN_EVENT_149, PLUGIN_EVENT_150,
   PLUGIN_EVENT_151, PLUGIN_EVENT_152, PLUGIN_EVENT_153, PLUGIN_EVENT_154, PLUGIN_EVENT_155, PLUGIN_EVENT_156,
   PLUGIN_EVENT_157, PLUGIN_EVENT_158, PLUGIN_EVENT_159, PLUGIN_EVENT_160, PLUGIN_EVENT_161, PLUGIN_EVENT_162,
   PLUGIN_EVENT_163, PLUGIN_EVENT_164, PLUGIN_EVENT_165, PLUGIN_EVENT_166, PLUGIN_EVENT_167, PLUGIN_EVENT_168,
   PLUGIN_EVENT_169, PLUGIN_EVENT_170, PLUGIN_EVENT_171, PLUGIN_EVENT_172, PLUGIN_EVENT_173, PLUGIN_EVENT_174,
   PLUGIN_EVENT_175, PLUGIN_EVENT_176, PLUGIN_EVENT_177, PLUGIN_EVENT_178, PLUGIN_EVENT_179, PLUGIN_EVENT_180,
   PLUGIN_EVENT_181, PLUGIN_EVENT_182, PLUGIN_EVENT_183, PLUGIN_EVENT_184, PLUGIN_EVENT_185, PLUGIN_EVENT_186,
   PLUGIN_EVENT_187, PLUGIN_EVENT_188, PLUGIN_EVENT_189, PLUGIN_EVENT_190, PLUGIN_EVENT_191, PLUGIN_EVENT_192,
   PLUGIN_EVENT_193, PLUGIN_EVENT_194, PLUGIN_EVENT_195, PLUGIN_EVENT_196, PLUGIN_EVENT_197, PLUGIN_EVENT_198,
   PLUGIN_EVENT_199, PLUGIN_EVENT_200, PLUGIN_EVENT_201, PLUGIN_EVENT_202, PLUGIN_EVENT_203, PLUGIN_EVENT_204,
   PLUGIN_EVENT_205, PLUGIN_EVENT_206, PLUGIN_EVENT_207, PLUGIN_EVENT_208, PLUGIN_EVENT_209, PLUGIN_EVENT_210,
   PLUGIN_EVENT_211, PLUGIN_EVENT_212, PLUGIN_EVENT_213, PLUGIN_EVENT_214, PLUGIN_EVENT_215, PLUGIN_EVENT_216,
   PLUGIN_EVENT_217, PLUGIN_EVENT_218, PLUGIN_EVENT_219, PLUGIN_EVENT_220, PLUGIN_EVENT_221, PLUGIN_EVENT_222,
   PLUGIN_EVENT_223, PLUGIN_EVENT_224, PLUGIN_EVENT_225, PLUGIN_EVENT_226, PLUGIN_EVENT_227, PLUGIN_EVENT_228,
   PLUGIN_EVENT_229, PLUGIN_EVENT_230, PLUGIN_EVENT_231, PLUGIN_EVENT_232, PLUGIN_EVENT_233, PLUGIN_EVENT_234,
   PLUGIN_EVENT_235, PLUGIN_EVENT_236, PLUGIN_EVENT_237, PLUGIN_EVENT_238, PLUGIN_EVENT_239, PLUGIN_EVENT_240,
   PLUGIN_EVENT_241, PLUGIN_EVENT_242, PLUGIN_EVENT_243, PLUGIN_EVENT_244, PLUGIN_EVENT_245, PLUGIN_EVENT_246,
   PLUGIN_EVENT_247, PLUGIN_EVENT_248, PLUGIN_EVENT_249, PLUGIN_EVENT_250, PLUGIN_EVENT_251, PLUGIN_EVENT_252,
   PLUGIN_EVENT_253, PLUGIN_EVENT_254, PLUGIN_EVENT_255, PLUGIN_EVENT_256, PLUGIN_EVENT_257, PLUGIN_EVENT_258,
   PLUGIN_EVENT_259, PLUGIN_EVENT_260, PLUGIN_EVENT_261, PLUGIN_EVENT_262, PLUGIN_EVENT_263, PLUGIN_EVENT_264,
   PLUGIN_EVENT_265, PLUGIN_EVENT_266, PLUGIN_EVENT_267, PLUGIN_EVENT_268, PLUGIN_EVENT_269, PLUGIN_EVENT_270,
   PLUGIN_EVENT_271, PLUGIN_EVENT_272, PLUGIN_EVENT_273, PLUGIN_EVENT_274, PLUGIN_EVENT_275, PLUGIN_EVENT_276,
   PLUGIN_EVENT_277, PLUGIN_EVENT_278, PLUGIN_EVENT_279, PLUGIN_EVENT_280, PLUGIN_EVENT_281, PLUGIN_EVENT_282,
   PLUGIN_EVENT_283, PLUGIN_EVENT_284, PLUGIN_EVENT_285, PLUGIN_EVENT_286, PLUGIN_EVENT_287, PLUGIN_EVENT_288,
   PLUGIN_EVENT_289, PLUGIN_EVENT_290, PLUGIN_EVENT_291, PLUGIN_EVENT_292, PLUGIN_EVENT_293, PLUGIN_EVENT_294,
   PLUGIN_EVENT_295, PLUGIN_EVENT_296, PLUGIN_EVENT_297, PLUGIN_EVENT_298, PLUGIN_EVENT_299, PLUGIN_EVENT_300,
   PLUGIN_EVENT_301, PLUGIN_EVENT_302, PLUGIN_EVENT_303, PLUGIN_EVENT_304, PLUGIN_EVENT_305, PLUGIN_EVENT_306,
   PLUGIN_EVENT_307, PLUGIN_EVENT_308, PLUGIN_EVENT_309, PLUGIN_EVENT_310, PLUGIN_EVENT_311, PLUGIN_EVENT_312,
   PLUGIN_EVENT_313, PLUGIN_EVENT_314, PLUGIN_EVENT_315, PLUGIN_EVENT_316, PLUGIN_EVENT_317, PLUGIN_EVENT_318,
   PLUGIN_EVENT_319, PLUGIN_EVENT_320, PLUGIN_EVENT_321, PLUGIN_EVENT_322, PLUGIN_EVENT_323, PLUGIN_EVENT_324,
   PLUGIN_EVENT_325, PLUGIN_EVENT_326, PLUGIN_EVENT_327, PLUGIN_EVENT_328, PLUGIN_EVENT_329, PLUGIN_EVENT_330,
   PLUGIN_EVENT_331, PLUGIN_EVENT_332, PLUGIN_EVENT_333, PLUGIN_EVENT_334, PLUGIN_EVENT_335, PLUGIN_EVENT_336,
   PLUGIN_EVENT_337, PLUGIN_EVENT_338, PLUGIN_EVENT_339, PLUGIN_EVENT_340, PLUGIN_EVENT_341, PLUGIN_EVENT_342,
   PLUGIN_EVENT_343, PLUGIN_EVENT_344, PLUGIN_EVENT_345, PLUGIN_EVENT_346, PLUGIN_EVENT_347, PLUGIN_EVENT_348,
   PLUGIN_EVENT_349, PLUGIN_EVENT_350, PLUGIN_EVENT_351, PLUGIN_EVENT_352, PLUGIN_EVENT_353, PLUGIN_EVENT_354,
   PLUGIN_EVENT_355, PLUGIN_EVENT_356, PLUGIN_EVENT_357, PLUGIN_EVENT_358, PLUGIN_EVENT_359, PLUGIN_EVENT_360,
   PLUGIN_EVENT_361, PLUGIN_EVENT_362, PLUGIN_EVENT_363, PLUGIN_EVENT_364, PLUGIN_EVENT_365, PLUGIN_EVENT_366,
   PLUGIN_EVENT_367, PLUGIN_EVENT_368, PLUGIN_EVENT_369, PLUGIN_EVENT_370, PLUGIN_EVENT_371, PLUGIN_EVENT_372,
   PLUGIN_EVENT_373, PLUGIN_EVENT_374, PLUGIN_EVENT_375, PLUGIN_EVENT_376, PLUGIN_EVENT_377, PLUGIN_EVENT_378,
   PLUGIN_EVENT_379, PLUGIN_EVENT_380, PLUGIN_EVENT_381, PLUGIN_EVENT_382, PLUGIN_EVENT_383, PLUGIN_EVENT_384,
   PLUGIN_EVENT_385, PLUGIN_EVENT_386, PLUGIN_EVENT_387, PLUGIN_EVENT_388, PLUGIN_EVENT_389, PLUGIN_EVENT_390,
   PLUGIN_EVENT_391, PLUGIN_EVENT_392, PLUGIN_EVENT_393, PLUGIN_EVENT_394, PLUGIN_EVENT_395, PLUGIN_EVENT_396,
   PLUGIN_EVENT_397, PLUGIN_EVENT_398, PLUGIN_EVENT_399, PLUGIN_EVENT_400, PLUGIN_EVENT_401, PLUGIN_EVENT_402,
   PLUGIN_EVENT_403, PLUGIN_EVENT_404, PLUGIN_EVENT_405, PLUGIN_EVENT_406, PLUGIN_EVENT_407, PLUGIN_EVENT_408,
   PLUGIN_EVENT_409, PLUGIN_EVENT_410, PLUGIN_EVENT_411, PLUGIN_EVENT_412, PLUGIN_EVENT_413, PLUGIN_EVENT_414,
   PLUGIN_EVENT_415, PLUGIN_EVENT_416, PLUGIN_EVENT_417, PLUGIN_EVENT_418, PLUGIN_EVENT_419, PLUGIN_EVENT_420,
   PLUGIN_EVENT_421, PLUGIN_EVENT_422, PLUGIN_EVENT_423, PLUGIN_EVENT_424, PLUGIN_EVENT_425, PLUGIN_EVENT_426,
   PLUGIN_EVENT_427, PLUGIN_EVENT_428, PLUGIN_EVENT_429, PLUGIN_EVENT_430, PLUGIN_EVENT_431, PLUGIN_EVENT_432,
   PLUGIN_EVENT_433, PLUGIN_EVENT_434, PLUGIN_EVENT_435, PLUGIN_EVENT_436, PLUGIN_EVENT_437, PLUGIN_EVENT_438,
   PLUGIN_EVENT_439, PLUGIN_EVENT_440, PLUGIN_EVENT_441, PLUGIN_EVENT_442, PLUGIN_EVENT_443, PLUGIN_EVENT_444,
   PLUGIN_EVENT_445, PLUGIN_EVENT_446, PLUGIN_EVENT_447, PLUGIN_EVENT_448, PLUGIN_EVENT_449, PLUGIN_EVENT_450,
   PLUGIN_EVENT_451, PLUGIN_EVENT_452, PLUGIN_EVENT_453, PLUGIN_EVENT_454, PLUGIN_EVENT_455, PLUGIN_EVENT_456,
   PLUGIN_EVENT_457, PLUGIN_EVENT_458, PLUGIN_EVENT_459, PLUGIN_EVENT_460, PLUGIN_EVENT_461, PLUGIN_EVENT_462,
   PLUGIN_EVENT_463, PLUGIN_EVENT_464, PLUGIN_EVENT_465, PLUGIN_EVENT_466, PLUGIN_EVENT_467, PLUGIN_EVENT_468,
   PLUGIN_EVENT_469, PLUGIN_EVENT_470, PLUGIN_EVENT_471, PLUGIN_EVENT_472, PLUGIN_EVENT_473, PLUGIN_EVENT_474,
   PLUGIN_EVENT_475, PLUGIN_EVENT_476, PLUGIN_EVENT_477, PLUGIN_EVENT_478, PLUGIN_EVENT_479, PLUGIN_EVENT_480,
   PLUGIN_EVENT_481, PLUGIN_EVENT_482, PLUGIN_EVENT_483, PLUGIN_EVENT_484, PLUGIN_EVENT_485, PLUGIN_EVENT_486,
   PLUGIN_EVENT_487, PLUGIN_EVENT_488, PLUGIN_EVENT_489, PLUGIN_EVENT_490, PLUGIN_EVENT_491, PLUGIN_EVENT_492,
   PLUGIN_EVENT_493, PLUGIN_EVENT_494, PLUGIN_EVENT_495, PLUGIN_EVENT_496, PLUGIN_EVENT_497, PLUGIN_EVENT_498,
   PLUGIN_EVENT_499, PLUGIN_EVENT_500;

   /**
    * The event's id, as written after {@code on:}. Fixed for the built-in events; a spare tag (M32c) gets the id of the
    * plugin event it is bound to, once, for the life of the proxy.
    */
   public volatile String id;

   /** Whether a spare tag has been taken; written once, under the lock of bindPluginEvent. */
   private volatile boolean taken;

   TriggerType(String id) {
      this.id = id;
   }

   TriggerType() {
      this.id = this.name().toLowerCase(Locale.ROOT);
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
      return !this.taken && this.isPluginEvent();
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
         if (candidate.isUnboundPluginEvent()) {
            candidate.id = eventId;
            candidate.taken = true;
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