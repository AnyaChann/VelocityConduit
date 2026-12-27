package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Text;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.LoadSettings;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.api.lowlevel.Compose;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.common.FlowStyle;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.exceptions.Mark;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.MappingNode;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.Node;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.NodeTuple;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.ScalarNode;
import dev.dejvokep.boostedyaml.libs.org.snakeyaml.engine.v2.nodes.SequenceNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * M40d: one definition as a person typed it as YAML in Weditor, under its {@code commands:} or {@code triggers:}. It is read
 * strictly: what cannot be put back into the file exactly as typed is refused with the line it is on, never repaired or left
 * out in silence. Whether its values make sense is not asked here: the draft's own validation says that, as for a form.
 */
final class TypedSource {
   static final int MAX_CHARS = FileSize.MAX_BYTES;
   private static final int MAX_DEPTH = 64;

   /** Why the text was not taken. {@code line} counts from 1; 0 when the problem is not on one line. */
   static final class Refused extends EditorBrowser.EditorOperationException {
      private final int line;

      Refused(int line, Text text) {
         super(text);
         this.line = line;
      }

      int line() {
         return this.line;
      }
   }

   private TypedSource() {
   }

   /**
    * The definition's lines in the shape {@link YamlSourcePatcher#replaceDefinition} takes: its key at two spaces, every
    * comment with it. Comments that stood apart from it are moved to it, so that the next look at the tab shows them again.
    */
   static String body(DraftTarget.Kind kind, String name, String typed) {
      String wrapper = kind.directory();
      String text = typed == null ? "" : typed.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
      if (text.length() > MAX_CHARS) throw new Refused(0, Text.of("diag.yamlEdit.tooLong", "limit", FileSize.MAX_MB));
      if (ImportArchive.longRun(text)) throw new Refused(0, Text.of("diag.import.longRun", "file", name, "limit", ImportArchive.MAX_RUN / 1024));
      List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
      Node root = compose(text, lines);
      if (!(root instanceof MappingNode top) || top.getValue().isEmpty() || !wrapper.equals(key(top.getValue().get(0)))) {
         throw new Refused(root == null ? 1 : line(root), Text.of("diag.yamlEdit.firstLine", "wrapper", wrapper, "name", name));
      }
      if (top.getValue().size() > 1) {
         throw new Refused(line(top.getValue().get(1).getKeyNode()), Text.of("diag.yamlEdit.onlyThis", "name", name, "wrapper", wrapper));
      }

      Node wrapperKey = top.getValue().get(0).getKeyNode();
      int wrapperLine = line(wrapperKey);
      if (!(top.getValue().get(0).getValueNode() instanceof MappingNode definitions) || definitions.getValue().isEmpty()
         || definitions.getFlowStyle() == FlowStyle.FLOW || !lines.get(wrapperLine - 1).stripTrailing().equals(wrapper + ":")) {
         throw new Refused(wrapperLine, Text.of("diag.yamlEdit.firstLine", "wrapper", wrapper, "name", name));
      }

      NodeTuple definition = definitions.getValue().get(0);
      if (!name.equals(key(definition))) {
         throw new Refused(line(definition.getKeyNode()), Text.of("diag.yamlEdit.sameName", "name", name));
      }
      if (definitions.getValue().size() > 1) {
         throw new Refused(line(definitions.getValue().get(1).getKeyNode()), Text.of("diag.yamlEdit.onlyThis", "name", name, "wrapper", wrapper));
      }
      if (!(definition.getValueNode() instanceof MappingNode fields) || fields.getValue().isEmpty()) {
         throw new Refused(line(definition.getKeyNode()), Text.of("diag.yamlEdit.noFields", "name", name));
      }
      plain(definition.getKeyNode(), 0);
      plain(fields, 0);

      int keyLine = line(definition.getKeyNode());
      int indent = definition.getKeyNode().getStartMark().map(Mark::getColumn).orElse(2);
      int lastLine = YamlSourcePatcher.lastLine(text, fields);
      List<String> out = new ArrayList<>();
      for (int at = 1; at < keyLine; at++) {
         String line = lines.get(at - 1).trim();
         if (at == wrapperLine || line.isEmpty()) continue;
         if (!line.startsWith("#")) throw new Refused(at, Text.of("diag.yamlEdit.firstLine", "wrapper", wrapper, "name", name));
         out.add("  " + line);
      }
      for (int at = keyLine; at <= lastLine; at++) {
         out.add(moved(lines.get(at - 1), indent));
      }
      List<String> after = new ArrayList<>();
      for (int at = lastLine + 1; at <= lines.size(); at++) {
         String line = lines.get(at - 1).trim();
         if (line.isEmpty()) {
            after.add("");
            continue;
         }
         if (!line.startsWith("#")) throw new Refused(at, Text.of("diag.yamlEdit.onlyThis", "name", name, "wrapper", wrapper));
         String kept = moved(lines.get(at - 1), indent);
         after.add(kept.length() - kept.stripLeading().length() > 2 ? kept : "    " + line);
      }
      while (!after.isEmpty() && after.get(after.size() - 1).isEmpty()) after.remove(after.size() - 1);
      out.addAll(after);
      return String.join("\n", out) + "\n";
   }

   /** The line of one of the definition's own keys in what {@link #body} accepted; 0 when it is not there. */
   static int lineOf(String typed, String key) {
      Node root = new Compose(LoadSettings.builder().build()).composeString(typed.replace("\uFEFF", "")).orElse(null);
      if (!(root instanceof MappingNode top) || !(top.getValue().get(0).getValueNode() instanceof MappingNode definitions)
         || !(definitions.getValue().get(0).getValueNode() instanceof MappingNode fields)) return 0;
      return fields.getValue().stream().filter(field -> key.equals(key(field))).findFirst().map(field -> line(field.getKeyNode())).orElse(0);
   }

   /** A line with the definition's key at two spaces instead of {@code indent}. */
   private static String moved(String line, int indent) {
      int strip = 0;
      while (strip < indent && strip < line.length() && line.charAt(strip) == ' ') strip++;
      String rest = line.substring(strip);
      return rest.isEmpty() ? "" : "  " + rest;
   }

   private static Node compose(String text, List<String> lines) {
      try {
         Optional<Node> root = new Compose(LoadSettings.builder().build()).composeString(text);
         return root.orElse(null);
      } catch (MarkedYamlEngineException e) {
         int at = e.getProblemMark().map(mark -> mark.getLine() + 1).orElse(0);
         throw new Refused(Math.min(at, lines.size()), why(e, lines, at));
      } catch (RuntimeException | StackOverflowError e) {
         throw new Refused(0, Text.of("diag.yamlEdit.unreadable", "detail", ""));
      }
   }

   /** The parser's own words are for programmers: the usual slips are said plainly. */
   private static Text why(MarkedYamlEngineException e, List<String> lines, int at) {
      String problem = e.getProblem() == null ? "" : e.getProblem();
      String line = at >= 1 && at <= lines.size() ? lines.get(at - 1) : "";
      if (line.substring(0, line.length() - line.stripLeading().length()).indexOf('\t') >= 0) return Text.of("diag.yamlEdit.tab");
      if (problem.contains("mapping values are not allowed")) return Text.of("diag.yamlEdit.colon");
      if (problem.contains("end of stream") || problem.contains("document separator") && e.getContext() != null && e.getContext().contains("quoted")) {
         return Text.of("diag.yamlEdit.quote");
      }
      if (problem.contains("expected <block end>") || problem.contains("could not find expected ':'") || problem.contains("bad indentation")) {
         return Text.of("diag.yamlEdit.indent");
      }
      if (problem.contains("cannot start any token")) return Text.of("diag.yamlEdit.sign");
      return Text.of("diag.yamlEdit.unreadable", "detail", problem);
   }

   /** Refuses what the plugin would read otherwise than it looks: a key written twice, and anchors with their aliases. */
   private static void plain(Node node, int depth) {
      if (depth > MAX_DEPTH) throw new Refused(line(node), Text.of("diag.yamlEdit.tooDeep"));
      if (node.getAnchor().isPresent()) throw new Refused(line(node), Text.of("diag.yamlEdit.anchor"));
      if (node instanceof MappingNode mapping) {
         Set<String> seen = new HashSet<>();
         for (NodeTuple tuple : mapping.getValue()) {
            String key = key(tuple);
            if (key == null) throw new Refused(line(tuple.getKeyNode()), Text.of("diag.yamlEdit.unreadable", "detail", ""));
            if (!seen.add(key)) throw new Refused(line(tuple.getKeyNode()), Text.of("diag.yamlEdit.twice", "key", key));
            plain(tuple.getKeyNode(), depth + 1);
            plain(tuple.getValueNode(), depth + 1);
         }
      } else if (node instanceof SequenceNode sequence) {
         for (Node item : sequence.getValue()) plain(item, depth + 1);
      }
   }

   private static String key(NodeTuple tuple) {
      return tuple.getKeyNode() instanceof ScalarNode scalar ? scalar.getValue() : null;
   }

   private static int line(Node node) {
      return node.getStartMark().map(mark -> mark.getLine() + 1).orElse(0);
   }
}
