package io.github.smolblackhole.takt.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** One mixin defines the optimization with a description, the others specify only its local ID */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface Optimization {

    String value();

    String description() default "";

    boolean enabledByDefault() default true;
}
