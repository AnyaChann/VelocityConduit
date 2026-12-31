package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * M43d: {@code to}, the players an action is for, and {@code players} of {@code for_each}: the player it runs for, everybody
 * on their server or on one that is named, everybody, everybody with a permission, or one player by name.
 */
public final class Recipients {
   public enum Who {
      PLAYER, SERVER, EVERYONE, PERMISSION, NAMED
   }

   public static final Recipients SELF = new Recipients(Who.PLAYER, "", List.of());
   public static final Recipients EVERYONE = new Recipients(Who.EVERYONE, "", List.of());

   private final Who who;
   /** The server, the permission or the name; empty for the server the player is on. Placeholders are filled at the last moment. */
   private final String what;
   private final List<CommandParameter> parameters;

   private Recipients(Who who, String what, List<CommandParameter> parameters) {
      this.who = who;
      this.what = what;
      this.parameters = parameters;
   }

   /**
    * @param without a player: true where the list runs for the proxy, so that there is no player it could be about
    * @return null after reporting what is wrong
    */
   static Recipients read(Object raw, String key, List<CommandParameter> parameters, boolean without, ActionParser.ActionLocation at, Problems problems) {
      String text = raw instanceof Map || raw instanceof List || raw == null ? "" : String.valueOf(raw).trim();
      Recipients found = of(text, parameters);
      if (found == null) {
         problems.error(at.where(), Text.of("diag.actionParser.toInvalid", "key", key, "raw", raw), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
         return null;
      }

      if (without && (found.who == Who.PLAYER || found.who == Who.SERVER && found.what.isEmpty())) {
         problems.error(at.where(), Text.of("diag.actionParser.toNeedsPlayer", "key", key, "raw", text), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
         return null;
      }

      if (without) {
         CommandValidator.rejectPlayerPlaceholders(found.what, key, at.where(), problems);
      }

      CommandValidator.warnUnknownPlaceholders(found.what, parameters, key, at.where(), problems);
      return found;
   }

   /** What the text says, or null when it says nothing known. */
   static Recipients of(String text, List<CommandParameter> parameters) {
      switch (text.toLowerCase(Locale.ROOT)) {
         case "player" -> {
            return SELF;
         }
         case "server" -> {
            return new Recipients(Who.SERVER, "", List.of());
         }
         case "everyone" -> {
            return EVERYONE;
         }
         default -> {
            int colon = text.indexOf(':');
            String what = text.substring(colon + 1).trim();
            // %var:friend% has a colon of its own
            if (colon > 0 && text.indexOf('%') != 0 && !what.isEmpty()) {
               Who who = switch (text.substring(0, colon).trim().toLowerCase(Locale.ROOT)) {
                  case "server" -> Who.SERVER;
                  case "permission" -> Who.PERMISSION;
                  case "player" -> Who.NAMED;
                  default -> null;
               };
               return who == null ? null : new Recipients(who, what, List.copyOf(parameters));
            }

            return text.indexOf('%') == 0 && text.length() > 2 ? new Recipients(Who.NAMED, text, List.copyOf(parameters)) : null;
         }
      }
   }

   public Who who() {
      return this.who;
   }

   /** The server, permission or name as written; empty for the others. */
   public String what() {
      return this.what;
   }

   /** Whether somebody else than the player it runs for can be meant. */
   public boolean others() {
      return this.who != Who.PLAYER;
   }

   /** Whether it can be more than one. */
   public boolean many() {
      return this.who != Who.PLAYER && this.who != Who.NAMED;
   }

   /** As it is written in a file. */
   public String text() {
      return switch (this.who) {
         case PLAYER -> "player";
         case EVERYONE -> "everyone";
         case SERVER -> this.what.isEmpty() ? "server" : "server:" + this.what;
         case PERMISSION -> "permission:" + this.what;
         case NAMED -> this.what.indexOf('%') == 0 ? this.what : "player:" + this.what;
      };
   }

   /**
    * Who it is at this moment.
    *
    * @throws FlowAction.Failed when the player or the server that is named is not there
    */
   public List<Player> find(ExecutionContext context) {
      Player self = context.player();
      if (this.who == Who.PLAYER) {
         return self == null ? List.of() : List.of(self);
      }

      if (this.who == Who.NAMED) {
         String name = context.fill(this.what, this.parameters).trim();
         Optional<Player> found = name.isEmpty() ? Optional.empty() : proxy().getPlayer(name);
         return List.of(found.orElseThrow(() -> new FlowAction.Failed(Text.of("runtime.to.notHere", "name", name))));
      }

      Predicate<Player> meant = this.meant(context);
      return proxy().getAllPlayers().stream().filter(meant).toList();
   }

   /** The same as a question about one player, for what goes on for a while and for players who come later. */
   public Predicate<Player> meant(ExecutionContext context) {
      switch (this.who) {
         case EVERYONE -> {
            return any -> true;
         }
         case PERMISSION -> {
            String permission = context.fill(this.what, this.parameters).trim();
            return one -> one.hasPermission(permission);
         }
         case SERVER -> {
            String server = this.what.isEmpty() ? serverOf(context.player()) : context.fill(this.what, this.parameters).trim();
            if (server == null) {
               return any -> false;
            }

            if (!this.what.isEmpty() && proxy().getServer(server).isEmpty()) {
               throw new FlowAction.Failed(Text.of("runtime.connect.unknownServer", "server", server));
            }

            return one -> server.equalsIgnoreCase(serverOf(one));
         }
         case NAMED -> {
            String name = context.fill(this.what, this.parameters).trim();
            return one -> name.equalsIgnoreCase(one.getUsername());
         }
         default -> {
            Player self = context.player();
            return one -> one == self;
         }
      }
   }

   private static String serverOf(Player player) {
      return player == null ? null : player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
   }

   private static ProxyServer proxy() {
      return VelocityConduit.instance.getProxy();
   }

   @Override
   public String toString() {
      return this.text();
   }
}
