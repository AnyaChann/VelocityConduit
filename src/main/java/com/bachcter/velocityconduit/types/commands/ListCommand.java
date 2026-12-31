package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.ListPlayersAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

/** M43c: who is online, in pages. */
public class ListCommand extends BaseCommand {
   private final ListPlayersAction.Look look;

   public ListCommand(BaseCommand base, ListPlayersAction.Look look) {
      super(base.name, CommandType.LIST, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.look = look;
      this.action = new ListPlayersAction(look, () -> "/" + this.path(), base.parameters);
   }

   public ListPlayersAction.Look look() {
      return this.look;
   }
}
