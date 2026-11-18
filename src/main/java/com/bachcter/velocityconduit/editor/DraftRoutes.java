package com.bachcter.velocityconduit.editor;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;

/**
 * Resolves where a definition lives inside a draft document (M10 fix F1).
 *
 * <p>The shipped built-ins {@code commands/default.yaml} and {@code triggers/default.yaml} nest their definitions under
 * a top-level {@code commands:} / {@code triggers:} wrapper; editor-managed and hand-authored files usually keep them at
 * the root. The loader accepts both (see {@code ConfigManager#readSources}), so a draft route must agree with the file
 * it edits: looking a definition up at the root of a wrapped file finds nothing and an edit then lands at the root,
 * corrupting the file. These helpers are the single place that resolves the wrapper.
 */
public final class DraftRoutes {
   private DraftRoutes() {
   }

   /** The definitions section of a document: the wrapper section when present, otherwise the document root. */
   public static Section definitions(YamlDocument document, DraftTarget.Kind kind) {
      String wrapper = wrapperKey(kind);
      if (wrapper != null && document.isSection(wrapper)) {
         return document.getSection(wrapper);
      }

      return document;
   }

   /** The dotted route of a definition name ({@code commands.alert} for a wrapped file, {@code alert} at the root). */
   public static String definition(YamlDocument document, DraftTarget.Kind kind, String name) {
      String wrapper = wrapperKey(kind);
      return wrapper != null && document.isSection(wrapper) ? wrapper + "." + name : name;
   }

   /** The definition's section, or null when the name is not a section of the document. */
   public static Section section(YamlDocument document, DraftTarget.Kind kind, String name) {
      if (name == null) {
         return null;
      }

      Section definitions = definitions(document, kind);
      return definitions.isSection(name) ? definitions.getSection(name) : null;
   }

   /** The wrapper key the loader expects for a kind, or null when the kind is unknown. */
   private static String wrapperKey(DraftTarget.Kind kind) {
      return kind == null ? null : kind.directory();
   }
}
