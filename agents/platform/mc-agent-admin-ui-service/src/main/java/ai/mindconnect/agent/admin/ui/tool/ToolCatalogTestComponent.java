package ai.mindconnect.agent.admin.ui.tool;

import ai.mindconnect.agent.admin.ui.route.ToolCatalogRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.admin.service.ToolTestService;
import ai.mindconnect.agent.admin.ui.agent.ToolTestComponent;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.Map;

/**
 * Body of the "Test tool" dialog of the tool catalog: like
 * {@link ToolTestComponent}, but by tool name, with no owning agent.
 */
final class ToolCatalogTestComponent implements UiComponent {

    private final String toolName;
    private final ToolRegistry toolRegistry;
    private final String previousJson;
    private final ToolTestService.Result result;
    private final ObjectMapper mapper;

    public ToolCatalogTestComponent(String toolName,
                                    ToolRegistry toolRegistry,
                                    String previousJson,
                                    ToolTestService.Result result,
                                    ObjectMapper json) {
        this.toolName = toolName;
        this.toolRegistry = toolRegistry;
        this.previousJson = previousJson;
        this.result = result;
        this.mapper = json;
    }

    @Override
    public String id() { return "tool-cat-test-" + toolName; }

    public String title() { return "Test " + toolName; }

    @Override
    public UiNode render() {
        Map<String, Object> schemaMap = resolveSchema();
        String schema = prettySchema(schemaMap);
        // A skeleton from the schema beats an empty object.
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
            .action(UiAction.primary("send", "Send").icon("send")
                    .onClick(ToolCatalogRoutes.runTest(id(), toolName)))
            // Close only removes the overlay, so the page state behind it survives.
            .action(UiAction.secondary("close", "Close").icon("close")
                    .onClick(DialogPatch.close("tool-test-dialog")));

        var stack = UiStack.of(id() + "-stack").child(form);
        if (result != null) stack.child(renderResult());
        return stack;
    }

    /** Null if the tool cannot be resolved. */
    private Map<String, Object> resolveSchema() {
        var resolved = toolRegistry.resolve(
                ToolBinding.of(toolName), Optional.empty());
        return resolved.map(t -> t.definition().parametersSchema()).orElse(null);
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
        if (result.ok()) {
            String meta = "✓ OK · " + result.durationMs() + " ms";
            String body = result.text() == null || result.text().isEmpty()
                    ? "(empty result)"
                    : result.text();
            return UiStack.of(id() + "-ok")
                    .<UiStack>withCssClass("llm-test-result llm-test-result--ok")
                    .child(UiText.of(id() + "-meta", meta).<UiText>withCssClass("llm-test-meta"))
                    .child(UiText.of(id() + "-body", body).<UiText>withCssClass("llm-test-body"));
        }
        String meta = "✗ Failed · " + result.durationMs() + " ms";
        return UiStack.of(id() + "-err")
                .<UiStack>withCssClass("llm-test-result llm-test-result--err")
                .child(UiText.of(id() + "-meta", meta).<UiText>withCssClass("llm-test-meta"))
                .child(UiText.of(id() + "-body", result.errorMessage()).<UiText>withCssClass("llm-test-body"));
    }
}
