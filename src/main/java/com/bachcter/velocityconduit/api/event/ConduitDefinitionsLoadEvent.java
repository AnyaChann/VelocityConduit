package com.bachcter.velocityconduit.api.event;

import java.util.Objects;

/**
 * Posted each time VelocityConduit loads its command and trigger definitions: once when the proxy starts (right after
 * {@link ConduitReadyEvent}), on {@code /velocityconduit reload}, and on every reload an editor makes. VelocityConduit
 * does not wait for listeners.
 *
 * <p>A reload that finds an error is not applied: the definitions that were live stay live, and {@link #applied()} is
 * false.
 *
 * @since 1.7.0
 */
public final class ConduitDefinitionsLoadEvent {
   /** Why the definitions were loaded. More causes may be added; do not rely on this list being complete. */
   public enum Cause {
      /** The proxy started. */
      STARTUP,
      /** {@code /velocityconduit reload}. */
      RELOAD,
      /** Weditor or the chat editor saved, restored or imported definitions (or put the previous files back after a failed save). */
      EDITOR
   }

   private final Cause cause;
   private final boolean applied;
   private final int commands;
   private final int triggers;
   private final int errors;
   private final int warnings;

   public ConduitDefinitionsLoadEvent(Cause cause, boolean applied, int commands, int triggers, int errors, int warnings) {
      this.cause = Objects.requireNonNull(cause, "cause");
      this.applied = applied;
      this.commands = commands;
      this.triggers = triggers;
      this.errors = errors;
      this.warnings = warnings;
   }

   public Cause cause() {
      return this.cause;
   }

   /** Whether the definitions just read went live. False for a reload that found an error: the previous ones stay. */
   public boolean applied() {
      return this.applied;
   }

   /** How many commands are live now. */
   public int commands() {
      return this.commands;
   }

   /** How many triggers are live now. */
   public int triggers() {
      return this.triggers;
   }

   /** How many errors the load found. */
   public int errors() {
      return this.errors;
   }

   /** How many warnings the load found. */
   public int warnings() {
      return this.warnings;
   }

   @Override
   public String toString() {
      return "ConduitDefinitionsLoadEvent[" + this.cause + (this.applied ? "" : ", not applied") + "]";
   }
}
