package com.bachcter.velocityconduit.configs;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import dev.dejvokep.boostedyaml.settings.updater.UpdaterSettings;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * M27a: brings an owner's {@code config.yaml} up to date with the bundled one after an upgrade
 * (docs/M27_UPGRADES_AND_HARDENING_SCOPE.md). It works on the text, so the owner's values, comments, order and
 * formatting stay exactly as they were:
 * <ul>
 *   <li>migrations newer than the file's {@code config-version} run: a renamed key is given its new name, a removed one
 *       gets a {@code # Not used since …} line above it;</li>
 *   <li>every bundled key the file lacks is copied from the bundled text, with the comment lines just above it and
 *       everything under it, after the owner's copy of the key that precedes it (or at the end of its section), in the
 *       owner's indentation;</li>
 *   <li>{@code config-version} is set to the bundled one.</li>
 * </ul>
 * The result is only offered when it parses, every value the owner had is unchanged and every bundled key is present;
 * otherwise {@link Result#refusal()} says why and the text is left alone. Pure: no file access.
 */
public final class ConfigMigrator {
   public static final String VERSION_KEY = "config-version";

   /** One step from a config version to the next. */
   public sealed interface Migration permits Rename, Removed {
      int version();
   }

   /** {@code from} is now called {@code to} (same section). Applied when the file has {@code from} and not {@code to}. */
   public record Rename(int version, String from, String to) implements Migration {
   }

   /** The plugin no longer reads {@code key}; the owner's line stays, marked. */
   public record Removed(int version, String key, String reason) implements Migration {
   }

   /** Every migration so far, oldest first. */
   public static final List<Migration> MIGRATIONS = List.of(
      new Removed(2, "settings.useLegacyColours", "each message picks MiniMessage, Legacy or plain text by itself")
   );

   /**
    * @param text       the migrated text (the input when nothing changed or the migration was refused)
    * @param added      the keys copied in, outermost only ({@code editor.web.relay}, not its children)
    * @param renamed    {@code from -> to} for each rename applied
    * @param marked     removed keys that were marked
    * @param skipped    bundled keys that could not be added (their section is a plain value in the owner's file)
    * @param refusal    why nothing was changed, or null
    */
   public record Result(String text, boolean changed, int fromVersion, int toVersion, List<String> added, List<String> renamed,
                        List<String> marked, List<String> skipped, String refusal) {
   }

   private ConfigMigrator() {
   }

   public static Result migrate(String current, String bundled) {
      return migrate(current, bundled, MIGRATIONS);
   }

   public static Result migrate(String current, String bundled, List<Migration> migrations) {
      boolean crlf = current.contains("\r\n");
      String original = current.replace("\r\n", "\n");
      List<String> lines = new ArrayList<>(List.of(original.split("\n", -1)));
      List<String> template = List.of(bundled.replace("\r\n", "\n").split("\n", -1));
      Tree bundledTree = Tree.parse(template);
      Tree tree = Tree.parse(lines);

      int targetVersion = intValue(bundledTree.value(VERSION_KEY, template), 1);
      int fromVersion = intValue(tree.value(VERSION_KEY, lines), 1);
      List<String> added = new ArrayList<>();
      List<String> renamed = new ArrayList<>();
      List<String> marked = new ArrayList<>();
      List<String> skipped = new ArrayList<>();
      Map<String, String> moves = new LinkedHashMap<>();

      // 1. migrations newer than the file
      for (Migration migration : migrations) {
         if (migration.version() <= fromVersion || migration.version() > targetVersion) {
            continue;
         }
         if (migration instanceof Rename rename) {
            Node from = tree.get(rename.from());
            if (from == null || tree.get(rename.to()) != null || !from.children.isEmpty()
               || !Objects.equals(parent(rename.from()), parent(rename.to()))) {
               continue;
            }
            String line = lines.get(from.line);
            lines.set(from.line, line.substring(0, from.indent) + last(rename.to()) + line.substring(from.indent + from.rawKey.length()));
            renamed.add(rename.from() + " -> " + rename.to());
            moves.put(rename.from(), rename.to());
            tree = Tree.parse(lines);
         } else if (migration instanceof Removed removed) {
            Node node = tree.get(removed.key());
            String mark = "# Not used since " + VERSION_KEY + " " + removed.version() + ": " + removed.reason();
            if (node == null || (node.commentStart < node.line && lines.get(node.line - 1).trim().equals(mark))) {
               continue;
            }
            lines.add(node.line, " ".repeat(node.indent) + mark);
            marked.add(removed.key());
            tree = Tree.parse(lines);
         }
      }

      // 2. missing keys, in the bundled order, outermost first
      int unit = tree.indentUnit();
      for (Node wanted : bundledTree.preorder()) {
         if (tree.get(wanted.path) != null || hasMissingAncestor(wanted.path, tree)) {
            continue;
         }
         String parentPath = parent(wanted.path);
         Node parent = parentPath == null ? null : tree.get(parentPath);
         if (parent != null && parent.children.isEmpty() && parent.hasInlineValue) {
            skipped.add(wanted.path);
            continue;
         }
         int insertAt;
         boolean before = false;
         Node anchor = null;
         List<Node> siblings = parentPath == null ? bundledTree.roots : bundledTree.get(parentPath).children;
         int index = siblings.indexOf(wanted);
         for (int i = index - 1; i >= 0 && anchor == null; i--) {
            anchor = tree.get(siblings.get(i).path);
         }
         if (anchor != null) {
            insertAt = anchor.end + 1;
         } else {
            for (int i = index + 1; i < siblings.size() && anchor == null; i++) {
               anchor = tree.get(siblings.get(i).path);
            }
            if (anchor != null) {
               // Comments that open the file above its first key are the file's header, not that key's: stay below them.
               insertAt = parent == null && anchor.commentStart == 0 ? anchor.line : anchor.commentStart;
               before = true;
            } else if (parent != null) {
               insertAt = parent.end + 1;
            } else {
               insertAt = lastContent(lines) + 1;
            }
         }
         int targetIndent = parent == null ? 0
            : !parent.children.isEmpty() ? parent.children.get(0).indent : parent.indent + unit;

         List<String> block = new ArrayList<>();
         boolean blankAbove = wanted.commentStart > 0 && template.get(wanted.commentStart - 1).isBlank();
         if (blankAbove && insertAt > 0 && !lines.get(insertAt - 1).isBlank()) {
            block.add("");
         }
         for (int i = wanted.commentStart; i <= wanted.end; i++) {
            String line = template.get(i);
            if (line.isBlank()) {
               block.add("");
               continue;
            }
            int indent = leading(line);
            int relative = Math.max(0, indent - wanted.indent);
            block.add(" ".repeat(targetIndent + relative * unit / 2) + line.substring(indent));
         }
         if (before && blankAbove && !block.get(block.size() - 1).isEmpty()) {
            block.add("");
         }
         lines.addAll(insertAt, block);
         added.add(wanted.path);
         tree = Tree.parse(lines);
      }

      // 3. the version
      Node version = tree.get(VERSION_KEY);
      if (version != null && intValue(tree.value(VERSION_KEY, lines), 1) != targetVersion) {
         String line = lines.get(version.line);
         lines.set(version.line, line.substring(0, version.indent) + version.rawKey + ": " + targetVersion);
      }

      String text = String.join("\n", lines);
      if (text.equals(original)) {
         return new Result(current, false, fromVersion, targetVersion, List.of(), List.of(), List.of(), List.copyOf(skipped), null);
      }

      // 4. never hand back a text that lost or changed anything
      String refusal = verify(original, text, bundled, moves, skipped);
      if (refusal != null) {
         return new Result(current, false, fromVersion, targetVersion, List.of(), List.of(), List.of(), List.copyOf(skipped), refusal);
      }
      return new Result(crlf ? text.replace("\n", "\r\n") : text, true, fromVersion, targetVersion,
         List.copyOf(added), List.copyOf(renamed), List.copyOf(marked), List.copyOf(skipped), null);
   }

   private static String verify(String original, String migrated, String bundled, Map<String, String> moves, List<String> skipped) {
      YamlDocument before;
      YamlDocument after;
      YamlDocument expected;
      try {
         before = load(original);
         after = load(migrated);
         expected = load(bundled);
      } catch (Exception e) {
         return "the result does not parse: " + e.getMessage();
      }
      for (String route : before.getRoutesAsStrings(true)) {
         Object value = before.get(route);
         if (value instanceof Section) {
            continue;
         }
         String now = moves.getOrDefault(route, route);
         if (!after.contains(now) || !Objects.equals(String.valueOf(value), String.valueOf(after.get(now)))) {
            if (route.equals(VERSION_KEY)) {
               continue;
            }
            return "'" + route + "' would change";
         }
      }
      Set<String> wanted = expected.getRoutesAsStrings(true);
      for (String route : wanted) {
         if (!after.contains(route) && skipped.stream().noneMatch(s -> route.equals(s) || route.startsWith(s + "."))) {
            return "'" + route + "' could not be added";
         }
      }
      return null;
   }

   private static YamlDocument load(String text) throws Exception {
      return YamlDocument.create(
         new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)),
         GeneralSettings.builder().setUseDefaults(false).build(),
         LoaderSettings.builder().setAutoUpdate(false).build(),
         DumperSettings.DEFAULT,
         UpdaterSettings.DEFAULT
      );
   }

   private static boolean hasMissingAncestor(String path, Tree tree) {
      for (String up = parent(path); up != null; up = parent(up)) {
         if (tree.get(up) == null) {
            return true;
         }
      }
      return false;
   }

   private static int lastContent(List<String> lines) {
      for (int i = lines.size() - 1; i >= 0; i--) {
         if (!lines.get(i).isBlank()) {
            return i;
         }
      }
      return -1;
   }

   private static String parent(String path) {
      int dot = path.lastIndexOf('.');
      return dot < 0 ? null : path.substring(0, dot);
   }

   private static String last(String path) {
      return path.substring(path.lastIndexOf('.') + 1);
   }

   private static int leading(String line) {
      int count = 0;
      while (count < line.length() && line.charAt(count) == ' ') {
         count++;
      }
      return count;
   }

   private static int intValue(String text, int fallback) {
      if (text == null) {
         return fallback;
      }
      try {
         return Integer.parseInt(text.trim().replaceAll("^['\"]|['\"]$", ""));
      } catch (NumberFormatException e) {
         return fallback;
      }
   }

   /** A key line of the text, with where its comments start and where everything under it ends. */
   private static final class Node {
      final String path;
      final String rawKey;
      final int indent;
      final int line;
      final boolean hasInlineValue;
      final List<Node> children = new ArrayList<>();
      int commentStart;
      int end;

      Node(String path, String rawKey, int indent, int line, boolean hasInlineValue) {
         this.path = path;
         this.rawKey = rawKey;
         this.indent = indent;
         this.line = line;
         this.hasInlineValue = hasInlineValue;
      }
   }

   /** The key lines of a block-style YAML text (what config.yaml is). List items and other lines only extend a node. */
   private static final class Tree {
      final List<Node> roots = new ArrayList<>();
      final Map<String, Node> byPath = new LinkedHashMap<>();
      final List<Node> all = new ArrayList<>();

      Node get(String path) {
         return this.byPath.get(path);
      }

      List<Node> preorder() {
         return this.all;
      }

      String value(String path, List<String> lines) {
         Node node = this.get(path);
         if (node == null || !node.hasInlineValue) {
            return null;
         }
         String line = lines.get(node.line);
         String rest = line.substring(node.indent + node.rawKey.length() + 1).trim();
         int hash = rest.indexOf(" #");
         return hash < 0 ? rest : rest.substring(0, hash).trim();
      }

      /** The smallest step between a key and its children, 2 when the file has no nesting. */
      int indentUnit() {
         int unit = Integer.MAX_VALUE;
         for (Node node : this.all) {
            for (Node child : node.children) {
               if (child.indent > node.indent) {
                  unit = Math.min(unit, child.indent - node.indent);
               }
            }
         }
         return unit == Integer.MAX_VALUE ? 2 : unit;
      }

      static Tree parse(List<String> lines) {
         Tree tree = new Tree();
         List<Node> stack = new ArrayList<>();
         List<Integer> content = new ArrayList<>();
         for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.equals("---")) {
               continue;
            }
            content.add(i);
            int indent = leading(line);
            if (trimmed.startsWith("- ") || trimmed.equals("-")) {
               continue;
            }
            int colon = keyEnd(trimmed);
            if (colon < 0) {
               continue;
            }
            while (!stack.isEmpty() && stack.get(stack.size() - 1).indent >= indent) {
               stack.remove(stack.size() - 1);
            }
            String rawKey = trimmed.substring(0, colon);
            String key = rawKey.replaceAll("^(['\"])(.*)\\1$", "$2");
            Node parent = stack.isEmpty() ? null : stack.get(stack.size() - 1);
            String rest = trimmed.substring(colon + 1).trim();
            boolean inline = !rest.isEmpty() && !rest.startsWith("#");
            Node node = new Node(parent == null ? key : parent.path + "." + key, rawKey, indent, i, inline);
            int start = i;
            while (start > 0 && lines.get(start - 1).trim().startsWith("#")) {
               start--;
            }
            node.commentStart = start;
            if (parent == null) {
               tree.roots.add(node);
            } else {
               parent.children.add(node);
            }
            tree.byPath.putIfAbsent(node.path, node);
            tree.all.add(node);
            stack.add(node);
         }
         // A node ends at the last content line before the next content line that is not deeper than it.
         for (Node node : tree.all) {
            node.end = node.line;
            for (int index : content) {
               if (index <= node.line) {
                  continue;
               }
               if (leading(lines.get(index)) <= node.indent) {
                  break;
               }
               node.end = index;
            }
         }
         return tree;
      }

      /** Index of the colon that ends a mapping key, or -1. Quoted keys and values with colons are handled. */
      private static int keyEnd(String trimmed) {
         int from = 0;
         if (trimmed.startsWith("\"") || trimmed.startsWith("'")) {
            int close = trimmed.indexOf(trimmed.charAt(0), 1);
            if (close < 0) {
               return -1;
            }
            from = close + 1;
         }
         for (int i = from; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '#' && i > 0 && trimmed.charAt(i - 1) == ' ') {
               return -1;
            }
            if (c == ':' && (i + 1 == trimmed.length() || trimmed.charAt(i + 1) == ' ')) {
               return i;
            }
         }
         return -1;
      }
   }
}
