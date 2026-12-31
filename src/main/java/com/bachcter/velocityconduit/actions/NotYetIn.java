package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * M43e: while the event {@code login} runs, the player's game cannot show anything yet: the proxy has only just learned who
 * they are. What would be shown to them then is left out; after a pause that is long enough they are in, and it is shown.
 */
public final class NotYetIn {
   /** The event during which nobody is in yet. */
   public static final String EVENT = "login";

   private NotYetIn() {
   }

   /** Whether this action is left out, because its player is not in yet. */
   static boolean leavesOut(ActionSequence.Step step, ExecutionContext context) {
      Player player = context.player();
      return player != null && step.to() == null && EVENT.equals(context.argument("trigger")) && needsTheirGame(step.action()) && player.getCurrentServer().isEmpty();
   }

   private static boolean needsTheirGame(Action action) {
      return action instanceof MessageSelfAction || action instanceof ActionBarAction || action instanceof TitleAction || action instanceof ClearTitleAction
         || action instanceof BossBarAction || action instanceof ClearBossbarAction || action instanceof SoundAction || action instanceof StopSoundAction
         || action instanceof ClearChatAction || action instanceof TablistAction || action instanceof SuggestionsAction || action instanceof ServerLinksAction
         || action instanceof ResourcePackAction || action instanceof SetCookieAction || action instanceof TransferAction || action instanceof ConnectAction
         || action instanceof AnimationAction || action instanceof MenuAction || action instanceof DialogAction || action instanceof SidebarAction || action instanceof BookAction || action instanceof CommandAction command && command.mode() != CommandAction.Mode.CONSOLE;
   }

   /** The types of the actions that would be left out, for a warning when the trigger is loaded. What follows a pause is not among them. */
   public static Set<String> types(ActionSequence list) {
      Set<String> types = new TreeSet<>();
      collect(list.steps(), types);
      return types;
   }

   /** Up to the first pause: what follows it may well be in time. */
   private static void collect(List<ActionSequence.Step> steps, Set<String> types) {
      for (ActionSequence.Step step : steps) {
         if (step.isDelay()) {
            return;
         }

         if (step.action() instanceof FlowAction flow && !flow.runsWhenPressed()) {
            for (ActionSequence inside : flow.lists()) {
               collect(inside.steps(), types);
            }
         } else if (step.to() == null && needsTheirGame(step.action())) {
            types.add(ActionNames.typeOf(step.action()));
         }
      }
   }
}
