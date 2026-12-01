package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionRuntime;

/**
 * A session runtime handed its tools as they are offers them so: a binding picks a tool by its name,
 * and the tool's own name for another tool, its fixed and required parameters and its own description
 * are applied by the tool registry of an installation, not here (see {@code ToolBinding}).
 */
@Timeout(30)
class ToolBindingInSessionTest {

    private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
            prompts.add(prompt);
            return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), Usage.of(1, 1));
        }

        @Override
        public void cancel(String requestId) {
        }
    };
    private final Tool searchArchive = Tool.of(new ToolDefinition("search_archive", "Searches the archive.",
            Map.of("type", "object", "properties", Map.of("collection", Map.of("type", "string"),
                    "query", Map.of("type", "string")))), call -> "found");

    @Test
    void a_binding_names_a_tool_and_what_it_configures_beyond_that_is_not_applied_to_a_tool_handed_over_as_it_is() {
        AgentDefinition agent = AgentDefinition.of("clerk", "Searches.", "You search.").withToolBindings(
                ToolBinding.of("search_archive").withFixedParameter("collection", "contracts")
                        .withRequiredParameter("query").withDescription("Searches the contracts."),
                ToolBinding.of("search_invoices").forTool("search_archive"));
        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).tool(searchArchive)
                .without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = runtime.openSession(agent);

            runtime.ask(session.id(), "Find it.");
        }

        List<ToolDefinition> offered = prompts.getFirst().tools();
        assertThat(offered).extracting(ToolDefinition::name).contains("search_archive").doesNotContain("search_invoices");
        ToolDefinition archive = offered.stream().filter(tool -> tool.name().equals("search_archive")).findFirst()
                .orElseThrow();
        assertThat(archive.description()).isEqualTo("Searches the archive.");
        assertThat(archive.parametersSchema()).isEqualTo(searchArchive.definition().parametersSchema());
    }
}
