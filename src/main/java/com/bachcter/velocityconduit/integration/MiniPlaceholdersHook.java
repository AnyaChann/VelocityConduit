package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.velocitypowered.api.proxy.Player;
import io.github.miniplaceholders.api.Expansion;
import io.github.miniplaceholders.api.MiniPlaceholders;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/**
 * M33d: the only class that names MiniPlaceholders' API (miniplaceholders-api 3.1.0, provided by MiniPlaceholders at run
 * time). Loaded only after MiniPlaceholders was found, by {@link MiniPlaceholdersIntegration}.
 */
final class MiniPlaceholdersHook implements MiniPlaceholdersAccess {
   static final String EXPANSION = "velocityconduit";

   private volatile Expansion expansion;

   /** Touches MiniPlaceholders' API, so a missing or older one fails here (a LinkageError) and not later. */
   static MiniPlaceholdersAccess connect() {
      MiniPlaceholders.expansionCount();
      return new MiniPlaceholdersHook();
   }

   @Override
   public TagResolver resolver() {
      return MiniPlaceholders.audienceGlobalPlaceholders();
   }

   @Override
   public void register(List<PlaceholderRegistry.Entry> placeholders, Values values, String version) {
      Expansion.Builder builder = Expansion.builder(EXPANSION).author("VelocityConduit").version(version);
      for (PlaceholderRegistry.Entry entry : placeholders) {
         if (entry.scope() == PlaceholderRegistry.Scope.PLAYER) {
            builder.audiencePlaceholder(Player.class, entry.name(), (player, queue, context) -> text(values.of(entry, player, argument(entry, queue))));
         } else {
            builder.globalPlaceholder(entry.name(), (queue, context) -> text(values.of(entry, null, argument(entry, queue))));
         }
      }

      Expansion built = builder.build();
      built.register();
      this.expansion = built;
   }

   private static String argument(PlaceholderRegistry.Entry entry, ArgumentQueue queue) {
      return entry.parameterised() && queue.hasNext() ? queue.pop().value() : null;
   }

   /** A value is always plain text in the other plugin's message too: it can never become a tag there. */
   private static Tag text(String value) {
      return Tag.selfClosingInserting(Component.text(value == null ? "" : value));
   }

   @Override
   public void unregister() {
      Expansion registered = this.expansion;
      this.expansion = null;
      if (registered != null && registered.registered()) {
         registered.unregister();
      }
   }
}
