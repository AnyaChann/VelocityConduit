package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.List;

/**
 * One validation row shown to the admin. It is a thin presentation record over {@link Problems.Entry}: the parser
 * stays the authority, this only splits the {@code "<file> > <definition>"} prefix out of {@code where} so a row can
 * point at a definition and, later, focus the matching form step.
 *
 * <p>M11-T2: the row also carries the structured identity the parser attached to the problem, when it knew it:
 * {@code field} (the dotted {@code fieldPath}), {@code code} (the stable diagnostic code) and {@code actionIndex}
 * (the one-based position inside an action list, {@code null} otherwise). All existing keys and the {@code detail}
 * text are unchanged, so every current consumer keeps working.
 */
public record EditorFeedback(
   Problems.Level level,
   String file,
   String definition,
   String detail,
   String route,
   String field,
   String code,
   Integer actionIndex,
   com.bachcter.velocityconduit.i18n.Text text
) {
   public EditorFeedback(Problems.Level level, String file, String definition, String detail, String route, String field, String code, Integer actionIndex) {
      this(level, file, definition, detail, route, field, code, actionIndex, com.bachcter.velocityconduit.i18n.Text.raw(detail));
   }

   public boolean isError() {
      return this.level == Problems.Level.ERROR;
   }

   /** Maps collected problems to feedback rows, preserving order. */
   public static List<EditorFeedback> from(Problems problems) {
      List<EditorFeedback> rows = new ArrayList<>();
      for (Problems.Entry entry : problems.entries()) {
         rows.add(from(entry));
      }

      return rows;
   }

   public static EditorFeedback from(Problems.Entry entry) {
      String where = entry.where() == null ? "" : entry.where();
      String file = null;
      String definition = null;
      String detail = entry.message();

      // Problems use "<file> > <name>" plus optional " > action N" / " > then" segments. Split only the first two.
      String[] parts = where.split(" > ", 3);
      if (parts.length >= 1 && !parts[0].isEmpty()) {
         file = parts[0];
      }

      if (parts.length >= 2 && !parts[1].isEmpty()) {
         definition = parts[1];
      }

      String route = parts.length >= 3 ? parts[2] : null;
      if (route != null) {
         detail = route + ": " + entry.message();
      }

      // Structured identity, when the producer knew it. A problem that cannot be mapped keeps all three null.
      Diagnostic diagnostic = entry.diagnostic();
      String field = diagnostic == null ? null : diagnostic.fieldPath();
      String code = diagnostic == null ? null : diagnostic.code();
      Integer actionIndex = diagnostic == null ? null : diagnostic.actionIndex();

      return new EditorFeedback(entry.level(), file, definition, detail, route, field, code, actionIndex,
         entry.text() == null ? com.bachcter.velocityconduit.i18n.Text.raw(entry.message()) : entry.text());
   }
}
