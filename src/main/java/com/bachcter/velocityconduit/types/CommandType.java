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
   ALIAS("ALIAS");

   final String type;

   CommandType(String type) {
      this.type = type;
   }

   public String getType() {
      return this.type;
   }
}
