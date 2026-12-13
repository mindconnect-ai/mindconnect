package ai.mindconnect.common;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The type is an entry point an SDK user or a host holds: the runtime port of a level, its builder,
 * or the assembled UI of one host (a public {@code *Ui} class of a {@code -ui-service} module). Its
 * method count follows from what a user can do on that level, so the method limit does not apply
 * ({@code McArchRules.fewMethods}); a class that implements it is held to the limit as any other.
 * It hands out everything of its level or UI, so it is held to a fan-out limit of its own
 * ({@code McArchRules.facadeFanOut}, or {@code builderFanOut} in a builder module) instead of
 * {@code lowFanOut}. Only such an entry point may carry it ({@code McArchRules.facadeOnEntryPoint}).
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface Facade {
}
