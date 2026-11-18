package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import net.kyori.adventure.text.Component;

/**
 * M17F: sets the player's tab list header and/or footer, or removes both. A side that is not given keeps what the
 * player sees now.
 */
public final class TablistAction implements Action {
   private final String header;
   private final String footer;
   private final boolean clear;
   private final List<CommandParameter> parameters;

   /** @param header or footer may be null; with {@code clear} both are ignored */
   public TablistAction(String header, String footer, boolean clear, List<CommandParameter> parameters) {
      this.header = header;
      this.footer = footer;
      this.clear = clear;
      this.parameters = List.copyOf(parameters);
   }

   public boolean clear() {
      return this.clear;
   }

   @Override
   public void run(ExecutionContext context) {
      Player player = context.player();
      if (player == null) {
         return;
      }

      if (this.clear) {
         player.clearPlayerListHeaderAndFooter();
         return;
      }

      Component top = this.header == null ? orEmpty(player.getPlayerListHeader()) : context.format(this.header, this.parameters);
      Component bottom = this.footer == null ? orEmpty(player.getPlayerListFooter()) : context.format(this.footer, this.parameters);
      player.sendPlayerListHeaderAndFooter(top, bottom);
   }

   private static Component orEmpty(Component component) {
      return component == null ? Component.empty() : component;
   }
}
