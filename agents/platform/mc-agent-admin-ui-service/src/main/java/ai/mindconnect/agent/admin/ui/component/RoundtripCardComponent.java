package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.ui.ext.jsonviewer.UiJsonViewer;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiSection;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

import static ai.mindconnect.agent.ui.shared.SessionViewTextFormatter.codeBlock;

/**
 * One LLM-call roundtrip as Request / Response / Raw SSE tabs, each tool call
 * shown together with its own persisted result.
 */
public final class RoundtripCardComponent implements UiComponent {

    /** Keeps the dialog scrollable; a longer result is trimmed with a marker. */
    private static final int TOOL_RESULT_MAX_CHARS = 5_000;

    private final LlmCallTrace trace;
    private final Map<String, ManagedMessage> resultsByCallId;
    private final ObjectMapper json;

    public RoundtripCardComponent(LlmCallTrace trace, Map<String, ManagedMessage> resultsByCallId, ObjectMapper json) {
        this.trace = trace;
        this.resultsByCallId = resultsByCallId;
        this.json = json;
    }

    @Override
    public String id() {
        return "trace-r-" + (trace.id() == null ? "" : trace.id().value());
    }

    /** One line saying who called what, when, how long, how many tokens and how it ended. */
    public String title() {
        int depth = trace.context() != null ? trace.context().depth() : 0;
        String agentLabel = trace.context() != null && trace.context().agentName() != null
                ? trace.context().agentName() : "agent";
        return TraceTableComponent.TIME_FMT.format(trace.startedAt())
                + (depth > 0 ? " · ↳ " + agentLabel : "")
                + " · " + trace.modelName()
                + " · " + trace.durationMs() + "ms"
                + " · " + trace.promptTokens() + "+" + trace.completionTokens() + " tok"
                + (trace.finishReason() != null ? " · " + trace.finishReason() : "")
                + (trace.errorStatus() != null ? " · ✗ HTTP " + trace.errorStatus() : "");
    }

    @Override
    public UiSection render() {
        UiNode requestNode = UiJsonViewer.of(id() + "-req-json", trace.requestJson())
                .expandLevel(1);
        UiNode responseNode = buildResponseTab();
        UiNode rawNode;
        if (trace.responseEvents() == null || trace.responseEvents().isEmpty()) {
            rawNode = UiMarkdown.of(id() + "-raw-md", "_(no SSE events)_");
        } else {
            rawNode = UiMarkdown.of(id() + "-raw-md",
                    codeBlock(String.join("\n\n", trace.responseEvents()), null));
        }

        var tabs = UiSection.of(id() + "-tabs", null)
                .section(id() + "-req", "Request", requestNode)
                .section(id() + "-res", "Response", responseNode)
                .section(id() + "-raw", "Raw SSE", rawNode);
        return UiSection.of(id(), null)
                .section(id() + "-ctx", null, UiMarkdown.of(id() + "-ctx-md", contextLine()))
                .section(id() + "-body", null, tabs);
    }

    /** The ids that place the call, in full, for matching against log lines and files on disk. */
    String contextLine() {
        var ctx = trace.context();
        var sb = new StringBuilder();
        if (ctx != null) {
            if (ctx.agentName() != null) sb.append("**").append(ctx.agentName()).append("** · ");
            if (ctx.turnId() != null) sb.append("turn `").append(ctx.turnId()).append("` · ");
            if (ctx.parentTurnId() != null) sb.append("parent turn `").append(ctx.parentTurnId()).append("` · ");
            if (ctx.sessionId() != null) sb.append("session `").append(ctx.sessionId().value()).append("` · ");
        }
        if (trace.llmConfigName() != null) sb.append("config `").append(trace.llmConfigName()).append("` · ");
        if (trace.id() != null) sb.append("trace `").append(trace.id().value()).append("`");
        return sb.toString().replaceAll(" · $", "");
    }

    /** A session's tool results by the call they answer. */
    public static Map<String, ManagedMessage> indexToolResults(List<ManagedMessage> history) {
        Map<String, ManagedMessage> out = new HashMap<>();
        if (history == null) return out;
        for (ManagedMessage m : history) {
            if (m.message().type() != TurnMessage.Type.TOOL_RESULT) continue;
            m.message().callId().filter(id -> !id.isBlank()).ifPresent(id -> out.put(id, m));
        }
        return out;
    }

    private UiNode buildResponseTab() {
        if (trace.errorBody() != null) {
            return UiMarkdown.of(id() + "-res-err",
                    codeBlock("HTTP " + trace.errorStatus() + "\n\n" + trace.errorBody(), null));
        }
        var response = trace.response();
        if (response == null) {
            return UiMarkdown.of(id() + "-res-empty", "_(no response captured)_");
        }
        var stack = UiSection.of(id() + "-res-stack", null);
        if (response.text() != null && !response.text().isBlank()) {
            stack.section(id() + "-res-text", null,
                    UiMarkdown.of(id() + "-res-text-md", response.text()));
        }
        if (response.toolCalls() != null && !response.toolCalls().isEmpty()) {
            stack.section(id() + "-res-tc-header", null,
                    UiMarkdown.of(id() + "-res-tc-md",
                            "**Tool calls (" + response.toolCalls().size() + "):**"));
            int n = 0;
            for (var tc : response.toolCalls()) {
                String tcId = id() + "-res-tc-" + (n++);
                stack.section(tcId + "-name", null,
                        UiMarkdown.of(tcId + "-name-md",
                                "`" + tc.name() + "` (id `" + tc.id() + "`)"));
                String argsJson;
                try {
                    argsJson = json.writerWithDefaultPrettyPrinter()
                            .writeValueAsString(tc.arguments());
                } catch (Exception e) {
                    argsJson = "{}";
                }
                stack.section(tcId + "-args", null,
                        UiJsonViewer.of(tcId + "-args-json", argsJson)
                                .expandLevel(2));

                appendToolResult(stack, tcId, resultsByCallId.get(tc.id()));
            }
        }
        if (stack.getSections().isEmpty()) {
            return UiMarkdown.of(id() + "-res-empty2", "_(empty response)_");
        }
        return stack;
    }

    /** Collapsed: someone scanning a call does not need every result body open at once. */
    private void appendToolResult(UiSection stack, String tcId, ManagedMessage resultMsg) {
        if (resultMsg == null) {
            stack.section(tcId + "-result-missing", null,
                    UiMarkdown.of(tcId + "-result-missing-md",
                            "_(no recorded tool result for this call)_"));
            return;
        }
        String resultText = resultMsg.message().text();
        boolean trimmed = resultText.length() > TOOL_RESULT_MAX_CHARS;
        int originalLength = resultText.length();
        if (trimmed) {
            resultText = resultText.substring(0, TOOL_RESULT_MAX_CHARS)
                    + "\n\n[trimmed " + (originalLength - TOOL_RESULT_MAX_CHARS) + " chars]";
        }

        OptionalLong durationMs = resultMsg.durationMillis();
        String summary = "Tool result"
                + (durationMs.isPresent() ? " · " + durationMs.getAsLong() + "ms" : "")
                + (trimmed ? " · " + originalLength + " chars total" : "");

        // A trimmed document is no JSON any more: the viewer gets only what parses.
        UiNode body;
        if (!trimmed && isJson(resultText)) {
            body = UiJsonViewer.of(tcId + "-result-json", resultText)
                    .expandLevel(2);
        } else {
            body = UiMarkdown.of(tcId + "-result-md", codeBlock(resultText, null));
        }

        var collapsible = UiSection.of(tcId + "-result", null)
                .section(tcId + "-result-body", null, body)
                .collapsible(summary, false);
        stack.section(tcId + "-result-wrap", null, collapsible);
    }

    private boolean isJson(String text) {
        String stripped = text.stripLeading();
        if (!stripped.startsWith("{") && !stripped.startsWith("[")) return false;
        try {
            json.readTree(text);
            return true;
        } catch (java.io.IOException notJson) {
            return false;
        }
    }
}
