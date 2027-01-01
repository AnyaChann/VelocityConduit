package com.bachcter.velocityconduit.pictures;

/**
 * A picture of the game: {@code dots} as 0xAARRGGBB, row after row. Of one that moves (several pictures below each other) only the
 * first is used; {@link GameModels} cuts it.
 */
record Surface(int width, int height, int[] dots) {
   /** The colour at a place, both 0 to 1. */
   int at(double across, double down) {
      int x = Math.max(0, Math.min(this.width - 1, (int)Math.floor(across * this.width + 1.0e-6)));
      int y = Math.max(0, Math.min(this.height - 1, (int)Math.floor(down * this.height + 1.0e-6)));
      return this.dots[y * this.width + x];
   }
}
