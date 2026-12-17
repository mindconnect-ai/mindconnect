package ai.mindconnect.common;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The annotated enum is written to JSON, stored documents included, as its public {@code wireName()} and read
 * back through its public static {@code fromWire(String)}; without it an enum is its {@code name()}, whatever
 * methods it has. An opt-in rather than a rule of the two methods, because the spelling is a stored format:
 * adding {@code fromWire} to an enum must not silently change what its stored documents say. Read by
 * {@code ai.mindconnect.jackson.ConventionJsonModule}, so an enum of an API needs no Jackson for it.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface JsonByWireName {
}
