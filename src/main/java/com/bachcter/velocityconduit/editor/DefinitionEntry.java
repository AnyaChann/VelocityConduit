package com.bachcter.velocityconduit.editor;

import java.util.Collection;
import java.util.Locale;

/**
 * One command or trigger definition as the browser shows it. This is a read-only view built from the loaded sources;
 * it is never the source of truth (the parser is), only a convenient summary for the listing and detail screens.
 *
 * @param kind    command or trigger
 * @param name    the definition's key inside its file
 * @param file    the source file name as the loader reports it (for example {@code triggers/_editor.yml})
 * @param managed true when the definition lives in a source whose editor provenance was verified
 * @param enabled whether the definition is active; a disabled definition is not validated by the loader
 * @param type    the command type or the trigger event(s), best-effort for the listing
 * @param summary a short human-readable line (the command invocation, or the trigger's actions count)
 */
public record DefinitionEntry(
   DraftTarget.Kind kind, String name, String file, boolean managed, boolean enabled, String type, String summary, TargetPolicy.Source source
) {
   public DefinitionEntry(DraftTarget.Kind kind, String name, String file, boolean managed, boolean enabled, String type, String summary) {
      this(kind, name, file, managed, enabled, type, summary, TargetPolicy.classify(file));
   }
   /**
    * The shared source class label: {@code editor} for verified editor-created sources, {@code default} for the
    * conventional default filename, and {@code manual} when provenance is absent or cannot be verified.
    */
   public String origin() {
      return this.source.label();
   }

   public String state() {
      return this.enabled ? "enabled" : "disabled";
   }

   public boolean matches(String query) {
      if (query == null || query.isBlank()) {
         return true;
      }

      String needle = query.trim().toLowerCase(Locale.ROOT);
      return this.name.toLowerCase(Locale.ROOT).contains(needle)
         || this.type.toLowerCase(Locale.ROOT).contains(needle)
         || this.summary.toLowerCase(Locale.ROOT).contains(needle)
         || this.file.toLowerCase(Locale.ROOT).contains(needle);
   }

   /** Whether this command's type, or one of this trigger's events, is among the ids. */
   public boolean hasType(Collection<String> ids) {
      for (String id : this.type.split(",")) {
         if (ids.contains(id.trim())) {
            return true;
         }
      }

      return false;
   }
}
