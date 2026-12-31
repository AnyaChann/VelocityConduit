package com.bachcter.velocityconduit.api.event;

import com.velocitypowered.api.proxy.Player;
import java.util.Objects;
import java.util.Optional;

/**
 * Posted when a player uses one of VelocityConduit's command definitions and holds its permission, as the command
 * starts. VelocityConduit does not wait for listeners, and the command cannot be stopped from here (a trigger with
 * {@code on: command} and {@code cancel: true} can).
 *
 * @since 1.7.0
 */
public final class ConduitCommandUseEvent {
   private final String command;
   private final String subcommand;
   private final Player player;
   private final String label;
   private final String line;

   /**
    * @param command    the command definition's name
    * @param subcommand the subcommand reached, or null; one below another with the words that lead to it, such as {@code home set}
    * @param player     who typed it
    * @param label      the name it was typed as (the command's name or one of its aliases)
    * @param line       the whole line, without the leading {@code /}
    */
   public ConduitCommandUseEvent(String command, String subcommand, Player player, String label, String line) {
      this.command = Objects.requireNonNull(command, "command");
      this.subcommand = subcommand;
      this.player = Objects.requireNonNull(player, "player");
      this.label = Objects.requireNonNull(label, "label");
      this.line = Objects.requireNonNull(line, "line");
   }

   /** The command definition's name. */
   public String command() {
      return this.command;
   }

   /** The subcommand reached, when the line named one. Since 1.14.0 there may be some below others: then the words that lead to it, such as {@code home set}. */
   public Optional<String> subcommand() {
      return Optional.ofNullable(this.subcommand);
   }

   /** Who typed it. */
   public Player player() {
      return this.player;
   }

   /** The name it was typed as: the command's name or one of its aliases. */
   public String label() {
      return this.label;
   }

   /** The whole line as the player typed it, without the leading {@code /}. Player text: treat it as such. */
   public String line() {
      return this.line;
   }

   @Override
   public String toString() {
      return "ConduitCommandUseEvent[" + this.command + (this.subcommand == null ? "" : " " + this.subcommand) + "]";
   }
}
