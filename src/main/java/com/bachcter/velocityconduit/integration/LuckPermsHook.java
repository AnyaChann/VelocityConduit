package com.bachcter.velocityconduit.integration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.node.NodeAddEvent;
import net.luckperms.api.event.node.NodeClearEvent;
import net.luckperms.api.event.node.NodeMutateEvent;
import net.luckperms.api.event.node.NodeRemoveEvent;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.InheritanceNode;

/**
 * M33b: the only class that names LuckPerms' API (net.luckperms:api 5.5, provided by LuckPerms at run time). Loaded
 * only after LuckPerms was found, by {@link LuckPermsIntegration#connect}.
 */
final class LuckPermsHook implements LuckPermsAccess {
   private final LuckPerms api;
   private final List<EventSubscription<?>> subscriptions = new ArrayList<>();

   LuckPermsHook(LuckPerms api) {
      this.api = api;
   }

   /** LuckPerms' API as it registered itself; throws IllegalStateException while LuckPerms has not loaded yet. */
   static LuckPermsAccess connect() {
      return new LuckPermsHook(LuckPermsProvider.get());
   }

   /** The user only when LuckPerms has them loaded (an online player): never a lookup or a load. */
   private User user(UUID player) {
      return player == null ? null : this.api.getUserManager().getUser(player);
   }

   private static String text(String value) {
      return value == null ? "" : value;
   }

   @Override
   public String group(UUID player) {
      User user = this.user(player);
      return user == null ? "" : text(user.getPrimaryGroup());
   }

   @Override
   public String prefix(UUID player) {
      User user = this.user(player);
      return user == null ? "" : text(user.getCachedData().getMetaData().getPrefix());
   }

   @Override
   public String suffix(UUID player) {
      User user = this.user(player);
      return user == null ? "" : text(user.getCachedData().getMetaData().getSuffix());
   }

   @Override
   public String meta(UUID player, String key) {
      User user = this.user(player);
      return user == null || key == null || key.isBlank() ? "" : text(user.getCachedData().getMetaData().getMetaValue(key.trim()));
   }

   @Override
   public boolean inGroup(UUID player, String group) {
      // LuckPerms resolves every group a user inherits as the permission group.<name>, from its cache
      return group != null && !group.isBlank() && this.has(player, "group." + group.trim().toLowerCase(Locale.ROOT));
   }

   @Override
   public boolean has(UUID player, String permission) {
      User user = this.user(player);
      return user != null && permission != null && !permission.isBlank()
         && user.getCachedData().getPermissionData().checkPermission(permission.trim()).asBoolean();
   }

   @Override
   public void listen(Object plugin, GroupChanges changes) {
      this.subscriptions.add(this.api.getEventBus().subscribe(plugin, NodeAddEvent.class, event -> changed(event, changes)));
      this.subscriptions.add(this.api.getEventBus().subscribe(plugin, NodeRemoveEvent.class, event -> changed(event, changes)));
      this.subscriptions.add(this.api.getEventBus().subscribe(plugin, NodeClearEvent.class, event -> changed(event, changes)));
   }

   /** The parents a change of a user's nodes added and removed (lp user … parent add / remove / set / clear). */
   static void changed(NodeMutateEvent event, GroupChanges changes) {
      if (!event.isUser() || !(event.getTarget() instanceof User user)) {
         return;
      }

      Set<String> before = groups(event.getDataBefore());
      Set<String> after = groups(event.getDataAfter());
      for (String group : after) {
         if (!before.contains(group)) {
            changes.changed(user.getUniqueId(), group, true);
         }
      }

      for (String group : before) {
         if (!after.contains(group)) {
            changes.changed(user.getUniqueId(), group, false);
         }
      }
   }

   private static Set<String> groups(Set<Node> nodes) {
      Set<String> groups = new HashSet<>();
      if (nodes != null) {
         for (Node node : nodes) {
            if (node instanceof InheritanceNode parent && parent.getValue()) {
               groups.add(parent.getGroupName());
            }
         }
      }

      return groups;
   }

   @Override
   public void close() {
      this.subscriptions.forEach(EventSubscription::close);
      this.subscriptions.clear();
   }
}
