package com.bachcter.velocityconduit.game;

import java.util.Map;
import net.kyori.adventure.text.Component;

/**
 * M43f: what a player sees of a menu at one moment.
 *
 * @param rows  one to six rows of nine slots
 * @param items what lies in which slot, counted from 0; a slot that is not there is empty
 * @param tray  M44c: what lies below, where the player's own items are otherwise, counted from 0; null leaves those there. A click
 *              on it is told with the number behind the last slot of the menu
 * @param hand  what hangs on the mouse, or null
 */
public record MenuLook(Component title, int rows, Map<Integer, ItemLook> items, Map<Integer, ItemLook> tray, ItemLook hand) {
   public static final int WIDTH = 9, MAX_ROWS = 6, TRAY = 36;

   public MenuLook {
      rows = Math.max(1, Math.min(MAX_ROWS, rows));
      items = Map.copyOf(items);
      tray = tray == null ? null : Map.copyOf(tray);
   }

   public MenuLook(Component title, int rows, Map<Integer, ItemLook> items) {
      this(title, rows, items, null, null);
   }

   public int slots() {
      return this.rows * WIDTH;
   }

   /** All the slots that are ours. */
   int all() {
      return this.slots() + (this.tray == null ? 0 : TRAY);
   }

   ItemLook at(int slot) {
      return slot < this.slots() ? this.items.get(slot) : this.tray == null ? null : this.tray.get(slot - this.slots());
   }

   /** How a slot was clicked. */
   public enum Click {
      LEFT, RIGHT, SHIFT, OTHER
   }

   /** Who is told what happens to a menu. It is called on the player's own thread and has to be quick. */
   public interface Ears {
      void clicked(int slot, Click how);

      /**
       * It is gone.
       *
       * @param byHand whether the player closed it; otherwise we did, something else took its place, or the player went away
       */
      void closed(boolean byHand);
   }
}
