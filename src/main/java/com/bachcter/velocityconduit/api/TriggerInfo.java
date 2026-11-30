package com.bachcter.velocityconduit.api;

import java.util.List;

/**
 * A loaded trigger definition.
 *
 * @since 1.7.0
 */
public interface TriggerInfo {
   /** Its name: the key in the YAML file. */
   String name();

   /** The events it listens to, as written after {@code on:} ({@code join}, {@code chain} ...). Immutable. */
   List<String> events();

   /** True when it runs once for the proxy instead of once per player. */
   boolean proxyWide();

   /** The file it is defined in, relative to VelocityConduit's data folder, such as {@code triggers/default.yaml}. */
   String file();
}
