package com.bachcter.velocityconduit.util;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.commands.BlockCommand;
import com.mojang.brigadier.tree.CommandNode;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.command.PlayerAvailableCommandsEvent;
import com.velocitypowered.api.event.player.TabCompleteEvent;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M43c: commands of the network that only some may use ({@code type: block}). Everybody else neither finds them in the
 * suggestions nor can run them, whichever server or plugin they belong to. Who may: those with the {@code permission} and
 * for whom the {@code conditions} hold; nobody, when the definition names neither.
 *
 * <p>The game is told what it can suggest when a player comes to a server, so a change shows there from then on; running
 * is asked every time.
 */
public final class BlockedCommands {
   private static final BlockedCommands ALL = new BlockedCommands();

   /** The ones all definitions are kept in. */
   public static BlockedCommands all() {
      return ALL;
   }

   /** One set of definitions; never changed, only replaced. */
   private record Kept(Map<String, List<BlockCommand>> names, List<Map.Entry<Pattern, BlockCommand>> patterns) {
      private static final Kept NONE = new Kept(Map.of(), List.of());
   }

   private volatile Kept current = Kept.NONE;
   private final Set<String> told = ConcurrentHashMap.newKeySet();
   private volatile Consumer<String> console = Usefuls::log;

   /** These are blocked from now on, instead of those before. */
   public void replace(List<? extends BaseCommand> commands) {
      Map<String, List<BlockCommand>> names = new HashMap<>();
      List<Map.Entry<Pattern, BlockCommand>> patterns = new ArrayList<>();
      for (BaseCommand command : commands) {
         if (command instanceof BlockCommand block) {
            for (String name : block.blocked()) {
               if (name.indexOf('*') < 0) {
                  names.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> new ArrayList<>(1)).add(block);
               } else {
                  patterns.add(Map.entry(Pattern.compile("\\Q" + name.toLowerCase(Locale.ROOT).replace("*", "\\E.*\\Q") + "\\E"), block));
               }
            }
         }
      }

      this.current = names.isEmpty() && patterns.isEmpty() ? Kept.NONE : new Kept(names, patterns);
   }

   /**
    * The definition that keeps a command from a player, or null when they may use it.
    *
    * @param name as it is typed, without the '/'; {@code plugins} also stands for {@code bukkit:plugins}
    */
   public BlockCommand keepsFrom(Player player, String name) {
      Kept now = this.current;
      if (now == Kept.NONE) {
         return null;
      }

      String typed = name.toLowerCase(Locale.ROOT);
      String plain = typed.substring(typed.indexOf(':') + 1);
      if (own(typed)) {
         return null;
      }

      BlockCommand found = first(player, now.names().get(typed));
      if (found == null && plain.length() != typed.length()) {
         found = first(player, now.names().get(plain));
      }

      for (int i = 0; found == null && i < now.patterns().size(); i++) {
         Map.Entry<Pattern, BlockCommand> one = now.patterns().get(i);
         if ((one.getKey().matcher(typed).matches() || one.getKey().matcher(plain).matches()) && !may(player, one.getValue())) {
            found = one.getValue();
         }
      }

      return found;
   }

   /** The plugin's own command is never blocked, so nobody can lock the administrators out. */
   private static boolean own(String name) {
      return name.equals("velocityconduit") || name.equals("vc");
   }

   private static BlockCommand first(Player player, List<BlockCommand> blocks) {
      for (BlockCommand block : blocks == null ? List.<BlockCommand>of() : blocks) {
         if (!may(player, block)) {
            return block;
         }
      }

      return null;
   }

   private static boolean may(Player player, BlockCommand block) {
      boolean named = block.permission != null && !block.permission.isBlank();
      Condition condition = block.rules().condition();
      return (named || condition != Condition.ALWAYS)
         && (!named || player.hasPermission(block.permission.trim()))
         && (condition == Condition.ALWAYS || condition.test(CommandRegisterer.standing(player)));
   }

   /** The word a line begins with, without the '/'. */
   static String nameOf(String line) {
      String typed = line.trim().replaceFirst("^/+", "");
      for (int i = 0; i < typed.length(); i++) {
         if (Character.isWhitespace(typed.charAt(i))) {
            return typed.substring(0, i);
         }
      }

      return typed;
   }

   /** Before the triggers: a command that is not there starts none. What a trigger or another plugin runs as a player is not typed, so it goes through. */
   @SuppressWarnings("deprecation") // order works on every Velocity, see VelocityConduit.openApi
   @Subscribe(order = PostOrder.EARLY)
   public void onCommand(CommandExecuteEvent event) {
      if (this.current == Kept.NONE || !(event.getCommandSource() instanceof Player player) || !event.getResult().isAllowed() || event.getCommand() == null || !typed(event)) {
         return;
      }

      String name = nameOf(event.getCommand());
      BlockCommand block = this.keepsFrom(player, name);
      if (block == null) {
         return;
      }

      String signed = signed(event);
      if (!canStop(signed)) {
         if (this.told.add(block.name)) {
            this.console.accept("\u001b[93m--> " + Messages.server(signed.equals("SIGNED_WITH_ARGS") ? "log.command.notBlocked" : "log.command.notBlockedUnknown", "command", name));
         }
         return;
      }

      event.setResult(CommandExecuteEvent.CommandResult.denied());
      if (block.message() == null) {
         player.sendMessage(Component.translatable("command.unknown.command", NamedTextColor.RED));
      } else {
         CommandUse.say(player, block, block.message(), Map.of(), Map.of());
      }
   }

   /** Whether the player typed it, and no plugin ran it for them. */
   public static boolean typed(CommandExecuteEvent event) {
      try {
         return !event.getInvocationInfo().source().name().equals("API");
      } catch (LinkageError | RuntimeException unknown) {
         return true;
      }
   }

   /** How the client signed a command, by name, never by enum constant; {@code UNKNOWN} on Velocity builds that do not say. */
   public static String signed(CommandExecuteEvent event) {
      try {
         return event.getInvocationInfo().signedState().name();
      } catch (LinkageError | RuntimeException unknown) {
         return "UNKNOWN";
      }
   }

   /** Whether Velocity can stop a command without disconnecting the player: not one with signed arguments. */
   public static boolean canStop(String signed) {
      return signed.equals("UNSIGNED") || signed.equals("SIGNED_WITHOUT_ARGS") || signed.equals("UNSUPPORTED");
   }

   /** What the game suggests and marks as known. */
   @SuppressWarnings("deprecation") // order works on every Velocity, see VelocityConduit.openApi
   @Subscribe(order = PostOrder.LATE)
   public void onAvailable(PlayerAvailableCommandsEvent event) {
      if (this.current != Kept.NONE) {
         event.getRootNode().getChildren().removeIf((CommandNode<?> node) -> this.keepsFrom(event.getPlayer(), node.getName()) != null);
      }
   }

   /** What is asked of the proxy while somebody types: older games ask for the names as well. */
   @SuppressWarnings("deprecation") // order works on every Velocity, see VelocityConduit.openApi
   @Subscribe(order = PostOrder.LATE)
   public void onSuggestions(TabCompleteEvent event) {
      String typed = event.getPartialMessage();
      if (this.current == Kept.NONE || typed == null || !typed.startsWith("/")) {
         return;
      }

      if (typed.chars().anyMatch(Character::isWhitespace)) {
         if (this.keepsFrom(event.getPlayer(), nameOf(typed)) != null) {
            event.getSuggestions().clear();
         }
      } else {
         event.getSuggestions().removeIf(one -> this.keepsFrom(event.getPlayer(), nameOf(one)) != null);
      }
   }
}
