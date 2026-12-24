package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.plugin.PluginContainer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * M38c: NuVotifier. A proxy event for each vote a voting site sends, {@code nuvotifier_vote}: the voter is often offline,
 * and the name is whatever they typed on that site. NuVotifier is not on a repository this build can reach, so its one
 * Velocity event is read by reflection (as checked in 2.7.3).
 */
public final class NuVotifierIntegration extends PluginApiIntegration {
   public static final String ID = "nuvotifier";
   static final String VOTER = "vote_player";
   static final String SITE = "vote_site";

   private volatile Bound bound;

   private record Bound(Class<?> event, Method vote, Method username, Method service) {
   }

   public NuVotifierIntegration() {
      super(ID, "NuVotifier", ID);
   }

   @Override
   protected String connect(Context context, PluginContainer container) throws ReflectiveOperationException {
      Object instance = container.getInstance().orElse(null);
      if (instance == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      Class<?> event = Class.forName("com.vexsoftware.votifier.velocity.event.VotifierEvent", false, instance.getClass().getClassLoader());
      Method vote = event.getMethod("getVote");
      this.bound = new Bound(event, vote, vote.getReturnType().getMethod("getUsername"), vote.getReturnType().getMethod("getServiceName"));
      return null;
   }

   @Override
   @SuppressWarnings({"unchecked", "rawtypes"}) // the optional plugin's event class is found by name at run time, so the handler is registered with a raw type
   protected void listen(Context context, Services services) {
      Bound found = this.bound;
      if (found == null) {
         return;
      }

      EventHandler<Object> handler = fired -> {
         if (!found.event().isInstance(fired) || !this.active()) {
            return;
         }

         try {
            Object vote = found.vote().invoke(fired);
            if (vote != null) {
               services.events().proxy(TriggerType.NUVOTIFIER_VOTE, Map.of(VOTER, text(found.username().invoke(vote)), SITE, text(found.service().invoke(vote))));
            }
         } catch (InvocationTargetException e) {
            this.failed(e.getCause() == null ? e : e.getCause());
         } catch (Exception | LinkageError e) {
            this.failed(e);
         }
      };
      context.proxy().getEventManager().register(context.plugin(), (Class)found.event(), handler);
   }

   private static String text(Object value) {
      return value == null ? "" : value.toString().trim();
   }

   @Override
   public List<TriggerEventRegistry.Event> events() {
      return List.of(TriggerEventRegistry.Event.of("nuvotifier_vote", TriggerType.NUVOTIFIER_VOTE, TriggerEventRegistry.ExecutionContext.PROXY,
            TriggerEventRegistry.Capability.EVENT_SOURCE)
         .shown("Someone votes for the server",
            "When a voting site tells NuVotifier about a vote. %vote_player% is the name typed on the site, %vote_site% the site. The voter may be offline, so it runs once for the proxy. Needs NuVotifier.", "The network")
         .from("NuVotifier")
         .needing(ID)
         .withExample("vote-thanks:\n  on: nuvotifier_vote\n  actions:\n    - type: broadcast\n      message: \"<green>%vote_player% voted on %vote_site%. Thank you!\"")
         .providing(VOTER, SITE));
   }
}
