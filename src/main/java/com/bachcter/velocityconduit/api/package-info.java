/**
 * VelocityConduit's public API for other Velocity plugins.
 *
 * <p>Start with {@link com.bachcter.velocityconduit.api.ConduitProvider#get()}. Declare
 * {@code @Dependency(id = "velocityconduit")} (optional or not) on your plugin, depend on the {@code -api} jar with the
 * {@code provided} / {@code compileOnly} scope (never shade it), and keep every reference to this package in a class of
 * its own, so your plugin still loads when VelocityConduit is not installed.
 *
 * <p>This package and {@code api.event} are the whole contract: every other class in VelocityConduit's jar is internal
 * and may change in any release. Every method may be called from any thread, and every value it returns is an immutable
 * snapshot.
 *
 * @since 1.7.0
 */
@Experimental
package com.bachcter.velocityconduit.api;
