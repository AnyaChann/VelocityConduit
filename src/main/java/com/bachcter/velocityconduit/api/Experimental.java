package com.bachcter.velocityconduit.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a part of the API that may still change before it is frozen. Until VelocityConduit 1.8.0 the whole API carries
 * it (on its packages): build against it, but expect a name or a signature to move between 1.7.x releases. Once an
 * element no longer carries it, it only grows within its {@link ConduitApi#apiVersion() apiVersion}.
 *
 * @since 1.7.0
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.FIELD, ElementType.CONSTRUCTOR, ElementType.PACKAGE})
public @interface Experimental {
}
