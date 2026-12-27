package taktbench;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Register one sample probe or correctness replay at build time */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.SOURCE)
public @interface Probe {
    String value();

    boolean replay() default false;
}
