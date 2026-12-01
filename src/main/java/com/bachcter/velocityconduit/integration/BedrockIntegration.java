package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.Player;
import java.util.List;
import java.util.UUID;

/**
 * M33c: Bedrock players, from Floodgate (preferred) or Geyser on the proxy. A condition {@code bedrock: true | false}
 * and {@code bedrock_linked}, and placeholders for the device, the input mode and the Bedrock name. No event: a
 * Bedrock player joins like anyone else, and {@code bedrock: true} picks them out. Both plugins publish their API only
 * as snapshots, so they are read by reflection ({@link BedrockAccess}).
 */
public final class BedrockIntegration extends PluginApiIntegration {
   public static final String ID = "bedrock";

   private volatile BedrockAccess access;

   public BedrockIntegration() {
      super(ID, "Bedrock (Floodgate or Geyser)", "floodgate", "geyser");
   }

   @Override
   protected String connect(Context context, PluginContainer container) throws ReflectiveOperationException {
      Object instance = container.getInstance().orElse(null);
      if (instance == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      ClassLoader loader = instance.getClass().getClassLoader();
      try {
         this.access = "floodgate".equals(container.getDescription().getId()) ? BedrockAccess.floodgate(loader) : BedrockAccess.geyser(loader);
         return null;
      } catch (IllegalStateException e) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }
   }

   @Override
   protected String how() {
      BedrockAccess bedrock = this.access;
      return bedrock == null ? "" : Messages.server("log.integration.bedrock.through", "plugin", bedrock.source());
   }

   @FunctionalInterface
   private interface Question<T> {
      T ask(BedrockAccess bedrock, UUID player) throws Exception;
   }

   private <T> T ask(UUID player, Question<T> question, T fallback) {
      BedrockAccess bedrock = this.access;
      return bedrock == null || player == null ? fallback : this.guarded(() -> question.ask(bedrock, player), fallback);
   }

   private String text(Player player, Question<String> question) {
      return player == null ? "" : this.ask(player.getUniqueId(), question, "");
   }

   @Override
   public List<PlaceholderRegistry.Entry> placeholders() {
      return List.of(
         new PlaceholderRegistry.Entry("bedrock_device", PlaceholderRegistry.Scope.PLAYER, "the device of a Bedrock player (Android, iOS, Windows …), as Floodgate or Geyser names it; empty for a Java player",
            player -> this.text(player, BedrockAccess::device))
            .withExample("message: \"Playing on %bedrock_device%\"").fromOutside(),
         new PlaceholderRegistry.Entry("bedrock_input", PlaceholderRegistry.Scope.PLAYER, "how a Bedrock player plays: keyboard_mouse, touch, controller or vr; empty for a Java player",
            player -> this.text(player, BedrockAccess::input))
            .withExample("message: \"Controls: %bedrock_input%\"").fromOutside(),
         new PlaceholderRegistry.Entry("bedrock_username", PlaceholderRegistry.Scope.PLAYER, "a Bedrock player's own (Xbox) name, without the prefix Floodgate adds; empty for a Java player",
            player -> this.text(player, BedrockAccess::username))
            .withExample("message: \"Welcome, %bedrock_username%\"").fromOutside());
   }

   /** A yes/no condition on the player (true or false as its value); not met for a player that is not known. */
   private ConditionRegistry.PlayerHandler flag(String id, Question<Boolean> question) {
      return (value, at, problems) -> {
         Boolean expected = value instanceof Boolean flag ? flag
            : value instanceof String text && (text.equalsIgnoreCase("true") || text.equalsIgnoreCase("false")) ? Boolean.valueOf(text) : null;
         if (expected == null) {
            problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.integrations.flagValue", "condition", id));
            return null;
         }

         boolean wanted = expected;
         return (Condition)context -> context.playerId() != null && this.active() && this.access != null
            && this.ask(context.playerId(), question, !wanted) == wanted;
      };
   }

   @Override
   public List<LabelledLeaf> conditions() {
      return List.of(
         new LabelledLeaf(new ConditionRegistry.Leaf("bedrock", ConditionRegistry.Scope.PLAYER, ConditionRegistry.ValueKind.BOOLEAN, Boolean.TRUE,
               "the player joined from Bedrock Edition (through Geyser), as Floodgate or Geyser says", List.of())
            .checkedBy(this.flag("bedrock", BedrockAccess::isBedrock), ConditionRegistry.Fact.PLUGIN)
            .needing(ID)
            .withExample("conditions:\n  - bedrock: true"), "plays Bedrock Edition", "plays Java Edition"),
         new LabelledLeaf(new ConditionRegistry.Leaf("bedrock_linked", ConditionRegistry.Scope.PLAYER, ConditionRegistry.ValueKind.BOOLEAN, Boolean.TRUE,
               "the Bedrock player's account is linked to a Java account", List.of())
            .checkedBy(this.flag("bedrock_linked", BedrockAccess::linked), ConditionRegistry.Fact.PLUGIN)
            .needing(ID)
            .withExample("conditions:\n  - bedrock: true\n  - bedrock_linked: false"), "has a linked Java account", "has no linked Java account"));
   }
}
