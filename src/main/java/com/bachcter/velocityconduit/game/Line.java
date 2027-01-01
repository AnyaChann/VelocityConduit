package com.bachcter.velocityconduit.game;

import com.bachcter.velocityconduit.game.GameTable.Packet;
import com.velocitypowered.api.proxy.Player;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufHolder;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;

/**
 * M43f: stands between one player's game and Velocity. It reads along what both say, and it holds what VelocityConduit itself
 * shows there: a menu, a sidebar, a dialog, a book. What belongs to those goes no further; all else passes untouched.
 *
 * <p>The state is only changed on the player's own thread; {@link #run} brings work there. What others may ask is volatile.
 */
final class Line extends ChannelDuplexHandler {
   static final String NAME = "velocityconduit-game";
   /** The server is asked for the player's own items at most this often. */
   private static final long ASK_MILLIS = 250;
   /** By then the server has answered. */
   private static final long ANSWERED_MILLIS = 1_200;
   /** After joining, the game first puts up its own screen of waiting. */
   private static final long SETTLE_MILLIS = 600;
   private static final int MODE_CHANGED = 3;
   private static final long ARRIVAL_MILLIS = 3_000;
   /** So many blocks at once are no steps. */
   private static final double TELEPORT = 10;

   /** So many dialogs of one player can still be answered: one is on the screen, some answers may be on their way. */
   private static final int DIALOGS = 4;

   private record Asked(DialogLook look, DialogLook.Ears ears) {
   }

   /** What is shown as soon as the player is on a server. @param ears whose menu it is; null for a dialog or a book */
   private record Waiting(Runnable work, MenuLook.Ears ears) {
   }

   private final Player player;
   private final GameTable table;
   private ChannelHandlerContext context;
   private boolean playing;
   private boolean unsent;

   private MenuView menu;
   private Waiting waiting;
   private int arrivals;
   /** The window we closed last: the game may still speak of it. */
   private int past = -1;
   private int menus;
   /** Something of ours lies where the player's own items are: they have to be asked for when it goes. */
   private boolean borrowed;
   private volatile int serverWindow;
   private long asked;
   private boolean asking;
   private int asks;

   private SidebarView sidebar;
   private Component sidebarTitle;
   private List<Component> sidebarLines;
   private int sidebars;
   private volatile String serverSidebar;

   private final Map<String, Asked> dialogs = new LinkedHashMap<>();
   private int dialogCount;

   /** Which of the nine slots is in the hand; -1 while it is not known. */
   private int held = -1;
   private double x, y, z;
   private float yaw, pitch;
   private long arrived = System.nanoTime() - TimeUnit.HOURS.toNanos(1);
   private volatile long active = System.nanoTime();
   private volatile float health = -1;
   private volatile int gameMode = -1;
   private volatile String world;

   Line(Player player, GameTable table) {
      this.player = player;
      this.table = table;
   }

   GameTable table() {
      return this.table;
   }

   // ---- what others may ask

   /** Milliseconds since the player last moved, looked around or did something. */
   long idleMillis() {
      return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - this.active);
   }

   void active() {
      this.active = System.nanoTime();
   }

   /** -1 while it is not known. */
   float health() {
      return this.health;
   }

   /** -1 while it is not known. */
   int gameMode() {
      return this.gameMode;
   }

   /** Null while it is not known. */
   String world() {
      return this.world;
   }

   /** Whether the server behind has a menu of its own open there. */
   boolean hasServerWindow() {
      return this.serverWindow != 0;
   }

   boolean hasServerSidebar() {
      return this.serverSidebar != null;
   }

   // ---- on and off

   @Override
   public void handlerAdded(ChannelHandlerContext context) {
      this.context = context;
      this.playing = Door.isPlaying(this.player);
   }

   @Override
   public void handlerRemoved(ChannelHandlerContext context) {
      this.gone();
   }

   @Override
   public void channelInactive(ChannelHandlerContext context) {
      this.gone();
      context.fireChannelInactive();
   }

   /** Out of the player's way for good. */
   void leave() {
      this.flush();
      this.context.pipeline().remove(this);
   }

   private void gone() {
      this.playing = false;
      this.dropWaiting();
      this.sidebar = null;
      this.sidebarLines = null;
      this.endMenu(false);
   }

   /** Does it on the player's own thread, and sends what came of it. */
   void run(Runnable work) {
      ChannelHandlerContext context = this.context;
      if (context == null || context.isRemoved()) {
         return;
      }

      if (context.executor().inEventLoop()) {
         work.run();
         this.flush();
      } else {
         context.executor().execute(() -> {
            if (!context.isRemoved()) {
               work.run();
               this.flush();
            }
         });
      }
   }

   private void flush() {
      if (this.unsent) {
         this.unsent = false;
         this.context.flush();
      }
   }

   /** To the player's game. Outside of playing its packets have other numbers, so nothing is sent then. */
   void send(Out packet) {
      if (this.playing) {
         this.unsent = true;
         this.context.write(packet.bytes(), this.context.voidPromise());
      } else {
         packet.bytes().release();
      }
   }

   /** To Velocity and the server behind, as if the player's game had said it. */
   private void say(ByteBuf packet) {
      if (this.playing) {
         this.context.fireChannelRead(packet);
      } else {
         packet.release();
      }
   }

   // ---- what the game says

   @Override
   public void channelRead(ChannelHandlerContext context, Object message) {
      boolean ours = false;
      if (this.playing) {
         try {
            if (!(message instanceof ByteBuf) && Door.kind(message) == Door.Kind.ANSWER && message instanceof ByteBufHolder) {
               ours = this.answered(new In(((ByteBufHolder)message).content()));
            } else {
               In packet = this.read(message, false);
               ours = packet != null && this.heard(packet);
            }
         } catch (IndexOutOfBoundsException e) {
            // not as we know it: whoever it is for shall look at it
         }
      }

      if (ours) {
         ReferenceCountUtil.release(message);
         this.flush();
      } else {
         context.fireChannelRead(message);
      }
   }

   /** What a packet holds, also when another plugin has made it something else than bytes; null when it is none we look at. */
   private In read(Object message, boolean told) {
      ByteBuf bytes = message instanceof ByteBuf ? (ByteBuf)message : Door.bytes(message, this.table, told);
      return bytes == null ? null : new In(bytes);
   }

   private boolean heard(In packet) {
      int id = packet.number();
      if (id == this.table.id(Packet.MOVE)) {
         this.moved(packet);
      } else if (id == this.table.id(Packet.MOVE_LOOK)) {
         this.looked(packet, this.moved(packet));
      } else if (id == this.table.id(Packet.LOOK)) {
         this.looked(packet, true);
      } else if (id == this.table.id(Packet.HELD)) {
         this.held = Math.max(0, Math.min(8, packet.two()));
         this.active();
      } else if (id == this.table.id(Packet.CLICK)) {
         return this.clicked(packet.one(), packet);
      } else if (id == this.table.id(Packet.CLOSED)) {
         return this.closed(packet.one());
      } else if (id == this.table.id(Packet.ANSWER)) {
         return this.answered(packet);
      }
      return false;
   }

   /** @return false when the server put them there: who is moved while away is still away */
   private boolean moved(In packet) {
      double x = packet.wide(), y = packet.wide(), z = packet.wide();
      boolean themselves = Math.abs(x - this.x) < TELEPORT && Math.abs(y - this.y) < TELEPORT && Math.abs(z - this.z) < TELEPORT;
      if (x != this.x || y != this.y || z != this.z) {
         this.x = x;
         this.y = y;
         this.z = z;
         if (themselves) {
            this.stirred();
         }
      }
      return themselves;
   }

   private void looked(In packet, boolean themselves) {
      float yaw = packet.decimal(), pitch = packet.decimal();
      if (yaw != this.yaw || pitch != this.pitch) {
         this.yaw = yaw;
         this.pitch = pitch;
         if (themselves) {
            this.stirred();
         }
      }
   }

   /** Right after an arrival the game says by itself where it is, and falls to the ground. */
   private void stirred() {
      if (System.nanoTime() - this.arrived > TimeUnit.MILLISECONDS.toNanos(ARRIVAL_MILLIS)) {
         this.active();
      }
   }

   private boolean clicked(int window, In packet) {
      this.active();
      if (this.menu != null) {
         if (window == this.menu.window()) {
            this.menu.clicked(packet);
            return true;
         }
         this.endMenu(false); // it is in another window by now
      }
      return window == this.past;
   }

   private boolean closed(int window) {
      this.active();
      if (this.menu != null && window == this.menu.window()) {
         this.endMenu(false, true);
         this.borrowed = false;
         this.askForItems(); // some games (Bedrock's, a bot's) keep what they saw in the window; ours had none of the player's items
         return true;
      }
      if (window == this.past) {
         return true;
      }
      this.endMenu(false);
      this.serverWindow = 0;
      return false;
   }

   private boolean answered(In packet) {
      this.active();
      String id = packet.words(256);
      if (!id.startsWith(DialogLook.SPACE)) {
         return false;
      }
      packet.number(); // how long the rest is
      String[] way = id.substring(DialogLook.SPACE.length()).split("/");
      Asked asked = way.length == 2 && way[1].matches("\\d{1,3}") ? this.dialogs.remove(way[0]) : null;
      if (asked != null) {
         asked.ears().pressed(Integer.parseInt(way[1]), asked.look().values(packet.tree()));
      }
      return true;
   }

   // ---- what the game is told

   @Override
   public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
      if (message instanceof ByteBuf || Door.kind(message) == Door.Kind.OTHER) {
         boolean ours = false;
         if (this.playing || !(message instanceof ByteBuf)) { // on the way to a server Velocity keeps a plugin's packets back until the arrival
            try {
               In packet = this.read(message, true);
               ours = packet != null && this.told(packet);
            } catch (IndexOutOfBoundsException e) {
               // not as we know it
            }
         }
         if (ours) {
            ReferenceCountUtil.release(message);
            promise.trySuccess();
            return;
         }
      } else {
         switch (Door.kind(message)) {
            case JOIN -> {
               this.endMenu(true);
               this.arrive(message);
               if (!this.table.from(GameTable.V1_20_2)) {
                  this.serverSidebar = null; // later games forget it when they are set up anew, and may have been told of the next one since
               }
               this.serverWindow = 0;
               context.write(message, promise);
               this.playing = true;
               this.settle();
               return;
            }
            case RESPAWN -> {
               this.endMenu(true);
               this.arrive(message);
               this.serverWindow = 0;
            }
            case SETUP -> {
               this.endMenu(true);
               this.serverSidebar = null;
               context.write(message, promise);
               this.playing = false;
               return;
            }
            default -> {
               // Velocity's own business
            }
         }
      }
      context.write(message, promise);
   }

   private void arrive(Object packet) {
      this.arrived = System.nanoTime();
      this.gameMode = Door.gameMode(packet);
      this.world = Door.world(packet, this.table.protocol());
   }

   /** The game has just come to a server: it has forgotten the sidebar, and a menu can now be shown. */
   private void settle() {
      if (this.sidebarLines != null) {
         this.sidebar = new SidebarView(this, this.sidebars++);
         this.sidebar.show(this.sidebarTitle, this.sidebarLines);
      } else if (this.serverSidebar != null) {
         this.send(SidebarView.display(this.table, this.serverSidebar)); // ours went on the way here, when nothing could be shown
      }
      int arrival = ++this.arrivals;
      if (this.waiting != null) {
         this.context.executor().schedule(() -> {
            Waiting next = this.waiting;
            if (next != null && this.playing && arrival == this.arrivals) { // else they are on the way again: it waits for that arrival
               this.waiting = null;
               this.run(next.work());
            }
         }, SETTLE_MILLIS, TimeUnit.MILLISECONDS);
      }
   }

   private boolean told(In packet) {
      int id = packet.number();
      if (id == this.table.id(Packet.HEALTH)) {
         this.health = packet.decimal();
      } else if (id == this.table.id(Packet.GAME_EVENT)) {
         if (packet.one() == MODE_CHANGED) {
            this.gameMode = (int)packet.decimal();
         }
      } else if (id == this.table.id(Packet.HELD_SHOWN)) {
         this.held = Math.min(8, packet.one());
      } else if (id == this.table.id(Packet.OPEN_WINDOW)) {
         this.endMenu(false); // the new one takes its place
         this.borrowed = false; // and brings the player's items with it
         this.serverWindow = packet.one();
         if (this.serverWindow == this.past) {
            this.past = -1; // the number is theirs now: another plugin on the proxy counts as we do
         }
      } else if (id == this.table.id(Packet.CLOSE_WINDOW)) {
         this.serverWindow = 0;
         return this.menu != null; // the game would close ours, whichever number it is told
      } else if (id == this.table.id(Packet.DISPLAY)) {
         if (packet.one() == 1) {
            String name = packet.words(64);
            this.serverSidebar = name.isEmpty() ? null : name;
            return this.sidebar != null;
         }
      } else if (id == this.table.id(Packet.OBJECTIVE) && this.serverSidebar != null) {
         if (packet.words(64).equals(this.serverSidebar) && packet.one() == 1) {
            this.serverSidebar = null;
         }
      }
      return false;
   }

   // ---- menus

   /** Shows it now, or as soon as the player is on a server. */
   void menu(MenuLook look, MenuLook.Ears ears) {
      this.whenPlaying(ears, () -> {
         this.makeWay();
         this.menu = new MenuView(this, look, ears, this.menus++);
         this.menu.open();
         if (look.tray() == null) {
            this.giveBack();
         } else {
            this.borrowed = true;
            this.trayAgain();
         }
      });
   }

   /** What the menu of these ears looks like now; nothing happens when it is no longer the one that is open. */
   void changeMenu(MenuLook.Ears ears, MenuLook look) {
      if (this.menu != null && this.menu.ears() == ears && this.playing) {
         this.menu.change(look);
      }
   }

   /** The player's own items come back to where something of ours lay. */
   private void giveBack() {
      if (this.borrowed) {
         this.borrowed = false;
         this.askForItems();
      }
   }

   /** The answer to what the server was asked just before would cover what lies there now. */
   private void trayAgain() {
      if (this.asks > 0 && TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - this.asked) < ANSWERED_MILLIS || this.asking) {
         MenuView shown = this.menu;
         for (long wait : new long[]{ANSWERED_MILLIS / 4, ANSWERED_MILLIS}) {
            this.context.executor().schedule(() -> this.run(() -> {
               if (this.menu == shown && shown.hasTray()) {
                  shown.tray();
               }
            }), wait, TimeUnit.MILLISECONDS);
         }
      }
   }

   /** Closes the menu that is open, and one that still waits for the player's arrival; with {@code ears} only when it is theirs. */
   void closeMenu(MenuLook.Ears ears) {
      if (this.waiting != null && (ears == null || this.waiting.ears() == ears)) {
         this.dropWaiting();
      }
      if (this.menu != null && (ears == null || this.menu.ears() == ears)) {
         this.endMenu(true);
         this.borrowed = false;
         this.askForItems();
      }
   }

   /** Closes whatever window is open, the server's own as well. */
   void closeEverything() {
      this.dropWaiting();
      if (this.menu != null) {
         this.closeMenu(null);
      } else if (this.playing) {
         this.send(new Out(this.table, Packet.CLOSE_WINDOW).one(this.serverWindow));
         this.say(MenuView.closed(this.table, this.serverWindow));
         this.serverWindow = 0;
         if (this.table.has(Packet.CLEAR_DIALOG)) {
            this.send(new Out(this.table, Packet.CLEAR_DIALOG));
         }
      }
   }

   /** One screen at a time: what waited until now is not shown any more. */
   private void whenPlaying(MenuLook.Ears ears, Runnable work) {
      this.dropWaiting();
      if (this.playing) {
         work.run();
      } else {
         this.waiting = new Waiting(work, ears);
      }
   }

   /** It will not be shown. Whoever waits for that menu to be closed hears that it is over. */
   private void dropWaiting() {
      Waiting dropped = this.waiting;
      this.waiting = null;
      if (dropped != null && dropped.ears() != null) {
         dropped.ears().closed(false);
      }
   }

   private void endMenu(boolean onScreen) {
      this.endMenu(onScreen, false);
   }

   private void endMenu(boolean onScreen, boolean byHand) {
      MenuView ending = this.menu;
      if (ending != null) {
         this.menu = null;
         this.past = ending.window();
         if (onScreen) {
            ending.close();
         }
         ending.ears().closed(byHand);
      }
   }

   /** Before a screen of ours: the server hears that the player closed what was open, so it puts back what was held. */
   private void makeWay() {
      this.endMenu(false);
      this.say(MenuView.closed(this.table, this.serverWindow));
      this.serverWindow = 0;
   }

   /**
    * Has the server behind send the player's own items again, by a click on nothing that does not fit what the server knows.
    * Nothing is moved or dropped by it.
    */
   void askForItems() {
      long now = System.nanoTime(), wait = ASK_MILLIS - TimeUnit.NANOSECONDS.toMillis(now - this.asked);
      if (this.asking) {
         return;
      }
      if (this.asks > 0 && wait > 0) {
         this.asking = true;
         this.context.executor().schedule(() -> {
            this.asking = false;
            if (!this.context.isRemoved()) {
               this.askForItems();
            }
         }, wait, TimeUnit.MILLISECONDS);
         return;
      }

      this.asked = now;
      this.asks++;
      Out click = new Out(this.table, Packet.CLICK).one(this.serverWindow);
      if (this.table.from(GameTable.V1_17_1)) {
         click.number(40_000 + this.asks % 1000); // servers count to 32,767, so it never fits
      }
      click.two(-1).one(0);
      if (!this.table.from(GameTable.V1_17)) {
         click.two(this.asks & 0x3fff).one(0);
         ItemLook.odd(click);
      } else {
         click.number(0);
         if (this.table.from(GameTable.V1_17_1)) {
            click.number(0);
         } else {
            click.number(46);
            for (int slot = 0; slot < 46; slot++) {
               ItemLook.odd(click.two(slot));
            }
         }
         click.one(0); // an empty hand
      }
      this.say(click.bytes());
   }

   // ---- sidebar

   /** Shows these lines, or changes those that are there; the same way for a player who is still on the way. */
   void sidebar(Component title, List<Component> lines) {
      this.sidebarTitle = title;
      this.sidebarLines = List.copyOf(lines);
      if (!this.playing) {
         return;
      }
      if (this.sidebar == null) {
         this.sidebar = new SidebarView(this, this.sidebars++);
         this.sidebar.show(title, this.sidebarLines);
      } else {
         this.sidebar.change(title, this.sidebarLines);
      }
   }

   /** What the server behind shows there comes back. */
   void clearSidebar() {
      SidebarView gone = this.sidebar;
      this.sidebar = null;
      this.sidebarLines = null;
      if (gone != null) {
         gone.hide(this.serverSidebar);
      }
   }

   // ---- dialogs and books

   void dialog(DialogLook look, DialogLook.Ears ears) {
      this.whenPlaying(null, () -> {
         this.makeWay();
         String token = Integer.toString(this.dialogCount++, 36);
         if (this.dialogs.size() >= DIALOGS) {
            this.dialogs.remove(this.dialogs.keySet().iterator().next());
         }
         this.dialogs.put(token, new Asked(look, ears));
         look.show(this, token);
         this.giveBack();
      });
   }

   void book(BookLook look) {
      this.whenPlaying(null, () -> {
         this.makeWay();
         look.open(this, this.player, this.held);
         this.askForItems();
      });
   }

   @Override
   public String toString() {
      return "Line of " + Objects.toString(this.player.getUsername());
   }
}
