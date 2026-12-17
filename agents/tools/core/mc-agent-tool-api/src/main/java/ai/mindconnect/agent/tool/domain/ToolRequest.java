package ai.mindconnect.agent.tool.domain;

import ai.mindconnect.agent.loop.domain.ToolBinding;

import java.util.Objects;
import java.util.Optional;

/**
 * What a {@link ai.mindconnect.agent.tool.port.out.ToolProvider} is asked to build a tool for: the agent's
 * binding of the tool and whose call it is. A record, so it can take more without changing the provider's
 * signature; build it with {@link #of} and {@link #withCaller}.
 *
 * @param binding the agent's entry for the tool, its overrides and pinned parameters included
 * @param caller  whose call it is; empty where nobody calls in particular (a bare loop, a catalog), and a
 *                tool that works below a session's directory then falls back to its configured base directory
 */
public record ToolRequest(ToolBinding binding, Optional<ToolCallScope> caller) {

    public ToolRequest {
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(caller, "caller");
    }

    /** The request for a binding, nobody calling in particular. */
    public static ToolRequest of(ToolBinding binding) {
        return new ToolRequest(binding, Optional.empty());
    }

    public ToolRequest withCaller(ToolCallScope caller) {
        return new ToolRequest(binding, Optional.of(caller));
    }

    /** The registry name of the tool asked for, which a binding's alias may set apart from the name the model sees. */
    public String toolName() {
        return binding.toolName();
    }
}
