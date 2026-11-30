package ai.mindconnect.agent.loop.adapter.annotation;

import java.io.Serializable;

/**
 * A reference to a {@link ToolMethod} with three arguments, for
 * {@link MethodTool#of}. It is {@code Serializable} only so that {@code MethodTool} can read which
 * method it refers to; nothing is ever serialized.
 *
 * <pre>{@code
 * Tool tool = MethodTool.of(route::distance);
 * }</pre>
 */
@FunctionalInterface
public interface ThreeArgumentMethod<A, B, C, R> extends Serializable {

    R apply(A first, B second, C third) throws Exception;
}
