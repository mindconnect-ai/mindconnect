package ai.mindconnect.agent.loop.adapter.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Describes, and where needed names, one parameter of a {@link ToolMethod} as the model sees the
 * argument. The name is needed only when the class was compiled without {@code -parameters}, since only
 * with it does a method keep the names it was written with; without either, making the tool fails.
 *
 * <pre>{@code
 * String currentTime(@ToolParameter("IANA time zone, such as Europe/Paris") String zone)
 * String currentTime(@ToolParameter(name = "zone", description = "IANA time zone") String zone)
 * }</pre>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface ToolParameter {

    /** What the model reads about the argument; the short form of {@link #description()}. */
    String value() default "";

    /** The argument's name in the call; empty takes the parameter's own name where the class keeps it. */
    String name() default "";

    /** What the model reads about the argument, for when {@link #name()} is given too; empty for none. */
    String description() default "";
}
