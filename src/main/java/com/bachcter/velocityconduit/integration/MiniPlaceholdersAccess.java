package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.velocitypowered.api.proxy.Player;
import java.util.List;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/**
 * M33d: what {@link MiniPlaceholdersIntegration} does with MiniPlaceholders, without naming its types (only Adventure's,
 * which the proxy always has). {@link MiniPlaceholdersHook} implements it.
 */
interface MiniPlaceholdersAccess {
   /** MiniPlaceholders' tags (every expansion's), for the player who receives a text and global ones. */
   TagResolver resolver();

   /** Offers this plugin's placeholders to MiniPlaceholders as the expansion {@code velocityconduit}. */
   void register(List<PlaceholderRegistry.Entry> placeholders, Values values, String version);

   /** Withdraws the expansion. */
   void unregister();

   /** Reads one of this plugin's placeholders for MiniPlaceholders; never throws. */
   interface Values {
      String of(PlaceholderRegistry.Entry entry, Player player, String argument);
   }
}
