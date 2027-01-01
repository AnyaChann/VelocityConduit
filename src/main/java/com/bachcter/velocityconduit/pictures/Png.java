package com.bachcter.velocityconduit.pictures;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

/** The only place that needs Java's own graphics, so that a Java without them still runs everything else. */
final class Png {
   private Png() {
   }

   /** @param first of a picture higher than wide (one that moves) only the first square; null when it is no picture */
   static Surface read(byte[] bytes, boolean first) throws IOException {
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
      if (image == null) {
         return null;
      }
      int width = image.getWidth(), height = first ? Math.min(width, image.getHeight()) : image.getHeight();
      return new Surface(width, height, image.getRGB(0, 0, width, height, null, 0, width));
   }

   /** Squares of this size, so many in a row. */
   static byte[] write(java.util.List<int[]> squares, int size, int across) throws IOException {
      BufferedImage sheet = new BufferedImage(across * size, (squares.size() + across - 1) / across * size, BufferedImage.TYPE_INT_ARGB);
      for (int at = 0; at < squares.size(); at++) {
         sheet.setRGB(at % across * size, at / across * size, size, size, squares.get(at), 0, size);
      }
      ByteArrayOutputStream png = new ByteArrayOutputStream(1 << 20);
      if (!ImageIO.write(sheet, "png", png)) {
         throw new IOException("no PNG");
      }
      return png.toByteArray();
   }
}
