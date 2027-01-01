package com.bachcter.velocityconduit.pictures;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Paints one item as it lies in a slot: faces with a surface each, seen straight on, lit by the two lamps of a slot. What is
 * nearer hides what is behind it; what can be seen through is laid over it at the end, from the back to the front.
 */
final class Painter {
   static final int SIZE = 32;
   // where the two lamps of a slot shine from: the top of a block is light, its left side darker, its right side darkest
   private static final double[][] LAMPS = {{-.22, .17, .96}, {-.22, .97, .10}};
   private final List<Face> faces = new ArrayList<>();

   /**
    * @param at    the corner of the surface where its picture begins
    * @param right the corner at the end of its first row
    * @param down  the corner at the end of its first column
    * @param cut   the part of the picture that is seen: left, top, right, bottom, each 0 to 1
    * @param tint  what the colours are multiplied with; null: nothing
    * @param lit   whether the lamps shine on it
    * @param thin  whether it is seen from behind too
    */
   private record Face(double[] at, double[] right, double[] down, double[] cut, int turns, Surface surface, int[] tint, double light, boolean thin) {
      double depth() {
         return (this.right[2] + this.down[2]) / 2;
      }
   }

   void face(Space view, double[] at, double[] right, double[] down, double[] cut, int turns, Surface surface, int[] tint, boolean lit, boolean thin) {
      double[] a = view.point(at[0], at[1], at[2]), b = view.point(right[0], right[1], right[2]), c = view.point(down[0], down[1], down[2]);
      double[] u = {b[0] - a[0], b[1] - a[1], b[2] - a[2]}, v = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
      double[] n = {v[1] * u[2] - v[2] * u[1], v[2] * u[0] - v[0] * u[2], v[0] * u[1] - v[1] * u[0]};
      double long_ = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
      if (long_ < 1.0e-9 || n[2] <= 0 && !thin) {
         return;
      }
      double light = 1;
      if (lit) {
         double side = n[2] < 0 ? -1 : 1, sum = 0;
         for (double[] lamp : LAMPS) {
            sum += Math.max(0, (n[0] * lamp[0] + n[1] * lamp[1] + n[2] * lamp[2]) / long_ * side);
         }
         light = Math.min(1, .4 + .6 * sum);
      }
      this.faces.add(new Face(a, b, c, cut, turns, surface, tint, light, thin));
   }

   boolean empty() {
      return this.faces.isEmpty();
   }

   /** The picture, {@link #SIZE} dots wide and high, as 0xAARRGGBB. */
   int[] paint() {
      double[] nearest = new double[SIZE * SIZE];
      java.util.Arrays.fill(nearest, Double.NEGATIVE_INFINITY);
      int[] out = new int[SIZE * SIZE];
      this.faces.forEach(face -> this.lay(face, out, nearest, true));
      this.faces.stream().sorted(Comparator.comparingDouble(Face::depth)).forEach(face -> this.lay(face, out, nearest, false));
      return out;
   }

   private void lay(Face face, int[] out, double[] nearest, boolean solid) {
      double ax = face.at[0] * SIZE, ay = (1 - face.at[1]) * SIZE;
      double ux = face.right[0] * SIZE - ax, uy = (1 - face.right[1]) * SIZE - ay, vx = face.down[0] * SIZE - ax, vy = (1 - face.down[1]) * SIZE - ay;
      double area = ux * vy - uy * vx;
      if (Math.abs(area) < 1.0e-6) {
         return;
      }
      int left = low(ax + Math.min(0, ux) + Math.min(0, vx)), right = high(ax + Math.max(0, ux) + Math.max(0, vx));
      int top = low(ay + Math.min(0, uy) + Math.min(0, vy)), bottom = high(ay + Math.max(0, uy) + Math.max(0, vy));
      for (int y = top; y < bottom; y++) {
         for (int x = left; x < right; x++) {
            double dx = x + .5 - ax, dy = y + .5 - ay, s = (dx * vy - dy * vx) / area, t = (dy * ux - dx * uy) / area;
            if (s < 0 || t < 0 || s >= 1 || t >= 1) {
               continue;
            }
            double z = face.at[2] + s * (face.right[2] - face.at[2]) + t * (face.down[2] - face.at[2]);
            int dot = y * SIZE + x;
            if (z < nearest[dot]) {
               continue;
            }
            for (int turn = 0; turn < face.turns; turn++) {
               double was = s;
               s = t;
               t = 1 - was;
            }
            int colour = face.surface.at(face.cut[0] + s * (face.cut[2] - face.cut[0]), face.cut[1] + t * (face.cut[3] - face.cut[1])), alpha = colour >>> 24;
            if (solid ? alpha < 250 : alpha < 8 || alpha >= 250) {
               continue;
            }
            int mixed = 0;
            for (int part = 0; part < 3; part++) {
               int shift = 16 - part * 8;
               double value = (colour >> shift & 255) * face.light * (face.tint == null ? 1 : face.tint[part] / 255.0);
               mixed |= (int)Math.round(Math.min(255, value)) << shift;
            }
            if (solid) {
               nearest[dot] = z;
               out[dot] = 0xFF000000 | mixed;
            } else {
               out[dot] = over(alpha << 24 | mixed, out[dot]);
            }
         }
      }
   }

   private static int low(double value) {
      return Math.max(0, Math.min(SIZE, (int)Math.floor(value)));
   }

   private static int high(double value) {
      return Math.max(0, Math.min(SIZE, (int)Math.ceil(value)));
   }

   /** One colour laid over another, both 0xAARRGGBB. */
   static int over(int top, int below) {
      int a = top >>> 24, b = below >>> 24;
      if (a == 255 || b == 0) {
         return top;
      }
      if (a == 0) {
         return below;
      }
      double whole = a + b * (255 - a) / 255.0;
      int out = (int)Math.round(whole) << 24;
      for (int shift = 16; shift >= 0; shift -= 8) {
         out |= (int)Math.round(((top >> shift & 255) * a + (below >> shift & 255) * b * (255 - a) / 255.0) / whole) << shift;
      }
      return out;
   }
}
