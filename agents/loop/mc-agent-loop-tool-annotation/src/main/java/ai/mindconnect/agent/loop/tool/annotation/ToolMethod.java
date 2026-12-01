package ai.mindconnect.agent.loop.tool.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method as a tool the model may call: {@link MethodTool#of} makes one method a tool,
 * {@link MethodToolResolver#of} every marked method of an object. The method's parameters become the
 * tool's arguments (see {@link ToolParameter}); what it returns is the result the model reads, and what
 * it throws the model reads as a failure.
 *
 * <pre>{@code
 * @ToolMethod("The current local time in a time zone.")
 * String currentTime(@ToolParameter("IANA time zone, such as Europe/Paris") String zone) { ... }
 * }</pre>
 *
 * The tool is then named {@code current_time}, the method's name in snake case. Where the name is
 * written elsewhere as a string — an agent's tools, a permission rule — the annotation states it, so a
 * reader finds the string where the tool is: {@code @ToolMethod(name = "current_time", description = "…")}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ToolMethod {

    /** What the model reads to decide when to call the tool; the short form of {@link #description()}. */
    String value() default "";

    /** The tool's name as the model calls it; empty takes the method's name in snake case. */
    String name() default "";

    /** What the model reads to decide when to call the tool, for when {@link #name()} is given too. */
    String description() default "";

    /**
     * Whether the method changes something outside the conversation — writes a file, sends a mail — so
     * that a call waits for a person's approval unless a permission rule allows it. A method that only
     * reads keeps the default.
     */
    boolean needsApproval() default false;
}
