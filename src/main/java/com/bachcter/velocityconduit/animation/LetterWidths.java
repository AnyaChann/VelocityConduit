package com.bachcter.velocityconduit.animation;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How wide every letter is in the game, in pixels of its interface. A text that is only partly there keeps its place on the
 * screen by the spaces that stand for what is missing, so the plugin has to know how wide that is. The table is the one the
 * drawn screen of Weditor uses, {@code web/js/letter-widths.js}, which says how it is written.
 */
public final class LetterWidths {
   private static final String TABLE = "/web/js/letter-widths.js";
   private static final int FIRST = 0x20;
   private static final int EMOJI = 0x1F000;
   private static final int LAST_EMOJI = 0x1FAFF;
   /** A letter beyond the table: one of the Unicode font, nearly all of which are this wide there. */
   private static final byte OTHER = 'a' + 9;
   private static final byte[] LETTERS = new byte[0x10000];
   private static final byte[] EMOJIS = new byte[LAST_EMOJI - EMOJI + 1];

   static {
      Arrays.fill(LETTERS, 0, FIRST, (byte)'A');
      String[] parts = table().split("/");
      fill(LETTERS, FIRST, parts[0]);
      fill(EMOJIS, 0, parts[1]);
   }

   private LetterWidths() {
   }

   /** How far the pen moves for one letter; a bold one of the Unicode font ends on half a pixel. */
   public static double of(int letter, boolean bold) {
      byte sign = letter < 0 ? OTHER : letter < LETTERS.length ? LETTERS[letter] : letter >= EMOJI && letter <= LAST_EMOJI ? EMOJIS[letter - EMOJI] : OTHER;
      boolean picture = sign < 'a';
      int wide = sign - (picture ? 'A' : 'a');
      return bold && wide > 0 ? wide + (picture ? 1.0 : 0.5) : wide;
   }

   private static void fill(byte[] letters, int from, String runs) {
      Matcher run = Pattern.compile("([A-Ka-k])(\\d*)").matcher(runs);
      int at = from;
      while (run.find()) {
         int to = at + (run.group(2).isEmpty() ? 1 : Integer.parseInt(run.group(2)));
         Arrays.fill(letters, at, to, (byte)run.group(1).charAt(0));
         at = to;
      }
      if (at != letters.length) {
         throw new IllegalStateException("the table of letter widths ends at " + at + " instead of " + letters.length);
      }
   }

   private static String table() {
      try (InputStream in = LetterWidths.class.getResourceAsStream(TABLE)) {
         if (in == null) {
            throw new IllegalStateException(TABLE + " is missing");
         }
         StringBuilder runs = new StringBuilder();
         Matcher line = Pattern.compile("\"([A-Ka-k0-9/]+)\"").matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
         while (line.find()) {
            runs.append(line.group(1));
         }
         return runs.toString();
      } catch (IOException e) {
         throw new UncheckedIOException(e);
      }
   }
}
