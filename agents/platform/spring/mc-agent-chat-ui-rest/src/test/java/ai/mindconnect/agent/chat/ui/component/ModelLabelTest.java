package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ModelLabelTest {

    private final InMemoryLlmConfigRepository configs = new InMemoryLlmConfigRepository(TenantScope.local());
    private final LlmConfigService service = new DefaultLlmConfigService(configs, new InMemoryLlmPriceRepository(TenantScope.local()));
    private final EnvVarResolver env = EnvVarResolver.of(Map.of("OPENAI_MODEL", "bonsai-27b"));

    @Test
    void a_placeholder_in_the_model_shows_what_it_resolves_to() {
        configs.save(LlmConfig.of("openai-default", StandardLlmModelProvider.OPENAI, "${OPENAI_MODEL:gpt-6-luna}")
                .withApiKey("key"));
        configs.save(LlmConfig.of("other", StandardLlmModelProvider.OPENAI, "${OTHER_MODEL:gpt-6-luna}")
                .withApiKey("key"));
        configs.save(LlmConfig.of("unset", StandardLlmModelProvider.OPENAI, "${UNSET_MODEL}")
                .withApiKey("key"));

        assertThat(ModelLabel.of(service, env, "openai-default")).isEqualTo("bonsai-27b");
        assertThat(ModelLabel.of(service, env, "other")).isEqualTo("gpt-6-luna");
        assertThat(ModelLabel.of(service, env, "unset")).isEqualTo("unset");
    }

    @Test
    void a_config_shows_its_model() {
        configs.save(LlmConfig.of("claude-default", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-5")
                .withApiKey("key"));

        assertThat(ModelLabel.of(service, env, "claude-default")).isEqualTo("claude-sonnet-5");
    }

    @Test
    void an_alias_shows_the_model_of_the_config_it_points_at() {
        configs.save(LlmConfig.of("claude-default", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-5")
                .withApiKey("key"));
        configs.save(LlmConfig.alias("agent-default", "claude-default"));

        assertThat(ModelLabel.of(service, env, "agent-default")).isEqualTo("claude-sonnet-5");
    }

    @Test
    void without_anything_better_the_config_keeps_its_name() {
        configs.save(LlmConfig.alias("dangling", "nobody"));

        assertThat(ModelLabel.of(service, env, "dangling")).isEqualTo("dangling");
        assertThat(ModelLabel.of(service, env, "unknown")).isEqualTo("unknown");
        assertThat(ModelLabel.of(null, env, "agent-default")).isEqualTo("agent-default");
        assertThat(ModelLabel.of(service, env, null)).isNull();
    }
}
