package ai.mindconnect.agent.tool.domain;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;

import java.util.Objects;

/**
 * One run of a tool, as whoever runs it for a user's request tells the hooks at {@link ToolHook#CALL}:
 * only what every caller knows, so a hook written against it holds in a turn and outside one.
 *
 * @param binding how the caller offers the tool: its fixed parameters and overrides; the tool's own
 *                name where the caller has no binding of it
 * @param scope   whose call it is and where it works; its session id is the key of what tools keep
 *                between calls, which no stored session need have
 */
public record ToolExecution(ToolCall call, ToolBinding binding, ToolCallScope scope) {

    public ToolExecution {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(scope, "scope");
    }
}
