package com.bachcter.velocityconduit.api;

import java.util.List;
import java.util.Optional;

/**
 * A loaded command definition.
 *
 * @since 1.7.0
 */
public interface CommandInfo {
   /** Its name: the key in the YAML file, which is also the command players type. */
   String name();

   /** The other names it can be typed as. Immutable. */
   List<String> aliases();

   /** Its {@code type:}, such as {@code message_self} or {@code sequence}. */
   String type();

   /** The permission a player needs, when it has one. */
   Optional<String> permission();

   /** The names of its subcommands. Immutable. */
   List<String> subcommands();

   /** The file it is defined in, relative to VelocityConduit's data folder, such as {@code commands/default.yaml}. */
   String file();
}
