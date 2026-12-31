package com.bachcter.velocityconduit.util;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandCooldowns;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.CommandRules;
import com.bachcter.velocityconduit.types.CommandWays;
import com.bachcter.velocityconduit.types.Reached;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M43b, M43c: one use of a command by a player who has the permission for it: whether its conditions hold and its limits
 * leave room, whether the player has to say that they mean it, or to wait, whether it may start beside the run before; and
 * then its start, which other plugins hear of (M32b).
 *
 * <p>Where the line is one of several ways to type the command, the conditions and limits of both are asked: those of the
 * command first.
 */
final class CommandUse {
   /** What is remembered between two uses; one for the life of the proxy, so a reload does not end a wait. */
   record Memory(CommandCooldowns cooldowns, Confirmations confirmations, Warmups warmups) {
   }


   private final BaseCommand root;
   private final BaseCommand command;
   private final Player player;
   private final String line;
   private final Map<String, String> values;
   private final Memory memory;
   private final CommandRegisterer.UseListener listener;
   /** The command, and the way to type it when it has several. */
   private final List<BaseCommand> asked;

   CommandUse(BaseCommand root, Reached reached, Player player, String line, Memory memory, CommandRegisterer.UseListener listener) {
      this.root = root;
      this.command = reached.command();
      this.player = player;
      this.line = line;
      this.values = reached.values();
      this.memory = memory;
      this.listener = listener;
      this.asked = both(this.command);
   }

   static List<BaseCommand> both(BaseCommand command) {
      return command.owner() == command ? List.of(command) : List.of(command.owner(), command);
   }

   /** Starts it, now or when its turn has come, or tells the player why not. */
   void begin() {
      if (this.refused() || this.spent()) {
         return;
      }

      // "are you sure?" and "stay here" only for what can run then; otherwise start() asks, after whether it still runs
      CommandRules rules = this.command.rules();
      long left = rules.confirmMillis() > 0L || rules.warmupMillis() > 0L ? this.left() : 0L;
      if (left > 0L) {
         this.sayWait(left);
         return;
      }

      if (rules.confirmMillis() > 0L && !this.memory.confirmations().confirms(this.player.getUniqueId(), this.line, rules.confirmMillis())) {
         this.askBack(rules.confirmMillis());
         return;
      }

      if (rules.warmupMillis() <= 0L) {
         this.start();
         return;
      }

      long still = this.memory.warmups().begin(this.player, this.command.key(), rules.warmupMillis(), stayed -> {
         if (!stayed) {
            this.tell(this.tr("chat.command.warmupLeft"));
         } else if (!this.refused() && !this.spent()) {
            this.start();
         }
      });
      this.tell(Messages.tr(this.player, "chat.command.warmup", "command", this.shown(), "time", this.words(still > 0L ? still : rules.warmupMillis())));
   }

   /** Whether a condition does not hold; they are told what the command says then. */
   private boolean refused() {
      ConditionContext here = null;
      for (BaseCommand one : this.asked) {
         CommandRules rules = one.rules();
         if (rules.condition() == com.bachcter.velocityconduit.triggers.Condition.ALWAYS) {
            continue;
         }

         here = here == null ? CommandRegisterer.standing(this.player) : here;
         if (!rules.condition().test(here)) {
            String text = rules.refused() != null ? rules.refused() : one.owner().rules().refused();
            if (text == null) {
               this.tell(this.tr("chat.command.refused"));
            } else {
               this.say(text, Map.of());
            }
            return true;
         }
      }

      return false;
   }

   /** Whether they have used it as often as they may, in all. */
   private boolean spent() {
      for (BaseCommand one : this.asked) {
         int most = one.rules().maxTimes();
         StateStore store = most > 0 ? PlayerVars.store() : null;
         if (store != null && store.runCount(this.player.getUniqueId(), one.stateKey()) >= most) {
            this.saySpent(most);
            return true;
         }
      }

      return false;
   }

   private void saySpent(int most) {
      this.tell(most == 1 ? Messages.tr(this.player, "chat.command.spentOnce", "command", this.shown()) : Messages.tr(this.player, "chat.command.spent", "command", this.shown(), "count", most));
   }

   private boolean neverWaits() {
      return this.player.hasPermission(CommandCooldowns.BYPASS);
   }

   /** How long they have to wait, without beginning a new wait. */
   private long left() {
      long left = 0L;
      for (BaseCommand one : this.asked) {
         if (one.cooldownMillis() > 0L && (left > 0L || !this.neverWaits())) {
            left = Math.max(left, this.memory.cooldowns().left(this.player.getUniqueId(), one.key(), one.cooldownMillis()));
         }
      }

      return left;
   }

   /** {@code while-running}, and then the limits: one that is left out because the run before is not over uses up nothing. */
   private void start() {
      OneAtATime.Mode mode = this.command.whileRunning();
      if (mode != OneAtATime.Mode.SKIP && this.mustWait()) {
         return;
      }

      if (mode == OneAtATime.Mode.TOGETHER) {
         this.run(null);
         return;
      }

      OneAtATime.Turn turn = OneAtATime.all().ask(mode, "command " + this.command.key(), this.player, ActionSequence.proxyScheduler(), this::itsTurn);
      switch (turn.answer()) {
         case START -> {
            if (mode == OneAtATime.Mode.SKIP && this.mustWait()) {
               turn.ticket().giveBack();
            } else {
               this.run(turn.ticket());
            }
         }
         case LATER -> {
            // itsTurn starts it
         }
         case NO, FULL -> this.tell(Messages.tr(this.player, "chat.command.stillRunning", "command", this.shown()));
      }
   }

   /** Takes one use from the limits. @return whether there is none; they are told why */
   private boolean mustWait() {
      for (BaseCommand one : this.asked) {
         if (one.cooldownMillis() > 0L && !this.neverWaits()) {
            long left = this.memory.cooldowns().tryRun(this.player.getUniqueId(), one.key(), one.cooldownMillis());
            if (left > 0L) {
               this.sayWait(left);
               return true;
            }
         }

         StateStore store = one.rules().maxTimes() > 0 ? PlayerVars.store() : null;
         if (store != null && !store.tryClaim(this.player.getUniqueId(), one.stateKey(), 0L, one.rules().maxTimes())) {
            if (store.available()) {
               this.saySpent(one.rules().maxTimes());
            } else {
               this.tell(this.tr("chat.command.stateUnavailable"));
            }
            return true;
         }
      }

      return false;
   }

   private void sayWait(long left) {
      this.tell(Messages.tr(this.player, "chat.command.cooldown", "command", this.shown(), "time", this.words(left)));
   }

   private String words(long millis) {
      return CommandCooldowns.words(Messages.language(this.player), millis);
   }

   private String shown() {
      return "/" + this.command.path();
   }

   /** Asks whether they mean it. The button types the line once more; typing it again does the same. */
   private void askBack(long millis) {
      String typed = "/" + this.line;
      this.player.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(this.player, "chat.command.confirm", "line", typed) + " "))
         .append(Component.text("[" + this.tr("chat.command.confirmButton") + "]", NamedTextColor.GREEN)
            .clickEvent(ClickEvent.runCommand(typed))
            .hoverEvent(HoverEvent.showText(Component.text(Messages.tr(this.player, "chat.command.confirmHint", "line", typed, "time", this.words(millis)))))));
   }

   private String tr(String key) {
      return Messages.tr(this.player, key);
   }

   private void tell(String text) {
      this.player.sendMessage(Usefuls.PREFIX.append(Component.text(text)));
   }

   /** A text of the command's own. */
   private void say(String text, Map<String, String> more) {
      say(this.player, this.command, text, this.values, more);
   }

   static void say(Player player, BaseCommand command, String text, Map<String, String> typed, Map<String, String> more) {
      Map<String, String> values = new HashMap<>(typed);
      values.putAll(more);
      List<CommandParameter> known = new ArrayList<>(command.parameters);
      more.keySet().forEach(name -> known.add(new CommandParameter(name, "string")));
      Usefuls.chat(player, ExecutionContext.typed(player, values).format(text, known));
   }

   /** A line that is no way to type the command: what the player is told. @param text the command's own words, or empty for how it is typed */
   static void sayMissing(Player player, BaseCommand command, Reached reached, String text) {
      List<String> lines = howTyped(player, command);
      if (!text.isEmpty()) {
         say(player, reached.command(), text, reached.values(), Map.of(com.bachcter.velocityconduit.types.CommandFactory.USAGE.name, String.join("\n", lines)));
         return;
      }

      sayUsage(player, Usefuls.PREFIX.append(Component.text(Messages.tr(player, "chat.command.usage"))), lines);
   }

   /** How a command and its subcommands are typed, as far as this player may use them. */
   private static List<String> howTyped(Player player, BaseCommand command) {
      return CommandWays.allLines(command, command.children(), "/" + command.path(),
         way -> way.permission == null || way.permission.isEmpty() || player.hasPermission(way.permission));
   }

   private static void sayUsage(Player player, Component first, List<String> lines) {
      Component all = first;
      for (String line : lines) {
         int space = line.indexOf('<') < 0 ? line.indexOf('[') : line.indexOf('[') < 0 ? line.indexOf('<') : Math.min(line.indexOf('<'), line.indexOf('['));
         all = all.append(Component.newline()).append(Component.text(line, NamedTextColor.YELLOW)
            .clickEvent(ClickEvent.suggestCommand(space < 0 ? line : line.substring(0, space))));
      }

      player.sendMessage(all);
   }

   /** What was typed is not what an argument takes, and only the proxy can tell: a server that does not exist, for instance. */
   static void sayWrong(Player player, Reached reached) {
      CommandParameter at = reached.at();
      if (reached.asked().size() > 1) {
         // "/warp nowhere" is neither a place nor a server: naming one of the two would hide the other
         BaseCommand owner = reached.command().owner();
         sayUsage(player, Usefuls.PREFIX.append(Component.text(Messages.tr(player, "chat.command.wrong", "typed", reached.typed()), NamedTextColor.RED))
            .append(Component.text(" " + Messages.tr(player, "chat.command.usage"))), howTyped(player, owner));
         return;
      }

      String key = switch (at.argument().kind()) {
         case SERVER -> "chat.command.wrongServer";
         case KNOWN_PLAYER -> "chat.command.wrongPlayer";
         case DURATION -> "chat.command.wrongDuration";
         case CHOICE, YES_NO -> "chat.command.wrongChoice";
         default -> "chat.command.wrong";
      };
      player.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(player, key, "typed", reached.typed(), "name", at.name, "words", String.join(", ", at.argument().choices())), NamedTextColor.RED)));
   }

   private void itsTurn(OneAtATime.Ticket ticket) {
      if (this.player.isActive()) {
         this.run(ticket);
      } else {
         ticket.giveBack();
      }
   }

   private void run(OneAtATime.Ticket ticket) {
      if (this.listener != null) {
         try {
            this.listener.used(this.root, this.command.owner(), this.player, this.line);
         } catch (RuntimeException ignored) {
            // telling other plugins must never stop the command
         }
      }

      String typed = this.command.path();
      ExecutionContext context = ExecutionContext.typed(this.player, this.withDefaults()).withChain(CommandRegisterer.chainOf("/" + typed))
         .withOrigin(com.bachcter.velocityconduit.actions.LiveDefinitions.command(typed.substring(0, typed.indexOf(' ') < 0 ? typed.length() : typed.indexOf(' '))));
      this.command.run(context, LoadBook.all().of(LoadBook.Kind.COMMAND, this.command.key()), ticket);
   }

   /** What was typed, and for what was left out the value it has then; a default may hold placeholders. */
   private Map<String, String> withDefaults() {
      Map<String, String> all = new HashMap<>(this.values);
      for (CommandParameter parameter : this.command.parameters) {
         if (parameter.fallback() != null && !all.containsKey(parameter.name)) {
            all.put(parameter.name, parameter.fallback().indexOf('%') < 0 ? parameter.fallback() : ExecutionContext.of(this.player).fill(parameter.fallback(), List.of()));
         }
      }

      return all;
   }
}
