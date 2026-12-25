package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.plugin.PluginContainer;
import java.util.List;
import java.util.Map;

/**
 * M33b: LuckPerms. Placeholders for the player's group, prefix, suffix and meta; conditions on a group and on a
 * permission as LuckPerms resolves it; events when a group is added to or removed from an online player. Everything
 * is read from the data LuckPerms caches for online players. Prefix, suffix and meta are given as plain text: their
 * formatting codes are removed, because a placeholder is always inserted as literal text.
 */
public final class LuckPermsIntegration extends PluginApiIntegration {
   public static final String ID = "luckperms";
   static final String CHANGED_GROUP = "luckperms_changed_group";

   private volatile LuckPermsAccess access;

   public LuckPermsIntegration() {
      super(ID, "LuckPerms", "luckperms");
   }

   /** For checks: LuckPerms as given, without looking it up. */
   LuckPermsIntegration(LuckPermsAccess access) {
      this();
      this.access = access;
   }

   @Override
   protected String connect(Context context, PluginContainer container) {
      if (this.access != null) {
         return null;
      }

      try {
         this.access = LuckPermsHook.connect();
         return null;
      } catch (IllegalStateException e) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }
   }

   @Override
   protected void listen(Context context, Services services) {
      LuckPermsAccess lp = this.access;
      if (lp == null) {
         return;
      }

      lp.listen(context.plugin(), (player, group, added) -> context.proxy().getPlayer(player).ifPresent(online ->
         services.events().player(added ? TriggerType.LUCKPERMS_GROUP_ADDED : TriggerType.LUCKPERMS_GROUP_REMOVED, online, Map.of(CHANGED_GROUP, group))));
   }

   @Override
   public void stop() {
      LuckPermsAccess lp = this.access;
      if (lp != null) {
         lp.close();
      }
   }

   /** What LuckPerms says about the player, or empty (no player, LuckPerms not bound or not active). */
   private String ask(com.velocitypowered.api.proxy.Player player, java.util.function.BiFunction<LuckPermsAccess, java.util.UUID, String> question) {
      LuckPermsAccess lp = this.access;
      return lp == null || player == null ? "" : this.guarded(() -> question.apply(lp, player.getUniqueId()), "");
   }

   @Override
   public List<PlaceholderRegistry.Entry> placeholders() {
      return List.of(
         new PlaceholderRegistry.Entry("luckperms_group", PlaceholderRegistry.Scope.PLAYER, "the player's primary group in LuckPerms",
            player -> this.ask(player, LuckPermsAccess::group))
            .withExample("message: \"You are in %luckperms_group%\"").called("Their group", "vip").fromOutside(),
         new PlaceholderRegistry.Entry("luckperms_prefix", PlaceholderRegistry.Scope.PLAYER, "the player's prefix in LuckPerms, as plain text (its formatting codes removed)",
            player -> plain(this.ask(player, LuckPermsAccess::prefix)))
            .withExample("message: \"%luckperms_prefix% %player_name% joined\"").called("Their prefix", "[VIP]").fromOutside(),
         new PlaceholderRegistry.Entry("luckperms_suffix", PlaceholderRegistry.Scope.PLAYER, "the player's suffix in LuckPerms, as plain text (its formatting codes removed)",
            player -> plain(this.ask(player, LuckPermsAccess::suffix)))
            .withExample("message: \"%player_name% %luckperms_suffix%\"").called("Their suffix", "★").fromOutside(),
         PlaceholderRegistry.Entry.parameterised("luckperms_meta", PlaceholderRegistry.Scope.PLAYER, "a meta value of the player in LuckPerms, with the meta key after the colon (%luckperms_meta:rank-color%), as plain text",
               (player, key) -> plain(this.ask(player, (lp, id) -> lp.meta(id, key))))
            .withExample("message: \"Your rank colour is %luckperms_meta:rank-color%\"").called("One of their meta values", "gold").fromOutside());
   }

   @Override
   public List<TriggerEventRegistry.Event> events() {
      return List.of(
         TriggerEventRegistry.Event.of("luckperms_group_added", TriggerType.LUCKPERMS_GROUP_ADDED, TriggerEventRegistry.ExecutionContext.PLAYER,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown("A player gets a LuckPerms group", "When LuckPerms adds a group to a player who is online (lp user … parent add or set, or a promotion). %luckperms_changed_group% is the group. Needs LuckPerms.", "While playing")
            .from("LuckPerms")
            .needing(ID)
            .withExample("vip-welcome:\n  on: luckperms_group_added\n  conditions:\n    - luckperms_group: vip\n  actions:\n    - type: message\n      message: \"<gold>Welcome to %luckperms_changed_group%!\"")
            .providing(CHANGED_GROUP),
         TriggerEventRegistry.Event.of("luckperms_group_removed", TriggerType.LUCKPERMS_GROUP_REMOVED, TriggerEventRegistry.ExecutionContext.PLAYER,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown("A player loses a LuckPerms group", "When LuckPerms removes a group from a player who is online (lp user … parent remove, set or clear, or a demotion). %luckperms_changed_group% is the group. Needs LuckPerms.", "While playing")
            .from("LuckPerms")
            .needing(ID)
            .withExample("group-gone:\n  on: luckperms_group_removed\n  actions:\n    - type: message\n      message: \"<gray>You are no longer in %luckperms_changed_group%.\"")
            .providing(CHANGED_GROUP));
   }

   /** Their checks reach LuckPerms only through this integration (an inactive one is never met). */
   @Override
   public List<LabelledLeaf> conditions() {
      return List.of(
         new LabelledLeaf(new ConditionRegistry.Leaf("luckperms_group", ConditionRegistry.Scope.PLAYER, ConditionRegistry.ValueKind.TEXT_OR_LIST, "",
               "the player is in the LuckPerms group (or in any group of a list), directly or through inheritance", List.of())
            .checkedBy(this.textOrList("luckperms_group", (player, group) -> {
               LuckPermsAccess lp = this.access;
               return lp != null && lp.inGroup(player, group);
            }), ConditionRegistry.Fact.PLUGIN)
            .needing(ID)
            .withExample("conditions:\n  - luckperms_group: [vip, mvp]"), "is in LuckPerms group", "is not in LuckPerms group"),
         new LabelledLeaf(new ConditionRegistry.Leaf("luckperms_permission", ConditionRegistry.Scope.PLAYER, ConditionRegistry.ValueKind.TEXT_OR_LIST, "",
               "LuckPerms gives the player the permission (or any permission of a list), with its contexts", List.of())
            .checkedBy(this.textOrList("luckperms_permission", (player, node) -> {
               LuckPermsAccess lp = this.access;
               return lp != null && lp.has(player, node);
            }), ConditionRegistry.Fact.PLUGIN)
            .needing(ID)
            .withExample("conditions:\n  - luckperms_permission: network.fly"), "has LuckPerms permission", "does not have LuckPerms permission"));
   }
}
