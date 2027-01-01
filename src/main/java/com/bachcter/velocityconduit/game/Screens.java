package com.bachcter.velocityconduit.game;

import com.velocitypowered.api.proxy.Player;
import io.netty.channel.Channel;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;

/**
 * M43f: menus, sidebars, dialogs and books on the players' screens, and what is known of their game. It stands in a player's
 * way only while something loaded needs that ({@link #want}), when they may look at such things in Weditor, or from the first
 * thing that is shown to them.
 */
public final class Screens {
   private static final Screens ALL = new Screens();
   private final Map<Player, Line> lines = new ConcurrentHashMap<>();
   private volatile boolean wanted;

   private Screens() {
   }

   public static Screens all() {
      return ALL;
   }

   /** Why something cannot be shown to a player. */
   public enum Trouble {
      /** This Velocity is built differently inside; {@link #missing} says how. */
      VELOCITY,
      /** The version of the player's game is not in our table. */
      VERSION
   }

   /** What this Velocity lacks, or null. */
   public static String missing() {
      return Door.reason();
   }

   /** Null when all is well. */
   public Trouble trouble(Player player) {
      return Door.reason() != null ? Trouble.VELOCITY : GameTable.of(player.getProtocolVersion().getProtocol()) == null ? Trouble.VERSION : null;
   }

   /** Whether anything loaded reads along: if so, every player who is here or comes gets a line. */
   public void want(boolean wanted, Collection<Player> online) {
      this.wanted = wanted;
      if (wanted) {
         online.forEach(this::line);
      }
   }

   /**
    * A player is about to come in.
    *
    * @param shows whether they may have a sidebar shown to themselves before any is loaded: then what the server shows has to be
    *              known from here on, or it would not come back
    */
   public void arrives(Player player, boolean shows) {
      if (this.wanted || shows) {
         this.line(player);
      }
   }

   public void left(Player player) {
      this.lines.remove(player);
   }

   /** Takes everything off the screens and gets out of the way: the plugin ends. */
   public void stop() {
      this.wanted = false;
      this.lines.forEach((player, line) -> line.run(() -> {
         line.closeMenu(null);
         line.clearSidebar();
         line.leave();
      }));
      this.lines.clear();
   }

   /** The line of a player, laid now if there is none; null when there can be none. */
   private Line line(Player player) {
      Line known = this.lines.get(player);
      if (known != null) {
         return known;
      }

      Channel channel = Door.channel(player);
      GameTable table = channel == null || !channel.isActive() ? null : GameTable.of(player.getProtocolVersion().getProtocol());
      if (table == null) {
         return null;
      }

      Line line = new Line(player, table);
      Line other = this.lines.putIfAbsent(player, line);
      if (other != null) {
         return other;
      }

      Runnable lay = () -> {
         if (channel.pipeline().get(Door.HANDLER) != null && channel.pipeline().get(Line.NAME) == null) {
            channel.pipeline().addBefore(Door.HANDLER, Line.NAME, line);
         } else {
            this.lines.remove(player, line);
         }
      };
      if (channel.eventLoop().inEventLoop()) {
         lay.run();
      } else {
         channel.eventLoop().execute(lay);
      }
      channel.closeFuture().addListener(closed -> this.lines.remove(player, line));
      return line;
   }

   /** Does it on the player's own thread, once the line is laid. */
   private boolean at(Player player, Consumer<Line> work) {
      Line line = this.line(player);
      Channel channel = line == null ? null : Door.channel(player);
      if (channel == null) {
         return false;
      }

      channel.eventLoop().execute(() -> line.run(() -> work.accept(line)));
      return true;
   }

   // ---- what is shown

   /** Whether the server behind has a menu of its own open there. */
   public boolean hasServerMenu(Player player) {
      Line line = this.lines.get(player);
      return line != null && line.hasServerWindow();
   }

   /** Whether the server behind shows a sidebar of its own there. */
   public boolean hasServerSidebar(Player player) {
      Line line = this.lines.get(player);
      return line != null && line.hasServerSidebar();
   }

   /** Whether the player's game knows an item of that name. */
   public boolean hasItem(Player player, String name) {
      GameTable table = GameTable.of(player.getProtocolVersion().getProtocol());
      return table != null && table.item(name) != null;
   }

   /** Opens it. @return false when it cannot be shown to this player */
   public boolean menu(Player player, MenuLook look, MenuLook.Ears ears) {
      return this.at(player, line -> line.menu(look, ears));
   }

   /** What the menu of these ears looks like now; nothing happens when it is closed. */
   public void changeMenu(Player player, MenuLook.Ears ears, MenuLook look) {
      this.at(player, line -> line.changeMenu(ears, look));
   }

   /** @param ears whose menu; null for whichever of ours is open */
   public void closeMenu(Player player, MenuLook.Ears ears) {
      this.at(player, line -> line.closeMenu(ears));
   }

   /** Closes any window, the server's as well. */
   public void closeEverything(Player player) {
      this.at(player, Line::closeEverything);
   }

   /** Shows these lines, in place of those that are there. */
   public boolean sidebar(Player player, Component title, List<Component> lines) {
      return this.at(player, line -> line.sidebar(title, lines));
   }

   /** What the server behind shows there comes back. */
   public void clearSidebar(Player player) {
      if (this.lines.containsKey(player)) {
         this.at(player, Line::clearSidebar);
      }
   }

   /** Whether the player's game has dialogs of its own. */
   public boolean hasDialogs(Player player) {
      GameTable table = Door.reason() != null ? null : GameTable.of(player.getProtocolVersion().getProtocol());
      return table != null && table.has(GameTable.Packet.SHOW_DIALOG);
   }

   public boolean dialog(Player player, DialogLook look, DialogLook.Ears ears) {
      return this.at(player, line -> line.dialog(look, ears));
   }

   public boolean book(Player player, BookLook look) {
      return this.at(player, line -> line.book(look));
   }

   // ---- what is known

   /** Milliseconds since the player last did something; -1 when nobody reads along. */
   public long idleMillis(Player player) {
      Line line = this.lines.get(player);
      return line == null ? -1L : line.idleMillis();
   }

   /** The player did something the game does not tell us here: a command, a chat message. */
   public void active(Player player) {
      Line line = this.lines.get(player);
      if (line != null) {
         line.active();
      }
   }

   /** -1 when it is not known. */
   public float health(Player player) {
      Line line = this.lines.get(player);
      return line == null ? -1.0F : line.health();
   }

   /** {@code survival}, {@code creative}, {@code adventure} or {@code spectator}; null when it is not known. */
   public String gameMode(Player player) {
      Line line = this.lines.get(player);
      int mode = line == null ? -1 : line.gameMode();
      return mode < 0 || mode >= MODES.size() ? null : MODES.get(mode);
   }

   public static final List<String> MODES = List.of("survival", "creative", "adventure", "spectator");

   /** As the server behind names it, {@code minecraft:the_nether}; null when it is not known. */
   public String world(Player player) {
      Line line = this.lines.get(player);
      return line == null ? null : line.world();
   }
}
