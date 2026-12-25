package com.bachcter.velocityconduit.state;

/** The stored state cannot be read or written right now. Never leaves this package: the store answers with what is safe. */
final class StateException extends RuntimeException {
   private static final long serialVersionUID = 1L;

   StateException(Throwable cause) {
      super(cause);
   }
}
