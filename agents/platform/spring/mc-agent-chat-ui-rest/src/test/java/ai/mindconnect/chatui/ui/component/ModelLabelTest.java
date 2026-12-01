package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ModelLabelTest {

    private final InMemoryLlmConfigRepository configs = new InMemoryLlmConfigRepository(LlmScopeSupplier.local());
    private final EnvVarResolver env = EnvVarResolver.of(Map.of("OPENAI_MODEL", "bonsai-27b"));

    @Test
    void a_placeholder_in_the_model_shows_what_it_resolves_to() {
        configs.save(LlmConfig.builder()
                .name("openai-default")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("${OPENAI_MODEL:gpt-6-luna}")
                .apiKey("key")
                .build());
        configs.save(LlmConfig.builder()
                .name("other")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("${OTHER_MODEL:gpt-6-luna}")
                .apiKey("key")
                .build());
        configs.save(LlmConfig.builder()
                .name("unset")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("${UNSET_MODEL}")
                .apiKey("key")
                .build());

        assertThat(ModelLabel.of(configs, env, "openai-default")).isEqualTo("bonsai-27b");
        assertThat(ModelLabel.of(configs, env, "other")).isEqualTo("gpt-6-luna");
        assertThat(ModelLabel.of(configs, env, "unset")).isEqualTo("unset");
    }

    @Test
    void a_config_shows_its_model() {
        configs.save(LlmConfig.builder()
                .name("claude-default")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-sonnet-5")
                .apiKey("key")
                .build());

        assertThat(ModelLabel.of(configs, env, "claude-default")).isEqualTo("claude-sonnet-5");
    }

    @Test
    void an_alias_shows_the_model_of_the_config_it_points_at() {
        configs.save(LlmConfig.builder()
                .name("claude-default")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-sonnet-5")
                .apiKey("key")
                .build());
        configs.save(LlmConfig.alias("agent-default", "claude-default"));

        assertThat(ModelLabel.of(configs, env, "agent-default")).isEqualTo("claude-sonnet-5");
    }

    @Test
    void without_anything_better_the_config_keeps_its_name() {
        configs.save(LlmConfig.alias("dangling", "nobody"));

        assertThat(ModelLabel.of(configs, env, "dangling")).isEqualTo("dangling");
        assertThat(ModelLabel.of(configs, env, "unknown")).isEqualTo("unknown");
        assertThat(ModelLabel.of(null, env, "agent-default")).isEqualTo("agent-default");
        assertThat(ModelLabel.of(configs, env, null)).isNull();
    }
}
