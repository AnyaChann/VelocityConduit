package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.player.ResourcePackInfo;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

/**
 * M17F.2: offers the player a resource pack. The pack's id is derived from its URL, so offering the same pack again
 * replaces it instead of stacking a copy. The player's answer arrives later as an {@code on: resource_pack} event.
 *
 * <p>With {@code required: true} the client offers only "accept" or "disconnect", so a draft with a required pack is
 * privileged (see {@link com.bachcter.velocityconduit.editor.DraftInspector}).
 */
public final class ResourcePackAction implements OutcomeAction {
   private final String url;
   private final byte[] hash;
   private final boolean required;
   private final String prompt;
   private final List<CommandParameter> parameters;
   private final Function<String, ResourcePackInfo.Builder> builders;

   public ResourcePackAction(String url, byte[] hash, boolean required, String prompt, List<CommandParameter> parameters) {
      this(url, hash, required, prompt, parameters, address -> VelocityConduit.instance.getProxy().createResourcePackBuilder(address));
   }

   /** For checks: where the pack builder comes from instead of the proxy. */
   public ResourcePackAction(String url, byte[] hash, boolean required, String prompt, List<CommandParameter> parameters,
                             Function<String, ResourcePackInfo.Builder> builders) {
      this.url = url;
      this.hash = hash == null ? null : hash.clone();
      this.required = required;
      this.prompt = prompt;
      this.parameters = List.copyOf(parameters);
      this.builders = builders;
   }

   public boolean required() {
      return this.required;
   }

   /** The id the pack is offered under: the same URL always gives the same id. */
   public static UUID packId(String url) {
      return UUID.nameUUIDFromBytes(("velocityconduit:pack:" + url).getBytes(StandardCharsets.UTF_8));
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.receiver();
      if (player == null || !player.isActive()) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(Text.of("runtime.resourcePack.noPlayer")));
      }

      try {
         ResourcePackInfo.Builder builder = this.builders.apply(this.url).setId(packId(this.url)).setShouldForce(this.required);
         if (this.hash != null) {
            builder.setHash(this.hash.clone());
         }

         if (this.prompt != null) {
            builder.setPrompt(context.shown(this.prompt, this.parameters));
         }

         player.sendResourcePackOffer(builder.build());
         return CompletableFuture.completedFuture(ActionOutcome.success());
      } catch (RuntimeException e) {
         return CompletableFuture.completedFuture(ActionOutcome.error(Text.of("runtime.resourcePack.failed", "url", this.url), e));
      }
   }

   @Override
   public boolean isHeavy() {
      return true;
   }
}
