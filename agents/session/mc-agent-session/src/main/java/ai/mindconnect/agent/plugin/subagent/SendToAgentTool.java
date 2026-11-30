package ai.mindconnect.agent.plugin.subagent;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.out.ChildSessionFactory;

/**
 * Sends a message into one of the caller's sub-agent sessions, by the name
 * {@code run_agent} gave it — the counterpart of {@link SendToParentTool}.
 * The sub-agent still has what it did there, so a rework request says only
 * what to change. The call is handed on like {@code run_agent}'s: whoever
 * runs it makes the message a new turn in that session and waits for its
 * answer, or steers it into the turn running there and does not wait.
 */
final class SendToAgentTool implements Tool {

    static final String NAME = "send_to_agent";
    private static final String SESSION = "session";
    private static final String MESSAGE = "message";
    static final ToolDefinition DEFINITION = new ToolDefinition(NAME,
            "Sends a message to one of your sub-agents in the session it already has, by the session name "
                    + "run_agent returned (\"[sub-agent session <name>]\"). The sub-agent still knows what it did there, so "
                    + "say only what is new, e.g. what to rework, without repeating the earlier text. Returns its "
                    + "answer; when it is still working, the message joins its running turn and the answer comes "
                    + "with the call that started that turn.",
            Map.of("type", "object",
                    "properties", Map.of(
                            SESSION, Map.of("type", "string",
                                    "description", "The name of the sub-agent's session, e.g. \"researcher-1\""),
                            MESSAGE, Map.of("type", "string",
                                    "description", "What to tell the sub-agent")),
                    "required", List.of(SESSION, MESSAGE)));

    private final Supplier<ChildSessionFactory> childSessionFactory;
    private final Session session;

    /** @param session the caller's session: only its own sub-agent sessions can be reached */
    SendToAgentTool(Supplier<ChildSessionFactory> childSessionFactory, Session session) {
        this.childSessionFactory = childSessionFactory;
        this.session = session;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        if (!(call.arguments().get(SESSION) instanceof String name) || name.isBlank()
                || !(call.arguments().get(MESSAGE) instanceof String message) || message.isBlank()) {
            return ToolOutput.failed("Error: " + NAME + " needs the sub-agent's \"session\" and a \"message\"");
        }
        try {
            Session child = childSessionFactory.get().subAgentSession(name.strip(), session);
            return ToolOutput.delegate(new AgentTask(child.agent().name(), message, name.strip(), true, false));
        } catch (IllegalArgumentException e) {
            return ToolOutput.failed("Error: " + e.getMessage());
        }
    }
}
