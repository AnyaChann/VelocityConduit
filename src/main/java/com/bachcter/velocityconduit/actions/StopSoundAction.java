package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import java.util.Locale;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.SoundStop;

/** M43d: stops one sound, or every sound the player hears. */
public final class StopSoundAction implements VisibleAction {
   private final SoundStop stop;

   /** @param sound the id as it is written, checked before; null for every sound */
   public StopSoundAction(String sound) {
      this.stop = sound == null ? SoundStop.all() : SoundStop.named(Key.key(sound.toLowerCase(Locale.ROOT)));
   }

   @Override
   public void run(ExecutionContext context) {
      Player player = context.receiver();
      player.stopSound(this.stop);
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return null;
   }
}
