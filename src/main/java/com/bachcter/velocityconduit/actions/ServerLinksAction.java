package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.util.ServerLink;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** M43d: the links of the pause menu (Minecraft 1.21 and newer). They take the place of those shown before. */
public final class ServerLinksAction implements OutcomeAction {
   static final int MIN_PROTOCOL = 767;

   /** One link: its label (or the name of one the game itself translates) and its address. */
   public record Link(String label, String url) {
      /** {@code Website | https://example.com}; null when it is not written like that. */
      public static Link read(String line) {
         int bar = line.lastIndexOf('|');
         if (bar < 0) {
            return null;
         }

         String label = line.substring(0, bar).trim(), url = line.substring(bar + 1).trim();
         return label.isEmpty() || url.isEmpty() ? null : new Link(label, url);
      }

      /** The game's own kind of link with that name ({@code bug_report}, {@code website}), or null. */
      ServerLink.Type type() {
         for (ServerLink.Type type : ServerLink.Type.values()) {
            if (type.name().equals(this.label.toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_'))) {
               return type;
            }
         }

         return null;
      }
   }

   private final List<Link> links;
   private final List<CommandParameter> parameters;

   public ServerLinksAction(List<Link> links, List<CommandParameter> parameters) {
      this.links = List.copyOf(links);
      this.parameters = List.copyOf(parameters);
   }

   /** Whether a client opens it. */
   static boolean isAddress(String url) {
      try {
         URI uri = new URI(url);
         return uri.getHost() != null && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
      } catch (java.net.URISyntaxException e) {
         return false;
      }
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      return CompletableFuture.completedFuture(this.send(context));
   }

   private ActionOutcome send(ExecutionContext context) {
      var player = context.receiver();
      if (com.bachcter.velocityconduit.triggers.TriggerManager.protocol(player) < MIN_PROTOCOL) {
         return ActionOutcome.failure(Text.of("runtime.oldClient", "version", "1.21"));
      }

      List<ServerLink> filled = new ArrayList<>();
      for (Link link : this.links) {
         String url = context.fill(link.url(), this.parameters).trim();
         if (!isAddress(url)) {
            return ActionOutcome.failure(Text.of("runtime.serverLinks.badUrl", "url", url));
         }

         ServerLink.Type type = link.type();
         filled.add(type != null ? ServerLink.serverLink(type, url) : ServerLink.serverLink(context.shown(link.label(), this.parameters), url));
      }

      player.setServerLinks(filled);
      return ActionOutcome.success();
   }
}
