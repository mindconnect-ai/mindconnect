package ai.mindconnect.agent.admin.ui.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.admin.ui.agent.ToolDetailComponent;
import ai.mindconnect.agent.admin.ui.agent.ToolFormComponent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;

/** A sub-agent tool bound under an alias shows the parameters of the tool it stands for, as under its own name. */
class AliasedToolSchemaTest {

    private static final ToolBinding DELEGATE = ToolBinding.of("delegate").forTool("run_agent");

    /** Knows no tool: the sub-agent tools are the sub-agent plugin's, not the registry's. */
    private static final ToolRegistry NO_TOOLS = (binding, caller) -> Optional.empty();

    private static ManagedAgent agent() {
        return new ManagedAgent(AgentId.of("11111111-2222-3333-4444-555555555555"),
                AgentDefinition.of("Lead", "cfg")
                        .withDescription("Leads.")
                        .withInstructions("You lead.")
                        .withToolBindings(List.of(DELEGATE))
                        .withMaxRounds(5),
                Optional.empty(), Optional.empty(), Optional.empty(), ManagedAgent.Status.ACTIVE,
                Optional.empty(), Optional.empty(), 0);
    }

    /** A parameter only the schema of run_agent names. */
    private static String parameterOfRunAgent() {
        Map<?, ?> schema = (Map<?, ?>) SubAgentPlugin.catalogued().stream()
                .filter(definition -> definition.name().equals("run_agent")).findFirst().orElseThrow()
                .parametersSchema();
        return (String) ((Map<?, ?>) schema.get("properties")).keySet().iterator().next();
    }

    @Test
    void the_detail_of_an_aliased_sub_agent_tool_shows_its_parameters() throws Exception {
        String out = new ObjectMapper().writeValueAsString(new ToolDetailComponent(agent(), DELEGATE, NO_TOOLS,
                new JsonMapperFactory(List.of()).create()).render());

        assertThat(out).contains("-schema").contains(parameterOfRunAgent());
    }

    @Test
    void the_form_of_an_aliased_sub_agent_tool_shows_its_parameters() throws Exception {
        String out = new ObjectMapper().writeValueAsString(new ToolFormComponent(agent(), DELEGATE, NO_TOOLS, Set.of(),
                new JsonMapperFactory(List.of()).create()).render());

        assertThat(out).contains("-schema").contains(parameterOfRunAgent());
    }
}
