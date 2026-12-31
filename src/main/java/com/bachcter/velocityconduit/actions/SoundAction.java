package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.util.Usefuls;

/** Plays a sound to the player. The id is validated when the config is loaded. */
public final class SoundAction implements VisibleAction {
   private final String sound;
   private final float volume;
   private final float pitch;

   public SoundAction(String sound, float volume, float pitch) {
      this.sound = sound;
      this.volume = volume;
      this.pitch = pitch;
   }

   @Override
   public void run(ExecutionContext context) {
      Usefuls.playSound(context.receiver(), this.sound, this.volume, this.pitch);
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return null;
   }
}