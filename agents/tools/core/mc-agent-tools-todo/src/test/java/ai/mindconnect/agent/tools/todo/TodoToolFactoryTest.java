package ai.mindconnect.agent.tools.todo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;

/**
 * A runtime without the todo service — a loop, a session runtime without {@code TodoPlugin} — is not
 * offered the todo tools, and says why instead of failing to bind them.
 */
class TodoToolFactoryTest {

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
    void without_the_todo_service_the_tools_are_unavailable_and_say_why() {
        for (ToolProvider factory : List.of(new TodoWriteToolFactory(), new TodoReadToolFactory())) {
            factory.bind(WITHOUT_SERVICES);

            assertThat(factory.isAvailable()).as(factory.toolNames().toString()).isFalse();
            assertThat(factory.unavailableBecause()).contains("TodoListService").contains("TodoPlugin");
        }
    }
}
