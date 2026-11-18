package com.bachcter.velocityconduit;

import com.bachcter.velocityconduit.i18n.Messages;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Runtime-only diagnostic logging. Disabled by default and deliberately not persisted across proxy restarts.
 */
public final class DebugLog {
   private final Consumer<String> sink;
   private volatile boolean enabled;

   public DebugLog(Consumer<String> sink) {
      this.sink = Objects.requireNonNull(sink, "sink");
   }

   public boolean isEnabled() {
      return this.enabled;
   }

   /**
    * Changes the runtime flag, writing one transition message. Returns false when the requested state is already active.
    */
   public synchronized boolean setEnabled(boolean enabled) {
      if (this.enabled == enabled) {
         return false;
      }

      this.enabled = enabled;
      this.sink.accept(Messages.server(enabled ? "log.debug.enabled" : "log.debug.disabled"));
      return true;
   }

   /** Emits a diagnostic only while debug logging is enabled. Callers must never include confirmation tokens. */
   public void log(String message) {
      if (this.enabled) {
         this.sink.accept(Messages.server("log.debug.line", "message", Objects.requireNonNull(message, "message")));
      }
   }
}
