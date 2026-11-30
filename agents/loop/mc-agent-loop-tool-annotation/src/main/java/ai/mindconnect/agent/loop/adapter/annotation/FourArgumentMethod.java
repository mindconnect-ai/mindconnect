package ai.mindconnect.agent.loop.adapter.annotation;

import java.io.Serializable;

/**
 * A reference to a {@link ToolMethod} with four arguments, for
 * {@link MethodTool#of}. It is {@code Serializable} only so that {@code MethodTool} can read which
 * method it refers to; nothing is ever serialized.
 *
 * <pre>{@code
 * Tool tool = MethodTool.of(booking::reserve);
 * }</pre>
 */
@FunctionalInterface
public interface FourArgumentMethod<A, B, C, D, R> extends Serializable {

    R apply(A first, B second, C third, D fourth) throws Exception;
}
