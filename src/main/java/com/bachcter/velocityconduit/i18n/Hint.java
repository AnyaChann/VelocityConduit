package com.bachcter.velocityconduit.i18n;

import com.bachcter.velocityconduit.util.DidYouMean;
import java.util.Collection;
import java.util.Optional;

/**
 * M34a: the tail of an error about a name that is not in a closed list ("invalid trigger 'joinn' in 'on' (...)"). It
 * used to be the whole list, which for the trigger events is 29 names on one line and no help in finding the one meant.
 *
 * <ul>
 *   <li>A name that is near one in the list: {@code did you mean 'join'?} (only a question, nothing is corrected).
 *   <li>Otherwise a short list: {@code valid command types: message_self, broadcast, ...}.
 *   <li>Otherwise, for a long list, a pointer: {@code 29 triggers exist: see the Wiki, Reference pages}.
 * </ul>
 */
public final class Hint {
   /** A list up to this long is still printed whole. */
   static final int LIST_UP_TO = 20;

   private Hint() {
   }

   /** The tail for {@code typed}, which is not in {@code valid}; {@code labelKey} names what the list holds. */
   public static Text of(String typed, Collection<String> valid, String labelKey) {
      Optional<String> near = DidYouMean.nearest(typed, valid);
      if (near.isPresent()) {
         return Text.of("diag.hint.near", "near", near.get());
      }

      return list(valid, labelKey);
   }

   /** The tail when nothing was typed (a missing field): the short list, or the pointer. */
   public static Text list(Collection<String> valid, String labelKey) {
      if (valid.size() <= LIST_UP_TO) {
         return Text.of("diag.hint.list", "label", Text.of(labelKey), "list", String.join(", ", valid));
      }

      return Text.of("diag.hint.wiki", "count", valid.size(), "label", Text.of(labelKey));
   }
}
