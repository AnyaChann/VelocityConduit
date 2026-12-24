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
      Boolean enabled = CommandValidator.enabled(section, where, problems);
      if (enabled == null) {
         return null;
      }

      if (!enabled) {
         return new BaseCommand(name, null, null, List.of(), false, List.of(), null, null);
      }

      String typeText = CommandValidator.text(section, "type", false, where, problems);
      CommandTypeRegistry.Type registered = typeText == null ? null : registry.find(typeText);
      CommandType type = registered == null ? null : registered.runtime();
      if (typeText != null && registered == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.baseCommand.invalidTypeValidTypes", "typeText", typeText, "hint", com.bachcter.velocityconduit.i18n.Hint.of(typeText, registry.validTypes(), "diag.hint.label.commandTypes")));
      }

      String commandText = CommandValidator.text(section, "command", false, where, problems);
      if (type == null || commandText == null) {
         return null;
      }

      List<CommandParameter> parameters = CommandValidator.parseCommandLine(name, commandText, where, problems);
      if (parameters == null) {
         return null;
      }

      BaseCommand base = new BaseCommand(
         name,
         type,
         commandText,
         parameters,
         true,
         CommandValidator.aliases(section, name, where, problems),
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

   /** Runs the command's action, then plays its sound. Independent of Brigadier, so triggers can reuse it. */
   public void run(ExecutionContext context) {
      DebugMonitor debug = DebugMonitor.active();
      if (debug != null && debug.isEnabled()) {
         debug.commandRan(this.name, context.player() == null ? null : context.player().getUniqueId(),
            context.player() == null ? null : context.player().getUsername(), this.debugArguments(context));
      }

      try {
         this.execute(context);
      } catch (RuntimeException error) {
         if (debug != null && debug.isEnabled()) {
            debug.commandIssue(this.name, context.player() == null ? null : context.player().getUniqueId(),
               context.player() == null ? null : context.player().getUsername(), 0, "-", com.bachcter.velocityconduit.i18n.Text.of(error));
         }
         throw error;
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

   /**
    * The command's action, or null for a disabled/invalid command. Exposed so read-only consumers (the editor flow
    * preview) can describe a command's execution without running it.
    */
   public Action action() {
      return this.action;
   }
}