package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.HttpExchange;
import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.BroadcastAction;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ShowMe;
import com.bachcter.velocityconduit.editor.ShowPlan;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.Usefuls;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M40b: <i>Show me</i>. {@code GET /api/show} says who can be shown something: whoever opened Weditor in the game sees it
 * themselves and nobody else; from the console, one of the players online. {@code POST /api/<kind>/<name>/show} plays the
 * part of the definition that can be seen, and answers with its steps so the page can follow them; {@code POST
 * /api/show/stop} ends it. Edit permission; what is played is decided by {@link ShowPlan} alone.
 */
final class ShowRoutes {
   static final String WHO = "/api/show";
   static final String STOP = "/api/show/stop";

   private final WebServer owner;
   private volatile ShowMe showMe;

   ShowRoutes(WebServer owner) {
      this.owner = owner;
   }

   void use(ShowMe showMe) {
      this.showMe = showMe;
   }

   private boolean refused(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canEdit(actor)) {
         this.owner.error(exchange, 403, Text.of("diag.web.youDoHavePermissionUse"));
         return true;
      }
      if (this.showMe == null) {
         this.owner.error(exchange, 409, Text.of("diag.show.nobody"));
         return true;
      }
      return false;
   }

   void who(HttpExchange exchange, EditorActor actor) throws IOException {
      if (this.refused(exchange, actor)) {
         return;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      if (actor.id().equals(WebActors.CONSOLE_ID)) {
         List<Map<String, Object>> players = new ArrayList<>();
         for (LiveFacts.PlayerPlace player : this.owner.live().playersWithServers()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", player.name());
            row.put("server", player.server());
            players.add(row);
         }
         out.put("you", null);
         out.put("players", players);
      } else {
         out.put("you", this.showMe.player(actor.id()).map(Player::getUsername).orElse(null));
         out.put("players", List.of());
      }
      this.owner.send(exchange, 200, out, null);
   }

   /** The one who sees it: a player always themselves, whatever the request says; from the console the player it names. */
   private Optional<Player> viewer(EditorActor actor, Map<String, Object> body) {
      if (!actor.id().equals(WebActors.CONSOLE_ID)) {
         return this.showMe.player(actor.id());
      }
      return this.showMe.player(body.get("player") == null ? "" : String.valueOf(body.get("player")));
   }

   void stop(HttpExchange exchange, EditorActor actor) throws IOException {
      if (this.refused(exchange, actor)) {
         return;
      }

      Optional<Player> viewer = this.viewer(actor, this.owner.objectBody(exchange));
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("stopped", viewer.isPresent() && this.showMe.stop(viewer.get().getUniqueId()));
      this.owner.send(exchange, 200, out, null);
   }

   void show(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      if (this.refused(exchange, actor)) {
         return;
      }

      Map<String, Object> body = this.owner.objectBody(exchange);
      Optional<Player> viewer = this.viewer(actor, body);
      if (viewer.isEmpty()) {
         this.owner.error(exchange, 409, Text.of("diag.show.nobody"));
         return;
      }

      EditorBrowser.Showing showing;
      try {
         showing = this.owner.browser.showing(actor, kind, name, body.get("part") == null ? "" : String.valueOf(body.get("part")));
      } catch (ShowPlan.NotShown error) {
         this.owner.error(exchange, 422, error.text());
         return;
      } catch (EditorBrowser.EditorOperationException error) {
         this.owner.error(exchange, 404, error.text());
         return;
      } catch (EditorService.EditorPermissionException error) {
         throw error;
      } catch (Exception error) {
         this.owner.error(exchange, 422, Text.of("diag.show.faulty"));
         return;
      }

      ShowPlan plan = showing.plan();
      if (!plan.steps().isEmpty()) {
         if (!this.showMe.ready(actor.id())) {
            this.owner.error(exchange, 429, Text.of("diag.show.soon"));
            return;
         }

         if (actor.id().equals(WebActors.CONSOLE_ID)) {
            // someone who did not ask for it is told what they are looking at
            viewer.get().sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(viewer.get(), "chat.show.forYou"), NamedTextColor.GRAY)));
         }
         this.showMe.start(viewer.get(), plan);
      }
      this.owner.send(exchange, 200, answer(viewer.get().getUsername(), showing), null);
   }

   private static Map<String, Object> answer(String player, EditorBrowser.Showing showing) {
      ShowPlan plan = showing.plan();
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("player", player);
      out.put("fromDraft", showing.fromDraft());
      out.put("part", plan.part());
      out.put("parts", plan.parts());
      List<Map<String, Object>> steps = new ArrayList<>();
      for (ShowPlan.Step step : plan.steps()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("type", step.type());
         row.put("everyone", step.action() instanceof BroadcastAction); // a real run shows it to more than this player
         row.put("wait", step.isWait() ? step.previewMillis() : 0L);
         // how long it takes in a real run, when the preview makes it shorter
         row.put("really", step.cut() ? step.millis() : null);
         steps.add(row);
      }
      out.put("steps", steps);
      List<Map<String, Object>> leftOut = new ArrayList<>();
      for (ShowPlan.LeftOut one : plan.leftOut()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("type", one.type());
         row.put("line", one.line());
         leftOut.add(row);
      }
      out.put("leftOut", leftOut);
      out.put("examples", plan.examples());
      return out;
   }
}
