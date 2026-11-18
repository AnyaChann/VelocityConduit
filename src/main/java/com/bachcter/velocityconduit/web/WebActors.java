package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.editor.EditorActor;
import java.util.UUID;

/**
 * Resolves the actor behind a web session on every request. A browser session stores only the initiating actor's id;
 * permissions are re-read live here, so losing a permission mid-session blocks the API even though the session cookie
 * is still valid (M10a design D4 / scope §7: frontend visibility is never a security control).
 *
 * <p>Production resolves a player from the proxy (absent once they leave) and treats the console id as the console
 * actor. Tests supply an in-memory map so permission loss can be exercised deterministically.
 */
public interface WebActors {
   /** The fixed actor id used for a console-initiated session (matches the editor's console identity). */
   UUID CONSOLE_ID = new UUID(0L, 0L);

   /** The live actor for {@code actorId}, or null when it no longer exists (for example, the player left). */
   EditorActor resolve(UUID actorId);
}
