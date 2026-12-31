package com.bachcter.velocityconduit.animation;

import com.bachcter.velocityconduit.animation.LineSettings.Place;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Lines that play together, as they are written, for whom they play, and what happens where something is shown already. */
public final class Animation {
   /** Who sees it: the player it runs for, everybody on that player's server, or everybody. */
   public enum Audience {
      PLAYER, SERVER, EVERYONE,
      /** M43d: those who are named: a server, a permission, a player ({@link Animation#chosen}). */
      CHOSEN
   }

   /** What happens for a player who is being shown another animation or a title at the same place. */
   public enum Busy {
      /** The new one takes its place. */
      REPLACE,
      /** The new one begins when the other is over. */
      WAIT,
      /** The new one is not shown to that player. */
      SKIP
   }

   static final int ACTION_BAR = 1;
   /** A title and its subtitle are one place: the game shows and hides them together. */
   static final int TITLE = 2;
   static final int BOSS_BAR = 4;

   private final String id;
   private final List<LineSettings> lines;
   private final Audience to;
   private final com.bachcter.velocityconduit.actions.Recipients chosen;
   private final String permission;
   private final Busy busy;
   private final int places;
   private final String texts;
   private volatile List<double[]> widths;

   /**
    * @param id         where it is written, which stays the same when the files are read again
    * @param permission only players who have it see the animation; null for everyone in {@code to}
    */
   public Animation(String id, List<LineSettings> lines, Audience to, String permission, Busy busy) {
      this(id, lines, to, null, permission, busy);
   }

   /** @param chosen who sees it when {@code to} is {@link Audience#CHOSEN}; null otherwise */
   public Animation(String id, List<LineSettings> lines, Audience to, com.bachcter.velocityconduit.actions.Recipients chosen, String permission, Busy busy) {
      this.chosen = chosen;
      this.id = id;
      this.lines = List.copyOf(lines);
      this.to = to;
      this.permission = permission;
      this.busy = busy;
      int places = 0;
      for (LineSettings line : lines) {
         places |= place(line.show());
      }
      this.places = places;
      this.texts = lines.stream().map(line -> line.drawn() ? line.frames().stream().map(LineSettings.Drawn::text).filter(text -> text.indexOf('%') >= 0).collect(Collectors.joining("\n"))
         : line.text() + "\n" + line.end()).collect(Collectors.joining("\n"));
   }

   static int place(Place show) {
      return show == Place.ACTIONBAR ? ACTION_BAR : show == Place.BOSSBAR ? BOSS_BAR : TITLE;
   }

   public String id() {
      return this.id;
   }

   public List<LineSettings> lines() {
      return this.lines;
   }

   public Audience to() {
      return this.to;
   }

   /** Who sees it when {@link #to} says {@link Audience#CHOSEN}; null otherwise. */
   public com.bachcter.velocityconduit.actions.Recipients chosen() {
      return this.chosen;
   }

   public String permission() {
      return this.permission;
   }

   public Busy busy() {
      return this.busy;
   }

   int places() {
      return this.places;
   }

   /** Every text in which a placeholder can stand. */
   String texts() {
      return this.texts;
   }

   AnimationScene scene(Words words) {
      return AnimationScene.of(this.lines, words, this.widths());
   }

   /** How wide the frames are that somebody drew; reading thousands of them again for every run would take long. */
   private List<double[]> widths() {
      List<double[]> known = this.widths;
      if (known == null) {
         known = new ArrayList<>();
         for (LineSettings line : this.lines) {
            known.add(line.drawn() ? line.frames().stream().mapToDouble(frame -> MessageFormatParser.sameForAll(frame.text())
               ? Letters.length(Letters.of(MessageFormatParser.deserialize(frame.text()))) : Double.NaN).toArray() : null);
         }
         this.widths = known;
      }
      return known;
   }
}
