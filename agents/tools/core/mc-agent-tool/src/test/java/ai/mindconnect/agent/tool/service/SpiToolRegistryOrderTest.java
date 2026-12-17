package ai.mindconnect.agent.tool.service;

import java.util.Set;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpiToolRegistryOrderTest {

    @Test
    void the_known_names_keep_their_order_and_cannot_be_changed() {
        try (SpiToolRegistry registry = SpiToolRegistry.deferred(MapToolEnvironment.builder().build(),
                List.of(named("zeta_tool"), named("alpha_tool"), named("mid_tool")))) {
            assertThat(registry.knownToolNames()).containsSubsequence("zeta_tool", "alpha_tool", "mid_tool");
            assertThatThrownBy(() -> registry.knownToolNames().add("other"))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    private static ToolProvider named(String name) {
        return new ToolProvider() {
            @Override public Set<String> toolNames() { return Set.of(name); }
            @Override public Optional<Tool> create(ToolRequest request) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
