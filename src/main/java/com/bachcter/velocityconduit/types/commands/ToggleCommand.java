package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.ToggleAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

/** M43c: turns a player variable on and off. */
public class ToggleCommand extends BaseCommand {
   private final String variable;
   private final String saysOn;
   private final String saysOff;

   public ToggleCommand(BaseCommand base, String variable, boolean startsOn, String saysOn, String saysOff) {
      super(base.name, CommandType.TOGGLE, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.variable = variable;
      this.saysOn = saysOn;
      this.saysOff = saysOff;
      this.action = new ToggleAction(variable, startsOn, saysOn, saysOff, base.parameters);
   }

   public String variable() {
      return this.variable;
   }

   public String saysOn() {
      return this.saysOn;
   }

   public String saysOff() {
      return this.saysOff;
   }
}
