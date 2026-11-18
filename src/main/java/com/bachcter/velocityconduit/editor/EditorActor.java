package com.bachcter.velocityconduit.editor;

import java.util.UUID;

/**
 * The identity behind an editor operation. In production this is the admin's {@code Player} (UUID + permission
 * lookup); the interface keeps the editor logic testable without a proxy. A clickable chat component is never an
 * identity: every callback re-resolves the actor and re-checks its permissions.
 */
public interface EditorActor {
   UUID id();

   boolean hasPermission(String node);
}
