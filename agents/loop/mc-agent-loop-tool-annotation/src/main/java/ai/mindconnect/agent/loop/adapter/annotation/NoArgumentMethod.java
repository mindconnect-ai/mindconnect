package ai.mindconnect.agent.loop.adapter.annotation;

import java.io.Serializable;

/**
 * A reference to a {@link ToolMethod} without arguments, for
 * {@link MethodTool#of}. It is {@code Serializable} only so that {@code MethodTool} can read which
 * method it refers to; nothing is ever serialized.
 *
 * <pre>{@code
 * Tool tool = MethodTool.of(clock::now);
 * }</pre>
 */
@FunctionalInterface
public interface NoArgumentMethod<R> extends Serializable {

    R apply() throws Exception;
}
