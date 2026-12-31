package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.animation.Animation;
import com.bachcter.velocityconduit.animation.Animation.Audience;
import com.bachcter.velocityconduit.animation.Animation.Busy;
import com.bachcter.velocityconduit.animation.Animations;
import com.bachcter.velocityconduit.animation.LineSettings;
import com.bachcter.velocityconduit.animation.LineSettings.Place;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Text that moves on the action bar, as a title, as a subtitle or on a boss bar. Animations that follow each other in a list
 * play together when each but the last says {@code wait: false}, all are for the same players and each has a place of its own;
 * the last of them then starts them all.
 */
public final class AnimationAction implements VisibleAction, LastingAction {
   private final LineSettings line;
   private final Audience to;
   private final Recipients chosen;
   private final String permission;
   private final Busy busy;
   private final boolean waits;
   private final String where;
   private final List<CommandParameter> parameters;
   /** The lines that play together, in the last of them; null in the others. */
   private Animation animation;

   /**
    * @param waits whether the next action waits until the animation is over
    * @param where the place in the file, for the same animation after a reload
    */
   public AnimationAction(LineSettings line, Audience to, String permission, Busy busy, boolean waits, String where, List<CommandParameter> parameters) {
      this(line, to, null, permission, busy, waits, where, parameters);
   }

   /** @param chosen who sees it when {@code to} is {@link Audience#CHOSEN}; null otherwise */
   AnimationAction(LineSettings line, Audience to, Recipients chosen, String permission, Busy busy, boolean waits, String where, List<CommandParameter> parameters) {
      this.line = line;
      this.to = to;
      this.chosen = chosen;
      this.permission = permission;
      this.busy = busy;
      this.waits = waits;
      this.where = where;
      this.parameters = parameters;
      this.animation = new Animation(where, List.of(line), to, chosen, permission, busy);
   }

   /** Finds the animations in a list that play together. */
   static void join(List<ActionSequence.Step> steps) {
      List<AnimationAction> group = new ArrayList<>();
      for (ActionSequence.Step step : steps) {
         // one with a condition of its own (M43d) may not play at all: it plays alone
         AnimationAction next = step.action() instanceof AnimationAction one && step.check() == null ? one : null;
         if (!group.isEmpty() && (next == null || !next.follows(group))) {
            together(group);
            group.clear();
         }
         if (next != null) {
            group.add(next);
         }
      }
      together(group);
   }

   private boolean follows(List<AnimationAction> group) {
      AnimationAction before = group.get(group.size() - 1);
      Set<Place> taken = EnumSet.noneOf(Place.class);
      group.forEach(one -> taken.add(one.line.show()));
      return !before.waits && before.to == this.to && Objects.equals(before.chosen == null ? null : before.chosen.text(), this.chosen == null ? null : this.chosen.text()) && before.busy == this.busy && Objects.equals(before.permission, this.permission) && !taken.contains(this.line.show());
   }

   private static void together(List<AnimationAction> group) {
      if (group.size() < 2) {
         return;
      }

      AnimationAction last = group.get(group.size() - 1);
      last.animation = new Animation(group.get(0).where, group.stream().map(one -> one.line).toList(), last.to, last.chosen, last.permission, last.busy);
      group.subList(0, group.size() - 1).forEach(one -> one.animation = null);
   }

   /** The lines this action starts; null when another action of the list starts it. */
   public Animation animation() {
      return this.animation;
   }

   public LineSettings line() {
      return this.line;
   }

   /** Whether others than the player it runs for see it. */
   public boolean forOthers() {
      return this.to != Audience.PLAYER;
   }

   @Override
   public long runFor(ExecutionContext context) {
      if (this.animation == null) {
         return 0L;
      }

      Animations.Run run = Animations.all().start(this.animation, context, this.parameters);
      return this.waits ? run.millis() : 0L;
   }

   /** The viewer alone sees it, whoever a real run would show it to. */
   @Override
   public Runnable show(ExecutionContext context) {
      return this.showing(context).takeAway();
   }

   @Override
   public Showing showing(ExecutionContext context) {
      if (this.animation == null) {
         return new Showing(null, 0L, false);
      }

      Animations.Run run = Animations.all().show(this.animation, context, this.parameters);
      return new Showing(run.stop(), run.millis(), this.waits);
   }
}
