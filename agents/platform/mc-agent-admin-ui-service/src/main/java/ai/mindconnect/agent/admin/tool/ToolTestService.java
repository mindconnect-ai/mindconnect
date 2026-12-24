package ai.mindconnect.agent.admin.tool;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.tool.ToolTestResult;
import ai.mindconnect.agent.api.service.tool.ToolTestRunner;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * One-shot execution of a {@link ToolBinding} with admin-supplied JSON
 * arguments, so an admin can verify a tool's wiring without going through an
 * agent.
 *
 * <p>The run itself is the API's {@link ToolTestRunner}; this adds the arguments an admin types as JSON.
 */
public class ToolTestService {

    private static final Logger log = LoggerFactory.getLogger(ToolTestService.class);
    private static final String TEST_USER_ID = "admin-test";

    private final ToolRegistry toolRegistry;
    private final ObjectMapper mapper;

    public ToolTestService(ToolRegistry toolRegistry, JsonMapperFactory json) {
        this.toolRegistry = toolRegistry;
        this.mapper = json.create();
    }

    /** Blank {@code argumentsJson} means no arguments; a parse failure is a failed result, not an exception. */
    public Result test(ToolBinding binding, String argumentsJson) {
        long t0 = System.currentTimeMillis();
        Map<String, Object> args;
        try {
            args = parseArgs(argumentsJson);
        } catch (Exception e) {
            return Result.error("Invalid JSON arguments: " + e.getMessage(),
                    System.currentTimeMillis() - t0);
        }

        ToolTestResult result = new ToolTestRunner(toolRegistry).run(UserId.of(TEST_USER_ID), binding, args);
        return result.ok() ? Result.ok(result.text(), result.durationMillis())
                : Result.error(result.error(), result.durationMillis());
    }

    /**
     * Empty / whitespace-only input becomes the empty argument map (some
     * tools have no required args). Anything else must parse as a JSON
     * object — bare arrays / scalars are rejected to match the
     * arguments of a tool call.
     */
    private Map<String, Object> parseArgs(String json) throws Exception {
        if (json == null || json.isBlank()) return Map.of();
        var parsed = mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        return parsed == null ? Map.of() : parsed;
    }

    public record Result(
            boolean ok,
            String text,
            String errorMessage,
            long durationMs
    ) {
        public static Result ok(String text, long ms) { return new Result(true, text, null, ms); }
        public static Result error(String err, long ms) { return new Result(false, null, err, ms); }
    }
}
