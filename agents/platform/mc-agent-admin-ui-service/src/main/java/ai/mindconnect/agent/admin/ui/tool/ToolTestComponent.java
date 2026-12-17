package ai.mindconnect.agent.admin.ui.tool;

import ai.mindconnect.agent.admin.tool.ToolTestService;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;

/**
 * Tool catalog and agent tool screens: the "Test tool" dialog with input schema, arguments and
 * result.
 */
public final class ToolTestComponent implements UiComponent {

    private static final String DIALOG_ID = "tool-test-dialog";

    private final String formId;
    private final ToolBinding tool;
    private final UiTrigger send;
    private final ToolRegistry toolRegistry;
    private final String previousJson;
    private final ToolTestService.Result result;
    private final ObjectMapper mapper;

    public ToolTestComponent(String formId, ToolBinding tool, UiTrigger send, ToolRegistry toolRegistry,
                             String previousJson, ToolTestService.Result result, ObjectMapper json) {
        this.formId = formId;
        this.tool = tool;
        this.send = send;
        this.toolRegistry = toolRegistry;
        this.previousJson = previousJson;
        this.result = result;
        this.mapper = json;
    }

    @Override
    public String id() { return formId; }

    public UiPatch dialog() {
        return DialogPatch.open(DIALOG_ID, "Test " + tool.name(), render());
    }

    @Override
    public UiNode render() {
        Map<String, Object> schemaMap = toolRegistry.resolve(ToolRequest.of(tool))
                .map(resolved -> resolved.definition().parametersSchema()).orElse(null);
        String schema = prettySchema(schemaMap);
        String initialJson = previousJson != null && !previousJson.isBlank()
                ? previousJson
                : JsonSchemaSample.example(schemaMap, mapper);

        var form = UiForm.of(id(), null);
        if (schema != null) {
            form.field(UiField.textarea("inputSchema", "Input Schema (read-only)", schema)
                    .hint("Use this as a reference when filling in the JSON arguments below."));
        }
        form.field(UiField.textarea("arguments", "Arguments (JSON)", initialJson)
                .asEditable().asRequired()
                .hint("A JSON object: the arguments of the tool call. Empty object = no arguments."))
            .action(UiAction.primary("send", "Send").icon("send").onClick(send))
            .action(UiAction.secondary("close", "Close").icon("close").onClick(DialogPatch.close(DIALOG_ID)));

        var stack = UiStack.of(id() + "-stack").child(form);
        if (result != null) stack.child(renderResult());
        return stack;
    }

    private String prettySchema(Map<String, Object> schemaMap) {
        if (schemaMap == null) return null;
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(schemaMap);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private UiNode renderResult() {
        boolean ok = result.ok();
        String meta = (ok ? "✓ OK · " : "✗ Failed · ") + result.durationMs() + " ms";
        String body = ok
                ? (result.text() == null || result.text().isEmpty() ? "(empty result)" : result.text())
                : result.errorMessage();
        return UiStack.of(id() + (ok ? "-ok" : "-err"))
                .<UiStack>withCssClass("llm-test-result llm-test-result--" + (ok ? "ok" : "err"))
                .child(UiText.of(id() + "-meta", meta).<UiText>withCssClass("llm-test-meta"))
                .child(UiText.of(id() + "-body", body).<UiText>withCssClass("llm-test-body"));
    }
}
