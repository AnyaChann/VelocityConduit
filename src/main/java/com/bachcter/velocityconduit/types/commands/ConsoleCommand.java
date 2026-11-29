package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.ConsoleStepsAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;
import com.bachcter.velocityconduit.types.ConsoleCommandType;
import java.util.List;

public class ConsoleCommand extends BaseCommand {
   List<ConsoleCommandType> commandsToRun;

   /** @param steps already validated by {@link ConsoleCommandType#parseSteps} */
   public ConsoleCommand(BaseCommand base, List<ConsoleCommandType> steps) {
      super(base.name, CommandType.CONSOLE_COMMAND, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.commandsToRun = List.copyOf(steps);
      this.action = new ConsoleStepsAction(this.commandsToRun, base.parameters);
   }

   /** The steps in order (M31: the dry run describes them, it never runs one). */
   public List<ConsoleCommandType> steps() {
      return this.commandsToRun;
   }
}