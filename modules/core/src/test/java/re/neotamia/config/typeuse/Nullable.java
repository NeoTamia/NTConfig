package re.neotamia.config.typeuse;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A runtime {@code TYPE_USE} annotation named {@code Nullable}, as JSpecify's. Written in Java: the
 * Kotlin compiler does not emit type-use annotations on fields by default.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE_USE)
public @interface Nullable {}
