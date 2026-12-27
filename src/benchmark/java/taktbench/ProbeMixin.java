package taktbench;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Apply this mixin if any listed probe is selected, or always for "*" */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.SOURCE)
public @interface ProbeMixin {
    String[] value();
}
