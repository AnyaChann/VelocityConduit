package com.bachcter.velocityconduit.game;

import com.bachcter.velocityconduit.game.GameTable.Packet;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;

/**
 * M43f: the lines at the right side of one player's screen. The game has no such thing as lines: it shows names with points,
 * sorted by them. Since 1.20.3 a name can be shown as any text; before that each is an unseen name in a team of its own, and the
 * text stands in front of it. Before 1.13 only 16 letters fit in front and behind, so the middle of a long line becomes the name.
 *
 * <p>Everything here happens on the player's own thread.
 */
final class SidebarView {
   static final int MAX_LINES = 15;
   private static final int SIDE = 1, CREATE = 0, REMOVE = 1, CHANGE = 2, JOIN = 3, LEAVE = 4;
   private static final int PART = 16, NAME = 40;
   private final Line line;
   private final String id;
   private Component title;
   private final List<Row> rows = new ArrayList<>();

   /** One line as it was sent; the last three only before 1.13. */
   private record Row(Component text, String front, String name, String back) {
   }

   SidebarView(Line line, int count) {
      this.line = line;
      this.id = "vc" + count;
   }

   private GameTable table() {
      return this.line.table();
   }

   void show(Component title, List<Component> lines) {
      this.title = title;
      this.objective(CREATE);
      this.write(lines);
      this.line.send(display(this.table(), this.id));
   }

   /** Only what is different is sent. */
   void change(Component title, List<Component> lines) {
      if (!title.equals(this.title)) {
         this.title = title;
         this.objective(CHANGE);
      }
      this.write(lines);
   }

   /** Everything of it goes away; what the server behind shows there comes back when it is named. */
   void hide(String server) {
      for (int index = this.rows.size() - 1; index >= 0; index--) {
         this.take(index);
      }
      this.line.send(new Out(this.table(), Packet.OBJECTIVE).words(this.id).one(REMOVE));
      if (server != null) {
         this.line.send(display(this.table(), server));
      }
   }

   static Out display(GameTable table, String objective) {
      return new Out(table, Packet.DISPLAY).one(SIDE).words(objective);
   }

   private void objective(int what) {
      Out out = new Out(this.table(), Packet.OBJECTIVE).words(this.id).one(what);
      if (!this.table().from(GameTable.V1_13)) {
         out.words(cut(Out.coded(this.title), 32)).words("integer");
      } else {
         out.text(this.title).number(0);
         if (this.table().from(GameTable.V1_20_3)) {
            out.yes(true).number(0); // the points at the right are not shown
         }
      }
      this.line.send(out);
   }

   private void write(List<Component> lines) {
      int count = Math.min(MAX_LINES, lines.size());
      for (int index = 0; index < count; index++) {
         Component text = lines.get(index);
         if (index >= this.rows.size()) {
            this.rows.add(this.put(index, this.row(index, text), null));
         } else if (!text.equals(this.rows.get(index).text())) {
            this.rows.set(index, this.put(index, this.row(index, text), this.rows.get(index)));
         }
      }
      for (int index = this.rows.size() - 1; index >= count; index--) {
         this.take(index);
         this.rows.remove(index);
      }
   }

   private Row row(int index, Component text) {
      if (this.table().from(GameTable.V1_20_3)) {
         return new Row(text, "", "vc" + index, "");
      }

      String unseen = "§" + Integer.toHexString(index);
      if (this.table().from(GameTable.V1_13)) {
         return new Row(text, "", unseen + "§r", "");
      }

      String all = Out.coded(text), front = cut(all, PART), rest = all.substring(front.length());
      if (rest.isEmpty()) {
         return new Row(text, front, unseen + "§r", "");
      }
      String start = unseen + codes(front), middle = cut(rest, NAME - start.length()), last = rest.substring(middle.length());
      return new Row(text, front, start + middle, last.isEmpty() ? "" : cut(codes(start + middle) + last, PART));
   }

   private Row put(int index, Row now, Row before) {
      if (this.table().from(GameTable.V1_20_3)) {
         this.line.send(new Out(this.table(), Packet.SCORE).words(now.name()).words(this.id).number(MAX_LINES - index).yes(true).text(now.text()).yes(false));
         return now;
      }

      this.team(index, before == null ? CREATE : CHANGE, now);
      if (before == null || !before.name().equals(now.name())) {
         if (before != null) {
            this.points(before.name(), index, false);
            this.line.send(new Out(this.table(), Packet.TEAM).words(this.team(index)).one(LEAVE).number(1).words(before.name()));
            this.line.send(new Out(this.table(), Packet.TEAM).words(this.team(index)).one(JOIN).number(1).words(now.name()));
         }
         this.points(now.name(), index, true);
      }
      return now;
   }

   private void take(int index) {
      Row row = this.rows.get(index);
      if (this.table().from(GameTable.V1_20_3)) {
         this.line.send(new Out(this.table(), Packet.RESET_SCORE).words(row.name()).yes(true).words(this.id));
      } else {
         this.points(row.name(), index, false);
         this.line.send(new Out(this.table(), Packet.TEAM).words(this.team(index)).one(REMOVE));
      }
   }

   private void points(String name, int index, boolean there) {
      Out out = new Out(this.table(), Packet.SCORE).words(name).one(there ? 0 : 1).words(this.id);
      this.line.send(there ? out.number(MAX_LINES - index) : out);
   }

   private String team(int index) {
      return this.id + "_" + index;
   }

   private void team(int index, int what, Row row) {
      Out out = new Out(this.table(), Packet.TEAM).words(this.team(index)).one(what);
      if (this.table().from(GameTable.V1_13)) {
         out.text(Component.empty()).one(0).words("always").words("always").number(21).text(row.text()).text(Component.empty());
      } else {
         out.words("").words(row.front()).words(row.back()).one(0).words("always");
         if (this.table().from(GameTable.V1_9)) {
            out.words("always");
         }
         out.one(-1);
      }
      if (what == CREATE) {
         out.number(1).words(row.name());
      }
      this.line.send(out);
   }

   /** So many letters at most, and no code cut in half. */
   static String cut(String text, int most) {
      if (text.length() <= most) {
         return text;
      }
      return text.substring(0, text.charAt(most - 1) == '§' ? most - 1 : most);
   }

   /** The codes that count at the end of the text. */
   static String codes(String text) {
      String codes = "";
      for (int index = 0; index + 1 < text.length(); index++) {
         if (text.charAt(index) == '§') {
            char code = Character.toLowerCase(text.charAt(index + 1));
            codes = code == 'r' ? "" : code >= 'k' && code <= 'o' ? codes + "§" + code : "§" + code;
         }
      }
      return codes;
   }
}
