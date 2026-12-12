package ai.mindconnect.agent.admin.ui.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ConfiguredToolRegistry;

/**
 * The Tools tab marks a bound tool the installation switched off, one that lacks what it needs, and one
 * no tool source knows, such as a typo in a stored agent; a tool a plugin gives by itself is no gap.
 */
class BoundToolAvailabilityTest {

    private final ToolRegistry installed = new ToolRegistry() {
        @Override
        public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> caller) {
            return Optional.empty();
        }

        @Override
        public Set<String> knownToolNames() {
            return Set.of("file_read", "bash");
        }

        @Override
        public Optional<String> unavailableBecause(String toolName) {
            return toolName.equals("web_search") ? Optional.of("the key is not set") : Optional.empty();
        }
    };

    private final BoundToolAvailability availability =
            BoundToolAvailability.of(ConfiguredToolRegistry.of(installed, "bash"), Set.of("fetch_tool_result", "run_agent",
                    "summon_helper"));

    @Test
    void each_bound_tool_is_marked_by_whether_this_installation_has_it() {
        assertThat(availability.apply(ToolBinding.of("file_read"))).isEmpty();
        assertThat(availability.apply(ToolBinding.of("bash"))).isEqualTo("switched off");
        assertThat(availability.apply(ToolBinding.of("web_search"))).isEqualTo("unavailable");
        assertThat(availability.apply(ToolBinding.of("file_raed"))).isEqualTo("missing");
    }

    @Test
    void a_binding_is_judged_by_the_tool_behind_it_and_a_plugins_own_tool_is_no_gap() {
        assertThat(availability.apply(ToolBinding.of("read_notes").forTool("file_read"))).isEmpty();
        assertThat(availability.apply(ToolBinding.of("fetch_tool_result"))).isEmpty();
        assertThat(availability.apply(ToolBinding.of("run_agent"))).isEmpty();
        assertThat(availability.apply(ToolBinding.of("summon_helper"))).isEmpty();
    }
}
