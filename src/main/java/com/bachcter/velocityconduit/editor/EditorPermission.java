package com.bachcter.velocityconduit.editor;

/**
 * The permission nodes of the editor (M8a design §6). They are checked on entry to the editor and again on every
 * state-changing callback, so losing a permission mid-session also stops a save.
 */
public final class EditorPermission {
   /** Open the editor and browse definitions read-only. */
   public static final String BROWSE = "velocityconduit.editor";
   /** Create/edit drafts and save them. */
   public static final String EDIT = "velocityconduit.editor.edit";
   /** Save a draft that adds or changes a privileged console action. */
   public static final String PRIVILEGED = "velocityconduit.editor.privileged";

   private EditorPermission() {
   }

   public static boolean canBrowse(EditorActor actor) {
      return actor != null && actor.hasPermission(BROWSE);
   }

   public static boolean canEdit(EditorActor actor) {
      return actor != null && actor.hasPermission(EDIT);
   }

   public static boolean canUsePrivileged(EditorActor actor) {
      return actor != null && actor.hasPermission(PRIVILEGED);
   }
}
