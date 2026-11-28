package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.domain.AgentToolId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.service.AliasTool;
import ai.mindconnect.agent.tool.service.PinnedParamsTool;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;

/**
 * Agent-pinned parameters must be invisible to the LLM (stripped from the
 * schema) and non-negotiable at execution time (written over whatever the
 * LLM passed).
 */
class PinnedParamsToolTest {

    /** Records the arguments it was executed with; offers language + code. */
    private static final class RecordingTool implements Tool {
        Map<String, Object> executedWith;

        private Map<String, Object> parametersSchema() {
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("type", "object");
            schema.put("properties", Map.of(
                    "language", Map.of("type", "string"),
                    "code", Map.of("type", "string")));
            schema.put("required", List.of("language", "code"));
            return schema;
        }

        @Override public ToolDefinition definition() {
            return new ToolDefinition("code_execute", "runs code", parametersSchema());
        }

        @Override public ToolOutput execute(ToolCall call) {
            return ToolOutput.ok(execute(call.arguments()));
        }

        public String execute(Map<String, Object> arguments) {
            this.executedWith = arguments;
            return "ok";
        }
    }

    private static AgentTool toolWithOverrides(Map<String, Object> overrides) {
        return new AgentTool(AgentToolId.random(), "code_execute", null, overrides);
    }

    @Test
    void pinnedParamsAreStrippedFromSchemaAndForcedIntoArguments() {
        RecordingTool delegate = new RecordingTool();
        Tool tool = PinnedParamsTool.wrap(
                toolWithOverrides(Map.of("params", Map.of("language", "python"))), delegate);

        Map<String, Object> schema = tool.definition().parametersSchema();
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
        @SuppressWarnings("unchecked")
        List<String> required = (List<String>) schema.get("required");
        assertThat(properties).containsOnlyKeys("code");
        assertThat(required).containsExactly("code");

        // The LLM tries to sneak in node anyway — the pin wins.
        answer(tool, Map.of("language", "node", "code", "print(1)"));
        assertThat(delegate.executedWith)
                .containsEntry("language", "python")
                .containsEntry("code", "print(1)");
    }

    @Test
    void withoutParamsOverrideTheDelegateIsReturnedUnwrapped() {
        RecordingTool delegate = new RecordingTool();

        assertThat(PinnedParamsTool.wrap(toolWithOverrides(Map.of()), delegate)).isSameAs(delegate);
        assertThat(PinnedParamsTool.wrap(toolWithOverrides(Map.of("params", Map.of())), delegate))
                .isSameAs(delegate);
        assertThat(PinnedParamsTool.wrap(toolWithOverrides(Map.of("params", "not-a-map")), delegate))
                .isSameAs(delegate);
    }

    @Test
    void aliasExposesTheDelegateUnderTheAgentToolName() {
        RecordingTool delegate = new RecordingTool();
        AgentTool aliased = new AgentTool(AgentToolId.random(), "search_project_docs",
                "Searches the project knowledge base.",
                Map.of("tool", "vector_search", "params", Map.of("store", "projekt-kb")));

        assertThat(AliasTool.registryName(aliased)).isEqualTo("vector_search");
        // The whole chain, as the registry builds it: the alias supplies the
        // name, the description wrapper the text. AliasTool alone would leave
        // the delegate's own description in place — that is its job now.
        Tool tool = SpiToolRegistry.decorate(aliased, delegate);

        assertThat(tool.definition().name()).isEqualTo("search_project_docs");
        assertThat(tool.definition().description()).isEqualTo("Searches the project knowledge base.");
        assertThat(AliasTool.wrap(aliased, delegate).definition().description()).isEqualTo(delegate.definition().description());
        // Pin still enforces on the underlying parameter names:
        answer(tool, Map.of("code", "q"));
        assertThat(delegate.executedWith).containsEntry("store", "projekt-kb");
        // Without the alias override, the wrap is a no-op:
        AgentTool plain = new AgentTool(AgentToolId.random(), "code_execute", null, Map.of());
        assertThat(AliasTool.wrap(plain, delegate)).isSameAs(delegate);
    }

    @Test
    void pinnedValueAppliesEvenWhenTheLlmOmitsTheParameter() {
        RecordingTool delegate = new RecordingTool();
        Tool tool = PinnedParamsTool.wrap(
                toolWithOverrides(Map.of("params", Map.of("language", "python"))), delegate);

        answer(tool, Map.of("code", "print(1)"));

        assertThat(delegate.executedWith).containsEntry("language", "python");
    }

    /** The text {@code tool} answers {@code arguments} with. */
    private static String answer(Tool tool, Map<String, Object> arguments) {
        return ((ToolOutput.Completed) tool.execute(new ToolCall("call", tool.definition().name(), arguments))).text();
    }
}
