package ai.mindconnect.adminui.ui.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.tool.domain.ToolBindingId;

/** Saving an agent's tools drops a bare binding of a tool a plugin offers by itself, never a shaped one. */
class AgentSettingTest {

    private static final ManagedAgent AGENT = ManagedAgent.of(AgentDefinition.builder()
            .name("clerk")
            .description("Searches.")
            .instructions("You search.")
            .model("any")
            .build());

    @Test
    void a_bare_binding_of_a_tool_a_plugin_offers_is_dropped_and_a_shaped_one_is_kept() {
        List<ToolBinding> tools = List.of(ToolBindingId.entry("bash"), ToolBindingId.entry("send_to_agent"),
                ToolBindingId.entry(ToolBinding.of("skill").withDescription("Loads a playbook.")),
                ToolBindingId.entry(ToolBinding.of("fetch_tool_result").withFixedParameter("offset", 0)),
                ToolBindingId.entry(ToolBinding.of("view_attachment").withNeedsApproval(true)));

        ManagedAgent saved = AgentSetting.withTools(AGENT, tools,
                Set.of("send_to_agent", "skill", "fetch_tool_result", "view_attachment"));

        assertThat(saved.definition().tools()).extracting(ToolBinding::name)
                .containsExactly("bash", "skill", "fetch_tool_result", "view_attachment");
    }
}
