package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * M43b: {@code while-running}, what happens when a command or trigger starts again for a player before it is over for them.
 * It is over when its list has come to the end, with every delay and every action that is waited for; what it left on the
 * screen does not count.
 */
public final class OneAtATime {
   public enum Mode {
      /** Both run side by side, as it always was. */
      TOGETHER,
      /** The new one does not start. */
      SKIP,
      /** The one before ends where it stands, and the new one starts. */
      RESTART,
      /** The new one waits until the one before is over. */
      QUEUE;

      public final String id = this.name().toLowerCase(Locale.ROOT);

      /** The mode with this name, or null. */
      public static Mode of(String id) {
         for (Mode mode : values()) {
            if (mode.id.equalsIgnoreCase(id)) {
               return mode;
            }
         }

         return null;
      }

      public static List<String> ids() {
         return Arrays.stream(values()).map(mode -> mode.id).toList();
      }
   }

   /** The field of a command or trigger that says it. */
   public static final String FIELD = "while-running";

   private static final OneAtATime ALL = new OneAtATime();

   /** What runs for a player, by the definition; what runs without a player is under null. */
   private final Map<Player, Map<String, Slot>> slots = new IdentityHashMap<>();

   /** The one all commands and triggers use. */
   public static OneAtATime all() {
      return ALL;
   }

   /** One definition for one player: who runs, and who waits for it to be over. */
   private static final class Slot {
      private Ticket holder;
      private final ArrayDeque<Ticket> line = new ArrayDeque<>();
   }

   /** The right to run now. Whoever gets one gives it back, also when nothing comes of the run; twice does no harm. */
   public final class Ticket {
      private final Player player;
      private final String definition;
      /** For one that stands in line. */
      private WaitingRuns.Kept turn;
      private ActionSequence.Scheduler scheduler;
      private ListRun run;
      private boolean ended;

      private Ticket(Player player, String definition) {
         this.player = player;
         this.definition = definition;
      }

      /** This run holds it from now on. */
      void holds(ListRun run) {
         boolean late;
         synchronized (OneAtATime.this) {
            this.run = run;
            late = this.ended;
         }

         if (late) {
            run.end();
         }
      }

      /** Not needed any more: whoever stands in line for it is next. */
      public void giveBack() {
         Ticket next = OneAtATime.this.free(this);
         if (next != null) {
            next.turn.after(0L, next.scheduler);
         }
      }

      /** Another one takes its place. */
      private void end() {
         ListRun run;
         synchronized (OneAtATime.this) {
            this.ended = true;
            run = this.run;
         }

         if (run != null) {
            run.end();
         }
      }
   }

   /** What came of asking to start. */
   public enum Answer {
      /** It may start now, with the ticket. */
      START,
      /** It is called when its turn has come. */
      LATER,
      /** It does not start, for the one before is not over. */
      NO,
      /** It does not start: too many stand in line already, and memory has no room for more. */
      FULL
   }

   /** @param ticket goes with {@link Answer#START}; null otherwise */
   public record Turn(Answer answer, Ticket ticket) {
   }

   /**
    * Asks whether a definition may start for a player now.
    *
    * @param definition which one, commands and triggers apart
    * @param player     null for a trigger that runs for the proxy
    * @param scheduler  what calls {@code later}
    * @param later      starts it when its turn has come; it has to give the ticket back
    */
   public Turn ask(Mode mode, String definition, Player player, ActionSequence.Scheduler scheduler, Consumer<Ticket> later) {
      Ticket mine = new Ticket(player, definition);
      Ticket before = null;
      synchronized (this) {
         Slot slot = this.slots.computeIfAbsent(player, who -> new HashMap<>(4)).computeIfAbsent(definition, what -> new Slot());
         if (slot.holder != null && mode == Mode.QUEUE) {
            mine.scheduler = scheduler;
            mine.turn = WaitingRuns.all().keep(slot, player, () -> later.accept(mine), null);
            if (mine.turn == null) {
               return new Turn(Answer.FULL, null);
            }

            slot.line.add(mine);
            return new Turn(Answer.LATER, null);
         }

         // what its own last action starts comes after it, not beside it: a trigger that calls itself at the end
         if (slot.holder != null && mode == Mode.SKIP && (slot.holder.run == null || !slot.holder.run.isEndingHere())) {
            return new Turn(Answer.NO, null);
         }

         before = slot.holder;
         slot.holder = mine;
      }

      if (before != null) {
         before.end();
      }

      return new Turn(Answer.START, mine);
   }

   /** @return who is next, and holds it from now on */
   private synchronized Ticket free(Ticket ticket) {
      Map<String, Slot> own = this.slots.get(ticket.player);
      Slot slot = own == null ? null : own.get(ticket.definition);
      if (slot == null || slot.holder != ticket) {
         return null; // another one has taken its place
      }

      slot.holder = slot.line.poll();
      if (slot.holder == null) {
         own.remove(ticket.definition);
         if (own.isEmpty()) {
            this.slots.remove(ticket.player);
         }
      }

      return slot.holder;
   }

   /** The player has left the proxy: nothing of theirs is kept. */
   public synchronized void left(Player player) {
      this.slots.remove(player);
   }
}
