package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Text;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The M8-F1 configuration diff view: a human-readable, path-based comparison between the target file's original text
 * and the current draft tree. It is one of the two read-only previews of the editor (the other is the
 * {@link FlowPreview}); neither one executes, validates, or simulates anything — validation belongs to the parser.
 *
 * <p>The comparison is semantic, not textual: it walks the node trees and reports added, removed and changed paths at
 * the value level, so re-indentation or key reordering never shows up as a change and an unknown field the editor did
 * not touch never appears as a spurious edit. A path a manual file defines and the editor kept is therefore shown as
 * unchanged, which is exactly the round-trip guarantee M8a proved.
 */
public final class DraftDiff {
   public enum Kind {
      ADDED,
      REMOVED,
      CHANGED
   }

   /**
    * One difference between the base and the draft.
    *
    * @param kind   what happened at the path
    * @param path   a dotted path such as {@code welcome.actions.0.message}
    * @param before the base value as text (empty for an addition)
    * @param after  the draft value as text (empty for a removal)
    */
   public record Change(Kind kind, String path, Text beforeText, Text afterText) {
      /** The base value as English text. */
      public String before() {
         return this.beforeText.english();
      }

      /** The draft value as English text. */
      public String after() {
         return this.afterText.english();
      }
   }

   private static final Text EMPTY = Text.raw("");
   /** What a line of chat and of the page still shows at a glance. */
   private static final int LONGEST_LINE = 80;

   /** M40d: typed text that changes no value: its comments, or the way it is written. */
   static Diff layoutOnly(String name) {
      return new Diff(List.of(new Change(Kind.CHANGED, name, Text.of("diag.yamlEdit.layoutBefore"), Text.of("diag.yamlEdit.layoutAfter"))));
   }

   /** The ordered list of changes and the counts, so a summary can be shown without re-walking. */
   public record Diff(List<Change> changes) {
      public Diff {
         changes = List.copyOf(changes);
      }

      public boolean empty() {
         return this.changes.isEmpty();
      }

      public int added() {
         return count(Kind.ADDED);
      }

      public int removed() {
         return count(Kind.REMOVED);
      }

      public int changed() {
         return count(Kind.CHANGED);
      }

      private int count(Kind kind) {
         int total = 0;
         for (Change change : this.changes) {
            if (change.kind() == kind) {
               total++;
            }
         }

         return total;
      }

      /** A one-line summary such as {@code +1 ~2 -0}. */
      public String summary() {
         return "+" + this.added() + " ~" + this.changed() + " -" + this.removed();
      }
   }

   /** Sentinel standing for "no value at this path" so an original YAML null is not confused with an absent key. */
   private static final Object ABSENT = new Object();

   private DraftDiff() {
   }

   /** Diffs a draft against the file text captured when it was opened. Empty base text means a brand-new file. */
   public static Diff between(String baseText, YamlDocument draft) {
      Object base;
      if (baseText == null || baseText.isBlank()) {
         base = null;
      } else {
         try {
            base = DraftDocuments.load(baseText);
         } catch (Exception e) {
            // An unreadable base (should not happen: it came from a successful load) is treated as an empty file.
            base = null;
         }
      }

      List<Change> changes = new ArrayList<>();
      diff(base, draft, "", changes);
      return new Diff(changes);
   }

   private static void diff(Object base, Object draft, String path, List<Change> out) {
      boolean baseMap = isMap(base);
      boolean draftMap = isMap(draft);
      if (baseMap && draftMap) {
         Set<String> keys = new LinkedHashSet<>();
         keys.addAll(keys(base));
         keys.addAll(keys(draft));
         for (String key : keys) {
            Object before = value(base, key);
            Object after = value(draft, key);
            String childPath = path.isEmpty() ? key : path + "." + key;
            if (before == ABSENT) {
               out.add(new Change(Kind.ADDED, childPath, EMPTY, describe(after)));
            } else if (after == ABSENT) {
               out.add(new Change(Kind.REMOVED, childPath, describe(before), EMPTY));
            } else {
               diff(before, after, childPath, out);
            }
         }

         return;
      }

      boolean baseList = base instanceof List<?>;
      boolean draftList = draft instanceof List<?>;
      if (baseList && draftList) {
         List<?> before = (List<?>)base;
         List<?> after = (List<?>)draft;
         int max = Math.max(before.size(), after.size());
         for (int index = 0; index < max; index++) {
            String childPath = path + "[" + index + "]";
            if (index >= before.size()) {
               out.add(new Change(Kind.ADDED, childPath, EMPTY, describe(after.get(index))));
            } else if (index >= after.size()) {
               out.add(new Change(Kind.REMOVED, childPath, describe(before.get(index)), EMPTY));
            } else {
               diff(before.get(index), after.get(index), childPath, out);
            }
         }

         return;
      }

      if (!same(base, draft)) {
         out.add(new Change(Kind.CHANGED, path.isEmpty() ? "(root)" : path, describe(base), describe(draft)));
      }
   }

   /** Renders changes as English chat lines, capped at {@code limit}; the remainder is summarised. */
   public static List<String> render(Diff diff, int limit) {
      return texts(diff, limit).stream().map(Text::english).toList();
   }

   /** The lines of {@link #render} as texts, so each reader sees them in their own language. */
   public static List<Text> texts(Diff diff, int limit) {
      List<Text> lines = new ArrayList<>();
      if (diff.empty()) {
         lines.add(Text.of("preview.diff.none"));
         return lines;
      }

      int shown = 0;
      for (Change change : diff.changes()) {
         if (shown >= limit) {
            lines.add(Text.of("preview.diff.more", "count", diff.changes().size() - shown, "summary", diff.summary()));
            return lines;
         }

         if (change.kind() == Kind.ADDED) {
            lines.add(Text.of("preview.diff.added", "path", change.path(), "after", change.afterText()));
         } else if (change.kind() == Kind.REMOVED) {
            lines.add(Text.of("preview.diff.removed", "path", change.path(), "before", change.beforeText()));
         } else {
            lines.add(Text.of("preview.diff.changed", "path", change.path(), "before", change.beforeText(), "after", change.afterText()));
         }

         shown++;
      }

      lines.add(Text.of("preview.diff.summary", "summary", diff.summary()));
      return lines;
   }

   private static boolean isMap(Object node) {
      return node instanceof Section || node instanceof Map<?, ?>;
   }

   private static Set<String> keys(Object node) {
      Set<String> keys = new LinkedHashSet<>();
      if (node instanceof Section section) {
         for (Object key : section.getKeys()) {
            keys.add(String.valueOf(key));
         }
      } else if (node instanceof Map<?, ?> map) {
         for (Object key : map.keySet()) {
            keys.add(String.valueOf(key));
         }
      }

      return keys;
   }

   private static Object value(Object node, String key) {
      if (node instanceof Section section) {
         if (!section.contains(key)) {
            return ABSENT;
         }

         return section.get(key);
      }

      if (node instanceof Map<?, ?> map) {
         if (!map.containsKey(key)) {
            return ABSENT;
         }

         return map.get(key);
      }

      return ABSENT;
   }

   private static boolean same(Object base, Object draft) {
      if (base == null || draft == null) {
         return base == null && draft == null;
      }

      return String.valueOf(base).equals(String.valueOf(draft));
   }

   /** M44a: a short map or list as it would be written in one line, so a change says what it is; null when it is more than that. */
   private static String words(Object value) {
      List<String> parts = new ArrayList<>();
      if (isMap(value)) {
         for (String key : keys(value)) {
            Object inner = value(value, key);
            String list = inner instanceof List<?> ? words(inner) : null;
            if (list == null && !scalar(inner)) {
               return null;
            }
            parts.add(key + ": " + (list == null ? inner : "[" + list + "]"));
         }
      } else if (value instanceof List<?> list) {
         for (Object inner : list) {
            if (!scalar(inner)) {
               return null;
            }
            parts.add(String.valueOf(inner));
         }
      }

      String line = String.join(", ", parts);
      return parts.isEmpty() || line.length() > LONGEST_LINE || line.indexOf('\n') >= 0 ? null : line;
   }

   private static boolean scalar(Object value) {
      return value instanceof String text ? !text.isEmpty() : value instanceof Number || value instanceof Boolean;
   }

   private static Text describe(Object value) {
      if (value == null || value == ABSENT) {
         return Text.of("preview.none");
      }

      String words = words(value);
      if (words != null) {
         return Text.raw(words);
      }

      if (value instanceof Section section) {
         return Text.of("preview.diff.fields", "count", section.getKeys().size());
      }

      if (value instanceof Map<?, ?> map) {
         return Text.of("preview.diff.fields", "count", map.size());
      }

      if (value instanceof List<?> list) {
         return Text.of("preview.diff.items", "count", list.size());
      }

      String text = String.valueOf(value);
      return Text.raw(text.isEmpty() ? "''" : text);
   }
}
