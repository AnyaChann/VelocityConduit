package com.bachcter.velocityconduit.types;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.DebugMonitor;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.Usefuls;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import java.util.List;

public class BaseCommand implements Command<CommandSource> {
   public String name;
   public CommandType type;
   /** The registry id this command was read as; set by {@link #from}, null on a disabled or hand-built instance. */
   String typeId;
   /** M32a: the file it was loaded from (as {@code commands/default.yaml}); set by the loader, null on a hand-built instance. */
   String file;
   public String command;
   public List<CommandParameter> parameters;
   /** M38d: how long a player waits before running it again, 0 for no wait; set by {@link #from} and {@link CommandFactory#create}. */
   long cooldownMillis;
   boolean enabled;
   /** M43c: what it asks before it runs; never null. */
   CommandRules rules = CommandRules.NONE;
   /** M43c: other ways to type it, each with what it does; what stands directly under the command is a way as well, unless it is {@link #idle}. */
   List<BaseCommand> usages = List.of();
   /** M43c: its subcommands, which may have some themselves. */
   List<BaseCommand> children = List.of();
   /** M43c: the command this is a way to type; null for a command and a subcommand. */
   BaseCommand owner;
   /** M43c: the command this is a subcommand of; null for a command itself. */
   BaseCommand above;
   /** M43c: which of the ways to type its command it is, from 1. */
   int number;
   /** M43c: nothing stands directly under it that could happen: only its usages and subcommands do something. */
   boolean idle;
   public List<String> aliases;
   public String sound;
   public String permission;
   /** What the command does; set by each concrete command type. */
   protected Action action;

   public BaseCommand(
      String name, CommandType type, String command, List<CommandParameter> parameters, boolean enabled, List<String> aliases, String sound, String permission
   ) {
      this.name = name;
      this.type = type;
      this.command = command;
      this.parameters = parameters;
      this.enabled = enabled;
      this.aliases = aliases;
      this.sound = sound;
      this.permission = permission;
   }

   /**
    * Reads the fields every command type shares. Returns null if the command is invalid (the errors are added to
    * problems), or a bare disabled instance when enabled is false: disabled commands are not validated at all.
    */
   public static BaseCommand from(CommandTypeRegistry registry, String name, Section section, String where, Problems problems) {
      return from(registry, name, section, where, problems, null);
   }

   /** @param command M43c: the command it is a way to type, or null: then {@code command:} says what can be typed, otherwise {@code arguments:} */
   static BaseCommand from(CommandTypeRegistry registry, String name, Section section, String where, Problems problems, BaseCommand command) {
      Boolean enabled = CommandValidator.enabled(section, where, problems);
      if (enabled == null) {
         return null;
      }

      if (!enabled) {
         return new BaseCommand(name, null, null, List.of(), false, List.of(), null, null);
      }

      // M43c: a list of actions, other ways to type it or subcommands need no word on what kind of command it is
      boolean unsaid = section.get("type") == null && (command != null || section.contains("actions") || section.contains(CommandFactory.USAGES) || section.contains("subcommands"));
      String typeText = unsaid ? CommandFactory.WITH_ACTIONS : CommandValidator.text(section, "type", false, where, problems);
      CommandTypeRegistry.Type registered = typeText == null ? null : registry.find(typeText);
      CommandType type = registered == null ? null : registered.runtime();
      if (typeText != null && registered == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.baseCommand.invalidTypeValidTypes", "typeText", typeText, "hint", com.bachcter.velocityconduit.i18n.Hint.of(typeText, registry.validTypes(), "diag.hint.label.commandTypes")));
      }

      String commandText = command != null ? CommandFactory.usageLine(command, section, where, problems) : CommandValidator.commandText(name, section, where, problems);
      if (type == null || commandText == null) {
         return null;
      }

      // M43c: a blocked command is one of somebody else, and its line names it; the key only names the definition
      String called = type == CommandType.BLOCK ? CommandValidator.firstWord(commandText, name) : name;
      List<CommandParameter> parameters = command != null ? CommandValidator.parseArguments(commandText, CommandFactory.ARGUMENTS, where, problems)
         : CommandValidator.parseCommandLine(called, commandText, where, problems);
      if (parameters == null) {
         return null;
      }

      BaseCommand base = new BaseCommand(
         name,
         type,
         commandText,
         parameters,
         true,
         command != null ? List.of() : CommandValidator.aliases(section, called, where, problems, type == CommandType.BLOCK),
         CommandValidator.sound(section, where, problems),
         CommandValidator.optionalText(section, "permission", where, problems)
      );
      base.typeId = registered.id();
      base.cooldownMillis = CommandValidator.cooldown(section, where, problems);
      return base;
   }

   public boolean isEnabled() {
      return this.enabled;
   }

   /** The registry id this command was read as ({@code message_self}, {@code sequence} ...), or null on a hand-built instance. */
   public String typeId() {
      return this.typeId;
   }

   /** How long a player waits before running it again, in milliseconds; 0 for no wait. */
   public long cooldownMillis() {
      return this.cooldownMillis;
   }

   /** M43c: what it asks before it runs. */
   public CommandRules rules() {
      return this.rules;
   }

   /** M43c: the other ways to type it, as they are written. */
   public List<BaseCommand> usages() {
      return this.usages;
   }

   /** M43c: its subcommands. */
   public List<BaseCommand> children() {
      return this.children;
   }

   /** M43c: the command or subcommand this belongs to: itself, unless it is one of several ways to type one. */
   public BaseCommand owner() {
      return this.owner == null ? this : this.owner;
   }

   /** M43c: the command this is a subcommand of, or null. */
   public BaseCommand above() {
      return this.above;
   }

   /** M43c: which of the usages of its command it is, from 1, as they are written; 0 for a command itself. */
   public int number() {
      return this.number;
   }

   /** M43c: the names that lead to it, without the '/': {@code island home}. */
   public String path() {
      return this.owner != null ? this.owner.path() : this.above == null ? this.name : this.above.path() + " " + this.name;
   }

   /** M43c: the same without the command's own name, {@code home}; null for a command itself and a way to type it. */
   public String place() {
      BaseCommand here = this.owner();
      return here.above == null ? null : here.above.place() == null ? here.name : here.above.place() + " " + here.name;
   }

   /** M43c: these are its subcommands. */
   public void adopt(List<BaseCommand> children) {
      this.children = List.copyOf(children);
      children.forEach(child -> child.above = this);
   }

   /** M43c: what its limits, its load and its runs are kept under: {@link #path}, and for a way to type a command its arguments as well. */
   public String key() {
      return this.owner == null ? this.path() : CommandWays.line(this, this.path());
   }

   /** M43c: what {@code once} and {@code max_times} are counted under in the state file; a trigger's name has no ':'. */
   public String stateKey() {
      return stateKey(this.key());
   }

   public static String stateKey(String key) {
      return "command:" + key;
   }

   /** M43c: whether something happens when it is typed as {@code command:} says. */
   public boolean acts() {
      return !this.idle;
   }

   /** The file it was loaded from, or null on a hand-built instance. */
   public String file() {
      return this.file;
   }

   /** Records the file the loader read this command from. */
   public void loadedFrom(String file) {
      this.file = file;
   }

   public ProxyServer getProxy() {
      return VelocityConduit.instance.getProxy();
   }

   /** Brigadier entry point: adapts the Brigadier context and runs the command. */
   public int run(CommandContext<CommandSource> commandContext) {
      if (!(commandContext.getSource() instanceof Player)) {
         commandContext.getSource().sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(commandContext.getSource(), "chat.command.playersOnly"), NamedTextColor.RED)));
         return 1;
      }

      this.run(ExecutionContext.fromBrigadier(commandContext));
      return 1;
   }

   /** What happens when the same player uses it again before it is over; only a list of actions takes longer than a moment. */
   public OneAtATime.Mode whileRunning() {
      return OneAtATime.Mode.TOGETHER;
   }

   /** Runs the command's action, then plays its sound. Independent of Brigadier, so triggers can reuse it. */
   public void run(ExecutionContext context) {
      this.run(context, null, null);
   }

   /**
    * M43b: the same for one whose work is written down.
    *
    * @param book   where, or null
    * @param ticket what it holds until it is over ({@link #whileRunning}), or null
    */
   public void run(ExecutionContext context, LoadBook.Entry book, OneAtATime.Ticket ticket) {
      long began = 0L;
      if (book != null) {
         book.ran();
         began = book.begin();
      }

      DebugMonitor debug = DebugMonitor.active();
      if (debug != null && debug.isEnabled()) {
         debug.commandRan(this.name, context.player() == null ? null : context.player().getUniqueId(),
            context.player() == null ? null : context.player().getUsername(), this.debugArguments(context));
      }

      try {
         this.execute(context, book, ticket);
      } catch (RuntimeException error) {
         if (ticket != null) {
            ticket.giveBack();
         }

         if (debug != null && debug.isEnabled()) {
            debug.commandIssue(this.name, context.player() == null ? null : context.player().getUniqueId(),
               context.player() == null ? null : context.player().getUsername(), 0, "-", com.bachcter.velocityconduit.i18n.Text.of(error));
         }
         throw error;
      } finally {
         if (book != null) {
            book.end(began);
         }
      }

      try {
         if (this.sound != null && !this.sound.isEmpty()) {
            Usefuls.playSound(context.player(), this.sound);
         }
      } catch (Exception e) {
         Usefuls.log("\u001b[91m--> " + Messages.server("log.command.soundFailed"));
         Usefuls.log("\u001b[91m  --> " + Messages.server("log.command.soundMissing"));
      }
   }

   /** "name=value, …" for /velocityconduit debug; empty for a command without parameters. */
   private String debugArguments(ExecutionContext context) {
      if (this.parameters == null || this.parameters.isEmpty()) {
         return "";
      }

      java.util.List<String> parts = new java.util.ArrayList<>();
      for (CommandParameter parameter : this.parameters) {
         String value = context.argument(parameter.name);
         parts.add(parameter.name + "=" + (value == null ? "" : value));
      }

      return String.join(", ", parts);
   }

   public void execute(ExecutionContext context) {
      if (this.action != null) {
         this.action.run(context);
      }
   }

   /** M43b: for a command whose action goes on after this call. @param book and ticket as in {@link #run(ExecutionContext, LoadBook.Entry, OneAtATime.Ticket)} */
   protected void execute(ExecutionContext context, LoadBook.Entry book, OneAtATime.Ticket ticket) {
      this.execute(context);
   }

   /**
    * The command's action, or null for a disabled/invalid command. Exposed so read-only consumers (the editor flow
    * preview) can describe a command's execution without running it.
    */
   public Action action() {
      return this.action;
   }
}