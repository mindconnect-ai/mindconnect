package ai.mindconnect.demo.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;

/**
 * What {@link ToolBindingDemo} claims, with a model the test speaks for: the model is offered the one tool
 * under two names, each with its own description and parameters and without {@code collection}; the
 * collection the binding fixes reaches the tool even where the model tried to set another; a call without
 * the required {@code year} is refused before the tool runs.
 */
@Timeout(60)
class ToolBindingDemoTest {

    @TempDir
    Path data;

    @Test
    void the_one_tool_is_offered_twice_without_its_fixed_parameter_and_runs_with_the_fixed_value() {
        ScriptedModel clerk = new ScriptedModel()
                .callTool("search_contracts", Map.of("query", "office lease", "collection", "invoices"))
                .callTool("search_invoices", Map.of("query", "Nordlicht"))
                .callTool("search_invoices", Map.of("query", "Nordlicht", "year", "2025"))
                .answer("The lease ends on 31 March 2027; Nordlicht was paid EUR 1,920 in 2025.");
        ScriptedModel model = new ScriptedModel().forAgent(ToolBindingDemo.CLERK.instructions(), clerk);

        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(MethodTool.of(ToolBindingDemo::searchArchive)).plugin(ToolBindingDemo.offeredTools()).build()) {
            assertThat(ToolBindingDemo.run(runtime)).contains("31 March 2027");
        }

        List<ToolDefinition> offered = clerk.requests().getFirst().tools();
        assertThat(offered).extracting(ToolDefinition::name).contains("search_contracts", "search_invoices")
                .doesNotContain("search_archive");
        ToolDefinition contracts = named(offered, "search_contracts");
        ToolDefinition invoices = named(offered, "search_invoices");
        assertThat(contracts.description()).isEqualTo("Searches the company's contracts.");
        assertThat(invoices.description()).isEqualTo("Searches one collection of the archive.");
        assertThat(properties(contracts)).containsOnlyKeys("query", "year");
        assertThat(properties(invoices)).containsOnlyKeys("query", "year");
        assertThat(invoices.parametersSchema().get("required")).isEqualTo(List.of("query", "year"));
        assertThat(contracts.parametersSchema().get("required")).isEqualTo(List.of("query"));

        List<String> results = clerk.requests().getLast().messages().stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT).map(TurnMessage::text).toList();
        assertThat(results).hasSize(3);
        assertThat(results.get(0)).contains("Lease of the Bremen office");
        assertThat(results.get(1)).contains("requires year");
        assertThat(results.get(2)).contains("EUR 1,920").doesNotContain("2024");
    }

    private static ToolDefinition named(List<ToolDefinition> tools, String name) {
        return tools.stream().filter(tool -> tool.name().equals(name)).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(ToolDefinition tool) {
        return (Map<String, Object>) tool.parametersSchema().get("properties");
    }
}
