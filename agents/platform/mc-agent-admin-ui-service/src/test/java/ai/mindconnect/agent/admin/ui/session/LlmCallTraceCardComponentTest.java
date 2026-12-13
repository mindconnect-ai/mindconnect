package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceContext;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.ToolCall;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;

/** The JSON viewer gets a tool result only while it still is JSON. */
class LlmCallTraceCardComponentTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void aShortJsonResultIsShownInTheViewer() throws Exception {
        String card = render("{\"rows\": [1, 2, 3]}");

        assertThat(card).contains("-result-json").doesNotContain("-result-md");
    }

    @Test
    void aJsonResultTrimmedForLengthIsShownAsText() throws Exception {
        String card = render("{\"rows\": \"" + "x".repeat(6_000) + "\"}");

        assertThat(card).contains("-result-md").doesNotContain("-result-json").contains("[trimmed ");
    }

    @Test
    void aResultThatOnlyLooksLikeJsonIsShownAsText() throws Exception {
        String card = render("{not json at all");

        assertThat(card).contains("-result-md").doesNotContain("-result-json");
    }

    private static String render(String result) throws Exception {
        var trace = new LlmCallTrace(TraceId.of("t1"), new TraceContext(SessionId.of("s1"), TurnId.of("turn"), null, 0, "Scout"),
                Instant.parse("2026-11-01T00:00:00Z"), 10, "default", "model", 1, 1, 0, 0, "TOOL_CALLS", "{}",
                List.of(), new LlmCallEvent.ResponseSummary(null, List.of(new ToolCall("c1", "query", Map.of()))),
                null, null);
        var answer = new ManagedMessage("m1", 2, Instant.parse("2026-11-01T00:00:01Z"),
                TurnMessage.toolResult("c1", "query", result, false), OptionalLong.empty(), OptionalInt.empty());
        return JSON.writeValueAsString(new LlmCallTraceCardComponent(trace, Map.of("c1", answer), JSON).render());
    }
}
