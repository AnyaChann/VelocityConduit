package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.animation.LetterWidths;
import com.velocitypowered.api.command.CommandSource;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * M44b: a page of the chat editor. It fills the open chat of the game exactly, 20 rows of 320, so that it looks like a page
 * that changes instead of a chat that runs on: where one is, a line, the content, a line, and what can be done. Columns stand
 * on the same place in every row, which takes the width of each letter ({@link LetterWidths}).
 */
final class ChatPage {
   static final int WIDE = 320;
   static final int ROWS = 20;
   /** Where values stand on a page of settings. */
   static final int VALUES = 92;
   /** The heading, two lines and the buttons stand around the content. */
   private static final int AROUND = 4;
   private static final int SPACE = 4;
   private static final int BOLD_SPACE = 5;

   static final TextColor VALUE = TextColor.color(0xffffff);
   static final TextColor QUIET = TextColor.color(0xbcc5d0);
   static final TextColor DIM = TextColor.color(0x98a3b2);
   static final TextColor ACT = TextColor.color(0x55d7ff);
   static final TextColor GOOD = TextColor.color(0x4fdc8b);
   static final TextColor WARN = TextColor.color(0xffc857);
   static final TextColor BAD = TextColor.color(0xff7a7a);
   /** Something that cannot be pressed here, where it can be elsewhere. */
   static final TextColor OFF = TextColor.color(0x4a5562);
   private static final TextColor LINE_FROM = TextColor.color(0x22b8e0);
   private static final TextColor LINE_TO = TextColor.color(0x2fd07a);

   /** A piece of a row. What {@code gives} may be cut when the row is too long. */
   record Bit(Component shown, double wide, String text, boolean gives) {
      Bit(Component shown) {
         this(shown, ChatPage.wide(shown, false), null, false);
      }

      /** The same with what happens on a click, and what the mouse reads there. */
      private Bit with(ClickEvent click, String hover) {
         Component with = click == null ? this.shown : this.shown.clickEvent(click);
         return new Bit(hover == null || hover.isEmpty() ? with : with.hoverEvent(HoverEvent.showText(Component.text(hover, QUIET))), this.wide, this.text, this.gives);
      }

      private Bit cutTo(double room) {
         return new Bit(Component.text(cut(this.text, room), this.shown.style()).hoverEvent(this.shown.hoverEvent() == null ? HoverEvent.showText(Component.text(this.text, QUIET)) : this.shown.hoverEvent()), room, this.text, false);
      }
   }

   static Bit text(String text, TextColor colour) {
      return new Bit(Component.text(text, colour));
   }

   static Bit bold(String text, TextColor colour) {
      return new Bit(Component.text(text, colour, TextDecoration.BOLD));
   }

   /** The name of a page, as much of it as fits into so much room; the whole of it stands under the mouse. */
   static Bit title(String text, double room) {
      String shown = text;
      for (double less = room; wide(shown, true) > room; less -= SPACE) {
         shown = cut(text, less);
      }
      return shown.equals(text) ? bold(text, VALUE) : tip(bold(shown, VALUE), text);
   }

   /** A text that makes room when its row is too long; what was cut stands under the mouse. */
   static Bit giving(String text, TextColor colour) {
      String line = text.replaceAll("\\s+", " ");
      return new Bit(Component.text(line, colour), wide(line, false), line, true);
   }

   /** Runs a command of the editor with a click. */
   static Bit run(Bit bit, String command, String hover) {
      return bit.with(ClickEvent.runCommand(command), hover);
   }

   static Bit run(String text, TextColor colour, String command, String hover) {
      return run(text(text, colour), command, hover);
   }

   /** Puts a line into the chat box. */
   static Bit type(Bit bit, String line, String hover) {
      return bit.with(ClickEvent.suggestCommand(line), hover);
   }

   static Bit type(String text, TextColor colour, String line, String hover) {
      return type(text(text, colour), line, hover);
   }

   static Bit tip(Bit bit, String hover) {
      return bit.with(null, hover);
   }

   static Bit button(String words, TextColor colour, String command, String hover) {
      return run("[" + words + "]", colour, command, hover);
   }

   /** One row: pieces one after another, some of them at a column, and some at the right edge. */
   static final class Row {
      private boolean goesOn;
      private final List<Bit> bits = new ArrayList<>();
      private final List<Integer> columns = new ArrayList<>();
      private final List<Bit> right = new ArrayList<>();

      Row add(Bit... more) {
         for (Bit bit : more) {
            this.bits.add(bit);
            this.columns.add(-1);
         }
         return this;
      }

      /** At a column, or behind what reaches over it. */
      Row at(int column, Bit bit) {
         this.bits.add(bit);
         this.columns.add(column);
         return this;
      }

      Row right(Bit... more) {
         this.right.addAll(List.of(more));
         return this;
      }

      private Component draw() {
         double edge = this.right.stream().mapToDouble(Bit::wide).sum();
         double room = WIDE - edge - (this.right.isEmpty() ? 0 : SPACE);
         TextComponent.Builder out = Component.text();
         double at = 0;
         for (int i = 0; i < this.bits.size(); i++) {
            int column = this.columns.get(i);
            if (column >= 0 && i > 0) {
               int gap = room((int)Math.max(SPACE, Math.round(column - at)), 1);
               out.append(gap(gap));
               at += gap;
            }

            Bit bit = this.bits.get(i);
            if (bit.gives()) {
               double free = room - at;
               for (int after = i + 1; after < this.bits.size(); after++) {
                  if (this.columns.get(after) >= 0) {
                     free = this.columns.get(after) - at - SPACE;
                     break;
                  }
                  free -= this.bits.get(after).wide();
               }
               bit = bit.wide() > free ? bit.cutTo(Math.max(0, free)) : bit;
               at += bit.gives() ? bit.wide() : ChatPage.wide(bit.shown(), false);
            } else {
               at += bit.wide();
            }
            out.append(bit.shown());
         }

         if (!this.right.isEmpty()) {
            out.append(gap(room((int)Math.max(SPACE, Math.floor(WIDE - edge - at)), 0)));
            this.right.forEach(bit -> out.append(bit.shown()));
         }

         return out.build();
      }
   }

   /** A row that hangs on the line at the left. */
   static Row node(Bit... bits) {
      return new Row().add(text("├ ", LINE_FROM)).add(bits);
   }

   /** The last one that does. */
   static Row end(Bit... bits) {
      return new Row().add(text("└ ", LINE_FROM)).add(bits);
   }

   /** What a text of more than one line goes on with, below its first one. */
   static Row more(int column, Bit bit) {
      Row row = beside().at(column, bit);
      row.goesOn = true;
      return row;
   }

   /** A row beside the line. */
   static Row beside(Bit... bits) {
      return new Row().add(text("│", LINE_FROM)).add(bits);
   }

   private Row head = new Row();
   private final List<Row> body = new ArrayList<>();
   private final List<Row> said = new ArrayList<>();
   private Row foot = new Row();
   private int page = 1;
   private java.util.function.IntFunction<String> turn;
   private String of = "";

   Row head() {
      return this.head;
   }

   Row foot() {
      return this.foot;
   }

   ChatPage add(Row row) {
      this.body.add(row);
      return this;
   }

   ChatPage add(List<Row> rows) {
      this.body.addAll(rows);
      return this;
   }

   ChatPage empty() {
      this.body.add(new Row());
      return this;
   }

   ChatPage line() {
      this.body.add(beside());
      return this;
   }

   /** The line at the left ends with the row that was added last. */
   ChatPage close() {
      int at = this.body.size() - 1;
      while (at > 0 && this.body.get(at).goesOn) {
         this.body.get(at--).bits.set(0, text("", LINE_FROM));
      }
      Row last = at < 0 ? null : this.body.get(at);
      String first = last == null || last.bits.isEmpty() ? "" : ((TextComponent)last.bits.get(0).shown()).content();
      if (first.equals("├ ")) {
         last.bits.set(0, text("└ ", LINE_FROM));
      } else if (first.equals("│")) {
         last.bits.set(0, text("└", LINE_FROM));
      }
      return this;
   }

   /** What happened, above the lower line, with buttons for what to do about it. */
   ChatPage say(String text, TextColor colour, List<Bit> buttons) {
      if (text == null || text.isEmpty()) {
         return this;
      }

      double buttonsWide = buttons.stream().mapToDouble(Bit::wide).sum() + SPACE * buttons.size();
      List<String> lines = wrap(text, WIDE, 3);
      for (int i = 0; i < lines.size(); i++) {
         Row row = new Row().add(text(lines.get(i), colour));
         this.said.add(row);
         if (i == lines.size() - 1) {
            Row last = wide(lines.get(i), false) + buttonsWide <= WIDE ? row : new Row();
            if (last != row && !buttons.isEmpty()) {
               this.said.add(last);
            }
            for (Bit button : buttons) {
               last.add(last.bits.isEmpty() ? text("", QUIET) : text(" ", QUIET), button);
            }
         }
      }
      return this;
   }

   /** What a page with more rows than fit shows of them, and the command that turns it. */
   ChatPage turned(int page, java.util.function.IntFunction<String> turn, String of) {
      this.page = page;
      this.turn = turn;
      this.of = of;
      return this;
   }

   int room() {
      return ROWS - AROUND - this.said.size();
   }

   Component draw() {
      int room = this.room();
      List<Row> rows = new ArrayList<>(this.body);
      if (rows.size() > room) {
         int each = room - 1;
         int pages = (rows.size() + each - 1) / each;
         int now = Math.max(1, Math.min(this.page, pages));
         rows = new ArrayList<>(rows.subList((now - 1) * each, Math.min(rows.size(), now * each)));
         while (rows.size() < each) {
            rows.add(new Row());
         }
         rows.add(pager(now, pages, this.turn, this.of));
      }
      while (rows.size() < room) {
         rows.add(new Row());
      }

      TextComponent.Builder out = Component.text().append(this.head.draw()).append(Component.newline()).append(line(0));
      rows.forEach(row -> out.append(Component.newline()).append(row.draw()));
      this.said.forEach(row -> out.append(Component.newline()).append(row.draw()));
      return out.append(Component.newline()).append(line(0)).append(Component.newline()).append(this.foot.draw()).build();
   }

   static Row pager(int now, int pages, java.util.function.IntFunction<String> turn, String of) {
      return new Row().right(pages(now, pages, turn, of));
   }

   static Bit[] pages(int now, int pages, java.util.function.IntFunction<String> turn, String of) {
      return new Bit[] {
         now > 1 ? run("‹", ACT, turn.apply(now - 1), of) : text("‹", OFF),
         text(" " + now + "/" + pages + " ", QUIET),
         now < pages ? run("›", ACT, turn.apply(now + 1), of) : text("›", OFF)
      };
   }

   /** The line across the page, its colour going from one end to the other. */
   private static Component line(int from) {
      TextComponent.Builder out = Component.text();
      int each = SPACE * 4;
      for (int at = from; at < WIDE; at += each) {
         out.append(Component.text("    ", TextColor.lerp((float)at / WIDE, LINE_FROM, LINE_TO), TextDecoration.STRIKETHROUGH));
      }
      return out.build();
   }

   // ---- widths ----------------------------------------------------------------------------------------------

   static double wide(String text, boolean bold) {
      return text.codePoints().mapToDouble(letter -> LetterWidths.of(letter, bold)).sum();
   }

   private static double wide(Component text, boolean bold) {
      boolean own = text.decoration(TextDecoration.BOLD) == TextDecoration.State.NOT_SET ? bold : text.hasDecoration(TextDecoration.BOLD);
      double sum = text instanceof TextComponent letters ? wide(letters.content(), own) : 0;
      for (Component child : text.children()) {
         sum += wide(child, own);
      }
      return sum;
   }

   /** The nearest room that spaces of four and five points can make: one of 11 becomes 12, or 10 where it must not be {@code over}. */
   private static int room(int points, int over) {
      for (int less = 0; points - less >= SPACE; less++) {
         if (less <= over && made(points + less)) {
            return points + less;
         }
         if (made(points - less)) {
            return points - less;
         }
      }
      return SPACE;
   }

   private static boolean made(int points) {
      return points >= SPACE && points % SPACE <= points / SPACE;
   }

   /** Empty room of so many points: spaces, and bold ones, which are a point wider. */
   private static Component gap(int points) {
      for (int wider = 0; wider * BOLD_SPACE <= points; wider++) {
         int rest = points - wider * BOLD_SPACE;
         if (rest % SPACE == 0) {
            Component plain = Component.text(" ".repeat(rest / SPACE));
            return wider == 0 ? plain : plain.append(Component.text(" ".repeat(wider)).decorate(TextDecoration.BOLD));
         }
      }
      return Component.text(" ".repeat(Math.max(1, points / SPACE)));
   }

   /** As much of a text as there is room for. */
   static String cut(String text, double room) {
      if (wide(text, false) <= room) {
         return text;
      }

      double left = room - wide("…", false);
      StringBuilder out = new StringBuilder();
      for (int letter : text.codePoints().toArray()) {
         left -= LetterWidths.of(letter, false);
         if (left < 0) {
            break;
         }
         out.appendCodePoint(letter);
      }
      return left >= 0 && room <= 0 ? "" : out.toString().stripTrailing() + (room >= wide("…", false) ? "…" : "");
   }

   /** A text on as many lines as it needs; what is beyond {@code most} is cut. */
   static List<String> wrap(String text, double room, int most) {
      List<String> lines = new ArrayList<>();
      for (String part : text.strip().split("\n")) {
         String line = "";
         for (String word : part.split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (wide(longer, false) > room && !line.isEmpty()) {
               lines.add(line);
               longer = word;
            }
            line = longer;
         }
         lines.add(line);
      }

      if (lines.size() > most) {
         String rest = String.join(" ", lines.subList(most - 1, lines.size()));
         lines = new ArrayList<>(lines.subList(0, most - 1));
         lines.add(rest);
      }
      lines.replaceAll(line -> cut(line, room));
      return lines;
   }

   /** A text of the game as it looks, on rows of its own: no clicks and nothing under the mouse, which belong to the page. */
   static List<Component> looks(Component text, double room, int most) {
      List<Component> lines = new ArrayList<>();
      List<Glyph> all = new ArrayList<>();
      spread(text, Style.empty(), all);
      int from = 0;
      while (from <= all.size() && lines.size() < most) {
         double at = 0;
         int to = from;
         int space = -1;
         while (to < all.size() && all.get(to).letter() != '\n') {
            at += LetterWidths.of(all.get(to).letter(), all.get(to).style().hasDecoration(TextDecoration.BOLD));
            if (at > room) {
               break;
            }
            space = all.get(to).letter() == ' ' ? to : space;
            to++;
         }

         boolean broken = to < all.size() && all.get(to).letter() != '\n';
         int end = broken && space > from ? space : broken && to == from ? to + 1 : to;
         boolean last = lines.size() == most - 1 && end < all.size();
         lines.add(together(all.subList(from, end), last));
         from = end >= all.size() ? all.size() + 1 : broken && end != space ? end : end + 1;
      }
      return lines;
   }

   private record Glyph(int letter, Style style) {
   }

   private static void spread(Component text, Style around, List<Glyph> out) {
      Style style = around.merge(text.style()).clickEvent(null).hoverEvent(null).insertion(null);
      String content = text instanceof TextComponent letters ? letters.content()
         : text instanceof net.kyori.adventure.text.TranslatableComponent words ? words.key() : text instanceof net.kyori.adventure.text.KeybindComponent key ? key.keybind() : "";
      content.codePoints().forEach(letter -> out.add(new Glyph(letter, style)));
      for (Component child : text.children()) {
         spread(child, style, out);
      }
   }

   private static Component together(List<Glyph> letters, boolean more) {
      TextComponent.Builder out = Component.text();
      StringBuilder run = new StringBuilder();
      Style style = Style.empty();
      for (Glyph one : letters) {
         if (!one.style().equals(style) && run.length() > 0) {
            out.append(Component.text(run.toString(), style));
            run.setLength(0);
         }
         style = one.style();
         run.appendCodePoint(one.letter());
      }
      if (run.length() > 0) {
         out.append(Component.text(run.toString(), style));
      }
      return more ? out.append(Component.text("…", DIM)).build() : out.build();
   }

   /** Shows it: one message, which the game puts on exactly as many rows as a page has. */
   void send(CommandSource source) {
      source.sendMessage(this.draw());
   }
}
