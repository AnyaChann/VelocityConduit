package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The reusable, recursive condition model behind the M8d trigger editor: a flat list of leaf conditions combined with
 * the {@code all} / {@code any} / {@code xor} / {@code not} groups, nested up to the parser's own depth limit.
 *
 * <p>This is a pure data model with a YAML round-trip. It adds no validation rules of its own: the editor builds a
 * tree, serialises it back into the draft's {@code conditions}/{@code proxy_conditions} list, and the existing
 * {@code ConditionParser}/{@code ProxyConditionParser} stay the authority. The model exists so the editor can add,
 * remove, reorder and nest conditions without hand-writing YAML or losing the values it did not touch.
 */
public sealed interface ConditionTree permits ConditionTree.Leaf, ConditionTree.Group {
   /** A single condition such as {@code server: lobby} or {@code online_players: {min: 10}}. */
   record Leaf(String type, Object value) implements ConditionTree {
   }

   /**
    * A group of conditions: {@code op} is {@code all}, {@code any}, {@code xor} (exactly one) or {@code not}, in the word of the
    * file ({@link ConditionRegistry#operatorOf}).
    */
   record Group(String op, List<ConditionTree> children) implements ConditionTree {
      public Group {
         children = List.copyOf(children);
      }
   }

   /** The group operators, in the order the editor offers them. */
   List<String> OPS = ConditionRegistry.OPERATORS;

   static ConditionTree leaf(String type, Object value) {
      return new Leaf(type, value);
   }

   static ConditionTree group(String op, List<ConditionTree> children) {
      return new Group(op, children);
   }

   /**
    * Parses a {@code conditions}/{@code proxy_conditions} value into a flat list. The top-level value must be a list
    * (the implicit AND), or a single map (treated as a one-entry list for leniency). Returns {@code null} when the
    * shape is not one the editor can represent, so the caller can leave the field untouched rather than damage it.
    */
   static List<ConditionTree> fromList(Object raw) {
      return fromList(raw, null, null);
   }

   /**
    * Like {@link #fromList(Object)}, but only for a tree the {@code registry} knows in {@code scope}: every leaf must be
    * a registered leaf of the scope and every group a registered operator. Anything else (an unknown condition, a
    * player condition under {@code proxy_conditions}, a malformed node) returns {@code null}, so the editor shows the
    * value as unsupported and never serialises a partial tree over it.
    */
   static List<ConditionTree> fromList(Object raw, ConditionRegistry registry, ConditionRegistry.Scope scope) {
      if (raw == null) {
         return null;
      }

      List<?> entries;
      if (raw instanceof List<?> list) {
         entries = list;
      } else if (raw instanceof Map<?, ?>) {
         entries = List.of(raw);
      } else {
         return null;
      }

      List<ConditionTree> nodes = new ArrayList<>();
      for (Object entry : entries) {
         ConditionTree node = fromMap(entry, registry, scope);
         if (node == null) {
            return null;
         }

         nodes.add(node);
      }

      return nodes;
   }

   private static ConditionTree fromMap(Object raw, ConditionRegistry registry, ConditionRegistry.Scope scope) {
      if (!(raw instanceof Map<?, ?> map) || map.size() != 1) {
         return null;
      }

      Map.Entry<?, ?> only = map.entrySet().iterator().next();
      String key = normalise(String.valueOf(only.getKey()));
      Object value = only.getValue();
      boolean group = registry == null ? OPS.contains(ConditionRegistry.operatorOf(key)) : registry.isGroup(key);
      if (group) {
         List<ConditionTree> children = fromGroupValue(value, registry, scope);
         return children == null ? null : new Group(key, children);
      }

      if (registry != null && registry.find(scope, key) == null) {
         return null;
      }

      return new Leaf(key, value);
   }

   private static List<ConditionTree> fromGroupValue(Object value, ConditionRegistry registry, ConditionRegistry.Scope scope) {
      if (value instanceof List<?> list) {
         List<ConditionTree> children = new ArrayList<>();
         for (Object item : list) {
            ConditionTree child = fromMap(item, registry, scope);
            if (child == null) {
               return null;
            }

            children.add(child);
         }

         return children;
      }

      if (value instanceof Map<?, ?>) {
         ConditionTree child = fromMap(value, registry, scope);
         return child == null ? null : List.of(child);
      }

      return null;
   }

   /** Serialises a flat list back to the list-of-single-key-maps the parser expects; {@code null} for a null tree. */
   static Object toList(List<ConditionTree> nodes) {
      if (nodes == null) {
         return null;
      }

      List<Object> out = new ArrayList<>(nodes.size());
      for (ConditionTree node : nodes) {
         out.add(node.toYaml());
      }

      return out;
   }

   /** This node as the single-key map the parser expects. */
   default Object toYaml() {
      Map<String, Object> map = new LinkedHashMap<>();
      if (this instanceof Leaf leaf) {
         map.put(leaf.type(), leaf.value());
      } else if (this instanceof Group group) {
         List<Object> children = new ArrayList<>(group.children().size());
         for (ConditionTree child : group.children()) {
            children.add(child.toYaml());
         }

         map.put(group.op(), children);
      }

      return map;
   }

   /**
    * The explicit group nesting depth of this node: 1 for a leaf or a group directly at the top level, 2 for a group
    * inside it, and so on. This is the same {@code depth} the parser counts, so comparing it against
    * {@link com.bachcter.velocityconduit.triggers.ConditionParser#MAX_DEPTH} is one level stricter than the parser, because a leaf counts as a level here;
    * the editor limit uses {@link #groupDepth()}, which counts only groups like the parser does.
    */
   default int depth() {
      if (this instanceof Leaf) {
         return 1;
      }

      Group group = (Group)this;
      int deepest = 0;
      for (ConditionTree child : group.children()) {
         deepest = Math.max(deepest, child.depth());
      }

      return 1 + deepest;
   }

   /**
    * How many groups are nested on the deepest path: a leaf is 0 and a group directly at the top level is 1. This is the
    * number the parsers limit (a group nested more than {@code MAX_DEPTH} levels deep is rejected), so the editor
    * refuses exactly the trees the parser would refuse.
    */
   default int groupDepth() {
      if (this instanceof Leaf) {
         return 0;
      }

      int deepest = 0;
      for (ConditionTree child : ((Group)this).children()) {
         deepest = Math.max(deepest, child.groupDepth());
      }

      return 1 + deepest;
   }

   /** The deepest group nesting of a flat list ({@link #groupDepth()}); 0 for an empty list or only leaves. */
   static int groupDepth(List<ConditionTree> nodes) {
      int deepest = 0;
      if (nodes != null) {
         for (ConditionTree node : nodes) {
            deepest = Math.max(deepest, node.groupDepth());
         }
      }

      return deepest;
   }

   /** The deepest group nesting in a flat list (0 for an empty list). */
   static int depth(List<ConditionTree> nodes) {
      int deepest = 0;
      if (nodes != null) {
         for (ConditionTree node : nodes) {
            deepest = Math.max(deepest, node.depth());
         }
      }

      return deepest;
   }

   /**
    * Returns a copy of {@code nodes} with {@code node} appended to the group at {@code path}. An empty path appends to
    * the top-level list; {@code [i, ...]} descends into child {@code i}, which must be a group. Returns {@code null}
    * when the path does not lead to a group.
    */
   static List<ConditionTree> add(List<ConditionTree> nodes, List<Integer> path, ConditionTree node) {
      if (path == null || path.isEmpty()) {
         List<ConditionTree> out = new ArrayList<>(nodes);
         out.add(node);
         return out;
      }

      int index = path.get(0);
      if (index < 0 || index >= nodes.size() || !(nodes.get(index) instanceof Group group)) {
         return null;
      }

      List<ConditionTree> children = add(group.children(), path.subList(1, path.size()), node);
      if (children == null) {
         return null;
      }

      List<ConditionTree> out = new ArrayList<>(nodes);
      out.set(index, new Group(group.op(), children));
      return out;
   }

   /**
    * Returns a copy of {@code nodes} with the node at {@code path} removed. {@code [i, ...]} descends into the group
    * at {@code i}; an empty path cannot remove the whole tree and returns {@code null}.
    */
   static List<ConditionTree> remove(List<ConditionTree> nodes, List<Integer> path) {
      if (path == null || path.isEmpty()) {
         return null;
      }

      int index = path.get(0);
      if (index < 0 || index >= nodes.size()) {
         return null;
      }

      if (path.size() == 1) {
         List<ConditionTree> out = new ArrayList<>(nodes);
         out.remove(index);
         return out;
      }

      if (!(nodes.get(index) instanceof Group group)) {
         return null;
      }

      List<ConditionTree> children = remove(group.children(), path.subList(1, path.size()));
      if (children == null) {
         return null;
      }

      List<ConditionTree> out = new ArrayList<>(nodes);
      out.set(index, new Group(group.op(), children));
      return out;
   }

   /**
    * Returns a copy of {@code nodes} with the node at {@code path} replaced by {@code node}, keeping its position.
    * Returns {@code null} when the path does not lead to a node. A group can be replaced by a leaf or another group;
    * the caller decides whether that is wanted.
    */
   static List<ConditionTree> replace(List<ConditionTree> nodes, List<Integer> path, ConditionTree node) {
      if (path == null || path.isEmpty()) {
         return null;
      }

      int index = path.get(0);
      if (index < 0 || index >= nodes.size()) {
         return null;
      }

      List<ConditionTree> out = new ArrayList<>(nodes);
      if (path.size() == 1) {
         out.set(index, node);
         return out;
      }

      if (!(nodes.get(index) instanceof Group group)) {
         return null;
      }

      List<ConditionTree> children = replace(group.children(), path.subList(1, path.size()), node);
      if (children == null) {
         return null;
      }

      out.set(index, new Group(group.op(), children));
      return out;
   }

   /** The node at {@code path}, or {@code null} when the path does not exist. An empty path is not a node. */
   static ConditionTree get(List<ConditionTree> nodes, List<Integer> path) {
      if (path == null || path.isEmpty()) {
         return null;
      }

      int index = path.get(0);
      if (index < 0 || index >= nodes.size()) {
         return null;
      }

      ConditionTree node = nodes.get(index);
      if (path.size() == 1) {
         return node;
      }

      if (!(node instanceof Group group)) {
         return null;
      }

      return get(group.children(), path.subList(1, path.size()));
   }

   /** Whether {@code path} addresses a group (so a child or group can be added to it). An empty path is the top level. */
   static boolean isGroup(List<ConditionTree> nodes, List<Integer> path) {
      if (path == null || path.isEmpty()) {
         return true;
      }

      return get(nodes, path) instanceof Group;
   }

   /** Parses a dotted path such as {@code 0.1} (or {@code root}) into indices; {@code null} for a malformed path. */
   static List<Integer> parsePath(String text) {
      if (text == null) {
         return null;
      }

      String trimmed = text.trim();
      if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("root")) {
         return List.of();
      }

      List<Integer> path = new ArrayList<>();
      for (String part : trimmed.split("[./]")) {
         if (part.isBlank()) {
            continue;
         }

         try {
            path.add(Integer.parseInt(part.trim()));
         } catch (NumberFormatException e) {
            return null;
         }
      }

      return path;
   }

   /** Renders a path in the same dotted form {@link #parsePath} accepts ({@code root} for the top level). */
   static String formatPath(List<Integer> path) {
      if (path == null || path.isEmpty()) {
         return "root";
      }

      StringBuilder builder = new StringBuilder();
      for (int index : path) {
         if (builder.length() > 0) {
            builder.append('.');
         }

         builder.append(index);
      }

      return builder.toString();
   }

   /** A readable one-line summary for the chat layer, e.g. {@code all[server: lobby, any[first_join: true]]}. */
   default String describe() {
      if (this instanceof Leaf leaf) {
         return leaf.type() + ": " + describeValue(leaf.value());
      }

      Group group = (Group)this;
      List<String> parts = new ArrayList<>(group.children().size());
      for (ConditionTree child : group.children()) {
         parts.add(child.describe());
      }

      return group.op() + "[" + String.join(", ", parts) + "]";
   }

   /** A readable summary of a flat list; {@code (always)} when there are none. */
   static String describe(List<ConditionTree> nodes) {
      if (nodes == null) {
         return "(not set)";
      }

      if (nodes.isEmpty()) {
         return "(always)";
      }

      List<String> parts = new ArrayList<>(nodes.size());
      for (ConditionTree node : nodes) {
         parts.add(node.describe());
      }

      return String.join(" AND ", parts);
   }

   private static String describeValue(Object value) {
      if (value instanceof List<?> list) {
         List<String> parts = new ArrayList<>(list.size());
         for (Object item : list) {
            parts.add(String.valueOf(item));
         }

         return "[" + String.join(", ", parts) + "]";
      }

      if (value instanceof Map<?, ?> map) {
         List<String> parts = new ArrayList<>(map.size());
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            parts.add(entry.getKey() + "=" + entry.getValue());
         }

         return "{" + String.join(", ", parts) + "}";
      }

      return String.valueOf(value);
   }

   private static String normalise(String key) {
      return key.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
   }
}
