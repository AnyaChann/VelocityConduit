package com.bachcter.velocityconduit.animation;

import net.kyori.adventure.text.Component;

/** Reads the texts of an animation: their tags, and their placeholders with the values they have now. */
@FunctionalInterface
public interface Words {
   Component read(String text);
}
