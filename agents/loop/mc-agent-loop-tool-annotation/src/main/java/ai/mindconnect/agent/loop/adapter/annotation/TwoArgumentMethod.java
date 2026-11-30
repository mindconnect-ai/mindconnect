package ai.mindconnect.agent.loop.adapter.annotation;

import java.io.Serializable;

/**
 * A reference to a {@link ToolMethod} with two arguments, for
 * {@link MethodTool#of}. It is {@code Serializable} only so that {@code MethodTool} can read which
 * method it refers to; nothing is ever serialized.
 *
 * <pre>{@code
 * Tool tool = MethodTool.of(weather::forecast);
 * }</pre>
 */
@FunctionalInterface
public interface TwoArgumentMethod<A, B, R> extends Serializable {

    R apply(A first, B second) throws Exception;
}
