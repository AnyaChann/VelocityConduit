package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import net.kyori.adventure.bossbar.BossBar;

/** Shows a boss bar to the player and removes it again after the given time. Does not block the sequence. */
public final class BossBarAction implements VisibleAction {
   private final String message;
   private final BossBar.Color color;
   private final BossBar.Overlay overlay;
   private final float progress;
   private final long durationMillis;
   private final List<CommandParameter> parameters;
   private final ActionSequence.Scheduler scheduler;

   public BossBarAction(
      String message,
      BossBar.Color color,
      BossBar.Overlay overlay,
      float progress,
      long durationMillis,
      List<CommandParameter> parameters,
      ActionSequence.Scheduler scheduler
   ) {
      this.message = message;
      this.color = color;
      this.overlay = overlay;
      this.progress = progress;
      this.durationMillis = durationMillis;
      this.parameters = parameters;
      this.scheduler = scheduler;
   }

   @Override
   public void run(ExecutionContext context) {
      Runnable takeAway = this.show(context);
      if (!WaitingRuns.all().start(this, context.player(), this.durationMillis, this.scheduler, takeAway)) {
         takeAway.run(); // nobody would be there to do it later
      }
   }

   /** Whoever shows it takes it away: after {@link #shownMillis}, or sooner. */
   @Override
   public Runnable show(ExecutionContext context) {
      Player player = context.player();
      BossBar bar = BossBar.bossBar(context.shown(this.message, this.parameters), this.progress, this.color, this.overlay);
      player.showBossBar(bar);
      return () -> {
         try {
            player.hideBossBar(bar);
         } catch (Exception ignored) {
            // the player is gone, so the bar is gone too
         }
      };
   }

   @Override
   public long shownMillis() {
      return this.durationMillis;
   }

   @Override
   public boolean staysUntilTakenAway() {
      return true;
   }
}