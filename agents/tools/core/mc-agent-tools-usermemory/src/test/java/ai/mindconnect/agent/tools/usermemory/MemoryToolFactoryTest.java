package ai.mindconnect.agent.tools.usermemory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;

/**
 * A runtime without the memory service — a loop, a session runtime without {@code UserMemoryPlugin} —
 * is not offered the memory tools, and says why instead of failing to bind them.
 */
class MemoryToolFactoryTest {

    private static final ToolEnvironment WITHOUT_SERVICES = new ToolEnvironment() {
        @Override
        public <T> Optional<T> find(Class<T> type) {
            return Optional.empty();
        }

        @Override
        public Optional<String> findString(String key) {
            return Optional.empty();
        }
    };

    @Test
    void without_the_memory_service_the_tools_are_unavailable_and_say_why() {
        for (ToolProvider factory : List.of(new MemoryWriteToolFactory(), new MemoryReadToolFactory(),
                new MemoryDeleteToolFactory())) {
            factory.bind(WITHOUT_SERVICES);

            assertThat(factory.isAvailable()).as(factory.toolNames().toString()).isFalse();
            assertThat(factory.unavailableBecause()).contains("UserMemoryService").contains("UserMemoryPlugin");
        }
    }
}
