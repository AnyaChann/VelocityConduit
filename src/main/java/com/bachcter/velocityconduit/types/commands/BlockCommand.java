package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;
import com.bachcter.velocityconduit.util.CommandValidator;
import java.util.ArrayList;
import java.util.List;

/** M43c: commands of the network that only those with its permission see in the suggestions and may run. It is no command itself: {@code BlockedCommands} keeps it. */
public class BlockCommand extends BaseCommand {
   private final String message;

   private final List<String> blocked;

   public BlockCommand(BaseCommand base, String message) {
      super(base.name, CommandType.BLOCK, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.message = message;
      List<String> names = new ArrayList<>(List.of(CommandValidator.firstWord(base.command, base.name)));
      names.addAll(base.aliases);
      this.blocked = List.copyOf(names);
   }

   /** What it keeps back, without the '/': the word its line begins with, whatever its key is, then its aliases. */
   public List<String> blocked() {
      return this.blocked;
   }

   /** What anybody else is told, or null for the game's own words about a command that does not exist. */
   public String message() {
      return this.message;
   }
}
