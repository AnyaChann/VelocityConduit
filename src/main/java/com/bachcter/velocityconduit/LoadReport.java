package com.bachcter.velocityconduit;

import com.bachcter.velocityconduit.util.Problems;

/**
 * Result of one (re)load of the configuration (commands and triggers are loaded together).
 *
 * @param applied  false if the reload was aborted and the previously loaded commands and triggers were kept
 * @param loaded   number of commands that are live after this load
 * @param triggers number of triggers that are live after this load
 * @param disabled commands and triggers skipped because they are disabled
 * @param skipped  commands and triggers skipped because of errors
 * @param files    number of config files read (commands/ and triggers/)
 * @param problems every error and warning found
 */
public record LoadReport(boolean applied, int loaded, int triggers, int disabled, int skipped, int files, Problems problems) {
   public boolean hasProblems() {
      return this.problems.size() > 0;
   }
}
