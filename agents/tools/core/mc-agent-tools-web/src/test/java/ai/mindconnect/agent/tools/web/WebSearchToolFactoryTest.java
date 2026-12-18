package ai.mindconnect.agent.tools.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.jackson.JsonMapperFactory;

class WebSearchToolFactoryTest {

    @Test
    void withoutAnApiKeyTheToolIsNotOfferedAndNothingThrows() {
        WebSearchToolFactory factory = new WebSearchToolFactory();

        factory.bind(environment(Map.of()));

        assertThat(factory.isAvailable()).isFalse();
        assertThat(factory.unavailableBecause()).contains("tools.tavily-api-key");
    }

    @Test
    void theApiKeyIsReadAsTheTypedSettingUnderItsStoredKey() {
        WebSearchToolFactory factory = new WebSearchToolFactory();

        factory.bind(environment(Map.of("tools.tavily-api-key", "tvly-test")));

        assertThat(factory.isAvailable()).isTrue();
    }

    /** Text by key, as the default of {@link ToolEnvironment#getSetting} reads it. */
    private static ToolEnvironment environment(Map<String, String> text) {
        JsonMapperFactory json = new JsonMapperFactory(List.of());
        return new ToolEnvironment() {
            @Override
            public <T> Optional<T> find(Class<T> type) {
                return type.isInstance(json) ? Optional.of(type.cast(json)) : Optional.empty();
            }

            @Override
            public Optional<String> findString(String key) {
                return Optional.ofNullable(text.get(key));
            }
        };
    }
}
