package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.addon.PluginAction;
import java.util.Locale;

/**
 * The {@code type:} an action is written as in the YAML, for the places that hold only the built action: the log, the run
 * history, the failure placeholders and the previews.
 */
public final class ActionNames {
   private ActionNames() {
   }

   public static String typeOf(Action action) {
      if (action instanceof CommandAction command) {
         return command.mode() == CommandAction.Mode.CONSOLE ? "console_command" : "player_command";
      }

      if (action instanceof RunTriggerAction) {
         return "run_trigger";
      }

      if (action instanceof RunRandomAction) {
         return "run_random";
      }

      if (action instanceof MessageSelfAction) {
         return "message";
      }

      if (action instanceof SetVarAction) {
         return "set_var";
      }

      if (action instanceof ClearTitleAction) {
         return "clear_title";
      }

      if (action instanceof ResourcePackAction) {
         return "resource_pack";
      }

      // M43d
      if (action instanceof WaitForAction) {
         return "wait_for";
      }

      if (action instanceof ForEachAction) {
         return "for_each";
      }

      if (action instanceof ServerListAction servers) {
         return servers.adds() ? "add_server" : "remove_server";
      }

      if (action instanceof SetGlobalAction || action instanceof StopSoundAction || action instanceof ClearChatAction || action instanceof ClearBossbarAction
         || action instanceof PluginMessageAction || action instanceof ServerLinksAction || action instanceof SetCookieAction || action instanceof ServerCommandAction
         || action instanceof CloseMenuAction || action instanceof ClearSidebarAction) {
         String words = action.getClass().getSimpleName().replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
         return words.substring(0, words.length() - "_action".length());
      }

      // M32d: another plugin's action is named by the type it was written as
      if (action instanceof PluginAction plugin) {
         return plugin.type();
      }

      // the other classes spell their type
      String name = action.getClass().getSimpleName();
      return name.endsWith("Action") ? name.substring(0, name.length() - "Action".length()).toLowerCase(Locale.ROOT) : name;
   }

   /** The same, and where a player's command runs when that is not the proxy: {@code player_command (backend)}. */
   public static String describe(Action action) {
      boolean backend = action instanceof CommandAction command && command.mode() == CommandAction.Mode.PLAYER_BACKEND;
      return backend ? typeOf(action) + " (backend)" : typeOf(action);
   }
}
