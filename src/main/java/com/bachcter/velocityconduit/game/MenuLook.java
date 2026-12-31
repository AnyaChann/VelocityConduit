package com.bachcter.velocityconduit.game;

import java.util.Map;
import net.kyori.adventure.text.Component;

/**
 * M43f: what a player sees of a menu at one moment.
 *
 * @param rows  one to six rows of nine slots
 * @param items what lies in which slot, counted from 0; a slot that is not there is empty
 */
public record MenuLook(Component title, int rows, Map<Integer, ItemLook> items) {
   public static final int WIDTH = 9, MAX_ROWS = 6;

   public MenuLook {
      rows = Math.max(1, Math.min(MAX_ROWS, rows));
      items = Map.copyOf(items);
   }

   public int slots() {
      return this.rows * WIDTH;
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
