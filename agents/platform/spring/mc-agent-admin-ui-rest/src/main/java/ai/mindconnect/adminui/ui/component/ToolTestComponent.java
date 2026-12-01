package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.adminui.service.ToolTestService;
import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.adminui.ui.controller.AgentToolUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.adminui.ui.controller.ToolCatalogUiController;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Optional;

/**
 * Body of the "Test tool" dialog, shaped like {@link LlmConfigTestComponent},
 * with the input schema shown so the admin knows what to type.
 */
public final class ToolTestComponent implements UiComponent {

    private final ManagedAgent agent;
    private final ToolBinding tool;
    private final ToolRegistry toolRegistry;
    private final String previousJson;
    private final ToolTestService.Result result;
    private final ObjectMapper mapper;

    public ToolTestComponent(ManagedAgent agent,
                              ToolBinding tool,
                              ToolRegistry toolRegistry,
                              String previousJson,
                              ToolTestService.Result result,
                              JsonMapperFactory json) {
        this.agent = agent;
        this.tool = tool;
        this.toolRegistry = toolRegistry;
        this.previousJson = previousJson;
        this.result = result;
        this.mapper = json.create();
    }

    @Override
    public String id() { return "tool-test-" + ToolBindingId.ofOrRandom(tool).value(); }

    public String title() { return "Test " + tool.name(); }

    @Override
    public UiNode render() {
        String schema = renderSchema();
        String initialJson = previousJson == null || previousJson.isBlank()
                ? "{}\n"
                : previousJson;

        var form = UiForm.of(id(), null);
        if (schema != null) {
            form.field(UiField.textarea("inputSchema", "Input Schema (read-only)", schema)
                    .hint("Use this as a reference when filling in the JSON arguments below."));
        }
        form.field(UiField.textarea("arguments", "Arguments (JSON)", initialJson)
                .asEditable().asRequired()
                .hint("A JSON object: the arguments of the tool call. Empty object = no arguments."))
            .action(UiAction.primary("send", "Send").icon("send")
                    .onClick(trigger(on(AgentToolUiController.class).runToolTest(agent.id().value(), ToolBindingId.ofOrRandom(tool).value(), null),
                            id())))
            // Close only removes the overlay, so the page state behind it survives.
            .action(UiAction.secondary("close", "Close").icon("close")
                    .onClick(trigger(on(ToolCatalogUiController.class).closeTestDialog())));

        var stack = UiStack.of(id() + "-stack").child(form);
        if (result != null) stack.child(renderResult());
        return stack;
    }

    /** Null when the registry cannot resolve the tool; the dialog then works without the schema box. */
    private String renderSchema() {
        var resolved = toolRegistry.resolve(tool, Optional.empty());
        if (resolved.isEmpty()) return null;
        try {
            return mapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(resolved.get().definition().parametersSchema());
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
