package com.bachcter.velocityconduit.animation;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * One letter of a line: which one, how it looks and where it stands.
 *
 * @param sign   the letter; {@link #PIECE} for something that is no text, such as the name of a key
 * @param x      pixels of the game from the left edge of the strip its line stands in
 * @param colour red, green and blue
 * @param style  the rest of its look, without a colour and without what a click or the mouse does
 * @param hidden drawn as a letter that nobody can read, a new one all the time
 * @param piece  what {@link #PIECE} stands for, otherwise null
 */
record Letter(int sign, double x, int colour, Style style, boolean hidden, Component piece) {
   static final int WHITE = 0xFFFFFF;
   static final int PIECE = 0xFFFC;
   /** Nobody but the player's own game knows how wide such a piece is there; about as much as six letters. */
   private static final int PIECE_WIDTH = 36;

   static Letter plain(int sign, double x, int colour) {
      return new Letter(sign, x, colour, Style.empty(), false, null);
   }

   boolean space() {
      return this.sign == ' ';
   }

   boolean bold() {
      return this.style.hasDecoration(TextDecoration.BOLD);
   }

   double wide() {
      return this.piece == null ? LetterWidths.of(this.sign, this.bold()) : PIECE_WIDTH;
   }

   double end() {
      return this.x + this.wide();
   }

   Letter at(double x) {
      return x == this.x ? this : new Letter(this.sign, x, this.colour, this.style, this.hidden, this.piece);
   }

   Letter in(int colour) {
      return colour == this.colour ? this : new Letter(this.sign, this.x, colour, this.style, this.hidden, this.piece);
   }

   Letter hide() {
      return new Letter(this.sign, this.x, this.colour, this.style, true, this.piece);
   }

   /** Whether both look the same at the same place. */
   boolean same(Letter other) {
      return this == other || this.sign == other.sign && this.x == other.x && this.colour == other.colour && this.hidden == other.hidden
         && (this.style == other.style || this.style.equals(other.style)) && java.util.Objects.equals(this.piece, other.piece);
   }
}
