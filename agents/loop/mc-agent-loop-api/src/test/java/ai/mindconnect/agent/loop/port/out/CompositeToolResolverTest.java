package ai.mindconnect.agent.loop.port.out;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Several tool resolvers as one: one offer per name, and closing reaches every part. */
class CompositeToolResolverTest {

    private static Tool tool(String name, String description) {
        return Tool.of(new ToolDefinition(name, description, Map.of("type", "object")), arguments -> description);
    }

    /** A resolver that can be closed, and says so — or fails to. */
    private static final class Closing implements ToolResolver, AutoCloseable {
        private final List<String> closed;
        private final String name;
        private final boolean fails;

        Closing(List<String> closed, String name, boolean fails) {
            this.closed = closed;
            this.name = name;
            this.fails = fails;
        }

        @Override public List<ToolDefinition> toolDefinitions() { return List.of(); }

        @Override public Optional<Tool> resolve(String toolName) { return Optional.empty(); }

        @Override
        public void close() {
            if (fails) throw new IllegalStateException(name + " broke");
            closed.add(name);
        }
    }

    @Test
    void a_name_two_parts_know_is_offered_once_from_the_part_a_call_reaches() {
        CompositeToolResolver composite = ToolResolver.combineToolResolvers(
                ToolResolver.of(tool("read", "first"), tool("bash", "shell")),
                ToolResolver.of(tool("read", "second"), tool("fetch", "web")));

        assertThat(composite.toolDefinitions()).extracting(ToolDefinition::name).containsExactly("read", "bash", "fetch");
        assertThat(composite.toolDefinitions().get(0).description()).isEqualTo("first");
        assertThat(composite.resolve("read").orElseThrow().definition().description()).isEqualTo("first");
        assertThat(composite.resolve("nothing")).isEmpty();
    }

    @Test
    void closing_closes_every_part_that_can_be_closed_even_after_one_failed() {
        List<String> closed = new ArrayList<>();
        CompositeToolResolver composite = ToolResolver.combineToolResolvers(
                new Closing(closed, "plugins", true),
                ToolResolver.of(tool("read", "first")),
                new Closing(closed, "mcp", false),
                new Closing(closed, "other", true));

        assertThatThrownBy(composite::close)
                .hasRootCauseMessage("plugins broke")
                .satisfies(failure -> assertThat(failure.getSuppressed()).extracting(Throwable::getMessage)
                        .containsExactly("other broke"));
        assertThat(closed).containsExactly("mcp");
    }
}
