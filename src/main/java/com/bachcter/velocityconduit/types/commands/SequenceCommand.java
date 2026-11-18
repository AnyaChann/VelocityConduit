package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

/** A command that runs a list of actions (messages, titles, boss bars, sounds, delays ...) one after another. */
public class SequenceCommand extends BaseCommand {
   public SequenceCommand(BaseCommand base, ActionSequence sequence) {
      super(base.name, CommandType.SEQUENCE, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.action = sequence;
   }
}