package ai.mindconnect.plugin.setting;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a record as a typed setting read by {@link SettingService}: each component is read under
 * {@code <prefix>[.<name>].<component-in-kebab-case>}, e.g. {@code persistence.llm-traces.kind}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface SettingPrefix {

    /** The first part of every key of the record, e.g. {@code persistence}. */
    String value();
}
