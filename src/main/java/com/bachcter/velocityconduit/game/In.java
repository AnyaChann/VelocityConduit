package com.bachcter.velocityconduit.game;

import io.netty.buffer.ByteBuf;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * M43f: reads what a player's game or the server behind sent. It looks at a copy of the bytes' place, so the packet itself
 * stays as it was for whoever gets it next. What does not fit ends in an {@link IndexOutOfBoundsException}.
 */
final class In {
   private static final int MAX_DEPTH = 16;
   private final ByteBuf bytes;

   In(ByteBuf packet) {
      this.bytes = packet.slice();
   }

   int number() {
      int value = 0;
      for (int shift = 0; shift < 35; shift += 7) {
         byte one = this.bytes.readByte();
         value |= (one & 0x7f) << shift;
         if (one >= 0) {
            return value;
         }
      }
      throw new IndexOutOfBoundsException("a number of more than five bytes");
   }

   int one() {
      return this.bytes.readUnsignedByte();
   }

   int two() {
      return this.bytes.readShort();
   }

   float decimal() {
      return this.bytes.readFloat();
   }

   double wide() {
      return this.bytes.readDouble();
   }

   String words(int most) {
      int length = this.number();
      if (length < 0 || length > most * 4 || length > this.bytes.readableBytes()) {
         throw new IndexOutOfBoundsException("words of " + length + " bytes");
      }
      byte[] utf = new byte[length];
      this.bytes.readBytes(utf);
      return new String(utf, StandardCharsets.UTF_8);
   }

   /** The plain values at the top of a tree without a name: words, numbers, and yes or no as 1 and 0. */
   Map<String, String> tree() {
      byte[] rest = new byte[this.bytes.readableBytes()];
      this.bytes.readBytes(rest);
      Map<String, String> values = new LinkedHashMap<>();
      try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(rest))) {
         if (in.readByte() == 10) {
            for (int kind = in.readByte(); kind != 0; kind = in.readByte()) {
               String name = in.readUTF(), value = value(in, kind, 0);
               if (value != null) {
                  values.put(name, value);
               }
            }
         }
      } catch (IOException e) {
         throw new IndexOutOfBoundsException("a tree that is not whole");
      }
      return values;
   }

   private static String value(DataInputStream in, int kind, int depth) throws IOException {
      if (depth > MAX_DEPTH) {
         throw new IOException("too deep");
      }

      switch (kind) {
         case 1:
            return String.valueOf(in.readByte());
         case 2:
            return String.valueOf(in.readShort());
         case 3:
            return String.valueOf(in.readInt());
         case 4:
            return String.valueOf(in.readLong());
         case 5:
            return plain(in.readFloat());
         case 6:
            return plain(in.readDouble());
         case 7:
            in.skipNBytes(in.readInt());
            return null;
         case 8:
            return in.readUTF();
         case 9: {
            int inner = in.readByte(), count = in.readInt();
            for (int index = 0; index < count && inner != 0; index++) {
               value(in, inner, depth + 1);
            }
            return null;
         }
         case 10:
            for (int inner = in.readByte(); inner != 0; inner = in.readByte()) {
               in.readUTF();
               value(in, inner, depth + 1);
            }
            return null;
         case 11:
            in.skipNBytes(4L * in.readInt());
            return null;
         case 12:
            in.skipNBytes(8L * in.readInt());
            return null;
         default:
            throw new IOException("kind " + kind);
      }
   }

   /** 5 rather than 5.0. */
   private static String plain(double number) {
      return number == Math.rint(number) && Math.abs(number) < 1e15 ? String.valueOf((long)number) : new java.math.BigDecimal(String.valueOf((float)number)).stripTrailingZeros().toPlainString();
   }
}
