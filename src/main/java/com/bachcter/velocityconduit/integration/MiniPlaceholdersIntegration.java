package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.bachcter.velocityconduit.util.Usefuls;
import com.velocitypowered.api.plugin.PluginContainer;
import java.util.ArrayList;
import java.util.List;

/**
 * M33d: MiniPlaceholders, both ways. Its tags ({@code <luckperms_prefix>}, every expansion's) are resolved in this
 * plugin's MiniMessage texts for the player who receives them; and this plugin's placeholders are offered to every other
 * plugin's MiniMessage texts as the expansion {@code velocityconduit} ({@code <velocityconduit_var:coins>}). Values cross
 * as plain text both ways, so a value never becomes a tag. Adds no vocabulary of its own.
 */
public final class MiniPlaceholdersIntegration extends PluginApiIntegration {
   public static final String ID = "miniplaceholders";

   private volatile MiniPlaceholdersAccess access;

   public MiniPlaceholdersIntegration() {
      super(ID, "MiniPlaceholders", "miniplaceholders");
   }

   @Override
   protected String connect(Context context, PluginContainer container) {
      this.access = MiniPlaceholdersHook.connect();
      return null;
   }

   @Override
   protected String how() {
      return Messages.server("log.integration.miniplaceholders.both", "expansion", MiniPlaceholdersHook.EXPANSION);
   }

   @Override
   protected void listen(Context context, Services services) {
      MiniPlaceholdersAccess mini = this.access;
      if (mini == null) {
         return;
      }

      PlaceholderRegistry registry = Usefuls.placeholders();
      List<PlaceholderRegistry.Entry> ours = new ArrayList<>();
      for (String name : registry.names()) {
         PlaceholderRegistry.Entry entry = registry.find(name);
         if (entry != null) {
            ours.add(entry);
         }
      }

      mini.register(ours, (entry, player, argument) -> this.guarded(() -> argument == null ? entry.value(player) : entry.value(player, argument), ""),
         com.bachcter.velocityconduit.VelocityConduit.VERSION);
      // their tags in this plugin's texts, only while this integration is active
      MessageFormatParser.extraTags(() -> {
         if (!this.active()) {
            return null;
         }

         try {
            return mini.resolver();
         } catch (RuntimeException | LinkageError e) {
            this.failed(e);
            return null;
         }
      });
   }

   @Override
   public void stop() {
      MessageFormatParser.extraTags(null);
      MiniPlaceholdersAccess mini = this.access;
      if (mini != null) {
         try {
            mini.unregister();
         } catch (RuntimeException | LinkageError e) {
            this.failed(e);
         }
      }
   }
}
