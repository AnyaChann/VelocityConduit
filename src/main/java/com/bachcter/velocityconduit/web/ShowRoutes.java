package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.HttpExchange;
import com.velocitypowered.api.proxy.Player;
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
 * part of the definition that can be seen, and answers with its steps so the page can follow them; with {@code simulate} it
 * only answers, and the page plays them on a screen it draws. {@code POST /api/show/try} plays {@code actions} that are in
 * no definition yet, and {@code POST /api/show/stop} ends it. Edit permission; what is played is decided by {@link ShowPlan}
 * alone.
 */
final class ShowRoutes {
   static final String WHO = "/api/show";
   static final String STOP = "/api/show/stop";
   static final String TRY = "/api/show/try";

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
      return false;
   }

   private boolean nobody(HttpExchange exchange, Optional<Player> viewer) throws IOException {
      if (viewer.isEmpty()) {
         this.owner.error(exchange, 409, Text.of("diag.show.nobody"));
      }
      return viewer.isEmpty();
   }

   void who(HttpExchange exchange, EditorActor actor) throws IOException {
      if (this.refused(exchange, actor) || this.showMe == null && this.nobody(exchange, Optional.empty())) {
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
      if (this.showMe == null) {
         return Optional.empty();
      }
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

   /** Someone who did not ask for it is told what they are looking at. */
   private static void tell(EditorActor actor, Player viewer) {
      if (actor.id().equals(WebActors.CONSOLE_ID)) {
         viewer.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(viewer, "chat.show.forYou"), NamedTextColor.GRAY)));
      }
   }

   void tryOut(HttpExchange exchange, EditorActor actor) throws IOException {
      if (this.refused(exchange, actor)) {
         return;
      }

      Map<String, Object> body = this.owner.objectBody(exchange);
      Optional<Player> viewer = this.viewer(actor, body);
      if (this.nobody(exchange, viewer)) {
         return;
      }
      if (!this.showMe.mayTry(actor.id())) {
         this.owner.error(exchange, 429, Text.of("diag.show.soon"));
         return;
      }

      ShowPlan plan;
      try {
         plan = this.owner.browser.showing(actor, DefinitionRoutes.entries(body.get("actions")));
      } catch (ShowPlan.NotShown error) {
         this.owner.error(exchange, 422, error.text());
         return;
      } catch (EditorBrowser.EditorOperationException error) {
         this.owner.error(exchange, 422, error.text());
         return;
      }

      if (!this.showMe.showing(viewer.get().getUniqueId())) {
         tell(actor, viewer.get()); // not after every change
      }
      this.showMe.start(viewer.get(), plan);
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("player", viewer.get().getUsername());
      out.put("examples", plan.examples());
      this.owner.send(exchange, 200, out, null);
   }

   void show(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      if (this.refused(exchange, actor)) {
         return;
      }

      Map<String, Object> body = this.owner.objectBody(exchange);
      boolean simulate = Boolean.TRUE.equals(body.get("simulate"));
      Optional<Player> viewer = simulate ? Optional.empty() : this.viewer(actor, body);
      if (!simulate && this.nobody(exchange, viewer)) {
         return;
      }

      EditorBrowser.Showing showing;
      try {
         showing = this.owner.browser.showing(actor, kind, name, body.get("part") == null ? "" : String.valueOf(body.get("part")), taken(body.get("choices")));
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
      if (viewer.isPresent() && !plan.steps().isEmpty()) {
         if (!this.showMe.ready(actor.id())) {
            this.owner.error(exchange, 429, Text.of("diag.show.soon"));
            return;
         }

         tell(actor, viewer.get());
         this.showMe.start(viewer.get(), plan);
      }
      this.owner.send(exchange, 200, answer(viewer.map(Player::getUsername).orElse(null), showing), null);
   }

   /** Which branches are asked for: the place of an action, and the number of its branch from 0. What is no such thing is left aside. */
   private static Map<String, Integer> taken(Object raw) {
      Map<String, Integer> out = new LinkedHashMap<>();
      if (raw instanceof Map<?, ?> map) {
         map.forEach((at, one) -> {
            if (one instanceof Number number) {
               out.put(String.valueOf(at), number.intValue());
            }
         });
      }
      return out;
   }

   /** With {@code values}, what the run itself puts into its texts: null stands for the player who sees it. */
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
         row.put("everyone", step.forOthers()); // a real run shows it to more than this player
         row.put("wait", step.isWait() ? step.previewMillis() : 0L);
         row.put("shown", step.isWait() ? 0L : step.previewMillis()); // 0: it does not say, or only its text does
         row.put("joins", step.joins());
         // how long it takes in a real run, when the preview makes it shorter
         row.put("really", step.cut() ? step.millis() : null);
         row.put("fields", step.fields());
         if (!step.values().isEmpty()) {
            row.put("values", step.values());
         }
         if (!step.pieces().isEmpty()) {
            row.put("pieces", step.pieces());
         }
         steps.add(row);
      }
      out.put("steps", steps);
      List<Map<String, Object>> leftOut = new ArrayList<>();
      for (ShowPlan.LeftOut one : plan.leftOut()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("type", one.type());
         row.put("line", one.line());
         if (one.branches() > 0) {
            row.put("branches", one.branches());
         }
         if (one.pressed()) {
            row.put("pressed", true);
         }
         leftOut.add(row);
      }
      out.put("leftOut", leftOut);
      List<Map<String, Object>> choices = new ArrayList<>();
      for (ShowPlan.Choice choice : plan.choices()) {
         List<Map<String, Object>> branches = new ArrayList<>();
         for (ShowPlan.Branch branch : choice.branches()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", branch.key());
            if (branch.conditions() != null) {
               row.put("conditions", EditorBrowser.webValue(branch.conditions()));
            }
            if (branch.weight() != null) {
               row.put("weight", branch.weight());
            }
            branches.add(row);
         }
         choices.add(Map.of("at", choice.at(), "type", choice.type(), "taken", choice.taken(), "branches", branches));
      }
      out.put("choices", choices);
      out.put("examples", plan.examples());
      out.put("values", plan.filled());
      return out;
   }
}
