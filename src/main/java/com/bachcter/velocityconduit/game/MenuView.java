package com.bachcter.velocityconduit.game;

import com.bachcter.velocityconduit.game.GameTable.Packet;
import io.netty.buffer.ByteBuf;
import java.util.Objects;

/**
 * M43f: a chest menu on one player's screen. The server behind knows nothing of it. The game moves an item as soon as it is
 * clicked, without asking, so after every click the slots are filled again; and since the player's own items stand in the same
 * window and only the server knows them, the server is asked to send those again ({@link Line#askForItems}).
 *
 * <p>Everything here happens on the player's own thread.
 */
final class MenuView {
   /** The numbers of our windows; servers count theirs from 1 to 100. */
   private static final int FIRST = 101, NUMBERS = 20;
   private static final int CLICKED = 0, SHIFTED = 1;
   private final Line line;
   private final MenuLook.Ears ears;
   private final int window;
   private MenuLook look;

   MenuView(Line line, MenuLook look, MenuLook.Ears ears, int count) {
      this.line = line;
      this.look = look;
      this.ears = ears;
      this.window = FIRST + Math.floorMod(count, NUMBERS);
   }

   int window() {
      return this.window;
   }

   MenuLook.Ears ears() {
      return this.ears;
   }

   void open() {
      GameTable table = this.line.table();
      Out out = new Out(table, Packet.OPEN_WINDOW);
      if (table.from(GameTable.V1_14)) {
         out.number(this.window).number(this.look.rows() - 1).text(this.look.title());
      } else {
         out.one(this.window).words("minecraft:chest").text(this.look.title()).one(this.look.slots());
      }
      this.line.send(out);
      this.look.items().keySet().stream().sorted().forEach(this::fill);
   }

   /** What it looks like now; only what is different is sent. */
   void change(MenuLook now) {
      MenuLook before = this.look;
      this.look = now;
      if (before.rows() != now.rows() || !before.title().equals(now.title())) {
         this.open(); // the game has no other way to give a window a new name
         return;
      }

      for (int slot = 0; slot < now.slots(); slot++) {
         if (!Objects.equals(before.items().get(slot), now.items().get(slot))) {
            this.fill(slot);
         }
      }
   }

   private void fill(int slot) {
      Out out = this.slot(this.window, slot);
      ItemLook item = this.look.items().get(slot);
      if (item == null) {
         ItemLook.nothing(out);
      } else {
         item.write(out);
      }
      this.line.send(out);
   }

   private Out slot(int window, int slot) {
      Out out = new Out(this.line.table(), Packet.SET_SLOT).one(window);
      if (this.line.table().from(GameTable.V1_17_1)) {
         out.number(0);
      }
      return out.two(slot);
   }

   /** What the game took up with the mouse goes away again. */
   private void emptyHand() {
      Out out = this.line.table().has(Packet.CURSOR) ? new Out(this.line.table(), Packet.CURSOR) : this.slot(-1, -1);
      ItemLook.nothing(out);
      this.line.send(out);
   }

   /** The player clicked; {@code packet} stands behind the number of the window. */
   void clicked(In packet) {
      GameTable table = this.line.table();
      if (table.from(GameTable.V1_17_1)) {
         packet.number();
      }
      int slot = packet.two(), button = packet.one();
      if (!table.from(GameTable.V1_17)) {
         packet.two();
      }
      int mode = packet.one();
      boolean ours = slot >= 0 && slot < this.look.slots();

      this.emptyHand();
      if (mode == CLICKED && ours) {
         this.fill(slot);
      } else {
         for (int index = 0; index < this.look.slots(); index++) {
            this.fill(index);
         }
         this.line.askForItems();
      }

      if (ours && this.look.items().containsKey(slot)) {
         MenuLook.Click how = mode == SHIFTED ? MenuLook.Click.SHIFT : mode != CLICKED ? MenuLook.Click.OTHER : button == 0 ? MenuLook.Click.LEFT : MenuLook.Click.RIGHT;
         if (mode != 6 && mode != 5) { // the second half of a double click, and a pull over several slots
            this.ears.clicked(slot, how);
         }
      }
   }

   /** Takes it off the player's screen. */
   void close() {
      this.line.send(new Out(this.line.table(), Packet.CLOSE_WINDOW).one(this.window));
   }

   /** What a player's game says when it closes a window. */
   static ByteBuf closed(GameTable table, int window) {
      return new Out(table, Packet.CLOSED).one(window).bytes();
   }
}
