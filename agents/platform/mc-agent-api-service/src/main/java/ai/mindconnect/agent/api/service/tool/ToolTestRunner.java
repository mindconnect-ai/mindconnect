package ai.mindconnect.agent.api.service.tool;

import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs a tool once outside of any chat, for a user and in a session nobody comes back to. A failure of the tool
 * is a result, not an exception: whoever tests wants to read what went wrong.
 */
public final class ToolTestRunner {

    private static final Logger log = LoggerFactory.getLogger(ToolTestRunner.class);

    private final ToolRegistry toolRegistry;

    public ToolTestRunner(ToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
    }

    public ToolTestResult run(UserId user, ToolBinding binding, Map<String, Object> arguments) {
        long startedAt = System.currentTimeMillis();
        SessionId session = SessionId.random();
        try {
            Optional<Tool> tool = toolRegistry.resolve(
                    ToolRequest.of(binding).withCaller(ToolCallScope.ofSession(user, session)));
            if (tool.isEmpty()) {
                return failed("Tool '" + binding.name() + "' could not be resolved", startedAt);
            }
            String text = text(tool.get().execute(ToolCall.of("test", binding.name(), arguments)));
            return new ToolTestResult(true, text == null ? "" : text, null, System.currentTimeMillis() - startedAt);
        } catch (Exception e) {
            log.warn("Tool test '{}' failed: {}", binding.name(), e.getMessage());
            return failed(e.getClass().getSimpleName() + ": " + e.getMessage(), startedAt);
        } finally {
            // What a tool holds for the session, an MCP server's pooled connection for one, would otherwise
            // stay until an idle timeout.
            toolRegistry.releaseSession(session);
        }
    }

    private static ToolTestResult failed(String error, long startedAt) {
        return new ToolTestResult(false, null, error, System.currentTimeMillis() - startedAt);
    }

    private static String text(ToolOutput output) {
        return switch (output) {
            case ToolOutput.Completed completed -> completed.text();
            case ToolOutput.Interrupted interrupted ->
                    "The tool stops to ask (" + interrupted.kind() + "): " + interrupted.details();
            case ToolOutput.Delegated delegated -> "The tool hands the call to "
                    + delegated.agentTasks().stream().map(AgentTask::agentName).toList();
        };
    }
}
