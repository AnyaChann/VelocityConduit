package com.bachcter.velocityconduit.types;

import java.util.List;
import java.util.Map;

/**
 * M43c: what a typed line comes to: a way to use a command with the values that were typed, or why it is none.
 *
 * @param what    which of the two
 * @param command the definition that runs, or the one whose arguments do not fit
 * @param values  what was typed for each argument, by name; what was left out is not in it
 * @param at      the argument that is missing or not right; null otherwise, and when there is one too many
 * @param typed   what was typed for it
 * @param asked   what may stand there, one for each kind of argument the ways to use the command have at that place
 */
public record Reached(What what, BaseCommand command, Map<String, String> values, CommandParameter at, String typed, List<ArgumentType> asked) {
   public enum What {
      /** It runs. */
      FITS,
      /** An argument is missing. */
      MISSING,
      /** What was typed for an argument is not what it takes. */
      WRONG,
      /** Something is left over. */
      EXTRA
   }

   public boolean fits() {
      return this.what == What.FITS;
   }
}
