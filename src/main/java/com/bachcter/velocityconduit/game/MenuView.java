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
      for (int slot = 0; slot < this.look.all(); slot++) {
         if (slot >= this.look.slots() || this.look.at(slot) != null) {
            this.fill(slot);
         }
      }
      if (this.look.hand() != null) {
         this.hand();
      }
   }

   boolean hasTray() {
      return this.look.tray() != null;
   }

   /** What lies below once more: the server behind has sent the player's own items in the meantime. */
   void tray() {
      for (int slot = this.look.slots(); slot < this.look.all(); slot++) {
         this.fill(slot);
      }
   }

   /** What it looks like now; only what is different is sent. */
   void change(MenuLook now) {
      MenuLook before = this.look;
      this.look = now;
      if (before.rows() != now.rows() || !before.title().equals(now.title())) {
         this.open(); // the game has no other way to give a window a new name
         return;
      }

      for (int slot = 0; slot < now.all(); slot++) {
         if (!Objects.equals(before.at(slot), now.at(slot))) {
            this.fill(slot);
         }
      }
      if (!Objects.equals(before.hand(), now.hand())) {
         this.hand();
      }
   }

   private void fill(int slot) {
      Out out = this.slot(this.window, slot);
      ItemLook item = this.look.at(slot);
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

   /** What the game took up with the mouse goes away again, or what hangs there comes back. */
   private void hand() {
      Out out = this.line.table().has(Packet.CURSOR) ? new Out(this.line.table(), Packet.CURSOR) : this.slot(-1, -1);
      if (this.look.hand() == null) {
         ItemLook.nothing(out);
      } else {
         this.look.hand().write(out);
      }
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
      boolean ours = slot >= 0 && slot < this.look.all();

      this.hand();
      if (mode == CLICKED && ours) {
         this.fill(slot);
      } else {
         for (int index = 0; index < this.look.all(); index++) {
            this.fill(index);
         }
         if (!this.hasTray()) {
            this.line.askForItems();
         }
      }

      if (ours && (this.hasTray() || this.look.at(slot) != null)) { // who edits a menu presses empty slots as well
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
