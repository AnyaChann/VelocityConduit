package com.bachcter.velocityconduit.types;

public enum CommandType {
   MESSAGE_SELF("MESSAGE_SELF"),
   MESSAGE_OTHER_PLAYER("MESSAGE_OTHER_PLAYER"),
   BROADCAST("BROADCAST"),
   CONSOLE_COMMAND("CONSOLE_COMMAND"),
   SEQUENCE("SEQUENCE"),
   /** M17F: a shortcut that sends the player to a server. */
   SERVER("SERVER"),
   /** M17F.2: runs another command as the player (decision 5). */
   ALIAS("ALIAS"),
   /** M43c: who is online, in pages. */
   LIST("LIST"),
   /** M43c: on which server a player is. */
   FIND("FIND"),
   /** M43c: answers the last private message. */
   REPLY("REPLY"),
   /** M43c: turns a player variable on and off. */
   TOGGLE("TOGGLE"),
   /** M43c: a command others may neither see nor run. */
   BLOCK("BLOCK");

   final String type;

   CommandType(String type) {
      this.type = type;
   }

   public String getType() {
      return this.type;
   }
}
