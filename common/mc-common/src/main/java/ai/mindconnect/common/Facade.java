package ai.mindconnect.common;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The type is an entry point an SDK user or a host holds: the runtime port of a level, its builder,
 * or the assembled UI of one host (a public {@code *Ui} class of a {@code -ui-service} module). Its
 * method count follows from what a user can do on that level, and so does that of a class that
 * implements it, directly or through a superclass or a super-interface: neither has a method limit
 * ({@code McArchRules.fewMethods}). Both hand out or do everything of the level or UI, so both have a
 * fan-out limit of 50 ({@code McArchRules.facadeFanOut}), or of 40 in a builder module
 * ({@code builderFanOut}), instead of {@code lowFanOut}. Only such an entry point may carry it
 * ({@code McArchRules.facadeOnEntryPoint}).
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface Facade {
}
