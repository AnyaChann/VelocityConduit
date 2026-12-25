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
public record LoadReport(boolean applied, int loaded, int triggers, int disabled, int skipped, int files, Problems problems, Change change) {
   /** A load that does not know what changed (the first one, or one that was aborted). */
   public LoadReport(boolean applied, int loaded, int triggers, int disabled, int skipped, int files, Problems problems) {
      this(applied, loaded, triggers, disabled, skipped, files, problems, null);
   }

   public boolean hasProblems() {
      return this.problems.size() > 0;
   }

   /**
    * What a reload changed compared with the load before it: definitions that are new, whose content differs, or that are gone.
    * A definition counts by its content, not its place in the file, so moving it to another file is not a change.
    */
   public record Change(int commandsAdded, int commandsChanged, int commandsRemoved, int triggersAdded, int triggersChanged, int triggersRemoved) {
      /**
       * Compares what each definition said before and after, by key: "c:" or "t:" (command or trigger) and the lower-case
       * name, each with a text that is equal exactly when the definition is.
       */
      public static Change between(java.util.Map<String, String> before, java.util.Map<String, String> after) {
         int[] counts = new int[6];
         for (java.util.Map.Entry<String, String> entry : after.entrySet()) {
            int base = entry.getKey().startsWith("c:") ? 0 : 3;
            String old = before.get(entry.getKey());
            if (old == null) {
               counts[base]++;
            } else if (!old.equals(entry.getValue())) {
               counts[base + 1]++;
            }
         }

         for (String key : before.keySet()) {
            if (!after.containsKey(key)) {
               counts[key.startsWith("c:") ? 2 : 5]++;
            }
         }

         return new Change(counts[0], counts[1], counts[2], counts[3], counts[4], counts[5]);
      }

      /** M40a: the triggers (lower-case names) that are new or say something else than before. */
      public static java.util.List<String> triggers(java.util.Map<String, String> before, java.util.Map<String, String> after) {
         return after.entrySet().stream().filter(entry -> entry.getKey().startsWith("t:") && !entry.getValue().equals(before.get(entry.getKey())))
            .map(entry -> entry.getKey().substring(2)).toList();
      }

      public boolean isEmpty() {
         return commandsAdded + commandsChanged + commandsRemoved + triggersAdded + triggersChanged + triggersRemoved == 0;
      }
   }
}
