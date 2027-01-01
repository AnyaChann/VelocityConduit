package com.bachcter.velocityconduit.pictures;

/**
 * Where things stand: a turn, a size and a place in one (three rows of four numbers), and the points it moves.
 * Lengths are those of a block, 0 to 1.
 */
final class Space {
   static final Space SAME = new Space(new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0});
   private final double[] m;

   private Space(double[] m) {
      this.m = m;
   }

   static Space move(double x, double y, double z) {
      return new Space(new double[]{1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z});
   }

   static Space scale(double x, double y, double z) {
      return new Space(new double[]{x, 0, 0, 0, 0, y, 0, 0, 0, 0, z, 0});
   }

   /** A turn around one axis ({@code x}, {@code y} or {@code z}), in degrees. */
   static Space turn(char axis, double degrees) {
      double c = Math.cos(Math.toRadians(degrees)), s = Math.sin(Math.toRadians(degrees));
      return switch (axis) {
         case 'x' -> new Space(new double[]{1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0});
         case 'y' -> new Space(new double[]{c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0});
         default -> new Space(new double[]{c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0});
      };
   }

   /** A turn as four numbers (x, y, z, w). */
   static Space turn(double x, double y, double z, double w) {
      double n = Math.sqrt(x * x + y * y + z * z + w * w);
      if (n < 1.0e-9) {
         return SAME;
      }
      x /= n;
      y /= n;
      z /= n;
      w /= n;
      return new Space(new double[]{
         1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w), 0,
         2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w), 0,
         2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y), 0});
   }

   /** First what {@code inner} does, then this. */
   Space then(Space inner) {
      double[] a = this.m, b = inner.m, out = new double[12];
      for (int row = 0; row < 3; row++) {
         for (int column = 0; column < 4; column++) {
            out[row * 4 + column] = a[row * 4] * b[column] + a[row * 4 + 1] * b[4 + column] + a[row * 4 + 2] * b[8 + column] + (column == 3 ? a[row * 4 + 3] : 0);
         }
      }
      return new Space(out);
   }

   double[] point(double x, double y, double z) {
      double[] a = this.m;
      return new double[]{a[0] * x + a[1] * y + a[2] * z + a[3], a[4] * x + a[5] * y + a[6] * z + a[7], a[8] * x + a[9] * y + a[10] * z + a[11]};
   }
}
