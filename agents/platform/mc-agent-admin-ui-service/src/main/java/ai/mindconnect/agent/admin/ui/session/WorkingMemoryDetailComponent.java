package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.ui.shared.UiComponent;

import java.util.Map;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.ui.ext.jsonviewer.UiJsonViewer;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiSection;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Session working-memory inspector: the detail pane with the raw record and what the model
 * actually sees.
 */
final class WorkingMemoryDetailComponent implements UiComponent {

    public static final String DETAIL_ID = "mem-detail";
    private static final String RAW_ID = "mem-detail-raw";
    private static final String LLM_ID = "mem-detail-llm";

    private final WorkingMemory memory;
    private final int seq;
    private final ObjectMapper json;

    public WorkingMemoryDetailComponent(WorkingMemory memory, int seq, ObjectMapper json) {
        this.memory = memory;
        this.seq = seq;
        this.json = json;
    }

    @Override
    public String id() {
        return DETAIL_ID;
    }

    @Override
    public UiSection render() {
        String rawJson;
        String llmText;
        String llmJsonContent;
        String title;

        if (seq == WorkingMemoryEntryListComponent.SYS_PROMPT_SEQ) {
            rawJson = json(new SystemPromptEntry(memory.instructions(), memory.instructionTokens()));
            llmText = memory.instructions();
            llmJsonContent = null;
            title = "System prompt · " + memory.instructionTokens() + " tok";
        } else if (seq == WorkingMemoryEntryListComponent.SUMMARY_SEQ) {
            llmText = memory.summary().orElse("(no summary)");
            rawJson = json(Map.of("summary", llmText));
            llmJsonContent = null;
            title = "Summary of what is not sent any more";
        } else if (seq < 1 || seq > memory.messages().size()) {
            rawJson = "{\"error\":\"no such message\",\"sequenceNum\":" + seq + "}";
            llmText = "(no such message)";
            llmJsonContent = null;
            title = "#" + seq + " — not found";
        } else {
            WorkingMemory.Entry entry = memory.messages().get(seq - 1);
            TurnMessage message = entry.message();
            rawJson = json(message);
            String content = !entry.sent() ? "(not sent to the model)"
                    : entry.sentAs() != null ? entry.sentAs() : message.text();
            boolean ofATool = message.type() == TurnMessage.Type.TOOL_CALL;
            llmJsonContent = entry.sent() && ofATool ? json(message.toolCalls()) : null;
            llmText = llmJsonContent == null ? content : null;
            title = WorkingMemoryEntryListComponent.label(seq, entry);
        }

        UiNode rawNode = UiJsonViewer.of(RAW_ID + "-json", rawJson)
                .expandLevel(2);
        UiNode llmNode;
        if (llmJsonContent != null) {
            llmNode = UiJsonViewer.of(LLM_ID + "-json", llmJsonContent)
                    .expandLevel(2);
        } else {
            llmNode = UiMarkdown.of(LLM_ID + "-md", "```\n" + nullSafe(llmText) + "\n```");
        }

        return UiSection.of(DETAIL_ID, title)
                .section(RAW_ID, "Raw", rawNode)
                .section(LLM_ID, "LLM View", llmNode);
    }

    private String json(Object value) {
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (Exception e) {
            return json.createObjectNode().put("error", String.valueOf(e.getMessage())).toString();
        }
    }

    private static String nullSafe(String s) { return s == null ? "" : s; }

    private record SystemPromptEntry(String content, int tokens) {}
}
