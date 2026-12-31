package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.animation.Animations;
import com.bachcter.velocityconduit.animation.LineSettings.Place;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.time.Duration;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;

/** Shows a title and/or subtitle. Fade times are in ticks (20 per second). */
public final class TitleAction implements VisibleAction {
   private final String title;
   private final String subtitle;
   private final int fadeInTicks;
   private final int stayTicks;
   private final int fadeOutTicks;
   private final List<CommandParameter> parameters;

   /** @param title or subtitle may be null, not both */
   public TitleAction(String title, String subtitle, int fadeInTicks, int stayTicks, int fadeOutTicks, List<CommandParameter> parameters) {
      this.title = title;
      this.subtitle = subtitle;
      this.fadeInTicks = fadeInTicks;
      this.stayTicks = stayTicks;
      this.fadeOutTicks = fadeOutTicks;
      this.parameters = parameters;
   }

   @Override
   public void run(ExecutionContext context) {
      Component titleText = this.title == null ? Component.empty() : context.shown(this.title, this.parameters);
      Component subtitleText = this.subtitle == null ? Component.empty() : context.shown(this.subtitle, this.parameters);
      Title.Times times = Title.Times.times(ticks(this.fadeInTicks), ticks(this.stayTicks), ticks(this.fadeOutTicks));
      Animations.all().plain(context.receiver(), Place.TITLE, this.shownMillis());
      context.receiver().showTitle(Title.title(titleText, subtitleText, times));
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return context.receiver()::clearTitle;
   }

   @Override
   public long shownMillis() {
      return (this.fadeInTicks + (long)this.stayTicks + this.fadeOutTicks) * 50L;
   }

   private static Duration ticks(int ticks) {
      return Duration.ofMillis(ticks * 50L);
   }
}