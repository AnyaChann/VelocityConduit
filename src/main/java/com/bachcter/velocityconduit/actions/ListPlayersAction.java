package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.HiddenPlayers;
import com.bachcter.velocityconduit.util.Usefuls;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/** M43c: shows who is online, in pages: everybody, those on some servers, or those with a permission. Whoever a vanish plugin hides is left out. */
public final class ListPlayersAction implements VisibleAction {
   /** The argument that says which page; a list has it without a word about it. */
   public static final String PAGE = "page";
   /** The values its texts have beside those of the command. */
   public static final List<CommandParameter> VALUES = List.of(
      new CommandParameter("list_count", "word"), new CommandParameter("list_page", "word"), new CommandParameter("list_pages", "word"));

   /**
    * What a list says.
    *
    * @param servers    the servers it is about; empty for the whole network
    * @param permission what the players on it have, or null for everybody
    * @param header     stands above the names, or null
    * @param line       says one player; the values in it are that player's
    * @param empty      what is said when nobody is on it, or null for the plugin's own words
    * @param perPage    how many names a page has
    */
   public record Look(List<String> servers, String permission, String header, String line, String empty, int perPage) {
      public Look {
         servers = List.copyOf(servers);
      }
   }

   private final Look look;
   /** How the command is typed without its arguments, for the buttons: what stands above a subcommand is only known later. */
   private final Supplier<String> command;
   private final List<CommandParameter> parameters;

   /** @param command how the command is typed without its arguments, with the '/' */
   public ListPlayersAction(Look look, Supplier<String> command, List<CommandParameter> parameters) {
      this.look = look;
      this.command = command;
      this.parameters = new ArrayList<>(parameters);
      this.parameters.addAll(VALUES);
   }

   public Look look() {
      return this.look;
   }

   @Override
   public void run(ExecutionContext context) {
      List<Player> players = this.players(context, VelocityConduit.instance.getProxy().getAllPlayers());
      int pages = Math.max(1, (players.size() + this.look.perPage() - 1) / this.look.perPage());
      int page = Math.max(1, Math.min(pages, number(context.argument(PAGE))));
      Map<String, String> values = Map.of("list_count", String.valueOf(players.size()), "list_page", String.valueOf(page), "list_pages", String.valueOf(pages));
      Player viewer = context.player();
      ExecutionContext here = context.withValues(values);
      if (players.isEmpty()) {
         if (this.look.empty() == null) {
            viewer.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(viewer, "chat.action.listEmpty"), NamedTextColor.GRAY)));
         } else {
            Usefuls.chat(viewer, here.format(this.look.empty(), this.parameters));
         }
         return;
      }

      if (this.look.header() != null) {
         Usefuls.chat(viewer, here.format(this.look.header(), this.parameters));
      }

      int from = (page - 1) * this.look.perPage();
      for (Player player : players.subList(from, Math.min(players.size(), from + this.look.perPage()))) {
         Usefuls.chat(viewer, here.withPlayer(player).format(this.look.line(), this.parameters));
      }

      if (pages > 1) {
         viewer.sendMessage(this.buttons(context, page, pages));
      }
   }

   /** Who is on it, by name. */
   private List<Player> players(ExecutionContext context, Collection<Player> all) {
      List<String> servers = this.look.servers().stream().map(server -> context.fill(server, this.parameters).trim()).toList();
      List<Player> players = new ArrayList<>();
      for (Player player : all) {
         if (!HiddenPlayers.hides(player)
            && (servers.isEmpty() || player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).filter(on -> servers.stream().anyMatch(on::equalsIgnoreCase)).isPresent())
            && (this.look.permission() == null || player.hasPermission(this.look.permission()))) {
            players.add(player);
         }
      }

      players.sort(Comparator.comparing(Player::getUsername, String.CASE_INSENSITIVE_ORDER));
      return players;
   }

   private static int number(String typed) {
      try {
         return typed.isEmpty() ? 1 : Integer.parseInt(typed);
      } catch (NumberFormatException e) {
         return 1;
      }
   }

   private Component buttons(ExecutionContext context, int page, int pages) {
      StringBuilder typed = new StringBuilder(this.command.get());
      for (CommandParameter parameter : this.parameters) {
         if (parameter.name.equals(PAGE)) {
            break;
         }

         typed.append(' ').append(context.argument(parameter.name));
      }

      TextComponent.Builder out = Component.text().color(NamedTextColor.GRAY);
      out.append(button("« ", typed + " " + (page - 1), page > 1));
      out.append(Component.text(Messages.tr(context.player(), "chat.action.listPage", "page", page, "pages", pages)));
      out.append(button(" »", typed + " " + (page + 1), page < pages));
      return out.build();
   }

   private static Component button(String text, String line, boolean leads) {
      return leads ? Component.text(text, NamedTextColor.YELLOW).clickEvent(ClickEvent.runCommand(line)) : Component.text(text, NamedTextColor.DARK_GRAY);
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return null;
   }
}
