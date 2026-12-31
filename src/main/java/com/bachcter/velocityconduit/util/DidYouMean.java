package com.bachcter.velocityconduit.util;

import java.util.Collection;
import java.util.Locale;
import java.util.Optional;

/**
 * M34a: the near match for a mistyped name, for a message that says "did you mean 'join'?". It is only ever a question
 * put to the owner: nothing is corrected or applied from it, and it is used for closed lists (event names, command
 * types, subcommands) where the right answer is one of a few dozen words.
 */
public final class DidYouMean {
   /** Names other command plugins use for what is called something else here (the key typed, what it is called here). */
   private static final java.util.Map<String, String> SYNONYMS = java.util.Map.of(
      "text", "message", "msg", "message", "content", "message", "cmd", "command", "target", "server");

   private DidYouMean() {
   }

   /** Like {@link #nearest}, for the name of a field: also a name another plugin would use ({@code text} for {@code message}). */
   public static Optional<String> nearestField(String typed, Collection<String> options) {
      Optional<String> near = nearest(typed, options);
      if (near.isPresent() || typed == null) {
         return near;
      }

      String synonym = SYNONYMS.get(typed.trim().toLowerCase(Locale.ROOT));
      return synonym != null && options != null && options.contains(synonym) ? Optional.of(synonym) : Optional.empty();
   }

   /**
    * The option nearest to {@code typed}, if one is near enough: a transposition or a missing, extra or wrong letter
    * (at most one for a word of three letters or fewer, two for a longer one), or a word that starts like the other (at
    * least three letters shared). {@code -} and {@code _} count the same, and case does not matter. Of two equally near
    * ones the one with fewer letters changed wins, then the first in iteration order, so a caller that wants a preference
    * passes its options in that order.
    */
   public static Optional<String> nearest(String typed, Collection<String> options) {
      if (typed == null || options == null || options.isEmpty()) {
         return Optional.empty();
      }

      String word = normalise(typed);
      if (word.isEmpty()) {
         return Optional.empty();
      }

      int allowed = word.length() <= 3 ? 1 : 2;
      String best = null;
      int bestDistance = Integer.MAX_VALUE, bestLetters = Integer.MAX_VALUE;
      for (String option : options) {
         if (option == null) {
            continue;
         }

         String candidate = normalise(option);
         if (candidate.equals(word)) {
            return Optional.of(option);
         }

         int letters = distance(word, candidate), distance = letters;
         if (word.length() >= 3 && candidate.length() >= 3 && (candidate.startsWith(word) || word.startsWith(candidate))) {
            distance = Math.min(distance, 1);
         }

         if (distance <= allowed && (distance < bestDistance || distance == bestDistance && letters < bestLetters)) {
            best = option;
            bestDistance = distance;
            bestLetters = letters;
         }
      }

      return Optional.ofNullable(best);
   }

   private static String normalise(String value) {
      return value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
   }

   /** Optimal string alignment distance: insert, delete, replace, or swap two neighbouring letters, each one step. */
   static int distance(String a, String b) {
      int[][] d = new int[a.length() + 1][b.length() + 1];
      for (int i = 0; i <= a.length(); i++) {
         d[i][0] = i;
      }
      for (int j = 0; j <= b.length(); j++) {
         d[0][j] = j;
      }

      for (int i = 1; i <= a.length(); i++) {
         for (int j = 1; j <= b.length(); j++) {
            int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
            d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
            if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
               d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
            }
         }
      }

      return d[a.length()][b.length()];
   }
}
