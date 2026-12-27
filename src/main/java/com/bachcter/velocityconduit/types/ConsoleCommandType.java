package com.bachcter.velocityconduit.types;

import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public class ConsoleCommandType {
   private final ConsoleCommandType.ConsoleExecutesOn executesOn;
   private final ConsoleCommandType.ConsoleCommandServer runsOn;
   String command;

   public ConsoleCommandType(ConsoleCommandType.ConsoleExecutesOn inExecutes, ConsoleCommandType.ConsoleCommandServer inRuns, String command) {
      this.executesOn = inExecutes;
      this.runsOn = inRuns;
      this.command = command;
   }

   /** Steps in one 'to-run' section. Public so the editor enforces the same limit. */
   public static final int MAX_STEPS = 1_000;

   /**
    * Parses the numbered steps of a 'to-run' section. Returns null (with errors reported) if any step is invalid or
    * there are no steps at all.
    */
   public static List<ConsoleCommandType> parseSteps(Section toRun, String where, Problems problems) {
      int errorsBefore = problems.errors();
      int count = toRun.getRoutesAsStrings(false).size();
      if (count > MAX_STEPS) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.consoleCommandType.tooManySteps", "count", count, "max", MAX_STEPS));
         return null;
      }

      List<ConsoleCommandType> steps = new ArrayList<>();

      for (String key : toRun.getRoutesAsStrings(false)) {
         String stepWhere = where + " > to-run step " + key;
         // Every problem of this step is addressed as to-run.<key>[.<field>], the key as stored.
         try (Problems.PathScope ignored = problems.scope("to-run." + key)) {
            if (!toRun.isSection(key)) {
               problems.error(stepWhere, com.bachcter.velocityconduit.i18n.Text.of("diag.consoleCommandType.stepSectionExecutesRunsCommand"));
               continue;
            }

            ConsoleCommandType step = parse(toRun.getSection(key), stepWhere, problems);
            if (step != null) {
               steps.add(step);
            }
         }
      }

      if (steps.isEmpty() && problems.errors() == errorsBefore) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.consoleCommandType.fieldRunHasNoSteps"));
      }

      return problems.errors() > errorsBefore ? null : steps;
   }

   /** Parses one step. Returns null, with errors reported, if it is invalid. */
   public static ConsoleCommandType parse(Section section, String where, Problems problems) {
      int errorsBefore = problems.errors();
      String executesText = CommandValidator.text(section, "executes-on", false, where, problems);
      String runsText = CommandValidator.text(section, "runs-on", false, where, problems);
      String commandText = CommandValidator.text(section, "command", false, where, problems);

      ConsoleCommandType.ConsoleExecutesOn executesOn = executesText == null ? null : ConsoleCommandType.ConsoleExecutesOn.parse(executesText);
      if (executesText != null && executesOn == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.consoleCommandType.invalidExecutesValidValues", "executesText", executesText, "validValues", ConsoleCommandType.ConsoleExecutesOn.validValues()));
      }

      ConsoleCommandType.ConsoleCommandServer runsOn = runsText == null ? null : ConsoleCommandType.ConsoleCommandServer.parse(runsText);
      if (runsText != null && runsOn == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.consoleCommandType.invalidRunsValidValues", "runsText", runsText, "validValues", ConsoleCommandType.ConsoleCommandServer.validValues()));
      }

      if (executesOn == ConsoleCommandType.ConsoleExecutesOn.CONSOLE && runsOn == ConsoleCommandType.ConsoleCommandServer.BACKEND) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.consoleCommandType.consoleCommandsMayOnlyRun"));
      }

      return problems.errors() > errorsBefore ? null : new ConsoleCommandType(executesOn, runsOn, commandText);
   }

   public ConsoleCommandType.ConsoleExecutesOn getExecutesOn() {
      return executesOn;
   }

   public ConsoleCommandType.ConsoleCommandServer getRunsOn() {
      return runsOn;
   }

   public String getCommand() {
      return this.command;
   }

   public enum ConsoleCommandServer {
      VELOCITY("VELOCITY"),
      BACKEND("BACKEND");

      private final String server;

      ConsoleCommandServer(String server) {
         this.server = server;
      }

      public String getServer() {
         return this.server;
      }

      /** Case-insensitive; null if unknown. */
      public static ConsoleCommandServer parse(String value) {
         if (value == null) {
            return null;
         }

         String normalised = value.trim().toUpperCase(Locale.ROOT);

         for (ConsoleCommandServer candidate : values()) {
            if (candidate.server.equals(normalised)) {
               return candidate;
            }
         }

         return null;
      }

      public static String validValues() {
         return Arrays.stream(values()).map(candidate -> candidate.server.toLowerCase(Locale.ROOT)).collect(Collectors.joining(", "));
      }
   }

   public enum ConsoleExecutesOn {
      CONSOLE("CONSOLE"),
      PLAYER("PLAYER");

      private final String executesOn;

      ConsoleExecutesOn(String executesOn) {
         this.executesOn = executesOn;
      }

      public String getExecutesOn() {
         return this.executesOn;
      }

      /** Case-insensitive; null if unknown. */
      public static ConsoleExecutesOn parse(String value) {
         if (value == null) {
            return null;
         }

         String normalised = value.trim().toUpperCase(Locale.ROOT);

         for (ConsoleExecutesOn candidate : values()) {
            if (candidate.executesOn.equals(normalised)) {
               return candidate;
            }
         }

         return null;
      }

      public static String validValues() {
         return Arrays.stream(values()).map(candidate -> candidate.executesOn.toLowerCase(Locale.ROOT)).collect(Collectors.joining(", "));
      }
   }
}
