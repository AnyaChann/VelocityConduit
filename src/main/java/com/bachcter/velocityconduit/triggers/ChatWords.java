package com.bachcter.velocityconduit.triggers;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * M43e: which triggers wait for which words in the chat ({@code words} of {@code on: chat}). A word is found whatever its
 * case and whatever stands around it, but not inside another word; a phrase is several words in a row. A {@code *} stands for
 * any letters, or none. Something without a letter or digit, like {@code :)}, is found wherever it stands.
 *
 * <p>With a thousand triggers a message costs no more than its own words: each word is looked up, no trigger is gone through.
 */
final class ChatWords {
   /** @param words what follows the first word, one after another */
   private record Phrase(int place, String first, List<String> words) {
   }

   private record Sign(int place, String text) {
   }

   private final Map<String, List<Phrase>> byWord = new HashMap<>();
   private final List<Phrase> withStar = new ArrayList<>();
   private final List<Sign> signs = new ArrayList<>();
   private final BitSet anything = new BitSet();

   /** @param wanted for each trigger, the words it waits for; none means every message */
   ChatWords(List<List<String>> wanted) {
      for (int place = 0; place < wanted.size(); place++) {
         if (wanted.get(place).isEmpty()) {
            this.anything.set(place);
         }

         for (String text : wanted.get(place)) {
            List<String> words = words(text, true);
            if (words.isEmpty()) {
               this.signs.add(new Sign(place, simple(text).trim()));
               continue;
            }

            Phrase phrase = new Phrase(place, words.get(0), List.copyOf(words.subList(1, words.size())));
            if (phrase.first().indexOf('*') >= 0) {
               this.withStar.add(phrase);
            } else {
               this.byWord.computeIfAbsent(phrase.first(), word -> new ArrayList<>()).add(phrase);
            }
         }
      }
   }

   /** The places of the triggers that this message concerns. */
   BitSet in(String message) {
      BitSet found = (BitSet)this.anything.clone();
      if (this.byWord.isEmpty() && this.withStar.isEmpty() && this.signs.isEmpty()) {
         return found;
      }

      List<String> words = words(message, false);
      for (int at = 0; at < words.size(); at++) {
         for (Phrase phrase : this.byWord.getOrDefault(words.get(at), List.of())) {
            if (follows(phrase, words, at)) {
               found.set(phrase.place());
            }
         }

         for (Phrase phrase : this.withStar) {
            if (Trigger.fits(phrase.first(), words.get(at)) && follows(phrase, words, at)) {
               found.set(phrase.place());
            }
         }
      }

      if (!this.signs.isEmpty()) {
         String text = simple(message);
         for (Sign sign : this.signs) {
            if (text.contains(sign.text())) {
               found.set(sign.place());
            }
         }
      }

      return found;
   }

   private static boolean follows(Phrase phrase, List<String> words, int at) {
      if (at + phrase.words().size() >= words.size()) {
         return false;
      }

      for (int next = 0; next < phrase.words().size(); next++) {
         if (!Trigger.fits(phrase.words().get(next), words.get(at + 1 + next))) {
            return false;
         }
      }

      return true;
   }

   private static String simple(String text) {
      return Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
   }

   /** The words of a text, in lower case. @param star whether a {@code *} belongs to a word */
   private static List<String> words(String text, boolean star) {
      List<String> words = new ArrayList<>();
      StringBuilder word = new StringBuilder();
      String simple = simple(text) + " ";
      for (int at = 0; at < simple.length(); ) {
         int letter = simple.codePointAt(at);
         at += Character.charCount(letter);
         if (Character.isLetterOrDigit(letter) || Character.getType(letter) == Character.NON_SPACING_MARK || star && letter == '*') {
            word.appendCodePoint(letter);
         } else if (word.length() > 0) {
            words.add(word.toString());
            word.setLength(0);
         }
      }

      return words;
   }
}
