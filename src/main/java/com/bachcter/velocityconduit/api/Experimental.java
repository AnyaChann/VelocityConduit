package com.bachcter.velocityconduit.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a part of the API that may still change before it is frozen: build against it, but expect a name or a signature
 * to move between releases. An element without it only grows within its {@link ConduitApi#apiVersion() apiVersion}.
 * In 1.7.x the whole API carried it; since 1.8.0 the API is stable and nothing carries it, until a later addition does.
 *
 * @since 1.7.0
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.FIELD, ElementType.CONSTRUCTOR, ElementType.PACKAGE})
public @interface Experimental {
}
