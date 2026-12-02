package ai.mindconnect.common;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The type is an entry point an SDK user holds: the runtime port of a level or its builder. Its
 * method count follows from what a user can do on that level, so the method limit does not apply
 * ({@code McArchRules.fewMethods}); a class that implements it is held to the limit as any other.
 * Only such an entry point may carry it ({@code McArchRules.facadesAreEntryPoints}).
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface Facade {
}
