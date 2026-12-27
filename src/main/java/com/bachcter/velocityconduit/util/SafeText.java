package com.bachcter.velocityconduit.util;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * Texts on their way to a player. An owner may write one as long and as colourful as they like, but a game client that is
 * sent a text it cannot read closes the connection: since 1.20.3 it reads texts nested at most 512 levels (two for each
 * text inside another) and pieces of at most 65,535 bytes, before that at most 262,144 characters of JSON, and before 1.13
 * at most 32,767. Such a text gets a form every client reads here, and looks the same; every other text stays as it is.
 *
 * <p>Nothing here calls itself for a text inside a text: a picture drawn with {@code <#ff0000>█<#00ff00>█…} is nested once
 * for every colour that is not closed, thousands of levels, more than a thread's stack holds.
 */
public final class SafeText {
   /** Far inside what a client reads: values and links that are put in later add levels of their own. */
   private static final int MAX_DEPTH = 60;
   /** In letters; one letter is at most three bytes. */
   private static final int MAX_PIECE = 16_000;
   private static final int MAX_JSON = 200_000;
   private static final int MAX_JSON_BEFORE_1_13 = 24_000;

   private SafeText() {
   }

   /** What a client has to read; {@code json} is a careful estimate, never too low. */
   record Size(int nodes, int depth, int longest, long json) {
   }

   private record Inside(Component text, int depth) {
   }

   static Size size(Component text) {
      ArrayDeque<Inside> open = new ArrayDeque<>();
      open.push(new Inside(text, 1));
      int nodes = 0;
      int depth = 0;
      int longest = 0;
      long json = 0L;
      while (!open.isEmpty()) {
         Inside next = open.pop();
         Component one = next.text();
         nodes++;
         depth = Math.max(depth, next.depth());
         json += 45;
         if (one instanceof TextComponent words) {
            longest = Math.max(longest, words.content().length());
            json += written(words.content());
         } else {
            json += one.children(List.of()).toString().length();
         }

         if (!one.style().isEmpty()) {
            json += styled(one);
            if (hover(one) != null) {
               Size inside = size(hover(one));
               nodes += inside.nodes();
               depth = Math.max(depth, next.depth() + 1 + inside.depth());
               longest = Math.max(longest, inside.longest());
               json += 2 * inside.json();
            }
         }

         for (Component child : one.children()) {
            open.push(new Inside(child, next.depth() + 1));
         }
      }

      return new Size(nodes, depth, longest, json);
   }

   /** Whether a letter is anywhere in the words of the text. */
   static boolean has(Component text, char letter) {
      ArrayDeque<Component> open = new ArrayDeque<>();
      open.push(text);
      while (!open.isEmpty()) {
         Component next = open.pop();
         if (!(next instanceof TextComponent words) || words.content().indexOf(letter) >= 0) {
            return true;
         }

         next.children().forEach(open::push);
      }

      return false;
   }

   private static long styled(Component one) {
      long json = one.color() == null ? 0L : 25L;
      for (TextDecoration.State state : one.decorations().values()) {
         json += state == TextDecoration.State.NOT_SET ? 0L : 24L;
      }

      json += one.font() == null ? 0L : 12L + one.font().asString().length();
      json += one.insertion() == null ? 0L : 16L + written(one.insertion());
      json += one.clickEvent() == null ? 0L : 60L + written(one.clickEvent().toString());
      return json + (one.hoverEvent() == null ? 0L : hover(one) == null ? 200L + one.hoverEvent().toString().length() : 60L);
   }

   /** The letters a text takes in JSON. */
   private static long written(String text) {
      long letters = text.length();
      for (int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);
         letters += c == '"' || c == '\\' || c == '\n' ? 1L : c < ' ' || c == '\u2028' || c == '\u2029' ? 5L : 0L;
      }

      return letters;
   }

   private static Component hover(Component one) {
      HoverEvent<?> event = one.hoverEvent();
      return event != null && event.value() instanceof Component text ? text : null;
   }

   /** The text as it is, or, when it is nested too deep or a piece of it is too long, the same text as one row of pieces. */
   public static Component flat(Component text) {
      Size size = size(text);
      return size.depth() <= MAX_DEPTH && size.longest() <= MAX_PIECE ? text : joined(pieces(text, MAX_PIECE, false));
   }

   /**
    * The text as pieces that follow one another, each with the whole of its own style.
    *
    * @param longest the most letters of one piece
    * @param lines   whether a piece also ends after a line break
    */
   private static List<Component> pieces(Component text, int longest, boolean lines) {
      record Pending(Component text, Style around) {
      }

      List<Component> out = new ArrayList<>();
      ArrayDeque<Pending> open = new ArrayDeque<>();
      open.push(new Pending(text, Style.empty()));
      while (!open.isEmpty()) {
         Pending next = open.pop();
         Style style = next.text().style().merge(next.around(), Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
         List<Component> children = next.text().children();
         for (int i = children.size() - 1; i >= 0; i--) {
            open.push(new Pending(children.get(i), style));
         }

         Component own = next.text().children(List.of()).style(style);
         if (hover(own) != null) {
            own = own.hoverEvent(HoverEvent.showText(flat(hover(own))));
         }

         if (!(own instanceof TextComponent words)) {
            out.add(own);
            continue;
         }

         String content = words.content();
         int from = 0;
         while (from < content.length()) {
            int to = Math.min(content.length(), from + longest);
            int line = lines ? content.indexOf('\n', from) + 1 : 0;
            if (line > 0 && line < to) {
               to = line;
            } else if (to < content.length() && Character.isHighSurrogate(content.charAt(to - 1))) {
               to--;
            }

            out.add(from == 0 && to == content.length() ? own : words.content(content.substring(from, to)));
            from = to;
         }
      }

      return out;
   }

   private static Component joined(List<Component> pieces) {
      return pieces.size() == 1 ? pieces.get(0) : Component.text().append(pieces).build();
   }

   private static int most(Player receiver) {
      ProtocolVersion version = receiver == null ? null : receiver.getProtocolVersion();
      return version == null || version.compareTo(ProtocolVersion.MINECRAFT_1_13) >= 0 ? MAX_JSON : MAX_JSON_BEFORE_1_13;
   }

   /** For a place that shows one text (a title, the action bar, the tab list): as much of it as this player's client reads. */
   public static Component fit(Component text, Player receiver) {
      int most = most(receiver);
      if (size(text).json() <= most) {
         return text;
      }

      List<Component> kept = new ArrayList<>();
      long taken = 0L;
      for (Component piece : pieces(text, most / 8, false)) {
         Component one = small(piece, most);
         taken += size(one).json();
         if (taken > most) {
            break;
         }

         kept.add(one);
      }

      return kept.isEmpty() ? Component.empty() : joined(kept);
   }

   /** A piece whose hover text or link alone is more than the client reads goes without them. */
   private static Component small(Component piece, int most) {
      return size(piece).json() <= most / 2 ? piece : piece.hoverEvent(null).clickEvent(null).insertion(null);
   }

   /** A chat text for any number of players: one message, or several where it is too long for a player's client. */
   public static final class Chat {
      private final Component text;
      private final long json;
      private final java.util.Map<Integer, List<Component>> parted = new java.util.HashMap<>();

      public Chat(Component text) {
         this.text = text;
         this.json = size(text).json();
      }

      /** The messages in their order; a text that is too long is parted at its line breaks. */
      public List<Component> forPlayer(Player receiver) {
         int most = most(receiver);
         return this.json <= most ? List.of(this.text) : this.parted.computeIfAbsent(most, limit -> parts(this.text, limit));
      }
   }

   private static List<Component> parts(Component text, int most) {
      List<Component> done = new ArrayList<>();
      List<Component> message = new ArrayList<>();
      List<Component> line = new ArrayList<>();
      long messageSize = 0L;
      long lineSize = 0L;
      for (Component whole : pieces(text, most / 8, true)) {
         Component piece = small(whole, most);
         long size = size(piece).json();
         while (messageSize + lineSize + size > most && !(message.isEmpty() && line.isEmpty())) {
            if (message.isEmpty()) {
               message.addAll(line); // a line too long for one message goes on in the next
               line.clear();
               lineSize = 0L;
            }

            done.add(message(message));
            message.clear();
            messageSize = 0L;
         }

         line.add(piece);
         lineSize += size;
         if (piece instanceof TextComponent words && words.content().endsWith("\n")) {
            message.addAll(line);
            messageSize += lineSize;
            line.clear();
            lineSize = 0L;
         }
      }

      message.addAll(line);
      if (!message.isEmpty()) {
         done.add(message(message));
      }

      return done;
   }

   /** The pieces as one message; its end is a line break already. */
   private static Component message(List<Component> pieces) {
      List<Component> all = new ArrayList<>(pieces);
      if (all.get(all.size() - 1) instanceof TextComponent last && last.content().endsWith("\n")) {
         all.set(all.size() - 1, last.content(last.content().substring(0, last.content().length() - 1)));
      }

      return joined(all);
   }
}
