package com.bachcter.velocityconduit.animation;

import java.util.List;

/**
 * What a line shows at one moment.
 *
 * @param letters where they stand in the strip
 * @param width   of the strip, which the game centres
 * @param alpha   1, or less while the game itself lets the text come or go
 * @param left    how much of the time the text stays is still to come, 1 to 0; what a countdown shows on a boss bar
 */
record Frame(List<Letter> letters, double width, double alpha, double left) {
   /** Whether a player would see no difference. */
   boolean same(Frame other) {
      if (other == null || this.width != other.width || this.letters.size() != other.letters.size()) {
         return false;
      }

      for (int i = 0; i < this.letters.size(); i++) {
         if (!this.letters.get(i).same(other.letters.get(i))) {
            return false;
         }
      }

      return true;
   }
}
