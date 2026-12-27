package com.bachcter.velocityconduit.editor;

import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.LoadSettings;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.lowlevel.Compose;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.common.FlowStyle;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.common.ScalarStyle;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.CollectionNode;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.MappingNode;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.Node;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.NodeTuple;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.ScalarNode;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.SequenceNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Uses the SnakeYAML Engine copy already shaded inside BoostedYAML 1.3.1. Do not import org.snakeyaml.engine directly:
 * this project consumes BoostedYAML's shaded artifact, so the unrelocated classes are intentionally absent at compile time.
 *
 * <p>Keeps a source YAML file's original presentation when an edit changes scalar values but not its structure.
 *
 * <p>BoostedYAML's normal dump is still the safe fallback for structural changes. For a scalar-only edit, SnakeYAML
 * Engine's node marks identify the original scalar token and the equivalent token in the serialized draft. Only those
 * tokens are replaced, so comments, indentation, block/flow list style, line endings, and unrelated quoting remain
 * byte-for-byte as they were (after UTF-8 decoding).
 *
 * <p>The patch is accepted only when both documents parse and the patched result has the same node tree as the draft.
 * Any ambiguity or unsupported change returns {@link Optional#empty()} and lets the caller use the normal serializer.
 */
public final class YamlSourcePatcher {
   private static final int MAX_DEPTH = 256;

   private YamlSourcePatcher() {
   }

   /**
    * Returns a scalar-token-only patch when the original and serialized draft have the same mapping/sequence shape.
    * Empty means that the caller should use the normal YAML serializer.
    */
   public static Optional<String> preserveScalarEdits(String originalSource, String serializedDraft) {
      if (originalSource == null || serializedDraft == null || originalSource.isEmpty()) {
         return Optional.empty();
      }

      try {
         Optional<Node> originalRoot = compose(originalSource);
         Optional<Node> draftRoot = compose(serializedDraft);
         if (originalRoot.isEmpty() || draftRoot.isEmpty()) {
            return Optional.empty();
         }

         List<Replacement> replacements = new ArrayList<>();
         if (!collectScalarReplacements(
            originalRoot.get(), draftRoot.get(), originalSource, serializedDraft, replacements, 0
         )) {
            return Optional.empty();
         }

         if (replacements.isEmpty()) {
            return Optional.of(originalSource);
         }

         replacements.sort(Comparator.comparingInt(Replacement::start).reversed());
         StringBuilder patched = new StringBuilder(originalSource);
         int lastStart = originalSource.length() + 1;
         for (Replacement replacement : replacements) {
            if (replacement.start() < 0 || replacement.end() <= replacement.start()
               || replacement.end() > lastStart) {
               return Optional.empty();
            }

            patched.replace(replacement.start(), replacement.end(), replacement.token());
            lastStart = replacement.start();
         }

         String result = patched.toString();
         Optional<Node> patchedRoot = compose(result);
         if (patchedRoot.isEmpty() || !sameTree(patchedRoot.get(), draftRoot.get(), 0)) {
            return Optional.empty();
         }

         return Optional.of(result);
      } catch (RuntimeException | LinkageError ignored) {
         // An unrecognized YAML construct or library incompatibility must never block a normal, validated save.
         return Optional.empty();
      }
   }

   /** A text that is read once, for whoever asks about many of its definitions. */
   public static final class Source {
      private final String text;
      /** Whether every character stands for itself, so the reader's marks are offsets into the text. */
      private final boolean plain;
      private Optional<Node> root;

      public Source(String text) {
         this.text = text == null ? "" : text;
         this.plain = this.text.codePointCount(0, this.text.length()) == this.text.length();
      }

      private Optional<Node> root() {
         if (this.root == null) this.root = this.text.isEmpty() ? Optional.empty() : compose(this.text);
         return this.root;
      }

      private int charOffset(int codePointIndex) {
         if (!this.plain) return YamlSourcePatcher.charOffset(this.text, codePointIndex);
         return codePointIndex < 0 || codePointIndex > this.text.length() ? -1 : codePointIndex;
      }
   }

   private static Optional<Node> compose(String text) {
      return new Compose(LoadSettings.builder().build()).composeString(text);
   }

   /**
    * Inserts a missing boolean property into a block-style definition without serializing or reformatting the rest of
    * the YAML. The new property is appended to that definition. Flow mappings, aliases, and ambiguous source marks
    * are refused so the caller can fall back to the normal serializer.
    */
   public static Optional<String> insertBooleanField(
      String originalSource, String wrapperKey, String definitionName, String fieldName, boolean value
   ) {
      if (originalSource == null || originalSource.isEmpty() || definitionName == null || fieldName == null) {
         return Optional.empty();
      }

      try {
         Optional<Node> root = compose(originalSource);
         if (root.isEmpty() || !(root.get() instanceof MappingNode rootMap)) return Optional.empty();

         MappingNode definitions = definitionsMapping(rootMap, wrapperKey, definitionName);
         if (definitions == null) return Optional.empty();

         int definitionIndex = tupleIndex(definitions, definitionName);
         if (definitionIndex < 0) return Optional.empty();
         Node definitionNode = definitions.getValue().get(definitionIndex).getValueNode();
         if (!(definitionNode instanceof MappingNode definitionMap)) return Optional.empty();
         if (mappingValue(definitionMap, fieldName) != null) return Optional.empty();

         if (definitionMap.getValue().isEmpty()) return Optional.empty();
         Node firstFieldKey = definitionMap.getValue().get(0).getKeyNode();
         int mapStart = charOffset(originalSource,
            firstFieldKey.getStartMark().map(mark -> mark.getIndex()).orElse(-1));
         int lineStart = lineStart(originalSource, mapStart);
         if (mapStart < 0 || lineStart < 0) return Optional.empty();

         String indent = originalSource.substring(lineStart, mapStart);
         if (!indent.matches(" *")) return Optional.empty();

         // Use the last actual content node rather than the enclosing mapping end mark. The latter may point at
         // the next sibling key, which could move comments belonging to that sibling into this definition.
         int insertion = contentEnd(new Source(originalSource), definitionMap);
         if (insertion < mapStart || insertion > originalSource.length()) return Optional.empty();

         String eol = lineEnding(originalSource);
         String prefix = insertion == originalSource.length()
            && !endsWithLineBreak(originalSource) ? eol : "";
         String inserted = prefix + indent + fieldName + ": " + value + eol;
         String patched = originalSource.substring(0, insertion) + inserted + originalSource.substring(insertion);

         Optional<Node> changedRoot = compose(patched);
         if (changedRoot.isEmpty() || !(changedRoot.get() instanceof MappingNode changedRootMap)) return Optional.empty();
         MappingNode changedDefinitions = definitionsMapping(changedRootMap, wrapperKey, definitionName);
         if (changedDefinitions == null) return Optional.empty();
         Node changedDefinition = mappingValue(changedDefinitions, definitionName);
         if (!(changedDefinition instanceof MappingNode changedDefinitionMap)) return Optional.empty();
         Node field = mappingValue(changedDefinitionMap, fieldName);
         if (!(field instanceof ScalarNode scalar)
            || !Boolean.toString(value).equalsIgnoreCase(scalar.getValue())) {
            return Optional.empty();
         }

         return Optional.of(patched);
      } catch (RuntimeException | LinkageError ignored) {
         return Optional.empty();
      }
   }

   /**
    * M15a: one definition's own source text, comments included, re-indented to sit directly under a wrapper key
    * (two spaces) so it can be placed under {@code commands:} / {@code triggers:}. The slice runs from the contiguous run
    * of {@code #} lines directly above the definition's key to the end of its last content node and the comments under it
    * that are indented deeper than its key. Anchors and aliases,
    * flow-style mappings that share a line with the key, and anything the final check cannot prove identical refuse
    * with {@link Optional#empty()}; the caller then falls back to a re-serialised copy that has no comments.
    *
    * <p>The check composes the result under the wrapper and requires that the definition's node tree equals the original.
    */
   public static Optional<String> extractDefinition(String originalSource, String wrapperKey, String definitionName) {
      return extractDefinition(new Source(originalSource), wrapperKey, definitionName);
   }

   /** As {@link #extractDefinition(String, String, String)}, from a text that is asked about more than once. */
   public static Optional<String> extractDefinition(Source source, String wrapperKey, String definitionName) {
      if (source.text.isEmpty() || wrapperKey == null || definitionName == null) {
         return Optional.empty();
      }

      try {
         Optional<Located> found = locate(source, wrapperKey, definitionName);
         if (found.isEmpty()) return Optional.empty();
         Located at = found.get();
         NodeTuple tuple = at.tuple();
         Node valueNode = tuple.getValueNode();
         String indent = at.indent();
         String eol = at.eol();
         String slice = source.text.substring(at.start(), at.end());
         StringBuilder body = new StringBuilder();
         int cursor = 0;
         while (cursor < slice.length()) {
            int lineEnd = cursor;
            while (lineEnd < slice.length() && slice.charAt(lineEnd) != '\n' && slice.charAt(lineEnd) != '\r') lineEnd++;
            String line = slice.substring(cursor, lineEnd);
            int strip = 0;
            while (strip < indent.length() && strip < line.length() && line.charAt(strip) == ' ') strip++;
            String rest = line.substring(strip);
            body.append(rest.isEmpty() ? "" : "  " + rest).append(eol);
            if (lineEnd < slice.length() && slice.charAt(lineEnd) == '\r' && lineEnd + 1 < slice.length() && slice.charAt(lineEnd + 1) == '\n') lineEnd++;
            cursor = lineEnd + 1;
         }

         String candidate = wrapperKey + ":" + eol + body;
         Optional<Node> reparsed = compose(candidate);
         if (reparsed.isEmpty() || !(reparsed.get() instanceof MappingNode candidateRoot)) return Optional.empty();
         MappingNode candidateDefinitions = (MappingNode) mappingValue(candidateRoot, wrapperKey);
         if (candidateDefinitions == null || candidateDefinitions.getValue().size() != 1) return Optional.empty();
         NodeTuple candidateTuple = candidateDefinitions.getValue().get(0);
         if (!sameTree(tuple.getKeyNode(), candidateTuple.getKeyNode(), 0) || !sameTree(valueNode, candidateTuple.getValueNode(), 0)) return Optional.empty();
         return Optional.of(body.toString());
      } catch (RuntimeException | LinkageError ignored) {
         return Optional.empty();
      }
   }

   // ---- M15b: layout, duplicate keys and in-place replacement ------------------------------------------

   /**
    * The definition names of a source, per wrapper: {@code "commands"} / {@code "triggers"} for a wrapped file and
    * {@code ""} for the names at the root, in file order and <b>including duplicates</b> (the loader would silently keep
    * one). Values that are not mappings are listed too, so the importer can report them. Empty when the source does not
    * parse or its root is not a mapping.
    */
   public static Optional<java.util.Map<String, List<String>>> definitionLayout(String source) {
      if (source == null || source.isBlank()) return Optional.empty();
      try {
         Optional<Node> root = compose(source);
         if (root.isEmpty() || !(root.get() instanceof MappingNode rootMap)) return Optional.empty();
         java.util.Map<String, List<String>> layout = new java.util.LinkedHashMap<>();
         for (NodeTuple tuple : rootMap.getValue()) {
            if (!(tuple.getKeyNode() instanceof ScalarNode key)) return Optional.empty();
            String name = key.getValue();
            boolean wrapper = (name.equals("commands") || name.equals("triggers")) && tuple.getValueNode() instanceof MappingNode;
            if (wrapper) {
               List<String> names = layout.computeIfAbsent(name, ignored -> new ArrayList<>());
               for (NodeTuple inner : ((MappingNode) tuple.getValueNode()).getValue()) {
                  if (!(inner.getKeyNode() instanceof ScalarNode innerKey)) return Optional.empty();
                  names.add(innerKey.getValue());
               }
            } else {
               layout.computeIfAbsent("", ignored -> new ArrayList<>()).add(name);
            }
         }
         return Optional.of(layout);
      } catch (RuntimeException | LinkageError ignored) {
         return Optional.empty();
      }
   }

   /**
    * Gives a definition body (the shape {@link #extractDefinition} returns) a new key, leaving everything else byte for
    * byte as it was, and proves that only the key changed. The new name must be a plain name (letters, digits, '_' or '-').
    */
   public static Optional<String> renameKey(String body, String wrapperKey, String oldName, String newName) {
      if (body == null || wrapperKey == null || oldName == null || newName == null || !newName.matches("[A-Za-z0-9_-]{1,64}")) return Optional.empty();
      try {
         String prefix = wrapperKey + ":\n";
         String candidate = prefix + body.replace("\r\n", "\n");
         Optional<Node> root = compose(candidate);
         if (root.isEmpty() || !(root.get() instanceof MappingNode rootMap)) return Optional.empty();
         MappingNode definitions = (MappingNode) mappingValue(rootMap, wrapperKey);
         if (definitions == null || definitions.getValue().size() != 1) return Optional.empty();
         NodeTuple tuple = definitions.getValue().get(0);
         if (!(tuple.getKeyNode() instanceof ScalarNode key) || !key.getValue().equals(oldName)) return Optional.empty();
         int start = charOffset(candidate, key.getStartMark().map(mark -> mark.getIndex()).orElse(-1));
         int end = charOffset(candidate, key.getEndMark().map(mark -> mark.getIndex()).orElse(-1));
         if (start < prefix.length() || end <= start || end > candidate.length()) return Optional.empty();
         String renamed = candidate.substring(0, start) + newName + candidate.substring(end);

         Optional<Node> after = compose(renamed);
         if (after.isEmpty() || !(after.get() instanceof MappingNode afterRoot)) return Optional.empty();
         MappingNode afterDefinitions = (MappingNode) mappingValue(afterRoot, wrapperKey);
         if (afterDefinitions == null || afterDefinitions.getValue().size() != 1) return Optional.empty();
         NodeTuple afterTuple = afterDefinitions.getValue().get(0);
         if (!(afterTuple.getKeyNode() instanceof ScalarNode afterKey) || !afterKey.getValue().equals(newName)) return Optional.empty();
         if (!sameTree(tuple.getValueNode(), afterTuple.getValueNode(), 0)) return Optional.empty();
         return Optional.of(renamed.substring(prefix.length()));
      } catch (RuntimeException | LinkageError ignored) {
         return Optional.empty();
      }
   }

   /** Whether the definition's value is a mapping (a definition) rather than a scalar or a list. */
   public static boolean isDefinitionMapping(Source source, String wrapperKey, String name) {
      try {
         Optional<Node> root = source.root();
         if (root.isEmpty() || !(root.get() instanceof MappingNode rootMap)) return false;
         MappingNode definitions = definitionsMapping(rootMap, wrapperKey, name);
         return definitions != null && mappingValue(definitions, name) instanceof MappingNode;
      } catch (RuntimeException | LinkageError ignored) {
         return false;
      }
   }

   private record Located(int start, int end, String indent, String eol, MappingNode rootMap, MappingNode definitions, NodeTuple tuple) {
   }

   /** The text range of one definition (its leading comment block included), shared by extraction and replacement. */
   private static Optional<Located> locate(Source from, String wrapperKey, String name) {
      String source = from.text;
      Optional<Node> root = from.root();
      if (root.isEmpty() || !(root.get() instanceof MappingNode rootMap)) return Optional.empty();
      MappingNode definitions = definitionsMapping(rootMap, wrapperKey, name);
      if (definitions == null) return Optional.empty();
      int index = tupleIndex(definitions, name);
      if (index < 0) return Optional.empty();
      NodeTuple tuple = definitions.getValue().get(index);
      Node valueNode = tuple.getValueNode();
      if (!(valueNode instanceof MappingNode) || hasAnchor(valueNode, new java.util.IdentityHashMap<>(), 0)) return Optional.empty();
      int keyStart = from.charOffset(tuple.getKeyNode().getStartMark().map(mark -> mark.getIndex()).orElse(-1));
      int keyLine = lineStart(source, keyStart);
      if (keyStart < 0 || keyLine < 0) return Optional.empty();
      String indent = source.substring(keyLine, keyStart);
      if (!indent.matches(" *")) return Optional.empty();
      int contentEnd = contentEnd(from, valueNode);
      if (contentEnd < keyStart || contentEnd > source.length()) return Optional.empty();
      int end = withNotes(source, contentEnd, indent.length());
      int start = keyLine;
      while (start > 0) {
         int previousEnd = start;
         int previousStart = lineStart(source, previousEnd - (source.charAt(previousEnd - 1) == '\n' && previousEnd > 1 && source.charAt(previousEnd - 2) == '\r' ? 2 : 1));
         if (previousStart < 0) break;
         if (!source.substring(previousStart, previousEnd).trim().startsWith("#")) break;
         start = previousStart;
      }
      return Optional.of(new Located(start, end, indent, lineEnding(source), rootMap, definitions, tuple));
   }

   /**
    * Swaps one definition's text for {@code incomingBody} (the shape {@link #extractDefinition} returns: the key at two
    * spaces) and proves the result: it must parse, every <em>other</em> definition and every other top-level entry must
    * keep an identical node tree, and the replaced definition must equal the incoming tree. Anything else refuses.
    */
   public static Optional<String> replaceDefinition(String source, String wrapperKey, String name, String incomingBody) {
      if (name == null || incomingBody == null) return Optional.empty();
      return replaceDefinitions(source, wrapperKey, java.util.Map.of(name, incomingBody));
   }

   /** As {@link #replaceDefinition}, for several definitions of the text at once: all of them, or nothing. */
   public static Optional<String> replaceDefinitions(String source, String wrapperKey, java.util.Map<String, String> incomingBodies) {
      if (source == null || wrapperKey == null || incomingBodies.isEmpty() || incomingBodies.values().stream().anyMatch(String::isBlank)) return Optional.empty();
      try {
         Source from = new Source(source);
         java.util.Map<String, Located> places = new java.util.HashMap<>();
         MappingNode definitions = null;
         for (String name : incomingBodies.keySet()) {
            Optional<Located> found = locate(from, wrapperKey, name);
            // The tree is read once, so "the definitions mapping" can be recognised by identity.
            if (found.isEmpty() || definitions != null && definitions != found.get().definitions()) return Optional.empty();
            definitions = found.get().definitions();
            places.put(name, found.get());
         }

         List<String> lastFirst = new ArrayList<>(places.keySet());
         lastFirst.sort(Comparator.comparingInt((String name) -> places.get(name).start()).reversed());
         List<String> pieces = new ArrayList<>();
         int until = source.length();
         for (String name : lastFirst) {
            Located at = places.get(name);
            if (at.end() > until) return Optional.empty();
            pieces.add(source.substring(at.end(), until));
            pieces.add(placed(incomingBodies.get(name), at));
            until = at.start();
         }
         pieces.add(source.substring(0, until));
         java.util.Collections.reverse(pieces);
         String patched = String.join("", pieces);

         Optional<Node> after = compose(patched);
         if (after.isEmpty() || !(after.get() instanceof MappingNode afterRoot)) return Optional.empty();
         MappingNode afterDefinitions = definitionsMapping(afterRoot, wrapperKey, lastFirst.get(0));
         if (afterDefinitions == null || afterDefinitions.getValue().size() != definitions.getValue().size()) return Optional.empty();
         java.util.Map<String, Node> now = values(afterDefinitions);
         for (java.util.Map.Entry<String, String> incoming : incomingBodies.entrySet()) {
            Optional<Node> read = compose(wrapperKey + ":" + places.get(incoming.getKey()).eol() + incoming.getValue());
            if (read.isEmpty() || !(read.get() instanceof MappingNode incomingRoot)) return Optional.empty();
            MappingNode incomingDefinitions = (MappingNode) mappingValue(incomingRoot, wrapperKey);
            if (incomingDefinitions == null || incomingDefinitions.getValue().size() != 1) return Optional.empty();
            Node replaced = now.get(incoming.getKey());
            if (replaced == null || !sameTree(replaced, incomingDefinitions.getValue().get(0).getValueNode(), 0)) return Optional.empty();
         }
         for (NodeTuple tuple : definitions.getValue()) {
            if (!(tuple.getKeyNode() instanceof ScalarNode key) || incomingBodies.containsKey(key.getValue())) continue;
            Node counterpart = now.get(key.getValue());
            if (counterpart == null || !sameTree(tuple.getValueNode(), counterpart, 0)) return Optional.empty();
         }
         // Everything outside the definitions mapping must be untouched as well.
         MappingNode beforeRoot = places.get(lastFirst.get(0)).rootMap();
         if (beforeRoot.getValue().size() != afterRoot.getValue().size()) return Optional.empty();
         if (definitions != beforeRoot) {
            for (NodeTuple tuple : beforeRoot.getValue()) {
               if (tuple.getValueNode() == definitions) continue;
               if (!(tuple.getKeyNode() instanceof ScalarNode key)) return Optional.empty();
               Node counterpart = mappingValue(afterRoot, key.getValue());
               if (counterpart == null || !sameTree(tuple.getValueNode(), counterpart, 0)) return Optional.empty();
            }
         }
         return Optional.of(patched);
      } catch (RuntimeException | LinkageError ignored) {
         return Optional.empty();
      }
   }

   /** The values of a mapping by their keys; of a key that stands twice, the first, as {@link #mappingValue} finds it. */
   private static java.util.Map<String, Node> values(MappingNode mapping) {
      java.util.Map<String, Node> out = new java.util.HashMap<>();
      for (NodeTuple tuple : mapping.getValue()) {
         if (tuple.getKeyNode() instanceof ScalarNode key) out.putIfAbsent(key.getValue(), tuple.getValueNode());
      }
      return out;
   }

   /** A definition's text (its key at two spaces) as it stands at the place of the one it replaces. */
   private static String placed(String body, Located at) {
      StringBuilder block = new StringBuilder();
      int cursor = 0;
      while (cursor < body.length()) {
         int lineEnd = cursor;
         while (lineEnd < body.length() && body.charAt(lineEnd) != '\n' && body.charAt(lineEnd) != '\r') lineEnd++;
         String line = body.substring(cursor, lineEnd);
         int strip = 0;
         while (strip < 2 && strip < line.length() && line.charAt(strip) == ' ') strip++;
         String rest = line.substring(strip);
         block.append(rest.isEmpty() ? "" : at.indent() + rest).append(at.eol());
         if (lineEnd < body.length() && body.charAt(lineEnd) == '\r' && lineEnd + 1 < body.length() && body.charAt(lineEnd + 1) == '\n') lineEnd++;
         cursor = lineEnd + 1;
      }
      return block.toString();
   }

   /**
    * M40d: the text of a changed file in which only the definitions that differ are written anew; everything else stays
    * byte for byte as it is in {@code originalSource}. For a change of structure (a field added, an action moved) that
    * {@link #preserveScalarEdits} cannot place. Empty when a definition was added, removed or renamed, or when the result is
    * not provably the draft: the caller then uses the normal serializer.
    */
   public static Optional<String> preserveDefinitions(String originalSource, String serializedDraft, String wrapperKey) {
      if (originalSource == null || serializedDraft == null || originalSource.isBlank()) return Optional.empty();
      try {
         Optional<Node> before = compose(originalSource);
         Optional<Node> after = compose(serializedDraft);
         if (before.isEmpty() || after.isEmpty() || !(before.get() instanceof MappingNode beforeRoot) || !(after.get() instanceof MappingNode afterRoot)) return Optional.empty();
         MappingNode old = mappingValue(beforeRoot, wrapperKey) instanceof MappingNode wrapped ? wrapped : beforeRoot;
         MappingNode now = mappingValue(afterRoot, wrapperKey) instanceof MappingNode wrapped ? wrapped : afterRoot;
         if (old.getValue().size() != now.getValue().size()) return Optional.empty();
         String text = originalSource;
         for (int i = 0; i < old.getValue().size(); i++) {
            if (!(old.getValue().get(i).getKeyNode() instanceof ScalarNode was) || !(now.getValue().get(i).getKeyNode() instanceof ScalarNode is) || !sameScalar(was, is)) return Optional.empty();
            if (sameTree(old.getValue().get(i).getValueNode(), now.getValue().get(i).getValueNode(), 0)) continue;
            String name = is.getValue();
            Optional<String> body = extractDefinition(serializedDraft, wrapperKey, name);
            String current = text;
            Optional<String> next = body.flatMap(value -> replaceDefinition(current, wrapperKey, name, value));
            if (next.isEmpty()) return Optional.empty();
            text = next.get();
         }
         Optional<Node> result = compose(text);
         return result.isPresent() && sameTree(result.get(), after.get(), 0) ? Optional.of(text) : Optional.empty();
      } catch (RuntimeException | LinkageError ignored) {
         return Optional.empty();
      }
   }

   /** The offset after the last line of a node's own text. */
   private static int contentEnd(Source from, Node node) {
      String source = from.text;
      int end = from.charOffset(lastContentEndIndex(node));
      if (end < 0) return -1;
      // the end of a text block ("message: |") is marked at the start of what follows it, or within that line's indentation
      int start = lineStart(source, end);
      if (start > 0 && start <= end && source.substring(start, end).isBlank()) {
         int at = start;
         while (at > 0) { // blank lines at its end belong to the space between two definitions
            int previous = lineStart(source, at - (source.charAt(at - 1) == '\n' && at > 1 && source.charAt(at - 2) == '\r' ? 2 : 1));
            if (!source.substring(previous, at).isBlank()) break;
            at = previous;
         }
         return at;
      }
      return afterLineBreak(source, end);
   }

   /** Counts from 1: the last line of a node's own text. */
   static int lastLine(String source, Node node) {
      int end = contentEnd(new Source(source), node);
      return (int) source.substring(0, Math.max(0, end)).stripTrailing().chars().filter(sign -> sign == '\n').count() + 1;
   }

   /** Comments under a definition belong to it when they are indented deeper than its key. */
   private static int withNotes(String source, int contentEnd, int keyIndent) {
      int end = contentEnd;
      int at = contentEnd;
      while (at < source.length()) {
         int next = afterLineBreak(source, at);
         String line = source.substring(at, next);
         String text = line.stripLeading();
         if (!text.isEmpty()) {
            if (!text.startsWith("#") || line.length() - text.length() <= keyIndent) break;
            end = next;
         }
         at = next;
      }
      return end;
   }

   private static boolean hasAnchor(Node node, java.util.IdentityHashMap<Node, Boolean> seen, int depth) {
      if (depth > MAX_DEPTH || seen.put(node, Boolean.TRUE) != null) return true;
      if (node.getAnchor().isPresent()) return true;
      if (node instanceof MappingNode mapping) {
         for (NodeTuple tuple : mapping.getValue()) {
            if (hasAnchor(tuple.getKeyNode(), seen, depth + 1) || hasAnchor(tuple.getValueNode(), seen, depth + 1)) return true;
         }
      } else if (node instanceof SequenceNode sequence) {
         for (Node item : sequence.getValue()) {
            if (hasAnchor(item, seen, depth + 1)) return true;
         }
      }
      return false;
   }

   private static int lastContentEndIndex(Node node) {
      // what is written in brackets ends at its bracket, not at its last entry
      if (node instanceof CollectionNode<?> collection && collection.getFlowStyle() == FlowStyle.FLOW) {
         return node.getEndMark().map(mark -> mark.getIndex()).orElse(-1);
      }
      if (node instanceof MappingNode mapping && !mapping.getValue().isEmpty()) {
         return lastContentEndIndex(mapping.getValue().get(mapping.getValue().size() - 1).getValueNode());
      }
      if (node instanceof SequenceNode sequence && !sequence.getValue().isEmpty()) {
         return lastContentEndIndex(sequence.getValue().get(sequence.getValue().size() - 1));
      }
      return node.getEndMark().map(mark -> mark.getIndex()).orElse(-1);
   }

   private static MappingNode definitionsMapping(MappingNode root, String wrapperKey, String definitionName) {
      if (root == null) return null;
      Node direct = mappingValue(root, definitionName);
      Node wrapped = mappingValue(root, wrapperKey);
      if (wrapped instanceof MappingNode wrapperMap && mappingValue(wrapperMap, definitionName) != null) {
         return wrapperMap;
      }
      if (direct != null) return root;
      return wrapped instanceof MappingNode wrapperMap ? wrapperMap : null;
   }

   private static Node mappingValue(MappingNode mapping, String key) {
      if (mapping == null || key == null) return null;
      for (NodeTuple tuple : mapping.getValue()) {
         Node node = tuple.getKeyNode();
         if (node instanceof ScalarNode scalar && key.equals(scalar.getValue())) {
            return tuple.getValueNode();
         }
      }
      return null;
   }

   private static int tupleIndex(MappingNode mapping, String key) {
      if (mapping == null || key == null) return -1;
      for (int i = 0; i < mapping.getValue().size(); i++) {
         Node node = mapping.getValue().get(i).getKeyNode();
         if (node instanceof ScalarNode scalar && key.equals(scalar.getValue())) return i;
      }
      return -1;
   }

   private static int lineStart(String text, int offset) {
      if (offset < 0 || offset > text.length()) return -1;
      int start = offset;
      while (start > 0 && text.charAt(start - 1) != '\n' && text.charAt(start - 1) != '\r') start--;
      return start;
   }

   private static int afterLineBreak(String text, int offset) {
      int end = Math.max(0, Math.min(offset, text.length()));
      while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') end++;
      if (end == text.length()) return end;
      if (text.charAt(end) == '\r' && end + 1 < text.length() && text.charAt(end + 1) == '\n') return end + 2;
      return end + 1;
   }

   private static boolean endsWithLineBreak(String text) {
      return !text.isEmpty() && (text.charAt(text.length() - 1) == '\n' || text.charAt(text.length() - 1) == '\r');
   }

   private static String lineEnding(String text) {
      if (text.contains("\r\n")) return "\r\n";
      if (text.indexOf('\r') >= 0) return "\r";
      return "\n";
   }

   private static boolean collectScalarReplacements(
      Node original,
      Node draft,
      String originalText,
      String draftText,
      List<Replacement> replacements,
      int depth
   ) {
      if (depth > MAX_DEPTH) {
         return false;
      }

      if (original instanceof ScalarNode before && draft instanceof ScalarNode after) {
         if (sameScalar(before, after)) {
            return true;
         }

         if (!isSingleLineScalar(before) || !isSingleLineScalar(after)) {
            return false;
         }

         int start = charOffset(originalText, before.getStartMark().map(mark -> mark.getIndex()).orElse(-1));
         int end = charOffset(originalText, before.getEndMark().map(mark -> mark.getIndex()).orElse(-1));
         int replacementStart = charOffset(draftText, after.getStartMark().map(mark -> mark.getIndex()).orElse(-1));
         int replacementEnd = charOffset(draftText, after.getEndMark().map(mark -> mark.getIndex()).orElse(-1));
         if (start < 0 || end <= start || end > originalText.length()
            || replacementStart < 0 || replacementEnd <= replacementStart || replacementEnd > draftText.length()) {
            return false;
         }

         String token = draftText.substring(replacementStart, replacementEnd);
         if (token.indexOf('\n') >= 0 || token.indexOf('\r') >= 0) {
            return false;
         }

         replacements.add(new Replacement(start, end, token));
         return true;
      }

      if (original instanceof MappingNode before && draft instanceof MappingNode after) {
         if (!Objects.equals(before.getTag(), after.getTag())) {
            return false;
         }

         List<NodeTuple> oldTuples = before.getValue();
         List<NodeTuple> newTuples = after.getValue();
         if (oldTuples.size() != newTuples.size()) {
            return false;
         }

         for (int i = 0; i < oldTuples.size(); i++) {
            NodeTuple oldTuple = oldTuples.get(i);
            NodeTuple newTuple = newTuples.get(i);
            if (!sameTree(oldTuple.getKeyNode(), newTuple.getKeyNode(), depth + 1)
               || !collectScalarReplacements(
                  oldTuple.getValueNode(), newTuple.getValueNode(), originalText, draftText, replacements, depth + 1
               )) {
               return false;
            }
         }

         return true;
      }

      if (original instanceof SequenceNode before && draft instanceof SequenceNode after) {
         if (!Objects.equals(before.getTag(), after.getTag())) {
            return false;
         }

         List<Node> oldNodes = before.getValue();
         List<Node> newNodes = after.getValue();
         if (oldNodes.size() != newNodes.size()) {
            return false;
         }

         for (int i = 0; i < oldNodes.size(); i++) {
            if (!collectScalarReplacements(
               oldNodes.get(i), newNodes.get(i), originalText, draftText, replacements, depth + 1
            )) {
               return false;
            }
         }

         return true;
      }

      return false;
   }

   private static boolean isSingleLineScalar(ScalarNode node) {
      ScalarStyle style = node.getScalarStyle();
      return style == ScalarStyle.PLAIN || style == ScalarStyle.SINGLE_QUOTED || style == ScalarStyle.DOUBLE_QUOTED;
   }

   private static boolean sameScalar(ScalarNode first, ScalarNode second) {
      return Objects.equals(first.getTag(), second.getTag()) && Objects.equals(first.getValue(), second.getValue());
   }

   private static boolean sameTree(Node first, Node second, int depth) {
      if (depth > MAX_DEPTH || first.getClass() != second.getClass()
         || !Objects.equals(first.getTag(), second.getTag())) {
         return false;
      }

      if (first instanceof ScalarNode a && second instanceof ScalarNode b) {
         return sameScalar(a, b);
      }

      if (first instanceof MappingNode a && second instanceof MappingNode b) {
         List<NodeTuple> left = a.getValue();
         List<NodeTuple> right = b.getValue();
         if (left.size() != right.size()) {
            return false;
         }

         for (int i = 0; i < left.size(); i++) {
            if (!sameTree(left.get(i).getKeyNode(), right.get(i).getKeyNode(), depth + 1)
               || !sameTree(left.get(i).getValueNode(), right.get(i).getValueNode(), depth + 1)) {
               return false;
            }
         }

         return true;
      }

      if (first instanceof SequenceNode a && second instanceof SequenceNode b) {
         List<Node> left = a.getValue();
         List<Node> right = b.getValue();
         if (left.size() != right.size()) {
            return false;
         }

         for (int i = 0; i < left.size(); i++) {
            if (!sameTree(left.get(i), right.get(i), depth + 1)) {
               return false;
            }
         }

         return true;
      }

      return false;
   }

   /**
    * SnakeYAML Engine marks are indexed by Unicode code point. Convert to Java's UTF-16 String offset; the final
    * parse-and-compare check still rejects any unexpected indexing or token-boundary mismatch.
    */
   private static int charOffset(String text, int codePointIndex) {
      if (codePointIndex < 0 || codePointIndex > text.codePointCount(0, text.length())) {
         return -1;
      }

      return text.offsetByCodePoints(0, codePointIndex);
   }

   private record Replacement(int start, int end, String token) {
   }
}
