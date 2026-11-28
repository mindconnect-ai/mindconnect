package ai.mindconnect.agent.loop.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One call the model asked for: which tool, with which arguments. The same
 * value stands in a message, travels in a task's payload and reaches the
 * tool; what a tool needs beyond it — for whom, where — it gets when it is
 * made, so a tool in a bare loop and one in a session read the same call.
 * Arguments may hold {@code null} values, as JSON does.
 */
public record ToolCall(String callId, String toolName, Map<String, Object> arguments) {

    public ToolCall {
        arguments = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    }
}
