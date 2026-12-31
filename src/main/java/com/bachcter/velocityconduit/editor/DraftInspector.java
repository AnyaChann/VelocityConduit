package com.bachcter.velocityconduit.editor;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Small read-only queries over a draft tree. They only look at the nodes the editor knows; nothing here is
 * authoritative (the parser is), they just decide which confirmations a save needs (M8a design §1: a second,
 * explicit confirmation for privileged console actions).
 */
public final class DraftInspector {
   private DraftInspector() {
   }

   /**
    * M32d: the action types other plugins contributed. Every one is privileged, whatever the plugin says: set once the
    * registries are built, never shrunk below the hand-written list below.
    */
   private static volatile java.util.Set<String> pluginActions = java.util.Set.of();

   /** M32d: the action types other plugins contributed this run (all privileged). */
   public static void pluginActions(java.util.Collection<String> types) {
      java.util.Set<String> normalised = new java.util.HashSet<>();
      for (String type : types) {
         normalised.add(type.trim().toLowerCase(Locale.ROOT));
      }

      pluginActions = java.util.Set.copyOf(normalised);
   }

   /**
    * Whether the draft adds or keeps a privileged action: a {@code console_command}, or a {@code player_command} that
    * runs on the backend (or whose {@code runs-on} cannot be read). Saving such a draft requires the privileged
    * permission and a second confirmation.
    */
   public static boolean hasPrivilegedActions(YamlDocument document) {
      return walk(document);
   }

   /** Whether one specific live definition contains an action requiring privileged handling. */
   public static boolean hasPrivilegedActions(Section definition) {
      return definition != null && walk(definition);
   }

   /**
    * Whether the definition currently being edited contains a privileged action. A source file can contain other,
    * untouched definitions with console actions; those must not force every unrelated edit in the same file through
    * console confirmation. If the target section is unexpectedly missing, retain the conservative whole-document check.
    */
   public static boolean hasPrivilegedActions(DraftSession draft) {
      if (draft == null) {
         return false;
      }

      Section definition = DraftRoutes.section(draft.document(), draft.target().kind(), draft.target().name());
      return definition == null ? hasPrivilegedActions(draft.document()) : walk(definition);
   }

   /** M17c: how far a type is privileged, as the Wiki says it; derived from the same rule a save uses. */
   public enum Privilege { NEVER, ALWAYS, ON_BACKEND, WHEN_REQUIRED, FOR_OTHERS }

   /**
    * M17c: whether an action or command of this type always needs the privileged handling, only when it runs on the
    * backend, or never. It asks {@link #isPrivileged} itself, so the Wiki and the apply path cannot disagree.
    */
   public static Privilege privilegeOf(String type) {
      if (isPrivileged(type, "velocity", null)) {
         return Privilege.ALWAYS;
      }

      if (isPrivileged(type, "backend", null)) {
         return Privilege.ON_BACKEND;
      }

      return isPrivileged(type, "velocity", Boolean.TRUE) ? Privilege.WHEN_REQUIRED : FOR_OTHERS.contains(type) ? Privilege.FOR_OTHERS : Privilege.NEVER;
   }

   /** M43d: harmless for the player who started it, not for somebody else: sending them away, and typing as them. */
   private static final java.util.Set<String> FOR_OTHERS = java.util.Set.of("connect", "player_command");

   private static boolean isForOthers(Object typeNode, Object whom) {
      return typeNode != null && FOR_OTHERS.contains(com.bachcter.velocityconduit.actions.ActionTypeRegistry.normalise(String.valueOf(typeNode))) && isOthers(whom);
   }

   private static boolean isOthers(Object whom) {
      return whom != null && !String.valueOf(whom).isBlank() && !String.valueOf(whom).trim().equalsIgnoreCase("player");
   }

   private static boolean walk(Object node) {
      return walk(node, null);
   }

   /** @param whom M43d: the {@code players} of the {@code for_each} around it, or null */
   private static boolean walk(Object node, Object whom) {
      if (node instanceof Section section) {
         if (isPrivileged(section.get("type"), section.get("runs-on"), section.get("required")) || isForOthers(section.get("type"), whom) || isForOthers(section.get("type"), section.get("to"))) {
            return true;
         }

         Object inside = isEach(section.get("type")) && isOthers(section.get("players")) ? section.get("players") : whom;
         for (Object key : section.getKeys()) {
            if (key != null && walk(section.get(String.valueOf(key)), inside)) {
               return true;
            }
         }

         return false;
      }

      if (node instanceof List<?> list) {
         for (Object item : list) {
            if (walk(item, whom)) {
               return true;
            }
         }

         return false;
      }

      if (node instanceof Map<?, ?> map) {
         if (isPrivileged(map.get("type"), map.get("runs-on"), map.get("required")) || isForOthers(map.get("type"), whom) || isForOthers(map.get("type"), map.get("to"))) {
            return true;
         }

         Object inside = isEach(map.get("type")) && isOthers(map.get("players")) ? map.get("players") : whom;
         for (Object value : map.values()) {
            if (walk(value, inside)) {
               return true;
            }
         }
      }

      return false;
   }

   private static boolean isEach(Object typeNode) {
      return typeNode != null && com.bachcter.velocityconduit.actions.ActionTypeRegistry.normalise(String.valueOf(typeNode)).equals("for_each");
   }

   private static boolean isPrivileged(Object typeNode, Object runsOnNode, Object requiredNode) {
      if (typeNode == null) {
         return false;
      }

      String type = String.valueOf(typeNode).trim().toLowerCase(Locale.ROOT);
      // M17F: kick removes a player from the network; transfer sends them to a host outside it.
      if (type.equals("console_command") || type.equals("kick") || type.equals("transfer")
         // M43d: the console of a server behind, what a plugin there is told, and the proxy's list of servers
         || type.equals("server_command") || type.equals("plugin_message") || type.equals("add_server") || type.equals("remove_server")) {
         return true;
      }

      // M32d: an action from another plugin does something this plugin cannot see: always privileged.
      if (pluginActions.contains(type)) {
         return true;
      }

      // M17F.2: a required resource pack disconnects a player who declines it. Anything but a plain false counts.
      if (type.equals("resource_pack")) {
         return requiredNode != null && !"false".equalsIgnoreCase(String.valueOf(requiredNode).trim());
      }

      if (type.equals("player_command")) {
         if (runsOnNode == null) {
            // 'runs-on' is required; when it is missing the parser errors, but treat it as privileged to be safe.
            return true;
         }

         return String.valueOf(runsOnNode).trim().equalsIgnoreCase("backend");
      }

      return false;
   }
}
