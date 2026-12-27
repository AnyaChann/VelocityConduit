package com.bachcter.velocityconduit.api;

/**
 * Fills one of your placeholders. It runs while a message is being built, on that thread: answer at once from your
 * plugin's own data (a cache), never wait for a database or the network. A call that throws gives an empty value, and
 * a call slower than 50 ms counts as an error against your plugin (too many and VelocityConduit stops calling it).
 *
 * @since 1.7.0
 */
@FunctionalInterface
public interface PlaceholderResolver {
   /**
    * @param argument what was written after the colon ({@code %ns_name:argument%}), or null for a placeholder without one
    * @return the value, shown as plain text (cut to 1,000 characters); null counts as empty
    */
   String resolve(PlayerContext context, String argument) throws Exception;
}
