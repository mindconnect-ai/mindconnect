package ai.mindconnect.agent.tool.port.out;

import java.util.Map;

import ai.mindconnect.agent.tool.domain.ToolCallScope;

/**
 * A filter around a tool invocation, to add hints, sanitise arguments, redact
 * results or short-circuit a call; advisors nest in {@link #order()} order.
 */
public interface ToolAdvisor {

    /**
     * Wraps one tool invocation. Must call {@code chain.proceed(inv)} unless
     * the advisor is intentionally short-circuiting.
     */
    Result around(Invocation inv, Chain chain) throws Exception;

    /**
     * Lower runs further out — sees raw input and final output. Negative
     * values are allowed. Default 0 = middle of the chain.
     */
    default int order() { return 0; }

    /** Per-call opt-out, so scope checks stay outside {@link #around}. */
    default boolean applies(Invocation inv) { return true; }

    /**
     * Everything the runtime knows about one tool call.
     *
     * @param arguments  JSON-shaped argument map the LLM produced
     * @param scope      the same scope the tool was resolved with
     * @param toolCallId LLM-supplied id for round-tripping tool results
     */
    record Invocation(
            String toolName,
            Map<String, Object> arguments,
            ToolCallScope scope,
            String toolCallId
    ) {
        public Invocation withArguments(Map<String, Object> next) {
            return new Invocation(toolName, next, scope, toolCallId);
        }
    }

    /**
     * What the LLM ends up seeing.
     *
     * @param text   text the LLM consumes as the tool result
     * @param failed {@code true} when the tool was unknown, threw, or was
     *               short-circuited as a failure
     */
    record Result(String text, boolean failed) {

        public static Result ok(String text) { return new Result(text, false); }
        public static Result error(String text) { return new Result(text, true); }

        public Result withText(String next) { return new Result(next, failed); }

        /** A copy with {@code extra} appended after a blank line. */
        public Result append(String extra) {
            if (extra == null || extra.isEmpty()) return this;
            return new Result(text + "\n\n" + extra, failed);
        }
    }

    /** Runs the next advisor, or the tool at the tail; may be called more than once, or not at all. */
    interface Chain {
        Result proceed(Invocation inv) throws Exception;
    }
}
