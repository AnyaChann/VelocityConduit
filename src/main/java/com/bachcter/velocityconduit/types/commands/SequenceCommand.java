package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

/** A command that runs a list of actions (messages, titles, boss bars, sounds, delays ...) one after another. */
public class SequenceCommand extends BaseCommand {
   private final ActionSequence sequence;
   private final OneAtATime.Mode whileRunning;

   public SequenceCommand(BaseCommand base, ActionSequence sequence, OneAtATime.Mode whileRunning) {
      super(base.name, CommandType.SEQUENCE, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.action = sequence;
      this.sequence = sequence;
      this.whileRunning = whileRunning;
   }

   @Override
   public OneAtATime.Mode whileRunning() {
      return this.whileRunning;
   }

   @Override
   protected void execute(ExecutionContext context, LoadBook.Entry book, OneAtATime.Ticket ticket) {
      this.sequence.runForCommand(context, this.rules().onFailure(), this.rules().onError(), book, ticket);
   }
}
